package io.github.wlmosv_png.tgautosign;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次群发的任务状态（内存态，不落盘）。
 *
 * 为什么不落盘：群发是一次性动作，进度意义只在当下。重启后残留的「上次发到一半」
 * 反而会让用户误以为还要继续 —— 而实际到底发没发出去，看 Telegram 会话最准。
 *
 * 线程模型：
 *   - UI 线程建任务（newBatch → add → finalize），
 *   - 发送在独立线程逐个执行，写回状态用 synchronized，
 *   - UI 每 300ms 读一次快照刷新。
 */
public final class BatchTask {

    /** 正在进行的批次（null = 当前没有群发）。UI 与发送线程共享，读写都加锁。 */
    private static BatchTask current;

    private final long batchId;
    private final String text;
    private final int account;
    private final long startedAt;
    private final List<Item> items = new ArrayList<Item>();

    private volatile boolean cancelled = false;
    private volatile boolean finished = false;
    private volatile boolean abandoned = false;

    public static final class Item {
        public final String id;
        public final long did;
        public final String title;
        public int state = BatchSend.ST_QUEUED;   // ST_QUEUED / ST_SENT / ST_FAILED
        public String err;                         // 失败原因（人话），null = 无
        public boolean submitted;
        public int msgId;                          // 成功后回执消息 id（0 = 未取到）

        Item(String id, long did, String title) {
            this.id = id == null ? "" : id;
            this.did = did;
            this.title = title == null ? "" : title;
        }

        private Item copy() {
            Item out = new Item(id, did, title);
            out.state = state; out.err = err; out.msgId = msgId; out.submitted = submitted;
            return out;
        }

        public boolean isSent()   { return state == BatchSend.ST_SENT; }
        public boolean isFailed() { return state == BatchSend.ST_FAILED; }
    }

    public BatchTask(long batchId, String text, int account) {
        this.batchId = batchId;
        this.text = text == null ? "" : text;
        this.account = account;
        this.startedAt = System.currentTimeMillis();
    }

    public long id()        { return batchId; }
    public String text()    { return text; }
    public int account()    { return account; }
    public long startedAt() { return startedAt; }

    public boolean cancelled() { return cancelled; }
    public boolean finished()  { return finished; }

    public synchronized void cancel() {
        cancelled = true;
        for (Item it : items) if (it.state == BatchSend.ST_QUEUED && !it.submitted) it.state = BatchSend.ST_CANCELLED;
    }
    public synchronized boolean beginSend(int idx) {
        if (cancelled || finished || idx < 0 || idx >= items.size()) return false;
        Item it=items.get(idx);
        if(it.state!=BatchSend.ST_QUEUED || it.submitted)return false;
        it.submitted=true;return true;
    }
    /** Callback timeout is unknown, not proof of failure. A late callback can still correct it. */
    public synchronized boolean expire(int idx) {
        if(idx<0 || idx>=items.size())return false;
        Item it=items.get(idx);
        if(!it.submitted || it.state!=BatchSend.ST_QUEUED)return false;
        it.state=BatchSend.ST_UNKNOWN;return true;
    }
    public synchronized int countState(int state) {
        int n=0;for(Item it:items)if(it.state==state)n++;return n;
    }
    public synchronized boolean finishIfSettled() {
        if(finished || cursor()<size()) return false;
        finished=true; return true;
    }
    /** Host instance stopped: do not replay this in-memory operation on restart. */
    public synchronized void abandon() {
        if (abandoned) return;
        abandoned = true;
        cancelled = true;
        for (Item it : items) if (it.state == BatchSend.ST_QUEUED) {
            it.state = it.submitted ? BatchSend.ST_UNKNOWN : BatchSend.ST_CANCELLED;
        }
        finished = true;
    }
    public boolean abandoned() { return abandoned; }
    public void markFinished() { finished = true; }

    /** 登记一个待发收件人（已在 BatchSend.toRecipients 过滤去重过）。 */
    public synchronized void add(String id, long did, String title) {
        items.add(new Item(id, did, title));
    }

    public synchronized int size() { return items.size(); }

    public synchronized Item get(int idx) {
        return (idx >= 0 && idx < items.size()) ? items.get(idx).copy() : null;
    }

    /** 复制一份只读快照，供 UI 渲染（避免与发送线程交叉）。 */
    public synchronized List<Item> snapshot() {
        List<Item> out = new ArrayList<Item>();
        for (Item item : items) out.add(item.copy());
        return out;
    }

    /** 第 idx 条：已发出且拿到回执。 */
    public synchronized void markSent(int idx, int msgId) {
        if (abandoned) return;
        Item it = idx >= 0 && idx < items.size() ? items.get(idx) : null;
        if (it == null) return;
        it.state = BatchSend.ST_SENT;
        it.msgId = msgId;
        it.err = null;
    }

    /** 第 idx 条：失败（err 为人话原因）。 */
    public synchronized void markFailed(int idx, String err) {
        if (abandoned) return;
        Item it = idx >= 0 && idx < items.size() ? items.get(idx) : null;
        if (it == null) return;
        it.state = BatchSend.ST_FAILED;
        it.err = err == null ? "发送失败" : err;
    }

    /** [成功数, 失败数]。 */
    public synchronized int[] tally() {
        int ok = 0, bad = 0;
        for (Item it : items) {
            if (it.isSent()) ok++;
            else if (it.isFailed()) bad++;
        }
        return new int[]{ok, bad};
    }

    /** 当前正在处理第几条（0 起）；全部完成时等于 size()。仅用于进度文案。 */
    public synchronized int cursor() {
        int n = 0;
        for (Item it : items) {
            if (it.state != BatchSend.ST_QUEUED) n++;
        }
        return n;
    }

    // ── 全局当前批次句柄 ──────────────────────────────────────────────
    public static synchronized BatchTask current() { return current; }

    public static synchronized void setCurrent(BatchTask t) { current = t; }

    public static synchronized void clearCurrent() { current = null; }
}
