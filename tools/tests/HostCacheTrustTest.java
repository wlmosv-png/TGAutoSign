package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 自愈缓存可信度回归（2026-12-01 审计新增，P1-3 覆盖）。
 *
 * <p><b>要防的事故</b>：落盘 key 是 {@code hostsym_<pkg>_<versionCode>}。
 * 同一包名 + 同一 versionCode 但**不同构建渠道**（Play 版 / 官网版）的混淆名可以完全不同
 * （13.3 已实测）。此时旧缓存会被当成有效数据加载，而弱契约（父类 Object）
 * 对任何顶层类都成立，{@code canLoad} 也拦不住 → 拿到错类 → 签到全灭。
 *
 * <p>修法：缓存首行写 {@code __apkSize=<base apk 字节数>}，加载时比对。
 *
 * <p><b>为什么每个场景要独立进程</b>：HostSymbols 的状态全是 static
 * （sAutoFound / sAutoTried / sInstalled / sLoader），一旦某轮把 sAutoFound 填上，
 * 后续轮的 {@code loadPersisted} 会在第一行 {@code if (sAutoFound != null) return} 直接短路，
 * 于是测到的是**上一轮的残留**而不是本轮逻辑 —— 这正是本测试第一版踩过的坑
 * （②④ 假阳性、③ 假阴性）。用子进程隔离，每个场景都是干净状态。
 *
 * <p>用法：
 * <pre>
 *   java -cp &lt;cls&gt; ...HostCacheTrustTest            # 主进程：逐场景 fork 子进程
 *   java -cp &lt;cls&gt; ...HostCacheTrustTest --case N   # 子进程：只跑第 N 个场景
 * </pre>
 * 退出码 0 = 全过。
 */
public final class HostCacheTrustTest {

    private static final String PKG = "org.telegram.messenger";
    private static final String KEY_PREFIX = "hostsym_" + PKG + "_";
    private static final String MC = "org.telegram.messenger.MessagesController";

    /** 内存版 Store。 */
    private static final class MemStore implements HostSymbols.Store {
        final Map<String, String> map = new HashMap<String, String>();
        @Override public String get(String key) { return map.get(key); }
        @Override public void put(String key, String value) { map.put(key, value); }
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && "--case".equals(args[0])) {
            System.exit(runCase(Integer.parseInt(args[1])));
        }
        runAll();
    }

    // ─────────────────── 主进程：逐场景 fork ───────────────────

    private static void runAll() throws Exception {
        String[] names = {
                "① 指纹匹配 → 缓存被采纳",
                "② 指纹不匹配 → 缓存被丢弃",
                "③ 无指纹（旧格式）→ 兼容采纳",
                "④ 缓存指向不存在的类 → 丢弃",
                "⑤ 缓存串保留 __apkSize 指纹行",
        };
        int pass = 0, fail = 0;
        for (int i = 0; i < names.length; i++) {
            int code = forkCase(i);
            if (code == 0) { pass++; }
            else { fail++; System.out.println("  ✗ " + names[i]); }
        }
        System.out.println("----------------------------------------");
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL OK");
    }

    /** 起一个干净的子 JVM 跑单个场景，返回其退出码。 */
    private static int forkCase(int idx) throws Exception {
        String javaBin = System.getProperty("java.home") + File.separator + "bin"
                + File.separator + "java";
        ProcessBuilder pb = new ProcessBuilder(
                javaBin, "-cp", System.getProperty("java.class.path"),
                HostCacheTrustTest.class.getName(), "--case", String.valueOf(idx));
        pb.redirectErrorStream(true);
        Process p = pb.start();
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) {
            if (line.startsWith("  ✗") || line.startsWith("     ")) System.out.println(line);
        }
        return p.waitFor();
    }

    // ─────────────────── 子进程：单个场景 ───────────────────

    private static int runCase(int idx) throws Exception {
        File apk = File.createTempFile("tgas-cache", ".apk");
        FileOutputStream fo = new FileOutputStream(apk);
        fo.write(new byte[4096]);
        fo.close();
        long size = apk.length();
        String path = apk.getAbsolutePath();
        long vc = 90000L + idx;                 // 每场景不同版本号（双保险）
        String key = KEY_PREFIX + vc;

        ClassLoader cl = HostCacheTrustTest.class.getClassLoader();
        MemStore st = new MemStore();
        boolean expectReady;

        switch (idx) {
            case 0:  // 指纹匹配
                st.map.put(key, "__apkSize=" + size + "\nMessagesController=" + MC);
                expectReady = true;
                break;
            case 1:  // 指纹不匹配
                st.map.put(key, "__apkSize=" + (size + 99999L) + "\nMessagesController=" + MC);
                expectReady = false;
                break;
            case 2:  // 无指纹（旧格式）
                st.map.put(key, "MessagesController=" + MC);
                expectReady = true;
                break;
            case 3:  // 指向不存在的类
                st.map.put(key, "__apkSize=" + size
                        + "\nMessagesController=com.nonexistent.NotAClass");
                expectReady = false;
                break;
            case 4:  // 指纹行必须由**写入路径**产生（不是测试自己塞的）
                // 2026-12-01 复核修复：原来这里自己往 Store 塞 "__apkSize=" 再读回，
                //   断言只复读输入，永远绿。现在改为直接调用真实的序列化函数。
                java.util.Map<String,String> probe = new java.util.LinkedHashMap<String,String>();
                probe.put("MessagesController", MC);
                probe.put("UserConfig", "org.telegram.messenger.UserConfig");
                String ser = HostSymbols.serializeAutoFound(probe, size);
                String[] lines = ser.split("\n");
                boolean firstIsFp = lines.length > 0 && lines[0].equals("__apkSize=" + size);
                boolean hasBoth = ser.contains("MessagesController=" + MC)
                        && ser.contains("UserConfig=org.telegram.messenger.UserConfig");
                boolean fpNotRepeated = ser.indexOf("__apkSize=") == ser.lastIndexOf("__apkSize=");
                if (!firstIsFp) System.out.println("     [diag] 首行不是指纹: " + (lines.length>0?lines[0]:"(空)"));
                if (!hasBoth) System.out.println("     [diag] 缺少符号行");
                if (!fpNotRepeated) System.out.println("     [diag] 指纹行重复出现");
                return (firstIsFp && hasBoth && fpNotRepeated) ? 0 : 1;
            default:
                apk.delete();
                return 2;
        }

        try {
            HostSymbols.provideApkPaths(path);
            HostSymbols.attachStore(st, PKG, vc);
            HostSymbols.install(cl, PKG, vc);
            boolean ready = HostSymbols.autoReady();
            if (ready != expectReady) {
                System.out.println("     [diag] idx=" + idx + " expect=" + expectReady
                        + " actual=" + ready + " health=" + HostSymbols.autoHealth());
                return 1;
            }
            return 0;
        } finally {
            apk.delete();
        }
    }
}
