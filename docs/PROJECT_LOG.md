# SenseiSU 项目过程档案

> 由工作区内的 git 历史、版本文件与产物逆向重建（2026-12-01）。这里是可核对的事实时间线，不含对话原文。

共 85 次提交，当前 `main` @ `d27c74e`，版本 `V1.0.2 / 10002 / driver 30257`。

## 2026-11-30

| 时间 | 提交 | 内容 |
|---|---|---|
| 00:29 | `a451d4d` | feat(host): fallback to scanning view text when WebView URL is unavailable |
| 00:38 | `37a0075` | fix(host): detect WebView subclasses (Via uses its own subclass) |
| 00:56 | `500b752` | feat: remove parasitic host feature; add anti-detection audit screen with one-tap hardening |
| 01:13 | `e5d1373` | fix(susfs): never hide /data/ssu; block writes when config unreadable; batch audit checks into one shell; equal-width cards |
| 01:23 | `fbc11fb` | fix(susfs): per-key writes with read guard (no more wipe on reopen) |
| 01:38 | `b25bc5a` | fix(susfs): drop sdcard import; auto-strip /data/ssu from hidden paths (self-protect) |
| 01:56 | `13503ad` | feat(susfs): keep config in app-private files dir (invisible to other apps, read by ksud as root) |
| 02:07 | `9d41dbf` | fix(susfs): migrate legacy /data/ssu config into app-private file; create default when missing |
| 02:16 | `7c130f8` | ui(susfs): show clear message when kernel SUSFS lacks hide_modules support |
| 02:31 | `1dcb7eb` | fix(susfs): try add/set/bare syntaxes for hide_modules across SUSFS versions |
| 02:50 | `fb57244` | feat: out-of-box default hardening (hide_modules/sus_path/mnts) so every user gets same result; audit runs as unprivileged uid |
| 03:05 | `f53fba7` | feat(susfs): re-apply config on boot_completed (sysfs rules need modules loaded) |
| 03:19 | `6fff8e0` | fix(audit): run checks as the app itself (root/shell are exempt from sus_path by design) |
| 03:35 | `7e67578` | chore: bump to v1.0.2 (code 10002, driver 30257) |
| 04:10 | `1ec72f1` | feat(ui): warn on home when kernel driver version mismatches manager expectation |
| 04:25 | `0350d3e` | chore: stop creating /data/ssu; migrate then delete legacy dirs; audit script via stdin; add residue cleanup button |
| 09:05 | `dd7aa7a` | fix(flash): bundle 30257 kernel modules in ksud; fix libksud.so path in flash screen |
| 19:27 | `d27c74e` | chore: drop stale host-injection references in scripts/docs; clean build artifacts |

## 2026-11-29

| 时间 | 提交 | 内容 |
|---|---|---|
| 11:24 | `054a3d5` | feat(susfs): module-name hiding via /proc/susfs_hide_modules + game stealth preset |
| 11:57 | `8a8fa6f` | feat(inject): kernel INJECT_LIB primitive + ksud inject command (parasitic host P1) |
| 12:05 | `3e089cd` | feat(inject): host library (scene detect + attach view) with NDK build script |
| 12:14 | `88ea79f` | fix(kernel): avoid -Wunused-result on copy_to_user in inject.c; add host inject UI |
| 12:20 | `6ba29d3` | fix(kernel): export inject handlers so dispatch links (check_symbol) |
| 12:27 | `34d192d` | fix(kernel): include linux/task_work.h for task_work_add/TWA_RESUME |
| 12:34 | `695b956` | fix(kernel): add asm/ptrace.h + task_stack.h for task_pt_regs on 5.10 |
| 12:57 | `aaaffb1` | ci: emulator test workflow (virtual device: CLI, pid/maps parsing, app launch) |
| 13:01 | `09d0d07` | ci: fix emulator workflow sdk setup (licenses + android-36 + ndk 29) |
| 13:03 | `934a6e4` | ci: use runner SDK instead of setup-android (sdkmanager tools fix) |
| 13:26 | `b0db1d5` | ci(emulator): use TCG software emulation, fetch released APK, verify launch |
| 13:49 | `d86dab9` | ci(emulator): resolve APK path from GITHUB_WORKSPACE |
| 14:09 | `699b59e` | ci(emulator): locate APK under /home/runner/work |
| 14:23 | `77da14d` | ci(emulator): download APK inside emulator script |
| 14:31 | `6c553b7` | ci(emulator): single-line commands (action runs each line separately) |
| 15:11 | `34caeb6` | feat(host): in-process root + Java panel (run commands, open manager) injected into host |
| 15:28 | `f7e69db` | feat(host): browser-only host list, WebView URL keyword gate |
| 15:54 | `98ae5b9` | feat(host): full-screen SSU clone panel (status/modules/commands) + browser alias fix |
| 16:19 | `f0bb541` | feat(host): power menu, ksud su grant, boot watcher for re-injection after uninstall |
| 16:36 | `cbb1023` | test: emulator UI smoke script + cli checks; expand browser package aliases |
| 16:50 | `7d29002` | ci: cli-checks verify artifact instead of executing android binary |
| 16:55 | `2f9ba7e` | test: handle system ANR dialog on slow TCG emulator |
| 17:11 | `db17db3` | test: bilingual taps, gpu off for screencap |
| 17:34 | `1ef2ffa` | ui: host/susfs entries always visible in settings; update ui smoke test |
| 18:01 | `e381283` | docs: hiding analysis; tests: emulator UI smoke passing |
| 18:12 | `bdf24cf` | ui: list any installed app that looks like a browser (fallback section) |
| 18:21 | `d2c2ed5` | fix(host): QUERY_ALL_PACKAGES + root-side package enumeration (Android 11+ visibility) |
| 18:40 | `196159a` | fix(host): default to wrap/LD_PRELOAD injection (no register hijack crash); add force-stop button |
| 18:52 | `b8c1178` | fix(host): stage assets to filesDir before copying to /data/ssu (assets are not real paths) |
| 19:00 | `8d681bf` | fix(host): delay JNI attach until JVM ready (fixes browser hang on splash); add unwrap button |
| 19:23 | `d960157` | fix(ksud): su grant needs non-empty selinux domain; make --lib optional for --unwrap |
| 19:32 | `9ca339c` | fix(host): resolve JNI symbol in constructor (avoid loader deadlock); add probe mode for hang bisect |
| 20:10 | `79d9508` | refactor(inject): drop kernel/wrap injection; use ptrace only (no props, no kernel change) |
| 22:31 | `5ac7793` | feat(inject): ptrace watcher auto re-injects on app restart and after reboot |

## 2026-11-27

| 时间 | 提交 | 内容 |
|---|---|---|
| 00:01 | `27a2fe3` | kernel: KSU_VERSION from kernel-version.txt (30001); drop git fallback=1 |
| 00:25 | `a9d1cd6` | ui: BA page headers, outlined bar icons, about card polish; bundle kos with KSU_VERSION 30001 |
| 02:18 | `d8d74b7` | ui: BA artwork, splash animation, persistent bar reserve, update check to own repo, ksud version sync |
| 02:24 | `93fe37c` | docs: document SUSFS support in LKM mode and link module repo |
| 02:29 | `5e2b946` | scripts: telegram notify helper (multi-channel) wired into release flow |
| 03:40 | `c2b9e0e` | fix: embed susfs kos for autoload, home shield entry opens settings, install banner rebrand, flash preparing hint |
| 03:44 | `fa66116` | scripts: retry telegram notify on flaky network |
| 08:00 | `e5f69df` | feat: native SUSFS panel (local conf file) with paths/uname/toggles; ksud susfs config subcommands |
| 09:46 | `4ebaf2e` | fix(panel): local conf is source of truth, per-change apply, feature gating, clap bool args |
| 12:48 | `0818406` | fix(panel): write full model instead of re-reading file, so toggles no longer wipe saved paths |
| 13:09 | `43f1d1a` | fix(susfs): store config in /data/ssu (outside hidden /data/adb), auto-migrate old file |
| 13:20 | `2bc948c` | fix(panel): auto-restore conf from /sdcard; block apply when model not loaded |

## 2026-11-26

| 时间 | 提交 | 内容 |
|---|---|---|
| 11:55 | `6375459` | SenseiSU 1.0.0 — KernelSU-Next based, Sensei UI |
| 13:11 | `e0061bc` | UI: old SSU app icon, remove launch animation, version name V1.0.1 |
| 14:34 | `7e5d335` | docs: bilingual project README, drop upstream website/risk/crowdin |
| 14:37 | `331e9ff` | docs: use project README |
| 17:35 | `f916d99` | ci: allow dispatching LKM build with SenseiSU signature pin |
| 18:20 | `a6ced40` | ui: About dialog — SenseiSU logo, upstream credits, project link |
| 18:30 | `5a14876` | ui: restore Sensei-style install page |
| 18:48 | `b5d70db` | ui: Sensei install shell over upstream logic + local flash (su) bar |
| 18:57 | `3a2684d` | fix: SenseiSU-prefixed log filenames; single install header with local flash bar |
| 19:08 | `79ccc10` | ui: install page with 修补文件/本机刷入 tabs (single header) |
| 19:13 | `2d0f1a5` | ui: remove launcher long-press shortcuts (superuser/modules/settings) |
| 19:27 | `8c056f0` | ui: install header uses status bar inset; centered pill tabs with flat touch effect |
| 19:40 | `538c34a` | ui: sliding pill tabs; add Sensei theme settings (mode/seed/background) |
| 19:59 | `e7566ea` | ui: drop custom background image feature from theme settings |
| 20:00 | `23870f0` | Revert "ui: drop custom background image feature from theme settings" |
| 20:23 | `715c16d` | ui: drop customization page; BakaSU-style floating bottom bar with labels |
| 20:35 | `e55f1b7` | theme round 1: mode/dynamic color/custom background(+blur), settings entry |
| 20:42 | `52928ad` | fix: move theme settings to its own destination, drop background wrapper that broke launch |
| 20:55 | `7c26644` | theme: BakaSU-style safe prefs loading; isolated fault-tolerant background layer |
| 22:52 | `b11c951` | brand: ksud patch log and output filename use SenseiSU |
| 23:23 | `4c5f17a` | ui: persistent bottom bar, explicit confirm-flash button, Chinese translations (55 strings) |

