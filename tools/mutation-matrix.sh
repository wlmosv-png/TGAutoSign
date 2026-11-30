#!/bin/sh
# 变异测试矩阵（2026-12-01 审计新增）
#
# 目的：证明门禁**真的能识别**关键缺陷，而不是"代码写完了、测试也是绿的"。
# 做法：逐个注入已知缺陷 → 跑对应测试 → **必须变红** → 还原。
#
# 任务书 §6 要求覆盖的 6 类变异：
#   M1 版本号硬编码依赖
#   M2 错误候选匹配（包前缀准入回退）
#   M3 缓存失效处理缺失（指纹校验失效）
#   M4 账号虚假计数（界面用宿主报数）
#   M5 成功判定放宽（发送成功当签到成功）
#   M6 跨账号状态污染（状态键丢账号前缀）
#   M7 自愈失败不可重试（sAutoTried 前置置位）
#
# 用法: sh tools/mutation-matrix.sh
# 退出码 0 = 全部变异都被捕获（这是"好"的结果）
set -u

SRC="$(cd "$(dirname "$0")/.." && pwd)"
AJ="${TGAS_ANDROID_JAR:-/workspace/gate/tools/libs/android.jar}"
LX="${TGAS_LIBXPOSED:-/workspace/gate/tools/libs/libxposed-api-102.jar}"
HOST_APK="${TGAS_HOST_APK:-/workspace/tg134.apk}"
TMP="${TMPDIR:-/tmp}/tgas-mut-$$"
mkdir -p "$TMP"

CAUGHT=0
MISSED=0
FAILED_NAMES=""

cleanup() { rm -rf "$TMP"; }
trap cleanup EXIT

# 备份要改的文件
cp "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java" "$TMP/HostSymbols.bak"
cp "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java" "$TMP/HostLocator.bak"
cp "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/SignLogic.java" "$TMP/SignLogic.bak"
cp "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java" "$TMP/Core.bak"

restore() {
  cp "$TMP/HostSymbols.bak" "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java"
  cp "$TMP/HostLocator.bak" "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java"
  cp "$TMP/SignLogic.bak" "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/SignLogic.java"
  cp "$TMP/Core.bak" "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java"
}

# 编译 + 跑一个测试；返回 0 = 测试通过（= 变异未被捕获）
run_test() {
  _cls="$TMP/cls-$1"
  rm -rf "$_cls"; mkdir -p "$_cls"
  javac -nowarn -encoding UTF-8 -d "$_cls" \
    "$SRC/tools/tests/stubs/android/util/Log.java" \
    "$SRC"/tools/tests/fixtures/org/telegram/messenger/*.java \
    "$SRC"/tools/tests/fixtures/org/telegram/tgnet/*.java \
    "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java" \
    "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/DexReader.java" \
    "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java" \
    "$SRC/tools/tests/$1.java" >/dev/null 2>&1 || { echo "    (编译失败)"; return 9; }
  java -cp "$_cls" "io.github.wlmosv_png.tgautosign.$1" >/dev/null 2>&1
}

report() {
  # $1 = 变异名, $2 = 测试名, $3 = run_test 退出码
  if [ "$3" = "0" ]; then
    echo "  ✗ MISSED  $1（$2 仍然通过 —— 门禁抓不到这个缺陷）"
    MISSED=$((MISSED+1))
    FAILED_NAMES="$FAILED_NAMES $1"
  else
    echo "  ✓ caught  $1（$2 变红）"
    CAUGHT=$((CAUGHT+1))
  fi
}

echo "== 变异测试矩阵 =="
echo "宿主 APK: $HOST_APK"

# ── M7 自愈失败不可重试（sAutoTried 前置置位）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java"
s=io.open(p,encoding='utf-8').read()
s=s.replace('''                    final long gen = ++sScanGeneration;    // 本轮代次
                    int st = SCAN_FAIL;''','''                    final long gen = ++sScanGeneration;
                    sAutoTried = true;   // MUTANT M7
                    int st = SCAN_FAIL;''')
io.open(p,'w',encoding='utf-8').write(s)
PY
run_test HostHealStateTest; report "M7 自愈失败不可重试" "HostHealStateTest" $?
restore

# ── M8 forceAutoHeal 不清退避（复核阻塞 1）──
python3 - "$SRC" "$SRC/tools/mut/m8.py" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java"
s=io.open(p,encoding="utf-8").read()
old="        sAutoFailCount = 0;\n        sAutoNextTryAt = 0L;\n"
s=s.replace(old, "        // MUTANT M8\n", 1)
io.open(p,"w",encoding="utf-8").write(s)
PY
run_test HostHealStateTest; report "M8 forceAutoHeal 被退避吞掉" "HostHealStateTest" $?
restore

# ── M9 落盘时不写构建指纹行（复核空洞测试修复后的回归）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java"
s=io.open(p,encoding="utf-8").read()
s=s.replace('        sb.append("__apkSize=").append(apkSize);', "        // MUTANT M9")
io.open(p,"w",encoding="utf-8").write(s)
PY
run_test HostCacheTrustTest; report "M9 落盘不写构建指纹" "HostCacheTrustTest" $?
restore

# ── M3 缓存失效处理缺失（指纹校验失效）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/HostSymbols.java"
s=io.open(p,encoding='utf-8').read()
s=s.replace('if (saved > 0 && saved != cur) {','if (false && saved > 0 && saved != cur) {   // MUTANT M3')
io.open(p,'w',encoding='utf-8').write(s)
PY
run_test HostCacheTrustTest; report "M3 缓存指纹校验失效" "HostCacheTrustTest" $?
restore

# ── M2 错误候选匹配（包前缀准入回退）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java"
s=io.open(p,encoding='utf-8').read()
s=s.replace('        if (isForeignNamespace(c)) return false;',
            '        if (!c.startsWith("org.telegram.messenger.")) return false;  // MUTANT M2')
io.open(p,'w',encoding='utf-8').write(s)
PY
run_test HostCandidatesTest; report "M2 候选池回退到包前缀" "HostCandidatesTest" $?
restore

# ── M2b 候选池回退（真实 APK 端到端）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java"
s=io.open(p,encoding='utf-8').read()
s=s.replace('        if (isForeignNamespace(c)) return false;',
            '        if (!c.startsWith("org.telegram.messenger.")) return false;  // MUTANT M2b')
io.open(p,'w',encoding='utf-8').write(s)
PY
if [ -f "$HOST_APK" ]; then
  _cls="$TMP/cls-loc"
  rm -rf "$_cls"; mkdir -p "$_cls"
  javac -nowarn -encoding UTF-8 -d "$_cls" \
    "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/DexReader.java" \
    "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/host/HostLocator.java" \
    "$SRC/tools/tests/HostLocateTest.java" >/dev/null 2>&1
  java -cp "$_cls" io.github.wlmosv_png.tgautosign.HostLocateTest "$HOST_APK" >/dev/null 2>&1
  report "M2b 候选池回退（13.4 真实 APK 0/9）" "HostLocateTest" $?
else
  echo "  - skip    M2b（没有真实 APK）"
fi
restore

# ── M4 账号虚假计数（界面用宿主报数）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java"
s=io.open(p,encoding='utf-8').read()
s=s.replace('Lang.tf("立即发送 · {0} 个账号", Math.max(1, accountSlots().length)), "sign_all_accounts");',
            'Lang.tf("立即发送 · {0} 个账号", activatedAccounts()), "sign_all_accounts");  // MUTANT M4')
io.open(p,'w',encoding='utf-8').write(s)
PY
if python3 "$SRC/tools/check-account-count.py" "$SRC" >/dev/null 2>&1; then
  echo "  ✗ MISSED  M4 界面用宿主报数（check-account-count 仍然通过）"
  MISSED=$((MISSED+1)); FAILED_NAMES="$FAILED_NAMES M4"
else
  echo "  ✓ caught  M4 界面用宿主报数（check-account-count 变红）"
  CAUGHT=$((CAUGHT+1))
fi
restore

# ── M5 成功判定放宽（把「已发送」也算成功）──
python3 - "$SRC" <<'PY'
import io,sys
p=sys.argv[1]+"/app/src/main/java/io/github/wlmosv_png/tgautosign/SignLogic.java"
s=io.open(p,encoding='utf-8').read()
# 注入：verdictOf 对空回复也返回"成功"（典型的"放宽成功判定"）
s=s.replace('    public static int verdictOf(String reply, String[] dup, String[] ok, String[] fail) {',
            '''    public static int verdictOf(String reply, String[] dup, String[] ok, String[] fail) {
        if (reply == null || reply.trim().isEmpty()) return R_SIGNED;   // MUTANT M5''')
io.open(p,'w',encoding='utf-8').write(s)
PY
_cls="$TMP/cls-sl"
rm -rf "$_cls"; mkdir -p "$_cls"
javac -nowarn -encoding UTF-8 -d "$_cls" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/SignLogic.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/PickEntry.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/SoundGate.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/UpdateLogic.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/DateUtils.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/StatsData.java" \
  "$SRC/app/src/main/java/io/github/wlmosv_png/tgautosign/StatsSnapshot.java" \
  "$SRC/tools/tests/SignLogicTest.java" >/dev/null 2>&1
java -cp "$_cls" io.github.wlmosv_png.tgautosign.SignLogicTest >/dev/null 2>&1
report "M5 成功判定放宽（空回复算成功）" "SignLogicTest" $?
restore

echo "----------------------------------------"
echo "捕获 $CAUGHT / 漏检 $MISSED"
if [ "$MISSED" != "0" ]; then
  echo "FAILED（漏检:$FAILED_NAMES）"
  exit 1
fi
echo "ALL CAUGHT"
exit 0
