[English](sync.md) · 简体中文

# 通过 R2 或 S3 同步

本指南说明如何使用 Cloudflare R2 或任意 S3 兼容存储桶配置双向**笔记库同步**、与电脑端 Obsidian Remotely Save 配合使用，以及配置 **S3 图床**。

## 准备条件

开始前请准备以下信息：

- Cloudflare R2、AWS S3、MinIO 或其他 S3 兼容服务上的存储桶。
- 具备该存储桶列举、读取、写入与删除权限的 Access key 与 Secret key。
- 不含存储桶名称的服务 Endpoint URL。Cloudflare R2 格式为 `https://<account-id>.r2.cloudflarestorage.com`。

## 配置笔记库双向同步

1. 打开**设置** > **笔记库同步**，点**配置**。
2. 填写 **Endpoint**、**Region**、**Bucket**、**Access key** 与 **Secret key**。Cloudflare R2 的 **Region** 填 `auto`。
3. 可选：填写 **远程前缀**（例如 `vault/`），把笔记库隔离在存储桶的单个目录前缀下。
4. 使用标准 AWS S3 或 Cloudflare R2 虚拟主机地址时，保持 **Path Style 访问**关闭；使用 Cloudflare R2 区域 Endpoint、MinIO 或要求 `endpoint/bucket/key` 地址的自建 S3 服务时开启。
5. 点**测试**并等待提示**连接成功**。Looma 会通过临时探针对象校验列举、上传和删除权限。
6. 点**保存**，然后点**预览首次同步**。

首次同步预览会列出待上传、待下载和冲突文件数量。首次同步不会删除任何文件；当两边存在同名但内容不同的文件时，Looma 会保留双方内容，并将本地版本另存为冲突副本。

7. 确认无误后点**开始同步**。

| 首次同步预览 | 同步完成状态 |
|:---:|:---:|
| <img src="../assets/screenshots/sync-preview.png" width="240" alt="首次同步预览面板，待上传 14 个文件"> | <img src="../assets/screenshots/sync.png" width="240" alt="完成 14 个文件同步且零冲突的状态页"> |

首次同步完成后，随时可以点**立即同步**执行增量同步。同步通过 WorkManager 前台服务在后台运行，切出应用也不会中断。超过 100 MiB 的单个文件会被跳过（`SyncFileFilter.MAX_SYNC_FILE_BYTES`）。如果远端删除了某篇笔记，Looma 会把本地未修改的 `.md` 文件移入 `.looma/trash/`，方便随时还原。

## 与电脑端 Obsidian 互通

1. 在电脑端 Obsidian 安装社区插件 **Remotely Save**。
2. 存储类型选择 **S3 or compatible**，填写与 Looma 相同的 Endpoint、Region、Bucket 和密钥。
3. 将远端前缀设置为与 Looma 一致。
4. 关闭 Remotely Save 的加密选项。Looma 只读写未加密的原始文件。

Looma 不会同步 `.looma/` 和 `.obsidian/`，各设备保留独立的应用配置。

## 配置 S3 图床

默认情况下，插入的图片保存在笔记同级或附件目录中，以 `![[image.png]]` 形式嵌入。如需上传到 S3 兼容存储桶并生成公网链接，可以开启 S3 图床。

**笔记库同步**与 **S3 图床**可以共用同一个存储桶，只要设置互不重叠的前缀即可，例如同步用 `vault/`、图床用 `images/`。

1. 打开**设置** > **S3 图床**。
2. 点**配置 S3**，填写 **Endpoint**、**区域**、**存储桶**、**Access Key**、**Secret Key**、**路径前缀**和**公开访问地址**。Cloudflare R2 的**区域**填 `auto`。**公开访问地址**是阅读模式加载图片时使用的公开根地址（如绑定的自定义域名或已开启的 `r2.dev` 域名）。
3. 使用标准 AWS S3 或 Cloudflare R2 虚拟主机地址时关闭 **Path Style 访问**；使用 R2 区域 Endpoint、MinIO 或自建服务时开启。
4. 仅在存储桶要求 `x-amz-acl: public-read` 时开启**公共读 ACL**；Cloudflare R2 公开桶保持关闭。
5. 在**图片上传目标**中选择**图床**。
6. 在笔记编辑工具栏点击插入图片并选择照片。

Looma 会按图片内容 SHA-256 的前 16 位十六进制字符命名文件、上传至存储桶，并插入指向公网 URL 的 Markdown 链接。单张图片上限为 12 MiB。

## 安全与兼容性

- 笔记库同步密钥与 S3 图床密钥分别由 Android Keystore 以 AES-256-GCM 加密。
- 正式环境必须使用 `https://` Endpoint；Debug 构建允许访问 `10.0.2.2` 和 `localhost` 的明文 HTTP，便于连接本地 MinIO 测试。
- Looma 在对象元数据查询（`HEAD`）与条件删除（`DELETE`）请求上显式携带 `Accept-Encoding: identity`，并统一剥离 RFC 9110 弱 ETag 前缀（`W/"..."`），避免 Cloudflare R2 边缘压缩影响条件校验。

## 常见同步错误排查

| 提示信息 | 处理方式 |
|---|---|
| 身份验证失败 | 检查 Access key、Secret key 及存储桶读写删权限。 |
| 找不到存储桶 | 检查 Bucket 名称、Region 和 Endpoint 是否匹配。 |
| 设备时间与服务器偏差过大 | 在手机系统设置中开启自动日期和时间。 |
| 无法连接远程存储桶 | 检查网络连接与 Endpoint URL。 |
| 同步前请先在首页处理或放弃未完成的移动操作 | 返回首页，完成或放弃挂起的重命名或移动任务后再同步。 |

发生双端并发修改时，冲突副本会以 `<文件名> (conflicted copy yyyy-MM-dd HHmmss).md` 形式保存在笔记库中。手动合并内容后删除副本即可。
