package io.github.wlmosv_png.tgautosign;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 运行日志的一条记录（日志模型 v2，2026-12-31 日志体系整改）。
 *
 * <p>为什么重做：v1 的行是「级别 + 自由文本」，级别被当成「是否落盘」的开关使用
 * （{@code lv >= WARN} 必落盘），于是诊断流水全部写成 WARN —— 实测一天 12586 行里
 * 10372 行是「警告」，错误只有 1 行，「只看重要」等于不过滤，统计也失去意义。
 *
 * <p>v2 把三件事拆开：
 * <ul>
 *   <li><b>级别</b>只表达严重度；</li>
 *   <li><b>通道</b>（{@link #CH_BIZ} / {@link #CH_SYS} / {@link #CH_DIAG}）决定去哪儿、留多久；</li>
 *   <li><b>事件码</b>（{@code EV_*}）决定易懂档怎么用一句人话讲清楚，不再靠中文字符串猜。</li>
 * </ul>
 *
 * <p>行格式（固定列，人和机器都能用）：
 * <pre>
 * 2026-12-31 12:09:36.482  WARN  sys  acc1/tg9912  EV_SKIP  reason=offwin  | 窗口外跳过
 * </pre>
 * 前部 6 段用两个空格分隔，最后一段固定以 {@code "  | "} 引出人话正文（正文里可以有任意字符）。
 *
 * <p>兼容：{@link #parse(String)} 同时认 v1 行
 * （{@code yyyy-MM-dd HH:mm:ss [警告] [ctx]  msg}），v1 文件只读不写。
 *
 * <p>本类不依赖 Android，可在 JVM 上直接单测。
 */
public final class LogRec {

    // ── 级别（数值与历史 TGAutoSignCore.LV_* 完全一致，避免转换出错）──
    public static final int LV_DEBUG = 0;
    public static final int LV_INFO = 1;
    public static final int LV_OK = 2;
    public static final int LV_WARN = 3;
    public static final int LV_ERR = 4;

    // ── 通道 ──
    /** 业务流：签到、判定、学习、设置、通知、备份 —— 用户真正关心的「发生了什么」。 */
    public static final int CH_BIZ = 0;
    /** 运维流：调度、心跳、跳过原因、钩子状态 —— 排障骨架，按事件聚合。 */
    public static final int CH_SYS = 1;
    /** 诊断流：evt2 / probe / hook 表 / 周期 SUMMARY —— 默认不落盘，需开关。 */
    public static final int CH_DIAG = 2;
    /**
     * 历史流：v1 时代的 {@code run-*.log} 解析出来的行。
     *
     * <p>为什么要单列：v1 的级别语义是坏的（状态流水全标 WARN），把这些行算进
     * 「今天的警告数」会立刻把新体系的统计污染成 7000+，用户根本没发生过这些事。
     * 单列之后：历史仍可查，但不参与今天的错误/警告统计。
     */
    public static final int CH_LEGACY = 3;

    public static final int CH_COUNT = 4;
    public static final String[] CH_NAME = {"biz", "sys", "diag", "legacy"};

    /** 分隔符：正文前固定 {@code "  | "}。 */
    public static final String MSG_SEP = "  | ";

    private static final DateTimeFormatter TS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public final long ts;
    public final int lv;
    public final int chan;
    /** 账号标签（acc1…），可空。 */
    public final String acc;
    /** 目标（名字或 uid），可空。 */
    public final String tgt;
    /** 事件码 EV_*，可空。 */
    public final String evt;
    /** 结构化字段串 k=v k=v，可空。 */
    public final String kv;
    /** 人话正文 / 原始文本。 */
    public final String msg;
    /** 聚合次数：同一批里同事件同目标合并时 &gt; 1。 */
    public final int n;

    public LogRec(long ts, int lv, int chan, String acc, String tgt, String evt, String kv, String msg) {
        this(ts, lv, chan, acc, tgt, evt, kv, msg, 1);
    }

    public LogRec(long ts, int lv, int chan, String acc, String tgt, String evt, String kv,
                  String msg, int n) {
        this.ts = ts;
        this.lv = clampLv(lv);
        this.chan = clampChan(chan);
        this.acc = nz(acc);
        this.tgt = nz(tgt);
        this.evt = nz(evt);
        this.kv = nz(kv);
        this.msg = msg == null ? "" : msg;
        this.n = n < 1 ? 1 : n;
    }

    /** 复制并改写聚合次数（合并同类事件时用）。 */
    public LogRec withCount(int count) {
        return new LogRec(ts, lv, chan, acc, tgt, evt, kv, msg, count);
    }

    /** 上下文串 {@code acc} 或 {@code acc/tgt}；都空则为空串。 */
    public String ctx() {
        String a = safe(acc);
        String t = safe(tgt);
        if (a.length() == 0) return t;
        if (t.length() == 0) return a;
        return a + "/" + t;
    }

    /** 聚合键：同通道 + 同级别 + 同事件 + 同目标 + 同正文 → 可合并。 */
    public String mergeKey() {
        return chan + "\u0001" + lv + "\u0001" + evt + "\u0001" + acc + "\u0001" + tgt
                + "\u0001" + msg;
    }

    /** 格式化成一整行（v2）。 */
    public String flat() {
        StringBuilder sb = new StringBuilder(msg.length() + 96);
        sb.append(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
                        .format(TS))
          .append("  ").append(lvTag(lv))
          .append("  ").append(CH_NAME[chan])
          .append("  ").append(ctx().length() == 0 ? "-" : ctx())
          .append("  ").append(evt.length() == 0 ? "-" : evt)
          .append("  ").append(kv.length() == 0 ? "-" : kv);
        sb.append(MSG_SEP).append(msg);
        if (n > 1) sb.append("  x").append(n);
        return sb.toString();
    }

    /**
     * 解析一行（v2 或 v1）。
     *
     * @return 无法识别（前 19 字符不是时间戳）时返回 null —— 绝不返回一个 1970 年的假记录。
     */
    public static LogRec parse(String line) {
        if (line == null) return null;
        String s = line;
        int len = s.length();
        if (len < 19) return null;
        long ts;
        try {
            boolean ms = len > 20 && s.charAt(19) == '.' && len >= 23;
            ts = LocalDateTime.parse(s.substring(0, ms ? 23 : 19),
                            ms ? DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                               : DateUtils.YMD_HMS)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (Throwable t) {
            return null;
        }
        int bodyAt = len > 20 && s.charAt(19) == '.' ? 23 : 19;
        String rest = s.substring(bodyAt).trim();

        int cut = rest.indexOf(MSG_SEP);
        String head;
        String msg;
        if (cut >= 0) {
            head = rest.substring(0, cut).trim();
            msg = rest.substring(cut + MSG_SEP.length());
        } else {
            // v1：没有分隔符。头部 = [级别] [ctx]  之后的全是正文
            head = rest;
            msg = "";
        }
        String[] f = head.length() == 0 ? new String[0] : head.split("  ");
        int lv = LV_INFO, chan = CH_SYS;
        String acc = "", tgt = "", evt = "", kv = "";
        int idx = 0;
        if (idx < f.length) {
            String t0 = f[idx].trim();
            int l = lvOf(t0);
            if (l >= 0) { lv = l; idx++; }
            else if (t0.startsWith("[") && t0.endsWith("]")) {
                // v1：[调试]/[成功]/[警告]/[错误]
                int l2 = lvOf(t0.substring(1, t0.length() - 1));
                if (l2 >= 0) { lv = l2; idx++; }
            }
        }
        if (cut >= 0) {
            if (idx < f.length) {
                int c = chanOf(f[idx].trim());
                if (c >= 0) { chan = c; idx++; }
            }
            if (idx < f.length) {
                String cx = f[idx].trim();
                idx++;
                if (!"-".equals(cx) && cx.length() > 0) {
                    int slash = cx.indexOf('/');
                    if (slash > 0) { acc = cx.substring(0, slash); tgt = cx.substring(slash + 1); }
                    else acc = cx;
                }
            }
            if (idx < f.length) {
                String e = f[idx].trim();
                idx++;
                if (!"-".equals(e)) evt = e;
            }
            if (idx < f.length) {
                StringBuilder k = new StringBuilder();
                for (int i = idx; i < f.length; i++) {
                    String x = f[i].trim();
                    if (x.length() == 0 || "-".equals(x)) continue;
                    if (k.length() > 0) k.append(' ');
                    k.append(x);
                }
                kv = k.toString();
            }
            // 尾部聚合计数：正文末尾 "  x12"
            int agg = msg.lastIndexOf("  x");
            if (agg > 0) {
                String tail = msg.substring(agg + 3).trim();
                if (tail.length() > 0 && tail.length() < 7 && isDigits(tail)) {
                    msg = msg.substring(0, agg);
                    return new LogRec(ts, lv, chan, acc, tgt, evt, kv, msg, parseInt(tail, 1));
                }
            }
            return new LogRec(ts, lv, chan, acc, tgt, evt, kv, msg);
        }

        // ── v1 行：[级别] [ctx]  正文（归「历史」通道，不参与今天的统计）──
        //
        // v1 的分隔是**不对称**的：
        //   "…:35 [警告] [账号1|#5]  [evt2] type=recv …"
        //            ^单空格      ^双空格
        // 而 "[evt2] type=drop …" 这种「方括号 + 单空格」是正文里的事件前缀，不是 ctx。
        // 所以判据只能是「方括号后是不是两个空格」，不能靠 split("  ") 一刀切
        // （实测真机 v1 行会因此把 "警告] [账号1|#5" 当成级别）。
        chan = CH_LEGACY;
        String r = rest;
        int q = 0;
        while (q < r.length() && r.charAt(q) == ' ') q++;
        if (q < r.length() && r.charAt(q) == '[') {
            int rb = r.indexOf(']', q);
            if (rb > q) {
                int l2 = lvOf(r.substring(q + 1, rb));
                if (l2 >= 0) { lv = l2; r = r.substring(rb + 1); }
            }
        }
        int q2 = 0;
        while (q2 < r.length() && r.charAt(q2) == ' ') q2++;
        if (q2 < r.length() && r.charAt(q2) == '[') {
            int rb2 = r.indexOf(']', q2);
            if (rb2 > q2) {
                String inner = r.substring(q2 + 1, rb2);
                String tail = r.substring(rb2 + 1);
                // ctx 后面必须是两个空格（或行尾）；"[evt2] type=…" 是单空格 → 正文
                if (inner.length() > 0
                        && (tail.length() == 0 || tail.startsWith("  "))) {
                    acc = inner;
                    r = tail;
                }
            }
        }
        String body = r.trim();
        if (body.length() == 0) body = rest;
        return new LogRec(ts, lv, chan, acc, tgt, "", "", body);
    }

    /** 级别名（写文件用；固定 5 字符，便于肉眼对齐）。 */
    public static String lvTag(int lv) {
        switch (lv) {
            case LV_DEBUG: return "DEBUG";
            case LV_OK:    return "OK";
            case LV_WARN:  return "WARN";
            case LV_ERR:   return "ERR";
            default:       return "INFO";
        }
    }

    /** 级别名 → 级别；不认识返回 -1。 */
    public static int lvOf(String tag) {
        if (tag == null) return -1;
        String t = tag.trim();
        if (t.equalsIgnoreCase("DEBUG") || t.equals("调试")) return LV_DEBUG;
        if (t.equalsIgnoreCase("INFO") || t.equals("信息")) return LV_INFO;
        if (t.equalsIgnoreCase("OK") || t.equalsIgnoreCase("SUCCESS") || t.equals("成功")) return LV_OK;
        if (t.equalsIgnoreCase("WARN") || t.equalsIgnoreCase("WARNING") || t.equals("警告")) return LV_WARN;
        if (t.equalsIgnoreCase("ERR") || t.equalsIgnoreCase("ERROR") || t.equals("错误")) return LV_ERR;
        return -1;
    }

    /** 通道名 → 通道；不认识返回 -1。 */
    public static int chanOf(String name) {
        if (name == null) return -1;
        String t = name.trim();
        for (int i = 0; i < CH_NAME.length; i++) {
            if (CH_NAME[i].equalsIgnoreCase(t)) return i;
        }
        return -1;
    }

    private static int clampLv(int lv) {
        return lv < LV_DEBUG ? LV_DEBUG : (lv > LV_ERR ? LV_ERR : lv);
    }

    private static int clampChan(int c) {
        return (c < 0 || c >= CH_COUNT) ? CH_SYS : c;
    }

    private static String nz(String s) {
        return s == null ? "" : s.replace("\n", " ").replace("\r", " ").trim();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static boolean isDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        }
        return s.length() > 0;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return def; }
    }
}
