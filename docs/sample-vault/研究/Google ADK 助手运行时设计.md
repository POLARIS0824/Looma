---
tags:
  - ai
  - agent
  - adk
---
# Google ADK 助手运行时设计

Looma 0.5.0 将早期 v0.3 的自研工具循环与 Firebase AI Logic 替换为 **Google ADK for Kotlin 2.2.0**（`feature/agent/`），通过统一的 ADK `Model` 接口同时承载端侧 LiteRT-LM 与三类云端大模型协议。

## 只读工具链与安全边界

助手挂载 3 个只读笔记工具（`search_notes`、`read_note`、`semantic_search`），并启用 ADK 原生 `load_memory` 与 `SkillToolset`（`list_skills`、`load_skill`、`load_skill_resource`）。

- **杜绝静默改写**：运行时有意不提供自动写笔记工具；用户审阅流式回答后，手动点击 **Save as note** 经 `NoteStore` 落盘。
- **云端协议适配**：`OpenAiChatModel`、`AnthropicMessagesModel`、`GeminiContentModel` 统一支持流式输出、工具调用与思考强度调节，API key 由 Android Keystore 加密存储。
- **端侧 LiteRT-LM 适配**：`LiteRtLmAdkModel` 直接封装 `litertlm-android` 0.19.1，保留 Gemma 4 `channels["thought"]` 思考通道、`ThinkingConfig` 思考预算（`512` / `1024` / `2048`）与受限工具解码。

## 原生 ADK 能力集成清单

| 能力 | ADK 组件 | Looma 落地方式 |
|---|---|---|
| 历史会话持久化 | `RoomSessionService` | 按笔记库隔离（`userId = vaultId`） |
| 长对话压缩 | `EventsCompactionConfig` | 滑动窗口摘要（端侧 `4/1`，云端 `6/2`） |
| 工作流技能 | `SkillToolset` + `LoomaSkillSource` | 合并内置 `assets/skills/` 与笔记库 `.looma/skills/` |
| 跨会话记忆 | `AppSearchMemoryService` + `LoadMemoryTool` | 端侧按笔记库建立本地记忆索引 |
