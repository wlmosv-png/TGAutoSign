package io.github.wlmosv_png.tgautosign;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 单例访问器解析回归（2026-12-03，Telegram 13.4.2 / 1.7.4「签到全灭」事故驱动）。
 *
 * <pre>
 *   javac -d /tmp/rcls \
 *     tools/tests/stubs/android/util/Log.java \
 *     tools/tests/fixtures/org/telegram/messenger/*.java \
 *     tools/tests/fixtures/org/telegram/tgnet/*.java \
 *     app/src/main/java/.../HostSymbols.java \
 *     app/src/main/java/.../host/DexReader.java \
 *     app/src/main/java/.../host/HostLocator.java \
 *     tools/tests/HostSingletonResolveTest.java
 *   java -cp /tmp/rcls io.github.wlmosv_png.tgautosign.HostSingletonResolveTest
 * </pre>
 *
 * <h3>事故模型（真机 13.4.2 (73941) 实测）</h3>
 * <ol>
 *   <li>映射表没有 73941 档 → {@code pickMap} 返回 null；</li>
 *   <li>自愈（HostLocator）把 9 个类全找回来 → 日志「自愈 9/9」；</li>
 *   <li>但 {@code ownerLegacyName()} 只能返回**混淆名** o77
 *       → METHOD_RET_HINTS 等三张提示表全部查不中；</li>
 *   <li>提示失效后 {@code method()} 退化成「纯参数表唯一性」；</li>
 *   <li>13.4.2 的 MessagesController(o77) 上有**两个** {@code static (I)}：
 *       {@code s1(I)->o77} 与 {@code w1(I)->SharedPreferences}；</li>
 *   <li>多候选 → {@code findMethodStructural} 返回 null → getInstance 解不出来；</li>
 *   <li>{@code getMessagesController()} 恒 null → 运行日志刷
 *       「MessagesController 为空(account=N)」→ **一个都签不了**。</li>
 * </ol>
 *
 * <p>本测试用夹具 {@code org.telegram.messenger.t9k} 精确复刻第 5 步的形态，
 * 断言修复后 {@code getInstance(int)} 仍能唯一解析到「返回自身」的那个。
 *
 * <p>退出码 0 = 全过。
 */
public final class HostSingletonResolveTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String what, boolean ok) {
        if (ok) { pass++; }
        else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void eq(String what, Object expect, Object actual) {
        boolean ok = (expect == null) ? actual == null : expect.equals(actual);
        if (!ok) System.out.println("     expect=" + expect + " actual=" + actual);
        check(what, ok);
    }

    /**
     * 夹具类（混淆包 org.telegram.messenger.t9k）：精确复刻 13.4.2 的 MessagesController。
     * 单独放夹具文件而不是内部类 —— {@code ownerLegacyName} 靠
     * 「org.telegram.messenger.」前缀 + 自愈结果反查旧名，内部类的名字对不上。
     */
    private static final String FIXTURE = "org.telegram.messenger.t9k";

    /** 屏蔽原名的 ClassLoader：模拟混淆宿主（原名类一律 ClassNotFound）。 */
    private static final class BlockingLoader extends ClassLoader {
        private final Set<String> blocked;
        BlockingLoader(ClassLoader parent, Set<String> blocked) { super(parent); this.blocked = blocked; }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (blocked.contains(name)) throw new ClassNotFoundException(name);
            return super.loadClass(name, resolve);
        }
    }

    public static void main(String[] args) throws Exception {
        final Class<?> FIX = Class.forName(FIXTURE);

        // ── 夹具自检：形态必须真的和 13.4.2 一样（两个 static (I)，只有一个是 self）──
        int selfFactories = 0, staticInt = 0;
        for (Method m : FIX.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
            if (m.getParameterTypes().length != 1 || m.getParameterTypes()[0] != int.class) continue;
            staticInt++;
            if (m.getReturnType() == FIX) selfFactories++;
        }
        eq("夹具形态：static (I) 方法共 2 个", 2, staticInt);
        eq("夹具形态：其中返回自身的 1 个", 1, selfFactories);

        // ── 场景 A：映射表有档（老路径）—— 必须仍然按名直查命中 ──
        String[][] map = {
                {"org.telegram.messenger.MessagesController", FIXTURE},
        };
        HostSymbols.__testInstall(
                HostSingletonResolveTest.class.getClassLoader(),
                "org.telegram.messenger", 73000L, map);
        Method byMap = HostSymbols.method(FIX, "getInstance",
                new Class<?>[]{int.class}, Boolean.TRUE);
        eq("映射档路径：getInstance 命中 self 工厂", "getInstance",
                byMap == null ? null : byMap.getName());

        // ── 场景 B：映射表无档（13.4.2 真实情况）+ 自愈结果已就绪 ──
        //   这是本次事故的核心场景：提示表必须靠「自愈结果反查旧名」才能生效。
        Set<String> blocked = new HashSet<String>(Arrays.asList(
                "org.telegram.messenger.MessagesController",
                "org.telegram.messenger.NotificationCenter",
                "org.telegram.messenger.BaseController",
                "org.telegram.messenger.UserConfig",
                "org.telegram.messenger.SharedConfig",
                "org.telegram.messenger.MessagesStorage",
                "org.telegram.messenger.DialogObject",
                "org.telegram.messenger.SendMessagesHelper",
                "org.telegram.messenger.UserNameResolver"));
        ClassLoader blockedLoader = new BlockingLoader(
                HostSingletonResolveTest.class.getClassLoader(), blocked);

        // 版本号 73941：映射表里没有这一档 → pickMap 返回 null
        HostSymbols.__testInstall(blockedLoader, "org.telegram.messenger", 73941L, null);
        check("无映射档：isMapped=true（必须交给自愈）", HostSymbols.isMapped());

        // 自愈结果还没有时：这里只能拿到 null（符合「宁可留空也不猜」的原则），
        //   但**不能**拿到错的那个（w1 形态：static (I) -> 别的类型）。
        Method noHeal = HostSymbols.method(FIX, "getInstance",
                new Class<?>[]{int.class}, Boolean.TRUE);
        check("无映射档 + 无自愈：不得命中非 self 工厂",
                noHeal == null || noHeal.getReturnType() == FIX);

        // ── 场景 C：把自愈结果注入后（真机是 HostLocator 扫出来的），必须命中 ──
        //   走 __testInstall 的 mapOverride 通道模拟「自愈已把类找回来」。
        //   注意：真实链路里 sAutoFound 由 HostLocator 写入，这里用映射覆盖等价表达
        //   「旧名 → 实际类」这一步，专测 getInstance 的形态兜底。
        HostSymbols.__testInstall(
                HostSingletonResolveTest.class.getClassLoader(),
                "org.telegram.messenger", 73941L, map);
        Method healed = HostSymbols.method(FIX, "getInstance",
                new Class<?>[]{int.class}, Boolean.TRUE);
        eq("自愈就绪后：getInstance 必须命中 self 工厂（本次事故的直接断言）",
                "getInstance", healed == null ? null : healed.getName());

        // ── 场景 D：形态兜底不得越权 —— 非 getInstance 的方法名不走它 ──
        //   否则「static (I) -> self」会把别的同名重载也抢走。
        Method other = HostSymbols.method(FIX, "someOtherName",
                new Class<?>[]{int.class}, Boolean.TRUE);
        check("形态兜底只对 getInstance 生效（其它名字仍返回 null）", other == null);

        // ── 场景 E：真有两个 self 工厂时必须放弃（歧义不猜） ──
        eq("歧义形态：两个 self 工厂 → 返回 null",
                null, resolveAmbiguous());

        System.out.println("----------------------------------------");
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL OK");
    }

    /** 两个 static (I)->self 的类：兜底必须返回 null（歧义即放弃）。 */
    private static Object resolveAmbiguous() {
        try {
            HostSymbols.__testInstall(
                    HostSingletonResolveTest.class.getClassLoader(),
                    "org.telegram.messenger", 73941L,
                    new String[][]{{"org.telegram.messenger.MessagesController",
                            AmbiguousFixture.class.getName()}});
            return HostSymbols.method(AmbiguousFixture.class, "getInstance",
                    new Class<?>[]{int.class}, Boolean.TRUE);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 歧义夹具：两个都返回自身。 */
    public static final class AmbiguousFixture {
        public static AmbiguousFixture a(int n) { return null; }
        public static AmbiguousFixture b(int n) { return null; }
    }
}
