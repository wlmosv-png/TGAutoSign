# 隐私与数据说明

本说明依据当前正式版 **1.7.6（176）** 的功能与源码整理，区分模块的技术能力、实际用途和用户主动开启的联网／导出行为。

## 运行位置与能力边界

TGAutoSign 是注入 Telegram 进程的 LSPosed 模块，没有独立账号登录或账号托管服务。它使用宿主的内存、存储和执行能力，因此**技术上具备接触宿主消息的能力**；不能把“不会上传聊天历史”理解为“技术上看不到任何聊天”。

签到逻辑主要使用目标标识、按钮／指令、当前任务及相关 Bot／群回复，来学习目标、发送签到、匹配回复和记录结果。不要求你另行提供验证码、账号密码或 Telegram API 凭据。

## 会处理和保存的数据

| 数据 | 用途与位置 |
| --- | --- |
| 目标会话 ID、Bot 信息、按钮 data／指令、备注 | 执行与展示签到目标；保存在宿主侧配置中。 |
| 账号归属、计划时刻、日期、在途／待确认／重试／结果状态 | 调度、隔离账号、判断是否已经完成。 |
| 宿主包名、版本及结构解析缓存 | 适配宿主构建，减少重复扫描。 |
| 回复原文与候选信息 | 判定、未识别回复处理和规则学习所需；相关内容可能出现在处理列表、诊断或导出中，不承诺任何原文都绝不持久化。 |
| 日志、统计与日历 | 排查与展示签到情况；日志可能包含目标信息、命中词及截断后的回复原文。 |
| 外部通知地址与设置 | 按你的配置发送通知；地址可能内含主题、key 或令牌，应当保密。 |

私有配置位于对应 Telegram 客户端的应用私有目录。导出、备份、日志与同步文件还可能写到客户端外部文件目录或导出位置；并非所有数据都只在一份 `shared_prefs` 文件中。

## 联网行为

不能笼统宣传“唯一联网只有更新检查”。需区分：

1. **Telegram 内的签到与消息操作**：通过宿主执行，仍使用 Telegram 的网络，包括发送配置的指令、按钮请求、批量文本与已开启的收藏夹摘要。
2. **更新服务**：模块可定期查询 GitHub 发布信息，更新检查可关闭；主动下载更新也会连接发布资源及其重定向地址。更新检查并不用于上传签到配置或聊天历史。
3. **可选外部通知**：配置并使用 ntfy、Bark 或 Webhook 时，模块会向指定端点发送通知文本。ntfy 使用 POST 正文，Webhook 发送含 `text` 的 JSON，Bark 的通知标题与正文可能位于 URL 路径中。端点运营方、代理或访问日志因此可能接触通知内容；建议使用 HTTPS 并选择可信服务。

这里没有内置的开发者账号托管或聊天历史上传服务。外部通知是用户指定的独立接收方，不能因其可选就从联网说明中省略。

## 跨客户端交换、导出与备份

模块可写出配置与签到状态供 **Root 侧文件合并机制**处理，再读取合并结果。此机制不等于模块自带云同步；你自行部署的桥接、同步或备份工具如何传输和保存文件，需要另外审查。

导出文件、自动备份、诊断包与日志都可能含敏感目标信息、规则、账号归属或回复片段。分享前检查并脱敏；不要公开通知 key、私人 ID 或未识别回复原文。

## 权限与删除

模块 APK 声明 `INTERNET`，不声明存储、位置、通讯录、系统通知或安装权限。其工作能力主要来自注入宿主，**不能仅凭模块权限少就认为没有数据访问能力**。

卸载 Telegram／清除宿主数据会删除私有状态；外部目录、手动复制的导出文件、Root 侧合并副本、第三方通知端点的记录等不一定同时消失，需要分别处理。卸载或清空前应导出并确认备份。

## 核查入口

- [源码](https://github.com/wlmosv-png/TGAutoSign)
- [常见问题](docs/FAQ.md)
- [安全与构建校验](SECURITY.md)
- 重点代码：`TGAutoSignCore.java` 的 `sendExternal`、`syncPush`／同步读取与导出逻辑，以及 `update/UpdateChecker.java`。

---

## English summary

TGAutoSign runs inside Telegram and inherits the host process's capabilities. It does not request a separate account password, login code or Telegram API credentials. Check-in logic uses configured targets, actions, related replies and task state. Configuration, pending/unrecognized replies, logs, exports, backups and file-based sync data can contain sensitive information; logs may include truncated reply text.

Network behavior is **not limited to an update check**: actions and Saved Messages summaries use Telegram; release checks/downloads use the release service; optional ntfy/Bark/Webhook alerts send notification text to the endpoint you configure. Bark may include the text in its request URL. Cross-client state exchange needs a separate root-side merge setup; review any bridge or cloud tool you add yourself.

The APK declares `INTERNET`, but low APK permission count is not a guarantee of limited access after injection. Review and redact exported material before sharing. Clearing Telegram data does not necessarily remove copied backups, root-side files or records held by external notification providers.
