package io.github.wlmosv_png.tgautosign;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量群发的纯逻辑（不依赖 Android，可纯 JVM 单测）。
 *
 * 用途：用户输入一句文本 → 勾选若干 bot → 一键逐个发送。
 * 本类只负责「该发给谁、以什么间隔发、结果怎么算」，不碰 prefs、不碰宿主反射。
 * 真正的发送在 TGAutoSignCore.sendBatch* 里，用 sendText（TL_messages_sendMessage）原语。
 *
 * 设计约束（为什么这么切）：
 *  1. 群发不是签到。它不写 last_ / opt_ / retry_ / sent_at_ / round_，
 *     也不进入判定链 —— 否则每个被群发的 bot 的签到状态会被污染。
 *  2. 只发私聊 bot，不发群/频道。收件人判定在 toRecipients 里，群一律拒绝。
 *  3. 节奏独立于签到：签到一条 3~10s，群发更慢（下限 3s），且带抖动。
 *  4. 结果只有三种：QUEUED / SENT / FAILED，不做「判不出」这种模糊态。
 */
public final class BatchSend {

    private BatchSend() {}

    /** 单条发送状态。 */
    public static final int ST_QUEUED = 0;
    public static final int ST_SENT   = 1;
    public static final int ST_FAILED = 2;
    public static final int ST_UNKNOWN = 3;
    public static final int ST_CANCELLED = 4;

    /** 群发节奏：每条之间的基础间隔（毫秒）。 */
    public static final long GAP_MIN_MS = 3000L;
    public static final long GAP_JITTER_MS = 2000L;

    /** 一句话文本长度上限（超长直接拒绝，避免用户以为发出去了）。 */
    public static final int MAX_TEXT = 4096;

    /** 一次最多勾选多少个 bot（防手滑全选把号打爆）。 */
    public static final int MAX_RECIPIENTS = 200;

    /**
     * 一个收件人。只描述「发给谁」，不含文本（文本是整批共享的一句话）。
     * peerKind 固定为 "user"：群/频道在 toRecipients 阶段就被拒掉。
     */
    public static final class Recipient {
        public final String id;        // 目标条目 id（learned_<id> 的后缀）
        public final long did;         // Telegram peer id
        public final String title;     // 展示名（bot 名 / @用户名 / 兜底）
        public final String peerKind;  // "user" | "chat"

        public Recipient(String id, long did, String title, String peerKind) {
            this.id = id == null ? "" : id;
            this.did = did;
            this.title = title == null ? "" : title;
            this.peerKind = peerKind == null ? "user" : peerKind;
        }

        public boolean isChat() { return "chat".equals(peerKind); }
    }

    /**
     * 过滤 + 去重：只保留私聊 bot。
     *
     * 规则（顺序即优先级）：
     *  - 群/频道（peerKind=chat 或 did<0）→ 丢弃（本功能明确只发 bot）；
     *  - did<=0 → 丢弃（无效目标）；
     *  - 同一个 did 只保留第一个（去重，按输入顺序）；
     *  - 最多保留 MAX_RECIPIENTS 条。
     */
    public static List<Recipient> toRecipients(List<Recipient> in) {
        List<Recipient> out = new ArrayList<Recipient>();
        if (in == null) return out;
        java.util.Set<Long> seen = new java.util.HashSet<Long>();
        for (Recipient r : in) {
            if (r == null) continue;
            if (r.isChat() || r.did < 0) continue;
            if (r.did <= 0) continue;
            if (!seen.add(Long.valueOf(r.did))) continue;
            out.add(r);
            if (out.size() >= MAX_RECIPIENTS) break;
        }
        return out;
    }

    /** 文本是否可用（非空白、不超长）。 */
    public static boolean validText(String text) {
        return textProblem(text) == null;
    }

    /** 校验失败的原因；null 表示通过。用于 UI 给准确提示，而不是笼统「失败」。 */
    public static String textProblem(String text) {
        if (text == null || text.trim().length() == 0) return "内容为空";
        if (text.trim().length() > MAX_TEXT) return "内容超过 " + MAX_TEXT + " 字";
        return null;
    }

    /** 第 idx 条（0 起）的发送延迟：基础间隔 + 抖动，保证不会同时发出。 */
    public static long delayFor(int idx) {
        if (idx <= 0) return 0L;
        return GAP_MIN_MS * idx + (long) (Math.random() * GAP_JITTER_MS);
    }

    /** Relative sleep between consecutive dispatches. Never sleep an absolute offset repeatedly. */
    public static long stepDelayFor(int index) {
        if (index <= 0) return 0L;
        return GAP_MIN_MS + (long) (Math.random() * GAP_JITTER_MS);
    }

    /** A queued recipient must still identify the same private peer at actual send time. */
    public static boolean recipientStillMatches(long selectedDid, long currentDid, boolean chat) {
        return selectedDid > 0L && selectedDid == currentDid && !chat;
    }

    /** 估算整批耗时（秒），用于确认框里给用户一个预期。 */
    public static long estimateSeconds(int n) {
        if (n <= 1) return 0L;
        long base = GAP_MIN_MS * (n - 1);
        long jitter = (GAP_JITTER_MS / 2) * (n - 1);
        return (base + jitter) / 1000L;
    }

    /**
     * 从 Telegram 请求错误码给出人话原因；无错误返回 null。
     * 只做分类，不重试（重试由用户决定；420 直接告诉等多久）。
     */
    public static String errorLabel(int code) {
        if (code <= 0) return null;
        if (code == 420) return "触发限流，稍后再试";
        if (code == 400) return "对方拒绝或会话失效";
        if (code == 403) return "对方已屏蔽或禁止发送";
        if (code == 401) return "登录态失效";
        return "发送失败（" + code + "）";
    }

    /** 结果统计：[0]=成功 [1]=失败。只统计真正尝试过的条目。 */
    public static int[] tally(List<Integer> states) {
        int ok = 0, bad = 0;
        if (states != null) {
            for (Integer s : states) {
                if (s == null) continue;
                if (s.intValue() == ST_SENT) ok++;
                else if (s.intValue() == ST_FAILED) bad++;
            }
        }
        return new int[]{ok, bad};
    }

    /** 状态文案（给 UI 用；不翻译，交给调用方 Lang.tr）。 */
    public static String stateLabel(int st) {
        switch (st) {
            case ST_SENT: return "已发送";
            case ST_FAILED: return "失败";
            case ST_UNKNOWN: return "结果未知";
            case ST_CANCELLED: return "已取消";
            default: return "排队中";
        }
    }
}
