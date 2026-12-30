package io.github.wlmosv_png.tgautosign;

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 宿主符号解析层（2026-11-08 引入，为 Telegram 13.2.0 的 R8 变更而建）。
 *
 * <h3>为什么需要它</h3>
 * Telegram 13.2.0 起删除了 {@code -keep class org.telegram.messenger.* { *; }}，
 * 该包的核心类名被 R8 改写（实测 13.1.1 保留 726 个类名、13.2.0 只剩 66 个）。
 * 模块过去完全依赖「按原名反射」，于是在新版上会话列表、Peer 解析、账号识别、
 * 回复判定整条链全部落空。
 *
 * <h3>解析顺序（旧版永远走第 1 步，行为与历史逐字一致）</h3>
 * <ol>
 *   <li><b>按原名直查</b>：{@code Class.forName("org.telegram.messenger.MessagesController")}。
 *       13.1.1 及更早、以及所有不混淆的第三方 fork（Nagram / extera / Turrit …）都在这一步命中，
 *       后续步骤完全不执行 —— 旧版零回归。</li>
 *   <li><b>版本映射表</b>：按宿主 versionCode 取该构建的混淆名（只有类名需要离线固定）。</li>
 *   <li><b>结构指纹校验</b>：映射过来的类必须满足该符号的方法/字段契约，否则视为未解析
 *       （拒绝「映射表过期还硬用」）。</li>
 *   <li><b>成员结构解析</b>：方法按「参数表 + 返回类型（必要时）」匹配，字段按「类型」匹配；
 *       <b>候选必须唯一</b>，多候选一律拒绝并记诊断。</li>
 * </ol>
 *
 * <h3>缓存</h3>
 * 解析结果按「宿主包名 + versionCode」分区缓存在内存与 SharedPreferences。
 * 读缓存时会重跑结构校验，因此不会跨版本错误复用。
 */
public final class HostSymbols {

    private static final String TAG = "TGAutoSignSymbols";

    // ─────────────────────────── 常量符号 ───────────────────────────

    /**
     * {@code NotificationCenter.didReceiveNewMessages} 的通知 id。
     * 来源：Telegram 官方源码 {@code NotificationCenter.java}
     *   {@code private static int totalEvents = 1;} 紧跟
     *   {@code public static final int didReceiveNewMessages = totalEvents++;} —— 即恒为 1。
     * 旧版仍优先读字段真值（见 {@link #didReceiveNewMessagesId}），本常量只在新版兜底。
     */
    public static final int NOTIFICATION_DID_RECEIVE_NEW_MESSAGES = 1;

    // ─────────────────────────── 版本映射表 ───────────────────────────

    /**
     * 按 versionCode 起效的类名映射。数组每项 = { 旧名(Telegram 原名), 该构建里的实际名 }。
     * <b>Telegram 每发布一个版本就会重排一遍混淆名</b>（实测 13.2.0 官网版是 lp/os/w10…，
     * 13.2.1 Play 版却是 vp/ys/c20…），所以这张表必须逐版本维护：
     * 用 {@code tools/hostmap-gen.py <apk> --tier <versionCode高位>} 自动生成条目。
     * <b>只有类名在这里；方法与字段一律结构解析</b>，所以 Telegram 后续小版本重排成员名时无需改表。
     */
    private static final Map<Long, String[][]> CLASS_MAPS = new LinkedHashMap<>();

    /**
     * 按「包名|档位」精确匹配（2026-11-28）。
     * 同一 versionCode 档内不同渠道的混淆名可以完全不同，只能靠包名区分。
     */
    private static final Map<String, String[][]> CLASS_MAPS_BY_PKG = new LinkedHashMap<>();
    static {
        // Telegram 13.2.0（versionCode 72800+）：R8 不再保留 org.telegram.messenger.* 类名。
        // 证据：官方 proguard-rules.pro 在提交 55356b2a("update to 13.2.0") 删除
        //   -keep class org.telegram.messenger.* { *; }，改为只保留 native 方法名。
        // 下面每个映射都由 apk-index 结构指纹独立确认（见 AUDIT 报告 §3.2 / §5）。
        // Telegram 13.2.1（Play 渠道实测 versionCode 72911，base.apk sha256 faadd72f…bc762）
        // 混淆名与 13.2.0 官网版**完全不同** —— 印证「混淆名逐版本变化，必须按版本档维护」。
        // 全部由结构指纹独立定位（vp=全包唯一 5 参 processUpdateArray；ys=(int,Object[])+keyAt；
        // c20 super=d1 且持 TLRPC$User；i5 同时有 (Peer)->long 与 (InputPeer)->long …）。
        // Telegram 13.2.2（Play 渠道实测 versionCode 73031，base.apk sha256 47ebdaac…03b）
        // 13.2.1 的档位在这个版本上**整表失配**（2026-11-12 真机日志：MC=✗ NC=✗ UC=✗
        // →「宿主未适配」→ 锚点 A/B 均不安装，自动签到静默失效）。
        // 本档由 tools/hostmap-gen.py --tier 73000 用结构指纹重新定位，9/9 唯一定位成功。
        // 注意 d1(BaseController) 与 i5(DialogObject) 与 13.2.1 同名 —— 印证「逐版本重排」是
        // 大概率而非必然，不能靠旧档蒙。
        // ────────────────────────────────────────────────────────────────
        // Telegram 13.3.x：**同一 versionCode 档内，两个渠道的混淆名完全不同**。
        //
        // 实测（2026-11-28，真机 Play 版 + 官方包）：
        //   Play 版     versionCode 73461  package org.telegram.messenger
        //               MC tp / NC vs / BC c1 / UC y10 / SC pz / MS es / DO h5 / SMH nz / UNR b20
        //   官网 web 版 versionCode 73469  package org.telegram.messenger.web
        //               MC pp / NC ss / BC e1 / UC a20 / SC rz / MS as / DO g5 / SMH pz / UNR c20
        // 两者 versionCode 只差 8，落在同一个百位档，而 9 个名字**没有一个相同**。
        // 更糟：官网版那 9 个名字在 Play 版包里**全都存在**，只是每个都是别的类
        //   （实测 9/9「存在」）→ 弱契约放行 → 拿到错类
        //   → getCurrentUser 解析不到 → 账号数回退 prefs → 2 个账号显示 4 个
        //   → MessagesController.getInstance 拿到 null →「MessagesController 为空」→ 签到全灭。
        //
        // 所以档位键必须是「包名 + 档位」。只按 versionCode 分档在原理上不可能跨渠道可靠。
        // ────────────────────────────────────────────────────────────────
        CLASS_MAPS_BY_PKG.put("org.telegram.messenger|73400", new String[][]{
                {"org.telegram.messenger.MessagesController", "org.telegram.messenger.tp"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.vs"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.c1"},
                {"org.telegram.messenger.UserConfig", "org.telegram.messenger.y10"},
                {"org.telegram.messenger.SharedConfig", "org.telegram.messenger.pz"},
                {"org.telegram.messenger.MessagesStorage", "org.telegram.messenger.es"},
                {"org.telegram.messenger.DialogObject", "org.telegram.messenger.h5"},
                {"org.telegram.messenger.SendMessagesHelper", "org.telegram.messenger.nz"},
                {"org.telegram.messenger.UserNameResolver", "org.telegram.messenger.b20"},
        });
        CLASS_MAPS_BY_PKG.put("org.telegram.messenger.web|73400", new String[][]{
                {"org.telegram.messenger.MessagesController", "org.telegram.messenger.pp"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.ss"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.e1"},
                {"org.telegram.messenger.UserConfig", "org.telegram.messenger.a20"},
                {"org.telegram.messenger.SharedConfig", "org.telegram.messenger.rz"},
                {"org.telegram.messenger.MessagesStorage", "org.telegram.messenger.as"},
                {"org.telegram.messenger.DialogObject", "org.telegram.messenger.g5"},
                {"org.telegram.messenger.SendMessagesHelper", "org.telegram.messenger.pz"},
                {"org.telegram.messenger.UserNameResolver", "org.telegram.messenger.c20"},
        });
        // ────────────────────────────────────────────────────────────────
        // Telegram 13.4.x（versionCode 73700+）—— 2026-12-01 真机事故补档。
        //
        // 13.4.0 的混淆形态与 13.3 有**质的不同**：R8 把整个 messenger 包的类
        // 搬进了**默认包**（无包名前缀）。
        //   实测 13.4.0 (73711, sha256 e1509a8b…)：
        //     MessagesController = e47（默认包，350 方法 / 316 字段）
        //     UserConfig         = gyb，BaseController = tb0，SharedConfig = z2a
        // 因此 13.3 的映射档（tp/ss/…）在 13.4 上不仅名字不同，
        // 「按包前缀筛候选」的结构自愈也会全灭 —— 用户侧「TG 一更新模块就不能用」。
        //
        // 本档由「修好的结构自愈」在真实 13.4.0 APK 上跑出 9/9 后写入（交叉验证：
        // 同一套逻辑在 13.3.1 上仍得到与 73400 档**完全一致**的结果，无回归）。
        // 注：默认包类名没有 "org.telegram.messenger." 前缀，Class.forName 直接可用。
        CLASS_MAPS_BY_PKG.put("org.telegram.messenger|73700", new String[][]{
                {"org.telegram.messenger.MessagesController", "e47"},
                {"org.telegram.messenger.NotificationCenter", "he7"},
                {"org.telegram.messenger.BaseController", "tb0"},
                {"org.telegram.messenger.UserConfig", "gyb"},
                {"org.telegram.messenger.SharedConfig", "z2a"},
                {"org.telegram.messenger.MessagesStorage", "s67"},
                {"org.telegram.messenger.DialogObject", "p93"},
                {"org.telegram.messenger.SendMessagesHelper", "ex9"},
                {"org.telegram.messenger.UserNameResolver", "syb"},
        });

        // NagramX 13.4.6（versionCode 1268）：R8 全混淆（messenger 包名保留、类名压成短名，
        // 多数进了默认包）。本档由运行时自愈定位后固化（9/9），启动即命中，不再等 1.5s 扫描。
        CLASS_MAPS_BY_PKG.put("xyz.nextalone.nagram|1268", new String[][]{
                {"org.telegram.messenger.MessagesController", "w28"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.s1"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.a"},
                {"org.telegram.messenger.UserConfig", "zbd"},
                {"org.telegram.messenger.SharedConfig", "heb"},
                {"org.telegram.messenger.MessagesStorage", "l58"},
                {"org.telegram.messenger.DialogObject", "nq3"},
                {"org.telegram.messenger.SendMessagesHelper", "e6b"},
                {"org.telegram.messenger.UserNameResolver", "ncd"},
        });
        CLASS_MAPS.put(73000L, new String[][]{
                {"org.telegram.messenger.MessagesController", "org.telegram.messenger.wp"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.zs"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.d1"},
                {"org.telegram.messenger.UserConfig", "org.telegram.messenger.d20"},
                {"org.telegram.messenger.SharedConfig", "org.telegram.messenger.uz"},
                {"org.telegram.messenger.MessagesStorage", "org.telegram.messenger.is"},
                {"org.telegram.messenger.DialogObject", "org.telegram.messenger.i5"},
                {"org.telegram.messenger.SendMessagesHelper", "org.telegram.messenger.rz"},
                {"org.telegram.messenger.UserNameResolver", "org.telegram.messenger.g20"},
        });
        CLASS_MAPS.put(72900L, new String[][]{
                {"org.telegram.messenger.MessagesController", "org.telegram.messenger.vp"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.ys"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.d1"},
                {"org.telegram.messenger.UserConfig", "org.telegram.messenger.c20"},
                {"org.telegram.messenger.SharedConfig", "org.telegram.messenger.tz"},
                {"org.telegram.messenger.MessagesStorage", "org.telegram.messenger.hs"},
                {"org.telegram.messenger.DialogObject", "org.telegram.messenger.i5"},
                {"org.telegram.messenger.SendMessagesHelper", "org.telegram.messenger.qz"},
                {"org.telegram.messenger.UserNameResolver", "org.telegram.messenger.f20"},
        });
        CLASS_MAPS.put(72800L, new String[][]{
                {"org.telegram.messenger.MessagesController", "org.telegram.messenger.lp"},
                {"org.telegram.messenger.NotificationCenter", "org.telegram.messenger.os"},
                {"org.telegram.messenger.BaseController", "org.telegram.messenger.j1"},
                {"org.telegram.messenger.UserConfig", "org.telegram.messenger.w10"},
                {"org.telegram.messenger.SharedConfig", "org.telegram.messenger.nz"},
                {"org.telegram.messenger.MessagesStorage", "org.telegram.messenger.wr"},
                {"org.telegram.messenger.DialogObject", "org.telegram.messenger.k5"},
                {"org.telegram.messenger.SendMessagesHelper", "org.telegram.messenger.lz"},
                {"org.telegram.messenger.UserNameResolver", "org.telegram.messenger.y10"},
        });
    }

    /** 类级结构契约：映射过来的类必须满足，否则拒绝采用。 */
    private static final String[][] CLASS_CONTRACTS = {
            // 旧名, 契约表达式
            {"org.telegram.messenger.MessagesController", "m:java.util.ArrayList,java.util.ArrayList,java.util.ArrayList,boolean,int:boolean"},
            // mx: = 至少存在一个（该类有 k/m 两个同签名重载，唯一性判据会误杀）
            {"org.telegram.messenger.NotificationCenter", "mx:int,java.lang.Object[]:void"},
            {"org.telegram.messenger.BaseController", "f:int:currentAccount"},
            {"org.telegram.messenger.UserConfig", "f:org.telegram.tgnet.TLRPC$User:"},
            {"org.telegram.messenger.MessagesStorage", "s:org.telegram.messenger.BaseController"},
            {"org.telegram.messenger.DialogObject", "ms:org.telegram.tgnet.TLRPC$Peer:long"},
            {"org.telegram.messenger.SendMessagesHelper", "s:org.telegram.messenger.BaseController"},
            {"org.telegram.messenger.SharedConfig", "s:java.lang.Object"},
            {"org.telegram.messenger.UserNameResolver", "c:int"},
    };

    /**
     * 方法返回类型提示：仅用于把「同名方法在混淆后」的候选收窄到唯一。
     * 值为 null 表示靠参数表唯一性判定。这是<em>类型契约</em>，不是混淆名。
     */
    private static final Map<String, String> METHOD_RET_HINTS = new LinkedHashMap<>();
    static {
        h("org.telegram.messenger.MessagesController", "getInstance", "(int)", "@self");
        h("org.telegram.messenger.MessagesController", "getUser", "(java.lang.Long)", "org.telegram.tgnet.TLRPC$User");
        h("org.telegram.messenger.MessagesController", "getUser", "(java.lang.String)", "org.telegram.tgnet.TLRPC$User");
        h("org.telegram.messenger.MessagesController", "getChat", "(java.lang.Long)", "org.telegram.tgnet.TLRPC$Chat");
        h("org.telegram.messenger.MessagesController", "getChannel", "(java.lang.Long)", "org.telegram.tgnet.TLRPC$Chat");
        h("org.telegram.messenger.MessagesController", "getDialog", "(long)", "org.telegram.tgnet.TLRPC$Dialog");
        h("org.telegram.messenger.MessagesController", "getDialogs", "(int)", "java.util.ArrayList");
        // 2026-12-31：/jmb 拦截后把本地临时消息从聊天里摘掉用（只传负 id，不发网络请求）。
        //   混淆宿主上方法名被改写，只能靠参数表结构定位（13.4.6 实测唯一命中）。
        h("org.telegram.messenger.MessagesController", "deleteMessages",
                "(java.util.ArrayList,java.util.ArrayList,org.telegram.tgnet.TLRPC$EncryptedChat,long,int,boolean,int)",
                "void");
        h("org.telegram.messenger.MessagesController", "getInputPeer", "(org.telegram.tgnet.TLObject)", "org.telegram.tgnet.TLRPC$InputPeer");
        h("org.telegram.messenger.MessagesController", "getInputPeer", "(long)", "org.telegram.tgnet.TLRPC$InputPeer");
        h("org.telegram.messenger.MessagesStorage", "getInstance", "(int)", "@self");
        h("org.telegram.messenger.MessagesStorage", "getUser", "(long)", "org.telegram.tgnet.TLRPC$User");
        h("org.telegram.messenger.MessagesStorage", "getChat", "(long)", "org.telegram.tgnet.TLRPC$Chat");
        h("org.telegram.messenger.UserConfig", "getInstance", "(int)", "@self");
        h("org.telegram.messenger.UserConfig", "isValidAccount", "(int)", "boolean");
        // 2026-11-27：账号数改为「逐槽位 getCurrentUser() != null」计数（见 AccountManager）。
        //   13.3 的 UserConfig 上「static 无参返回 int」有两个候选（c/l），
        //   旧的结构解析要求唯一 → 恒 null → 回退 prefs 最大 acc 索引 +1 → 账号数虚高
        //   （真机 2 个账号显示 4 个 / 27 个）。getCurrentUser 是唯一「实例无参返回 TLRPC$User」，
        //   结构可唯一判定，因此这里必须给它返回类型提示。
        h("org.telegram.messenger.UserConfig", "getCurrentUser", "()", "org.telegram.tgnet.TLRPC$User");
        h("org.telegram.messenger.NotificationCenter", "postNotificationName", "(int,java.lang.Object[])", "void");
        h("org.telegram.messenger.DialogObject", "getPeerDialogId", "(org.telegram.tgnet.TLRPC$Peer)", "long");
        h("org.telegram.messenger.SendMessagesHelper", "getInstance", "(int)", "@self");
        h("org.telegram.messenger.SendMessagesHelper", "getSendingMessageId", "(long)", "long");
        h("org.telegram.messenger.SendMessagesHelper", "removeFromSendingMessages", "(int,boolean)", "org.telegram.tgnet.TLRPC$Message");
    }

    private static void h(String cls, String name, String params, String ret) {
        METHOD_RET_HINTS.put(key(cls, name, params), ret);
    }

    /**
     * 成员名提示：按「旧类名#旧方法名(参数签名)」→ 该版本档里的实际方法名。
     * 只收录<em>结构上无法唯一确定</em>的成员，由 tools/hostmap-gen.py 用方法体指纹生成。
     * 目前唯一一处：NotificationCenter 同时存在 k / m 两个 (int,Object[])->void
     *   （k 是真正分发到观察者的那个 —— 其方法体调用 SparseArray.keyAt；m 是它的包装），
     *   纯参数+返回类型分不开，所以按版本档记住。
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, String> MEMBER_HINTS =
            new java.util.concurrent.ConcurrentHashMap<String, String>();
    private static void mh(long tier, String legacyCls, String legacyMethod, String paramsSig, String actual) {
        MEMBER_HINTS.put(tier + "|" + legacyCls + "#" + legacyMethod + paramsSig, actual);
    }
    static {
        mh(73000L, "org.telegram.messenger.NotificationCenter", "postNotificationName", "(int,java.lang.Object[])", "k");
        mh(72800L, "org.telegram.messenger.NotificationCenter", "postNotificationName", "(int,java.lang.Object[])", "k");
        mh(72900L, "org.telegram.messenger.NotificationCenter", "postNotificationName", "(int,java.lang.Object[])", "k");
    }

    /** 字段类型提示：字段名被混淆后按「类型唯一」定位。 */
    private static final Map<String, String> FIELD_TYPE_HINTS = new LinkedHashMap<>();
    static {
        f("org.telegram.messenger.MessagesController", "dialogs", "java.util.ArrayList");
        f("org.telegram.messenger.MessagesController", "dialogsByFolder", "android.util.SparseArray");
        f("org.telegram.messenger.MessagesController", "users", "java.util.concurrent.ConcurrentHashMap");
        f("org.telegram.messenger.UserConfig", "currentUser", "org.telegram.tgnet.TLRPC$User");
        f("org.telegram.messenger.UserConfig", "clientUserId", "long");
        f("org.telegram.messenger.SharedConfig", "activeAccounts", "java.util.Set");
    }

    private static void f(String cls, String name, String type) {
        FIELD_TYPE_HINTS.put(key(cls, name, ""), type);
    }

    private static String key(String cls, String name, String params) {
        return cls + "#" + name + params;
    }

    // ─────────────────────────── 运行态 ───────────────────────────

    private static volatile String sPkg = null;
    private static volatile long sVersionCode = -1L;
    private static volatile ClassLoader sLoader = null;
    private static volatile boolean sInstalled = false;
    private static volatile boolean sMapped = false;   // true = 宿主类名被混淆，走了映射
    private static volatile String sMapLabel = null;
    private static volatile String[][] sMapOverride = null;

    private static final ConcurrentHashMap<String, Object> CLASS_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> MEMBER_CACHE = new ConcurrentHashMap<>();
    private static final Object MISS = new Object();

    private static final List<String> DIAG = new ArrayList<>();
    private static final List<String> SYMBOL_LOG = new ArrayList<>();

    private HostSymbols() {}

    // ─────────────────────────── 安装 ───────────────────────────

    /** 由模块入口在拿到宿主 ClassLoader 后调用一次（幂等）。 */
    public static synchronized void install(ClassLoader loader, String pkg, long versionCode) {
        installInternal(loader, pkg, versionCode, null);
    }

    /** 仅供离线单测：可注入自定义映射表（生产代码不使用）。 */
    public static synchronized void __testInstall(ClassLoader loader, String pkg, long versionCode, String[][] mapOverride) {
        installInternal(loader, pkg, versionCode, mapOverride);
    }

    private static synchronized void installInternal(ClassLoader loader, String pkg, long versionCode, String[][] mapOverride) {
        // 幂等：同 loader + 同版本号直接复用；但带自定义映射（仅单测）时必须重跑。
        if (sInstalled && sLoader == loader && versionCode == sVersionCode && mapOverride == null) return;
        sLoader = loader;
        sPkg = pkg;
        sVersionCode = versionCode;
        CLASS_CACHE.clear();
        MEMBER_CACHE.clear();
        DIAG.clear();
        SYMBOL_LOG.clear();
        sMapOverride = mapOverride;
        sInstalled = true;

        // 2026-11-28：sLoader 现已就绪 → 此时读磁盘缓存才可能通过 canLoad 校验。
        loadPersisted();

        // §1 按原名直查：能直查就不是混淆宿主，后续步骤全部跳过 —— 旧版与不混淆 fork 零回归。
        if (canLoad("org.telegram.messenger.MessagesController")) {
            sMapped = false;
            sMapLabel = "原名直查（13.1.1 及更早 / 未混淆 fork）";
            addLog("宿主符号：按原名直查可用，不启用混淆映射");
            return;
        }
        // 2026-11-27：原名不可用 = 这就是混淆宿主，符号层**必须**启用 ——
        //   旧实现在「映射表里没有这个 versionCode 档」时把 sMapped 置 false，
        //   于是 resolveMappedClassName 直接 return null、methodFast 直接 return null，
        //   **运行时自愈永远不会被执行**：新版本一发布就整模块失明，
        //   只能等人工跑 hostmap-gen.py 补档（用户侧表现就是「签到不了了」）。
        //   现在无论有没有映射档都置 true，符号层内部按需自愈兜底。
        sMapped = true;
        String[][] map = (mapOverride != null) ? mapOverride : pickMap(versionCode);
        if (map == null) {
            sMapLabel = "运行时自愈（映射表无 versionCode=" + versionCode + " 档）";
            addLog("宿主符号：映射表无 versionCode=" + versionCode + " 档 → 交给运行时结构自愈");
            // 2026-12-01：**在这里主动起一次后台扫描**。
            //   旧实现直接 return，把「起扫描」的责任全推给后续的 resolveMappedClassName。
            //   而 install 跑在 Application.attach（主线程），紧随其后的 hook 安装若拿不到类，
            //   只会一路 ClassNotFoundException 打满日志 —— 真机 13.4 实测：
            //   NotificationCenter / DialogObject 全是 ClassNotFoundException，
            //   且**一条「已在后台启动结构扫描」都没有**，说明扫描根本没被触发过。
            //   现在：无映射档 = 一定需要自愈，当场就把扫描排上，不等调用方。
            kickBackgroundScan();
            return;
        }
        sMapLabel = (sPkg != null && CLASS_MAPS_BY_PKG.containsKey(sPkg + "|" + versionCode))
                ? "版本映射（精确 versionCode=" + versionCode + "）"
                : "版本映射（versionCode>=72800，Telegram 13.2.0+）";
        addLog("宿主符号：原名不可用，启用 13.2.0 映射表");

        // 预解析并逐个做结构校验，结果写诊断（面板与日志可见）。
        int okN = 0, missN = 0;
        for (String[] pair : map) {
            String cls = resolveMappedClassName(pair[0]);
            boolean ok = cls != null;
            if (ok) okN++; else missN++;
            addLog((ok ? "  ✓ " : "  ✗ ") + simple(pair[0]) + " → " + (ok ? simple(cls) : "未命中"));
        }
        // ── 2026-12-04：映射表**不再被无条件信任** ──
        //
        // 事故（用户反馈汇总）：模块版本 174 + Telegram 13.2.1 / Nagram 13.3.1
        // 这类组合上，日志显示「✓ UserConfig → c20」但其余 8 个全是「✗ 未命中」，
        // 而签到一个都发不出去（MessagesController 为空）。
        // 根因：pickMap 命中了某个档（包名 + 档位对得上），于是
        //   · 不 kickBackgroundScan（那条分支只在 map == null 时走）
        //   · 每个符号都要等**主线程**第一次真正去解析时，才懒懒地触发自愈
        // 结果就是「映射表看起来命中了，实际 8/9 是过期名字」，用户只能反复重启。
        //
        // 现在：预解析阶段只要发现**过半未命中**，就当作「这个档已过期」，
        //   立刻起后台自愈，不等任何调用方。映射表健康时（missN==0）行为完全不变。
        // 判据取「**只要有一个未命中**」而不是「过半失配」：
        //   用户截图实证（模块 174 + Telegram 13.2.1）—— 映射档命中，
        //   但只有 UserConfig 撞上了（→ c20），其余 8 个全「✗ 未命中」。
        //   若等到「过半」才自愈，5 中 4 失配这种组合仍然会带着 4 个坏符号跑。
        //   而自愈一旦成功就**整体接管**（resolveMappedClassName 先读 sAutoFound），
        //   且结果落盘、每装一次只扫一轮，代价可控。
        if (missN > 0) {
            addLog("宿主符号：映射档命中 " + okN + "/" + (okN + missN)
                    + "，存在失配 → 启动运行时自愈（结果优先于映射表）");
            kickBackgroundScan();
        }
    }

    /**
     * 档位有效跨度（2026-11-27 新增）。
     *
     * 事故模型：映射表里最新的档是 73100（13.3.x）。13.4 发布后 versionCode 进入 74xxx，
     * 旧逻辑「取 ≤ versionCode 的最大档」仍会返回 73100 表 —— 而那批混淆名（pp/ss/a20…）
     * 在 13.4 里很可能**仍然是别的类**，契约弱校验（父类 Object、存在某字段）会偶发放行，
     * 于是 classEx 拿到错类 → getInstance 解析不到 → 「MessagesController 为空」→ 签到全灭。
     * 表现和「不兼容新版本」一样，且比直接失配更难查（日志显示映射"命中"）。
     *
     * 现在给每一档一个上界：档位 + TIER_SPAN。超出上界视为「映射表没覆盖到这个版本」，
     * pickMap 返回 null → 符号层直接交给运行时结构自愈（HostLocator 按 dex 指纹定位，
     * 不依赖任何版本号），新版本发布后模块能自己活下来，不必等人工补档。
     */
    private static final long TIER_SPAN = 99L;

    private static String[][] pickMap(long versionCode) {
        // ①a 包名 + 完整 versionCode 精确命中（最严格：只对该构建生效）。
        //     fork（如 NagramX）版本号小、节奏快，同百位档内相邻版本混淆名往往全变，
        //     按档套用会拿错名字；完整版本号只命中实测过的那一个构建，
        //     其它版本自然落到运行时自愈，不会误用旧表。
        if (sPkg != null) {
            String[][] exactVer = CLASS_MAPS_BY_PKG.get(sPkg + "|" + versionCode);
            if (exactVer != null) return exactVer;
        }
        // ①b 包名 + 档位命中（官方 Play/web 渠道：同档内小版本重排的概率低，历史上如此维护）
        if (sPkg != null) {
            String[][] exact = CLASS_MAPS_BY_PKG.get(sPkg + "|" + (versionCode / 100L * 100L));
            if (exact != null) return exact;
        }
        // ② 退回按 versionCode 取档（旧版与未分渠道的 fork）
        String[][] best = null;
        long bestTier = -1L;
        for (Map.Entry<Long, String[][]> e : CLASS_MAPS.entrySet()) {
            if (versionCode >= e.getKey() && e.getKey() >= bestTier) {
                bestTier = e.getKey();
                best = e.getValue();
            }
        }
        if (best != null && versionCode > bestTier + TIER_SPAN) {
            addDiag("映射档越界：versionCode=" + versionCode + " 超出 " + bestTier
                    + " 档上界 " + (bestTier + TIER_SPAN) + "，改用运行时自愈");
            return null;
        }
        return best;
    }

    public static boolean isMapped() { return sMapped; }
    public static boolean isInstalled() { return sInstalled; }
    public static long versionCode() { return sVersionCode; }
    public static String mapLabel() { return sMapLabel; }
    public static List<String> symbolLog() { return new ArrayList<>(SYMBOL_LOG); }
    public static List<String> diagnostics() { return new ArrayList<>(DIAG); }

    private static void addLog(String s) {
        if (SYMBOL_LOG.size() < 200) SYMBOL_LOG.add(s);
    }

    private static void addDiag(String s) {
        if (DIAG.size() < 200) DIAG.add(s);
        try { Log.i(TAG, s); } catch (Throwable ignored) {}
    }

    private static String simple(String n) {
        if (n == null) return "null";
        int i = n.lastIndexOf('.');
        return i < 0 ? n : n.substring(i + 1);
    }

    // ─────────────────────────── 类解析 ───────────────────────────

    private static boolean canLoad(String name) {
        try {
            Class.forName(name, false, sLoader);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 旧名 → 实际类名。旧版返回原名（与历史行为一致）；混淆宿主返回映射名。
     * 找不到返回 null。
     */
    public static String resolveMappedClassName(String legacy) {
        if (legacy == null) return null;
        if (canLoad(legacy)) return legacy;                        // ① 原名直查

        // ② 有运行时结构指纹结果（内存或磁盘）→ **直接用它**（2026-11-28）。
        //   为什么要放在映射表之前：结构指纹是「按方法体/常量反查」，与版本号无关，
        //   而映射表是人工档位、必然滞后。真机实测过它的危害 ——
        //   13.3.1 的 versionCode 73461 会被 TIER_SPAN 归到 73000 档，
        //   于是「13.2.2 的名字」被拿来当 13.3.1 用，弱契约还会放行。
        //   缓存命中即权威，映射表只在「从没扫过」的冷启动路径上兜底。
        java.util.Map<String, String> cached = sAutoFound;
        if (cached != null) {
            String hit = cached.get(simple(legacy));
            if (hit != null) return hit;
        }

        String[][] map = (sMapOverride != null) ? sMapOverride : pickMap(sVersionCode);
        String actual = null;
        if (sMapped && map != null) {
            for (String[] pair : map) {
                if (pair[0].equals(legacy)) { actual = pair[1]; break; }
            }
        }
        if (actual != null) {
            // ②③ 映射名存在 + 结构契约通过 —— 快路径，零额外开销。
            if (canLoad(actual) && verifyClassContract(legacy, actual)) return actual;
            addDiag("映射不可用：" + simple(legacy) + " → " + simple(actual)
                    + (canLoad(actual) ? "（结构契约不符）" : "（类不存在，宿主已再次改动混淆）"));
        }
        // ④ 自愈（2026-11-12 新增）：映射表过期也能自己把类找回来。
        //    触发条件：映射表没这个符号 / 名字不存在 / 契约不符。
        //    映射表健康时这条路根本不走。
        String auto = autoLocate(legacy);
        if (auto != null && canLoad(auto) && verifyClassContract(legacy, auto)) {
            addDiag("自愈命中：" + simple(legacy) + " → " + simple(auto) + "（运行时结构指纹）");
            return auto;
        }
        return null;
    }

    // ────────────────── 运行时自愈（2026-11-12） ──────────────────

    private static volatile java.util.Map<String, String> sAutoFound = null;
    private static volatile java.util.List<String> sAutoNotes = null;
    private static volatile boolean sAutoTried = false;
    private static volatile String[] sApkPaths = null;
    private static volatile long sAutoMs = 0L;
    private static volatile int sAutoClasses = 0;

    /**
     * 当前线程是否为主线程。
     *
     * 用反射取 Looper：本类会被纯 JVM 单测编译，测试 classpath 里只有
     * android.util.Log 的桩，直接引用 android.os.Looper 会让单测编译失败。
     * 判不出来时保守返回 true —— 宁可不扫描，也不能卡 UI。
     */
    private static boolean isMainThread() {
        try {
            Class<?> looper = Class.forName("android.os.Looper");
            Object main = looper.getMethod("getMainLooper").invoke(null);
            if (main == null) return true;
            Object cur = looper.getMethod("myLooper").invoke(null);
            return cur == main;
        } catch (Throwable ignored) {}
        try {
            return "main".equals(Thread.currentThread().getName());
        } catch (Throwable t) {
            return true;
        }
    }

    /** 后台扫描是否已在跑（防重复起线程）。 */
    private static volatile boolean sScanRunning = false;

    // ── 2026-12-01 审计新增：失败退避 + 扫描代次 ──
    /** 连续扫描失败次数（成功后归零）。用于指数退避。 */
    private static volatile int sAutoFailCount = 0;
    /** 下一次允许扫描的时间戳（0 = 立即可扫）。 */
    private static volatile long sAutoNextTryAt = 0L;
    /**
     * 扫描代次。每次扫描自增；扫描线程完成后只有「代次仍是当前值」才允许写回结果。
     * 用途：换 APK 路径 / 超时放弃后，迟到的旧结果不得覆盖新状态（防脏写）。
     */
    private static volatile long sScanGeneration = 0L;

    /** 单次结构扫描的硬超时（毫秒）。实测正常解析 250~750ms，10s 留足余量。 */
    private static final long SCAN_TIMEOUT_MS = 10_000L;

    // 2026-12-01 审计复核修复（阻塞 2）：扫描结果三态。
    /** 扫描成功并已写回。 */
    private static final int SCAN_OK = 0;
    /** 扫描失败（APK 读不到 / 0 命中 / 抛异常）—— 应计入失败并退避。 */
    private static final int SCAN_FAIL = 1;
    /** 结果作废（代次已变 / 被更新的扫描取代）—— **不是失败**，不计失败、不退避。 */
    private static final int SCAN_SUPERSEDED = 2;

    /**
     * 执行一次结构扫描并把结果写回（2026-12-01 审计新增）。
     *
     * <p>拆出来的目的：把「扫描 + 结果校验 + 写回」收在一处，方便加代次/失败回滚，
     * 也便于单测直接驱动（不依赖 Thread）。
     *
     * <p><b>为什么返回三态而不是 boolean</b>（复核阻塞 2）：
     * 旧实现把「代次作废」也返回 false，两个调用方一律按失败处理 →
     * 一次**成功**的扫描若被另一轮更新的代次挤掉，反而被记成失败并写下退避窗口。
     * 作废不是失败，必须分开。
     *
     * @param gen 本轮代次；写回前校验仍是当前代次，否则丢弃（防迟到线程脏写）
     */
    private static int runScanLocked(long gen) {
        String[] paths = sApkPaths;
        if (paths == null || paths.length == 0) return SCAN_FAIL;
        // 2026-12-01 审计复核修复（阻塞 3）：解析阶段带硬超时。
        //   没有 deadline 时，坏 zip / IO 卡死会让扫描线程永久占住，
        //   sScanRunning 永远为 true → 后续所有自愈请求被挡回（等同模块永久失能）。
        //   10s 对 22k 类的正常解析（实测 250~750ms）留了 13 倍余量。
        long deadline = System.currentTimeMillis() + SCAN_TIMEOUT_MS;
        io.github.wlmosv_png.tgautosign.host.DexReader dr =
                io.github.wlmosv_png.tgautosign.host.DexReader.fromApk(deadline, paths);
        if (dr == null) {
            addLog("宿主符号自愈：DexReader 为空（APK 读不到或解析超时 "
                    + SCAN_TIMEOUT_MS + "ms）");
            return SCAN_FAIL;
        }
        io.github.wlmosv_png.tgautosign.host.HostLocator.Result r =
                io.github.wlmosv_png.tgautosign.host.HostLocator.locate(dr);
        // 代次校验：扫描期间若已换路径/重开新一轮，本轮结果作废
        if (gen != sScanGeneration) {
            addLog("宿主符号自愈：扫描结果作废（代次已变）—— 不计失败");
            return SCAN_SUPERSEDED;
        }
        int got = (r == null || r.found == null) ? 0 : r.found.size();
        if (got == 0) {
            addLog("宿主符号自愈：0 个符号命中，保留原状态");
            return SCAN_FAIL;
        }
        sAutoFound = r.found;
        sAutoNotes = r.notes;
        sAutoMs = r.scanMs;
        sAutoClasses = dr.classCount();
        addLog("宿主符号自愈：自动定位 " + got + "/"
                + io.github.wlmosv_png.tgautosign.host.HostLocator.LEGACY.length
                + "（" + r.scanMs + "ms，扫描 " + sAutoClasses + " 类）");
        for (java.util.Map.Entry<String, String> e : r.found.entrySet()) {
            addLog("  ≈ " + e.getKey() + " → " + simple(e.getValue()));
        }
        for (String n : r.notes) addLog("  ! " + n);
        // 成功 → 清掉「扫描期间写进去的 MISS」，否则 null 会让后续调用继续失败
        CLASS_CACHE.clear();
        MEMBER_CACHE.clear();
        persistAutoFound();
        sAutoTried = true;                    // 只有成功才算 tried（P0-1）
        sSupersededRestarts = 0;              // 成功即重置「作废重起」额度
        // 2026-12-03：扫描成功立刻通知入口重装 hook（不等 6 秒轮询）
        fireHealReady();
        return SCAN_OK;
    }

    /**
     * 触发一次后台自愈扫描（不等待）。
     *
     * 主线程调用路径专用：Application.attach 里既要拿到符号，又不能卡 UI。
     * 扫完会清缓存 + 落盘，之后的调用（含下次启动）直接命中缓存。
     */
    private static void kickBackgroundScan() {
        if (sScanRunning || sAutoFound != null || sApkPaths == null) return;
        // 双保险：attachStore 顺序若被改动，这里再试一次读盘
        if (sStore != null) {
            loadPersisted();
            if (sAutoFound != null) return;
        }
        synchronized (HostSymbols.class) {
            if (sScanRunning || sAutoFound != null) return;
            sScanRunning = true;
        }
        final long gen = ++sScanGeneration;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                int st = SCAN_FAIL;
                try {
                    // 直接调 runScanLocked：后台线程不该再走 autoLocate（那会重新判主线程）
                    st = runScanLocked(gen);
                } catch (Throwable e) {
                    addLog("后台自愈扫描异常：" + e);
                    st = SCAN_FAIL;
                } finally {
                    if (st == SCAN_OK) {
                        sAutoFailCount = 0;
                        sAutoNextTryAt = 0L;
                    } else if (st == SCAN_FAIL) {
                        // 2026-12-01：失败也退避，避免后台线程反复重扫 22k 类
                        sAutoFailCount++;
                        long backoff = Math.min(60_000L, 2_000L * sAutoFailCount);
                        sAutoNextTryAt = System.currentTimeMillis() + backoff;
                        addLog("后台自愈失败（第 " + sAutoFailCount + " 次），"
                                + (backoff / 1000) + "s 后可重试");
                    }
                    // st == SCAN_SUPERSEDED：结果被更新的一轮取代。
                    // 2026-12-03 修复：旧实现这里什么都不做 —— 而「取代它的那一轮」
                    //   可能根本不存在（forceAutoHeal 旧版会平白把代次 +1）。
                    //   结果就是本进程内再也没有扫描在跑，符号永久为空。
                    //   现在：作废后**立刻补起一轮**，保证永远有一轮在跑。
                    if (st == SCAN_SUPERSEDED) {
                        addLog("后台自愈结果作废，补起一轮新的扫描");
                        restartScanSoon();
                    }
                    sScanRunning = false;
                }
            }
        }, "TGAutoSign-scan");
        t.setDaemon(true);
        try {
            t.start();
            addLog("宿主符号：已在后台启动结构扫描（主线程不等待）");
        } catch (Throwable e) {
            sScanRunning = false;
            addLog("宿主符号：后台扫描线程启动失败 " + e);
        }
    }

    /**
     * 上一轮结果作废后补起一轮（2026-12-03）。
     *
     * <p>为什么不在扫描线程的 finally 里直接调 kickBackgroundScan：
     * 那一刻 {@code sScanRunning} 还是 true，会被它自己的前置判断挡回。
     * 这里先置位再排队，保证「作废」不会变成「永久停摆」。
     */
    /**
     * 「作废后重起」的次数上限（2026-12-03 加）。
     *
     * <p>为什么必须有：{@code SCAN_SUPERSEDED → restartScanSoon → 新扫描 →
     * 又因换路径被作废 → 再 restart} 理论上能自激。虽然 {@code provideApkPaths}
     * 有「数组相同就 return」的守卫，正常不会触发，但**无限重扫 22k 类**的代价
     * 是 CPU 与日志双爆，不能只靠「理论上不会」。超限后放弃并明确记一条。
     */
    static final int MAX_RESTART_ON_SUPERSEDED = 3;
    private static volatile int sSupersededRestarts = 0;

    /** 作废重起次数（只读诊断，供门禁断言「不会无限重扫」）。 */
    public static int supersededRestartCount() { return sSupersededRestarts; }

    private static void restartScanSoon() {
        if (sApkPaths == null) return;
        if (sSupersededRestarts >= MAX_RESTART_ON_SUPERSEDED) {
            addLog("宿主符号：作废重起已达上限 " + MAX_RESTART_ON_SUPERSEDED
                    + " 次，停止重试（等下次进程启动或换 APK）");
            return;
        }
        sSupersededRestarts++;
        try {
            new Thread(new Runnable() {
                @Override public void run() {
                    // 让当前扫描线程先跑完 finally（sScanRunning=false）
                    try { Thread.sleep(200L); } catch (Throwable ignored) {}
                    kickBackgroundScan();
                }
            }, "TGAutoSign-scan-retry").start();
        } catch (Throwable ignored) {}
    }

    /**
     * 自愈就绪后主动重装业务 hook（2026-12-03 新增）。
     *
     * <p><b>为什么必须有</b>：{@code scheduleHookReinstallAfterHeal()} 只在
     * {@code initBusiness()} 里挂一次 6 秒轮询；进程若在那 6 秒内被回收（真机 13.4.2
     * 实测：02:22:49 启动，02:22:49 就再没日志），轮询根本不会触发，
     * 而重装 hook 是**唯一**能把锚点 A/B 挂上去的机会 —— 于是这个进程永久残废，
     * 用户侧表现就是「更新后第一次不能用，得重启好几次」。
     *
     * <p>现在：扫描成功时直接回调到这里（跨线程 post 到主线程），
     * 不依赖任何轮询窗口。轮询保留为兜底。
     */
    public interface HealListener {
        /** 在**非主线程**回调；实现方自己切线程。 */
        void onHealReady(String summary);
    }

    private static volatile HealListener sHealListener = null;

    /** 由入口注册（模块加载时调一次即可）。 */
    public static void setHealListener(HealListener l) {
        sHealListener = l;
    }

    /** 扫描成功后通知（只通知一次；重复通知由调用方幂等吸收）。 */
    private static void fireHealReady() {
        HealListener l = sHealListener;
        if (l == null) return;
        try {
            l.onHealReady(summaryLine());
        } catch (Throwable t) {
            addLog("自愈回调异常：" + t);
        }
    }

    // ─────────────────── 自愈结果持久化（2026-11-28 新增） ───────────────────
    //
    // 为什么必须落盘：自愈一次要扫 22k 个类（70~430ms）。如果每次冷启动都重扫，
    // 主线程等不起、后台线程又要抢 CPU。把「包名|versionCode → 9 个真实类名」
    // 存下来，下次同版本启动直接命中，零扫描。
    // 版本号变了就自然失效（key 里带 versionCode），不需要额外的失效逻辑。

    /**
     * 持久化接口（2026-11-28）。
     *
     * 故意不直接依赖 android.content.SharedPreferences：本类会被纯 JVM 单测编译，
     * 测试 classpath 里没有 android.content 的桩，直接引用会让单测编译失败。
     * 由入口实现这两个方法，把 prefs 的读写包在外面。
     */
    public interface Store {
        String get(String key);
        void put(String key, String value);
    }

    private static volatile Store sStore = null;

    /**
     * 由入口在 install **之前**调用一次（要带 pkg/versionCode，落盘 key 依赖它们）。
     * null 时持久化静默跳过（单测环境）。
     *
     * 顺序很重要（2026-11-28 实测）：先 attachStore 再 install，install 里的预解析
     * 就能直接命中磁盘缓存，不会先起一个"没有活干"的后台扫描线程。
     */
    public static void attachStore(Store st, String pkg, long versionCode) {
        sStore = st;
        sPkg = pkg;
        sVersionCode = versionCode;
        // 故意**不**在这里读盘：此刻 install() 还没跑，sLoader 是 null，
        // loadPersisted 里的 canLoad(v) 会全部失败 → 刚恢复的缓存被当成脏数据丢掉。
        // 真机实测就卡在这里：日志先打「宿主符号解析 MC=✗」，紧接着才打「已从磁盘恢复」。
        // 读盘统一放到 installInternal 里（sLoader 就绪之后）。
    }

    /** base APK 的字节数（构建指纹；读不到返回 0）。 */
    private static long apkSizeOf(String[] paths) {
        if (paths == null || paths.length == 0) return 0L;
        try {
            java.io.File f = new java.io.File(paths[0]);
            return f.isFile() ? f.length() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static String persistKey() {
        return "hostsym_" + sPkg + "_" + sVersionCode;
    }

    /** 从磁盘恢复自愈结果（同包名 + 同 versionCode 才用）。 */
    private static void loadPersisted() {
        Store sp = sStore;
        if (sp == null || sPkg == null) return;
        if (sAutoFound != null) return;          // 已恢复/已扫描，无需重复读盘
        try {
            String raw = sp.get(persistKey());
            if (raw == null || raw.length() == 0) return;
            java.util.Map<String, String> m = new java.util.LinkedHashMap<String, String>();
            for (String line : raw.split("\n")) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                if (k.length() > 0 && v.length() > 0) m.put(k, v);
            }
            if (m.isEmpty()) return;
            // 2026-12-01：校验构建指纹。不匹配 = 换过包（换渠道/重装），缓存不可信。
            String fp = m.remove("__apkSize");
            long cur = apkSizeOf(sApkPaths);
            if (fp != null && cur > 0) {
                long saved;
                try { saved = Long.parseLong(fp); } catch (Throwable t) { saved = -1L; }
                if (saved > 0 && saved != cur) {
                    addLog("宿主符号：落盘缓存来自不同的包（size " + saved
                            + " ≠ " + cur + "），丢弃并重新扫描");
                    return;
                }
            }
            if (m.isEmpty()) return;
            // 落盘的结果必须仍然可加载，否则视为脏数据丢弃（宿主可能被降级/换包）
            for (String v : m.values()) {
                if (!canLoad(v)) { addLog("宿主符号：落盘缓存已失效（类不存在），丢弃"); return; }
            }
            boolean first = (sAutoFound == null);
            sAutoFound = m;
            sAutoTried = true;
            if (first) {
                addLog("宿主符号：已从磁盘恢复 " + m.size() + " 个符号（免扫描）");
            }
        } catch (Throwable t) {
            addLog("宿主符号：恢复落盘缓存失败 " + t);
        }
    }

    /**
     * 把自愈结果序列化为落盘串（2026-12-01 审计复核修复，替代原空洞测试）。
     *
     * <p>抽成**纯函数**的原因：原来的「指纹行必须保留」测试是自己往 Store 里塞
     * {@code __apkSize=} 再读回来 —— 断言只复读了测试自己的输入，永远绿，
     * 真正的写入路径完全没有覆盖。抽出来后门禁可以直接断言「给定 map，
     * 序列化结果首行必须是指纹」，缺陷无处可藏。
     *
     * <p>格式：首行 {@code __apkSize=<n>}，随后每行 {@code Key=Value}。
     *
     * @param m        符号映射（键为旧名简单名，值为实际类名）
     * @param apkSize  base APK 字节数（0 表示读不到，仍写指纹行但值为 0）
     */
    static String serializeAutoFound(java.util.Map<String, String> m, long apkSize) {
        StringBuilder sb = new StringBuilder();
        sb.append("__apkSize=").append(apkSize);
        if (m != null) {
            for (java.util.Map.Entry<String, String> e : m.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                sb.append('\n').append(e.getKey()).append('=').append(e.getValue());
            }
        }
        return sb.toString();
    }

    /** 把自愈结果写盘。 */
    private static void persistAutoFound() {
        Store sp = sStore;
        java.util.Map<String, String> m = sAutoFound;
        if (sp == null || m == null || m.isEmpty()) return;
        try {
            sp.put(persistKey(), serializeAutoFound(m, apkSizeOf(sApkPaths)));
            addLog("宿主符号：自愈结果已落盘（" + m.size() + " 个）");
        } catch (Throwable t) {
            addLog("宿主符号：落盘失败 " + t);
        }
    }

    /** 宿主 APK 路径（base + split；自愈解析 dex 用）。缺失则自愈不可用。 */
    public static void provideApkPaths(String... paths) {
        if (paths == null || paths.length == 0) return;
        java.util.List<String> list = new java.util.ArrayList<String>();
        for (String p : paths) if (p != null && !p.isEmpty()) list.add(p);
        if (list.isEmpty()) return;
        String[] arr = list.toArray(new String[0]);
        if (java.util.Arrays.equals(arr, sApkPaths)) return;
        sApkPaths = arr;
        synchronized (HostSymbols.class) {
            sAutoTried = false;
            sAutoFound = null;
            sAutoNotes = null;
            // 2026-12-01：换路径 = 全新一轮，代次自增让在跑的旧扫描结果作废；
            //   同时清失败计数与退避窗口（新 APK 值得立即试一次）。
            sScanGeneration++;
            sAutoFailCount = 0;
            sAutoNextTryAt = 0L;
            sSupersededRestarts = 0;          // 真换了 APK → 额度重置
        }
    }

    /**
     * 懒加载自愈：解析宿主 dex，用结构指纹把 9 个符号找回来（约 350ms，只在需要时跑一次）。
     */
    private static String autoLocate(String legacy) {
        if (sApkPaths == null) return null;
        if (!legacy.startsWith("org.telegram.messenger.")) return null;

        // 2026-11-28 第二轮修（真正的死链）：
        //   上一版为了躲 ANR，写成「主线程直接 return null」。而唯一的调用入口
        //   initBusiness() 就跑在 Application.attach 里 —— **主线程**。
        //   于是 install() 里的预解析 100% 走映射表，自愈一次都不会执行；
        //   映射表没有新版本档 → 全盘失配 → 用户侧「一个版本就用不了」。
        //   这不是「兜底没生效」，是「兜底从来没跑过」。
        //
        //   现在分三种情况：
        //     · 已有缓存结果 → 直接读（零开销）
        //     · 主线程且无缓存 → **触发一次后台扫描并立即返回 null**（不等待，不卡 UI）
        //     · 非主线程 → 就地同步扫描（首帧之外，等得起）
        //   扫描完成后会清缓存并把结果落盘，下一次调用（甚至下一次启动）直接命中。
        java.util.Map<String, String> cached = sAutoFound;
        if (cached != null) return cached.get(simple(legacy));

        if (isMainThread()) {
            kickBackgroundScan();
            return null;
        }
        // 2026-12-01 审计修复（P0-1 / P0-2）：
        //   旧实现在扫描**之前**把 sAutoTried 置 true，失败时只写日志不回滚 ——
        //   一次扫描失败（IO 忙 / dex 异常 / 超时）就让本进程内所有符号永久不可用，
        //   用户只能杀进程重开。这正是"宿主更新后必须重启好几次才行"的成因。
        //   现在：
        //     · 只有**拿到非空结果**才算 tried（失败可重试）
        //     · 连续失败做指数退避，避免失败后每条调用都重扫 22k 类
        //     · 扫描带代次号，超时/换路径后旧线程的结果一律丢弃（防脏写）
        //     · 超时后放弃本轮，**不写缓存**（绝不用半成品覆盖好缓存）
        long nowMs = System.currentTimeMillis();
        if (nowMs < sAutoNextTryAt) return null;          // 退避窗口内不重试
        if (!sAutoTried) {
            synchronized (HostSymbols.class) {
                if (!sAutoTried) {
                    final long gen = ++sScanGeneration;    // 本轮代次
                    int st = SCAN_FAIL;
                    try {
                        st = runScanLocked(gen);
                    } catch (Throwable t) {
                        addLog("宿主符号自愈异常：" + t);
                        st = SCAN_FAIL;
                    }
                    if (st == SCAN_OK) {
                        sAutoFailCount = 0;
                        sAutoNextTryAt = 0L;
                    } else if (st == SCAN_FAIL) {
                        // 失败 → 允许重试，但要退避
                        sAutoFailCount++;
                        long backoff = Math.min(60_000L, 2_000L * sAutoFailCount);
                        sAutoNextTryAt = System.currentTimeMillis() + backoff;
                        addLog("宿主符号自愈失败（第 " + sAutoFailCount
                                + " 次），" + (backoff / 1000) + "s 后重试");
                    }
                    // SCAN_SUPERSEDED：作废，不计失败、不退避
                }
            }
        }
        java.util.Map<String, String> f = sAutoFound;
        return f == null ? null : f.get(simple(legacy));
    }

    // ── 2026-12-01 审计新增：只读诊断接口（供门禁/面板判断自愈健康度）──

    /** 连续扫描失败次数（成功后归零）。 */
    public static int autoFailCount() { return sAutoFailCount; }

    /** 下一次允许扫描的时间戳（0 = 立即可扫）。 */
    public static long autoNextTryAt() { return sAutoNextTryAt; }

    /** 是否已有可用符号结果（内存或磁盘恢复）。 */
    public static boolean autoReady() { return sAutoFound != null && !sAutoFound.isEmpty(); }

    /**
     * 自愈是否已被标记为"试过"（只有**成功**才允许为 true）。
     *
     * <p>这是 P0-1 的核心不变量：失败时若它为 true，本进程内就永远不会再扫描，
     * 用户只能杀进程重开。门禁直接断言它，比间接观察失败计数更可靠。
     */
    public static boolean autoTried() { return sAutoTried; }

    /**
     * 自愈健康度一句话（面板与门禁用）。
     * 语义：ready = 有结果；fails = 连续失败次数；retryIn = 距下次可试的秒数。
     */
    public static String autoHealth() {
        long wait = sAutoNextTryAt - System.currentTimeMillis();
        return (autoReady() ? "ready" : "not-ready")
                + " fails=" + sAutoFailCount
                + " retryIn=" + (wait > 0 ? (wait / 1000 + "s") : "now");
    }

    /** 自愈结果摘要（面板显示用）；未触发过返回 null。 */
    public static String autoHealSummary() {
        java.util.Map<String, String> f = sAutoFound;
        if (f == null) return null;
        return "自愈 " + f.size() + "/" + io.github.wlmosv_png.tgautosign.host.HostLocator.LEGACY.length
                + "（" + sAutoMs + "ms / " + sAutoClasses + " 类）";
    }

    /** 自愈过程中的注释（未定位项、多候选等）。 */
    public static java.util.List<String> autoHealNotes() {
        java.util.List<String> n = sAutoNotes;
        return n == null ? new java.util.ArrayList<String>() : new java.util.ArrayList<String>(n);
    }

    /**
     * 强制重跑运行时自愈并清空符号缓存（2026-11-27）。
     *
     * 什么时候用：按 versionCode 取到的映射档跨了一个大版本后可能"类存在但已不是它"
     * （13.2.2 的 wp 在 13.3 里仍是个类，契约弱校验会偶发放行），此时 mapClass 拿到的是
     * 错类 → getInstance 解析不到 → 真机日志「MessagesController 为空(account=0)」，签到全灭。
     * 拿到 null 的调用方可以调一次本方法再重试，让自愈按结构指纹重新定位。
     *
     * 代价：一次 dex 结构扫描（约 350ms），只应在失败路径上、且去抖后调用。
     */
    public static synchronized void forceAutoHeal() {
        if (!sInstalled) return;
        CLASS_CACHE.clear();
        MEMBER_CACHE.clear();
        sAutoTried = false;
        sAutoFound = null;
        sAutoNotes = null;
        // 2026-12-01 审计复核修复（阻塞 1）：
        //   P0-2 引入退避后，这里若不清 sAutoNextTryAt，随后的 autoLocate 会在
        //   「退避窗口内」直接 return null —— 「强制重跑」被静默吞掉，
        //   而 healOnceForMessagesController 的重试次数照样被消耗（名存实亡）。
        //   强制重跑语义上就是「不管退避，立刻试一次」。
        sAutoFailCount = 0;
        sAutoNextTryAt = 0L;
        // ── 2026-12-03 修复（1.7.4 在 13.4.2 上「整进程永久失明」的第二个死因）──
        //
        // 旧实现无条件 `sScanGeneration++`，本意是「作废在跑的旧扫描」。
        // 但它把**正在跑、而且本来就正确**的那一轮也作废了：
        //   ① install() 已经 kickBackgroundScan()，扫描线程正在跑；
        //   ② CORE 启动后第一次取 MessagesController 失败 → 走到这里 → 代次 +1；
        //   ③ 在跑的扫描完成 → runScanLocked 发现代次已变 → 返回 SCAN_SUPERSEDED；
        //   ④ 这个分支「什么都不做」：不写结果、不记失败、**也不重新起扫描**；
        //   ⑤ 主线程上的 autoLocate 永远只 kick 一次（sScanRunning 期间直接返回）——
        //      于是本进程内符号永久为空，运行日志刷「MessagesController 为空(account=N)」，
        //      用户侧就是「签到不了，必须杀进程重开」。
        //   真机 13.4.2 实测：进程活了两分半，符号一直是 ✗。
        //
        // 现在：路径没变（provideApkPaths 才代表换了 APK，那里才该作废），
        //   所以不再动代次；并且**保证一定有一轮扫描在跑**。
        if (!sScanRunning && sApkPaths != null) {
            kickBackgroundScan();
        }
        addLog("强制重跑宿主符号自愈（映射档可能跨大版本失配）");
    }

    /**
     * 供 TGAutoSignCore.classEx 使用：返回「该旧名对应的类」。
     * 解析不出来返回 null（调用方自行回退到原 Class.forName 逻辑，保持旧行为）。
     */
    public static Class<?> mapClass(String legacy) {
        if (!sInstalled || legacy == null || sLoader == null) return null;
        if (!legacy.startsWith("org.telegram.messenger.")) return null;   // 只管会被混淆的包
        Object c = CLASS_CACHE.get(legacy);
        if (c == MISS) return null;
        if (c instanceof Class) return (Class<?>) c;
        Class<?> r = null;
        try {
            Class<?> direct = Class.forName(legacy, false, sLoader);
            r = direct;
        } catch (Throwable ignored) {}
        if (r == null) {
            String actual = resolveMappedClassName(legacy);
            if (actual != null) {
                try { r = Class.forName(actual, false, sLoader); } catch (Throwable ignored) {}
            }
        }
        // 2026-11-28：**解析失败时不要永久缓存 MISS**。
        //   真机实测：冷启动早期（结构指纹还没就绪）会有人先问一次 MessagesController，
        //   拿到 null 后被记成 MISS，之后即使自愈结果已恢复，这个 MISS 仍然挡在前面，
        //   表现为「NC/UC 都 ✓，只有 MC 恒 ✗」。
        //   只缓存成功结果；失败下次重新解析（自愈就绪后自然就能成功）。
        if (r != null) CLASS_CACHE.put(legacy, r);
        return r;
    }

    private static boolean verifyClassContract(String legacy, String actual) {
        for (String[] c : CLASS_CONTRACTS) {
            if (!c[0].equals(legacy)) continue;
            try {
                Class<?> cls = Class.forName(actual, false, sLoader);
                String spec = c[1];
                if (spec.startsWith("s:")) {                       // 父类等于某旧名
                    String want = spec.substring(2);
                    // 2026-11-08 修复：原来用 mapClass（只管 org.telegram.messenger.*），
                    // "java.lang.Object" 会返回 null → 契约恒假。改为先按旧名映射、再按真名加载。
                    Class<?> wantCls = mapTgOrSystem(want);
                    if (wantCls == null || cls.getSuperclass() != wantCls) return false;
                    // ★ 2026-11-12（真机实证的假阳性）：父类为 Object 的契约对任何顶层类都成立，
                    //   它**证明不了身份**。13.2.1 档的 SharedConfig→tz 在 13.2.2 上照样「通过」
                    //   （tz 这个类存在、父类也是 Object），而 13.2.2 真正的 SharedConfig 是 uz。
                    //   更糟的是：假阳性会让自愈永远不被触发（映射表"看起来没问题"）。
                    //   这类恒真契约必须由运行时结构指纹再确认一次 —— 判据与 hostmap-gen.py 同源。
                    if ("java.lang.Object".equals(want)) {
                        // 2026-11-28 第二轮修：
                        //   旧写法是 `return heal == null || heal.equals(actual);` ——
                        //   自愈拿不到结果时（主线程 / 没跑完）**直接放行**，
                        //   等于恒真契约原样通过。这正是 13.2.1 的 tz 在 13.2.2 上被当成
                        //   SharedConfig、官网版 pp/ss 在 Play 版上被当成真类的成因：
                        //   映射名存在 + 父类 Object → 放行 → 拿到错类 → 全链失配。
                        //
                        //   现在改成「**没有自愈证据就不放行**」：
                        //     · 自愈有结果 → 必须与它一致
                        //     · 自愈无结果 → 拒绝（宁可这条走不通，也不拿错类）
                        //   代价：自愈没跑完时 SharedConfig 这类恒真契约会短暂不可用。
                        //   但 SharedConfig 只用于「读 activeAccounts 找槽位」，
                        //   而槽位判定已经改成 getCurrentUser()（不依赖 SharedConfig），
                        //   所以这条拒绝是安全的 —— 少了它不会让签到停摆。
                        String heal = autoLocate(legacy);
                        if (heal == null) {
                            addDiag("契约无法确认（自愈未就绪），拒绝采用 " + simple(actual));
                            return false;
                        }
                        return heal.equals(actual);
                    }
                    return true;
                }
                if (spec.startsWith("c:")) {                       // 存在某构造函数
                    return findUniqueCtor(cls, spec.substring(2)) != null;
                }
                if (spec.startsWith("f:")) {                       // 存在某类型（可选名字）的字段
                    String[] parts = spec.substring(2).split(":", -1);
                    return findFieldByType(cls, typeOf(parts[0]), parts.length > 1 && parts[1].length() > 0 ? parts[1] : null) != null;
                }
                if (spec.startsWith("mx:")) {                      // 存在至少一个方法：参数 -> 返回
                    String[] parts = spec.substring(3).split(":", -1);
                    return !methodsStructural(cls, typeOfList(parts[0]), typeOf(parts[1]), null).isEmpty();
                }
                if (spec.startsWith("ms:")) {                      // static 方法：参数 -> 返回
                    String[] parts = spec.substring(3).split(":", -1);
                    return findMethodStructural(cls, typeOfList(parts[0]), typeOf(parts[1]), Boolean.TRUE) != null;
                }
                if (spec.startsWith("m:")) {                       // 方法：参数 -> 返回
                    String[] parts = spec.substring(2).split(":", -1);
                    return findMethodStructural(cls, typeOfList(parts[0]), typeOf(parts[1]), null) != null;
                }
            } catch (Throwable t) {
                addDiag("结构校验异常 " + actual + ": " + t);
                return false;
            }
        }
        return true;   // 没写契约的符号只做「存在性」校验
    }

    private static Class<?> typeOf(String n) {
        if (n == null || n.isEmpty()) return null;
        switch (n) {
            case "int": return int.class;
            case "long": return long.class;
            case "boolean": return boolean.class;
            case "void": return void.class;
            default: break;
        }
        // 2026-11-08 修复：数组的规范名要单独处理。
        //   Class.getName() 对数组返回 "[Ljava.lang.Object;"，而人类/契约里写的是
        //   "java.lang.Object[]"。原来不处理 → Class.forName 失败 → 返回 null →
        //   sameTypes 把该位置当通配符 → 契约被静默放宽（NotificationCenter 的
        //   「唯一」契约因此被 k/m 两个候选判死，整个类被拒绝）。
        if (n.endsWith("[]")) {
            Class<?> comp = typeOf(n.substring(0, n.length() - 2));
            return comp == null ? null : java.lang.reflect.Array.newInstance(comp, 0).getClass();
        }
        if (n.startsWith("[L") && n.endsWith(";")) {
            Class<?> comp = mapTgOrSystem(n.substring(2, n.length() - 1).replace('/', '.'));
            return comp == null ? null : java.lang.reflect.Array.newInstance(comp, 0).getClass();
        }
        Class<?> c = mapTgOrSystem(n);
        return c;
    }

    private static Class<?>[] typeOfList(String csv) {
        if (csv == null || csv.isEmpty()) return new Class<?>[0];
        String[] parts = csv.split(",");
        Class<?>[] out = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = typeOf(parts[i]);
        return out;
    }

    private static Class<?> mapTgOrSystem(String n) {
        try {
            Class<?> c = mapClass(n);
            if (c != null) return c;
        } catch (Throwable ignored) {}
        try { return Class.forName(n, false, sLoader); } catch (Throwable ignored) {}
        return null;
    }

    // ─────────────────────────── 方法解析 ───────────────────────────

    /**
     * 在 owner 上定位一个成员方法。
     *
     * @param owner    实际类（通常来自 {@link #mapClass}）
     * @param legacy   Telegram 原名
     * @param types    参数类型（可能含 null，表示该位置不限）
     * @param staticReq true=必须 static，false=必须实例，null=不限
     * @return 唯一命中的 Method；找不到或存在歧义返回 null
     */
    public static Method method(Class<?> owner, String legacy, Class<?>[] types, Boolean staticReq) {
        if (owner == null || legacy == null) return null;
        String ck = owner.getName() + "#" + legacy + sig(types) + "#" + staticReq;
        Object cached = MEMBER_CACHE.get(ck);
        if (cached == MISS) return null;
        if (cached instanceof Method) return (Method) cached;

        Method m = null;
        // ① 按原名直查（含父类链）—— 旧版与未混淆成员都走这里，行为与历史一致。
        m = findMethodByName(owner, legacy, types);
        // ①' 版本档成员提示：结构分不开的重载（见 MEMBER_HINTS 说明）
        if (m == null && sMapped) {
            String actual = MEMBER_HINTS.get(pickTier(sVersionCode) + "|" + ownerLegacyName(owner)
                    + "#" + legacy + sig(types));
            if (actual != null) {
                Class<?> c = owner;
                while (c != null && c != Object.class) {
                    try { m = c.getDeclaredMethod(actual, types); break; } catch (Throwable ignored) {}
                    c = c.getSuperclass();
                }
                if (m != null) addDiag("成员提示命中 " + simple(owner.getName()) + "." + legacy
                        + sig(types) + " → " + actual);
            }
        }
        if (m == null) {
            // ② 结构解析：参数表（+ 返回类型提示）唯一命中。
            Class<?> ret = null;
            String hint = METHOD_RET_HINTS.get(key(ownerLegacyName(owner), legacy, sig(types)));
            if ("@self".equals(hint)) ret = owner;
            // 2026-11-08 修复：这里原来用 mapTgOrSystem，而它不认基本类型（long/boolean/void
            // 都返回 null）→ 返回类型提示静默失效 → 只剩参数表 → 多候选被拒。
            // typeOf() 才同时支持基本类型与类名。
            else if (hint != null) ret = typeOf(hint);
            m = findMethodStructural(owner, types, ret, staticReq);
            if (m == null && ret != null) {
                // 提示的返回类型可能因 fork/版本不同（例如返回自定义接口），退回参数表唯一性。
                m = findMethodStructural(owner, types, null, staticReq);
            }
            // ── 2026-12-03 兜底（13.4.2 实测补）：单例访问器的形态判据 ──
            //
            // 事故：MC(o77) 上 static (I) 有两个（s1→self、w1→SharedPreferences）。
            // 一旦返回类型提示没命中（映射表无档 + 自愈结果还没写回），
            // 纯参数表判定就是「多候选」→ 返回 null → getInstance 永远解不出来。
            // 这里给「getInstance」这一个符号加形态兜底：
            //   static (int) -> 自身，且**全类唯一**。R8 不会为一个类生成两个
            //   「单例访问器」形态的方法，所以这条判据是安全的（歧义即放弃）。
            if (m == null && "getInstance".equals(legacy) && sMapped) {
                m = findUniqueSelfFactory(owner, types, staticReq);
                if (m != null) {
                    addDiag("形态兜底命中 " + simple(owner.getName()) + ".getInstance"
                            + sig(types) + " → " + m.getName());
                }
            }
            if (m != null) addDiag("结构解析方法 " + simple(owner.getName()) + "." + legacy + sig(types)
                    + " → " + m.getName());
        }
        if (m != null) {
            try { m.setAccessible(true); } catch (Throwable ignored) {}
        }
        MEMBER_CACHE.put(ck, m == null ? MISS : m);
        return m;
    }

    /**
     * 返回**全部**结构候选（winding 到父类链为止）。
     * 用于「同一签名有多个等价入口」的符号 —— 典型是 NotificationCenter 的
     * k / m 两个 (int,Object[])-&gt;void：两者都是「发通知」入口，全部挂上即可，
     * 重复投递由模块既有的 (peer, msgId) 去重吸收。
     * 顺序：若命中成员提示，把提示的那个排在最前。
     */
    public static java.util.List<Method> methods(Class<?> owner, String legacy, Class<?>[] types,
                                                 Class<?> ret, Boolean staticReq) {
        java.util.List<Method> out = new java.util.ArrayList<Method>();
        if (owner == null || legacy == null) return out;
        Method hinted = method(owner, legacy, types, staticReq);      // 提示/直查优先
        if (hinted != null) out.add(hinted);
        for (Method m : methodsStructural(owner, types, ret, staticReq)) {
            if (!out.contains(m)) out.add(m);
        }
        return out;
    }

    /** 结构候选全集（不去重提示，不做唯一性判定）。 */
    private static java.util.List<Method> methodsStructural(Class<?> owner, Class<?>[] types,
                                                            Class<?> ret, Boolean staticReq) {
        java.util.List<Method> out = new java.util.ArrayList<Method>();
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            Method[] ms;
            try { ms = c.getDeclaredMethods(); } catch (Throwable t) { ms = new Method[0]; }
            for (Method m : ms) {
                if (types != null && !sameTypes(m.getParameterTypes(), types)) continue;
                if (ret != null && m.getReturnType() != ret) continue;
                if (staticReq != null && Modifier.isStatic(m.getModifiers()) != staticReq.booleanValue()) continue;
                if (!out.contains(m)) out.add(m);
            }
            c = c.getSuperclass();
        }
        return out;
    }

    /** 当前版挡位（versionCode 取百位）。 */
    public static long pickTier(long versionCode) {
        long best = -1L;
        for (Long k : CLASS_MAPS.keySet()) if (versionCode >= k && k > best) best = k;
        return best;
    }

    /**
     * 热路径专用：**非混淆宿主直接返回 null**，让调用方继续走原有的 getMethod 路径。
     * 这样 13.1.1 及更早 / 不混淆 fork 的每次反射开销与本次改动前完全一致（零回归），
     * 只有真正被混淆的宿主才付出解析成本。
     */
    public static Method methodFast(Class<?> owner, String legacy, Class<?>[] types, Boolean staticReq) {
        if (!sInstalled || !sMapped) return null;
        return method(owner, legacy, types, staticReq);
    }

    /** 便捷重载：不带参数类型时用空参数表。 */
    public static Method method(Class<?> owner, String legacy) {
        return method(owner, legacy, new Class<?>[0], null);
    }

    /** 旧名（若 owner 是映射来的类，返回它是哪个旧名）。 */
    private static String ownerLegacyName(Class<?> owner) {
        if (owner == null) return null;
        String n = owner.getName();
        if (sMapped) {
            String[][] map = (sMapOverride != null) ? sMapOverride : pickMap(sVersionCode);
            if (map != null) {
                for (String[] pair : map) if (pair[1].equals(n)) return pair[0];
            }
            // ── 2026-12-03 修复（1.7.4 在 Telegram 13.4.2 上「签到全灭」的直接死因）──
            //
            // 事故链（真机 73941 实测）：
            //   · 映射表没有 73941 档 → pickMap 返回 null → 本方法**只能返回混淆名 o77**；
            //   · 于是 METHOD_RET_HINTS / FIELD_TYPE_HINTS / MEMBER_HINTS 三个提示表
            //     全部按 "o77#getInstance(int)" 之类的键去查 → 一条都命中不了；
            //   · 提示失效后 method() 退化成「纯参数表唯一性」判定；
            //   · 而 13.4.2 的 MessagesController(o77) 上恰有 **两个** static (I) 方法
            //     （s1 → self、w1 → SharedPreferences）→ 多候选 → findMethodStructural 返回 null；
            //   · 于是 getInstance 解不出来 → getMessagesController() 恒 null
            //     → 运行日志刷「MessagesController 为空(account=N)」→ 一个都签不了。
            //
            // 关键点：**自愈明明已经把类找回来了**（日志「自愈 9/9」），死在成员解析这一步。
            // 现在从自愈结果反查旧名（sAutoFound 是 simpleName → 实际名），
            // 让提示表在新版本首发（映射表还没补档）时依然有效。
            java.util.Map<String, String> auto = sAutoFound;
            if (auto != null) {
                for (java.util.Map.Entry<String, String> e : auto.entrySet()) {
                    if (e.getValue() != null && e.getValue().equals(n)) {
                        return "org.telegram.messenger." + e.getKey();
                    }
                }
            }
        }
        return n;
    }

    /** 参数签名（人类可读规范名）：数组写成 java.lang.Object[]，与各类提示表的键一致。 */
    private static String sig(Class<?>[] types) {
        StringBuilder sb = new StringBuilder("(");
        if (types != null) {
            for (int i = 0; i < types.length; i++) {
                if (i > 0) sb.append(',');
                Class<?> t = types[i];
                if (t == null) { sb.append('*'); continue; }
                if (t.isArray()) {
                    Class<?> comp = t;
                    int dim = 0;
                    while (comp.isArray()) { comp = comp.getComponentType(); dim++; }
                    sb.append(comp.getName());
                    for (int d = 0; d < dim; d++) sb.append("[]");
                } else {
                    sb.append(t.getName());
                }
            }
        }
        return sb.append(')').toString();
    }

    private static Method findMethodByName(Class<?> owner, String name, Class<?>[] types) {
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredMethod(name, types);
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    /**
     * 结构匹配：遍历 owner 自身声明的全部方法（含父类链，直到 Object），
     * 找出参数表完全一致、返回类型一致（ret=null 表示不限）、static 标记一致的方法。
     * 唯一命中才返回；0 个或多个都返回 null（歧义必须拒绝）。
     */
    private static Method findMethodStructural(Class<?> owner, Class<?>[] types, Class<?> ret, Boolean staticReq) {
        List<Method> hits = new ArrayList<>();
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            Method[] ms;
            try { ms = c.getDeclaredMethods(); } catch (Throwable t) { ms = new Method[0]; }
            for (Method m : ms) {
                if (types != null && !sameTypes(m.getParameterTypes(), types)) continue;
                if (ret != null && m.getReturnType() != ret) continue;
                if (staticReq != null && Modifier.isStatic(m.getModifiers()) != staticReq.booleanValue()) continue;
                hits.add(m);
                if (hits.size() > 1) return null;   // 早退：已经歧义
            }
            c = c.getSuperclass();
        }
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /**
     * 单例访问器形态兜底（2026-12-03，13.4.2 事故驱动）。
     *
     * <p>判据：{@code static} + 参数表匹配 + **返回类型是 owner 自身**，
     * 且整条父类链上满足该形态的方法**唯一**。
     *
     * <p>为什么安全：R8 对一个类只会保留一个「自己造自己」的静态工厂
     * （Telegram 的 {@code getInstance(int)}）。13.4.2 实测
     * {@code o77.s1(I)->o77} 唯一，另一个 {@code w1(I)->SharedPreferences} 被返回类型排除。
     * 真有多个时返回 null —— 宁可这条不通，也不拿错方法。
     */
    private static Method findUniqueSelfFactory(Class<?> owner, Class<?>[] types, Boolean staticReq) {
        if (owner == null) return null;
        if (staticReq != null && !staticReq.booleanValue()) return null;   // 必须是 static
        Method hit = null;
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            Method[] ms;
            try { ms = c.getDeclaredMethods(); } catch (Throwable t) { ms = new Method[0]; }
            for (Method m : ms) {
                if (!Modifier.isStatic(m.getModifiers())) continue;
                if (types != null && !sameTypes(m.getParameterTypes(), types)) continue;
                if (m.getReturnType() != owner) continue;
                if (hit != null) return null;      // 歧义 → 放弃
                hit = m;
            }
            c = c.getSuperclass();
        }
        return hit;
    }

    private static boolean sameTypes(Class<?>[] a, Class<?>[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (b[i] == null) continue;             // 通配
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    private static Constructor<?> findUniqueCtor(Class<?> owner, String csv) {
        Class<?>[] types = typeOfList(csv);
        List<Constructor<?>> hits = new ArrayList<>();
        try {
            for (Constructor<?> ctor : owner.getDeclaredConstructors()) {
                if (sameTypes(ctor.getParameterTypes(), types)) hits.add(ctor);
            }
        } catch (Throwable ignored) {}
        return hits.size() == 1 ? hits.get(0) : null;
    }

    // ─────────────────────────── 字段解析 ───────────────────────────

    public static Field field(Class<?> owner, String legacy, Class<?> expectedType) {
        if (owner == null || legacy == null) return null;
        String ck = owner.getName() + "#f#" + legacy + "#" + (expectedType == null ? "" : expectedType.getName());
        Object cached = MEMBER_CACHE.get(ck);
        if (cached == MISS) return null;
        if (cached instanceof Field) return (Field) cached;

        Field f = null;
        // ① 按原名直查
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            try { f = c.getDeclaredField(legacy); break; } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        // ② 结构解析（按类型唯一命中）
        if (f == null && expectedType != null) {
            f = findFieldByType(owner, expectedType, null);
            if (f != null) addDiag("结构解析字段 " + simple(owner.getName()) + "." + legacy
                    + " → " + f.getName() + " (" + f.getType().getSimpleName() + ")");
        }
        if (f != null) {
            try { f.setAccessible(true); } catch (Throwable ignored) {}
        }
        MEMBER_CACHE.put(ck, f == null ? MISS : f);
        return f;
    }

    private static Field findFieldByType(Class<?> owner, Class<?> type, String mustName) {
        if (type == null) return null;
        List<Field> hits = new ArrayList<>();
        Class<?> c = owner;
        while (c != null && c != Object.class) {
            Field[] fs;
            try { fs = c.getDeclaredFields(); } catch (Throwable t) { fs = new Field[0]; }
            for (Field fd : fs) {
                if (mustName != null && !mustName.equals(fd.getName())) continue;
                if (fd.getType() == type) {
                    hits.add(fd);
                    if (hits.size() > 1) return null;
                }
            }
            c = c.getSuperclass();
        }
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /** 字段类型提示（旧名 + 字段名 → 期望类型）。查不到返回 null。 */
    public static Class<?> fieldTypeHint(Class<?> owner, String legacyField) {
        if (!sMapped) return null;   // 非混淆宿主：字段名就是原名，走直查即可
        String hint = FIELD_TYPE_HINTS.get(key(ownerLegacyName(owner), legacyField, ""));
        if (hint == null) return null;
        return typeOf(hint);
    }

    /**
     * 智能字段读取：给「旧字段名」，返回该对象上对应的值。
     * 旧版（名字保留 / tgnet 包）走直查；混淆宿主按类型提示定位。
     */
    public static Object fieldValue(Object obj, String legacyField) {
        if (obj == null || legacyField == null) return null;
        Class<?> owner = obj.getClass();
        Field f = field(owner, legacyField, null);
        if (f == null) {
            Class<?> hintType = fieldTypeHint(owner, legacyField);
            if (hintType != null) f = field(owner, legacyField, hintType);
        }
        if (f == null) return null;
        try { return f.get(obj); } catch (Throwable t) { return null; }
    }

    /**
     * 是否是「消息对象」（MessageObject 的替代判据）。
     * 混淆后类名不再含 MessageObject，改按结构判定：类里持有 TLRPC$Message 字段。
     */
    public static boolean looksLikeMessageObject(Class<?> cls) {
        if (cls == null) return false;
        if (cls.getName().contains("MessageObject")) return true;   // 旧版/未混淆 fork 的快路径
        Class<?> msg = mapTgOrSystem("org.telegram.tgnet.TLRPC$Message");
        if (msg == null) return false;
        Class<?> c = cls;
        int guard = 0;
        while (c != null && c != Object.class && guard++ < 8) {
            try {
                for (Field fd : c.getDeclaredFields()) {
                    if (fd.getType() == msg && !Modifier.isStatic(fd.getModifiers())) return true;
                }
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return false;
    }

    /** 取「消息对象」内部的 TLRPC$Message（messageOwner 的结构替代）。 */
    public static Object ownerMessage(Object messageObject) {
        if (messageObject == null) return null;
        Class<?> msg = mapTgOrSystem("org.telegram.tgnet.TLRPC$Message");
        if (msg == null) return null;
        Class<?> c = messageObject.getClass();
        int guard = 0;
        while (c != null && c != Object.class && guard++ < 8) {
            try {
                for (Field fd : c.getDeclaredFields()) {
                    if (fd.getType() != msg || Modifier.isStatic(fd.getModifiers())) continue;
                    fd.setAccessible(true);
                    Object v = fd.get(messageObject);
                    if (v != null) return v;
                }
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    // ─────────────────────────── 通知 id ───────────────────────────

    /**
     * didReceiveNewMessages 的通知 id。
     * 旧版读 NotificationCenter 的 public static final int 字段真值；
     * 混淆宿主读不到字段名（字段名也是混淆的），退到官方源码常量 1 —— 并在模块侧用
     * 「参数形状」二次过滤（见 TGAutoSignEntry），因此即使常量偶有出入也不会误触发。
     */
    public static int didReceiveNewMessagesId(Class<?> notificationCenter) {
        if (notificationCenter != null) {
            try {
                Field f = notificationCenter.getField("didReceiveNewMessages");
                return f.getInt(null);
            } catch (Throwable ignored) {}
            for (Field f : notificationCenter.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                if (!"didReceiveNewMessages".equals(f.getName())) continue;
                try { f.setAccessible(true); return f.getInt(null); } catch (Throwable ignored) {}
            }
        }
        return NOTIFICATION_DID_RECEIVE_NEW_MESSAGES;
    }

    /** didReceiveNewMessages 的参数形状：(ArrayList, boolean)。 */
    public static boolean looksLikeDidReceiveArgs(Object args) {
        try {
            if (!(args instanceof Object[])) return false;
            Object[] a = (Object[]) args;
            if (a.length != 2) return false;
            if (!(a[0] instanceof java.util.List)) return false;
            if (!(a[1] instanceof Boolean)) return false;
            java.util.List<?> l = (java.util.List<?>) a[0];
            if (l.isEmpty()) return true;
            Object first = l.get(0);
            return first == null || looksLikeMessageObject(first.getClass());
        } catch (Throwable t) {
            return false;
        }
    }

    // ─────────────────────────── 能力汇总 ───────────────────────────

    /** 关键符号是否齐备（决定业务 Hook 能否安装）。 */
    public static boolean hasMessagesController() {
        return mapClass("org.telegram.messenger.MessagesController") != null;
    }

    public static boolean hasNotificationCenter() {
        return mapClass("org.telegram.messenger.NotificationCenter") != null;
    }

    public static boolean hasUserConfig() {
        return mapClass("org.telegram.messenger.UserConfig") != null;
    }

    /** 一行汇总，写进启动日志与 /jmb 自检面板。 */
    public static String summaryLine() {
        if (!sInstalled) return "未安装（模块未初始化）";
        if (!sMapped) {
            return "原名直查 · MC=" + (hasMessagesController() ? "✓" : "✗")
                    + " NC=" + (hasNotificationCenter() ? "✓" : "✗")
                    + " UC=" + (hasUserConfig() ? "✓" : "✗");
        }
        String base = "混淆映射(" + sMapLabel + ") · MC=" + (hasMessagesController() ? "✓" : "✗")
                + " NC=" + (hasNotificationCenter() ? "✓" : "✗")
                + " UC=" + (hasUserConfig() ? "✓" : "✗");
        String heal = autoHealSummary();
        return heal == null ? base : base + " · " + heal;
    }

    /** 宿主版本是否已被本模块适配（用于「明确显示不兼容」）。 */
    public static boolean hostAdapted() {
        return hasMessagesController() || hasNotificationCenter();
    }

    // ─────────────────────────── 兼容旧调用 ───────────────────────────

    /** MessagesController \u7684\u300c\u66f4\u65b0\u5165\u53e3\u300d\u65b9\u6cd5\u96c6\u5408\uff08\u951a\u70b9 A \u7684\u76ee\u6807\uff09\u3002
     * \u65e7\u7248\uff1a\u539f\u540d\u4ee5 processUpdate \u5f00\u5934\u7684\u5168\u90e8\u65b9\u6cd5\uff08\u4e0e\u5386\u53f2\u5b9e\u73b0\u5b8c\u5168\u4e00\u81f4\uff09\u3002
     * \u6df7\u6dc6\u5bbf\u4e3b\uff1a\u6309\u7ed3\u6784\u6307\u7eb9\u5b9a\u4f4d\uff0813.2.0 \u5b9e\u6d4b
     * processUpdateArray = (ArrayList,ArrayList,ArrayList,boolean,int):boolean\uff0c\u5168\u5305\u552f\u4e00\uff09\u3002
     */
    public static List<Method> processUpdateMethods(Class<?> mc) {
        List<Method> out = new ArrayList<>();
        if (mc == null) return out;
        try {
            for (Method m : mc.getDeclaredMethods()) {
                if (m.getName().startsWith("processUpdate")) out.add(m);
            }
        } catch (Throwable ignored) {}
        if (!out.isEmpty()) return out;

        Class<?> upd = mapTgOrSystem("org.telegram.tgnet.TLRPC$Updates");
        addNonNull(out, method(mc, "processUpdateArray",
                new Class<?>[]{java.util.ArrayList.class, java.util.ArrayList.class, java.util.ArrayList.class,
                        boolean.class, int.class}, Boolean.FALSE));
        if (upd != null) {
            addNonNull(out, method(mc, "processUpdates",
                    new Class<?>[]{upd, boolean.class}, Boolean.FALSE));
        }
        addNonNull(out, method(mc, "processUpdatesQueue",
                new Class<?>[]{int.class, int.class}, Boolean.FALSE));
        return out;
    }

    private static void addNonNull(List<Method> out, Method m) {
        if (m != null && !out.contains(m)) out.add(m);
    }

    /** 供 TGAutoSignCore 的静态反射辅助使用（无 cl 参数时）。 */
    public static Object staticInvokeCompat(Class<?> cls, String legacy, Class<?>[] types, Object[] args) throws Exception {
        Method m = method(cls, legacy, types, Boolean.TRUE);
        if (m == null) m = cls.getMethod(legacy, types);
        return m.invoke(null, args);
    }

    public static Object invokeCompat(Object obj, String legacy, Class<?>[] types, Object[] args) throws Exception {
        Method m = method(obj.getClass(), legacy, types, null);
        if (m == null) m = obj.getClass().getMethod(legacy, types);
        return m.invoke(obj, args);
    }
}
