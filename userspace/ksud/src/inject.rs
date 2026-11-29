//! 用户态注入：ptrace 附加目标进程，调 dlopen 加载我们的 so。
//!
//! 为什么用 ptrace：
//!   · 不设系统属性（wrap.* 可被任意 App 读到，等于自曝）
//!   · 不加内核模块、不改内核
//!   · 出问题只影响目标进程，不动设备
//!
//! 隐藏性靠三层配合：SUSFS 隐藏 /data/ssu 与模块目录、so 用完 dlclose、只注入浏览器。

use anyhow::{Context, Result, anyhow, bail, ensure};
use std::ffi::CString;

#[repr(C)]
#[derive(Default)]
struct UserRegs {
    regs: [u64; 31],
    sp: u64,
    pc: u64,
    pstate: u64,
}

const NT_PRSTATUS: libc::c_uint = 1;

fn mapping_base_for(path: &str, addr: u64) -> Option<u64> {
    let text = std::fs::read_to_string(path).ok()?;
    for line in text.lines() {
        let mut it = line.split_whitespace();
        let range = it.next()?;
        let perms = it.next()?;
        let _ = it.next();
        let _ = it.next();
        let _ = it.next();
        let p = it.next().unwrap_or("");
        if !p.ends_with(".so") || !perms.contains('r') {
            continue;
        }
        let mut parts = range.split('-');
        let start = u64::from_str_radix(parts.next()?, 16).ok()?;
        let end = u64::from_str_radix(parts.next()?, 16).ok()?;
        if addr >= start && addr < end {
            return Some(start);
        }
    }
    None
}

fn dlopen_offset() -> Result<u64> {
    unsafe {
        let sym = libc::dlsym(libc::RTLD_DEFAULT, c"dlopen".as_ptr());
        if sym.is_null() {
            bail!("找不到 dlopen");
        }
        let addr = sym as u64;
        let base = mapping_base_for("/proc/self/maps", addr).context("取本进程 libdl 基址失败")?;
        Ok(addr - base)
    }
}

fn remote_libdl_base(pid: i32) -> Option<u64> {
    let text = std::fs::read_to_string(format!("/proc/{pid}/maps")).ok()?;
    let mut best: Option<u64> = None;
    for line in text.lines() {
        if !line.contains("libdl.so") && !line.contains("/libc.so") {
            continue;
        }
        let range = line.split_whitespace().next()?;
        let start = u64::from_str_radix(range.split('-').next()?, 16).ok()?;
        best = Some(best.map_or(start, |b| b.min(start)));
    }
    best
}

pub fn pid_of_package(pkg: &str) -> Result<i32> {
    let mut hits: Vec<(i32, usize)> = Vec::new();
    for e in std::fs::read_dir("/proc")? {
        let e = e?;
        let Ok(pid) = e.file_name().to_string_lossy().parse::<i32>() else { continue };
        let Ok(cmd) = std::fs::read(format!("/proc/{pid}/cmdline")) else { continue };
        if cmd.is_empty() {
            continue;
        }
        let first = cmd.split(|b| *b == 0).next().unwrap_or(&[]);
        let first = String::from_utf8_lossy(first);
        if first == pkg || first.starts_with(&format!("{pkg}:")) {
            hits.push((pid, cmd.len()));
        }
    }
    hits.sort_by_key(|(_, n)| *n);
    hits.first().map(|(p, _)| *p).ok_or_else(|| anyhow!("{pkg} 没在运行"))
}

fn get_regs(pid: i32) -> Result<UserRegs> {
    let mut regs = UserRegs::default();
    let mut iov = libc::iovec {
        iov_base: &mut regs as *mut _ as *mut libc::c_void,
        iov_len: std::mem::size_of::<UserRegs>(),
    };
    let ret = unsafe {
        libc::ptrace(libc::PTRACE_GETREGSET, pid, NT_PRSTATUS as *mut libc::c_void,
                     &mut iov as *mut _ as *mut libc::c_void)
    };
    ensure_ok(ret, "PTRACE_GETREGSET")?;
    Ok(regs)
}

fn set_regs(pid: i32, regs: &UserRegs) -> Result<()> {
    let mut copy = UserRegs { regs: regs.regs, sp: regs.sp, pc: regs.pc, pstate: regs.pstate };
    let mut iov = libc::iovec {
        iov_base: &mut copy as *mut _ as *mut libc::c_void,
        iov_len: std::mem::size_of::<UserRegs>(),
    };
    let ret = unsafe {
        libc::ptrace(libc::PTRACE_SETREGSET, pid, NT_PRSTATUS as *mut libc::c_void,
                     &mut iov as *mut _ as *mut libc::c_void)
    };
    ensure_ok(ret, "PTRACE_SETREGSET")?;
    Ok(())
}

fn ensure_ok(ret: libc::c_long, what: &str) -> Result<()> {
    if ret < 0 {
        Err(std::io::Error::last_os_error()).with_context(|| format!("{what} 失败"))
    } else {
        Ok(())
    }
}

fn write_remote(pid: i32, addr: u64, data: &[u8]) -> Result<()> {
    let mut off = 0;
    while off < data.len() {
        let word = {
            let mut buf = [0u8; 8];
            let n = std::cmp::min(8, data.len() - off);
            buf[..n].copy_from_slice(&data[off..off + n]);
            u64::from_le_bytes(buf)
        };
        let ret = unsafe { libc::ptrace(libc::PTRACE_POKEDATA, pid, (addr + off as u64) as *mut libc::c_void, word as *mut libc::c_void) };
        ensure_ok(ret, "PTRACE_POKEDATA")?;
        off += 8;
    }
    Ok(())
}

fn wait_stop(pid: i32) -> Result<i32> {
    let mut status = 0;
    let ret = unsafe { libc::waitpid(pid, &mut status, 0) };
    ensure_ok(ret as libc::c_long, "waitpid")?;
    Ok(status)
}

pub fn inject_ptrace(pkg: Option<&str>, pid: Option<i32>, lib: &str, dry_run: bool) -> Result<()> {
    let pid = match (pid, pkg) {
        (Some(p), _) => p,
        (None, Some(p)) => pid_of_package(p)?,
        _ => bail!("需要 --pid 或 --pkg"),
    };
    let base = remote_libdl_base(pid).ok_or_else(|| anyhow!("读不到 {pid} 的 libdl 映射"))?;
    let dlopen = base + dlopen_offset()?;

    println!("目标 pid   : {pid}");
    println!("dlopen 地址: 0x{dlopen:x}");
    println!("so         : {lib}");
    if dry_run {
        println!("（--dry-run 未注入）");
        return Ok(());
    }
    if !std::path::Path::new(lib).exists() {
        bail!("{lib} 不存在");
    }

    /* 1. 附加 */
    let ret = unsafe { libc::ptrace(libc::PTRACE_ATTACH, pid, std::ptr::null_mut::<libc::c_void>(), std::ptr::null_mut::<libc::c_void>()) };
    ensure_ok(ret, "PTRACE_ATTACH")?;
    wait_stop(pid)?;

    /* 2. 备份寄存器 */
    let saved = get_regs(pid)?;

    /* 3. 把 so 路径写到目标栈下方 */
    let path = CString::new(lib)?;
    let path_addr = saved.sp - 0x800;
    write_remote(pid, path_addr, path.as_bytes_with_nul())?;

    /* 4. 构造调用 dlopen(path, RTLD_NOW)，lr=0 → 返回后跳到 0 触发 SIGSEGV，我们借此收尾 */
    let mut regs = UserRegs { regs: saved.regs, sp: path_addr & !0xf, pc: dlopen, pstate: saved.pstate };
    regs.regs[0] = path_addr;
    regs.regs[1] = 0x2; /* RTLD_NOW */
    regs.regs[30] = 0; /* lr */
    set_regs(pid, &regs)?;

    /* 5. 继续执行，等它崩在 0 地址（说明 dlopen 返回了） */
    ensure_ok(unsafe { libc::ptrace(libc::PTRACE_CONT, pid, std::ptr::null_mut::<libc::c_void>(), std::ptr::null_mut::<libc::c_void>()) }, "PTRACE_CONT")?;
    let _ = wait_stop(pid)?;
    let after = get_regs(pid).unwrap_or_default();
    println!("dlopen 返回（pc=0x{:x}）", after.pc);

    /* 6. 恢复现场并放行 */
    let _ = set_regs(pid, &saved);
    let _ = unsafe { libc::ptrace(libc::PTRACE_DETACH, pid, std::ptr::null_mut::<libc::c_void>(), std::ptr::null_mut::<libc::c_void>()) };

    println!("已注入 {lib}");
    Ok(())
}


/// 检查 so 是否已在目标进程里
pub fn verify(pkg: Option<&str>, pid: Option<i32>, lib: &str) -> Result<()> {
    let pid = match (pid, pkg) {
        (Some(p), _) => p,
        (None, Some(p)) => pid_of_package(p)?,
        _ => bail!("需要 --pid 或 --pkg"),
    };
    let text = std::fs::read_to_string(format!("/proc/{pid}/maps"))?;
    let name = std::path::Path::new(lib)
        .file_name()
        .map(|s| s.to_string_lossy().into_owned())
        .unwrap_or_else(|| lib.to_string());
    let hits: Vec<&str> = text.lines().filter(|l| l.contains(&name)).collect();
    if hits.is_empty() {
        println!("未找到 {name}");
    } else {
        for l in hits.iter().take(5) {
            println!("{l}");
        }
    }
    Ok(())
}


/// 守护：目标进程重启/设备重启后自动重新注入（ptrace 版）
pub fn watch_ptrace(pkg: &str, lib: &str, interval_secs: u64) -> Result<()> {
    println!("watch(ptrace): {pkg} → {lib}，每 {interval_secs}s 检查");
    let name = std::path::Path::new(lib)
        .file_name()
        .map(|s| s.to_string_lossy().into_owned())
        .unwrap_or_else(|| "libssu_host.so".to_string());

    loop {
        if let Ok(pid) = pid_of_package(pkg) {
            let mapped = std::fs::read_to_string(format!("/proc/{pid}/maps"))
                .map(|t| t.contains(&name))
                .unwrap_or(false);
            if !mapped {
                match inject_ptrace(Some(pkg), Some(pid), lib, false) {
                    Ok(()) => println!("injected into {pkg} (pid {pid})"),
                    Err(e) => eprintln!("inject failed: {e:#}"),
                }
            }
        }
        std::thread::sleep(std::time::Duration::from_secs(interval_secs));
    }
}
