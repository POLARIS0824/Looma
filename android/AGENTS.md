# Looma Android 开发说明

## 开发约定

- 阶段定位：Android 主体功能接近完工，当前以稳定性修复、安全加固、兼容性与发版验收为主。
- 最小改动：不顺手重构无关代码，不弱化既有对外契约，不为方便测试随意将生产类改为 `open` 或添加测试后门。
- 所有代码均不写注释。除非明确说明或改动了对外行为/配置，否则不要新建或大改文档；改动文档时保持中英文（`*.md` / `*.zh-CN.md`）同步。
- 数据库与迁移：
  - 以当前 `schemas/*/<version>.json` 为历史基线，严禁直接修改已发布版本的 schema JSON。
  - `looma_index.db` 在 PR #38 中的 `1.json` 索引变更已定为保持现状（已有旧包设备卸载重装一次）。
  - 从现在起，修改 `looma_index.db`、`looma_search.db` 或 `looma_sync.db` 的实体或索引时，必须升 `version`、编写 `Migration` 并提交新 schema JSON，不得使用 destructive migration 丢失数据（升级 ADK 时也需关注 `RoomSessionService` 的会话库兼容）。
- 并发与安全：禁止吞 `CancellationException`；禁止在主线程或锁内执行磁盘、SQLite 或跨进程 IPC；多表一致性读取须在事务内完成；笔记路径、回收站、技能目录与 Markdown 外链须逐段校验 symlink 与协议边界。
- 测试约定：Bug 修复、安全修复、数据库迁移与并发竞态须补针对性回归测试；不新增无关大体积测试、凑数断言或不公平 benchmark。依赖 symlink 等平台敏感 API 的单测需兼容 Windows 环境（不支持时跳过）。
- 编写或修改 UI 前，先阅读 [`DESIGN.md`](DESIGN.md) 并按其中的规范实现。
- 每次使用完 AVD 后关闭模拟器进程，并确认 `adb devices` 中没有残留的 `emulator-*`。

## 技术选型

- **平台。** Android Native，Kotlin 2.4.21，AGP 9.5.0，Java 11 目标字节码，minSdk 28，targetSdk 37，compileSdk 37（minorApiLevel 1）。
- **包名与命名空间。** `applicationId` 为 `io.github.polaris0824.looma`，`namespace` 为 `com.example.looma`。
- **界面。** Jetpack Compose + Material 3 Expressive（`material3` 1.5.0），支持 Dynamic Color，设计规范见 `DESIGN.md`。
- **编辑器。** 笔记正文编辑使用 `sora-editor`（`io.github.rosemoe:editor`）；阅读模式使用 `multiplatform-markdown-renderer-m3` 与 `ratex` 渲染 Markdown 与 LaTeX 公式。
- **架构与状态管理。** `core/*` 与 `feature/*` 分层，由 Gradle 任务 `verifyFeatureBoundaries` 强制校验依赖边界。页面采用 MVVM、ViewModel 与 `StateFlow` 单向数据流。
- **依赖注入。** 在 `LoomaApp` 中通过 `by lazy` 手动装配，不引入 DI 框架。
- **文件存储与访问。** Local-first，Markdown 文件是唯一内容数据源。通过 `MANAGE_EXTERNAL_STORAGE` 权限与 `java.io.File` 直接读写本地笔记库。
- **配置与密钥。** Preferences DataStore 保存笔记库路径、应用设置、同步配置（`vault_sync`）与模型服务配置（`looma_agent`）。S3 图床密钥、同步密钥与模型服务 API key 均由 `core/security/CredentialCipher.kt` 通过 Android Keystore AES-256-GCM 加密后存储。
- **导航。** Navigation 3（`navigation3-runtime`、`navigation3-ui`）与 `androidx.navigationevent`。
- **数据库。** Room `2.8.4` 维护三个数据库：`looma_index.db`（`IndexDatabase`，3 张表：笔记、标签、链接）、`looma_search.db`（`SearchDatabase`，2 张表：搜索历史、Weave 反馈）和 `looma_sync.db`（`SyncDatabase`，2 张表：同步文件基线、同步运行状态），均不存笔记正文。`PassageVectorStore` 使用独立 SQLite 数据库保存语义检索分段向量。
- **端侧语义检索。** `litertlm-android` 在 CPU（`Backend.CPU()`）上运行 `embeddinggemma-2-text-270m.litertlm`（768 维，约 165 MB，SHA-256 校验）。`LocalModelSession` 管理模型生命周期并在低内存或后台时释放。不包含 Firebase、MediaPipe 或 ONNX Runtime。
- **后台任务与网络。** WorkManager 调度模型下载、语义索引更新和笔记库双向同步（`dataSync` 前台服务）。Ktor（`ktor-client-okhttp`）配合 AWS SigV4 签名实现 S3 图床上传与 R2、S3 双向同步。
- **笔记库问答 Agent。** `feature/agent/` 基于 Google ADK 2.2.0（`google-adk-kotlin-core`、`integrations-openai`）运行只读笔记工具（`search_notes`、`read_note`、`semantic_search`），并通过自实现的 ADK `Model` 统一适配端侧 LiteRT-LM（Gemma 4 E2B/E4B 与 SAF 导入 `.litertlm`，支持 `channels["thought"]` 思考通道、GPU 优先与 CPU 回退、`LocalModelSession.leaseGeneration` 低内存互斥）以及 OpenAI Chat Completions、Anthropic Messages、Gemini generateContent 云端协议。同时接入 ADK 原生 `EventsCompactionConfig` 滑动窗口上下文压缩、`SkillToolset`（`assets/skills/` + `.looma/skills/`）、`RoomSessionService` 按笔记库隔离的会话持久化与 `AppSearchMemoryService` + `LoadMemoryTool` 端侧跨会话记忆。回答可由用户另存为笔记。

## 项目结构

Android 工程包含两个 Gradle 模块，定义在 `settings.gradle.kts` 中。

- `:app`：应用主模块，包含所有业务代码、Markdown 解析与 UI。
- `:baselineprofile`：基线配置文件生成模块，产物提交至 `app/src/release/generated/baselineProfiles/`。

`app/src/main/java/com/example/looma/` 目录布局如下。

- **入口文件。** `LoomaApp.kt`（手动 DI 容器与 Coil `SingletonImageLoader.Factory`）、`MainActivity.kt`（`AppCompatActivity`，支持应用内切换语言）、`LaunchGate.kt`。
- **`navigation/`。**
  - `LoomaRoute.kt`：定义 `@Serializable` `NavKey`，包括 `VaultSetup`、`Home`、`Agent`、`ModelProviders`、`ModelProviderEdit`、`Trash`、`Settings`、`About`、`ImageBedSettings`、`SyncSettings`、`SemanticSearchSettings` 和 `Note`。
  - `LoomaNavGraph.kt`：管理返回栈与 ViewModel 生命周期，在笔记库不可用时重置回 `VaultSetup`。
  - `LoomaNavigationRail.kt`：提供 `Notes`、`Agent`、`Trash`、`Settings` 四个主导航入口，紧凑屏使用 `ModalWideNavigationRail`，宽屏使用 `WideNavigationRail`。
- **`core/`。** 共享基础设施，禁止依赖 `feature/*`（由 `verifyFeatureBoundaries` 检查）。
  - `core/model/`：`Vault`、`NoteId`、`NotePath`、`FolderPath`、`NoteRevision`、`PassageAnchor`、`ImageSource` 与 `model/wiki/`（`WikiGraph`、`LocalNoteLink`）。禁止依赖 `core/index/`。
  - `core/markdown/`：纯 Kotlin Markdown 解析（`Frontmatter`、`LoomaMarkdownFlavour`、`MarkdownIndex`、`MarkdownMath`、`MarkdownOutline`、`MarkdownTextScan`、`WikiLinks`）。禁止导入 `android.*` 与 `androidx.*`。
  - `core/vault/`：`VaultRepository`、`VaultStatus`、`VaultStorageAccess`、`VaultWriteCoordinator`（按笔记库路径加 `Mutex`，在 `NonCancellable` 中执行写入）。
  - `core/note/`：`NoteStore`（笔记、文件夹与回收站的唯一写入入口）、`NoteFileStore`（乐观并发与冲突副本）、`NoteFiles`、`VaultPathRules`（路径校验、72 字符文件名上限、`.looma/trash/`）、`VaultRelocation`（重命名与移动日志及崩溃恢复）、`VaultAttachments`。禁止依赖 `core/index/`。
  - `core/index/`：`NoteIndex`、`IndexStore`、`VaultScanner`、`WikiSnapshot` 与 `db/`（`IndexDatabase`、`IndexDao`、`IndexEntities`）。
  - `core/localmodel/`：`EmbeddingGemma`（CPU 推理）、`LocalModelSession`、`ModelDownloadWork`、`ModelFileDownloader`。
  - `core/s3/`：`S3Client`、`S3EndpointConfig`、`S3RequestSigner`（AWS SigV4）、`S3XmlParser`。
  - `core/http/`：`LoomaHttpClient`。
  - `core/security/`：`CredentialCipher`（Android Keystore AES-256-GCM）。
  - `core/ui/`：`theme/`（`LoomaTheme`、`LoomaTokens`、`Palettes`、`PresetSchemes`、`Type`）、`markdown/`（`MarkdownBody`、`MarkdownPreview`、`MarkdownMath`、`MarkdownImage`、`SafeExternalUriHandler`、`StreamingMarkdown`）、`notecard/`、`components/`、`s3/`、`image/`、`format/`。
- **`feature/`。** 功能模块之间只能引用对方的 `api/` 包（由 `verifyFeatureBoundaries` 检查）。
  - `feature/home/`：首页笔记列表、文件夹浏览、多选移动与删除，以及 `trash/` 回收站页面。
  - `feature/note/`：笔记阅读与编辑模式、`sora-editor` 封装、格式工具栏与排序设置、反向链接、大纲导航，`api/NoteWeaveHost.kt` 供 Weave 接入。
  - `feature/search/`：关键词检索（`KeywordSearcher`、`KeywordFtsStore`）、`SearchDatabase`（`looma_search.db`）、语义检索（`EmbeddingModelCatalog`、`PassageVectorStore`、`SemanticSearchRepository`、`SemanticSearchWorkers`）、首页搜索浮层、语义检索设置页，以及 `weave/` 相关笔记推荐。
  - `feature/agent/`：笔记库问答 Agent，包括 `AdkAgentRuntime`、三个只读笔记工具（`search_notes`、`read_note`、`semantic_search`）、端侧 LiteRT-LM 推理与模型管理（`data/local/`）、`LoomaSkillSource`、`SessionEventMapper`、模型服务商连接与加密存储、三个云端协议适配器，以及统一模型管理页、历史会话与技能弹窗。
  - `feature/sync/`：R2 与 S3 兼容双向同步，包括纯函数 `SyncPlanner`、`SyncEngine`、`SyncLocalStore`、`SyncDatabase`（`looma_sync.db`）、`SyncPreferences`（`vault_sync`）、`SyncWorker` 及配置与首次同步预览界面。
  - `feature/imagebed/`：本地附件与 S3 图床上传实现、`api/ImageInserter.kt` 接口与设置页。
  - `feature/settings/`：外观、语言、笔记库切换与关于页面。
  - `feature/vault/`：首次连接笔记库的引导页与文件夹选择器。

其他重要目录说明如下。

- `app/src/main/res/`：`values/strings.xml`（英文）与 `values-zh/strings.xml`（中文）一一对应，`xml/locales_config.xml` 声明支持语言，`drawable/ic_*.xml` 由 `tools/fetch_material_symbols.py` 生成。
- `app/src/debug/`：Debug 网络安全配置，仅允许对 `10.0.2.2` 和 `localhost` 发起明文 HTTP 请求。
- `app/src/test/` 与 `app/src/androidTest/`：JVM 单元测试与仪器测试。`S3SignerIntegrationTest` 仅在设置环境变量 `S3_TEST_ENDPOINT` 时运行。
- `app/build.gradle.kts`：配置 `debug`、`release`（开启 R8，仅 `arm64-v8a`）与 `devRelease`（关闭 R8，使用 debug 签名，保留全部 ABI）三种构建类型，并注册 `verifyTypography` 与 `verifyFeatureBoundaries` 两个验证任务挂接到 `check`。

## 常用开发命令

所有命令在 `android/` 目录下执行。Windows 使用 `.\gradlew.bat`，macOS 和 Linux 使用 `./gradlew`。需要 JDK 25 与 Android SDK Platform 37。

- 构建 Debug APK：`./gradlew :app:assembleDebug`
- 安装到设备：`./gradlew :app:installDebug`
- 运行全部 JVM 单元测试：`./gradlew :app:testDebugUnitTest`（附加 `--tests "<全限定类名>"` 运行单个测试类）
- 运行 Lint：`./gradlew :app:lintDebug`
- 运行完整校验（含 `verifyTypography`、`verifyFeatureBoundaries` 与 Lint）：`./gradlew check`
- 运行仪器测试（需连接设备或模拟器，CI 不执行）：`./gradlew connectedDebugAndroidTest`
- 构建 Release APK（开启 R8，无正式签名时回退 debug 签名）：`./gradlew :app:assembleRelease`（涉及序列化、反射、Room、ADK、LiteRT-LM 或依赖升级时必跑）
- 新增 Material Symbols 图标：在 `tools/fetch_material_symbols.py` 的 `ICONS` 列表中加入图标名，再在 `android/` 下运行 `python tools/fetch_material_symbols.py <名字>`

CI（`.github/workflows/android-ci.yml`，Ubuntu + Temurin JDK 25）在 `android/**` 或该 workflow 变更时触发，依次执行 `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug`、`:app:verifyTypography`、`:app:verifyFeatureBoundaries` 与 `:app:assembleRelease`。

## 历史架构说明（Legacy）

早期版本（v0.2.0–v0.3.0）的五模块拆分、旧 `data/`/`domain/` 目录与旧 Ask 已移除；当前统一为上述 `:app`（`core/*` + `feature/*`）与 `:baselineprofile` 结构。
