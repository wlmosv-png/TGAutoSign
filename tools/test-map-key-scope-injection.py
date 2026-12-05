#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G13 注入回归：验证门禁真能抓到裸 id key。"""
import io, os, re, subprocess, sys, tempfile

SRC = "/data/local/tmp/eta/tgas-src"
CORE = os.path.join(SRC, "app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java")
GATE = os.path.join(SRC, "tools/check-map-key-scope.py")


def run_gate(path, gate=None):
    env = dict(os.environ)
    env["TGAS_CORE"] = path
    env.pop("TGAS_SKIP_MAPKEY", None)
    p = subprocess.run([sys.executable, gate or GATE], capture_output=True, text=True, env=env)
    out = p.stdout + p.stderr
    m = re.search(r"进程内集合 key 门禁：(\d+) 条违规", out)
    return p.returncode, out, (int(m.group(1)) if m else 0)


def main():
    base_rc, _o, base_n = run_gate(CORE)
    print("基线：违规 %d 条（退出码 %d）" % (base_n, base_rc))
    src = io.open(CORE, encoding="utf-8").read()
    results = []

    def case(name, mutate, expect_more=True):
        with tempfile.TemporaryDirectory() as td:
            new = mutate(src)
            assert new != src, "注入未生效：" + name
            p = os.path.join(td, "TGAutoSignCore.java")
            io.open(p, "w", encoding="utf-8").write(new)
            rc, out, n = run_gate(p)
            ok = (n > base_n) if expect_more else (n <= base_n)
            results.append((name, n - base_n, rc, ok))
            print("%-40s 增量 %+d  退出码 %d  %s" % (name, n - base_n, rc, "PASS" if ok else "FAIL"))

    # ① 把 wakeFired 的 key 改回裸 id
    def m1(t):
        return t.replace("wakeFired.add(prefix + id);", "wakeFired.add(id);", 1)
    case("①wakeFired 改回裸 id", m1)

    # ② 新增一个明显违规的集合用法
    def m2(t):
        return t.replace(
            "private final Set<String> wakeFired = cs();",
            "private final Set<String> wakeFired = cs();\n"
            "    private final Set<String> _probeBare = cs();\n"
            "    private void _probeBareUse(String someKey) { _probeBare.add(someKey); }", 1)
    case("②新增裸 key 集合", m2)

    # ③ 合规写法必须 PASS
    def m3(t):
        return t.replace(
            "private final Set<String> wakeFired = cs();",
            "private final Set<String> wakeFired = cs();\n"
            "    private final Set<String> _probeOk = cs();\n"
            "    private void _probeOkUse(String prefix, String id) { _probeOk.add(prefix + id); }", 1)
    case("③合规 prefix+id 写法", m3, expect_more=False)

    # ④ 门禁自身失效检测
    print()
    print("④ 门禁自身失效检测：")
    with tempfile.TemporaryDirectory() as td:
        g = io.open(GATE, encoding="utf-8").read()
        g2 = g.replace("    cols = find_string_collections(clean)",
                       "    cols = []   # [注入]\n    if False: cols = find_string_collections(clean)", 1)
        assert g2 != g
        gate2 = os.path.join(td, "gate_broken.py")
        io.open(gate2, "w", encoding="utf-8").write(g2)
        rc, out, n = run_gate(CORE, gate2)
        fatal = "[FATAL]" in out
        results.append(("④门禁规则被移除", 0, rc, fatal))
        print("%-40s 期望 FATAL  %s" % ("④门禁规则被移除", "PASS" if fatal else "FAIL"))

    print()
    passed = sum(1 for (_, _, _, ok) in results if ok)
    print("G13 注入回归：%d/%d 通过" % (passed, len(results)))
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
