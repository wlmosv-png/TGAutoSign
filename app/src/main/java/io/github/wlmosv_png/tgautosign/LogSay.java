package io.github.wlmosv_png.tgautosign;

/**
 * 日志**事件码**与「一句人话」话术表（日志模型 v2，2026-12-31）。
 *
 * <p>v1 的易懂档靠 58 条 {@code contains("中文片段")} 猜语义，新增一条日志就漏一次、
 * 误判一次（「补签」二字曾把内部标记翻成绿色成功）。v2 改成：写日志时**显式给出事件码**，
 * 界面按事件码查表出话术，不再猜字符串。
 *
 * <p>三条约定：
 * <ol>
 *   <li>事件码是**有限集合**，新事件先在这里登记（含中文话术 + 英文映射）；</li>
 *   <li>话术说「发生了什么 + 下一步」，不写模块内部术语；</li>
 *   <li>{@link #human} 返回 null 表示「这条不进易懂档」（纯内部细节）。</li>
 * </ol>
 *
 * <p>纯 JVM 类，可单测。
 */
public final class LogSay {

    // ── 事件码 ──
    public static final String EV_BOOT = "EV_BOOT";
    public static final String EV_SIGN_SEND = "EV_SIGN_SEND";
    public static final String EV_SIGN_OK = "EV_SIGN_OK";
    public static final String EV_SIGN_FAIL = "EV_SIGN_FAIL";
    public static final String EV_SKIP = "EV_SKIP";
    public static final String EV_JUDGE_UNKNOWN = "EV_JUDGE_UNKNOWN";
    public static final String EV_JUDGE_OFF = "EV_JUDGE_OFF";
    public static final String EV_RETRY = "EV_RETRY";
    public static final String EV_GIVEUP = "EV_GIVEUP";
    public static final String EV_LEARN_BTN = "EV_LEARN_BTN";
    public static final String EV_LEARN_NET = "EV_LEARN_NET";
    public static final String EV_LEARN_PENDING = "EV_LEARN_PENDING";
    public static final String EV_CFG_SAVE = "EV_CFG_SAVE";
    public static final String EV_DIGEST = "EV_DIGEST";
    public static final String EV_FAIL_ALERT = "EV_FAIL_ALERT";
    public static final String EV_SOUND = "EV_SOUND";
    public static final String EV_BACKUP = "EV_BACKUP";
    public static final String EV_SCHED = "EV_SCHED";
    public static final String EV_MISS_BACK = "EV_MISS_BACK";
    public static final String EV_TARGET_ADD = "EV_TARGET_ADD";
    public static final String EV_TARGET_DEL = "EV_TARGET_DEL";
    public static final String EV_FREEZE = "EV_FREEZE";
    public static final String EV_IMPORT = "EV_IMPORT";
    public static final String EV_EXPORT = "EV_EXPORT";
    public static final String EV_UPDATE = "EV_UPDATE";
    public static final String EV_UI = "EV_UI";

    private LogSay() { }

    /**
     * 事件码 → 一句人话。
     *
     * @return null 表示这条属于内部细节，易懂档不显示
     */
    public static String human(String evt) {
        if (evt == null) return null;
        switch (evt) {
            case EV_BOOT:           return Lang.tr("模块已加载");
            case EV_SIGN_SEND:      return Lang.tr("指令已发出，等机器人回复");
            case EV_SIGN_OK:        return Lang.tr("签到成功");
            case EV_SIGN_FAIL:      return Lang.tr("签到失败，详见详细日志");
            case EV_SKIP:           return Lang.tr("这次跳过（今天已签或没到点）");
            case EV_JUDGE_UNKNOWN:  return Lang.tr("看不懂机器人的回复，已记下待处理");
            case EV_JUDGE_OFF:      return Lang.tr("自动判定已关闭，回复只记录");
            case EV_RETRY:          return Lang.tr("没成功，稍后自动重试");
            case EV_GIVEUP:         return Lang.tr("今天已放弃这个目标");
            case EV_LEARN_BTN:      return Lang.tr("学会了这个按钮，已加入签到目标");
            case EV_LEARN_NET:      return Lang.tr("根据你发的文字学会了签到指令");
            case EV_LEARN_PENDING:  return Lang.tr("先放进「待确认」，你确认后才生效");
            case EV_CFG_SAVE:       return Lang.tr("设置已保存");
            case EV_DIGEST:         return Lang.tr("已发送每日摘要到收藏夹");
            case EV_FAIL_ALERT:     return Lang.tr("有目标连续失败，已提醒你");
            case EV_SOUND:          return Lang.tr("播放签到提示音");
            case EV_BACKUP:         return Lang.tr("已自动备份配置");
            case EV_SCHED:          return Lang.tr("已排好今天的签到时刻");
            case EV_MISS_BACK:      return Lang.tr("补签：原定时刻已错过，稍后执行");
            case EV_TARGET_ADD:     return Lang.tr("新增签到目标");
            case EV_TARGET_DEL:     return Lang.tr("已删除目标");
            case EV_FREEZE:         return Lang.tr("目标已暂停 / 冻结");
            case EV_IMPORT:         return Lang.tr("配置已导入");
            case EV_EXPORT:         return Lang.tr("配置 / 日志已导出");
            case EV_UPDATE:         return Lang.tr("检查到新版本");
            case EV_UI:             return null;      // 纯界面动作，不上易懂档
            default:                return null;
        }
    }

    /**
     * 该事件是否「按目标」发生（易懂档必须带上目标名）。
     *
     * <p>判据：签到、判定、跳过、重试、放弃、学习 —— 这些都是「谁」的问题；
     * 反之启动、设置保存、备份属于全局事件，不需要目标名。
     */
    public static boolean isPerTarget(String evt) {
        if (evt == null) return false;
        switch (evt) {
            case EV_SIGN_SEND:
            case EV_SIGN_OK:
            case EV_SIGN_FAIL:
            case EV_SKIP:
            case EV_JUDGE_UNKNOWN:
            case EV_JUDGE_OFF:
            case EV_RETRY:
            case EV_GIVEUP:
            case EV_LEARN_BTN:
            case EV_LEARN_NET:
            case EV_LEARN_PENDING:
            case EV_MISS_BACK:
            case EV_TARGET_ADD:
            case EV_TARGET_DEL:
            case EV_FREEZE:
                return true;
            default:
                return false;
        }
    }

    /**
     * 这一行是否属于「内部机制」——易懂档永不显示。
     *
     * <p>为什么要有它：v1 靠「以 [ 开头」这一条结构性判据挡内部日志，
     * 但启动横幅写的是「宿主符号：…」「宿主适配: …」「注入: …」这类**无方括号**的句子，
     * 于是全被兜底分支翻译成「清洗后原文」摆到易懂档最上方
     * —— 用户截图：一屏全是 {@code versionCode=74211 档}。
     *
     * <p>判据只认**确定无语义的机器串**，不猜（猜会误伤「签到失败」这类用户要看的行）。
     * 需要看这些细节时切「详细」档。
     */
    public static boolean isNoiseLine(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.length() == 0) return false;
        String[] pfx = {
            "宿主符号", "宿主适配", "宿主:", "注入:", "=== TGAutoSign", "账号:", "使用:",
            "主题判定",
            "[槽位]", "[链路]", "[日志适配]", "[日志尺寸]", "[面板]", "[命令清理]", "[系统]",
            // 注意：本方法先 trim()，所以前缀里**不能**带缩进（曾因此漏挡 probe 摘要行）
            "hook表:", "hook ", "update类型", "丢弃原因", "限频抑制", "[probe]",
            "=== 启动补签", "[更新] 冷却", "TGAutoSignLog",
        };
        for (String p : pfx) {
            if (t.startsWith(p)) return true;
        }
        return false;
    }

    /**
     * 事件码 → 语义档（决定易懂档配色）。
     *
     * @return ok / warn / err / info（未知按 info）
     */
    public static String sem(String evt) {
        if (evt == null) return "info";
        switch (evt) {
            case EV_SIGN_OK:
            case EV_LEARN_BTN:
            case EV_LEARN_NET:
            case EV_CFG_SAVE:
            case EV_DIGEST:
            case EV_BACKUP:
            case EV_TARGET_ADD:
            case EV_IMPORT:
            case EV_EXPORT:
                return "ok";
            case EV_SIGN_FAIL:
                return "err";
            case EV_GIVEUP:
            case EV_FAIL_ALERT:
                return "err";
            case EV_SKIP:
            case EV_JUDGE_UNKNOWN:
            case EV_JUDGE_OFF:
            case EV_RETRY:
            case EV_LEARN_PENDING:
                return "warn";
            default:
                return "info";
        }
    }

    /**
     * 事件码 → 矢量图标名（{@link Icons} 的集合）。
     *
     * @return null 表示不挂图标
     */
    public static String icon(String evt) {
        if (evt == null) return null;
        switch (evt) {
            case EV_BOOT:          return "pulse";
            case EV_SIGN_SEND:     return "hourglass";
            case EV_SIGN_OK:       return "check";
            case EV_SIGN_FAIL:     return "x";
            case EV_SKIP:          return "dot-line";
            case EV_JUDGE_UNKNOWN: return "warn";
            case EV_RETRY:         return "repeat";
            case EV_MISS_BACK:     return "repeat";
            case EV_GIVEUP:        return "x";
            case EV_LEARN_BTN:     return "target";
            case EV_LEARN_NET:     return "globe";
            case EV_LEARN_PENDING: return "hourglass";
            case EV_CFG_SAVE:      return "save";
            case EV_DIGEST:        return "doc";
            case EV_FAIL_ALERT:    return "warn";
            case EV_SOUND:         return "bell";
            case EV_BACKUP:        return "save";
            case EV_SCHED:         return "clock";
            case EV_TARGET_ADD:    return "target";
            case EV_TARGET_DEL:    return "trash";
            default:               return null;
        }
    }
}
