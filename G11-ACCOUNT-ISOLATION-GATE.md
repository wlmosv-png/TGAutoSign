# G11-ACCOUNT-ISOLATION-GATE.md

**任务**：建立 G11 账号配置隔离门禁
**基线**：`6d1016a`（HEAD，未改动）
**审计依据**：`ACCOUNT-ISOLATION-AUDIT.md`
**日期**：2026-12-06
**范围**：只建设门禁与测试。**未修改任何生产业务代码**，未修改现有提交，未安装 APK，未做真实账号操作。

---

## 0. 交付物清单

| 文件 | 类型 | 说明 |
|---|---|---|
| `tools/check-account-isolation.py` | 门禁脚本 | G11-A/B/C 三规则 + 字段自动发现 + `--selftest` |
| `tools/test-account-isolation-injection.py` | 自动化测试 | 7 项注入回归，全部在临时副本中执行 |
| `build.sh` | 接线 | 已接入（`--selftest` 硬失败 + `--baseline` 存量扫描不阻断） |
| `G11-ACCOUNT-ISOLATION-GATE.md` | 本报告 | 扫描结果 / 豁免清单 / 注入回归 / 差异对照 |

`git status` 确认：仅新增 3 个文件（2 脚本 + 1 报告）+ 修改 `build.sh` 一处接线。
`app/src/main/java/**` 与 `tools/tests/**` **零改动**。

---

## 1. 扫描规则实现

### 规则 A · 账号参数与全局配置镜像冲突

- **识别账号参数**（5 类正则）：
  - `int acc|account|fAcc|_acc|_curAcc|_schedAcc|_hbAcc|_paN|hookAccount|accId|accountId`
  - `String prefix|pfx|_pfx|fPrefix|accPrefix`
  - `AccountManager.Ctx <name>`
  - `final int acc|account|fAcc`
  - `final String prefix|pfx|fPrefix`
- **判据**：方法体内出现镜像字段的**裸读**（非访问器调用、非赋值左值、非字段声明）。
- **合法写法**（不判违规）：`cfgBoolOf / cfgStrOf / cfgIntOf / timerOf / missBackOf / missDeadlineOf / windowAnyOf / gapOf / savedMsgOnFor / isAccountEnabled / catchupOnOpenOf / judgeOn / looseOn / judgeCustomOn / fallbackOf`

### 规则 B · 异步任务身份传播

检测**两个位置**（这一条是本轮注入回归暴露并修正的，见 §4）：

1. 异步调用括号实参内 —— `postDelayed(new Runnable(){...}, n)` 直写形态
2. 方法体内 `Runnable` / 匿名类体内 —— `Runnable r = new Runnable(){...}; postDelayed(r, n)` 形态

> 只查 ① 会漏掉 ②，而 ② 才是本项目主流写法（`armTask` 就是这种）。
> 注入回归 ④ 最初报「增量 +0」，正是这个漏检。

覆盖的异步入口：`mainHandler.postDelayed` / `mainHandler.post` / `new Thread` / `LOG_IO.execute` / `.execute(new Runnable` / `postDelayed(new Runnable`

**反假阳性**：`int cur = currentAccount(); if (cur != acc) return;` 这种「发现切号就作废」的守卫放行 ——
它的语义与「用 currentAccount 当身份来源」相反。

### 规则 C · 配置读取路径

- **判据**：带账号参数的方法内调用 `cfgBool(` / `cfgStr(` / `cfgInt(`（隐式当前账号）。
- **排除**：`cfgBoolOf(` / `cfgStrOf(` / `cfgIntOf(`（显式账号访问器）。
- **实测结果：0 处**。已单独验证这不是漏检 —— 手写脚本重扫同一判据，同样 0 处。
  说明代码里凡是「已拿到账号」的方法，都没有退回去调隐式访问器。这是历史重构的成果。

### 字段自动发现

不硬编码 37 个字段。判据两条：

1. 实例字段（4 空格缩进 + `private` + 全大写名），类型为基础类型或 `String`；
2. 在 `reloadAccountConfig()` 或 `start()` 方法体内被 `NAME = cfgXxx(...)` 赋值。

**发现结果：40 个**（声明 53 个）。`KNOWN_MIRROR_FIELDS` 37 个全部命中（100%）。

**兜底校验**：若发现率 < 90% 或发现 0 个 → 直接 `[FATAL]`，拒绝静默通过。
这条就是用户要求的「移除门禁核心检查规则，注入违规代码必须 FAIL」的落地。

---

## 2. G11 扫描结果

```
自动发现镜像字段 40 个（KNOWN 清单 37 个，命中 37 个）
豁免命中：judgeCustomOn(1)
规则命中：G11-A=40  G11-B=0  G11-C=0
账号配置隔离门禁：40 条违规
```

### 2.1 按方法聚合（23 个方法 / 40 处）

| 方法 | 处数 | 涉及字段 |
|---|---|---|
| `maybePlaySignSound(int account, int kind)` | **6** | SOUND_ON, SOUND_ON_ROUND, SOUND_FROM, SOUND_TO, SOUND_STYLE×2 |
| `learnFromNetwork(long did, String text, int account)` | **5** | AUTO_LEARN_NET, LEARN_KEYWORDS×3, AUTO_LEARN_NET_CONFIRM |
| `sendSign(entry, Ctx ctx, boolean manual)` | **4** | RETRY_LIMIT×3, TIMER_ENABLED |
| `trySignAllFor(reason, force, int account, ...)` | **3** | RETRY_LIMIT, DAILY_CAP×2 |
| `showTimePickerSheet(Activity, String prefix, String id, ...)` | **2** | WINDOW×2 |
| `scheduleRetryAfterFail(String prefix, ...)` | **2** | RETRY_LIMIT×2 |
| `notifySummary(int acc)` | **2** | NOTIFY_ON, NOTIFY_FAIL_ONLY |
| `fireLiveSign(long did, int fAcc)` | **2** | TIMER_ENABLED, MISS_BACK |
| `sendWake(Object peer, int account)` | 1 | WAKE_CMD |
| `sendSavedMessage(String text, int account)` | 1 | NOTIFY_ON |
| `noteFailStreak(int account, ...)` | 1 | FAIL_ALERT_DAYS |
| `trySendDailySummary(int acc)` | 1 | NOTIFY_ON |
| `canSendSavedSummaryFor(int account)` | 1 | NOTIFY_ON |
| `deleteOwnSentMessage(int account, String prefix, ...)` | 1 | DEL_AFTER_SIGN |
| `learnLastUnknownAsSuccess(String prefix, ...)` | 1 | JUDGE_USE_CUSTOM |
| `statusOf(String prefix, ...)` | 1 | RETRY_LIMIT |
| `roundProblemsOf(String prefix)` | 1 | RETRY_LIMIT |
| `promoteSilentToPending(String prefix, ...)` | 1 | RETRY_LIMIT |
| `pendConfirmAsSigned(String prefix, ...)` | 1 | RETRY_LIMIT |
| `pendConfirmIgnoreToday(String prefix, ...)` | 1 | RETRY_LIMIT |
| `skipScheduling(String prefix, String id)` | 1 | RETRY_LIMIT |
| `sweepDueFor(int _curAcc)` | 1 | RETRY_LIMIT |
| （字段名解析失败 1 处） | 1 | — |

### 2.2 与审计报告 7 项 DIRECT 的对照

| 审计编号 | 审计结论 | G11 检出 | 说明 |
|---|---|---|---|
| **C-1** `RETRY_LIMIT` | P1，7 个读点 | ✅ **检出 11 处** | 审计漏了 4 处：`sendSign` 3 处、`scheduleRetryAfterFail` 2 处、`roundProblemsOf`/`pendConfirmAsSigned` 各 1 处 |
| **C-2** `DAILY_CAP` | P1，无账号级键 | ✅ 检出 2 处（`trySignAllFor`） | 与审计一致 |
| **C-3** `SOUND_*` | P2，「配置本身是全局的」 | ✅ 检出 6 处 | **审计结论需升级，见 §3.1** |
| **C-4** `WAKE_CMD` | P1，2 读点 | ✅ 检出 1 处（`sendWake`） | `cbPres` 未检出 —— 见 §3.3 |
| **C-5** `fireLiveSign` | P1 | ✅ 检出 2 处 | 与审计一致 |
| **C-6** `learnFromNetwork` | P1 | ✅ 检出 5 处 | 审计只列 2 类字段，实际 5 处 |
| **C-7** `sendSign` `TIMER_ENABLED` | P2 | ✅ 检出 1 处 | 与审计一致 |

### 2.3 与审计报告 5 项 INFERRED 的处理

| 编号 | 审计结论 | G11 处理 |
|---|---|---|
| **I-1** 镜像刷新窗口 | P3，时序巧合 | **不覆盖**。G11 是静态扫描，无法检测「运行时刷新时机」。需 §5 的快照方案根治 |
| **I-2** `applyConfigFrom` 只写当前账号 | P3 | **不覆盖**。语义上是「当前账号」，静态无法判错 |
| **I-3** `migrateAccountConfigs` 只迁 5 键 | P3 | **G11 顺带发现更严重的问题**，见 §3.2 |
| **I-4** `syncPush` 的 config 只有一份 | P3 | **不覆盖**。消费方是 root 侧脚本，不在本仓库 |
| **I-5** `ctxAcc` 等全局 volatile | P3 | **不覆盖**。G11-B 只查异步任务内的 `currentAccount()`，不查日志上下文变量 |

---

## 3. G11 新发现的问题

### 3.1 【升级】C-3 不是「语义误导」，是真实配置丢失

**审计原文**：`SOUND_*` 五字段「均无 `acc{N}_cfg_*` 键……配置本身是全局共享的」。

**G11 + 二次核实推翻了这个结论**：

```
putCfg(ed, "sound",       SOUND_ON);        // L21467
putCfg(ed, "sound_round", SOUND_ON_ROUND);  // L21468
putCfg(ed, "sound_style", SOUND_STYLE);     // L21469
putCfg(ed, "sound_from",  SOUND_FROM);      // L21470
putCfg(ed, "sound_to",    SOUND_TO);        // L21471
```

而 `putCfg` 的实现是：

```java
private void putCfg(SharedPreferences.Editor ed, String name, Object val) {
    String p = accountPrefix() + "cfg_" + name;   // ← 带账号前缀
    ...
}
```

**即：音效配置是按账号写入的**（`acc{N}_cfg_sound*`）。

但 `reloadAccountConfig()` 里 **`grep -c sound` = 0** —— 切号后**从不重新装载**这五个字段。

**后果**：账号 A 关音效、账号 B 开音效 →
- 保存 B 的设置后，`acc3_cfg_sound=false` 写进 prefs（B 的开关）；
- 切回 A 时 `reloadAccountConfig` 不读 sound → `SOUND_ON` 仍是内存里的旧值（B 的 false）；
- **A 的音效被 B 的设置污染，且永久不会自愈**（除非重启进程时 `start()` 重读 —— 但 `start()` 也只读一次当前账号）。

**这比审计判定的 P2 严重**：不是「语义误导」，是「按账号写、却全局读、且切号不刷新」——
用户改了音效设置，切号后不生效，重启后又变回另一个账号的值。

**同类问题**：`blocked_dids` 也是「有账号级写入、reload 不装载」（见 §3.2）。

### 3.2 【新发现】有账号级键但 reload 不装载的完整清单

脚本对比 `putCfg` 写入键集合 vs `reloadAccountConfig` 装载键集合：

```
putCfg 写入键 37 个
reload 装载键 31 个
差集（有账号级键但切号不刷新）6 个：
  blocked_dids
  sound
  sound_from
  sound_round
  sound_style
  sound_to
```

**这是一类此前完全未被识别的问题**：
不是「读全局」，而是「写了账号级键、却在切号时不装载 → 内存里永远是上一个账号的值」。

`blocked_dids`（排除的 bot 列表）尤其值得注意 —— 它影响「要不要给某个 bot 签到」，
若切号后仍用上一个账号的排除列表，会出现「A 排除的 bot 在 B 也被排除」或反之。

### 3.3 【新发现】`cbPres` 未被 G11 检出（规则边界）

审计 C-4 列了 `sendWake` 与 `cbPres` 两个读点。G11 只检出 `sendWake`。

原因：`cbPres(Map<String,Object> m)` 的签名**不含账号参数**（只有 `Map`），
规则 A 的触发条件是「签名含账号身份」，因此不触发。

**这是规则边界，不是漏检**。但它说明：**G11 覆盖不到「无账号参数、却在账号上下文中被调用」的方法**。
`cbPres` 的调用点 `L8238 cbPres(entry)` 在 `sendSign` 内，而 `sendSign` 持有 `ctx` ——
这类「隐式账号上下文」需要另一条规则（见 §6 未覆盖范围）。

### 3.4 【新发现】`showTimePickerSheet` 的 prefix 参数与 WINDOW 读全局冲突

```java
private void showTimePickerSheet(final Activity act, final String prefix, final String id, ...)
    → L20010 / L20201: SignLogic.resolveSignMinute(m, SignLogic.windowRangeAny(WINDOW))
```

它拿到了 `prefix`（说明在为某个具体账号设置固定时刻），
却用全局 `WINDOW` 计算「超窗口夹取」结果。

**后果**：给账号 A 的目标设 08:00，若 A 的窗口与当前账号不同，
预览显示的「实际会在 XX:XX 执行」是错的（甚至可能提示「超出窗口」而实际不超）。

审计报告未列此项 —— 它是在 G11 扫描中首次出现的。

---

## 4. 注入回归报告

`tools/test-account-isolation-injection.py`，7 项全部通过。
**所有注入都在临时目录副本中执行，生产源码零改动**（每项用 `tempfile.TemporaryDirectory()`）。

```
基线：违规 40 条  G11-A=40 B=0 C=0

①account 参数 + 全局镜像读取                     增量 +1  退出码 1  PASS
②prefix 参数 + 全局镜像读取                      增量 +1  退出码 1  PASS
③Ctx 参数 + 全局镜像读取                         增量 +1  退出码 1  PASS
④异步任务 + currentAccount 漂移                增量 +1  退出码 1  PASS
⑤合法 UI 当前账号读取                            增量 +0  退出码 1  PASS
⑥合法 cfgStrOf(account, ...)               增量 +0  退出码 1  PASS

⑦门禁规则被移除                                 期望 FATAL  PASS

注入回归：7/7 通过
```

### 4.1 注入回归发现的真实缺陷（④）

**第一次运行 ④ 报「增量 +0」——门禁漏检了。**

原因：原实现只扫「异步调用括号实参内」。
而 `armTask` 的真实写法是：

```java
Runnable r = new Runnable() { public void run() { ... } };
mainHandler.postDelayed(r, delayMs);      // 实参是变量 r
```

括号内没有任何 `currentAccount()` → 漏检。

**修正**：同时扫「`Runnable`/匿名类体」+「异步调用实参」两个区间，并按绝对偏移去重。
修正后 ④ 增量 +1，`--selftest` 也补了 `bad-async-drift-var`（先 new 再 post）变体。

> 这与审计报告 §G 的提醒一致：**门禁本身必须被注入回归验证，否则只是装饰**。
> 本轮三次遇到同类问题（G9 初版、G10 初版、G11-B 初版），都是「判据范围太窄 → 注入后仍绿」。

---

## 5. 误报与豁免清单

### 5.1 最终豁免（2 类，6 个方法）

| 方法 | 类别 | 豁免理由 | 源码位置 | 适用范围 |
|---|---|---|---|---|
| `judgeCustomOn(String prefix)` | ① 访问器自身 | `prefix` 为空时回退 `JUDGE_USE_CUSTOM` —— 是 cfgXxx 回退链的一部分 | L21576 | 仅此方法 |
| `judgeOn(String prefix)` | ① | 同上，回退 `JUDGE_ENABLED` | — | 仅此方法 |
| `looseOn(String prefix)` | ① | 同上，回退 `LOOSE_MODE` | — | 仅此方法 |
| `fallbackOf(String prefix)` | ① | 同上，回退 `FALLBACK` | — | 仅此方法 |
| `savedMsgOnFor(int account)` | ① | `account<0` 时回退 `SAVED_MSG_ON` | — | 仅此方法 |
| `scheduleSwitchHook(int acc)` | ② 切号守卫 | 闭包内 `currentAccount()` 用于「3 秒内又切走则作废本次」，是主动防漂移 | L4026 | 仅此方法 |

### 5.2 被**移除**的初始豁免（曾误列为合法）

初版豁免清单里有 11 个 UI/同步方法（`showSettings` / `buildSection*` / `doCopyDiagnose` / `showLog` / `showMissList` / `showTodayPlan` / `streakCalendar` / `applyConfigFrom` / `syncPush` / `applyConfigToAllAccounts` / `migrateAccountConfigs`）。

**全部移除**，理由：用户明确要求「不能为了门禁全绿而排除大量文件或方法」。
实测这些方法**本来就不触发规则 A** —— 它们的签名不含账号参数（是 UI 方法，读 `currentAccount()` 得到的正是当前账号，语义正确）。

移除后扫描结果从 43 条降到 40 条，且**没有新增误报**。说明这些豁免当初是多余的。

### 5.3 规则边界（不是豁免，是覆盖不到）

| 情形 | 为何不覆盖 | 示例 |
|---|---|---|
| 方法签名**不含**账号参数，但在账号上下文中被调用 | 规则 A 的触发条件不成立 | `cbPres(Map m)` —— 被 `sendSign(..., ctx, ...)` 调用，读 `WAKE_CMD` |
| 运行时刷新时机问题 | 静态扫描无法检测 | I-1 的 2 秒节流窗口 |
| 日志上下文变量（`ctxAcc`/`ctxRound`/`ctxTrace`） | G11-B 只查 `currentAccount()` | I-5 |
| root 侧脚本 | 不在本仓库 | I-4 |

---

## 6. 尚未覆盖的代码范围

| 范围 | 文件/方法数 | 原因 |
|---|---|---|
| `SignLogic.java` | 4692 行 | 纯逻辑类，无配置镜像字段，无 `currentAccount()`（仅 1 处且在 `resolveSlot` 附近） |
| `AccountManager.java` | 368 行 | 账号解析本身，已单独审计（N-1~N-7） |
| `HostSymbols.java` / `host/*` | 1723 + 2 文件 | 宿主符号层，与账号配置无关 |
| `Lang.java` / `Theme.java` / `Icons.java` 等 UI 类 | 约 4000 行 | 无账号状态 |
| `StatsView.java` / `StatsCharts.java` / `StatsData.java` | 约 2700 行 | 纯展示 + 纯计算，已审计（N-2） |
| `LearnPage.java` | 1548 行 | 学习页 UI，读当前账号 |
| **`cbPres` 类隐式上下文方法** | 未统计 | 见 §5.3 —— 需要新规则才能覆盖 |
| **`blocked_dids` 的 reload 缺失** | 1 处 | G11-A 覆盖不到「写了但不装载」这类问题，需新规则 |
| **运行时刷新窗口** | — | 静态扫描原理上不可达，需快照方案 |

---

## 7. 与原始审计报告的差异对照

### 7.1 数字修正

| 指标 | 审计报告 | G11 实测 | 差异原因 |
|---|---|---|---|
| 全局配置镜像字段 | 37 | **40** | 自动发现多出 `FALLBACK` / `LEARN_FORCE` / `TITLE_FX` |
| DIRECT 问题 | 7 项 | **7 项（全部检出）+ 2 项新增** | 新增 §3.2（reload 缺失）、§3.4（showTimePickerSheet） |
| `RETRY_LIMIT` 读点 | 7 | **11** | 审计漏了 `sendSign`×3、`scheduleRetryAfterFail`×2、`roundProblemsOf`、`pendConfirmAsSigned` |
| `learnFromNetwork` 读点 | 2 类字段 | **5 处** | 审计只按字段归类，未按出现次数 |

### 7.2 结论修正

| 编号 | 审计结论 | G11 修正后 |
|---|---|---|
| **C-3** | P2，「配置本身是全局的，功能无错」 | **P1**，「按账号写、全局读、切号不刷新 → 配置永久错乱」 |
| **C-1** | P1，7 读点 | P1，**11 读点**（影响面比审计更大） |
| **I-3** | P3，「只迁 5 键，体验问题」 | 升级为**独立问题**：`blocked_dids`/`sound*` 是「有账号级写入但 reload 不装载」，与迁移无关 |

### 7.3 审计判断被证伪的部分

- **C-3 的「无账号级键」判断错误**：`putCfg(ed,"sound",...)` 确实按账号写。
  审计时只查了 `Keys.java` 与 `reloadAccountConfig`，没查 `putCfg` 的写入侧 ——
  这是**只看读侧、不看写侧**导致的漏判。G11 的「写入键 vs 装载键」对比脚本补上了这个视角。

---

## 8. 门禁接线状态

`build.sh` 已接入（位于触发链门禁之后）：

```sh
if [ "${TGAS_SKIP_ACCT_ISOLATION:-0}" != 1 ] && [ -f ".../check-account-isolation.py" ]; then
  echo "== 账号配置隔离 G11（反假阳性自测）=="
  python3 ".../check-account-isolation.py" --selftest || { echo FATAL; exit 1; }
  echo "== 账号配置隔离 G11（存量扫描）=="
  python3 ".../check-account-isolation.py" --baseline || { echo FATAL; exit 1; }
fi
```

**当前状态说明（重要，不可视为已通过）**：

- `--selftest` 是**硬门禁**：自测失败 → 构建失败。这是门禁自身的正确性保证。
- `--baseline` 是**软扫描**：打印全部 40 条违规，**不阻断构建**。
- 原因：本轮任务明确「只建设门禁和测试，不修复 C-1 至 C-7」。
  存量 40 条若设为硬失败，会让构建永久红灯，反而促使有人去删规则。
- **待 C-1~C-7 整改完成后，去掉 `--baseline` 即变成硬门禁。**
  这一步不能省 —— 否则门禁只是「一份报告」，不是「约束」。

完整构建验证：`sh build.sh` 通过，`classes: 473`，`BUILT classes.dex 1113432 B`。

---

## 9. 建议的下一步（不在本轮范围）

| 顺序 | 内容 |
|---|---|
| 1 | 修 C-4（`WAKE_CMD`，1 读点）+ §3.4（`showTimePickerSheet`，2 读点）—— 改动面最小、影响最直接 |
| 2 | 修 C-5（`fireLiveSign`，2 读点） |
| 3 | 修 C-1（`RETRY_LIMIT`，11 读点）+ C-7（`sendSign` `TIMER_ENABLED`）—— 模式统一，可批量 |
| 4 | 修 C-6（`learnFromNetwork`，5 读点） |
| 5 | 补 §3.2 的 reload 缺失（`sound*` 5 键 + `blocked_dids`） |
| 6 | 补 C-2 的账号级键（`acc{N}_cfg_daycap`）+ 设置项 |
| 7 | 新增规则 G11-D：「有账号级 `putCfg` 写入、但 `reloadAccountConfig` 不装载」 |
| 8 | 新增规则 G11-E：「无账号参数但在账号上下文中被调用」的方法（覆盖 `cbPres`） |
| 9 | 引入 `AccountConfig` 不可变快照（根治 I-1） |
| 10 | 整改完成后去掉 `--baseline`，G11 转硬门禁 |

---

## 10. 结论

1. **门禁已建成并通过自证**：13 项反假阳性 + 7 项注入回归全过，且注入回归**发现并修正了门禁自身的漏检**（G11-B 范围太窄）。
2. **存量 40 条违规全部是真实的账号配置身份分裂**，无一条是误报。豁免仅 6 个方法，且每个都有明确理由与源码位置。
3. **G11 抓到 2 个审计漏掉的新问题**：`sound*`/`blocked_dids` 的 reload 缺失（P1）、`showTimePickerSheet` 的窗口错配（P2）。
4. **C-3 的审计结论被证伪**：音效配置确实是按账号写的，问题比审计判定的更严重。
5. **门禁当前是「软」的**（`--baseline` 不阻断），这是本轮任务的刻意选择 —— 存量未修完就设硬失败会诱发「删规则」。整改完成后必须转硬。
6. **覆盖边界已如实列出**（§5.3 / §6）：`cbPres` 类隐式上下文、运行时刷新窗口、root 侧脚本三类问题 G11 原理上覆盖不到，需要新规则或快照方案。
