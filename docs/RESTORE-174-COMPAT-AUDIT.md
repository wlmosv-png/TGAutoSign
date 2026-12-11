# TGAutoSign 源码基线恢复审计报告：1.7.4(174) + 仅 Telegram 兼容性修复

## 1. 最终选定的正式 Release / Tag / Commit SHA

| 项 | 值 |
|---|---|
| 正式 Release | **1.7.4 (174) — Telegram 13.4 兼容修复与多账号统计修正**（GitHub **Latest**，2026-11-30 23:47 发布） |
| Release Tag | `174-1.7.4` |
| Commit SHA | **`e854cfd88d139b41ebfaa505937bd8f517903319`** |
| 源码分支 | `audit/long-term-stability`（发布时） |
| 源码 Tag | `audit-174-complete` |
| 发布 APK | `TGAutoSign-1.7.4-174-release.apk`，1,110,968 B，SHA-256 `829072c7dd2156e39bc912bdd17c4c829664b7fda291fe696b8da83254909b85` |

核实来源：GitHub Releases 页（`wlmosv-png/TGAutoSign/releases`）明确标注 1.7.4(174) 为 Latest，
对应 tag `174-1.7.4`、提交 `e854cfd`、源码包 SHA `d626f98b…`。本地 git 标签 `174-1.7.4` 与
`audit-174-complete` 均指向该版本。**已确认 1.7.4(174) 就是本次需要恢复的线上正式版本。**

## 2. 当前混乱分支与正式版本的完整差异

当前开发分支（`refactor/account-config-snapshot`，HEAD `082f786`）在 1.7.4 之后共有 **44 个提交**。
这些提交按性质分为三类：

- **纯兼容性修改**（宿主符号自愈层）：`88fab9e`、`291e3b3`、`09c4838`、`0aa7287`。
- **签到业务重构/修复**（舍弃）：`6886662`（ledger 重构）、`6e57fec`、`c604485`、`e998fff`、
  `615b60e`、`6f25ab4`、`fcb0e8b`、`0f4a223`、`ed189c6`、`447e3f7`、`657dd56` 等。
- **账号隔离/配置/并发/调度**（舍弃）：`d4bbfd3`、`1db0bea`、`4befcc9`、`3f210ba`、`d115385`、
  `c11733f`、`16c2d32`、`33a03f6`、`23d075c`、`6d1016a` 等。
- **学习/可观测/文档**（舍弃）：`cb8bca0`、`7d790e3`、`918354f`、`75f2e60`、`4569c84` 等。

恢复后的完整差异（`e854cfd` → `228e071`）：**仅 4 个文件，+346 / -38**，全部属于兼容性层。

## 3. 被舍弃的非兼容性修改清单

全部 44 个提交中的非兼容性部分，**逐项舍弃**，包括：

1. **签到 ledger 持久化重构**（`6886662` 及后续 9 个 checkin 提交）：把传输与更新改走
   「durable account-cycle ledger」，新增 CheckinLedger/CheckinStore/CheckinMigration 等。
2. **签到判定与状态机修改**：`657dd56`、`447e3f7`、`ed189c6`、`0f4a223`、`fcb0e8b` 等对成功/失败
   判定、终态转换、重试语义的改动。
3. **账号配置快照架构**（`d4bbfd3`）：AccountConfig 不可变快照 + Ctx 绑定。
4. **账号隔离门禁**（`1db0bea`、`c11733f`、`d115385` 等）：G11/G13 账号化改造。
5. **调度/触发修改**（`23d075c`、`33a03f6`、`6d1016a` 等）：定时/心跳/窗口唤醒的账号级改造。
6. **学习链路/可观测/文档**：按钮学习账号化、配置装载日志、各类报告。
7. **本轮临时修复**：`businessResultLog`（日历易懂）、`立即签到` manual 修复、重试回归等——
   均属业务层，随重构一起舍弃。

**签到判定逻辑、状态机、重试、回调、账号隔离、任务调度等业务逻辑一律恢复为 1.7.4 原状。**

## 4. 保留的兼容性修复清单

仅保留 4 项，均来自宿主符号自愈层，证据充分（提交信息含真机验证）：

| # | 来源提交 | 文件 | 内容 |
|---|---|---|---|
| 1 | `88fab9e` | HostSymbols.java | 13.4.2 自愈死链修复：`findUniqueSelfFactory` 形态兜底、`restartScanSoon` 补扫、`HealListener` 回调、作废重起上限 |
| 2 | `291e3b3` | HostSymbols.java / HostLocator.java | fork 命名空间分线：未混淆 fork 不再需逐个适配 |
| 3 | `09c4838` | HostSymbols.java / TGAutoSignEntry.java | 作废重起上限 `MAX_RESTART_ON_SUPERSEDED`；hook 重装「已挂」区分，不误报未找到 |
| 4 | `0aa7287` | HostSymbols.java / HostLocator.java | 序列化可测 + 长名自适应覆盖 |
| 5 | `88fab9e` | TGAutoSignCore.java | `refreshAdaptation()`：自愈就绪后重算适配状态 |
| 6 | `88fab9e`/`09c4838` | TGAutoSignEntry.java | HealListener 回调重装 + 窗口 6s→30s + hook 重装已挂区分 |

## 5. 每项兼容性修复的文件、代码与原因

**HostSymbols.java（+242）**——宿主符号自愈核心。1.7.4 的自愈在 Telegram 13.4.2+ 上因
「映射表无该版本档 → 成员提示表失效 → getInstance 多候选恒 null」而签到全灭。移植的修复：
`ownerLegacyName()` 从自愈结果反查旧名、`findUniqueSelfFactory` 形态兜底、`restartScanSoon`
在作废后补扫、`HealListener` 回调、`MAX_RESTART_ON_SUPERSEDED=3` 防无限重扫、fork 命名空间分线。
**原因**：让模块在 Telegram 13.4.2/13.4.6 等新版本上能正确解析宿主符号，否则签到全灭。

**host/HostLocator.java（+56）**——fork 候选池按命名空间分线。**原因**：未混淆 fork 的类名
与官方不同，分线后无需逐个适配。

**TGAutoSignCore.java（+20）**——仅新增 `refreshAdaptation()`。**原因**：自愈成功后重算适配状态，
避免 `/jmb` 日志里残留陈旧的「宿主未适配」。不改任何签到业务。

**TGAutoSignEntry.java（+66）**——自愈后重装 hook 的时序修复：HealListener 回调（扫描成功立即重装）、
窗口 6s→30s、`HEAL_REINSTALLED` 防重复、hook 重装「已挂」区分（不误报未找到）。**原因**：
13.4.2 上自愈扫描在装 hook 之后完成，旧 6s 窗口常超时导致锚点 A/B 永不安装。

## 6. 恢复前后的签到判定逻辑对照

**完全一致。** 恢复版本不含任何签到判定修改。1.7.4 的判定逻辑（回复语义判定、成功/失败分类、
词表匹配、公告守卫、额度边界）原样保留。未移植任何 `657dd56`/`447e3f7` 等对判定的改动。

## 7. 恢复前后的状态机、重试和回调机制对照

**完全一致。** 1.7.4 的签到状态机（PENDING/RUNNING/SENDING/WAITING_RESPONSE/SUCCESS/FAILED/RETRY）、
重试（指数退避、按日归零）、回调处理（按钮学习、回复匹配）均原样保留。未移植 ledger 重构、
终态转换保护、重试语义修改等任何业务层改动。

## 8. 测试结果

- **编译**：`javac --release 17` 对全部源码（1.7.4 + 兼容性移植）**编译通过，0 错误**。
- **兼容性自洽**：移植的 4 个文件无任何对 ledger 重构/账号配置快照等非兼容性类的引用
  （已逐文件 grep 核验：HostSymbols/HostLocator 无 CheckinLedger/CheckinStore/AccountConfig 等引用）。
- **差异审计**：`git diff e854cfd HEAD` 仅 4 文件，TGAutoSignCore 仅 +refreshAdaptation 一个方法，
  无签到业务改动。
- **未执行**：未出包、未装手机、未跑 1.7.4 完整测试套件（本轮为源码恢复，按纪律不发布不安装）。

## 9. 新恢复分支的 Commit SHA

- **分支**：`restore/174-compat-only`
- **Commit**：**`228e071e1a022a7120a5e9eeae8eda7670437fa6`**
- **父提交（回滚锚点）**：`e854cfd88d139b41ebfaa505937bd8f517903319`（1.7.4 正式版）

## 10. 回滚锚点与工作区状态

- **回滚锚点**：`e854cfd`（1.7.4 正式版，tag `174-1.7.4`）。恢复分支的任何改动都可
  `git reset --hard e854cfd` 一键回到正式版。
- **工作区状态**：恢复分支 `restore/174-compat-only` 干净（已提交 `228e071`，无未提交改动）。
- **原开发分支**：`refactor/account-config-snapshot`（`082f786`）与审计分支
  `audit/crossday-midnight-20261212` 保持不变，未覆盖、未强推远端。
- **纪律遵守**：未覆盖现有分支、未强推远端、未发布 APK、未安装手机。

---

**验收对照**：恢复后的 TGAutoSign = 1.7.4 线上正式版源码 + Telegram 13.4.2+/fork 宿主符号
自愈兼容性修复。签到业务逻辑、判定机制、状态机、重试、回调、账号隔离、任务调度等全部
恢复为 1.7.4 原状，仅宿主符号解析层因 Telegram 新版本而更新。
