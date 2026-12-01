#ifndef __KSU_H_MANAGER_OBSERVER
#define __KSU_H_MANAGER_OBSERVER

#ifdef CONFIG_KSU_DISABLE_MANAGER
static inline int ksu_observer_init(void)
{
    return 0;
}

static inline void ksu_observer_exit(void)
{
}

static inline void ksu_request_manager_rescan(void)
{
}
#else
int ksu_observer_init(void);
void ksu_observer_exit(void);
#endif

/* /data 挂载之后补一次管理器扫描。
 * LKM 模式下驱动由 first-stage init 加载，那时 /data/app 还不可见，
 * 开机时那次 track_throne() 必然失败且不会重试，管理器就永远不被承认。
 * 用户态每次读驱动信息时调用这里，带 3 秒防抖。 */
void ksu_request_manager_rescan(void);

#endif // __KSU_H_MANAGER_OBSERVER
