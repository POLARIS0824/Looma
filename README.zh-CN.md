<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma 图标">

# Looma

**本地优先的 Android Markdown 笔记，自带能读懂你笔记库的端侧 AI。**

笔记就是你选定文件夹里的 `.md` 文件。用 Obsidian 打开同一个文件夹，内容完全一致。

[![Android CI](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/HUST-Software-Engineering-Project?label=release)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)

[English](README.md) · 简体中文

<img src="docs/assets/demo.gif" width="300" alt="Looma 演示：浏览笔记库、打开笔记、切换阅读模式、语义搜索">

[观看完整演示视频（4 分半）](docs/assets/demo.mp4)

</div>

名字来自 loom（织布机），意思是把零散的想法织成一张网。

## 截图

| 首页 | 阅读模式 | 语义搜索 | Weave 关联 |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="首页"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="公式、代码块与反向链接"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="语义搜索结果"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave 推荐相关笔记"> |
| **任务与表格** | **源码编辑** | **问笔记库** | **端侧模型** |
| <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="任务列表与表格"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="编辑模式与格式工具栏"> | <img src="docs/assets/screenshots/ask.png" width="200" alt="Ask 根据笔记回答问题"> | <img src="docs/assets/screenshots/local-models.png" width="200" alt="下载 Gemma 4 模型"> |
| **深色主题** | **深色阅读模式** | **Agent skill** | **模型设置** |
| <img src="docs/assets/screenshots/dark-home.png" width="200" alt="深色首页"> | <img src="docs/assets/screenshots/dark-read.png" width="200" alt="深色阅读模式"> | <img src="docs/assets/screenshots/skills.png" width="200" alt="三个内置 skill"> | <img src="docs/assets/screenshots/models.png" width="200" alt="默认模型设为 Gemma 4 E2B"> |

Ask 截图中的回答来自离线运行的 Gemma 4 E2B。它读取了 `Journal/Weekly review.md`，列出两项未完成任务。

## 功能

**笔记始终属于你**

- 每篇笔记都是 UTF-8 编码的 `.md` 文件。Room 只存索引，索引随时可以从文件重建。
- 兼容 Obsidian 语法：`[[双链]]`、`[[笔记|别名]]`、`![[图片.png|300]]`、`#标签`、frontmatter，以及 `$` 和 `$$` 公式。
- 重命名笔记时，所有指向它的链接一起更新。**Backlinks** 面板列出所有链入的笔记。
- 原子写入。其他应用同时改了同一个文件时，Looma 另存一份冲突副本，两边内容都保留。
- 删除的笔记移入笔记库内的 `.looma/trash/`，可以还原。

**按关键词或按意思搜索**

- 关键词搜索匹配标题、正文和标签，并高亮上下文。
- 语义搜索在手机上用 EmbeddingGemma 生成向量。搜 "drink to make at home" 能找到冷萃咖啡的配方。
- **Weave connections** 推荐相关笔记，预览后插入 `[[链接]]`。

**向笔记提问**

- Agent 用 `search_vault`、`read_note`、`create_note` 等 7 个工具查笔记库，回答时注明引用的笔记路径。
- 回答用的模型可以自己选。
  - Gemma 4 E2B 或 E4B，通过 LiteRT-LM 离线运行，优先 GPU，失败时回退 CPU。
  - Firebase AI Logic 的 Gemini，自动在 Gemini Nano 和云端之间路由。
  - 自带 API key，支持 OpenAI 兼容接口、Anthropic 和 Gemini。
- 在笔记库里放 `.looma/skills/<名字>/SKILL.md` 就能添加自定义 skill。

**无需账号的同步**

- 与 Cloudflare R2 或任意 S3 兼容存储双向同步，文件布局与 Obsidian Remotely Save 一致。
- 首次同步先预览，不删除任何文件。
- 可选 S3 图床，插入的图片自动上传并以 URL 链接。
- S3 密钥和 API key 由 Android Keystore 以 AES-256-GCM 加密。

**Material 3 Expressive 界面**

- 动态取色、预设配色、形状变形、预测性返回和共享元素过渡。
- 支持英文和简体中文，可在应用内切换。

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
| [Sync with R2 or S3](docs/guides/sync.md) | 配置双向同步和图床 |
| [Set up Ask](docs/guides/ask.md) | 选择模型、编写自定义 skill |
| [Architecture](docs/architecture.md) | 了解模块划分和数据流 |
| [FAQ](docs/faq.md) | 权限、隐私和限制 |

## 参与贡献

欢迎提交 issue、想法和 pull request。提交 PR 前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

## 许可证

Looma 是基于 [GNU General Public License v3.0](LICENSE) 发布的自由软件。
