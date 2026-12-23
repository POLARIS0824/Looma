# Looma Android

Looma 是本地优先的 Android Markdown 笔记应用。应用直接读写本地文件系统中的 `.md` 文件，与 Obsidian 笔记库格式兼容。

## 核心特性

- **本地存储优先。** 正文以 UTF-8 编码保存为 `.md` 文件，不存入数据库。
- **索引缓存。** Room（`looma_index.db`）仅缓存文件元数据、标签和双向链接关系。磁盘文件变更时，按文件大小和修改时间增量重建。
- **文件与目录管理。** 支持多级文件夹、路径导航、新建、重命名、移动和批量操作。
- **双向链接与反向引用。** 支持 `[[笔记名称]]`、`[[笔记名称|别名]]` 与 `![[图片.png|300]]` 语法。重命名笔记时自动更新引用链接。阅读视图底部提供反向链接面板。
- **关键词与端侧语义检索。** 关键词检索匹配标题、正文和标签，并高亮上下文。语义检索通过 LiteRT-LM 在手机 CPU 上运行 EmbeddingGemma 2，同时驱动 **Weave connections** 相关笔记推荐。
- **笔记库问答 Agent。** 基于 Google ADK（2.2.0），通过 `search_notes`、`read_note`、`semantic_search` 三个只读工具和 `load_memory` 回答关于当前笔记库的问题并流式输出。支持在统一模型页下载 Gemma 4 E2B / E4B 或导入 `.litertlm` 通过 LiteRT-LM 端侧离线运行（GPU 优先、CPU 回退、支持思考通道与预算调节），也支持连接 OpenAI Chat Completions、Anthropic Messages 与 Gemini generateContent 云端 API。集成 ADK 原生 Room 会话持久化、滑动窗口上下文压缩、AppSearch 端侧跨会话记忆与 `SkillToolset`（内置技能 + `.looma/skills/`）。API key 由 Android Keystore 以 AES-256-GCM 加密。
- **双模式编辑与公式渲染。** 源码编辑基于 `sora-editor`，配备可自定义格式工具栏与防抖自动保存。阅读模式使用 `multiplatform-markdown-renderer` 和 RaTeX 渲染 Markdown 与 LaTeX 公式。
- **R2 与 S3 双向同步。** 支持与 Cloudflare R2 或 S3 兼容存储双向同步，兼容 Obsidian Remotely Save 未加密布局，提供首次同步预览、冲突副本保留、远端删除进入 `.looma/trash/` 与 WorkManager 后台执行。
- **图片与 S3 图床。** 插入的图片默认保存为本地附件。也可以配置 S3 兼容图床，密钥由 Android Keystore 以 AES-256-GCM 加密。
- **回收站。** 删除的笔记移入笔记库内的 `.looma/trash/`，支持单篇还原、彻底删除和清空。
- **Material 3 Expressive 界面。** 支持动态取色、多套预设配色、预测性返回、共享元素过渡，以及应用内切换英文与简体中文。

## 技术栈

- **平台与语言。** Android Native，Kotlin 2.4，minSdk 28，targetSdk 37，compileSdk 37。
- **界面与导航。** Jetpack Compose，Material 3 Expressive，Navigation 3，`androidx.navigationevent`。
- **架构与注入。** MVVM 搭配单向数据流（ViewModel 与 StateFlow），在 `LoomaApp` 中手动依赖注入。
- **文件访问。** 使用 `MANAGE_EXTERNAL_STORAGE` 权限，通过 `java.io.File` 直接读写本地笔记库目录。
- **数据存储。** Preferences DataStore 保存笔记库配置、应用设置、同步配置（`vault_sync`）与模型服务配置（`looma_agent`），Room（`looma_index.db`、`looma_search.db` 与 `looma_sync.db`）保存索引、搜索历史、Weave 反馈和同步基线，独立 SQLite 存储语义检索分段向量。
- **端侧 AI 与网络。** `litertlm-android` 在 CPU 上运行 EmbeddingGemma 2，并以 GPU 优先、CPU 回退方式运行 Gemma 4 / `.litertlm` 生成模型（由 `LocalModelSession` 协调低内存互斥与后台释放）。WorkManager 调度模型下载、语义索引和笔记库双向同步。Ktor 配合 AWS SigV4 签名实现 S3 图床上传与 R2、S3 双向同步，也承载云端模型服务请求。Agent 运行时使用 Google ADK 2.2.0。

## 目录结构

```text
android/
├── app/src/main/
│   ├── java/com/example/looma/
│   │   ├── core/          # 共享层：model、markdown、note、index、vault、localmodel、s3、security、http、ui
│   │   ├── feature/       # 功能模块：home（含 trash）、note、search（含 weave）、agent、sync、imagebed、settings、vault
│   │   ├── navigation/    # Navigation 3 路由定义与导航栏
│   │   ├── LoomaApp.kt    # 手动依赖注入容器与 Coil ImageLoader 配置
│   │   └── MainActivity.kt
│   └── res/               # 矢量图标、中英文字符串与主题配置
├── baselineprofile/       # 启动与渲染基线配置文件模块
├── gradle/                # Gradle Wrapper、JDK 配置与依赖版本目录（libs.versions.toml）
└── tools/                 # 图标抓取与主题配色生成脚本
```

## 构建与运行

### 环境要求

- JDK 25（`gradle/gradle-daemon-jvm.properties` 中的 `toolchainVersion` 为 25，CI 同样使用 JDK 25）
- Android SDK Platform 37

### 常用命令

所有 Gradle 命令均在 `android/` 目录下执行。Windows PowerShell 中将 `./gradlew` 替换为 `.\gradlew.bat`。

构建 Debug APK，产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

```bash
./gradlew assembleDebug
```

安装到已连接的设备或模拟器。

```bash
./gradlew installDebug
```

运行全部 JVM 单元测试。

```bash
./gradlew :app:testDebugUnitTest
```

运行 Lint、字体令牌检查（`verifyTypography`）和模块边界检查（`verifyFeatureBoundaries`）。

```bash
./gradlew check
```

在已连接的设备或模拟器上运行仪器测试。

```bash
./gradlew connectedDebugAndroidTest
```
