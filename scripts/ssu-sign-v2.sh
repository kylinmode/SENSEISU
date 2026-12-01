#!/bin/bash
# 重签 APK，强制只使用 v2 签名。
#
# 为什么必须这样：
# 驱动的 check_v2_signature() 遍历 APK Signing Block，只认 v2（0x7109871a）
# 和 verity padding（0x42726577）。apksigner 默认会同时写入 v3（0xf05368c0），
# 驱动读到 v3 会 goto invalid，把前面 v2 校验通过的结果一并作废 —— 表现为
# 日志里 sha256 明明一致，is_manager 却是 0，管理器永远不被认证。
#
# 用法:
#   scripts/ssu-sign-v2.sh <input.apk> [output.apk]
# 环境变量:
#   KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD
#   或在项目根目录放 ssu.env 提供
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$ROOT/ssu.env" ] && set -a && . "$ROOT/ssu.env" && set +a

IN="${1:?用法: ssu-sign-v2.sh <input.apk> [output.apk]}"
OUT="${2:-${IN%.apk}-v2.apk}"

: "${KEYSTORE_FILE:=$ROOT/ssu.jks}"
: "${KEY_ALIAS:=ssu}"

APKSIGNER=""
for c in "${APKSIGNER:-}" \
         "$(command -v apksigner || true)" \
         "${ANDROID_HOME:-}/build-tools/37.0.0/apksigner" \
         "${ANDROID_HOME:-}/build-tools/35.0.0/apksigner" \
         /opt/android-sdk/build-tools/37.0.0/apksigner; do
    [ -n "$c" ] && [ -x "$c" ] && APKSIGNER="$c" && break
done
[ -z "$APKSIGNER" ] && { echo "找不到 apksigner" >&2; exit 1; }

"$APKSIGNER" sign \
    --ks "$KEYSTORE_FILE" \
    --ks-pass "pass:${KEYSTORE_PASSWORD}" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:${KEY_PASSWORD}" \
    --v1-signing-enabled false \
    --v2-signing-enabled true \
    --v3-signing-enabled false \
    --out "$OUT" "$IN"

echo "--- 校验 ---"
"$APKSIGNER" verify --verbose "$OUT" | head -5

# 确认签名块里只有 v2 和 verity padding，没有 v3
python3 - "$OUT" <<'PY'
import sys, struct
p = sys.argv[1]
d = open(p, 'rb').read()
i = d.rfind(b'PK\x05\x06')
cd_off = struct.unpack('<II', d[i+12:i+20])[1]
m = d.rfind(b'APK Sig Block 42', 0, cd_off)
size = struct.unpack('<Q', d[m-8:m])[0]
pos = m + 8 - size + 8
ids = []
while pos < m - 8:
    ln = struct.unpack('<Q', d[pos:pos+8])[0]; pos += 8
    ids.append(struct.unpack('<I', d[pos:pos+4])[0])
    if ln < 4: break
    pos += ln
names = {0x7109871a: 'v2', 0xf05368c0: 'v3', 0x42726577: 'padding', 0x1b93ad61: 'stamp'}
got = [names.get(x, hex(x)) for x in ids]
print("签名块:", got)
bad = [x for x in ids if x not in (0x7109871a, 0x42726577)]
if bad:
    print("失败: 含有驱动不认识或会拒绝的块:", bad)
    sys.exit(1)
print("OK: 只含 v2 + padding，驱动可校验")
PY

echo "输出: $OUT"
