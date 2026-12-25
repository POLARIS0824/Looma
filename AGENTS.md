# 开发约定

- Android 项目位于 `android/`
- 修改 Android 项目前，先读 `android/AGENTS.md`
- 在 `android/` 中运行 Android 项目的相对路径命令
- 修改范围限定在负责的平台目录，共享文件（`.github/`、`docs/`、`fastlane/`、`README*.md`、`CHANGELOG*.md` 等）变更需单独说明
- 改动双语文档时保持中英文（`*.md` / `*.zh-CN.md`）成对同步
- 未获明确指令不要执行 merge、push、打 tag 或修改发布版本号
- 目前 `windows/` 暂停开发，不要阅读任何有关 `windows/` 的代码
