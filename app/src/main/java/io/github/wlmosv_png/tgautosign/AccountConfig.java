package io.github.wlmosv_png.tgautosign;

/**
 * 账号配置快照（2026-12-06 新增，架构级根治）。
 *
 * <h3>为什么需要这个类</h3>
 *
 * 项目里有 40 个「全局配置镜像字段」（{@code WINDOW} / {@code TIMER_ENABLED} /
 * {@code RETRY_LIMIT} / {@code WAKE_CMD} / {@code SOUND_*} …）。
 * 它们的值是**最后一次 {@code reloadAccountConfig()} 时那个账号**的配置，
 * 而该函数全文件只有 1 个调用点（{@code syncAccount()} 的切号分支内）。
 *
 * 于是出现一类反复发作的缺陷：某个方法**已经拿到了账号身份**
 * （签名带 {@code account} / {@code prefix} / {@code Ctx}），
 * 却去读这些镜像字段 —— 读到的可能是**另一个账号**的配置。
 * 审计确认了 7 项 DIRECT（`ACCOUNT-ISOLATION-AUDIT.md`），
 * G11 门禁扫描出 40 处。
 *
 * 逐处打补丁治标不治本：只要镜像字段还在，就永远有人读它。
 *
 * <h3>这个类做什么</h3>
 *
 * 把「某个账号的配置」变成一个**不可变值对象**：
 * <ul>
 *   <li>构造时一次性从 prefs 读全（{@link #load}）；</li>
 *   <li>构造后所有字段 {@code final}，任何线程读到的都是同一份；</li>
 *   <li>与账号身份（{@code account} / {@code prefix}）绑在一起，不可分离。</li>
 * </ul>
 *
 * 后台任务在**创建时**捕获快照，执行时只用快照 ——
 * 账号切换、配置变更、UI 停留位置都不会影响已经在飞的任务。
 *
 * <h3>与旧代码的关系（渐进迁移，不破坏现状）</h3>
 *
 * 本轮**不删除**镜像字段，也不强制所有调用点改用快照。
 * 原因：40 处读取点分布在 23 个方法里，一次性全改风险过高，
 * 而项目要求「不降低已有功能能力」。
 *
 * 迁移策略：
 * <ol>
 *   <li>先建快照类 + 单元测试（本轮）；</li>
 *   <li>{@code AccountManager.Ctx} 增加可选 {@code config} 字段；</li>
 *   <li>逐条把「带账号参数却读镜像」的方法改为读 {@code ctx.config}（分批提交）；</li>
 *   <li>全部迁移完成后，删除镜像字段，由编译器驱动收尾。</li>
 * </ol>
 *
 * <h3>不变式（单元测试锁定）</h3>
 * <ul>
 *   <li>同一 prefs 状态、不同账号 → 快照内容可以不同，且互不影响；</li>
 *   <li>快照构造后，prefs 再变化不影响已构造的快照（不可变）；</li>
 *   <li>键名规则与 {@code cfgStr/cfgBool/cfgInt} 完全一致：
 *       {@code acc{N}_cfg_<name>} 优先，{@code jmb_<name>} 兜底，最后代码默认。</li>
 * </ul>
 */
public final class AccountConfig {

    // ── 账号身份 ──
    public final int account;
    public final String prefix;
    /** 快照创建时刻（排障用：能看出任务是何时绑定的配置）。 */
    public final long capturedAt;

    // ── 签到核心 ──
    public final boolean timerEnabled;
    public final String window;          // "" = 不限
    public final int gapMinutes;         // 0 = 自动均分
    public final boolean missBack;
    public final int missDeadlineMin;
    public final boolean catchupOnOpen;
    public final int retryLimit;
    public final int dailyCap;
    public final String wakeCmd;

    // ── 判定 ──
    public final boolean judgeEnabled;
    public final boolean judgeUseCustom;
    public final boolean looseMode;
    public final String fallback;        // "strict" / "loose"

    // ── 学习 ──
    public final boolean autoLearn;
    public final boolean autoLearnNet;
    public final boolean autoLearnNetConfirm;
    public final boolean learnSkipNav;
    public final boolean buttonLearnConfirm;
    public final boolean delAfterSign;
    public final String learnKeywords;
    public final String learnExclude;
    public final String learnForce;

    // ── 通知 / 音效 ──
    public final boolean notifyOn;
    public final boolean notifyFailOnly;
    public final boolean notifyAllAccounts;
    public final boolean savedMsgOn;
    public final int failAlertDays;
    public final boolean soundOn;
    public final boolean soundOnRound;
    public final int soundStyle;
    public final int soundFromMin;
    public final int soundToMin;

    // ── 外部通知 / 备份（全局设置，快照里只读备份一份便于任务内使用）──
    public final int externalKind;
    public final String externalUrl;
    public final boolean backupAuto;
    public final int backupKeep;

    // ── 界面（账号级）──
    public final int themeMode;
    public final String themeStyle;
    public final int calStyle;
    public final String sortMode;
    public final int titleFx;
    public final boolean logPlain;

    private AccountConfig(Builder b) {
        this.account = b.account;
        this.prefix = b.prefix;
        this.capturedAt = b.capturedAt;
        this.timerEnabled = b.timerEnabled;
        this.window = b.window;
        this.gapMinutes = b.gapMinutes;
        this.missBack = b.missBack;
        this.missDeadlineMin = b.missDeadlineMin;
        this.catchupOnOpen = b.catchupOnOpen;
        this.retryLimit = b.retryLimit;
        this.dailyCap = b.dailyCap;
        this.wakeCmd = b.wakeCmd;
        this.judgeEnabled = b.judgeEnabled;
        this.judgeUseCustom = b.judgeUseCustom;
        this.looseMode = b.looseMode;
        this.fallback = b.fallback;
        this.autoLearn = b.autoLearn;
        this.autoLearnNet = b.autoLearnNet;
        this.autoLearnNetConfirm = b.autoLearnNetConfirm;
        this.learnSkipNav = b.learnSkipNav;
        this.buttonLearnConfirm = b.buttonLearnConfirm;
        this.delAfterSign = b.delAfterSign;
        this.learnKeywords = b.learnKeywords;
        this.learnExclude = b.learnExclude;
        this.learnForce = b.learnForce;
        this.notifyOn = b.notifyOn;
        this.notifyFailOnly = b.notifyFailOnly;
        this.notifyAllAccounts = b.notifyAllAccounts;
        this.savedMsgOn = b.savedMsgOn;
        this.failAlertDays = b.failAlertDays;
        this.soundOn = b.soundOn;
        this.soundOnRound = b.soundOnRound;
        this.soundStyle = b.soundStyle;
        this.soundFromMin = b.soundFromMin;
        this.soundToMin = b.soundToMin;
        this.externalKind = b.externalKind;
        this.externalUrl = b.externalUrl;
        this.backupAuto = b.backupAuto;
        this.backupKeep = b.backupKeep;
        this.themeMode = b.themeMode;
        this.themeStyle = b.themeStyle;
        this.calStyle = b.calStyle;
        this.sortMode = b.sortMode;
        this.titleFx = b.titleFx;
        this.logPlain = b.logPlain;
    }

    /** 键值读取抽象 —— 便于纯 JVM 单测注入 Map 实现（不依赖 Android）。 */
    public interface Reader {
        boolean has(String key);
        boolean getBool(String key, boolean def);
        int getInt(String key, int def);
        String getStr(String key, String def);
    }

    /**
     * 从 Reader 装载某账号的配置快照。
     *
     * <p>键名规则与 {@code cfgBool/cfgStr/cfgInt} **完全一致**：
     * {@code acc{N}_cfg_<name>} 优先 → {@code jmb_<name>} 兜底 → 代码默认。
     * 这条一致性是刻意的：迁移期间新旧两条路径必须读到同一份值，
     * 否则「UI 显示 A、执行用 B」的问题会以另一种形式重现。
     */
    public static AccountConfig load(Reader r, int account) {
        Builder b = new Builder();
        b.account = account;
        b.prefix = "acc" + account + "_";
        b.capturedAt = System.currentTimeMillis();

        b.timerEnabled   = cfgBool(r, b.prefix, "timer", false);
        b.window         = cfgStr(r, b.prefix, "window", "");
        b.gapMinutes     = cfgInt(r, b.prefix, "gap", 0);
        b.missBack       = cfgBool(r, b.prefix, "missback", false);
        b.missDeadlineMin= cfgInt(r, b.prefix, "missdead", 23 * 60);
        b.catchupOnOpen  = cfgBool(r, b.prefix, "catchup_on_open", true);
        b.retryLimit     = cfgInt(r, b.prefix, "retry", 5);
        b.dailyCap       = cfgInt(r, b.prefix, "daycap", 60);
        b.wakeCmd        = cfgStr(r, b.prefix, "wake_cmd", "");

        b.judgeEnabled   = cfgBool(r, b.prefix, "judge", true);
        b.judgeUseCustom = cfgBool(r, b.prefix, "judge_custom", false);
        b.looseMode      = cfgBool(r, b.prefix, "loose", false);
        b.fallback       = cfgStr(r, b.prefix, "fallback", "");

        b.autoLearn      = cfgBool(r, b.prefix, "autolearn", false);
        b.autoLearnNet   = cfgBool(r, b.prefix, "autolearn_net", true);
        b.autoLearnNetConfirm = cfgBool(r, b.prefix, "autolearn_net_confirm", true);
        b.learnSkipNav   = cfgBool(r, b.prefix, "skip_nav", false);
        b.buttonLearnConfirm = cfgBool(r, b.prefix, "btn_confirm", true);
        b.delAfterSign   = cfgBool(r, b.prefix, "del_after_sign", false);
        b.learnKeywords  = cfgStr(r, b.prefix, "keywords", "");
        b.learnExclude   = cfgStr(r, b.prefix, "exclude", "");
        b.learnForce     = cfgStr(r, b.prefix, "learn_force", "");

        b.notifyOn       = cfgBool(r, b.prefix, "notify", true);
        b.notifyFailOnly = cfgBool(r, b.prefix, "notify_fail_only", false);
        b.notifyAllAccounts = cfgBool(r, b.prefix, "notify_all_acc", false);
        b.savedMsgOn     = cfgBool(r, b.prefix, "saved_msg", true);
        b.failAlertDays  = cfgInt(r, b.prefix, "fail_alert_days", 3);
        b.soundOn        = cfgBool(r, b.prefix, "sound", true);
        b.soundOnRound   = cfgBool(r, b.prefix, "sound_round", false);
        b.soundStyle     = cfgInt(r, b.prefix, "sound_style", SoundGate.STYLE_GLASS);
        b.soundFromMin   = cfgInt(r, b.prefix, "sound_from", 8 * 60);
        b.soundToMin     = cfgInt(r, b.prefix, "sound_to", 23 * 60);

        // 外部通知 / 备份：**全局设置**（无账号级键），但仍纳入快照，
        //   避免任务执行时又去读镜像字段。
        b.externalKind   = r.has("jmb_ext_kind") ? r.getInt("jmb_ext_kind", 0) : 0;
        b.externalUrl    = r.has("jmb_ext_url") ? r.getStr("jmb_ext_url", "") : "";
        b.backupAuto     = r.has("jmb_backup_auto") && r.getBool("jmb_backup_auto", false);
        b.backupKeep     = r.has("jmb_backup_keep") ? r.getInt("jmb_backup_keep", 5) : 5;

        b.themeMode      = cfgInt(r, b.prefix, "theme", 0);
        b.themeStyle     = cfgStr(r, b.prefix, "theme_style", "");
        b.calStyle       = cfgInt(r, b.prefix, "cal_style", 0);
        b.sortMode       = cfgStr(r, b.prefix, "sort", "unsigned");
        b.titleFx        = cfgInt(r, b.prefix, "fx", 0);
        b.logPlain       = cfgBool(r, b.prefix, "log_plain", true);

        return new AccountConfig(b);
    }

    // ── 键名规则（与 TGAutoSignCore.cfgXxx 完全一致）──
    private static boolean cfgBool(Reader r, String p, String name, boolean def) {
        try {
            String k = p + "cfg_" + name;
            if (r.has(k)) return r.getBool(k, def);
            String g = "jmb_" + name;
            if (r.has(g)) return r.getBool(g, def);
        } catch (Throwable ignored) {}
        return def;
    }

    private static int cfgInt(Reader r, String p, String name, int def) {
        try {
            String k = p + "cfg_" + name;
            if (r.has(k)) return r.getInt(k, def);
            String g = "jmb_" + name;
            if (r.has(g)) return r.getInt(g, def);
        } catch (Throwable ignored) {}
        return def;
    }

    private static String cfgStr(Reader r, String p, String name, String def) {
        try {
            String k = p + "cfg_" + name;
            if (r.has(k)) return r.getStr(k, def);
            String g = "jmb_" + name;
            if (r.has(g)) return r.getStr(g, def);
        } catch (Throwable ignored) {}
        return def;
    }

    /** 构造器（仅内部使用；所有字段由 {@link #load} 一次性填满）。 */
    private static final class Builder {
        int account; String prefix; long capturedAt;
        boolean timerEnabled; String window; int gapMinutes; boolean missBack;
        int missDeadlineMin; boolean catchupOnOpen; int retryLimit; int dailyCap; String wakeCmd;
        boolean judgeEnabled, judgeUseCustom, looseMode; String fallback;
        boolean autoLearn, autoLearnNet, autoLearnNetConfirm, learnSkipNav, buttonLearnConfirm, delAfterSign;
        String learnKeywords, learnExclude, learnForce;
        boolean notifyOn, notifyFailOnly, notifyAllAccounts, savedMsgOn; int failAlertDays;
        boolean soundOn, soundOnRound; int soundStyle, soundFromMin, soundToMin;
        int externalKind; String externalUrl; boolean backupAuto; int backupKeep;
        int themeMode; String themeStyle; int calStyle; String sortMode; int titleFx; boolean logPlain;
    }

    /** 排障用：一眼看出这份快照属于哪个账号、绑定时在什么配置下。 */
    @Override public String toString() {
        return "AccountConfig(acc" + account + ", timer=" + timerEnabled
                + ", window=" + (window == null || window.isEmpty() ? "不限" : window)
                + ", gap=" + gapMinutes + ", missBack=" + missBack
                + ", retry=" + retryLimit + ", cap=" + dailyCap
                + ", capturedAt=" + capturedAt + ")";
    }

    /**
     * 该快照的「调度指纹」—— 用于判断「配置是否变化到需要重排时刻表」。
     *
     * <p>只纳入影响排期的字段。UI 主题、音效等变化不应触发重排。
     */
    public String scheduleFingerprint() {
        return timerEnabled + "|" + window + "|" + gapMinutes + "|" + missBack
                + "|" + missDeadlineMin + "|" + catchupOnOpen;
    }
}
