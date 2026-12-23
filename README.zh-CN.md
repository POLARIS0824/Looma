<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma 图标">

# Looma

**本地优先的 Android Markdown 笔记，内置端侧语义搜索。**

笔记就是你选定文件夹里的 `.md` 文件。用 Obsidian 打开同一个文件夹，内容完全一致。

[![Android CI](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/HUST-Software-Engineering-Project?label=release)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 9.0+](https://img.shields.io/badge/Android-9.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)

[English](README.md) · 简体中文

<img src="docs/assets/demo.gif" width="300" alt="Looma 演示，展示浏览笔记库、阅读模式和语义搜索">

[观看完整演示视频（4 分半）](docs/assets/demo.mp4)

</div>

名字来自 loom（织布机），意思是把零散的想法织成一张网。

## 截图

| 首页 | 阅读模式 | 语义搜索 | Weave 关联 |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="首页"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="公式、代码块与反向链接"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="语义搜索结果"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave 推荐相关笔记"> |
| **任务与表格** | **源码编辑** | **深色主题** | **深色阅读模式** |
| <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="任务列表与表格"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="编辑模式与格式工具栏"> | <img src="docs/assets/screenshots/dark-home.png" width="200" alt="深色首页"> | <img src="docs/assets/screenshots/dark-read.png" width="200" alt="深色阅读模式"> |

## 功能

**笔记始终属于你**

- 每篇笔记都是 UTF-8 编码的 `.md` 文件。Room 只存索引，索引随时可以从文件重建。
- 兼容 Obsidian 语法，支持 `[[双链]]`、`[[笔记|别名]]`、`![[图片.png|300]]`、`#标签`、YAML frontmatter，以及 `$` 和 `$$` LaTeX 公式。
- 重命名笔记时，所有指向它的链接一起更新。**Backlinks** 面板列出所有链入的笔记。
- 原子写入。其他应用同时改了同一个文件时，Looma 另存一份冲突副本，两边内容都保留。
- 删除的笔记移入笔记库内的 `.looma/trash/`，可以还原。

**按关键词或按意思搜索**

- 关键词搜索匹配标题、正文和标签，并高亮上下文。
- 语义搜索通过 LiteRT-LM 在手机 CPU 上运行 EmbeddingGemma 2 生成向量。搜 "drink to make at home" 能找到冷萃咖啡的配方。
- **Weave connections** 推荐相关笔记，预览后插入 `[[链接]]`。

**向笔记库提问**

- **助手**（Agent）基于 Google ADK，使用只读工具（`search_notes`、`read_note`、`semantic_search`）检索笔记库并流式输出回答，支持调节思考强度和将回答另存为笔记。
- 在 **设置** > **模型与服务商** 中，可下载 **Gemma 4 E2B** / **Gemma 4 E4B** 或导入本地 `.litertlm` 文件通过 LiteRT-LM 离线运行，也可连接 OpenAI Chat Completions、Anthropic Messages 和 Gemini generateContent 云端 API。
- 内置按笔记库隔离的 Room 对话历史、滑动窗口上下文压缩、端侧 AppSearch 跨会话记忆，以及支持内置与 `.looma/skills/` 自定义技能的 `SkillToolset`。
- Looma 使用 Android Keystore 加密保存 API key，密钥不离开本机。使用端侧模型时数据完全不出设备；仅在调用云端模型时才发送相关笔记片段。

**无需账号的同步**

- 支持与 Cloudflare R2 或任意 S3 兼容存储双向同步，文件布局兼容 Obsidian Remotely Save（未加密模式）。
- 首次同步先预览上传、下载和冲突，不删除任何文件。远端删除笔记时，未修改的本地 `.md` 文件会移入 `.looma/trash/` 以便还原。
- 同步由 WorkManager 配合前台通知在后台持续运行。

**编辑与图片**

- 源码编辑基于 `sora-editor`，配备可自定义顺序的格式工具栏和自动防抖保存。
- 插入的图片默认保存在笔记库本地。也可以配置 S3 图床，把插入的图片上传到 S3 兼容存储桶并以 URL 链接。
- 笔记库同步密钥与 S3 图床密钥分别由 Android Keystore 以 AES-256-GCM 加密。

**Material 3 Expressive 界面**

- 动态取色、预设配色、形状变形、预测性返回和共享元素过渡。
- 支持英文和简体中文，可在应用内切换。

## 历史功能说明

早期的 **Ask** 笔记库问答 Agent（自研循环与 Firebase AI Logic）发布于 v0.2.0 至 v0.3.0，已在 0.4.0 中移除。当前版本的 **助手** 基于 Google ADK 重建，已支持端侧 LiteRT-LM 模型、云端 API、技能、对话历史与端侧记忆。早期 Ask 说明保留在 [Set up Ask（历史文档）](docs/guides/ask.md)。

## 开始使用

1. 从 [Releases](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases) 下载 APK，或[从源码构建](#从源码构建)。
2. 打开 Looma，点 **Choose folder**。
3. 授予所有文件访问权限，然后在 `Documents` 中选一个文件夹。现有的 Obsidian 笔记库也可以。
4. 点 **Connect**。

想先用示例笔记试试，把 [`docs/sample-vault/`](docs/sample-vault) 复制到手机上再选它。[入门教程](docs/getting-started.md)带你走完前十分钟。

## 从源码构建

需要 JDK 25 和 Android SDK Platform 37。

```bash
git clone https://github.com/POLARIS0824/HUST-Software-Engineering-Project.git looma
cd looma/android
./gradlew assembleDebug
```

APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`。Windows 上用 `.\gradlew.bat`。测试和 lint 见 [Android README](android/README.md)。

## 文档

文档目前只有英文版。

| 文档 | 用途 |
|---|---|
| [Getting started](docs/getting-started.md) | 连接笔记库、写第一篇笔记、第一次搜索 |
| [Use Looma with Obsidian](docs/guides/obsidian.md) | 电脑和手机共用一个笔记库 |
| [Architecture](docs/architecture.md) | 了解包结构和数据流 |
| [Ask your notes with Agent](docs/guides/agent.md) | 配置模型服务商并向笔记库提问 |
| [Sync with R2 or S3](docs/guides/sync.md) | 配置 R2 或 S3 双向同步、Obsidian Remotely Save 与 S3 图床 |
| [FAQ](docs/faq.md) | 权限、隐私和限制 |
| [Set up Ask（历史文档）](docs/guides/ask.md) | v0.2.0 至 v0.3.0 笔记库问答 Agent 说明 |

## 参与贡献

欢迎提交 issue、想法和 pull request。提交 PR 前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

## 许可证

Looma 是基于 [GNU General Public License v3.0](LICENSE) 发布的自由软件。
