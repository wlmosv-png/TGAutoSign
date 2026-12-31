package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 运行日志的落盘与保留（2026-12-12 首版，2026-12-31 日志模型 v2 扩展为**分通道**）。
 *
 * <p>命名：
 * <ul>
 *   <li>{@code biz-YYYYMMDD.log} —— 业务流（{@link LogRec#CH_BIZ}）</li>
 *   <li>{@code sys-YYYYMMDD.log} —— 运维流（{@link LogRec#CH_SYS}）</li>
 *   <li>{@code diag-YYYYMMDD.log} —— 诊断流（{@link LogRec#CH_DIAG}，默认不落盘）</li>
 * </ul>
 * 当日主文件写满 {@link LogPolicy#segmentBytes} 后轮转为 {@code <prefix>-YYYYMMDD-1.log}，
 * 再满依次下推；单日分片上限与保留天数由 {@link LogPolicy} 给定。
 *
 * <p>历史兼容：v1 的文件名是 {@code run-YYYYMMDD[-N].log}，仍然被识别、可读，
 * 但不再写入。{@link #appendDisk(File, String, List)} 保留为旧签名（写 {@code run-}），
 * 仅供历史测试与迁移期使用。
 *
 * <p>本类只做文件管理，不依赖 Android，纯 JVM 可测。
 *
 * <p>历史缺陷（保留记录，勿回退）：
 * <ol>
 *   <li>每日分片上限太小：旧实现只留 3 片，第 4 次轮转把当日最早的分片删掉
 *       （2026-12-12 实测丢掉 00:00–01:30）。现在按通道给 4～6 片。</li>
 *   <li>清理按文件名排序：{@code '-'(45) < '.'(46)} 使 {@code -1} 排在主文件**之前**，
 *       超量时删的是最**新**的分片。现在按「日期 + 分片号」排序。</li>
 * </ol>
 */
public final class LogRotation {

    /** 旧版单分片上限（v1 兼容签名使用）。 */
    public static final long SEGMENT_BYTES = 512L * 1024L;

    /** 旧版单日分片数（v1 兼容签名使用）。 */
    public static final int MAX_SEGMENTS_PER_DAY = 6;

    /** 旧版目录文件总数上限（{@link #pruneLogs} 使用）。 */
    public static final int MAX_KEEP_FILES = 7;

    /** v1 文件名前缀。 */
    public static final String LEGACY_PREFIX = "run";

    private LogRotation() { }

    /** 是否为本模块的日志文件名（run.log / run-*.log / biz-* / sys-* / diag-*）。 */
    public static boolean isLogFileName(String n) {
        if (n == null) return false;
        if (!n.endsWith(".log")) return false;
        return n.equals("run.log") || n.startsWith("run-") || n.startsWith("run.")
                || n.startsWith("biz-") || n.startsWith("sys-") || n.startsWith("diag-");
    }

    // ══════════════════════════════════════════════════════════════
    //  写入
    // ══════════════════════════════════════════════════════════════

    /**
     * 旧签名（写 {@code run-}）：保留给历史测试与迁移期调用。
     *
     * @deprecated 新代码请用 {@link #appendDisk(File, int, String, List)}。
     */
    @Deprecated
    public static void appendDisk(File dir, String day, List<String> batch) {
        append(dir, LEGACY_PREFIX, day, batch, SEGMENT_BYTES, MAX_SEGMENTS_PER_DAY, -1);
    }

    /**
     * 按通道追加一批日志；写满则轮转，随后清理该通道过期文件。
     *
     * @param chan  {@link LogRec#CH_BIZ} / {@link LogRec#CH_SYS} / {@link LogRec#CH_DIAG}
     * @param day   yyyyMMdd
     */
    public static void appendDisk(File dir, int chan, String day, List<String> batch) {
        String prefix = LogPolicy.prefix(chan);
        append(dir, prefix, day, batch, LogPolicy.segmentBytes(chan),
                LogPolicy.maxSegments(chan), LogPolicy.keepDays(chan));
    }

    private static void append(File dir, String prefix, String day, List<String> batch,
                               long segBytes, int maxSeg, int keepDays) {
        try {
            if (dir == null || batch == null || batch.isEmpty()) return;
            if (day == null || day.length() == 0) return;
            if (!dir.exists()) dir.mkdirs();
            File cur = new File(dir, prefix + "-" + day + ".log");
            if (cur.length() > segBytes) {
                rotate(dir, prefix, day, maxSeg);
                cur = new File(dir, prefix + "-" + day + ".log");
            }
            StringBuilder sb = new StringBuilder(batch.size() * 96);
            for (String s : batch) {
                if (s == null) continue;
                sb.append(s).append('\n');
            }
            if (sb.length() == 0) return;
            FileOutputStream os = new FileOutputStream(cur, true);
            try {
                os.write(sb.toString().getBytes("UTF-8"));
            } finally {
                try { os.close(); } catch (Throwable ignored) { }
            }
            Diag.noteWriteOk();
            if (keepDays > 0) pruneChannel(dir, prefix, day, maxSeg, keepDays);
        } catch (Throwable t) {
            Diag.noteWriteFailure();
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  轮转
    // ══════════════════════════════════════════════════════════════

    /** 旧签名：轮转 {@code run-} 前缀，单日 {@link #MAX_SEGMENTS_PER_DAY} 片。 */
    public static void rotate(File dir, String day) {
        rotate(dir, LEGACY_PREFIX, day, MAX_SEGMENTS_PER_DAY);
    }

    /**
     * 轮转：丢掉最旧的分片，其余依次下推一位，主文件成为 {@code -1}。
     *
     * <p>顺序固定为「最旧 → 最新」：[-(max-1), …, -2, -1, 主文件]。
     * 先删最旧的 -(max-1)，再从高到低下推，避免 renameTo 撞上尚未移走的同名文件。
     */
    public static void rotate(File dir, String prefix, String day, int maxSeg) {
        try {
            if (dir == null || day == null) return;
            int max = maxSeg < 2 ? 2 : maxSeg;
            File oldest = new File(dir, prefix + "-" + day + "-" + (max - 1) + ".log");
            if (oldest.exists()) oldest.delete();
            for (int i = max - 1; i >= 1; i--) {
                File dst = new File(dir, prefix + "-" + day + "-" + i + ".log");
                File src = (i == 1) ? new File(dir, prefix + "-" + day + ".log")
                                    : new File(dir, prefix + "-" + day + "-" + (i - 1) + ".log");
                if (src.exists()) src.renameTo(dst);
            }
        } catch (Throwable ignored) { }
    }

    // ══════════════════════════════════════════════════════════════
    //  保留 / 清理
    // ══════════════════════════════════════════════════════════════

    /**
     * 旧签名：目录里最多保留 {@link #MAX_KEEP_FILES} 个日志文件（跨前缀统一计）。
     *
     * @return 实际删掉的文件数
     */
    public static int pruneLogs(File dir) {
        try {
            List<File> logs = logFiles(dir);
            if (logs.size() <= MAX_KEEP_FILES) return 0;
            int removed = 0;
            for (int i = 0; i + MAX_KEEP_FILES < logs.size(); i++) {
                if (logs.get(i).delete()) removed++;
            }
            return removed;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 按通道清理：删掉超过保留天数的日期，以及单日超出分片上限的旧分片。 */
    public static int pruneChannel(File dir, int chan, String todayCompact) {
        return pruneChannel(dir, LogPolicy.prefix(chan), todayCompact,
                LogPolicy.maxSegments(chan), LogPolicy.keepDays(chan));
    }

    private static int pruneChannel(File dir, String prefix, String todayCompact,
                                    int maxSeg, int keepDays) {
        try {
            if (dir == null) return 0;
            java.time.LocalDate today = DateUtils.parseCompact(todayCompact);
            if (today == null) today = java.time.LocalDate.now();
            File[] fs = dir.listFiles();
            if (fs == null) return 0;
            // 按日期分组
            java.util.LinkedHashMap<String, List<File>> byDay =
                    new java.util.LinkedHashMap<String, List<File>>();
            for (File f : fs) {
                if (f == null || !f.isFile()) continue;
                String n = f.getName();
                if (!n.startsWith(prefix + "-")) continue;
                String d = segmentDate(n);
                if (d.length() != 8) continue;
                List<File> l = byDay.get(d);
                if (l == null) { l = new ArrayList<File>(); byDay.put(d, l); }
                l.add(f);
            }
            int removed = 0;
            for (java.util.Map.Entry<String, List<File>> e : byDay.entrySet()) {
                java.time.LocalDate d = DateUtils.parseCompact(e.getKey());
                if (d == null) continue;
                long age = java.time.temporal.ChronoUnit.DAYS.between(d, today);
                List<File> l = e.getValue();
                Collections.sort(l, new Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return Integer.compare(segmentNo(a.getName()), segmentNo(b.getName()));
                    }
                });
                if (age >= keepDays) {
                    for (File f : l) if (f.delete()) removed++;
                    continue;
                }
                // 同一天超出分片上限：删最旧的少数
                int over = l.size() - maxSeg;
                for (int i = 0; i < over && i < l.size(); i++) {
                    if (l.get(i).delete()) removed++;
                }
            }
            return removed;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  枚举
    // ══════════════════════════════════════════════════════════════

    /** 目录内全部日志文件，按「日期升序 → 分片号升序」排列（最旧在前）。 */
    public static List<File> logFiles(File dir) {
        List<File> logs = new ArrayList<File>();
        try {
            if (dir == null) return logs;
            File[] fs = dir.listFiles();
            if (fs == null) return logs;
            for (File f : fs) {
                if (f != null && f.isFile() && isLogFileName(f.getName())) logs.add(f);
            }
            Collections.sort(logs, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    int c = segmentDate(a.getName()).compareTo(segmentDate(b.getName()));
                    if (c != 0) return c;
                    return Integer.compare(segmentNo(a.getName()), segmentNo(b.getName()));
                }
            });
        } catch (Throwable ignored) { }
        return logs;
    }

    /** 取文件名里的 8 位日期段（任意前缀；取不到返回空串，排在最前）。 */
    static String segmentDate(String name) {
        if (name == null) return "";
        int dash = name.indexOf('-');
        if (dash < 0) return "";
        int b = dash + 1;
        if (b + 8 > name.length()) return "";
        StringBuilder sb = new StringBuilder(8);
        for (int i = b; i < b + 8; i++) {
            char c = name.charAt(i);
            if (!Character.isDigit(c)) return "";
            sb.append(c);
        }
        return sb.toString();
    }

    /** 分片号：主文件=0，{@code <prefix>-YYYYMMDD-N.log}=N。分片号越大越新。 */
    static int segmentNo(String name) {
        if (name == null) return 0;
        int dash = name.indexOf('-');
        if (dash < 0) return 0;
        int b = dash + 1;
        if (b + 8 > name.length()) return 0;
        for (int i = b; i < b + 8; i++) {
            if (!Character.isDigit(name.charAt(i))) return 0;
        }
        if (b + 8 >= name.length() || name.charAt(b + 8) != '-') return 0;   // 主文件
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
