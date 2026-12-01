# TGAutoSign 1.7.4 发布后收尾报告

> 执行日期：2026-12-01
> 范围：凭据安全整改（P0）、发布状态归档（P1）、技术风险归档（P2）、版本策略（P3）
> **未重建 APK、未移动发布标签、未修改 master。**

---

## P0：GitHub Token 安全整改

### P0-1 受影响仓库清单

在 `/workspace` 下共 16 个 Git 仓库中，8 个的 `.git/config` remote URL 含明文凭据。

| # | 仓库路径 | 远端 | 凭据类型 |
|---|---|---|---|
| 1 | `src-backup-1790596457` | `wlmosv-png/TGAutoSign` | fine-grained PAT |
| 2 | `relrepo` | `Xposed-Modules-Repo/io.github.wlmosv_png.tgautosign` | classic `ghp_` |
| 3 | `lsp` | `Xposed-Modules-Repo/io.github.wlmosv_png.tgautosign` | fine-grained PAT |
| 4 | `relrepo2` | `Xposed-Modules-Repo/io.github.wlmosv_png.tgautosign` | classic `ghp_` |
| 5 | `wpaforge` | `wlmosv-png/wpaforge` | classic `ghp_` |
| 6 | `screenbox` | `wlmosv-png/ScreenBox` | classic `ghp_` |
| 7 | `_deleted_backup/fdroid-repo` | `wlmosv-png/fdroid-repo` | classic `ghp_` |
| 8 | `promo-wpaforge` | `wlmosv-png/wpaforge` | classic `ghp_` |

### P0-2 凭据分布（不打印 Token）

**2 枚不同 Token 出现在 remote URL 中：**

| 指纹（sha256 前 8 位） | 类型 | 出现仓库数 | 状态 |
|---|---|---|---|
| `4bcf0d8c` | classic `ghp_` | 6 | **有效**（本次发布曾使用） |
| `7dee59d9` | fine-grained PAT | 2 | 已失效（401） |

**另有 7 枚明文存于 `/workspace/creds/`（用户自建凭据索引）：**

| 文件 | 类型 | 指纹 |
|---|---|---|
| `classic-20261113.txt` | classic | `4bcf0d8c`（同上） |
| `ghp_classic.txt` | classic | `193ce9b3` |
| `ghp_classic.txt.bak` | classic | `ac87d3d7` |
| `pat_4.txt` | fine-grained | `18f6e0f0` |
| `pat_5.txt` | fine-grained | `5b4619bc` |
| `pat_miwen.txt` | fine-grained | `dba0aae8` |
| `pat_suoyouquan.txt` | fine-grained | `bc2f97e2` |
| `pat_wudi.txt` | fine-grained | `7dee59d9`（= 上表失效那枚） |

另发现 `/workspace/_t.txt` 与 `pat_wudi.txt` 为同一枚 Token（重复副本）。

### P0-3 已执行的清理

**已完成：**

1. 8 个仓库的 remote URL 全部清除凭据，恢复为不含凭据形式：
   - `https://x-access-token:***@github.com/...` → `https://github.com/...`
   - `https://ghp_***@github.com/...` → `https://github.com/...`
2. 复查确认：`.git/config`、`.git` 内部日志/`packed-refs`/`FETCH_HEAD`、`/tmp` 日志与临时文件、shell 历史、`~/.netrc`、`~/.git-credentials`、全局 git config、环境变量 —— **均无残留**。
3. `/workspace/creds` 目录权限从 `755` 收紧为 `700`（文件原已 `600`）。
4. 本次发布使用的临时凭据文件（`/tmp/.ghcred`，权限 600）已 `shred` 删除。

**未执行（按要求）：**

- 未创建新 Token
- 未索取聊天中的 Token
- 未使用已暴露的旧 Token 继续操作
- 未删除 `/workspace/creds/` 下的凭据文件（属用户资产，仅收紧权限）

### P0-4 需要你在 GitHub 执行的操作

**请立即撤销以下 Token。** 它们在多个仓库的 `.git/config` 里以明文长期存在，任何能读那些目录的进程都可获取。

**撤销步骤（classic Token）：**

1. 打开 https://github.com/settings/tokens
2. 在 "Tokens (classic)" 列表中找到对应条目（描述里通常含用途标注）
3. 点击右侧 `Delete`
4. 确认删除

**撤销步骤（fine-grained Token）：**

1. 打开 https://github.com/settings/tokens?type=beta
2. 找到对应 Token → `Delete`

**核对清单（按指纹对照，不显示明文）：**

| 需撤销 | 类型 | 曾在何处 |
|---|---|---|
| `4bcf0d8c` | classic | 6 个仓库 remote + `creds/classic-20261113.txt` |
| `193ce9b3` | classic | `creds/ghp_classic.txt` |
| `ac87d3d7` | classic | `creds/ghp_classic.txt.bak` |
| `18f6e0f0` | fine-grained | `creds/pat_4.txt` |
| `5b4619bc` | fine-grained | `creds/pat_5.txt` |
| `dba0aae8` | fine-grained | `creds/pat_miwen.txt` |
| `bc2f97e2` | fine-grained | `creds/pat_suoyouquan.txt` |
| `7dee59d9` | fine-grained | `creds/pat_wudi.txt` + `_t.txt` + 2 仓库 remote |

**撤销后建议：**

1. 重新签发 Token 时**不要**写进 remote URL，改用：
   - `git config --global credential.helper store`（配 `~/.git-credentials`，权限 600），或
   - 每次推送时用 `GIT_ASKPASS` 临时注入
2. `creds/` 目录里的旧文件建议一并清理或改写为失效占位
3. 检查 GitHub 账号的 **Security log**：https://github.com/settings/security-log
   —— 确认无异常访问记录

### P0-5 其他凭据泄露风险

| 检查项 | 结果 |
|---|---|
| `~/.netrc` | 不存在 |
| `~/.git-credentials` | 不存在 |
| 全局 `git config` | 仅 `safe.directory=*`，无凭据 |
| 环境变量 `GH_TOKEN` / `GITHUB_TOKEN` | 无 |
| shell 历史（bash/ash/zsh） | 无 Token 命中 |
| `/tmp` 下日志与脚本 | 无命中 |
| `.git` 内部（reflog/packed-refs/FETCH_HEAD） | 无命中 |

**残留风险**：`/workspace/creds/` 下的 8 个文件仍含有效 Token 明文（权限 600、目录 700）。这是用户自建的凭据索引，本次未删除。**建议撤销后一并清理**。

---

## P1：发布状态归档

### 源码仓 `wlmosv-png/TGAutoSign`

| 项 | 值 |
|---|---|
| 远端 `master` | `327a197`（**未改动**） |
| 远端 `audit/long-term-stability` | `0aa7287` |
| 标签 `174-1.7.4` | → `e854cfd` |
| 标签 `audit-174-complete` | → `0e504dd` |
| 标签 `rollback-174-preaudit` | → `a02614f` |
| Release 页面 | https://github.com/wlmosv-png/TGAutoSign/releases/tag/174-1.7.4 |

### LSPosed 仓 `Xposed-Modules-Repo/io.github.wlmosv_png.tgautosign`

| 项 | 值 |
|---|---|
| 远端 `main` | `e7869d7` |
| 内容 | README / README.en 同步 1.7.4 更新日志；支持矩阵官网直连版更新为 13.4.0 实测 |
| 说明 | 纯文档仓，不含 APK；下载链接指向源码仓 Release |

### Release 附件状态（本次重新下载复验）

| 附件 | 大小 | SHA-256 | 与发布前对比 |
|---|---|---|---|
| `TGAutoSign-1.7.4-174-release.apk` | 1110968 B | `829072c7dd2156e39bc912bdd17c4c829664b7fda291fe696b8da83254909b85` | **一致** |
| `TGAutoSign-1.7.4-174-src-release.tar.gz` | 4168400 B | `d626f98b013e781c6115573d9d1a5ef08e052d22ca585e9ef11d2635b5bce3a4` | **一致** |

### 标签与构建源码的对应关系（重要）

| 项 | 提交 | 与已发布 APK 的关系 |
|---|---|---|
| 标签 `174-1.7.4` | `e854cfd` | **是已发布 APK 的构建源码**（dex `30d4ee9f…`） |
| 分支 HEAD | `0aa7287` | **不是**已发布 APK 的构建源码 |

**`0aa7287` 与已发布 APK 的差异（已核实）：**

| 特征 | `e854cfd`（= 已发布） | `0aa7287`（HEAD） |
|---|---|---|
| `serializeAutoFound` | **不存在** | 存在（2 处引用） |
| 已发布 dex 中该符号 | **不存在** | — |
| 差异性质 | — | 常量可见性 `private→public` + 抽取纯函数 `serializeAutoFound` |

因此：**`0aa7287` 不得被描述为已发布 APK 的精确构建源码。**
精确构建源码是 `e854cfd`（对应标签 `174-1.7.4`）。

差异为行为等价的重构，但 dex 字节不同，故按发布纪律未替换发布产物。

---

## P2：后续技术风险归档

### 风险 1：APK 文件大小指纹的碰撞风险

**现状**：符号缓存首行写 `__apkSize=<base apk 字节数>`，加载时比对。

**风险**：同一包名 + 同一 versionCode + 同一字节数但内容不同的两个包，指纹无法区分。实践中极罕见（Telegram 每个 versionCode 对应唯一构建），但理论上存在。

**为什么当时这样选**：哈希需读整个 base APK（37MB），在 `install` 主线程路径代价明显；字节数只需一次 `stat`。

**真机已验证**：`__apkSize=38277574` 与 `base.apk` 实际大小一致，写入与比对均生效。

### 风险 2：后续 DEX 段哈希升级方案

**建议方案**：改为只哈希 dex 段（`classes*.dex`），而非整个 APK。

**理由**：
- dex 是混淆名的载体，换渠道/换构建时 dex 必变
- split APK 更新（如 `config.arm64_v8a`）不影响 dex，避免误判
- 只读 dex 比读整个 APK 快（37MB → 约 11MB）
- 比全量哈希便宜，比字节数可靠

**实施位置**：`HostSymbols.persistAutoFound` / `loadPersisted` 的指纹字段。

### 风险 3：`HostCacheTrustTest` 场景⑤（已修复）

**原问题**：该场景自己往 Store 塞 `__apkSize=` 再读回，断言只复读了测试输入，永远绿；真实写入路径无覆盖。

**修复**：抽出纯函数 `HostSymbols.serializeAutoFound(Map<String,String>, long)`，门禁直接断言：
- 首行必须是 `__apkSize=<n>`
- 符号行齐全
- 指纹行不重复

**验证**：变异 M9（落盘时不写指纹行）被捕获。

**注意**：此修复位于 `0aa7287`，**不在**已发布 APK 内。

### 风险 4：长名称候选匹配测试（已补充）

**原问题**：候选池自适应放宽（候选 <500 时 `NAME_MAX` 6→8）无任何测试覆盖。

**补充**：暴露 `MIN_CANDIDATES` / `NAME_MAX_WIDE`，新增 7 条断言：
- 放宽阈值必须大于默认阈值
- 7 字符在放宽阈值下被接受
- 8 字符在放宽阈值下被接受
- 9 字符超出放宽阈值仍被拒
- 6 字符等于默认阈值，应接受
- `MIN_CANDIDATES` 为正

`HostCandidatesTest` 从 30 条增至 37 条。

**注意**：此测试位于 `0aa7287`，**不在**已发布 APK 内。

### 风险 5：变异矩阵的实际覆盖范围

**当前矩阵 8 项，捕获 8，漏检 0。**

| 变异 | 注入内容 | 捕获者 |
|---|---|---|
| M7 | 自愈失败前置置位 `sAutoTried` | `HostHealStateTest` |
| M8 | `forceAutoHeal` 不清退避窗口 | `HostHealStateTest` |
| M9 | 落盘时不写构建指纹行 | `HostCacheTrustTest` |
| M3 | 缓存指纹校验失效 | `HostCacheTrustTest` |
| M2 | 候选准入改回包前缀 | `HostCandidatesTest` |
| M2b | 同上（真实 13.4.0 APK 端到端） | `HostLocateTest`（0/9） |
| M4 | 界面用宿主报数 | `check-account-count.py` |
| M5 | 空回复判成功 | `SignLogicTest` |

**必须说明的覆盖边界（不夸大）：**

- 矩阵覆盖的是**这 8 类特定缺陷**，不是"所有缺陷都能被抓"
- 未覆盖：并发竞态、真实宿主时序、UI 渲染、网络异常路径
- M2b 依赖真实 APK 存在（`/workspace/tg134.apk`）；CI 无此文件时会跳过该条
- 矩阵本身**未接入 `build.sh` 门禁**，需手动执行 `sh tools/mutation-matrix.sh`
- 已发布 APK（`e854cfd`）对应的代码**没有** M9 的测试（该测试在 `0aa7287`）

---

## P3：版本策略

### 本次决定

| 项 | 决定 |
|---|---|
| 创建 1.7.5 | **不创建** |
| 修改 1.7.4 发布产物 | **不修改** |
| 移动发布标签 | **不移动**（`174-1.7.4` 仍指 `e854cfd`） |
| 修改 master | **不修改**（仍为 `327a197`） |

### 纳入下一版本候选的变更

以下两项为**行为等价的重构**，无用户可见改进，暂不单独发版：

1. **`HostSymbols.serializeAutoFound` 抽取**（`0aa7287`）
   - 目的：让缓存序列化可测，修复场景⑤ 空洞断言
   - 用户影响：无

2. **`HostLocator` 常量可见性 + 长名测试**（`0aa7287`）
   - 目的：让 `MIN_CANDIDATES` / `NAME_MAX_WIDE` 可被门禁断言
   - 用户影响：无

**合并策略**：等待有实际用户价值的改进（如 Telegram 新版本适配、签到判定改进、性能优化）一起发布，避免为纯重构单独占用版本号。

### 下一版本建议一并处理

- DEX 段哈希升级（见 P2 风险 2）
- 将变异矩阵接入 `build.sh`（当前需手动跑）
- 补齐 `fixtures/host-test.apk`，让 CI 能跑真实 APK 端到端

---

## 交付核对

| 项 | 状态 |
|---|---|
| 未重建 APK | ✓（`829072c7…` 未变） |
| 未移动发布标签 | ✓（`174-1.7.4` → `e854cfd`） |
| 未修改 master | ✓（`327a197`） |
| 未删除既有测试 | ✓ |
| Token 未出现在本报告 | ✓（仅用 sha256 前 8 位指纹） |
| Token 未写入 git config | ✓（已全部清除） |
| 未创建新 Token | ✓ |
| 未索取聊天中 Token | ✓ |
