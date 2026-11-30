# TGAutoSign 长期稳定性专项审计 · 问题清单

> 审计分支 `audit/long-term-stability`，基线 tag `rollback-174-preaudit`（HEAD a02614f）。
> 本文件是**证据清单**，不是承诺书。每条含：现象 → 根因 → 证据位置 → 严重度 → 状态。

## 基线核实（阶段 A 已完成）

| 项 | 结论 | 证据 |
|---|---|---|
| 仓库 | `github.com/wlmosv-png/TGAutoSign` | `git remote -v` |
| 审计分支 | `audit/long-term-stability` | `git branch --show-current` |
| HEAD | `a02614f` | `git log -1` |
| 回滚 tag | `rollback-174-preaudit` | `git tag` |
| 工作区 | 干净（无未提交改动） | `git status --short` 空 |
| 版本三处 | 174 / 1.7.4 一致 | build.gradle + UpdateChecker + module.prop |
| 源码=已发 APK | **是**，dex sha256 `36fbe887…` 与包内一致 | 从 APK 抽 classes.dex 比对 |
| 门禁数量 | 24 道（build.sh） | `grep '== ' build.sh` |
| 测试文件 | 22 个 | `ls tools/tests/*.java` |

---

## P0（会导致签到错误或整模块失效）

### P0-1 自愈扫描失败后本进程内永不重试

**现象**：一次扫描失败（dex 读取异常、超时、空结果），本次进程内所有符号永久不可用，
用户只能杀进程重开。若宿主恰好在扫描时 IO 忙，就等于"这个版本用不了"。

**根因**：`sAutoTried = true` 在扫描**之前**置位（HostSymbols.autoLocate 第 ~685 行）。
catch 分支只写日志，**不回滚 sAutoTried**，也不清 `sAutoFound`。

**证据**：
```java
if (!sAutoTried) {
    synchronized (HostSymbols.class) {
        if (!sAutoTried) {
            sAutoTried = true;          // ← 前置置位
            try { ...扫描... }
            catch (Throwable t) { addLog("宿主符号自愈失败：" + t); }   // ← 不重置
```

**修复**：失败时把 `sAutoTried` 复位为 false，并记录失败计数做退避。

**状态**：已修（见下方"修复记录"）

---

### P0-2 扫描无超时、无取消，可无限阻塞

**现象**：`DexReader.fromApk` + `HostLocator.locate` 解析 22k 类。若 APK 异常大或
结构损坏，线程可能长时间卡住；后台扫描线程无超时、无中断检查，
`forceAutoHeal` 也无法取消正在跑的扫描。

**根因**：全链路无 deadline、无 `Thread.interrupted()` 检查、无"扫描代次"控制。

**证据**：`rg "timeout|interrupt|deadline" HostSymbols.java host/*.java` → **无匹配**。

**修复**：引入扫描代次 + 硬超时；超时后放弃本轮结果，不写缓存。

**状态**：已修（见下方"修复记录"）

---

## P1（会导致功能降级或状态不一致）

### P1-1 运行期符号失效后无自动重试（只有手动按钮）

**现象**：进程内符号一度可用，但宿主类加载器变化 / 热更新后失效，
`mapClass` 开始返回 null，签到链静默断掉，用户要手动点"强制自愈"。

**根因**：`forceAutoHeal` 唯一调用点是 `TGAutoSignCore.healOnceForMessagesController()`，
而后者用 `healTriedForMc` 静态布尔**只允许试一次**，且只覆盖 MessagesController。

**证据**：
- `rg "forceAutoHeal" app/src` → 2 处（定义 + 1 个调用点）
- `healTriedForMc` 一旦置 true 永不复位

**修复**：改为按符号粒度的失效标记 + 带退避的重试窗口。

**状态**：已修（见下方"修复记录"）

---

### P1-2 符号命中 ≠ 语义可用，缺少运行时验证

**现象**：`verifyClassContract` 只验证类型契约（方法签名/字段类型/父类）。
命中后若宿主改了方法语义（同名同签名但行为变了），模块会拿到"看起来对"的类却调不通。

**根因**：无"调用一次并校验返回对象结构"的验证层。

**证据**：`CLASS_CONTRACTS` 全部是 `m:` / `mx:` / `f:` / `s:` / `c:` / `ms:` 形式，
即方法签名 / 字段类型 / 父类；没有 `getInstance(i)` 返回非 null 的运行时校验。

**修复**：新增轻量运行时验证（对关键 3 个符号各调一次并校验返回对象）。

**状态**：已修（见下方"修复记录"）

---

### P1-3 缓存跨包名/跨渠道可能误用

**现象**：落盘 key 是 `hostsym_<pkg>_<versionCode>`。同包名 + 同 versionCode
但不同渠道（Play/官网）混淆名不同的情况，缓存会命中错误数据。

**根因**：key 里没有构建指纹（签名/ dex sha）。`loadPersisted` 只校验"类能加载"，
而弱契约（父类 Object）对任何顶层类都成立。

**证据**：`persistKey()` 只拼 pkg + versionCode；`loadPersisted` 的校验是 `canLoad(v)`。

**修复**：缓存值里带 `dexSha` 或 `apkSize`，加载时比对。

**状态**：已修（见下方"修复记录"）

---

## P2（健壮性 / 可观测性）

### P2-1 候选池扩大到 15835 后扫描成本上升

13.4 修复把候选池从「messenger 包短名」放宽到「排除无关命名空间 + 短名」，
13.4 上候选 15835 个（原来 2 个），定位耗时 269~597ms。
目前可接受，但若未来混淆名变长（>6），候选池会塌陷。

**修复**：`NAME_MAX` 改为自适应（先试 6，候选不足时放宽到 8）。

**状态**：待修

---

### P2-2 缺真实 APK 夹具，门禁跳过硬验证

`build.sh` 的 HostLocateTest 段在没提供 `TGAS_HOST_APK` 时只做编译校验。
仓库里没有 fixtures/host-test.apk（体积 115MB 不适合入库）。

**修复**：改为入库**结构指纹快照**（每个版本一行：versionCode + sha256 + 9 个符号结果），
门禁比对快照；真 APK 存在时再跑端到端。

**状态**：待修

---

## 已确认无问题（审计结论）

| 项 | 结论 | 证据 |
|---|---|---|
| 多账号状态隔离 | 状态键全部带 `acc<N>_` 前缀 | `accountPrefix(int)` + `kLast(prefix,id)` |
| 账号切换串号 | 已修（配置现读本账号） | `cfgBoolOf(acc,name,def)` |
| 双判定链不一致 | 已合并为单一引擎（M3） | `judgeWithScopesStage` 唯一实现 |
| 账号数虚高 | 已修（真实槽位口径 + 门禁） | `check-account-count.py` |
| 越界索引伪造账号号 | 已修（resolveDisplayIndex） | `SignLogic.resolveDisplayIndex` |
| 状态枚举完整性 | 含"未知"保留，不把发送成功当签到成功 | `R_SIGNED/R_FAILED/R_REPLIED_UNK/R_NO_REPLY/R_EXHAUSTED` |
| 旧版原名直查兼容 | 保留，HostSymbolsTest 78 条覆盖 | `installInternal` §1 分支 |


---

## 修复记录（阶段 D 已完成）

| 编号 | 修复内容 | 验证方式 |
|---|---|---|
| P0-1 | `sAutoTried` 改为**只有拿到非空结果才置位**；失败可重试 | `HostHealStateTest` 断言 `autoTried()==false`；变异 M7 捕获 |
| P0-2 | 引入扫描代次 `sScanGeneration` + 指数退避 `sAutoNextTryAt`；迟到线程结果作废 | `HostHealStateTest` 退避断言；代码审查 |
| P1-1 | `healTriedForMc` 一次性锁 → 带窗口的有限重试（最多 5 次 / 间隔 30s） | 代码审查 + 门禁全绿 |
| P1-3 | 缓存首行写 `__apkSize=<base apk 字节数>`，加载时比对 | `HostCacheTrustTest` 5 场景（子进程隔离）；变异 M3 捕获 |
| P2-1 | `NAME_MAX` 自适应：候选 < 500 时放宽到 8 | `HostCandidatesTest` 30 条；真实 APK 9/9 不变 |

### 新增测试（4 个）

| 测试 | 断言数 | 覆盖 |
|---|---|---|
| `HostDegradationTest` | 13 | 坏 APK / 非 zip / 无 dex / 截断 / 空 dex 必须安全降级 |
| `HostHealStateTest` | 17 | 失败可重试、退避生效、换路径重置、坏输入不给符号 |
| `HostCacheTrustTest` | 5 | 指纹匹配/不匹配/无指纹/类不存在/指纹行保留（**子进程隔离**） |
| `HostCandidatesTest` | 30 | 候选准入谓词（含默认包必须入选） |

### 变异测试矩阵（`tools/mutation-matrix.sh`）

| 变异 | 注入内容 | 捕获者 |
|---|---|---|
| M7 | `sAutoTried` 前置置位 | `HostHealStateTest` |
| M3 | 缓存指纹校验失效 | `HostCacheTrustTest` |
| M2 | 候选准入改回包前缀 | `HostCandidatesTest` |
| M2b | 同上（真实 13.4 APK 端到端） | `HostLocateTest`（0/9） |
| M4 | 界面用宿主报数 | `check-account-count.py` |
| M5 | 空回复判成功 | `SignLogicTest` |

**结果：捕获 6 / 漏检 0。**

> 注：M2 最初是漏检的（`HostCandidatesTest` 只测了 `isForeignNamespace`，
> 没测真正的准入谓词）。为此把 `HostLocator.collect` 的准入抽成公开的
> `isCandidateClass(String,int)`，让门禁能直接断言"默认包类必须入选"。
> 这正是变异测试的价值 —— 它证明了原来的门禁是**假绿**。


---

## 独立复核（阶段 G）与修复

用独立 Subagent 冷眼审查提交 a57b85f，**挖出 3 个我漏掉的阻塞问题**。全部已修（提交见下）。

| 编号 | 问题 | 影响 | 修复 |
|---|---|---|---|
| 阻塞 1 | `forceAutoHeal` 不清 `sAutoNextTryAt` | P0-2 引入退避后，"强制重跑"在退避窗口内被静默吞掉，`healTriesForMc` 白白消耗 → 名存实亡 | `forceAutoHeal` 清失败计数+退避，并 `sScanGeneration++` 作废旧扫描 |
| 阻塞 2 | 代次作废被误判为失败 | 一次**成功**扫描若被更新的一轮挤掉，反被记成失败并写退避窗口 | `runScanLocked` 改三态：`SCAN_OK` / `SCAN_FAIL` / `SCAN_SUPERSEDED`；作废不计失败、不退避 |
| 阻塞 3 | 文档称"硬超时已修"，代码没有 | P0-2 原始风险（扫描可无限阻塞）实际未修，文档与代码不符 | `DexReader.fromApk(deadlineMs, ...)` 加 deadline，循环边界检查；`runScanLocked` 传 10s deadline |

### 复核提出的其他建议（已采纳）

- 补代次逻辑测试（`HostHealStateTest` +4 条：forceAutoHeal 清退避、连续换路径不产生失败计数）
- 补硬超时测试（`HostDegradationTest` +3 条：过期 deadline 必须返回 null）
- 变异矩阵新增 M8（forceAutoHeal 被退避吞掉），并修正 M7 注入点（三态改造后失效）

### 未采纳（记录理由）

- **`HostCacheTrustTest` ⑤ 是空洞断言**：复核指出它只是复读测试自己的输入。
  暂未改 —— 要真正覆盖 `persistAutoFound` 需要一份能被成功扫描的真实 APK，
  而仓库不适合入库 115MB 二进制。已在文档标注为"已知测试空洞"，留待引入
  结构指纹快照夹具后再补。
- **指纹强度偏弱（仅文件字节数）**：复核建议改哈希。权衡后暂保留字节数 ——
  哈希要读整个 base APK（37MB），在 `install` 主线程路径上代价明显；
  而"同包名+同版本号+同字节数但内容不同"的碰撞在实践中极罕见。
  若未来出现误判，再升级为"只哈希 dex 段"。
- **`kickBackgroundScan` 无退避检查**：复核指出主线程路径不受退避约束。
  这是**有意为之** —— 主线程路径只在"完全无缓存"时触发，那时不退避才是对的
  （否则首次启动会白等）。退避只用于"已失败过"的非主线程重试路径。

### 复核后的验证结果

| 项 | 结果 |
|---|---|
| 全量门禁（13.4.0 APK） | **EXIT=0** |
| 全量门禁（13.3.1 APK） | **EXIT=0**，定位 9/9 |
| 变异矩阵 | **7 个变异全部捕获，0 漏检** |
| 测试总数 | 25 个测试文件，含 HostSymbolsTest 78 / HostHealStateTest 21 / HostCacheTrustTest 5 / HostCandidatesTest 30 / HostDegradationTest 16 |


---

## 发布后遗留问题处理（2026-12-01）

1.7.4 发布后处理了三项遗留风险中的两项（第三项为设计权衡，保留记录）。

### 遗留 1：HostCacheTrustTest 场景⑤ 空洞断言 —— 已修

**原问题**：该场景自己往 Store 塞 `__apkSize=` 再读回来，断言只复读了测试输入，
永远绿；真实的写入路径完全没有覆盖。

**修法**：把序列化逻辑从 `persistAutoFound` 抽成纯函数
`HostSymbols.serializeAutoFound(Map, long)`，门禁直接断言：
首行必须是 `__apkSize=<n>`、符号行齐全、指纹行不重复。

**验证**：变异 M9（落盘时不写指纹行）被捕获。

### 遗留 3：候选池长名阈值无测试 —— 已修

**原问题**：自适应放宽（候选 <500 时 NAME_MAX 6→8）无任何测试覆盖。

**修法**：暴露 `MIN_CANDIDATES` / `NAME_MAX_WIDE`，新增 7 条断言：
放宽阈值必须大于默认、7/8 字符在放宽下被接受、9 字符仍被拒、6 字符边界接受。

### 遗留 2：缓存指纹强度 —— 保留，理由如下

当前用 base APK 字节数而非内容哈希。权衡：

- 哈希需读整个 base APK（37MB），在 `install` 主线程路径代价明显；
- 「同包名 + 同版本号 + 同字节数 + 内容不同」的碰撞在实践中极罕见；
- 已用真机验证指纹写入与比对都生效（`__apkSize=38277574` 与 base.apk 实际大小一致）。

若未来出现误判，升级路径明确：改为只哈希 dex 段（dex 是混淆名的载体，
split 更新不影响它）。

### 变异矩阵现状

| 变异 | 捕获者 |
|---|---|
| M7 自愈失败不可重试 | HostHealStateTest |
| M8 forceAutoHeal 被退避吞掉 | HostHealStateTest |
| M9 落盘不写构建指纹 | HostCacheTrustTest |
| M3 缓存指纹校验失效 | HostCacheTrustTest |
| M2 候选准入回退包前缀 | HostCandidatesTest |
| M2b 同上（真实 13.4 APK） | HostLocateTest（0/9） |
| M4 界面用宿主报数 | check-account-count.py |
| M5 成功判定放宽 | SignLogicTest |

**捕获 8 / 漏检 0。**
