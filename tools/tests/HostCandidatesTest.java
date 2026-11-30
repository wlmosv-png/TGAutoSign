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
