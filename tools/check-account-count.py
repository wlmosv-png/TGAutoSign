#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""账号数口径一致性门禁（2026-12-01，用户反复报「数据显示错乱」驱动）。

## 为什么要这道

本模块有两个「账号数」概念，**语义完全不同**：

| 来源 | 含义 | 可靠性 |
|---|---|---|
| `accountSlots()` | 模块认的**真实槽位**（逐槽位 getCurrentUser() != null，且 prefs 有数据） | 权威 |
| `activatedAccounts()` | 宿主 `getActivatedAccountsCount()`，失败回退 prefs 最大索引 +1 | **可能虚高** |

真机事故（2026-11-30 用户日志）：
    账号: 账号22(acc21_) 目标: 0 · 槽位:[0, 1]
宿主报 22 个账号、实际只登录 2 个。任何用 `activatedAccounts()` 做**界面显示**的地方
都会显示错乱（「4 个账号」「22 个账号」），而点进去用 `accountSlots()` 又是对的
—— 同一页上下自相矛盾。

## 规则

R1  界面文案里的账号数（`Lang.tf("...{N} 个账号...")` 之类）必须用 `accountSlots()`。
    `activatedAccounts()` 只允许出现在：
      · 内部逻辑（扫描上界、钳制、循环边界）
      · **诊断/日志**（且必须与「真实槽位」并列显示，标明哪个是宿主报数）

R2  `accountSlots()` 的扫描上界不得直接吃 `activatedAccounts()` 而不钳制，
    否则宿主虚报时会把 0..21 全扫一遍（真机「越弄账号越多」的成因）。

退出码 0 = 通过；1 = FATAL。
"""
import io
import os
import re
import sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CORE = os.path.join(ROOT, "app", "src", "main", "java", "io", "github", "wlmosv_png", "tgautosign",
                    "TGAutoSignCore.java")

# 允许 activatedAccounts() 出现在这些「非显示」上下文里（行内含这些标记即豁免）
LOG_MARKERS = ("jlog", "logd(", "logw(", "logError", "append(", "addDiagRow", "jlogForce")

# 显示类调用：Lang.tf / setText / toast 里带账号数
DISPLAY_CALL = re.compile(r'(Lang\.tf\(|\.setText\(|toast\(|mkBtn\(|withIconText\()')

fatal = []


def main():
    if not os.path.isfile(CORE):
        print("FATAL: 找不到 %s" % CORE)
        return 1

    src = io.open(CORE, encoding="utf-8").read()
    lines = src.split("\n")

    # ── R1：显示类调用里不许直接出现 activatedAccounts() ──
    for i, line in enumerate(lines, 1):
        if "activatedAccounts()" not in line:
            continue
        stripped = line.strip()
        if stripped.startswith("//") or stripped.startswith("*"):
            continue
        # 豁免：日志/诊断行（同时出现的要标明宿主报数）
        if any(m in line for m in LOG_MARKERS):
            continue
        # 违规：出现在显示调用里
        if DISPLAY_CALL.search(line):
            fatal.append(
                "R1 line %d: 界面文案用了 activatedAccounts()（宿主报数，可能虚高）\n"
                "         %s\n"
                "         改用 Math.max(1, accountSlots().length)" % (i, stripped[:150]))

    # ── R2：accountSlots 的扫描上界必须钳制 ──
    # 找 scanAccountSlots 方法体
    m = re.search(r"private int\[\] scanAccountSlots\(\)\s*\{", src)
    if not m:
        fatal.append("R2: 找不到 scanAccountSlots() —— 结构变了，请同步更新本门禁")
    else:
        start = m.end()
        # 粗略取到下一个方法定义
        nxt = re.search(r"\n    /\*\*|\n    private [a-zA-Z]", src[start:])
        body = src[start:start + (nxt.start() if nxt else 8000)]
        # 每个 Math.max(...activatedAccounts()...) 都必须同时出现 Math.min(...ACCOUNT_SCAN_MAX)
        for mm in re.finditer(r"Math\.max\([^;\n]*activatedAccounts\(\)[^;\n]*\)", body):
            frag = mm.group(0)
            # 跳过注释里的历史说明（那些是「旧写法」的文字记录，不是真实代码）
            line_start = body.rfind("\n", 0, mm.start()) + 1
            line_txt = body[line_start:mm.end()].strip()
            if line_txt.startswith("//") or line_txt.startswith("*"):
                continue
            if "ACCOUNT_SCAN_MAX" not in frag and "Math.min" not in frag:
                fatal.append(
                    "R2: scanAccountSlots 里未钳制的上界：%s\n"
                    "    宿主虚报（真机见过 22）会扫出幽灵槽位 —— 加 Math.min(..., SignLogic.ACCOUNT_SCAN_MAX)" % frag)

    if fatal:
        print("账号数口径一致性检查：")
        for f in fatal:
            print("  FATAL " + f)
        print("FAIL")
        return 1

    print("账号数口径一致性检查：")
    print("  OK  R1 界面文案未直接使用 activatedAccounts()")
    print("  OK  R2 scanAccountSlots 的上界已钳制")
    print("PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
