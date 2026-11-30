# TGAutoSign 1.7.4 (174) 发布材料

> 状态：**待审核**。审核通过前不创建 GitHub Release、不宣称已发布。
> 生成依据：分支 `audit/long-term-stability`，HEAD `0e504dd`，6 个提交逐项核对代码证据。

---

## 一、发布对象核实

### 1.1 代码状态

| 项 | 值 |
|---|---|
| 分支 | `audit/long-term-stability` |
| HEAD | `0e504dd`（fix(自愈): 复核挖出的三个阻塞问题 + 补测试） |
| 基线（远端 master） | `327a197` |
| 工作区 | 干净 |

**6 个提交（按时间序）**

| 提交 | 时间 (UTC) | 内容 |
|---|---|---|
| `8ecce10` | 2026-11-30 18:03 | 越界账号索引不再伪造账号号 + 槽位表权威化 + 结构字段值域校验 |
| `6b96977` | 2026-11-30 18:18 | Telegram 13.4 默认包形态兼容（自愈 0/9 → 9/9） |
| `d23fd58` | 2026-11-30 18:40 | 账号数口径统一走真实槽位 + 兜底不再造幽灵账号 + 新增门禁 |
| `a02614f` | 2026-11-30 18:47 | 兜底槽位表改用 TreeSet 去重升序 |
| `a57b85f` | 2026-11-30 19:07 | 自愈失败可重试 + 扫描代次 + 缓存指纹 + 准入谓词公开 |
| `0e504dd` | 2026-11-30 19:33 | 复核挖出的三个阻塞问题 + 补测试 |

### 1.2 标签

| 标签 | 解引用后提交 | 用途 |
|---|---|---|
| `rollback-174-preaudit` | `a02614f` | 审计前回滚点（前 4 个提交） |
| `audit-174-complete` | `0e504dd` | 审计完成点（全部 6 个提交） |

### 1.3 产物 SHA-256

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `TGAutoSign-1.7.4-174-release.apk` | 1110968 B | `829072c7dd2156e39bc912bdd17c4c829664b7fda291fe696b8da83254909b85` |
| 包内 `classes.dex` | 1096304 B | `30d4ee9fb85716eb252cfd013009031f610c28d54e6a0015b66a5c7a6292a5e7` |
| `TGAutoSign-1.7.4-174-src-release.tar.gz` | 4168400 B | `d626f98b013e781c6115573d9d1a5ef08e052d22ca585e9ef11d2635b5bce3a4` |

### 1.4 APK 元数据

| 项 | 值 |
|---|---|
| 包名 | `io.github.wlmosv_png.tgautosign` |
| versionName | `1.7.4` |
| versionCode | `174` |
| minSdk / targetSdk | 26 / 36 |
| 签名 | CN=wlmosv, OU=TGAutoSign, O=wlmosv, C=CN |
| 证书 SHA-256 | `af5524cd554ae6ede3ec2747c7bed159b09bc4f6a43244a68b4622e9463225c8` |

### 1.5 已安装版本一致性

| 项 | 值 | 结论 |
|---|---|---|
| 手机上安装的 APK | `829072c7…`（sha256） | **与待发布 APK 完全一致** |
| 手机上安装的 dex | `30d4ee9f…` | 与待发布 APK 包内 dex 一致 |
| versionName / versionCode | 1.7.4 / 174 | 一致 |

### 1.6 关于「两个不同的 1.7.4 SHA-256」

**查明结论：两者不是同一个产物，差异来源已定位。**

| SHA-256（前 16 位） | 对应源码状态 | 包含提交 | 说明 |
|---|---|---|---|
| `2d7e7fa4…` | `a02614f` | 前 4 个 | 审计前的中间构建，**缺** `a57b85f` / `0e504dd` 的自愈加固 |
| `829072c7…` | `0e504dd` | 全部 6 个 | **当前待发布产物** |

**证据**（用 `git grep` 对比两个提交的源码内容）：

| 特征串 | `a02614f` 是否存在 | `0e504dd` 是否存在 | 已发 dex 是否存在 |
|---|---|---|---|
| `resolveDisplayIndex` | 存在 | 存在 | 存在 |
| `e47`（13.4 映射） | 存在 | 存在 | 存在 |
| `__apkSize=` | **不存在** | 存在 | 存在 |
| `SCAN_SUPERSEDED` | **不存在** | 存在 | 存在 |
| `SCAN_TIMEOUT_MS` | **不存在** | 存在 | 存在 |

已发 dex 里三个「只属于后两个提交」的特征全部命中 → 证明 `829072c7…` 确实由 `0e504dd` 构建，而非版本号相同即认定一致。

**逐提交特征命中验证**（对已发 dex 直接 grep）：

| 提交 | 特征 | 命中 |
|---|---|---|
| `8ecce10` | `resolveDisplayIndex` / `plausibleAccountValue` | ✓ / ✓ |
| `6b96977` | `e47` / `isForeignNamespace` | ✓ / ✓ |
| `d23fd58` | `真实槽位=` / `宿主报数=` | ✓ / ✓ |
| `a02614f` | `TreeSet` | ✓ |
| `a57b85f` | `__apkSize=` / `SCAN_SUPERSEDED` | ✓ / ✓ |
| `0e504dd` | `SCAN_TIMEOUT_MS` | ✓ |

### 1.7 远端关系

| 项 | 值 |
|---|---|
| 远端 master | `327a197`（未动） |
| 本地分支领先 master | 6 个提交 |
| 本地分支是否已推送 | **否**（缺 GitHub 写入凭据） |
| 是否覆盖远端 master | 不会（只推新分支与标签） |

---

## 二、中文更新日志（正式）

### 1.7.4 (174)

本次更新主要解决两类问题：一是 Telegram 13.4 起宿主内部类结构调整导致的兼容性失效；二是多账号场景下账号数量与签到目标统计不一致。

#### 兼容性

- 重构宿主内部符号的识别方式，不再依赖固定的包名结构。此前 Telegram 13.4 将业务类移出原命名空间后，符号识别会整体失效；现在可正常识别。
- 完善符号缓存的校验机制：缓存记录构建指纹，换包或换渠道后不再误用旧缓存。
- 改进自动恢复流程：识别失败后可重试，并对连续失败做退避，避免反复扫描占用资源。
- 为宿主结构解析增加超时限制，异常情况下不会长时间阻塞。
- 补充兼容性诊断信息，便于定位识别失败的具体环节。

#### 多账号

- 修正账号数量统计异常：界面显示的账号数与实际登录账号一致，不再出现多于实际数量的账号。
- 统一账号数量的统计来源，账号一览、诊断页与执行入口使用同一口径。
- 改进非连续账号槽位的识别。部分客户端登录多个账号时槽位编号不连续，此前可能导致读取到错误账号的数据。
- 宿主上报的账号数量异常时，不再据此生成不存在的账号条目。

#### 签到目标与数据展示

- 修正账号统计与签到目标数量不一致的问题。
- 优化多账号场景下各账号目标数、已签数的数据一致性。
- 完善账号与目标相关的诊断信息，日志中分别标注实际账号数与宿主上报数。

#### 稳定性与测试

- 新增兼容性回归检查，覆盖符号识别与候选匹配。
- 新增账号识别相关测试，覆盖非连续槽位、越界索引与缓存校验。
- 新增异常场景测试：宿主安装包缺失、损坏、结构不完整时，模块安全降级而非产生错误结果。
- 构建流程新增上述检查项。

---

## 三、英文更新日志（正式）

### 1.7.4 (174)

This release addresses two areas: compatibility failures caused by internal class structure changes in Telegram 13.4 and later, and inconsistent account and target counts in multi-account setups.

#### Compatibility

- Reworked how internal host symbols are identified; it no longer depends on a fixed package structure. Telegram 13.4 moved business classes out of their original namespace, which previously caused symbol identification to fail entirely. This now works.
- Improved symbol cache validation: cache entries now record a build fingerprint, so a stale cache is no longer reused after the host package or distribution channel changes.
- Improved the automatic recovery flow: identification failures can be retried, with backoff for repeated failures to avoid repeated scanning.
- Added a timeout to host structure parsing so abnormal cases do not block for extended periods.
- Added compatibility diagnostics to help locate the specific stage where identification fails.

#### Multiple accounts

- Fixed incorrect account counts: the number shown in the interface now matches the number of accounts actually signed in, with no phantom entries.
- Unified the source of account counts across the account overview, diagnostics page, and execution entry points.
- Improved detection of non-contiguous account slots. Some clients assign non-sequential slot numbers when multiple accounts are signed in; this could previously cause data from the wrong account to be read.
- When the host reports an abnormal account count, phantom account entries are no longer created from it.

#### Targets and data display

- Fixed inconsistency between account statistics and target counts.
- Improved data consistency for per-account target and signed counts in multi-account setups.
- Improved account and target diagnostics; logs now distinguish the actual account count from the count reported by the host.

#### Stability and testing

- Added compatibility regression checks covering symbol identification and candidate matching.
- Added account identification tests covering non-contiguous slots, out-of-range indices, and cache validation.
- Added failure-scenario tests: when the host package is missing, corrupted, or structurally incomplete, the module degrades safely instead of producing incorrect results.
- Added the above checks to the build pipeline.

---

## 四、GitHub Release 材料

### 4.1 Release 标题

```
1.7.4 (174) — Telegram 13.4 兼容修复与多账号统计修正
```

英文标题（如需）：

```
1.7.4 (174) — Telegram 13.4 compatibility fix and multi-account count corrections
```

### 4.2 Release 正文

```markdown
## 1.7.4 (174)

本次更新解决两类问题：Telegram 13.4 起宿主内部类结构调整导致的兼容性失效，以及多账号场景下账号数量与签到目标统计不一致。

### 兼容性

- 重构宿主内部符号识别方式，不再依赖固定包名结构。Telegram 13.4 将业务类移出原命名空间后，符号识别会整体失效；现在可正常识别。
- 完善符号缓存校验：缓存记录构建指纹，换包或换渠道后不再误用旧缓存。
- 改进自动恢复流程：识别失败可重试，连续失败做退避。
- 为宿主结构解析增加超时限制。
- 补充兼容性诊断信息。

### 多账号

- 修正账号数量统计异常，界面显示与实际登录账号一致。
- 统一账号数量统计来源。
- 改进非连续账号槽位识别。
- 宿主上报数量异常时不再生成不存在的账号条目。

### 签到目标与数据展示

- 修正账号统计与签到目标数量不一致的问题。
- 优化多账号场景下数据一致性。
- 完善账号与目标诊断信息。

### 稳定性与测试

- 新增兼容性回归检查。
- 新增账号识别测试。
- 新增异常场景安全降级测试。

### 安装包

- 文件：`TGAutoSign-1.7.4-174-release.apk`
- 大小：1110968 字节
- 包名：`io.github.wlmosv_png.tgautosign`
- 版本：1.7.4 (174)
- SHA-256：`829072c7dd2156e39bc912bdd17c4c829664b7fda291fe696b8da83254909b85`

安装前建议校验 SHA-256：

```sh
sha256sum TGAutoSign-1.7.4-174-release.apk
```

### 已知限制

- 符号识别基于宿主代码结构特征。若未来 Telegram 大幅调整内部结构，个别功能可能需要后续版本适配；此情况下模块会安全降级，不会执行错误的签到操作。
- 本版本已在 Telegram 13.3.1 (73461) 与 13.4.0 (73711) 上验证符号识别完整。
```

### 4.3 APK 下载说明

```markdown
### 下载与安装

1. 下载 `TGAutoSign-1.7.4-174-release.apk`。
2. 校验 SHA-256（见上方校验信息）。
3. 覆盖安装即可，无需卸载旧版本，账号配置与签到目标会保留。
4. 安装后在 LSPosed 中确认模块已启用，作用域包含 Telegram。
5. 强制停止 Telegram 后重新打开，使模块重新加载。
```

### 4.4 SHA-256 校验信息

```
829072c7dd2156e39bc912bdd17c4c829664b7fda291fe696b8da83254909b85  TGAutoSign-1.7.4-174-release.apk
```

### 4.5 源码获取说明

```markdown
### 源码

- 源码仓库：https://github.com/wlmosv-png/TGAutoSign
- 本版本对应分支：`audit/long-term-stability`
- 本版本对应提交：`0e504dd`
- 标签：`audit-174-complete`

获取方式：

```sh
git clone https://github.com/wlmosv-png/TGAutoSign.git
cd TGAutoSign
git checkout audit-174-complete
```

构建说明见仓库 `docs/BUILDING.md`。
```

---

## 五、推送计划与状态

### 5.1 计划推送

| 对象 | 类型 | 说明 |
|---|---|---|
| `audit/long-term-stability` | 分支 | 6 个提交 |
| `rollback-174-preaudit` | 标签 | 指向 `a02614f` |
| `audit-174-complete` | 标签 | 指向 `0e504dd` |

**不推送**：`master`（保持 `327a197` 不动），不 force push，不覆盖任何已有提交。

### 5.2 当前推送状态

**未推送。** 原因：本机无 GitHub 写入凭据。

```
fatal: could not read Username for 'https://github.com': No such device or address
```

读操作正常（`git ls-remote origin` 可获取远端引用），写操作需要凭据。

### 5.3 凭据处理要求

- 不在聊天中传输 Token。
- 如需 Token 文件，由用户通过安全方式自行放置，并限制文件权限（`chmod 600`）。
- 不输出 Token 内容，不写入普通日志。
- 推送前再次核对远端分支，确认不会覆盖 `master`。

---

## 六、验证结果

### 6.1 构建门禁

| 项 | 结果 |
|---|---|
| 命令 | `TGAS_HOST_APK=/workspace/tg134.apk TGAS_SKIP_D8=1 ./build.sh` |
| 退出码 | **0** |
| FATAL / FAILED 计数 | **0** |
| 编译类数 | 465 |
| 符号识别（13.4.0） | **9/9** |

### 6.2 测试覆盖

| 测试 | 断言数 |
|---|---|
| SignLogicTest | 770 |
| HostSymbolsTest | 78 |
| HostCandidatesTest | 30 |
| HostHealStateTest | 21 |
| HostDegradationTest | 16 |
| HostCacheTrustTest | 5 |
| 其余（判定链 / judge / 接线 / 接收链 / 待处理状态机） | 约 988 |
| 合计运行点 | 25 个测试文件 |

### 6.3 真机验证

| 项 | 结果 |
|---|---|
| 宿主 | Telegram 13.4.0 (73711) |
| 模块版本 | 1.7.4 (174) |
| 符号识别 | `s67.getInstance(int)` 解析成功 |
| 目标条数一致性 | 渲染 32 / 数据源 32 / 内存 32 |
| 账号槽位 | acc0_（32 目标）、acc3_（26 目标），非连续槽位正确 |
| ClassNotFoundException | 0 |
| 符号缓存落盘 | `hostsym_org.telegram.messenger_73711` 9/9 |
| 缓存构建指纹 | `__apkSize=38277574`，与 base.apk 实际字节数一致 |

### 6.4 回归验证

| 宿主 | 符号识别 |
|---|---|
| Telegram 13.4.0 (73711) | 9/9 |
| Telegram 13.3.1 (73461) | 9/9，与既有映射档逐项一致 |

---

## 七、未解决问题

| 项 | 状态 | 说明 |
|---|---|---|
| 代码推送 | **阻塞** | 缺 GitHub 写入凭据，需用户提供 |
| `HostCacheTrustTest` 场景⑤ | 测试空洞 | 该断言仅复读测试输入；指纹写入路径已通过真机验证（`__apkSize=38277574`）补充，但自动化覆盖仍不完整 |
| 缓存指纹强度 | 已知限制 | 使用文件字节数而非内容哈希；同包名同版本号同字节数但内容不同的碰撞在实践中罕见 |
| 候选池短名阈值 | 已知限制 | 依赖混淆名较短的假设；已有自适应放宽（候选 <500 时阈值 6→8），但未在真实长名场景验证 |

---

## 八、审核检查清单

发布前请确认：

- [ ] 中文更新日志措辞与语气是否符合预期
- [ ] 英文更新日志是否准确
- [ ] Release 标题与正文是否可用
- [ ] APK SHA-256 是否记录正确
- [ ] 是否同意推送 `audit/long-term-stability` 分支与两个标签
- [ ] 是否同意创建 GitHub Release（当前**未创建**）
