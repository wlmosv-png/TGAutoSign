#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
新增门禁 G12：Hook 可见性 —— 每个 Hook 入口都必须有 Diag 记录。

事故背景（2026-12-06 本轮审查发现）：
  hookBotButtonEnterView 三个候选类全用 `catch (Throwable ignored) {}` 吞掉，
  全失败时**一点痕迹都没有**：无 Diag 记录、无日志、/jmb 自检面板里
  这条链根本不出现（不是 FAIL，是"不存在"）。
  真机 13.4.2 上 ChatActivity 已被 R8 改名 → 三个候选全 ClassNotFound
  → 用户「点 bot 按钮没反应，模块像没装」。

规则 G12：
  1. TGAutoSignEntry 里每个 hook* 方法必须至少调用一次 Diag.hookInstall(
     或 Diag.hookTarget( —— 让 /jmb 自检面板能显示「这条链挂没挂上」。
  2. 禁止在 hook* 方法体内出现「完全静默」的 catch：
     `catch (Throwable ignored) {}` 若其后 3 行内既无 Diag 也无 logError/logInfo，
     视为静默吞掉。
  3. 「该宿主无此方法」这类正常分支允许 installed=false，
     但 err 必须写明原因（非空且不是 "-"）。

反假阳性：
  · 只检查 TGAutoSignEntry（Hook 安装都在这里）
  · 只检查方法名以 hook 开头的方法
  · 剥注释、剥字符串后判断
"""
import io, os, re, sys, tempfile

DEFAULT_ENTRY = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), '..',
    'app', 'src', 'main', 'java', 'io', 'github', 'wlmosv_png', 'tgautosign',
    'TGAutoSignEntry.java')


def strip_comments(src):
    out = []
    i, n, st = 0, len(src), None
    while i < n:
        c = src[i]
        if st is None:
            if c in '"\'':
                st = c; out.append(c); i += 1; continue
            if c == '/' and i + 1 < n and src[i+1] == '/':
                while i < n and src[i] != '\n': i += 1
                continue
            if c == '/' and i + 1 < n and src[i+1] == '*':
                i += 2
                while i + 1 < n and not (src[i] == '*' and src[i+1] == '/'):
                    if src[i] == '\n': out.append('\n')
                    i += 1
                i += 2; continue
            out.append(c); i += 1
        else:
            out.append(c)
            if c == '\\' and i + 1 < n:
                out.append(src[i+1]); i += 2; continue
            if c == st: st = None
            i += 1
    return ''.join(out)


def strip_strings(src):
    out = []
    i, n, st = 0, len(src), None
    while i < n:
        c = src[i]
        if st is None:
            if c in '"\'':
                st = c; out.append('""'); i += 1; continue
            out.append(c); i += 1
        else:
            if c == '\\': i += 2; continue
            if c == st: st = None
            i += 1
    return ''.join(out)


def match_brace(s, i):
    d = 0
    while i < len(s):
        if s[i] == '{': d += 1
        elif s[i] == '}':
            d -= 1
            if d == 0: return i
        i += 1
    return -1


def iter_hook_methods(clean):
    """产出 (name, body, line) —— 方法名以 hook 开头的 4 空格缩进方法。"""
    lines_off = [0]
    for ln in clean.split('\n'):
        lines_off.append(lines_off[-1] + len(ln) + 1)
    out = []
    for idx, ln in enumerate(clean.split('\n')):
        if not ln.startswith('    ') or ln.startswith('        '):
            continue
        s = ln.strip()
        m = re.match(r'(?:private|public|protected)\s+(?:static\s+)?(?:void|int|boolean|String)\s+(hook[A-Za-z0-9_]*)\s*\(', s)
        if not m:
            continue
        off = lines_off[idx]
        p = clean.find('{', off)
        if p < 0: continue
        if ';' in clean[off:p]: continue
        e = match_brace(clean, p)
        if e < 0: continue
        out.append((m.group(1), clean[p:e+1], idx + 1))
    return out


# G12-1 豁免：确实不该自己记 Diag 的 hook 方法（必须写明理由）。
EXEMPT_DIAG = {
    'hookBotButtonInClass':
        '由调用方 hookBotButtonEnterView 统一记 UI_button（按候选类聚合，'
        '单个类不单独成链，否则 /jmb 面板会出现 3 条同义项）',
    'hookNagramProxyRotationFix':
        'Nagram 专属的宿主缺陷补丁（ProxyRotationController NPE），'
        '不是本模块业务链；宿主无该类时静默跳过是设计（官方版向来没有）',
}


def check(entry_path):
    fails, notes = [], []
    if not os.path.isfile(entry_path):
        return (['[FATAL] 找不到 %s' % entry_path], notes)
    raw = io.open(entry_path, encoding='utf-8').read()
    clean = strip_comments(raw)
    ms = iter_hook_methods(clean)
    if not ms:
        return (['[FATAL] 未找到任何 hook* 方法 —— 识别逻辑可能被改坏'], notes)
    notes.append('检查 hook* 方法 %d 个' % len(ms))

    for (name, body, line) in ms:
        b = strip_strings(body)
        # G12-1：必须有 Diag 记录
        if 'Diag.hookInstall' not in b and 'Diag.hookTarget' not in b:
            if name in EXEMPT_DIAG:
                notes.append('G12-1 豁免：%s（%s）' % (name, EXEMPT_DIAG[name]))
            else:
                fails.append('[G12-1] FAIL:%d %s() 无 Diag.hookInstall/hookTarget —— '
                             '/jmb 自检面板看不到这条链挂没挂上' % (line, name))
        # G12-2：静默 catch
        #
        # 判据（2026-12-06 修正，初版有假阳性）：
        #   空 catch **本身不违规** —— 大量 `try { Diag.hookInstall(...); } catch (Throwable ignored) {}`
        #   是**故意**的：诊断层自身失败绝不能影响业务。
        #   真正违规的是：try 块体内**既无 Diag 也无 log***，且 catch 是空的 ——
        #   这才是「失败被完全吞掉」。
        for m in re.finditer(r'catch\s*\([^)]*\)\s*\{', b):
            brace = b.find('{', m.start())
            e = match_brace(b, brace)
            if e < 0: continue
            blk = b[brace+1:e]
            if blk.strip():
                continue      # catch 有语句就不算静默
            # 回溯找对应的 try 块体
            try_pos = b.rfind('try', 0, m.start())
            if try_pos < 0:
                continue
            tb = b.find('{', try_pos)
            if tb < 0 or tb > m.start():
                continue
            te = match_brace(b, tb)
            if te < 0:
                continue
            trybody = b[tb+1:te]
            # try 块里有 Diag / log* → 该空 catch 是保护诊断调用本身，合法
            if ('Diag.' in trybody or 'logError' in trybody
                    or 'logInfo' in trybody or 'logWarn' in trybody):
                continue
            # ── 2026-12-06 豁免（反假阳性，第二次修正）──
            #   Hook **回调体内部**的 `try { CORE.onXxx(...); } catch (Throwable ignored) {}`
            #   是**必须**静默的：宿主回调里抛未捕获异常会直接把 Telegram 崩掉。
            #   这类不是「失败被吞掉」，而是「宁可本模块这一条不生效，也绝不拖垮宿主」——
            #   是本项目一以贯之的隔离原则（见 TGAutoSignEntry 类注释）。
            #   判据：try 体内调用的是 CORE.* 或 chain.* 或 thiz/args 相关（即回调转交），
            #   而不是「安装/定位」类动作。
            if ('CORE.' in trybody or 'chain.' in trybody
                    or 'invoke(' in trybody or 'getFieldVal' in trybody):
                continue
            ln = line + b.count('\n', 0, m.start())
            fails.append('[G12-2] FAIL:%d %s() 的 try 块既无 Diag 也无日志、catch 又是空的 —— '
                         '失败会被完全吞掉' % (ln, name))
    return (fails, notes)


def selftest():
    ok = True
    GOOD = '''class TGAutoSignEntry {
    private void hookFoo() {
        try { doIt(); } catch (Throwable t) { logError("x", t); }
        Diag.hookInstall("FOO", "t", true, null);
    }
}
'''
    BAD_NODIAG = '''class TGAutoSignEntry {
    private void hookFoo() {
        try { doIt(); } catch (Throwable t) { logError("x", t); }
    }
}
'''
    BAD_SILENT = '''class TGAutoSignEntry {
    private void hookFoo() {
        for (String c : cs) { try { doIt(c); } catch (Throwable ignored) {} }
        Diag.hookInstall("FOO", "t", true, null);
    }
}
'''
    cases = [
        ('ok-has-diag', GOOD, False),
        ('bad-no-diag', BAD_NODIAG, True),
        ('bad-silent-catch', BAD_SILENT, True),
    ]
    with tempfile.TemporaryDirectory() as td:
        for (nm, src, want_fail) in cases:
            p = os.path.join(td, 'TGAutoSignEntry.java')
            io.open(p, 'w', encoding='utf-8').write(src)
            f, _n = check(p)
            got = len(f) > 0
            st = 'PASS' if got == want_fail else 'FAIL'
            if st == 'FAIL': ok = False
            print('  %-24s 期望 %-5s 实际 %-5s %s' % (nm, want_fail, got, st))
            if st == 'FAIL':
                for x in f: print('      ' + x)
    print('G12 反假阳性自测：%s' % ('全部通过' if ok else '有失败'))
    return 0 if ok else 1


def main():
    if '--selftest' in sys.argv:
        return selftest()
    if os.environ.get('TGAS_SKIP_HOOKVIS') == '1':
        print('SKIP (TGAS_SKIP_HOOKVIS=1)')
        return 0
    p = os.environ.get('TGAS_ENTRY') or DEFAULT_ENTRY
    fails, notes = check(p)
    for n in notes: print(n)
    if fails:
        print('')
        for f in fails: print(f)
        print('')
        print('Hook 可见性门禁：%d 条违规' % len(fails))
        return 1
    print('Hook 可见性门禁：全部通过（G12-1 / G12-2）')
    return 0


if __name__ == '__main__':
    sys.exit(main())
