---
tags:
  - 架构
  - looma
  - android
---
# Looma 架构设计总览

Looma Android 客户端以 **Markdown 文件作为唯一内容数据源**（Local-first）。Room 数据库与向量库只保存可随时从磁盘重建的派生索引。

## 模块分层与边界门禁

源码位于 `android/app/src/main/java/com/example/looma/`，按 `core/`、`feature/`、`navigation/` 分层，并由 Gradle 任务 `verifyFeatureBoundaries` 在每次构建时自动校验：

| 层级 | 关键包 | 依赖约束 |
|---|---|---|
| `navigation/` | `LoomaRoute`、`LoomaNavGraph`、`LoomaNavigationRail` | 基于 Navigation 3 串联顶层导航与页面路由 |
| `feature/*` | `home`、`note`、`search`、`agent`、`sync`、`imagebed`、`settings`、`vault` | 跨功能引用只能通过对方 `api/` 包 |
| `core/*` | `markdown`、`model`、`note`、`index`、`vault`、`localmodel`、`s3`、`security`、`ui` | 禁止反向依赖任何 `feature/*` |

其中 `core/markdown/` 禁止导入 `android.*` 与 `androidx.*`，保证 Markdown、YAML frontmatter、LaTeX 与 `[[WikiLink]]` 解析器能在纯 JVM 单元测试中快速运行。

## 依赖装配与界面门禁

- **手动装配**：`LoomaApp` 使用 `by lazy` 集中装配全部仓储与服务，依赖图在一处可读，不引入代码生成黑盒。
- **字体门禁**：`verifyTypography` 禁止在 `core/ui/theme/` 与 `core/ui/markdown/` 之外硬编码字体样式，保证 Material 3 Expressive 排版一致。
- **启动优化**：`:baselineprofile` 模块为 Release 构建生成冷启动与滑动基线配置。

## 相关模块笔记

- [[安全写入与并发控制]]：多入口并发写入锁与乐观并发冲突保护。
- [[R2 双向同步与冲突策略]]：无账号 S3 / R2 双向同步与基线差分算法。
