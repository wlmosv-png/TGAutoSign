package io.github.wlmosv_png.tgautosign;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

/**
 * 设置面板的控件句柄容器（Refactor 1.6.1 · 步骤 6）。
 *
 * 为什么需要：
 *   showSettings 有 555 行，7 个分区 + 一个"保存"块，而保存块要读 12 个控件
 *   （tmSw/nfSw/alSw/loSw/gapEd/wv/mdMin/ex/okW/failW…）。
 *   直接把分区抽成方法，变量就传不过去 —— 用一个容器持有，各分区往里写、
 *   保存块从里读，方法签名保持干净。
 *
 * 只做数据搬运，不含逻辑（逻辑仍在 TGAutoSignCore，避免引入循环依赖）。
 */
public final class SettingsRefs {

    public Activity act;
    public LinearLayout box;
    /** 折叠卡的内容区（每次 buildSectionXxx 前由 showSettings 设置）。 */
    public LinearLayout section;
    /** 折叠卡的标题行，供分区写摘要文字。 */
    public LinearLayout sectionHead;
    /** 折叠卡的摘要 TextView（收起时也能看到当前值）。 */
    public android.widget.TextView sectionSummary;

    // 开关
    public Switch timerSw;      // 定时签到
    public Switch missBackSw;   // 错过补签
    public Switch catchupSw;    // 打开 TG 时补签（2026-10-21）
    public Switch notifySw;     // 签到结果通知
    public Switch savedMsgSw;   // 收藏夹摘要（2026-10-17 独立开关）
    // ── 签到音效（2026-10-25）──
    public Switch soundSw;         // 签到音效总开关
    public Switch soundRoundSw;    // 「全部签完」再响一次
    public android.widget.Button soundStyleBtn;   // 音色（点一次切一档）
    public android.widget.Button soundTestBtn;    // 试听
    public EditText soundFromEd;   // 响铃时段起
    public EditText soundToEd;     // 响铃时段止
    public Switch notifyFailSw; // 只通知失败
    public Switch autoLearnSw;  // 按钮学习
    public Switch autoLearnNetSw;       // 网络学习
    public Switch autoLearnNetCfmSw;    // 网络学习需确认
    public Switch skipNavSw;            // 忽略导航按钮
    public Switch btnConfirmSw;         // 按钮学习需确认（2026-10-04）
    public Switch delAfterSw;           // 签到成功后删除指令（2026-10-09）
    public Switch jmbFxSw;              // /jmb 命令入场动画（2026-12-31）
    public Switch jmbDockSw;            // 常驻控制台入口（2026-12-31）
    public EditText learnForceEd;       // 必学规则（2026-10-04）
    public Switch looseSw;      // 宽松模式
    public Switch judgeSw;      // 自动判定成功/失败
    public Switch judgeCustomSw;// 使用自定义词
    public Switch backupAutoSw; // 自动备份（2026-10-03）

    // 输入
    public EditText gapEd;      // 错开间隔

    // 关键词与策略（保存块要读）
    public EditText keywordsEd;   // 签到关键词
    public EditText excludeEd;    // 排除规则
    public EditText okWordsEd;    // 附加成功词
    public EditText failWordsEd;  // 附加失败词

    // 操作区（保存块要读）
    public EditText retryLimitEd; // 重试上限
    public EditText wakeCmdEd;    // 唤醒命令

    // 签到窗口（分区内用时间选择器改动，保存时读取）
    public int[] wStart;
    public int[] wEnd;

    // 可变值（分区内改动，保存时读取）
    public String window = "";          // 签到窗口
    public int missDeadlineMin = 23 * 60;
    public int themeMode = 0;
    /** 配色方案下标（2026-10-09）。保存时读。 */
    public int themeStyle = Theme.DEFAULT_STYLE;
    public int calStyle = 0;            // 日历格样式（分区内改动，保存时读取）


    public SettingsRefs(Activity a, LinearLayout b) { this.act = a; this.box = b; }
}
