package io.github.wlmosv_png.tgautosign;

import java.util.ArrayList;
import java.util.List;

/**
 * NonConclusionHistoryTest —— 非结论阶段（S4）对「累计」历史统计的识别回归（2026-12-13 审计 C1）。
 *
 * 背景（真机漏判，docs/AUDIT-174-RUNTIME-STABILITY.md）：
 *   2026-12-13 00:18:54，账号2 向 bot 8676907870 发出签到指令，bot 回复：
 *
 *     ✅✅ 签到成功 ✅✅ 🎁 获得奖励: 5 金币 💰 当前金币: 105.00 📅 累计注册天数: 22 天
 *
 *   回复前半句是明确的「签到成功」，却被判 UNKNOWN：
 *   NON_CONCLUSION_EFFECTIVE 里含裸词「累计」，S4 命中后 nonConclusionObject
 *   只看**含「累计」的那个分句**（"累计注册天数: 22 天"）——里面既无签到动作词
 *   也无其他业务词 → 返回 NCOBJ_UNKNOWN → S4 保守短路，成功侧 S7 根本没执行。
 *   结果：明确说签到成功的回复被丢弃，目标转「待确认」，当天不计已签。
 *
 * 修复：nonConclusionObject 增加「累计 + 统计名词/数字 → NCOBJ_HISTORY」识别，
 * 走 S4 的**放行**分支（落空继续 DUP/SUCCESS）。
 *
 * 本测试守两条：
 *   ① **修漏判**：上面那条真实回复必须判 SIGNED；
 *   ② **不引入假成功**：只含统计、不含成功词的回复仍须 UNKNOWN；
 *      「累计」单独出现（无统计名词无数字）仍须保守 UNKNOWN；
 *      未完成词仍优先于「累计」识别。
 *
 * 纯逻辑、零依赖，javac + java 直接跑；退出码 0 = 全过。
 */
public final class NonConclusionHistoryTest {

    private static int passed = 0;
    private static final List<String> failed = new ArrayList<String>();

    /** 真机那条回复（逐字来自 run-20261213.log 00:18:54）。 */
    static final String REAL_REPLY =
            "✅✅ 签到成功 ✅✅ 🎁 获得奖励: 5 金币 💰 当前金币: 105.00 📅 累计注册天数: 22 天";

    public static void main(String[] args) {
        c1RealReplyNowSigned();
        statisticsOnlyStillUnknown();
        bareCumulativeStillConservative();
        notCompletedStillWins();
        commaSeparatedCumulative();
        historyStatStillHistory();
        successWithoutCumulativeUnchanged();
        p01HelpDescNotSuccess();

        System.out.println();
        System.out.println("NonConclusionHistoryTest: 通过 " + passed + " 项，失败 " + failed.size() + " 项");
        if (!failed.isEmpty()) {
            for (String f : failed) System.out.println("  FAIL " + f);
            System.exit(1);
        }
    }

    // ════════════════════════════════════════════════════════════
    // ① 修漏判
    // ════════════════════════════════════════════════════════════

    static void c1RealReplyNowSigned() {
        SignLogic.StageResult r = judge(REAL_REPLY);
        eq("C1 真实回复 → SIGNED", SignLogic.V_SIGNED, r.verdict);
        eq("C1 命中词 = 签到成功", "签到成功", r.hitWord);
        eq("C1 走成功侧 S7（不是 S4 拦截）", SignLogic.STAGE_SUCCESS, r.stage);
    }

    static void commaSeparatedCumulative() {
        // 分句用逗号切开时同样要放行（objClauseRangeOf 是逗号感知的）
        SignLogic.StageResult r = judge("✅✅ 签到成功 ✅✅，累计注册天数: 22 天");
        eq("逗号分句 + 累计统计 → SIGNED", SignLogic.V_SIGNED, r.verdict);
    }

    // ════════════════════════════════════════════════════════════
    // ② 不引入假成功
    // ════════════════════════════════════════════════════════════

    static void statisticsOnlyStillUnknown() {
        // 只有统计、没有成功词 → 放行后 S7 仍无命中 → 必须还是 UNKNOWN
        SignLogic.StageResult r = judge("📅 累计注册天数: 22 天");
        eq("纯统计（无成功词）→ 仍 UNKNOWN", SignLogic.V_UNKNOWN, r.verdict);
    }

    static void bareCumulativeStillConservative() {
        // 「累计」单独出现：无统计名词、无数字 → 不得放宽
        SignLogic.StageResult r = judge("签到成功，累计");
        eq("裸「累计」（无统计名词无数字）→ 仍 UNKNOWN", SignLogic.V_UNKNOWN, r.verdict);
    }

    static void notCompletedStillWins() {
        // 未完成词在「累计」识别**之前**判定，不得被历史统计放行覆盖
        SignLogic.StageResult r = judge("累计签到尚未完成，明天再来");
        eq("未完成词优先于累计统计 → 仍 UNKNOWN", SignLogic.V_UNKNOWN, r.verdict);
    }

    static void historyStatStillHistory() {
        // 原有历史统计识别（已签到 N 次）行为不变
        SignLogic.StageResult r = judge("✅ 签到成功，已签到 5 次");
        eq("已签到 N 次 + 成功词 → SIGNED", SignLogic.V_SIGNED, r.verdict);
        // 「已签到」本身走 DUP 阶段（今日已签语义），既有行为，不得被本次改动影响
        SignLogic.StageResult r2 = judge("已签到 5 次");
        eq("仅已签到 N 次 → DUP 判 SIGNED（既有语义）", SignLogic.V_SIGNED, r2.verdict);
        // 「累计」型历史统计：放行后若无成功词，仍不得凭空判成功
        SignLogic.StageResult r3 = judge("累计签到 5 次");
        eq("仅累计统计（无成功词）→ 仍 UNKNOWN", SignLogic.V_UNKNOWN, r3.verdict);
        SignLogic.StageResult r4 = judge("累计注册天数: 22 天，请明日再来");
        eq("累计统计 + 明日提醒（无成功词）→ 仍 UNKNOWN", SignLogic.V_UNKNOWN, r4.verdict);
    }

    static void successWithoutCumulativeUnchanged() {
        SignLogic.StageResult r = judge("✅ 签到成功！您获得 2 积分！目前共有 24 积分。");
        eq("无累计的普通成功回复 → SIGNED", SignLogic.V_SIGNED, r.verdict);
    }

    // ════════════════════════════════════════════════════════════
    // P01：功能说明语域不得判成功（2026-12-12 真机假成功）
    // ════════════════════════════════════════════════════════════

    static void p01HelpDescNotSuccess() {
        // 真机那条：功能说明，命中泛词「签到奖励」曾被判成功
        SignLogic.StageResult r = judge(
                "💡 每日签到 /qd 每天签到领盒能，连续签到奖励翻倍"
                        + " 高军衔签到能拿更多盒能 配合每日免费查询次数，省着用查不完");
        eq("P01 功能说明 → 不判成功", SignLogic.V_UNKNOWN, r.verdict);

        // 反例保护：真结果里带「每日签到」等字样必须照旧判成功，
        // 守卫只收指令式/规则式措辞，不得误伤。
        SignLogic.StageResult r2 = judge("✅ 每日签到成功！获得 5 积分");
        eq("真结果「每日签到成功」→ 仍 SIGNED", SignLogic.V_SIGNED, r2.verdict);

        SignLogic.StageResult r3 = judge("签到成功！ 此次签到获得积分:6 要试试轰炸吗？您当前可以轰炸83次");
        eq("真结果「签到成功」→ 仍 SIGNED", SignLogic.V_SIGNED, r3.verdict);

        SignLogic.StageResult r4 = judge("✨ [ 今日已配给 ] 今日已领取（间隔24小时） 距下次签到: 0小时");
        eq("真结果「已领取」→ 仍 SIGNED", SignLogic.V_SIGNED, r4.verdict);
    }

    // ════════════════════════════════════════════════════════════
    // 工具
    // ════════════════════════════════════════════════════════════

    /** 按生产入口 decideByStage 组装：词表用内置（签到成功 在其中）。 */
    static SignLogic.StageResult judge(String reply) {
        SignLogic.StageInput in = new SignLogic.StageInput();
        in.reply = reply;
        in.okWords = SignLogic.OK_WORDS_DEFAULT;
        in.failWords = SignLogic.FAIL_WORDS_DEFAULT;
        in.dupWords = null;
        in.userFailWords = null;
        return SignLogic.decideByStage(in);
    }

    static void eq(String name, Object expect, Object actual) {
        boolean ok = (expect == null) ? actual == null : expect.equals(actual);
        if (ok) passed++;
        else failed.add(name + "（期望 " + expect + "，实际 " + actual + "）");
    }
}
