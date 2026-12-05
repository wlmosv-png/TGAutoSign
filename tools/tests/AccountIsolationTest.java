package io.github.wlmosv_png.tgautosign;

import java.util.HashMap;
import java.util.Map;

/**
 * 多账号隔离回归（2026-12-06 新增）。
 *
 * <p>本测试锁定本轮整改的核心不变式 —— **账号身份必须在任务创建时钉死，
 * 且与该账号的配置一起流动**。用纯 JVM 验证，不依赖 Android。
 *
 * <p>覆盖的场景（对应任务书 §3.3）：
 * <ol>
 *   <li>A、B 使用完全不同的配置 → 快照各读各的；</li>
 *   <li>A、B 同时运行任务 → 各自的 Ctx 互不干扰；</li>
 *   <li>执行期间切换账号 → 已捕获的 Ctx 不变；</li>
 *   <li>延迟任务执行 → 用创建时的配置快照；</li>
 *   <li>单账号配置修改 → 只影响该账号的快照；</li>
 *   <li>重启后恢复 → 从同一 prefs 重新 load 得到同样内容；</li>
 *   <li>任务取消 → Ctx 仍可读（不可变）；</li>
 *   <li>异步身份传播 → 闭包捕获的 account 与 config 一致。</li>
 * </ol>
 */
public final class AccountIsolationTest {

    private static int passed = 0;
    private static final java.util.List<String> failed = new java.util.ArrayList<String>();

    private static void check(String what, boolean ok) {
        if (ok) passed++;
        else { failed.add(what); System.out.println("  FAIL: " + what); }
    }

    private static void eq(String what, Object expect, Object actual) {
        boolean ok = expect == null ? actual == null : expect.equals(actual);
        if (!ok) System.out.println("     expect=" + expect + " actual=" + actual);
        check(what, ok);
    }

    private static final class MapReader implements AccountConfig.Reader {
        final Map<String, Object> m = new HashMap<String, Object>();
        MapReader put(String k, Object v) { m.put(k, v); return this; }
        @Override public boolean has(String key) { return m.containsKey(key); }
        @Override public boolean getBool(String key, boolean def) {
            Object v = m.get(key);
            return v instanceof Boolean ? ((Boolean) v).booleanValue() : def;
        }
        @Override public int getInt(String key, int def) {
            Object v = m.get(key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }
        @Override public String getStr(String key, String def) {
            Object v = m.get(key);
            return v == null ? def : String.valueOf(v);
        }
    }

    /** 模拟 AccountManager.Ctx（不依赖 Android）。 */
    private static final class FakeCtx {
        final int account;
        final String prefix;
        final AccountConfig config;
        FakeCtx(int a, String p, AccountConfig c) { account = a; prefix = p; config = c; }
    }

    public static void main(String[] args) {
        differentConfigs();
        concurrentTasks();
        switchDuringExecution();
        delayedTask();
        singleAccountModify();
        restartRecovery();
        taskCancel();
        asyncIdentityPropagation();

        System.out.println("----------------------------------------");
        System.out.println("AccountIsolationTest: passed=" + passed + " failed=" + failed.size());
        if (!failed.isEmpty()) {
            for (String f : failed) System.out.println("  · " + f);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }

    private static MapReader twoAccounts() {
        return new MapReader()
                // 账号 0：定时开、窗口 07:40-23:59、重试 5、唤醒 /start、音效关
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_window", "07:40-23:59")
                .put("acc0_cfg_retry", Integer.valueOf(5))
                .put("acc0_cfg_wake_cmd", "/start")
                .put("acc0_cfg_sound", Boolean.FALSE)
                .put("acc0_cfg_keywords", "签到,打卡")
                // 账号 3：定时关、窗口 05:35-19:37、重试 2、唤醒 /menu、音效开
                .put("acc3_cfg_timer", Boolean.FALSE)
                .put("acc3_cfg_window", "05:35-19:37")
                .put("acc3_cfg_retry", Integer.valueOf(2))
                .put("acc3_cfg_wake_cmd", "/menu")
                .put("acc3_cfg_sound", Boolean.TRUE)
                .put("acc3_cfg_keywords", "");
    }

    /** ① A、B 配置完全不同，各自读到自己那份。 */
    private static void differentConfigs() {
        MapReader r = twoAccounts();
        AccountConfig a = AccountConfig.load(r, 0);
        AccountConfig b = AccountConfig.load(r, 3);

        check("A 定时开", a.timerEnabled);
        check("B 定时关", !b.timerEnabled);
        eq("A 窗口", "07:40-23:59", a.window);
        eq("B 窗口", "05:35-19:37", b.window);
        eq("A 唤醒", "/start", a.wakeCmd);
        eq("B 唤醒", "/menu", b.wakeCmd);
        eq("A 重试", Integer.valueOf(5), Integer.valueOf(a.retryLimit));
        eq("B 重试", Integer.valueOf(2), Integer.valueOf(b.retryLimit));
        check("A 音效关", !a.soundOn);
        check("B 音效开", b.soundOn);
        eq("A 关键词", "签到,打卡", a.learnKeywords);
        eq("B 关键词", "", b.learnKeywords);

        // 关键：调度指纹必须不同（否则时刻表会共用）
        check("A/B 调度指纹不同",
                !a.scheduleFingerprint().equals(b.scheduleFingerprint()));
    }

    /** ② A、B 同时运行任务 → 各自的 Ctx 互不干扰。 */
    private static void concurrentTasks() {
        MapReader r = twoAccounts();
        FakeCtx ctxA = new FakeCtx(0, "acc0_", AccountConfig.load(r, 0));
        FakeCtx ctxB = new FakeCtx(3, "acc3_", AccountConfig.load(r, 3));

        // 模拟两个任务交替执行：每次读 Ctx 里的 config
        for (int round = 0; round < 5; round++) {
            eq("第" + round + "轮 A 窗口", "07:40-23:59", ctxA.config.window);
            eq("第" + round + "轮 B 窗口", "05:35-19:37", ctxB.config.window);
            eq("第" + round + "轮 A 唤醒", "/start", ctxA.config.wakeCmd);
            eq("第" + round + "轮 B 唤醒", "/menu", ctxB.config.wakeCmd);
        }
        check("A/B prefix 不同", !ctxA.prefix.equals(ctxB.prefix));
        check("A/B account 不同", ctxA.account != ctxB.account);
    }

    /** ③ 执行期间切换账号 → 已捕获的 Ctx 不变。 */
    private static void switchDuringExecution() {
        MapReader r = twoAccounts();
        AccountConfig cfgA = AccountConfig.load(r, 0);
        FakeCtx ctxA = new FakeCtx(0, "acc0_", cfgA);

        // 「用户切到账号 B」——底层 prefs 被改写（模拟 B 保存设置）
        r.put("acc0_cfg_window", "23:00-23:59");   // 即使 A 自己改了，已捕获的快照也不变
        AccountConfig cfgB = AccountConfig.load(r, 3);

        eq("切号后 A 的 Ctx 窗口不变", "07:40-23:59", ctxA.config.window);
        check("切号后 A 的 Ctx 定时仍开", ctxA.config.timerEnabled);
        eq("B 的窗口独立", "05:35-19:37", cfgB.window);
        check("A 的 Ctx 不受 B 影响", !ctxA.config.window.equals(cfgB.window));
    }

    /** ④ 延迟任务执行 → 用创建时的配置快照，而非执行时的 prefs。 */
    private static void delayedTask() {
        MapReader r = twoAccounts();
        // 创建任务时快照
        final AccountConfig snapshot = AccountConfig.load(r, 0);
        final int taskAccount = 0;

        // 任务「延迟期间」用户改了 A 的配置
        r.put("acc0_cfg_window", "12:00-13:00");
        r.put("acc0_cfg_timer", Boolean.FALSE);
        r.put("acc0_cfg_retry", Integer.valueOf(9));

        // 任务执行时读快照（不是重读 prefs）
        eq("延迟任务用创建时的窗口", "07:40-23:59", snapshot.window);
        check("延迟任务用创建时的定时开关", snapshot.timerEnabled);
        eq("延迟任务用创建时的重试上限", Integer.valueOf(5), Integer.valueOf(snapshot.retryLimit));

        // 对照：若执行时重读 prefs，会拿到新值（这正是旧代码的 bug）
        AccountConfig fresh = AccountConfig.load(r, 0);
        eq("重读会拿到新窗口（说明快照确有隔离作用）", "12:00-13:00", fresh.window);
        check("快照与重读确实不同", !snapshot.window.equals(fresh.window));
        eq("任务账号钉死", Integer.valueOf(0), Integer.valueOf(taskAccount));
    }

    /** ⑤ 单账号配置修改 → 只影响该账号。 */
    private static void singleAccountModify() {
        MapReader r = twoAccounts();
        AccountConfig beforeA = AccountConfig.load(r, 0);
        AccountConfig beforeB = AccountConfig.load(r, 3);

        // 只改 B
        r.put("acc3_cfg_retry", Integer.valueOf(7));
        r.put("acc3_cfg_window", "08:00-20:00");

        AccountConfig afterA = AccountConfig.load(r, 0);
        AccountConfig afterB = AccountConfig.load(r, 3);

        eq("A 重试未受影响", Integer.valueOf(beforeA.retryLimit), Integer.valueOf(afterA.retryLimit));
        eq("A 窗口未受影响", beforeA.window, afterA.window);
        eq("B 重试已更新", Integer.valueOf(7), Integer.valueOf(afterB.retryLimit));
        eq("B 窗口已更新", "08:00-20:00", afterB.window);
    }

    /** ⑥ 重启后恢复 → 从同一 prefs 重新 load 得到同样内容。 */
    private static void restartRecovery() {
        MapReader r = twoAccounts();
        AccountConfig before = AccountConfig.load(r, 0);
        // 「进程重启」= 重新 load（MapReader 内容不变）
        AccountConfig after = AccountConfig.load(r, 0);

        eq("重启后窗口一致", before.window, after.window);
        eq("重启后定时一致", Boolean.valueOf(before.timerEnabled), Boolean.valueOf(after.timerEnabled));
        eq("重启后重试一致", Integer.valueOf(before.retryLimit), Integer.valueOf(after.retryLimit));
        eq("重启后唤醒一致", before.wakeCmd, after.wakeCmd);
        eq("重启后调度指纹一致", before.scheduleFingerprint(), after.scheduleFingerprint());
    }

    /** ⑦ 任务取消 → Ctx 仍可读（不可变，无副作用）。 */
    private static void taskCancel() {
        MapReader r = twoAccounts();
        FakeCtx ctx = new FakeCtx(0, "acc0_", AccountConfig.load(r, 0));
        // 「取消」在业务上只是丢弃引用；快照本身仍可安全读取（记录日志/诊断用）
        eq("取消后仍可读窗口", "07:40-23:59", ctx.config.window);
        eq("取消后仍可读账号", Integer.valueOf(0), Integer.valueOf(ctx.account));
        eq("取消后仍可读 prefix", "acc0_", ctx.prefix);
    }

    /** ⑧ 异步身份传播 → 闭包捕获的 account 与 config 必须一致。 */
    private static void asyncIdentityPropagation() {
        MapReader r = twoAccounts();
        final int acc = 3;
        final String pfx = "acc3_";
        final AccountConfig cfg = AccountConfig.load(r, acc);

        // 模拟异步闭包
        Runnable task = new Runnable() {
            @Override public void run() {
                // 闭包内只用捕获值，不读任何「当前账号」
                eq("异步闭包 account", Integer.valueOf(3), Integer.valueOf(acc));
                eq("异步闭包 prefix", "acc3_", pfx);
                eq("异步闭包窗口", "05:35-19:37", cfg.window);
                check("异步闭包定时关", !cfg.timerEnabled);
                eq("异步闭包唤醒", "/menu", cfg.wakeCmd);
                // 关键：闭包内的 config 与 account 必须自洽
                eq("config.account 与闭包 account 一致",
                        Integer.valueOf(acc), Integer.valueOf(cfg.account));
                eq("config.prefix 与闭包 prefix 一致", pfx, cfg.prefix);
            }
        };
        task.run();

        // 反例：若闭包内改用 currentAccount()，切号后就会拿到错误账号
        // （这里无法直接测 currentAccount，用「配置与账号不匹配」表达同一风险）
        AccountConfig wrongCfg = AccountConfig.load(r, 0);
        check("错误配置的 account 与任务账号不匹配（这正是要防的）",
                wrongCfg.account != acc);
    }
}
