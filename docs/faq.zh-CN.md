[English](faq.md) · 简体中文

# 常见问题

## 为什么 Looma 需要所有文件访问权限？

Looma 通过 `java.io.File` 原地读写 `.md` 文件，让 Obsidian、Syncthing 等其他应用直接看到同一份文件。分区存储 API 会迫使应用复制整个笔记库，或经过较慢的文档提供器读写。Looma 只访问你主动连接的笔记库文件夹。

在 Android 9 与 Android 10（API 28、29）上，Looma 请求 `READ_EXTERNAL_STORAGE` 与 `WRITE_EXTERNAL_STORAGE` 权限；在 Android 11 及以上版本请求 `MANAGE_EXTERNAL_STORAGE`。

## Looma 会把我的笔记发送到网络吗？

默认不会。Looma 没有账号系统，也没有任何数据埋点。仅当你主动触发以下功能时才会产生网络请求：

- **下载端侧模型。** 下载语义搜索模型 EmbeddingGemma 2（约 165 MB）或端侧助手模型 Gemma 4 E2B / E4B 时，Looma 从 Hugging Face 拉取文件并校验 SHA-256。下载完成后，索引、语义检索与端侧问答全部离线运行。
- **调用云端模型服务商。** 选用云端模型向助手提问时，你的问题、相关笔记片段与工具结果会发送到你配置的服务商。切换到端侧模型后数据不会离开手机。API key 仅加密保存在本机。
- **笔记库同步。** 配置 R2 或 S3 并执行同步时，Looma 与你的存储桶交换笔记库文件。
- **S3 图床。** 开启 S3 图床后，你插入的图片会上传至配置的 S3 兼容存储桶。

## 哪些文件夹可以作为笔记库？

手机内部共享存储下的任意文件夹（例如 `Documents/Notes`）均可。不支持存储根目录、外置 SD 卡与云盘目录。

## 可以直接使用现有的 Obsidian 笔记库吗？

可以。详见[与 Obsidian 配合使用](guides/obsidian.zh-CN.md)。

## 笔记库同步与 S3 图床可以共用同一个 R2 或 S3 存储桶吗？

可以。只要为两项功能设置互不重叠的前缀即可，例如**笔记库同步**使用 `vault/`，**S3 图床**使用 `images/`。

## 删除的笔记在哪里？

删除的笔记会移入笔记库内的 `.looma/trash/` 目录。在导航菜单打开**回收站**即可还原或永久删除。

## 为什么出现了 "conflicted copy" 冲突副本文件？

你在 Looma 编辑期间其他应用修改了同一篇笔记，或两次同步之间本地与远端同时改动了同一个文件。Looma 保留双方内容以避免丢失。手动合并内容后删除冲突副本即可。

## 哪些手机可以安装 Looma？

正式版 Release APK 支持运行 Android 9.0 及以上的 64 位 ARM 手机（`arm64-v8a`），覆盖 2018 年以来绝大多数安卓机型。如需在 x86 模拟器、Chromebook 或 32 位设备上运行，请从源码构建 `devRelease` 或 `debug` 包。

## v0.5.0 的助手（Agent）与 v0.3.0 的 Ask 有什么区别？

v0.3.0 的 **Ask** 使用自研工具循环并集成 Firebase AI Logic。0.5.0 将其重建为基于 Google ADK 2.2.0 的**助手**，去除了 Firebase 依赖，统一支持端侧 LiteRT-LM（Gemma 4 E2B/E4B 及 SAF 导入）与云端 API 服务商，并提供按笔记库隔离的 Room 对话历史、内置与自定义技能、滑动窗口上下文压缩及端侧 AppSearch 跨会话记忆。助手对笔记库保持只读，仅在你点击**保存为笔记**时写入文件。详见[使用助手向笔记库提问](guides/agent.zh-CN.md)。

## 文件大小和文件名有限制吗？

有。代码中对各项大小与长度的上限如下：

- **单篇 Markdown 笔记：** 2 MiB（`MAX_MARKDOWN_BYTES`）。
- **插入图片：** 12 MiB（`MAX_IMAGE_BYTES`）。
- **同步文件：** 100 MiB（`SyncFileFilter.MAX_SYNC_FILE_BYTES`）。
- **笔记或文件夹名称：** 72 个字符，不含 `.md` 后缀（`VaultPathRules.MAX_NAME_LENGTH`）。

## 有 iOS 或桌面端应用吗？

暂无。Looma 目前仅提供 Android 端。仓库中存在 Windows 端原型，目前处于暂停开发状态。
