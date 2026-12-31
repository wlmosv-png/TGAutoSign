package io.github.wlmosv_png.tgautosign;

/**
 * 触发语境绑定 + 成功判定专项测试（2026-12-13）。
 *
 * 覆盖本轮修复的核心：Bot 回复不含签到关键词时，可靠关联补足签到语境，
 * 动作完成类证据可判成功；同时绝不因关联推测或模糊完成词制造假成功。
 *
 * 覆盖层：
 *   · 判定层：decideByStage 在各 bindMethod / taskInFlight / evidenceGrade 下的结论。
 *   · 守卫层：失败优先、否定、公告、教程、帮助、面板、未完成。
 *   · 语义层：「收到/好的/已受理」不判成功；「操作成功/已完成」仅在可靠关联下判成功。
 *
 * 持久化层（markSigned 只认 V_SIGNED）由调用方保证；本测试断言 verdict，
 * 即断言「只有 V_SIGNED 才进成功持久化」的前置条件。
 *
 * 跑法：
 *   javac -d /tmp/tcls app/src/main/java/io/github/wlmosv_png/tgautosign/SignLogic.java \
 *         app/src/main/java/io/github/wlmosv_png/tgautosign/PickEntry.java \
 *         tools/tests/ReplyContextBindingTest.java
 *   java -cp /tmp/tcls io.github.wlmosv_png.tgautosign.ReplyContextBindingTest
 */
public final class ReplyContextBindingTest {

    private static int pass = 0, fail = 0;

    public static void main(String[] args) {
        // ── contextReleased 纯逻辑：关联等级裁定 ──
        eq("rel:REPLY_TO放行", SignLogic.contextReleased(SignLogic.BIND_REPLY_TO, false, SignLogic.GRADE_CORR), true);
        eq("rel:BOT_DID在途放行", SignLogic.contextReleased(SignLogic.BIND_BOT_DID, true, SignLogic.GRADE_CORR), true);
        eq("rel:BOT_DID不在途不放行", SignLogic.contextReleased(SignLogic.BIND_BOT_DID, false, SignLogic.GRADE_CORR), false);
        eq("rel:PEER_TTL不放行", SignLogic.contextReleased(SignLogic.BIND_PEER_TTL, true, SignLogic.GRADE_CORR), false);
        eq("rel:PEER_TTL_NEWEST不放行", SignLogic.contextReleased(SignLogic.BIND_PEER_TTL_NEWEST, true, SignLogic.GRADE_CORR), false);
        eq("rel:FALLBACK不放行", SignLogic.contextReleased(SignLogic.BIND_FALLBACK, true, SignLogic.GRADE_CORR), false);
        eq("rel:AMBIGUOUS不放行", SignLogic.contextReleased(SignLogic.BIND_AMBIGUOUS, true, SignLogic.GRADE_CORR), false);
        eq("rel:NONE不放行", SignLogic.contextReleased(SignLogic.BIND_NONE, true, SignLogic.GRADE_CORR), false);
        eq("rel:证据等级不足不放行", SignLogic.contextReleased(SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_BOT), false);

        // ── 场景 1：REPLY_TO + 明确签到成功 → SIGNED ──
        eq("1.REPLY_TO+签到成功", v("🎉签到成功，积分+3", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);
        // 无关联时强词仍判成功（既有行为不退化）
        eq("1b.NONE+签到成功(强词不受影响)", v("🎉签到成功，积分+3", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_SIGNED);

        // ── 场景 2：REPLY_TO + 操作成功 → SIGNED（动作完成+可靠关联）──
        eq("2.REPLY_TO+操作成功", v("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);
        eq("2b.REPLY_TO+操作完成", v("操作完成", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);
        eq("2c.REPLY_TO+办妥了", v("办妥了", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);

        // ── 场景 3：REPLY_TO + 今日任务已完成 → SIGNED（有充分完成证据）──
        eq("3.REPLY_TO+今日任务已完成", v("今日任务已完成", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);

        // ── 场景 4/5：REPLY_TO + 收到/好的 → UNKNOWN（受理≠成功）──
        eq("4.REPLY_TO+收到", v("收到", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("5.REPLY_TO+好的", v("好的", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("4b.REPLY_TO+已受理", v("已受理", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("4c.REPLY_TO+正在处理", v("正在处理", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 6：REPLY_TO + 请先关注 → FAILED（失败优先，绑定不翻案）──
        eq("6.REPLY_TO+请先关注", v("请先关注", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_FAILED);

        // ── 场景 7：REPLY_TO + 尚未完成 → UNKNOWN（未完成优先）──
        eq("7.REPLY_TO+签到尚未完成", v("签到尚未完成", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("7b.REPLY_TO+操作成功但未完成", v("操作成功，签到未完成", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 8：NONE + 操作成功 → 不得放行 → UNKNOWN ──
        eq("8.NONE+操作成功", v("操作成功", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_UNKNOWN);
        eq("8b.NONE+已完成", v("已完成", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_UNKNOWN);
        eq("8c.NONE+已处理", v("已处理", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_UNKNOWN);

        // ── 场景 9：PEER_TTL + 操作成功 → 不得放行 → UNKNOWN ──
        eq("9.PEER_TTL+操作成功", v("操作成功", SignLogic.BIND_PEER_TTL, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("9b.PEER_TTL_NEWEST+操作成功", v("操作成功", SignLogic.BIND_PEER_TTL_NEWEST, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 10：BOT_DID 但无法证明任务归属 → 不得放行 ──
        eq("10.BOT_DID不在途+操作成功", v("操作成功", SignLogic.BIND_BOT_DID, false, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("10b.BOT_DID在途+操作成功", v("操作成功", SignLogic.BIND_BOT_DID, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);
        eq("10c.BOT_DID在途+签到成功", v("签到成功", SignLogic.BIND_BOT_DID, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);

        // ── 场景 11：多账号隔离（判定引擎按 StageInput 纯函数，无账号维度串扰）──
        // 同一文本、不同绑定，结论只由绑定决定，不引入跨账号状态。
        eq("11a.账号无关-绑定NONE", v("操作成功", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_UNKNOWN);
        eq("11b.账号无关-绑定REPLY_TO", v("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_SIGNED);

        // ── 场景 12：同会话多任务并发 AMBIGUOUS → 不绑定放行 → UNKNOWN ──
        eq("12.AMBIGUOUS+操作成功", v("操作成功", SignLogic.BIND_AMBIGUOUS, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 13：延迟回复超过 TTL（taskInFlight=false）→ 不错误绑定 ──
        eq("13.过期在途+操作成功", v("操作成功", SignLogic.BIND_BOT_DID, false, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        eq("13b.过期在途+已完成", v("已完成", SignLogic.BIND_REPLY_TO, false, SignLogic.GRADE_CORR), SignLogic.V_SIGNED); // REPLY_TO 消息级精确，不受在途限制

        // ── 场景 14：公告包含成功词 → 不误判 ──
        eq("14.REPLY_TO+公告含操作成功", v("操作成功。加入官方频道，谨防骗子，点击领取", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);
        // 公告守卫拦弱/泛成功词；强词「签到成功」在既有设计中被 RESULT_HINT 明确放行（本轮未改动，见报告）。
        eq("14b.NONE+公告含弱成功词", v("签到奖励。谨防骗子，官方频道", SignLogic.BIND_NONE, false, SignLogic.GRADE_NONE), SignLogic.V_UNKNOWN);

        // ── 场景 15：教程包含成功词 → 不误判 ──
        eq("15.REPLY_TO+教程含操作成功", v("操作成功。使用说明：每日签到可随机获得积分", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 16：同一成功回复重复到达 → 判定幂等（不重复记账由调用方 dedup 保证）──
        int r1 = v("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR);
        int r2 = v("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR);
        eq("16.重复到达幂等", r1, r2);
        eq("16b.重复到达仍SIGNED", r1, SignLogic.V_SIGNED);

        // ── 场景 17：旧任务回复晚于新任务 → 不在途不覆盖（保守）──
        eq("17.旧任务不在途+操作成功", v("操作成功", SignLogic.BIND_BOT_DID, false, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 场景 18：失败回复后又出现无关成功词 → 不错误升级（失败优先）──
        eq("18.失败+成功词", v("签到失败，操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_FAILED);
        eq("18b.否定+操作成功", v("未操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 面板展示过滤：绑定也不放行面板 ──
        eq("panel.REPLY_TO+账户信息面板", v("账户信息：操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR), SignLogic.V_UNKNOWN);

        // ── 证据等级门控：未成功关联（GRADE_BOT）不补语境 ──
        eq("grade.REPLY_TO+GRADE_BOT+操作成功", v("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_BOT), SignLogic.V_UNKNOWN);

        // ── 命中词留痕：COMPLETION 命中应带词，便于追溯 ──
        SignLogic.StageResult sr = SignLogic.decideByStage(in("操作成功", SignLogic.BIND_REPLY_TO, true, SignLogic.GRADE_CORR));
        eq("hitword.操作成功命中词", sr.hitWord, "操作成功");

        // ── r29：引用回复未命中时的降级口径（两条接收链统一）──
        eq("quote.group禁止降级", SignLogic.quoteMismatchFallback(true), false);
        eq("quote.private允许降级", SignLogic.quoteMismatchFallback(false), true);

        // ── r29：多候选「明显最新鲜」消歧（长短链共用同一纯函数）──
        eq("gap.单候选即命中", SignLogic.newestGapWinner(new long[]{1000L}, 60000L), 0);
        eq("gap.两条相隔60秒取最新", SignLogic.newestGapWinner(new long[]{1000L, 61000L}, 60000L), 1);
        eq("gap.两条相隔59秒不猜", SignLogic.newestGapWinner(new long[]{1000L, 60000L}, 60000L), -1);
        eq("gap.并发同一时刻不猜", SignLogic.newestGapWinner(new long[]{5000L, 5000L}, 60000L), -1);
        eq("gap.三条取唯一最新", SignLogic.newestGapWinner(new long[]{1000L, 50000L, 200000L}, 60000L), 2);
        eq("gap.空数组不猜", SignLogic.newestGapWinner(new long[0], 60000L), -1);
        eq("gap.null不猜", SignLogic.newestGapWinner(null, 60000L), -1);
        eq("gap.零时间戳不猜", SignLogic.newestGapWinner(new long[]{0L, 0L}, 60000L), -1);
        eq("gap.零时间戳次新不构成差距", SignLogic.newestGapWinner(new long[]{1000L, 0L}, 60000L), -1);
        eq("gap.最新为0且多条不猜", SignLogic.newestGapWinner(new long[]{0L, 0L, 0L}, 60000L), -1);

        // ── r29：判定去重键必须带账号（跨账号同群同消息不再互相吃掉）──
        String k1 = SignLogic.verdictKey("acc0_", -100123L, 88, "签到成功");
        String k2 = SignLogic.verdictKey("acc1_", -100123L, 88, "签到成功");
        eq("dedup.同账号同消息同键", k1.equals(SignLogic.verdictKey("acc0_", -100123L, 88, "签到成功")), true);
        eq("dedup.不同账号不同键", k1.equals(k2), false);
        eq("dedup.不同消息不同键", k1.equals(SignLogic.verdictKey("acc0_", -100123L, 89, "签到成功")), false);
        eq("dedup.不同会话不同键", k1.equals(SignLogic.verdictKey("acc0_", -100456L, 88, "签到成功")), false);
        eq("dedup.不同文本不同键", k1.equals(SignLogic.verdictKey("acc0_", -100123L, 88, "签到失败")), false);
        eq("dedup.null文本安全", SignLogic.verdictKey(null, -100123L, 88, null).length() > 0, true);

        System.out.println("ReplyContextBindingTest: 通过 " + pass + " 项，失败 " + fail + " 项");
        if (fail != 0) { System.out.println("FAIL"); System.exit(1); }
        System.out.println("ALL OK");
    }

    private static SignLogic.StageInput in(String reply, int bind, boolean inflight, int grade) {
        SignLogic.StageInput s = new SignLogic.StageInput();
        s.reply = reply;
        s.bindMethod = bind;
        s.taskInFlight = inflight;
        s.evidenceGrade = grade;
        return s;
    }

    private static int v(String reply, int bind, boolean inflight, int grade) {
        return SignLogic.decideByStage(in(reply, bind, inflight, grade)).verdict;
    }

    private static void eq(String what, Object got, Object want) {
        if (got == null ? want == null : got.equals(want)) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + what + ": got=" + got + " want=" + want);
        }
    }
}
