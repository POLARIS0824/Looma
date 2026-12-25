[English](obsidian.md) · 简体中文

# 与 Obsidian 配合使用

Looma 和 Obsidian 读写同一个 Markdown 文件夹。本指南说明如何在电脑端 Obsidian 和 Android 端 Looma 之间共用同一个笔记库。

## 选择文件同步方式

Looma 直接编辑手机本地文件。任选一种方式与电脑保持同步：

- **内置 R2 或 S3 同步。** 在 Looma 的**设置** > **笔记库同步**配置存储桶，并在电脑端 Obsidian 搭配 **Remotely Save** 插件。详见[通过 R2 或 S3 同步](sync.zh-CN.md)。
- **文件同步工具。** 使用 Syncthing 等工具同步手机和电脑目录。
- **Git。** 通过 Termux 或移动端 Git 客户端拉取和推送目录。

## 在手机上连接笔记库

1. 将笔记库放在手机内部存储的 `Documents` 下。Looma 不支持直接挂载存储根目录、外置 SD 卡或云盘文档提供器目录。
2. 在 Looma 中打开**设置** > **更换笔记库**，点**更改**并选中该文件夹。
3. 点**连接**。

Looma 只建立索引，不会改写原有笔记文件。

## 兼容语法对照

| 功能 | 语法 | 在 Looma 中的表现 |
|---|---|---|
| 双链 | `[[Note]]`、`[[Note\|别名]]`、`[[Note#标题]]` | 点击直接跳转；重命名笔记时自动更新引用。 |
| 图片嵌入 | `![[photo.png]]`、`![[photo.png\|300]]` | 按指定宽度渲染图片。 |
| Markdown 链接 | `[文本](Folder/Note.md)` | 点击打开对应笔记。 |
| 标签 | `#project`、`#project/android` | 显示在卡片上并支持搜索。 |
| Frontmatter | 文件顶部 `---` YAML 区块 | 阅读模式自动隐藏。 |
| 数学公式 | `$x^2$`、`$$...$$` | 以 LaTeX 渲染；`$5` 等货币文本保持原文。 |
| 任务清单 | `- [ ]`、`- [x]` | 点击复选框直接切换状态。 |
| 表格、代码块、引用 | GitHub Flavored Markdown | 正常渲染。 |

## Looma 会忽略的内容

- 以 `.` 开头的隐藏目录（如 `.obsidian/`、`.trash/`），不作为笔记读取或索引。
- Obsidian 社区插件、Canvas 画布与 Dataview 查询。Dataview 代码块按普通代码块显示。

## Looma 在笔记库内写入的内部数据

Looma 将运行期内部状态统一保存在笔记库的 `.looma/` 目录中：

| 路径 | 内容 |
|---|---|
| `.looma/trash/` | 已删除的笔记，可在**回收站**还原。 |
| `.looma/skills/` | 可选的自定义助手技能（`<skill-name>/SKILL.md`）。 |
| `.looma/conflicts/` | 覆盖外部变更文件前的自动备份。 |
| `.looma/operations/` | 用于在崩溃后续跑未完成重命名或移动的操作日志。 |
| `.looma/abandoned-operations/` | 用户手动放弃的未完成移动日志归档。 |
| `.looma/sync-tmp/` | R2 或 S3 双向同步期间使用的临时暂存目录。 |

如果不希望在电脑端 Obsidian 侧边栏看到该目录，把 `.looma/` 加入 Obsidian 的排除文件列表即可。

## 避免编辑冲突

如果某篇笔记在 Looma 编辑期间被其他应用修改，Looma 不会覆盖外部内容，而是把你的编辑另存为 `<文件名> (conflicted copy yyyy-MM-dd HHmmss).md` 放在同目录。合并后删除冲突副本即可。
