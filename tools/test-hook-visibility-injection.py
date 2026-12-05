#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
G12 注入回归（2026-12-06）。

7 项中的第 7 项要求「移除门禁核心检查规则后，违规代码必须仍 FAIL」。
这里覆盖 G12 的三类：
  ① 移除 Diag 记录 → 必须 FAIL（G12-1）
  ② 加一个完全静默的 try/catch → 必须 FAIL（G12-2）
  ③ 破坏门禁的识别逻辑（找不到 hook* 方法）→ 必须 FATAL，不得静默通过

所有注入都在临时副本中执行，生产源码零改动。
"""
import io, os, re, subprocess, sys, tempfile

SRC = "/data/local/tmp/eta/tgas-src"
ENTRY = os.path.join(SRC, "app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignEntry.java")
GATE = os.path.join(SRC, "tools/check-hook-visibility.py")


def run_gate(path, gate=None):
    env = dict(os.environ)
    env["TGAS_ENTRY"] = path
    env.pop("TGAS_SKIP_HOOKVIS", None)
    p = subprocess.run([sys.executable, gate or GATE], capture_output=True, text=True, env=env)
    out = p.stdout + p.stderr
    m = re.search(r"Hook 可见性门禁：(\d+) 条违规", out)
    return p.returncode, out, (int(m.group(1)) if m else 0)


def main():
    base_rc, base_out, base_n = run_gate(ENTRY)
    print("基线：违规 %d 条（退出码 %d）" % (base_n, base_rc))
    src = io.open(ENTRY, encoding="utf-8").read()
    results = []

    def case(name, mutate, expect):
        with tempfile.TemporaryDirectory() as td:
            new = mutate(src)
            assert new != src, "注入未生效：" + name
            p = os.path.join(td, "TGAutoSignEntry.java")
            io.open(p, "w", encoding="utf-8").write(new)
            rc, out, n = run_gate(p)
            ok = (n > base_n) if expect == "more" else (rc != 0 and "[FATAL]" in out)
            results.append((name, n - base_n, rc, ok))
            print("%-40s 增量 %+d  退出码 %d  %s" % (name, n - base_n, rc, "PASS" if ok else "FAIL"))

    # ① 移除某个 hook 方法的 Diag 记录
    def m1(t):
        return t.replace(
            'try { Diag.hookInstall("UI_launch", "org.telegram.ui.LaunchActivity.onResume", true, null); }',
            '// [注入] Diag 已移除', 1)
    case("①移除 Diag 记录(G12-1)", m1, "more")

    # ② 加一个完全静默的 try/catch（无 Diag 无日志）
    def m2(t):
        return t.replace(
            'private void hookLaunchActivity() {',
            'private void hookLaunchActivity() {\n'
            '        try { int _probe = 1 / 0; } catch (Throwable ignored) {}', 1)
    case("②完全静默 catch(G12-2)", m2, "more")

    # ③ 破坏门禁识别逻辑 → 必须 FATAL
    print()
    print("③ 门禁自身失效检测：")
    with tempfile.TemporaryDirectory() as td:
        g = io.open(GATE, encoding="utf-8").read()
        g2 = g.replace(
            "    ms = iter_hook_methods(clean)",
            "    ms = []   # [注入] 强制空识别\n    if False: ms = iter_hook_methods(clean)", 1)
        assert g2 != g, "门禁注入未生效"
        gate2 = os.path.join(td, "gate_broken.py")
        io.open(gate2, "w", encoding="utf-8").write(g2)
        rc, out, n = run_gate(ENTRY, gate2)
        fatal = "[FATAL]" in out
        results.append(("③门禁规则被移除", 0, rc, fatal))
        print("%-40s 期望 FATAL  %s" % ("③门禁规则被移除", "PASS" if fatal else "FAIL"))

    print()
    passed = sum(1 for (_, _, _, ok) in results if ok)
    print("G12 注入回归：%d/%d 通过" % (passed, len(results)))
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
