# ARCHITECTURE-CHANGELOG.md

本文件记录 TGAutoSign 的重要架构决策、模块职责变化与未来维护约束。
只记「为什么这么设计」和「后来者不能踩的坑」，不记普通 Bug 修复。

---

## 2026-12-06 · 账号配置快照体系（AccountConfig）

### 决策：引入不可变 `AccountConfig`，配置随任务一起流动

**背景**

项目里有 40 个「全局配置镜像字段」（`WINDOW` / `TIMER_ENABLED` /
`RETRY_LIMIT` / `WAKE_CMD` / `SOUND_*` …）。它们的值 = 最后一次
`reloadAccountConfig()` 时那个账号的配置，而该函数**全文件只有 1 个调用点**
（`syncAccount()` 的切号分支内，还有 2 秒节流）。

于是反复出现同一类缺陷：某方法**已经拿到账号身份**
（签名带 `account` / `prefix` / `Ctx`），却去读镜像字段 → 读到另一个账号的配置。
审计确认 7 项 DIRECT，G11 门禁扫出 **40 处**。

**决策内容**

1. 新增 `AccountConfig`（不可变值对象）：
   - 构造时一次性从 prefs 读全（`AccountConfig.load(Reader, account)`）
   - 所有字段 `final`
   - 键名规则与 `cfgBool/cfgStr/cfgInt` **完全一致**
     （`acc{N}_cfg_*` → `jmb_*` → 代码默认）——
     保证迁移期新旧两条路径读到同一份值
   - 提供 `scheduleFingerprint()`：只含影响排期的字段
2. `AccountManager.Ctx` 新增**可空** `config` 字段：
   - `ctxOf(acc, reason)` / `capture(reason)` 旧签名**不绑配置** → 零回归
   - 新增 `ctxOfWithConfig()` / `captureWithConfig()` 供必须绑定的路径

**为什么 `config` 可空而不是必填**

全项目 `ctxOf` 有 10+ 调用点、`capture` 若干处，一次性改成必填会牵连
`sendSign` / `armTask` / `trySignAllFor` 等核心路径。可空 + 渐进迁移是刻意选择：
先让字段存在，逐条路径切换，最后再考虑必填。

**本轮实际做到哪一步**

- 40 处读取点**全部改为按账号读取**（`cfgXxxOf(acc, ...)`），而不是全部改读快照
  —— 因为改读快照需要每处都拿到 Ctx，一次性改动风险过高
- 快照机制已就位并通过 114 项测试，后续可逐条把 `cfgXxxOf` 换成 `ctx.config`

### 约束（后来者必须遵守）

1. **镜像字段只允许 UI 设置页读**。
   任何签名带 `account` / `prefix` / `Ctx` 的方法**不得裸读**这 40 个字段。
   由 G11-A 强制。
2. **新增账号级配置必须三件套齐全**：
   - `putCfg(ed, "<name>", value)` 写入
   - `reloadAccountConfig()` 里 `X = cfgXxx("<name>", def)` 装载
   - 读取处用 `cfgXxxOf(acc, "<name>", def)`
   缺任何一环都会被 G11-D 或 G11-A 拦下。
3. **异步任务不得用 `currentAccount()` 当身份来源**。
   必须用创建时捕获的 `Ctx` 或 `final int`。由 G11-B 强制。
   （唯一例外：`scheduleSwitchHook` 用它做「切号就作废」的守卫，
   语义与「当身份来源」相反，已在豁免表注明。）

---

## 2026-12-06 · 门禁体系扩展（G11-D/E + G12）

### G11-D：账号级配置「写了但 reload 不装载」

**为什么加**：SOUND 五键事故 —— 设置页 `putCfg(ed,"sound",...)` 写
`acc{N}_cfg_sound`（确实按账号），但 `reloadAccountConfig` 里 `grep -c sound = 0`
→ 切号后内存残留上一个账号的值，且永久不自愈。

**判据**：`putCfg` 写入键集合 vs `reloadAccountConfig` 装载键集合，差集即违规。
**白名单 `EXEMPT_UNLOADED` 只 6 项**，每项注明理由（多为「按需现读、无内存镜像」）。

### G11-E：无账号参数但只在账号上下文被调用的方法

**为什么加**：审计 C-4 漏了 `cbPres(Map)` —— 签名无账号参数 → G11-A 不触发，
但它在 `sendSign(entry, Ctx ctx, ...)` 内被调用并读 `WAKE_CMD`。

**判据（保守，只报高置信度）**：
- 签名不含账号参数
- 方法体读镜像字段
- **所有**调用点都在带账号参数的方法里
- 方法名不含 UI 前缀（`show*`/`build*`/`notify*`/`send*` 等读当前账号合理）

**首次运行就抓到真 Bug**：`keywordHit(String t)` —— 唯一调用方
`learnFromNetwork(…, int account)` 带账号，它却读全局 `LEARN_KEYWORDS`。
A 配关键词、B 留空 → 停在 B 为 A 学习 → 用 B 的空关键词（全收）→ 污染目标列表。

### G12：Hook 可见性

**为什么加**：`hookBotButtonEnterView` 三个候选类全用 `catch (Throwable ignored) {}`
吞掉，全失败时**一点痕迹都没有**：无 Diag 记录、无日志、`/jmb` 自检面板里
这条链根本不出现（不是 FAIL，是「不存在」）。真机 13.4.2 上 ChatActivity 被改名
→ 全 ClassNotFound → 用户「点 bot 按钮没反应，模块像没装」。
而按钮学习是回调按钮型签到的**唯一学习入口**。

**规则**：
- G12-1 每个 `hook*` 方法必须有 `Diag.hookInstall`/`hookTarget`
- G12-2 禁止「try 块无 Diag 无日志 + catch 空」的完全静默

**两类合法豁免（必须记住，否则会误改）**：
1. `try { Diag.hookInstall(...); } catch (Throwable ignored) {}`
   —— **故意**的：诊断层自身失败绝不能影响业务。
2. Hook **回调体内** `try { CORE.onXxx(...); } catch (Throwable ignored) {}`
   —— **必须**的：宿主回调抛未捕获异常会直接崩 Telegram。
   宁可本模块这一条不生效，也绝不拖垮宿主。

---

## 2026-12-06 · 后台任务的账号身份校验

### 决策：`armTask` 执行前校验槽位身份，防「槽位复用」

**背景**

`armTask` 在创建时用 `Ctx` 钉死账号索引，这解决了「切号漂移」。
但它**没校验**执行时该槽位是否仍然有效、身份是否未变。

两个场景：
1. 20:00 排 20:30 的任务，20:10 用户登出该账号 → 任务照常执行 →
   用已失效索引调 `getMessagesController(acc)` → null 或错误实例。
2. 更严重：登出 A 后**在同一索引**登录 B（TG 账号槽位是固定数组）→
   旧任务带着 A 的配置快照去操作 B 的账号 → 真实串号路径。

**决策**

- 新增 `isSlotStillValid(acc)`：槽位仍在 `accountSlots()` 里
- 新增 `isSlotIdentityIntact(acc, expectSelfId)`：槽位在 + 当前 selfId 与排任务时一致
- `armTask` 排任务时记 `selfId`，Runnable 开头校验；失效则丢弃 + 落盘 WARN

**保守处理（重要）**：
- `expectSelfId <= 0`（排任务时没取到）→ 退化为只校验槽位存在，不误杀
- 执行时取不到 selfId → 放行（宁可漏拦也不误杀正常任务）

---

## 2026-12-06 · 共享状态键必须带账号维度

### 约束：进程内所有「按目标」的 Map/Set，key 必须含账号前缀

**本轮修的两处**：

1. `signEnterAt` / `signEnterCount`（sendSign 递归熔断）
   原用裸 `id` 做 key，而 `id` 形如 `"<did>_1"` —— **不同账号可以相同**。
   - A 在 3 秒内进 5 次 → B 的同一目标被**误熔断**
   - A、B 交替各 2~3 次 → 计数被分摊 → **真环没被拦住**

2. `selfCbPending`（模块自身回调登记）
   代码里有两个 `selfCbKey` 版本，带 prefix 的那个注释写明「2026-10-16 加账号维度」，
   但 **mark/consume 两个调用点都用的无 prefix 版** → 那次修复**从未生效**（死代码）。
   后果：A 点的按钮登记项会被 B 的 consume 消费掉 → B 的同类按钮被误判成
   「模块自己发的」→ 不学习 → 该 bot 加不进 B 的目标。

**教训**：「加了一个正确的新函数但没切调用点」= 修复等于没做。
新增/替换函数后必须 grep 所有调用点。

**判断方法**：凡是 `Map<String, ...>` 或 `Set<String>` 存「目标 id」的，
问一句「这个 id 在多账号下唯一吗？」——`id` 由 `did + "_" + n` 组成，
did 是 bot 的 dialogId，**同一个 bot 在两个账号都加过就是相同 id**。

---

## 维护约束总表（后来者必读）

| # | 约束 | 强制手段 |
|---|---|---|
| 1 | 带账号参数的方法不得裸读 40 个镜像字段 | G11-A（硬门禁） |
| 2 | 异步任务不得用 `currentAccount()` 当身份 | G11-B |
| 3 | 带账号参数的方法不得调隐式 `cfgXxx(` | G11-C |
| 4 | 新增账号级配置必须「写+装载+按账号读」三件套 | G11-D |
| 5 | 无账号参数但只在账号上下文被调用的方法不得读镜像 | G11-E |
| 6 | 每个 `hook*` 方法必须有 Diag 记录 | G12-1 |
| 7 | 禁止完全静默的 try/catch（两类豁免见上文） | G12-2 |
| 8 | 定时关时不生成/不读取时刻表 | G10 |
| 9 | 定时调度必须遍历全部账号 | G9 |
| 10 | 写 `last_` 必须有 bot 回复依据 | check-last-write |
| 11 | 进程内「按目标」的 Map/Set key 必须含账号前缀 | **人工审查**（无门禁） |
| 12 | 新增/替换函数后必须 grep 所有调用点 | **人工审查**（无门禁） |

**第 11、12 条没有门禁**，是本轮发现的真实缺陷来源（§共享状态键）。
后续可考虑加 G13（进程内 Map/Set 的 key 构造检查），但静态分析难度较高，
本轮未做。

---

## 门禁清单（截至本轮）

| 门禁 | 文件 | 覆盖 |
|---|---|---|
| G1~G8 | `check-trigger-policy.py` | 触发链是否被静默吞掉 |
| G9 | 同上 | 定时调度必须遍历全部账号 |
| G10 | 同上 | 时刻表生成/读取必须有 timer 守门 |
| G11-A~E | `check-account-isolation.py` | 账号配置隔离（5 条规则） |
| G12-1/2 | `check-hook-visibility.py` | Hook 可见性 |
| — | `check-last-write.py` | 写 `last_` 的依据 |
| — | `check-tests-wired.py` | 测试必须被编译并运行 |
| — | `check-ui-i18n.py` | UI 文案翻译 |
| — | `check-versions.py` | 版本一致性 |
| — | `check-wiring.py` | 孤儿方法/菜单派发 |

**每个新门禁都必须配注入回归**（`test-*-injection.py`）。
本轮三次遇到「门禁判据太窄 → 注入后仍绿」（G9 初版、G10 初版、G11-B 初版），
所以这条不是形式要求。

---

## 未完成事项（明确的架构债）

| # | 债 | 为什么留着 |
|---|---|---|
| 1 | 40 个镜像字段未删除 | 需逐条把 275 处读取点改成 `ctx.config`，风险高需分批；G11 已能拦住复发 |
| 2 | `DAILY_CAP` 无账号级键 | 需同时加设置项 UI，属产品变更 |
| 3 | `migrateAccountConfigs` 只迁 5 键 | 需设计「不覆盖用户现有值」的迁移策略 |
| 4 | 进程内 Map/Set key 无门禁（约束 11） | 静态分析难度高 |
| 5 | 词表科学性未评估 | 需真实 bot 回复样本做 A/B |

---

## 2026-12-06 第二轮 · 真机验证驱动的收敛

### 新增门禁 G13：进程内集合 key 必须含账号维度

**为什么加**：两轮共发现 6 处「进程内 Map/Set 的 key 不含账号」，
全是同一模式：`id` 形如 `"<did>_1"`，而**同一个 bot 在两个账号都加过目标就是相同 id**。

| 集合 | 事故 |
|---|---|
| `signEnterAt`/`signEnterCount` | 递归熔断跨账号误杀 |
| `selfCbPending` | 账号维度修复从未生效（死代码，调用点没切） |
| `wakeFired` | 同 bot 跨账号互相挡住前置命令 |
| `seenSignals` | 同 bot 跨账号去重失效 |
| `waitingPanel` | A 的等待条目被 B 覆盖 → A 永远等不到面板 |
| `pendingSigns` | remove 用裸 id，写入用 prefix+id → 条目永不释放 → **手动重试永久被拒** |

**判据三层**（每层都被误报逼出来）：
1. 直接看实参是否含 `prefix`/`account` 等标识
2. 简单标识符 → 向前找最近赋值，递归判（最多 3 层）
3. 方法调用 → **只放行已知带账号语义的函数**（`selfCbKey`/`accountPrefix`/…），
   `entryId()` 这类返回裸 id 的**不放行**

第 3 层是关键：初版把所有方法调用都放行，导致 `wakeFired.add(id)`
（id 来自 `entryId(entry)`）漏检 —— 注入回归 ① 报「增量 +0」才发现。

### 教训：`add` 与 `remove` 必须同步改

修 `wakeFired` 时只改了 `add(prefix + id)`，`remove(id)` 留在原处 ——
条目永远删不掉。同一问题在 `pendingSigns` 上也存在。

**约束**：改任何集合的 key 构造时，必须 grep 该集合的**所有** `.add/.put/.contains/.get/.remove`。

### 教训：「加了一个正确的新函数但没切调用点」= 修复等于没做

`selfCbKey` 有带 prefix 的版本，注释写着「2026-10-16 加账号维度」，
但 mark/consume 两个调用点都用无 prefix 版 —— 那次修复从未生效。

**约束**：新增/替换函数后必须 grep 所有调用点，确认真的切过去了。

### 可观测性：账号隔离必须能在真机上验证

真机验证账号隔离时卡住：`reloadAccountConfig` 的摘要用 `logd`（不落盘），
`start()` 完全不打摘要 → 无法从日志确认「读到了哪个账号的哪份配置」。

修：两处都打 `logw`（必落盘），格式统一：
```
[配置] 启动装载: acc0 window=06:35-19:37 timer=false gap=0 ...
```

**约束**：任何「账号身份」相关的状态变更，日志必须是 `logw` 及以上。
`logd` 在真机上等于不存在。

### 目标查询必须显式传账号

`targetsNow()` 无参版本内部读 `accountPrefix()`（当前 UI 账号）。
而 `findCbEntry` / `findTextEntry` / `nextEntryId` / `learnCallback` / `learnTarget`
的调用点里有多个在**带账号**的 hook 回调里 —— 于是「查目标用 B、判状态用 A」。

**约束**：任何 `targetsNow()` / `findXxxEntry()` / `nextEntryId()` 的新调用点，
先问「这里是在当前 UI 账号上下文，还是已绑定的任务账号上下文？」
后者必须用带 `account` 参数的重载。

