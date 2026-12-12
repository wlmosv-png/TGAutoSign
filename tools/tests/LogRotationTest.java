package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * LogRotationTest —— 运行日志落盘 / 轮转 / 保留的行为测试（2026-12-12 运行日志审计修复）。
 *
 * 背景（docs/AUDIT-174-RUNTIME-STABILITY.md P02 / P03）：
 *   真机 2026-12-12 当天日志被切成 4 个分片（run-20261212-3/-2/-1/.log），
 *   而 00:00–01:30 这一段**整段消失** —— 恰好是「跨日之后」最需要审计的窗口。
 *   根因有两条，都在 TGAutoSignCore 内部的私有落盘逻辑里：
 *     ① 每日只保留 3 个分片，第 4 次轮转把当日最早的分片直接删掉；
 *     ② pruneLogs 按文件名排序，而 '-'(45) < '.'(46)，
 *        「run-20261212-1.log」排在「run-20261212.log」**之前**，
 *        文件超量时删的是最**新**分片，更老的日期反而被留下。
 *
 * 本测试对**生产代码 LogRotation** 直接跑（纯 JVM，无 Android 依赖），
 * 同时把修复前的算法复刻为 {@link #rotateOld} / {@link #pruneOld} 做对照，
 * 用「修复前失败、修复后通过」证明缺陷与修复都成立。
 */
public final class LogRotationTest {

    private static int passed = 0;
    private static final List<String> failed = new ArrayList<String>();

    private static final long SEG = LogRotation.SEGMENT_BYTES;
    private static final int MAX_SEG = LogRotation.MAX_SEGMENTS_PER_DAY;

    public static void main(String[] args) throws Exception {
        segmentNoParsing();
        isLogFileNameCheck();
        pruneOldDeletesNewestSegment();
        pruneNewKeepsNewestSegments();
        rotationOldDropsDayStart();
        rotationNewKeepsDayStart();
        appendDiskWritesAndRotates();
        appendDiskNullSafe();

        System.out.println();
        System.out.println("LogRotationTest: 通过 " + passed + " 项，失败 " + failed.size() + " 项");
        if (!failed.isEmpty()) {
            for (String f : failed) System.out.println("  FAIL " + f);
            System.exit(1);
        }
    }

    // ════════════════════════════════════════════════════════════
    // 分片号 / 日期解析
    // ════════════════════════════════════════════════════════════

    static void segmentNoParsing() {
        eq("主文件分片号=0", 0, LogRotation.segmentNo("run-20261212.log"));
        eq("-1 分片号=1", 1, LogRotation.segmentNo("run-20261212-1.log"));
        eq("-10 分片号=10", 10, LogRotation.segmentNo("run-20261212-10.log"));
        eq("旧命名 run.log 分片号=0", 0, LogRotation.segmentNo("run.log"));
        eq("日期段", "20261212", LogRotation.segmentDate("run-20261212-3.log"));
        eq("日期段（主文件）", "20261212", LogRotation.segmentDate("run-20261212.log"));
        // 关键回归点：主文件不能被误当成分片号 20261212
        boolean ok = LogRotation.segmentNo("run-20261212.log") == 0
                && LogRotation.segmentNo("run-20261212.log") < LogRotation.segmentNo("run-20261212-1.log");
        check("主文件排在 -1 之前（排序正确）", ok);
    }

    static void isLogFileNameCheck() {
        check("isLogFileName 认 run-", LogRotation.isLogFileName("run-20261212.log"));
        check("isLogFileName 认 -N", LogRotation.isLogFileName("run-20261212-1.log"));
        check("isLogFileName 认旧命名", LogRotation.isLogFileName("run.log"));
        check("isLogFileName 拒非日志", !LogRotation.isLogFileName("TGAutoSign-log-20261212.txt"));
        check("isLogFileName 拒空", !LogRotation.isLogFileName(null));
    }

    // ════════════════════════════════════════════════════════════
    // P03：清理排序 —— 修复前删最新分片，修复后删最旧日期
    // ════════════════════════════════════════════════════════════

    /** 修复前复刻：按文件名升序排序后删最前面的（logs.size() - 7）个。 */
    static int pruneOld(File dir) {
        try {
            File[] fs = dir.listFiles();
            if (fs == null) return 0;
            List<File> logs = new ArrayList<File>();
            for (File f : fs) {
                if (f != null && f.isFile() && LogRotation.isLogFileName(f.getName())) logs.add(f);
            }
            if (logs.size() <= 7) return 0;
            Collections.sort(logs, new Comparator<File>() {
                @Override public int compare(File a, File b) { return a.getName().compareTo(b.getName()); }
            });
            int removed = 0;
            for (int i = 0; i + 7 < logs.size(); i++) {
                if (logs.get(i).delete()) removed++;
            }
            return removed;
        } catch (Throwable t) { return 0; }
    }

    static File dirWithEightLogs(String tag) throws Exception {
        File dir = File.createTempFile("tgas-log-" + tag, "");
        dir.delete();
        dir.mkdirs();
        // 两天各 4 个分片（主文件 + -1/-2/-3）= 8 个，超过保留数 7。
        // 排序缺陷只在**同一天内部**暴露：名字升序时 -1 排在主文件**之前**，
        // 而 -1 是当天**最新**的一段。于是「删最旧」实际删的是旧日子里最新那段。
        String[] names = {"run-20261211.log", "run-20261211-1.log", "run-20261211-2.log", "run-20261211-3.log",
                "run-20261212.log", "run-20261212-1.log", "run-20261212-2.log", "run-20261212-3.log"};
        for (String n : names) writeSmall(new File(dir, n), "x");
        return dir;
    }

    static void pruneOldDeletesNewestSegment() throws Exception {
        File dir = dirWithEightLogs("old");
        int removed = pruneOld(dir);
        eq("旧算法删掉 1 个", 1, removed);
        // 名字升序：1211-1 < 1211-2 < 1211-3 < 1211.log < 1212-1 < …
        // 旧算法删最前面那个 → 删的是 1211-1（旧日子里**最新**的一段），1211.log 反而留下
        check("旧算法误删旧日子最新分片 -1", !new File(dir, "run-20261211-1.log").exists());
        check("旧算法误留旧日子最早分片（主文件）", new File(dir, "run-20261211.log").exists());
        rm(dir);
    }

    static void pruneNewKeepsNewestSegments() throws Exception {
        File dir = dirWithEightLogs("new");
        int removed = LogRotation.pruneLogs(dir);
        eq("新算法删掉 1 个", 1, removed);
        // 按「日期升序 + 分片号升序」：1211.log(0) < 1211-1(1) < 1211-2(2) < 1211-3(3)
        // 删最前面那个 → 删的是 1211.log（旧日子里**最早**的一段）
        check("新算法删掉旧日子最早分片（主文件）", !new File(dir, "run-20261211.log").exists());
        check("新算法保留旧日子最新分片 -1", new File(dir, "run-20261211-1.log").exists());
        check("新算法保留当天所有分片", new File(dir, "run-20261212.log").exists()
                && new File(dir, "run-20261212-1.log").exists()
                && new File(dir, "run-20261212-2.log").exists()
                && new File(dir, "run-20261212-3.log").exists());
        eq("新算法保留 7 个文件", 7, logFiles(dir).size());
        rm(dir);
    }

    // ════════════════════════════════════════════════════════════
    // P02：每日分片上限 —— 修复前 4 次轮转丢当日最早记录
    // ════════════════════════════════════════════════════════════

    /** 修复前复刻：只保留 3 个分片（-1/-2/-3），第 4 次轮转删除 -3。 */
    static void rotateOld(File dir, String day) {
        File cur = new File(dir, "run-" + day + ".log");
        for (int i = 3; i >= 1; i--) {
            File old = new File(dir, "run-" + day + "-" + i + ".log");
            if (!old.exists()) continue;
            if (i == 3) old.delete();
            else old.renameTo(new File(dir, "run-" + day + "-" + (i + 1) + ".log"));
        }
        cur.renameTo(new File(dir, "run-" + day + "-1.log"));
    }

    static void writeBig(File f, String marker) throws Exception {
        FileOutputStream os = new FileOutputStream(f, true);
        byte[] head = ("##" + marker + "\n").getBytes("UTF-8");
        os.write(head);
        byte[] pad = new byte[(int) (SEG + 1 - head.length)];
        Arrays.fill(pad, (byte) '.');
        os.write(pad);
        os.close();
    }

    static void rotationOldDropsDayStart() throws Exception {
        File dir = mkDir("oldrot");
        String day = "20261212";
        writeBig(new File(dir, "run-" + day + ".log"), "S0");      // 当日最早一段（跨日窗口）
        for (int r = 1; r <= 4; r++) {
            rotateOld(dir, day);
            writeBig(new File(dir, "run-" + day + ".log"), "S" + r);
        }
        List<File> files = logFiles(dir);
        eq("旧算法只剩 4 个分片", 4, files.size());
        // 第 4 次轮转把 -3（即 S0）删掉 → 当日 00:00 起的记录永久丢失
        check("旧算法丢失当日最早分片 S0", !containsMarker(files, "S0"));
        rm(dir);
    }

    static void rotationNewKeepsDayStart() throws Exception {
        File dir = mkDir("newrot");
        String day = "20261212";
        writeBig(new File(dir, "run-" + day + ".log"), "S0");
        for (int r = 1; r <= MAX_SEG - 1; r++) {
            LogRotation.rotate(dir, day);
            writeBig(new File(dir, "run-" + day + ".log"), "S" + r);
        }
        List<File> files = logFiles(dir);
        eq("新算法保留 " + MAX_SEG + " 个分片", MAX_SEG, files.size());
        check("新算法保留当日最早分片 S0", containsMarker(files, "S0"));
        check("新算法保留最新一段", containsMarker(files, "S" + (MAX_SEG - 1)));
        // 再轮转一次：超出上限的**最旧**分片被丢，其余下推
        LogRotation.rotate(dir, day);
        writeBig(new File(dir, "run-" + day + ".log"), "S" + MAX_SEG);
        files = logFiles(dir);
        eq("超限后仍保持 " + MAX_SEG + " 个分片", MAX_SEG, files.size());
        check("超限后丢的是最旧 S0", !containsMarker(files, "S0"));
        check("超限后 S1 仍在", containsMarker(files, "S1"));
        rm(dir);
    }

    // ════════════════════════════════════════════════════════════
    // appendDisk 端到端
    // ════════════════════════════════════════════════════════════

    static void appendDiskWritesAndRotates() throws Exception {
        File dir = mkDir("append");
        String day = "20261212";
        LogRotation.appendDisk(dir, day, Arrays.asList("line-1", "line-2"));
        File base = new File(dir, "run-" + day + ".log");
        check("appendDisk 写出主文件", base.exists());
        check("appendDisk 内容正确", read(base).contains("line-1") && read(base).contains("line-2"));

        // 主文件写满 → 再追加应触发轮转，内容落到 -1
        writeBig(base, "FULL");
        LogRotation.appendDisk(dir, day, Arrays.asList("after-rotate"));
        check("轮转后产生 -1 分片", new File(dir, "run-" + day + "-1.log").exists());
        check("轮转后主文件重新开写", read(base).contains("after-rotate"));
        check("轮转未丢 -1 里的内容", read(new File(dir, "run-" + day + "-1.log")).contains("FULL"));
        rm(dir);
    }

    static void appendDiskNullSafe() throws Exception {
        LogRotation.appendDisk(null, "20261212", Arrays.asList("x"));          // 不抛
        File d1 = mkDir("nullsafe");
        LogRotation.appendDisk(d1, "20261212", new ArrayList<String>());
        File d2 = mkDir("nullsafe2");
        LogRotation.appendDisk(d2, "20261212", null);                          // 不抛
        check("空批次不产生文件", !new File(d1, "run-20261212.log").exists());
        check("null 批次不产生文件", !new File(d2, "run-20261212.log").exists());
        rm(d1);
        rm(d2);
    }

    // ════════════════════════════════════════════════════════════
    // 工具
    // ════════════════════════════════════════════════════════════

    static File mkDir(String tag) throws Exception {
        File dir = File.createTempFile("tgas-log-" + tag, "");
        dir.delete();
        dir.mkdirs();
        return dir;
    }

    static void writeSmall(File f, String s) throws Exception {
        FileOutputStream os = new FileOutputStream(f);
        os.write(s.getBytes("UTF-8"));
        os.close();
    }

    static List<File> logFiles(File dir) {
        List<File> out = new ArrayList<File>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (f != null && f.isFile() && LogRotation.isLogFileName(f.getName())) out.add(f);
        }
        return out;
    }

    static String read(File f) throws Exception {
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = br.readLine()) != null) sb.append(l).append('\n');
        br.close();
        return sb.toString();
    }

    static boolean containsMarker(List<File> files, String marker) {
        for (File f : files) {
            try {
                if (read(f).contains("##" + marker + "\n")) return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    static void rm(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
    }

    static void check(String name, boolean ok) {
        if (ok) passed++;
        else failed.add(name);
    }

    static void eq(String name, Object expect, Object actual) {
        check(name + "（期望 " + expect + "，实际 " + actual + "）",
              expect == null ? actual == null : expect.equals(actual));
    }
}
