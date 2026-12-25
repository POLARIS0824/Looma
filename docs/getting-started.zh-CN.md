[English](getting-started.md) · 简体中文

# Looma 入门教程

在本教程中，你会连接一个笔记库、写一篇带双链的笔记，并用语义搜索与 Weave 找到相关内容。全程约十分钟。你需要一部 Android 9.0 及以上手机和约 200 MB 可用空间。

## 安装 Looma

1. 从 [Releases](https://github.com/POLARIS0824/Looma/releases) 下载最新 APK，或[从源码构建](../README.zh-CN.md#从源码构建)。
2. 在手机上打开 APK 并允许安装。

打开 Looma 后会进入**选择 Looma 笔记库**页面。

<img src="assets/screenshots/vault-gate.png" width="240" alt="选择笔记库引导页">

## 连接笔记库

笔记库就是一个存放 Markdown 文件的文件夹。你可以选空文件夹、现有的 Obsidian 笔记库，或者本仓库中的[示例笔记库](sample-vault)。

1. 点**选择文件夹**。
2. 在系统权限页面打开**允许管理所有文件**，然后返回。
3. 打开 `Documents`，选中目标文件夹，点**使用此文件夹**，再点**允许**。
4. 确认卡片显示**待连接**（提示**等待确认**），然后点**连接**。

随后会进入首页并列出文件夹与笔记。Looma 原地读写文件，不会复制或导入你的笔记。

<img src="assets/screenshots/home.png" width="240" alt="首页显示对称文件夹和笔记卡片">

## 写一篇笔记

1. 点右下角 **+**，再点**新建笔记**。
2. 在标题栏输入 `Coffee ideas` 并回车。
3. 在正文输入以下内容：

	```markdown
	周末试试在家做一杯冰咖啡，配方见 [[冷萃咖啡]]。

	- [ ] 买粗磨咖啡豆
	#配方
	```

4. 点右上角眼睛图标切换到阅读模式。

`[[冷萃咖啡]]` 会变成可点击的双链，待办项会变成复选框。停止输入 2 秒后 Looma 会自动保存。你可以在笔记库目录里看到 `Coffee ideas.md`。

## 跳转双链并查看反向链接

1. 在阅读模式点击 **[[冷萃咖啡]]**。
2. 滚动到 **冷萃咖啡** 笔记底部。

**反向链接**面板会列出 `Coffee ideas`。以后重命名 `冷萃咖啡` 时，Looma 会自动改写 `Coffee ideas.md` 中的链接。

## 按关键词搜索

1. 返回首页并点击搜索栏。
2. 输入 `咖啡`。

所有包含 `咖啡` 的笔记都会出现，并高亮匹配上下文。

## 按意思搜索并体验 Weave

语义搜索可以按含义查找笔记，即使措辞不同或中英文跨语言也能召回。它使用运行在手机 CPU 上的 EmbeddingGemma 2 模型（约 165 MB）。

1. 打开**设置** > **语义搜索**。
2. 点**下载模型**，完成后点**建立索引**。
3. 等待状态卡片显示**索引已是最新**。

	<img src="assets/screenshots/semantic-setup.png" width="240" alt="语义搜索模型下载页">

4. 返回首页，搜索 `夏天在家自制冰饮`（或英文 `drink to make at home`），并打开**语义搜索**开关。

关键词搜索不会命中任何结果，语义搜索会把 **冷萃咖啡** 排在第一位。

| 关键词搜索 | 语义搜索 |
|:---:|:---:|
| <img src="assets/screenshots/keyword-search.png" width="240" alt="英文演示库搜索 drink to make at home 时关键词无结果"> | <img src="assets/screenshots/semantic-search.png" width="240" alt="英文演示库语义搜索将 Cold brew coffee 排在首位"> |

5. 打开示例笔记库中的 `研究/端侧语义检索架构.md`，点击顶栏的 **Weave 关联**图标。

Weave 会列出尚未显式链接的相关笔记及对应段落。点击任意卡片上的**插入链接**，即可把 `[[双链]]` 写入当前笔记。

<img src="assets/screenshots/weave.png" width="240" alt="Weave 关联面板推荐尚未链接的相关笔记">

## 下一步

- [使用助手向笔记库提问](guides/agent.zh-CN.md)：配置端侧 Gemma 4 或云端模型服务商。
- [通过 R2 或 S3 同步](guides/sync.zh-CN.md)：开启双向笔记库同步或 S3 图床。
- [与 Obsidian 配合使用](guides/obsidian.zh-CN.md)：跨设备共用笔记库。
- 阅读[常见问题](faq.zh-CN.md)了解权限、隐私与文件上限。
