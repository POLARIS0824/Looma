---
tags:
  - 入门
  - looma
---
![[weave-cover.png|600]]

# 欢迎使用 Looma

Looma 将每篇笔记保存为普通 UTF-8 `.md` 文件，直接存放在你选定的文件夹中。用 Obsidian 打开同一个目录，内容完全一致。

这个中文演示笔记库围绕“本地优先 AI 笔记系统”主题组织，重点演示 **Weave 语义关联**、**Google ADK 助手（云端与端侧 Gemma 4）**、**LaTeX 数学公式**与 **R2 / S3 双向同步**。

## 快速演示路线

- [x] 连接演示笔记库文件夹
- [x] 在阅读模式查看图片嵌入、任务清单与 LaTeX 公式
- [ ] 打开 **Settings** > **Semantic search** 建立向量索引，用语义搜索查找 `夏天在家自制冰饮`
- [ ] 打开 `研究/端侧语义检索架构.md`，点右上角 **Weave connections** 发现未显式链接的相关笔记，一键插入双链
- [ ] 在 **Agent** 中提问跨笔记问题，或打开 **Skills** 体验 `.looma/skills/` 中的自定义技能

## 核心笔记入口

- [[Looma 架构设计总览]]：Android 分层架构与 Gradle 边界校验。
- [[端侧语义检索架构]]：EmbeddingGemma 2 端侧检索原理与余弦相似度公式。
- [[Google ADK 助手运行时设计]]：Google ADK 2.2.0 与端侧 LiteRT-LM 统一架构。
- [[0.5.0 发版与答辩清单]]：当前版本发布与答辩演示待办。
- [[冷萃咖啡]]：用于快速验证概念语义检索的生活笔记。
