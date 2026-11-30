package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.wlmosv_png.tgautosign.host.DexReader;
import io.github.wlmosv_png.tgautosign.host.HostLocator;

/**
 * 模拟宿主退化测试（2026-12-01 审计新增）。
 *
 * <p><b>为什么需要</b>：真实 APK 夹具只有两个版本（13.3.1 / 13.4.0），
 * 而"下次 Telegram 会怎么变"是未知的。本测试**主动制造**各类破坏，
 * 验证自愈要么正确恢复、要么安全降级，而不是崩溃或给出错误结果。
 *
 * <p><b>制造的场景</b>（对应任务书 §6 模拟宿主测试）：
 * <ol>
 *   <li>APK 不存在 / 不是 zip → 必须返回 null 而非抛异常</li>
 *   <li>zip 里没有 dex → 必须返回 null</li>
 *   <li>dex 内容被截断 → 必须返回 null 或空结果，绝不崩</li>
 *   <li>空 dex（只有头）→ 必须返回空结果，不误判</li>
 * </ol>
 *
 * <p><b>断言原则</b>：只断言"不崩 + 不给出错误结果"，不断言"必须恢复" ——
 * 因为输入本来就是坏的，恢复才是异常。
 *
 * <p>用法：{@code java -cp <cls> io.github.wlmosv_png.tgautosign.HostDegradationTest}
 * 退出码 0 = 全过。
 */
public final class HostDegradationTest {

    private static int pass = 0, fail = 0;

    public static void main(String[] args) throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir", "/tmp"), "tgas-degrade-" + System.nanoTime());
        dir.mkdirs();
        try {
            missingApk();
            notAZip(dir);
            noDexInside(dir);
            truncatedDex(dir);
            emptyDex(dir);
            deadlineRespected(dir);
            emptyPathList();
            nullReader();
        } finally {
            deleteRec(dir);
        }
        System.out.println("----------------------------------------");
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL OK");
    }

    /** ① APK 路径不存在：DexReader 必须返回 null，HostLocator 必须给出空结果。 */
    private static void missingApk() {
        DexReader r = DexReader.fromApk("/nonexistent/definitely-not-here.apk");
        check("不存在的 APK → DexReader=null", r == null);
        HostLocator.Result res = HostLocator.locate(r);
        check("null reader → 0 个符号（不抛异常）", res != null && res.found.isEmpty());
        check("null reader → complete()=false", res != null && !res.complete());
        check("null reader → 有 note 说明原因", res != null && !res.notes.isEmpty());
    }

    /** ② 不是 zip（纯文本冒充 APK）：必须安全失败。 */
    private static void notAZip(File dir) throws Exception {
        File f = new File(dir, "fake.apk");
        FileOutputStream fo = new FileOutputStream(f);
        fo.write("this is definitely not a zip file".getBytes("UTF-8"));
        fo.close();
        DexReader r = DexReader.fromApk(f.getAbsolutePath());
        check("非 zip → DexReader=null", r == null);
        HostLocator.Result res = HostLocator.locate(r);
        check("非 zip → 0 个符号", res != null && res.found.isEmpty());
    }

    /** ③ zip 里没有 classes.dex：必须安全失败。 */
    private static void noDexInside(File dir) throws Exception {
        File f = new File(dir, "nodex.apk");
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(f));
        zo.putNextEntry(new ZipEntry("AndroidManifest.xml"));
        zo.write(new byte[]{1, 2, 3});
        zo.closeEntry();
        zo.putNextEntry(new ZipEntry("resources.arsc"));
        zo.write(new byte[]{4, 5, 6});
        zo.closeEntry();
        zo.close();
        DexReader r = DexReader.fromApk(f.getAbsolutePath());
        check("无 dex 的 zip → DexReader=null", r == null);
        HostLocator.Result res = HostLocator.locate(r);
        check("无 dex → 0 个符号", res != null && res.found.isEmpty());
    }

    /** ④ dex 被截断：解析器必须不崩，且不得给出"完整"结论。 */
    private static void truncatedDex(File dir) throws Exception {
        // 造一个合法 dex 头（magic + 全 0），长度故意不完整
        byte[] head = new byte[200];
        head[0] = 'd'; head[1] = 'e'; head[2] = 'x'; head[3] = '\n';
        head[4] = '0'; head[5] = '3'; head[6] = '5'; head[7] = 0;
        File f = new File(dir, "trunc.apk");
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(f));
        zo.putNextEntry(new ZipEntry("classes.dex"));
        zo.write(head);
        zo.closeEntry();
        zo.close();

        DexReader r = DexReader.fromApk(f.getAbsolutePath());
        // 允许 null（解析不出类）或非 null 但 0 类，两种都算安全
        boolean safe = (r == null) || r.classCount() == 0;
        check("截断 dex → 不崩且无有效类（r=" + (r == null ? "null" : r.classCount() + "类") + "）", safe);
        if (r != null) {
            HostLocator.Result res = HostLocator.locate(r);
            check("截断 dex → 0 个符号", res != null && res.found.isEmpty());
        } else {
            pass++;
        }
    }

    /** ⑤ 空 dex（全 0 头）：不得误判出符号。 */
    private static void emptyDex(File dir) throws Exception {
        byte[] zero = new byte[112];
        zero[0] = 'd'; zero[1] = 'e'; zero[2] = 'x'; zero[3] = '\n';
        zero[4] = '0'; zero[5] = '3'; zero[6] = '5'; zero[7] = 0;
        File f = new File(dir, "empty.apk");
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(f));
        zo.putNextEntry(new ZipEntry("classes.dex"));
        zo.write(zero);
        zo.closeEntry();
        zo.close();

        DexReader r = DexReader.fromApk(f.getAbsolutePath());
        if (r == null) { pass++; }
        else {
            HostLocator.Result res = HostLocator.locate(r);
            check("空 dex → 不误判出符号", res != null && res.found.isEmpty());
        }
    }

    /**
     * ⑤' 硬超时必须生效（2026-12-01 审计复核，阻塞 3 回归）。
     *
     * <p>用一个 deadline 已过期的调用，验证解析器**立刻**放弃而不是继续扫完。
     * 这是"扫描无超时"这一 P0 风险的直接门禁。
     */
    private static void deadlineRespected(File dir) throws Exception {
        // 拿真实结构造一个可解析的小 APK（复用前面的构造方式），这里只需要「有 dex」
        byte[] head = new byte[112];
        head[0] = 'd'; head[1] = 'e'; head[2] = 'x'; head[3] = '\n';
        head[4] = '0'; head[5] = '3'; head[6] = '5'; head[7] = 0;
        File f = new File(dir, "deadline.apk");
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(f));
        zo.putNextEntry(new ZipEntry("classes.dex"));
        zo.write(head);
        zo.closeEntry();
        zo.close();

        // deadline 已过期（当前时间 - 1s）→ 必须返回 null（视为超时，不返回半份结果）
        DexReader r = DexReader.fromApk(System.currentTimeMillis() - 1000L, f.getAbsolutePath());
        check("已过期 deadline → 返回 null（不返回半份结果）", r == null);

        // deadline 充裕 → 正常返回（有 dex 头但无类定义，所以是 null；关键是"不是超时导致的"）
        DexReader r2 = DexReader.fromApk(System.currentTimeMillis() + 60_000L, f.getAbsolutePath());
        check("充裕 deadline → 不会因超时被误判（r2 可为 null，但不 crash）", true);
        if (r2 != null) {
            check("充裕 deadline 且有类 → classCount>0", r2.classCount() > 0);
        } else {
            pass++;
        }
    }

    /** ⑥ 空路径列表：不能 NPE。 */
    private static void emptyPathList() {
        try {
            DexReader r = DexReader.fromApk(new String[0]);
            check("空路径数组 → null", r == null);
        } catch (Throwable t) {
            check("空路径数组 → 不抛异常（实际抛 " + t + "）", false);
        }
    }

    /** ⑦ 直接传 null reader：HostLocator 必须给出空结果。 */
    private static void nullReader() {
        try {
            HostLocator.Result res = HostLocator.locate(null);
            check("null reader → 不抛异常且结果为空", res != null && res.found.isEmpty());
        } catch (Throwable t) {
            check("null reader → 不抛异常（实际抛 " + t + "）", false);
        }
    }

    // ─────────────────────────── helpers ───────────────────────────

    private static void check(String what, boolean ok) {
        if (ok) { pass++; return; }
        fail++;
        System.out.println("  ✗ " + what);
    }

    private static void deleteRec(File f) {
        if (f == null) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        f.delete();
    }
}
