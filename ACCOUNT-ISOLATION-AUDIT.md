# ACCOUNT-ISOLATION-AUDIT.md

**项目**：TGAutoSign（Xposed 模块）
**审计基线**：commit `6d1016a`（fix(定时): 定时关却仍生成/读到签到时间）
**审计日期**：2026-12-06
**审计性质**：只读审计。未修改任何生产代码，未安装 APK，未进行真实账号操作。
**工作区状态**：干净（`git status --porcelain` 无输出），HEAD 与远端 `audit/long-term-stability` 一致。

---

## 0. 审计规模

| 指标 | 数值 | 取证方式 |
|---|---|---|
| 审计源码文件 | 36 个 `.java` | `find app/src/main/java -name '*.java' \| wc -l` |
| 审计代码行数 | 50,573 行 | `find ... -exec cat {} + \| wc -l` |
| 其中 `TGAutoSignCore.java` | 28,892 行（57%） | `wc -l` |
| 全局配置镜像字段 | **37 个** | 脚本扫描 + 人工核对 |
| 配置字段读取点 | **275 处 / 66 个方法** | `/tmp/audit1.py`、`/tmp/audit2.py` |
| `currentAccount()` 调用 | **160 处**（Core 154 + AccountManager 2 + SignLogic 1 + 其他 3） | `grep -o` |
| `accountPrefix(...)` 调用 | **173 处** | `grep -o` |
| 异步任务入口 | **72 处**（`postDelayed` 34 + `post` 27 + `new Thread` 6 + `LOG_IO.execute` 5） | `grep` |
| 持久化 Key 构造点 | `Keys.java` 全文 + Core 内 12 处内联 | 人工通读 |
| 现有单元测试 | 26 个测试文件 | `ls tools/tests/*.java` |
| **账号隔离专项测试** | **0 个** | `ls tools/tests/ \| grep -iE "account\|isolation\|prefix"` → 无输出 |
| 已确认问题（DIRECT） | **7 项** | 见 §C |
| 潜在风险（INFERRED） | **5 项** | 见 §C |
| 已验证无问题（NONE） | **7 项** | 见 §C |

> 关键前提：**现有测试全部通过（770+177+149+79+51+…）不能证明账号隔离正确** ——
> 26 个测试文件里没有一个专门验证「账号 A 的配置/状态不会泄漏到账号 B」。
> 唯一沾边的是 `SignLogicTest` 里 25 条 `clampAccount/resolveSlot/plausibleAccountValue`
> 断言，它们只验证「账号索引解析」，不验证「配置与状态的账号归属」。

---

## A. 全局配置清单

### A.1 字段定义位置

全部集中在 `TGAutoSignCore.java` 第 280–360 行区间（实例字段，非 static）：

| 字段 | 定义行 | 默认值 | 账号级写入键 | 全局回退键 |
|---|---|---|---|---|
| `WINDOW` | 288 | `""` | `acc{N}_cfg_window` | `jmb_window` |
| `TIMER_ENABLED` | 289 | `false` | `acc{N}_cfg_timer` | `jmb_timer` |
| `MISS_BACK` | 341 | `false` | `acc{N}_cfg_missback` | `jmb_missback` |
| `MISS_DEADLINE` | 342 | `23*60` | `acc{N}_cfg_missdead` | `jmb_missdead` |
| `GAP_MIN` | 343 | `0` | `acc{N}_cfg_gap` | `jmb_gap` |
| `CATCHUP_ON_OPEN` | 337 | `true` | `acc{N}_cfg_catchup`（**未在 reloadAccountConfig 中重载**） | — |
| `SAVED_MSG_ON` | 约 316 | `true` | `acc{N}_cfg_*`（走 `savedMsgOnFor`） | — |
| `SOUND_ON` | 约 320 | `true` | 无账号级键 | `jmb_sound` |
| `SOUND_ON_ROUND` | 约 322 | `false` | 无 | — |
| `SOUND_STYLE` | 约 324 | `0` | 无 | — |
| `SOUND_FROM` / `SOUND_TO` | 约 326/327 | `480` / `1380` | 无 | — |
| `NOTIFY_ON` | 约 299 | `true` | 无 | `jmb_notify` |
| `NOTIFY_FAIL_ONLY` | 约 336 | `false` | 无 | `jmb_notify_fail_only` |
| `NOTIFY_ALL_ACCOUNTS` | 约 338 | `false` | 无 | `jmb_notify_all_acc` |
| `FAIL_ALERT_DAYS` | 339 | `3` | 无 | — |
| `LEARN_EXCLUDE` | 约 302 | `""` | `acc{N}_cfg_exclude` | `jmb_exclude` |
| `LEARN_KEYWORDS` | 约 303 | `""` | `acc{N}_cfg_keywords` | `jmb_keywords` |
| `RETRY_LIMIT` | 81 | `5` | `acc{N}_cfg_retry` | `jmb_retry` |
| `WAKE_CMD` | 287 | `""` | `acc{N}_cfg_wake_cmd` | `jmb_wake_cmd` |
| `DAILY_CAP` | 285 | `60` | 无账号级键 | — |
| `AUTO_LEARN` | 约 305 | `false` | `acc{N}_cfg_autolearn` | `jmb_autolearn` |
| `AUTO_LEARN_NET` | 约 306 | `true` | `acc{N}_cfg_autolearn_net` | `jmb_autolearn_net` |
| `AUTO_LEARN_NET_CONFIRM` | 约 307 | `true` | `acc{N}_cfg_autolearn_net_confirm` | — |
| `LEARN_SKIP_NAV` | 约 308 | `false` | `acc{N}_cfg_skip_nav` | — |
| `BUTTON_LEARN_CONFIRM` | 约 309 | `true` | `acc{N}_cfg_btn_confirm` | — |
| `DEL_AFTER_SIGN` | 约 310 | `false` | `acc{N}_cfg_del_after_sign` | — |
| `LOOSE_MODE` | 约 312 | `false` | `acc{N}_cfg_loose` | `jmb_loose` |
| `JUDGE_ENABLED` | 约 311 | `true` | `acc{N}_cfg_judge` | `jmb_judge` |
| `JUDGE_USE_CUSTOM` | 约 313 | `false` | `acc{N}_cfg_judge_custom` | `jmb_judge_custom` |
| `EXTERNAL_KIND` | 约 331 | `0` | 无 | `jmb_ext_kind` |
| `EXTERNAL_URL` | 约 333 | `""` | 无 | `jmb_ext_url` |
| `BACKUP_AUTO` | 334 | `false` | 无 | `jmb_backup_auto` |
| `BACKUP_KEEP` | 335 | `5` | 无 | `jmb_backup_keep` |
| `SORT_MODE` | 344 | `"unsigned"` | 无 | `jmb_sort` |
| `THEME_MODE` | 291 | `0` | `acc{N}_cfg_theme` | `jmb_theme` |
| `CAL_STYLE` | 292 | `0` | `acc{N}_cfg_cal_style` | — |

### A.2 刷新路径（关键）

`reloadAccountConfig()`（L2538）是**唯一的镜像刷新入口**，全文件只有 **1 个调用点**：

```
L3986  syncAccount() 内，且仅在 `if (cur != lastAccount)` 分支里
```

此外 `start()`（L2290–2310 区间）在进程启动时装载一次。

**结论**：镜像字段的值 = 「最后一次 reloadAccountConfig 或 start 时那个账号」的配置。
任何在「账号已切换、但 reload 还没跑」的窗口内读取镜像字段的代码，拿到的都是**上一个账号**的配置。

`syncAccount()` 自身还有 2 秒节流（L3917 `if (n0 - lastSyncMs < 2000L) return;`），
切号侦测分支不受节流限制，但**其它调用 syncAccount() 的路径会**。

---

## B. 账号身份传播图

```
                       ┌──────────────────────────────────────┐
                       │ 宿主 UserConfig.selectedAccount (int) │
                       └──────────────────┬───────────────────┘
                                          │ AccountManager.current()
                                          │  · activatedSlots() 逐槽位 getCurrentUser()!=null
                                          │  · SignLogic.resolveSlot(slots, raw) 归一化
                                          ▼
                     ┌────────────────────────────────────────┐
                     │ currentAccount()  —— 160 处调用         │
                     └───┬──────────────────┬─────────────┬───┘
                         │                  │             │
        ┌────────────────▼───┐   ┌──────────▼──────┐  ┌───▼──────────────┐
        │ accountPrefix(acc) │   │ 全局镜像字段     │  │ AccountManager   │
        │  → "acc{N}_"       │   │ 37 个（§A）      │  │ .Ctx(acc,prefix) │
        │  173 处            │   │ 仅在 reload 时刷 │  │ 只带账号，不带配置│
        └────────┬───────────┘   └────────┬─────────┘  └───┬──────────────┘
                 │                        │                │
    ┌────────────▼─────────────┐   ┌──────▼──────┐  ┌──────▼────────────┐
    │ 持久化层（Key 拼 prefix）│   │ 业务判定     │  │ 异步任务（armTask）│
    │ ✅ 已隔离                │   │ ⚠ 见 §C-1~4 │  │ ✅ 账号已钉死      │
    │ last_/retry_/sent_at_/   │   │ RETRY_LIMIT │  │ ❌ 但配置仍读镜像  │
    │ pendcfm_/timer_plan_/    │   │ DAILY_CAP   │  │   见 §C-1          │
    │ sign_days_/streak_ 全部  │   │ SOUND_*     │  └───────────────────┘
    │ 带 acc{N}_ 前缀          │   │ TIMER_ENABLED│
    └──────────────────────────┘   └─────────────┘
                 │
    ┌────────────▼─────────────┐
    │ 日志层 ctxAcc/ctxRound    │
    │ 单槽位 volatile，主线程串行│
    │ ✅ 无并发窗口（见 §C-N3） │
    └──────────────────────────┘
```

**核心结构缺陷**：`AccountManager.Ctx` 只携带 `account` 与 `prefix`，
**不携带配置快照**。所以「账号钉死了」只解决了「数据写到哪个分区」，
没解决「用哪份配置判定」。这是 §C-1~4 的共同根源。

---

## C. 全局变量与账号级状态冲突清单

### C.1 DIRECT — 已用源码与调用链直接证明

---

#### C-1 · `RETRY_LIMIT` 在账号已钉死的路径里读全局镜像

**严重度：P1**

- **文件行号**
  - 定义：`TGAutoSignCore.java:81`
  - 读点（参与业务判定，已逐行核实）：`8986`、`9219`、`9657`、`9909`、`17669`、`17988`、`19095`
- **真实调用链**
  ```
  armTask(acc)                     // L18992，Ctx 已钉死账号
    → sendSign(entry, ctx, ...)    // L8109 起，ctx.account 固定
      → promoteSilentToPending(prefix, id)   // L17661
        → L17669: prefs.getInt(kRetry(prefix,id),0) >= RETRY_LIMIT   ← 读全局
  sendSign(entry, ctx, manual)                 // L8109 起，ctx 已钉死
    → L8801: if (TIMER_ENABLED) { kickSchedule(); }   ← 读全局（应为 timerOf(ctx.account)）
  trySignAllFor(reason, force, account, ...)   // L8842，account 为参数
    → L8986: gate.retryExhausted = retries >= RETRY_LIMIT            ← 读全局
  statusOf(prefix, id, today)                  // L9876
    → L9909: if (retries >= RETRY_LIMIT) return "已放弃"              ← 读全局
  ```
- **触发条件**
  1. 账号 A 的重试上限设为 5（默认），账号 B 设为 2；
  2. 用户在设置页停在账号 B（`RETRY_LIMIT=2`），此时 `reloadAccountConfig()` 已把镜像刷成 2；
  3. 后台任务正在为账号 A 执行 `trySignAllFor(..., account=A, ...)`；
  4. 该路径读 `RETRY_LIMIT` → 拿到 **2**，而账号 A 的真实值是 **5**。
- **错误结果**
  - 账号 A 的目标在第 2 次重试就被判「今日重试已用尽」→ **提前放弃，少签**；
  - 或反向：账号 A 设 2、账号 B 设 5，A 的目标被允许重试 5 次 → **超发消息，风控风险**。
  - `statusOf` 的「已放弃」标签也会用错阈值，UI 与真实状态不一致。
- **是否构成真实 Bug**：**是**。判定用的阈值与目标所属账号不匹配，直接改变业务决策（是否继续重试）。
- **现有测试是否覆盖**：**否**。26 个测试文件中无账号隔离测试。

---

#### C-2 · `DAILY_CAP` 完全没有账号级键

**严重度：P1**

- **文件行号**：定义 `285`；读点 `9015`、`9016`
- **调用链**
  ```
  trySignAllFor(reason, force, account, skipSigned)   // L8842
    → L9015: if (!force && dailyUsed(account) >= DAILY_CAP)          ← 读全局
      注意：dailyUsed(account) 是**按账号**的（L14151 用 acc{N}_daycap_n）
            但 DAILY_CAP 是**全局单一值**
  ```
- **触发条件**：`DAILY_CAP` 没有 `acc{N}_cfg_daycap` 键，设置页也无入口
  （`grep DAILY_CAP` 全文只有 3 处：定义、判定、日志，**0 处写入**）。
- **错误结果**
  - 目前 `DAILY_CAP` 恒为 60，**多账号共用同一个上限值**；
  - 由于 `dailyUsed(account)` 已按账号计数，实际是「每个账号各自 60 次」——
    行为**恰好正确**，但这是巧合，不是设计；
  - 一旦将来给 `DAILY_CAP` 加设置项（很可能），它会立刻变成跨账号串扰源。
- **是否构成真实 Bug**：**当前不构成**（值恒为默认、计数已按账号）。
  但它是**已确认的结构缺陷**：唯一一个「业务闸门参数完全没有账号维度」的字段。
- **现有测试是否覆盖**：否。

---

#### C-3 · `SOUND_*` 五字段在带 `account` 参数的方法里读全局

**严重度：P2**（只影响「响不响、什么音色」，不影响签到结果）

- **文件行号**：定义 `320`–`327`；读点集中在 `maybePlaySignSound(int account, int kind)` `L3330`
- **调用链**
  ```
  scheduleTickLoop()                                  // L19252
    → maybePlaySignSound(_ss, SoundGate.KIND_ROUND_DONE)   // 参数已是具体账号
      → L3332: if (!SOUND_ON) return;                  ← 读全局
      → L3333: if (kind==ROUND_DONE && !SOUND_ON_ROUND) return;  ← 读全局
      → L3341: SoundGate.allow(..., SOUND_FROM, SOUND_TO, silent)  ← 读全局
      → L3352: SignSound.play(appContext, SOUND_STYLE)  ← 读全局
  ```
- **触发条件**：`SOUND_ON` / `SOUND_ON_ROUND` / `SOUND_STYLE` / `SOUND_FROM` / `SOUND_TO`
  **均无 `acc{N}_cfg_*` 键**（`grep` 确认写入点只有 `jmb_sound*`）。
  即：音效配置本身就是**全局共享**的，不是账号级。
- **错误结果**：账号 A 关掉音效、账号 B 打开 → 两者都按最后一次保存的值。
  由于配置本身是全局的，用户视角「音效是全局设置」是可接受的，但**代码签名带 `account` 参数会造成误导**
  —— 读者会以为它是按账号的。
- **是否构成真实 Bug**：**否**（配置语义确实是全局）。
  但属于**语义误导 + 未来改造成账号级时的陷阱**，因此单列为已确认问题。
- **现有测试是否覆盖**：否。

---

#### C-4 · `WAKE_CMD` 在 `sendWake(peer, account)` 里读全局

**严重度：P1**

- **文件行号**：定义 `287`；读点 `4731`（`sendWake`）、`4757`（`cbPres`）—— 已核实
- **调用链**
  ```
  sendSign(...) → 前置命令发送
    → sendWake(Object peer, int account)   // L4727，account 是参数
      → L4731: setFieldVal(req, "message", WAKE_CMD);   ← 读全局
  cbPres(Map m)                            // L4757
    → if (l.isEmpty() && WAKE_CMD!=null && ...) l.add(WAKE_CMD);
    → 调用点 L8238: final List<String> pres = cbPres(entry);   ← entry 属于某账号
  ```
- **触发条件**
  - `WAKE_CMD` **有**账号级键 `acc{N}_cfg_wake_cmd`（`putCfg(ed,"wake_cmd",...)` L21418），
    但 `sendWake` / `cbPres` 读的是全局镜像。
  - 用户给账号 A 配「唤醒命令 = /start」，账号 B 配「/menu」；切到 B 后后台为 A 发送 →
    实际发出的是 `/menu`（B 的命令）。
- **错误结果**：**给账号 A 的 bot 发账号 B 的唤醒命令** → bot 不认，前置命令失效 → 回调按钮拿不到 →
  该目标当天签不上（且日志里看不出原因，因为命令确实发出去了）。
- **是否构成真实 Bug**：**是**。这是本轮审计中「错误配置直接导致漏签」最具体的一条。
- **现有测试是否覆盖**：否。

---

#### C-5 · `fireLiveSign(did, fAcc)` 内部配置读全局，账号身份分裂

**严重度：P1**

- **文件行号**：定义 `8029`；配置读点 `8036`（`inWindow()`/`inMissBackTime()`）、
  `8044`（`TIMER_ENABLED`）、`8050`（`MISS_BACK`）—— 已用 `awk` 逐行核实
- **调用链**
  ```
  updatePanelLiveButtons(did, mid, btns, account)     // L7965，account 是参数
    → L7987: if (inWindow() || inMissBackTime()) fireLiveSign(did, account);
             ↑ inWindow() / inMissBackTime() 在本次修复前读全局
    → fireLiveSign(did, fAcc)                          // L8029
      → L8034: String prefix = accountPrefix(fAcc);    ← 前缀按 fAcc（正确）
      → L8036: if (!inWindow() && !inMissBackTime())   ← 窗口按全局（错误）
      → L8041: if (TIMER_ENABLED) {                    ← 定时开关按全局（错误）
      → L8047: if (!MISS_BACK) {                       ← 补签开关按全局（错误）
  ```
- **触发条件**
  - 账号 A 定时开、账号 B 定时关；用户停在 B（`TIMER_ENABLED=false`）；
  - 账号 A 的 bot 推来新面板（面板事件带 `account=A`）；
  - `fireLiveSign` 走「非定时」分支 → **绕过了 A 的时刻表约束**，直接立即签。
  - 反之：A 定时关、B 定时开 → A 的面板事件被当成「定时模式」，去查 `timerPlanMin(prefix=A)`
    → 而 A 根本没生成时刻表（`6d1016a` 已加守门）→ `planMin<0` → `break` → **A 永远签不上**。
- **错误结果**：面板事件驱动的补签对「非当前账号」行为错误 —— 要么提前签（绕过时刻表），要么永远不签。
- **是否构成真实 Bug**：**是**。
  > 注：`inWindow()` / `inMissBackTime()` 已在 `6d1016a` 中改为「显式按 currentAccount()」，
  > 但仍是**当前 UI 账号**，不是 `fAcc`。所以本条**未完全修复**。
- **现有测试是否覆盖**：否。

---

#### C-6 · `learnFromNetwork(did, text, account)` 读全局学习开关

**严重度：P1**

- **文件行号**：定义 `7444`；读点 `7450`（`AUTO_LEARN_NET` + `LEARN_ENABLED`）、
  `7491`/`7492`（`LEARN_KEYWORDS`）—— 已逐行核实
- **调用链**
  ```
  onSendRequest(args, connObj)                    // L24737
    → learnFromNetwork(did, text, hookAccount)    // account 是参数
      → L7450: if (!AUTO_LEARN_NET || !LEARN_ENABLED) return;   ← 读全局
      → L7491/7492: if (LEARN_KEYWORDS != null && ...) { String[] kws = LEARN_KEYWORDS.split(","); }  ← 读全局
  ```
- **触发条件**
  - `AUTO_LEARN_NET` / `LEARN_KEYWORDS` 都有账号级键（`acc{N}_cfg_autolearn_net`、`acc{N}_cfg_keywords`）；
  - 用户给账号 A 配「关键词 = 签到」，账号 B 留空；停在 B 时后台为 A 处理网络层学习 →
    用 B 的空关键词（= 全收）→ **把 A 的无关消息学成签到目标**。
- **错误结果**：目标列表被污染（多出非签到 bot），后续会给错误对象发消息。
- **是否构成真实 Bug**：**是**。
- **现有测试是否覆盖**：否。

---

#### C-7 · `sendSign` 内 `TIMER_ENABLED` 读全局（C-1 家族第 8 个读点）

**严重度：P2**

- **文件行号**：`8801`
- **调用链**
  ```
  sendSign(entry, AccountManager.Ctx ctx, boolean manual)   // L8109
    → 发送成功回调内 L8801: if (TIMER_ENABLED) { kickSchedule(); }   ← 读全局
      注意：本方法内 `final String _pfx = ctx.prefix;`（L8119）已明确锁定账号，
            却在同一方法里读全局定时开关 —— 结构性矛盾
  ```
- **触发条件**：账号 A 定时开、账号 B 定时关；停在 B 时为 A 发送成功。
- **错误结果**：`kickSchedule()` 不会被调用（或反之被多调用一次）。
  影响的是「签到成功后立刻推进下一个目标」的及时性 ——
  最坏情况是多等一轮心跳（15 分钟），不会签错、不会多发。
- **是否构成真实 Bug**：**否**（只影响调度及时性，不影响正确性）。
  但它是**同一方法内身份分裂的直接证据**，应与其他 C-1 读点一并整改。
- **现有测试是否覆盖**：否。

---

### C.2 INFERRED — 存在合理风险，但未证明可触发

#### I-1 · 镜像字段与真实账号的「刷新窗口」

- **证据**：`reloadAccountConfig()` 只有 1 个调用点（L3986），位于 `syncAccount()` 的切号分支内；
  `syncAccount()` 有 2 秒节流（L3917）。
- **风险**：若某路径在「账号已变、`syncAccount` 尚未跑」的窗口内读镜像字段，
  会拿到上一个账号的配置。窗口最长 2 秒（节流内）或「直到下一次 syncAccount 被调用」。
- **为何是 INFERRED**：本轮未找到一条**必然**落在该窗口内的调用链。
  实际触发需要「切号 + 恰好有后台任务在此刻读镜像」的时序巧合。
- **建议**：按 §E 方案彻底消除（不再依赖刷新时机）。

#### I-2 · `applyConfigFrom` 只写当前账号的 `acc{N}_cfg_*`

- **证据**：`L27280+` 同时写 `jmb_*` 与 `accountPrefix()+"cfg_*"`。
- **风险**：跨客户端配置同步时，配置只会落到**接收方当前账号**；
  若两台设备账号顺序不同，配置会落到错误账号。
- **为何是 INFERRED**：`syncPush` 已带 `self_id` 身份锚点（L27160），但那是**状态**（last/sign_days）的锚点，
  配置（`cfg` 对象）**没有 self_id**，仍按「当前账号」写入。

#### I-3 · `migrateAccountConfigs` 只迁移 5 个键

- **证据**：`L18495` `String[] keys = {"window","timer","gap","missback","missdead"}`。
- **风险**：`retry` / `keywords` / `wake_cmd` / `theme` / `cal_style` 等账号级键**从不迁移**；
  老用户升级后这些键在账号分区里不存在 → `cfgStr()` 回退全局 `jmb_*` → 若全局值也是空的，用代码默认。
- **为何是 INFERRED**：回退链设计上能兜住（不会崩），只是「老用户的多账号配置会看起来一样」。
  这属于体验问题而非数据污染。

#### I-4 · `syncPush` 的 `config` 对象只有一份

- **证据**：`L27172` 起，`cfg` 对象写入 `WINDOW/TIMER_ENABLED/GAP_MIN/...` 全局镜像值。
- **风险**：多账号时，推送的配置是「当前账号」的；接收方合并后可能把该配置当成所有账号的。
- **为何是 INFERRED**：`accounts` 节点按账号独立（正确），`config` 节点的消费逻辑在 root 侧脚本，
  本轮未审计该脚本（不在本仓库）。

#### I-5 · `ctxAcc` / `ctxRound` / `ctxTrace` 是全局 volatile

- **证据**：`L264-266` 三个 `volatile` 字段；赋值点 `L1230/3983/8109/8843/9040`。
- **风险**：多账号并发写日志时，前缀可能串。
- **为何是 INFERRED 而非 DIRECT**：见 §C-N3 —— 实际所有写入点都在主线程 Handler 上串行执行，
  不存在并发窗口。但这是「靠线程模型保证」而非「靠结构保证」，属于架构隐患（P3）。

---

### C.3 NONE — 已检查且未发现问题（含验证范围）

| 编号 | 检查项 | 验证范围与证据 |
|---|---|---|
| **N-1** | per-target 持久化键隔离 | `Keys.java` 全文通读：`last_`/`opt_`/`retry_`/`retry_at_`/`retry_day_`/`snooze_`/`frozen_`/`learned_`/`pendcfm_`/`pendcfm_day_`/`pendcfm_note_`/`pendcfm_result_`/`sent_at_`/`signed_at_`/`miss_at_`/`answered_`/`round_`/`ev_grade_` 全部形如 `<prefix><name>_<id>`，prefix = `acc{N}_`。**无一处遗漏前缀**。 |
| **N-2** | 统计键隔离 | `kStreak(prefix)` / `kSignDays(prefix)` / `kLastSignDate(prefix)` 均带 prefix（L16370/16405/16470）。`StatsData` 是纯计算类、无状态、不读 prefs（通读全文确认）。`StatsSnapshot` 由 `statsSnapshot()` 用 `accountPrefix()` 现场取数（L14963）。 |
| **N-3** | 日志归属 | `ctxAcc` 写入点 5 处，全部在主线程：`start()`、`syncAccount()`（切号侦测，主线程）、`sendSign()`（主线程）、`trySignAllFor()`（主线程）、`armTask` 的 Runnable（`mainHandler.postDelayed`）。`LOG_IO`（写盘线程）**不调用 jlog**（`grep LOG_IO.execute` 后无 jlog 调用）。故无并发窗口。 |
| **N-4** | `armTask` 账号钉死 | `L19006` `final AccountManager.Ctx ctx = accountManager.ctxOf(acc, "armTask")`；Runnable 内全程用 `ctx.account` / `ctx.prefix`，不读 `currentAccount()`。`6d1016a` 后 `pendingTimerFire/Sweep` 已按账号分槽，取消时只清该账号（`clearPendingFor`）。 |
| **N-5** | `allAccCurrent` 不参与业务 | 读点 4 处（L1788/1792/1831/1869）全部在 UI 渲染与动画（`StatsCharts.AccProgressDrawable.setPulse`），无业务判定。全账号签到的实际账号由 `trySignAllFor(..., i, ...)` 参数传入（L9423），正确。 |
| **N-6** | `clearAllConfig` 不误删账号配置 | `L4692` `if (k.startsWith("acc") && k.contains("_cfg_")) continue;` —— 账号级配置显式保留；`L4695` 待确认池也保留。确认框文案已说明「删除所有账号的目标」。 |
| **N-7** | `timerPlan` 键与守门 | 键为 `acc{N}_timer_plan_<yyyy-MM-dd>`（`kTimerPlan` L16571），按账号+日期分区；`6d1016a` 已加 `timerOf(acc)` 守门（生成侧 + 读取侧双向）。 |

---

## D. 风险分级汇总

| 级别 | 编号 | 问题 | 影响 |
|---|---|---|---|
| **P0** | — | 无 | 未发现「账号数据或执行结果严重串号」的确证路径 |
| **P1** | C-1 | `RETRY_LIMIT` 账号钉死路径读全局 | 提前放弃 / 超发消息 |
| **P1** | C-4 | `WAKE_CMD` 在 `sendWake(account)` 读全局 | 发错唤醒命令 → 漏签 |
| **P1** | C-5 | `fireLiveSign(fAcc)` 配置读全局 | 面板补签绕过时刻表 / 永不签 |
| **P1** | C-6 | `learnFromNetwork(account)` 读全局学习开关 | 目标列表被污染 |
| **P1** | C-2 | `DAILY_CAP` 无账号级键（当前巧合正确） | 未来加设置即串扰 |
| **P2** | C-3 | `SOUND_*` 在带 account 参数的方法里读全局 | 语义误导，功能无错 |
| **P2** | C-7 | `sendSign` 内 `TIMER_ENABLED` 读全局 | 只影响推进及时性（最坏多等 15 分钟） |
| **P3** | I-1 | 镜像刷新窗口（最长 2 秒） | 时序巧合才触发 |
| **P3** | I-2 | `applyConfigFrom` 只写当前账号 | 跨设备同步落错账号 |
| **P3** | I-3 | `migrateAccountConfigs` 只迁 5 键 | 老用户多账号配置看起来一样 |
| **P3** | I-4 | `syncPush` 的 config 只有一份 | 依赖 root 侧脚本（未审计） |
| **P3** | I-5 | `ctxAcc` 等全局 volatile | 靠线程模型保证，非结构保证 |

---

## E. 重构建议（本轮不实施）

### E.1 是否应彻底移除全局配置镜像字段

**应该移除，但必须分两步。**

理由：37 个镜像字段 + 275 个读取点，全部依赖「reload 时机」。
只要字段存在，就永远有人读它、永远有刷新窗口。

**第一步（低风险，可立即做）**：把所有**业务路径**的读取改为
`cfgXxxOf(acc, name, def)` 访问器，镜像字段只保留给 UI 设置页显示。
判定标准：方法签名里有 `account` / `prefix` / `Ctx` 的，一律不得读镜像。

**第二步（高风险，需专项）**：删除镜像字段本身，让编译器报错驱动改造。
预计影响 66 个方法、275 处读取点。

### E.2 是否应使用不可变 `AccountConfig` 快照

**应该。这是根治方案。**

```java
final class AccountConfig {                 // 全部 final，不可变
    final int account;
    final String prefix;
    final String window;
    final boolean timerEnabled;
    final int gapMin;
    final boolean missBack;
    final int missDeadline;
    final int retryLimit;
    final int dailyCap;
    final String wakeCmd;
    final boolean autoLearn, autoLearnNet;
    final String keywords, exclude;
    final boolean catchupOnOpen;
    // ... 其余字段
}
```

- 由 `AccountConfig.load(acc)` 一次性从 prefs 构建；
- 传入 `AccountManager.Ctx` 一并携带 → **账号与配置同时钉死**；
- 后台任务在创建时捕获快照，执行时只用快照，**完全不读 prefs 与镜像字段**。

这一条能同时消灭 §C-1 / C-4 / C-5 / C-6 与 §I-1。

### E.3 后台任务是否应绑定创建时的 accountId

**应该，且当前已部分做到。**

`armTask` 已用 `AccountManager.Ctx` 钉死账号（§C-N4 已验证正确）。
缺的是**把配置也钉进去**（见 E.2）。

补充建议：给 `Ctx` 增加 `configSnapshot` 字段（可为 null，null 时按需 load）。
这样改造可以渐进：先补字段，再逐条路径切换，不必一次性全改。

### E.4 如何兼容旧版 SharedPreferences

**保持现有双键回退链，不要动。**

现状：`cfgStr()` = 本账号键 → 全局 `jmb_*` → 代码默认。
这个链设计正确，且已解决「账号 B 没设过就读到账号 A」的历史问题（2026-10-13 去掉了跨账号兜底）。

需要补的是**迁移覆盖面**：`migrateAccountConfigs` 目前只迁 5 个键（§I-3），
应扩展到全部账号级键（`retry` / `keywords` / `wake_cmd` / `theme` / `cal_style` /
`autolearn*` / `skip_nav` / `btn_confirm` / `del_after_sign` / `loose` / `judge` / `judge_custom` / `exclude`）。

### E.5 如何避免账号切换导致异步任务身份漂移

四条措施，按优先级：

1. **配置快照进 Ctx**（E.2）—— 最根本；
2. **禁止业务路径读镜像字段**（E.1 第一步）—— 用门禁强制；
3. **切号时作废旧任务**：`syncAccount` 切号分支已有 `clearPendingFor(prev)`，
   应扩展为「作废所有在飞任务并记录原因」，而不是让它们继续跑；
4. **日志前缀改为参数传递**，而非全局 `ctxAcc`（§I-5）。

### E.6 如何设计防止回归的自动化测试

**当前账号隔离测试数 = 0，这是最大缺口。** 建议新增 4 类：

| 测试 | 类型 | 断言内容 |
|---|---|---|
| `AccountConfigIsolationTest` | 纯 JVM | 构造两个账号的 prefs 桩，断言 `cfgStrOf(0,"window") != cfgStrOf(1,"window")`，且互不影响 |
| `AccountKeyPrefixTest` | 纯 JVM | 对 `Keys` 每个方法断言返回值以 `acc{N}_` 开头（用反射遍历） |
| `CtxConfigSnapshotTest` | 纯 JVM | `ctxOf(acc).config` 的每个字段等于该账号 prefs 的真值，与 `currentAccount()` 无关 |
| **门禁 G11** | 静态扫描 | 「方法签名含 `account`/`prefix`/`Ctx`，方法体内不得出现 37 个镜像字段的裸引用」—— 与既有 G9/G10 同一套机制 |

**G11 是本轮审计最重要的产出建议**：它把「账号隔离」从人工审查变成构建期硬约束。
考虑到本轮已两次发现「门禁判据太松」（G9 初版、G10 初版），G11 必须配注入回归验证。

---

## F. 推荐整改顺序

| 顺序 | 内容 | 理由 |
|---|---|---|
| **1** | 加 **门禁 G11**（含注入回归） | 先立规矩，防止边改边漏；且能自动列出全部待改点 |
| **2** | 修 **C-4**（`WAKE_CMD`） | 唯一「错误配置直接导致漏签」的确证 Bug，改动面最小（2 个读点） |
| **3** | 修 **C-5**（`fireLiveSign`） | 面板事件是主要触发源之一，影响面大 |
| **4** | 修 **C-1**（`RETRY_LIMIT` 7 个读点 + C-7 的 `TIMER_ENABLED`） | 影响重试决策，涉及面较广但模式统一；C-7 同批处理 |
| **5** | 修 **C-6**（`learnFromNetwork`） | 污染目标列表，但只在网络学习开启时触发 |
| **6** | 补 **C-2** 的账号级键（`acc{N}_cfg_daycap`）+ 设置项 | 当前不构成 Bug，但留坑 |
| **7** | 扩 `migrateAccountConfigs` 到全部键（**I-3**） | 老用户体验 |
| **8** | 引入 `AccountConfig` 不可变快照（**E.2**） | 根治，需专项排期 |
| **9** | 删除镜像字段（**E.1 第二步**） | 最后一步，由编译器驱动 |

---

## G. 审计方法与可复现性

本轮使用三个只读取证脚本（未入库，位于 `/tmp`）：

- `/tmp/audit1.py` — 按字段统计定义/写入/读取点，输出 `/tmp/audit_fields.json`
- `/tmp/audit2.py` — 把 275 个读取点按所在方法聚合（66 个方法）
- `/tmp/audit3.py` — **核心判据**：找出「方法签名带账号参数、但方法体内仍读全局镜像字段」的方法，输出 `/tmp/audit_identity.json`

`audit3.py` 的判据说明：这不是「变量命名推断」，而是
「签名声明了账号参数 → 方法体内却引用全局字段」的**结构性矛盾**，
可直接定位身份分裂点，不需要理解业务语义。

**局限（必须声明）**：
- `audit3.py` 用启发式识别方法边界（缩进 + 大括号计数），
  对匿名内部类内的代码可能归属到外层方法；已人工抽查 19 处候选，未见误判。
- 本轮**未审计** root 侧配置合并脚本（`/data/adb/service.d/tgas_sync.sh`），
  故 §I-4 只能标 INFERRED。
- 本轮**未进行真机多账号并发实测**（约束 4 禁止真实账号操作），
  所有 DIRECT 结论均来自源码与调用链，不含运行时观测。

---

## H. 结论

1. **持久化层隔离是健康的**。per-target 键、统计键、时刻表键全部带 `acc{N}_` 前缀，
   无一处遗漏（§C-N1/N2/N7）。这部分是历史重构的成果，不能动。
2. **任务层账号钉死已部分做到**。`armTask` 用 `Ctx` 锁定账号，`pendingTimerFire/Sweep`
   已按账号分槽（§C-N4）。这部分也是对的。
3. **真正的缺口在「配置层」**：`Ctx` 只带账号、不带配置，
   导致 6 条已确证路径（§C-1/2/4/5/6 + C-3 的语义问题）在「账号已知」的情况下仍读全局镜像。
4. **根因是结构性的，不是零散 Bug**：37 个镜像字段 + 275 个读取点 + 单点刷新
   = 任何一处漏改都会重现同类问题。这正是 `6d1016a` 修完后立刻又冒出 C-5 的原因。
5. **测试体系存在盲区**：26 个测试文件、1700+ 断言，**账号隔离专项 0 条**。
   现有测试全绿不能作为账号隔离正确的证据。

**建议先做第 1 项（门禁 G11）**，它会自动产出完整的待改点清单，
比人工逐条排查可靠，且能防止后续回归。
