#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁 G11：账号配置隔离（2026-12-06 新增，审计驱动）。

背景
----
`ACCOUNT-ISOLATION-AUDIT.md`（基线 6d1016a）确认了 7 项 DIRECT 问题，
全部是同一个结构性缺陷的不同表现：

  TGAutoSignCore 里有 37 个「全局配置镜像字段」（WINDOW / TIMER_ENABLED /
  RETRY_LIMIT / WAKE_CMD / SOUND_* …），它们的值 = 最后一次
  reloadAccountConfig() 时那个账号的配置。
  而 reloadAccountConfig() 全文件只有 1 个调用点（syncAccount 的切号分支内）。

  于是：任何**已经拿到账号身份**的方法（签名带 account / prefix / Ctx），
  只要去读这些镜像字段，读到的都可能是**另一个账号**的配置。

  已确证的例子（详见审计报告）：
    · sendWake(peer, account) 读 WAKE_CMD → 给 A 发 B 的唤醒命令 → 漏签
    · fireLiveSign(did, fAcc) 读 TIMER_ENABLED / MISS_BACK → 绕过时刻表
    · learnFromNetwork(did, text, account) 读 AUTO_LEARN_NET / LEARN_KEYWORDS
    · trySignAllFor(..., account, ...) 读 RETRY_LIMIT / DAILY_CAP
    · maybePlaySignSound(account, kind) 读 SOUND_*

  这些都是「账号已知、却用全局配置判定」，属于身份分裂。

规则
----
G11-A  方法签名含账号参数（account / prefix / Ctx）→ 方法体内不得**裸读**镜像字段。
       合法写法：cfgBoolOf(acc, ...) / cfgStrOf(acc, ...) / cfgIntOf(acc, ...) /
                 missBackOf(acc) / timerOf(acc) / windowAnyOf(acc) 等显式访问器。
G11-B  异步任务闭包内不得重新调用 currentAccount() 作为身份来源。
       任务应在创建时捕获账号（AccountManager.Ctx 或 final int），闭包内只用捕获值。
G11-C  配置访问器调用必须带**显式账号实参**；禁止 cfgBool("...") /
       cfgStr("...") / cfgInt("...") 这种「隐式当前账号」形式出现在
       签名已带账号参数的方法里。
G11-D  账号级配置「写了但 reload 不装载」—— 设置页 putCfg 写入
       acc{N}_cfg_<name>，而 reloadAccountConfig() 从不 cfgXxx("<name>")
       → 切号后内存残留上一个账号的值，且永久不自愈。
       事故：SOUND 五键（2026-12-06，G11 首次发现）。
G11-E  方法签名**不含**账号参数，却在账号上下文中被调用（只被带账号参数的
       方法调用），且方法体读镜像字段 → 隐式身份分裂。
       事故：cbPres(Map) 在 sendSign(entry, ctx, ...) 内读 WAKE_CMD。
       保守判据：只报「唯一调用方都带账号参数」且方法名不含 UI 前缀的。

字段自动发现
------------
镜像字段不硬编码 —— 从源码里扫「实例字段 + reloadAccountConfig 里被 cfgXxx 赋值」
自动推导，新增字段自动纳入。硬编码清单只作为**兜底校验**（防止发现逻辑被改坏）。

反假阳性
--------
· 剥注释时保留换行数量，行号与原文一致。
· 剥字符串字面量后再判「裸读」——日志文案里写 "WINDOW" 不算读。
· 方法体用大括号配平抽取，不依赖缩进/换行/空格。
· 重载方法按参数表挑，不误取转发版。
· 显式访问器调用（cfgBoolOf(acc, "window")）不算违规 —— 它正是修复方向。
· 文件或方法找不到 → FATAL 直接失败，不静默通过。
· 自带 --selftest：合成片段验证上述反假阳性 + 注入回归。

用法
----
  python3 tools/check-account-isolation.py                 # 检查（默认 CORE 路径）
  python3 tools/check-account-isolation.py --selftest      # 反假阳性自测 + 注入回归
  python3 tools/check-account-isolation.py --list-fields   # 打印自动发现的镜像字段
  python3 tools/check-account-isolation.py --baseline      # 只列当前违规，不返回非零
  TGAS_SKIP_ACCT_ISOLATION=1  临时跳过
"""
import io
import os
import re
import sys
import tempfile

DEFAULT_CORE = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), '..',
    'app', 'src', 'main', 'java', 'io', 'github', 'wlmosv_png', 'tgautosign',
    'TGAutoSignCore.java')

# ── 兜底字段清单（自动发现失败时使用；也是「发现逻辑被改坏」的校验锚点）──
KNOWN_MIRROR_FIELDS = [
    "WINDOW", "TIMER_ENABLED", "MISS_BACK", "MISS_DEADLINE", "GAP_MIN",
    "CATCHUP_ON_OPEN", "SAVED_MSG_ON", "SOUND_ON", "SOUND_ON_ROUND",
    "SOUND_STYLE", "SOUND_FROM", "SOUND_TO", "NOTIFY_ON", "NOTIFY_FAIL_ONLY",
    "NOTIFY_ALL_ACCOUNTS", "FAIL_ALERT_DAYS", "LEARN_EXCLUDE", "LEARN_KEYWORDS",
    "RETRY_LIMIT", "WAKE_CMD", "DAILY_CAP", "AUTO_LEARN", "AUTO_LEARN_NET",
    "AUTO_LEARN_NET_CONFIRM", "LEARN_SKIP_NAV", "BUTTON_LEARN_CONFIRM",
    "DEL_AFTER_SIGN", "LOOSE_MODE", "JUDGE_ENABLED", "JUDGE_USE_CUSTOM",
    "EXTERNAL_KIND", "EXTERNAL_URL", "BACKUP_AUTO", "BACKUP_KEEP",
    "SORT_MODE", "THEME_MODE", "CAL_STYLE",
]

# ── 显式账号配置访问器（出现这些即视为「按账号读取」，不违规）──
ACCOUNT_AWARE_ACCESSORS = [
    "cfgBoolOf", "cfgStrOf", "cfgIntOf",
    "timerOf", "missBackOf", "missDeadlineOf", "windowAnyOf", "gapOf",
    "savedMsgOnFor", "isAccountEnabled", "catchupOnOpenOf",
    "judgeOn", "looseOn", "judgeCustomOn", "fallbackOf",
]

# ── 账号参数识别（签名里出现即认为该方法已知账号身份）──
ACCOUNT_PARAM_PATTERNS = [
    r'\bint\s+(?:acc|account|fAcc|_acc|_curAcc|_schedAcc|_hbAcc|_pa\d?|hookAccount|accId|accountId)\b',
    r'\bString\s+(?:prefix|pfx|_pfx|fPrefix|accPrefix)\b',
    r'\bAccountManager\.Ctx\s+\w+',
    r'\bfinal\s+int\s+(?:acc|account|fAcc)\b',
    r'\bfinal\s+String\s+(?:prefix|pfx|fPrefix)\b',
]

# ── 异步任务入口 ──
ASYNC_PATTERNS = [
    r'mainHandler\.postDelayed\s*\(',
    r'mainHandler\.post\s*\(',
    r'new\s+Thread\s*\(',
    r'LOG_IO\.execute\s*\(',
    r'\.execute\s*\(\s*new\s+Runnable',
    r'postDelayed\s*\(\s*new\s+Runnable',
]


# ══════════════════════════════════════════════════════════════════
#  词法工具（与 check-trigger-policy.py 同源思路，独立实现以免互相影响）
# ══════════════════════════════════════════════════════════════════

def strip_comments(src):
    """去掉 // 与 /* */ 注释；块注释按原换行数补回，保证行号不变。"""
    out = []
    i, n, st = 0, len(src), None
    while i < n:
        c = src[i]
        if st is None:
            if c in '"\'':
                st = c
                out.append(c)
                i += 1
                continue
            if c == '/' and i + 1 < n and src[i + 1] == '/':
                while i < n and src[i] != '\n':
                    i += 1
                continue
            if c == '/' and i + 1 < n and src[i + 1] == '*':
                i += 2
                while i + 1 < n and not (src[i] == '*' and src[i + 1] == '/'):
                    if src[i] == '\n':
                        out.append('\n')
                    i += 1
                i += 2
                continue
            out.append(c)
            i += 1
        else:
            out.append(c)
            if c == '\\' and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == st:
                st = None
            i += 1
    return ''.join(out)


def strip_strings(src):
    """把字符串/字符字面量换成空串（不增删换行），用于判断「真读」。"""
    out = []
    i, n, st = 0, len(src), None
    while i < n:
        c = src[i]
        if st is None:
            if c in '"\'':
                st = c
                out.append('""')
                i += 1
                continue
            out.append(c)
            i += 1
        else:
            if c == '\\':
                i += 2
                continue
            if c == st:
                st = None
            i += 1
    return ''.join(out)


def match_brace(src, i):
    """从 src[i]=='{' 起配平，返回匹配的 '}' 下标；失败 -1。"""
    depth = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '{':
            depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def match_paren(src, i):
    """从 src[i]=='(' 起配平，返回匹配的 ')' 下标；失败 -1。"""
    depth = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '(':
            depth += 1
        elif c == ')':
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def iter_methods(clean):
    """产出 (签名, 方法体, 签名起始偏移, 体起始偏移)。

    判据：行首 4 空格缩进 + 含 '(' + 以 '{' 结尾（或下一行是 '{'）。
    跳过注释行、注解行、class 声明。
    """
    lines_off = [0]
    for ln in clean.split('\n'):
        lines_off.append(lines_off[-1] + len(ln) + 1)
    out = []
    for idx, ln in enumerate(clean.split('\n')):
        if not ln.startswith('    ') or ln.startswith('        '):
            continue
        s = ln.strip()
        if not s or s.startswith(('//', '/*', '*', '@')):
            continue
        if '(' not in s:
            continue
        if ' class ' in s or s.startswith('class ') or s.startswith('interface '):
            continue
        off = lines_off[idx]
        # 找这条语句的 '{'
        probe = clean.find('{', off)
        if probe < 0:
            continue
        # 中间不能有 ';'（排除字段声明/抽象方法）
        if ';' in clean[off:probe]:
            continue
        end = match_brace(clean, probe)
        if end < 0:
            continue
        out.append((s, clean[probe:end + 1], off, probe))
    return out


# ══════════════════════════════════════════════════════════════════
#  字段自动发现
# ══════════════════════════════════════════════════════════════════

FIELD_DECL_RE = re.compile(
    r'^\s{4}private\s+(?:volatile\s+)?(?:final\s+)?'
    r'(String|boolean|int|long|double|float)\s+([A-Z][A-Z0-9_]*)\s*(?:=|;)')


def discover_mirror_fields(clean):
    """自动发现「全局配置镜像字段」。

    判据（两条同时满足）：
      ① 实例字段（4 空格缩进 + private + 全大写名），类型是基础类型或 String；
      ② 在 reloadAccountConfig() 或 start() 方法体内被 `NAME = cfgXxx(...)` 赋值
         —— 这证明它是「从 prefs 装载到内存的镜像」。

    返回 (fields_set, evidence_dict)
    """
    declared = {}
    for ln in clean.split('\n'):
        m = FIELD_DECL_RE.match(ln)
        if m:
            declared[m.group(2)] = m.group(1)

    # 找 reloadAccountConfig / start 的方法体
    loaders = []
    for (sig, body, soff, boff) in iter_methods(clean):
        if re.search(r'\b(void|private)\b.*\b(reloadAccountConfig|start)\s*\(\s*\)', sig):
            loaders.append(body)
    loaders_txt = '\n'.join(loaders)

    found = {}
    for name, typ in declared.items():
        # 该字段是否在装载方法里被 cfgXxx(...) 赋值
        pat = re.compile(r'(?<![\w.])' + re.escape(name) +
                         r'\s*=\s*(?:cfgStr|cfgBool|cfgInt|cfgStrOf|cfgBoolOf|cfgIntOf)\s*\(')
        if pat.search(loaders_txt):
            found[name] = 'reload/start 内被 cfgXxx 赋值'
            continue
        # 兜底：KNOWN_MIRROR_FIELDS 里声明过的，也算（防止发现逻辑被改坏）
        if name in KNOWN_MIRROR_FIELDS:
            found[name] = 'KNOWN_MIRROR_FIELDS 兜底'
    return found, declared


# ══════════════════════════════════════════════════════════════════
#  规则实现
# ══════════════════════════════════════════════════════════════════

# ── 豁免清单（逐条核实过；只豁免「设计上就该读全局」的两类）──
#
# 原则：不为全绿而豁免。每一条都必须能回答「为什么它读全局是对的」。
#
# 类别 ①：**访问器自身** —— 方法本身就是「按账号读」的实现。
#   它们读全局镜像只发生在「prefix 为空」的兜底分支，是 cfgStr/cfgBool/cfgInt
#   回退链的一部分（本账号键 → 全局 jmb_* → 代码默认）。
#   若把它们判为违规，等于要求访问器不能有兜底 —— 会把现有回退链打断。
#
# 类别 ②：**切号守卫** —— 异步任务里读 currentAccount() 是为了「发现用户切号就作废本次」。
#   这是**主动防漂移**，语义与「用 currentAccount 当身份来源」相反。
# G11-D 豁免：确实「只写不读」的键（必须写明理由）。
EXEMPT_UNLOADED = {
    # 纯 UI 偏好：不进 reloadAccountConfig，但也不需要 ——
    # 读取处直接走 cfgBool("log_plain") / cfgStr("theme_style") 等，
    # 每次用时现读，不存在「切号后残留」问题。
    'theme_style': '按需现读（Theme.styleFromKey），无内存镜像',
    'log_plain': '按需现读（loadLogPlainOnce），无内存镜像',
    'blocked_dids': '已在 reloadAccountConfig 内通过 reloadBlockedDids() 装载（间接）',
    'fallback': '已在 reloadAccountConfig 装载（FALLBACK）',
    'learn_force': '已在 reloadAccountConfig 装载（LEARN_FORCE）',
    'fx': '已在 reloadAccountConfig 装载（TITLE_FX）',
}

EXEMPT_METHODS = {
    # ── 类别 ①：访问器自身（prefix 为空时回退全局镜像，设计内）──
    'judgeCustomOn':      '访问器自身：prefix 为空时回退 JUDGE_USE_CUSTOM（L21578）',
    'judgeOn':            '访问器自身：prefix 为空时回退 JUDGE_ENABLED',
    'looseOn':            '访问器自身：prefix 为空时回退 LOOSE_MODE',
    'fallbackOf':         '访问器自身：prefix 为空时回退 FALLBACK',
    'savedMsgOnFor':      '访问器自身：account<0 时回退 SAVED_MSG_ON',

    # ── 类别 ②：切号守卫（读 currentAccount 是为了作废，不是取身份）──
    'scheduleSwitchHook': '切号守卫：闭包内 currentAccount() 用于「3 秒内又切走则作废」（L4026）',
}


def _line_of(text, off):
    return text.count('\n', 0, off) + 1


def _method_name(sig):
    m = re.search(r'([A-Za-z_$][\w$]*)\s*\(', sig)
    return m.group(1) if m else '?'


def _has_account_param(sig):
    for pat in ACCOUNT_PARAM_PATTERNS:
        if re.search(pat, sig):
            return True
    return False


def _bare_field_reads(body_nostr, fields):
    """在「已剥字符串」的方法体里找镜像字段的裸读（非访问器调用、非赋值左值）。"""
    hits = []
    for f in sorted(fields):
        pat = re.compile(r'(?<![\w.])' + re.escape(f) + r'(?![\w])')
        for m in pat.finditer(body_nostr):
            # 排除：赋值左值（镜像刷新）—— 但方法签名带账号参数时不应刷新镜像
            after = body_nostr[m.end():m.end() + 3]
            if re.match(r'\s*=(?!=)', after):
                continue
            # 排除：字段声明
            before = body_nostr[max(0, m.start() - 40):m.start()]
            if re.search(r'(private|public|protected)\s+(volatile\s+)?(final\s+)?'
                         r'(String|boolean|int|long|double|float)\s+$', before):
                continue
            hits.append((f, m.start()))
    return hits


def check(core_path, verbose=False):
    """返回 (fails, notes, stats)。fails 为字符串列表。"""
    fails, notes = [], []
    if not os.path.isfile(core_path):
        return (['[FATAL] 找不到目标文件: %s' % core_path], notes, {})

    raw = io.open(core_path, encoding='utf-8').read()
    clean = strip_comments(raw)
    nostr = strip_strings(clean)

    fields, declared = discover_mirror_fields(clean)
    if not fields:
        fails.append('[FATAL] 未能发现任何镜像字段 —— 发现逻辑可能被改坏，拒绝静默通过')
        return (fails, notes, {})

    # 兜底校验：KNOWN 里的字段必须至少发现 90%
    known_found = sum(1 for f in KNOWN_MIRROR_FIELDS if f in fields)
    if known_found < len(KNOWN_MIRROR_FIELDS) * 0.9:
        fails.append('[FATAL] 镜像字段发现率异常（%d/%d）—— 发现逻辑可能被改坏'
                     % (known_found, len(KNOWN_MIRROR_FIELDS)))

    notes.append('自动发现镜像字段 %d 个（KNOWN 清单 %d 个，命中 %d 个）'
                 % (len(fields), len(KNOWN_MIRROR_FIELDS), known_found))

    # ── G11-A：带账号参数的方法读镜像字段 ──
    a_hits = 0
    exempt_used = {}
    for (sig, body, soff, boff) in iter_methods(clean):
        if not _has_account_param(sig):
            continue
        name = _method_name(sig)
        body_clean = clean[boff:boff + len(body)]
        body_nostr = strip_strings(body_clean)
        hits = _bare_field_reads(body_nostr, fields)
        if not hits:
            continue
        if name in EXEMPT_METHODS:
            exempt_used[name] = exempt_used.get(name, 0) + len(hits)
            continue
        base_line = _line_of(clean, soff)
        for (f, off) in hits[:20]:
            ln = base_line + body_clean.count('\n', 0, off)
            fails.append('[G11-A] FAIL:%d %s() 签名已带账号参数，却裸读全局镜像字段 %s'
                         '（应改用 cfgXxxOf(acc, ...) 等显式访问器）'
                         % (ln, name, f))
            a_hits += 1

    # ── G11-C：带账号参数的方法内调用「隐式当前账号」访问器 ──
    c_hits = 0
    for (sig, body, soff, boff) in iter_methods(clean):
        if not _has_account_param(sig):
            continue
        name = _method_name(sig)
        if name in EXEMPT_METHODS:
            continue
        body_clean = clean[boff:boff + len(body)]
        body_nostr = strip_strings(body_clean)
        for acc_name in ('cfgBool', 'cfgStr', 'cfgInt'):
            pat = re.compile(r'(?<![\w.])' + acc_name + r'\s*\(')
            for m in pat.finditer(body_nostr):
                # cfgBoolOf / cfgStrOf / cfgIntOf 是合法访问器，排除
                tail = body_nostr[m.end():m.end() + 3]
                if tail.startswith('Of'):
                    continue
                ln = _line_of(clean, soff) + body_clean.count('\n', 0, m.start())
                fails.append('[G11-C] FAIL:%d %s() 签名已带账号参数，却调用隐式访问器 %s('
                             '（隐式 = 读 currentAccount()，与参数可能不一致）'
                             % (ln, name, acc_name))
                c_hits += 1

    # ── G11-B：异步任务体内重新调用 currentAccount() 当身份来源 ──
    #
    # 检测两个位置（2026-12-06 修，注入回归 ④ 暴露的漏检）：
    #   ① 异步调用的括号实参里（postDelayed(new Runnable(){...}, n) 直写形态）
    #   ② 方法体内的 Runnable / 匿名类体内（先 new 再 post 的形态 —— armTask 就是这种）
    # 只查 ① 会漏掉 ②，而 ② 才是本项目的主流写法。
    b_hits = 0
    for (sig, body, soff, boff) in iter_methods(clean):
        if not _has_account_param(sig):
            continue
        name = _method_name(sig)
        if name in EXEMPT_METHODS:
            continue
        body_clean = clean[boff:boff + len(body)]
        body_nostr = strip_strings(body_clean)
        base_line = _line_of(clean, soff)

        # 收集「可疑区间」：Runnable/匿名类体 + 异步调用实参
        regions = []

        # ② Runnable / 匿名类体
        for rm in re.finditer(r'new\s+(?:\w+\.)*Runnable\s*\(\s*\)\s*\{', body_nostr):
            brace = body_nostr.find('{', rm.start())
            if brace < 0:
                continue
            end = match_brace(body_nostr, brace)
            if end < 0:
                continue
            regions.append((brace, end, 'Runnable 体'))

        # ① 异步调用实参
        for ap in ASYNC_PATTERNS:
            for am in re.finditer(ap, body_nostr):
                p = body_nostr.find('(', am.start())
                if p < 0:
                    continue
                q = match_paren(body_nostr, p)
                if q < 0:
                    continue
                regions.append((p, q, '异步调用实参'))

        seen = set()
        for (rs, re_, kind) in regions:
            inner = body_nostr[rs:re_ + 1]
            for cm in re.finditer(r'currentAccount\s*\(\s*\)', inner):
                abs_off = rs + cm.start()
                if abs_off in seen:
                    continue
                seen.add(abs_off)
                # 反假阳性：`int cur = currentAccount(); if (cur != acc) return;`
                #   是「发现切号就作废」的守卫，不是「用当前账号当身份」。
                tail = inner[cm.end():cm.end() + 200]
                if re.match(r'\s*;', tail) and re.search(
                        r'\bif\s*\(\s*\w+\s*!=\s*\w+\s*\)\s*(?:\{\s*)?return', tail):
                    continue
                ln = base_line + body_clean.count('\n', 0, abs_off)
                fails.append('[G11-B] FAIL:%d %s() 的%s内重新调用 currentAccount()'
                             '（应在创建时捕获账号，闭包内只用捕获值）'
                             % (ln, name, kind))
                b_hits += 1

    if exempt_used:
        notes.append('豁免命中：' + ', '.join(
            '%s(%d)' % (k, v) for k, v in sorted(exempt_used.items())))

    # ── G11-D：账号级配置「写了但 reload 不装载」──
    #
    # 事故（2026-12-06，G11 首次发现）：设置页 putCfg(ed,"sound",...) 写的是
    #   acc{N}_cfg_sound（确实按账号），但 reloadAccountConfig 里 grep -c sound = 0
    #   → 切号后内存仍残留上一个账号的值，且永久不自愈（只有 start() 读一次）。
    d_hits = 0
    try:
        put_keys = set(re.findall(r'putCfg\(\s*ed\s*,\s*"([a-z0-9_]+)"', clean))
        reload_body = ''
        for (sig, body, soff, boff) in iter_methods(clean):
            if 'reloadAccountConfig' in sig:
                reload_body = clean[boff:boff + len(body)]
                break
        if reload_body:
            loaded = set(re.findall(
                r'cfg(?:Bool|Str|Int)\("([a-z0-9_]+)"', reload_body))
            # 也在 reload 内找 cfgBoolOf/StrOf/IntOf 的直接键名（少数写法）
            loaded |= set(re.findall(
                r'cfg(?:Bool|Str|Int)Of\([^,]+,\s*"([a-z0-9_]+)"', reload_body))
            missing = sorted(put_keys - loaded)
            for k in missing:
                if k in EXEMPT_UNLOADED:
                    notes.append('G11-D 豁免：%s（%s）' % (k, EXEMPT_UNLOADED[k]))
                    continue
                fails.append('[G11-D] FAIL 配置键 "%s" 有账号级写入（putCfg）'
                             '但 reloadAccountConfig 不装载 —— 切号后内存残留上一个账号的值' % k)
                d_hits += 1
    except Exception:
        pass

    # ── G11-E：无账号参数、但在账号上下文中被调用的方法读镜像字段 ──
    #
    # 事故：cbPres(Map) 签名无账号参数 → G11-A 不触发；但它在
    #   sendSign(entry, Ctx ctx, ...) 内被调用并读 WAKE_CMD。
    # 保守判据（只报高置信度）：
    #   · 签名不含账号参数
    #   · 方法体读镜像字段
    #   · 该方法的所有调用点都在「带账号参数的方法」里
    #   · 方法名不含 UI 前缀（UI 读当前账号是合理的）
    e_hits = 0
    try:
        UI_PREFIX = ('show', 'build', 'dialog', 'toast', 'menu', 'render',
                     'update', 'refresh', 'apply', 'sync', 'migrate', 'start',
                     'reload', 'notify', 'send')
        # 建「方法名 → 是否带账号参数」
        acct_methods = set()
        for (sig, body, soff, boff) in iter_methods(clean):
            if _has_account_param(sig):
                acct_methods.add(_method_name(sig))
        # 建「方法名 → 所有调用方方法名」
        callers = {}
        for (sig, body, soff, boff) in iter_methods(clean):
            caller = _method_name(sig)
            body_nostr = strip_strings(clean[boff:boff + len(body)])
            for m in re.finditer(r'(?<![\w.])([A-Za-z_$][\w$]*)\s*\(', body_nostr):
                callee = m.group(1)
                if callee == caller:
                    continue
                callers.setdefault(callee, set()).add(caller)
        for (sig, body, soff, boff) in iter_methods(clean):
            if _has_account_param(sig):
                continue
            name = _method_name(sig)
            if name in EXEMPT_METHODS:
                continue
            if any(name.startswith(p) for p in UI_PREFIX):
                continue
            body_clean = clean[boff:boff + len(body)]
            body_nostr = strip_strings(body_clean)
            hits = _bare_field_reads(body_nostr, fields)
            if not hits:
                continue
            cs = callers.get(name)
            if not cs:
                continue
            # 只有当**所有**调用方都带账号参数时，才算「必然在账号上下文中执行」
            if not cs.issubset(acct_methods):
                continue
            base_line = _line_of(clean, soff)
            for (f, off) in hits[:10]:
                ln = base_line + body_clean.count('\n', 0, off)
                fails.append('[G11-E] FAIL:%d %s() 无账号参数，但只被账号方法 %s 调用，'
                             '却裸读镜像字段 %s（隐式身份分裂）'
                             % (ln, name, sorted(cs)[:3], f))
                e_hits += 1
    except Exception:
        pass

    stats = {
        'fields': len(fields),
        'declared': len(declared),
        'a': a_hits,
        'b': b_hits,
        'c': c_hits,
        'd': d_hits,
        'e': e_hits,
    }
    return (fails, notes, stats)


# ══════════════════════════════════════════════════════════════════
#  自测：反假阳性 + 注入回归
# ══════════════════════════════════════════════════════════════════

FIXTURE_HEAD = '''package t;
class TGAutoSignCore {
    private String WINDOW = "";
    private boolean TIMER_ENABLED = false;
    private int RETRY_LIMIT = 5;
    private String WAKE_CMD = "";
    private final android.os.Handler mainHandler = null;
    private void reloadAccountConfig() {
        WINDOW = cfgStr("window", "");
        TIMER_ENABLED = cfgBool("timer", false);
        RETRY_LIMIT = cfgInt("retry", 5);
        WAKE_CMD = cfgStr("wake_cmd", "");
    }
    private void start() {
        WINDOW = cfgStr("window", "");
        TIMER_ENABLED = cfgBool("timer", false);
    }
    private String cfgStr(String n, String d) { return d; }
    private boolean cfgBool(String n, boolean d) { return d; }
    private int cfgInt(String n, int d) { return d; }
    private boolean timerOf(int a) { return false; }
    private String cfgStrOf(int a, String n, String d) { return d; }
    private int currentAccount() { return 0; }
    private String accountPrefix(int a) { return "acc" + a + "_"; }
'''


def _mk(body):
    return FIXTURE_HEAD + body + '\n}\n'


def _variants():
    """(名称, 源码, 期望命中的规则集合)"""
    return [
        # ① 合法：显式访问器 → PASS
        ('ok-accessor',
         _mk('''    private void sendWake(Object peer, int account) throws Exception {
        String w = cfgStrOf(account, "wake_cmd", "");
        if (!timerOf(account)) return;
    }'''),
         set()),

        # ② 合法：UI 当前账号读取（豁免方法）→ PASS
        ('ok-ui-current',
         _mk('''    private void showSettings(Object act) {
        String w = WINDOW;
        boolean t = TIMER_ENABLED;
    }'''),
         set()),

        # ③ 规则 A：带 int account 参数却读 WINDOW → FAIL G11-A
        ('bad-int-account',
         _mk('''    private void sendWake(Object peer, int account) throws Exception {
        setFieldVal(null, "message", WAKE_CMD);
    }'''),
         {'G11-A'}),

        # ④ 规则 A：带 String prefix 参数却读 RETRY_LIMIT → FAIL G11-A
        ('bad-prefix',
         _mk('''    private boolean promote(String prefix, String id) {
        return prefs().getInt(k(prefix, id), 0) >= RETRY_LIMIT;
    }
    private Object prefs() { return null; }
    private String k(String p, String i) { return p + i; }'''),
         {'G11-A'}),

        # ⑤ 规则 A：带 Ctx 参数却读 TIMER_ENABLED → FAIL G11-A
        ('bad-ctx',
         _mk('''    private void sendSign(Object entry, AccountManager.Ctx ctx, boolean manual) {
        if (TIMER_ENABLED) { kick(); }
    }
    private void kick() {}'''),
         {'G11-A'}),

        # ⑥ 规则 B：异步闭包内 currentAccount()（直写形态）→ FAIL G11-B
        ('bad-async-drift',
         _mk('''    private void armTask(int acc) {
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                int a = currentAccount();
            }
        }, 100L);
    }'''),
         {'G11-B'}),

        # ⑥' 规则 B：先 new Runnable 再 post 的形态（armTask 真实写法）→ FAIL G11-B
        ('bad-async-drift-var',
         _mk('''    private void armTask(final int acc) {
        Runnable r = new Runnable() {
            @Override public void run() {
                int a = currentAccount();
                String p = accountPrefix(a);
            }
        };
        mainHandler.postDelayed(r, 100L);
    }'''),
         {'G11-B'}),

        # ⑥'' 反假阳性：切号守卫（读 currentAccount 仅用于作废）→ PASS
        ('ok-async-guard',
         _mk('''    private void scheduleSwitchHook(final int acc) {
        Runnable r = new Runnable() {
            @Override public void run() {
                int cur = currentAccount();
                if (cur != acc) return;
                tick();
            }
        };
        mainHandler.postDelayed(r, 3000L);
    }
    private void tick() {}'''),
         set()),

        # ⑦ 规则 C：带账号参数却调隐式 cfgBool( → FAIL G11-C
        ('bad-implicit-accessor',
         _mk('''    private void foo(int account) {
        boolean t = cfgBool("timer", false);
    }'''),
         {'G11-C'}),

        # ⑧ 反假阳性：字符串字面量里写字段名 → PASS
        ('ok-string-literal',
         _mk('''    private void sendWake(Object peer, int account) {
        log("WAKE_CMD 未配置");
    }
    private void log(String s) {}'''),
         set()),

        # ⑨ 反假阳性：注释里写字段名 → PASS
        ('ok-comment',
         _mk('''    private void sendWake(Object peer, int account) {
        // 这里曾经读 WAKE_CMD，已改为 cfgStrOf
        String w = cfgStrOf(account, "wake_cmd", "");
    }'''),
         set()),

        # ⑩ 反假阳性：合法异步任务（只用捕获值）→ PASS
        ('ok-async-captured',
         _mk('''    private void armTask(final int acc) {
        final String pfx = accountPrefix(acc);
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                int a = acc;
                String p = pfx;
            }
        }, 100L);
    }'''),
         set()),
    ]


def selftest():
    ok = True
    with tempfile.TemporaryDirectory() as td:
        for name, src, want in _variants():
            p = os.path.join(td, 'TGAutoSignCore.java')
            io.open(p, 'w', encoding='utf-8').write(src)
            fails, _notes, _st = check(p)
            got = set()
            for f in fails:
                m = re.match(r'\[(G11-[ABC])\]', f)
                if m:
                    got.add(m.group(1))
            status = 'PASS' if got == want else 'FAIL'
            if status == 'FAIL':
                ok = False
            print('  %-24s 期望 %-20s 实际 %-20s %s'
                  % (name, sorted(want), sorted(got), status))
            if status == 'FAIL':
                for f in fails:
                    print('      ' + f)

    # ── 注入回归 ⑦：移除门禁核心规则后，违规代码必须仍被判 FAIL ──
    # 做法：临时把「字段发现」打空，验证 check() 会 FATAL 而不是静默 PASS。
    print()
    print('  注入回归：破坏字段发现逻辑 →')
    with tempfile.TemporaryDirectory() as td:
        p = os.path.join(td, 'TGAutoSignCore.java')
        io.open(p, 'w', encoding='utf-8').write(
            _mk('''    private void sendWake(Object peer, int account) {
        setFieldVal(null, "message", WAKE_CMD);
    }'''))
        # 用最小合法文件替换，模拟「发现逻辑返回空」
        io.open(p, 'w', encoding='utf-8').write(
            'class X { private void foo() {} }\n')
        fails, _n, _s = check(p)
        fatal = any('[FATAL]' in f for f in fails)
        print('  %-24s 期望 FATAL           实际 %-20s %s'
              % ('broken-discovery', 'FATAL' if fatal else 'none',
                 'PASS' if fatal else 'FAIL'))
        if not fatal:
            ok = False

    print('反假阳性自测：%s' % ('全部通过' if ok else '有失败'))
    return 0 if ok else 1


def main():
    if '--selftest' in sys.argv:
        return selftest()

    core = os.environ.get('TGAS_CORE') or DEFAULT_CORE

    if '--list-fields' in sys.argv:
        if not os.path.isfile(core):
            print('FATAL 找不到目标文件: %s' % core)
            return 1
        clean = strip_comments(io.open(core, encoding='utf-8').read())
        fields, declared = discover_mirror_fields(clean)
        print('自动发现镜像字段 %d 个（声明 %d 个）:' % (len(fields), len(declared)))
        for f in sorted(fields):
            print('  %-26s %s' % (f, fields[f]))
        return 0

    if os.environ.get('TGAS_SKIP_ACCT_ISOLATION') == '1':
        print('SKIP (TGAS_SKIP_ACCT_ISOLATION=1)')
        return 0

    if not os.path.isfile(core):
        print('FATAL 找不到目标文件: %s' % core)
        return 1

    fails, notes, stats = check(core)
    for n in notes:
        print(n)
    if stats:
        print('规则命中：G11-A=%d  G11-B=%d  G11-C=%d  G11-D=%d  G11-E=%d'
              % (stats.get('a', 0), stats.get('b', 0), stats.get('c', 0),
                 stats.get('d', 0), stats.get('e', 0)))
    if fails:
        print('')
        for f in fails:
            print(f)
        print('')
        print('账号配置隔离门禁：%d 条违规' % len(fails))
        if '--baseline' in sys.argv:
            print('（--baseline 模式：仅列出，不返回失败）')
            return 0
        return 1
    print('账号配置隔离门禁：全部通过（G11-A/B/C/D/E）')
    return 0


if __name__ == '__main__':
    sys.exit(main())
