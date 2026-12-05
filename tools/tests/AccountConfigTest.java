package io.github.wlmosv_png.tgautosign;

import java.util.HashMap;
import java.util.Map;

/**
 * AccountConfig 快照不变式回归（2026-12-06 新增）。
 *
 * <p>本测试**真正执行** AccountConfig 的装载逻辑 —— 不是"读代码后的静态结论"。
 * 它用纯 JVM 的 Map 实现 {@link AccountConfig.Reader}，
 * 不依赖 Android / SharedPreferences，因此可在 build.sh 里直接 javac + java 跑。
 *
 * <p>锁定的不变式：
 * <ol>
 *   <li>同一 prefs、不同账号 → 快照内容可以不同，且互不影响（账号隔离）；</li>
 *   <li>快照构造后 prefs 再变化 → 已构造的快照不变（不可变性）；</li>
 *   <li>键名回退链与 cfgBool/cfgStr/cfgInt 完全一致（迁移期新旧路径必须同值）；</li>
 *   <li>缺省值正确（不因缺键而错乱）；</li>
 *   <li>调度指纹只包含影响排期的字段。</li>
 * </ol>
 */
public final class AccountConfigTest {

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

    /** Map 支撑的 Reader（模拟 SharedPreferences）。 */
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

    public static void main(String[] args) {
        accountIsolation();
        immutability();
        fallbackChain();
        defaults();
        fingerprintScope();
        wakeCmdIsolation();
        soundIsolation();

        System.out.println("----------------------------------------");
        System.out.println("AccountConfigTest: passed=" + passed + " failed=" + failed.size());
        if (!failed.isEmpty()) {
            for (String f : failed) System.out.println("  · " + f);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }

    /** ① 账号隔离：A、B 配置完全不同，各自读到自己那份。 */
    private static void accountIsolation() {
        MapReader r = new MapReader()
                .put("acc0_cfg_window", "07:40-23:59")
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_retry", Integer.valueOf(5))
                .put("acc3_cfg_window", "05:35-19:37")
                .put("acc3_cfg_timer", Boolean.FALSE)
                .put("acc3_cfg_retry", Integer.valueOf(2));

        AccountConfig a = AccountConfig.load(r, 0);
        AccountConfig b = AccountConfig.load(r, 3);

        eq("A 窗口", "07:40-23:59", a.window);
        eq("B 窗口", "05:35-19:37", b.window);
        check("A 定时开", a.timerEnabled);
        check("B 定时关", !b.timerEnabled);
        eq("A 重试上限", Integer.valueOf(5), Integer.valueOf(a.retryLimit));
        eq("B 重试上限", Integer.valueOf(2), Integer.valueOf(b.retryLimit));
        eq("A prefix", "acc0_", a.prefix);
        eq("B prefix", "acc3_", b.prefix);
        eq("A account", Integer.valueOf(0), Integer.valueOf(a.account));
        eq("B account", Integer.valueOf(3), Integer.valueOf(b.account));
    }

    /** ② 不可变性：快照构造后，底层数据再变也不影响它。 */
    private static void immutability() {
        MapReader r = new MapReader()
                .put("acc0_cfg_window", "08:00-20:00")
                .put("acc0_cfg_timer", Boolean.TRUE);
        AccountConfig snap = AccountConfig.load(r, 0);
        eq("快照窗口（改前）", "08:00-20:00", snap.window);

        // 模拟「用户改设置 / 切号」——底层被改写
        r.put("acc0_cfg_window", "23:00-23:59");
        r.put("acc0_cfg_timer", Boolean.FALSE);

        eq("快照窗口（底层改后仍不变）", "08:00-20:00", snap.window);
        check("快照定时开关（底层改后仍不变）", snap.timerEnabled);

        // 重新 load 才反映新值
        AccountConfig fresh = AccountConfig.load(r, 0);
        eq("新快照窗口（反映新值）", "23:00-23:59", fresh.window);
        check("新快照定时关", !fresh.timerEnabled);
    }

    /** ③ 回退链：账号级 → 全局 jmb_* → 代码默认，与 cfgXxx 同规则。 */
    private static void fallbackChain() {
        // 账号级有值 → 用账号级
        MapReader r1 = new MapReader()
                .put("acc0_cfg_retry", Integer.valueOf(9))
                .put("jmb_retry", Integer.valueOf(3));
        eq("账号级优先", Integer.valueOf(9), Integer.valueOf(AccountConfig.load(r1, 0).retryLimit));

        // 账号级无、全局有 → 用全局
        MapReader r2 = new MapReader().put("jmb_retry", Integer.valueOf(3));
        eq("全局兜底", Integer.valueOf(3), Integer.valueOf(AccountConfig.load(r2, 0).retryLimit));

        // 都没有 → 代码默认
        MapReader r3 = new MapReader();
        eq("代码默认", Integer.valueOf(5), Integer.valueOf(AccountConfig.load(r3, 0).retryLimit));

        // 字符串同理
        MapReader r4 = new MapReader()
                .put("acc0_cfg_wake_cmd", "/start")
                .put("jmb_wake_cmd", "/menu");
        eq("字符串账号级优先", "/start", AccountConfig.load(r4, 0).wakeCmd);

        MapReader r5 = new MapReader().put("jmb_wake_cmd", "/menu");
        eq("字符串全局兜底", "/menu", AccountConfig.load(r5, 0).wakeCmd);

        // 布尔同理
        MapReader r6 = new MapReader()
                .put("acc0_cfg_timer", Boolean.FALSE)
                .put("jmb_timer", Boolean.TRUE);
        check("布尔账号级优先（false 覆盖 true）", !AccountConfig.load(r6, 0).timerEnabled);
    }

    /** ④ 缺省值：空 prefs 时所有字段必须是合理默认，不能崩、不能错乱。 */
    private static void defaults() {
        AccountConfig c = AccountConfig.load(new MapReader(), 1);
        eq("默认窗口", "", c.window);
        check("默认定时关", !c.timerEnabled);
        eq("默认间隔", Integer.valueOf(0), Integer.valueOf(c.gapMinutes));
        check("默认补签关", !c.missBack);
        eq("默认补签截止", Integer.valueOf(23 * 60), Integer.valueOf(c.missDeadlineMin));
        check("默认打开即签", c.catchupOnOpen);
        eq("默认重试上限", Integer.valueOf(5), Integer.valueOf(c.retryLimit));
        eq("默认日上限", Integer.valueOf(60), Integer.valueOf(c.dailyCap));
        eq("默认唤醒命令", "", c.wakeCmd);
        check("默认自动判定开", c.judgeEnabled);
        check("默认不用自定义词", !c.judgeUseCustom);
        check("默认通知开", c.notifyOn);
        check("默认收藏夹摘要开", c.savedMsgOn);
        check("默认音效开", c.soundOn);
        eq("默认音色", Integer.valueOf(SoundGate.STYLE_GLASS), Integer.valueOf(c.soundStyle));
        eq("默认音效起", Integer.valueOf(8 * 60), Integer.valueOf(c.soundFromMin));
        eq("默认音效止", Integer.valueOf(23 * 60), Integer.valueOf(c.soundToMin));
        eq("默认排序", "unsigned", c.sortMode);
    }

    /** ⑤ 调度指纹只包含影响排期的字段。 */
    private static void fingerprintScope() {
        MapReader base = new MapReader()
                .put("acc0_cfg_window", "08:00-20:00")
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_gap", Integer.valueOf(10));
        String fp1 = AccountConfig.load(base, 0).scheduleFingerprint();

        // 只改主题/音效 → 指纹不变（不应触发重排）
        MapReader cosmetic = new MapReader()
                .put("acc0_cfg_window", "08:00-20:00")
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_gap", Integer.valueOf(10))
                .put("acc0_cfg_theme", Integer.valueOf(2))
                .put("acc0_cfg_sound_style", Integer.valueOf(1));
        eq("仅外观变化 → 指纹不变", fp1, AccountConfig.load(cosmetic, 0).scheduleFingerprint());

        // 改窗口 → 指纹变（应触发重排）
        MapReader sched = new MapReader()
                .put("acc0_cfg_window", "09:00-21:00")
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_gap", Integer.valueOf(10));
        check("窗口变化 → 指纹变",
                !fp1.equals(AccountConfig.load(sched, 0).scheduleFingerprint()));

        // 改间隔 → 指纹变
        MapReader gap = new MapReader()
                .put("acc0_cfg_window", "08:00-20:00")
                .put("acc0_cfg_timer", Boolean.TRUE)
                .put("acc0_cfg_gap", Integer.valueOf(20));
        check("间隔变化 → 指纹变",
                !fp1.equals(AccountConfig.load(gap, 0).scheduleFingerprint()));
    }

    /** ⑥ WAKE_CMD 账号隔离（对应审计 C-4：曾给 A 发 B 的唤醒命令）。 */
    private static void wakeCmdIsolation() {
        MapReader r = new MapReader()
                .put("acc0_cfg_wake_cmd", "/start")
                .put("acc3_cfg_wake_cmd", "/menu");
        eq("A 的唤醒命令", "/start", AccountConfig.load(r, 0).wakeCmd);
        eq("B 的唤醒命令", "/menu", AccountConfig.load(r, 3).wakeCmd);
        check("A ≠ B 的唤醒命令",
                !AccountConfig.load(r, 0).wakeCmd.equals(AccountConfig.load(r, 3).wakeCmd));
    }

    /** ⑦ SOUND 账号隔离（对应本轮 P1：reload 曾不装载这 5 键）。 */
    private static void soundIsolation() {
        MapReader r = new MapReader()
                .put("acc0_cfg_sound", Boolean.FALSE)          // A 关音效
                .put("acc0_cfg_sound_style", Integer.valueOf(1))
                .put("acc3_cfg_sound", Boolean.TRUE)           // B 开音效
                .put("acc3_cfg_sound_style", Integer.valueOf(2));
        AccountConfig a = AccountConfig.load(r, 0);
        AccountConfig b = AccountConfig.load(r, 3);
        check("A 音效关", !a.soundOn);
        check("B 音效开", b.soundOn);
        eq("A 音色", Integer.valueOf(1), Integer.valueOf(a.soundStyle));
        eq("B 音色", Integer.valueOf(2), Integer.valueOf(b.soundStyle));
    }
}
