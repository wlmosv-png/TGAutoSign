package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 运行日志的落盘与保留（2026-12-12 运行日志审计修复）。
 *
 * <p>命名：{@code run-YYYYMMDD.log} 为当日主文件；当日写满 {@link #SEGMENT_BYTES} 后
 * 主文件轮转为 {@code run-YYYYMMDD-1.log}，再满则依次下推 -2/-3…。
 *
 * <p>本类只做文件管理，不依赖 Android，纯 JVM 可测 —— 因此轮转与保留策略
 * 可以由单测直接验证（修复前这两块逻辑藏在 TGAutoSignCore 内部，无法覆盖）。
 *
 * <p>修复的两处缺陷（均有真机日志证据，见 docs/AUDIT-174-RUNTIME-STABILITY.md）：
 * <ol>
 *   <li><b>每日分片上限太小</b>：旧实现只保留 3 个分片（-1/-2/-3），第 4 次轮转
 *       直接把当日最早的分片删掉。实测 2026-12-12 当天产生 4 个分片，
 *       00:00–01:30 的记录被整体丢弃 —— 恰好丢掉「跨日之后」这段最需要审计的窗口。
 *       现在保留 {@link #MAX_SEGMENTS_PER_DAY} 个分片。</li>
 *   <li><b>清理按文件名排序</b>：旧实现用 {@code String.compareTo} 排序，
 *       而 {@code '-'(45) < '.'(46)}，导致 {@code run-YYYYMMDD-1.log} 排在
 *       {@code run-YYYYMMDD.log} **之前**。文件超过保留数时，被删的是最**新**的
 *       分片，而更老的日期反而被留下。现在按「日期 + 分片号」排序，删最旧。</li>
 * </ol>
 */
public final class LogRotation {

    /** 单个分片的大小上限。与修复前一致，不改动。 */
    public static final long SEGMENT_BYTES = 512L * 1024L;

    /** 单日最多保留的分片数（主文件 + 轮转分片）。修复前等价于 3。 */
    public static final int MAX_SEGMENTS_PER_DAY = 6;

    /** 目录里最多保留的日志文件总数（跨天）。修复前等价于 7。 */
    public static final int MAX_KEEP_FILES = 7;

    private LogRotation() { }

    /** 是否为本模块的日志文件名（run.log / run-*.log）。与 TGAutoSignCore 原有判据一致。 */
    public static boolean isLogFileName(String n) {
        if (n == null) return false;
        if (!n.endsWith(".log")) return false;
        return n.equals("run.log") || n.startsWith("run-") || n.startsWith("run.");
    }

    /**
     * 把一批日志追加到当日文件；写满则轮转。
     *
     * <p>写失败必须可观察（Diag 计数），不能静默假装成功。
     */
    public static void appendDisk(File dir, String day, List<String> batch) {
        try {
            if (dir == null || batch == null || batch.isEmpty()) return;
            File cur = new File(dir, "run-" + day + ".log");
            if (cur.length() > SEGMENT_BYTES) {
                rotate(dir, day);
                cur = new File(dir, "run-" + day + ".log");
            }
            StringBuilder sb = new StringBuilder();
            for (String s : batch) sb.append(s).append('\n');
            FileOutputStream os = new FileOutputStream(cur, true);
            os.write(sb.toString().getBytes("UTF-8"));
            os.close();
            Diag.noteWriteOk();
            pruneLogs(dir);
        } catch (Throwable t) {
            Diag.noteWriteFailure();
        }
    }

    /**
     * 轮转：把最旧的分片丢掉，其余依次下推一位，主文件成为 -1。
     *
     * <p>顺序固定为「最旧 → 最新」：[-(max-1), …, -2, -1, 主文件]。
     * 先删最旧的 -(max-1)，再从高到低下推，避免 renameTo 撞上尚未移走的同名文件。
     */
    static void rotate(File dir, String day) {
        int max = MAX_SEGMENTS_PER_DAY;
        File oldest = new File(dir, "run-" + day + "-" + (max - 1) + ".log");
        if (oldest.exists()) oldest.delete();
        for (int i = max - 1; i >= 1; i--) {
            File dst = new File(dir, "run-" + day + "-" + i + ".log");
            File src = (i == 1) ? new File(dir, "run-" + day + ".log")
                                : new File(dir, "run-" + day + "-" + (i - 1) + ".log");
            if (src.exists()) src.renameTo(dst);
        }
    }

    /**
     * 只保留最近 {@link #MAX_KEEP_FILES} 个日志文件，删掉更旧的。
     *
     * @return 实际删掉的文件数
     */
    public static int pruneLogs(File dir) {
        try {
            File[] fs = dir.listFiles();
            if (fs == null) return 0;
            List<File> logs = new ArrayList<File>();
            for (File f : fs) {
                if (f != null && f.isFile() && isLogFileName(f.getName())) logs.add(f);
            }
            if (logs.size() <= MAX_KEEP_FILES) return 0;
            // 按「日期升序 → 分片号升序」排：主文件（0）比 -1 更旧，-1 比 -2 更新。
            // 绝不能直接比文件名：'-'(45) < '.'(46) 会把 -1 排到主文件前面。
            Collections.sort(logs, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    int c = segmentDate(a.getName()).compareTo(segmentDate(b.getName()));
                    if (c != 0) return c;
                    return Integer.compare(segmentNo(a.getName()), segmentNo(b.getName()));
                }
            });
            int removed = 0;
            for (int i = 0; i + MAX_KEEP_FILES < logs.size(); i++) {
                if (logs.get(i).delete()) removed++;
            }
            return removed;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 取文件名里的日期段（run-YYYYMMDD… → YYYYMMDD）；取不到返回空串（排在最前）。 */
    static String segmentDate(String name) {
        int a = name.indexOf("run-");
        if (a < 0) return "";
        int b = a + 4;
        StringBuilder sb = new StringBuilder();
        for (int i = b; i < name.length() && i < b + 8; i++) {
            char c = name.charAt(i);
            sb.append(Character.isDigit(c) ? c : '_');
        }
        return sb.toString();
    }

    /** 分片号：主文件=0，run-YYYYMMDD-N.log=N。分片号越大越新。 */
    static int segmentNo(String name) {
        int a = name.indexOf("run-");
        if (a < 0) return 0;
        int b = a + 4;
        // 先确认「run-」后面紧跟 8 位日期，再确认日期后是 '-'，否则不是分片文件
        if (b + 8 > name.length()) return 0;
        for (int i = b; i < b + 8; i++) {
            if (!Character.isDigit(name.charAt(i))) return 0;
        }
        if (name.charAt(b + 8) != '-') return 0;          // 主文件在这里结束，分片号为 0
        int dot = name.indexOf('.', b + 8);
        if (dot < 0) return 0;
        String tail = name.substring(b + 9, dot);
        int n = 0;
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (!Character.isDigit(c)) return 0;
            n = n * 10 + (c - '0');
        }
        return n;
    }
}
