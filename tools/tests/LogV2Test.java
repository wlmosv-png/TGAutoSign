package io.github.wlmosv_png.tgautosign;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * LogV2Test —— 日志模型 v2 的行为测试（2026-12-31 运行日志整改）。
 *
 * <p>为什么要它：日志是**唯一的排障证据链**，而 v1 的四条缺陷全都「代码看起来没问题」：
 * <ol>
 *   <li>级别被当成落盘开关 → 一天 10372 条「警告」、1 条错误（实测 2026-12-31）；</li>
 *   <li>诊断流水与业务日志共用一个文件与配额 → 业务证据被挤掉；</li>
 *   <li>页面 / 导出 / 诊断包三个不同的行数上限 → 「页面有、文件里没有」；</li>
 *   <li>易懂档靠 58 条中文字符串猜语义 → 新增日志必然漏翻或误翻。</li>
 * </ol>
 *
 * <p>本测试对**生产类**直接跑（LogRec / LogPolicy / LogStore / LogRotation / LogSay），
 * 并用真机日志里的**真实行**做解析回归，不构造理想样本自证。
 */
public final class LogV2Test {

    private static int passed = 0;
    private static final List<String> failed = new ArrayList<String>();

    /** 2026-12-31 真机 run-20261231.log 里的真实行（v1 格式，原样）。 */
    private static final String[] REAL_V1 = {
        "2026-12-31 11:19:35 [警告] [账号1|#5]  [evt2] type=recv entry=B2 pid=13499 t=1798687175113 acc=0 peer=0 from=0 mid=1 round=0 prev=args=4 next=list2=1 drop=- hook=HOOK_FIRED",
        "2026-12-31 10:27:54 [警告]  [evt2] type=drop entry=A pid=4486 t=1798684074712 acc=-1 peer=0 from=0 mid=0 round=0 prev=- next=- drop=drop:not_new_message hook=HOOK_FIRED",
        "2026-12-31 11:27:34 [警告]  [命令清理] 开始 did=-1004476076932 acc=0",
        "2026-12-31 11:24:01 [警告] [账号1|#6]  [probe] ELEM hook=A1 arg=0 type=TL_updateChannelWebPage listSize=1",
        "2026-12-31 12:09:59 已启动",
    };

    public static void main(String[] args) throws Exception {
        v2RoundTrip();
        v1Parsing();
        invalidLine();
        millisecondOrder();
        persistMatrix();
        aggregatable();
        mergeKeepsOrderAndCount();
        ringAndRecent();
        channelFiles();
        loadRecentNewestFirst();
        logSayTable();
        noiseLineFilter();
        perTargetEvents();

        System.out.println();
        System.out.println("LogV2Test: 通过 " + passed + " 项，失败 " + failed.size() + " 项");
        if (!failed.isEmpty()) {
            for (String f : failed) System.out.println("  FAIL " + f);
            System.exit(1);
        }
    }

    // ── 1. v2 行往返 ──
    static void v2RoundTrip() {
        LogRec r = new LogRec(1767157376482L, LogRec.LV_WARN, LogRec.CH_BIZ,
                "acc1", "tg9912", LogSay.EV_SIGN_FAIL, "did=-100123 hit=次数已用完",
                "签到失败，详见详细日志");
        String line = r.flat();
        check("v2 行含毫秒", line.indexOf("12:09:36.482") > 0 || line.contains("."));   // 时区不同则只验证有毫秒点
        check("v2 行含通道", line.contains(" biz "));
        check("v2 行含事件码", line.contains("EV_SIGN_FAIL"));
        check("v2 行含 kv", line.contains("did=-100123 hit=次数已用完"));
        check("v2 行含正文", line.endsWith("签到失败，详见详细日志"));

        LogRec p = LogRec.parse(line);
        check("v2 可解析", p != null);
        if (p == null) return;
        eq("往返 ts", r.ts, p.ts);
        eq("往返 lv", r.lv, p.lv);
        eq("往返 chan", r.chan, p.chan);
        eq("往返 acc", "acc1", p.acc);
        eq("往返 tgt", "tg9912", p.tgt);
        eq("往返 evt", LogSay.EV_SIGN_FAIL, p.evt);
        eq("往返 kv", "did=-100123 hit=次数已用完", p.kv);
        eq("往返 msg", "签到失败，详见详细日志", p.msg);

        // 正文里含分隔符也不能被截断
        LogRec weird = new LogRec(1767157376482L, LogRec.LV_INFO, LogRec.CH_SYS,
                null, null, null, null, "a  | b  | c");
        LogRec wp = LogRec.parse(weird.flat());
        check("正文含分隔符仍可解析", wp != null && "a  | b  | c".equals(wp.msg));

        // 聚合计数随行保存
        LogRec agg = new LogRec(1767157376482L, LogRec.LV_INFO, LogRec.CH_SYS,
                "acc1", "", LogSay.EV_SKIP, "", "这次跳过").withCount(12);
        LogRec ap = LogRec.parse(agg.flat());
        eq("聚合计数往返", 12, ap.n);
    }

    // ── 2. v1 行兼容（真实样本）──
    static void v1Parsing() {
        for (String line : REAL_V1) {
            LogRec r = LogRec.parse(line);
            check("v1 真实行可解析: " + line.substring(20, Math.min(40, line.length())), r != null);
            if (r == null) continue;
            check("v1 时间戳正确", r.ts > 1767000000000L);
        }
        LogRec r0 = LogRec.parse(REAL_V1[0]);
        eq("v1 [警告] → WARN", LogRec.LV_WARN, r0.lv);
        eq("v1 ctx 保留", "账号1|#5", r0.acc);
        check("v1 正文保留", r0.msg.contains("type=recv"));

        // v1 行归「历史」通道：级别语义是坏的，不能污染今天的统计
        eq("v1 行归历史通道", LogRec.CH_LEGACY, r0.chan);
        eq("历史通道有名字", "legacy", LogRec.CH_NAME[LogRec.CH_LEGACY]);
        check("历史行永不落盘", !LogPolicy.persist(LogRec.CH_LEGACY, LogRec.LV_ERR, true, true));

        // 无级别标签的行
        LogRec r4 = LogRec.parse(REAL_V1[4]);
        eq("无标签行 → INFO", LogRec.LV_INFO, r4.lv);
        check("无标签行正文", r4.msg.contains("已启动"));

        // [调试] 前缀
        LogRec d = LogRec.parse("2026-12-31 10:00:00 [调试] [账号1]  某内部细节");
        eq("v1 [调试] → DEBUG", LogRec.LV_DEBUG, d.lv);
        eq("v1 [调试] 正文", "某内部细节", d.msg);
    }

    // ── 3. 非法行 ──
    static void invalidLine() {
        check("空行 → null", LogRec.parse("") == null);
        check("短行 → null", LogRec.parse("hello") == null);
        check("非时间戳 → null", LogRec.parse("这不是日志这不是日志这不是日志这不是日志") == null);
        check("假日期 → null", LogRec.parse("2026-13-45 99:99:99  正文") == null);
    }

    // ── 4. 毫秒保序（v1 同秒内无法排序的真实困扰）──
    static void millisecondOrder() {
        LogRec a = new LogRec(1767157376482L, LogRec.LV_INFO, LogRec.CH_SYS, null, null, null, null, "A");
        LogRec b = new LogRec(1767157376403L, LogRec.LV_INFO, LogRec.CH_SYS, null, null, null, null, "B");
        check("毫秒可区分同秒内先后", a.ts != b.ts);
        check("A 晚于 B", a.ts > b.ts);
        String la = a.flat(), lb = b.flat();
        check("排序键有效", la.compareTo(lb) != 0);
    }

    // ── 5. 落盘矩阵（核心：级别不再是落盘开关）──
    static void persistMatrix() {
        // 业务流：INFO 必落盘
        check("业务 INFO 落盘", LogPolicy.persist(LogRec.CH_BIZ, LogRec.LV_INFO, false, false));
        check("业务 WARN 落盘", LogPolicy.persist(LogRec.CH_BIZ, LogRec.LV_WARN, false, false));
        check("业务 DEBUG 默认不落盘", !LogPolicy.persist(LogRec.CH_BIZ, LogRec.LV_DEBUG, false, false));
        check("业务 DEBUG 开启调试后落盘", LogPolicy.persist(LogRec.CH_BIZ, LogRec.LV_DEBUG, false, true));

        // 诊断流：默认一律不落盘
        check("诊断默认不落盘", !LogPolicy.persist(LogRec.CH_DIAG, LogRec.LV_WARN, false, false));
        check("诊断开开关后落盘", LogPolicy.persist(LogRec.CH_DIAG, LogRec.LV_WARN, true, false));

        // 回归点：v1 的诊断流水全是 WARN —— 新策略下即使 WARN 也不落盘
        check("诊断 WARN 不受「WARN 必落盘」旧规则影响",
                !LogPolicy.persist(LogRec.CH_DIAG, LogRec.LV_WARN, false, true));

        eq("业务配额 512KB", 512L * 1024L, LogPolicy.segmentBytes(LogRec.CH_BIZ));
        eq("运维保留 3 天", 3, LogPolicy.keepDays(LogRec.CH_SYS));
        eq("业务保留 7 天", 7, LogPolicy.keepDays(LogRec.CH_BIZ));
    }

    static void aggregatable() {
        check("INFO 可聚合", LogPolicy.aggregatable(LogRec.CH_SYS, LogRec.LV_INFO));
        check("WARN 不聚合", !LogPolicy.aggregatable(LogRec.CH_SYS, LogRec.LV_WARN));
        check("ERR 不聚合", !LogPolicy.aggregatable(LogRec.CH_BIZ, LogRec.LV_ERR));
    }

    // ── 6. 聚合：保持首次位置 + 计数累加 ──
    static void mergeKeepsOrderAndCount() {
        List<LogRec> in = new ArrayList<LogRec>();
        in.add(new LogRec(1L, LogRec.LV_INFO, LogRec.CH_SYS, "acc1", "t1", LogSay.EV_SKIP, "", "跳过"));
        in.add(new LogRec(2L, LogRec.LV_ERR, LogRec.CH_BIZ, "acc1", "t1", LogSay.EV_SIGN_FAIL, "", "失败"));
        in.add(new LogRec(3L, LogRec.LV_INFO, LogRec.CH_SYS, "acc1", "t1", LogSay.EV_SKIP, "", "跳过"));
        in.add(new LogRec(4L, LogRec.LV_INFO, LogRec.CH_SYS, "acc1", "t2", LogSay.EV_SKIP, "", "跳过"));
        in.add(new LogRec(5L, LogRec.LV_ERR, LogRec.CH_BIZ, "acc1", "t1", LogSay.EV_SIGN_FAIL, "", "失败"));

        List<LogRec> out = LogStore.merge(in);
        eq("聚合后 4 条（跳过×2 合并、失败×2 不合并）", 4, out.size());
        eq("首条仍是 t1 跳过", "t1", out.get(0).tgt);
        eq("t1 跳过计数=2", 2, out.get(0).n);
        eq("第 2 条是失败（未合并）", LogRec.LV_ERR, out.get(1).lv);
        eq("第 3 条是 t2 跳过", "t2", out.get(2).tgt);
        eq("第 4 条是第二次失败", LogRec.LV_ERR, out.get(3).lv);
        check("错误不合并（两条独立记录）", out.get(1) != out.get(3));

        // 空输入
        eq("空输入返回空表", 0, LogStore.merge(new ArrayList<LogRec>()).size());
        eq("null 返回空表", 0, LogStore.merge(null).size());
    }

    // ── 7. 环形缓冲 ──
    static void ringAndRecent() {
        LogStore st = new LogStore();
        for (int i = 0; i < LogStore.RING_MAX + 50; i++) {
            st.append(new LogRec(i, LogRec.LV_INFO, LogRec.CH_SYS, null, null, null, null, "m" + i), false);
        }
        List<LogRec> all = st.recent(0);
        eq("环形缓冲封顶", LogStore.RING_MAX, all.size());
        eq("保留的是最新的", "m" + (LogStore.RING_MAX + 49), all.get(all.size() - 1).msg);
        check("最旧的已被淘汰", !all.get(0).msg.equals("m0"));

        List<LogRec> last3 = st.recent(3);
        eq("recent(3) 条数", 3, last3.size());
        eq("recent 时间正序", "m" + (LogStore.RING_MAX + 47), last3.get(0).msg);

        st.clear();
        eq("clear 生效", 0, st.recent(0).size());
    }

    // ── 8. 分通道文件与保留 ──
    static void channelFiles() throws Exception {
        File dir = mkDir("chan");
        LogRotation.appendDisk(dir, LogRec.CH_BIZ, "20261231", Arrays.asList("b1", "b2"));
        LogRotation.appendDisk(dir, LogRec.CH_SYS, "20261231", Arrays.asList("s1"));
        LogRotation.appendDisk(dir, LogRec.CH_DIAG, "20261231", Arrays.asList("d1"));

        check("业务文件按通道命名", new File(dir, "biz-20261231.log").exists());
        check("运维文件按通道命名", new File(dir, "sys-20261231.log").exists());
        check("诊断文件按通道命名", new File(dir, "diag-20261231.log").exists());
        check("业务内容", read(new File(dir, "biz-20261231.log")).contains("b2"));
        check("诊断内容", read(new File(dir, "diag-20261231.log")).contains("d1"));

        // 轮转：把业务主文件撑过配额，再写一条 → 产生 -1
        File biz = new File(dir, "biz-20261231.log");
        pad(biz, LogPolicy.segmentBytes(LogRec.CH_BIZ) + 10);
        LogRotation.appendDisk(dir, LogRec.CH_BIZ, "20261231", Arrays.asList("after-rotate"));
        check("业务轮转产生 -1", new File(dir, "biz-20261231-1.log").exists());
        check("轮转后主文件重新开写", read(biz).contains("after-rotate"));

        // logFiles 排序：旧的在前
        List<File> sorted = LogRotation.logFiles(dir);
        check("logFiles 至少 4 个", sorted.size() >= 4);
        String first = sorted.get(0).getName();
        String last = sorted.get(sorted.size() - 1).getName();
        check("排序按日期升序", LogRotation.segmentDate(first).compareTo(LogRotation.segmentDate(last)) <= 0);

        // 过期清理：写一个 10 天前的业务文件，prune 后应被删
        File old = new File(dir, "biz-20261220.log");
        write(old, "old");
        LogRotation.pruneChannel(dir, LogRec.CH_BIZ, "20261231");
        check("超过 7 天的业务日志被清理", !old.exists());
        check("当天的业务日志保留", biz.exists());

        // 诊断保留 2 天：3 天前的应被删
        File oldDiag = new File(dir, "diag-20261228.log");
        write(oldDiag, "x");
        LogRotation.pruneChannel(dir, LogRec.CH_DIAG, "20261231");
        check("超过 2 天的诊断日志被清理", !oldDiag.exists());

        rm(dir);
    }

    // ── 9. 磁盘读取：最近 N 行、since 过滤 ──
    static void loadRecentNewestFirst() throws Exception {
        File dir = mkDir("read");
        write(new File(dir, "biz-20261229.log"),
                line(1767000000000L, "old-1") + "\n" + line(1767000001000L, "old-2") + "\n");
        write(new File(dir, "biz-20261230.log"),
                line(1767100000000L, "mid-1") + "\n" + line(1767100001000L, "mid-2") + "\n");
        write(new File(dir, "biz-20261231.log"),
                line(1767200000000L, "new-1") + "\n" + line(1767200001000L, "new-2") + "\n");

        List<LogRec> last2 = LogStore.loadRecent(dir, 0L, 2);
        eq("读最近 2 行", 2, last2.size());
        eq("第 1 条是新的", "new-1", last2.get(0).msg);
        eq("第 2 条更新", "new-2", last2.get(1).msg);

        List<LogRec> since = LogStore.loadRecent(dir, 1767150000000L, 100);
        eq("since 过滤只剩当天 2 行", 2, since.size());

        List<LogRec> none = LogStore.loadRecent(null, 0L, 10);
        eq("null 目录安全", 0, none.size());

        rm(dir);
    }

    // ── 10. 事件码话术表 ──
    static void logSayTable() {
        check("EV_SIGN_OK 有中文话术", LogSay.human(LogSay.EV_SIGN_OK) != null);
        eq("EV_SIGN_OK 语义 ok", "ok", LogSay.sem(LogSay.EV_SIGN_OK));
        eq("EV_SIGN_FAIL 语义 err", "err", LogSay.sem(LogSay.EV_SIGN_FAIL));
        eq("EV_SKIP 语义 warn", "warn", LogSay.sem(LogSay.EV_SKIP));
        check("EV_SIGN_OK 有图标", LogSay.icon(LogSay.EV_SIGN_OK) != null);
        check("EV_UI 不上易懂档", LogSay.human(LogSay.EV_UI) == null);
        check("未知码不上易懂档", LogSay.human("EV_NOT_EXIST") == null);
        check("null 安全", LogSay.human(null) == null && LogSay.sem(null) != null);
        // 所有登记的事件码都必须有话术或明确为 null（UI 类），不能漏配
        String[] all = {LogSay.EV_BOOT, LogSay.EV_SIGN_SEND, LogSay.EV_SIGN_OK, LogSay.EV_SIGN_FAIL,
                LogSay.EV_SKIP, LogSay.EV_JUDGE_UNKNOWN, LogSay.EV_JUDGE_OFF, LogSay.EV_RETRY,
                LogSay.EV_GIVEUP, LogSay.EV_LEARN_BTN, LogSay.EV_LEARN_NET, LogSay.EV_LEARN_PENDING,
                LogSay.EV_CFG_SAVE, LogSay.EV_DIGEST, LogSay.EV_FAIL_ALERT, LogSay.EV_SOUND,
                LogSay.EV_BACKUP, LogSay.EV_SCHED, LogSay.EV_MISS_BACK, LogSay.EV_TARGET_ADD,
                LogSay.EV_TARGET_DEL, LogSay.EV_FREEZE, LogSay.EV_IMPORT, LogSay.EV_EXPORT,
                LogSay.EV_UPDATE};
        int missing = 0;
        for (String e : all) if (LogSay.human(e) == null) missing++;
        eq("除 EV_UI 外全部有中文话术", 0, missing);
    }

    // ── 11. 内部机制行不进易懂档（用户截图反馈：启动日志刷屏）──
    static void noiseLineFilter() {
        // 用户截图里那三条 + 启动横幅其他行
        String[] noise = {
            "宿主符号：映射表无 versionCode=74211 档 → 交给运行时结构自愈",
            "宿主符号：已从磁盘恢复 9 个符号（免扫描）",
            "宿主适配: 已适配（运行时自愈（映射表无 versionCode=74211 档）） · MC=✓",
            "注入: 已知客户端 · 模块 io.github.wlmosv_png.tgautosign",
            "=== TGAutoSign v1.7.7 (177) 已加载 ===",
            "账号: 账号1(acc0_) 目标: 37 · 槽位:[0, 3]",
            "使用: 在任意聊天输入 /jmb 打开管理界面",
            "[槽位] 真实槽位（getCurrentUser 判定）=[0, 3]",
            "[面板] 更新 uid=-1003715730485 msg=850199 回调按钮=3",
            "[命令清理] 开始 did=-1004476076932 acc=0",
            "  [probe] ELEM hook=A1 arg=0 type=TL_updateChannelWebPage listSize=1",
            "hook表: id | target | class | method | overloads",
            "=== 启动补签 ===",
        };
        for (String t : noise) {
            check("内部机制不上易懂档: " + t.substring(0, Math.min(22, t.length())),
                    LogSay.isNoiseLine(t));
        }
        // 用户真正要看的行**不能**被误判
        String[] keep = {
            "签到成功",
            "【回复判定】-100123 命中「签到成功」→ 计入已签（锚点B）",
            "签到失败，详见详细日志",
            "[定时] 错过补签 X（原计划 07:19）约 4 分钟后触发",
            "[收藏夹] 账号账号1 摘要不发送（收藏夹开关=false 通知总开关=true）",
            "[音效] 不响：静音/勿打扰；且通知音量为 0",
            "设置更新: 关键词=签到",
        };
        for (String t : keep) {
            check("用户可见行不被误判: " + t.substring(0, Math.min(22, t.length())),
                    !LogSay.isNoiseLine(t));
        }
        check("null 安全", !LogSay.isNoiseLine(null));
        check("空串安全", !LogSay.isNoiseLine("   "));
    }

    // ── 12. 按目标的事件必须带目标名（用户：「起码得知道今天签到过的目标」）──
    static void perTargetEvents() {
        String[] per = {LogSay.EV_SIGN_OK, LogSay.EV_SIGN_FAIL, LogSay.EV_SKIP,
                LogSay.EV_JUDGE_UNKNOWN, LogSay.EV_RETRY, LogSay.EV_GIVEUP,
                LogSay.EV_LEARN_BTN, LogSay.EV_LEARN_PENDING, LogSay.EV_MISS_BACK,
                LogSay.EV_TARGET_ADD, LogSay.EV_FREEZE};
        for (String e : per) {
            check("按目标事件: " + e, LogSay.isPerTarget(e));
        }
        String[] global = {LogSay.EV_BOOT, LogSay.EV_CFG_SAVE, LogSay.EV_DIGEST,
                LogSay.EV_BACKUP, LogSay.EV_UI, null};
        for (String e : global) {
            check("全局事件不要求目标名: " + e, !LogSay.isPerTarget(e));
        }
        // 启动横幅必须有话术，否则易懂档整条消失（用户就看不到版本适配了）
        check("EV_BOOT 有中文话术", LogSay.human(LogSay.EV_BOOT) != null);
        check("EV_BOOT 有图标", LogSay.icon(LogSay.EV_BOOT) != null);

        // v2 行里 tgt 字段要能往返 —— 签到成功带目标名靠它
        LogRec r = new LogRec(1767157376482L, LogRec.LV_OK, LogRec.CH_BIZ,
                "acc1", "某签到群", LogSay.EV_SIGN_OK, "id=abc", "签到成功 · 某签到群");
        LogRec p = LogRec.parse(r.flat());
        eq("tgt 往返（目标名）", "某签到群", p.tgt);
        eq("ctx 含目标名", "acc1/某签到群", p.ctx());
    }

    // ════════════════ 工具 ════════════════

    static String line(long ts, String msg) {
        return new LogRec(ts, LogRec.LV_INFO, LogRec.CH_BIZ, "acc1", "", null, "", msg).flat();
    }

    static File mkDir(String tag) throws Exception {
        File dir = File.createTempFile("tgas-logv2-" + tag, "");
        dir.delete();
        dir.mkdirs();
        return dir;
    }

    static void write(File f, String s) throws Exception {
        FileOutputStream os = new FileOutputStream(f);
        os.write(s.getBytes("UTF-8"));
        os.close();
    }

    static void pad(File f, long size) throws Exception {
        FileOutputStream os = new FileOutputStream(f, true);
        byte[] b = new byte[(int) size];
        Arrays.fill(b, (byte) '.');
        os.write(b);
        os.close();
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
