#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
G11 注入回归（用户要求 7 项，全部在临时副本中执行，不污染生产源码）。

每一项：
  1) 复制真实 CORE 到临时目录
  2) 注入一处违规（或合法写法）
  3) 跑 G11
  4) 断言「是否检出」符合预期
  5) 删除临时文件

同时输出「相对基线的增量」——即注入后违规条数变化，
证明门禁对新增违规敏感，而不是靠历史存量凑数。
"""
import io, os, re, shutil, subprocess, sys, tempfile

SRC = "/data/local/tmp/eta/tgas-src"
CORE = os.path.join(SRC, "app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java")
GATE = os.path.join(SRC, "tools/check-account-isolation.py")


def run_gate(path):
    """返回 (returncode, 输出文本, 违规条数, 规则命中dict)"""
    env = dict(os.environ)
    env['TGAS_CORE'] = path
    env.pop('TGAS_SKIP_ACCT_ISOLATION', None)
    p = subprocess.run([sys.executable, GATE], capture_output=True, text=True, env=env)
    out = p.stdout + p.stderr
    m = re.search(r'账号配置隔离门禁：(\d+) 条违规', out)
    n = int(m.group(1)) if m else 0
    hits = {}
    for r in ('A', 'B', 'C', 'D', 'E'):
        mm = re.search(r'G11-%s=(\d+)' % r, out)
        hits[r] = int(mm.group(1)) if mm else 0
    return p.returncode, out, n, hits


def main():
    base_rc, base_out, base_n, base_hits = run_gate(CORE)
    print("基线：违规 %d 条  G11-A=%d B=%d C=%d"
          % (base_n, base_hits['A'], base_hits['B'], base_hits['C']))
    print()

    src = io.open(CORE, encoding="utf-8").read()
    results = []

    def case(name, mutate, expect_more, rule=None):
        """mutate(text) -> 新文本；expect_more=True 表示应比基线多报。"""
        with tempfile.TemporaryDirectory() as td:
            new = mutate(src)
            assert new != src, "注入未生效（文本未变化）：" + name
            p = os.path.join(td, "TGAutoSignCore.java")
            io.open(p, "w", encoding="utf-8").write(new)
            rc, out, n, hits = run_gate(p)
            delta = n - base_n
            if expect_more:
                ok = (rc != 0 and delta > 0)
                if rule:
                    ok = ok and hits.get(rule, 0) > base_hits.get(rule, 0)
            else:
                ok = (delta <= 0)
            results.append((name, delta, rc, ok, out))
            print("%-40s 增量 %+d  退出码 %d  %s"
                  % (name, delta, rc, "PASS" if ok else "FAIL"))
            return ok

    # ── ① 带 account 参数的方法里注入全局镜像读取 ──
    def m1(t):
        # 在 sendWake(Object peer, int account) 里注入 WINDOW 读取
        #   锚点用「按账号读唤醒命令」那一行（2026-12-06 整改后的稳定点）
        anchor = 'setFieldVal(req, "message", cfgStrOf(account, "wake_cmd", ""));'
        if anchor not in t:
            anchor = 'setFieldVal(req, "message", WAKE_CMD);'
        return t.replace(anchor, anchor + '\n        String _inj1 = WINDOW;', 1)
    case("①account 参数 + 全局镜像读取", m1, True, 'A')

    # ── ② 带 prefix 参数的方法里注入违规读取 ──
    def m2(t):
        return t.replace(
            'private boolean skipScheduling(String prefix, String id) {',
            'private boolean skipScheduling(String prefix, String id) {\n        String _inj2 = WAKE_CMD;',
            1)
    case("②prefix 参数 + 全局镜像读取", m2, True, 'A')

    # ── ③ 带 Ctx 参数的方法里注入违规读取 ──
    def m3(t):
        return t.replace(
            'final String _pfx = ctx.prefix;   // Ctx 已锁定账号前缀',
            'final String _pfx = ctx.prefix;   // Ctx 已锁定账号前缀\n        boolean _inj3 = TIMER_ENABLED;',
            1)
    case("③Ctx 参数 + 全局镜像读取", m3, True, 'A')

    # ── ④ 异步任务里注入 currentAccount() 身份漂移 ──
    def m4(t):
        # 在 armTask 的 Runnable 内注入
        return t.replace(
            'if (sweep) pendingSweepByAcc.remove(Integer.valueOf(ctx.account));',
            'int _inj4 = currentAccount();\n                    '
            'if (sweep) pendingSweepByAcc.remove(Integer.valueOf(ctx.account));',
            1)
    case("④异步任务 + currentAccount 漂移", m4, True, 'B')

    # ── ⑤ 合法 UI 当前账号读取 → 必须 PASS（增量 <= 0）──
    def m5(t):
        return t.replace(
            'private void showSettings(Activity act) {',
            'private void showSettings(Activity act) {\n        String _ok5 = WINDOW;',
            1)
    case("⑤合法 UI 当前账号读取", m5, False)

    # ── ⑥ 合法 cfgXxxOf(account, ...) → 必须 PASS ──
    def m6(t):
        return t.replace(
            'private void sendWake(Object peer, int account) throws Exception {',
            'private void sendWake(Object peer, int account) throws Exception {\n'
            '        String _ok6 = cfgStrOf(account, "wake_cmd", "");',
            1)
    case("⑥合法 cfgStrOf(account, ...)", m6, False)

    # ── ⑦ 移除门禁核心规则后，违规代码必须仍 FAIL ──
    #   做法：临时把 G11 脚本的「字段发现」改为返回空，验证它会 FATAL 而不是静默 PASS。
    print()
    print("⑦ 门禁自身失效检测：")
    with tempfile.TemporaryDirectory() as td:
        gate2 = os.path.join(td, "gate_broken.py")
        g = io.open(GATE, encoding="utf-8").read()
        # 把 discover_mirror_fields 改成恒返回空 dict
        g2 = g.replace(
            "    found = {}\n    for name, typ in declared.items():",
            "    found = {}\n    return (found, declared)   # [注入] 强制空发现\n"
            "    for name, typ in declared.items():", 1)
        assert g2 != g, "门禁注入未生效"
        io.open(gate2, "w", encoding="utf-8").write(g2)
        # 用违规源码跑
        p = os.path.join(td, "TGAutoSignCore.java")
        io.open(p, "w", encoding="utf-8").write(
            src.replace('setFieldVal(req, "message", WAKE_CMD);',
                        'setFieldVal(req, "message", WAKE_CMD);\n        String _x = WINDOW;', 1))
        env = dict(os.environ)
        env['TGAS_CORE'] = p
        r = subprocess.run([sys.executable, gate2], capture_output=True, text=True, env=env)
        out = r.stdout + r.stderr
        fatal = '[FATAL]' in out
        results.append(("⑦门禁规则被移除", 0, r.returncode, fatal, out))
        print("%-40s 期望 FATAL  %s" % ("⑦门禁规则被移除", "PASS" if fatal else "FAIL"))

    # ── ⑧ G11-D：注入「putCfg 写了但 reload 不装载」──
    def m8(t):
        # 在设置页 putCfg 里加一个 reload 不装载的键
        return t.replace(
            'putCfg(ed, "sound", SOUND_ON);',
            'putCfg(ed, "sound", SOUND_ON);\n                    putCfg(ed, "_audit_probe_key", 1);',
            1)
    case("⑧写而不装载(G11-D)", m8, True, 'D')

    # ── ⑨ G11-E：注入「无账号参数但只在账号上下文被调用」的读镜像方法 ──
    def m9(t):
        # 新增一个只被 sendSign 调用、无账号参数、读镜像字段的方法
        return t.replace(
            'private void sendWake(Object peer, int account) throws Exception {',
            'private String _probeE() { return WAKE_CMD; }\n'
            '    private void sendWake(Object peer, int account) throws Exception {\n'
            '        String _x9 = _probeE();',
            1)
    case("⑨隐式账号上下文(G11-E)", m9, True, 'E')

    # ── 汇总 ──
    print()
    passed = sum(1 for (_, _, _, ok, _) in results if ok)
    print("注入回归：%d/%d 通过" % (passed, len(results)))
    if passed != len(results):
        print()
        for (name, delta, rc, ok, out) in results:
            if not ok:
                print("=== 失败：%s ===" % name)
                print(out[:1500])
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
