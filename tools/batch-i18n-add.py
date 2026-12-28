#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把批量群发新增的 UI 文案补进 Lang.java 的 EN 字典。

为什么不走 i18n/sync_dict.py --apply：
  HEAD 里的 i18n/en.tsv 与 Lang.java 已经不同步（en.tsv 少了 400+ 条历史译文），
  跑 --apply 会把 Lang.java 里已有的 968 行译文删掉。
  所以这里只做**追加**：逐个把 (中文 -> 英文) 追加到 EN.put 区的末尾，
  已存在同名 key 的直接跳过（幂等）。

用法：python3 tools/batch-i18n-add.py
"""
import io
import os
import re
import sys

BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
LANG = os.path.join(BASE, 'app', 'src', 'main', 'java',
                    'io', 'github', 'wlmosv_png', 'tgautosign', 'Lang.java')

# 中文 -> 英文（与批量群发界面一一对应）
PAIRS = [
    (u"取消剩余", u"Cancel rest"),
    (u"群发进度", u"Batch progress"),
    (u"发送内容", u"Message"),
    (u"例如：今天有空吗？", u"e.g. are you free today?"),
    (u"发给谁", u"Send to"),
    (u"发送", u"Send"),
    (u"群发文本", u"Batch send"),
    (u"确认发送", u"Send now"),
    (u"确认群发", u"Confirm batch"),
    (u"0 / {0} 字", u"0 / {0} chars"),
    (u"{0} / {1} 字", u"{0} / {1} chars"),
    (u"一句话 · 发给多个 bot", u"One text · many bots"),
    (u"上一次群发还没结束，先等它完成或取消",
     u"Previous batch is still running; finish or cancel it first"),
    (u"全不选", u"Select none"),
    (u"全选", u"Select all"),
    (u"全部完成 · 成功 {0} · 失败 {1}", u"All done · {0} sent · {1} failed"),
    (u"发送异常: {0}", u"Send error: {0}"),
    (u"取不到该 bot 的会话数据（进会话发一条再试）",
     u"Can't get this bot's chat data (send one message in the chat and retry)"),
    (u"只发私聊 bot，不发群。每条间隔几秒，避免触发限流。",
     u"Private bots only, never groups. Each send waits a few seconds to avoid rate limits."),
    (u"将向 {0} 个 bot 发送：\n{1}", u"Sending to {0} bots:\n{1}"),
    (u"已选 0 / {0} 个 bot", u"0 / {0} bots selected"),
    (u"已选 {0} / {1} 个 bot", u"{0} / {1} bots selected"),
    (u"当前账号还没有私聊 bot 目标，先去「添加目标」加几个",
     u"No private bot targets in this account yet — add some via Add target"),
    (u"第 {0}/{1} 条 · 成功 {2} · 失败 {3} · {4}",
     u"Item {0}/{1} · {2} sent · {3} failed · {4}"),
    (u"群发启动失败: {0}", u"Batch start failed: {0}"),
    (u"群发完成：成功 {0} · 失败 {1}", u"Batch done: {0} sent · {1} failed"),
    (u"群发已取消：成功 {0} · 失败 {1}", u"Batch cancelled: {0} sent · {1} failed"),
    (u"还没勾选任何 bot", u"No bots selected yet"),
    (u"预计耗时约 {0} 秒 · 期间可取消", u"About {0}s total · cancellable"),
    (u"已取消", u"Cancelled"),
    (u"已完成", u"Done"),
    (u"发送中", u"Sending"),
    (u"排队中", u"Queued"),
    (u"已发送", u"Sent"),
    (u"失败", u"Failed"),
    (u"内容为空", u"Message is empty"),
    (u"内容超过 {0} 字", u"Message exceeds {0} chars"),
    (u"触发限流，稍后再试", u"Rate limited, try again later"),
    (u"对方拒绝或会话失效", u"Rejected or chat expired"),
    (u"对方已屏蔽或禁止发送", u"Blocked by the peer"),
    (u"登录态失效", u"Login session expired"),
    (u"发送失败（{0}）", u"Send failed ({0})"),
    (u"发送失败", u"Send failed"),
    # 2026-12-29 排除管理界面细节
    (u"只有上面这段规则需要点保存；第 ③④ 步选完即生效",
     u"Only the rule text above needs Save; steps 3 and 4 take effect immediately"),
    (u"保存规则", u"Save rules"),
    (u"规则已保存", u"Rules saved"),
    # 2026-12-29 打开会话
    (u"打开会话 ›", u"Open chat ›"),
    (u"打不开会话：{0}", u"Cannot open chat: {0}"),
    (u"没有这个 bot 的用户名，打不开会话", u"No username for this bot — cannot open chat"),
]


def java_esc(s):
    """Java 字符串字面量转义。

    2026-12-29 修：之前只转义了反斜杠与双引号，**漏了真实换行/制表符**。
    PAIRS 里的 "\n" 是 Python 的真换行，直接写进 Java 就变成跨行字符串
    → 编译报错（上一轮就是它把 Lang.java 写坏过一次）。
    """
    return (s.replace('\\', '\\\\')
             .replace('"', '\\"')
             .replace('\n', '\\n')
             .replace('\r', '\\r')
             .replace('\t', '\\t'))


def main():
    src = io.open(LANG, encoding='utf-8').read()
    # 2026-12-29：Lang.java 里的 key 是 **Java 转义形式**（\n 是两个字符），
    # 而 PAIRS 里是真实换行。直接比字符串永远不相等 → 重复追加。
    # 先把 PAIRS 的 key 按 java_esc 转义后再和源码里的字面量比。
    have = set(re.findall(r'EN\.put\(\s*"((?:[^"\\]|\\.)*)"', src))
    need = []
    for k, v in PAIRS:
        if java_esc(k) not in have:
            need.append((k, v))
    if not need:
        print(u"Lang.java 已包含全部 %d 条群发译文，无需改动" % len(PAIRS))
        return 0

    # 插到「全文」EN.put 的最后一条之后：找最后一个 EN.put(...) 行尾
    m = list(re.finditer(r'^[ \t]*EN\.put\(.*$\n', src, re.M))
    if not m:
        print("FATAL: 在 Lang.java 里找不到 EN.put 段")
        return 1
    pos = m[-1].end()
    add = u''.join(
        u'        EN.put("%s", "%s");\n' % (java_esc(k), java_esc(v))
        for k, v in need)
    out = src[:pos] + add + src[pos:]
    io.open(LANG, 'w', encoding='utf-8').write(out)
    print(u"追加 %d 条译文到 Lang.java（已存在 %d 条）" % (len(need), len(PAIRS) - len(need)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
