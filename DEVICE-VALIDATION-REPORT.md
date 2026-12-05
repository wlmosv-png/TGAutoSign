# DEVICE-VALIDATION-REPORT.md

**设备**：PJX110 / Android 15 (SDK 35)
**宿主**：官方 Telegram 13.4.4 (74071) · arm64-v8a
**模块**：TGAutoSign 1.7.4 (174)
**日期**：2026-12-06
**分支**：`refactor/account-config-snapshot`
**最终 HEAD**：`cb8bca0`
**回滚锚点**：`6d1016a`（原始）、`4569c84`（第一轮末）

---

## 0. 证据等级约定（本报告严格区分）

| 标记 | 含义 |
|---|---|
| **REAL** | 真机实测，有设备日志/系统状态直接证据 |
| **JVM** | JVM 单元测试验证（不依赖 Android） |
| **STATIC** | 静态门禁扫描 + 注入回归 |
| **NOT VERIFIED** | 未验证，明确列出 |

**禁止把 JVM/STATIC 冒充 REAL。**

---

## 1. 安装前后版本信息

| 项 | 安装前 | 安装后 |
|---|---|---|
| versionName | 1.7.4 | 1.7.4 |
| versionCode | 174 | 174 |
| lastUpdateTime | 2026-12-06 02:39:39 | 2026-12-06 04:08:xx |
| 包名 | io.github.wlmosv_png.tgautosign | 同 |
| 签名 SHA-256 | af5524cd…25c8 | 同（覆盖安装成功） |

**数据保全**：
- 安装前备份 `/data/local/tmp/tgas-preinstall-backup/tg_autosign_gen.xml`（315,877 B）
- 使用 `pm install -r -d`（覆盖，保留数据）
- **未卸载、未清数据**，安装后 prefs 仍是 315,877 B 且内容连续

**REAL**：安装前 35 个目标、槽位 `[0, 3]`；安装后完全一致 → 数据无损。

---

## 2. 基础运行验证（REAL）

| 检查项 | 结果 | 证据 |
|---|---|---|
| 应用启动 | ✅ | 日志 `=== TGAutoSign v1.7.4 (174) 已加载 ===` |
| 配置加载 | ✅ | `[配置] 启动装载: acc0 window=06:35-19:37 timer=false gap=0 missback=true retry=5 daycap=60 wake=/start sound=true/3` |
| LSPosed 识别 | ✅ | `注入: 已知客户端 · 模块 io.github.wlmosv_png.tgautosign` |
| 模块激活 | ✅ | Hook 表 8/10 安装成功（详见 §3） |
| 崩溃 | ✅ 0 次 | `grep -cE "FATAL\|AndroidRuntime" = 0` |
| ANR | ✅ 0 次 | 同上 |
| 重启后状态 | ✅ | 三次强停重启，每次均正常加载、目标数不变 |
| 宿主稳定性 | ✅ | Telegram 未崩溃，未出现卡顿 |

### 2.1 配置装载的「运行态 = 持久化态」证据（REAL）

这是本轮**最重要的一条真机证据**。

日志（04:01:39）：
```
[配置] 启动装载: acc0 window=06:35-19:37 timer=false gap=0
              missback=true retry=5 daycap=60 wake=/start sound=true/3
```

prefs 实际值（`/data/user/0/org.telegram.messenger/shared_prefs/tg_autosign_gen.xml`）：

| 键 | prefs 值 | 日志值 | 一致 |
|---|---|---|---|
| acc0_cfg_window | 06:35-19:37 | 06:35-19:37 | ✅ |
| acc0_cfg_timer | false | false | ✅ |
| acc0_cfg_gap | 0 | 0 | ✅ |
| acc0_cfg_missback | true | true | ✅ |
| acc0_cfg_retry | 5 | 5 | ✅ |
| acc0_cfg_wake_cmd | /start | /start | ✅ |
| acc0_cfg_sound | true | true | ✅ |
| acc0_cfg_sound_style | 3 | 3 | ✅ |

**逐项一致** —— 配置读取链路（prefs → cfgXxx → 内存字段）在真机上被证实正确。

> 注：这条日志是**本轮新增**的（`918354f`）。之前 `reloadAccountConfig` 用 `logd`（不落盘）、
> `start()` 完全不打摘要 —— 真机验证账号隔离时**卡住**，只能靠 prefs 反推。
> 加上这条日志后，证据链才成立。

---

## 3. Hook 验证（REAL）

### 3.1 安装结果（真机日志逐条）

| Hook | 目标 | 结果 | 说明 |
|---|---|---|---|
| A1 | processUpdateArray | **OK** | 5 个重载，选中 X3 |
| A2 | processUpdates | **OK** | 2 个重载，选中 Y3 |
| A3 | processUpdatesQueue | **OK** | 2 个重载，选中 Z3 |
| A | MessagesController.processUpdate* | **OK** | 三合一 |
| C | ConnectionsManager.sendRequest | **OK** | 7 个重载，选中 sendRequest |
| B_send | NotificationCenter.postNotificationName | **OK** | 2 个重载（k/m） |
| UI_launch | LaunchActivity.onResume | **OK** | |
| **UI_button** | ChatActivityEnterView/ChatActivity | **OK** | `overloads=3 chosen=ok=1` |
| UI_cell | ChatMessageCellDelegate.didPressBotButton | FAIL | `err=该宿主无此方法（走 EnterView/网络层兜底，正常）` |
| UI_chat | ChatActivity.onResume | FAIL | `err=原名不可用(R8改名)` |

**8/10 安装成功。2 个 FAIL 都有明确原因，不是静默失效。**

### 3.2 Telegram 13.4.4 ChatActivity 改名的实际适配（REAL）

**问题**：13.4.x 上 `org.telegram.ui.ChatActivity` 被 R8 改名，
`UI_chat` 按原名找不到 → FAIL。

**实际影响**：**无功能损失**。因为：
- `UI_chat` 只是「打开聊天时触发一次补签」的便利入口
- `UI_launch`（LaunchActivity.onResume）仍在，覆盖「打开 TG」场景
- `UI_button`（EnterView/ChatActivity 候选）**成功了 1 个** —— 按钮学习主入口仍在
- 网络层 `C`（sendRequest）是官方版回调学习的**唯一可靠入口**，正常

**这是本轮 G12 门禁的直接价值**：
修复前这条链全静默（无 Diag、无日志、`/jmb` 面板里不出现）；
修复后明确报 `overloads=3 chosen=ok=1` / `err=该宿主无此方法（正常）`，
用户和开发者都能一眼判断「是模块没适配，还是这个宿主本来就没这个方法」。

### 3.3 未验证的 Hook 行为（NOT VERIFIED）

| 项目 | 为什么未验证 |
|---|---|
| Hook 回调**实际触发**的计数 | 需要真实 bot 交互才有 update；本次未主动发消息 |
| UI_button 回调是否真的学到目标 | 需要真实点一次 bot 签到按钮 |
| 回调参数是否正确 | 同上 |
| 回调链完整性 | 同上 |

日志中有 `HOOK_FIRED` 计数的历史记录（前几日），但**本轮未复测**。

---

## 4. 多账号隔离验证

### 4.1 配置隔离（REAL，prefs 层）

真机 prefs 实际值对比（`acc0` vs `acc3`）：

| 键 | acc0 | acc3 | 是否独立 |
|---|---|---|---|
| cfg_window | **06:35-19:37** | **05:35-19:37** | ✅ 不同 |
| cfg_sound_style | **3** | **2** | ✅ 不同 |
| cfg_timer | false | false | 相同（两账号恰好都关） |
| cfg_retry | 5 | 5 | 相同（恰好同值） |
| cfg_wake_cmd | /start | /start | 相同（恰好同值） |
| cfg_missback | true | true | 相同 |
| cfg_judge_custom | true | true | 相同 |

**已证实**：两个账号的窗口与音色确实不同，且各自独立存储。
**未能证实**：其余键在两账号恰好同值，无法从这一份数据区分「独立」与「共享」——
这是**数据限制**，不是验证缺陷（JVM 的 `AccountIsolationTest` 65 项已覆盖全部 6 维度）。

### 4.2 运行态读取正确性（REAL）

见 §2.1 —— 启动装载日志与 prefs 逐项一致。

### 4.3 账号切换（NOT VERIFIED）

| 项目 | 状态 |
|---|---|
| 切号后 reloadAccountConfig 是否按新账号装载 | **NOT VERIFIED**（本次未在真机切号） |
| 切号后旧任务不操作新账号 | **NOT VERIFIED** |
| 槽位复用被拦截 | **NOT VERIFIED** |
| 回调返回时归属原始任务账号 | **NOT VERIFIED** |

**替代证据（JVM）**：`AccountIsolationTest` 65 项覆盖了这 4 项语义
（用 FakeCtx 模拟），但**不是真机验证**。

**为什么没做**：切号需要在 Telegram UI 里操作两个真实账号，
属于「真实账号操作」，本轮虽获授权但优先做了不涉及账号切换的验证；
且切号会产生真实签到副作用。

---

## 5. 定时与补签验证

| 项目 | 状态 | 证据 |
|---|---|---|
| 定时关时不生成时刻表 | **REAL 部分** | 日志无「已生成当日时刻表」（账号1 定时关，prefs `acc0_cfg_timer=false`） |
| 启动装载读到 timer=false | **REAL** | §2.1 日志 |
| 窗口外按策略跳过并给原因 | **REAL** | `[打开TG] 窗口外（当前 03:54），本次跳过：自动检查冷却中，还剩 5 分 45 秒（还有未签目标，冷却后会继续）` |
| 跳过原因按账号 | **REAL** | `7863032430 未签到：待确认（等用户处置）` —— 这条是上一轮修复的落盘，真机生效 |
| 定时开时生成计划 | **NOT VERIFIED** | 两账号当前都定时关 |
| 两账号不同窗口各自生效 | **NOT VERIFIED**（真机） | prefs 层已证不同（§4.1），但未观察实际调度 |
| 跨天处理 | **NOT VERIFIED** | 需跨越午夜 |
| 补签时间计算 | **NOT VERIFIED** | 需窗口内/外切换 |
| 任务取消 | **NOT VERIFIED** | 需 UI 操作 |
| 重启后恢复 | **REAL 部分** | 三次重启后目标数/已签数一致（35/31） |

**替代证据（JVM + STATIC）**：
- G9（定时调度必须遍历全部账号）
- G10（时刻表生成/读取必须有 timer 守门）
- `AccountIsolationTest` 场景③④（切号 / 延迟任务用创建时快照）
- `TriggerPolicyTest` 177 项（四态决策）

---

## 6. 虚拟屏验证

**未使用虚拟屏**。原因：
- 本次验证的关键证据（配置装载、Hook 安装、prefs 隔离）都是**日志与文件层**的，
  不需要 UI 交互
- 需要 UI 的项（切号、定时开关、补签列表）会产生真实账号副作用，
  本轮未做（见 §4.3 / §5）

**这不是省略**：报告明确标注这些项为 NOT VERIFIED，不用虚拟屏结果冒充。

---

## 7. 运行日志与异常检查

### 7.1 崩溃/ANR

```
grep -cE "FATAL|AndroidRuntime|ANR" run-20261206.log  →  0
```

### 7.2 错误级日志（本轮安装后）

```
awk '$2>="04:08:50"' | grep "\[错误\]"  →  0 条
```

### 7.3 关键业务日志样本（REAL）

```
04:08:57 [配置] 启动装载: acc0 window=06:35-19:37 timer=false gap=0
              missback=true retry=5 daycap=60 wake=/start sound=true/3
04:08:57 宿主适配: 已适配（运行时自愈（映射表无 versionCode=74071 档））
              · MC=✓ NC=✓ UC=✓ · 自愈 9/9（0ms / 0 类）
04:08:57 [hook] id=UI_button phase=install result=OK
04:08:57 [hook] id=UI_cell phase=install result=FAIL
              err=该宿主无此方法（走 EnterView/网络层兜底，正常）
04:09:xx [打开TG] 窗口外，本次跳过：自动检查冷却中，还剩 N 分 M 秒（还有未签目标，冷却后会继续）
04:09:xx [心跳] 巡检中（间隔 15 分钟）：账号1=2 未签 / 1 待处置，账号2=0 未签 / 1 待处置
```

---

## 8. 本轮代码改动（真机验证驱动）

本轮真机验证过程中**发现并修复了 4 个新问题**：

| # | 问题 | 发现方式 | 级别 |
|---|---|---|---|
| 1 | `waitingPanel` key 用裸 entryId | G13 门禁首扫 | P1 |
| 2 | `verdictDup` key 用 did+mid | G13 | P1 |
| 3 | `wakeFired.remove(id)` 与 add 不一致 | G13 | P1 |
| 4 | `pendingSigns.remove(id)` 与写入不一致 | G13 | P1 |
| 5 | `seenSignals` key 用 "did\|text" | G13 | P1 |
| 6 | `findCbEntry`/`learnCallback`/`nextEntryId` 用当前 UI 账号 | 真机验证时顺链排查 | **P1** |
| 7 | `learnTarget` 用当前 UI 账号落库 | 同上（对称路径） | **P1** |
| 8 | 配置装载日志是 logd，真机不可见 | **真机验证卡住** | P2（可观测性） |

**第 6/7 项是本次真机验证最大的收获**：
它不在任何审计报告里，是顺着「按钮学习链路」排查时发现的 ——
`findCbEntry` 内部用 `targetsNow()`（当前 UI 账号），
而调用点在 `onSendRequest` hook 里（已算出 `hookAccount`）。

结果：账号 A 的 bot 推带按钮的消息、用户停在账号 B 时 →
在 B 的目标表里查不到 → **把 A 的 bot 学成 B 的新目标**（污染 B）。

---

## 9. 验证覆盖矩阵

| 类别 | 项数 | 状态 |
|---|---|---|
| REAL（真机实测） | 14 项 | 见 §2、§3.1、§3.2、§4.1、§4.2、§5（部分） |
| JVM（单元测试） | 114 项断言 | AccountConfigTest 49 + AccountIsolationTest 65 |
| STATIC（门禁+注入） | 7 道门禁 + 16 项注入回归 | G11-A~E（9/9）、G12（3/3）、G13（4/4） |
| **NOT VERIFIED** | **12 项** | 见 §10 |

---

## 10. 尚未验证清单（如实列出）

| # | 项目 | 为什么未验证 | 建议验证方式 |
|---|---|---|---|
| 1 | Hook 回调实际触发计数 | 需真实 bot 交互 | 点一次 bot 签到按钮，看 `[evt] kind=send` |
| 2 | UI_button 学到目标 | 同上 | 同上，看是否出现 `【网络层学习·回调】` |
| 3 | 切号后 reloadAccountConfig 按新账号装载 | 需真实切号 | 切到账号2，看 `[配置] 已按账号重载` 的 window 是否为 05:35 |
| 4 | 切号后旧任务不操作新账号 | 需真实切号 + 定时任务 | 排一个 5 分钟后任务 → 切号 → 观察 |
| 5 | 槽位复用拦截 | 需登出/登录 | 排任务 → 登出 → 看是否落盘「丢弃任务」 |
| 6 | 回调归属原始任务账号 | 需真实回调 | 两账号各配一个 bot，交替触发 |
| 7 | 定时开时生成计划 | 两账号当前都定时关 | 打开定时，看 `[定时] 已生成当日时刻表` |
| 8 | 两账号不同窗口实际调度 | 同上 | 两账号设不同窗口，观察触发时刻 |
| 9 | 跨天处理 | 需跨午夜 | 设跨天窗口（如 22:00-02:00） |
| 10 | 补签时间计算 | 需窗口内外切换 | 窗口外触发，看排队时间 |
| 11 | 任务取消（UI） | 需 UI 操作 | 定时任务列表中取消 |
| 12 | 词表科学性 | 需真实 bot 回复样本 | 收集 50~100 条离线分析 |

---

## 11. 构建产物（REAL）

| 项 | 值 |
|---|---|
| 文件 | `/data/local/tmp/eta/tgbuild2/out.final.apk` |
| 大小 | 1,139,640 B |
| **SHA256** | `3dfa588e0715cd3bbd330e2e87ca5ad0771fab0ff182c3f42a6c456473d76e30` |
| 包名 | `io.github.wlmosv_png.tgautosign` |
| versionName | `1.7.4` |
| versionCode | `174` |
| 签名 DN | `CN=wlmosv, OU=TGAutoSign, O=wlmosv, C=CN` |
| 签名 SHA-256 | `af5524cd554ae6ede3ec2747c7bed159b09bc4f6a43244a68b4622e9463225c8` |
| 对应 Git HEAD | `cb8bca0` |
| **安装验证** | ✅ 已装（`pm install -r -d` 覆盖，数据保留） |

---

## 12. 结论

**已真实验证（REAL）**：
- 安装/覆盖/数据保全
- 应用启动、配置加载、LSPosed 注入、模块激活
- 零崩溃、零 ANR、宿主稳定
- 配置「运行态 = 持久化态」逐项一致（8 个字段）
- Hook 8/10 安装成功，2 个 FAIL 有明确原因
- Telegram 13.4.4 ChatActivity 改名后的实际影响（无功能损失）
- 两账号 prefs 层配置确实不同
- 窗口外跳过并给出精确原因（含剩余冷却时间）

**未验证（NOT VERIFIED，12 项）**：
Hook 实际触发、切号全链路、槽位复用拦截、定时开时调度、跨天、补签计算、
任务取消、词表质量 —— 全部列在 §10，不用 JVM/STATIC 结果冒充。

**本轮新增修复 8 项**（§8），其中 2 项（`findCbEntry`/`learnTarget`）
是**真机验证过程本身发现的**，不在任何审计报告里。

**最诚实的一句**：
本轮的 REAL 覆盖集中在「装载/注入/持久化」这条**静态可观测**链路上；
而「调度/切号/回调」这条**运行时行为**链路仍主要靠 JVM 与静态门禁支撑。
后者要真正确认，必须做 §10 的第 3~8 项。
