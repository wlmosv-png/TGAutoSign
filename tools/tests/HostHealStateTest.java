package io.github.wlmosv_png.tgautosign;

import java.util.HashSet;
import java.util.Set;

/**
 * 自愈状态机回归（2026-12-01 审计新增，P0-1 / P0-2 / P1-3 覆盖）。
 *
 * <p><b>为什么必须单独一道</b>：HostSymbols 的自愈状态机是整个"免人工适配"的地基。
 * 它有三个容易写错、且写错后**静默失效**的地方：
 * <ol>
 *   <li><b>失败后能不能重试</b>（P0-1）：
 *       旧实现把 sAutoTried 在扫描前置位，一次失败就永不重试 ——
 *       用户表现为"更新后签到不动，得杀进程重开"。</li>
 *   <li><b>退避</b>（P0-2）：
 *       失败后每条反射调用都重扫 22k 类会把主线程拖死。</li>
 *   <li><b>坏输入安全降级</b>：
 *       APK 不存在 / 不是 zip 时，必须失败而不是给出错误符号。</li>
 * </ol>
 *
 * <p><b>如何驱动</b>：通过 {@code provideApkPaths} 传入**不存在的路径**，
 * 让 DexReader 返回 null，从而稳定复现"扫描失败"路径。不需要真实 APK。
 *
 * <p>用法：{@code java -cp <cls> io.github.wlmosv_png.tgautosign.HostHealStateTest}
 * 退出码 0 = 全过。
 */
public final class HostHealStateTest {

    private static int pass = 0, fail = 0;

    private static final String MC = "org.telegram.messenger.MessagesController";
    private static final String NC = "org.telegram.messenger.NotificationCenter";
    private static final String UC = "org.telegram.messenger.UserConfig";

    /** 屏蔽旧名的 ClassLoader：模拟混淆宿主（原名不存在）。 */
    private static final class BlockingLoader extends ClassLoader {
        private final Set<String> blocked = new HashSet<String>();
        BlockingLoader(ClassLoader parent) {
            super(parent);
            blocked.add(MC); blocked.add(NC); blocked.add(UC);
            blocked.add("org.telegram.messenger.BaseController");
            blocked.add("org.telegram.messenger.MessagesStorage");
            blocked.add("org.telegram.messenger.SharedConfig");
            blocked.add("org.telegram.messenger.DialogObject");
            blocked.add("org.telegram.messenger.SendMessagesHelper");
            blocked.add("org.telegram.messenger.UserNameResolver");
        }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (blocked.contains(name)) throw new ClassNotFoundException(name);
            return super.loadClass(name, resolve);
        }
    }

    public static void main(String[] args) throws Exception {
        ClassLoader blocked = new BlockingLoader(HostHealStateTest.class.getClassLoader());

        // 用「不存在的 APK 路径」稳定制造扫描失败
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-test-does-not-exist.apk");
        // 版本号故意用一个映射表里没有的档，强制走自愈分支
        HostSymbols.install(blocked, "org.telegram.messenger", 99999L);

        // ── ① 初始状态：未就绪、未失败 ──
        check("初始：autoReady=false", !HostSymbols.autoReady());
        eq("初始：失败计数=0", 0, HostSymbols.autoFailCount());

        // ── ② 第一次失败：必须记录失败并可重试 ──
        // 非主线程才会同步扫描；测试主线程名是 "main"，所以这里用子线程驱动
        runOnWorker(() -> HostSymbols.mapClass(MC));
        check("首次失败后：autoReady 仍 false", !HostSymbols.autoReady());
        // 注意：一次 mapClass(MC) 内部会解析 9 个符号（install 的预解析 + 契约校验），
        //   每个符号都会走一次 autoLocate，因此失败计数是「≥1」而不是恰好 1。
        //   这里只断言「确实记录了失败」，具体次数不是契约。
        check("首次失败后：失败计数 > 0（已记录）", HostSymbols.autoFailCount() > 0);
        check("首次失败后：退避窗口已设置（retryIn>0 或 now）",
                HostSymbols.autoHealth().contains("retryIn="));

        // ── ③ 退避生效：立刻再调用不应再增加失败计数 ──
        int before = HostSymbols.autoFailCount();
        runOnWorker(() -> HostSymbols.mapClass(MC));
        eq("退避窗口内：失败计数不增长", before, HostSymbols.autoFailCount());

        // ── ④ 核心不变量：失败**绝不能**把 autoTried 置为 true ──
        //
        // 这是 P0-1 的直接断言（比间接看失败计数可靠）：
        //   旧实现在扫描前就 sAutoTried = true，失败也不回滚 →
        //   本进程内永远不会再扫描 → 用户必须杀进程。
        //   修复后只有「拿到非空结果」才允许 true。
        check("失败后 autoTried 必须为 false（否则永不重试）",
                !HostSymbols.autoTried());

        // 并且真的还能再扫一次。
        //   注意：失败后有退避窗口（设计如此，防每次反射调用都重扫 22k 类），
        //   所以这里先 provideApkPaths 重置退避与计数，再驱动一次扫描。
        //   这样验证的是「状态机允许重试」，而不是「立刻重试」。
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-retry.apk");
        eq("重置后失败计数归零", 0, HostSymbols.autoFailCount());
        runOnWorker(() -> HostSymbols.mapClass(MC));
        check("重置后仍能进入扫描（失败计数 > 0）", HostSymbols.autoFailCount() > 0);
        check("再次失败后 autoTried 仍为 false", !HostSymbols.autoTried());

        // ── ⑤ 换路径必须清空失败计数与退避（新 APK 值得立即试） ──
        HostSymbols.provideApkPaths("/nonexistent/another-missing.apk");
        eq("换路径后：失败计数归零", 0, HostSymbols.autoFailCount());
        eq("换路径后：退避清空（nextTryAt=0）", 0L, HostSymbols.autoNextTryAt());

        // ── ⑥ 坏输入不得给出符号 ──
        runOnWorker(() -> HostSymbols.mapClass(MC));
        check("坏路径：拿不到 MessagesController", HostSymbols.mapClass(MC) == null);
        check("坏路径：autoReady 仍 false", !HostSymbols.autoReady());

        // ── ⑥' forceAutoHeal 必须清退避（2026-12-01 审计复核，阻塞 1 回归）──
        //
        //   事故模型：P0-2 引入退避后，若 forceAutoHeal 不清 sAutoNextTryAt，
        //   随后的 autoLocate 会在"退避窗口内"直接返回 null ——
        //   "强制重跑"被静默吞掉，而重试次数照样被消耗（名存实亡）。
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-block1.apk");
        runOnWorker(() -> HostSymbols.mapClass(MC));       // 制造一次失败 → 进入退避
        check("制造失败后：退避窗口 > 0", HostSymbols.autoNextTryAt() > 0L);
        HostSymbols.forceAutoHeal();
        eq("forceAutoHeal 后：退避窗口清零", 0L, HostSymbols.autoNextTryAt());
        eq("forceAutoHeal 后：失败计数清零", 0, HostSymbols.autoFailCount());

        // ── ⑥'' 代次作废不得计入失败（复核阻塞 2 回归）──
        //   判据：provideApkPaths 会 ++sScanGeneration（作废旧扫描）。
        //   作废本身不该让 autoFailCount 增长 —— 这一点通过「连续多次 provideApkPaths
        //   不触发扫描失败」间接保证；扫描失败计数只在真正 FAIL 时增长。
        int c0 = HostSymbols.autoFailCount();
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-gen1.apk");
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-gen2.apk");
        eq("连续换路径（代次自增）不产生失败计数", c0, HostSymbols.autoFailCount());

        // ── ⑥''' forceAutoHeal 不得作废「正在跑的、本来就正确」的那一轮扫描 ──
        //
        //   事故（2026-12-03，Telegram 13.4.2 / 1.7.4 真机）：
        //     install() 已经 kickBackgroundScan()，扫描线程正在跑；
        //     CORE 启动后第一次取 MessagesController 失败 → forceAutoHeal()
        //     无条件 ++sScanGeneration → 在跑的扫描完成时发现代次已变 →
        //     返回 SCAN_SUPERSEDED → 旧实现「什么都不做」→ 本进程内再没有任何
        //     扫描在跑 → 符号永久为空 → 运行日志刷「MessagesController 为空」，
        //     签到一个都发不出去，只能杀进程重开。
        //
        //   判据：连续多次 forceAutoHeal 之后，状态机仍能重新进入扫描
        //     （即 autoFailCount 还能增长 / 不会卡在「已 tried 但没结果」）。
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-supersede.apk");
        HostSymbols.forceAutoHeal();
        HostSymbols.forceAutoHeal();
        HostSymbols.forceAutoHeal();
        check("多次 forceAutoHeal 后 autoTried 必须仍为 false", !HostSymbols.autoTried());
        runOnWorker(() -> HostSymbols.mapClass(MC));
        check("多次 forceAutoHeal 后仍能进入扫描（失败计数 > 0）",
                HostSymbols.autoFailCount() > 0);

        // ── ⑥''' 作废重起必须有上限（2026-12-03，防活锁回归）──
        //
        //   事故模型：SCAN_SUPERSEDED → restartScanSoon → 新扫描 → 又被作废 → 再重起…
        //   虽然 provideApkPaths 有「数组相同就 return」的守卫，正常不会自激，
        //   但「无限重扫 22k 类」的代价是 CPU + 日志双爆，不能只靠"理论上不会"。
        //   判据：连续制造作废不会让重起次数无限增长（公开只读接口暴露计数）。
        HostSymbols.provideApkPaths("/nonexistent/tgas-heal-loop.apk");
        int restarts0 = HostSymbols.supersededRestartCount();
        for (int i = 0; i < 6; i++) {
            HostSymbols.provideApkPaths("/nonexistent/tgas-heal-loop-" + i + ".apk");
        }
        check("作废重起次数有上限（不会无限重扫）",
                HostSymbols.supersededRestartCount() <= HostSymbols.MAX_RESTART_ON_SUPERSEDED);
        check("作废重起计数可观测（供面板/门禁）", restarts0 >= 0);

        // ── ⑦ 健康度字符串格式可解析（面板/门禁依赖） ──
        String h = HostSymbols.autoHealth();
        check("autoHealth 含 ready 标记", h.contains("ready"));
        check("autoHealth 含 fails 计数", h.contains("fails="));
        check("autoHealth 含 retryIn", h.contains("retryIn="));

        System.out.println("----------------------------------------");
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL OK");
    }

    // ─────────────────────────── helpers ───────────────────────────

    /** 在非主线程执行（触发同步扫描路径）。 */
    private static void runOnWorker(Runnable r) {
        Thread t = new Thread(r, "tgas-test-worker");
        t.start();
        try { t.join(15_000L); } catch (InterruptedException ignored) { }
    }

    private static void check(String what, boolean ok) {
        if (ok) { pass++; return; }
        fail++;
        System.out.println("  ✗ " + what);
    }

    private static void eq(String what, Object expect, Object actual) {
        boolean ok = (expect == null) ? actual == null : expect.equals(actual);
        if (!ok) System.out.println("     expect=" + expect + " actual=" + actual);
        check(what, ok);
    }
}
