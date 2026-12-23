[English](CHANGELOG.md) · 简体中文

# 更新日志

本文件记录每个版本的主要变更，格式遵循 [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)，版本号遵循[语义化版本](https://semver.org/)。

## [0.5.0] - 2026-12-23

### 新增

- **笔记库助手（Agent）。** 基于 Google ADK 2.2.0 重建笔记库问答助手，提供只读工具（`search_notes`、`read_note`、`semantic_search`）、流式输出、思考强度调节与一键**另存为笔记**。
- **端侧 LiteRT-LM 模型。** 在**设置** > **模型与服务商**中支持 Gemma 4 E2B 与 E4B 断点续传下载（SHA-256 校验）及本地 `.litertlm` 文件 SAF 导入，内置 GPU 优先与持久化 CPU 回退、Gemma 4 思考通道与预算控制，以及与 `EmbeddingGemma` 协同的低内存租约管理。
- **ADK 会话、压缩、技能与记忆。** 接入按笔记库隔离的对话历史持久化（`RoomSessionService`）、滑动窗口上下文压缩（`EventsCompactionConfig`）、内置与 `.looma/skills/` 自定义技能（`SkillToolset`）及端侧跨会话记忆（`AppSearchMemoryService` 与 `LoadMemoryTool`）。
- **云端模型服务商。** 支持 OpenAI Chat Completions、Anthropic Messages 与 Gemini generateContent 协议，内置 OpenAI、Anthropic、Gemini、DeepSeek、OpenRouter 与 OpenCode Go 预设，API key 由 Android Keystore 加密存储。
- **笔记库双向同步。** 在 `feature/sync/` 重建 Cloudflare R2 与 S3 兼容存储双向同步，支持首次同步预览、双端并发冲突副本、Obsidian Remotely Save 未加密布局兼容、WorkManager 前台服务、列举+写入+删除连通性探针，以及远端删除笔记移入 `.looma/trash/` 可还原保护。
- **双语文档与演示笔记库。** 补齐全部用户与架构指南的简体中文版本，并将 `docs/sample-vault/` 升级为含 14 篇中文演示笔记与 2 个自定义助手技能的演示库。

### 修复

- 在 S3 `HEAD` 与 `DELETE` 请求上显式携带 `Accept-Encoding: identity`，在 `S3Client` 与 `S3XmlParser` 中统一剥离 RFC 9110 弱 ETag 前缀（`W/"..."`），并在远端删除前拒绝空预期 ETag。
- 在 R8 ProGuard 规则中保留 SnakeYAML 类名，确保 Release 构建下 ADK `SkillToolset` 正常解析 `SKILL.md` frontmatter。
- S3 连接测试通过上传并删除探针对象完整校验写入与删除权限。
- 准确上报语义索引任务的排队、运行、部分失败、取消与失败状态，取消后立即停止索引。
- 笔记索引异常向上透传给调用方而不再静默吞掉。
- 支持从 Downloads 文档提供器选择笔记库文件夹。
- 切换至不兼容的模型、协议、思考设置或笔记库时自动轮换新会话。
- 替换笔记草稿缓冲区时正确解绑旧编辑器监听。

## [0.4.0] - 2026-12-09

### 变更

- 将 Android 工程重组为按功能分层的架构（`core/*` 与 `feature/*`），加入自动化模块边界校验门禁。
- 引入 Baseline Profiles 与启动配置文件，优化 Compose 重组、动效与长列表性能。
- 最低系统要求提升至 Android 9.0（API 28）。
- 端侧语义检索统一为纯 CPU LiteRT-LM 推理，移除 Firebase 依赖。
- Release 构建启用全新正式签名密钥，从旧签名包升级需卸载重装。

### 移除

- 本精简重构版本移除了旧版 Ask 问答与旧数据层 R2/S3 双向同步（已在 0.5.0 于新架构下完整重建）。

### 修复

- 打开双链或 Weave 目标笔记前等待标题提交与草稿保存落盘，避免读取旧内容与误生冲突副本。
- 移除导航组合期间的 `StateFlow.value` 读取，并在 R8 规则中保留 LiteRT-LM JNI 类。

## [0.3.0] - 2026-11-30

### 变更

- Ask 助手在所有思考档位下最多可执行 32 步工具调用，触达上限时基于已有信息总结输出。
- 工具输出改按 token 预算截断，云端模型可读取约 4 倍长度文本。
- `read_note` 默认读取整篇笔记并支持 `offset` 分段，`.md` 后缀可选。
- Release APK 仅保留 `arm64-v8a` 原生库，体积从 72 MB 降至 30 MB。

### 修复

- 未知工具名或无效参数返回可读提示帮助模型自我纠正。

## [0.2.0] - 2026-11-30

### 新增

- 初代 **Ask this vault** 笔记库问答、端侧 Gemma 4、Firebase AI Logic 混合路由、技能与对话历史。
- 端侧 EmbeddingGemma 语义搜索与 **Weave connections** 相关笔记推荐。
- R2/S3 双向同步与 S3 图床。
- `sora-editor` 编辑器、预测性返回、共享元素过渡与关于页面。

## [0.1.0] - 2026-11-14

### 新增

- 本地优先 Markdown 笔记库、双链与反向链接、重命名自动改写引用、标签与关键词搜索、LaTeX 与 GFM 阅读渲染、回收站、冲突副本、Material 3 Expressive 主题与中英双语切换。

[0.5.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/tag/v0.1.0
