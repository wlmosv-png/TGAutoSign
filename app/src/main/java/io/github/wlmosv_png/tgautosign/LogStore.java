package io.github.wlmosv_png.tgautosign;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 运行日志的**单一存储层**（日志模型 v2，2026-12-31）。
 *
 * <p>v1 的口径问题（实测）：内存 1200 行、日志页读 8000 行、导出读 4000 行、
 * 诊断包读 4000 行 —— 四个数字互不相同，导致「日志页看得到、导出的文件里没有」。
 * 现在凡是「取日志」都走 {@link #loadRecent} + {@link #recent}，只有条数与时间范围不同。
 *
 * <p>职责边界：
 * <ul>
 *   <li>进程内环形缓冲（界面/首页终端卡用）；</li>
 *   <li>待落盘队列 + 聚合（错误/警告不聚合，其余同事件同目标合并成 xN）；</li>
 *   <li>磁盘尾部读取（按时间窗口，从新到旧，读满即停）；</li>
 *   <li>清空。</li>
 * </ul>
 * 真正写文件仍交给 {@link LogRotation}（按通道配额轮转与保留）。
 *
 * <p>纯 JVM，无 Android 依赖 —— 聚合与读取策略由单测直接覆盖。
 */
public final class LogStore {

    /** 环形缓冲上限（界面渲染与首页终端卡都够用）。 */
    public static final int RING_MAX = 4000;

    private final ArrayDeque<LogRec> ring = new ArrayDeque<LogRec>(RING_MAX);
    private final ArrayList<LogRec> pending = new ArrayList<LogRec>();
    private long lastFlushAt = 0L;
    private long droppedDebug = 0L;

    /** 追加一条；toDisk=true 时进入待落盘队列。 */
    public synchronized void append(LogRec r, boolean toDisk) {
        if (r == null) return;
        ring.addLast(r);
        while (ring.size() > RING_MAX) ring.removeFirst();
        if (toDisk) {
            pending.add(r);
        } else if (r.lv == LogRec.LV_DEBUG) {
            droppedDebug++;
        }
    }

    /** 是否需要立刻刷盘：队列 ≥ 20 条，或距上次超过 5 秒但有内容。 */
    public synchronized boolean shouldFlush(long now) {
        if (pending.isEmpty()) return false;
        return pending.size() >= 20 || now - lastFlushAt > 5000L;
    }

    /** 取走待落盘队列（已聚合）。返回空列表表示没有内容。 */
    public synchronized List<LogRec> drain() {
        if (pending.isEmpty()) return new ArrayList<LogRec>();
        List<LogRec> out = merge(pending);
        pending.clear();
        lastFlushAt = System.currentTimeMillis();
        return out;
    }

    /** 环形缓冲快照（时间正序）。 */
    public synchronized List<LogRec> recent(int max) {
        int n = Math.min(max <= 0 ? RING_MAX : max, ring.size());
        ArrayList<LogRec> out = new ArrayList<LogRec>(n);
        int skip = ring.size() - n;
        int i = 0;
        for (LogRec r : ring) {
            if (i++ < skip) continue;
            out.add(r);
        }
        return out;
    }

    /** 清空内存（磁盘文件由调用方删除）。 */
    public synchronized void clear() {
        ring.clear();
        pending.clear();
        droppedDebug = 0L;
    }

    /**
     * 聚合：同通道 + 同级别 + 同事件 + 同目标 + 同正文 → 一行 {@code xN}。
     *
     * <p>只对 {@link LogPolicy#aggregatable} 为真的条目生效；它们保持**首次出现的位置**，
     * 这样时间顺序不会因为合并而乱掉。
     */
    public static List<LogRec> merge(List<LogRec> in) {
        if (in == null || in.isEmpty()) return new ArrayList<LogRec>();
        ArrayList<LogRec> out = new ArrayList<LogRec>(in.size());
        LinkedHashMap<String, Integer> pos = new LinkedHashMap<String, Integer>();
        for (LogRec r : in) {
            if (r == null) continue;
            if (!LogPolicy.aggregatable(r.chan, r.lv)) {
                out.add(r);
                continue;
            }
            String k = r.mergeKey();
            Integer p = pos.get(k);
            if (p == null) {
                pos.put(k, Integer.valueOf(out.size()));
                out.add(r);
            } else {
                LogRec old = out.get(p.intValue());
                out.set(p.intValue(), old.withCount(old.n + r.n));
            }
        }
        return out;
    }

    /**
     * 从磁盘读取「最近 maxLines 行、且不早于 sinceMs」的记录。
     *
     * <p>读法与 v1 的修法一致：**从最新文件开始、文件内从后往前**，
     * 读满即停 —— 保证拿到的是真正的「最近 N 行」，不会把预算全花在最旧的文件上。
     *
     * @param sinceMs 时间下界（含）；≤0 表示不限
     */
    public static List<LogRec> loadRecent(File dir, long sinceMs, int maxLines) {
        ArrayList<LogRec> out = new ArrayList<LogRec>();
        try {
            if (dir == null || maxLines <= 0) return out;
            List<File> files = LogRotation.logFiles(dir);
            ArrayDeque<LogRec> newestFirst = new ArrayDeque<LogRec>();
            for (int fi = files.size() - 1; fi >= 0 && newestFirst.size() < maxLines; fi--) {
                File f = files.get(fi);
                if (f == null || !f.isFile() || f.length() <= 0L) continue;
                if (f.length() > 8L * 1024L * 1024L) continue;
                ArrayList<String> lines = new ArrayList<String>();
                BufferedReader br = null;
                try {
                    br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                    String ln;
                    while ((ln = br.readLine()) != null) lines.add(ln);
                } finally {
                    if (br != null) { try { br.close(); } catch (Throwable ignored) { } }
                }
                for (int i = lines.size() - 1; i >= 0 && newestFirst.size() < maxLines; i--) {
                    String t = lines.get(i);
                    if (t == null || t.trim().length() == 0) continue;
                    LogRec r = LogRec.parse(t);
                    if (r == null) continue;
                    if (sinceMs > 0L && r.ts < sinceMs) {
                        // 文件内是倒序：一旦早于下界，本文件剩下的更早，直接跳到上一个文件
                        break;
                    }
                    newestFirst.addFirst(r);
                }
            }
            out.addAll(newestFirst);
        } catch (Throwable ignored) { }
        return out;
    }
}
