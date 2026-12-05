package io.github.wlmosv_png.tgautosign;

import java.lang.reflect.Field;

/**
 * 账号上下文管理（Refactor 1.6.1）。
 *
 * 解决的问题（今天的核心病灶）：
 *   TGAutoSignCore 里有 75 处 currentAccount()、67 处无参 accountPrefix()。
 *   无参版读的是**宿主静态字段 UserConfig.selectedAccount**，它在多账号下
 *   随时可能变（用户切号、别的代码临时改写）。
 *   任何异步路径（postDelayed / 网络回调 / 面板事件）里读它都可能拿到**别的账号**：
 *     - armTask 延迟 1~5 分钟
 *     - 面板刷新事件最长 25 秒
 *     - 回调 delegate 的 post
 *   今天的 5 个串号补丁都是"在某处锁定账号"，属于打补丁 —— 新加功能还会犯。
 *
 * 本类的设计：
 *   1. {@link #current()} 读宿主值，做**边界钳制**（越界→最后一个合法索引，
 *      负值→0），并缓存 last raw 值供诊断。
 *   2. {@link #ctx(int)} 生成一个**不可变的账号上下文**，异步任务必须持有它，
 *      而不是在执行时再读 current()。
 *
 * 未来：调用方从 sendSign(entry, currentAccount()) 改为 sendSign(entry, ctx)，
 * 编译器即可挡住"忘记传账号"。
 *
 * 注意：本类不做任何 prefs 读写（保持可测）。
 */
public final class AccountManager {

    /** 宿主 UserConfig 的反射句柄（延迟解析，失败时走回退路径）。 */
    private final ClassLoader hostLoader;
    private Class<?> userConfigClass;

    /** 最近一次读到的原始值（未钳制），供诊断包展示。 */
    private volatile int lastRaw = -1;
    /** 越界告警去重。 */
    private volatile String lastWarnSig = "";

    /** 回调：把越界告警交给外部（写日志）。可为 null。 */
    public interface Warner { void warnOutOfRange(int raw, int total, int used); }
    private Warner warner;

    public AccountManager(ClassLoader hostLoader) {
        this.hostLoader = hostLoader;
    }

    public void setWarner(Warner w) { this.warner = w; }

    public int lastRaw() { return lastRaw; }

    /** 越界模拟（排障用）。由外部开关控制；true 时把读取值替换为"必然越界"的 total。 */
    private volatile boolean overflowSim = false;
    public void setOverflowSim(boolean on) { this.overflowSim = on; }
    public boolean overflowSim() { return overflowSim; }

    private Class<?> uc() {
        if (userConfigClass == null) {
            // 2026-11-08：必须**先走 HostSymbols** ——
            //   13.2.0 起 R8 不再保留 org.telegram.messenger.* 的类名，
            //   13.2.1 上 UserConfig 已改名为 org.telegram.messenger.c20。
            //   旧实现只按原名 Class.forName → 恒 ClassNotFound → 本方法恒 null
            //   → current() 在第一行就 return 0 → **永远当成账号1**：
            //     切号侦测永不触发、面板永远显示账号1的目标与状态。
            //   （此前给 selectedAccountField 加的结构兜底因此从来没被执行到。）
            try {
                userConfigClass = HostSymbols.mapClass("org.telegram.messenger.UserConfig");
            } catch (Throwable ignored) {}
            if (userConfigClass == null) {
                try {
                    userConfigClass = Class.forName("org.telegram.messenger.UserConfig", false, hostLoader);
                } catch (Throwable t) { userConfigClass = null; }
            }
        }
        return userConfigClass;
    }

    /** 已激活账号数。反射失败时**扫 prefs 的形状**由外部注入（见 setCountFallback）。 */
    public interface CountProvider { int activatedAccounts(); }
    private CountProvider countProvider;
    public void setCountProvider(CountProvider p) { this.countProvider = p; }

    public int activatedAccounts() {
        // ① 真实槽位数（2026-11-27 新增，最硬判据）
        //   真机事故：13.3 上「UserConfig 的 static 无参 int 方法」有两个候选（c / l），
        //   结构解析要求唯一 → 恒 null → 回退 prefs 最大 acc 索引 +1 →
        //   2 个账号显示 4 个、27 个（用户原话「越弄账号越多」），
        //   且越界索引一路传到 MessagesController.getInstance → 返回 null → 签到全灭。
        int[] slots = activatedSlots();
        if (slots != null && slots.length > 0) return slots.length;
        try {
            Class<?> c = uc();
            if (c != null) {
                // 2026-11-12 P0：方法名也要过宿主符号层。
                //   13.2.x 上按名调 getActivatedAccountsCount 抛 NoSuchMethod →
                //   一路回退到 countProvider（scanAccountsFromPrefs：取 acc 前缀最大者 + 1）
                //   → 真机 prefs 里有 acc0_/acc1_/acc3_ ⇒ 返回 4，
                //   而用户实际只登录 2 个账号 —— 「账号一览」外显 4 个的直接来源。
                //   先按结构解析（唯一的 public static int getActivatedAccountsCount()），
                //   解析不到再按名调用，旧版行为不变。
                java.lang.reflect.Method gm = HostSymbols.method(c, "getActivatedAccountsCount",
                        new Class<?>[0], Boolean.TRUE);
                Object n = (gm != null) ? gm.invoke(null) : c.getMethod("getActivatedAccountsCount").invoke(null);
                if (n instanceof Number) {
                    int v = ((Number) n).intValue();
                    if (v > 0) return v;
                }
            }
        } catch (Throwable ignored) {}
        if (countProvider != null) {
            try { int v = countProvider.activatedAccounts(); if (v > 0) return v; } catch (Throwable ignored) {}
        }
        return 1;
    }

    // ─────────────────── 真实账号槽位（2026-11-27） ───────────────────

    /**
     * 扫描上界：Telegram 的 MAX_ACCOUNT_COUNT 目前是 4，fork / 未来版本可能更大。
     *
     * 2026-12-01：改为引用 SignLogic.ACCOUNT_SCAN_MAX —— 值域校验（plausibleAccountValue）
     * 与扫描上界必须是同一个数，否则「扫到 16 个槽位却只认 15 个」这类漂移会再次埋坑。
     */
    private static final int ACCOUNT_SCAN_MAX = SignLogic.ACCOUNT_SCAN_MAX;

    /** 真实槽位缓存（2000ms；与 TGAutoSignCore.accountSlots 的缓存节奏一致）。 */
    private volatile int[] slotsCache = null;
    private volatile long slotsAt = 0L;

    /**
     * 真实已登录账号槽位（升序）。null = 宿主反射不可用，调用方自行回退。
     *
     * <p>判据：{@code UserConfig.getInstance(i).getCurrentUser() != null}。
     *
     * <p>为什么不用 {@code getActivatedAccountsCount()}：13.3 的 UserConfig 上
     * 「static 无参返回 int」有 c() 与 l() 两个方法，结构解析要求唯一 → 恒 null →
     * 回退 prefs 最大索引 +1 → 账号数虚高。
     * <p>为什么不用 {@code isValidAccount(i)}：它对未登录的空槽位也返回 true
     * （宿主按槽位预分配），会把幽灵槽算成账号。
     * <p>getCurrentUser 是「实例无参返回 TLRPC$User」的唯一方法，结构可唯一判定。
     */
    public int[] activatedSlots() {
        long now = System.currentTimeMillis();
        int[] cached = slotsCache;
        if (cached != null && now - slotsAt < 2000L) return cached;
        int[] fresh = scanActivatedSlots();
        slotsCache = fresh;
        slotsAt = now;
        return fresh;
    }

    private int[] scanActivatedSlots() {
        try {
            Class<?> c = uc();
            if (c == null) return null;
            java.lang.reflect.Method getCur = HostSymbols.method(c, "getCurrentUser",
                    new Class<?>[0], Boolean.FALSE);
            if (getCur == null) return null;
            java.util.List<Integer> out = new java.util.ArrayList<Integer>();

            // ① 优先读静态实例数组（Instance[] / u0[]），只看**已经存在**的实例。
            //    为什么不用 getInstance(i) 逐个取：宿主实现是「取不到就 new 一个」，
            //    扫 16 个槽位会凭空造出 16 个 UserConfig 实例（各自持有 prefs 句柄），
            //    在宿主进程里属于不该发生的副作用。读数组则完全无副作用。
            Object[] inst = existingInstances(c);
            if (inst != null) {
                for (int i = 0; i < inst.length; i++) {
                    Object one = inst[i];
                    if (one == null) continue;
                    try {
                        if (getCur.invoke(one) != null) out.add(Integer.valueOf(i));
                    } catch (Throwable ignored) { }
                }
            } else {
                // ② 数组字段解析不到（极端混淆）：退回 getInstance 逐个取。
                java.lang.reflect.Method getInst = HostSymbols.method(c, "getInstance",
                        new Class<?>[]{int.class}, Boolean.TRUE);
                if (getInst == null) return null;
                for (int i = 0; i < ACCOUNT_SCAN_MAX; i++) {
                    try {
                        Object one = getInst.invoke(null, Integer.valueOf(i));
                        if (one == null) continue;
                        if (getCur.invoke(one) != null) out.add(Integer.valueOf(i));
                    } catch (Throwable ignored) { }
                }
            }
            if (out.isEmpty()) return null;
            int[] arr = new int[out.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = out.get(i).intValue();
            return arr;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 宿主里「UserConfig 实例数组」那个静态字段（原名 Instance，混淆后如 u0）。
     *
     * 判据：static 且类型是 {@code UserConfig[]} —— 该类型上这样的字段只有一个，
     * 结构可唯一判定，不依赖混淆名。取不到返回 null（调用方退回 getInstance）。
     */
    private Object[] existingInstances(Class<?> c) {
        try {
            java.lang.reflect.Field hit = null;
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                int m = f.getModifiers();
                if (!java.lang.reflect.Modifier.isStatic(m)) continue;
                if (f.getType().getComponentType() != c) continue;
                if (hit != null) return null;          // 不唯一 → 不猜
                hit = f;
            }
            if (hit == null) return null;
            hit.setAccessible(true);
            Object v = hit.get(null);
            if (v instanceof Object[]) return (Object[]) v;
        } catch (Throwable ignored) { }
        return null;
    }

    /**
     * 当前账号索引（已钳制）。规则见类注释。
     * 越界 → total-1（宿主写越界值时意图通常是"刚登录/刚切换的那个"，其索引最大）；
     * 负值 → 0；total 不可信（<=1 却读到正数）→ 按原值（宁可按用户当前账号，也不丢回账号1）。
     */
    public int current() {
        try {
            int c;
            if (overflowSim) {
                c = activatedAccounts();   // total 本身即越界
            } else {
                Class<?> cls = uc();
                if (cls == null) return 0;
                Field f = selectedAccountField(cls);
                if (f == null) return 0;
                Object v = f.get(null);
                c = ((Number) v).intValue();
            }
            lastRaw = c;
            // ① 有真实槽位表时以它为准（2026-11-27）。
            //    槽位可能**不连续**（实测 Nagram 读到 7/9，数据就存在 acc7_/acc9_），
            //    旧的 clampAccount(c, total=账号数量) 会把 7 钳成 1 → 读错账号分区、
            //    面板显示别人的目标。现在：命中真实槽位就原样用，否则按越界取最大真实槽位。
            int[] slots = overflowSim ? null : activatedSlots();
            if (slots != null && slots.length > 0) {
                // 2026-12-01：归一化逻辑抽到 SignLogic.resolveSlot（单测覆盖）。
                //   槽位表是权威：表外索引（真机实测 21）一律落到最后一个真实槽位，
                //   绝不再让它拼出 acc21_ 这种空分区（用户现象「更新后目标全没了」）。
                int used = SignLogic.resolveSlot(slots, c);
                if (used != c) warn(c, slots.length, used);
                return used;
            }
            int total = (slots != null && slots.length > 0) ? slots.length : activatedAccounts();
            // 决策核心在 SignLogic（纯逻辑 + 单测覆盖多账号边界）
            int used = SignLogic.clampAccount(c, total);
            if (c < 0) warn(c, total, used);
            return used;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 定位宿主保存「当前选中账号」的静态 int 字段（2026-11-08 · 13.2.x 适配）。
     *
     * 为什么不能只按名字找：
     *   13.2.0 起 R8 不再保留 org.telegram.messenger.* 的字段名，
     *   UserConfig.selectedAccount 被改名 —— 实测 13.2.1 = `public static t0:I`，
     *   取值路径变成 SharedPreferences.getInt("selectedAccount", 0) → sput t0。
     *   旧实现按名字反射取不到就 catch → return 0，于是**模块永远把自己当成账号1**：
     *   切号永远侦测不到、面板永远显示账号1的目标与状态（用户实测「账号2串成账号1」）。
     *
     * 为什么能按结构找（且安全）：
     *   该类型上**有且只有一个** public static int 字段 ——
     *   13.1.1 是 selectedAccount，13.2.1 是 t0；判据「唯一」跨版本成立。
     *   一旦候选不唯一就返回 null，**不猜**（宁可按旧行为退化，也不取错账号）。
     */
    private static Field selectedAccountField(Class<?> cls) {
        try {
            return cls.getField("selectedAccount");           // ≤13.1：原名直取
        } catch (Throwable ignored) {}
        try {
            Field f = cls.getDeclaredField("selectedAccount");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {}
        try {
            // 2026-12-01 修（用户日志事故：显示「账号22」）：
            //   13.2/13.3 的 UserConfig 上「public static int 且非 final」不止一个，
            //   旧实现挑中的候选读出 21 → 账号号错乱 + 拼出 acc21_ 空分区。
            //   现在加**值域校验**：候选的当前值必须落在 [0, ACCOUNT_SCAN_MAX)，
            //   偏离即排除该候选（不再靠「唯一」这个脆弱前提）。
            Field only = null;
            for (Field f : cls.getFields()) {
                int m = f.getModifiers();
                if (!java.lang.reflect.Modifier.isStatic(m)) continue;
                if (java.lang.reflect.Modifier.isFinal(m)) continue;
                if (f.getType() != int.class) continue;
                int val;
                try {
                    val = f.getInt(null);
                } catch (Throwable t) {
                    continue;                                  // 读不出来 → 不参选
                }
                if (!SignLogic.plausibleAccountValue(val)) continue;   // 值不可能是指号 → 排除
                if (only != null) return null;                 // 仍有多个合法候选 → 不猜
                only = f;
            }
            if (only != null) {
                try { lastFieldName = only.getName(); } catch (Throwable ignored) {}
                if (!loggedFieldOnce) {
                    loggedFieldOnce = true;
                    try {
                        android.util.Log.i("TGAutoSign",
                                "账号字段解析：UserConfig 上唯一的 public static int = " + only.getName()
                                + "（原名 selectedAccount 不可用时的结构兜底）");
                    } catch (Throwable ignored) {}
                }
            }
            return only;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 最近一次成功解析到的字段名（诊断用：能看出走的是原名还是结构判定）。 */
    public String lastFieldName() { return lastFieldName; }
    private static volatile String lastFieldName = "selectedAccount";
    private static volatile boolean loggedFieldOnce = false;

    private void warn(int raw, int total, int used) {
        String sig = raw + "/" + total;
        if (sig.equals(lastWarnSig)) return;
        lastWarnSig = sig;
        if (warner != null) {
            try { warner.warnOutOfRange(raw, total, used); } catch (Throwable ignored) {}
        }
    }

    /** 账号前缀，如 "acc2_"。 */
    public String prefix(int account) { return "acc" + account + "_"; }

    /** 带账户上下文的不可变快照。异步任务**必须**持有它。 */
    /**
     * 账号上下文（不可变）。
     *
     * <p>2026-12-06 扩展：新增 {@link #config} —— 该账号的**配置快照**。
     *
     * <p><b>为什么必须加</b>：审计确认 7 项 DIRECT、G11 扫描出 40 处，
     * 全部是「方法已拿到账号身份，却读全局配置镜像字段」——
     * 因为旧 Ctx 只钉了「数据写到哪个分区」，没钉「用哪份配置判定」。
     * 于是后台任务在执行时读到的配置可能属于另一个账号。
     *
     * <p><b>为什么可空</b>：全项目 {@code ctxOf} 有 10+ 调用点、
     * {@code capture} 若干处，一次性改成必填会牵连
     * sendSign / armTask / trySignAllFor 等核心路径，风险过高。
     * 可空 + 渐进迁移是刻意选择：
     * <ul>
     *   <li>{@code config == null} → 行为与旧版完全一致（零回归）；</li>
     *   <li>调用方用 {@code ctxOfWithConfig} 显式绑定时，任务内可只读快照。</li>
     * </ul>
     */
    public static final class Ctx {
        public final int account;
        public final String prefix;
        public final long capturedAt;
        public final String reason;   // 谁发起的（排障用）
        /** 该账号的配置快照；null = 未绑定（调用方按旧逻辑自行取配置）。 */
        public final AccountConfig config;

        Ctx(int account, String prefix, String reason) {
            this(account, prefix, reason, null);
        }

        Ctx(int account, String prefix, String reason, AccountConfig config) {
            this.account = account;
            this.prefix = prefix;
            this.capturedAt = System.currentTimeMillis();
            this.reason = reason == null ? "" : reason;
            this.config = config;
        }

        /** 配置快照；未绑定时返回 null（调用方需回退旧逻辑）。 */
        public AccountConfig configOrNull() { return config; }

        /** 是否已绑定配置快照。 */
        public boolean hasConfig() { return config != null; }

        @Override public String toString() {
            return "Ctx(acc" + account + ", from=" + reason
                    + (config == null ? ", cfg=unbound" : ", cfg=bound") + ")";
        }
    }

    /** 捕获当前账号上下文（不绑配置，兼容旧行为）。*/
    public Ctx capture(String reason) {
        int a = current();
        return new Ctx(a, prefix(a), reason);
    }

    /** 用指定账号构造上下文（调用方已知账号时优先用这个）。 */
    public Ctx ctxOf(int account, String reason) {
        return new Ctx(account, prefix(account), reason);
    }

    /**
     * 用指定账号 + 配置快照构造上下文（2026-12-06 新增）。
     *
     * <p>后台任务应优先用这个 —— 它在创建时刻就把「账号 + 配置」一起钉死，
     * 执行时不再依赖 {@code currentAccount()} 或全局镜像字段。
     */
    public Ctx ctxOfWithConfig(int account, String reason, AccountConfig cfg) {
        return new Ctx(account, prefix(account), reason, cfg);
    }

    /** 捕获当前账号 + 配置快照。 */
    public Ctx captureWithConfig(String reason, AccountConfig cfg) {
        int a = current();
        return new Ctx(a, prefix(a), reason, cfg);
    }
}
