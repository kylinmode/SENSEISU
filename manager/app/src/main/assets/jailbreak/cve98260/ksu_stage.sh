#!/system/bin/sh
# CVE-2026-98260 提权后的 KernelSU 交接脚本（SenseiSU 版）
#
# 上游默认把 ksud 从管理器 APK 里解出来；SSU 的布局不同，这里按 SSU 的实际情况解析：
#   1) 优先用管理器自带的 libksud.so（随 APK 安装，路径稳定）
#   2) 再退回 /data/adb/ksud（已刷过 root 的设备会有）
#   3) 都没有就明确失败，不假装成功
OUT=/data/local/tmp/cve98260/stage.txt
mkdir -p "$(dirname "$OUT")" 2>/dev/null
: > "$OUT" 2>/dev/null
chmod 666 "$OUT" 2>/dev/null
log() { echo "$*" | tee -a "$OUT" 2>/dev/null; }

MGR_PKG=${MGR_PKG:-com.senseisu.ssu}
log "=== $(date) ==="
log "[id] $(id 2>&1 | head -1)"
log "[ctx] $(cat /proc/self/attr/current 2>/dev/null)"
log "[enforce] $(getenforce 2>/dev/null)"

# 已上锁设备上，厂商 guard 会拦截 ksud 的 execve，先卸掉
if [ "$(id -u)" = "0" ]; then
    for _m in oplus_secure_guard_new oplus_secure_guard; do
        [ -d "/sys/module/$_m" ] || continue
        rmmod "$_m" 2>/dev/null && log "[*] 已卸载 guard: $_m" || log "[!] guard 卸载失败: $_m"
    done
fi

# 找 ksud：先看管理器安装目录，再看 /data/adb
KSUD=""
APK_PATH=$(pm path "$MGR_PKG" 2>/dev/null | head -1 | sed 's/^package://')
if [ -n "$APK_PATH" ]; then
    APK_DIR=$(dirname "$APK_PATH")
    for c in "$APK_DIR/lib/arm64/libksud.so" "$APK_DIR/lib/arm64/libksud.so"; do
        [ -f "$c" ] && KSUD="$c" && break
    done
fi
[ -z "$KSUD" ] && [ -x /data/adb/ksud ] && KSUD=/data/adb/ksud
if [ -z "$KSUD" ]; then
    log "[fail] 找不到 ksud，无法 late-load"
    log "       已检查: 管理器 APK 的 lib/arm64、/data/adb/ksud"
    exit 1
fi
log "[*] ksud = $KSUD"

KMI=${KSU_KMI:-}
[ -z "$KMI" ] && log "[warn] 未提供 KMI，交给 ksud 自行推断"

if [ -n "$KMI" ]; then
    "$KSUD" late-load --kmi "$KMI" 2>&1 | tee -a "$OUT"
else
    "$KSUD" late-load 2>&1 | tee -a "$OUT"
fi
rc=$?
log "[done] ksud late-load rc=$rc"

if [ "$rc" -eq 0 ]; then
    log "[*] 内核模块已加载，拉起管理器"
    monkey -p "$MGR_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 \
        || am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$MGR_PKG" >/dev/null 2>&1
fi
exit "$rc"
