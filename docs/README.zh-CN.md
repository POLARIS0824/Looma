[English](README.md) · 简体中文

# Looma 文档

先从入门教程开始，再按具体任务查阅对应指南。

## 教程

- [入门教程](getting-started.zh-CN.md)：带你连接笔记库、写下带双链的笔记，并体验端侧语义搜索与 Weave 关联。

## 指南

- [使用助手向笔记库提问](guides/agent.zh-CN.md)：配置端侧 Gemma 4 或云端模型服务商、管理技能并与笔记库对话。
- [通过 R2 或 S3 同步](guides/sync.zh-CN.md)：配置双向笔记库同步、兼容 Obsidian Remotely Save，以及开启 S3 图床。
- [与 Obsidian 配合使用](guides/obsidian.zh-CN.md)：在电脑和手机之间共用同一个 Markdown 笔记库。

## 原理与参考

- [架构说明](architecture.zh-CN.md)：说明包结构、模块边界、数据流与工程取舍。
- [常见问题](faq.zh-CN.md)：解答权限、隐私、文件上限与支持设备等问题。
- [更新日志](../CHANGELOG.zh-CN.md)：按版本记录功能变更与修复。

## 贡献者资料

- [贡献指南](../CONTRIBUTING.md)：如何反馈缺陷、运行检查与提交 PR（英文）。
- [Android 开发说明](../android/README.md)：列出构建、测试与 lint 命令。
- [设计规范](../android/DESIGN.md)：定义配色、字体、圆角与动效规则。

## 示例笔记库

[`sample-vault/`](sample-vault) 包含 14 篇中文演示笔记和 2 个自定义助手技能（`.looma/skills/`）。笔记覆盖双链、标签、任务清单、表格、LaTeX 公式、代码块与本地图片嵌入，并预留了未显式链接的相关笔记对，方便直接体验 **Weave connections** 与 **助手**。把该文件夹复制到手机的 `Documents/` 即可上手。
