package io.github.wlmosv_png.tgautosign;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量群发纯逻辑测试（2026-12-15，BatchSend / BatchTask）。
 *
 * 覆盖：
 *   ① toRecipients：群/频道必须被剔除、无效 did 剔除、重复 did 去重、上限截断
 *   ② validText / textProblem：空、超长、正常
 *   ③ delayFor / estimateSeconds：第一条 0，后续严格递增、有抖动、估算非负
 *   ④ errorLabel：常见 TG 错误码分类（420 限流 / 400 / 403 / 0）
 *   ⑤ tally / stateLabel：状态统计
 *   ⑥ BatchTask：状态迁移、快照、取消
 *
 * 跑法：javac -d /tmp/tcls BatchSend.java BatchTask.java tools/tests/BatchSendTest.java
 *       java -cp /tmp/tcls io.github.wlmosv_png.tgautosign.BatchSendTest
 */
public final class BatchSendTest {

    private static int passed = 0;
    private static final List<String> failed = new ArrayList<String>();

    private static void tru(String what, boolean cond) {
        if (cond) passed++; else failed.add(what);
    }
    private static void eq(String what, Object got, Object want) {
        boolean ok = got == null ? want == null : got.equals(want);
        if (ok) passed++; else failed.add(what + " → 得到 " + got + "，期望 " + want);
    }

    private static BatchSend.Recipient rec(String id, long did, String title) {
        return new BatchSend.Recipient(id, did, title, "user");
    }
    private static BatchSend.Recipient chat(String id, long did, String title) {
        return new BatchSend.Recipient(id, did, title, "chat");
    }

    public static void main(String[] args) {
        toRecipientsDropsChats();
        toRecipientsDedupes();
        toRecipientsCaps();
        toRecipientsNullSafe();
        textValidation();
        delayForGrows();
        estimateSeconds();
        errorLabel();
        tallyAndStateLabel();
        BatchTask isolated = new BatchTask(99, "test", 0);
        isolated.add("isolation", 456, "Example");
        List<BatchTask.Item> frozen = isolated.snapshot();
        isolated.markSent(0, 888);
        eq("snapshot remains stable", frozen.get(0).state, BatchSend.ST_QUEUED);
        frozen.get(0).state = BatchSend.ST_FAILED;
        eq("snapshot cannot mutate task", isolated.get(0).state, BatchSend.ST_SENT);
        BatchTask.Item fetched = isolated.get(0);
        fetched.state = BatchSend.ST_FAILED;
        eq("get cannot mutate task", isolated.get(0).state, BatchSend.ST_SENT);
        BatchTask timeout = new BatchTask(100, "test", 0);
        timeout.add("a", 1, "a"); timeout.add("b", 2, "b");
        tru("begin only once", timeout.beginSend(0) && !timeout.beginSend(0));
        tru("cannot expire queued unsent", !timeout.expire(1));
        timeout.cancel();
        eq("cancel unsent explicitly", timeout.get(1).state, BatchSend.ST_CANCELLED);
        tru("cancel blocks submitted queue", !timeout.beginSend(1));
        tru("wait for in-flight, not false finished", !timeout.finishIfSettled());
        tru("timeout gives unknown", timeout.expire(0));
        eq("unknown isn't failure", timeout.tally()[1], 0);
        eq("unknown count", timeout.countState(BatchSend.ST_UNKNOWN), 1);
        tru("one completion only", timeout.finishIfSettled() && !timeout.finishIfSettled());
        timeout.markSent(0, 10);
        eq("late success can correct unknown", timeout.get(0).state, BatchSend.ST_SENT);
        taskFlow();
        taskCancel();
        taskSnapshotIsCopy();
        // 2026-12-28 回归：「一直显示排队」—— cursor 必须反映真实进度，
        // 不能让「循环结束」被当成「任务完成」。
        taskCursorOnlyCountsDone();
        taskFinishIsNotPremature();

        System.out.println("----------------------------------------");
        System.out.println("BatchSendTest: passed=" + passed + " failed=" + failed.size());
        for (String f : failed) System.out.println("  ✗ " + f);
        if (!failed.isEmpty()) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("OK");
    }

    // ① 群 / 频道一律不参与群发
    private static void toRecipientsDropsChats() {
        List<BatchSend.Recipient> in = new ArrayList<BatchSend.Recipient>();
        in.add(rec("1", 1001L, "botA"));
        in.add(chat("2", -1001L, "some group"));
        in.add(chat("3", -2002L, "some channel"));
        in.add(rec("4", 2002L, "botB"));
        List<BatchSend.Recipient> out = BatchSend.toRecipients(in);
        eq("群/频道被剔除后剩 2 个 bot", Integer.valueOf(out.size()), Integer.valueOf(2));
        eq("第一个是 botA", out.get(0).title, "botA");
        eq("第二个是 botB", out.get(1).title, "botB");
        for (BatchSend.Recipient r : out) tru("输出里没有 chat", !r.isChat());
    }

    // ② 同一个 did 只留第一个
    private static void toRecipientsDedupes() {
        List<BatchSend.Recipient> in = new ArrayList<BatchSend.Recipient>();
        in.add(rec("1", 1001L, "first"));
        in.add(rec("2", 1001L, "dup"));
        in.add(rec("3", 1002L, "other"));
        List<BatchSend.Recipient> out = BatchSend.toRecipients(in);
        eq("重复 did 被合并", Integer.valueOf(out.size()), Integer.valueOf(2));
        eq("保留的是先出现的那个", out.get(0).title, "first");
        eq("第二个仍是 other", out.get(1).title, "other");
    }

    // ③ 超上限截断
    private static void toRecipientsCaps() {
        List<BatchSend.Recipient> in = new ArrayList<BatchSend.Recipient>();
        for (int i = 0; i < BatchSend.MAX_RECIPIENTS + 30; i++) in.add(rec("i" + i, 5000L + i, "b" + i));
        List<BatchSend.Recipient> out = BatchSend.toRecipients(in);
        eq("最多 MAX_RECIPIENTS 条", Integer.valueOf(out.size()), Integer.valueOf(BatchSend.MAX_RECIPIENTS));
    }

    // ④ null / 无效 did
    private static void toRecipientsNullSafe() {
        eq("null 输入返回空列表", Integer.valueOf(BatchSend.toRecipients(null).size()), Integer.valueOf(0));
        List<BatchSend.Recipient> in = new ArrayList<BatchSend.Recipient>();
        in.add(null);
        in.add(rec("x", 0L, "zero"));
        in.add(rec("y", -5L, "neg"));
        in.add(rec("z", 777L, "ok"));
        List<BatchSend.Recipient> out = BatchSend.toRecipients(in);
        eq("null / did<=0 被丢弃，只剩 1 个", Integer.valueOf(out.size()), Integer.valueOf(1));
        eq("留下的是 did=777", Long.valueOf(out.get(0).did), Long.valueOf(777L));
    }

    // ⑤ 文本校验
    private static void textValidation() {
        tru("null 文本非法", !BatchSend.validText(null));
        tru("空串非法", !BatchSend.validText(""));
        tru("纯空白非法", !BatchSend.validText("   \n\t "));
        tru("普通文本合法", BatchSend.validText("你好"));
        eq("空串的原因", BatchSend.textProblem(""), "内容为空");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < BatchSend.MAX_TEXT + 1; i++) sb.append('a');
        tru("超长文本非法", !BatchSend.validText(sb.toString()));
        tru("超长原因含上限", BatchSend.textProblem(sb.toString()).contains(String.valueOf(BatchSend.MAX_TEXT)));
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < BatchSend.MAX_TEXT; i++) ok.append('啊');
        tru("正好 MAX_TEXT 合法", BatchSend.validText(ok.toString()));
        eq("合法文本 problem=null", BatchSend.textProblem("hi"), null);
    }

    // ⑥ 延迟：第 0 条 0，后面严格递增且有抖动
    private static void delayForGrows() {
        eq("第 0 条延迟 0", Long.valueOf(BatchSend.delayFor(0)), Long.valueOf(0L));
        eq("负索引也 0", Long.valueOf(BatchSend.delayFor(-3)), Long.valueOf(0L));
        long prev = -1;
        boolean allGrow = true;
        boolean anyJitter = false;
        for (int i = 1; i <= 8; i++) {
            long d = BatchSend.delayFor(i);
            if (d < BatchSend.GAP_MIN_MS * i) { allGrow = false; break; }
            if (d > BatchSend.GAP_MIN_MS * i + BatchSend.GAP_JITTER_MS) { allGrow = false; break; }
            if (d != BatchSend.GAP_MIN_MS * i) anyJitter = true;
            if (d <= prev) { allGrow = false; break; }
            prev = d;
        }
        tru("延迟严格递增且在 [BASE*i, BASE*i+JITTER] 区间里", allGrow);
        // 抖动是随机的：8 次都恰好等于 BASE*i 的概率极低（(1/2000)^8）
        tru("延迟带抖动（不是死板的固定值）", anyJitter);
    }

    // ⑦ 耗时估算
    private static void estimateSeconds() {
        eq("0 条耗时 0", Long.valueOf(BatchSend.estimateSeconds(0)), Long.valueOf(0L));
        eq("1 条耗时 0", Long.valueOf(BatchSend.estimateSeconds(1)), Long.valueOf(0L));
        long s2 = BatchSend.estimateSeconds(2);
        long s10 = BatchSend.estimateSeconds(10);
        tru("2 条有正耗时", s2 > 0);
        tru("10 条耗时明显大于 2 条", s10 > s2);
        tru("10 条耗时在下限附近", s10 >= 25 && s10 <= 60);
    }

    // ⑧ 错误分类
    private static void errorLabel() {
        eq("0 表示无错误", BatchSend.errorLabel(0), null);
        eq("负数表示无错误", BatchSend.errorLabel(-1), null);
        tru("420 是限流", BatchSend.errorLabel(420).contains("限流"));
        tru("400 是拒绝/失效", BatchSend.errorLabel(400).contains("拒绝"));
        tru("403 是屏蔽", BatchSend.errorLabel(403).contains("屏蔽"));
        tru("401 是登录态", BatchSend.errorLabel(401).contains("登录"));
        tru("未知码带数字", BatchSend.errorLabel(500).contains("500"));
    }

    // ⑨ 统计与状态文案
    private static void tallyAndStateLabel() {
        List<Integer> st = new ArrayList<Integer>();
        st.add(Integer.valueOf(BatchSend.ST_SENT));
        st.add(Integer.valueOf(BatchSend.ST_SENT));
        st.add(Integer.valueOf(BatchSend.ST_FAILED));
        st.add(Integer.valueOf(BatchSend.ST_QUEUED));
        st.add(null);
        int[] t = BatchSend.tally(st);
        eq("成功数", Integer.valueOf(t[0]), Integer.valueOf(2));
        eq("失败数", Integer.valueOf(t[1]), Integer.valueOf(1));
        eq("QUEUED 不计入任何一方", Integer.valueOf(t[0] + t[1]), Integer.valueOf(3));
        eq("QUEUED 文案", BatchSend.stateLabel(BatchSend.ST_QUEUED), "排队中");
        eq("SENT 文案", BatchSend.stateLabel(BatchSend.ST_SENT), "已发送");
        eq("FAILED 文案", BatchSend.stateLabel(BatchSend.ST_FAILED), "失败");
        int[] z = BatchSend.tally(null);
        eq("null 统计为 0/0", Integer.valueOf(z[0] + z[1]), Integer.valueOf(0));
    }

    // ⑩ 任务流：加人 → 发 → 收尾
    private static void taskFlow() {
        BatchTask task = new BatchTask(123L, "hello", 0);
        eq("初始 size 0", Integer.valueOf(task.size()), Integer.valueOf(0));
        task.add("1", 1001L, "botA");
        task.add("2", 1002L, "botB");
        eq("加完 2 条", Integer.valueOf(task.size()), Integer.valueOf(2));
        eq("初始 cursor 0", Integer.valueOf(task.cursor()), Integer.valueOf(0));
        task.markSent(0, 55);
        tru("第 0 条已发送", task.get(0).isSent());
        eq("msgId 写回", Integer.valueOf(task.get(0).msgId), Integer.valueOf(55));
        eq("cursor 变 1", Integer.valueOf(task.cursor()), Integer.valueOf(1));
        task.markFailed(1, "触发限流，稍后再试");
        tru("第 1 条失败", task.get(1).isFailed());
        eq("失败原因", task.get(1).err, "触发限流，稍后再试");
        eq("cursor 到 2", Integer.valueOf(task.cursor()), Integer.valueOf(2));
        int[] c = task.tally();
        eq("1 成功", Integer.valueOf(c[0]), Integer.valueOf(1));
        eq("1 失败", Integer.valueOf(c[1]), Integer.valueOf(1));
        tru("初始未 finished", !task.finished());
        task.markFinished();
        tru("markFinished 后 finished", task.finished());
        eq("空索引不炸", null, task.get(99));
        eq("负索引不炸", null, task.get(-1));
    }

    // ⑪ 取消
    private static void taskCancel() {
        BatchTask task = new BatchTask(1L, "x", 0);
        task.add("1", 1001L, "botA");
        tru("初始未取消", !task.cancelled());
        task.cancel();
        tru("cancel 后 cancelled", task.cancelled());
        // 取消后仍可标记已有条目（已发出的不回滚）
        task.markSent(0, 7);
        tru("取消后已发出的记录仍保留", task.get(0).isSent());
    }

    // ⑫ snapshot 是副本：外部改快照不影响任务
    private static void taskSnapshotIsCopy() {
        BatchTask task = new BatchTask(1L, "x", 0);
        task.add("1", 1001L, "botA");
        List<BatchTask.Item> snap = task.snapshot();
        eq("快照 1 条", Integer.valueOf(snap.size()), Integer.valueOf(1));
        task.add("2", 1002L, "botB");
        eq("新增后快照不变（是副本）", Integer.valueOf(snap.size()), Integer.valueOf(1));
        eq("任务本身变 2 条", Integer.valueOf(task.size()), Integer.valueOf(2));
        snap.clear();
        eq("清空快照不影响任务", Integer.valueOf(task.size()), Integer.valueOf(2));
    }

    // ⑬ 2026-12-28 「一直显示排队」回归：cursor 只数有结果的
    private static void taskCursorOnlyCountsDone() {
        BatchTask t = new BatchTask(1L, "x", 0);
        t.add("1", 1001L, "a");
        t.add("2", 1002L, "b");
        t.add("3", 1003L, "c");
        eq("全排队时 cursor=0", Integer.valueOf(t.cursor()), Integer.valueOf(0));
        t.markSent(0, 1);
        eq("发出 1 条 cursor=1", Integer.valueOf(t.cursor()), Integer.valueOf(1));
        t.markFailed(1, "x");
        eq("失败 1 条 cursor=2", Integer.valueOf(t.cursor()), Integer.valueOf(2));
        eq("还有 1 条没结果 → 未完成", Boolean.valueOf(t.finished()), Boolean.FALSE);
        t.markSent(2, 2);
        eq("全部有结果 cursor=3", Integer.valueOf(t.cursor()), Integer.valueOf(3));
    }

    // ⑭ 2026-12-28 「提前完成」回归：finished 必须由调用方在所有条目有结果后才设
    private static void taskFinishIsNotPremature() {
        BatchTask t = new BatchTask(1L, "x", 0);
        t.add("1", 1001L, "a");
        t.add("2", 1002L, "b");
        // 模拟旧 bug：循环刚结束就 markFinished（此时 2 条都还在 QUEUED）
        eq("未发完不算完成", Boolean.valueOf(t.cursor() >= t.size()), Boolean.FALSE);
        t.markSent(0, 9);
        eq("只发 1 条仍不算完成", Boolean.valueOf(t.cursor() >= t.size()), Boolean.FALSE);
        t.markSent(1, 10);
        eq("两条都有结果才算完成", Boolean.valueOf(t.cursor() >= t.size()), Boolean.TRUE);
        t.markFinished();
        tru("markFinished 后是 finished", t.finished());
    }

}
