#!/usr/bin/env bash
# 在（虚拟）设备上跑一遍 SSU 的界面流程，产出截图与 UI 文本清单
set -uo pipefail

OUT="${OUT:-/tmp/ui}"
mkdir -p "$OUT"

dump() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
}

# 在 UI 里找文字，返回中心坐标
find_xy() {
  python3 - "$1" "$OUT/ui.xml" <<'PY'
import sys, re
want = sys.argv[1]
try:
    xml = open(sys.argv[2], encoding="utf-8", errors="ignore").read()
except Exception:
    sys.exit(0)
best = None
for m in re.finditer(r'<node[^>]*>', xml):
    tag = m.group(0)
    tm = re.search(r'text="([^"]*)"', tag)
    if not tm or want not in tm.group(1):
        continue
    bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if not bm:
        continue
    x1, y1, x2, y2 = map(int, bm.groups())
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    if best is None or y1 < best[1]:
        best = (cx, cy, y1)
if best:
    print(best[0], best[1])
PY
}

# 依次尝试多个候选文本，命中一个就点
tap_any() {
  for t in "$@"; do
    if tap_text "$t"; then return 0; fi
  done
  return 1
}

tap_text() {
  dump
  local xy
  xy=$(find_xy "$1")
  if [ -z "$xy" ]; then
    echo "  ✗ 没找到「$1」"
    return 1
  fi
  # shellcheck disable=SC2086
  adb shell input tap $xy
  sleep 3
  echo "  ✓ 点击「$1」"
  return 0
}

shot() {
  adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null
  echo "  📷 $1.png"
}

texts() {
  dump
  python3 - "$OUT/ui.xml" <<'PY'
import sys, re
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
seen = []
for m in re.finditer(r'text="([^"]+)"', xml):
    t = m.group(1).strip()
    if t and t not in seen:
        seen.append(t)
print("  界面文本: " + " | ".join(seen[:40]))
PY
}

dismiss_anr() {
  for _ in 1 2 3; do
    dump
    if grep -q "isn't responding" "$OUT/ui.xml" 2>/dev/null; then
      echo "  ⚠ 系统 ANR 弹窗，点 Wait"
      tap_text "Wait" || true
      sleep 6
    else
      break
    fi
  done
}

echo "=== 启动应用 ==="
adb shell monkey -p com.senseisu.ssu -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 25
dismiss_anr
sleep 10
shot 01-home
texts

echo "=== 进入设置 ==="
dismiss_anr
tap_any "设置" "Settings" || true
dismiss_anr
shot 02-settings
texts

echo "=== SUSFS 面板 ==="
if tap_any "SUSFS 面板" "SUSFS"; then
  shot 03-susfs-panel
  texts
  # 试着点「导出诊断文件」
  tap_text "导出诊断" || true
  shot 04-susfs-diag
  adb shell input keyevent KEYCODE_BACK
  sleep 1
fi

echo "=== 寄生宿主 ==="
if tap_any "寄生宿主" "Host"; then
  shot 05-host
  texts
  if tap_text "选择宿主"; then
    shot 06-host-picker
    texts
    adb shell input keyevent KEYCODE_BACK
    sleep 1
  fi
  adb shell input keyevent KEYCODE_BACK
  sleep 1
fi

echo "=== 返回首页 ==="
tap_any "首页" "Home" || true
shot 07-home-again

echo "=== 结果 ==="
ls -l "$OUT" | tail -12
