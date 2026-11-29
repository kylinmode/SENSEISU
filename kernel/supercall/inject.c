// SPDX-License-Identifier: GPL-2.0
/*
 * inject.c - 跨进程内存访问与线程劫持（寄生注入原语）
 *
 * 目的：让 ksud 在没有 ptrace 权限（SELinux / yama 限制）的设备上，
 *       也能把一段 so 加载进目标应用进程。
 *
 * 与 ptrace 的区别：全程在内核里完成，不经过 ptrace_may_access()，
 * 因此不受 SELinux 的 ptrace 规则和 yama ptrace_scope 影响。
 *
 * 前提：调用者必须是 root（perm_check = only_root），且目标 pid 的用户态进程
 *       必须有 mm（内核线程没有）。
 */
#include <linux/mm.h>
#include <linux/sched.h>
#include <linux/sched/mm.h>
#include <linux/sched/task.h>
#include <linux/slab.h>
#include <linux/uaccess.h>
#include <linux/ptrace.h>
#include <linux/task_work.h>
#include <linux/pid.h>
#include <linux/sched/task_stack.h>
#include <asm/ptrace.h>
#include <linux/delay.h>
#include "uapi/supercall.h"
#include "supercall/internal.h"
#include "klog.h"

/* 把结果写回调用者，失败只记日志（避免 -Wunused-result） */
static void put_back(void __user *arg, void *cmd, size_t len)
{
	if (copy_to_user(arg, cmd, len))
		pr_warn("ssu_inject: copy_to_user back failed\n");
}

/* 从 vpid 找到 task，并持有引用 */
static struct task_struct *ksu_find_task(pid_t pid)
{
	struct task_struct *task;

	rcu_read_lock();
	task = find_task_by_vpid(pid);
	if (task)
		get_task_struct(task);
	rcu_read_unlock();

	return task;
}

static int ksu_check_target(struct task_struct *task)
{
	if (!task)
		return -ESRCH;
	if (task->flags & PF_KTHREAD)
		return -EINVAL;
	if (!task->mm)
		return -EINVAL;
	if (task == current)
		return -EINVAL;
	return 0;
}

int ksu_read_proc_mem(void __user *arg)
{
	struct ksu_proc_mem_cmd cmd;
	struct task_struct *task;
	void __user *ubuf;
	void *kbuf;
	int ret;

	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	if (!cmd.len || cmd.len > KSU_PROC_MEM_MAX)
		return -EINVAL;

	task = ksu_find_task(cmd.pid);
	ret = ksu_check_target(task);
	if (ret) {
		if (task)
			put_task_struct(task);
		cmd.err = ret;
		put_back(arg, &cmd, sizeof(cmd));
		return 0;
	}

	kbuf = kvmalloc(cmd.len, GFP_KERNEL);
	if (!kbuf) {
		put_task_struct(task);
		return -ENOMEM;
	}

	ret = access_process_vm(task, cmd.addr, kbuf, cmd.len, FOLL_FORCE);
	if (ret > 0) {
		ubuf = (void __user *)(uintptr_t)cmd.buf;
		if (copy_to_user(ubuf, kbuf, ret))
			ret = -EFAULT;
	}
	cmd.err = ret > 0 ? 0 : (ret ? ret : -EFAULT);

	kvfree(kbuf);
	put_task_struct(task);

	if (copy_to_user(arg, &cmd, sizeof(cmd)))
		return -EFAULT;
	return 0;
}

int ksu_write_proc_mem(void __user *arg)
{
	struct ksu_proc_mem_cmd cmd;
	struct task_struct *task;
	void __user *ubuf;
	void *kbuf;
	int ret;

	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	if (!cmd.len || cmd.len > KSU_PROC_MEM_MAX)
		return -EINVAL;

	task = ksu_find_task(cmd.pid);
	ret = ksu_check_target(task);
	if (ret) {
		if (task)
			put_task_struct(task);
		cmd.err = ret;
		put_back(arg, &cmd, sizeof(cmd));
		return 0;
	}

	kbuf = kvmalloc(cmd.len, GFP_KERNEL);
	if (!kbuf) {
		put_task_struct(task);
		return -ENOMEM;
	}
	ubuf = (void __user *)(uintptr_t)cmd.buf;
	if (copy_from_user(kbuf, ubuf, cmd.len)) {
		kvfree(kbuf);
		put_task_struct(task);
		return -EFAULT;
	}

	ret = access_process_vm(task, cmd.addr, kbuf, cmd.len, FOLL_FORCE | FOLL_WRITE);
	cmd.err = ret > 0 ? 0 : (ret ? ret : -EFAULT);

	kvfree(kbuf);
	put_task_struct(task);

	if (copy_to_user(arg, &cmd, sizeof(cmd)))
		return -EFAULT;
	return 0;
}

/* ---- 一键注入：在目标进程里调 dlopen ------------------------------- */

struct ksu_inject_ctx {
	struct callback_head cb;
	struct task_struct *task;
	struct ksu_inject_cmd cmd;
	char path[256];
	unsigned long dlopen_addr;
};

/*
 * task_work 跑在目标线程返回用户态的路径上：此时 task_pt_regs() 就是要恢复的
 * 现场。把栈顶腾出一点空间放路径字符串，然后让 pc 跳到 dlopen、lr 指回原 pc，
 * dlopen 返回后线程会继续原来的执行流。
 */
static void ksu_inject_work(struct callback_head *cb)
{
	struct ksu_inject_ctx *ctx = container_of(cb, struct ksu_inject_ctx, cb);
	struct pt_regs *regs;
	unsigned long sp;
	int ret = 0;

	if (ctx->task != current) {
		ctx->cmd.err = -ECHILD;
		goto out;
	}

	regs = task_pt_regs(current);
	sp = regs->sp;

	/* 栈顶往下 0x200 字节放路径，避开红区 */
	sp -= 0x200;
	if (!access_ok((void __user *)sp, ctx->cmd.path_len + 1)) {
		ctx->cmd.err = -EFAULT;
		goto out;
	}
	if (copy_to_user((void __user *)sp, ctx->path, ctx->cmd.path_len + 1)) {
		ctx->cmd.err = -EFAULT;
		goto out;
	}

#if defined(CONFIG_ARM64)
	/* 返回地址：继续执行原 pc（caller 可能用到 x0，这里接受被覆盖） */
	regs->regs[30] = regs->pc;
	regs->regs[0] = sp;			/* const char *filename */
	regs->regs[1] = 0x2;			/* RTLD_NOW */
	regs->sp = sp;
	regs->pc = ctx->dlopen_addr;
#else
	ret = -EOPNOTSUPP;
#endif
	ctx->cmd.err = ret;

out:
	put_task_struct(ctx->task);
	kfree(ctx);
}

int do_inject_lib(void __user *arg)
{
	struct ksu_inject_cmd cmd;
	struct task_struct *task;
	struct ksu_inject_ctx *ctx;
	pid_t target;
	int ret;

	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	if (!cmd.path_len || cmd.path_len >= sizeof(ctx->path) || !cmd.dlopen_addr)
		return -EINVAL;

	target = cmd.tid ? cmd.tid : cmd.pid;
	task = ksu_find_task(target);
	ret = ksu_check_target(task);
	if (ret) {
		if (task)
			put_task_struct(task);
		cmd.err = ret;
		put_back(arg, &cmd, sizeof(cmd));
		return 0;
	}

	ctx = kzalloc(sizeof(*ctx), GFP_KERNEL);
	if (!ctx) {
		put_task_struct(task);
		return -ENOMEM;
	}
	ctx->task = task;
	ctx->cmd = cmd;
	ctx->dlopen_addr = cmd.dlopen_addr;
	{
		void __user *ubuf = (void __user *)(uintptr_t)cmd.lib_path;
		if (copy_from_user(ctx->path, ubuf, cmd.path_len)) {
			put_task_struct(task);
			kfree(ctx);
			return -EFAULT;
		}
	}
	ctx->path[cmd.path_len] = 0;
	ctx->cmd.path_len = cmd.path_len;

	init_task_work(&ctx->cb, ksu_inject_work);
	ret = task_work_add(task, &ctx->cb, TWA_RESUME);
	if (ret) {
		put_task_struct(task);
		kfree(ctx);
		cmd.err = ret;
		put_back(arg, &cmd, sizeof(cmd));
		return 0;
	}

	cmd.err = 0;
	if (copy_to_user(arg, &cmd, sizeof(cmd)))
		return -EFAULT;
	return 0;
}

int ksu_inject_lib(void __user *arg)
{
	return do_inject_lib(arg);
}
