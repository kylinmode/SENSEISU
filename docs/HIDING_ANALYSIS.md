# SSU 隐藏性分析（V1.0.1 LKM）

## 一、已隐藏 / 已规避的痕迹

| 痕迹 | 状态 | 实现 |
|---|---|---|
| `/proc/modules` 出现 `kernelsu` / `susfs_guard_lkm` | ✅ 已隐藏 | SUSFS `hide_modules` |
| `/sys/module/kernelsu` | ✅ ENOENT | 同上（sus_path 自保护） |
| `/proc/kallsyms` 里的 ksu/susfs 符号 | ✅ 已过滤 | SUSFS `HIDE_KSU_SUSFS_SYMBOLS` |
| 模块挂载点（`/proc/mounts`、`mountinfo`） | ✅ 已卸载/隐藏 | 驱动 kernel_umount + SUSFS sus_mount |
| 非 root 进程可见的挂载 | ✅ 已隐藏 | `hide_sus_mnts_for_non_su_procs` |
| SELinux 规则改动痕迹 | ✅ 已处理 | `selinux_hide` + `avc_spoof` |
| `su` 进程 | ✅ 不存在 | sucompat 直接提权，不 fork su |
| 管理器包名可被检测 | ⚠️ 部分 | 可改包名；注入模式下宿主是普通浏览器 |
| 指定路径（如 `/data/adb/modules`） | ✅ 可隐藏 | SUSFS sus_path（需手动配置） |
| 内核 uname 字符串 | ✅ 可伪装 | SUSFS SPOOF_UNAME |
| `/proc/cmdline` 解锁标记 | ✅ 可伪装 | SUSFS SPOOF_CMDLINE |

## 二、仍然可能被检测到的点

| 检测点 | 可能性 | 说明 / 可缓解手段 |
|---|---|---|
| **进程内存里的注入 so** | 高 | 宿主 `/proc/pid/maps` 能看到 `libssu_host.so`（虽在 memfd 前有落盘副本）→ 可改为 memfd 加载 |
| **注入产生的线程** | 中 | 每 500ms 轮询线程，`/proc/pid/task` 数量异常；可降频、合并到已有线程 |
| **宿主内存中的 Java 类** | 中 | `DexClassLoader` 加载的 `ssu.host.Panel` 类可见于堆转储 |
| **allowlist 文件** | 中 | `/data/adb/ksu/allowlist` 存在；路径可被 sus_path 隐藏 |
| **`/data/ssu/` 目录** | 中 | `libssu_host.so` / `hostui.apk` / `host.conf` 明文存放；可加密或改隐藏路径 |
| **CPU 占用曲线** | 中 | 500ms 轮询 + WebView 遍历；可改为事件驱动 |
| **`ro.debuggable` / 内核命令行** | 低-中 | 已可用 SUSFS 伪装 |
| **设备完整性（Play Integrity）** | 高 | 硬件级证明，root 隐藏无法解决；需 keybox 或放弃强完整性 |
| **画面内容差异** | 高 | 分身面板覆盖在网页上，截图/AI 比对可发现 |
| **无障碍/输入注入痕迹** | 低 | 我们不用无障碍，此项风险低 |
| **文件系统时间戳异常** | 低 | `/data/ssu` 新建时间与设备生命周期不符 |
| **SELinux 域（ksu）** | 低 | 已用 selinux_hide 处理；但 `getcon` 在 root 进程仍可见 |

## 三、按「可被检测成本」排序

1. **硬件级完整性（TEE）** — 无法用隐藏解决
2. **画面比对** — 分身 UI 与原生页面不同
3. **进程内存/线程特征** — 需要更底层手段（memfd、线程复用）
4. **文件痕迹（/data/ssu）** — 可被 sus_path 隐藏
5. **allowlist** — 可被 sus_path 隐藏
6. **模块/符号/挂载** — 已全部处理

## 四、结论

- 对**常规 root 检测**（su、mount、modules、kallsyms、SELinux 改动）：已覆盖。
- 对**注入类检测**（maps、线程、堆、文件）：部分覆盖，需 memfd + 路径隐藏。
- 对**硬件完整性 / 画面 AI 比对**：技术上无法隐藏，只能换设备或不用。
