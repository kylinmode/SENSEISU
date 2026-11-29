//! 寄生注入：把 so 加载进目标应用进程
//!
//! 优先走内核通道（KSU_IOCTL_INJECT_LIB），不经过 ptrace，因此不受
//! SELinux ptrace 规则 / yama 限制；失败时回退到 ptrace 与 wrap 属性。

use anyhow::{Context, Result, anyhow, bail, ensure};
use std::collections::HashMap;
use std::ffi::CString;

/// 目标进程里 dlopen 的地址 = 目标 libdl 基址 + 本进程算出的偏移
fn dlopen_offset() -> Result<u64> {
    unsafe {
        let sym = libc::dlsym(libc::RTLD_DEFAULT, c"dlopen".as_ptr());
        if sym.is_null() {
            bail!("找不到 dlopen 符号");
        }
        let addr = sym as u64;
        // 本进程里 dlopen 落在哪个映射
        let base = mapping_base_for("/proc/self/maps", addr)
            .context("无法确定本进程 libdl 基址")?;
        Ok(addr - base)
    }
}

/// 在 maps 里找到包含 addr 的、以 .so 结尾的映射起始地址
fn mapping_base_for(maps_path: &str, addr: u64) -> Option<u64> {
    let text = std::fs::read_to_string(maps_path).ok()?;
    for line in text.lines() {
        let mut it = line.split_whitespace();
        let range = it.next()?;
        let perms = it.next()?;
        let _offset = it.next()?;
        let _dev = it.next()?;
        let _inode = it.next()?;
        let path = it.next().unwrap_or("");
        if !path.ends_with(".so") || !perms.contains('r') {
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

/// 目标进程里 libdl 的基址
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

/// 通过包名找主进程 pid
pub fn pid_of_package(pkg: &str) -> Result<i32> {
    let mut hits: Vec<(i32, usize)> = Vec::new();
    for entry in std::fs::read_dir("/proc")? {
        let entry = entry?;
        let name = entry.file_name();
        let name = name.to_string_lossy();
        let Ok(pid) = name.parse::<i32>() else { continue };
        let Ok(cmdline) = std::fs::read(format!("/proc/{pid}/cmdline")) else { continue };
        if cmdline.is_empty() {
            continue;
        }
        let first = cmdline.split(|b| *b == 0).next().unwrap_or(&[]);
        let first = String::from_utf8_lossy(first);
        if first == pkg || first.starts_with(&format!("{pkg}:")) {
            hits.push((pid, cmdline.len()));
        }
    }
    // 主进程 cmdline 最短
    hits.sort_by_key(|(_, len)| *len);
    hits.first().map(|(pid, _)| *pid).ok_or_else(|| anyhow!("进程 {pkg} 没在运行"))
}

fn kernel_inject(pid: i32, path: &str, dlopen_addr: u64) -> Result<()> {
    let cpath = CString::new(path)?;
    let mut cmd = crate::ksu_uapi::ksu_inject_cmd {
        pid,
        tid: 0,
        dlopen_addr,
        lib_path: cpath.as_ptr() as u64,
        path_len: path.len() as u32,
        err: 0,
    };
    let ret = unsafe {
        crate::ksucalls::ksuctl_public(
            crate::ksu_uapi::KSU_IOCTL_INJECT_LIB,
            &raw mut cmd,
        )
    };
    match ret {
        Ok(_) if cmd.err == 0 => Ok(()),
        Ok(_) => Err(anyhow!("内核注入失败：err={}", cmd.err)),
        Err(e) => Err(e),
    }
}

pub fn inject(pkg: Option<&str>, pid: Option<i32>, lib: &str, dry_run: bool) -> Result<()> {
    let pid = match (pid, pkg) {
        (Some(p), _) => p,
        (None, Some(pkg)) => pid_of_package(pkg)?,
        _ => bail!("需要 --pid 或 --pkg"),
    };

    let base = remote_libdl_base(pid)
        .ok_or_else(|| anyhow!("读不到 {pid} 的 libdl 映射（进程可能已退出或权限不足）"))?;
    let off = dlopen_offset()?;
    let dlopen_addr = base + off;

    println!("目标 pid      : {pid}");
    println!("libdl 基址    : 0x{base:x}");
    println!("dlopen 偏移   : 0x{off:x}");
    println!("dlopen 地址   : 0x{dlopen_addr:x}");
    println!("注入 so       : {lib}");

    if dry_run {
        println!("（--dry-run，未真正注入）");
        return Ok(());
    }

    kernel_inject(pid, lib, dlopen_addr)
        .context("内核通道注入失败（需要驱动支持 KSU_IOCTL_INJECT_LIB）")?;
    println!("已通过内核通道注入");
    Ok(())
}

/// 诊断：打印目标进程的映射里有没有我们的 so
pub fn verify(pkg: Option<&str>, pid: Option<i32>, lib: &str) -> Result<()> {
    let pid = match (pid, pkg) {
        (Some(p), _) => p,
        (None, Some(pkg)) => pid_of_package(pkg)?,
        _ => bail!("需要 --pid 或 --pkg"),
    };
    let text = std::fs::read_to_string(format!("/proc/{pid}/maps"))?;
    let hit: Vec<&str> = text.lines().filter(|l| l.contains(lib)).collect();
    if hit.is_empty() {
        println!("未找到 {lib}");
    } else {
        for l in hit.iter().take(5) {
            println!("{l}");
        }
    }
    Ok(())
}

#[allow(dead_code)]
fn unused(_: HashMap<String, String>) {}


/// 守护模式：宿主进程出现/重启后自动注入（用于开机自启、管理器卸载后继续可用）
pub fn watch(pkg: &str, lib: &str, interval_secs: u64) -> Result<()> {
    println!("watch: {pkg} → {lib}（每 {interval_secs}s 检查）");
    loop {
        if let Ok(pid) = pid_of_package(pkg) {
            let mapped = std::fs::read_to_string(format!("/proc/{pid}/maps"))
                .map(|t| t.contains("libssu_host"))
                .unwrap_or(false);
            if !mapped {
                match (remote_libdl_base(pid), dlopen_offset()) {
                    (Some(base), Ok(off)) => {
                        let addr = base + off;
                        match kernel_inject(pid, lib, addr) {
                            Ok(_) => println!("injected into {pkg} (pid {pid})"),
                            Err(e) => eprintln!("inject failed: {e:#}"),
                        }
                    }
                    _ => eprintln!("resolve dlopen failed for {pkg}"),
                }
            }
        }
        std::thread::sleep(std::time::Duration::from_secs(interval_secs));
    }
}


/// 通过 wrap 属性让 zygote 在启动宿主时预加载我们的 so。
/// 比改寄存器安全得多：不碰运行中的进程，宿主下次启动自然带上。
pub fn wrap_inject(pkg: &str, lib: &str) -> Result<()> {
    use prop_rs_android::resetprop::ResetProp;
    ensure!(std::path::Path::new(lib).exists(), "{lib} 不存在");
    prop_rs_android::sys_prop::init().context("初始化属性接口失败")?;
    let mut rp = ResetProp {
        skip_svc: false,
        persistent: true,
        persist_only: false,
        verbose: false,
        show_context: false,
        rebuild: false,
    };
    let name = format!("wrap.{pkg}");
    let value = format!("LD_PRELOAD={lib}");
    rp.set(&name, &value)
        .with_context(|| format!("设置 {name} 失败"))?;
    println!("已设置 {name}={value}");
    println!("宿主下次启动时生效（先结束宿主进程）");
    Ok(())
}

/// 取消 wrap 预加载
pub fn unwrap_inject(pkg: &str) -> Result<()> {
    use prop_rs_android::resetprop::ResetProp;
    prop_rs_android::sys_prop::init().context("初始化属性接口失败")?;
    let mut rp = ResetProp {
        skip_svc: false,
        persistent: true,
        persist_only: false,
        verbose: false,
        show_context: false,
        rebuild: false,
    };
    let name = format!("wrap.{pkg}");
    rp.delete(&name).ok();
    println!("已清除 {name}");
    Ok(())
}
