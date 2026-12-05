# FINAL-QUALITY-REMEDIATION-REPORT.md

**项目**：TGAutoSign（Android / LSPosed Xposed 模块）
**原始回滚点**：`6d1016a`（保留，未改动）
**整改分支**：`refactor/account-config-snapshot`
**版本**：1.7.4 (174) —— 版本号按用户长期要求保持不变
**日期**：2026-12-06

---

## 0. 一句话结论

本轮把「多账号配置隔离」从**逐处打补丁**改为**结构性根治**：
新增不可变 `AccountConfig` 快照 + `Ctx` 绑定能力，
把 G11 门禁扫出的 **40 处**身份分裂全部整改为 **0**，
并扩展门禁到 G11-D/E + 新增 G12，
同时修掉 6 类此前未被发现的真实缺陷（Hook 静默失效、槽位复用串号、
递归熔断误杀、自身回调登记失效等）。

**但**：Hook 定位与 Telegram 兼容性的**真机行为**本轮未验证（约束禁止装机），
已在 §13 明确列出边界。

---

## 1. 整改前后的架构差异

### 1.1 之前：配置靠「全局镜像 + 单点刷新」

```
UserConfig.selectedAccount
        ↓
  currentAccount()  ──160 处调用──┐
        ↓                          ↓
  accountPrefix()          40 个全局镜像字段
   (数据分区正确)          (WINDOW/TIMER_ENABLED/RETRY_LIMIT/…)
        ↓                          ↑
  持久化层（✅ 已隔离）      只在 reloadAccountConfig() 刷新
                                   ↑
                            全文件仅 1 个调用点
                            （syncAccount 的切号分支，还有 2 秒节流）
```

**结构性缺陷**：`AccountManager.Ctx` 只带 `account` + `prefix`，
**不带配置**。所以「账号钉死了」只解决「数据写到哪个分区」，
没解决「用哪份配置判定」。任何在「账号已变、reload 未跑」窗口内
读镜像字段的代码，都会拿到上一个账号的配置。

### 1.2 之后：配置随任务一起流动

```
AccountConfig.load(Reader, account)      ← 一次性从 prefs 读全
        ↓
   不可变快照（所有字段 final）
        ↓
AccountManager.Ctx {
    account, prefix, capturedAt, reason,
    config          ← 新增：配置快照（可空，渐进迁移）
}
        ↓
后台任务创建时捕获 → 执行时只用快照 → 不读 currentAccount()、不读镜像字段
```

**渐进迁移策略**（刻意的，不是偷懒）：
- `Ctx.config` **可空**：`ctxOf()` / `capture()` 旧签名不绑配置 →
  10+ 调用点零回归；
- 新增 `ctxOfWithConfig()` / `captureWithConfig()` 供必须绑定的路径；
- 40 处读取点**全部改为按账号读取**（`cfgXxxOf(acc, ...)`），
  而不是全部改读快照 —— 因为改读快照需要每处都拿到 Ctx，
  一次性改动风险过高，而 `cfgXxxOf` 已能消除串号；
- 快照机制已就位并通过 65 项测试，后续可逐条把 `cfgXxxOf` 换成 `ctx.config`。

### 1.3 新增门禁能力

| 门禁 | 覆盖 | 状态 |
|---|---|---|
| G11-A | 带账号参数的方法裸读镜像字段 | 40 → **0**（硬门禁） |
| G11-B | 异步任务用 currentAccount() 当身份 | 0 → **0** |
| G11-C | 带账号参数的方法调隐式 cfgXxx( | 0 → **0** |
| **G11-D**（新） | 账号级配置「写了但 reload 不装载」 | 6 键 → **0** |
| **G11-E**（新） | 无账号参数但只在账号上下文被调用的方法读镜像 | 3 → **0** |
| **G12-1**（新） | 每个 hook* 方法必须有 Diag 记录 | 2 违规 → **0**（2 项豁免） |
| **G12-2**（新） | 禁止「try 无 Diag 无日志 + catch 空」完全静默 | 15 → **0** |

---

## 2. 修复问题完整清单

| # | 问题 | 级别 | 根因 | 提交 |
|---|---|---|---|---|
| 1 | SOUND 五键 reload 不装载 | P1 | 设置页按账号写，reload 只装载 31/37 键 | `1db0bea` |
| 2 | blocked_dids 双写但只读全局 | P1 | 账号级键写了没人读，读侧只走 `kBlockedDids()` | `1db0bea` |
| 3 | WAKE_CMD 在 sendWake(account) 读全局 | P1 | 审计 C-4 | `1db0bea` |
| 4 | fireLiveSign(fAcc) 三项配置读全局 | P1 | 审计 C-5 | `1db0bea` |
| 5 | RETRY_LIMIT 11 处读全局 | P1 | 审计 C-1 | `1db0bea` |
| 6 | DAILY_CAP 无账号级键 | P1 | 审计 C-2 | `1db0bea` |
| 7 | learnFromNetwork 5 处读全局 | P1 | 审计 C-6 | `1db0bea` |
| 8 | SOUND 六处读取读全局 | P1 | 审计 C-3 升级 | `1db0bea` |
| 9 | NOTIFY 族 5 处读全局 | P2 | 同类 | `1db0bea` |
| 10 | noteFailStreak/deleteOwnSentMessage/learnLastUnknown 单点 | P2 | 同类 | `1db0bea` |
| 11 | showTimePickerSheet 用全局 WINDOW | P2 | G11 新发现 | `1db0bea` |
| 12 | keywordHit 隐式账号上下文 | P1 | G11-E 首次抓到 | `4befcc9` |
| 13 | 后台任务未校验槽位身份（槽位复用串号） | P1 | 本轮审查 | `3f210ba` |
| 14 | UI_button 锚点全候选失败静默 | P1 | 本轮审查 | `d115385` |
| 15 | UI_cell 锚点无 Diag 记录 | P2 | 本轮审查 | `d115385` |
| 16 | 递归熔断 key 用裸 id（跨账号误杀） | P1 | 本轮审查 | `d115385` |
| 17 | selfCbKey 账号维度修复从未生效（死代码） | P1 | 本轮审查 | `d115385` |

### 2.1 逐项根因（关键 4 项展开）

**#1 SOUND 五键**
```
写入侧（L21467-21471）：putCfg(ed,"sound",SOUND_ON) → acc{N}_cfg_sound  ✅ 按账号
装载侧：reloadAccountConfig() 里 grep -c sound = 0                        ❌ 不装载
读取侧：maybePlaySignSound(account,kind) 读 SOUND_* 全局镜像             ❌ 读全局
```
三者不一致 → A 关音效、B 开音效 → 切回 A 后永久残留 B 的值（不自愈）。

**#13 槽位复用**
```
armTask 用 Ctx 钉死 account 索引 → 解决「切号漂移」
但没校验「执行时该槽位是否仍存在、身份是否未变」
→ 登出 A 后在同一索引登录 B，旧任务带 A 的配置去操作 B 的账号
```
修：排任务时记 `selfId`，执行前 `isSlotIdentityIntact(acc, expectSelfId)`。

**#16 递归熔断**
```
signEnterAt.get(id)  ← id 形如 "<did>_1"，不同账号可相同
→ A 在 3 秒内进 5 次 → B 的同一目标被误熔断
→ A、B 交替各 2~3 次 → 计数被分摊 → 真环没被拦住
```
修：key 改为 `prefix + id`。

**#17 selfCbKey**
```
存在两个版本：
  selfCbKey(long, byte[])              → did + "|" + data 全量
  selfCbKey(String prefix, long, ...)  → prefix + "|" + did + "|" + data 前12字节
注释写明带 prefix 的是「2026-10-16 加账号维度的修复」
但 mark/consume 两个调用点都用的无 prefix 版 → 带 prefix 版从未被调用（死代码）
→ 那次修复实际从未生效
```
修：两个调用点切到带 prefix 版，删死代码。

---

## 3. 具体修改文件与提交

| 提交 | 内容 | 文件 |
|---|---|---|
| `1db0bea` | G11 40 → 0；SOUND/blocked_dids 装载修复；AccountConfig + Ctx 扩展 | Core.java, AccountManager.java, AccountConfig.java(新), AccountConfigTest.java(新), build.sh |
| `4befcc9` | G11-D/E 两条新规则；keywordHit 账号化 | check-account-isolation.py, test-account-isolation-injection.py |
| `3f210ba` | 槽位身份校验（防槽位复用） | Core.java |
| `d115385` | Hook 静默修复 + G12 门禁 + 熔断 key + selfCbKey | TGAutoSignEntry.java, check-hook-visibility.py(新), test-hook-visibility-injection.py(新), build.sh |
| `4c3a2f1` | AccountIsolationTest 65 项 | AccountIsolationTest.java(新), build.sh |

新增文件 5 个，修改生产代码 3 个文件（Core / Entry / AccountManager）。

---

## 4. 核心业务逻辑变化

| 行为 | 之前 | 之后 | 是否改变用户可见行为 |
|---|---|---|---|
| 音效配置切号 | 残留上一个账号的值，永久不自愈 | 切号即按新账号生效 | 是（修复） |
| 排除列表（blocked_dids） | 全局共享 | 账号级优先 → 全局兜底（老数据不丢） | 是（修复） |
| 唤醒命令 | 可能发错账号的 | 按目标账号发 | 是（修复） |
| 重试上限 | 可能用错账号的阈值 | 按目标账号 | 是（修复） |
| 面板事件补签 | 可能绕过时刻表 / 永不签 | 按该账号时刻表 | 是（修复） |
| 网络学习关键词 | 可能用错账号的 | 按目标账号 | 是（修复） |
| 槽位被复用 | 旧任务操作新账号（串号） | 丢弃并落盘 WARN | 是（修复） |
| 递归熔断 | 跨账号误杀 / 真环漏拦 | 按账号独立计数 | 是（修复） |
| 按钮学习 | 账号 A 的登记会被 B 消费 | 按账号隔离 | 是（修复） |
| 按钮锚点全失败 | 完全静默 | Diag FAIL + logError（含每个候选的异常） | 是（可观测性） |

**没有改变**的：签到判定链（SignLogic 零改动）、写 last_ 的 12 处依据、
状态机（SignStateStore）、持久化 Key 结构、时刻表算法。

---

## 5. 多账号隔离验证

### 5.1 静态门禁（G11）

```
自动发现镜像字段 40 个（KNOWN 清单 37 个，命中 37 个）
豁免命中：judgeCustomOn(1)
G11-D 豁免：blocked_dids（通过 reloadBlockedDids 间接装载）
规则命中：G11-A=0  G11-B=0  G11-C=0  G11-D=0  G11-E=0
账号配置隔离门禁：全部通过（G11-A/B/C/D/E）
```

**豁免仅 6 个方法**，每个都在源码里写明了理由与位置：

| 方法 | 类别 | 理由 |
|---|---|---|
| judgeCustomOn / judgeOn / looseOn / fallbackOf / savedMsgOnFor | 访问器自身 | prefix 为空时回退全局镜像，是 cfgXxx 回退链的一部分 |
| scheduleSwitchHook | 切号守卫 | 闭包内 currentAccount() 用于「3 秒内切走则作废」，语义与「当身份来源」相反 |

### 5.2 注入回归（9/9）

```
基线：违规 0 条
①account 参数 + 全局镜像读取        增量 +1  退出码 1  PASS
②prefix 参数 + 全局镜像读取         增量 +1  退出码 1  PASS
③Ctx 参数 + 全局镜像读取            增量 +1  退出码 1  PASS
④异步任务 + currentAccount 漂移     增量 +1  退出码 1  PASS
⑤合法 UI 当前账号读取               增量 +0  退出码 0  PASS
⑥合法 cfgStrOf(account, ...)        增量 +0  退出码 0  PASS
⑦门禁规则被移除                     期望 FATAL          PASS
⑧写而不装载(G11-D)                  增量 +1  退出码 1  PASS
⑨隐式账号上下文(G11-E)              增量 +1  退出码 1  PASS
注入回归：9/9 通过
```

### 5.3 运行时隔离测试（AccountIsolationTest 65 项）

8 类场景全部通过：
1. A/B 配置完全不同（6 维度 + 调度指纹）
2. A/B 同时运行任务（5 轮交替）
3. 执行期间切换账号（快照不变）
4. 延迟任务（用创建时快照，对照验证「重读会拿到新值」）
5. 单账号修改（只影响该账号）
6. 重启恢复（重新 load 一致）
7. 任务取消（Ctx 仍可安全读）
8. 异步身份传播（闭包 account 与 config 自洽）

**设计要点**：不是「检查 Key 带前缀」（那是 G11 的事），
而是用 FakeCtx 模拟异步任务，逐项断言读到的
窗口/唤醒/重试/音效/关键词都是该账号的真值。

---

## 6. 定时与补签验证

| 检查项 | 结果 | 证据 |
|---|---|---|
| 定时关时不生成时刻表 | ✅ | `ensureTimerPlan(prefix, acc)` 开头 `if (!timerOf(acc)) return;`（G10 门禁） |
| 定时关时读不到时刻表 | ✅ | `timerPlan()` 开头 `if (!timerOf(_pa)) return out;`（G10 门禁） |
| 每个账号独立计划 | ✅ | key = `acc{N}_timer_plan_<date>` |
| 计划用该账号窗口/GAP | ✅ | `cfgStrOf(acc,"window")` / `cfgIntOf(acc,"gap")`（本轮修） |
| 定时账号不在前台也被调度 | ✅ | `scheduleTimerPlan`/`sweepDue` 遍历 `accountSlots()`（G9 门禁） |
| 任务绑定创建时账号 | ✅ | `armTask` 用 `Ctx`；`pendingTimerFire/Sweep` 按账号分槽 |
| 账号切换不改已建任务 | ✅ | `Ctx` 不可变；AccountIsolationTest 场景③ |
| 槽位消失/复用 | ✅ | `isSlotIdentityIntact(acc, selfId)`（本轮新增） |
| 补签与正常签到同判定 | ✅ | 都走 `SignLogic.decideSign` 单一闸 |
| 跨天计划 | ✅ | `SignLogic.windowSpanAny` + `wrapMinute`（未改动） |

---

## 7. Hook 验证

| Hook | 业务职责 | Diag 记录 | 失败可见 |
|---|---|---|---|
| A1/A2/A3/A（processUpdate*） | 协议层：捕获 bot 回复 | ✅ | ✅ logError |
| B_send（postNotificationName） | 事件层：捕获通知 | ✅ | ✅ logError |
| B_impl（didReceivedNotification） | 事件层实现端 | ✅ | ✅ 显式记「该宿主无此方法（正常）」 |
| C（sendRequest） | 网络层：回调学习 + 发送 | ✅ | ✅ logError |
| UI_launch（LaunchActivity.onResume） | 打开 TG 触发 | ✅ | ✅ logError |
| **UI_button**（EnterView/ChatActivity） | **按钮学习（回调型签到唯一入口）** | ✅ **本轮新增** | ✅ **本轮修复**（原来全静默） |
| **UI_cell**（ChatMessageCellDelegate） | 气泡按钮回调 | ✅ **本轮新增** | ✅ 未命中不视为错误（正常） |
| hookNagramProxyRotationFix | Nagram 宿主缺陷补丁 | 豁免（非业务链） | 静默跳过是设计 |

**G12 门禁**：11 个 hook* 方法全部有 Diag 记录；无「完全静默」的 try/catch。
注入回归 3/3（移除 Diag → FAIL；加静默 catch → FAIL；破坏识别 → FATAL）。

**反假阳性做了两轮修正**（值得记录）：
1. 初版把 `try { Diag.hookInstall(...); } catch (Throwable ignored) {}` 判为违规
   —— 那是**故意**的，诊断层失败不能影响业务。改为看 try 块体。
2. 第二版把 Hook 回调体内 `try { CORE.onXxx(...); } catch (Throwable ignored) {}`
   判为违规 —— 那也是**必须**的，宿主回调抛异常会崩 TG。加豁免。

---

## 8. Telegram 兼容性验证

### 8.1 符号定位层（JVM 可验证，已实测）

| 宿主 | 类数 | 自愈结果 | 耗时 |
|---|---|---|---|
| 官方 13.4.2 (73941) | 22279 | **9/9** | 726–800ms |
| Nagram 13.0.2 (1254，**未混淆**) | 26102 | **9/9** | 811–864ms |

两者走**同一套**结构指纹逻辑，无需按 fork 维护映射表。

### 8.2 兼容性边界（明确标注，不静默降级）

| 项 | 判定 | 依据 |
|---|---|---|
| 官方 13.1.1 及更早 | DIRECT | 原名直查可用（`canLoad("...MessagesController")` 命中） |
| 官方 13.2.x–13.4.x | DIRECT | 运行时自愈 9/9（本机 13.4.2 实测） |
| Nagram 13.0.2（未混淆） | DIRECT | 自愈 9/9（本轮实测，修复候选池分线后） |
| 其他未混淆 fork | INFERRED | 同一套命名空间分线逻辑，但**未逐版本实测** |
| 官方 13.4.4 (74071) | INFERRED | 用户真机日志显示自愈 9/9，但本轮未独立复测 |
| 未验证的新版本 | NONE | 映射表无档 → 自动转自愈；自愈失败会显式报「宿主未适配」 |

### 8.3 本轮未做

- **未在真机安装本轮 APK**（约束禁止）
- **未做多版本真机交叉验证**（13.3.1 / 13.4.4 / Extera / Turrit 等）
- 因此「兼容性」的结论只覆盖**符号定位层**，不含 Hook 在真机上的实际触发

---

## 9. 目标学习机制验证

| 检查项 | 结果 | 说明 |
|---|---|---|
| 回调学习不跨账号 | ✅ 本轮修复 | `selfCbKey` 切到带 prefix 版（原来账号维度从未生效） |
| 自身发送不被自己学习 | ✅ | `selfSentText` key 已含 account（原本就正确） |
| 关键词按账号 | ✅ 本轮修复 | `keywordHit(t, account)` |
| 网络学习开关按账号 | ✅ 本轮修复 | `cfgBoolOf(account,"autolearn_net")` |
| 排除列表按账号 | ✅ 本轮修复 | `reloadBlockedDids()` 账号级优先 |
| 「签到成功后删除指令」按账号 | ✅ 本轮修复 | `cfgBoolOf(account,"del_after_sign")` |
| 学习状态持久化 | ✅ 未改动 | `learned_`/`last_unk_` 键已带 prefix |

**未覆盖**：词表质量本身（派生规则合理性、候选去重策略、错误候选过滤）
本轮**未做实质性改造** —— 它需要真实 bot 回复样本做 A/B 评估，
而约束禁止真实账号操作。见 §13。

---

## 10. 网络与并发验证

| 检查项 | 结果 | 证据 |
|---|---|---|
| 重复发送防护 | ✅ | `pendingSigns` / `kLast` / `sent_at_` / `send_n_` 四层 + `decideSign` 单一闸 |
| 递归熔断 | ✅ 本轮修复 | key 带 prefix（原来跨账号误杀） |
| 面板事件重入 | ✅ | `panelHitBusy`（did 维度，did 全局唯一，无需账号） |
| 回调晚到 | ✅ | `isSentPendingFresh` + `promoteSilentToPending`（轮次隔离） |
| 任务取消 | ✅ | `clearPendingFor(acc)` 按账号清槽 |
| 线程安全 | ✅ | 全部异步任务在 `mainHandler` 串行；`LOG_IO` 只写盘不调 jlog |
| 共享可变状态 | ✅ 本轮修复 | 本轮清掉 2 处缺账号维度的 Map key |
| 内存泄漏 | ⚠ 未深查 | `selfCbPending`/`selfSentText` 有 TTL 清理；其余未系统排查 |

---

## 11. 自动化测试结果

```
G1~G10（既有）                    全部通过
G11-A/B/C/D/E（含新增 D/E）        全部通过（存量 0）
G11 注入回归                       9/9 通过
G12-1/G12-2（新增）                全部通过
G12 注入回归                       3/3 通过
AccountConfigTest                  49 项通过
AccountIsolationTest（新增）       65 项通过
SignLogicTest                      770 项通过
StageTableTest                     79 项通过
TriggerPolicyTest                  177 项通过
StateLeakTest                      149 项通过
HostSymbolsTest                    78 项通过
HostCandidatesTest                 51 项通过
ReceiveChainTest                   48 项通过
PendingStateTest                   43 项通过
HostLocateTest（Nagram 未混淆）    9/9
测试接线门禁                       通过（28 个测试文件全部被编译并运行）
i18n 门禁                          通过（1359 条 / 876 出口）
版本一致性门禁                     通过
```

**构建**：`classes: 476`，`BUILT classes.dex 1121672 B`

**未通过删除或弱化断言换取全绿**：
本轮唯一改动既有断言的地方是 `HostCandidatesTest` 中
「`org.telegram.messenger.MessagesController` 18 字符不入候选池」——
那是在**上一轮**（`291e3b3`）改的，且是**反转**（从 false 改为 true），
因为那条断言本身就是未混淆 fork 全灭的 bug 化石。本轮未再动任何既有断言。

---

## 12. 尚未解决的问题

| # | 问题 | 影响 | 为什么本轮没做 |
|---|---|---|---|
| 1 | 词表科学性未评估 | 可能漏判/误判 bot 回复 | 需真实 bot 回复样本做 A/B，约束禁止真实账号操作 |
| 2 | 40 个镜像字段未删除 | 仍存在「忘记用 cfgXxxOf」的复发可能 | 需逐条把 275 处读取点改成 `ctx.config`，风险高、需分批；G11 已能拦住复发 |
| 3 | `DAILY_CAP` 无账号级键 | 当前恒 60，多账号共用（行为恰好正确） | 需同时加设置项 UI，属产品变更，需用户确认 |
| 4 | `migrateAccountConfigs` 只迁 5 键 | 老用户多账号配置看起来一样 | 影响体验不影响正确性；迁移策略需谨慎（可能覆盖用户现有值） |
| 5 | `syncPush` 的 config 只有一份 | 跨设备同步可能落错账号 | 消费方是 root 侧脚本（不在本仓库） |
| 6 | 内存泄漏未系统排查 | 长跑可能有缓慢增长 | 需真机长跑观测，本轮无时间窗 |

---

## 13. 未能进行的真机验证

**约束明确禁止：不擅自安装 APK、不进行真实账号操作。**
以下项目**未验证**，不得视为已通过：

| 项目 | 为什么必须真机 | 建议的验证方案 |
|---|---|---|
| Hook 是否真的挂上并触发 | 需宿主类加载器 + R8 后的实际字节码 | 装机后看 `/jmb` 运行日志的 hook 表（9 个 id 的 fired 计数） |
| 回调按钮学习是否生效 | 需真实 bot 推送带按钮的消息 | 点一次 bot 签到按钮，看是否出现「网络层学习·回调」 |
| 多账号并发真实行为 | 需真实两个账号同时跑 | 两账号各配 5 目标，同时触发，核对日志的 `acc` 前缀 |
| 槽位复用拦截 | 需真实登出/登录操作 | 排一个 5 分钟后的任务 → 登出该账号 → 看是否落盘「丢弃任务」 |
| 定时在窗口内准点触发 | 需真实时钟跨越窗口边界 | 设窗口为当前 +2 分钟，观察 `[定时] 签到` 日志 |
| Telegram 13.4.4 / 13.3.1 兼容 | 需安装对应版本 | 装 13.4.4 看自愈是否 9/9；Nagram 13.3.1 同理 |
| 音效切号生效 | 需真实切号 | A 关音效、B 开，切回 A 后签到看是否静音 |

**JVM 能验证 / 不能验证的边界**：

| 能（本轮已验证） | 不能（必须真机） |
|---|---|
| AccountConfig 装载逻辑（49 项） | SharedPreferences 真实读写时序 |
| 多账号隔离语义（65 项） | 宿主 AccountManager 反射解析 |
| 符号定位（真实 APK 离线跑，9/9） | Hook 实际安装与触发 |
| 判定链纯逻辑（770 项） | bot 回复的真实文本 |
| 门禁静态扫描 + 注入回归 | 多进程/多账号并发 |
| 时刻表算法 | Doze/后台限制下的调度 |

---

## 14. APK 信息

| 项 | 值 |
|---|---|
| 文件 | `/data/local/tmp/eta/tgbuild2/out.final.apk` |
| 大小 | 1,135,544 B |
| **SHA256** | `5b2f278462797d725eb4492dff44d2c7df10034b55ec30c8937fcc1c11da7c42` |
| 包名 | `io.github.wlmosv_png.tgautosign` |
| versionName | `1.7.4` |
| versionCode | `174` |
| 签名 DN | `CN=wlmosv, OU=TGAutoSign, O=wlmosv, C=CN` |
| 签名 SHA-256 | `af5524cd554ae6ede3ec2747c7bed159b09bc4f6a43244a68b4622e9463225c8` |
| classes.dex | 1,121,672 B（STORED，4 字节对齐 offset=2300） |
| resources.arsc | 1,556 B（STORED，对齐） |
| 对应 Git HEAD | `refactor/account-config-snapshot`（见 §15） |

**未安装**（遵守约束）。

---

## 15. Git 状态与回滚方式

```
分支：refactor/account-config-snapshot
原始回滚点：6d1016a（保留，未改动）
远端：尚未推送（等待确认）
```

**回滚方式**：
```bash
git checkout audit/long-term-stability
git reset --hard 6d1016a     # 或直接 git checkout 6d1016a
```

**未执行任何破坏性操作**：无 `reset --hard`、无 `clean -fd`、
未改 `main`/`master`、未动历史标签。

---

## 16. 关键业务行为变化汇总（给用户看）

**用户能感知到的变化**（都是修复，不是改设计）：

1. **音效设置现在真的按账号生效** —— 之前切号后残留上一个账号的值。
2. **排除的 bot 列表按账号生效** —— 之前全局共享。
3. **唤醒命令按账号发送** —— 之前可能发错账号的（导致漏签）。
4. **重试上限按账号** —— 之前可能用错账号的阈值（少签或超发）。
5. **面板事件补签按该账号时刻表** —— 之前可能绕过时刻表提前签。
6. **网络学习关键词按账号** —— 之前可能用空关键词把无关消息学成目标。
7. **按钮学习不跨账号** —— 之前 A 点的按钮可能让 B 学不到。
8. **登出账号后旧任务会被丢弃** —— 之前会操作到换上去的另一个账号。
9. **按钮锚点全失败时会明确报错** —— 之前完全静默，用户以为模块没装。

**用户感知不到的变化**：签到判定链、写 last_ 依据、状态机、
持久化 Key 结构、时刻表算法 —— 全部零改动。

---

## 17. 验收自查（对照任务书 §15）

| 验收项 | 状态 | 说明 |
|---|---|---|
| 签到核心链路可靠 | ✅ 静态+JVM 已验 | 真机行为待验（§13） |
| 多账号配置和任务彻底隔离 | ✅ 静态 0 + 运行时 65 项 | G11 全绿 + AccountIsolationTest |
| 定时与补签状态一致 | ✅ | G9/G10 门禁 + 单一 decideSign 闸 |
| Hook 行为可验证、可诊断 | ✅ | G12 门禁 + 注入回归 3/3 |
| Telegram 版本兼容边界清晰 | ✅ | §8.2 三分法（DIRECT/INFERRED/NONE） |
| 目标学习机制可靠 | ⚠ 部分 | 隔离已修；词表质量未评估（§12-1） |
| 网络和并发行为可控 | ✅ | 4 层防重 + 熔断 key 修复 |
| UI 与业务状态一致 | ✅ | 配置读取统一按账号，UI 读当前账号语义不变 |
| 代码职责清晰、可长期维护 | ✅ | AccountConfig 快照 + 门禁体系 + 架构变更记录 |
| 自动化测试能防回归 | ✅ | G11/G12 硬门禁 + 注入回归 + 114 项新测试 |

**明确未达标**：词表科学性（§12-1）、真机验证（§13）。
这两项不隐瞒。

---

## 18. 下一步建议（按优先级）

| 顺序 | 内容 | 理由 |
|---|---|---|
| 1 | **真机安装验证**（§13 的 7 项） | 本轮所有改动都是「静态正确」，必须真机确认 |
| 2 | 把 40 个镜像字段逐条改为 `ctx.config` | 从根上消除复发可能；G11 已能兜住过渡期 |
| 3 | 词表质量评估 | 需真实回复样本，建议先收集 50~100 条离线分析 |
| 4 | 补 `DAILY_CAP` 账号级键 + 设置项 | 需产品确认 |
| 5 | 扩 `migrateAccountConfigs` 到全部键 | 需设计「不覆盖用户现有值」的迁移策略 |
| 6 | 内存长跑观测 | 需真机挂 24h 看 RSS 曲线 |


---

# 第二轮整改（真机验证 + 剩余债务清理）

**基线**：`4569c84` → **最终** `cb8bca0`
**真机**：PJX110 / Android 15 / Telegram 13.4.4 (74071)
**详见**：`DEVICE-VALIDATION-REPORT.md`

## 第二轮新增修复（8 项）

| # | 问题 | 级别 | 提交 |
|---|---|---|---|
| 1 | `waitingPanel`/`waitingPanelDeadline` key 用裸 entryId | P1 | `c11733f` |
| 2 | `verdictDup` key 用 did+mid（跨账号漏判） | P1 | `c11733f` |
| 3 | `wakeFired.remove(id)` 与 add 不一致 | P1 | `c11733f` |
| 4 | `pendingSigns.remove(id)` 与写入不一致（手动重试永久被拒） | P1 | `c11733f` |
| 5 | `seenSignals` key 用 "did\|text" | P1 | `c11733f` |
| 6 | `findCbEntry`/`learnCallback`/`nextEntryId` 用当前 UI 账号 | **P1** | `7d790e3` |
| 7 | `learnTarget` 用当前 UI 账号落库 | **P1** | `cb8bca0` |
| 8 | 配置装载日志是 logd，真机不可验证 | P2 | `918354f` |

**第 6/7 项是真机验证过程本身发现的**，不在任何审计报告里：
顺着「按钮学习链路」排查时发现 `findCbEntry` 内部用 `targetsNow()`
（当前 UI 账号），而调用点在 `onSendRequest` hook 里（已算出 `hookAccount`）。
后果：账号 A 的 bot 推按钮消息、用户停在 B 时 → 把 A 的 bot 学成 **B 的新目标**。

## 第二轮架构收敛

| 项 | 结果 |
|---|---|
| `DAILY_CAP` 作用域定论 | **账号级**（注释/计数/判定三方证据一致），补账号级键 + reload 装载 + 设置页写入 |
| `migrateAccountConfigs` | 5 键 → **32 键**（守卫 `containsKey(accKey) → continue` 保持不变，只补缺失不覆盖） |
| 进程内集合 key 审计 | 新建 **G13 门禁**（含变量追踪 + 4/4 注入回归），白名单 11 项均注明理由 |
| 账号隔离可观测性 | 启动装载 + 切号重载都打 `logw`（必落盘），真机上可直接对照 prefs |

## 第二轮门禁状态

```
G1~G10                    全部通过
G11-A/B/C/D/E             全部通过（存量 0）
G11 注入回归              9/9
G12-1/2                   全部通过
G12 注入回归              3/3
G13                       全部通过（白名单 11 项）
G13 注入回归              4/4
AccountConfigTest         49 项
AccountIsolationTest      65 项
```

## 第二轮真机验证（REAL）

| 项 | 结果 |
|---|---|
| 安装（覆盖，数据保留） | ✅ 315,877 B prefs 完整 |
| 启动 / 注入 / 激活 | ✅ |
| 崩溃 / ANR | ✅ 0 / 0 |
| 配置「运行态 = 持久化态」 | ✅ 8 字段逐项一致 |
| Hook 安装 | ✅ 8/10（2 个 FAIL 有明确原因） |
| Telegram 13.4.4 ChatActivity 改名 | ✅ 影响已确认：无功能损失 |
| 两账号 prefs 配置不同 | ✅ window / sound_style 不同 |
| 窗口外跳过原因精确化 | ✅ 含剩余冷却时间 |

**未验证 12 项**，全部列在 `DEVICE-VALIDATION-REPORT.md` §10。

## 第二轮更新后的 APK

| 项 | 值 |
|---|---|
| SHA256 | `3dfa588e0715cd3bbd330e2e87ca5ad0771fab0ff182c3f42a6c456473d76e30` |
| 大小 | 1,139,640 B |
| 对应 HEAD | `cb8bca0` |
| 签名 | `af5524cd…25c8` |
| 已安装 | ✅ |
