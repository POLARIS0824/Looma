<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma 图标">

# Looma

### Weave your thoughts.

把零散的想法织成一张网——本地优先的 Android Markdown 笔记，内置端侧语义搜索与可离线运行的笔记库助手。

Looma 名字来自 loom（织布机），但每篇笔记依然是你选定文件夹里的 `.md` 文件。用 Obsidian 打开同一个文件夹，内容完全一致。

[![Android CI](https://github.com/POLARIS0824/Looma/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/Looma/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/Looma?label=release)](https://github.com/POLARIS0824/Looma/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 9.0+](https://img.shields.io/badge/Android-9.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)

[English](README.md) · 简体中文

<a href="docs/assets/demo.mp4">
  <img src="docs/assets/demo.gif" width="720" alt="Looma 60 秒宣传片预览，展示纯 Markdown 笔记库、LaTeX 排版、端侧语义搜索、Weave 关联、ADK 助手与 R2/S3 同步">
</a>

[观看完整宣传视频（60 秒，1080p，含配乐）](docs/assets/demo.mp4)

</div>

## 截图

| 首页 | 阅读模式 | 语义搜索 | Weave 关联 |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="首页对称文件夹与富媒体笔记卡片"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="阅读模式中的 LaTeX 公式、互动复选框、双链与反向链接"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="端侧语义搜索结果"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave 推荐相关笔记与命中段落"> |
| **ADK 助手** | **自定义技能** | **模型与服务商** | **首次同步预览** |
| <img src="docs/assets/screenshots/agent.png" width="200" alt="Google ADK 助手展开的工具调用与路径引用"> | <img src="docs/assets/screenshots/skills.png" width="200" alt="内置技能与笔记库自定义 SKILL.md 开关"> | <img src="docs/assets/screenshots/models.png" width="200" alt="端侧 Gemma 4 LiteRT-LM 模型与云端服务商配置入口"> | <img src="docs/assets/screenshots/sync-preview.png" width="200" alt="首次同步安全预览列表"> |
| **同步完成** | **源码编辑** | **深色主题** | **深色任务清单** |
| <img src="docs/assets/screenshots/sync.png" width="200" alt="同步 14 个文件且零冲突的就绪状态"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="编辑模式中的 Markdown 源码、双链、LaTeX 公式与格式工具栏"> | <img src="docs/assets/screenshots/dark-home.png" width="200" alt="深色首页"> | <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="深色主题下的互动任务清单"> |

## 功能

**你的笔记，你的文件**

- 每篇笔记都是 UTF-8 编码的 `.md` 文件。Room 只存索引，索引随时可以从文件重建。
- 兼容 Obsidian 语法，支持 `[[双链]]`、`[[笔记|别名]]`、`![[图片.png|300]]`、`#标签`、YAML frontmatter，以及 `$` 和 `$$` LaTeX 公式。
- 原子写入。其他应用同时改了同一个文件时，Looma 另存一份冲突副本，两边内容都保留。
- 删除的笔记移入笔记库内的 `.looma/trash/`，可以还原。

**Markdown，优雅渲染**

- 源码编辑基于 `sora-editor`，配备可自定义顺序的格式工具栏和自动防抖保存。
- 阅读模式渲染 Markdown、`$` 和 `$$` LaTeX 公式、互动任务清单与嵌入图片。
- 插入的图片默认保存在笔记库本地。也可以配置 S3 图床，把插入的图片上传到 S3 兼容存储桶并以 URL 链接。

**按意思搜索**

- 关键词搜索匹配标题、正文和标签，并高亮上下文。
- 语义搜索通过 LiteRT-LM 在手机 CPU 上运行 EmbeddingGemma 2 生成向量。搜 "drink to make at home" 能找到冷萃咖啡的配方。

**把想法织成网**

- **Weave connections** 跨语言推荐尚未链接的相关笔记，预览后再插入 `[[链接]]`。
- 重命名笔记时，所有指向它的链接一起更新。**Backlinks** 面板列出所有链入的笔记。

**向笔记库提问，离线也能用**

- 向笔记库提问，获取带路径引用的流式回答，支持调节思考强度和一键**保存为笔记**。底层**助手**（Agent）基于 Google ADK 2.2.0，使用只读工具（`search_notes`、`read_note`、`semantic_search`）检索笔记库。
- 在 **设置** > **模型与服务商** 中，可下载 **Gemma 4 E2B** 或 **Gemma 4 E4B**，或导入本地 `.litertlm` 文件通过 LiteRT-LM 离线运行；也可连接 OpenAI Chat Completions、Anthropic Messages 和 Gemini generateContent 云端 API。
- 内置按笔记库隔离的 Room 对话历史、滑动窗口上下文压缩、端侧 AppSearch 跨会话记忆，以及支持内置与 `.looma/skills/` 自定义技能的 `SkillToolset`。
- Looma 使用 Android Keystore 加密保存 API key，密钥不离开本机。使用端侧模型时数据完全不出设备；仅在调用云端模型时才发送相关笔记片段。

**无需账号的同步**

- 支持与 Cloudflare R2 或任意 S3 兼容存储双向同步，文件布局兼容 Obsidian Remotely Save（未加密模式）。
- 首次同步先预览上传、下载和冲突，不删除任何文件。远端删除笔记时，未修改的本地 `.md` 文件会移入 `.looma/trash/` 以便还原。
- 同步由 WorkManager 配合前台通知在后台持续运行。
- 笔记库同步密钥与 S3 图床密钥分别由 Android Keystore 以 AES-256-GCM 加密。

**Material 3 Expressive 界面**

- 动态取色、预设配色、深色模式、形状变形、预测性返回和共享元素过渡。
- 支持英文和简体中文，可在应用内切换。

## 开始使用

1. 从 [Releases](https://github.com/POLARIS0824/Looma/releases) 下载 APK，或[从源码构建](#从源码构建)。
2. 打开 Looma，点 **选择文件夹**（**Choose folder**）。
3. 授予所有文件访问权限，然后在 `Documents` 中选一个文件夹。现有的 Obsidian 笔记库也可以。
4. 点 **连接**（**Connect**）。

想先用示例笔记试试，把 [`docs/sample-vault/`](docs/sample-vault) 复制到手机上再选它。里面包含 14 篇中文演示笔记和 2 个自定义助手技能。[入门教程](docs/getting-started.zh-CN.md)带你走完前十分钟。

## 从源码构建

需要 JDK 25 和 Android SDK Platform 37。

```bash
git clone https://github.com/POLARIS0824/Looma.git looma
cd looma/android
./gradlew assembleDebug
```

APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`。Windows 上用 `.\gradlew.bat`。测试和 lint 见 [Android README](android/README.md)。

## 文档

所有用户指南与架构文档均提供中英双语版本，可从[文档目录](docs/README.zh-CN.md)开始阅读。

| 文档 | 用途 |
|---|---|
| [入门教程](docs/getting-started.zh-CN.md) | 连接笔记库、写第一篇笔记、体验语义搜索与 Weave |
| [使用助手向笔记库提问](docs/guides/agent.zh-CN.md) | 配置端侧 Gemma 4 或云端服务商、技能、历史会话与记忆 |
| [通过 R2 或 S3 同步](docs/guides/sync.zh-CN.md) | 配置 R2 或 S3 双向同步、Obsidian Remotely Save 与 S3 图床 |
| [与 Obsidian 配合使用](docs/guides/obsidian.zh-CN.md) | 在电脑和手机之间共用同一个笔记库 |
| [架构说明](docs/architecture.zh-CN.md) | 了解包结构、模块边界与数据流 |
| [常见问题](docs/faq.zh-CN.md) | 权限、隐私、文件限制与版本演进 |
| [更新日志](CHANGELOG.zh-CN.md) | 查看各版本变更与升级说明 |

## 技术栈

Kotlin 2.4、Jetpack Compose、Material 3 Expressive、Navigation 3、Room、DataStore、WorkManager、Ktor、Google ADK 2.2.0、[sora-editor](https://github.com/Rosemoe/sora-editor)、[multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer)、RaTeX、Coil 3 与 LiteRT-LM。

## 仓库目录

```text
android/    Android 应用、Gradle 模块与脚本
docs/       中英双语用户指南、架构说明、示例笔记库与配图
windows/    Windows 客户端（暂停开发）
```

## 参与贡献

欢迎提交 issue、想法和 pull request。提交 PR 前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

## 许可证

Looma 是基于 [GNU General Public License v3.0](LICENSE) 发布的自由软件。
