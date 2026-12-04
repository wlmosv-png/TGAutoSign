package io.github.wlmosv_png.tgautosign;

import io.github.wlmosv_png.tgautosign.host.HostLocator;

/**
 * 宿主候选池筛选的纯逻辑回归（2026-12-01，13.4 事故驱动）。
 *
 * <p><b>事故</b>：Telegram 13.4.0 (73711) 把整个 {@code org.telegram.messenger} 包的类
 * 搬进了**默认包** —— MessagesController 变成 {@code e47}、UserConfig 变成 {@code gyb}、
 * BaseController 变成 {@code tb0}（都没有包名前缀）。
 * 旧的候选池只收 {@code org.telegram.messenger.} 前缀的类，
 * 于是两万类里只剩 2 个候选 → MessagesController 定不出来 → 自愈 0/9 全灭 →
 * 用户侧「TG 一更新模块就不能用」。
 *
 * <p>本测试锁住修复后的三条不变量：
 * <ol>
 *   <li>默认包的业务类必须**进**候选池（13.4 形态）；</li>
 *   <li>{@code org.telegram.messenger.*} 业务类必须**进**候选池（13.1~13.3 形态，不能回归）；</li>
 *   <li>框架 / 第三方 / TG 网络层与 UI 层必须**不进**（否则两万类全进来，扫不动也易误判）。</li>
 * </ol>
 */
public final class HostCandidatesTest {

    private static int pass = 0, fail = 0;

    public static void main(String[] args) {
        defaultPackageAccepted();
        legacyPackageAccepted();
        defaultPackageAcceptedByCollect();
        longNameAdaptive();
        twoAdmissionLanes();
        foreignRejected();
        System.out.println("----------------------------------------");
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL OK");
    }

    /** ① 13.4 形态：业务类在默认包，必须被接受。 */
    private static void defaultPackageAccepted() {
        // 真机实测名（13.4.0 / 73711）
        accept("e47", "MessagesController（13.4 默认包）");
        accept("gyb", "UserConfig（13.4 默认包）");
        accept("tb0", "BaseController（13.4 默认包）");
        accept("he7", "NotificationCenter（13.4 默认包）");
        accept("syb", "UserNameResolver（13.4 默认包）");
        // 单字母名（13.4 里存在大量 a/b/z 这类类）
        accept("a", "单字母类名");
        accept("z", "单字母类名 z");
    }

    /** ② 13.1~13.3 形态：仍在 messenger 包下，不能因为改动而漏掉。 */
    private static void legacyPackageAccepted() {
        accept("org.telegram.messenger.pp", "MessagesController（13.3 官网版）");
        accept("org.telegram.messenger.ss", "NotificationCenter（13.3 官网版）");
        accept("org.telegram.messenger.c20", "UserNameResolver（13.3 官网版）");
        accept("org.telegram.messenger.tp", "MessagesController（13.3 Play 版）");
        // 注：未混淆的旧版/官方直连包（org.telegram.messenger.MessagesController）
        //   **不**进候选池 —— 简单名 18 字符 > NAME_MAX。
        //   它走的是 HostSymbols 的「原名直查」快路径（canLoad 成功即返回），
        //   根本不经过 HostLocator，所以这里不做 accept 断言。
    }

    /**
     * ③' 候选池**准入逻辑**必须接受默认包（2026-12-01 审计补）。
     *
     * <p>为什么单独一条：上面 ① 只测 isForeignNamespace 这个"排除函数"，
     * 而真正的准入在 HostLocator.collect 里（排除 + 短名 + 无 $）。
     * 若有人把 collect 的准入改回 {@code c.startsWith("org.telegram.messenger.")}，
     * isForeignNamespace 仍然正确、① 仍然绿，但 13.4 的自愈会全灭。
     * 所以必须**直接测 collect 的判定**（用公开的准入谓词模拟）。
     */
    private static void defaultPackageAcceptedByCollect() {
        // 直接断言**真实准入谓词**（HostLocator.isCandidateClass），
        //   而不是只测 isForeignNamespace —— 后者抓不到「准入被改回包前缀」。
        candidate("e47", true, "默认包 3 字符必须入选");
        candidate("a", true, "默认包 1 字符必须入选");
        candidate("gyb", true, "默认包 3 字符必须入选");
        candidate("org.telegram.messenger.pp", true, "13.3 混淆名必须入选");
        // 2026-12-04 根因修复（用户报「一个 fork 一个 fork 适配太累」）：
        //   未混淆的 fork（Nagram / Turrit / Extera …）保留原始长名，
        //   MessagesController 短名 18 字符。旧断言是 false —— 那条断言**正是 bug 的化石**：
        //   它把「未混淆 fork 进不了候选池」写成了预期行为，于是自愈 0/9，
        //   只能人工给每个 fork 补映射表。
        //   实测：Nagram 13.0.2 (1254) 放开前自愈 0/9、放开后 9/9；
        //        官方 13.4.2 同一套逻辑仍 9/9（无回归）。
        candidate("org.telegram.messenger.MessagesController", true, "未混淆 fork 真名必须入选");
        candidate("org.telegram.messenger.NotificationCenter", true, "未混淆 fork 真名必须入选");
        candidate("org.telegram.messenger.SendMessagesHelper", true, "未混淆 fork 真名必须入选");
        candidate("org.telegram.messenger.UserConfig", true, "未混淆 fork 真名必须入选");
        // 但宿主自有包下的 UI / 音视频子包仍要排除（否则两万类全进来）
        candidate("org.telegram.messenger.ui.SomeView", false, "messenger.ui 子包必须排除");
        candidate("org.telegram.messenger.voip.VoIPService", false, "messenger.voip 子包必须排除");
        candidate("org.telegram.ui.ChatActivity", false, "UI 层必须排除");
        candidate("org.telegram.tgnet.TLRPC", false, "网络层必须排除");
        candidate("android.view.View", false, "Android 框架必须排除");
        candidate("com.example.Outer$Inner", false, "内部类必须排除");
    }

    /**
     * ③''' 两条准入线（2026-12-04）。
     *
     * <p>不变量：候选池必须**同时**接受两种宿主形态，不能偏向任何一种：
     * <ul>
     *   <li>混淆宿主（R8）：业务类被搬到默认包、名字压成 1~4 字符；</li>
     *   <li>未混淆 fork：业务类保留 {@code org.telegram.messenger.XxxYyy} 长名。</li>
     * </ul>
     *
     * <p>为什么必须有这条：这两个形态此前是「用一个长度阈值同时管」的，
     * 而那个阈值只对混淆产物成立。任何一方被挡住，用户侧就是
     * 「换了客户端/更新了版本，模块就用不了」——这正是近期用户反馈的主因。
     */
    private static void twoAdmissionLanes() {
        // 混淆宿主形态：默认包短名
        candidate("o77", true, "混淆宿主 MC（13.4.2 实测）");
        candidate("mi7", true, "混淆宿主 NC（13.4.2 实测）");
        candidate("dc0", true, "混淆宿主 BC（13.4.2 实测）");
        // 未混淆 fork 形态：长全名
        candidate("org.telegram.messenger.MessagesController", true, "未混淆 fork MC（Nagram 实测）");
        candidate("org.telegram.messenger.BaseController", true, "未混淆 fork BC（Nagram 实测）");
        candidate("org.telegram.messenger.DialogObject", true, "未混淆 fork DO（Nagram 实测）");
        // 命名空间谓词本身
        check(HostLocator.isHostOwnNamespace("org.telegram.messenger.UserConfig"),
                "isHostOwnNamespace：业务类为真");
        check(!HostLocator.isHostOwnNamespace("org.telegram.messenger.ui.ChatActivity"),
                "isHostOwnNamespace：ui 子包为假");
        check(!HostLocator.isHostOwnNamespace("o77"),
                "isHostOwnNamespace：默认包为假");
    }

    /** 断言真实准入谓词的结果。 */
    private static void candidate(String fqn, boolean expectIn, String why) {
        boolean got = HostLocator.isCandidateClass(fqn, HostLocator.NAME_MAX);
        if (got != expectIn) {
            System.out.println("     expect=" + expectIn + " actual=" + got);
        }
        check(got == expectIn, "候选准入：" + fqn + "（" + why + "）");
    }

    /**
     * ③'' 长混淆名自适应（2026-12-01 遗留问题 3 修复）。
     *
     * <p>背景：候选池用「短名 ≤ NAME_MAX」收窄。若未来某版 R8 把混淆名整体推到
     * 7~8 字符，固定 6 会让池塌陷 → 结构指纹全部「无候选」→ 自愈失效。
     * 代码里已有自适应（候选 < MIN_CANDIDATES 时放宽到 NAME_MAX_WIDE），
     * 但此前**没有任何测试**验证这条路径。
     *
     * <p>本测试断言：
     * <ol>
     *   <li>放宽阈值确实比默认阈值大（否则放宽无意义）；</li>
     *   <li>7~8 字符的类在默认阈值下被拒、在放宽阈值下被接受（这正是自适应的作用）；</li>
     *   <li>9 字符以上即使在放宽阈值下也被拒（放宽不是无限制）。</li>
     * </ol>
     */
    private static void longNameAdaptive() {
        check(HostLocator.NAME_MAX_WIDE > HostLocator.NAME_MAX, "放宽阈值 > 默认阈值");
        check(HostLocator.MIN_CANDIDATES > 0, "MIN_CANDIDATES 为正");

        String seven = "abcdefg";     // 7 字符
        String eight = "abcdefgh";    // 8 字符
        String nine  = "abcdefghi";   // 9 字符

        candidate(seven, false, "7 字符在默认阈值下被拒（NAME_MAX=" + HostLocator.NAME_MAX + "）");
        candidateAt(seven, HostLocator.NAME_MAX_WIDE, true, "7 字符在放宽阈值下被接受");
        candidateAt(eight, HostLocator.NAME_MAX_WIDE, true, "8 字符在放宽阈值下被接受");
        candidateAt(nine, HostLocator.NAME_MAX_WIDE, false, "9 字符超出放宽阈值，仍被拒");

        // 默认阈值下 6 字符必须接受（边界）
        candidate("abcdef", true, "6 字符等于 NAME_MAX，应接受");
    }

    /** 用指定阈值断言准入。 */
    private static void candidateAt(String fqn, int maxName, boolean expectIn, String why) {
        boolean got = HostLocator.isCandidateClass(fqn, maxName);
        if (got != expectIn) System.out.println("     expect=" + expectIn + " actual=" + got);
        check(got == expectIn, "长名自适应：" + why);
    }

    /** ③ 无关命名空间必须排除。 */
    private static void foreignRejected() {
        reject("android.view.View", "Android 框架");
        reject("androidx.core.app.ActivityCompat", "AndroidX");
        reject("java.util.ArrayList", "JDK");
        reject("kotlin.jvm.internal.Intrinsics", "Kotlin 运行时");
        reject("kotlinx.coroutines.Job", "Kotlin 协程");
        reject("org.telegram.tgnet.TLRPC$TL_contacts_resolveUsername", "TG 网络层");
        reject("org.telegram.ui.LaunchActivity", "TG UI 层");
        reject("com.google.android.gms.common.api.GoogleApiClient", "Google 服务");
        reject("com.android.billingclient.api.BillingClient", "计费库");
        reject("com.facebook.imagepipeline.core.ImagePipeline", "Fresco");
    }

    // ─────────────────────────── helpers ───────────────────────────

    /**
     * 断言该全限定名会进入候选池。
     *
     * <p>判据与 {@code HostLocator.shortTopLevelClasses} 一致：
     * 非无关命名空间 + 顶层（无 {@code $}）+ 简单名长度 ≤ {@link HostLocator#NAME_MAX}。
     */
    private static void accept(String fqn, String why) {
        String simple = simpleName(fqn);
        boolean ok = !HostLocator.isForeignNamespace(fqn)
                && simple.indexOf('$') < 0
                && simple.length() <= HostLocator.NAME_MAX;
        check(ok, "应接受：" + fqn + "（" + why + "）");
    }

    /** 断言该全限定名会被排除。 */
    private static void reject(String fqn, String why) {
        boolean ok = HostLocator.isForeignNamespace(fqn);
        check(ok, "应排除：" + fqn + "（" + why + "）");
    }

    private static String simpleName(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? fqn : fqn.substring(i + 1);
    }

    private static void check(boolean ok, String msg) {
        if (ok) { pass++; return; }
        fail++;
        System.out.println("  ✗ " + msg);
    }
}
