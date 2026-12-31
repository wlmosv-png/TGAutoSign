# 更新日志

## 1.7.7 (177) — 2026-12-31

> 本版在 1.7.6 的自动重试链路之上，重写日志体系、刷新命令交互与界面性能、扩充文档，并对签到判定与状态做一轮跨账号一致性的实质加固：回复只记给真正关联到的目标，各账号同群不再互相串判，陈旧回调与过期证据不再污染当前状态。

### 新增功能 · Added

- **TGA 命令停靠条（Canvas 胶囊，全新重绘）**
  *Redrawed the TGA command dock as a canvas capsule.*
  停靠条去掉卡片外壳，改为 Canvas 绘制的主题感知胶囊：左侧 chevron、居中字标加闪烁光标、玻璃质感填充、渐变描边、按压回弹；命令面板按 `random_id` 台账去重，并设冷启动静默窗口；发送消息也按 `random_id` 匹配，杜绝重复开面板。

- **/jmb 终端风拦截动画**
  *Terminal-style intercept animation for commands.*
  为 `/jmb`、`/j`、`/tgas` 增加终端风拦截动画；重发判定改为按消息日期 + rid 台账，应用启动时命令面板不再自开。

- **项目发现卡片与三项目主题对话框**
  *Project discovery card and themed three-project dialog.*
  用本地化的「项目发现卡片」替换原来的 Star 提示；紧凑项目入口点击后展开为主题化三项目对话框。

- **日志模型 v2：通道分离 + 事件码 + 统一查询**
  *Log model v2: channel separation, event codes, unified query.*
  日志拆分为业务 / 系统 / 诊断三个通道，各通道独立命名（`biz-/sys-/diag-`）、独立轮转与配额；新增 `LogRec`（v2 行格式 + v1 兼容解析 + 事件码字段）、`LogPolicy`（配额与落盘判定）、`LogStore`（环形 / 聚合 / 磁盘尾部读取）、`LogSay`（事件码话术表）；日志页新增通道 / 范围 / 诊断三枚筛选芯片，导出口径跟随筛选，诊断流默认关闭。

- **停靠条开关归入外观分区**
  *Dock toggle moved to Appearance.*
  TGA 停靠条开关迁至「外观」分区，开关语义改为明确的开 / 关，保留 `/jmb` 命令兜底。

- **推荐项目原始图标**
  *Original artwork for recommended project icons.*
  新增 `ProjectArtwork`，将 TIMChatExport / WPAForge / ScreenBox 三个推荐项目的原始 PNG 精确字节以 base64 内置进 dex——不下载、不改资源表，40dp ImageView 不染色。

### 改进 · Changed

- **日志降噪与配额治理**
  *Log noise reduction and per-channel quotas.*
  诊断流独立通道且默认关闭（连内存环形都不进），不再与业务日志共用 2MB/天配额；v1 旧文件归入 legacy 通道不污染今日统计；搜索 250ms 防抖，不再每键全量重读磁盘；面板刷新与命令清理降为 DEBUG，音效不响改为每天每账号一条。真机复位基线重启宿主 45 秒实测：从「数百行、99% 假警告」降到 19 行、4 条真警告。

- **界面与渲染性能**
  *Interface and rendering performance.*
  目标列表与日志列表改为虚拟化，绑定快照保留、可见行绘制前错峰；页面构建期间冻结主题（嵌套安全）、目标列表查询批量化、行动画器绑定生命周期、列表内容只测量一次；停靠条脉冲 20fps + 缓存 shader + 去裁剪、单行脉冲 ticker、目标列表固定高度；对话窗口动画关闭、不变的 term 不重建、诊断关闭时跳过汇总。

- **设置说明逐项对齐真实行为**
  *Settings descriptions audited against real behavior.*
  逐项核对每个设置项与实际实现，修正 11 处与行为不符的说明：错开间隔的真实含义、定时关闭时「打开 TG 仍可全天签」、按钮学习与需确认的三条例外、忽略导航按钮同时比对回调 data、宽松模式仍受确认/排除约束、通知区三开关的真实语义、外部通知仅用于手动连通性测试等；结论归档至 `docs/AUDIT-SETTINGS-20261231.md`。

- **文档与首页刷新**
  *Documentation and homepage refresh.*
  README 换上 v11 功能展示与紧凑截图画廊；重写首页的调度、学习与隐私指引，修正过时表述；PRIVACY.md、SECURITY.md、FAQ.md 同步对齐；恢复下载与社区徽章并采用居中落地布局。

### 修复 · Fixed

**命令拦截与停靠条**

- **/jmb 拦截前移到本地消息创建之前**
  *Intercept \/jmb before local message creation.*
  拦截点移到 `SendMessagesHelper` 载荷入口，命令不再先被 TG 本地建消息再拦截；发送前钩子生效时抑制队列重发，避免重复触发。

- **不再吞掉新的 /jmb**
  *Stop suppressing fresh \/jmb.*
  修冷启动懒加载窗口把每条新命令都吞掉的问题；重发按消息日期 + rid 台账判定，并扫描静态 `SparseArray`，让官方客户端能清掉命令气泡。

- **停靠条挂载方式修正**
  *Dock attach fixed.*
  停靠条改通过钩子 `thisObject` 拿到的真实 Application 挂到 `DecorView`——官方 TG 从不注册 activity 回调，旧挂载方式导致停靠条根本显示不出来；同时固定 TGA 宽度，避免第三个字母被裁，配色改为强调色主题感知。

**宿主兼容性**

- **/jmb 拦截不再弹发送错误气泡**
  *Clean \/jmb interception without send-error bubble.*
  新增 NagramX 13.4.6 宿主映射与启动崩溃守卫，拦截路径不再产生发送错误气泡。

- **待确认扫描尊重「忽略今日」**
  *Honor ignored-today in pending scan.*
  被「忽略今日」的目标不再进入待确认扫描；混淆宿主上 `dialogId` 缺失时回退到消息字段解析。

- **fork 宿主映射按精确版本分档**
  *Scope fork host map by exact versionCode.*
  fork 宿主的符号映射按精确 versionCode 分档，避免跨版本误命中；Nagram 崩溃守卫加闸门；发送消息字段缓存，减少重复反射。

**审计与账号状态隔离**

- **账号状态隔离，导入与批量恢复安全**
  *Isolate account state and make imports and batch recovery safe.*
  重构账号状态读写，新增 `DataFiles` 统一数据文件管理、`ConfigImport` 安全导入路径；批量任务（`BatchTask`）增加账号归属与恢复保护；PrefsStore 与 SignStateStore 的账号作用域收紧。新增 `ConfigImportTest`、`DataFilesTest` 覆盖。

- **停止陈旧批量工作并校验缓存账号规则**
  *Stop stale batch work and validate cached account rules.*
  陈旧的批量任务不再继续执行；缓存的账号规则导入时经 `RuleMatcher` 校验，非法规则被拒绝；新增 `BatchRecoveryTest`、`RuleMatcherTest`，扩展 `check-audit-regressions.py` 门禁。

**日志页**

- **日志页结果与稳定性**
  *Log page integrity and stability.*
  恢复目标结果 / 失败的完整展示，增加多账号标签与紧凑布局；回填延后，规避 Nagram 启动崩溃；日志页管道降本，账号 2 的目标可通过标题 `@username` 自动恢复并记住身份，提示信息更清晰。

**自动恢复**

- **自动恢复限定到期目标**
  *Scope automatic recovery to due targets.*
  自动恢复只作用于已到期的目标，不再被手动旁路触发；新增 `check-auto-retry-scope.py` 静态门禁与 `AutoRetryIsolationTest` 用例钉死边界。

**签到判定与状态（r28）**

- **提醒证据、进度、服务端等待与跨天状态隔离**
  *Scope reminder evidence, persist progress expiry, isolate server waits and day-bound retry state.*
  提醒（reminder）证据限定在对应目标作用域内，不再跨目标串用；进度过期时间持久化，重启后不丢失；服务端等待状态独立隔离；重试状态按天边界隔离，跨天残留不再污染当天判定。

- **陈旧回调围栏与队列归属隔离**
  *Fence stale callbacks, isolate queue owners and preserve confirmed success.*
  陈旧回调加围栏，过期回调不再写入当前状态；队列归属隔离，不同发送队列的回调互不干扰；已确认的成功结论被保护，不被后续无证据的回调覆盖。

- **待确认重试加证据门槛**
  *Gate pending retries on evidence, preserve budgets and reject ambiguous peer replies.*
  待确认状态触发重试必须已有证据支撑，无证据不重试；额度预算在重试中保留不被误清；同一会话存在歧义的 peer 回复时拒绝记账，避免误判。

**回复归属与跨账号一致性（r29）**

- **群聊禁止引用不匹配降级**
  *Reject group quote-mismatch fallback.*
  群聊中 bot 引用别人消息回「签到成功」时，长消息链不再降级为会话级关联、主动标成已签；群聊一律按 `REPLY_TO_MISMATCH` 拒绝，私聊保留降级（私聊只有 bot 一个对话方）。

- **多目标只记关联目标**
  *Scope verdicts to the bound target.*
  同一会话挂多个在等目标时收到一条回复，判定只对这条回复关联到的那个目标记账——成功、额度用尽、失败、宽松模式全部收窄，不再一条回复把整排目标都标成已签。

- **去重键带账号前缀**
  *Key dedup by account.*
  判定去重键加入账号前缀（`SignLogic.verdictKey`），两个账号同在一个群时，同一条消息不再被先到的账号处理完后让后一个账号永远判不出，各账号分别判定。

- **多候选消歧两条链统一**
  *Align newest-gap disambiguation.*
  「明显最新鲜的一条」的消歧逻辑抽取为 `SignLogic.newestGapWinner`，长消息链与短消息链共用同一判据，同一场景不再出现两条链两种结果。

- **命中词作用域收窄**
  *Scope hit words to the bound target.*
  判定命中词表从「取该会话第一个目标的词表」改为「取关联到的目标的词表」，避免词表张冠李戴。

### 测试 · Tests

- **回归单测扩充**
  *Regression suite expanded.*
  `ReplyContextBindingTest` 由 44 项增至 64 项；新增 `LogV2Test` 97 项（含真机 v1 原文解析）、`LogRotationTest` 35 项、`ConfigImportTest` 58 项、`BatchRecoveryTest` 47 项、`RuleMatcherTest` 36 项、`ProjectArtworkTest` 21 项；`PendingStateTest` 累计 86 项、`AutoRetryIsolationTest` 累计 49 项、`StageTableTest` 79 项、`StateLeakTest` 149 项、`ReceiveChainTest` 48 项，全部通过。

- **门禁与装机验证**
  *Gates and install verification.*
  完整生产门禁链全部通过：i18n、判定链、跨天、接线、孤儿键、`sent_at_` 新鲜度、写 `last_` 依据、版本四查、签名等；新增 `check-auto-retry-scope.py`，扩展 `check-audit-regressions.py`、`check-pending-state.py`、`check-wiring.py`；APK 以 4 字节对齐重打，证书指纹未变，覆盖安装后装机包与构建产物哈希一致。

## 1.7.6 (176) — 2026-12-29

> 本版围绕「自动完成签到、减少人工干预」重做失败后的重试链路，并修正触发决策、发送节奏与固定时刻约束中的若干缺陷；同时新增批量群发文本与目标会话跳转。

### 新增功能 · Added

- **新增批量群发文本**
  *Added batch text messaging.*
  在管理面板「签到」区新增「群发文本」入口，可为当前账号下的目标批量发送同一段文本，支持任务排队、取消与刷新结算。

- **新增目标会话跳转**
  *Added opening a target's chat.*
  目标列表提供「打开会话」操作，优先使用应用内深链跳转至对应 Bot 对话，失败时回退系统解析链接，不再跳出到外部客户端。

- **新增待确认冷却到期自动解除**
  *Added automatic release of pending-confirmation targets after cooldown.*
  被标记「待确认」的目标不再永久冻结：置位后经过 20 分钟冷却且当日发送次数未达上限时自动解除状态，由心跳重新发送。此前待确认只能由用户手动重试解除。

- **新增自动重试的独立触发通道**
  *Added a dedicated trigger path for automatic retry.*
  自动解除后立即排定一次发送，不再等待下一轮心跳；该通道不受自动检查冷却限制，同时仍受发送次数上限、重试次数上限、退避与账号停用等闸门约束。

### 改进 · Changed

- **自动重试遵守目标固定时刻**
  *Automatic retry now respects per-target fixed times.*
  「自动重试」不再享有手动签到的豁免，设有固定时刻的目标不会因自动重试而提前发送。

- **用户主动打开 TG 不再被自动检查冷却拦截**
  *Opening Telegram no longer gets blocked by the auto-check cooldown.*
  定时关闭且开启上线即查时，每次打开 TG 均立即执行检查与补签；重复触发由 90 秒合并窗口与已签、在途、发送上限闸门约束。心跳、网络恢复等非打开触发的冷却保持不变。

- **固定时刻改为目标级判定**
  *Fixed-time gating is now evaluated per target.*
  账号内只要还存在未设固定时刻的未签目标，就不会因个别目标的固定时刻而整批延后；未到点的目标仍逐个跳过。

- **菜单与图标整理**
  *Menu and icon reorganization.*
  「排除管理」移入「更多功能 → 目标」；文档、日历、账单类图标按描边自适应缩放并内缩重绘。

### 修复 · Fixed

- **修复发送间隔约束在系统冻结恢复后失效**
  *Fixed send spacing failing after the process resumes from system freeze.*
  发送间隔改由真正的发送动作认领槽位控制，相邻发送不少于 1.5 秒；进程被冻结后积压的任务依次执行，不再同秒集中发出触发服务端限流。

- **修复发送触发的账号归属错误**
  *Fixed wrong account attribution for send-triggered checks.*
  网络请求触发的检查改为使用该请求所属的连接账号，不再使用界面当前账号，避免在一个账号的请求中触发另一个账号的签到。

- **修复自动重试重复发送当日已签目标**
  *Fixed automatic retry re-sending targets already signed today.*
  自动重试与「全部签到」使用同一跳过规则，当日已签目标不再被重复发送。

- **修复自动解除后目标被重新标记为待确认**
  *Fixed targets being re-marked pending right after automatic release.*
  解除时同步清理上一轮的发送记录、退避与静默计数、轮次证据及连续未回复计数，并与手动重试的清理范围对齐；「Bot 已回复」这一事实证据保留不变。

- **修复待确认置位时间缺失导致无法自动解除**
  *Fixed missing pending timestamps preventing automatic release.*
  所有待确认写入点均记录置位时间；对缺少该时间的历史数据以当日零点作为起点判定冷却。

- **修复删除目标后残留待确认时间戳键**
  *Fixed leftover pending-timestamp keys after target deletion.*
  待确认时间戳键纳入孤儿键清理范围。

- **修复批量群发长期停留在排队状态**
  *Fixed batch messaging getting stuck in queued state.*
  修正任务状态流转，以及取消、刷新时的结算逻辑。

- **修复槽位等待期间重复触发同一目标**
  *Fixed duplicate queueing of the same target during the send-slot wait.*
  等待发送槽位期间将目标登记为在途，短时间内的重复点击不会再次排入。

### 测试 · Testing

- **补充逻辑测试与源码守卫**
  *Added logic tests and source-level guards.*
  覆盖发送槽位间隔、待确认冷却判定、触发策略（固定时刻与冷却分支）、批量任务状态流转，以及待确认时间戳、自动重试跳过已签、自动重试遵守固定时刻等必须满足的约束。

### 兼容性验证 · Verified hosts

- Telegram 13.4.6 (74211)

## 1.7.5 (175) — 2026-12-15

> 本版重构签到回复判定体系，将「签到语境」与「成功证据」分离：签到语境由触发动作与回复关联建立，不再强制要求回复文本包含签到关键词；同时保留全部失败、否定、公告、教程等安全守卫，杜绝关联推测或模糊完成词造成的假成功。

### 判定体系 · Verdict

- **重构签到回复判定，将签到语境与成功证据分离**
  *Reworked sign-in reply verdict to separate sign context from success evidence.*
  此前判定要求回复文本本身包含签到关键词（签到/打卡/领取等），导致 Bot 已真实签到、但回复不含签到词时被误判为「判断不出」。现在签到语境由触发动作建立，不再依赖回复文本中的关键词。

- **新增回复关联上下文透传，覆盖全部判定入口**
  *Added reply-association context pass-through across all verdict entry points.*
  为判定引擎注入回复关联方式、任务在途状态与关联证据等级；就地对答、规则测试器、短消息、长消息链四条入口统一透传，避免遗漏路径静默退化。

- **新增可靠关联的语境放行裁定**
  *Added a context-release decision for reliable reply association.*
  仅消息级精确关联（引用回复对上发出消息）与「绑定 Bot 且当前任务在途」两类关联可补足签到语境；会话时间窗、兜底、多候选冲突等启发式关联一律保守不放行。

- **新增动作完成类成功证据**
  *Added action-completion as a success evidence class.*
  在可靠关联补足语境的前提下，「操作成功」「已完成」「已处理」「办妥」等陈述动作完成、但不含签到关键词的回复可识别为签到成功；不再依赖逐 Bot 追加关键词。

- **明确受理与完成的边界，受理不判成功**
  *Clarified the boundary between acknowledgment and completion; acknowledgment is not treated as success.*
  「收到」「好的」「已受理」「正在处理」等受理类回复不判为成功，维持「判断不出」并进入待确认流程，杜绝把请求受理误判为签到完成。

### 安全守卫 · Safety

- **保留并强化失败证据优先级**
  *Preserved and reinforced failure-evidence priority.*
  明确失败、永久失败、次数耗尽、未完成等判定阶段优先于成功侧；关联绑定不能推翻失败证据。

- **保留否定、公告、教程、帮助、面板过滤**
  *Preserved negation, announcement, tutorial, help, and panel filtering.*
  关联语境放行仅摘除「回复必须含签到词」这一层，其余安全守卫原样生效，公告、教程、帮助文本不会因关联被误判为成功。

- **强化持久化安全门控**
  *Strengthened persistence safety gating.*
  仅合法成功判定进入签到成功持久化流程；受理、判断不出、失败等结果不更新签到状态、成功统计与任务游标，避免误持久化。

### 测试与验证 · Testing

- **新增触发语境绑定专项测试**
  *Added dedicated tests for trigger-context binding.*
  覆盖可靠关联与完成词、受理回复、失败回复、延迟回复、多账号、多任务并发、公告与教程等场景，同时校验判定结果、证据等级与持久化门控。

- **完成真机运行验证**
  *Completed on-device verification.*
  验证修复版本安装、模块运行、既有判定链与安全闸门；确认真实签到成功可识别、菜单与命令类回复不被误判为成功，多账号隔离与重试行为正常。

> 本版针对两类问题进行修复：Telegram 13.4 起宿主内部类结构调整导致的兼容性失效，以及多账号场景下账号数量与签到目标统计不一致。

### Telegram 兼容性 · Compatibility

- **重构宿主内部符号识别机制，降低对固定包名结构的依赖**
  *Reworked internal host symbol identification to reduce reliance on a fixed package structure.*
  Telegram 13.4 将业务类移出原命名空间后，符号识别会整体失效；现在可正常识别。

- **优化符号缓存机制，增加宿主构建指纹校验**
  *Improved the symbol cache with host build fingerprint validation.*
  缓存记录宿主构建指纹，在换包或换渠道后降低缓存误用风险。

- **改进符号解析失败后的自动重试与恢复机制**
  *Improved automatic retry and recovery after symbol resolution failures.*
  符号解析失败后可自动重试并恢复，连续失败时做退避，避免反复扫描占用资源。

- **增加宿主结构解析超时控制，完善异常处理**
  *Added a timeout for host structure parsing and improved exception handling.*
  异常情况下不会长时间阻塞。

- **优化兼容性诊断信息，便于定位宿主版本变化引起的问题**
  *Improved compatibility diagnostics for locating issues caused by host version changes.*

### 多账号管理 · Multiple accounts

- **修复部分环境下账号数量统计异常的问题**
  *Fixed incorrect account counts in some environments.*

- **统一真实账号槽位的识别与统计口径**
  *Unified the source of truth for real account slots and their statistics.*

- **改进非连续账号槽位的识别与处理**
  *Improved detection and handling of non-contiguous account slots.*
  部分客户端登录多个账号时槽位编号不连续，此前可能导致读取到错误账号的数据。

- **修正宿主账号数量异常上报导致的虚假账号条目问题**
  *Fixed phantom account entries caused by abnormal account counts reported by the host.*

### 签到目标与数据展示 · Targets and data display

- **修复账号统计与签到目标数量不一致的问题**
  *Fixed inconsistency between account statistics and target counts.*

- **优化多账号场景下的数据统计一致性**
  *Improved data consistency in multi-account scenarios.*

- **完善账号识别及诊断信息**
  *Improved account identification and diagnostic information.*
  日志中分别标注实际账号数与宿主上报数。

### 稳定性与测试 · Stability and testing

- **增加宿主兼容性回归检查**
  *Added host compatibility regression checks.*

- **完善账号识别与候选匹配测试**
  *Improved tests for account identification and candidate matching.*

- **增加异常场景下的安全处理检查**
  *Added checks for safe handling in abnormal scenarios.*
  宿主安装包缺失、损坏或结构不完整时，模块安全降级而非产生错误结果。

- **将相关检查纳入构建验证流程**
  *Integrated the above checks into the build verification pipeline.*

### 兼容性验证 · Verified hosts

- Telegram 13.3.1 (73461)
- Telegram 13.4.0 (73711)

## 1.7.3 (173) — 2026-11-29

> Telegram 13.2.0 起 R8 会重排 `org.telegram.messenger.*` 的类名，而同一版本的不同渠道（Play 版 / 官网版）混淆名**也不相同**。本版把「自动适配」真正打通：宿主更新后模块自己解析、自己记住，不再依赖随版本维护的映射表。同时修掉四个会导致「回复了却判不出」「账号数虚高」的判定与状态缺陷。

### 修复 · Fixed

- **Telegram 13.3 上账号数虚高（2 个账号显示 4 个）**
  *Account count inflated on Telegram 13.3 (2 accounts shown as 4).*
  13.3 的 `UserConfig` 上存在两个「静态无参返回 int」的方法，结构解析要求候选唯一，
  于是恒失败 → 回退到「扫 prefs 里最大的 acc 索引 + 1」。真机槽位是 `[0,3]`，
  最大索引 3 → 返回 4，而实际只登录了 2 个。
  这个虚高值还会一路传到 `MessagesController.getInstance(3)` → 返回 null → 签到整条链断掉。
  现改为逐槽位判定 `UserConfig.getInstance(i).getCurrentUser() != null` ——
  这是该类上唯一「实例无参返回 TLRPC$User」的方法，结构可唯一判定，且不依赖混淆名。

- **非连续槽位下的遍历遗漏**
  *Traversal missed non-contiguous account slots.*
  多处仍按「账号数量」遍历 `0..N-1`。槽位为 `[0,3]` 时，`acc1_`/`acc2_` 是空号白跑，
  而真正有目标的 `acc3_` 有时遍历不到。现统一遍历真实槽位数组。

- **同一版本号的两个渠道混淆名不同，映射表按版本分档必然失配**
  *Two channels of the same version use different obfuscated names; per-version mapping cannot work.*
  实测 Telegram 13.3.1：Play 版（73461）是 `tp/vs/c1/y10/pz/es/h5/nz/b20`，
  官网版（73469）是 `pp/ss/e1/a20/rz/as/g5/pz/c20` —— versionCode 只差 8、同一档位，
  9 个名字**没有一个相同**。更糟的是官网版那 9 个名字在 Play 版包里**全都存在**，
  只是每个都是别的类，弱契约校验会放行 → 拿到错类 → 全链失配。
  现改为按「包名 + 档位」匹配，并给档位加上界，超出即交给运行时自愈。

- **运行时自愈从未真正执行**
  *Runtime self-healing never actually ran.*
  自愈的唯一调用入口是 `initBusiness()`，它挂在 `Application.attach` 里 —— 主线程。
  上一版为规避 ANR 写成「主线程直接返回 null」，于是预解析 100% 只走映射表，
  自愈一次都不执行。映射表没有新版本档 → 全盘失配 → 表现为「Telegram 一更新就用不了」。
  现改为：有缓存直接读；无缓存则起后台线程扫描并立即返回（不等待、不卡 UI）；
  扫描完成后清缓存并落盘。这是本版最重要的一条。

- **自愈结果不落盘，每次冷启动重扫**
  *Self-healing results were not persisted, forcing a rescan on every cold start.*
  自愈要解析约 22000 个类（70~430ms）。现把「包名 + versionCode → 9 个真实类名」
  写入偏好设置，同版本下次启动直接命中，零扫描（实测 0ms / 0 类）。

- **主线程扫描宿主 dex 导致 Telegram 卡死**
  *Scanning host dex on the main thread froze Telegram.*
  dex 解析是纯 IO + 解析，在主线程上会把 `Application.attach` 卡到 ANR，
  表现为「Telegram 打不开」。现主线程永不扫描，只投递后台任务。

- **解析失败被永久缓存，挡住后续恢复**
  *Failed lookups were cached permanently, blocking later recovery.*
  冷启动早期拿到 null 后被记成 MISS，即使自愈已恢复也挡在前面，
  表现为「NC/UC 都 ✓，只有 MC 恒 ✗」。现只缓存成功结果。

- **父类为 Object 的结构契约恒真，会放行错类**
  *Contracts checking only "superclass is Object" were always true and admitted wrong classes.*
  这类契约对任何顶层类都成立，证明不了身份。旧写法在「自愈无结果」时直接放行，
  正是跨渠道拿到错类的成因。现改为「没有自愈证据就不放行」。

- **生产判定链用「首个命中」，与另外两处「最强匹配」不一致**
  *The production verdict chain used first-match while two other chains used strongest-match.*
  自定义词表中「成功」排在「签到成功」之前时，生产链先命中泛词「成功」，
  泛词必须过成功形态判据，回复尾部带一句「📝 使用说明」就判不出。
  而生产路径正是这条链，于是单测通过、线上失效。现三处统一为最强匹配。

- **「签到成功，抽奖冷却中」被判不出**
  *"Sign-in succeeded, lottery cooling down" was judged inconclusive.*
  `verdictDetail` 对非结论词是整条拦截，只要含「冷却/稍后/排行/已有」任一就丢弃，
  前半句明明是结果。现改为对象识别：只有「当前签到冷却」才判不出，
  其他业务冷却 / 下一次提醒 / 历史统计一律放行。

- **归类原因在重试后永久不可见**
  *Classification reason became permanently invisible after a retry.*
  `markReason` 写 `result_` 却不写 `result_round_`，而读取方按轮次隔离，
  重试一次（round 1→2）后就被判成「旧轮」丢掉。而它的用途恰恰是
  「还没发出请求就失败」这种必然要重试的场景。现与 `markResult` 保持一致。

- **重试计数跨天不归零，第二天永久「重试已用尽」**
  *Retry counter did not reset across days, causing a permanent "retries exhausted" state.*
  `markFailed` 直接读累计值加一，从不判断 `retryDay_`，而该键写了却无人读取。
  某天涨到上限 3 后当天未成功，第二天 `Math.min(4,3)` 恒为 3，计数再也涨不动也永不回落。
  现按日戳判天归零。

- **删除目标后重新添加同一个 bot，会继承旧的重试状态**
  *Re-adding the same bot after deletion inherited stale retry state.*
  孤儿键清理表漏了 19 个 per-target 前缀（含 `retry_` / `round_` / `result_round_` 等）。
  漏 `retry_` 最直接：新目标一创建就被判「今日重试已用尽」，当天怎么点都不发。现已补齐。

- **重启后首次判定误报「链路不健康」**
  *False "unhealthy chain" report on the first verdict after a restart.*
  「观察链路健康」标记只在锚点挂载后与私聊判定路径写入，**长消息链不写**。
  真机实测：重启后有 6 条回复经长消息链判成功，界面仍显示
  「已发出但未得到结论，且当前观察链路不健康」—— 用户以为没回复，其实已签上。
  现只要有 update 到达即标记链路健康。

### 变更 · Changed

- **构建版本号定为 1.7.3 (173)**
  *Build version locked to 1.7.3 (173).*
  线上最新 Release 为 `172-1.7.2`，本版按规则取 +1。

### 测试 · Tests

- **单测覆盖判定与状态层**
  *Unit tests cover the verdict and state layers.*
  `HostSymbolsTest` 76 项、`ReceiveChainTest` 48 项、`PendingStateTest` 43 项全部通过。
  新增「恒真契约在无自愈证据时被拒绝」用例。

### 已知限制 · Known limitations

- 结构自愈依赖读取宿主 APK。若某些定制客户端把 APK 放在不可读位置，
  自愈不可用，此时只能退回映射表（会明确输出「宿主未适配」）。
- 首次遇到未收录的新版本时，冷启动的第一次判定可能仍走映射表并失败；
  后台扫描完成后自动恢复，无需手动操作。

## 1.7.2 (172) — 2026-11-13

> Telegram 13.2.0 起 R8 会重排 `org.telegram.messenger.*` 的类名，依赖类名的钩子随之失效。本版引入运行时符号自愈：宿主更新后模块自行重新解析，不再依赖随版本发布的映射表。

### 新增 · Added

- **宿主符号运行时自愈**
  *Runtime self-healing of host symbols.*
  直接解析宿主 APK 的 dex（纯字节解析，不加载任何类），按结构指纹在运行时重新定位
  `MessagesController` / `NotificationCenter` / `UserConfig` 等 9 个核心符号（实测 21932 个类耗时 110ms）。
  映射表保留为快路径，仅在其失效时触发。验证方式：将映射表人为置为旧版本后启动宿主，
  自愈 9/9 命中，锚点 A/B 与发送端全部挂载。
- **符号解析失败时输出明确状态**
  *Explicit status when symbol resolution fails.*
  符号全部失配时不再输出「注入成功」；现输出未适配告警，`/jmb` 链路自检行同步标红。

### 修复 · Fixed

- **APK 条目未对齐导致 Android 11+ 拒绝安装**
  *Fixed misaligned APK entries that made Android 11+ reject installation.*
  出包链将 `classes.dex` / `AndroidManifest.xml` 以 STORED 存储但未做 4 字节对齐，
  触发 Android 11+ 的安装校验（`resources.arsc` 须 STORED 且 4 字节对齐）。
  现由打包工具统一处理并逐条回读自检，不合规在出包阶段即失败。
- **判定命中改取最强匹配，不再由词表顺序决定**
  *Verdicts now take the strongest match instead of the first one in the word list.*
  自定义词表中「成功」排在「签到成功」之前时，`🎉签到成功🎉` 会先命中泛词「成功」，
  再被成功形态判据拒绝，最终判不出。现按「非文档句 > 明确结论形态 > 非泛词 > 更长 > 表序」
  排序取最强命中，两条判定链同步。
- **文档类措辞不再吞掉明确结论**
  *Documentation wording no longer swallows an explicit verdict.*
  回复尾部一句「📝 使用说明」曾使整条被判为判不出（补词无效）。
  文档词已从非结论词表拆出，改为在判定构造时剔除。
- **跨天状态泄漏导致目标被永久钉死**
  *Fixed a cross-day state leak that could pin a target permanently.*
  证据戳与「待确认」判据补充日期/轮次绑定：日期或轮次不符一律视为过期，
  不再阻断当天的自动重签。
- **面板公告与额度判断的边界收紧**
  *Tightened verdict boundaries for panel announcements and quota wording.*
  公告守卫收窄；额度类结论仅在命中词紧邻窗口内匹配修饰语，
  不再整条搜索（长推广前缀会使其落入其他业务的语义）。

---

## 1.7.1 (171) — 2026-11-01

> 修复目标固定时刻被全局窗口旁路、面板公告被误判为失败；新增手动撤销「今日已签」。

### 修复 · Fixed

- **目标固定时刻不再被全局窗口旁路**
  *A target's fixed time is no longer bypassed by an all-day global window.*
  全局窗口设 `00:00-23:59`、某目标单独设 `08:00` 时，0 点打开 TG 会把该目标签掉。
  现在设了固定时刻的目标，在其时刻之前绝不签到；时刻之后任一时点打开 TG 都会补签。
  未设固定时刻的目标行为与旧版完全一致。
- **心跳不再绕过签到门禁**
  *The heartbeat path no longer bypasses the sign-in gate.*
  「非定时 + 窗口内」时心跳直接批量签发，不看任何目标时刻 —— 这是上一条的真凶路径。
  现在所有自动批量签发统一走同一个出口，一处设闸全部生效。手动签到不受限。
- **补签时段起点按目标时刻计算**
  *The make-up window start is computed per target.*
  旧实现只取账号窗口起点，导致 05:00 就被判成「补签时段内」，提前签掉 08:00 的目标。
  现在起点取「窗口起点」与「目标时刻」中较晚者，只抬不降；跨天窗口有专门防护。
- **面板公告不再被误判为签到失败**
  *Account panels are no longer misread as sign-in failures.*
  bot 面板里的「会员状态：已过期」曾直接判失败并撤销已签，接着真回复「签到成功」到达时
  目标已被清掉，记成「计入已签（0 条）」。现在内置失败词先过面板形态判断，
  判定链的两处失败分支同步生效（只修一处历史上踩过坑）。用户自定义词仍按用户语义生效。
- **真失败句仍判失败**
  *Genuine rejections are still treated as failures.*
  新增的面板守卫不会吞掉「请先加入频道」「签到失败」这类明确拒绝，
  13 条既有回归用例全部保持通过。

### 新增 · Added

- **手动撤销「今日已签」**
  *Mark a target as "not signed" again by hand.*
  「卡住的目标」面板底部新增「今天已签（可撤销）」列表，每条两个动作：
  「标记未签」清掉已签与全部在途状态；「标记未签并暂停」额外暂停到今天结束，
  明天自动恢复。不涨重试计数、不排退避 —— 这是用户主动纠正，不是判定失败。

### 修复 · Fixed（第二轮：多消息 bot 的通用缺口）

- **已有成功结论后，自动判定不再翻转它**
  *Once a target is signed today, automatic verdicts no longer flip it.*
  多消息 bot 一次签到会连发 2~3 条：第一条「签到成功！」判成功，
  第二条营销语（「恭喜您获取到扩展任务…」）走另一条判定路径，把刚写下的结论撤掉，
  界面于是要求用户「手动标记」—— 而用户明明看到 bot 说了签到成功。
  现在：当天已签 → 自动判定只读不写；要纠正误判请在「今天已签」里手动标记未签。
  这是**通用逻辑**修复，不是针对某个 bot —— 任何连发多条消息的 bot 都受益。
- **已签目标不再进「未识别回复」池**
  *Signed targets no longer enter the unrecognized-reply pool.*
  这是「明明成功了却要我手动处理」的另一个来源：判成功之后 bot 又发一条认不出的内容，
  原实现照样入池并提示用户确认。现在已签的后续噪声只记日志。
- **撤销已签时同步清掉签到时刻**
  *Revoking a sign-in now clears the signed timestamp too.*
  旧实现只清 `last_` 不清 `signed_at_`，留下「有签到时刻却没签」的撕裂态，
  界面上正是「明明成功了却要手动确认」。
- **状态撕裂自愈**
  *Self-heal for a torn signed state.*
  渲染前若发现「今天有签到时刻、但没有已签标记」，幂等补回并留痕。
  用户手动「标记未签」会连时刻一起清，因此不会跟人的判断打架。
- **撤销动作全部留痕**
  *Every revocation is now logged with its reason.*
  此前撤销已签有几条路径不写日志，出问题时查不到是谁撤销的（本次排查就卡在这里）。

### 修复 · Fixed（「请勿重复签到」被判不出）

- **命令式重复提示现在直接判为已签**
  *"Please do not sign in again" style reminders now count as already signed.*
  bot 回「请勿重复签到！」的语义是「你今天已经签过了」，本该算已签，
  却被判成「判不出」丢进待处理让用户手动确认。
  原因有**两重拦截**，只修一处都没用：词表里其实有「重复签到」，
  但 `negated()` 只看命中词前 2 个字符，「请勿」正好落在窗口里 → 被判成否定句；
  即便过了这关，句子后半段常带推广语，`isLikelyAnnouncement()` 又会把它当广告拦掉。
  现在新增独立判据：同时满足「重复/再次」+ 签到动作 + 劝阻口气
  即判已签，且**优先于公告守卫**（它是业务结论，不是营销语）。
  明确失败词优先 —— 出现「失败/错误/已过期」一律不算。
  真实素材验证：旧代码 `V_UNKNOWN(判不出)`，新代码 `V_SIGNED(已签)`。

### 界面 · Changed（撤销与暂停）

- **撤销入口重做：一行一个「撤销」，点开再选**
  *The undo entry is now one compact row per target.*
  上一版把两个大按钮直接铺进列表（18 条就是 36 个按钮，文字被压得读不出），
  现在已签列表是一行一条「目标名 + 撤销」，点开才需要做选择。
- **新增「已暂停」列表 —— 暂停不再等于消失**
  *New "Paused" section: pausing no longer hides a target.*
  旧版点「并暂停」会清掉已签状态，主列表又跳过已暂停的条目，
  于是目标从所有界面消失、只剩长按才能找回 —— 用户反馈「暂停了不能恢复」。
  现在暂停中的目标连同「暂停至 X」一起列出来，每条一个「恢复」。
- **条目操作菜单显示真实状态**
  *The entry menu now shows the actual state instead of a static label.*
  原来是静态的「暂停一周 / 恢复」，用户不知道自己处于哪一态；
  现在暂停中会写明「恢复（当前暂停至 2026-11-02）」。
- **「标记为未签」也进了条目操作菜单**
  *"Mark as unsigned" is also available from the entry actions menu.*

### 工程 · Engineering

- **补签判据新增目标维度重载**
  *The make-up predicate gains a target-scoped overload.*
  旧四参签名保留并委托，既有调用点与单测零改动。
- **门禁补入触发策略测试**
  *The trigger-policy test is now part of the gate.*
  此前该测试文件从未被执行；单测总数 981。
- **13 条真阳性用例**
  *13 regression cases that fail against the pre-fix source.*
  含 4 条取自用户真实日志原文（面板公告 / 真成功 / 重复签到两种措辞）。

## 1.7.0 (170) — 2026-10-30

### 写在最前面 · 关于「本模块往所有群发消息」

一个个跟脑子被狗 x 了一样，**不问出处**。

TGAutoSign 到今天为止的行为，**从来不会在所有群、所有 bot 下、同一时间发送内容一致的签到消息** —— 一次都没有。

真要是它干的，那六条消息该是同一分钟、同一份内容、同一批目标；实际那些消息来自**多个不同账号** —— 这恰恰是账号被盗后拿去投放广告的样子。

麻烦这种没素质的，不要动不动就「哪个傻逼开发的」。

我开发签到模块，是**为爱发电**。**你做了什么？** 天天拿起来那张被狗操过的嘴就在那里叫。

这个模块的本意，是让大家方便地签到各种 bot，**大幅度缩短用户的时间**。

我全仓四万六千行 Java（连文档、脚本一起五万三千行）—— 你去找出**一行**「遍历用户会话挨个发消息」的代码。找得出来，我当场把这个模块**下架**。

还有，我想对这个傻逼说：

**我操你妈。**

![六个互不相干的群，同一时间出现同一条广告 —— 发送者来自多个不同账号](https://raw.githubusercontent.com/wlmosv-png/TGAutoSign/master/docs/clarify-170.png)

*证据：六个互不相干的群、同一时间、同一条广告，发送者来自多个不同账号。*

---

> 自动签到不再依赖你在线：打开 TG 即可补签，窗口外也会按策略执行；
> 多账号配置彻底隔离；判定相关开关的从属关系在界面上写清。

### 修复 · Fixed

- **打开 TG 时自动补签真正生效**
  *Opening Telegram now actually triggers the missed sign-ins.*
  此前该分支在非定时模式下调用的是空转函数（日志写着「立即执行一次」，实际未发送）。

- **窗口外不再一律丢弃**
  *Out-of-window triggers are no longer silently dropped.*
  凌晨等死区时段上线时不会再毫无反应 —— 按账号策略执行、排队或跳过，并留下可查日志。

- **定时模式不再静默早退**
  *Scheduled mode no longer exits silently.*
  「打开 TG / 心跳 / 网络恢复」被时刻表接管时会有明确记录。

- **定时任务不再因切换账号被丢弃**
  *Scheduled tasks survive account switches.*
  任务按创建时锁定的账号判定，切号不再误杀。

- **合并日志恢复限频**
  *The merge log is rate-limited again (60s per account).*

- **多账号自定义词真正生效**
  *Custom judging words now work per account.*
  加词时会给所有账号打开开关；判定时按**目标所属账号**读开关。
  此前同一份词在不同账号/不同路径下行为不一致。

- **判定总闸与兜底档按账号读取**
  *Auto-judge / fallback mode are read per account.*

- **「放行」说明与实现一致**
  *The "allow" description matches the implementation.*
  补上「必须是像签到结果的内容」这一前提。

### 新增 · Added

- **自动判定总闸关闭时的界面提示**
  *The settings page marks dependent options as inactive.*
  总闸关着时，「判不出时」与「使用我的自定义词」会标注「这一项当前不生效」。

- **列表状态给出行动指引**
  *The target list now shows where to turn it on.*
  「判定已关」→「判定已关（去设置打开）」。

### 变更 · Changed

- **窗口外策略明确化**
  *Out-of-window behaviour is now explicit.*
  定时关：任何时间上线都尝试；定时开：窗口内执行、窗口后补签、其余排队。

### 工程 · Engineering

- 新增两道门禁（触发链 G1–G8、判定链 J1–J6），均带真阳性验证
- 单测 1067 项
- 修单元测试脚本参数失效、三个门禁默认扫描路径写死旧副本

## 1.6.9 (135) — 2026-10-28

> 签到状态以 bot 回复为依据。新增单目标固定签到时刻、签到音效、目标名称补全与开屏当日状态摘要。

### 修复 · Fixed

- **已签状态以 bot 回复为依据**
  *Signed status is written only from the bot's explicit reply.*
  签到指令发出仅记录为「已发送」；收到明确签到结果才计入已签，
  未获结论的目标保持等待，不因指令已发出而跳过当天。
- **同一条回复内以结论为准**
  *The conclusion inside a reply takes precedence.*
  成功结论优先于同句中的其他词；纯拒绝类回复判为失败。
- **非结果内容不参与判定**
  *Ads, menus, help text and account panels do not count as sign-in results.*
  此类内容统一归入「未识别」，由用户判断。
- **结果与推广分开识别**
  *Genuine results are no longer discarded as advertisements.*
  回复中附带的推广（如「连续服役 2 天 · 获得盒能 +50 · 邀请好友…」）不影响结论，
  结果有效即计入已签。
- **判定结果与列表显示一致**
  *Verdicts and list display now agree.*
- **图片、贴纸类回复不产生签到结论**
  *Image and sticker replies do not produce a sign-in result.*
  仅在该目标确实在等结论时处理。
- **收藏夹摘要开关按账号生效**
  *The Saved Messages digest switch is evaluated per account.*
  关掉的账号不再收摘要，其他账号不受影响，切换账号后设置保持。
- **「未识别」页面长列表渲染**
  *The unrecognized-replies page renders long lists without blocking the UI.*
- **定时模式下的补签时间窗口**
  *Make-up sign-ins follow the configured schedule window in scheduled mode.*
- **学习词条按层级生效**
  *Learned words apply at the level they are configured.*
  全局、单个 bot、单个目标三级分别生效；列表显示每条词的命中次数与最近命中时间，
  过宽的词会提示删除。
- **本地无该 bot 记录时仍可添加目标**
  *Targets can be added even when the bot is missing from local chat data.*
  可直接填数字 ID 或 @用户名，也可点「解析并填入」自动补全。

### 新增 · Added

- **单目标固定签到时刻**
  *Added: a fixed sign-in time for individual targets.*
  可为单个目标指定时刻（如每天 08:30），未指定的目标仍按全局窗口自动随机安排；
  指定时刻落在窗口外时自动贴到最近的窗口边界，列表中标出实际执行时间，
  当天已过则从次日生效。
- **签到音效**
  *Added: sign-in sound.*
  当天第一次签到成功响一次（多账号各自一次），可开关、切音色、试听，
  也可设为「全部签完再响一次」。静音、勿扰与响铃时段外不响，未响会说明原因；
  音量走通知流。
- **目标名称补全**
  *Added: target names are filled in automatically.*
  取不到资料的目标不再只显示一串编号，判定成功时自动记下名称。
- **开屏当日状态摘要**
  *Added: startup daily summary.*
  每天第一次打开 Telegram 显示今天已签、待确认、未签的数量与窗口状态。

## 1.6.7 (133) — 2026-10-17

> 判定问题不再靠单点猜测：消息入口增至三条，互不依赖，任一失效仍有兜底，
> 并提供只读链路自检，一眼看出卡在模块还是 bot。
> 异常目标全部可处置：签到失败、按钮失效、判不出、未回复等一律给出重试与了结入口，
> 不再只剩「删除目标」一条路。
> 另新增动态表情签到、统一会话选择器，重做账号一览与统计页。

### 新增 · Added

- **链路自检（全部功能 → 调试 → 自诊断 顶部）**
  *Link self-check.*
  只读：不发送任何消息、不触发任何按钮。展示三个消息入口的挂载状态、各自累计接收条数、
  最近一条消息内容、上一次按钮回应的原文。入口全部就绪时，可将故障范围收敛到 bot 侧。

- **第二条独立消息入口（锚点 B）**
  *Second, independent message entry point.*
  除协议层入口外，另挂一条「消息到达」入口，两者互不依赖。客户端更换分支或大版本重构时
  不会同时失效。两条入口共用同一份判定逻辑，不存在口径分叉。

- **「从不应答」状态单列**
  *"Never replies" is now its own state.*
  查询类、菜单类 bot 不产生文字回复。连续 3 日无回复后显示「从不应答（这类 bot 不回文字）」，
  与「今日异常」区分，不再重复提醒。

- **动态表情（骰子）签到**
  *Dice / animated emoji check-in.*
  部分 bot 的签到指令为发送指定表情并结算点数。此前仅以文本形式发送，bot 不予识别。
  现针对骰子、飞镖、保龄球、足球、老虎机、篮球六种表情改用媒体通道发送，
  等价于用户手动点击表情，可正常触发动画与结算。

- **emoji 签到面板（全部功能 → 配置 → emoji 签到）**
  *Emoji check-in panel.*
  预设四种常用表情并支持多选，亦可自行填写任意表情或指令。同一 bot 可登记多条，
  普通签到与特殊签到各成一条目标。支持 shortcode 形式自动转换。

- **统一会话选择器**
  *Unified chat picker.*
  三个添加入口（群签到、私聊机器人、emoji 签到）共用同一选择器。数据源分三层合并去重：
  会话列表（含全部文件夹）、本地用户表、内存用户表。支持按名称、@用户名、数字 ID 实时过滤，
  并提供「全部 / 机器人 / 群组 / 频道」分类。

- **支持直接填写 @用户名**
  *Accept @username directly.*
  添加入口接受数字 ID 或 @用户名。先查本地候选表（离线可用），未命中再走网络解析，
  后台执行并在解析期间给出提示。解析失败时明确告知，不静默处理。

- **命令速查（`/jmb help` 手册第 4.5 章）**
  *Command reference.*
  面板入口支持 `/jmb`、`/j`、`/tgas` 三种等价写法；子命令 `cap`、`emoji`、`log`、`update`
  均已支持中文等价词。

- **捕捉模式开关**
  *Capture mode switch.*
  捕捉武装原仅有超时与捕获成功两条解除路径。现新增命令开关与调试面板状态入口，
  并将超时由 120 秒缩短至 60 秒。

- **「收藏夹摘要」独立开关（设置 → 通知）**
  *Separate switch for Saved Messages digest.*
  每日摘要与连续失败告警原受「签到结果通知」总开关控制，关闭通知即无法保留摘要。
  现两者解耦，可分别关闭。

- **统计页扩充**
  *Statistics page expansion.*
  新增本月月历（日期点阵，标注断签日期）、里程碑（连续天数抵达进度）、
  本周与本月对比（含与上期差值）、各账号健康度徽章、主面板今日战报。

- **签到中心改版（账号一览）**
  *Reworked check-in centre.*
  「签全部账号」页面此前只显示一条总进度，卡住时无从判断原因。现改为按账号分行并补齐交互：
  每行新增「签到这个账号」（只签该账号，不必整轮重跑）、
  「N 条卡住 · 点此查看原因并处置」入口（有卡住项才出现）；
  卡住的条目按真实原因归类展示，每条提供重试、记为已签、忽略今天、补判定词四项处置。
  进度口径同步修正：已签与已出结论（未回复、判不出、发送失败）均计入完成，
  不再因为个别目标卡住而进度永远不满；存在卡住项时进度条转为告警色。

- **账号健康度徽章**
  *Account health badge.*
  账号一览与统计页的每个账号行右侧新增环形徽章，环的填充比例等于该账号连续天数
  相对下一个里程碑的进度，中央显示天数。多账号时可直接横向比较，无需逐行读进度条。

- **使用手册（12 章）**
  *Handbook.*
  教程改写为手册体例，含命令速查全表、常见疑问自查表（症状、原因、处置）与能力边界说明。

### 修复 · Fixed

- **bot 已回复但判定不出、状态长期停在「已发出」**
  *Fixed replies that were received but never judged.*
  `msg_id_` 记录代码从未执行，导致引用回复型 bot 无法关联。已修正；
  同时补齐私聊短消息与消息广播两条入口，三条链路口径统一。

- **按钮回应中的答案被误读**
  *Fixed misreading the answer from callback responses.*
  回调回应中的文字字段才是回答，「是否弹窗」仅为布尔开关。
  旧实现于文字为空时读取布尔值，日志中出现伪答案。现仅读取文本字段。

- **按钮反复失效后状态残留「已发出」**
  *Fixed "sent" marker lingering after repeated stale-button failures.*
  失败计数、归类写入、结果写入三步耦合，前一步异常会跳过后续步骤。
  现三步各自独立，且无论成败均清除「已发出」标记。

- **已签目标半小时内仍被判为「在等结论」**
  *Fixed stale "sent" marker persisting after a successful check-in.*
  收尾清理遗漏发送时刻。

- **按钮型目标收到图片或贴纸被误报「回复判不出」**
  *Image-only replies no longer reported as unreadable.*
  按钮响应常为结果图，文字层仅可读到「图片」。此类目标收到回复即视为已响应。

- **命令菜单被误判为签到结果**
  *Command menus no longer treated as results.*
  首次交互常推送「可用命令 … 使用说明」。现单独识别菜单类回复并跳过。

- **目标列表末尾无法滚动到底**
  *Fixed the last row of the target list being unreachable.*
  高度依赖布局早期读数，且筛选、排序、切换页签后未重新计算。
  现依据对话框内容区实测高度复核，且仅在收窄方向生效，避免布局抖动。

- **全部目标显示「已发出 4999 分钟仍未结案」**
  *Fixed all targets appearing stuck with an absurd elapsed time.*
  发送时间戳无日期语义且跨天不清理，历史残留被当作当日发送记录。
  「需处理」聚合改与状态判定同一口径：仅当日确曾发送且超过时效才计为未结案。
  新增构建门禁，防止同类写法再次出现。

- **模块自身发出的指令被收进「待添加」**
  *Fixed self-sent commands being learned as new candidates.*
  文本指令从未登记为自身请求，按钮登记亦不区分账号。现文本与按钮均按
  账号、对象、内容前缀登记，命中即跳过并消费登记，避免长期占用。

- **点击入口后整个面板消失**
  *Fixed the whole panel closing after using the chat picker.*
  对话框栈超限时按入栈顺序关闭最早项，即主菜单本身。现保留栈底层，仅回收中间层。

- **定时日志与实际执行时间不符**
  *Fixed misleading timer log wording.*
  延迟数小时仍记录为「到点签到」。现如实标注计划时刻与实际延迟；
  延迟超过 30 分钟时额外告警，提示后台限制的排查方向。

- **纯表情口令在群聊中无法学习**
  *Fixed pure-emoji commands not being learned in groups.*
  装饰符剥离会丢弃全部表情，导致口令判定为空。现按码点识别符号类字符。

- **添加目标后弹出「已发起签到」**
  *Removed redundant toast when adding a target.*
  添加流程成功时不再提示，失败类提示仍然保留。

- **宽松模式下非签到回复被判成功**
  *Loose mode no longer accepts replies for targets not sent today.*
  宽松模式原对任意回复判定成功，浏览其他菜单亦会触发提示。
  现要求该目标当日存在发送记录。

### 优化 · Improved

- **错误处置统一收敛**
  *Unified handling for abnormal states.*
  签到失败、按钮失效、回复判不出、bot 未回复、结果未知、判定已关、已放弃、退避中、
  从不应答等状态，一律提供「重试、记为已签、忽略今天」处置入口，
  不再出现仅可删除目标的情形。该约束已固化为构建门禁。

- **需处理口径统一**
  *Unified "needs attention" criteria.*
  聚合条计数、目标列表筛选、状态判定三者此前各自实现，存在口径差异。
  现收敛至单一判据。

- **手动触发的闸门修正**
  *Manual triggers no longer blocked incorrectly.*
  手动重试与测试此前受「待确认不再自动重发」限制，导致无法重新发送。现手动路径放行。

- **跨账号复制**
  *Cross-account copy.*
  群与频道目标复制失败已修正；访问凭据一并携带，目标账号无需预先与该 bot 会话。

- **多账号回复判定**
  *Multi-account reply attribution.*
  全账号签到时，非当前账号的回复此前无法归因，状态停留于「已发出」。

- **界面一致性**
  *UI consistency.*
  处置面板改为自持，处理完毕停留在本窗口；进度条分母口径修正；
  删除确认改用模块内对话框样式。

- **单账号签到无反馈、进度分母虚高**
  *Fixed missing feedback for single-account signing and inflated progress denominators.*
  「签到这个账号」触发后界面无变化，用户无法判断是否已发出；进度分母将冻结与排除的
  目标一并计入，导致进度条无法到达满值。现两者均已修正。

- **文案与提示语**
  *Copy and prompts.*
  界面文案中英映射补齐；签到结果提示按账号聚合，同类提示设去重窗口。

## 1.6.6 (132) — 2026-10-13

> 多账号用起来更省心了：配置各管各的，复制过去就能签，删除也不会再连累别的账号。
> 顺带把 AyuGram、Nnngram 接进来，一键多挂两个客户端。

### 新增 · Added

- **支持 AyuGram、Nnngram 客户端**
  *AyuGram and Nnngram clients are now supported.*
  作用域里已加入 `com.radolyn.ayugram` 与 `xyz.nextalone.nnngram`，
  装上后在 LSPosed 里勾选对应客户端即可。

### 优化 · Improved

- **多账号配置各自独立**
  *Per-account settings.*
  定时、窗口、补签、主题、按钮学习、判定词、通知等，一个账号一份，互不干扰。
- **复制目标更省事**
  *Copying targets is now one step.*
  复制到别的账号后可以直接签到，不用再手动挨个打开对话。
- **多账号下更流畅**
  *Smoother with multiple accounts.*
  优化了几处配置读取，切换账号、打开面板更跟手。
- **应用图标与说明**
  *App icon and description.*
  LSPosed 模块列表里正常显示。

### 修复 · Fixed

- **设置保存更可靠**
  *Settings now persist.*
  重启 Telegram 后设置保持原样。
- **删除目标范围更准**
  *Deleting a target only affects the current account.*
  只作用于当前账号。
- **切换账号显示更准**
  *The target list now matches the current account.*
  目标列表与当前账号严格对应。

## 1.6.5 (131) — 2026-10-10

> 这版一半在修**不报错的毛病**，一半在把界面收拾干净。
>
> 「手动加机器人点了没反应」找到了原因：不是没反应，
> 是它被一道只该管"自动学习"的闸门拦下来了，而且悄无声息。
>
> 「取不到会话数据、要先去发一句话」也是同类 ——
> 兜底那层从来没真正工作过，平时感觉不到，进程被回收时才露出来。

### 修复 · Fixed

- **日志的「易懂 / 详细」记不住**
  *The plain/detailed log toggle was not remembered.*
  以前只改内存，关掉 Telegram 再打开就回到默认档。现在会记住。
- **手动填机器人 ID 点「添加并签到」没反应**
  *Add and sign now could silently do nothing.*
  你亲手填的指令，本来该直接加进去；但模块把它当成"自动学来的按钮"，
  过了一道确认闸。指令只要不像签到词（比如 /qd、自定义口令），
  就被拦下来，而且没有任何提示 —— 看起来就是点了没反应。
  现在手填的一律直接添加，真失败了也会明确告诉你原因。
- **「取不到会话数据，去发一句话才行」**
  *Can't find this chat: the last-resort lookup never worked.*
  最后一层兜底从写下的那天起就没成功执行过：它调的方法在被调用的类上根本不存在。
  平时内存里有缓存感觉不到，一旦进程被系统回收（**凌晨最常见**），
  就只能报这句话。现在这层兜底真的能用了。
- **同一个群里挂第二个签到目标，会把第一个覆盖掉**
  *Adding a second sign-in target to the same group overwrote the first.*
  群目标的编号以前是写死的，同群第二个直接顶掉第一个，
  第一个的签到记录还会变成没人管的残留。
- **同一个群，少写一段 ID 加过一次，就变成两个目标**
  *The same group added twice with different id formats showed up as two targets.*
  这种重复现在会在目标列表里标记出来（**重复?**），一眼能看见。
- **同一个群里两个目标，回复永远判不出**
  *With two targets in one group, replies could never be matched.*
  以前多个候选时干脆不判、也不缩小范围，于是永远卡住。
  现在如果其中一个明显是刚发的，就认它。
- **切到日志页会闪一下**
  *Switching to the log tab flickered.*
  高度先给一次、之后又改三次，中间那一下就是闪。
- **日志框比目标列表矮一半，没日志时更矮**
  *The log box was half the height of the target list.*
  高度以前按屏高写死，且内容少还会再缩。现在和列表一样高，空日志也一样。

### 新增 · Added

- **群目标终于显示群名了**
  *Group targets now show the group name.*
  「今日计划」里以前只显示一串数字，现在显示群名，
  并带「群 / 机器人」「回调 / 指令」小标记，一眼分清是什么。
- **添加目标改成两步**
  *Adding a target is now two steps.*
  先选「在哪里签」（私聊机器人 / 群·频道），再选「它要什么」（点按钮 / 发指令）。
  每项都带真实例子。以前三步混在一起，「群 + 点按钮」这种组合没地方放。
- **数据里多了「签到统计」**
  *New: sign-in statistics.*
  累计天数、连续、近 7 天 / 近 30 天，以及今天的**结果分布**
  （已签 / 失败 / 判不出 / 没回复 / 按钮失效 / 待签），
  还会列出"哪些目标判不出来、为什么"—— 直接告诉你该去补哪条判定词。
- **数据里多了「清空日志」和「数据清理」**
  *New: clear logs and clean up leftover state.*
  数据清理能手动触发一次残留状态清理，那些残留会让重新添加的目标
  **一加就显示已签**。
- **目标管理按用途分组，删除单独隔开**
  *Target management is grouped by purpose.*
  「签全部账号」是会**立即往外发消息**的动作，不再和改配置的按钮混在一起；
  「删除目标」用红色描边并写明不可撤销，不再和「添加」长得一样。
- **8 套配色，点了当场生效**
  *Eight color themes, applied instantly.*
- **签到成功后的动效**
  *Animations on a successful sign-in.*
  回调按钮是闪电脉冲，文本指令是进度环；状态条会呼吸，
  列表是依次落入而不是整片刷出来。

## 1.6.4 (130) — 2026-10-08

> 这版主要在补一件事：**让群里签到的机器人回复，能被认出来。**
>
> 之前群签到一个很别扭的状态是「消息发出去了，机器人也回了，模块却说没等到回复」，
> 于是永远显示未签，第二天还得手动补。这版把整条链路走通了。
>
> 另外修了一批**会让你不知不觉断签**的判定错误 —— 这类问题最麻烦，
> 因为它不会报错，你只是某天发现漏了一天。

### 修复 · Fixed

- **机器人发个「签到规则」都可能被判成签到成功**
  *A bot's "rules" or "stats" message could be mistaken for a successful check-in.*
  这类话里常带「积分」「奖励」「已」这些词，跟「签到」凑在同一句里，
  以前就算签到成功了 —— 当天不再补发，第二天才发现断签。
  现在只认真正表示结果的说法。
- **群里机器人回复了，模块却说没等到**
  *In groups, the bot could reply and the module still reported "no reply".*
  群聊和私聊的消息格式不一样，模块在两处地方按私聊的格式去读，
  读不到就整段跳过。结果是**群签到长期发得出去、认不出结果**。
- **群里别人签到，算到了你头上**
  *Someone else checking in could be credited to you.*
  上一版为了照顾「手动发起的签到」放宽了判断，但那个条件只看群里挂了几个目标，
  不看是不是你发的。别人签到、机器人一回复，就记成你今天签过了。
- **群 ID 少写一个「100」，这个群就永远认不出**
  *A group id missing the "100" prefix could never be matched.*
  超级群的完整 ID 是 `-100` 开头，少写一段也能存进去、也能发得出去，
  但机器人回复永远对不上号。现在两种写法都认，**不用删掉重加**。
- **机器人说「次数已达上限」，被当成没签上**
  *"Daily limit reached" used to be treated as not signed in.*
  会这么回的机器人，多半是在说你今天已经签过了。以前判成没成功，
  模块就继续按重试节奏发 —— 同一句话反复刷，反而容易把账号刷进机器人的风控。
  现在这种算签到成功。
- **自己发的签到，跑到「未识别回复」里等你判断**
  *Your own command could show up in the "unrecognised replies" list.*
  「这条是不是我发的」原本靠账号信息判断，取不到时就失效了。
  现在改用消息自带的标记，不依赖任何外部信息。
- **待添加列表里，同一条内容越滚越长**
  *One entry in the pending list could keep growing.*
  它按机器人归类，同一个机器人点了几个按钮就被拼进同一条，越接越长。
  现在一个按钮就是一条。
- **被拦下的按钮直接消失，找不回来**
  *A filtered button used to vanish with no way back.*
  被当成「导航按钮」或被排除规则挡下的按钮，以前直接丢掉、界面上毫无痕迹，
  判断错了你只能手动加。现在它们会进待添加列表并写明原因，可以加也可以忽略。
- **群里聊到「签到」两个字也被收集**
  *Mentioning "check-in" while chatting could be collected.*
  群里天天有人聊签到。现在群聊里额外要求那句话**像一条口令**，
  「每日签到」算，「谁找找 我修复群聊签到」不算。私聊不受影响。
- **打开日志会闪一下**
  *Opening the log page flickered.*
  页面高度先设一次、布局后又改了三次，中间还夹着一次多余的滚动。
- **目标列表和统计页，最后一行永远看不到**
  *The last row could be cut off in the target list and stats.*
  滚动区给自己留的高度比对话框实际能给的更大，多出来的部分被直接裁掉。
- **「未识别回复」页点一下卡一下**
  *The review page stuttered on every tap.*
  每点一次都要把整页重做一遍。现在只动被点的那一条。
- **待添加显示「1 个」，点进去有好几个**
  *The pending badge said 1 while several items were waiting.*
- **Turrit 装上模块却不生效**
  *The Turrit client was installed but the module never took effect.*
  适配名单有三处，其中一处漏了它。
- **机器人说「签到失败，详见规则」被判成无法判断**
  *"Check-in failed, see the rules" could be treated as unknown.*
  带「说明」「规则」字样的回复里也可能藏着真正的失败，不能一律当没看懂。
- **「不是签到成功」这种带否定的话会被判错**
  *Negated phrasings could be misjudged.*
- **机器人说「已封禁/禁止参与」被当成无法判断**
  *"Banned / blocked" replies were classified as unknown.*
  这类说明天再试也没用，应该直接算失败。
- **更新下载更稳了**
  *The in-app updater got safer.*
  跳转最多 5 次且只走 https；文件先标记为「写入中」，校验通过才落盘；
  大小和服务器声明比对；校验值缺失时不再假装没事，会明确告诉你「未校验」。

### 新增 · Added

- **「未识别回复」页重做**
  *The review page got a full redesign.*
  以前满屏「判定词」「加入成功词」「全局/这个bot/这个目标」，看完不知道该干嘛。
  现在整张卡就一句人话：**机器人回复了这段 —— 看到它算签到成功吗？**
  按钮也说清了动作（「算成功，记住它」），长回复默认收起，
  生效范围改成一行下拉并写明后果。
- **机器人认不出的回复，可以教它**
  *You can now teach it replies it can't read.*
  教一次，以后同类回复自动生效，不用每天重复确认。
- **点按钮不再「点什么学什么」**
  *Tapping a button no longer learns everything.*
  以前点下余额、点下返回，也会被当成签到目标。现在会先进「待添加」让你确认。
  设置里可以关掉；天天用的机器人也能加进「必学规则」豁免。
- **确认新目标时，可以顺手记住「以后怎么办」**
  *Confirming a candidate can also remember what to do next time.*
  两个勾选：「以后这个机器人的按钮都自动加入」「都不再问」。
- **像签到的按钮直接学，其余才问你**
  *Sign-in-like buttons are learned automatically; the rest are asked about.*
  「积分商城」「奖励规则」这类查询入口不会被误当成签到按钮。

## 1.6.3 (129) — 2026-10-05

> 这一版有两件事：**把「按钮学习时灵时不灵」的真正原因挖出来了**，
> 以及**把界面从"到处都是框"重做成一套有层次的语言**。
>
> 前者是个藏了很久的坑：模块能挂上 hook、日志里一切正常，
> 但用户真点按钮时判定悄悄失败 —— 因为类型名比对的**大小写**对不上。
> 后者来自一轮轮截图反馈：从「条目操作」到「设置页」，
> 每个页面都重新想过一遍"这里到底该不该有边框"。

### 修复 · Fixed

- **按钮学习失效（本版最重要）——类型判据大小写敏感**
  *Button learning was broken: the type check was case-sensitive.*
  声明类型是 `TL_keyboard$KeyboardButton`（大写 K），运行时实例却是
  `TL_keyboard$TL_keyboardButtonCallback_layer228`（小写 k）——
  于是 hook 装得上、界面一切正常，用户真点按钮时却取不到按钮对象，**静默不学习**。
  现有 `isKeyboardButtonType()`：不分大小写，并沿父类/接口链再找一层。
- **气泡内按钮的回调类在官方版里已不存在**
  *The in-bubble button callback class no longer exists in official Telegram.*
  实测官方 12.10.6（21570 个类）：`org.telegram.ui.ChatActivity` 与
  `ChatMessageCellDelegate` **整个类都不在**、字符串 `didPressBotButton` **0 命中**——
  旧实现按名字精确匹配，必然失效。现改为多候选 + 结构匹配；类不存在降为 info，不再刷错误。
- **`/help` 是句空话**
  *`/help` was promised but never implemented.*
  首次启用的引导提示写着「/help 查看教程」，而代码里只实现了 `/jmb`，用户照发毫无反应。已补上。
- **按钮点了没反应且零日志**
  *Tapping a button could do nothing, with no log at all.*
  `MessageObject` 取不到时整段静默返回；现补可诊断日志。
- **群目标当天重发 13 次**
  *A group target was re-sent 13 times in one day.*
  「已发出」凭据被自己删掉，下一轮又当作没发过。
- **群聊重复发送 / 未识别「今日用尽」**
  *Duplicate sends in groups; the bot's "used up today" reply was not recognised.*
  现能识别该回复，并给发送次数加硬闸。
- **「请求发出」被当成「签到成功」**
  *"Request sent" was counted as "signed successfully".*
  实测某目标按钮全程点不动，当天仍被标记已签。现在成功只由命中成功词产生。
- **漏签根因：判定与落盘不同源**
  *The missed-check-in root cause: two different data sources.*
- **无限递归导致 Telegram 卡死（ANR）**
  *Infinite recursion froze Telegram (ANR).*
  模块自发请求触发了自己的 hook，业务层递归。
- **每日摘要永远发不出**
  *The daily summary could never be sent.*
  唯一触发点是「签到轮次结束」，窗口结束后不再有新轮次就再也不检查；现复用已有心跳。
- **文字冒出「1970-01-01」**
  *Logs showed a fabricated 1970-01-01 timestamp.*
  解析失败时会编造时间；现直接标注解析失败。
- **列表「少一行」与「整块空白」**
  *"One row missing" and "an entire section blank".*
  真因是没滚到底 / 循环体无单行保护（任一目标抛异常即中断整段渲染）。
- **统计页静默丢条目、各处尺寸被裁**
  *The stats page silently dropped entries; sections were clipped.*
  宽度基准曾误用屏幕宽，热力图爆高、柱过宽、账号行截断。
- **开关看起来全是关的**
  *Every switch looked off.*
  原生 Switch 取系统默认色，深色主题下「开」与「关」几乎无法区分。
- **切 Tab 后面板消失（严重）**
  *Switching tabs made the whole panel disappear.*
- **易懂档日志顺序倒置、「首页有、日志页没有」**
  *Plain-mode log order was inverted; the home page showed entries the log page did not.*
- **日历摘要连签虚高、今日状态不可达**
  *Calendar streak was inflated; the "not signed today" state was unreachable.*
- **代码通读发现的四类问题**（空指针保护、边界、计数口径、状态清理）
  *Four classes of issues found in a full code read-through.*

### 变更 · Changed

- **界面整体重做：从「到处是框」改为「靠底色分层」**
  *Full visual rework: from outlines everywhere to layering by surface tone.*
  起因是用户反复反馈「一屏数出十一个框，眼睛没有落点」。
  现确立三级圆角（容器 14dp / 控件 8dp / 徽章药丸）与三档底色
  `surface(0/1/2)`，边界改由**底色明度差**表达而非描边。
- **`termBorder` 本体改为忽略描边参数**
  *`termBorder` itself no longer draws a border.*
  全项目 45 处调用一次到位；确需描边的少数位置改用新增的 `outlinedBg`。
  改本体而非逐处改，是因为上一轮逐个改时漏过一批 —— 且回退只需改这一个函数。
- **按钮分四级**
  *Buttons now have four levels.*
  实心主操作（仅「保存/确认」）· 安静（测试/自检/查看，无实心）· 幽灵（主界面「立即签到」）· 普通浅底。
- **日间色调转暖，浅色模式改用实色分层**
  *The light theme is warmer; light mode now uses solid colours instead of translucent overlays.*
  卡片改纯白、卡内嵌转暖中性、主色加深。半透明叠浅底必然发灰——这是此前"日间不好看"的根因。
- **设置页：多卡折叠 → 顶部锚点条 + 单卡**
  *Settings: from stacked collapsible cards to an anchor bar plus one scrollable card.*
  折叠态四张卡占一屏却只有四行信息，且展开一张会把上面几张挤出屏幕。
- **条目操作菜单：分组卡片 + 唯一主操作**
  *The entry action menu now uses grouped cards with a single primary action.*
- **编辑目标：标签外置 + 模板 chip 按宽度自动折行**
  *Edit target: labels moved outside the fields; template chips now wrap.*
  旧版把整句话塞进 hint，窄屏折三行且输入后即消失；模板 chip 曾单行排七个，第四个起被裁掉。
- **排除管理：改为 ①②③④ 四步工作流**
  *Exclusion manager rebuilt as a four-step workflow.*
  原四段结构一模一样、没有自解释。现每步一句用途 + 子卡片，并新增**规则条数实时计数**。
- **最近动态：时间定宽左列 + 图标槽 + 单行截断**
  *Recent activity: fixed-width time column, icon slot, single-line truncation.*
  旧版时间与正文拼成一串、超长硬截断后由 TextView 折行，一个位变两行。
- **统计页重做**（全部 Canvas 手绘，无图片资源）
  *The stats page was rebuilt, drawn entirely on Canvas — no image assets.*
  环形进度（按净空反算字号）· 90 天热力图 · 趋势折线 · 星期分布 · 多账号对比 · 各目标卡片化 · 滚动到位才播的入场动效。
- **账号一览改版**
  *Account overview redesigned.*
  每个账号一行：实时进度条、末端扫描头、「正在处理」条整条呼吸脉动；1 秒轮询，窗口关闭自停。
- **主面板减法**
  *The main panel was simplified.*
  砍掉三层重复入口，「立即签到」提级为主按钮。

### 新增 · Added

- **规则测试器**
  *Rule tester.*
  粘贴一段机器人回复，用**和实际签到完全相同**的判定链看它会被判成什么，并额外告知是否命中排除规则。
- **Turrit 适配**（`org.telegram.group`）
  *Turrit support.*
  实测 1.9.0.4.2：7 dex / 57774 类、未加固，全部 hook 锚点核验通过。
  该客户端**未做全量 R8 混淆**，类名完整，比官方版更好适配。
- **外部通知**（ntfy / Bark）与**自动备份**（每天首次打开面板执行，保留最近 5 份）
  *External notifications (ntfy / Bark) and automatic backups.*
- **`/help` 命令** —— 打开与 `/jmb` 同一份使用教程。
  *The `/help` command opens the same guide as `/jmb`.*
- **教程全面重写**：按板块折叠，内容按当前实现逐条校对。
  *The guide was rewritten section by section and re-checked against the implementation.*
- **界面主题跟随修复**：开场动画由常驻循环改为一次性，并给用户选择权。
  *The opening animation no longer loops forever, and the user can choose.*

## 1.6.2 (128) — 2026-09-29

> 本版把签到语义统一到用户视角：**发出**与**成功**严格分开，
> 「不知道」成为一等状态，界面与日志都能看出「这一条到底是什么、现在怎么了」。
> 全部改动依据可复现的代码事实与实测日志，不含推测。

### 修复 · Fixed

- **markSignedFromCallback 只写 opt_ 不写 last_（回调按钮签成功但没记录）**
  *markSignedFromCallback wrote only `opt_`, never `last_` — callback sign-ins succeeded but were not recorded.*
- **markFailed 清 sent_at_（防 sweep 误判为「bot 未回复」）**
  *markFailed cleared `sent_at_`, so the sweep no longer misreads a sent entry as "bot did not reply".*
- **ensureTimerPlan 冻结目标不排计划**
  *ensureTimerPlan no longer schedules a plan for frozen targets.*
- **手动签到先清 opt_/pendingSigns，不再被「已发出」拦住**
  *A manual sign-in now clears `opt_`/`pendingSigns` first, so it is no longer blocked by a "sent" marker.*
- **跨天 retry 计数重置，凌晨不再凭空冒「已放弃」**
  *The retry counter resets across day boundaries, so "gave up" no longer appears out of nowhere after midnight.*
- **statusOf 已签判断逻辑被误删导致全显示「已签」**
  *The signed-state branch in `statusOf` had been deleted by accident, making everything show as signed.*
- **typeChip 文字恢复（14dp 图标+文字）**
  *The type chip label is back — a 14dp icon plus text.*

- **「请求发出」被当作「签到成功」**
  现象：按钮点不动、bot 只回一句欢迎语的目标，最终仍显示为已签。
  根因：超时分支以「今天发出过请求」为判据并计入成功。
  实测某目标按钮全程点不动，当天仍被标记已签。
  修复：新增执行结果归类，「已签到」只由「命中成功词」产生；
  发出而未获结论的目标归入「bot 未回复」，等待用户处置。
  该契约由 `SignLogic.countsAsSigned` 承载并有回归用例锁定。

  "Request sent" was treated as "signed in".
  Symptom: targets whose button could not be tapped, and where the bot merely replied with a
  greeting, still showed as signed. Root cause: the timeout branch treated "a request was sent
  today" as success. One target whose button never responded was marked signed that day. Fix:
  an execution-result classification was added; "signed" now comes only from matching a success
  keyword, and a target that was sent but produced no verdict is classified as "bot did not
  reply" for the user to handle. The contract lives in `SignLogic.countsAsSigned` with
  regression coverage.

- **文本指令被直接记为已签，此后 bot 的拒绝再无人处理**
  现象：添加一条文本目标（如随意输入的「付费查询」）后立即显示已签、界面变绿；
  bot 随后回复「请先绑定账号」这类拒绝时，状态不再变化。
  根因：文本分支无条件计入已签，理由是「sendText 没有回执通道，不这样会每轮重发」。
  该前提与实测不符：日志显示文本目标确实收到回复判定
  （`【就地对答】… 返回未命中词表，留给回复判定`、`【回复判定】…`）。
  修复：改用「已发出」标记防重发（它本就是巡检闸门，同样能阻止重发），
  随后与按钮目标走同一套判定 —— 命中成功词则已签、命中失败词则失败、
  认不出则「回复判不出」、超时则「bot 未回复」。

  Text commands were recorded as signed immediately, after which the bot's refusals were ignored.
  Symptom: adding a text target (for example an arbitrary query string) turned it green at once,
  and a later refusal such as "please link your account" never changed the state. Root cause: the
  text branch counted a send as signed, reasoning that `sendText` has no reply channel and would
  otherwise resend on every sweep. The evidence contradicts that: the log shows text targets do
  receive reply verdicts. Fix: a "sent" marker (already the sweep gate) prevents duplicate
  sends, after which the target follows the same judging as button targets — a success keyword
  means signed, a failure keyword means failed, an unrecognised reply is "reply unreadable", and
  a timeout is "bot did not reply".

- **按钮失效的错误归因导致永久放弃重试**
  现象：按钮报失效后，模块提示「该 bot 拒绝程序代点，请改成文本指令目标」并停止重试。
  根因：熔断条件为「第一次失败即判定」，注释称失败是确定性的。
  实测不成立：按钮失效的常见含义是所用消息 ID 已过期，而面板的最新 ID 可用；
  首次失败多因面板尚未推送。被熔断的目标当天稍后仍可签上。
  修复：按面板新鲜度分三种情况 —— 面板新鲜则以最新按钮重发一次；
  面板未就绪则不发必然失败的请求、等待新消息；两者皆否才归类「按钮失效」。
  同时删除上述错误提示。

  Wrong attribution of expired buttons caused permanent retry abandonment.
  Symptom: after a button reported an error the module advised "this bot refuses programmatic
  taps, switch to a text-command target" and stopped retrying. Root cause: the breaker tripped
  on the first failure, on the claim that the failure was deterministic. The evidence does not
  support it: expired buttons usually mean the message ID in use is stale while the panel's
  newest ID is available, and a first failure often just means the panel has not arrived. A
  tripped target was still signed later that day. Fix: classify by panel freshness — resend
  once with the newest button when the panel is fresh; send nothing when it is not ready and
  wait for the new message; only otherwise classify as "button expired". The misleading advice
  was removed.

- **手动重试不清失效计数，重试很快被历史计数吃掉**
  现象：连续点「重试」时失效次数持续累加（实测四秒内从第 4 次到第 6 次），重试如同无效。
  根因：重试未清按钮失效计数，而每次重试又会触发一次失效。
  修复：手动重试视为明确要求「再试一次」，同时清零该计数。

  Manual retry did not clear the expiry counter, so retries were quickly consumed.
  Symptom: tapping retry repeatedly raised the expiry count (from 4 to 6 within four seconds in
  one measurement), making retries ineffective. Root cause: retry reset the retry counter but
  not the expiry count, and each retry triggered another expiry. Fix: a manual retry counts as
  an explicit "try again" and now clears that counter too.

- **归类码与既有字段冲突，导致归类丢失**
  现象：用户处置过（确认/重试/忽略）的目标，状态退回含糊文案。
  根因：归类码写入了一个既有语义为「日期|处置动作」的字段，用户一处置即被覆盖，解析失败。
  修复：归类码改用独立字段，两个字段各司其职。

  The classification code collided with an existing field, losing the classification.
  Symptom: after a user handled a target (confirm / retry / ignore) the status fell back to
  generic wording. Root cause: the code was written to a field whose existing meaning is
  "date|action"; handling the target overwrote it and parsing failed. Fix: the classification
  now has its own field, so the two no longer overlap.

- **兜底路径未写归类，界面与日志停在旧状态**
  现象：目标状态显示含糊文案，日志仍写着旧状态名。
  根因：转待处理的兜底路径只写旧标记，未记录归类，而界面与日志都以归类为依据。
  修复：补写归类（有回复则「回复判不出」，无回复则「bot 未回复」），日志同步改为归类名。

  The fallback path did not record a classification, leaving the UI and log on the old state.
  Symptom: targets showed vague status text and the log kept the old state name. Root cause: the
  fallback that promotes a target wrote only the legacy marker, while the UI and log both derive
  from the classification. Fix: it now records one ("reply unreadable" when the bot replied,
  "bot did not reply" otherwise), and the log names it.

- **未命中词表的回复不留归类，界面停在「已发出」**
  现象：bot 明确回复、只是判定词没认出时，条目一直停在「已发出」，
  既不提示需要处理，也看不出原因。
  根因：就地判定分支在未命中词表时只记录「bot 回过内容」，未写归类。
  修复：该分支补写归类「回复判不出」。

  Replies matching no keyword left no classification, so the row stayed at "sent".
  Symptom: when the bot clearly replied but no keyword matched, the entry stayed at "sent" —
  neither flagged nor explained. Root cause: the inline judging branch recorded only that the
  bot had replied. Fix: it now records the classification "reply unreadable".

- **进度提示被误判为签到结果**
  现象：日志反复提示「这条回复像是签到结果，但没匹配上内置词」，
  而对应内容只是「正在签到,请稍后...」。
  根因：判据为包含「签到」二字，而进度提示必然包含该词；该类提示的下一句才是结果。
  修复：进度词先行排除并降为调试级日志，不再告警、不进入诊断包。

  Progress messages were mistaken for sign-in results.
  Symptom: the log kept saying a reply looked like a result but matched no keyword, while the
  content was merely "signing in, please wait". Root cause: the test was containment of the word
  for signing in, which a progress message necessarily contains; the real result is the next
  message. Fix: progress wording is excluded first and logged at debug level, with no warning
  and no entry in the diagnostics package.

- **从通知横幅进入「处理」后闪回桌面**
  现象：从通知横幅打开面板、进入待处理并点击任一动作后，直接退回桌面。
  根因：该界面在动作回调里结束了宿主 Activity。从面板进入时其下仍压着聊天页，
  结束动作表现为返回上一层；而从横幅进入时该页面位于栈顶，下面是空的，于是退回桌面。
  修复：动作后只关闭对话框并按剩余数量重开或返回列表，全程不结束 Activity。

  Returning to the home screen after using "Handle" from the notification banner.
  Symptom: opening the panel from the banner, entering the pending list and tapping any action
  dropped straight to the home screen. Root cause: the screen finished the host activity in its
  action callbacks. Entering from the panel leaves a chat page underneath, so finishing looked
  like going back; entering from the banner puts the screen at the top of the stack with nothing
  below, hence the home screen. Fix: actions now close the dialog only and either reopen the
  list or return to targets, never finishing the activity.

- **宽松模式把功能性拒绝判成成功**
  现象：宽松模式下「请先加入以下频道才能使用功能」被记为已签，
  同类还有「请先绑定或注册账号」。
  根因：失败词表只覆盖业务失败，未覆盖「前置条件未满足」这类拒绝。
  修复：补齐该类词（请先加入 / 加入频道 / 请先绑定 / 未绑定 / 无权限 等）。

  Lenient mode counted functional refusals as success.
  Symptom: with lenient mode on, "please join the following channel first" was recorded as
  signed, as was "please bind or register an account first". Root cause: the failure word list
  covered only business failures, not refusals caused by unmet preconditions. Fix: such wording
  was added (please join / join the channel / please bind / not bound / no permission).

### 变更 · Changed

- **执行结果归类取代散落的成败判定**
  改前由多处独立分支决定成败，没有一处能回答「这个目标今天到底怎么了」；
  「待确认」一词还被签到状态与网络学习候选池共用，含义冲突。
  现在每次执行落到恰好一个归类：已签 / 失败 / 按钮失效 / 回复判不出 / bot 未回复 / 判定已关。
  归类为唯一真相源，界面文案、处置入口与重试策略均由它派生。

  Execution-result classification replaces scattered verdict branches.
  Previously several independent branches decided success or failure and none could answer "what
  actually happened to this target today"; the phrase "needs confirmation" was shared by the
  signed state and the network-learning candidate pool with conflicting meanings. Now every
  execution lands on exactly one classification: signed / failed / button expired / reply
  unreadable / bot did not reply / judging off. It is the single source of truth from which the
  status wording, action entries and retry policy all derive.

- **待处理处置改为顶部聚合条**
  改前每个待处理目标在行内横排三个按钮，与其他行的结构不一致，且默认用户此刻就要处理它。
  现在目标行保持统一结构，待处理项由顶部一条汇总，点「处理」进入集中界面逐条处置。

  Pending actions moved to a top summary bar.
  Previously each pending target showed three inline buttons, inconsistent with other rows and
  assuming the user wanted to act immediately. Rows now keep a uniform structure, a top bar
  summarises what needs attention, and "Handle" opens a screen for dealing with them one by one.

- **同一条目在列表与日志中可辨识**
  目标行第二行标注条目内容并加类型前导（🔘 按钮 / ⌨ 指令）；
  处置日志打印条目 ID 与内容（如 `8756683068_cb1（🔙 返回）`）。
  改前同一 bot 下多个目标显示相同的 bot 名、日志只打印 bot ID，用户无法分辨，
  点其中一个看到两条日志会误以为「点一个返回两个」。

  Entries can be told apart in the list and the log.
  The second row now labels the entry content with a type prefix (🔘 button / ⌨ command), and
  action logs print the entry ID with its content (e.g. `8756683068_cb1（🔙 返回）`). Previously
  several targets under one bot showed identical names and the log printed only the bot ID, so
  tapping one and seeing two log lines read as "one tap returns two".

- **按钮性质过滤整体移除，改为「点什么学什么」**
  改前用 data 前缀与文案黑名单推测按钮性质，导致签到入口被误拦：
  实测某 bot 的签到入口撞前缀、按钮文案撞「菜单」二字，用户点了毫无反应。
  该做法与「用户点按钮即是意图」相悖，且黑名单永远列不全。
  现在学习准入只保留用户自定项：排除的 bot 与排除规则。

  Button-nature filtering removed in favour of "learn whatever you tap".
  Prefix and label deny lists were used to guess a button's nature, which blocked genuine sign-in
  entries: in one measured bot the sign-in entry matched a prefix and its label matched a word in
  the list, so tapping it did nothing. The approach contradicted the principle that tapping a
  button is the user's intent, and a deny list can never be complete. Learning admission now
  keeps only user-defined rules: blocked bots and exclusion rules.

- **状态文案回到用户能直接理解的说法**
  「已发指令」改为「已发送」；目标行第二行加类型前导，让「这一条到底是什么」一眼可见。

  Status wording returned to plain language.
  "Command sent" became "Sent", and the second row carries a type prefix so it is immediately
  clear what each entry is.


### 新增 · Added

- **已签目标绿色呼吸闪烁动画**
  *Signed targets now breathe with a green pulse.*
- **「指令已发」状态与「已签」同绿色**
  *"Command sent" uses the same green as "signed".*
- **待处理面板显示时间戳 + 条目内容**
  *The pending panel shows a timestamp along with the entry itself.*
- **待添加候选面板卡片化**
  *Candidates waiting to be added are now shown as cards.*
- **typeChip 矢量图标（回调箭头/终端符）**
  *The type chip uses vector icons — a callback arrow and a terminal glyph.*


## 1.6.1 (124) — 2026-09-28

> 本版承接 1.6.0 的账号隔离重构，改动全部源自用户实际反馈与线上日志复盘，
> 覆盖签到状态机、按钮学习过滤、账号槽位遍历三条主线。
> 共修复 9 项问题、新增 2 项能力，每项均落到可验证的判定逻辑上，
> 并固化为回归用例（单测 174 → 297 条）。

### 修复 · Fixed

- **目标列表自动增殖：模块自身发起的回调被误判为用户学习**
  现象：用户在未执行任何操作的情况下，目标列表自行新增条目，且每次签到后可能继续增加。
  根因：回调按钮的 data 由 bot 在每次推送时重新生成。模块执行签到时点击面板中最新的按钮，
  其 data 与目标中保存的旧值不一致；请求发出后，网络层 hook 以 data 精确匹配
  （`findCbEntry`）无法定位既有目标，遂将其作为用户新点击的按钮写入学习流程，形成自我繁殖。
  修复：发送前登记请求指纹（`did` + `data`），网络层命中该指纹时跳过学习。
  同时补齐实测遗漏的黑名单项（如 `mp_help`）。

  Targets multiplied automatically: the module's own callbacks were misread as user learning.
  Symptom: targets appeared in the list without user action, and could keep increasing after each
  sign-in. Root cause: callback button data is regenerated by the bot on every push. When signing
  in, the module taps the freshest button on the panel, whose data differs from the value stored
  for the target. After the request was sent, the network hook matched targets by exact data
  equality (`findCbEntry`) and failed to locate the existing target, so it routed the tap into the
  learning flow as a new user action, producing self-replication. Fix: a request fingerprint
  (`did` + `data`) is registered before sending; when the network layer matches that fingerprint
  it skips learning entirely. Observed omissions in the deny list (such as `mp_help`) were also
  filled in.

- **「已发出」状态回退导致重复签到**
  现象：目标显示「已发出」后，状态在一段时间后回退为「待签」，请求被再次发出。
  根因：1.6.0 引入的「已发出」状态存在生命周期缺口。回调类目标发出后仅写入乐观标记
  `sent_at_`，「已签」需等待回复判定写入。若 bot 将结论置于 callback answer 而不另行
  发送消息，回复判定永不触发；`sent_at_` 超过 30 分钟时效后，状态回退为「待签」，
  被巡检重新排期。
  修复：发出超过 10 分钟仍无结论时，状态转为「待确认」而非回退「待签」，
  并复用既有处置入口（确认已签／重试／忽略今天）。判定逻辑集中于
  `SignLogic.sentPhase` 与 `shouldPromoteToPending`，由心跳、定时巡检、界面渲染三处共同触发。

  Sent-state rollback caused duplicate sign-ins.
  Symptom: after a target showed "sent", the state later reverted to "pending" and the request was
  sent again. Root cause: the "sent" state introduced in 1.6.0 had a lifecycle gap. A callback
  target only writes the optimistic marker `sent_at_` when sent, while "signed" requires a reply
  verdict. If the bot places its verdict in the callback answer without sending a separate message,
  the verdict never arrives; once `sent_at_` exceeded its 30-minute window the state reverted to
  "pending" and the scheduler re-armed the target. Fix: after 10 minutes without a verdict the
  state moves to "needs confirmation" instead of reverting, reusing the existing action entries
  (confirm / retry / ignore today). The decision is centralised in `SignLogic.sentPhase` and
  `shouldPromoteToPending` and is triggered from the heartbeat, the scheduled sweep and UI
  rendering.

- **非签到按钮被纳入学习范围**
  现象：模块将某 bot 的支付按钮学习为签到目标并实际触发，条目数量持续增长
  （同类回调由 2 次增至 15 次）。
  根因：学习入口在「宽松模式」下直接放行。该模式的设计意图是「判定词不匹配时仍允许学习」，
  不应扩展至「明显非签到按钮」。
  修复：新增独立于宽松模式的硬性闸门，按 data 前缀、按钮文案、随机 token 特征三类判据拦截。
  判据遵循「不确定即放行」原则——误挡真实签到按钮的代价远高于多学一个条目。

  Non-check-in buttons entered the learning scope.
  Symptom: the module learned a bot's payment buttons as check-in targets and actually triggered
  them, with entries growing continuously (one callback class went from 2 to 15 occurrences). Root
  cause: the learning entry passed everything through in "loose mode", whose intent is to allow
  learning when verdict words do not match — not to admit buttons that are plainly not check-ins.
  Fix: a hard gate independent of loose mode now blocks entries by data prefix, button label and
  random-token characteristics. The criteria follow a "pass when uncertain" principle: wrongly
  blocking a real check-in button is far more costly than learning one extra entry.

- **网络层学习的账号归属错误**
  现象：学习日志出现同一行内账号前缀与内容不符（前缀为账号2、内容属于账号1）。
  根因：该路径在异步回调中读取「当前账号」。异步回调期间账号可能已切换，
  此即 1.6.0 已针对其他路径修复的串号根因，本路径遗漏。
  修复：改用本次网络请求所属账号（`hookAccount`），不再读取 `currentAccount()`。

  Incorrect account attribution in network-layer learning.
  Symptom: learning logs showed an account prefix and content belonging to different accounts on
  the same line. Root cause: that path read the "current account" inside an asynchronous callback.
  The account may change during the callback — the same crossover root cause 1.6.0 fixed elsewhere,
  missed on this path. Fix: it now uses the account that owns the network request (`hookAccount`)
  instead of `currentAccount()`.

- **账号索引钳制范围过宽**
  现象：多账号环境下读取到其他账号的配置与目标。
  根因：账号索引此前被钳制至「已登录账号数 − 1」。宿主 `selectedAccount` 返回的值并非账号
  序号——部分客户端（Nagram 实测）返回 7、9 等值，均为合法索引，其数据存于对应分区。
  钳制导致模块读取错误分区。
  修复：索引归一化仅处理负值，不再设上限。真实槽位改由 `SharedConfig.activeAccounts`
  读取，界面序号与真实索引分离。

  Account index clamping was too broad.
  Symptom: in multi-account setups the module read another account's configuration and targets.
  Root cause: the index was clamped to "signed-in count − 1". The value returned by the host's
  `selectedAccount` is not an account ordinal — some clients (Nagram observed) return 7 or 9, both
  legitimate indexes whose data lives in the corresponding partition. Clamping made the module read
  the wrong partition. Fix: index normalisation now only handles negative values and no longer
  applies an upper bound. Real slots are read from `SharedConfig.activeAccounts`, and display
  ordinals are decoupled from real indexes.

- **停用账号仍执行签到**
  现象：账号标记为「停用」后，仍会在签到窗口、打开会话、面板事件补签、定时巡检、
  排队等路径下执行签到。
  根因：账号停用状态此前仅在三处生效（账号一览徽章、「签全部账号」循环、
  心跳遍历非当前账号时），而统一的签到判定入口（`sendSign` 的 `_gate.disabled`）
  未包含该项，导致开关未实际约束签到行为。
  修复：将账号停用状态并入统一判定闸，并置于判定序列最前，手动操作亦不放行——
  否则停用后单次手动签到即可绕过，与开关语义相悖。
  同时修正两处副作用：停用账号不再维持心跳高频轮询（由 45 秒降至 10 分钟档），
  定时巡检不再为其排入任务。

  Disabled accounts still performed sign-ins.
  Symptom: after an account was marked "disabled", sign-ins still ran from the sign-in window,
  opening a chat, panel-event make-up, the scheduled sweep and the queue. Root cause: the disabled
  flag was previously honoured in only three places (the overview badge, the sign-all loop, and the
  heartbeat when iterating non-current accounts), while the unified sign-in gate (`sendSign`'s
  `_gate.disabled`) did not include it, so the switch did not actually constrain sign-in behaviour.
  Fix: the disabled flag now feeds the unified gate and is evaluated first; manual actions do not
  bypass it either — otherwise a single manual sign-in after disabling would defeat the switch.
  Two side effects were also corrected: a disabled account no longer keeps the heartbeat polling at
  high frequency (45 seconds down to the 10-minute tier), and the scheduled sweep no longer arms
  tasks for it.

- **批量签到重复发送已签目标**
  现象：执行「全部签到」或「签全部账号」时，当日已签目标被重新发送；
  在定时模式开启时，全天计划被一次性发出。
  根因：两个批量入口均传递 `force=true`，而 `manual` 语义为「用户显式操作，豁免当日进度限制」，
  该豁免同时绕过了「今日已签」判定。
  修复：将 `manual` 拆分为两个维度——`manual` 保持原有语义（豁免节流、重试上限、退避），
  新增 `skipSigned` 用于批量语义（当日已有结论者跳过，含已签与已发出待确认）。
  批量入口启用 `skipSigned`，单目标「立即签到」保留强制重发能力。

  Batch sign-in re-sent targets already signed.
  Symptom: "sign all" and "sign all accounts" re-sent targets already signed that day; with the
  timer enabled, the entire day's plan was issued at once. Root cause: both batch entry points
  passed `force=true`, and `manual` means "the user acted explicitly, exempt from today's progress
  limits" — an exemption that also bypassed the already-signed check. Fix: `manual` is split into
  two dimensions — `manual` keeps its original meaning (exempt from throttling, retry cap and
  backoff), and a new `skipSigned` carries the batch semantics (skip anything with a verdict today,
  including signed and sent-and-awaiting). Batch entry points enable `skipSigned`; the
  single-target "sign now" retains forced re-send.

- **账号一览遗漏非连续槽位账号**
  现象：账号一览对部分账号显示「还没有目标」，而该账号实际存在目标；
  另有用户反馈某账号在停用后即不再显示。
  根因：账号遍历采用连续区间 `0..已登录数−1`，而非真实槽位。真实槽位来自宿主
  `SharedConfig.activeAccounts`，部分客户端（Nagram 实测）返回 7、9 等非连续索引。
  以槽位 `{0,1,7}` 为例：界面「账号3」实际读取空分区 `acc2_`，真实数据位于 `acc7_`，
  遍历未能覆盖。
  附带影响：启动时的孤儿状态键清理采用相同遍历方式，非连续槽位账号的状态键被判定为孤儿
  并删除（涉及 `sent_at_`、`opt_`、`frozen_` 等中间状态，不涉及目标本身）。
  修复：11 处账号遍历统一改为真实槽位。槽位连续时返回值与原有实现一致，行为不变，
  仅在非连续槽位场景体现修复。同时新增构建门禁，源码中再次出现连续区间账号遍历
  将直接导致构建失败。

  The account overview omitted accounts on non-contiguous slots.
  Symptom: the overview showed "no targets yet" for some accounts that did have targets; another
  user reported that an account stopped appearing after being disabled. Root cause: account
  iteration used the contiguous range `0..signed-in-count−1` instead of real slots. Real slots come
  from the host's `SharedConfig.activeAccounts`, and some clients (Nagram observed) return
  non-contiguous indexes such as 7 or 9. With slots `{0,1,7}`, the UI's "account 3" actually reads
  the empty partition `acc2_` while the real data lives under `acc7_`, which iteration never
  reached. Secondary impact: the startup orphan sweep used the same iteration, so state keys for
  non-contiguous accounts were classified as orphans and deleted (intermediate state such as
  `sent_at_`, `opt_` and `frozen_`, not the targets themselves). Fix: all 11 account iterations now
  use real slots. When slots are contiguous the values are identical to the previous implementation,
  so behaviour is unchanged; the fix shows only on non-contiguous slots. A build gate now fails the
  build if contiguous-range account iteration reappears in the source.

- **明确标识签到的按钮被过滤拦截（上一版引入的回归）**
  现象：同一面板内两个真实签到按钮，「🎯 签到」可正常学习，「✅ 每日签到」无法学习，
  须经「添加目标」手动捕获；手动捕获路径不经过该过滤，故不受影响。
  根因：上一版新增的非签到按钮过滤完全以 data 为判据。data 由 bot 定义，
  而用户可见信息为按钮文案；当文案明确为签到、data 恰落入随机 token 特征区间时被误判拦截。
  修复：判据调整为文案优先。按钮文案命中签到白名单（签到、打卡、checkin、signin、claim、
  领取等）时无条件放行，不再检查 data；配套否定词（记录、历史、说明、规则、教程、统计、
  排行榜）确保「签到记录」等非按钮条目不被纳入。网络层学习同步改为从面板快照按 data
  反查真实按钮文案，使两条学习路径判据一致。启动清理同样采用文案优先，避免误删真实签到条目。

  Buttons clearly labelled as check-ins were blocked (regression introduced in the previous build).
  Symptom: within the same panel, "🎯 签到" could be learned normally while "✅ 每日签到" could not
  and required manual capture via "add target"; manual capture does not pass through the filter, so
  it was unaffected. Root cause: the non-check-in button filter added in the previous build relied
  entirely on data. data is defined by the bot, while the information visible to users is the button
  label; when a label clearly indicated a check-in but its data happened to fall within the
  random-token characteristics, it was wrongly blocked. Fix: the criteria are now label-first. When
  a button label matches the check-in allowlist (签到, 打卡, checkin, signin, claim, 领取, etc.) it
  passes unconditionally without inspecting data; companion negation words (records, history, help,
  rules, tutorial, stats, ranking) keep non-button entries such as "签到记录" from qualifying.
  Network-layer learning now looks up the real button label from the panel snapshot by data so both
  learning paths apply identical criteria. Startup cleanup is label-first as well, to avoid deleting
  real check-in entries.

### 新增 · New

- **新增两个适配客户端，并修正默认作用域**
  `tw.nekomimi.nekogram`（Nekogram）与 `it.belloworld.mercurygram`（Mercurygram）纳入白名单与
  作用域清单，已完成真机注入验证。
  同时修正一处自 1.6.0 起存在的配置不一致：`module.prop` 的 `scope=` 仅列出 3 个包，
  而 `scope.list` 为 8 个。`staticScope=true` 时 LSPosed 以 `module.prop` 的 `scope=`
  作为默认作用域，导致新装用户仅勾选这 3 个包，使用 Nagram XF、NagramX 等客户端的用户
  在作用域列表中找不到自己的客户端。
  现 `module.prop`、`scope.list` 与 `Hosts.KNOWN` 三处保持一致，均为 10 个包，
  新装用户的默认作用域与验证环境完全一致。

  Two more supported clients, and a corrected default scope.
  `tw.nekomimi.nekogram` (Nekogram) and `it.belloworld.mercurygram` (Mercurygram) joined the
  whitelist and the scope list, with real-device injection verified. A configuration inconsistency
  present since 1.6.0 was also corrected: `module.prop`'s `scope=` listed only 3 packages while
  `scope.list` had 8. With `staticScope=true`, LSPosed treats `module.prop`'s `scope=` as the
  default scope, so new installs only had those 3 packages ticked and users of Nagram XF, NagramX
  and similar clients could not find their client in the scope list. `module.prop`, `scope.list` and
  `Hosts.KNOWN` are now consistent at 10 packages, so a fresh install receives the same default
  scope as the verified environment.

- **误学条目清理日志**
  启动时清理已误学目标将记录日志，列出被移除条目及其判定原因，便于用户核对。

  Cleanup logging for mislearned entries.
  Startup cleanup of mislearned targets now writes a log listing each removed entry and the reason
  for its removal, so users can verify the outcome.

### 工具 · Tooling

- **README 更新日志生成器支持成块对照格式**
  生成器此前仅识别内联格式（`- **中文 · English**`），而 1.6.0 的 CHANGELOG 已改为
  中英成块对照，导致英文段落无法生成。现同时支持两种格式，并补充节名映射与超长首句截断。

  README changelog generator supports block-style bilingual entries.
  The generator previously recognised only the inline form (`- **Chinese · English**`), while
  1.6.0's CHANGELOG had switched to block-style bilingual entries, so the English section could not
  be generated at all. Both forms are now supported, with section-name mapping and long-first-
  sentence truncation.

- **新增「README 更新日志同步」构建门禁**
  以生成器重算段落并与 README 中现有段落逐字节比对，不一致即构建失败，
  将发布流程中的手工步骤转为构建期校验。

  New build gate: README changelog must stay in sync.
  The generator recomputes the section and compares it byte-for-byte with the existing section in
  the README; a mismatch fails the build, turning a manual release step into a build-time check.

- **纯逻辑单测 174 → 297 条**
  新增五组用例：`sentPhaseLifecycle`（状态三态、时钟回拨、缺失时间戳的保守处理、
  升级条件互斥）、`nonSignButtonFilter`（实测非签到按钮必须拦截，真实签到按钮必须放行，
  含边界）、`accountDisabled`（账号级停用不可被手动绕过，优先级高于在途与已签）、
  `batchSkipSigned`（批量仅签未签目标，单目标保留强制重发，停用优先于跳过）、
  时间展示（补签判定阈值、时间格式化、相对时间文案、历史数据回退）。
  用户反馈的每个现象均已固化为回归用例。

  Pure-logic unit tests grew from 174 to 297.
  Five new groups: `sentPhaseLifecycle` (three-state lifecycle, clock rollback, conservative
  handling of missing timestamps, mutually exclusive promotion conditions),
  `nonSignButtonFilter` (observed non-check-in buttons must be blocked, real check-in buttons must
  pass, boundaries included), `accountDisabled` (the account-level switch cannot be bypassed
  manually and outranks in-flight and already-signed), `batchSkipSigned` (batch signs only unsigned
  targets, single-target retains forced re-send, disabled outranks skipping) and time display
  (make-up threshold, time formatting, relative time wording, fallback for legacy data). Every
  reported symptom is now a regression case.

## 1.6.0 (123) — 2026-09-26

> 累积更新：自 1.5.8 以来的全部改动合并发布，含一次账号隔离体系重构。

### 架构更新 · Architecture

> 自 v1.0 以来最大的一次内部重构。**无用户可见行为变化**，但它是本次大量 bug 得以根治的前提。
> The largest internal refactor since v1.0. **No user-visible behaviour change**, but it is the
> precondition that made this release's bug fixes possible.

- **账号隔离从「约定」变成「结构」**
  重构前，代码里有 75 处读「当前账号」、67 处读无参账号前缀 —— 全部读宿主的静态字段。
  任何一处出现在异步回调或延迟任务里，就会串号。本次引入不可变账号快照（`Ctx`）：
  **发起任务时锁定账号，执行时只认快照**，从结构上杜绝串号，而不是靠每一处记得判断。

  Account isolation moved from convention to structure.
  Before the refactor the codebase read the "current account" in 75 places and the no-arg account
  prefix in 67 — all reading a host static field. Any one of them sitting inside an asynchronous
  callback or delayed task caused crossover. An immutable account snapshot (Ctx) is now used
  instead: **the account is pinned when work is started and only the snapshot is honoured when it
  runs**, preventing crossover structurally rather than relying on every call site remembering to
  check.

- **核心文件拆出 6 个职责单一的类**
  `Keys`（存储键唯一真相源）、`AccountManager`（账号解析与快照）、
  `PrefsStore`（持久化与落盘策略）、`SignStateStore`（签到状态读写与不变式）、
  `SettingsRefs`（设置面板控件容器）、`SignLogic`（无 Android 依赖的纯逻辑层）。
  主文件仍承载业务编排，但每类问题都有了明确归属。

  Six single-responsibility classes extracted from the core file.
  Keys (single source of truth for storage keys), AccountManager (account resolution and snapshot),
  PrefsStore (persistence and flush policy), SignStateStore (sign-in state I/O and invariants),
  SettingsRefs (settings panel control container) and SignLogic (pure logic with no Android
  dependency). The main file still orchestrates the business, but every class of problem now has a
  clear home.

- **纯逻辑可单测**
  时间窗、退避、回复判定、签到闸门等逻辑已与 Android API 解耦，可在桌面直接跑断言 ——
  本版单测从 115 条扩到 174 条，新增用例逐条对应本次修掉的 bug。

  Pure logic is now unit-testable.
  Time windows, backoff, reply verdicts and the sign gate are decoupled from Android APIs and can
  be asserted directly on a desktop — assertions grew from 115 to 174 in this release, each new
  case mapping to a bug fixed here.

- **存储键名收敛到唯一真相源**
  键生成函数原来散落在核心文件的 4 处，改一个键名要 grep 全文且极易漏。
  （历史事故：日志名从 `run.log` 改为 `run-YYYYMMDD.log` 时漏改 4 处，静默失效。）

  Storage keys consolidated into a single source of truth.
  Key-building helpers were scattered across four places in the core file; renaming one key meant
  grepping the whole file and was easy to miss. A past incident: the log file name change from
  run.log to run-YYYYMMDD.log missed four call sites and failed silently.

- **落盘策略显式化**
  原来 244 处直接访问存储，落盘方式（apply / commit）没有任何规则。
  现在状态变更一律 `commit`，其余 `apply`，并明确哪些变更必须落盘。

  Flush policy made explicit.
  There were 244 direct storage accesses with no rule for apply versus commit. State changes now
  always commit, everything else applies, and which changes must persist is explicit.


### 修复 · Fixed

- **账号串号：六条路径全部改为锁定账号（重要）**
  病根只有一个 —— **在异步回调或延迟任务里读「当前账号」**。回调执行时用户可能已经切到别的账号，
  于是拿新账号去发旧账号的目标。本次把这条根因的落点全部扫清，覆盖六条路径：
  定时任务（延迟 1~5 分钟）、回调签到等面板（异步最长 8 秒）、面板事件补签（延迟 700 毫秒）、
  网络层学习、收藏夹告警、结果归因与汇总通知。全部改为**在发起时锁定账号**，执行时只用锁定值。
  此前用户报告「账号1自动给只有账号2配置的 bot 发了消息」，即由此而来。

  Account crossover — all six paths now pin the account.
  There was a single root cause: reading the "current account" inside an asynchronous callback or a
  delayed task. By the time the callback runs the user may have switched accounts, so a new account
  sent an older account's target. This release clears every instance across six paths: scheduled
  tasks (1–5 min delay), callback sign-in waiting for a panel (up to 8 s async), panel-triggered
  make-up sign-in (700 ms delay), network-layer learning, saved-message alerts, and result
  attribution plus summary notifications. All of them now capture the account when the work is
  initiated and use only that captured value. This is what produced the report "account 1
  automatically messaged a bot that only exists on account 2".

- **越界保护反而读到别人的分区（重要）**
  v1.5.8 加了一道保护：读到超出已登录数的索引就按 0 处理。出发点是好的，但**前提是错的** ——
  实测部分客户端（如 Nagram XF 登录 4 个账号）`selectedAccount` 会读到 7、9，
  **那些是合法索引**，数据就存在 `acc9_` 里。被改成 0 之后，模块读的是**另一个账号**的分区：
  目标、已签记录、重试退避全部错位，表现为「账号1的配置变成了账号2的」。
  现已回退：索引原值使用，只有负值（不可能合法）才跳过本轮。

  Out-of-range guard read another account's partition (important).
  v1.5.8 added a guard that coerced an index beyond the signed-in count to 0. The intent was
  reasonable, but the assumption was wrong: on some clients (e.g. Nagram XF with four accounts)
  selectedAccount reads 7 or 9, and those are legitimate indexes whose data lives under acc9_.
  Coercing to 0 made the module read another account's partition, misplacing targets, signed state
  and backoff — reported as "account 1's config turned into account 2's". Reverted: the index is
  used as-is, and only negative values (which cannot be valid) skip the round.

- **失败目标被反复重签（重要）**
  机器人连回两条消息是常态，两条消息的判定结果会互相抵消：第一条「正在签到,请稍后…」
  被宽松模式当作成功并把重试计数清零，第二条「请先关注」判失败只把计数加到 1 ——
  计数永远在 0 和 1 之间震荡，涨不到上限，于是每一轮都被重新选中。**实测有目标一天被签了 8 次。**
  现在加两道熔断：**确定性失败词**（请先关注 / 活动已结束 / 已过期 等）命中即当日停止；
  其它失败用**当天独立计数**（不受"成功清零"影响）累计 3 次后同样当日停止。跨天自动恢复。

  Failed targets were signed over and over (important).
  Robots commonly send two replies whose verdicts cancel each other out: the first ("signing in,
  please wait") is treated as success by loose mode and resets the retry counter, while the second
  ("please follow first") counts as a failure and bumps it to 1 — so the counter oscillates between
  0 and 1, never reaching the cap, and the target is re-selected every round. One target was signed
  8 times in a single day. Two circuit breakers are now in place: permanent-failure phrases
  (follow-first / event ended / expired) stop the target for the day immediately, and other failures
  accumulate in a day-scoped counter that is immune to the success reset. Both reset automatically
  the next day.

- **同一账号重复排期发送（重要）**
  排下一次定时任务时只检查了「内存中是否正在发送」，漏了「已发出但还没等到结论」。
  内存状态在进程重启后是空的，于是重启后一遇网络恢复之类的触发，就会把同一个目标再排一次 ——
  现象是同一账号同一目标被连发两条。现在两半一起查，并统一到一个判断入口，避免以后再分叉。

  Duplicate scheduling within one account (important).
  Scheduling the next timed task only checked "is a send in flight in memory", missing the other
  half: "already sent, still awaiting a verdict". In-memory state is empty after a process restart,
  so the first trigger — such as network recovery — queued the same target again, sending twice to
  the same account and target. Both halves are now checked together behind a single entry point so
  they cannot diverge again.

- **明明签到成功，却被判失败并退回「退避中」（重要）**
  回调按钮签到分两步。当前置命令已经完成签到、而第二步的按钮因为**消息已更新**被 Telegram 拒绝
  （`MESSAGE_ID_INVALID`）时，模块把「第二步失败」当成了「签到整体失败」：先撤销已签标记，
  再排一次退避重试。用户侧看到的是**已经签过了，状态却是「退避中」**，10 分钟后又白跑一次。
  `MESSAGE_ID_INVALID` 只是"按钮过期了"，**不代表签到失败**。现已改为：前置命令确认发送成功时，
  按钮过期不再撤销已签，只清掉退避状态。

  A successful check-in was revoked and shown as "backoff" (important).
  Callback sign-in runs in two steps. When the pre-command had already completed the check-in but
  the second step's button was rejected by Telegram because the message had been updated
  (MESSAGE_ID_INVALID), the module treated "step two failed" as "the whole check-in failed": it
  revoked the signed marker and scheduled a backoff retry. Users saw a completed check-in displayed
  as "backoff", followed by another pointless attempt ten minutes later. MESSAGE_ID_INVALID only
  means the button is stale, not that the check-in failed. Now, when a pre-command was accepted, a
  stale button no longer revokes the sign-in — only the backoff state is cleared.

- **「等面板」永远超时走兜底（重要）**
  回调签到靠"面板刷新事件"驱动。但该事件的唯一入口开头有一句"启动后 30 秒未就绪就直接返回"，
  于是**启动窗口内面板事件被整条丢弃** → 等面板必然超时 → 只能走 8 秒兜底 msg_id，
  而兜底用的旧按钮往往已过期 → 报 `MESSAGE_ID_INVALID`。用户看到的是
  **机器人明明秒回，模块却一直走兜底**。现在未就绪只限制"模块主动发起的动作"，不再丢被动事件。

  Panel waiting always timed out into the fallback (important).
  Callback sign-in is driven by panel-refresh events, but the only entry point for those events
  began with "return if not ready for the first 30 seconds" — so during that window the events were
  dropped entirely, waiting always timed out, and the flow fell back to an 8-second stale msg_id
  that reported MESSAGE_ID_INVALID. Users saw the bot reply instantly while the module kept falling
  back. Not-ready now only throttles actions the module initiates, never passive events.

- **同类问题全量清查：还有三处会把成功当失败**
  同一个病根还有三处，全部无条件撤销了已签：① bot 不回结果（`BOT_RESPONSE_TIMEOUT`）——
  有些机器人本来就不回复签到结论；② 服务器限流（`FLOOD_WAIT`）—— 限流只是"稍后再试"，
  不代表没签上；③ 其他请求层错误 —— 请求已经成功发出并标了已签，后续报错不足以否定它。
  现在统一用「是否已乐观标记为已签」来区分：已发出且标记成功时，后续第二步失败只清退避状态。

  Same class of bug, full sweep: three more places treated success as failure.
  Three more instances of the same root cause unconditionally revoked the sign-in: (1) the bot never
  replying (BOT_RESPONSE_TIMEOUT) — some robots simply never send a verdict; (2) server rate
  limiting (FLOOD_WAIT) — that only means "try again later", not that the check-in failed; (3) other
  request-layer errors — the request had already been sent and marked. All now share one rule: if
  the send succeeded and was marked, a later second-step failure clears only the backoff state.

- **「待确认」池按账号隔离，并自动迁移旧数据**
  待确认池原来是一个全局键，多个账号的候选目标混在一起，点「加入」还可能加到错的账号。
  现按账号分键存储，并提供一次性迁移：旧数据搬到账号 1，**若账号 1 已有内容则保留现有、不覆盖**，
  迁移完成后删除旧键。整个过程幂等，只执行一次。

  The "pending" pool is now per-account, with automatic migration.
  The pending pool used to be one global key, mixing candidates from every account, so tapping
  "Add" could file a target under the wrong one. It is now stored per account, with a one-time
  migration: legacy data moves to account 1, existing account-1 content wins (never overwritten),
  and the old key is removed afterwards. The whole step is idempotent and runs once.

- **「待确认」是个死状态：看得到、点不动（重要）**
  这个状态以前只写不读 —— 置位后除了"手动测试"没有任何清除入口，用户永远卡在「待确认」，
  而重试计数已被清零 → 每天照发、照超时、照标待确认（死循环）。现在给出三个明确动作
  （重试 / 忽略 / 删除），并把用户的选择记下来。

  "Pending" was a dead state: visible but un-actionable (important).
  The state used to be write-only: once set there was no way to clear it apart from a manual test,
  so users were stuck on "pending" forever while the retry counter had already been reset —
  sending, timing out and re-marking every day. Three explicit actions are now offered (retry /
  ignore / delete) and the user's choice is recorded.

- **回复判定用错账号（重要）**
  回复判定在异步回调里执行，读的是「当前账号」的目标列表。切过账号之后，
  机器人发来的结论会被记到别的账号上。现在按消息所属账号取目标列表。

  Reply verdict could land on the wrong account (important).
  Reply verdicts ran in an async callback and read the current account's target list. After an
  account switch, a bot's verdict was recorded against the wrong account. The list is now taken
  from the account the message belongs to.

- **全账号签到时结果串到别的账号**
  结果统计内部读「当前账号」，于是账号 A 的成绩会显示成账号 B 的。现在改为显式传入账号，
  并按账号独立聚合、逐账号提示与汇总通知。

  A full-account round reported one account's tally as another's.
  Result tallying read the "current account" internally, so account A's score was shown as account
  B's. It now takes an explicit account, aggregates per account, and reports and notifies per
  account.

- **清空配置会残留状态，导致重新添加的 bot 状态复活（重要）**
  条目 id 按 `<会话>_<序号>` 生成，清空配置后重新添加同一个 bot 会拿到同一个 id，
  残留的冻结 / 暂停 / 已放弃状态被新条目直接继承，表现为"重新添加了但它就是不签"。
  现在补齐了 v1.3.0 之后新增的全部状态键前缀，并增加孤儿状态键清理。

  Clearing config left state behind, resurrecting it on re-add (important).
  Entry ids are generated as `<dialog>_<seq>`, so re-adding the same bot after clearing config
  yields the same id and inherits leftover frozen / snoozed / given-up state — it "just won't sign
  in" after re-adding. All state-key prefixes added since v1.3.0 are now covered, plus orphan-state
  cleanup.

- **清空配置会误删账号级待确认池**
  清空配置的保留名单是精确字符串匹配，表达不了 `acc<N>_` 这种不定后缀，于是旧的全局池被保留、
  新的账号级池反而被删掉 —— 同一份数据换个键名后行为不一致。现在单独判定并保留。

  Clearing config wrongly deleted the per-account pending pool.
  The keep-list used exact string matching, which cannot express the variable `acc<N>_` prefix, so
  the legacy global pool was kept while the new per-account pool was deleted — the same data
  behaved differently under a new key name. It is now matched and kept explicitly.

- **按钮反复过期导致无限重试**
  有些机器人的按钮随消息变化，每次重新拉取面板都会换一套 msg_id，模拟点击永远追不上。
  模块会一直"拉新面板 → 点击 → 过期 → 再拉"，一天白跑十几次。现在同一目标连续 3 次过期即熔断，
  日志直接给出出路（把这条改成「文本指令」目标）。

  Stale buttons caused an endless retry loop.
  Some robots regenerate their buttons with each message, so every panel refresh yields a new msg_id
  and a simulated tap can never keep up. The module kept pulling a fresh panel, tapping, failing and
  pulling again, wasting a dozen attempts a day. Three consecutive stale results now trip a circuit
  breaker, and the log states the way out: convert that target to a text-command target.

- **不回结果的机器人每天白等超时**
  查询类、菜单类机器人本来就不回复签到结论，模块仍会为它们等满超时。现在连续 3 次无响应
  即停止自动重试并标记「待确认」，交由用户处置。

  Silent robots made the module wait out a timeout every day.
  Query and menu robots never reply with a check-in verdict, yet the module still waited out the
  timeout for them. After three consecutive silent results it now stops retrying and marks the
  target "pending" for the user to decide.

- **设置界面保存时闪退**
  重构设置界面时抽出了控件容器，其中两个控件的引用只改了读取处、没改定义处，点保存时空指针。
  已修正，并对全部控件做了一次读写配对自查。

  Crash when saving in the settings screen.
  The settings refactor extracted a control container, but two controls had their reads updated
  while their definitions were not, causing a null-pointer crash on save. Fixed, plus a full
  read/write pairing audit of every control.

- **打开「运行日志」会卡顿**
  日志渲染在主线程逐行构建，长日志会明显卡顿。现在限制渲染量并改为异步读取。

  Opening "Logs" stuttered.
  Log rendering built every line on the main thread, so long logs stuttered. The amount rendered is
  now bounded and reading is asynchronous.

- **启动日志只落盘第一行**
  日志为省电做了落盘采样（INFO 连续输出只在首次落盘），而启动那几行几乎同一毫秒写出，
  结果只有首行进了文件。现已新增绕过采样的强制落盘，启动信息完整入档。

  Only the first startup line reached the log file.
  Log writing is sampled to save power (consecutive INFO lines only flush on the first), and the
  startup lines are emitted within the same millisecond — so only the first reached the file. A
  sampling-bypassing forced flush now writes them all.

- **冷启动 30 秒内点 bot 按钮毫无反应**
  未就绪窗口同样挡掉了主动学习。现在按钮学习不受该窗口限制。

  Tapping a bot button within 30 s of a cold start did nothing.
  The not-ready window also blocked active learning. Button learning is no longer gated by it.

- **跨天窗口下补签时段变成全天**
  补签时段跨天时区间判断失效，导致全天都算补签时段。

  The make-up window became all day when it crossed midnight.
  The make-up window's range check failed when it crossed midnight, making the whole day count as
  make-up time.

- **跨端同步的配置在本机不生效**
  从其他客户端同步过来的配置没有被应用。

  Configs synced from another client did not apply locally.
  Configs synced from another client were not applied on this device.

- **连点多个 bot 按钮时只有第一个能被学到**
  连续点击多个按钮时，只有第一个会被记住。

  Only the first of several bot buttons was learned.
  Tapping several bot buttons in a row only learned the first one.

- **日志里的链路编号会跨账号重复**
  链路编号原本是全局随机数，多账号并行时会撞号，同一个编号横跨两个账号，
  排查时极易误判成"串号"。现在编号带账号前缀，一眼可辨。

  Chain ids in the log could repeat across accounts.
  Chain ids were global random numbers and collided when accounts ran in parallel: one id spanning
  two accounts, easily mistaken for account crossover while troubleshooting. The id now carries an
  account prefix.

- **热重载后两个实例并行跑**
  热重载可能留下两个模块实例同时运行。

  Two instances ran in parallel after a hot reload.
  A hot reload could leave two module instances running side by side.

- **启动日志里的数字标题渲染成错误字形**
  启动日志中的数字标题会显示成错误的字形。

  Numeric headings rendered as wrong glyphs in the startup log.
  Numeric headings in the startup log rendered with the wrong glyphs.

- **花体字有豆腐块**
  部分设备上装饰性文字会显示成方框。

  Decorative text showed tofu boxes.
  Decorative text rendered as tofu boxes on some devices.

- **「待确认」的「重试」按钮用错账号**
  待确认列表里的重试按钮读的是当前账号，而不是该目标所属的账号。

  The "pending" retry button used the wrong account.
  The retry button in the pending list used the current account instead of the target's own.

### 新增 · New

- **日志与诊断包显示详细版本信息**
  启动日志现在输出：模块版本名 + 版本码、宿主友好名 + 包名 + 版本名/码、CPU 架构、
  Android 版本、注入方式（已知客户端 / 能力探测命中）、模块包名。诊断包同步补全。
  排查「装了没生效」「版本对不上」「到底哪个包在跑」不再靠猜。

  Detailed version info in logs and the diagnostics bundle.
  The startup log now reports the module version name and code, the host's friendly name, package
  and version name/code, the CPU ABI, the Android version, the injection method (known client or
  capability probe) and the module package. The diagnostics bundle matches. No more guessing
  whether the module loaded, which version is installed, or which package is running.

- **宿主友好名支持英文**
  英文界面下输出 Official / Nagram / ExteraLess，不再在英文环境里出现中文宿主名。

  Host friendly names follow the UI language.
  English UI now prints Official / Nagram / ExteraLess instead of Chinese host names.

### 工具 · Tooling

- **仓库里的 `build.sh` 缺三道门禁**
  仓库版只有国际化检查一道门禁，纯逻辑单测、更新日志双语、版本五查都在构建工具目录里 ——
  任何直接 clone 源码仓的人跑 `./build.sh` 都会绕过它们。现已补齐并新增接线自检门禁。

  The in-repo build.sh was missing three gates.
  The in-repo script only ran the i18n gate; the unit tests, bilingual changelog and version checks
  lived only in the build kit, so anyone cloning the source and running ./build.sh skipped them.
  All are now in place, plus a new wiring self-check gate.

- **纯逻辑单测从 115 条扩到 174 条**
  新增用例逐条对应本次修掉的 bug，改回去会被门禁拦住。

  Unit assertions grew from 115 to 174.
  Each new case maps to a bug fixed here, so a regression is caught by the gate.

- **接线自检的成员清单里有早已删除的方法**
  导致该检查长期空转；已修正并挂进构建。

  The wiring checker listed a method that no longer existed.
  The check had been a no-op for a long time; fixed and wired into the build.

## 1.5.8 (121) — 2026-09-24

### 修复 · Fixed
- **子面板弹出来变成亮色，已修 · Panels turned light — fixed**
  **根因**：面板是 Telegram 的对话框，弹出时在窗口上盖了一层半透明遮罩；主题判定采的是**整屏平均色**，
  把遮罩一起算进去了 —— 深色底 + 白遮罩平均成灰，亮度越过阈值就判成「浅色」，于是面板整体变亮。
  遮罩会**持续存在**（不是瞬时帧），所以单靠缓存或"连续两次一致"都救不了。
  **修法**：采样改取内容区（不含对话框遮罩）；另保留两道保险 —— 同一页面两次采样不一致时沿用上次结论、缓存按页面分开记。
  *Root cause: panels are Telegram dialogs, and opening one lays a translucent scrim over the window. Theme detection sampled the **whole screen's average colour, scrim included** — dark background plus white scrim averages to grey, crosses the brightness threshold, and flips the verdict to "light", so the panel turns light. The scrim **persists** (it is not a transient frame), so neither caching nor a two-sample confirmation could fix it. **Fix**: sampling now reads the content view, which excludes the dialog scrim, keeping two safeguards — reusing the previous verdict when two samples disagree, and per-page caching.*
- **主题日志改为「每次变化都记」 · Theme logging now records every change**
  以前只在首次判定时写一条日志，之后无论判错多少次都不留痕迹 —— 这个 bug 因此一直查不出来。现在一变化就记。
  *It used to log only the very first verdict, leaving no trace of later mistakes — which is why this bug stayed invisible. Every change is logged now.*
- **「未识别 bot 回复」不再刷红 · "Unrecognized bot reply" is no longer an error**
  点充值 / 菜单 / 查询类按钮时，bot 回的本就是业务内容，**永远不可能匹配签到词**，
  那是正常情况而不是错误。现在这类回复只记调试日志；只有回复**看起来像签到结果**
  但词表没覆盖时，才提示可以补词。
  *Tapping a recharge / menu / lookup button naturally gets business content back, which can never match check-in keywords — that is normal, not an error. Such replies are now debug-only; only replies that look like a check-in result but miss the word list raise a hint to add a word.*
- **同一次点击不再被重复处理 · A single tap is no longer processed multiple times**
  Telegram 会把同一条更新通过多个数据源投递，实测同一次点击日志重复 2–4 遍（「标记今日已签」出现 3 次、判定重复 2 次），既刷屏又让每日计数虚高。现在按「目标 + 消息 id + 回复内容」在 20 秒窗口内去重，乐观标记也已幂等。
  *Telegram delivers the same update through several sources; a single tap was logged 2–4 times ("marked signed today" three times, verdict twice), spamming the log and inflating daily counters. Now deduplicated on target + message id + reply text within a 20-second window, and the optimistic mark is idempotent.*

- **i18n 门禁补上白名单漏洞，并修掉 18 处历史漏译 · i18n gate covers the whitelist gap; 18 missing translations fixed**
  以前只要是走封装方法（`withIconText` / `menuItem` / `tcard` / `adInput` 等）的文案，门禁就**只检查方法内部有没有过 Lang，不检查译文在不在字典里** —— 新加的文案忘进字典完全不会被拦。现在白名单方法**也查字典**，并据此补上了 18 处英文用户此前会看到中文的地方（自动识别的选项、群签到说明、复制目标说明、调试空态、收藏夹摘要标题等）。
  *Previously any text routed through a helper (`withIconText`, `menuItem`, `tcard`, `adInput`, …) only had to pass Lang internally — the gate never checked whether a translation existed, so a brand-new string could ship untranslated. Helper methods are now dictionary-checked too, which surfaced and fixed 18 places where English users still saw Chinese.*
- **门禁能抓住「用了封装方法但忘了进字典」 · The gate now catches "helper used, dictionary forgotten"**
  已用反向测试验证：故意注入一条未进字典的文案会直接构建失败并指到具体行号。
  *Verified by a negative test: deliberately injecting an untranslated string fails the build with the exact line number.*

- **后台心跳按需降频，夜里不再每 45 秒醒一次 · Heartbeat slows down when there is nothing to do**
  以前无论白天黑夜、不管今天签没签完，心跳都固定每 45~60 秒唤醒一次（一天约 1,900 次），
  频繁唤醒会妨碍系统进入深度休眠，用户侧表现为耗电与机身发热。现在分三档：
  窗口内且有未签目标 = 45 秒；窗口内但今天已签完 = 10 分钟；窗口外 = 15 分钟。
  窗口**进入**时刻仍由原有的精确闹钟负责，签到准时性不受影响；断网恢复与账号切换照旧立即触发。
  诊断包会显示当前档位。
  *The heartbeat used to wake every 45–60 seconds around the clock (≈1,900 times a day) even at night or after everything was signed, which keeps the device out of deep sleep and shows up as battery drain and heat. It now has three tiers: 45 s inside the window with pending targets, 10 min inside the window once all are signed, 15 min outside the window. Window entry is still handled by the existing precise alarm, so punctuality is unaffected; network-recovery and account-switch triggers still fire immediately. The diagnostics package shows the current tier.*

- **定时任务不再重复排队 / 丢任务 · Scheduled tasks no longer pile up or get lost**
  排新任务时只覆盖了引用、**没取消旧回调**，于是：旧任务仍留在消息队列里，可能和新任务
  **同时触发、同一目标被签多次**；而且旧任务执行时会把引用清成 null，让调度器以为
  "没有待发任务"从而再排一个 —— 任务越滚越多。现在排新任务前先取消同类型的旧任务。
  *Scheduling a new task only overwrote the reference without cancelling the old callback, so the old task stayed queued and could fire alongside the new one (signing the same target twice); worse, when it ran it nulled the reference, making the scheduler think nothing was pending and enqueue another — tasks multiplied. The old task of the same kind is now cancelled first.*
- **面板刷新触发不再与心跳重复发送 · Panel-refresh trigger no longer double-sends with the heartbeat**
  「面板已更新 → 立即补签」只防了自身重入，防不住心跳/定时刚给同一目标发过。现在会先检查该目标是否正在发送中。
  *"Panel updated → sign now" only guarded against its own re-entry, not against the heartbeat or scheduler having just sent the same target. It now checks whether that target is already in flight.*

- **机器人名字只显示一次数字 ID，之后再也取不到 · Bot names stuck as numeric IDs after the first attempt**
  名字缓存无论成功失败都写入 —— 冷启动时第一次必然取不到（bot 还没进宿主内存），
  于是把 `null` 缓存住，之后**永远显示数字 ID**，重开列表也不会重试。
  现在只缓存取到的名字，取不到就下次再试。
  *The name cache stored its result regardless of success. On a cold start the first lookup always fails (the bot isn't in the host's memory yet), so `null` got cached and the numeric ID stuck forever — reopening the list never retried. Only successful lookups are cached now.*

- **「今天已签到」这类回复现在认得出了 · Common "already signed today" phrasings are recognised now**
  内置已签词表原先只有「今日已签 / 已经签 / 已签到」等少数写法，遇到「今天已签到」「您已签到」
  「今日已打卡」「签到已完成」「签到获得积分」这些常见表述就判不出来，用户只能自己去加词。
  已把中文 12 种、英文 6 种常见写法补进内置表（成功词同样补了「签到完成」「签到获得」等）。
  *The built-in "already signed" list only had a few phrasings, so common variants such as "今天已签到", "您已签到", "今日已打卡", "签到已完成" or "签到获得积分" were not recognised and users had to add them by hand. 12 Chinese and 6 English variants are now built in, and the success list gained "签到完成" \/ "签到获得" too.*
- **「本条不是签到结果」不再让人误以为失败 · "Not a check-in result" no longer reads like a failure**
  机器人一次交互常发多条消息（先菜单\/广告、后结果），而日志对第一条就写「没识别到签到响应，已忽略」，
  用户看到以为失败了 —— 其实后续回复会正常命中并计入已签。现在措辞改为「本条不是签到结果（继续等后续回复）」，明确它不是最终结论。
  *A bot often sends several messages per interaction (menu\/ad first, result after), yet the log said "no check-in response recognised, ignored" for the first one, which reads like a failure — while the later reply does match and count. It now says "this message isn't a check-in result (still waiting for further replies)".*

- **「自动判定」被关掉时不再静默 · Auto-detection being off is no longer silent**
  判定开关若被关掉，日志只说一句"仅记录"，用户看到的是"bot 明明回签到成功、目标却没变绿"，
  完全无从下手。现在会**弹一次提示**并指向设置项，日志也提级为警告。
  *With detection off the log only said "recording only", leaving users staring at a bot that clearly replied "check-in successful" while the target stayed unsigned. It now shows a one-time prompt pointing at the setting, and logs at warning level.*
- **新装用户点 bot 按钮学不会目标（重要） · New installs couldn't learn from button taps (important)**
  「按钮学习」默认值写成了关闭，而回调学习同样受它管 —— 新装用户按 README 说的「点一次按钮」永远没反应。现在默认开启。
  *"Button learning" defaulted to off, and callback learning was gated by it too — so new users following the README's "tap once" never got anywhere. Now on by default.*
- **捕获模式在 Nagram \/ 官方版上无效 · Capture mode did nothing on Nagram \/ official**
  这两个客户端点击按钮不走已 hook 的方法，捕获只剩网络层入口，此前该入口只记录日志、不接管。现在武装状态下网络层直接弹绑定面板。
  *On these clients the tap never reaches the hooked methods; capture had only the network path left, which logged but didn't take over. Now it opens the binding panel directly.*
- **拒绝原因被谎报 · Deny reason was misreported**
  学习失败时日志固定输出「被排除规则或关键词过滤」，真实原因（最常见是「按钮学习已关闭」）被吞掉。现在打印具体原因。
  *Failures always logged "blocked by rules or keywords", swallowing the real cause. The actual reason is now printed.*
- **界面显示的账号号错乱（如显示「账号10」） · Wrong account number shown (e.g. "account 10")**
  宿主切号时会把 `selectedAccount` 写成越界值（实测只登录 2 个账号却读到 9），
  而该值直接决定 `acc{N}_` 数据分区 —— 越界会让目标与已签记录全部落进空分区，
  界面表现为「配置凭空消失」。现在越界一律钳到 0 并记一条日志。
  *On account switch the host can write an out-of-range `selectedAccount` (measured: 9 while only 2 accounts are signed in). That value picks the `acc{N}_` data partition, so an out-of-range value sends all targets and signed-state into an empty partition and the UI looks like the config vanished. Out-of-range values are now clamped to 0 and logged.*
- **日志账号前缀过期 · Stale account prefix in logs**
  `[账号N]` 取自上次签到轮次的缓存，用户没切号也会标错账号。现在带实时账号，并附「武装时账号」用于比对。
  *The `[account N]` prefix came from the last check-in round's cache and could be wrong even without switching. Logs now carry the live account plus the arming account for comparison.*

- **跨午夜签到窗口现在真的能用 · Windows that cross midnight actually work now**
  以前窗口写成 `22:00-02:00` 会被当成非法：定时模式**整晚不排期**，非定时模式则把"窗口为空"当"不限"，变成全天都能签。现在两者都按跨天正确处理。
  *A window like `22:00-02:00` used to be treated as invalid: scheduled mode never planned anything, and non-scheduled mode treated "no window" as "no limit" and would sign all day. Both now handle midnight crossing properly.*
- **跨客户端同步：账号不再串位 · Cross-client sync no longer mixes up accounts**
  两台手机的账号顺序不一致时（A机 甲/乙、B机 乙/甲），按索引合并会把甲的签到记录写到乙头上。现在按账号自身的 user id 配对，本机没登录的账号直接跳过。
  *When the two devices order accounts differently, index-based merging wrote account A's signed-state onto account B. Pairing is now by the account's own user id, and accounts not signed in locally are skipped.*
- **收到其他客户端的配置后会重排时刻表 · Applying a synced config replans the timer**
  以前只改字段不重排，当日时刻表还按旧窗口跑，定时签到会跑到窗口外。
  *Previously only the fields changed, so the day's schedule still used the old window and timed check-ins could fire outside it.*
- **发送中状态的有效窗口与失败撤销对齐（90 秒 → 30 分钟） · Pending window now matches the failure-undo window**
  失败撤销特意等慢 bot 到 30 分钟，但发送中状态 90 秒就过期，导致 3 分钟后才回话的 bot 走不到撤销逻辑、失败被记成成功。
  *The undo path waited up to 30 minutes for slow bots, but the pending state expired after 90 seconds, so a bot replying after 3 minutes never reached it and a failure was recorded as success.*
- **跨端同步节流 · Cross-client sync is throttled**
  心跳每 45 秒都会读写同步文件，一小时白写 80 次盘。现在 5 分钟一次，改设置时立即推送。
  *The heartbeat synced files every 45 seconds (80 pointless writes an hour). Now every 5 minutes, with an immediate push when settings change.*
- **发版前自动检查测试标记 · Build checks the debug patch tag**
  `PATCH_TAG` 非空（本机测试标记没清）会直接构建失败，不再靠人记。
  *A non-empty `PATCH_TAG` now fails the build instead of relying on memory.*

### 新增 · New
- **判定词改成开关式 · Verdict words became switches**
  原来要求"自己往里加词"，等于把责任推给用户。现在默认用内置词表判定，另给两个开关：
  「自动判定成功 / 失败」总开关，以及「使用我的自定义词（叠加在内置之上）」—— 不勾选时输入框隐藏。
  *It used to ask you to add your own words. Built-in words judge by default now, with a master "auto-detect success / failure" toggle and "use my own words (on top of the built-ins)" — the custom fields stay hidden until you opt in.*
- **新增「宽松模式（来者不拒）」 · New "loose mode" switch**
  **开** = 点什么学什么（不再按关键词过滤）+ **只要机器人有回复就算成功**；
  **但命中明确失败词（活动已结束 / 请先关注 / 未绑定 等）仍判失败** —— 避免 bot 挂了也显示绿色。
  **关**（默认）= 完全按原有规则判定。开关在「设置 → 判定机器人回复」里。
  *For bots whose wording never matches the built-in keywords. **On**: learn whatever you tap (no keyword filter) and **treat any reply as success**. **Off** (default): judge by the existing rules. The switch lives under Settings → Judging bot replies.*


### 可靠性 · Reliability

- **补上纯逻辑单测，并挂进构建门禁 · Pure-logic unit tests, wired into the build gate**
  签到窗口 \/ 退避 \/ ID 规范化 \/ 回复判定等纯逻辑抽到 `SignLogic`，115 条断言，
  出包前自动跑，不过就构建失败。此前核心逻辑一行测试都没有。
  *Window \/ backoff \/ ID normalization \/ reply-verdict logic moved into `SignLogic` with 115 assertions, run automatically before packaging. The core previously had no tests at all.*
- **bot 回复认不出来时不再静默 · Unrecognized bot replies are no longer silent**
  以前三张关键词表都不命中就什么都不做，用户看到的是「点了、发出去了、没反应」。
  现在会记日志并在诊断包留下该条回复原文，同时提供「回复判定词」设置可自行加词。
  *Previously an unmatched reply did nothing at all, so the UI just looked unresponsive. Now it is logged, the raw reply is kept in the diagnostics package, and custom verdict words can be added in Settings.*
- **关键路径的异常不再被静默吞掉 · Exceptions on critical paths are no longer swallowed**
  36 处「catch 后什么都不做」改为记账（签到发送 \/ 回复判定 \/ 心跳 \/ 学习 \/ 同步等），
  诊断包的「静默异常」从此有实际内容。
  *36 silent catches on critical paths (sign send, reply verdict, heartbeat, learning, sync) now record instead of vanishing, so the diagnostics counter becomes meaningful.*

### 诊断 · Diagnostics

- **诊断包新增学习与 hook 状态 · Diagnostics now reports learning and hook state**
  学习开关（按钮 \/ 网络 \/ 关键词过滤 \/ 关键词表）、排除配置（排除的 bot 数 \/ 排除规则 \/ 捕获武装状态）、UI 按钮 hook 状态（挂载数 + 实际触发数）。此前完全不可见。
  *Learning switches (button \/ network \/ keyword filter \/ keyword list), blocklist config, and UI hook state (methods hooked + actual fire count). Previously invisible.*
- **诊断包头部显示补丁标记 · Patch tag shown in the diagnostics header**
  本机测试包用，正式版为空。
  *Used by local test builds; empty in release builds.*
- **诊断包新增账号字段原始值 · Diagnostics now shows the raw account field**
  `selectedAccount` 原始读数 + 已登录账号数，越界时直接标注。用于确认宿主切号的写入行为。
  *Raw `selectedAccount` reading plus the signed-in account count, flagged when out of range — to confirm what the host writes on account switch.*

### 维护范围 · Supported clients

仅主要维护 `org.telegram.messenger`（官方版）、`xyz.nextalone.nagram`（Nagram）、`com.exteraless.app`（ExteraLess）。
*Maintained: official Telegram, Nagram, ExteraLess. Other forks still inject if their flag classes are intact, but aren't officially maintained.*

## 1.5.7 (120) — 2026-09-23

### 新增

- **界面全面国际化（英文）**：内置英文界面，英文设备上开箱即用，无需任何设置。
  设置页新增「界面语言」三态开关（跟随系统 / 中文 / English）。
  覆盖主菜单、设置、目标列表、补签列表、教程、日志页按钮、分享与对话框，
  以及**发到收藏夹的每日摘要与连续失败告警**。
- **多账号数据隔离修复**：待签记录按账号前缀区分，两个账号用同一个 bot 时不再互相顶掉；
  新增「账号一览」界面，可逐账号查看与启停。

### 界面

- 英文下徽章与短按钮改用短词（`立即签到→Sign`、`目标→Targets`、`唤醒→Wake` 等），
  并允许折行，避免英文变长挤坏等宽布局。**中文布局未做任何改动。**
- 列表中「群 12345」这类占位文案改走模板翻译（英文显示 `Group 12345`）。

### 修复

- **签到倒计时混排**：定时模式下「约 X 分钟后」是拼接字符串，外层模板过了翻译但内部没有；
  现在整句走模板（`08:30 · in ~23 min`）。
- **署名残缺**：英文下 `出品` 词条曾译成空串，导致只剩 `(c) wlmosv`；改为整句模板。
- **诊断页整块未译**：诊断行的宿主包、当前账号、目标数、标志类四项直接拼接输出，全部改走模板。
- **弹窗按钮与分享标题未译**：删除确认框的「删除 / 取消」、系统分享面板标题。
- **日志页筛选与空态未译**：「目标：全部 / 目标：xxx / 没有匹配「xxx」的日志」。
- **进度条永远走不满**：冻结 / 排除的目标被算进了分母，导致活跃目标全部签完仍显示未满。
  现改为**只统计活跃目标**，冻结与排除的不参与计算（列表里仍可见，虚化并下沉到底部）。
- **「排除的 bot」没有真正生效**：原来只阻止被学习，已收录的目标照签不误。
  现在被排除的 bot 一并停止签到。
- **冻结条目视觉不一致**：原来只有「排除的 bot」会虚化，冻结的没有；现统一虚化并下沉。
- 版本号三处不同步的隐患：源码树 `module.prop` 曾落后于实际发布版本，现补上并加入构建期四查守卫。

### 维护范围

本版仍**仅对以下三个客户端做主要维护**：

| 客户端 | 包名 |
| --- | --- |
| Telegram（Play / 默认渠道） | `org.telegram.messenger` |
| Nagram | `xyz.nextalone.nagram` |
| ExteraLess | `com.exteraless.app` |

其它 Telegram fork 若标志类齐全仍会注入，但不再作为主要维护对象，适配不保证及时。

## 1.5.6 (119) — 2026-09-22

### 新增

- **三层黑名单**：给不想签的目标上锁 ——
  - **排除规则**（关键词 / 正则）：命中 bot 回复正文或按钮文案就不学习；一行一条、`#` 注释、`/…/` 当正则
  - **排除的 bot**：整只 bot 不学习、不自动签到，可多选
  - **目标冻结**：永久停签某一条目（与「暂停一周」区分）
- **排除管理**：主菜单独立入口，规则 · 排除列表 · 待确认集中一处；已排除的 bot 独立分组显示，目标删了也看得到
- **网络学习需确认**：网络学习命中的目标先进「待确认」，手动点「加入」才真正添加，防验证码类 bot 误加
- **目标可读性**：支持自定义备注名；列表显示 `名字 + @username` 副标题，不再裸露数字 ID
- **bot 矢量图标**：新增机器人图标，替换 emoji 与人头图标

### 界面

- 冻结 / 已排除 在目标列表有徽章标识，已排除条目整行虚化
- 对话框不再叠层，操作后即时刷新

### 修复

- **官方版 / Nagram 按钮学习失效**：改为按「参数类型」结构匹配 hook，不再依赖被混淆的方法名
- **回调签到误判**：前置命令发出后等面板真的刷新再点按钮（原来盲等 1.2 秒，bot 慢就面板过期）
- `TL_messages_getBotCallbackAnswer` 无 `hash` 字段导致网络层学习崩溃
- 手动添加被排除的 bot 时，自动解除排除
- 收藏夹汇总不再「签第一个就发」，等所有目标出结论

### 维护范围

自本版起，**仅对以下三个客户端做主要维护**：

| 客户端 | 包名 |
| --- | --- |
| Telegram（Play / 默认渠道） | `org.telegram.messenger` |
| Nagram | `xyz.nextalone.nagram` |
| ExteraLess | `com.exteraless.app` |

其它 Telegram fork 若标志类齐全仍会注入，但不再作为主要维护对象，适配不保证及时。

### 兼容

- Telegram 12.10.3 起按钮点击方法与 `AlertDialog$Builder` 的 setter 一样被方法名混淆（官方版 `didPressedBotButton` → `g`，Nagram → `f` / `h`）；模块改为**按参数类型结构匹配**定位并 hook，官方版与各 fork 通用
- 三客户端回调签到全流程实测通过

## 1.5.5 (118) — 2026-09-21

### 新增

- **群 / 频道签到**：群 ID（`-100…`）支持签到与回复判定；时刻表、补签、失败告警与私聊 bot 一致，列表显示群名或备注名
- **签到结果通知**：每账号每天一条摘要发到自己的收藏夹，不依赖系统通知权限；设置 → 通知（可「只通知失败」）
- **连续失败告警**：同一目标连续失败 3 天告警一次，签到成功即清零
- **跨客户端同步**：官方版 / Nagram / ExteraLess 之间同步目标与签到状态，任一客户端签的都算数；在哪改配置以哪为准
- **多账号独立配置**：签到窗口、定时、错开间隔、补签设置改按账号独立存储，互不覆盖
- **补签截止**：补签与签到窗口解耦 —— 窗口结束后仍补到该时刻（默认 23:00），当天不再提前作废

### 界面

- **图标矢量化**：新增 `Icons.java`，24×24 网格代码绘制，替换 26 种 emoji；不新增任何资源文件，各机型渲染一致
- **分类直达**：主菜单加「全部功能」横滑一行（目标 / 数据 / 系统 / 帮助 / 维护），取消「更多功能」二级页
- **教程重写**：按使用意图重写 16 节，补齐通知、主题、暂停、重试上限等此前漏写的说明
- **日志页**：固定「最新在上」，打开即定位最新；按天切分落盘（512KB × 7 天）；异常带堆栈、每条带账号与轮次上下文
- **诊断包**：新增运行环境与目标状态表
- **自绘对话框**：三宿主外观统一，不再依赖宿主 `AlertDialog` API
- **主题判定**：改为采样界面真实颜色定深浅，宿主无关、切主题即时跟随；新增手动切换（自动 / 日间 / 夜间）
- 目标类型可视化：列表左侧色条 + 类型徽章（群 / bot）；补签列表改两行式避免名称截断

### 修复

- 手动发指令被误判为已签，导致自动签到跳过该目标
- bot 回「已签过」不落盘，日历不绿且心跳每 90 秒重发
- 群签到发出后收不到结果判定（发送者与 peer 不一致被过滤）
- bot 回复「签到失败」时误记为成功，统计失真
- 重试上限失效；失败撤销已签的时间窗 10 → 30 分钟
- 重复定时器：多次触发叠加到点任务，多目标时出现重复签到
- 定时模式下「一开 TG 就立即签第一个」，未按时刻表执行
- 日志只读当天文件，历史记录整批读不到
- 日志「回到最新」方向相反（滚到最旧）
- 主界面停留几秒后消失（对话框栈未出栈）
- 切换账号时挂起定时器仍按旧账号时刻表触发
- 跨客户端同步改按条目配对，与账号索引解耦

### 兼容

- 适配 Telegram 12.10.3：`AlertDialog$Builder` 方法名被混淆（`setTitle` → `g` 等），对话框改为自绘规避
- 主题判定修复 Nagram 不跟深浅、ExteraLess 一直降级系统主题
- 修复 Nagram 12.8.1 回调签到 `InstantiationException`

## 1.5.4 (117) — 2026-09-20


### ⏰ 定时签到体系（全新）
- **定时签到开关**：开启后只在签到窗口内签到，窗口外所有自动触发（启动/网络/轮询/面板）一律不动作；关闭=全天自动补签
- **签到时间选择器**：点按钮弹系统时间选择器，免手输（默认 08:30-20:30）
- **当日时刻表**：窗口按目标数均分时段，每目标在自己时段随机取时刻，互不重叠、当天固定、重启不重摇
- **错开间隔可配置**：0=自动均分；设 N 分钟则相邻目标至少隔 N 分钟，防风控节奏自定
- **今日计划卡片**：每目标一行——已签显示实际签到时刻（绿）、待签显示计划时刻（琥珀）、窗口外标「明日排」
- 新增目标自动清当日时刻表重排；时刻表生成改用 org.json（修转义隐患）

### 🐛 修复
- **启动补签遵守窗口**：启动 10 秒补签不再 force 绕过签到窗口
- **面板事件补签遵守窗口**：bot 面板更新不再窗口外乱签
- **多目标同时齐发**：改为 3~10 秒随机间隔逐个发送

### 📄 日志系统升级
- 🎯 按目标过滤（弹窗选择，不再是循环切换）
- 📋 一键诊断包：错误+警告+最近 50 条+版本/窗口/目标摘要，复制即发
- ⬇ 加载更多（列表顶部卡片，上限 8000 条）
- 🎨 配色体系重做：时间灰列 + 级别色文字 + 左侧色条 + 错误/警告行淡色底，亮暗双套
- 日志页状态条显示当前筛选

### 🖌 界面与主题
- **自绘终端卡片对话框**：告别系统框（标题+✕+内容+底部按钮，深浅双套）
- **主题判定统一+多宿主适配**：ExteraLess 走 isCurrentThemeDark；官方/Nagram 12.10.3 走 o6.A0().q()
- **设置页美化**：四分组卡片 + 图标标签 + 开关两行 + 主色保存按钮
- 主界面状态卡加「⏳ 下次签到」倒计时（定时模式）
- 使用教程全面更新（定时/窗口/间隔/计划/日志排障）

### 🧹 维护
- 删除死代码 targetRowOld / menuItemOld；新增 ui-smoke.sh UI 冒烟测试（15 项断言）

## 1.5.3 (116) — 2026-09-19

### 🐛 修复
- **日历漏绿**：自动签到成功后连续天数与日历不同步（成功回调只写 last_ 漏记日历），列表已签✅但日历不绿；已同步记录并**回填历史**——旧版签过但没进日历的日子自动补绿
- **子界面叠层/闪烁**：进子界面层层叠新窗口、退出要按很多次、光标杵着不动；恢复单窗口导航（主菜单↔子界面正常返回、列表原地替换），快速重开时光标也正常闪烁

### 🎨 界面重排
- **主菜单分组**：18 项按「核心 / 工具 / 数据 / 系统 / 维护」分 5 组，高频置顶、危险操作沉底
- **目标列表行重排**：标题过长省略 + 徽章固定；第二行「状态(带色) · 指令 · 上次时间」三列对齐；状态色区分（已签=绿、重试/退避=琥珀、放弃=灰）
- **目标列表排序**：未签置顶 / 按名称 两种，选择持久化
- **标题动效 4 连**：每次打开轮换「霓虹呼吸 / 逐字波浪 / RGB 流光 / 键盘敲击」，深浅色双主题契合
- 类型徽章统一 [回调]/[指令] 等宽文本

### ✨ 新功能
- **📣 加入群组**：主菜单「系统」组新增入口，一键跳 TG 交流群

### 🔌 兼容
- 宿主白名单新增 **NextAlone Nagram**（xyz.nextalone.nagram）
- Nagram XF 30dcd6c 构建注入导致启动无响应，已版本锁定自动跳过注入

## 1.5.2 (115) — 2026-09-18

### ✨ 新功能
- **每日签到窗口**：设置里可配「每日签到窗口」（如 08:00-10:00），窗口外自动触发全部跳过、窗口内准点补签；秒级精度排程 + 0~2 分钟随机偏移防风控；「进入窗口」触发豁免节流，不被其他操作挡住
- **连续签到日历**：首页显示连续签到天数 + 最近 14 天打卡格子（绿=已签，1=13 天前 · 14=今天）；跨天自动累加、断签归零，按账号隔离；旧版签到记录自动兼容
- **预设模板**：/jmb 主菜单新增「📚 预设模板」，内置示例模板点选即改即加（bot ID + 指令可编辑）

### 🎨 界面与体验
- 主菜单 18 项改双排网格卡片 + 按压缩放反馈，滚动长度减半；修复新版 Telegram 主面板内容无法滚动
- 面板开启动效：顶部扫光、命令行逐字打字与光标闪烁、状态呼吸灯、状态卡 / 日志卡渐进显现、菜单格错落亮起；标题字符动态效果；15 秒内重复打开面板直接秒开
- 连续签到文案与关键词表优化（关键词清空自动回落新默认）

### 🔌 兼容与适配
- **Telegram 12.10.3**：新版重构了对话框 Builder（setTitle / setView 移除），模块自动降级为主题化系统框，功能不受影响
- **ExteraLess**（ExteraGram fork，com.exteraless.app）加入白名单与声明式作用域，静态核对 + 真机实测
- 启动期保护：注入后 30 秒内自动处理静默放行，避免高频宿主启动时卡顿（针对 Nagram XF 30dcd6c 构建的启动无响应问题，该构建暂不注入）
- sendRequest 快速路径（非相关请求零成本放行）、防重入、账号同步节流

### 🔧 其他
- 终端风新图标（深色渐变底 + 青色纸飞机）；模块元数据规范化（xposeddescription 改资源引用 + 中文简介）
- 版本三处同步 115 / 1.5.2（CI 版本守卫护航）
## 1.5.1 (114) — 2026-09-18

### 界面：日间模式适配（终端风色板主题化）
- 终端风界面全部配色改为跟随 Telegram 主题：日间=浅灰蓝卡片 + 深色文字 + 高对比描边；暗色=原配色不变
- 修复日间模式下深色卡片嵌浅色背景的割裂感、青色低透明度描边几乎不可见的问题
- 分隔线 / 灰色提示 / 编辑框等弱对比元素统一走主题色板
- 深浅色判定改为跟随 Telegram 主题开关（原跟随系统：TG 内切日间、系统仍是暗色时界面不变色）

### 修复
- 更新检查"永远显示可更新"：UpdateChecker.VERSION_CODE 停在 112，远端 113 > 112 导致永远判定有新版本；本次与 build.gradle / module.prop 统一到 114 / 1.5.1
## 1.5.0 (113) — 2026-09-17

### 🔴 修复：回调签到全链路（本版核心）
- **TL 协议 flags 修复**：`TL_messages_getBotCallbackAnswer` 未写 `flags` 位导致 `data` 可选字段未序列化，服务器一律回 `DATA_INVALID`（此前换任何 bot、刷任何新面板都失败）。现在请求字段布局与官方客户端一致。
- **Live Panel 面板实时引擎**：模块持续跟踪每个 bot 的最新面板（bot 发带键盘消息、你手动点按钮时自动采集）→ 重放前先在当前面板按「data 精确 > 文本一致 > 最近点击」自适应匹配，用**最新** msg_id + data；data 每次都变的 bot 同样跟随。
- **一次性按钮自愈**：同消息按钮被点过后再点会 `DATA_INVALID`，此时自动拉新面板（发前置命令）重试一次，成功落地新 msg_id，不再闷头退避。
- **面板采集链路解包**：`processUpdate*` 首参是 Updates 容器而非单条 update，解包后逐条处理——修复了「bot 回复判定 + 面板采集」这条链从装机起从未运行的问题。
- **按钮类型识别改为功能探测**：能取到回调 data 即判定为回调族，不再依赖类名猜测——新架构按钮不会再被误学成文字目标。
- **语义判定三态**：bot 回复分为「成功 / 已签过 / 失败」三态；失败自动撤销已签并按指数退避重试。
- **BOT_RESPONSE_TIMEOUT 长退避**：bot 不即时回执时 15 分钟后再试、当日最多 2 次，不再连打空转。

### ✨ 新功能
- 回调绑定查重改为「刷新 msg_id/指纹」而非静默跳过；data 为空的按钮在捕获框分级显示（文本/链接按钮提示转文本目标）
- 目标可**暂停一周**（📋 条目操作 ⏸）
- **单账号每日动作上限**（默认 60，`jmb_cap` 可调，防风控）
- 签到动作加入 300–1200ms 随机间隔，平滑连发特征
- `/jmb log`（最近 400 行日志一键复制到剪贴板）、`/jmb update`（无视冷却强制检查更新）
- 成功/失败按账号统计（`acc{N}_ok/_err`）显示在首页
- 前置命令**模板一键添加**（/start、/menu、/qd、/checkin、签到、开始、菜单，点选追加可自定义）
- 设置面板「每日重试上限」改为 −/+ 步进器

### 🎨 界面（终端 / 黑客风大改版）
- 主界面全新暗色终端风格：等宽字体、霓虹青/绿描边、圆角面板
- 头部状态徽章 `[ON]/[OFF]`（按钮学习/网络学习/过滤/唤醒）
- **实时日志卡**（tail -f：面板开着每 4 秒自动刷新最近 4 条，无需重开面板）
- 快捷命令按钮行：▶ 立即签到 / → 目标 / ⏁ 日志 / ⚔ 自检
- 标题行右上 `[START]` 一键打开作者 GitHub
- 菜单项全局统一暗色终端卡片风
- 作者标识保留（由 wlmosv 出品），仅移除设置项说明里的「署名」字样

### 🧹 清理
- 移除 docs/ 下 v1.2.1 时代的三份一次性发布文档
- README / CHANGELOG 同步更新至 1.5.0

## v1.4.3 (versionCode 112) - 自诊断能告诉你"为什么没注入" + 作用域可自动申请

- **自诊断逐项判定**：三个 Telegram 标志类（ConnectionsManager / ChatActivityEnterView / UserConfig）各自在不在，
  缺哪个直接写出来；不注入时日志也会说明原因，不再只有"跳过"两个字。
- **新增：作用域自动申请（libxposed 102 模块服务）**。首次注入后模块会问框架："这些已知 Telegram 客户端还没在我的
  作用域里，能加上吗？"框架侧以**系统通知**让你一键确认（模块本身没有、也不会去写 LSPosed 的数据库）。
  之后换手机、出新 fork、或你重装客户端导致作用域丢失，都不用再去作用域列表里翻应用。
  - 每天最多发起一轮，不会反复弹通知；`scope_request_blocked`（你在管理器里勾了"阻止作用域请求"）时会如实说明
  - 非 LSPosed / 旧框架拿不到该服务时全部静默跳过，不影响签到主流程
  - 结果与失败原因在 `/jmb` -> 🩺 自诊断 里可查
- 依赖：新增 `io.github.libxposed:service` + `interface`（AIDL 客户端，共 43KB，零第三方库、零 kotlin），打进包内

## v1.4.2 (versionCode 111) - 签到调度与多账号修正 + 运行日志重做 + 跨账号复制目标

本版把整轮审计（P0/P1/P2）的修复与新增功能一次做完。1.4.1 与 110 是开发自测用的内部构建号，
从未发布到任何仓库，正式版本号为 v1.4.2 / 111。

- **[P0] 同一天的退避与重试上限失效**：失败的目标不再被反复重发刷 bot；跨天判定改用 `retry_day_`，
  设置页的「重试上限」真正生效。
- **[P0] 「签全部账号」只签了第一个账号**：整轮走 force，不再被自己刚设的 60 秒全局节流挡掉。
- **[P1] 签到状态与目标缓存跟随账号**：切换账号后不再拿上一个账号的列表判重、分配 id、写「已签」。
- **[P1] 线程安全**：目标列表走锁与快照，发送中/去重/唤醒集合改并发容器，日期格式化不再共享实例
  （旧版会 CME 或日期错乱，且异常被吞后表现为「点了没学到」）。
- **[P1] 僵尸目标处理**：取不到 bot 会话数据时先尝试从会话列表解析 peer 自救；仍取不到才计入退避与
  重试上限，当天放弃并说明下一步怎么做；目标是群/频道则直接判不可签。
- **[P1] 编辑目标里清空「前置命令」现在真的落盘**，不再重启后复活；导入的配置若数值类型不一致，
  条目不会再静默消失。
- **[P1] `/jmb` 只认恰好 `/jmb` 或 `/jmb 参数`**，不再吞掉 `/jmbx` 这类正常消息；发送中状态 90 秒
  自动过期，卡死可自愈。
- **[P1] 捕获模式 2 分钟自动解除**；Activity 销毁即释放、弹窗前统一判活（治「发 /jmb 没反应」与泄漏）。
- **[P1] 网络层自动学习加了开关并持久化**（默认仍为开）；回复判失败的词表去掉「请先/不能/无法/错误」，
  不再把正常回复误判成失败并撤销已签。
- **[新增] 复制目标到其它账号**（主菜单里）：把当前账号的目标一次性复制给其它账号，只复制目标本身，
  不带「今天已签」与重试状态；同 bot 同指令自动跳过并报告跳过数。
- **[重做] 运行日志**：错误/警告/成功/普通/调试五级；内存 800 条 + 落盘历史（256KB x 5 分片轮转），
  重启后仍可翻查；界面支持搜索、级别筛选、正序倒序切换、长按单行复制、清空（可先导出一份再清）、
  导出带级别与统计；删掉三套无人调用的旧日志/旧菜单界面。
- **[重做] 导入配置**：先列出候选备份（文件名、版本、导出时间、项数），再选「合并」或「覆盖」，
  结束时报真实结论（当前账号目标数从几个变几个；没变就直说没变）；不认识的键一律不写入。
- **[策略] Toast 降噪但不失联**：启动汇总每天最多一条（并提示还有几个账号没学习目标）；签到结果
  8 秒窗口合并成一条；同类提示 5 分钟去重；「今天已经签到过了」保持每天最多一次。
- **[清理] 历史遗留的无前缀老键一次性搬正**（v1.2.2 迁移时漏下的孤儿键）；删除与清空统一按「是否
  目标键」判定，设置项一律保留。
- **[改进] 更新链**：检查失败不再占用 12 小时冷却；GitHub 403/限流不再被报成「所有候选仓库都不可达」；
  下载安装包按同 Release 的 `sha256sum.txt` 校验，不匹配就删掉坏包并说明期望与实际。
- **[体验] 自诊断与主界面逐账号列出目标数**，不再露出 0 基账号编号；日志时间戳多余括号等文案修正。
## v1.4.0 (versionCode 108) —— 大改版：回调签到可用又可控 + 全新界面 + 配置彻底可清理

本版把 1.3.1 之后未发布的改进并成一次发布：修掉配置删不净与回调类型丢失，重做回调的添加与调试，并把管理界面整体换成卡片式设计。

- **新增：回调按钮可手动绑定多个。** 「➕ 添加目标」拆成「⌨️ 文本指令」与「🔘 回调按钮(捕获)」：进捕获模式后去 bot 会话点一下按钮，模块列出那条消息里的所有内联按钮，点哪个绑哪个，可连点多个，同 bot 同按钮自动去重；绑定不受关键词限制。
- **新增：🧪 测试 / 🔬 回调调试台。** 调试台列出当前面板全部按钮，点任意一个即时发一次该回调并把机器人返回显示出来；列表内每条目标也可「测试」。正常签到成功同样回报机器人返回文本。
- **新增：每条目标自带「前置命令序列」。** 针对不主动推面板的 bot，条目里填 `/start`、`菜单` 等（逗号或换行分隔，可多条），签到/测试前先依次发送拉起面板再重放按钮；设置里的全局唤醒命令降为默认值。
- **新增：🔁 重绑为回调。** 1.3.1 期间被误存成“指令”的旧回调，进条目操作点一下、再去点它的按钮即可按真实回调重建。
- **修复：删除配置有残留、重开 TG 又复活（第三方 fork 尤其明显）。** 逐条删除改为跨全部账号前缀（含无前缀旧键）彻底清除，删除前增加二次确认；新增 `🧹 清空所有配置` 一键跨全部账号重置（仅保留设置）。
- **修复：回调按钮重启后变“发送消息/指令”。** 加载时优先读回 `kind_`/`did_`，只有确实缺失才回落文本，回调类型可靠保留。
- **变更：自动学习与关键词解耦，且默认不再乱加。** 新增开关「自动学习：点一下按钮就加入列表」默认关闭（关了就用捕获/调试台手动加，不会误加），打开后默认再叠加「仅加命中关键词的按钮」过滤。捕获 / 调试台 / 重绑始终不受限制。
- **变更：界面大改版。** 顶部概览卡显示当前账号、目标数、今日已签、开关状态与其它账号目标数；菜单项与目标行统一圆角卡片、图标色块、类型徽标（🔵回调 / ⌨指令）；自动适配深浅色并取用 Telegram 主题色；设置改用开关控件；署名 wlmosv。
- **新增：📖 使用教程（分节，首次自动弹出一次）与 🩺 自诊断（列出关键反射锚点是否解析与失败原因，便于排查第三方客户端适配）。**
- **变更：运行日志分级着色、倒序显示**（成功绿 / 失败红 / 警告橙），导出仍写到系统「下载」目录。
- **版本一致性：** `app/build.gradle` 与 `UpdateChecker` 统一为 108 / v1.4.0（此前 gradle 停在 106/1.3.0）。
- **兼容：** prefs 文件名、导出 json 格式、更新通道与签名 key 均不变，versionCode 107 → 108。老用户覆盖安装即可，学过的目标与已签状态原样保留。


## v1.3.1 (versionCode 107) —— 修复回调按钮签到不可用

- **修复：回调按钮签到在 TG 12.10.1 上不可用。** v1.3.0 新增回调按钮签到，但适配 TG 12.10.1 时读按钮 payload 的字段写错，导致点签到按钮学不进去、重放请求缺 msg_id 发不出去，实际无法签到（只会发一条文本消息，bot 回复不支持）。

- **按钮 data 读取兼容新架构：** 适配 `KeyboardButtonProto.getData()` 方法与 `mType.data` 字段（TG 12.10.1 重构后按钮不再有 data 字段）。

- **回调重放补齐 msg_id：** `TL_messages_getBotCallbackAnswer` 的 msg_id 是必填序列化字段，学习时记录按钮所在消息 id，重放时写入。

- **移除对已不存在 hash 字段的赋值：** 此前 `setFieldVal(req, "hash", ...)` 会抛异常被吞，导致请求未发出，现已移除。

- **兼容：** 签到数据、导出 json 格式、更新通道与签名 key 均不变，老用户覆盖安装即可。

## v1.3.0 (versionCode 106) —— 大功能版：回调按钮签到 + 一 bot 多指令 + 全账号签到

- **新增：回调按钮（inline button）签到支持。** 签到 bot 用回调按钮（点按钮触发而非发文本指令）现在可以直接支持：在聊天里点一次 bot 的签到按钮即可自动学习，之后每天自动重放该回调。学习时记录按钮文案 + callback data（payload），重放走 `TL_messages_getBotCallbackAnswer`；链接/游戏类按钮（无 data）不会被误学。已学文本指令目标不受影响，两者可并存。
- **新增：一个 bot 可登记多条签到目标。** 此前同一 bot 只能存一条指令，后添加的会覆盖旧的；现在同一 bot 的不同指令、以及文本 + 回调按钮可以同时存在，各自独立签到、独立状态、独立重试。手动添加重复指令会被拦截提示。
- **新增：一键签全部账号（🌐 签全部账号）。** 遍历所有已激活账号，每个账号用各自独立的目标集、各自的 MessagesController/ConnectionsManager 发签到，互不干扰；结果按账号打印在运行日志。账号间数据隔离逻辑不变。
- **变更：目标条目模型升级为「条目制」。** 存储键新增 `kind_/did_/data_/hash_`（回调条目专用），旧数据 `acc{N}_learned_<did>` 原键迁移、零改写，覆盖升级后目标与已签状态原样保留；导出/导入（整文件备份）天然兼容新键。
- **修复（随重构）：** 手动添加同一 bot 第二指令不再覆盖第一条；回复语义判定失败撤销按「最近 10 分钟内发过请求的条目」精确撤销，不再整 bot 连坐。
- **兼容：** 签到数据、导出 json 格式、更新通道与签名 key 均不变；仅新增键，不删除任何旧键。老用户覆盖安装即可。
## v1.2.3 (versionCode 105) —— 签到可靠性修复

- **修复：重试计数跨天不重置。** 此前某天用完每日重试上限后，该目标从此每天都被"今日重试已达上限"跳过，自动签到永久失效（只能手动签一次或删除重学恢复）。现在检测到新的一天会自动清零重试计数与退避。
- **修复：失败后"已签"标记不撤销。** 此前模块发出签到请求时先乐观标记已签，若随后请求报错（非永久失败 / FLOOD_WAIT），标记不会被撤销，导致"退避重试"永远不会真正执行、界面却显示已签 ✅。现在两类失败都会撤销当日已签标记，由轮询按退避计划真实重试。
- **修复：FLOOD_WAIT 不再固定 60 秒重发。** 现在解析服务器返回的等待秒数（`FLOOD_WAIT_<sec>`），写入退避计划后等待，不再空转重发加重限流；限流现在也计入每日重试上限。
- **修复：Bot 回复语义判定在 TG 12.10.1+ 失效。** `processUpdate` 已改名 `processUpdateArray`，改为按 `processUpdate` 前缀匹配 hook，新旧两代宿主都兼容（v1.2.2 仅诊断，本版真正修复）。
- **修复：Bot 回复判定失败时的退避档位** 按当前重试次数取值，不再写死 15 分钟档。
- **新增：🧾 导出运行日志**（`/jmb` 菜单）。写入系统「下载」目录（MediaStore，无需存储权限），含宿主包名与版本信息，便于反馈第三方客户端问题。
- **新增：目标列表显示 bot 用户名与上次签到时间**，不再只有裸 uid；🚀 立即签到页新增"全部签到"一键按钮。
- **清理：删除零引用死代码 `store/Store.java`。**
- **兼容：** 签到数据、导出 json 格式、更新通道与签名 key 均不变，覆盖安装即可，目标与已签状态不受影响。

## v1.2.2 (versionCode 104) —— 多客户端支持（issue #1 / #2）

- **新增：宿主判定不再写死包名。** 新增 `Hosts`：已知包名白名单 + 标志类能力探测，命中任意一条才注入。
  - 白名单：`org.telegram.messenger`、`org.telegram.messenger.web`（官网直连版，issue #1）、`fork.risin42.nagramx`（Nagram XF，issue #2）、`nu.gpu.nagram`、`nu.gpu.nagramx`、`nu.gpu.nagram.web`
  - 能力探测：宿主 ClassLoader 能解析 `org.telegram.tgnet.ConnectionsManager` + `org.telegram.ui.Components.ChatActivityEnterView` + `org.telegram.messenger.UserConfig` 即视为 Telegram-Android 血统，新 fork 不必等模块更新；换内核的客户端（Telegram X）标志类不齐全，不会被误注入
  - 静态核对：官方 12.10.1(70382) / 官网 web 12.10.1(70389) / NagramXF 12.10.1-dec46b0(1250) 三个真实包里，14 个反射类与 `didPressedBotButton`(2 重载)、`sendRequest`(7 重载)、`MessagesController.getInstance`、`MessagesStorage.getInstance/getUser`、`UserConfig.selectedAccount`、`getInputPeer`、`ChatActivity.onResume`、`LaunchActivity.onResume` 逐项一致；其中 Nagram XF 已真机运行时实测通过（注入与签到），其它第三方包欢迎带运行日志反馈
- **变更：多客户端可观测。** 注入日志标注命中方式（已知客户端 / 能力探测），`/jmb → 📄 运行日志` 首行记录宿主包名；热重载沿用首次命中的宿主包名。
- **修复（仅诊断，不改行为）：** 按名字扫描方法的 4 个 hook 现在如实打印"匹配 N 个方法"，N=0 时告警。此前 `MessagesController.processUpdate` 在 TG 12.10.1 已改名 `processUpdateArray`，扫描 0 命中却照样打 `hooked`，把"Bot 回复语义判定"这条失效触发源掩盖了。
- **兼容：** 签到数据、导出 json 格式、更新通道与签名 key 均不变，可直接覆盖升级；老用户不需要重新学习目标。

## v1.2.1 (versionCode 103)
- 新增：模块内置检查更新。启动后 12 小时冷却静默查 GitHub Releases，发现新版 Toast 提示；`/jmb → 🔄 检查更新` 可强制查看版本、更新说明与大小，并把安装包下载到系统「下载」目录后交由系统安装器确认（不申请安装权限，不自动安装）。
- 新增：`/jmb → 📤 导出配置 / 📥 导入配置`。导出 `tg_autosign_gen` 与 `tg_autosign_v2` 两份偏好（目标、关键词、重试上限、签到状态），换账号或换手机不用重新学习目标；导入为只合并不清空。
- 新增：版本号单一来源 `UpdateChecker.VERSION_NAME/VERSION_CODE`，修正日志里残留的 `v2.2` / `jmb界面版 v1.0` 与实际版本不符。
- 变更：tag 规则明确为 git tag `v1.2.1` + GitHub Release tag `103-1.2.1`（前缀数字即远端 versionCode，内置更新器判定最稳；纯版本号 `v1.2.1` 写法同样兼容）。
- 清理：删除 v2「独立管理 App」时代残留的死代码——`ui/MainActivity`、`ui/LogActivity`、`ui/SettingsActivity`、`ui/TargetAdapter`、`ui/TGAutoSignWidget`、`store/Bridge`、`store/Notifier` 共 7 个类 744 行，以及 5 个 layout、`badge_bg`、`widget_bg`、`appwidget_info` 与 5 个颜色；`AndroidManifest.xml` 从未注册过任何 Activity/Receiver，桌面小组件也因此一直不出现。同时去掉不再需要的 `POST_NOTIFICATIONS` 权限与 `androidx.recyclerview` / `androidx.core` 依赖。
- 安全：`build.gradle` 移除硬编码签名口令与 keystore 路径，改为环境变量注入（`TGAS_KEYSTORE` / `TGAS_KEYSTORE_PASS` / `TGAS_KEY_ALIAS` / `TGAS_KEY_PASS`）；`keystore/` 加入 .gitignore。本版 APK 唯一权限为 `INTERNET`。

## v1.2.0（2026-09-08）—— 修复签到不发送 + 按钮学习关键词过滤

- **修复签到不发送**：`MessagesController.getInputPeer` 反射参数类型错误（`Object` → 实际应为 `TLObject`），此前手动/自动签到都在「构造 InputPeer 失败」处静默退出（表现为「已命令签到」但没有任何消息发出），现已恢复正常发送
- **按钮学习增加关键词过滤**：点按不含已配置关键词的按钮一律不添加目标；手动「添加目标」不受影响（显式操作不做关键词门槛）
- **适配 TG 12.10.1**：按钮文案读取优先走 `getText()`（兼容 `KeyboardButtonProto` 新接口结构），`text` 字段兜底
- 设置页补全「保存」按钮，关键词 / 每日重试上限即时生效并持久化
