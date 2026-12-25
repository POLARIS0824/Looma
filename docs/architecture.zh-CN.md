[English](architecture.md) · 简体中文

# 架构说明

本文说明 Looma 的模块划分、数据流与关键工程决策，供贡献者与评审者在阅读源码前快速建立全局视图。构建与测试命令见 [Android README](../android/README.md)。

## 文件是唯一内容数据源

Looma 只将笔记正文保存在 Markdown 文件中。Room 数据库、向量存储与 DataStore 仅保存可随时从磁盘重建的派生索引与应用配置。

这种设计保证笔记库完全可迁移。你可以在 Obsidian 中编辑、通过 Syncthing 或 Git 同步，或者卸载重装应用，笔记正文不会丢失。相应的代价是存储层必须安全处理外部应用对同一文件的并发修改。

## Gradle 模块

Android 工程在 `android/settings.gradle.kts` 中定义两个 Gradle 模块：

| 模块 | 内容 |
|---|---|
| `:app` | 主应用代码，包含 UI、Markdown 解析器、存储层、语义检索、笔记库助手、双向同步与 S3 图床。 |
| `:baselineprofile` | Macrobenchmark 基线配置生成模块，将启动与渲染优化规则输出至 `app/src/release/generated/baselineProfiles/`。 |

## 包结构与依赖边界

`android/app/src/main/java/com/example/looma/` 下的代码按 `core/`、`feature/`、`navigation/` 三层组织。Gradle 任务 `verifyFeatureBoundaries` 在每次执行 `check` 时强制校验导入边界。

```mermaid
flowchart TD
	Nav["navigation/<br/>LoomaRoute, LoomaNavGraph, LoomaNavigationRail"] --> Feature["feature/*<br/>home, note, search, agent, sync, imagebed, settings, vault"]
	Feature --> Core["core/*<br/>note, index, vault, markdown, model, localmodel, http, s3, security, ui"]
	Feature --> Provider["模型服务商 API<br/>用户自行配置"]
	Core --> Files["笔记库目录<br/>*.md 文件与 .looma/"]
	Core --> IndexDb["Room: looma_index.db<br/>笔记、标签、链接"]
	Feature --> SearchDb["Room: looma_search.db<br/>搜索历史、Weave 反馈"]
	Feature --> SyncDb["Room: looma_sync.db<br/>同步基线与运行状态"]
	Feature --> AgentDb["ADK Room 与 AppSearch<br/>按笔记库隔离的会话与记忆"]
	Feature --> Vectors["SQLite: PassageVectorStore<br/>768 维段落向量"]
```

- **边界规则。** `core/*` 禁止导入 `feature/*`。功能模块之间只能引用对方的 `api/` 包（如 `feature/imagebed/api/ImageInserter.kt`、`feature/note/api/NoteWeaveHost.kt`、`feature/search/api/NoteSearch.kt`）。`core/markdown/` 禁止导入 `android.*` 与 `androidx.*`，确保解析器可在纯 JVM 单元测试中运行。`core/note/` 与 `core/model/` 禁止导入 `core/index/`。
- **界面状态管理。** `feature/` 中每个页面通过 ViewModel 暴露单一 `StateFlow`，事件向上传递，状态向下流动。
- **导航。** `LoomaRoute` 定义基于 Navigation 3 的 `@Serializable` 路由：`VaultSetup`、`Home`、`Agent`、`ModelProviders`、`ModelProviderEdit`、`Trash`、`Settings`、`About`、`ImageBedSettings`、`SyncSettings`、`SemanticSearchSettings`、`Note`。`LoomaNavigationRail` 提供四个顶层入口：**笔记**、**助手**、**回收站**、**设置**。
- **依赖注入。** `LoomaApp` 使用 `by lazy` 手动装配全部核心服务与功能模块，不引入代码生成框架，依赖图集中可读。

## 安全写入机制

三层机制共同保护笔记库免受并发损坏：

1. **按笔记库路径串行加锁。** `VaultWriteCoordinator` 为每个规范化笔记库路径分配独立 `Mutex`。写入在 `Dispatchers.IO + NonCancellable` 中执行，退出界面不会中断写入。
2. **乐观并发校验。** `NoteRevision` 记录读取笔记时文件字节的 SHA-256 哈希。保存前 `NoteFileStore` 校验磁盘文件是否仍然匹配该哈希；若外部应用已修改文件，则保存冲突副本，保留双方内容。
3. **重命名与移动日志。** 重命名或移动笔记需要批量改写反向链接。`VaultRelocation` 在执行前将完整计划写入 `.looma/operations/`；若中途崩溃，下次启动通过 `recoverPending()` 续跑。无法自动恢复时，首页允许用户重试或放弃，并将放弃的日志归档至 `.looma/abandoned-operations/`。

`core/note/` 中的 `NoteStore` 是笔记、文件夹与回收站的唯一写入入口。

## 索引与检索

`VaultScanner` 与 `NoteIndex` 以广度优先方式扫描笔记库，将文件体积与修改时间与 `looma_index.db`（`IndexDatabase`）对比，仅重新解析发生变更的文件。索引表记录标题、标签、链接与任务位置，首页与**反向链接**面板无需反复全量读盘。

`SearchDatabase`（`looma_search.db`）按笔记库保存搜索历史及 **Weave connections** 反馈（置顶与忽略记录）。

## 端侧语义检索

Looma 按标题切分笔记段落，通过 `litertlm-android` 在 CPU（`Backend.CPU()`）上运行 `EmbeddingGemma`（`embeddinggemma-2-text-270m.litertlm`，768 维）计算向量。模型从 Hugging Face 单次下载并经 SHA-256 校验。

向量保存在独立的 SQLite 数据库 `PassageVectorStore` 中，切换模型版本时可直接重建向量表而无需 Room 迁移。WorkManager 任务（`SemanticSearchWorkers`）在笔记变更后增量更新向量。`LocalModelSession` 统一管理引擎生命周期，在应用退至后台或收到 `LoomaApp.onTrimMemory` 信号时自动释放模型内存。

开启**语义搜索**后，首页按段落余弦相似度排序。**Weave connections** 融合关键词与向量信号，自动发现尚未链接的相关笔记，并在插入 `[[双链]]` 前展示段落预览。

## 笔记库助手

`feature/agent/` 包含**助手**对话页、历史会话弹窗、技能弹窗以及统一的模型与服务商管理页。`AdkAgentRuntime` 运行封装在 Google ADK 2.2.0 `App` 与 `InMemoryRunner` 内的 `LlmAgent`，挂载只读笔记工具（`search_notes`、`read_note`、`semantic_search`）、ADK 内置 `LoadMemoryTool` 以及 `SkillToolset`。助手不包含写入工具，仅在用户点击**保存为笔记**时通过 `NoteStore` 落盘。

- **端侧 LiteRT-LM 模型。** `GenerationModelCatalog` 读取 `assets/models/generation.json`（Gemma 4 E2B 与 E4B）。`LocalModelRepository` 与 `GenerationModelDownloadWorker` 复用 `core/localmodel/ModelFileDownloader` 实现断点续传与 SHA-256 校验，并支持 SAF 导入本地 `.litertlm`。`LocalModelEngineManager` 优先初始化 `Backend.GPU()`，失败时持久化回退至 `Backend.CPU()`，通过 `LocalModelSession.leaseGeneration` 与 `EmbeddingGemma` 协调低内存互斥，并复用增量 KV 对话上下文。`LiteRtLmAdkModel` 实现 ADK `Model` 接口，支持 Gemma 4 `channels["thought"]` 思考通道、`ThinkingConfig` 思考预算与受限工具解码。
- **云端模型服务商。** `AgentProviderStore` 将服务商连接、模型列表、禁用技能名与选中模型保存在 Preferences DataStore 文件 `looma_agent` 中，API key 由 `CredentialCipher` 加密。`AgentModelFactory` 通过 `ProviderHttp.kt` 中的 `NativeModelClient` 将云端请求路由至 `OpenAiChatModel`、`AnthropicMessagesModel` 或 `GeminiContentModel`。
- **会话、压缩、技能与记忆。** `RoomSessionService` 按笔记库隔离持久化对话记录（`userId = vaultId`）。云端运行最多 8 步、每 6 条事件触发滑动窗口压缩（重叠 2 条）；端侧运行最多 5 步、每 4 条事件触发压缩（重叠 1 条）。`EventsCompactionConfig` 通过 `SafeEventSummarizer` 容错，避免摘要失败中断对话。`LoomaSkillSource` 合并 ADK `AssetSkillSource`（`assets/skills/`）与 `NewFileSystemSource`（`.looma/skills/`）。`AppSearchMemoryService` 在端侧为已完成的对话建立跨会话记忆索引。

## 笔记库双向同步

`feature/sync/` 实现 Cloudflare R2 与 S3 兼容存储桶的双向同步。纯函数 `SyncPlanner` 对比本地文件、远端对象与 `SyncDatabase`（`looma_sync.db`）中的基线，生成上传、下载、删除与冲突处理计划。首次同步绝不删除任何文件，且必须在预览确认后执行。

`SyncEngine` 通过 `core/s3/S3Client` 执行同步计划，使用条件请求头（`If-None-Match: *`、`If-Match`）与 `x-amz-meta-mtime` 保持 Obsidian Remotely Save 兼容。`S3Client` 在 `HEAD` 与 `DELETE` 请求上发送 `Accept-Encoding: identity`，剥离 RFC 9110 弱 ETag 前缀（`W/"..."`），并在远端删除前拒绝空预期 ETag。所有本地写入经过 `VaultWriteCoordinator`，远端删除的未修改笔记通过 `NoteStore.trashIf()` 移入 `.looma/trash/`；同步完成后回调 `NoteStore.applyExternalChanges()` 自动刷新 `NoteIndex` 与 `SemanticSearchRepository`，无需跨 feature 导入。`SyncWorker` 以 WorkManager `dataSync` 前台服务执行后台同步。`SyncPreferences` 将配置保存在 `vault_sync` DataStore 中，密钥由 `CredentialCipher` 加密。

## 图片与 S3 图床

`feature/imagebed/` 中的 `DefaultImageInserter` 支持插入最大 12 MiB 的图片，按内容 SHA-256 的前 16 位十六进制字符命名，默认保存为笔记库本地附件。配置 **S3 图床**后，`S3ImageBedUploader` 压缩图片，使用 AWS SigV4（`core/s3/S3RequestSigner.kt`）经 Ktor 上传并插入指向公网 URL 的 Markdown 链接。`core/security/CredentialCipher` 通过 Android Keystore 以 AES-256-GCM 加密 S3 密钥。

## 设计系统与门禁

界面遵循 Material 3 Expressive，单屏聚焦单一主任务，规范与自定义 Token 见 [`android/DESIGN.md`](../android/DESIGN.md)。执行 `./gradlew check` 时会自动运行两项自定义门禁任务：

- `verifyTypography`：在 `core/ui/theme/` 与 `core/ui/markdown/` 之外硬编码字体样式时触发构建失败。
- `verifyFeatureBoundaries`：出现违反 `core/` 与 `feature/` 导入边界规则的代码时触发构建失败。

## 从 v0.3.0 到 v0.5.0 的架构演进

v0.2.0 至 v0.3.0 包含五个 Gradle 模块（`:app`、`:markdown-core`、`:embedding`、`:markdown-benchmark`、`:embedding-benchmark`），并内置基于自研循环与 Firebase AI Logic 的旧版 **Ask**。0.4.0 将工程精简重组为 `:app`（`core/*` 与 `feature/*`）与 `:baselineprofile`，并将端侧向量推理收敛为纯 CPU LiteRT-LM。0.5.0 在新架构边界之上完成了功能全面补齐与升级：基于 Google ADK 2.2.0 重建统一端云**助手**，并在 `feature/sync/` 重建 R2/S3 双向同步。
