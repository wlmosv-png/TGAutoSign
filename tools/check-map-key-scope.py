#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
新增门禁 G13：进程内 Map/Set 的 key 必须含账号维度。

事故来源（2026-12-06 两轮审查共发现 4 处）：
  · signEnterAt / signEnterCount（递归熔断）用裸 id → 跨账号误熔断
  · selfCbKey 的账号维度修复从未生效（死代码）
  · wakeFired 用裸 id → 同 bot 跨账号互相挡住前置命令
  · seenSignals key 用 "did|text" → 同 bot 跨账号去重失效

判据（保守，只报高置信度）：
  扫描 TGAutoSignCore 里所有 `private final Set<String>` / `Map<String, ...>` 字段，
  找它的 `.add(x)` / `.put(x,` / `.contains(x)` / `.get(x)` / `.remove(x)` 调用，
  若实参表达式**只由**「裸 id / 裸 did / 纯文本」构成、且**不含** prefix / account
  相关标识，则报 G13。

  允许的写法（不报）：
    · 实参里出现 prefix / pfx / account / acc / fPrefix / _pfx
    · 实参是 `accountPrefix(...)` 调用
    · 实参是 `String.valueOf(...)` 包裹的复合表达式（无法静态判定时放行）
    · 字段在 EXEMPT_SETS 白名单里（必须注明理由）

  注意：本规则**不做数据流分析**，只看调用点的实参文本 ——
  所以它只能抓「明显的裸 id」，抓不到「经过多层传递后丢失账号」的情况。
  这个边界必须写在报告里，不能冒充完备。
"""
import io, os, re, sys, tempfile

DEFAULT_CORE = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), '..',
    'app', 'src', 'main', 'java', 'io', 'github', 'wlmosv_png', 'tgautosign',
    'TGAutoSignCore.java')

# 白名单：确实不需要账号维度的进程内集合（必须写明理由）
EXEMPT_SETS = {
    'HOOKED_METHODS': 'Hook 方法签名全局唯一，与账号无关（一个方法只挂一次）',
    'BUILTIN_TARGETS': '内置目标模板，静态常量表',
    'nameCache': 'did → 显示名；同一 bot 在不同账号名字相同，无需分账号',
    'panelLive': 'did → 面板缓存；面板内容来自 bot 本身，与账号无关',
    'panelHitBusy': 'did → 防重入；did 全局唯一，短窗口内不会跨账号撞车',
    'toastAt': 'toast 去重按 key 文案，UI 层',
    'toastRecent': 'toast 去重按已翻译文案，UI 层',
    'GLOBAL_KEYS': '静态常量表',
    'KEEP_ON_CLEAR': '静态常量表',
    'FIELD_CACHE': '纯反射缓存（类名 → Field），与账号无关',
    'waitingPanel': 'key 已改为 prefix+id；遍历时的 sk 本身含账号（G13 误报）',
    'waitingPanelDeadline': '同上，与 waitingPanel 同 key',
}

ACCOUNT_TOKENS = ('prefix', 'pfx', 'account', 'acc', 'fPrefix', '_pfx', 'accPrefix',
                  'accountPrefix', 'hookAccount')

# 已知「返回值已含账号维度」的函数（方法调用形式才放行）。
# 2026-12-06：初版把所有方法调用都放行，导致 `wakeFired.add(id)`（id 来自
#   entryId(entry)）漏检 —— entryId 返回的是裸 id，不含账号。
#   现在只放行明确带账号语义的函数。
ACCOUNT_KEY_FUNCS = ('selfCbKey', 'accountPrefix', 'cfgStrOf', 'cfgBoolOf', 'cfgIntOf')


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


def match_paren(s, i):
    d = 0
    while i < len(s):
        if s[i] == '(': d += 1
        elif s[i] == ')':
            d -= 1
            if d == 0: return i
        i += 1
    return -1


FIELD_RE = re.compile(
    r'^\s{4}private\s+(?:static\s+)?final\s+'
    r'(?:java\.util\.)?(?:concurrent\.)?(?:Set|Map|ConcurrentHashMap|HashMap|HashSet)'
    r'\s*<\s*String\s*,[^>]*>\s*(\w+)|'
    r'^\s{4}private\s+(?:static\s+)?final\s+'
    r'(?:java\.util\.)?(?:concurrent\.)?(?:Set|Map|ConcurrentHashMap|HashMap|HashSet)'
    r'\s*<\s*String\s*>\s*(\w+)')


def find_string_collections(clean):
    """返回 [(fieldName, line)] —— 只收 key 为 String 的集合。"""
    out = []
    for idx, ln in enumerate(clean.split('\n')):
        m = FIELD_RE.match(ln)
        if not m:
            continue
        name = m.group(1) or m.group(2)
        if name:
            out.append((name, idx + 1))
    return out


def _key_has_account(clean, expr, at, depth=0):
    """判断一个 key 表达式是否含账号维度（含简单变量追踪）。"""
    if expr is None:
        return True
    e = expr.strip()
    if not e:
        return True
    # ① 直接含账号标识
    low = e.lower()
    if any(t.lower() in low for t in ACCOUNT_TOKENS):
        return True
    # ② 纯字面量 → 常量 key，与账号无关
    if e.startswith('"') and e.endswith('"'):
        return True
    # ③ 方法调用形式：只有**已知带账号语义**的函数才放行
    mc = re.match(r'^([A-Za-z_$][\w$]*)\s*\(', e)
    if mc:
        fn = mc.group(1)
        if any(f.lower() in fn.lower() for f in ACCOUNT_KEY_FUNCS):
            return True
        # entryId / String.valueOf 等返回裸 id 的 → 继续往下判（可能违规）
        if fn in ('String', 'valueOf'):
            return True
        return False
    if '.getKey()' in e or '.getValue()' in e:
        return True
    # ④ 复合表达式（多个 +）→ 放行，避免误报
    if e.count('+') > 1:
        return True
    if 'String.valueOf' in e or '.format(' in e:
        return True
    # ⑤ 简单标识符 → 向前找最近赋值，递归判断
    if re.match(r'^[A-Za-z_$][\w$]*$', e) and depth < 3:
        pat = re.compile(r'(?<![\w.])' + re.escape(e) + r'\s*=(?!=)')
        best = None
        for am in pat.finditer(clean):
            if am.start() > at:
                break
            best = am
        if best is not None:
            # 取该行 '=' 右侧到 ';' 的文本
            rhs_start = clean.find('=', best.start()) + 1
            semi = clean.find(';', rhs_start)
            if semi < 0:
                semi = min(len(clean), rhs_start + 200)
            rhs = clean[rhs_start:semi].strip()
            return _key_has_account(clean, rhs, best.start(), depth + 1)
    # ⑥ 简单标识符但找不到赋值 → 它是方法参数或外部变量，**可疑**
    #   （真实的合规写法都有赋值，如 key = prefix + id）
    if re.match(r'^[A-Za-z_$][\w$]*$', e):
        return False
    # ⑦ 其它复杂形态判不出 → 放行（宁可漏报，不制造噪音）
    return True


def check(core_path):
    fails, notes = [], []
    if not os.path.isfile(core_path):
        return (['[FATAL] 找不到 %s' % core_path], notes)
    raw = io.open(core_path, encoding='utf-8').read()
    clean = strip_comments(raw)
    cols = find_string_collections(clean)
    if not cols:
        return (['[FATAL] 未发现任何 String 集合 —— 识别逻辑可能被改坏'], notes)
    notes.append('检查 String 集合 %d 个' % len(cols))

    for (name, decl_line) in cols:
        if name in EXEMPT_SETS:
            notes.append('G13 豁免：%s（%s）' % (name, EXEMPT_SETS[name]))
            continue
        # 找所有 name.method( 的调用
        pat = re.compile(r'(?<![\w.])' + re.escape(name) + r'\s*\.\s*(add|put|contains|get|remove)\s*\(')
        hits = 0
        for m in pat.finditer(clean):
            op = m.group(1)
            p = clean.find('(', m.start())
            q = match_paren(clean, p)
            if q < 0:
                continue
            args = clean[p+1:q]
            # put(k, v) 只看第一个参数
            if op == 'put':
                args = args.split(',')[0]
            arg = args.strip()
            if not arg:
                continue
            if _key_has_account(clean, arg, m.start(), depth=0):
                continue
            ln = clean.count('\n', 0, m.start()) + 1
            fails.append('[G13] FAIL:%d 集合 %s.%s(%s) 的 key 不含账号维度 '
                         '（同一 bot 在两个账号会撞 key）' % (ln, name, op, arg[:40]))
            hits += 1
            if hits >= 6:
                break
    return (fails, notes)


def selftest():
    ok = True
    GOOD = '''class TGAutoSignCore {
    private final Set<String> wakeFired = cs();
    private final Map<String, Long> signEnterAt = new HashMap<String, Long>();
    private void a(String prefix, String id) {
        wakeFired.add(prefix + id);
        signEnterAt.put(prefix + id, 1L);
    }
}
'''
    BAD = '''class TGAutoSignCore {
    private final Set<String> wakeFired = cs();
    private void a(String prefix, String id) {
        wakeFired.add(id);
    }
}
'''
    cases = [
        ('ok-account-key', GOOD, False),
        ('bad-bare-id', BAD, True),
    ]
    with tempfile.TemporaryDirectory() as td:
        for (nm, src, want_fail) in cases:
            p = os.path.join(td, 'TGAutoSignCore.java')
            io.open(p, 'w', encoding='utf-8').write(src)
            f, _n = check(p)
            got = len(f) > 0
            st = 'PASS' if got == want_fail else 'FAIL'
            if st == 'FAIL': ok = False
            print('  %-24s 期望 %-5s 实际 %-5s %s' % (nm, want_fail, got, st))
            if st == 'FAIL':
                for x in f: print('      ' + x)
    print('G13 反假阳性自测：%s' % ('全部通过' if ok else '有失败'))
    return 0 if ok else 1


def main():
    if '--selftest' in sys.argv:
        return selftest()
    if os.environ.get('TGAS_SKIP_MAPKEY') == '1':
        print('SKIP (TGAS_SKIP_MAPKEY=1)')
        return 0
    p = os.environ.get('TGAS_CORE') or DEFAULT_CORE
    fails, notes = check(p)
    for n in notes: print(n)
    if fails:
        print('')
        for f in fails: print(f)
        print('')
        print('进程内集合 key 门禁：%d 条违规' % len(fails))
        return 1
    print('进程内集合 key 门禁：全部通过（G13）')
    return 0


if __name__ == '__main__':
    sys.exit(main())
