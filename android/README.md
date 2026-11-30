# Looma Android

本目录是 Looma 的 Android 工程。产品介绍和截图见[仓库首页](../README.md)，模块和数据流见[架构说明](../docs/architecture.md)。

## 环境要求

- JDK 25。版本由 `gradle/gradle-daemon-jvm.properties` 的 `toolchainVersion` 指定，CI 也用 25。
- Android SDK Platform 37。
- 可选：`app/google-services.json`。没有这个文件也能构建，只是 **Ask** 里的 Firebase 模型不可用。

所有命令都在 `android/` 下运行。Windows 用 `.\gradlew.bat` 代替 `./gradlew`。

## 构建与安装

构建 debug APK：

```bash
./gradlew assembleDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

安装到已连接的设备或模拟器：

```bash
./gradlew installDebug
```

## 签名与发布

`release` 用 `LOOMA_STORE_FILE`、`LOOMA_STORE_PASSWORD`、`LOOMA_KEY_ALIAS` 和 `LOOMA_KEY_PASSWORD` 指定的正式密钥签名（v2 + v3）。这四项从 `local.properties` 或环境变量读取。没有配置时，`release` 退回 debug 密钥。设置 `LOOMA_REQUIRE_SIGNING=true` 后，缺少正式密钥会直接构建失败。`devRelease` 始终用 debug 密钥。

构建 release APK：

```bash
./gradlew :app:assembleRelease
```

APK 位于 `app/build/outputs/apk/release/app-release.apk`，开启 R8 和资源压缩，只包含 `arm64-v8a` 原生库，不嵌入依赖信息块。`devRelease` 不开启 R8，包含全部 ABI，可以装在 x86 模拟器上。

发布新版本：

1. 修改 `app/build.gradle.kts` 的 `versionName`，并把 `versionCode` 加 1。
2. 在仓库根目录的 `CHANGELOG.md` 添加该版本的条目，并在 `fastlane/metadata/android/<语言>/changelogs/<versionCode>.txt` 写简短更新说明。
3. 提交后打 tag `v<versionName>` 并推送。`.github/workflows/android-release.yml` 会检查 tag 与 `versionName` 一致，运行单测，构建签名 APK，然后创建 GitHub Release，附带 APK、`SHA256SUMS.txt`、R8 mapping 和 CHANGELOG 中该版本的内容。

发布 workflow 需要以下仓库 secret：

| Secret | 内容 |
|---|---|
| `LOOMA_KEYSTORE_BASE64` | keystore 文件的 base64 |
| `LOOMA_STORE_PASSWORD` | keystore 密码 |
| `LOOMA_KEY_ALIAS` | 密钥别名 |
| `LOOMA_KEY_PASSWORD` | 密钥密码 |
| `GOOGLE_SERVICES_JSON_BASE64` | 可选。`google-services.json` 的 base64。缺少时 Firebase 模型不可用 |

正式密钥丢失后，已安装的用户无法再升级。keystore 和密码要离线备份。

## 测试与检查

| 命令 | 作用 |
|---|---|
| `./gradlew :markdown-core:test :app:testDebugUnitTest` | 运行全部 JVM 单测 |
| `./gradlew :app:testDebugUnitTest --tests "<全限定类名>"` | 只运行一个测试类 |
| `./gradlew connectedDebugAndroidTest` | 运行仪器测试，需要已连接的设备 |
| `./gradlew :app:lintDebug` | 运行 lint |
| `./gradlew check` | 运行 lint 和 `verifyTypography` |

CI（`.github/workflows/android-ci.yml`）依次运行构建、JVM 单测和 lint，不运行仪器测试。

`S3SignerIntegrationTest.signedPutIsAccepted` 只在设置了环境变量 `S3_TEST_ENDPOINT` 时运行。

## 模块

| 模块 | 内容 |
|---|---|
| `:app` | 界面、数据层、问答 agent 和同步 |
| `:markdown-core` | 纯 Kotlin 的 Markdown 解析，无 Android 依赖 |
| `:embedding` | EmbeddingGemma 加载与推理 |
| `:markdown-benchmark` | 解析器性能基准 |
| `:embedding-benchmark` | 向量模型性能基准与检索评测 |

## 目录结构

```text
app/src/main/java/com/example/looma/
├── data/        # vault、笔记读写、Room 索引、语义检索、问答、S3 与同步
├── domain/      # 纯 Kotlin 模型、Markdown 编辑、双链图、同步规划
├── feature/     # 各页面的 Compose UI 与 ViewModel
├── navigation/  # Navigation 3 路由与导航栏
└── ui/          # 主题、Markdown 渲染、通用组件
```

## 常见任务

- **新增图标。** 在 `tools/fetch_material_symbols.py` 的 `ICONS` 中加一行，再运行 `python tools/fetch_material_symbols.py <名字>`。
- **新增本地生成模型。** 在 `app/src/main/assets/models/generation.json` 中加一项，字段包括 `id`、`name`、`url`、`sha256`、`bytes`、`minRamBytes`、`recommended` 和双语 `description`。
- **修改 Room 实体。** 构建会重写 `app/schemas/` 下的 schema。数据库版本保持 1，不写迁移。装过旧版本的设备需要先卸载。
- **修改界面。** 先读 [`DESIGN.md`](DESIGN.md)。

## 在模拟器上验证

`.agents/skills/verify/` 是一套在一次性 headless 模拟器上驱动真实 UI 的脚本。用法见 [`SKILL.md`](.agents/skills/verify/SKILL.md)。
