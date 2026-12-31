package io.github.wlmosv_png.tgautosign;

/**
 * 日志通道策略（日志模型 v2，2026-12-31）。
 *
 * <p>v1 的问题：级别被当成「是否落盘」的开关（`lv >= WARN` 必落盘），于是诊断流水
 * 全部写成 WARN —— 实测 2026-12-31 一天 12586 行里 10372 行「警告」、错误 1 行。
 * 本类把「去哪里 / 留多久 / 该不该落」从级别里剥离出来：
 * <ul>
 *   <li>{@link LogRec#CH_BIZ}：业务流，7 天，单片 512 KB、每天 6 片；</li>
 *   <li>{@link LogRec#CH_SYS}：运维流，3 天，单片 256 KB、每天 4 片；</li>
 *   <li>{@link LogRec#CH_DIAG}：诊断流，默认**不落盘**，开关打开时 2 MB 环形、2 天。</li>
 * </ul>
 *
 * <p>纯逻辑、不依赖 Android，可被 JVM 单测直接覆盖。
 */
public final class LogPolicy {

    private LogPolicy() { }

    // ── 配额（按通道）──
    public static final long SEG_BIZ = 512L * 1024L;
    public static final long SEG_SYS = 256L * 1024L;
    public static final long SEG_DIAG = 1024L * 1024L;

    public static final int MAXSEG_BIZ = 6;
    public static final int MAXSEG_SYS = 4;
    public static final int MAXSEG_DIAG = 2;

    public static final int KEEPDAYS_BIZ = 7;
    public static final int KEEPDAYS_SYS = 3;
    public static final int KEEPDAYS_DIAG = 2;

    /** 通道 → 文件名前缀（legacy 不写盘，仅用于枚举兜底）。 */
    public static String prefix(int chan) {
        if (chan < 0 || chan >= LogRec.CH_COUNT) return LogRec.CH_NAME[LogRec.CH_SYS];
        return LogRec.CH_NAME[chan];
    }

    /** 通道 → 单分片字节上限。 */
    public static long segmentBytes(int chan) {
        switch (chan) {
            case LogRec.CH_BIZ:  return SEG_BIZ;
            case LogRec.CH_DIAG: return SEG_DIAG;
            default:             return SEG_SYS;
        }
    }

    /** 通道 → 单日最多分片数。 */
    public static int maxSegments(int chan) {
        switch (chan) {
            case LogRec.CH_BIZ:  return MAXSEG_BIZ;
            case LogRec.CH_DIAG: return MAXSEG_DIAG;
            default:             return MAXSEG_SYS;
        }
    }

    /** 通道 → 保留天数。 */
    public static int keepDays(int chan) {
        switch (chan) {
            case LogRec.CH_BIZ:  return KEEPDAYS_BIZ;
            case LogRec.CH_DIAG: return KEEPDAYS_DIAG;
            default:             return KEEPDAYS_SYS;
        }
    }

    /**
     * 该条是否写盘。
     *
     * @param diagOn  诊断日志开关（设置里手动打开，用于排样式 / 抓宿主字段）
     * @param debugOn 调试日志开关（v1 的 jmb_log_debug_disk，保留）
     */
    public static boolean persist(int chan, int lv, boolean diagOn, boolean debugOn) {
        if (chan == LogRec.CH_LEGACY) return false;      // 历史行只读
        if (chan == LogRec.CH_DIAG) return diagOn;
        if (lv == LogRec.LV_DEBUG) return debugOn;
        return true;
    }

    /**
     * 该条是否可被聚合。
     *
     * <p>聚合规则：同批（一次 flush 内）同通道 + 同事件 + 同目标 + 同正文的重复条目
     * 合并成一行并带 {@code xN}。错误与警告**不聚合** —— 它们是独立事件，
     * 次数本身就是证据（例如「连续失败 3 次」）。
     */
    public static boolean aggregatable(int chan, int lv) {
        return lv != LogRec.LV_ERR && lv != LogRec.LV_WARN;
    }
}
