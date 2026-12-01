# Looma Android 重组迁移手册

这份手册把 `main` 分支的代码按 Feature-first 重组。UI 外观不变，架构按解耦、MVVM 和 UDF 重写。每一步只依赖前面已完成的步骤，做完一步就能编译验证一步。

源分支一律是 `main`。文中路径省略前缀 `app/src/main/java/com/example/looma/`。读 `main` 的中文文件时，用 `cmd /c "git show main:android/<path> > 某文件"` 再用 UTF-8 打开，PowerShell 管道会把中文弄乱。

## 怎么用这份手册

1. 按「迁移顺序」一节从上往下做，一次只做一步。
2. 每一步里，文件按依赖顺序排列，被依赖的在前。
3. 每个文件都写了来源和目标、用途、依赖、使用方、是否有必要存在、问题与改法，以及需要新增或改签名的关键代码。UI 代码不整段抄写，从 `main` 复制后按「问题与改法」修改。
4. 各步骤正文由不同的分析各自写成。它们之间的冲突已经在「跨步骤统一决定」一节里定了结论。**正文和该节冲突时，以该节为准。**
5. 每一步末尾有「对外契约」「反向依赖与可行性」「验证」「未证实」。

## 当前进度

| 步骤 | 内容 | 状态 |
|---|---|---|
| 0 | 构建配置：`verifyTypography` 豁免路径、配色生成脚本路径 | 已完成 |
| 1 | `core/ui/theme` | 已完成 |
| 2 | `core/ui/components` | 已完成（`PageLayout.kt` 里的 `noteGridMargin` 和 TODO 注释如果还在，删掉，见第 12 步） |
| 3 | `core/model/Vault.kt` | 已完成 |
| 4 | `core/vault` | 已完成 |
| 5 | `feature/vault` | 待做，代码见本手册第 5 步 |
| 6 | app 外壳（最小可运行） | 待做，代码见第 6 步，已验证能 `assembleDebug` |
| 7–20 | 见下表 | 待做 |

## 架构规则

依赖方向只能向下：

```
app（LoomaApp 手动 DI、MainActivity、navigation、slot 拼装）
  -> feature/*（按需包含 api/ domain/ data/ ui/）
  -> core/*
  -> :markdown-core、:embedding
```

1. core 不能 import feature。
2. feature 之间只能依赖对方的 `api` 包。其余代码只给本 feature 用。
3. 每个 feature 一个 `<Feature>Module`，在 `LoomaApp` 里 `by lazy` 构造。它对外只暴露 api 实例、ViewModel factory 和 Route/slot 需要的东西。
4. UDF：一个页面一个 ViewModel。私有 `MutableStateFlow`，对外 `StateFlow<XxxUiState>`。能派生的状态用 `combine` 派生，不手动同步。一次性导航用 Route 的回调参数，不在 State 里放握手标记。ViewModel 在伴生对象里提供 `factory(...)`。
5. 页面要显示别的 feature 的内容时，宿主 Screen 接收 `@Composable` slot 参数，由导航 entry 传入。slot 由提供方 feature 自己的 ViewModel 驱动，宿主 ViewModel 不知道它。
6. 每个 feature 自己管配置（各自的 DataStore 文件）和 Room 库。没有全局 `SettingsRepository`。谁读配置，谁拥有它。
7. 一个封装只有在增加行为、增加布局或约束、或给多处使用的概念命名时才存在。只转发参数的一层删掉。
8. 不写注释，不写测试，不写数据库迁移。Room 版本保持 1。

**规则 1 和 2 需要构建检查来保证。** 整个 app 是一个 Gradle 模块，Kotlin 的 `internal` 挡不住 feature 互相 import 内部代码。把下面这个任务加到 `app/build.gradle.kts`，写法照抄现有的 `verifyTypography`：

```kotlin
val verifyFeatureBoundaries = tasks.register("verifyFeatureBoundaries") {
    group = "verification"
    description = "Fails when core imports a feature, or a feature imports another feature outside its api package."
    val sourceDir = file("src/main/java/com/example/looma")
    inputs.dir(sourceDir)
    doLast {
        val featureImport = Regex("""^import com\.example\.looma\.feature\.(\w+)\.(\w+)""")
        val offenders = mutableListOf<String>()
        sourceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relative = file.relativeTo(sourceDir).invariantSeparatorsPath
                val owner = when {
                    relative.startsWith("core/") -> "core"
                    relative.startsWith("feature/") -> relative.split('/')[1]
                    else -> return@forEach
                }
                file.readLines().forEachIndexed { index, line ->
                    val match = featureImport.find(line.trim()) ?: return@forEachIndexed
                    val (feature, layer) = match.destructured
                    val allowed = owner != "core" && (feature == owner || layer == "api")
                    if (!allowed) offenders += "$relative:${index + 1}  ${line.trim()}"
                }
            }
        if (offenders.isNotEmpty()) {
            throw GradleException("Feature boundary violations:\n" + offenders.joinToString("\n"))
        }
    }
}

tasks.matching { it.name == "check" }.configureEach { dependsOn(verifyFeatureBoundaries) }
```

## 迁移顺序

顺序按依赖排。和各步骤正文里原来写的编号不同，正文已经统一改成下表的编号。

| 步骤 | 内容 | 依赖的步骤 |
|---|---|---|
| 5 | feature/vault | 2、4 |
| 6 | app 外壳：LoomaApp、LaunchGate、LoomaRoute、最小 NavGraph、MainActivity、Home 占位页 | 5 |
| 7 | core/note 与 core/index | 4 |
| 8 | core/ui：markdown、image、format、SectionHeader、设置行组件、笔记卡片 | 2、7 |
| 9 | core/s3、core/http、core/security | 2 |
| 10 | core/localmodel（`LocalModelSession`、`ModelFileDownloader`） | 无 |
| 11 | imagebed | 7、8、9 |
| 12 | home 与 trash | 7、8 |
| 13 | note | 7、8、11 |
| 14 | search | 7、8、10 |
| 15 | sync | 7、9 |
| 16 | agent：模型 | 9、10 |
| 17 | agent：runtime 与 Ask | 7、14、16 |
| 18 | settings | 5、11、13、14、15、16 |
| 19 | 导航与 app 层终态 | 全部 |
| 20 | 收尾 | 全部 |

可以并行的组：9 和 10 互不依赖；12 和 14、15 互不依赖；11 完成后 13 才能开始。

每个 feature 步骤做完后，在 `LoomaNavGraph` 里加上它的 entry，写法以第 19 步的终态为准。在 slot 提供方还没迁移时，宿主的 slot 参数传 `null` 或空 lambda。

第 10 步没有单独章节。按第 16 步里「core/localmodel」相关的文件条目迁移 `data/inference/LocalModelSession.kt` 和 `data/inference/ModelFileDownloader.kt`，先于第 14 步完成，因为 search 的语义索引要用它们。

## 跨步骤统一决定

下面每一条都解决一处不同步骤之间的冲突。正文和这里冲突时，以这里为准。

**命名。** core/note 的入口类叫 `NoteStore`，core/index 的入口类叫 `NoteIndex`，签名见第 7 步「对外契约」。其他步骤正文里写的 `NoteRepository`（core/note）一律读作 `NoteStore`。

**索引更新方式。** 写入在 `VaultWriteCoordinator` 锁内同步更新索引，通过 core/note 定义、core/index 实现的 `NoteIndexPort`。理由是 `main` 有五处「写完立刻读索引」的调用方（见第 7 步）。对外的变更流是 `NoteIndex.changes: SharedFlow<IndexChange>`，不是 core/note 的 `NoteChange`。`NoteChange` 只作为 `NoteIndexPort.apply` 的参数。其他步骤正文里写「订阅 core/note 的 `NoteChange`」的地方，一律改为订阅 `NoteIndex.changes`，并通过 `IndexCommitListener` 拿到即将提交的路径。

**home 需要的额外接口。** core/index 在 `list()` 之外再提供 `val listing: StateFlow<NoteListing?>` 和 `suspend fun refresh(force: Boolean)`。`list()` 和 `changes` 的结果写进 `listing`。core/note 提供 `val stalledRelocation: StateFlow<StalledRelocation?>`。第 12 步依赖这两项，第 7 步迁移时一起加上。

**笔记改名后的返回栈。** 不新增 `Moved` 事件。按第 13 步写的后备方案做：note 页的 ViewModel 通过 `onMoved` 回调通知导航改写返回栈。行为和 `main` 一致，即只覆盖在 note 页里改名的情况。

**sync 需要的 core/note 接口。** `recoverRelocations` 就是第 7 步的 `recoverPending(vault)`。`applyExternalChanges` 用第 7 步的签名。如果 sync 需要附件变化的标志，就加一个 `attachmentsChanged: Boolean = false` 参数。第 7 步缺少 `trashIf`，需要补上：

```kotlin
suspend fun trashIf(vault: Vault, path: NotePath, condition: (File) -> Boolean): ExternalTrashResult
```

它在锁内执行判断并移入回收站，因为 `VaultWriteCoordinator` 的锁不能重入。`ExternalTrashResult` 的定义见第 15 步。

**附件写入。** 用第 7 步的 `NoteStore.writeAttachment(notePath) { ... }` 加公开的 `VaultAttachments`。文件名规则（内容 SHA-256）和引用格式（Obsidian `newLinkFormat`）留在 imagebed。第 11 步正文里的 `writeAttachment(note, stem, extension, bytes): String` 改为在 imagebed 内部基于这个底层接口实现。

**`ImageSource` 和 `ImageSize`。** 放进 `:markdown-core`，`splitImageSize` 改为 public。不放 core/model 或 core/ui。第 8 步正文写的 core/model 以此为准。

**笔记卡片组件。** 统一放 `core/ui/notecard`，包含 `NoteCard`、`NoteGrid`、`NoteGridDefaults.margin()`（替代 `noteGridMargin`）和共享元素动画 `sharedCardBounds`（键是 `NoteId`）。第 14 步写的 `core/ui/notes` 和第 8 步写的 `core/ui/components/SharedTransition` 都以此为准。`homeSearchBarColors` 放 `core/ui/theme`。

**设置页组件。** `SectionHeader`、`SettingsGroup`、`SettingsRow`、`SettingsSwitchRow`、`rememberExpandedSheetState` 放 `core/ui/components`，在第 8 步迁移。第 13 步要求 `SectionHeader` 先迁移，满足。

**HTTP 客户端。** 放 `core/http`，不放 core/s3，因为 agent 的 `KtorApiClient` 也用它。

**设置总页的模型入口。** 用普通导航回调，不用 slot，因为这一行没有动态内容。第 19 步写的 `AgentModule.SettingsRow` 删除。

**agent 的 DataStore。** `looma_agent_prefs` 在整个 app 里只能声明一次。由第 17 步的 `AgentPreferences` 声明并拥有 `askModelId`、思考强度、策略和默认模型。第 16 步的 `ModelChoiceStore` 不再单独声明 DataStore，改为读写 `AgentPreferences`。

**`AgentModule` 的构造参数。** 第 19 步的 `LoomaApp` 草图里缺少 `credentials` 和 `scope`，按第 16 步补上。

**Worker 的宿主。** `SyncWorker`、`SemanticSearchWorkers`、`GenerationModelDownloadWorker` 都不再强转 `LoomaApp`，也不再引用 `MainActivity`。统一写法：每个 feature 定义一个 `XxxHost` 接口，由 `LoomaApp` 实现；通知的点击意图使用 `packageManager.getLaunchIntentForPackage(packageName)`。

**可见性。** `XxxModule`、Route、slot 入口和 `api` 包是 public。feature 的其余代码写 `internal`，表示「只给本 feature 用」。是否真的只给本 feature 用，由 `verifyFeatureBoundaries` 检查。

**存储权限入口的行为变化。** 在 `main` 里，设置页的「授权」按钮选完文件夹后只留下待确认的选择，设置页从不确认它。新设计里选完直接连接，见第 18 步。这是有意的修改。

## 分析中发现的问题

**Ask 的会话串话（用户可见）。** `main` 的对话 session 是 app 级单例，Ask 页面重建时不会清空。从 Ask 切到笔记再切回来，界面是空的，但下一个问题仍会把旧对话当作隐藏上下文发给模型。切换 vault 也一样。第 17 步改为每个 Ask 页面持有自己的 session。这是读代码推断的（`LoomaApp.kt:118`、`ensureSession`、`selectDrawerDestination`），没有在设备上复现。

**vault 连接的竞态（已修正）。** 上一版 `VaultSetupViewModel` 在 `connect()` 返回后立即把 `connected` 设为 true。但 `VaultStatus` 是异步更新的：导航把返回栈换成 Home 之后，状态还是旧值，可能把返回栈又换回 VaultSetup。第 5 步的代码改为派生：只有当 status 变成 `Ready` 且路径等于刚连接的目录时，`connected` 才为 true。

**API 连接编辑页的三个缺陷。** 进程被杀后，编辑页可能在列表加载完之前读取，显示空表单，保存后多出一个重复连接。DataStore 写入可能乱序。仓库自己的协程里抛出的异常（例如 Keystore 失败）没有被捕获，会让 app 崩溃。第 16 步一并修复。

**图床配置覆盖。** 保存配置弹窗可能写回旧的选项值。第 11 步把连接配置和上传选项拆开写，顺带修复。

**debug 版 App Check 文件缺失。** 当前工作区已经删除了 `app/src/debug/.../FirebaseAppCheckProvider.kt`，只剩 release 版。`devRelease` 也编译 `src/debug/java`。第 16 步要在两个 source set 里重建这个文件，否则 `assembleDebug` 在接入 Firebase 后会失败。

**升级会丢配置。** 每个 feature 换成新的 DataStore 文件，主题、编辑器选项、图床和同步配置会回到默认，S3 密钥需要重新输入。vault 也需要重新选一次，因为第 4 步换了键名。按「不做迁移」的约定接受。装过旧版的设备先卸载。

**测试会全部失效。** `app/src/test` 里引用旧符号的测试无法编译，`testDebugUnitTest` 会失败，`assembleDebug` 不受影响。按约定不写测试，各步骤正文列出了受影响的测试文件。是删掉还是以后重写，由你决定。

## 通用验证

- 每一步：`.\gradlew.bat :app:compileDebugKotlin`。
- 有页面的步骤：`.\gradlew.bat :app:assembleDebug :app:verifyTypography`，加上 `verifyFeatureBoundaries` 之后一起跑。
- 真机或模拟器上的流程验证：`android/AGENTS.md` 规定 verify skill 更新之前不用 AVD 验证。第 20 步更新 verify skill 之后，再按各步骤「验证」里写的场景逐个走一遍。

---

## 第 0–4 步（已完成）

这几步已经迁移完毕，具体内容见对话记录。要点如下：

- **第 0 步**：`verifyTypography` 的豁免路径改为 `core/ui/theme/`、`core/ui/markdown/`。`tools/color/generate_preset_schemes.mjs` 改为读取 `core/ui/theme/ThemePreset.kt`，输出 `core/ui/theme/PresetSchemes.kt`，包名为 `core.ui.theme`。
- **第 1 步**：`ThemePreset` 从 `AppSettings.kt` 拆出，`seed` 保留给脚本读取。`Type.kt` 直接引用 `R.font.google_sans_flex`，`res/raw/keep.xml` 已删除。`LoomaTokens` 的 `homeNotePreview` 改名为 `notePreview`，两个 `Local*` 改为 `internal`。
- **第 2 步**：删除 `LoomaIcon`（改用 `Icon(painterResource(..))`）、`DelayedContent` 和 `ErrorBanner` 的单按钮重载。`PageLayout` 不含 `noteGridMargin`。
- **第 3 步**：`Vault(id, rootPath)`，`name` 由路径推导。
- **第 4 步**：`VaultPreferences` 并入 `VaultRepository`。DataStore 只存当前路径和「路径对应 id」的映射。新增 `status: StateFlow<VaultStatus>`、`refresh()`、`connect(File): VaultProblem?`。`VaultStorageAccess.problemWith()` 集中了全部校验。`VaultWriteCoordinator` 按 `VaultId` 加锁。

旧调用的替换方式：`currentVaultFlow` 改为 `currentVault`，`getCurrentVault()` 改为 `currentVault.first()`，`setCurrentVault(path)` 改为 `connect(File(path))`，`vaultAccessError()` 改为读取 `status`。`requireCurrentVault()` 名字不变。

## 第 5 步：feature/vault

依赖第 2、4 步。来源是 `main` 的 `feature/vault/`，`main` 和 `dev` 在这个目录下没有差异。迁移后有 4 个文件，`VaultSetupRoute.kt` 并入 `VaultSetupScreen.kt`。这样写和 `main` 里其他 feature 一致，它们的 Route 都和 Screen 放在同一个文件里。

#### VaultSetupUiState.kt

- **来源 -> 目标**：`feature/vault/VaultSetupUiState.kt` -> 同路径。
- **用途**：VaultSetup 页面要显示的全部内容，以及页面上可能出现的错误类型。
- **依赖**：无。
- **使用方**：VaultSetupViewModel、VaultSetupScreen、VaultPicker。
- **是否有必要存在**：有。`VaultSetupError` 被三个文件使用。
- **问题与改法**：
  - `VaultState` 由 core 的 `VaultStatus` 取代，删除。
  - `VaultSelection.Activated` 握手删除。
  - 6 个派生 getter 删除。UiState 只保留 Screen 直接要用的字段，由 ViewModel 派生出来。
- **关键代码**：

```kotlin
package com.example.looma.feature.vault

enum class VaultSetupError {
    INVALID_FOLDER,
    STORAGE_SETTINGS,
    PERMISSION_ALL_FILES,
    PERMISSION_STORAGE,
    UNAVAILABLE,
    GENERIC,
}

data class VaultSetupUiState(
    val isInitializing: Boolean = true,
    val currentFolderName: String? = null,
    val selectedFolderName: String? = null,
    val isBusy: Boolean = false,
    val error: VaultSetupError? = null,
    val connected: Boolean = false,
)
```

#### VaultSetupViewModel.kt

- **来源 -> 目标**：`feature/vault/VaultSetupViewModel.kt` -> 同路径。
- **用途**：处理选中文件夹、确认连接、显示错误和清除错误。把 core 的 vault 状态和页面自己的状态合并成 UiState。
- **依赖**：`core/vault` 的 `VaultRepository`、`VaultStatus`。
- **使用方**：VaultSetupRoute，以及导航 entry 里的 factory。
- **是否有必要存在**：有。
- **问题与改法**：
  - **作用域**：`main` 里它是 Activity 级的，被导航和设置页共用，这就是这两处依赖 `feature/vault` 的根源。改为页面级，在导航 entry 里创建。
  - **构造参数**：主构造函数原来接收 4 个函数参数，那是给测试留的接口。改为直接接收 `VaultRepository`。
  - **状态来源**：删除 `refreshVaultStatus()` 及其分支。vault 状态只有 core 一个来源，ViewModel 只保存三样东西：选择进度、错误、已连接的路径。
  - **选择进度**：用私有的 `Selection` 类型表示，有三种取值：未选、待确认、连接中。在这个类型下，「连接中却没有文件夹」这种状态写不出来。
  - **连接成功的判定**：由 status 派生。只有当 status 变成 `Ready` 且路径等于刚连接的目录时才算成功，原因见「分析中发现的问题」。
  - **连接失败**：界面仍显示 `GENERIC`，和 `main` 的 UI 一致。只捕获 DataStore 可能抛出的 `IOException`。
  - **确认当前 vault**：status 已经是 Ready 时，直接记下当前路径，不再重新校验。
  - **错误显示的变化**：没有选择、vault 不可用、同时又有操作错误时，显示操作错误，例如缺少权限。`main` 在这种情况下显示「vault 不可用」。这是有意的修改。
  - 行数从 161 减到约 110。
- **关键代码**：

```kotlin
package com.example.looma.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStatus
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private sealed interface Selection {
    data object None : Selection
    data class Pending(val directory: File) : Selection
    data class Connecting(val directory: File) : Selection
}

private data class LocalState(
    val selection: Selection = Selection.None,
    val error: VaultSetupError? = null,
    val connectedPath: String? = null,
) {
    val locked: Boolean get() = connectedPath != null || selection is Selection.Connecting
}

class VaultSetupViewModel(private val vaults: VaultRepository) : ViewModel() {
    private val local = MutableStateFlow(LocalState())

    val uiState: StateFlow<VaultSetupUiState> = combine(vaults.status, local, ::toUiState).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        toUiState(vaults.status.value, local.value),
    )

    fun onFolderPicked(directory: File) {
        local.update {
            if (it.locked) it else it.copy(selection = Selection.Pending(directory), error = null)
        }
    }

    fun showError(error: VaultSetupError) {
        local.update { if (it.locked) it else it.copy(error = error) }
    }

    fun clearError() {
        local.update { it.copy(error = null) }
    }

    fun confirm() {
        val state = local.value
        if (state.locked) return
        when (val selection = state.selection) {
            is Selection.Pending -> connect(selection.directory)
            Selection.None -> (vaults.status.value as? VaultStatus.Ready)?.let { ready ->
                local.update { it.copy(connectedPath = ready.vault.rootPath) }
            }
            is Selection.Connecting -> Unit
        }
    }

    private fun connect(directory: File) {
        local.update { it.copy(selection = Selection.Connecting(directory), error = null) }
        viewModelScope.launch {
            val connected = try {
                vaults.connect(directory) == null
            } catch (_: IOException) {
                false
            }
            local.update {
                if (connected) {
                    it.copy(connectedPath = directory.canonicalPath)
                } else {
                    it.copy(selection = Selection.Pending(directory), error = VaultSetupError.GENERIC)
                }
            }
        }
    }

    companion object {
        fun factory(vaults: VaultRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { VaultSetupViewModel(vaults) }
        }
    }
}

private fun toUiState(status: VaultStatus, local: LocalState): VaultSetupUiState {
    val selected = when (val selection = local.selection) {
        is Selection.Pending -> selection.directory
        is Selection.Connecting -> selection.directory
        Selection.None -> null
    }
    val ready = (status as? VaultStatus.Ready)?.vault
    return VaultSetupUiState(
        isInitializing = status is VaultStatus.Checking,
        currentFolderName = ready?.name,
        selectedFolderName = selected?.name,
        isBusy = local.selection is Selection.Connecting,
        error = local.error
            ?: VaultSetupError.UNAVAILABLE.takeIf { selected == null && status is VaultStatus.Unavailable },
        connected = local.connectedPath != null && ready?.rootPath == local.connectedPath,
    )
}
```

#### VaultPicker.kt

- **来源 -> 目标**：`feature/vault/VaultPicker.kt` -> 同路径。
- **用途**：选择文件夹的完整流程，分三步：
  1. 没有权限时先申请。Android 11 及以上跳到「所有文件访问」设置页，更低版本弹出权限请求。
  2. 有权限后打开系统的文件夹选择器。
  3. 把选中的目录交给调用方。
- **依赖**：`core/vault/VaultStorageAccess`、`VaultSetupError`。
- **使用方**：VaultSetupRoute；第 18 步的设置页 vault slot。
- **是否有必要存在**：有。它把三个 launcher 和权限分支组织成一个流程。
- **问题与改法**：
  - **参数**：原来接收整个 `VaultSetupViewModel`，设置页想复用就必须拿到这个 ViewModel。改为接收 `storage`、`onPicked`、`onError`。
  - **返回值**：原来返回 `VaultPickerActions(hasAccess, chooseFolder)`，其中 `hasAccess` 只有设置页用，它可以直接调 `storage.hasAccess()`。改为只返回 `() -> Unit`。
  - **实例创建**：不再在 Composable 里新建 `VaultStorageAccess`，改为由参数传入。
  - **合并重复逻辑**：两个权限回调的逻辑相同，合并成 `afterPermission`。只有一个调用方的 `openAllFilesAccessSettings` 内联。
  - **职责边界**：`clearError` 移到 Route 里调用，picker 不知道 ViewModel 的存在。
- **关键代码**：

```kotlin
package com.example.looma.feature.vault

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

@Composable
fun rememberVaultFolderChooser(
    storage: VaultStorageAccess,
    onPicked: (File) -> Unit,
    onError: (VaultSetupError) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val directory = storage.resolveVaultDirectory(uri)
        if (directory != null) onPicked(directory) else onError(VaultSetupError.INVALID_FOLDER)
    }
    val missingAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        VaultSetupError.PERMISSION_ALL_FILES
    } else {
        VaultSetupError.PERMISSION_STORAGE
    }
    val afterPermission = {
        if (storage.hasAccess()) folderPicker.launch(null) else onError(missingAccess)
    }
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { afterPermission() }
    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { afterPermission() }

    return {
        when {
            storage.hasAccess() -> folderPicker.launch(null)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                val appSettings = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                    .setData(Uri.parse("package:${context.packageName}"))
                try {
                    settingsLauncher.launch(appSettings)
                } catch (_: ActivityNotFoundException) {
                    try {
                        settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: ActivityNotFoundException) {
                        onError(VaultSetupError.STORAGE_SETTINGS)
                    }
                }
            }
            else -> legacyLauncher.launch(VaultStorageAccess.LEGACY_PERMISSIONS)
        }
    }
}
```

#### VaultSetupScreen.kt（并入 VaultSetupRoute.kt）

- **来源 -> 目标**：`feature/vault/VaultSetupScreen.kt` 和 `VaultSetupRoute.kt` -> `feature/vault/VaultSetupScreen.kt`。
- **用途**：
  - `VaultSetupRoute` 是有状态的入口。它收集 UiState，创建 picker，在连接成功后调用 `onConnected`，并在连接中拦截返回键。
  - `VaultSetupScreen` 是纯 UI，按状态显示四种内容：加载中、未连接、待确认、已连接。
  - `vaultErrorText` 把错误类型转成文案。
- **依赖**：`core/ui/components`、`core/ui/theme`（只用于 Preview）、`core/vault/VaultStorageAccess`、本 feature 的 ViewModel 和 picker。
- **使用方**：导航 entry。
- **是否有必要存在**：有。
- **问题与改法**：
  - Screen 部分只改 import，UI 不变，三个 Preview 原样保留。
  - Route 新增 `onConnected` 参数，取代 `main` 里导航读取 `Activated` 的做法。`onConnected` 用 `rememberUpdatedState` 包装后再在 `LaunchedEffect` 里调用。
  - 连接中禁止返回。这原来由导航读取 Activity 级 ViewModel 的 `isBusy` 实现，现在由页面自己用 `NavigationBackHandler` 处理。
  - 迁移步骤：从 `main` 复制原文件，用 UTF-8 打开；把 `com.example.looma.ui.` 全部替换成 `com.example.looma.core.ui.`；补上下面的 import；在 `VaultSetupScreen` 前插入下面的 Route。
- **关键代码**：

```kotlin
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.core.vault.VaultStorageAccess
```

```kotlin
@Composable
fun VaultSetupRoute(
    viewModel: VaultSetupViewModel,
    storage: VaultStorageAccess,
    onConnected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val chooseFolder = rememberVaultFolderChooser(storage, viewModel::onFolderPicked, viewModel::showError)
    val currentOnConnected by rememberUpdatedState(onConnected)

    LaunchedEffect(uiState.connected) {
        if (uiState.connected) currentOnConnected()
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = uiState.isBusy,
        onBackCompleted = {},
    )

    VaultSetupScreen(
        selectedFolderName = uiState.selectedFolderName,
        currentFolderName = uiState.currentFolderName,
        isInitializing = uiState.isInitializing,
        isBusy = uiState.isBusy,
        error = uiState.error,
        onChooseFolderClick = {
            viewModel.clearError()
            chooseFolder()
        },
        onConfirmClick = viewModel::confirm,
        modifier = modifier,
    )
}
```

### 对外契约

- 提供：`VaultSetupViewModel.factory(vaults)`、`VaultSetupRoute(viewModel, storage, onConnected, modifier)`、`rememberVaultFolderChooser(storage, onPicked, onError)`、`vaultErrorText(error)`。
- 消费：`VaultRepository.status`、`VaultRepository.connect`、`VaultStorageAccess`。

### 反向依赖与可行性

`main` 里有三处反向依赖，都通过把状态移到 core、把 ViewModel 改为页面级来解决：
- `navigation/LoomaRoute.kt` 和 `LoomaNavGraph.kt` 依赖 `VaultState`、`VaultSelection`、`VaultSetupViewModel`。
- `feature/settings/SettingsScreen.kt` 依赖 `VaultSetupViewModel`、`rememberVaultPickerActions`、`vaultErrorText`。
- `MainActivity.kt` 依赖 `VaultSetupViewModel`。

迁移后，导航只读 core 的 status。设置页通过第 18 步的 slot 拿到 vault 分组。

### 验证

和第 6 步一起验证。

### 未证实

连接成功后页面要等 status 刷新才离开，这段时间按钮显示「连接中…」。实际等待时长没有在设备上测过。

## 第 6 步：app 外壳（最小可运行）

依赖第 5 步。这一步让 app 能启动、连接 vault、进入一个占位首页。下面的代码已经在当前工作区写入并跑过 `:app:assembleDebug :app:verifyTypography`，两者都通过。验证后代码已撤回，留给你自己迁移。按 `android/AGENTS.md`，没有在模拟器上跑。

#### LoomaApp.kt

- **来源 -> 目标**：`LoomaApp.kt` -> 同路径。Manifest 已经声明了 `.LoomaApp`。
- **用途**：`Application` 子类，同时是手动 DI 容器。这一步只持有应用级协程作用域、`VaultStorageAccess` 和 `VaultRepository`。之后每做完一个 feature，就加上它的 `<Feature>Module`。终态见第 19 步。
- **依赖**：core/vault。
- **使用方**：MainActivity、导航。
- **问题与改法**：`main` 里它用 `by lazy` 持有所有 data 层对象，仅 assistant 就有 28 处引用。改为只持有 core 单例和各 feature 的 Module。
- **关键代码**：

```kotlin
package com.example.looma

import android.app.Application
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(this, vaultStorage, appScope) }
}
```

#### LaunchGate.kt

- **来源 -> 目标**：`LaunchGate.kt` -> 同路径，原样迁移。
- **用途**：控制启动屏何时消失。启动屏最多停留 1 秒；首页可以显示时会提前释放，避免先闪出一个空白加载页。
- **依赖**：无。
- **使用方**：MainActivity、导航。
- **问题与改法**：无。

#### navigation/LoomaRoute.kt

- **来源 -> 目标**：`navigation/LoomaRoute.kt` -> 同路径。
- **用途**：导航目的地，类型是 `@Serializable` 的 `NavKey`。`rootRoute()` 根据 vault 状态决定返回栈的根页面。
- **依赖**：core/vault。
- **使用方**：导航。
- **问题与改法**：`main` 的 `vaultStackReset()` 是 `VaultSetupUiState` 的扩展函数，导致路由依赖页面状态。改为 `VaultStatus` 的扩展函数。这一步只有两个路由，其余路由在各 feature 步骤里加回来。
- **关键代码**：

```kotlin
package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.vault.VaultStatus
import kotlinx.serialization.Serializable

@Serializable
sealed interface LoomaRoute : NavKey {
    @Serializable
    data object VaultSetup : LoomaRoute

    @Serializable
    data object Home : LoomaRoute
}

internal fun VaultStatus.rootRoute(): LoomaRoute? = when (this) {
    VaultStatus.Checking -> null
    VaultStatus.None, is VaultStatus.Unavailable -> LoomaRoute.VaultSetup
    is VaultStatus.Ready -> LoomaRoute.Home
}
```

#### navigation/LoomaNavGraph.kt（最小版）

- **来源 -> 目标**：`navigation/LoomaNavGraph.kt` -> 同路径。终态见第 19 步。
- **用途**：导航宿主，负责以下几件事：
  - status 为 Checking 时显示加载页。
  - 根据 status 选择首页。
  - status 变为 None 或 Unavailable 时，把返回栈重置为 VaultSetup。
  - 连接成功后，把返回栈重置为 Home。
  - 为每个 entry 创建它的 ViewModel。
- **依赖**：LoomaApp、LaunchGate、core/ui/components、feature/vault、Home 占位页。
- **使用方**：MainActivity。
- **问题与改法**：
  - status 在 Ready 时不自动跳转。如果用户从设置页打开 VaultSetup，需要由用户确认后才跳转，这样不会打断用户的选择。
  - 已在 Home 时 status 变为 Unavailable，会重置到 VaultSetup，行为和 `main` 一致。
- **关键代码**：

```kotlin
package com.example.looma.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.looma.LaunchGate
import com.example.looma.LoomaApp
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.feature.home.HomePlaceholder
import com.example.looma.feature.vault.VaultSetupRoute
import com.example.looma.feature.vault.VaultSetupViewModel

@Composable
fun LoomaNavGraph(
    app: LoomaApp,
    launchGate: LaunchGate,
    modifier: Modifier = Modifier,
) {
    val status by app.vaults.status.collectAsStateWithLifecycle()
    val root = status.rootRoute()

    LaunchedEffect(root) {
        if (root != null) launchGate.release()
    }
    if (root == null) {
        LoadingPage(modifier = modifier, loading = launchGate.isReleased)
        return
    }

    val backStack = rememberNavBackStack(root)
    LaunchedEffect(root) {
        if (root == LoomaRoute.VaultSetup && backStack.lastOrNull() != LoomaRoute.VaultSetup) {
            backStack.clear()
            backStack.add(LoomaRoute.VaultSetup)
        }
    }

    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<LoomaRoute.VaultSetup> {
                VaultSetupRoute(
                    viewModel = viewModel(factory = VaultSetupViewModel.factory(app.vaults)),
                    storage = app.vaultStorage,
                    onConnected = {
                        backStack.clear()
                        backStack.add(LoomaRoute.Home)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Home> {
                HomePlaceholder(onChangeVault = { backStack.add(LoomaRoute.VaultSetup) })
            }
        },
    )
}
```

#### feature/home/HomePlaceholder.kt（临时文件）

- **用途**：用来验证「连接后进入首页」和「从首页回到 VaultSetup 更换 vault」两条路径。第 12 步删除。
- **关键代码**：

```kotlin
package com.example.looma.feature.home

import androidx.compose.runtime.Composable
import com.example.looma.core.ui.components.MessagePage

@Composable
fun HomePlaceholder(onChangeVault: () -> Unit) {
    MessagePage(title = "Home", actionLabel = "Change vault", onAction = onChangeVault)
}
```

这里的字符串是硬编码的，因为这个文件只是临时占位。

#### MainActivity.kt

- **来源 -> 目标**：`MainActivity.kt` -> 同路径。
- **用途**：唯一的 Activity，负责以下几件事：
  - 安装启动屏并接入 LaunchGate。
  - 开启 edge-to-edge。
  - 每次回到前台时刷新 vault 状态。
  - 套上 `LoomaTheme`，进入导航。
  - 继承 `AppCompatActivity`，因为应用内切换语言需要 AppCompat。
- **依赖**：LoomaApp、LaunchGate、core/ui/theme、导航。
- **问题与改法**：
  - 删除 Activity 级的 `VaultSetupViewModel`。
  - 主题暂时用默认参数，第 18 步改为读取 settings 的外观配置。
  - 回到前台时刷新 status。这原来分散在导航的 ON_START 和设置页的 ON_RESUME 两处，现在只保留这一处。
- **关键代码**：

```kotlin
package com.example.looma

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.navigation.LoomaNavGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : AppCompatActivity() {
    private val app get() = application as LoomaApp

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchGate = LaunchGate()
        installSplashScreen().setKeepOnScreenCondition {
            !launchGate.isReleased && launchGate.remainingMillis > 0
        }
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            delay(launchGate.remainingMillis.milliseconds)
            launchGate.release()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { app.vaults.refresh() }
        }
        enableEdgeToEdge()
        setContent {
            LoomaTheme {
                LoomaNavGraph(app = app, launchGate = launchGate)
            }
        }
    }
}
```

### 验证

- 已通过：`.\gradlew.bat :app:assembleDebug :app:verifyTypography`。在当前工作区加入第 5、6 步的代码后，两者都通过。
- 待 verify skill 更新后，在设备上依次检查：
  1. 首次启动显示 VaultSetup。
  2. 选择文件夹后显示「待确认」，点连接后进入 Home 占位页。
  3. 杀掉进程重启，直接进入 Home。
  4. 在系统设置里撤销「所有文件访问」，再回到 app，自动回到 VaultSetup，并显示「vault 不可用」。
  5. 从 Home 点「Change vault」，选一个新文件夹并确认，回到 Home。

### 未证实

- `repeatOnLifecycle(STARTED)` 每次回到前台都会刷新 status，并对 vault 目录做一次文件系统检查。这次检查的耗时没有测量。

---

## 第 7 步：core/note 与 core/index

本步把 `domain/model`（除 Vault.kt）、`domain/wiki`、`data/note`、`data/folder`、`data/index` 迁到 `core/model`、`core/note`、`core/index`。路径都相对 `app/src/main/java/com/example/looma/`。

### 设计决定

#### 依赖方向

```
core/index  ->  core/note  ->  core/vault, core/model
core/index  ->  core/model
```

core/note 不 import core/index。core/note 只认识一个由它自己定义的接口 `NoteIndexPort`，core/index 实现它，app 层装配。

#### 索引保持同步更新

结论：索引仍在写锁内同步更新。core/note 在 `VaultWriteCoordinator.write` 的 block 里调用 `NoteIndexPort.apply(change)`，返回后才释放锁并把结果交给调用方。

`main` 里依赖"写完立即能从索引读到"的调用方：

| 调用方 | 写入 | 紧接着读 | 异步时会出现的问题 |
|---|---|---|---|
| `NoteViewModel.persistOnce` (feature/note/NoteViewModel.kt:554-574) | `saveNote` | `refreshWiki()` -> `wikiContext(id)` | 刚输入的 `[[X]]` 解析不到，链接面板和点击跳转用旧链接 |
| `NoteViewModel` 改名 (:308) | `renameNote` | `RenameOutcome` 后再 `refreshWiki` | 反链显示旧路径 |
| `HomeViewModel.createNote` (:296) | `createNote` | `refresh().join()` -> `listNotes` | 扫描能兜底，但新文件会被重读一次 |
| `VaultEvidence` / agent tools 的 `evidenceNotes` (NoteRepository.kt:83-91) | `CreateNoteTool` -> `createWithContent` | 5 秒内的 `ListNotesTool` | 缓存靠 `index.version` 失效。版本没涨就会返回不含新笔记的旧列表 |
| `TrashViewModel.restore` (:50) | `restoreNote` | `onFinished(restored)` 打开笔记 | 打开的笔记没有反链 |
| `VaultRelocation.canSkipReferrer` (VaultRelocation.kt:393) | 上一次写入 | 下一次重定位读 `index.load` | 只会失去跳过优化，不出错 |

事件加 await 的方案需要在前五处都加"等索引版本到 N"。写法更多，结果和同步一样。所以选同步。同步失败不影响已写入的文件：`IndexStore.apply` 吞掉异常并在锁内重扫（与 `NoteIndexUpdater.apply` 现有行为一致）。

#### `changes` 流放在 core/index，不放在 core/note

架构规则 写了 core/note 对外发出 `changes: Flow<NoteChange>`。分析后建议改为 core/index 发出 `changes: SharedFlow<IndexChange>`，core/note 不对外暴露流。原因：

- `main` 里所有订阅者要的都是"索引变化"，不是"文件变化"。`HomeViewModel` 订阅 `noteIndexChanges`，要的是已算好 snippet/cover 的列表项和索引版本号。语义索引的 `filesChanged`、`recordChanges` 要的是 `IndexDelta`。
- 外部改动（用户在别的 app 改了文件）只有索引扫描能发现。扫描产生的变化也要通知 home 和语义索引（`VaultIndexer` 已经把扫描 delta 交给 `onChanged`）。若流在 core/note，扫描结果就发不出来。
- 没有调用方需要绕过索引的原始笔记事件。按第 8 条，没有读者的流不该存在。

`NoteChange` 仍然存在，它是 core/note 交给 `NoteIndexPort.apply` 的参数类型。

#### 破除循环的总表

| 循环 | 办法 |
|---|---|
| note -> index：`FileFingerprint`、`fingerprint()` | 移到 core/note（`NoteChange.kt`）。index 依赖 note，方向向下 |
| note -> index：`IndexDelta`、`IndexedNote`、`toIndexedNote`、`indexedNote` | 删除这些在 note 中的用法。note 只构造 `NoteChange`，由 index 自己解析成 `IndexedNote` |
| note -> index：`NoteIndexUpdater`、`NoteIndex` | note 只依赖 `NoteIndexPort` 接口（定义在 core/note） |
| note -> index：`VaultRelocation(indexedNotes: Map<String, IndexedNote>)` | 改为 `linkHints: Map<NotePath, LinkHint>`，由 `NoteIndexPort.linkHints` 提供 |
| note -> index：`SearchSignature`（`record`、`reindex`、`search`、`LexicalReader`） | `search`/`LexicalReader` 整体移到 feature/search。core/index 不再存签名，见下文 |
| index -> note internals：`MarkdownParser`、`readMarkdown`、`VaultFileOps`、`SavedNote`、`markdownSnippetOf`、`resolveCover`、`MarkdownLink`、`MarkdownMetadata` | 索引专用解析（`parseForIndex`、snippet、cover、`MarkdownLink`）移到 core/index。文件遍历和稳定读取由 core/note 的公开类 `NoteFiles` 提供 |
| note -> sync：`NoteRepository : SyncNoteAccess` | 删除 `SyncNoteAccess`。sync 直接调用 `NoteStore.recoverPending` 和 `NoteStore.applyExternalChanges`（feature -> core，向下） |
| index 库里放 search/sync/assistant 表 | `looma_index.db` 只留 `indexed_note`、`note_tag`、`note_link`。`search_history` 去 `looma_search.db`，`sync_*` 去 `looma_sync.db`，`ask_*` 去 `looma_agent.db`，`note_search_signature` 去 search（或删除） |
| image -> note：`writeBytesAtomically`、`invalidateAttachmentIndex`、`resolveImageSource`、`encodeWikiImagePath`、`hasOtherAttachmentNamed`；image 直接用 `VaultWriteCoordinator` | 附件解析放 core/note 的公开 `VaultAttachments`。附件写入改为 `NoteStore.writeAttachment`，锁和失效由 core/note 负责 |
| sync -> note：`VaultFileOps(root).trash(file)`、`invalidateAttachmentIndex` | `VaultTrash.moveToTrash(root, file)` 与 `VaultAttachments.invalidate(root)` 公开，约定调用方已持有写锁 |
| 语义索引 <- `RoomNoteIndex(beforeCommit)` 和 `NoteRepository(onFilesChanged, onVaultScanned)` 构造回调 | core/index 定义 `IndexCommitListener`（提交前，同步，保证崩溃时 pending 标记不丢）。其余改为订阅 `NoteIndex.changes` 的 `Updated` 与 `Scanned` |

#### 搜索签名的归属

`SearchSignature` 依赖 `domain/search` 的 `plainText`、`hasInlineSyntax`、`MAX_MARKDOWN_CONTEXT_CHARS`。这些函数属于 search。core 不能 import feature。

选定方案：签名由 feature/search 自己维护。search 在自己读文件时计算签名，按 `(vaultId, path, FileFingerprint)` 存入 `looma_search.db`（或只保留现有的内存 LRU `verifiedSignatures`）。命中条件是文件当前 fingerprint 等于存储的 fingerprint。core/note 公开 `FileFingerprint` 和 `NoteFiles.file(...)`，search 用它们比较。VaultIndexer 里 `pathsNeedingSearchSignature` 触发的重读一并删除。

代价：新装或清缓存后的第一次关键字搜索要把候选笔记全读一遍。`main` 对缺签名的笔记也是这样读。

备选：把 `plainText`、`hasInlineSyntax` 移到 `:markdown-core`，`SearchSignature` 放 core/index，签名表留在 `looma_index.db`。扫描时顺带算签名，冷启动更快，但 core/index 带着一个只有 search 用的表。由 search 区域的分析决定，本节按选定方案写。

#### VaultWriteCoordinator 在 core/note 中的用法

`core/vault/VaultWriteCoordinator` 按 `VaultId` 给每个 vault 一把 `Mutex`，block 在 `Dispatchers.IO + NonCancellable` 中运行。core/note 只在一个私有函数里用它：

```kotlin
private suspend fun <T> write(expected: VaultId?, block: suspend (Vault, NoteFileStore) -> T): T {
    val vault = currentVault(expected)
    return VaultWriteCoordinator.write(vault) {
        recover(vault, retryStalled = false)
        block(vault, NoteFileStore(vault))
    }
}
```

每个写方法在 block 末尾调用 `index.apply(NoteChange(...))`。`recover` 产生的变化也走 `index.apply`。

约束：

- Mutex 不可重入。`NoteIndexPort.apply`、`linkHints` 的实现不能回调 `NoteStore` 的任何写方法，否则死锁。它们可以调用 `NoteFiles`（不加锁）。
- `NoteIndex.list` 先调 `notes.recoverPending(vault)`（内部加锁），再在锁外扫描。扫描用 `applyIfVersion` 做乐观并发，和 `main` 一致。
- imagebed 不再直接用 `VaultWriteCoordinator`，改用 `NoteStore.writeAttachment`。
- sync 继续直接用 `VaultWriteCoordinator` 写自己的文件（feature -> core/vault，方向合法）。在锁内它只能调 `VaultTrash`、`VaultAttachments` 这两个不加锁的工具，不能调 `NoteStore`。
- `main` 的协调器按规范路径加锁，已迁移版本按 `VaultId` 加锁。新 `VaultRepository` 每个规范路径对应一个 id，两者等价。

### 目标目录

```
core/model/
  Vault.kt                已迁移
  NoteId.kt               NotePath, NoteId, FolderPath, removeMarkdownSuffix
  NoteRevision.kt         NoteRevision
  ImageSource.kt          ImageSize, ImageSource, ImageContext, splitImageSize（跨区域，见末尾）
  wiki/WikiGraph.kt       WikiGraph, WikiContext, WikiNote, Backlink, normalizeWikiName, wikiPathOf, wikiNameOf
  wiki/LocalNoteLink.kt
core/note/
  NoteStore.kt            对外入口（替代 NoteRepository、FolderRepository）
  NoteFiles.kt            不加锁的只读文件访问（遍历、稳定读取、路径校验）
  NoteChange.kt           NoteChange, ChangedNote, WrittenContent, FileFingerprint, LinkHint, NoteIndexPort
  NoteModels.kt           Note, NoteDocument, NoteWriteMode, NoteProperties, TrashedNote, StalledRelocation,
                          VaultFolder, RenameOutcome, TrashBulkOutcome, ConflictCopy, FolderDeleteOutcome
  NoteErrors.kt           VaultFileFailure, VaultFileException, NoteChangedExternallyException,
                          NoteBackupFailedException, NoteTooLargeException, UnsupportedNoteEncoding,
                          RelocationStalledException
  NoteText.kt             标题、摘要、复选框计数、NoteTextStats
  VaultAttachments.kt     原 ImageReference.kt
  VaultTrash.kt           供 sync 在锁内调用的回收站移动
  internal: NoteFileStore.kt, VaultFileOps.kt, VaultRelocation.kt, MarkdownFileIO.kt
core/index/
  NoteIndex.kt            对外入口：list, listCached, wikiContext, changes
  IndexModels.kt          NoteEntry, NoteListing, IndexChange, IndexCommitListener
  IndexStore.kt           原 RoomNoteIndex + NoteIndexUpdater，实现 NoteIndexPort
  VaultIndexer.kt         原 VaultIndexer + ScanPlan
  NoteIndexing.kt         parseForIndex、snippet、cover、IndexedNote、MarkdownLink
  WikiIndexSnapshot.kt
  db/IndexDatabase.kt, db/IndexDao.kt, db/IndexEntities.kt
```

单一 Gradle 模块里 `internal` 不隔离包。core/note 内部类型只能靠约定不被 feature 使用。

### 逐文件

#### domain/model/Folder.kt

- **来源 -> 目标**：拆分。`FolderPath` -> `core/model/NoteId.kt`。`VaultFolder` -> `core/note/NoteModels.kt`。
- **用途**：`FolderPath` 是 vault 内文件夹的相对路径，`Root` 为空串。`VaultFolder` 是文件夹操作和扫描返回的文件夹描述。
- **依赖**：`VaultId`。
- **使用方**：`FolderPath`：data/assistant tools、feature/home、data/note、data/index。`VaultFolder`：feature/home、NoteRepository、VaultIndexer。
- **是否有必要存在**：有。`FolderPath` 给多处使用的概念命名。
- **问题与改法**：`VaultFolder.name` 可由 `path` 推导（`substringAfterLast('/')`），两处构造都这样算。改为计算属性，减少构造参数。
- **关键代码**：

```kotlin
data class VaultFolder(val vaultId: VaultId, val path: FolderPath) {
    val name: String get() = path.relativePath.substringAfterLast('/')
}
```

#### domain/model/Note.kt

- **来源 -> 目标**：拆分。`NotePath`、`NoteId`、`removeMarkdownSuffix` -> `core/model/NoteId.kt`。`Note` -> `core/note/NoteModels.kt`。`NoteSummary` 并入 `core/index` 的 `NoteEntry`。
- **用途**：`NoteId` = vault id + 相对路径，是全 app 的笔记标识。`Note` 是读出的一篇笔记（标题、正文、修改时间、标签、revision）。`NoteSummary` 是列表元数据。
- **依赖**：`VaultId`、`NoteRevision`。
- **使用方**：`NoteId`/`NotePath`：几乎所有区域（assistant、search、sync、image、home、note、trash、navigation）。`Note`：assistant tools、ask、note。`NoteSummary`：home、VaultEvidence、tools（都经 `NoteListEntry.summary`）。
- **是否有必要存在**：`NoteId`/`NotePath`/`Note` 有。`NoteSummary` 只被 `NoteListEntry` 包一层，删除并入。
- **问题与改法**：
  - `Note.revision` 默认值从 `content` 的 UTF-8 计算，与文件原始字节的 revision 可能不同（非 UTF-8 文件）。所有构造点都显式传值。删掉默认值，防止误用。
  - `NoteSummary` + `NoteListEntry` 两层合成一个 `NoteEntry`。调用方 `it.summary.id` 改为 `it.id`。
- **关键代码**：

```kotlin
@JvmInline value class NotePath(val relativePath: String)
data class NoteId(val vaultId: VaultId, val path: NotePath)
fun String.removeMarkdownSuffix(): String

data class Note(
    val id: NoteId,
    val title: String,
    val content: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val revision: NoteRevision,
)
```

#### domain/model/NoteProperties.kt

- **来源 -> 目标**：`core/note/NoteModels.kt`（`NoteProperties`）与 `core/note/NoteText.kt`（`NoteTextStats`）。
- **用途**：属性对话框用的统计：大小、修改时间、字数（CJK 每字算一词）、字符数、复选框完成数。
- **依赖**：`NotePath`。
- **使用方**：`NoteRepository.properties`；feature/home 的属性对话框（HomeViewModel.kt:362、HomeDialogs）。
- **是否有必要存在**：有。
- **问题与改法**：`NoteTextStats` 只被 `properties` 用。放进 `NoteText.kt` 设为 `internal`。
- **关键代码**：无签名变化。

#### domain/model/NoteRevision.kt

- **来源 -> 目标**：拆分。`NoteRevision` -> `core/model/NoteRevision.kt`。`NoteWriteMode` -> `core/note/NoteModels.kt`。
- **用途**：`NoteRevision` 是文件原始字节的 SHA-256，用于乐观并发。`NoteWriteMode` 指定保存时校验（Checked）或备份后覆盖（Overwrite）。
- **依赖**：无。
- **使用方**：`NoteRevision`：domain/search、data/search、data/assistant、feature/note。`NoteWriteMode`：feature/note、NoteFileStore。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### domain/model/StalledRelocation.kt

- **来源 -> 目标**：`core/note/NoteModels.kt`。
- **用途**：一条无法自动完成的重定位日志（journal id、源、目标），home 显示提示，sync 拒绝同步。
- **依赖**：无。
- **使用方**：NoteRepository、VaultRelocation、feature/home、data/sync。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### domain/model/TrashedNote.kt

- **来源 -> 目标**：`core/note/NoteModels.kt`。
- **用途**：回收站中的一条记录，含原路径、删除时间、标题和摘要。
- **依赖**：`NotePath`。
- **使用方**：NoteFileStore、feature/trash。
- **是否有必要存在**：有。
- **问题与改法**：`title`、`excerpt` 的空串默认值只为 `deleteNote` 返回时省参数。保留。
- **关键代码**：无。

#### domain/wiki/LocalNoteLink.kt

- **来源 -> 目标**：`core/model/wiki/LocalNoteLink.kt`。
- **用途**：解析和生成标准 Markdown 本地笔记链接（`[x](../a%20b.md)`）。负责 URL 解码、拒绝绝对路径和越界。
- **依赖**：`NotePath`。
- **使用方**：WikiGraph（`WikiContext.localNote`）、MarkdownParser（`parseForIndex`）、VaultRelocation。
- **是否有必要存在**：有。
- **问题与改法**：`fromRoot` 无调用方，删除。
- **关键代码**：无。

#### domain/wiki/WikiGraph.kt

- **来源 -> 目标**：`core/model/wiki/WikiGraph.kt`。
- **用途**：按 Obsidian 规则把 `[[target]]` 解析成 `NoteId`（全路径优先，再按文件名，同目录优先）。计算反链和 `WikiContext`（当前笔记的可解析目标、反链、可链接笔记列表）。
- **依赖**：`NoteId`、`NotePath`、`removeMarkdownSuffix`、`LocalNoteLink`。
- **使用方**：WikiIndexSnapshot、VaultRelocation（`resolve`）、ui/markdown（`WikiContext`）、feature/note（`WikiContext`、`WikiNote`、`Backlink`、`wikiNameOf`、`wikiPathOf`）、VaultEvidence（`wikiPathOf`）、NoteLinksTool（`Backlink`）。
- **是否有必要存在**：有。它被 core/note（重定位）、core/index、core/ui/markdown 三方使用，所以放 core/model 而不是 core/index。
- **问题与改法**：
  - `retargetAfterRename` 无调用方，删除。
  - `normalizeWikiName` 只在本文件用，改为 `private`。
  - `WikiGraph.referrersOf` 无外部调用方（重定位自己扫描）。删除。
- **关键代码**：签名不变。

#### data/note/MarkdownFileIO.kt

- **来源 -> 目标**：`core/note/MarkdownFileIO.kt`，内部。`writeBytesAtomically` 通过 `NoteStore.writeAttachment` 间接对外。
- **用途**：有界读取（单篇上限 2 MiB）、流式有界 reader、原子写入（临时文件 + fsync + ATOMIC_MOVE），返回写后 fingerprint。
- **依赖**：`FileFingerprint`、`fingerprint()`（当前在 data/index）。
- **使用方**：NoteFileStore、NoteRepository（`openMarkdownReader`、`readMarkdown`、`MAX_MARKDOWN_BYTES`）、VaultRelocation、VaultIndexer（`readMarkdown`）、ImageUploader（`writeBytesAtomically`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 反向依赖 `data.index.FileFingerprint`。`FileFingerprint` 移到 core/note 后消失。
  - `writeMarkdown` 无调用方，删除。
  - VaultIndexer 对 `readMarkdown` 的直接调用改为 `NoteFiles.readStable`。
  - `openMarkdownReader` 只被关键字搜索用。通过 `NoteFiles.openReader` 公开给 search。
- **关键代码**：

```kotlin
const val MAX_MARKDOWN_BYTES: Long = 2L * 1024 * 1024
internal fun writeBytesAtomically(file: File, bytes: ByteArray, beforeReplace: () -> Unit = {}): FileFingerprint
```

#### data/note/MarkdownParser.kt

- **来源 -> 目标**：拆分到 `core/note/NoteText.kt`（标题、摘要、复选框计数）和 `core/index/NoteIndexing.kt`（`parseForIndex`、`MarkdownLink`）。`MarkdownMetadata` 删除。
- **用途**：从 Markdown 提取标题（首个代码块外的 `# `）、卡片摘要、标签、复选框、wiki 链接和本地链接、图片引用。
- **依赖**：`:markdown-core` 的 `MarkdownIndex`、`forEachLineRange`；`LocalNoteLink`。
- **使用方**：`title`：`MarkdownParser.note`（readNote/openNote）。`parse`：`properties`（只用复选框）、回收站列表（只用标题和摘要）。`parseForIndex`：record、reindex、VaultIndexer、relocate 返回值。
- **是否有必要存在**：拆分后两部分都有。`MarkdownMetadata` 是两个用途共用的一个大结构，每个调用方只用其中一两个字段。删除。
- **问题与改法**：
  - `tags(text)` 无调用方，删除。
  - `firstImageReference` 无读者，删除。
  - `MarkdownChecklistItem.text` 无读者。`properties` 只要完成数和总数。改为 `NoteText.checkboxCounts(text): Pair<Int, Int>`，保留"任务文本为空的不计"这条过滤，结果与现状相同。
  - `MarkdownLink.embedded` 存进库后从未被逻辑读取（WikiIndexSnapshot 和 canSkipReferrer 只读 `target`）。core/index 的 `note_link` 删 `embedded` 列，`MarkdownLink` 删除，links 用 `List<String>`。
  - `parse()` 里对 `doc.links` 的计算在两个调用方都没用，随 `MarkdownMetadata` 一起删除。
- **关键代码**：

```kotlin
internal object NoteText {
    fun title(text: String, fallback: String, ast: MarkdownAstMetadata = MarkdownIndex.extractMetadata(text)): String
    fun excerpt(text: String): String
    fun checkboxCounts(text: String): CheckboxCounts
}
internal data class CheckboxCounts(val done: Int, val total: Int)

// core/index/NoteIndexing.kt
internal data class IndexFields(val title: String, val tags: Set<String>, val links: List<String>, val imageReferences: List<String>)
internal fun indexFields(text: String, fallbackTitle: String, path: NotePath): IndexFields
```

`NoteText.title` 要被 core/index 用来算列表标题，所以它是 core/note 对 core/index 开放的函数（同模块，`internal` 即可）。

#### data/note/MarkdownSnippet.kt

- **来源 -> 目标**：`core/index/NoteIndexing.kt`。
- **用途**：生成首页卡片的 Markdown 预览：去 frontmatter、去和标题相同的首行 `# `、去行内标签，截到 600 字符。
- **依赖**：`:markdown-core` 的 `MarkdownIndex`、`findInlineTags`、`frontmatterEnd`。
- **使用方**：`indexedNote`（data/index/NoteIndex.kt）。
- **是否有必要存在**：有。它是索引的派生字段，只有索引用。
- **问题与改法**：放在 data/note 却只被 index 用，是 index -> note 依赖的来源之一。移入 core/index 后消失。`CARD_MARKDOWN_CHARS` 改 `private`。
- **关键代码**：无签名变化。

#### data/note/NoteCover.kt

- **来源 -> 目标**：`core/index/NoteIndexing.kt`。
- **用途**：从笔记的图片引用里找第一个能解析到本地文件的，作为卡片封面路径。
- **依赖**：`resolveImageSource`、`ImageSource`。
- **使用方**：`indexedNote`。
- **是否有必要存在**：一个三行函数，只有一个调用方。并入 `indexedNote` 的实现。
- **问题与改法**：`resolveCover(root, noteFile, reference: String?)` 重载无调用方，删除。改用 `VaultAttachments.resolve`。
- **关键代码**：无。

#### data/note/ImageReference.kt

- **来源 -> 目标**：`core/note/VaultAttachments.kt`。
- **用途**：把笔记里的图片引用（`![[a.png|300]]`、相对路径、https）解析成本地文件或远程 URL。本地解析会拒绝越界、隐藏目录和非图片扩展名，找不到时按文件名在 vault 里查（30 秒缓存的附件索引）。还提供 wiki 图片路径转义和"是否有同名附件"判断。
- **依赖**：`ImageSource`、`splitImageSize`（domain/markdown/ImageSource.kt）。
- **使用方**：`resolveImageSource`：NoteScreen（渲染）、ImageUploader、NoteCover、VaultRelocation。`invalidateAttachmentIndex`：ImageUploader、SyncEngine。`encodeWikiImagePath`、`hasOtherAttachmentNamed`：ImageUploader。
- **是否有必要存在**：有。它是 vault 文件层面的解析，四个区域在用。
- **问题与改法**：
  - 顶层 `internal fun` 和全局可变 `attachmentIndexes` 被 image、sync、note UI 直接调用。收到一个公开的 `object VaultAttachments`，对外命名清楚。全局缓存保持 object 内私有。
  - feature/note 的 `NoteScreen` 直接调 `resolveImageSource`。可以继续调 `VaultAttachments.resolve`（feature -> core）。
- **关键代码**：

```kotlin
object VaultAttachments {
    fun resolve(vaultRoot: String, noteFile: String, reference: String?, refresh: Boolean = false): ImageSource?
    fun invalidate(vaultRoot: File)
    fun hasOtherNamed(vaultRoot: File, target: File, refresh: Boolean = false): Boolean
    fun encodeWikiPath(path: String): String
}
```

#### data/note/VaultFileOps.kt

- **来源 -> 目标**：`core/note/VaultFileOps.kt`（内部）。`VaultFileFailure`、`VaultFileException` -> `core/note/NoteErrors.kt`。目录遍历部分并入 `NoteFiles`。`trash(file)` 通过 `VaultTrash` 公开。
- **用途**：vault 内路径校验（禁止 `..`、反斜杠、越界、隐藏段），文件名校验（72 字符、禁用字符），新建笔记文件名去重，计算重命名/移动目标，回收站（`.looma/trash/<uuid>.md` + `.properties` 元数据）的写入、列出、恢复、彻底删除，文件夹删除。
- **依赖**：`FolderPath`、`NotePath`、`removeMarkdownSuffix`。
- **使用方**：NoteFileStore、NoteRepository、VaultRelocation、VaultIndexer（`rootDir`、`isInside`）、SyncLocalStore（`trash`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 死代码：`rename`、`renameFolder`、`moveFolder`、`move`、`deleteFolder`、`restore(trashId: String)` 无调用方（重定位只用 `*Destination`）。删除。
  - SyncLocalStore 为 trash 一个文件新建 `VaultFileOps`。改用 `VaultTrash.moveToTrash(root, file)`。
  - VaultIndexer 用 `isInside` 自己遍历目录。遍历移到 `NoteFiles.scan`，VaultIndexer 不再接触 `VaultFileOps`。
- **关键代码**：

```kotlin
enum class VaultFileFailure { INVALID_PATH, INVALID_NAME, NAME_TAKEN, NOT_FOUND, ALREADY_EXISTS, RESTORE_CONFLICT, IO }
class VaultFileException(val failure: VaultFileFailure, cause: Throwable? = null) : IOException(failure.name, cause)

object VaultTrash {
    fun moveToTrash(vaultRoot: File, file: File): TrashedNote
}
```

#### data/note/NoteFileStore.kt

- **来源 -> 目标**：`core/note/NoteFileStore.kt`（内部）。异常类移到 `NoteErrors.kt`。`StoredMarkdown` 的公开部分变成 `NoteDocument`。`ConflictCopy` 进 `NoteModels.kt`。
- **用途**：单个 vault 的笔记文件操作。读（可要求严格 UTF-8），新建（空文件或先写临时文件再落位），保存时按 revision 校验，Overwrite 前把旧字节备份到 `.looma/conflicts/`，写冲突副本 `<name> (conflicted copy yyyy-MM-dd HHmmss).md`，删除到回收站，回收站列出/恢复/彻底删除和批量版本。
- **依赖**：`FileFingerprint`、`fingerprint()`（data/index）、`ImageContext`、`MarkdownParser`、`VaultFileOps`、MarkdownFileIO、domain/model。
- **使用方**：NoteRepository（全部方法）、`NoteRepository.LexicalReader`。外部经 NoteRepository 间接使用：`StoredMarkdown` 被 VaultEvidence、SemanticSearchRepository、NoteViewModel（`editorDocument`）用；异常被 home、note、search、assistant 捕获。
- **是否有必要存在**：有。
- **问题与改法**：
  - 反向依赖 `data.index.FileFingerprint` 消失。
  - `StoredMarkdown` 暴露了 `root`、`file`、`fingerprint` 给 feature 和 search。外部只用 `content`、`revision`、`id`、`modifiedAt`。拆成公开的 `NoteDocument` 和内部的 `StoredMarkdown`。
  - `REVISION_PATTERN` 无读者，删除。
  - `readConflictCopy` 手写 SHA-256 hex，与 `NoteRevision.of` 重复。改为流式计算后复用同一个 hex 函数（在 `NoteRevision` 加 `fun of(input: InputStream)`）。
  - 每个方法里 `currentVault(expected)` 再做一次 vault id 检查，与 `NoteStore.read/write` 的检查重复。保留一处（NoteStore），NoteFileStore 只校验 `id.vaultId == vault.id`。
  - 回收站列表对每条记录 new 一个 `MarkdownParser`。改用 `NoteText`。
- **关键代码**：

```kotlin
data class NoteDocument(val id: NoteId, val content: String, val revision: NoteRevision, val modifiedAt: Instant)
data class ConflictCopy(val id: NoteId, val revision: NoteRevision)

class NoteChangedExternallyException(val actualRevision: NoteRevision) : IOException()
class NoteBackupFailedException(cause: IOException) : IOException(cause)
class NoteTooLargeException(name: String, val maxBytes: Long) : IOException()
class UnsupportedNoteEncoding(val preview: String) : IOException()
```

#### data/note/SavedNote.kt

- **来源 -> 目标**：删除。
- **用途**：把 `StoredMarkdown` 和 `MarkdownMetadata` 绑在一起，再转成 `Note` 或 `IndexedNote`。
- **依赖**：`Note`、`MarkdownParser`、`MarkdownIndex`。
- **使用方**：NoteRepository（`record`、`relocate`、`properties`、`readNote`）、data/index（`toIndexedNote`）。
- **是否有必要存在**：没有。它是 note 与 index 共用的中间结构，造成 index -> note 依赖。删除后 note 侧直接 `StoredMarkdown.toNote()`，index 侧从 `NoteChange` 自己解析。
- **问题与改法**：`toNote` 移到 NoteStore 私有扩展。`indexSavedNote(...).toNote()`（relocate 返回值）只需要标题和标签，改为 `NoteText.title` + `MarkdownIndex.extractMetadata(...).tags`，不再走 `parseForIndex`。
- **关键代码**：无。

#### data/note/NoteListResult.kt

- **来源 -> 目标**：`core/index/IndexModels.kt`，改名 `NoteListing`，`NoteListEntry` 与 `NoteSummary` 合并为 `NoteEntry`。
- **用途**：一次列表的结果：vault、条目、文件夹、无法读取数、卡住的重定位、是否完整、索引版本。
- **依赖**：domain/model。
- **使用方**：HomeViewModel、VaultEvidence、agent tools（VaultToolSupport、ListNotesTool、KeywordSearchTool、SemanticSearchTool）、VaultPassageRetriever、SemanticSearchRepository。
- **是否有必要存在**：有。
- **问题与改法**：放在 data/note 但由索引扫描产出。移到 core/index。
- **关键代码**：

```kotlin
data class NoteEntry(
    val id: NoteId,
    val title: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val coverPath: String?,
    val markdownSnippet: String,
)

data class NoteListing(
    val vault: Vault,
    val items: List<NoteEntry>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val stalledRelocation: StalledRelocation?,
    val complete: Boolean,
    val version: Long?,
)
```

#### data/note/RenameOutcome.kt、TrashBulkOutcome.kt、RelocationStalledException.kt

- **来源 -> 目标**：前两个进 `core/note/NoteModels.kt`，异常进 `core/note/NoteErrors.kt`。
- **用途**：改名结果（新 Note、改写成功和失败的链接数）；批量回收站操作的成功/失败数；重定位卡住时抛出的异常，携带 `StalledRelocation`。
- **依赖**：`Note`、`StalledRelocation`。
- **使用方**：feature/note（改名提示）、feature/home、feature/trash（含 TrashScreen）。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### data/note/VaultRelocation.kt

- **来源 -> 目标**：`core/note/VaultRelocation.kt`（内部）。
- **用途**：笔记与文件夹的改名和移动，同时改写所有引用它们的 wiki 链接、本地链接和图片路径。先在 `.looma/operations/` 写日志（intent、每个改写文件的 before/after），再执行。崩溃后 `recoverPending()` 重放或回滚。无法判断的状态变成 `StalledRelocation`，`abandon` 后移到 `.looma/abandoned-operations/`。
- **依赖**：`FileFingerprint`、`IndexedNote`、`fingerprint()`（data/index）；`MarkdownIndex`、`WikiLinks`（:markdown-core）；`WikiGraph`、`WikiNote`、`LocalNoteLink`；`resolveImageSource`；`VaultFileOps`；MarkdownFileIO。
- **使用方**：NoteRepository。
- **是否有必要存在**：有。
- **问题与改法**：
  - 反向依赖 `IndexedNote`：构造参数 `indexedNotes: Map<String, IndexedNote>` 只用于 `canSkipReferrer` 判断"这篇笔记自上次索引后没变，且它的链接都不指向被移动的笔记，可以不读"。它只读 `fingerprint`、`coverPath != null`、`links[].target`。换成 core/note 定义的 `LinkHint`，由 `NoteIndexPort.linkHints` 提供。索引陈旧时 fingerprint 不等，退化成读文件，结果正确。
  - `moveNoteToOriginalPath` 只被 NoteRepository 的同名方法调用，后者无调用方。一起删除。
  - 文件过大（47 KB），但逻辑是一个整体（日志格式、校验、重放）。本步不拆，避免改动风险。
- **关键代码**：

```kotlin
internal class VaultRelocation(
    private val vault: Vault,
    private val linkHints: Map<NotePath, LinkHint> = emptyMap(),
)
```

#### data/note/NoteRepository.kt

- **来源 -> 目标**：拆分。文件读写、文件夹、回收站、重定位、附件写入 -> `core/note/NoteStore.kt`。`listNotes`、`evidenceNotes`、`wikiContext` -> `core/index/NoteIndex.kt`。`search`、`LexicalReader`、`verifiedSignatures`、`signatureStamp`、`searchCandidateOnDisk` -> feature/search（由 search 区域写）。`NoteIndexChange` -> `core/index` 的 `IndexChange.Updated`。
- **用途**：笔记、文件夹、回收站的唯一入口。每次写都取 vault 写锁并先恢复未完成的重定位，写后同步更新索引并通知语义索引。同时兼做列表、关键字搜索和 wiki 上下文的读取门面。
- **依赖**：data/index（`FileFingerprint`、`IndexDelta`、`IndexedNote`、`NoteIndex`、`NoteIndexUpdater`、`SearchSignature`、`fingerprint`、`indexedNote`、`toIndexedNote`），data/sync（`SyncNoteAccess`），data/vault，domain/search（`NoteSearchMatch`、`SearchableNote`、`searchNote`），domain/wiki，domain/markdown（`ImageContext`）。
- **使用方**（按方法，搜索整个 main）：

| 方法 | 调用方 | 新位置 |
|---|---|---|
| `listNotes(expected, force)` | HomeViewModel:95，SemanticSearchRepository:163 | `NoteIndex.list` |
| `evidenceNotes(vault)` | VaultEvidence:85，VaultPassageRetriever:24，VaultToolSupport:36/40，KeywordSearchTool、ListNotesTool、SemanticSearchTool | `NoteIndex.listCached` |
| `noteIndexChanges` | HomeViewModel:62 | `NoteIndex.changes` |
| `wikiContext(id)` | NoteViewModel:222，VaultEvidence:265/553，VaultToolSupport:48 | `NoteIndex.wikiContext` |
| `search(candidates, query)` | HomeSearchController:188，VaultPassageRetriever:60，VaultToolSupport:45 | feature/search |
| `lexicalReader(vault)` | VaultEvidence:133/466 | feature/search |
| `readNote(id)` | VaultToolSupport:34（ReadNoteTool、NoteLinksTool） | `NoteStore.read` |
| `editorDocument(id, recover)` | NoteViewModel:123/193/410 | `NoteStore.document(id, recover = ...)` |
| `readSearchSource(id, root, utf8)` | VaultEvidence:214，SemanticSearchRepository:414/448 | `NoteStore.document(id, requireUtf8 = ...)` |
| `imageContext(id)` | NoteViewModel:152/200/310 | `NoteStore.imageContext` |
| `createNote(title, folder)` | HomeViewModel:296 | `NoteStore.create` |
| `createWithContent(vault, title, content, folder)` | AskViewModel:157，VaultToolSupport:51（CreateNoteTool） | `NoteStore.create` |
| `saveNote(id, content, mode)` | NoteViewModel:554 | `NoteStore.save` |
| `saveConflictCopy` / `discardConflictCopy` | NoteViewModel:582 / :561 | 同名 |
| `discardNote(id, revision)` | NoteViewModel:593 | 同名 |
| `renameNote(id, name)` | HomeViewModel:387/583，NoteViewModel:308 | 同名 |
| `relocateNotes(ids, target)` | HomeViewModel:485 | `moveNotes` |
| `restoreLocations(originals)` | HomeViewModel:588 | 同名 |
| `deleteNote(id)` | HomeViewModel:534，TrashViewModel:68 | `trash(id)` |
| `listTrashedNotes()` | TrashViewModel:32 | `trashed()` |
| `restoreNote(trashId)` | TrashViewModel:50 | 并入 `restoreTrashed` |
| `restoreTrashedNotes(ids, vaultId)` | HomeViewModel:578，TrashViewModel:107 | `restoreTrashed` |
| `deleteTrashedNote(trashId)` | TrashViewModel:87 | 并入 `deleteTrashed` |
| `deleteTrashedNotes(ids)` | TrashViewModel:126 | `deleteTrashed` |
| `properties(id)` | HomeViewModel:362 | 同名 |
| `createFolder` / `renameFolder` / `moveFolder` | 经 FolderRepository：HomeViewModel:399/443/508/593/598 | 同名 |
| `folderNotePaths` / `deleteFolderWithOutcome` / `deleteEmptyFolder` | 经 FolderRepository：HomeViewModel:425/455/603 | `folderNotePaths` / `trashFolder` / `deleteEmptyFolder` |
| `abandonStalledRelocation(journalId)` | HomeViewModel:233 | 同名 |
| `prepareForSync(vault)` | SyncEngine:313（经 `SyncNoteAccess`） | `recoverPending` |
| `applyExternalNoteChanges(vault, changed, removed)` | SyncEngine:241（经 `SyncNoteAccess`） | `applyExternalChanges` |
| `openNote`、`reloadNote`、`moveNote`、`moveNoteToOriginalPath` | 无 | 删除 |

- **是否有必要存在**：拆分后的 `NoteStore` 有。它加了锁、恢复、并发校验、索引通知这些行为。
- **问题与改法**：
  - 一个类同时是写入口、列表门面、搜索引擎、wiki 门面，并实现 sync 的接口。按上表拆开。
  - `implements SyncNoteAccess` 是 note -> sync 的反向依赖。删除接口，sync 直接依赖 `NoteStore`。
  - 构造参数 `onFilesChanged`、`onVaultScanned` 和 `RoomNoteIndex(beforeCommit)` 把语义索引的三个钩子塞进 note。改为 core/index 的 `IndexCommitListener` 加 `changes` 流。
  - `listNotes(expected)` 里 `expected == null` 才触发 `onVaultScanned`，这是隐式约定（防止语义索引自己调 listNotes 时递归）。新接口写成显式参数 `announce`。
  - 单条和批量的回收站方法各一套（`restoreNote`/`restoreTrashedNotes`、`deleteTrashedNote`/`deleteTrashedNotes`）。合并成批量版本，单条调用传一元素列表。`TrashViewModel.restore` 需要恢复后的 `NoteId` 去打开笔记，所以批量版本返回恢复成功的 id 列表。
  - `createNote` 与 `createWithContent` 合并，`content` 为空时走空文件分支。
  - `readSearchSource` 的 `expectedRoot` 检查与 `vaultId` 检查等价（VaultId 与规范路径一一对应），删除这个参数。
  - `listNotes` 里的 `recentScan` 缓存同时服务 home 列表复用和 evidence 5 秒缓存。移到 NoteIndex。
- **关键代码**：见"对外契约"。

#### data/folder/FolderRepository.kt

- **来源 -> 目标**：删除。
- **用途**：把六个文件夹方法原样转发给 NoteRepository。
- **依赖**：NoteRepository。
- **使用方**：HomeViewModel、LoomaApp、LoomaNavGraph。
- **是否有必要存在**：没有。只转发参数（第 8 条）。HomeViewModel 直接用 `NoteStore`。
- **问题与改法**：HomeViewModel 构造参数 `folderRepository` 删除，调用改为 `notes.createFolder(...)` 等。
- **关键代码**：无。

#### data/index/NoteIndex.kt

- **来源 -> 目标**：拆分。`FileFingerprint`、`fingerprint()` -> `core/note/NoteChange.kt`。`IndexedNote`、`indexedNote()` -> `core/index/NoteIndexing.kt`（内部）。`NoteIndex` 接口与 `IndexDelta`、`IndexedSearchSignature` 删除，由 `IndexStore` 具体类和 `NoteChange` 代替。
- **用途**：定义文件指纹（大小 + mtime）、索引里的一条笔记、增量 delta，以及索引存储接口。`indexedNote()` 把文本和解析结果变成索引条目（snippet、cover）。
- **依赖**：data/note 的 `MarkdownLink`、`MarkdownMetadata`、`SavedNote`、`markdownSnippetOf`、`resolveCover`；`WikiContext`。
- **使用方**：NoteRepository、VaultRelocation、NoteFileStore、MarkdownFileIO、RoomNoteIndex、VaultIndexer、NoteIndexUpdater、ScanPlan、SemanticSearchRepository（`IndexDelta`）。
- **是否有必要存在**：`NoteIndex` 接口只有 `RoomNoteIndex` 一个实现，且接口里有默认实现的 `wikiContext`（被覆盖）。删除接口，用具体类。`IndexedNote` 有必要。
- **问题与改法**：
  - `FileFingerprint` 是文件层概念，却定义在 index，导致 note -> index。移到 core/note。
  - `IndexDelta.signatures` 随签名迁出删除。
  - SemanticSearchRepository 依赖 `IndexDelta`。改为依赖 `IndexChange.Updated`（paths）和 `IndexCommitListener` 的参数。
- **关键代码**：

```kotlin
data class FileFingerprint(val sizeBytes: Long, val modifiedAtMillis: Long)
fun File.fingerprint(): FileFingerprint
fun BasicFileAttributes.fingerprint(): FileFingerprint

internal data class IndexedNote(
    val id: NoteId,
    val title: String,
    val snippet: String,
    val coverPath: String?,
    val modifiedAt: Instant,
    val fingerprint: FileFingerprint,
    val tags: List<String>,
    val links: List<String>,
)
```

#### data/index/NoteIndexUpdater.kt

- **来源 -> 目标**：并入 `core/index/IndexStore.kt`。
- **用途**：`apply(delta)` 写库后回调 `onChanged`；写库失败时重扫整个 vault。`scan` 构造 VaultIndexer。
- **依赖**：NoteIndex、VaultIndexer。
- **使用方**：NoteRepository。
- **是否有必要存在**：作为单独类没有。它只是在 `apply` 外包一个 try 和一个回调。并入 IndexStore。
- **问题与改法**：失败重扫的行为保留在 `IndexStore.apply`。回调改为发 `changes` 流。
- **关键代码**：无。

#### data/index/RoomNoteIndex.kt

- **来源 -> 目标**：`core/index/IndexStore.kt`，实现 `NoteIndexPort`。
- **用途**：Room 上的索引存储。按 vault 加载全部条目（拼标签和链接），带版本号的写入（`applyIfVersion` 做扫描的乐观并发），缓存 wiki 快照和签名快照，写后让缓存失效。
- **依赖**：NoteIndexDatabase、`MarkdownLink`（data/note）、`WikiContext`、`SearchSignature`。
- **使用方**：LoomaApp（构造），NoteRepository（经 NoteIndex 接口）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 版本号、写互斥锁、wiki 快照放在 `NoteIndexDatabase` 实例字段上（`indexWriteMutex`、`indexVersions`、`wikiSnapshot`）。数据库类不该持有业务状态。移到 IndexStore 的私有字段。
  - 版本号只在内存，进程重启归零。home 和 evidence 只在同一进程内比较版本，可以接受，原样保留。
  - `beforeCommit` 构造回调改为 `IndexCommitListener`。
  - 签名相关（`searchSignatures`、`pathsNeedingSearchSignature`、`searchSnapshot`）删除。
  - 新增 `apply(change: NoteChange)`：对带文本的条目直接解析，对不带文本的条目用 `NoteFiles.readStable` 读取后解析，然后走原写库路径。
  - 新增 `linkHints(vaultId)`：从 `load` 映射。
- **关键代码**：

```kotlin
internal class IndexStore(
    private val database: IndexDatabase,
    private val files: NoteFiles,
    private val commitListener: IndexCommitListener,
) : NoteIndexPort {
    val changes: SharedFlow<IndexChange>
    override suspend fun apply(change: NoteChange)
    override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint>
    suspend fun load(vaultId: VaultId): List<IndexedNote>
    suspend fun version(vaultId: VaultId): Long
    suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean
    suspend fun wikiContext(id: NoteId): WikiContext
}
internal data class IndexDelta(val upserts: List<IndexedNote>, val removed: List<NotePath>)
```

`IndexDelta` 保留为 core/index 内部类型，只在 IndexStore 与 VaultIndexer 之间传递。

#### data/index/VaultIndexer.kt

- **来源 -> 目标**：`core/index/VaultIndexer.kt`。
- **用途**：广度优先遍历 vault（最深 40 层，跳过隐藏目录），用 fingerprint 和库里的对比得出要重读、保留、删除的笔记。重读时最多三次确认文件稳定。用版本号提交，冲突则重试一次。返回列表、文件夹、无法读取数、是否完整。
- **依赖**：`MarkdownParser`、`VaultFileOps`、`readMarkdown`（data/note），NoteIndex、ScanPlan。
- **使用方**：NoteIndexUpdater。
- **是否有必要存在**：有。
- **问题与改法**：
  - 遍历和稳定读取是文件层工作，移到 `NoteFiles.scan` 和 `NoteFiles.readStable`。VaultIndexer 只做对比、解析、提交。index -> note internals 的依赖消失。
  - `ScanReport` 被构造但没有读者。删除。
  - `pathsNeedingSearchSignature` 触发的重读删除。`force` 参数保留（home 下拉刷新用）。
- **关键代码**：

```kotlin
internal class VaultIndexer(private val store: IndexStore, private val files: NoteFiles) {
    suspend fun scan(vault: Vault, force: Boolean): IndexScan
}
internal data class IndexScan(
    val notes: List<IndexedNote>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val complete: Boolean,
    val version: Long?,
)
```

#### data/index/ScanPlan.kt

- **来源 -> 目标**：并入 `core/index/VaultIndexer.kt`（私有函数）。
- **用途**：纯函数，对比库内条目和磁盘指纹，分出重读、保留、删除三组。
- **依赖**：`IndexedNote`、`FileFingerprint`。
- **使用方**：VaultIndexer。
- **是否有必要存在**：单独文件没有必要，只有一个调用方。作为私有函数保留。
- **问题与改法**：`reindex` 参数原本传签名缺失的路径，改为只在 `force` 时传全部。
- **关键代码**：无。

#### data/index/SearchSignature.kt

- **来源 -> 目标**：feature/search（选定方案）。备选方案见"设计决定"。
- **用途**：4096 位的 bloom 过滤器，记录正文的字符 unigram 和 bigram（大小写折叠，含去 Markdown 语法后的行）。关键字搜索先用它排除肯定不含关键字的笔记，免去读文件。
- **依赖**：`:markdown-core` 的 `forEachLineRange`、`frontmatterEnd`；domain/search 的 `plainText`、`hasInlineSyntax`、`MAX_MARKDOWN_CONTEXT_CHARS`。
- **使用方**：NoteRepository（`record`、`reindex`、`search`、`LexicalReader`），RoomNoteIndex，VaultIndexer，VaultEvidence。
- **是否有必要存在**：有，属于 search。
- **问题与改法**：放在 index 却依赖 domain/search。迁到 search 后两条反向依赖（note -> index 的签名、index -> search 的文本函数）都消失。
- **关键代码**：无签名变化。

#### data/index/WikiIndexSnapshot.kt

- **来源 -> 目标**：`core/index/WikiIndexSnapshot.kt`。
- **用途**：从一个 vault 的索引条目懒构造 `WikiGraph`，缓存最近一次的 `WikiContext`。`changesWith(delta)` 判断写入是否影响标题或链接，决定是否丢弃快照。
- **依赖**：`IndexedNote`、`IndexDelta`、`WikiGraph`。
- **使用方**：RoomNoteIndex，NoteIndex 接口默认方法。
- **是否有必要存在**：有。它给 wiki 解析加了缓存行为。
- **问题与改法**：`Entry.targets` 改用 `IndexedNote.links: List<String>`。
- **关键代码**：无。

#### data/index/NoteIndexDatabase.kt

- **来源 -> 目标**：`core/index/db/IndexDatabase.kt`。
- **用途**：Room 库 `looma_index.db`，当前含 9 个实体和 4 个 DAO，单例 `get(context)`。
- **依赖**：data/assistant/history（`AskConversationEntity`、`AskMessageEntity`、`AskHistoryDao`），data/search（`SearchHistoryDao`），data/sync（`SyncEntryEntity`、`SyncVaultStateEntity`、`SyncStateDao`）。
- **使用方**：LoomaApp（`indexDatabase`，并取 `searchHistoryDao`、`syncStateDao`、`askHistoryDao`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - core 库 import 了 assistant、search、sync 的实体（反向依赖）。只留 `IndexedNoteEntity`、`NoteTagEntity`、`NoteLinkEntity` 和 `IndexDao`。其余表由各 feature 在自己的库里建（search: `looma_search.db`，sync: `looma_sync.db`，agent: `looma_agent.db`）。
  - 业务字段 `indexWriteMutex`、`indexVersions`、`wikiSnapshot` 移到 IndexStore。
  - 全局单例 `get(context)` 改为 `internal` 构造函数 `IndexDatabase.build(context)`，由 LoomaApp `by lazy` 持有一份。
  - 表结构变化后 schema 重写为 version 1。旧安装需要卸载。
- **关键代码**：

```kotlin
@Database(entities = [IndexedNoteEntity::class, NoteTagEntity::class, NoteLinkEntity::class], version = 1, exportSchema = true)
internal abstract class IndexDatabase : RoomDatabase() {
    abstract fun dao(): IndexDao
    companion object {
        fun build(context: Context): IndexDatabase
    }
}
```

#### data/index/NoteIndexEntities.kt

- **来源 -> 目标**：`core/index/db/IndexEntities.kt`。
- **用途**：`indexed_note`、`note_tag`、`note_link`、`note_search_signature`、`search_history` 五个实体。
- **依赖**：Room。
- **使用方**：RoomNoteIndex、NoteIndexDao；`SearchHistoryEntity` 被 SearchHistoryDao、SearchHistoryRepository 使用。
- **是否有必要存在**：有。
- **问题与改法**：
  - `SearchHistoryEntity` 移到 search。
  - `NoteSearchSignatureEntity` 移到 search 或删除。
  - `NoteLinkEntity.embedded` 无读者，删除。
  - `IndexedNoteEntity.indexedAt` 只写不读。删除。
- **关键代码**：

```kotlin
@Entity(tableName = "note_link", primaryKeys = ["vaultId", "notePath", "ordinal"], foreignKeys = [...], indices = [Index("vaultId", "notePath")])
internal data class NoteLinkEntity(val vaultId: String, val notePath: String, val ordinal: Int, val target: String)
```

#### data/index/NoteIndexDao.kt

- **来源 -> 目标**：`core/index/db/IndexDao.kt`。
- **用途**：按 vault 读条目、标签、链接；批量 upsert 和按路径删除。
- **依赖**：实体。
- **使用方**：RoomNoteIndex。
- **是否有必要存在**：有。
- **问题与改法**：删除 `signatures`、`pathsNeedingSearchSignature`、`upsertSignatures`、`deleteSignatures` 和 `NoteSignatureRow`。
- **关键代码**：无。

### 对外契约

#### core/model 提供

```kotlin
@JvmInline value class NotePath(val relativePath: String)
@JvmInline value class FolderPath(val relativePath: String) { companion object { val Root: FolderPath } }
data class NoteId(val vaultId: VaultId, val path: NotePath)
fun String.removeMarkdownSuffix(): String
sealed interface NoteRevision { data class Known(val sha256: String); data object Unknown; companion object { fun of(bytes: ByteArray); fun of(input: InputStream) } }

// wiki
data class WikiNote(val id: NoteId, val title: String)
data class Backlink(val id: NoteId, val title: String)
data class WikiContext(...) { val backlinks: List<Backlink>; val linkables: List<WikiNote>; fun resolve(target: String): NoteId?; internal fun localNote(destination: String): NoteId? }
class WikiGraph(notes: List<WikiNote>, linksByNote: Map<NoteId, List<String>>) { fun resolve(target: String, from: NotePath): NoteId?; fun backlinksOf(note: NoteId): List<Backlink>; fun context(note: NoteId): WikiContext }
fun wikiPathOf(path: NotePath): String
fun wikiNameOf(path: NotePath): String
```

#### core/note 提供

```kotlin
class NoteStore(
    private val vaults: VaultRepository,
    private val files: NoteFiles,
    private val index: NoteIndexPort,
) {
    suspend fun read(id: NoteId): Note
    suspend fun document(id: NoteId, recover: Boolean = false, requireUtf8: Boolean = true): NoteDocument
    suspend fun imageContext(id: NoteId): ImageContext
    suspend fun properties(id: NoteId): NoteProperties

    suspend fun create(title: String, folder: FolderPath = FolderPath.Root, content: String = "", expected: VaultId? = null): Note
    suspend fun save(id: NoteId, content: String, mode: NoteWriteMode): Note
    suspend fun saveConflictCopy(id: NoteId, content: String, previous: ConflictCopy?): ConflictCopy
    suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy)
    suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision)

    suspend fun renameNote(id: NoteId, newFilename: String): RenameOutcome
    suspend fun moveNotes(ids: List<NoteId>, target: FolderPath): Map<NoteId, NotePath>
    suspend fun restoreLocations(originals: Map<NoteId, NotePath>): Int
    suspend fun abandonStalledRelocation(journalId: String)

    suspend fun createFolder(parent: FolderPath, name: String): VaultFolder
    suspend fun renameFolder(path: FolderPath, newName: String): VaultFolder
    suspend fun moveFolder(path: FolderPath, destination: FolderPath): VaultFolder
    suspend fun folderNotePaths(path: FolderPath, vaultId: VaultId): List<NotePath>
    suspend fun trashFolder(path: FolderPath, vaultId: VaultId, expected: List<NotePath>): FolderDeleteOutcome
    suspend fun deleteEmptyFolder(path: FolderPath, vaultId: VaultId): Boolean

    suspend fun trash(id: NoteId): TrashedNote
    suspend fun trashed(): List<TrashedNote>
    suspend fun restoreTrashed(trashIds: List<String>, vaultId: VaultId? = null): TrashRestoreOutcome
    suspend fun deleteTrashed(trashIds: List<String>): TrashBulkOutcome

    suspend fun recoverPending(vault: Vault): StalledRelocation?
    suspend fun applyExternalChanges(vault: Vault, changed: List<NotePath>, removed: List<NotePath>)
    suspend fun <T> writeAttachment(notePath: NotePath?, block: AttachmentWriter.() -> T): T
}

data class TrashRestoreOutcome(val restored: List<NoteId>, val outcome: TrashBulkOutcome)
data class FolderDeleteOutcome(val trashIds: List<String>, val failed: Int, val directoryRemoved: Boolean)

interface AttachmentWriter {
    val vaultRoot: File
    fun write(file: File, bytes: ByteArray)
}

class NoteFiles {
    fun file(vault: Vault, path: NotePath): File
    fun openReader(vault: Vault, path: NotePath): BufferedReader
    fun scan(vault: Vault): VaultTree
    fun readStable(vault: Vault, path: NotePath, expected: FileFingerprint): StableRead
}
data class VaultTree(val notes: Map<NotePath, FileFingerprint>, val folders: List<VaultFolder>, val complete: Boolean)
sealed interface StableRead {
    data class Read(val text: String, val fingerprint: FileFingerprint) : StableRead
    data object Missing : StableRead
    data object Changed : StableRead
    data object Unreadable : StableRead
}

data class NoteChange(val vault: Vault, val changed: List<ChangedNote>, val removed: List<NotePath>)
data class ChangedNote(val path: NotePath, val written: WrittenContent? = null)
data class WrittenContent(val text: String, val fingerprint: FileFingerprint)
data class LinkHint(val fingerprint: FileFingerprint, val hasCover: Boolean, val targets: List<String>)
interface NoteIndexPort {
    suspend fun apply(change: NoteChange)
    suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint>
}

object VaultAttachments { /* 见 ImageReference.kt 一节 */ }
object VaultTrash { fun moveToTrash(vaultRoot: File, file: File): TrashedNote }
```

`ChangedNote.written` 在保存、新建、冲突副本时带上已写入的文本和 fingerprint，索引不必重读。重定位、恢复回收站、外部改动只给路径，索引用 `NoteFiles.readStable` 自己读。这样大批量移动时不会把所有正文同时放进内存。

`writeAttachment` 在写锁内运行 block，结束后调用 `VaultAttachments.invalidate`。附件文件名和引用格式（内容 SHA-256、Obsidian `newLinkFormat`）仍由 imagebed 决定。

#### core/index 提供

```kotlin
class NoteIndex(
    private val store: IndexStore,
    private val notes: NoteStore,
    private val files: NoteFiles,
    private val vaults: VaultRepository,
) {
    val changes: SharedFlow<IndexChange>
    suspend fun list(vault: Vault? = null, force: Boolean = false, announce: Boolean = vault == null): NoteListing
    suspend fun listCached(vault: Vault): NoteListing
    suspend fun wikiContext(id: NoteId): WikiContext
}

sealed interface IndexChange {
    data class Updated(val vault: Vault, val upserts: List<NoteEntry>, val removed: List<NotePath>, val version: Long) : IndexChange
    data class Scanned(val vault: Vault, val partial: Boolean) : IndexChange
}

fun interface IndexCommitListener {
    fun beforeCommit(vaultId: VaultId, paths: List<NotePath>)
}
```

`list` 对应 `listNotes`：先 `notes.recoverPending(vault)`，再扫描。`announce` 为 true 时发 `Scanned`（对应 `onVaultScanned`），语义索引内部调用 `list(vault)` 时默认 false，避免递归。

`listCached` 对应 `evidenceNotes`：上次结果完整、5 秒内、版本未变时直接返回。

`changes` 用 `MutableSharedFlow(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)`。丢事件时 home 靠 `version` 比较和下次刷新恢复。语义索引靠 `beforeCommit` 的 pending 标记和下次 `Scanned` 恢复。

#### app 装配

```kotlin
private val noteFiles by lazy { NoteFiles() }
private val indexStore by lazy {
    IndexStore(IndexDatabase.build(this), noteFiles) { vaultId, paths -> searchModule.markPending(vaultId, paths) }
}
val notes by lazy { NoteStore(vaultRepository, noteFiles, indexStore) }
val noteIndex by lazy { NoteIndex(indexStore, notes, noteFiles, vaultRepository) }
```

`IndexCommitListener` 的 lambda 在第一次提交时才读 `searchModule`，与 `main` 里 `RoomNoteIndex { semanticSearchRepository.recordChanges(it) }` 的做法相同，不形成构造循环。

#### 本区域消费

- core/vault：`VaultRepository.requireCurrentVault()`、`VaultWriteCoordinator.write`。
- core/model：`Vault`、`VaultId`。
- `:markdown-core`：`MarkdownIndex`、`WikiLinks`、`forEachLineRange`、`frontmatterEnd`、`findInlineTags`、`InlineTagSpan`。
- `ImageSource`、`ImageSize`、`ImageContext`、`splitImageSize`（当前在 `domain/markdown/ImageSource.kt`，需先落到 core/model，见下）。

### 反向依赖与可行性

| main 文件 | import 的符号 | 打破办法 |
|---|---|---|
| data/note/NoteRepository.kt | `data.index.FileFingerprint`、`IndexDelta`、`IndexedNote`、`NoteIndex`、`NoteIndexUpdater`、`SearchSignature`、`fingerprint`、`indexedNote`、`toIndexedNote` | `FileFingerprint` 移入 core/note；索引交互改为 `NoteIndexPort` + `NoteChange`；签名迁到 search |
| data/note/NoteRepository.kt | `data.sync.SyncNoteAccess` | 删除接口，sync 直接调 `NoteStore` |
| data/note/NoteRepository.kt | `domain.search.NoteSearchMatch`、`SearchableNote`、`searchNote` | 关键字搜索整体迁到 feature/search |
| data/note/NoteFileStore.kt | `data.index.FileFingerprint`、`fingerprint` | 同上，移入 core/note |
| data/note/MarkdownFileIO.kt | `data.index.FileFingerprint`、`fingerprint` | 同上 |
| data/note/VaultRelocation.kt | `data.index.FileFingerprint`、`IndexedNote`、`fingerprint` | `LinkHint` 代替 `IndexedNote` |
| data/index/NoteIndex.kt | `data.note.MarkdownLink`、`MarkdownMetadata`、`SavedNote`、`markdownSnippetOf`、`resolveCover` | snippet、cover、`parseForIndex` 移入 core/index；`SavedNote` 删除；`resolveCover` 改用公开的 `VaultAttachments.resolve`（index -> note，合法） |
| data/index/RoomNoteIndex.kt | `data.note.MarkdownLink` | links 改为 `List<String>` |
| data/index/VaultIndexer.kt | `data.note.MarkdownParser`、`VaultFileOps`、`readMarkdown` | 改用 `NoteFiles.scan`、`readStable` 和 core/index 自己的 `indexFields`（index -> note 的公开 api，合法） |
| data/index/NoteIndexDatabase.kt | `data.assistant.history.*`、`data.search.SearchHistoryDao`、`data.sync.*` | 分库 |
| data/index/NoteIndexEntities.kt | 定义 `SearchHistoryEntity` 供 data/search 使用 | 移到 search |
| data/index/SearchSignature.kt | `domain.search.plainText`、`hasInlineSyntax`、`MAX_MARKDOWN_CONTEXT_CHARS` | 迁到 search |
| data/note/ImageReference.kt、NoteCover.kt、NoteFileStore.kt、VaultRelocation.kt | `domain.markdown.ImageSource`、`ImageContext`、`splitImageSize` | 这些类型必须在 core 层。若"core/ui/markdown 等"区域打算把 `domain/markdown/ImageSource.kt` 放进 core/ui，会形成 core/note -> core/ui。建议放 `core/model/ImageSource.kt` |
| data/image/ImageUploader.kt -> data.note | `encodeWikiImagePath`、`hasOtherAttachmentNamed`、`invalidateAttachmentIndex`、`resolveImageSource`、`writeBytesAtomically`；`data.vault.VaultWriteCoordinator` | 改用 `VaultAttachments` 与 `NoteStore.writeAttachment`（feature -> core，合法） |
| data/sync/SyncEngine.kt、SyncLocalStore.kt -> data.note | `invalidateAttachmentIndex`、`VaultFileOps` | 改用 `VaultAttachments.invalidate`、`VaultTrash.moveToTrash` |
| data/search/SemanticSearchRepository.kt -> data.index | `IndexDelta` | 改用 `IndexChange.Updated` 与 `IndexCommitListener` |
| data/assistant/VaultEvidence.kt -> data.index、data.note | `SearchSignature`、`StoredMarkdown`、`NoteListEntry` | `NoteDocument`、`NoteEntry`；签名在 search 内部 |

没有在不改设计的前提下无法打破的反向依赖。

需要其他区域配合的点（不是阻碍，但本步单独无法编译通过）：

1. `ImageSource.kt` 的落点。core/note 需要它在 core/model 或 `:markdown-core`。
2. feature/search 需要在同一步接收 `NoteRepository.search`、`LexicalReader`、`SearchSignature`、`SearchHistoryEntity`。否则 core/note 删掉这些后搜索无法编译。
3. sync 与 agent 需要在同一步建自己的库，否则 `IndexDatabase` 删表后它们的 DAO 无处挂载。可以先让 sync、agent、search 的旧 DAO 暂时留在一个临时库，再在各自步骤迁走。

### 验证

1. 编译：在 `android/` 运行 `.\gradlew.bat :app:assembleDebug`。
2. 依赖方向检查（都应无输出）：
   - `rg -n "import com.example.looma.(feature|data)\." app/src/main/java/com/example/looma/core`
   - `rg -n "import com.example.looma.core.index" app/src/main/java/com/example/looma/core/note app/src/main/java/com/example/looma/core/model`
   - `rg -n "VaultWriteCoordinator" app/src/main/java/com/example/looma/feature/imagebed`
3. 卸载旧版本后安装（索引库 schema 变了）。
4. 在 app 上逐项确认：
   - 首页新建笔记后立即出现在列表首位，并自动打开。
   - 编辑笔记，输入 `[[另一篇]]`，等待自动保存（2 秒）。阅读模式下链接可点击并跳转。目标笔记的反链区出现源笔记。
   - 在笔记页改名。引用它的笔记里的 `[[旧名]]` 被改写，顶部显示"已更新 N 处链接"。
   - 首页多选移动到文件夹，再点撤销，笔记回到原位。
   - 删除文件夹，撤销；回收站里恢复、彻底删除、清空。
   - 在外部文件管理器修改一篇笔记后回到首页下拉刷新，卡片摘要更新。
   - 插入本地图片，正文出现 `![[xxx.png]]`，阅读模式显示图片，首页卡片显示封面。
   - 关键字搜索能命中正文。
   - 运行一次 S3 同步（如已配置），远端改动的笔记出现在列表中。
   - Ask 页让 agent 创建笔记，随后让它列出笔记，新笔记在列表中。

### 未证实

- `VaultId` 与规范路径一一对应（据已迁移的 `VaultRepository.idKeyFor(path)` 推断）。据此删除了 `readSearchSource` 的 `expectedRoot` 和 `listNotes` 的 root 比较。若一个 id 可能对应多个路径，这两处检查要保留。
- 搜索签名迁出后冷启动第一次关键字搜索的耗时没有测。大 vault 上可能明显变慢，那时应改用备选方案。
- `changes` 流用 `DROP_OLDEST` 时，home 的 `applyIndexChange` 版本判断能否在丢事件后正确回退到全量刷新，只读了代码，没有跑过。
- `MarkdownLink.embedded`、`IndexedNoteEntity.indexedAt` 无读者，基于对 main 的全文搜索。测试目录（`app/src/test`、`androidTest`）没有检查，测试按约定不迁移。
- `TrashViewModel.restore` 改用批量 `restoreTrashed` 后，单条恢复失败时的 UI 行为（现在是吞掉异常后 `onFinished(null)`）需要在迁移 trash 页面时保持一致。
- 回收站页面并入 home 还是单列不在本步范围。本步只保证 `NoteStore` 的回收站 api 能同时服务两种做法。

---

## 第 8 步：core/ui/markdown、image、format

本步把 `main` 的 `ui/markdown/`（12 个文件）、`ui/image/`、`ui/format/` 和尚未迁移的 `ui/components/SectionHeader.kt`、`ui/components/SharedTransition.kt` 迁到 `core/ui/*`。同时把 Coil 单例 `ImageLoader` 的配置从 `LoomaApp` 移到 `core/ui/image`。

本区域在 `main` 里有三处业务耦合，迁移时必须切断：
- `ui/markdown` import 了 `domain.wiki.WikiContext`（笔记索引的概念）。
- `ui/markdown` 和 `ui/image` import 了 `domain.markdown.ImageSource` / `ImageSize` / `splitImageSize`。这些类型和 `ImageContext` 放在同一个 app 内文件里，`ImageContext` 是笔记概念。
- `ui/components/SharedTransition.kt` 的 `noteSharedBoundsKey` 和函数名带笔记语义。

本步依赖的前置：`core/ui/theme`、`core/ui/components`（已迁移），`core/model` 里的 `NoteId`（第 7 步）。`ImageSource` 落在 `core/model`，本步自己搬（见下）。

依赖顺序：`core/model/ImageSource.kt` → `core/ui/format` → `core/ui/image` → `core/ui/markdown` 内部文件 → `core/ui/components/SectionHeader.kt`、`SharedTransition.kt`。

### app/domain/markdown/ImageSource.kt → 拆分到 core/model/ImageSource.kt 和 core/note

- **来源 -> 目标**：`ImageSize`、`splitImageSize`、`ImageSource` → `core/model/ImageSource.kt`。`ImageContext` → `core/note`（由 第 7 步 决定具体文件）。
- **用途**：`ImageSize` 解析 Obsidian 风格的 `|300x200` 尺寸后缀。`ImageSource` 表示一张已解析的图片在本地路径还是远程 URL。`ImageContext` 是"当前笔记所在 vault 根和笔记文件"，用来解析相对图片路径。
- **依赖**：无。
- **使用方**：`ImageSize`/`ImageSource`：`ui/markdown/MarkdownImage.kt`、`ui/markdown/LoomaMarkdownImage.kt`、`ui/image/LoomaAsyncImage.kt`、`data/note/ImageReference.kt`、`data/note/NoteCover.kt`、`data/note/VaultRelocation.kt`、`data/image/ImageUploader.kt`、`feature/home/components/HomeNoteCard.kt`、`feature/note/NoteScreen.kt`。`ImageContext`：`data/note/NoteFileStore.kt`、`data/note/NoteRepository.kt`、`feature/note/NoteUiState.kt`。
- **是否有必要存在**：有。多处使用的值类型。
- **问题与改法**：
  - `ImageContext` 和渲染无关，只被笔记读写和笔记页使用。放进 `core/model` 会让 core/model 带上笔记文件布局的概念。改法：随 `core/note` 走。
  - `splitImageSize` 现在是 `internal`。迁到 `core/model` 后仍在同一 Gradle 模块，`internal` 不变即可。
  - 不放进 `:markdown-core`：那是独立 Gradle 模块，改它属于共享文件变更，收益只是一层包名。
- **关键代码**：

```kotlin
package com.example.looma.core.model

data class ImageSize(val width: Int?, val height: Int?) {
    val suffix: String
    companion object { fun parse(text: String): ImageSize? }
}

internal fun splitImageSize(reference: String): Pair<String, ImageSize?>

sealed interface ImageSource {
    val size: ImageSize?
    data class Local(val path: String, override val size: ImageSize? = null) : ImageSource
    data class Remote(val url: String, override val size: ImageSize? = null) : ImageSource
}
```

### ui/format/Formatting.kt → core/ui/format/Formatting.kt

- **来源 -> 目标**：`formatDateTime` → `core/ui/format/Formatting.kt`。`formatFileSize` 删除。
- **用途**：`formatDateTime` 用 `DateFormat.MEDIUM` 日期 + `SHORT` 时间格式化一个 `Instant`，保证全 app 时间显示一致。`formatFileSize` 调用 `android.text.format.Formatter.formatFileSize`。
- **依赖**：无。
- **使用方**：`formatDateTime`：`feature/ask/components/AskHistorySheet.kt`、`feature/home/components/HomeDialogs.kt`、`feature/settings/SyncSettingsScreen.kt`、`feature/trash/TrashScreen.kt`。`formatFileSize`：`HomeDialogs.kt`、`feature/models/LocalModelsScreen.kt`（2 处）、`feature/models/ModelSettingsScreen.kt`、`feature/settings/SemanticSearchSettingsScreen.kt`（2 处）、`feature/settings/SyncPreviewSheet.kt`（2 处）。
- **是否有必要存在**：`formatDateTime` 有，它给"全 app 用同一种时间格式"这个多处概念命名。`formatFileSize` 没有，它参数原样转发给 `Formatter.formatFileSize`。
- **问题与改法**：
  - `formatFileSize` 是纯转发。改法：删除，调用方直接写 `Formatter.formatFileSize(context, bytes)`（`import android.text.format.Formatter`）。这一步要改的调用方分别属于 home、agent（原 models）、search、sync，在各自 feature 迁移时顺手替换。
- **关键代码**：签名不变。

```kotlin
package com.example.looma.core.ui.format

fun formatDateTime(instant: Instant, locale: Locale = Locale.getDefault()): String
```

### ui/image/LoomaAsyncImage.kt → core/ui/image/ImageRequests.kt

- **来源 -> 目标**：`rememberImageRequest` → `core/ui/image/ImageRequests.kt`。`LoomaAsyncImage` 删除。新增 `newLoomaImageLoader`，内容来自 `LoomaApp.newImageLoader`。
- **用途**：`rememberImageRequest` 把 `ImageSource` 映射成 Coil 的数据模型（本地 `File` 或 URL），`reload = true` 时只写不读内存和磁盘缓存，用于"点击重试"。`LoomaAsyncImage` 是 `AsyncImage(model = rememberImageRequest(source))`。
- **依赖**：`domain.markdown.ImageSource`（改为 `core.model.ImageSource`）。
- **使用方**：`rememberImageRequest`：`ui/markdown/MarkdownImage.kt`、`ui/markdown/LoomaMarkdownImage.kt`、`LoomaAsyncImage`。`LoomaAsyncImage`：只有 `feature/home/components/HomeNoteCard.kt` 的封面图。
- **是否有必要存在**：`rememberImageRequest` 有，它有行为（来源映射、重试缓存策略）且有 3 处使用。`LoomaAsyncImage` 没有，只转发 4 个参数，只有 1 个使用方。
- **问题与改法**：
  - `LoomaAsyncImage` 删除。`HomeNoteCard` 改成 `AsyncImage(model = rememberImageRequest(ImageSource.Local(path)), contentDescription = null, contentScale = ContentScale.Crop, modifier = ...)`。
  - Coil 单例配置在 `LoomaApp` 里，和 DI 容器无关。图片缓存目录名和精度策略属于图片加载这一层。改法：配置挪到 `core/ui/image/ImageRequests.kt` 的 `newLoomaImageLoader(context)`；`LoomaApp` 继续实现 `SingletonImageLoader.Factory`，`newImageLoader` 一行调用它。保留 Factory 接口而不是改用 `SingletonImageLoader.setSafe`，因为 Factory 是 Coil 推荐的懒创建方式，首次加载图片时才构造。
- **关键代码**：

```kotlin
package com.example.looma.core.ui.image

@Composable
fun rememberImageRequest(source: ImageSource, reload: Boolean = false): ImageRequest

fun newLoomaImageLoader(context: PlatformContext): ImageLoader =
    ImageLoader.Builder(context)
        .precision(Precision.INEXACT)
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("image_cache")).build() }
        .build()
```

```kotlin
class LoomaApp : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader = newLoomaImageLoader(context)
}
```

### ui/markdown/SynthItalic.kt → core/ui/markdown/SynthItalic.kt

- **来源 -> 目标**：原样迁移。
- **用途**：Google Sans Flex 没有真斜体时，给斜体 span 加 `skewX = -0.2f` 的几何变换，模拟斜体。
- **依赖**：无。
- **使用方**：`ui/markdown/LoomaMarkdown.kt`（标题和段落的 annotated string）。
- **是否有必要存在**：有。增加行为。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/markdown/InlineCodeBackground.kt → core/ui/markdown/InlineCodeBackground.kt

- **来源 -> 目标**：原样迁移。
- **用途**：mikepenz `ExtendedSpanPainter`。把行内代码的背景色 span 换成自绘圆角矩形，去掉首尾空白，避免默认背景贴边。
- **依赖**：无。
- **使用方**：`ui/markdown/LoomaMarkdown.kt` 的 `StableMarkdownExtendedSpans`。
- **是否有必要存在**：有。增加绘制行为。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/markdown/WikiLinkText.kt → core/ui/markdown/WikiLinkText.kt

- **来源 -> 目标**：原样迁移。
- **用途**：在已构建的 `AnnotatedString` 里找 `[[target]]`（跳过行内代码背景），给每处加样式和 `LinkAnnotation.Clickable`。目标存在与否由调用方传入的 `isResolved` 决定。
- **依赖**：`:markdown-core` 的 `WikiLinks`。
- **使用方**：`ui/markdown/LoomaMarkdown.kt` 的 `loomaMarkdownComponents`。
- **是否有必要存在**：有。增加行为。
- **问题与改法**：无，原样迁移，只改 package/import。它本身已经只接收 `(String) -> Boolean`，没有依赖 `WikiContext`。

### ui/markdown/MarkdownMath.kt → core/ui/markdown/MarkdownMath.kt

- **来源 -> 目标**：原样迁移。
- **用途**：用 RaTeX 把 `:markdown-core` 识别出的 `MathSpan` 渲染成行内 placeholder 和块级公式。`MathRenderState` 缓存显示列表，`mathAnnotator` 把公式范围替换成 inline content。
- **依赖**：`:markdown-core` 的 `MathSpan`。
- **使用方**：`MarkdownBody.kt`、`LoomaMarkdown.kt`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/markdown/MarkdownLayoutSpec.kt → core/ui/markdown/MarkdownLayoutSpec.kt

- **来源 -> 目标**：迁移并收窄可见性。
- **用途**：定义 Comfortable（阅读页）和 Compact（卡片预览）两套块间距、列表、引用、代码块、表格、分隔线、公式块的尺寸规格。`planDocumentBlocks` 按相邻块类型算出每块的上间距，并决定预览里是否隐藏图片块。
- **依赖**：无项目内依赖。
- **使用方**：本包内 `MarkdownBody.kt`、`MarkdownPreview.kt`、`LoomaMarkdown.kt`、`LoomaMarkdownList.kt`、`LoomaMarkdownTable.kt`。包外只有 `MarkdownDensity` 被用到：`feature/ask/components/AskAnswer.kt`、`feature/home/components/HomeNoteCard.kt`、`feature/note/components/WeaveAction.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `LocalMarkdownLayoutSpec` 是死代码。`MarkdownBody` 和 `LoomaMarkdown` 都 `provides` 它，但 `main` 里没有任何 `LocalMarkdownLayoutSpec.current`。各组件都通过参数 `layout` 拿规格。改法：删除这个 CompositionLocal，同时删掉两处 `CompositionLocalProvider(LocalMarkdownLayoutSpec provides layout)` 包裹层。
  - `MarkdownBlockKind`、`MarkdownSpacingSpec`、`MarkdownListSpec` 等规格类型和 `MarkdownLayoutPresets` 只在包内用。改法：全部改 `internal`，只留 `MarkdownDensity` 为 public。
- **关键代码**：

```kotlin
enum class MarkdownDensity { Comfortable, Compact }
internal data class MarkdownLayoutSpec(...)
internal object MarkdownLayoutPresets { fun forDensity(density: MarkdownDensity): MarkdownLayoutSpec }
```

### ui/markdown/LoomaMarkdownTable.kt → core/ui/markdown/LoomaMarkdownTable.kt

- **来源 -> 目标**：原样迁移。
- **用途**：自绘 GFM 表格。按内容宽度分配列宽，横向超宽时可滚动并显示滚动指示条。
- **依赖**：本包 `LoomaMarkdownTheme`、`MarkdownTableSpec`。
- **使用方**：`LoomaMarkdown.kt`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/markdown/LoomaMarkdownList.kt → core/ui/markdown/LoomaMarkdownList.kt

- **来源 -> 目标**：原样迁移。
- **用途**：自绘有序/无序/任务列表和引用块。任务列表的复选框回调 `onCheckboxToggle(position, checked)`，`position` 是相对原文的偏移（加上 `bodyStart`）。
- **依赖**：`R.drawable.ic_check`。本包 `LoomaMarkdownTheme`、`MarkdownLayoutSpec`。
- **使用方**：`LoomaMarkdown.kt`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/markdown/MarkdownImage.kt → core/ui/markdown/MarkdownImage.kt

- **来源 -> 目标**：迁移，合并两个 CompositionLocal。
- **用途**：图片链接到 `ImageSource` 的异步解析（`rememberImageSource`），读本地图片的宽高比（含 EXIF 旋转），图片框尺寸计算（`imageFrameModifier`，最大 2048dp），以及行内图片渲染 `InlineMarkdownImage`。解析器由宿主通过 `LocalImageSourceResolver` 注入。
- **依赖**：`domain.markdown.ImageSize`/`ImageSource`（改为 `core.model`），`ui.image.rememberImageRequest`（改为 `core.ui.image`），`R.string.markdown_image`。
- **使用方**：`LocalImageSourceResolver`、`LocalImageSourceRetryResolver`：`feature/note/NoteScreen.kt`（第 195-213 行，用 `data/note/ImageReference.resolveImageSource` 构造）。其余 internal 符号在本包内。
- **是否有必要存在**：有。
- **问题与改法**：
  - 两个 CompositionLocal（`LocalImageSourceResolver` 和 `LocalImageSourceRetryResolver`）描述同一个概念：首次解析和重试解析，区别只是 `refreshAttachments` 参数。宿主要同时提供两个 lambda，并保证它们指向同一个上下文。改法：合并成一个 `fun interface ImageSourceResolver`，带 `retry: Boolean` 参数，只留一个 `LocalImageSourceResolver`。`NoteScreen` 改为提供一个 resolver：`ImageSourceResolver { link, retry -> resolveImageSource(root, file, link, refreshAttachments = retry) }`。
  - 没有业务 import。解析逻辑已经由宿主注入，core 不知道 vault 和附件目录。
- **关键代码**：

```kotlin
fun interface ImageSourceResolver {
    fun resolve(link: String, retry: Boolean): ImageSource?

    companion object {
        val None = ImageSourceResolver { _, _ -> null }
    }
}

val LocalImageSourceResolver = staticCompositionLocalOf { ImageSourceResolver.None }
```

### ui/markdown/LoomaMarkdownImage.kt → core/ui/markdown/LoomaMarkdownImage.kt

- **来源 -> 目标**：迁移，替换已删除的 `LoomaIcon`。
- **用途**：块级图片渲染。合并三种尺寸来源（alt、`![[x|size]]`、链接后缀），异步解析来源，加载中显示延迟出现的占位，失败显示"重试"按钮或图标，带 alt 文字的 tooltip。
- **依赖**：`domain.markdown.splitImageSize`（改为 `core.model`），`ui.components.LoomaIcon`（已删除），`ui.components.rememberDelayedVisibility`（`core.ui.components`），`ui.image.rememberImageRequest`，`R.string.markdown_image_retry`、`R.drawable.ic_retry`。
- **使用方**：`LoomaMarkdown.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `LoomaIcon(R.drawable.ic_retry, contentDescription = retry, tint = color)` 改成 `Icon(painterResource(R.drawable.ic_retry), contentDescription = retry, tint = color)`。
  - `rememberImageSource(reference, attempt)` 的 remember key 里有 `LocalImageSourceResolver.current`。合并 resolver 后 key 只剩一个，行为不变。

### ui/markdown/LoomaMarkdown.kt → core/ui/markdown/LoomaMarkdown.kt

- **来源 -> 目标**：迁移，去掉 `WikiContext`，收窄可见性。
- **用途**：渲染的核心装配。`loomaMarkdownTheme` 根据密度、是否选中卡片算出颜色、字号、形状。`loomaMarkdownComponents` 把 mikepenz 的每类块换成 Looma 自绘组件（表格、列表、引用、代码块、标题、段落、图片），并把 wiki 链接、公式、已勾选任务的灰字接进段落和标题。`RenderPlannedMarkdownBlock` 按 `planDocumentBlocks` 的结果渲染一块。
- **依赖**：`domain.wiki.WikiContext`（要切断），`ui.theme.LoomaPreviewTypography`/`LoomaTokens`/`LoomaTypography`（`core.ui.theme`）。
- **使用方**：`MarkdownBody.kt`、`MarkdownPreview.kt`、`LoomaMarkdownList.kt`、`LoomaMarkdownTable.kt`（都在包内）。
- **是否有必要存在**：有。
- **问题与改法**：
  - **反向依赖**：`loomaMarkdownComponents(wiki: WikiContext?)` 只调用了 `context.resolve(target) != null`。`WikiContext` 由笔记索引计算，带 backlinks、linkables 等笔记概念。改法：参数换成本包定义的 `fun interface WikiTargets { fun exists(target: String): Boolean }`。`null` 仍表示"不识别 wiki 链接"（卡片预览）。
  - `LoomaMarkdownTheme`、`loomaMarkdownTheme` 是 public，但包外没有使用方。改法：改 `internal`。
- **关键代码**：

```kotlin
fun interface WikiTargets {
    fun exists(target: String): Boolean
}

internal fun loomaMarkdownComponents(
    layout: MarkdownLayoutSpec,
    theme: LoomaMarkdownTheme,
    onCheckboxToggle: ((position: Int, checked: Boolean) -> Unit)? = null,
    bodyStart: Int = 0,
    showImages: Boolean = true,
    wikiTargets: WikiTargets? = null,
    onWikiLinkClick: (String) -> Unit = {},
    resolvedLink: SpanStyle = SpanStyle(),
    missingLink: SpanStyle = SpanStyle(),
    math: MathRenderState? = null,
    checkedText: Color? = null,
): MarkdownComponents
```

### ui/markdown/MarkdownBody.kt → core/ui/markdown/MarkdownBody.kt

- **来源 -> 目标**：迁移，参数 `wiki: WikiContext?` 改为 `wikiTargets: WikiTargets?`，改 public。
- **用途**：笔记阅读页正文。用 Comfortable 规格和 `noteBody` 字体，在 `LazyColumn` 里逐块渲染，支持任务复选框切换、wiki 链接点击、公式、页眉页脚 slot（笔记页用来放标题和反链区）。
- **依赖**：`:markdown-core` 的 `PreparedMarkdown`，`domain.wiki.WikiContext`（要切断），`ui.components.pageMargin`、`ui.theme.LoomaTokens`（`core.ui.*`）。
- **使用方**：`feature/note/NoteScreen.kt`（第 712 行）。
- **是否有必要存在**：有。增加布局和行为。
- **问题与改法**：
  - `wiki` 参数改 `wikiTargets`。`remember(...)` 的 key 从 `wiki` 换成 `wikiTargets`。`NoteScreen` 侧用 `remember(wiki) { WikiTargets { wiki.resolve(it) != null } }` 构造，`WikiContext` 变化时 key 才变，保持原来的重组粒度。
  - 删掉 `CompositionLocalProvider(LocalMarkdownLayoutSpec provides layout)` 包裹（见 `MarkdownLayoutSpec.kt`）。
  - 现在是 `internal`。单 Gradle 模块下 `internal` 不限制包，feature 照样能用。改成 public，明确它是 core 对外 api。
- **关键代码**：

```kotlin
@Composable
fun MarkdownBody(
    preview: PreparedMarkdown.Ready,
    onCheckboxToggle: ((position: Int, checked: Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    wikiTargets: WikiTargets? = null,
    onWikiLinkClick: (target: String) -> Unit = {},
    scrollState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(horizontal = pageMargin(), vertical = 8.dp),
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
)
```

### ui/markdown/MarkdownPreview.kt → core/ui/markdown/MarkdownPreview.kt

- **来源 -> 目标**：迁移，composable `LoomaMarkdown` 改名 `MarkdownPreview`，改 public。
- **用途**：卡片和列表里的 Markdown 预览。默认 Compact 规格、不显示图片。解析结果放在 128 条的 LRU 缓存里（单线程 `Dispatchers.Default`），`warmMarkdownPreview` 让列表数据到达时提前解析，滚动时不卡。
- **依赖**：`:markdown-core` 的 `WikiImageFlavour`，`ui.theme.LoomaPreviewTypography`/`LoomaTokens`。
- **使用方**：`LoomaMarkdown(...)`：`feature/ask/components/AskAnswer.kt`、`feature/home/components/HomeNoteCard.kt`、`feature/note/components/WeaveAction.kt`（迁移后属于 search）。`warmMarkdownPreview`：`feature/home/HomeViewModel.kt`（第 184 行）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 文件名 `MarkdownPreview.kt`，函数名 `LoomaMarkdown`，和 `LoomaMarkdown.kt`（装配文件）重名，读者容易找错文件。改法：函数改名 `MarkdownPreview`，和 `MarkdownBody` 成对。三个调用方同步改名。
  - `warmMarkdownPreview` 从 ViewModel 调用 UI 包里的全局缓存。缓存内容是 mikepenz 的解析结果 `State.Success`，不是 Compose UI 对象，在 VM 里预热可以接受，且它在 core，方向合法。保留。
  - 删掉 `CompositionLocalProvider(LocalMarkdownLayoutSpec provides layout)` 包裹。
- **关键代码**：

```kotlin
@Composable
fun MarkdownPreview(
    markdown: String,
    density: MarkdownDensity = MarkdownDensity.Compact,
    modifier: Modifier = Modifier,
    typography: LoomaPreviewTypography? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onSelectedContainer: Boolean = false,
    showImages: Boolean = false,
)

suspend fun warmMarkdownPreview(markdown: String)
```

### ui/components/SectionHeader.kt → core/ui/components/SectionHeader.kt

- **来源 -> 目标**：原样迁移。
- **用途**：页面内的分组标题。统一字体（`titleMediumEmphasized`）、组间距 24dp、标题到内容 16dp，并加 `heading()` 语义。`parentSpacing` 抵消父容器已有的间距，保证视觉间距不叠加。
- **依赖**：无项目内依赖。
- **使用方**：`feature/home/components/HomeFilesGrid.kt`、`HomeSearchResults.kt`、`feature/models/ApiConnectionEditScreen.kt`（也用 `SectionHeaderDefaults`）、`ApiConnectionsScreen.kt`、`LocalModelsScreen.kt`、`ModelSettingsScreen.kt`、`feature/note/components/BacklinksSection.kt`、`feature/settings/AboutScreen.kt`、`ImageBedSettingsScreen.kt`、`SemanticSearchSettingsScreen.kt`、`SettingsComponents.kt`（`SettingsGroupGap = SectionHeaderDefaults.GroupGap`）、`SyncSettingsScreen.kt`。
- **是否有必要存在**：有。增加布局约束，给跨 7 个 feature 的概念命名。
- **问题与改法**：无，原样迁移，只改 package/import。

### ui/components/SharedTransition.kt → core/ui/components/SharedTransition.kt（去掉笔记概念）

- **来源 -> 目标**：`LocalSharedTransitionScope` 和共享边界 modifier → `core/ui/components/SharedTransition.kt`，modifier 改名 `sharedCardBounds`。`noteSharedBoundsKey` 删除。
- **用途**：笔记卡片到笔记页的容器变换动画。`LocalSharedTransitionScope` 由导航层的 `SharedTransitionLayout` 提供。modifier 在两端（卡片 `isExpanded = false`，页面 `isExpanded = true`）用同一个 key 调用，过渡时圆角在 20dp 和 0 之间插值，并用 spring 驱动边界。
- **依赖**：无项目内依赖。库依赖 `androidx.navigation3.ui.LocalNavAnimatedContentScope`。
- **使用方**：`LocalSharedTransitionScope`：`navigation/LoomaNavGraph.kt`（提供）。`noteSharedBounds` + `noteSharedBoundsKey`：`feature/home/components/HomeFilesGrid.kt`（第 147 行）、`feature/note/NoteScreen.kt`（第 163-164 行）。
- **是否有必要存在**：有。增加行为（动画、裁剪）。
- **问题与改法**：
  - 放在哪：动画本身是通用的"卡片展开成页面"，不依赖笔记类型，属于 core/ui/components。笔记语义只在函数名和 key 上。
  - `noteSharedBoundsKey(vaultId, relativePath)` 拼字符串 `"note-card:$vaultId:$relativePath"`。`rememberSharedContentState(key: Any)` 接受任意按值相等的对象，`NoteId(vaultId, path)` 是 data class，相等性和这个字符串完全一致。改法：删掉 `noteSharedBoundsKey`，两端直接传 `noteId`。home 和 note 都已依赖 `core/model`，不需要互相依赖。
  - 函数名 `noteSharedBounds` 改 `sharedCardBounds`，参数名不变。
  - 当前 app 里没有其他共享元素，`NoteId` 作 key 不会和别的 key 冲突。以后加别的共享元素时，若 key 类型也可能是 `NoteId`，再包一层类型区分。
- **关键代码**：

```kotlin
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

@Composable
fun Modifier.sharedCardBounds(
    key: Any,
    isExpanded: Boolean = false,
    cardCornerRadius: Dp = 20.dp,
): Modifier
```

调用方：

```kotlin
Modifier.sharedCardBounds(key = note.id)
modifier.sharedCardBounds(key = noteId, isExpanded = true)
```

### 对外契约

本区域暴露（全部在 `com.example.looma.core.*`）：

```kotlin
// core/model
data class ImageSize(val width: Int?, val height: Int?)
sealed interface ImageSource { Local(path, size); Remote(url, size) }

// core/ui/format
fun formatDateTime(instant: Instant, locale: Locale = Locale.getDefault()): String

// core/ui/image
@Composable fun rememberImageRequest(source: ImageSource, reload: Boolean = false): ImageRequest
fun newLoomaImageLoader(context: PlatformContext): ImageLoader

// core/ui/markdown
enum class MarkdownDensity { Comfortable, Compact }
fun interface WikiTargets { fun exists(target: String): Boolean }
fun interface ImageSourceResolver { fun resolve(link: String, retry: Boolean): ImageSource? }
val LocalImageSourceResolver: ProvidableCompositionLocal<ImageSourceResolver>
@Composable fun MarkdownBody(preview: PreparedMarkdown.Ready, onCheckboxToggle: ..., modifier, wikiTargets: WikiTargets?, onWikiLinkClick, scrollState, contentPadding, header, footer)
@Composable fun MarkdownPreview(markdown: String, density, modifier, typography, textColor, onSelectedContainer, showImages)
suspend fun warmMarkdownPreview(markdown: String)

// core/ui/components
@Composable fun SectionHeader(title: String, modifier: Modifier = Modifier, first: Boolean = true, parentSpacing: Dp = 0.dp)
object SectionHeaderDefaults { val ContentGap: Dp; val GroupGap: Dp }
val LocalSharedTransitionScope: ProvidableCompositionLocal<SharedTransitionScope?>
@Composable fun Modifier.sharedCardBounds(key: Any, isExpanded: Boolean = false, cardCornerRadius: Dp = 20.dp): Modifier
```

本区域消费：`core/ui/theme`（`LoomaTokens`、`LoomaTypography`、`LoomaPreviewTypography`），`core/ui/components`（`pageMargin`、`rememberDelayedVisibility`），`:markdown-core`（`PreparedMarkdown`、`WikiImageFlavour`、`WikiLinks`、`MathSpan`）。

调用方需要做的改动（在各自 feature 的迁移步骤里做）：
- note：`MarkdownBody(wiki = ...)` 改 `wikiTargets = remember(wiki) { WikiTargets { wiki.resolve(it) != null } }`；两个 image resolver local 合并成一个 `ImageSourceResolver`；`noteSharedBounds(noteSharedBoundsKey(...), isExpanded = true)` 改 `sharedCardBounds(noteId, isExpanded = true)`。
- home：`LoomaAsyncImage` 改 `AsyncImage(model = rememberImageRequest(...))`；`LoomaMarkdown` 改 `MarkdownPreview`；`noteSharedBounds(...)` 改 `sharedCardBounds(note.id)`；`formatFileSize` 改 `Formatter.formatFileSize`。
- agent、search、sync：`LoomaMarkdown` 改 `MarkdownPreview`，`formatFileSize` 改 `Formatter.formatFileSize`。

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 | 被 import 的符号 | 打破办法 |
|---|---|---|
| `ui/markdown/LoomaMarkdown.kt` | `domain.wiki.WikiContext` | 换成本包 `WikiTargets` 接口 |
| `ui/markdown/MarkdownBody.kt` | `domain.wiki.WikiContext` | 同上，参数改 `wikiTargets` |
| `ui/markdown/MarkdownImage.kt` | `domain.markdown.ImageSize`、`ImageSource` | 类型搬到 `core/model` |
| `ui/markdown/LoomaMarkdownImage.kt` | `domain.markdown.splitImageSize` | 同上 |
| `ui/image/LoomaAsyncImage.kt` | `domain.markdown.ImageSource` | 同上 |
| `ui/components/SharedTransition.kt` | 无 import，但函数名和 key 带笔记语义 | 改名 `sharedCardBounds`，key 用 `NoteId` |

`domain.markdown.ImageSource` 本身在 app 的 domain 层，不是 feature，但它和笔记概念 `ImageContext` 同文件。拆开后 core 不再碰笔记概念。

`ui/markdown` 和 `ui/image` 不 import 任何 settings、repository 或 feature 包。没有可行性阻碍。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。
2. `.\gradlew.bat check` 通过。`verifyTypography` 的豁免目录已是 `core/ui/theme/` 和 `core/ui/markdown/`（`app/build.gradle.kts` 第 163 行），迁移后 Markdown 渲染里的字体写法不会报错。迁移后旧的 `ui/markdown/` 目录必须删空，否则它不在豁免列表里会报错。
3. 在 app 上看：
   - 笔记阅读页：标题、列表、任务复选框（点一下能勾选并保存）、表格横向滚动、代码块、引用、行内和块级公式都正常。
   - `[[已存在]]` 是主题色下划线，`[[不存在]]` 是灰色下划线，点击能跳转。
   - 本地图片和 `![[x.png|200]]` 按尺寸显示；把图片文件改名后显示"重试"，改回再点重试能加载出来。
   - 首页卡片的 Markdown 预览和封面图不变；从卡片点进笔记、返回，容器变换动画仍在。
   - 文件属性对话框、回收站、同步设置里的时间和大小格式不变。
4. 搜索确认旧符号已清零：`git grep -n -E "LocalMarkdownLayoutSpec|noteSharedBoundsKey|LoomaAsyncImage|LocalImageSourceRetryResolver|formatFileSize|domain\.wiki\.WikiContext" -- app/src/main/java/com/example/looma/core` 应无结果。

### 未证实

- `LocalMarkdownLayoutSpec` 无读取方，是按 `git grep LocalMarkdownLayoutSpec` 只看到定义和两处 `provides` 得出的。没有检查 mikepenz 库是否通过反射或同名 local 读取它（可能性很低，它是本项目自定义的 local）。
- 把 `NoteId` 直接作为共享元素 key，依据是 `NoteId` 为 data class 且字段只有 `vaultId` 和 `path`（`domain/model/Note.kt` 第 13 行）。没有运行验证动画。
- `ImageContext` 最终落在 `core/note` 还是 `feature/note`，取决于 第 7 步 对 `NoteFileStore` 的设计。
- `WikiTargets` 用 `remember(wiki)` 包装后，重组次数与原来一致，是按 `remember` key 推断，未测量。

---

## 第 9 步：core/s3 与 core/security

本步把 `main` 的 `data/s3/` 和 `data/settings/S3CredentialCipher.kt` 迁到 core，删除 `data/image/S3Signer.kt`。目标是让 core 不再认识 sync 和 imagebed 的任何类型。

前置：`core/ui/components` 已迁移（`DelayedLoadingIndicator`）。本步不依赖 core/note。

顺序提示：imagebed 编号是第 11 步，但它消费本步的 `core/s3`、`core/security`。建议先做本步再做第 11 步。如果坚持按编号执行，第 11 步先 import 旧的 `data.s3.*` 和 `data.settings.S3CredentialCipher`，本步完成后再改 import。见"反向依赖与可行性"。

目标结构：

```
core/http/LoomaHttpClient.kt
core/s3/S3EndpointConfig.kt
core/s3/S3RequestSigner.kt
core/s3/S3XmlParser.kt
core/s3/S3Client.kt
core/s3/S3EndpointPreferences.kt   (新增)
core/s3/ui/S3SettingsComponents.kt (原 feature/settings/S3SettingsComponents.kt)
core/security/CredentialCipher.kt
```

### data/s3/LoomaHttpClient.kt -> core/http/LoomaHttpClient.kt

- **来源 -> 目标**：`data/s3/LoomaHttpClient.kt` -> `core/http/LoomaHttpClient.kt`。偏离 原计划表格（表格写在 core/s3）。原因见下。
- **用途**：构造全 app 共用的 Ktor `HttpClient`（OkHttp 引擎）。关闭重定向，`expectSuccess = false`，连接超时 15 s，读写 60 s，不限总时长。
- **依赖**：无项目内代码。
- **使用方**：`LoomaApp.kt:69`（`httpClient`，再传给 `KtorApiClient`、`ImageUploader`、`SyncRepository`）；`data/image/ImageUploader.kt:57` 把它当默认参数值。
- **是否有必要存在**：有。它给"Looma 的 HTTP 行为"命名，并被 S3 和 agent 的 API 客户端两处使用。
- **问题与改法**：
  - agent 的 `KtorApiClient` 也用它。放在 `core/s3` 会让 agent 为了一个 HTTP 客户端依赖 S3 包。改法：放 `core/http`，名字如实。若操作者坚持 原计划表格，放 `core/s3` 也不破坏依赖方向，只是包名不准。
  - `ImageUploader(httpClient = createLoomaHttpClient())` 的默认值会在漏传时再建一个客户端。改法：删除默认值，由 `LoomaApp` 传入（见第 11 步）。

### data/s3/S3EndpointConfig.kt -> core/s3/S3EndpointConfig.kt

- **来源 -> 目标**：同名迁到 `core/s3`。`targetKey` 拆到 sync。
- **用途**：一个 S3 兼容端点的连接参数：endpoint、region、bucket、access key、secret key、path-style。`isConfigured` 判断五个字符串字段都非空。`targetKey(prefix)` 把规范化端点、bucket 和同步前缀哈希成 sync 状态表的主键。
- **依赖**：`domain.sync.RemotePrefix`、`S3RequestSigner`。
- **使用方**：`S3Client`、`S3RequestSigner`、`data/image/ImageBedUploader.kt`、`ImageLinkFormatter.kt`、`S3Signer.kt`、`data/sync/SyncEngine.kt`、`SyncRepository.kt`（经 `toEndpointConfig()`）。
- **是否有必要存在**：有。它是 core/s3 全部请求的参数类型。
- **问题与改法**：
  - `targetKey(prefix: RemotePrefix)` 让 core 依赖 sync 的领域类型，并且"同步目标的身份"是 sync 的概念。改法：移到 sync，写成 `internal fun S3EndpointConfig.syncTargetKey(prefix: RemotePrefix): String`（第 15 步）。它需要的 `S3RequestSigner.parseEndpoint`、`sha256Hex` 保持 public。
  - `S3SyncConfig` 和 `S3ImageBedConfig` 各自复制了这六个字段和同一份 `isConfigured`，再在四处写 `toEndpointConfig()`（`SyncEngine.kt:66`、`ImageBedUploader.kt:189`、`S3Signer.kt:65`、`ImageLinkFormatter.kt:18`）。改法：两个配置改为组合 `val s3: S3EndpointConfig`，四个转换函数全部删除。
  - `data class` 的 `toString()` 会打印 `secretKey`。`main` 没有发现打印它的地方。改法：覆盖 `toString()`，隐去 `accessKey` 和 `secretKey`。这是 secure-by-default 的小改动，可选。
  - 把 `internal` 改成 public。core 被多个 feature 使用，`internal` 在单 Gradle 模块里本来就不限制访问。

### data/s3/S3RequestSigner.kt -> core/s3/S3RequestSigner.kt

- **来源 -> 目标**：同名迁到 `core/s3`。
- **用途**：AWS SigV4 签名。解析 endpoint（补 https、去尾斜杠、默认端口归一），按 path-style 或 virtual-hosted 拼请求 URL 和 canonical URI，计算签名并返回带 `Authorization` 等头的 `SignedS3Request`。附带 `sha256Hex`、`hex`、`encodePath`、`encodeSegment` 和公开对象 URL 的拼法 `objectUrl`。
- **依赖**：`S3EndpointConfig`。
- **使用方**：`S3Client`、`S3EndpointConfig`、`data/image/ImageBedUploader.kt`（`sha256Hex`、`hex`）、`ImageLinkFormatter.kt`（`objectUrl`、`parseEndpoint`、`encodePath`、`encodeSegment`）、`S3Signer.kt`、`data/sync/SyncLocalStore.kt`（`hex`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - `objectUrl(config, key, publicBaseUrl)` 的 `publicBaseUrl` 参数只有死代码 `S3Signer` 传非空值。同时 `ImageLinkFormatter.buildPublicUrl` 在 `encodeUrl = false` 时把 `objectUrl` 的 path-style / virtual-hosted 分支抄了一遍（`ImageLinkFormatter.kt:29-36`）。改法：签名改为 `objectUrl(config, objectKey, encodeKey: Boolean = true)`，删 `publicBaseUrl`。imagebed 自己处理公共域名，否则调 `objectUrl(..., encodeKey = encodeUrl)`。
  - `ImageUploader.kt` 自己又写了一个 `sha256Hex`（`ImageUploader.kt:150`）。改法：imagebed 统一调 `S3RequestSigner.sha256Hex`（第 11 步）。
  - 其余无，原样迁移，只改 package/import。

```kotlin
object S3RequestSigner {
    fun objectUrl(config: S3EndpointConfig, objectKey: String, encodeKey: Boolean = true): String
    // parseEndpoint, sign, sha256Hex, hex, encodePath, encodeSegment 签名不变
}
```

### data/s3/S3XmlParser.kt -> core/s3/S3XmlParser.kt

- **来源 -> 目标**：同名迁到 `core/s3`。
- **用途**：用 SAX 解析 `ListObjectsV2` 响应（对象列表、是否截断、续页 token）和 S3 错误体（`Code`、`Message`）。关闭外部实体和 DTD 加载，防 XXE。
- **依赖**：无项目内代码。
- **使用方**：`S3Client`。
- **是否有必要存在**：有。
- **问题与改法**：`S3ErrorPayload.requestId` 只被赋值，没有读者。改法：删字段和 `RequestId` 分支。其余原样迁移。

### data/s3/S3Client.kt -> core/s3/S3Client.kt

- **来源 -> 目标**：同名迁到 `core/s3`。
- **用途**：基于 Ktor 的 S3 操作：测试连接（列 1 个对象）、分页列全部对象、HEAD、流式下载到临时文件再原子移动（边下边算 SHA-256，超限即中止）、流式上传文件、上传字节、带 ETag 前置检查的删除。HTTP 错误按状态码和 S3 错误码映射成 `S3ErrorKind`，IO 异常映射成 `Network`。
- **依赖**：`S3EndpointConfig`、`S3RequestSigner`、`S3XmlParser`、`domain.sync.RemotePrefix`、`domain.sync.SyncFileFilter`。
- **使用方**：`data/sync/SyncRepository.kt:59`、`SyncEngine.kt`、`data/image/ImageBedUploader.kt:33/97`、`data/sync/SyncWorker.kt`（`S3Exception`、`S3ErrorKind`）、`feature/settings/S3SettingsComponents.kt`（`S3Exception`、`S3ErrorKind`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 反向依赖 sync：`testConnection`、`listAllObjects` 收 `RemotePrefix`；`downloadToFile`、`uploadFile` 的 `maxBytes` 默认值是 `SyncFileFilter.MAX_SYNC_FILE_BYTES`。imagebed 为了调 `testConnection` 也被迫 import `RemotePrefix`（`ImageBedUploader.kt:10`）。改法：前缀改成 `prefix: String`；`maxBytes` 去掉默认值，由调用方传。sync 传 `prefix.value` 和 `SyncFileFilter.MAX_SYNC_FILE_BYTES`。
  - 错误文案 `"File exceeds max sync size"` 写死了 sync。改法：改成 `"File exceeds max size ($maxBytes bytes)"`。
  - 什么错误算瞬时错误，在 `SyncEngine.kt` 的 `TRANSIENT_S3_ERROR_KINDS` 和 `SyncWorker.kt:58-62` 各写了一次（`Network`、`RateLimited`、`ServerError`）。改法：在 `S3ErrorKind` 上加 `val isTransient`，两处都用它。
  - `S3Client` 无状态，但 `ImageBedUploader` 每次调用都 `S3Client(httpClient)` 新建，`SyncRepository` 自己也建一个。改法：`LoomaApp` 建一个 `s3Client`，传给 `SyncModule` 和 `ImageBedModule`。
  - `deleteObject(expectedEtag)` 是先 HEAD 再 DELETE，两步之间远端可能变化。`main` 已有此行为，不在本步修。
  - 类型都改 public（理由同上）。

```kotlin
enum class S3ErrorKind {
    InvalidConfig, AuthFailed, BucketNotFound, ClockSkew, NotFound, PreconditionFailed,
    RateLimited, ServerError, ClientError, Network, InvalidResponse, FileTooLarge;

    val isTransient: Boolean get() = this == Network || this == RateLimited || this == ServerError
}

class S3Client(private val httpClient: HttpClient) {
    suspend fun testConnection(config: S3EndpointConfig, prefix: String)
    suspend fun listAllObjects(config: S3EndpointConfig, prefix: String): List<S3ObjectSummary>
    suspend fun headObject(config: S3EndpointConfig, objectKey: String): S3ObjectHead?
    suspend fun downloadToFile(
        config: S3EndpointConfig,
        objectKey: String,
        destinationFile: File,
        maxBytes: Long,
        expectedEtag: String? = null,
    ): S3DownloadResult
    suspend fun uploadFile(
        config: S3EndpointConfig,
        objectKey: String,
        file: File,
        contentType: String,
        maxBytes: Long,
        condition: S3PutCondition = S3PutCondition.Unconditional,
        mtimeMillis: Long? = null,
    ): S3PutResult
    suspend fun uploadBytes(
        config: S3EndpointConfig,
        objectKey: String,
        bytes: ByteArray,
        contentType: String,
        condition: S3PutCondition = S3PutCondition.Unconditional,
        extraHeaders: Map<String, String> = emptyMap(),
    ): S3PutResult
    suspend fun deleteObject(config: S3EndpointConfig, objectKey: String, expectedEtag: String? = null)
}
```

### data/image/S3Signer.kt -> 删除

- **来源 -> 目标**：删除。
- **用途**：给图床用的签名门面。`Endpoint` 是 `S3RequestSigner.Endpoint` 的副本（少一个 `effectivePort` 计算），`SignedS3Put` 是 `SignedS3Request` 的子集，`signPut` 和 `objectUrl` 只把 `S3ImageBedConfig` 转成 `S3EndpointConfig` 再调 `S3RequestSigner`。
- **依赖**：`S3EndpointConfig`、`S3RequestSigner`、`data.settings.S3ImageBedConfig`。
- **使用方**：`main` 的 `app/src/main` 里没有。只有 `app/src/test/.../S3SignerIntegrationTest.kt` 用它。图床上传实际走 `ImageBedUploader` -> `S3Client.uploadBytes`。
- **是否有必要存在**：没有。它是 `S3RequestSigner` 的重复，只转发参数，且是死代码。
- **问题与改法**：与 `data/s3/S3RequestSigner.kt` 重复。改法：删除整个文件。`S3SignerIntegrationTest` 按 架构规则 不写测试，一并删除或改测 `S3RequestSigner`（不在本步范围）。

### feature/settings/S3SettingsComponents.kt -> core/s3/ui/S3SettingsComponents.kt

- **来源 -> 目标**：`feature/settings/S3SettingsComponents.kt` -> `core/s3/ui/S3SettingsComponents.kt`。
- **用途**：sync 和 imagebed 两个设置页共用的 S3 表单件：单行输入框 `S3ConfigTextField`、"测试连接"按钮行 `S3TestConnectionRow`、测试结果 `S3TestFeedback`、测试状态 `S3ConnectionTestState`，以及把异常映射成文案的 `s3ErrorMessageRes`、`s3ErrorDetailFor`、`s3FailureMessage`。
- **依赖**：`data.s3.S3ErrorKind`、`S3Exception`、`ui.components.DelayedLoadingIndicator`、`LoomaIcon`、`R`。
- **使用方**：`SyncConfigSheet.kt`、`SyncSettingsScreen.kt`、`SyncSettingsViewModel.kt`、`SyncPreviewSheet.kt`、`ImageBedConfigSheet.kt`、`ImageBedSettingsScreen.kt`、`ImageBedSettingsViewModel.kt`。
- **是否有必要存在**：有。两处 feature 共用，有布局和映射行为。
- **问题与改法**：
  - 放在任一 feature 里，另一个就要依赖它的内部实现。放 `core/ui` 又会让 core/ui 依赖 core/s3（`S3Exception`）。改法：放 `core/s3/ui`。core/s3 依赖 core/ui 是 core 之间向下的依赖。
  - `LoomaIcon` 已删除。改法：`Icon(painterResource(R.drawable.ic_cloud_done), null, tint = ..., modifier = ...)`，`ic_warning` 同理。
  - 改 public（`internal` 去掉）。
  - 文案资源名仍叫 `settings_sync_*`，imagebed 也在用。资源名不改，避免改两份 `strings.xml`。

### data/settings/S3CredentialCipher.kt -> core/security/CredentialCipher.kt

- **来源 -> 目标**：`data/settings/S3CredentialCipher.kt` -> `core/security/CredentialCipher.kt`，改名 `CredentialCipher`。
- **用途**：用 Android Keystore 里的 AES-256-GCM 密钥加解密短文本。密文格式是 Base64(12 字节 IV + 密文 + 16 字节 tag)。密钥按别名区分，首次加密时生成。密钥永久失效时，`replaceInvalidKey = true` 会删掉旧密钥换新的。解密的任何失败都返回 `null`。
- **依赖**：无项目内代码（`org.json.JSONArray` 是平台类）。
- **使用方**：`data/settings/SettingsPreferences.kt:80/83/138/159/170/261`（图床与同步凭据），`data/assistant/api/ApiConnectionStore.kt:57/60/136`（API key）。
- **是否有必要存在**：有。三个 feature 使用。
- **问题与改法**：
  - 名字和常量绑了 S3：`DEFAULT_KEY_ALIAS`（图床）、`SYNC_KEY_ALIAS`、`API_KEYS_ALIAS` 都在这个对象里，core 因此知道三个 feature。改法：删三个常量，别名由各 feature 自己定义：imagebed `"looma_s3_credentials_v1"`，sync `"looma_sync_s3_credentials_v1"`，agent `"looma_api_keys_v1"`。别名字符串不变，Keystore 里已有的密钥继续可用。
  - `encrypt(accessKey, secretKey)` / `decrypt(): Pair` 把一对 S3 凭据编码成 JSON 数组。这是 S3 概念，不是通用加密。改法：从 `CredentialCipher` 移到 `core/s3/S3EndpointPreferences.kt`（见下节）。`CredentialCipher` 只留文本版。
  - `replaceInvalidKey = false` 只有 `SettingsPreferences.migrateS3Credentials` 传（明文凭据迁移）。架构规则 不写迁移，各 feature 改用新的 DataStore 文件，这个迁移随之删除。剩下的调用方都传 `true`。改法：删参数，固定为替换失效密钥。
  - `generateKey(keyAlias = DEFAULT_KEY_ALIAS)` 的默认值删掉。

```kotlin
object CredentialCipher {
    fun encrypt(plaintext: String, keyAlias: String): String      // 失败抛 IOException
    fun decrypt(encoded: String, keyAlias: String): String?       // 任何失败返回 null
}
```

### 新增 core/s3/S3EndpointPreferences.kt

- **来源 -> 目标**：新文件。内容来自 `SettingsPreferences.kt` 里 S3 相关的读写：`replaceEncryptedCredentials`、凭据解密与 `credentialsUnavailable` 判断，以及 `S3CredentialCipher.encrypt/decrypt` 的 JSON 数组编码。
- **用途**：在任意 Preferences DataStore 里读写一个 `S3EndpointConfig`。endpoint、region、bucket、path-style 明文存，access key 和 secret key 合成一个 JSON 数组后经 `CredentialCipher` 加密存一个键。读的时候报告"有密文但解不开"（`credentialsUnavailable`）。
- **依赖**：`core/security/CredentialCipher`、`S3EndpointConfig`、DataStore Preferences。
- **使用方**（迁移后）：sync 的 `SyncConfigStore`、imagebed 的 `ImageBedConfigStore`。
- **是否有必要存在**：有。两个 feature 需要完全相同的加密存储规则，`main` 里这段逻辑在 `SettingsPreferences` 里写了两份（图床 `replaceS3Credentials`、同步 `replaceEncryptedCredentials`）。
- **问题与改法**：键名由调用方给，保持 `main` 的键名字符串，见各 feature 章节。两个 feature 的默认值不同（图床 `pathStyle` 默认 `true`，同步默认 `false`；region 都默认 `"auto"`），所以默认值由调用方传。

```kotlin
class S3EndpointKeys(
    val endpoint: Preferences.Key<String>,
    val region: Preferences.Key<String>,
    val bucket: Preferences.Key<String>,
    val credentials: Preferences.Key<String>,
    val pathStyle: Preferences.Key<Boolean>,
    val keyAlias: String,
)

data class StoredS3Endpoint(
    val config: S3EndpointConfig,
    val credentialsUnavailable: Boolean,
)

fun Preferences.readS3Endpoint(keys: S3EndpointKeys, defaultPathStyle: Boolean): StoredS3Endpoint
fun MutablePreferences.writeS3Endpoint(keys: S3EndpointKeys, config: S3EndpointConfig)
```

`writeS3Endpoint` 在 access key 与 secret key 都为空时删除密文键，否则写入新密文。这与 `main` 的 `replaceEncryptedCredentials` 相同。

### 对外契约

本区域暴露：

```kotlin
// core/http
fun createLoomaHttpClient(): HttpClient

// core/s3
data class S3EndpointConfig(endpoint, region, bucket, accessKey, secretKey, pathStyle) { val isConfigured: Boolean }
object S3RequestSigner { parseEndpoint, sign, objectUrl(config, key, encodeKey), sha256Hex, hex, encodePath, encodeSegment }
class S3Client(httpClient)           // 方法见上
class S3Exception(kind, statusCode, s3Code, message, cause) : IOException
enum class S3ErrorKind { ...; val isTransient: Boolean }
sealed interface S3PutCondition { Unconditional; IfNotExists; IfMatch(etag) }
data class S3ObjectSummary / S3ObjectHead / S3PutResult / S3DownloadResult
class S3EndpointKeys; data class StoredS3Endpoint
fun Preferences.readS3Endpoint(...); fun MutablePreferences.writeS3Endpoint(...)

// core/s3/ui
sealed interface S3ConnectionTestState { Idle; Testing; Succeeded; Failed(messageRes, detail) }
@Composable fun S3ConfigTextField(state, label, modifier, isError, supportingText)
@Composable fun S3TestConnectionRow(testState, enabled, onTestClick, modifier)
@Composable fun S3TestFeedback(testState, modifier)
@Composable fun s3FailureMessage(@StringRes messageRes: Int, detail: String?): String
@StringRes fun s3ErrorMessageRes(error: Throwable): Int
fun s3ErrorDetailFor(error: Throwable, @StringRes messageRes: Int): String?

// core/security
object CredentialCipher { encrypt(plaintext, keyAlias); decrypt(encoded, keyAlias) }
```

本区域消费：`core/ui/components` 的 `DelayedLoadingIndicator`。

`LoomaApp` 新增：

```kotlin
internal val httpClient by lazy { createLoomaHttpClient() }
private val s3Client by lazy { S3Client(httpClient) }
```

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 | 越界的 import | 打破办法 |
|---|---|---|
| `data/s3/S3Client.kt` | `domain.sync.RemotePrefix`、`domain.sync.SyncFileFilter` | 前缀改 `String`，`maxBytes` 由调用方传 |
| `data/s3/S3EndpointConfig.kt` | `domain.sync.RemotePrefix` | `targetKey` 移到 sync，改名 `syncTargetKey` |
| `data/settings/S3CredentialCipher.kt` | 无 import 越界，但三个别名常量属于三个 feature | 常量移到各 feature |
| `feature/settings/S3SettingsComponents.kt` | 放在 settings 里，被 sync、imagebed 使用 | 移到 `core/s3/ui` |
| `data/image/ImageBedUploader.kt` | `domain.sync.RemotePrefix`（imagebed -> sync） | 随 `S3Client` 改 `String` 前缀消失（第 11 步落地） |

没有可行性阻碍。

顺序问题（不是设计阻碍）：第 11 步 imagebed 早于本步。两种做法：

1. 推荐：先执行本步，再执行第 11 步。本步只依赖 `core/ui/components`，可以提前。
2. 按编号执行：第 11 步里 imagebed 暂时 import `data.s3.*`、`data.settings.S3CredentialCipher`，并按本节改好 `S3Client` 的前缀参数（否则 imagebed 仍要 import `domain.sync.RemotePrefix`）。本步完成后把 import 换成 `core.*`。

`S3CredentialCipher` 在第 11 步（imagebed）、第 15 步（sync）和 agent 一节之前都还被 `SettingsPreferences`、`ApiConnectionStore` 使用。本步先建 `core/security/CredentialCipher`，旧对象改成转发到新对象并保留别名常量，等三处都迁完再删旧文件。这是本步唯一的过渡代码。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。
2. `git grep -n -E "domain\.sync|feature\." -- app/src/main/java/com/example/looma/core/s3 app/src/main/java/com/example/looma/core/security app/src/main/java/com/example/looma/core/http` 无输出。
3. `git grep -n "S3Signer\b" -- app/src/main` 无输出。
4. `git grep -n -E "DEFAULT_KEY_ALIAS|SYNC_KEY_ALIAS|API_KEYS_ALIAS" -- app/src/main/java/com/example/looma/core` 无输出。
5. 在 app 上：图床设置页"测试连接"对一个可用的 S3（debug 构建可用 `10.0.2.2` 上的 MinIO）显示成功；同步设置页"测试连接"同样成功；填错 secret key 时显示认证失败文案。
6. 迁移各 feature 的 DataStore 之后，旧的图床和同步凭据不会自动带过来，需要重新填写。这是 架构规则"不写迁移"的预期结果。

### 未证实

- `S3EndpointConfig` 等配置对象的 `toString()` 没有被日志打印。我只搜了 `Log.` 调用附近，没有逐个确认异常消息里不含配置对象。
- Keystore 别名字符串不变时，旧密钥在新 DataStore 里仍能解密新写入的密文。这只依赖别名，我推断成立，未在设备上验证。
- `KtorApiClient` 对 `followRedirects = false` 没有额外要求。我没读它的调用细节，迁到 `core/http` 不改行为，所以不影响结论。

---

## 第 11 步：imagebed

本步把图片插入整体迁到 `feature/imagebed`：读取用户选的图片、识别格式、压缩、按模板命名、写本地附件或上传 S3 图床、按格式生成插入笔记的 markdown 片段，以及图床设置页和设置总页的图床摘要。对外只暴露 `ImageInserter`，note 编辑器通过它插图。图床配置从全局 `SettingsRepository` 移到 imagebed 自己的 DataStore。本地附件的落盘规则（附件目录、去重、引用格式）属于笔记文件，移到 core/note。

前置与顺序：

- core/note（第 7 步）已提供 `writeAttachment`（签名见"对外契约"）。
- 本步消费第 9 步的 `core/s3`、`core/s3/ui`、`core/security`。第 9 步排在本步之前，所以这里直接使用新位置。
- `core/ui/components` 已有 `SettingsSwitchRow`、`rememberExpandedSheetState`（90-settings 一节）。若 settings 一节晚于本步，先 import `feature.settings` 的旧位置。

目标结构：

```
feature/imagebed/
  ImageBedModule.kt
  api/ImageInserter.kt
  data/ImageBedConfig.kt          (原 data/settings/ImageUploadSettings.kt，拆为连接与选项)
  data/ImageBedConfigStore.kt     (新增，DataStore looma_imagebed)
  data/ImageFormatSniffer.kt
  data/ImageCompressor.kt
  data/ImageNaming.kt
  data/ImageLinkFormatter.kt
  data/ImageBedUploader.kt
  data/DefaultImageInserter.kt    (原 data/image/ImageUploader.kt 的读取与分流部分)
  ui/ImageBedSettingsScreen.kt
  ui/ImageBedSettingsViewModel.kt
  ui/ImageBedConfigSheet.kt
  ui/ImageBedSettingsEntry.kt     (原 SettingsScreen.imageBedSummaryText)
```

`data/image/ImageUploader.kt` 的附件函数（`resolveAttachmentDirectory`、`selectAttachmentFile`、`resolveAttachmentReference`、`extractTopLevelJsonString` 等）移到 core/note。`data/image/S3Signer.kt` 在第 9 步删除。

公开给其他区域的只有 `api/` 包、`ImageBedModule`、`ImageBedSettingsRoute`、`ImageBedSettingsViewModel`、`ImageBedSettingsEntry`、`ImageBedSettingsEntryViewModel`。其余 `internal`。

### 新增 feature/imagebed/api/ImageInserter.kt

- **来源 -> 目标**：新文件。替代 `data/image/ImageUploader.kt` 的公开类型 `ImageUpload`、`ImageUploadFailure`、`ImageUploadException`，以及 `feature/note/NoteViewModel.kt:239-243` 里"按上传结果拼 `![[name]]` 或用片段"的逻辑和 `NoteViewModel.kt:639-646` 的失败映射。
- **用途**：note 编辑器插入图片的唯一入口。给一张图片的 `Uri` 和目标笔记，返回要插进正文的 markdown，或一个失败原因。片段格式（`![[x]]`、`![](url)`、HTML、自定义）完全由 imagebed 决定。
- **依赖**：`android.net.Uri`、core/model 的 `NoteId`。
- **使用方**（迁移后）：`feature/note` 的 `NoteViewModel`。
- **是否有必要存在**：有。它是 note 与 imagebed 之间的 api（架构规则 规则 2）。
- **问题与改法**：
  - `main` 的 `NoteViewModel` 把整个 `AppSettings` 传给 `ImageUploader.upload`（`NoteViewModel.kt:238-239`），note 因此读到图床配置。改法：配置由 imagebed 自己读，api 不带配置参数。
  - `main` 的 `ImageUploadFailure` 有 `ReadFailed`、`StorageFailed` 两项，note 把它们映射到同一个 `NoteImageError.Storage`（`NoteViewModel.kt:643`）。改法：api 只留 `Storage`。note 对其他异常显示 `Unknown`（`NoteViewModel.kt:256-259`），所以 api 加 `Unknown`。
  - 签名采用 50-note 一节的定义，不改名。

```kotlin
interface ImageInserter {
    suspend fun insert(image: Uri, note: NoteId): ImageInsertResult
}

sealed interface ImageInsertResult {
    data class Inserted(val markdown: String) : ImageInsertResult
    data class Failed(val failure: ImageInsertFailure, val detail: String? = null) : ImageInsertResult
}

enum class ImageInsertFailure { NotConfigured, UnsupportedImage, ImageTooLarge, Storage, Network, Rejected, Unknown }
```

`insert` 吞掉除 `CancellationException` 外的全部异常，统一变成 `Failed`。note 不再需要 `try/catch`。

### data/settings/ImageUploadSettings.kt -> feature/imagebed/data/ImageBedConfig.kt

- **来源 -> 目标**：`data/settings/ImageUploadSettings.kt` -> `feature/imagebed/data/ImageBedConfig.kt`。`S3ImageBedConfig` 拆成连接配置和上传选项两部分，新增汇总类 `ImageBedSettings`。
- **用途**：`ImageUploadTarget` 选择本地附件还是图床。`ImageLinkFormat` 选择插入片段的格式。`S3ImageBedConfig` 是图床连接：S3 端点、对象前缀、公共访问域名、是否 `public-read`。`ImageUploadOptions` 是上传选项：命名模板、链接格式与自定义模板、URL 后缀、是否编码 URL、是否覆盖同名、是否压缩、压缩质量、是否转 WebP。
- **依赖**：`core/s3.S3EndpointConfig`。
- **使用方**：`AppSettings.kt:13-14`、`SettingsRepository.kt:31-52/87-93`、`SettingsPreferences.kt:197-248`、`data/image/ImageBedUploader.kt`、`ImageLinkFormatter.kt`、`ImageUploader.kt`、`S3Signer.kt`、`feature/settings/ImageBed*.kt`、`SettingsScreen.kt:391-401`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 六个连接字段和 `isConfigured` 与 `S3SyncConfig`、`S3EndpointConfig` 重复，`toEndpointConfig()` 在 `ImageBedUploader.kt:189`、`S3Signer.kt:65`、`ImageLinkFormatter.kt:18` 各写了一份。改法：组合 `val s3: S3EndpointConfig`，三份转换删除。
  - `main` 有两个写入口：配置表单保存整个 `S3ImageBedConfig`（`SettingsPreferences.saveS3ImageBed` 写全部 18 个键），选项开关只改选项（`updateS3ImageBedOptions`，不碰凭据以免每次解密）。表单保存时，选项值来自打开表单那一刻的 `config.copy(...)`（`ImageBedConfigSheet.kt:72`）。表单打开期间改了选项也会被旧值覆盖，但表单盖住了选项区，实际很难触发。改法：拆成 `S3ImageBedConfig`（表单写）和 `ImageUploadOptions`（开关写），两个写入口各写各的键，覆盖问题随之消失。
  - `compressQuality` 的 `coerceIn(10, 100)` 在读取（`SettingsRepository.kt:49`、`SettingsPreferences.kt:242`）、写入（`ImageBedSettingsViewModel.kt:121`）、使用（`ImageBedUploader.kt:73`）各做一次。改法：只在 store 读取时夹一次。
  - `s3CredentialsUnavailable` 和 `isLoaded` 从 `AppSettings` 移来。`isLoaded` 删除，改由 ViewModel 的 `null` 初值表示（90-settings 一节）。

```kotlin
enum class ImageUploadTarget { LocalAttachment, ImageBed }
enum class ImageLinkFormat { Markdown, Html, PlainUrl, Custom }

internal data class S3ImageBedConfig(
    val s3: S3EndpointConfig = S3EndpointConfig(region = "auto", pathStyle = true),
    val pathPrefix: String = "",
    val publicBaseUrl: String = "",
    val publicRead: Boolean = false,
)

internal data class ImageUploadOptions(
    val namingTemplate: String = DEFAULT_NAMING_TEMPLATE,
    val linkFormat: ImageLinkFormat = ImageLinkFormat.Markdown,
    val customLinkTemplate: String = DEFAULT_CUSTOM_LINK_TEMPLATE,
    val urlSuffix: String = "",
    val encodeUrl: Boolean = true,
    val overwriteExisting: Boolean = true,
    val compressEnabled: Boolean = false,
    val compressQuality: Int = DEFAULT_COMPRESS_QUALITY,
    val convertToWebp: Boolean = false,
) {
    companion object {
        const val DEFAULT_NAMING_TEMPLATE = "{sha256}.{extName}"
        const val DEFAULT_CUSTOM_LINK_TEMPLATE = "![{alt}]({url})"
        const val DEFAULT_COMPRESS_QUALITY = 85
    }
}

internal data class ImageBedSettings(
    val target: ImageUploadTarget,
    val connection: S3ImageBedConfig,
    val options: ImageUploadOptions,
    val credentialsUnavailable: Boolean,
) {
    val isConfigured: Boolean get() = !credentialsUnavailable && connection.s3.isConfigured
}
```

`ImageUploadTarget`、`ImageLinkFormat` 保持 public，因为 `ImageBedSettingsScreen` 的公开 Route 不暴露它们，也可以改 `internal`。迁移时两者都可以，选 `internal` 更严。

### 新增 feature/imagebed/data/ImageBedConfigStore.kt

- **来源 -> 目标**：新文件。内容来自 `SettingsPreferences.kt` 的图床字段读取、`saveImageUploadTarget`、`saveS3ImageBed`、`updateS3ImageBedOptions`，以及 `SettingsRepository.kt:31-52` 的映射。
- **用途**：imagebed 自己的 Preferences DataStore，文件名 `looma_imagebed`。读出 `ImageBedSettings`，分别保存上传目标、连接配置、上传选项。凭据经 `core/s3` 的 `readS3Endpoint` / `writeS3Endpoint` 加密，别名 `looma_s3_credentials_v1`（与 `main` 相同）。
- **依赖**：`core/s3.S3EndpointKeys`、`readS3Endpoint`、`writeS3Endpoint`、DataStore。
- **使用方**（迁移后）：`DefaultImageInserter`、`ImageBedSettingsViewModel`、`ImageBedSettingsEntryViewModel`。
- **是否有必要存在**：有。架构规则 第 6 条。
- **问题与改法**：
  - 键名沿用 `main` 的字符串（`key_image_upload_target`、`key_s3_endpoint`、`key_s3_region`、`key_s3_bucket`、`key_s3_credentials_v1`、`key_s3_path_prefix`、`key_s3_public_base_url`、`key_s3_path_style`、`key_s3_public_read`、`key_s3_naming_template` 到 `key_s3_convert_to_webp`），与 90-settings 一节的表一致。文件是新的，旧配置不带过来。
  - 明文凭据迁移 `migrateS3Credentials`（`SettingsPreferences.kt:127-148`）和明文键 `key_s3_access_key`、`key_s3_secret_key` 删除。架构规则 不写迁移。
  - `main` 的 `saveS3ImageBed`、`updateS3ImageBedOptions` 包了 `withContext(Dispatchers.IO)`。DataStore 的 `edit` 自己在 IO 上执行，但 `writeS3Endpoint` 里的 Keystore 加密在调用线程上跑。改法：`saveConnection` 保留 `withContext(Dispatchers.IO)`，`updateOptions` 去掉。

```kotlin
internal class ImageBedConfigStore(context: Context) {
    val settings: Flow<ImageBedSettings>
    suspend fun setTarget(target: ImageUploadTarget)
    suspend fun saveConnection(config: S3ImageBedConfig)
    suspend fun updateOptions(transform: (ImageUploadOptions) -> ImageUploadOptions)
}
```

### data/image/ImageFormatSniffer.kt -> feature/imagebed/data/ImageFormatSniffer.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/data`。
- **用途**：判断字节是不是支持的图片（PNG、JPEG、WebP、GIF、BMP）并给出扩展名和 MIME。先看声明的 MIME：明确是非图片类型就拒绝；再看魔数；最后回退到 MIME 或文件扩展名。
- **依赖**：无项目内代码。
- **使用方**：`ImageUploader.kt:63`、`ImageBedUploader.kt:69`。
- **是否有必要存在**：有。
- **问题与改法**：同一张图被识别两次：`ImageUploader.upload` 识别一次决定扩展名，图床路径又在 `ImageBedUploader.uploadBytes` 里识别一次。改法：只在 `DefaultImageInserter` 识别一次，把 `DetectedImageFormat` 传给 `ImageBedUploader`。本文件原样迁移。

### data/image/ImageCompressor.kt -> feature/imagebed/data/ImageCompressor.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/data`。
- **用途**：按 EXIF 方向旋正后用 `Bitmap.compress` 重新编码，可转 WebP（API 30+ 用 `WEBP_LOSSY`）。GIF、动画 WebP 原样返回。不转 WebP 时，BMP 原样返回，压缩后不比原图小也返回原图。任何解码或编码失败都返回原图。
- **依赖**：无项目内代码。
- **使用方**：`ImageUploader.kt:73`（`AndroidImageCompressor()`）、`ImageBedUploader.kt:19`（默认 `NoOpImageCompressor`）。
- **是否有必要存在**：有（压缩行为）。其中的接口和空实现没有必要。
- **问题与改法**：
  - `fun interface ImageCompressor` 加 `NoOpImageCompressor` 是测试替身的接缝。生产里 `NoOpImageCompressor` 只在 `testConnection` 构造的 `ImageBedUploader` 里出现，那条路径不压缩。架构规则 不写测试。改法：删接口和 `NoOpImageCompressor`，`AndroidImageCompressor` 改成 `internal object ImageCompressor`。
  - `CompressedImage` 手写 `equals`/`hashCode` 只为测试比较内容。改法：改成普通 `class`，删两个覆盖。
  - 是否需要压缩的判断写在 `ImageBedUploader.kt:65-70`，条件是 `(compress || webp) && !(!compress && webp && 已是 webp)`。改法：搬进 `ImageCompressor.compress`，调用方无条件调用。

```kotlin
internal class CompressedImage(val bytes: ByteArray, val extension: String, val mimeType: String)

internal object ImageCompressor {
    fun prepare(bytes: ByteArray, format: DetectedImageFormat, options: ImageUploadOptions): CompressedImage
}
```

### data/image/ImageNaming.kt -> feature/imagebed/data/ImageNaming.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/data`。
- **用途**：按命名模板生成图床对象 key。支持日期、时间戳、原文件名、扩展名、MD5、SHA-256、UUID、随机串、笔记名等变量。清理非法字符和 `..`，每段限 72 字符，保证扩展名正确，空结果回退到 SHA-256 前 16 位。提供预设模板、变量列表和设置页用的预览。
- **依赖**：无项目内代码。
- **使用方**：`ImageBedUploader.kt:31/94`、`feature/settings/ImageBedSettingsScreen.kt:450/631/662/693`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### data/image/ImageLinkFormatter.kt -> feature/imagebed/data/ImageLinkFormatter.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/data`。
- **用途**：拼图片的公开 URL（公共域名优先，否则用 S3 端点按 path-style 或 virtual-hosted 拼），可选编码 key，追加 URL 后缀。按链接格式生成插入片段（Markdown、HTML、纯 URL、自定义模板），并转义 alt 与 HTML 属性。
- **依赖**：`data.s3.S3EndpointConfig`、`S3RequestSigner`、`data.settings.ImageLinkFormat`、`S3ImageBedConfig`。
- **使用方**：`ImageBedUploader.kt:115/123`、`feature/settings/ImageBedSettingsScreen.kt:468`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `encodeUrl = false` 的分支（`ImageLinkFormatter.kt:29-36`）抄了 `S3RequestSigner.objectUrl` 的拼法，只是 key 不编码。改法：调第 9 步的 `S3RequestSigner.objectUrl(config.s3, key, encodeKey = options.encodeUrl)`，删重复分支。
  - `buildPublicUrl(config, key)` 改成 `buildPublicUrl(connection, options, key)`，因为 `encodeUrl`、`urlSuffix` 现在属于选项。

```kotlin
internal object ImageLinkFormatter {
    fun buildPublicUrl(connection: S3ImageBedConfig, options: ImageUploadOptions, objectKey: String): String
    fun formatSnippet(url: String, alt: String, format: ImageLinkFormat, customTemplate: String): String
}
```

### data/image/ImageBedUploader.kt -> feature/imagebed/data/ImageBedUploader.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/data`。
- **用途**：把一张已识别的图片上传到 S3 图床并返回插入片段。先按选项压缩，再算 SHA-256 与 MD5 用于命名，生成对象 key。覆盖模式直接 PUT；不覆盖时用 `If-None-Match: *`，冲突就在文件名后加 `-1`、`-2`……最多 20 次。勾选 `public-read` 时带 `x-amz-acl`。也提供"测试连接"（列一个对象）。
- **依赖**：`data.s3.*`、`data.settings.S3ImageBedConfig`、`domain.sync.RemotePrefix`。
- **使用方**：`ImageUploader.kt:73/85`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `import domain.sync.RemotePrefix`（`ImageBedUploader.kt:10`）只为调 `S3Client.testConnection`。改法：第 9 步把前缀改成 `String`，这里传 `normalizedPrefix`。imagebed 不再依赖 sync。
  - 每次调用都 `S3Client(httpClient)` 新建（`ImageBedUploader.kt:33/97`）。改法：构造参数改为注入的 `S3Client`。
  - `uploadBytes` 里的空字节、大小上限、格式识别（`ImageBedUploader.kt:59-70`）和 `ImageUploader` 重复，`MAX_IMAGE_BYTES = 12 MiB` 也写了两份。改法：这三项只在 `DefaultImageInserter` 做，`upload` 收 `DetectedImageFormat`。
  - 返回 `ImageUpload.Remote(url, snippet, objectKey)`，`main` 里只有 `snippet` 被读（`NoteViewModel.kt:242`）。改法：直接返回片段 `String`。
  - 错误通过 `ImageUploadException` 抛出。保留为 imagebed 内部异常，由 `DefaultImageInserter` 转成 `ImageInsertResult.Failed`。`ImageUploadFailure` 改用 api 的 `ImageInsertFailure`。
  - `testConnection` 把非 S3 异常包成 `ImageUploadException(Network)`，设置页再用 `s3ErrorMessageRes` 映射，非 `S3Exception` 一律显示通用错误。包装没有带来区别。改法：去掉包装，`Result.failure(e)` 原样返回。

```kotlin
internal class ImageUploadException(
    val failure: ImageInsertFailure,
    val detail: String? = null,
    cause: Throwable? = null,
) : IOException(detail, cause)

internal class ImageBedUploader(private val s3: S3Client) {
    suspend fun testConnection(connection: S3ImageBedConfig): Result<Unit>
    suspend fun upload(
        settings: ImageBedSettings,
        image: ByteArray,
        format: DetectedImageFormat,
        originalFileName: String?,
        noteName: String?,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String
}
```

### data/image/ImageUploader.kt -> 拆分到 feature/imagebed/data/DefaultImageInserter.kt 和 core/note

- **来源 -> 目标**：
  - `ImageUploader` 类（`ImageUploader.kt:54-158`）-> `feature/imagebed/data/DefaultImageInserter.kt`，实现 `ImageInserter`。
  - 顶层附件函数 `resolveAttachmentDirectory`、`isValidFolderSegment`、`readAttachmentFolderPath`、`readObsidianAppJsonString`、`selectAttachmentFile`、`resolveAttachmentReference`、`extractTopLevelJsonString`（`ImageUploader.kt:160-470`）-> core/note（例如 `core/note/Attachments.kt`），由 core/note 的 `writeAttachment` 使用。
  - 公开类型 `ImageUpload`、`ImageUploadFailure`、`ImageUploadException` -> 删除或并入 api / 内部异常（见上）。
- **用途**：
  - `DefaultImageInserter`：从 `ContentResolver` 读图片（上限 12 MiB）、取显示名和 MIME、识别格式。按上传目标分流：本地附件用内容 SHA-256 前 16 位作文件名交给 core/note 写入，返回 `![[引用]]`；图床交给 `ImageBedUploader`，返回它生成的片段。
  - 附件函数：读 `.obsidian/app.json` 的 `attachmentFolderPath` 决定附件目录（vault 根、笔记同级 `./`、或指定子目录，校验每段合法且不越界、不进隐藏目录）；同名且内容相同就复用，否则加 ` 1`、` 2` 后缀；按 `newLinkFormat`（relative、absolute、默认最短）选一个确实能解析回这个文件的引用。
- **依赖**：`data.note.encodeWikiImagePath`、`hasOtherAttachmentNamed`、`invalidateAttachmentIndex`、`resolveImageSource`、`writeBytesAtomically`（全是 core/note 的 `internal` 函数）、`data.s3.createLoomaHttpClient`、`data.settings.AppSettings`、`ImageUploadTarget`、`S3ImageBedConfig`、`data.vault.VaultRepository`、`VaultWriteCoordinator`、`domain.markdown.ImageSource`、`domain.model.NotePath`。
- **使用方**：`LoomaApp.kt:169`、`feature/note/NoteViewModel.kt:55/239/620`、`feature/settings/ImageBedSettingsViewModel.kt:34-35/141-143`、`navigation/LoomaNavGraph.kt:374/452`。
- **是否有必要存在**：`DefaultImageInserter` 有，它是 api 的实现。附件函数有，但属于 core/note。
- **问题与改法**：
  - imagebed 直接调 core/note 的五个 `internal` 函数，等于实现了一段笔记文件写入：选目录、写文件、让附件索引失效、生成能解析回去的引用。引用能不能解析是 core/note 的规则（`resolveImageSource`），imagebed 为了验证它把整套规则拉了过来。改法：整段移进 core/note，对外一个函数 `writeAttachment`，返回已编码的引用目标。imagebed 只决定文件名主干和字节内容。50-note 一节也按这个方向写了（`第 9 步` "imagebed 对 ImageSource 的依赖"）。
  - `saveAttachment` 用 `vaultRepository.requireCurrentVault()`（`ImageUploader.kt:93`）。vault 在上传途中切换时，图片会写进新 vault。改法：`writeAttachment(note: NoteId, ...)` 按 `note.vaultId` 定位，core/note 校验当前 vault 的 id 一致，不一致抛异常。
  - `httpClient: HttpClient = createLoomaHttpClient()` 默认值在漏传时会再建一个客户端。改法：`DefaultImageInserter` 不再持有 `HttpClient`，只持有 `ImageBedUploader`。
  - 私有 `sha256Hex`（`ImageUploader.kt:150-152`）与 `S3RequestSigner.sha256Hex` 重复。改法：用 core/s3 的。
  - `testImageBedConnection` 只转发到 `ImageBedUploader(httpClient).testConnection`。改法：删除，`ImageBedSettingsViewModel` 直接用 `ImageBedUploader`。
  - `ImageUploadTarget.ImageBed` 但未配置时，`main` 由 `ImageBedUploader` 抛 `NotConfigured`。保持不变。
  - 本地附件路径不压缩，`main` 已是如此，保持不变。

```kotlin
internal class DefaultImageInserter(
    private val context: Context,
    private val store: ImageBedConfigStore,
    private val notes: NoteRepository,
    private val uploader: ImageBedUploader,
) : ImageInserter {
    override suspend fun insert(image: Uri, note: NoteId): ImageInsertResult
}
```

`insert` 的流程：

1. 在 `Dispatchers.IO` 上读 MIME、显示名、字节（超过 12 MiB 抛 `ImageTooLarge`，打不开抛 `Storage`）。
2. `ImageFormatSniffer.detect`，失败抛 `UnsupportedImage`。
3. 读 `store.settings.first()`。
4. `LocalAttachment`：`notes.writeAttachment(note, sha256Hex(bytes).take(16), format.extension, bytes)`，返回 `Inserted("![[$reference]]")`。
5. `ImageBed`：`uploader.upload(settings, bytes, format, displayName, noteName)`，返回 `Inserted(snippet)`。`noteName` 是 `note.path` 的文件名去掉扩展名，与 `ImageUploader.kt:71` 相同。
6. `ImageUploadException` -> `Failed(e.failure, e.detail)`；core/note 的附件写入异常 -> `Failed(Storage, e.message)`；其他异常 -> `Failed(Unknown)`。`CancellationException` 继续抛。

### feature/settings/ImageBedSettingsViewModel.kt -> feature/imagebed/ui/ImageBedSettingsViewModel.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/ui`。
- **用途**：图床设置页的状态：图床设置和连接测试状态。提供切换上传目标、保存连接、测试连接、修改每个上传选项。
- **依赖**：`data.image.ImageUploader`、`data.settings.*`、`S3SettingsComponents`。
- **使用方**：`ImageBedSettingsScreen.kt`、`navigation/LoomaNavGraph.kt:373-374`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 主构造器收 `testImageBedConnection` lambda，副构造器收 `ImageUploader` 再取方法引用（`ImageBedSettingsViewModel.kt:28-35`）。这是测试接缝，架构规则 不写测试。改法：只留一个构造器 `(store: ImageBedConfigStore, uploader: ImageBedUploader)`。
  - `ImageBedSettingsUiState(settings: AppSettings, testState, isLoaded)` 把整个全局设置给了 UI。改法：`settings: ImageBedSettings?`，`null` 表示未加载，删 `isLoaded`。
  - 八个选项 setter 都走 `updateImageBed { it.copy(...) }`，改为 `store.updateOptions { it.copy(...) }`。`setCompressQuality` 的 `coerceIn` 删除（store 读取时夹）。
  - `factory` 改为收 `store` 与 `uploader`，由 `ImageBedModule` 提供。navigation 里改用 `viewModel(factory = app.imageBed.settingsViewModelFactory)`。

```kotlin
class ImageBedSettingsViewModel internal constructor(
    private val store: ImageBedConfigStore,
    private val uploader: ImageBedUploader,
) : ViewModel() {
    internal val uiState: StateFlow<ImageBedSettingsUiState>
    companion object {
        internal fun factory(store: ImageBedConfigStore, uploader: ImageBedUploader): ViewModelProvider.Factory
    }
}

internal data class ImageBedSettingsUiState(
    val settings: ImageBedSettings? = null,
    val testState: S3ConnectionTestState = S3ConnectionTestState.Idle,
)
```

### feature/settings/ImageBedSettingsScreen.kt -> feature/imagebed/ui/ImageBedSettingsScreen.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/ui`。
- **用途**：图床设置页。状态卡显示凭据不可用、当前用本地附件、图床未配置、图床就绪。操作区是配置或编辑配置、测试连接。下面依次是上传目标单选（图床未配置时禁用）、存储配置入口、上传选项（命名、链接格式、URL 后缀、压缩开关与质量滑杆、转 WebP、覆盖同名、编码 URL）。命名底部表单带预设、变量和实时预览；链接格式和 URL 后缀是对话框。
- **依赖**：`data.image.ImageLinkFormatter`、`ImageNaming`、`data.settings.AppSettings`、`ImageLinkFormat`、`ImageUploadTarget`、`S3ImageBedConfig`、`ui.components.*`、`ui.theme.LoomaTokens`、`S3SettingsComponents`、`R`。
- **使用方**：`navigation/LoomaNavGraph.kt:376`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `settings: AppSettings` 全部改为 `settings: ImageBedSettings`。字段对应：`settings.imageUploadTarget` -> `settings.target`；`settings.imageBed.bucket` 等连接字段 -> `settings.connection.s3.bucket`；`pathPrefix`、`publicBaseUrl` -> `settings.connection.*`；`namingTemplate` 等选项 -> `settings.options.*`；`settings.s3CredentialsUnavailable` -> `settings.credentialsUnavailable`；`uiState.isLoaded` -> `uiState.settings != null`。
  - `!settings.s3CredentialsUnavailable && config.isConfigured`（`ImageBedSettingsScreen.kt:189`）改为 `settings.isConfigured`。
  - "凭据不可用 / 已配置（bucket, endpoint）/ 未配置"的判断在存储配置入口（`ImageBedSettingsScreen.kt:401-410`）和设置总页摘要（`SettingsScreen.kt:391-401`，总页多一个"本地附件"分支）写了两次。改法：抽一个 `@Composable internal fun connectionSummary(settings: ImageBedSettings): String`，两处共用。状态卡 `imageBedStatus` 的文案用 `publicBaseUrl.ifBlank { endpoint }`，与这两处不同，保持独立。
  - `ImageLinkFormatter.formatSnippet` 的预览调用改用 `options` 字段。
  - `LoomaIcon` 改 `Icon(painterResource(...))`。
  - 只有 `ImageBedSettingsRoute` 需要 public。

```kotlin
@Composable
fun ImageBedSettingsRoute(viewModel: ImageBedSettingsViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
```

### feature/settings/ImageBedConfigSheet.kt -> feature/imagebed/ui/ImageBedConfigSheet.kt

- **来源 -> 目标**：同名迁到 `feature/imagebed/ui`。
- **用途**：编辑图床连接的底部表单：endpoint、region、bucket、access key、secret key、对象前缀、公共访问域名、path-style 与 public-read 开关。任何字段变化都清空上次测试结果。保存失败显示错误。
- **依赖**：`data.settings.S3ImageBedConfig`、`ui.components.ErrorBanner`、`ui.theme.LoomaTokens`、`S3SettingsComponents`、settings 的 `SettingsSwitchRow`、`rememberExpandedSheetState`。
- **使用方**：`ImageBedSettingsScreen.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `draftConfig()` 从 `config.copy(endpoint = ..., ...)` 改为构造 `S3ImageBedConfig(s3 = S3EndpointConfig(...), pathPrefix, publicBaseUrl, publicRead)`。不再携带选项字段，所以保存不会覆盖选项。
  - `onSave: suspend (S3ImageBedConfig) -> Unit`、`onTestConnection: (S3ImageBedConfig) -> Unit` 签名不变，类型换成新的 `S3ImageBedConfig`。
  - `ErrorBanner(message = ...)` 按 core/ui 一节改成 slot 版本。`SettingsSwitchRow`、`rememberExpandedSheetState` 改 import 到 `core/ui/components`。

### 设置总页图床摘要 -> feature/imagebed/ui/ImageBedSettingsEntry.kt

- **来源 -> 目标**：`feature/settings/SettingsScreen.kt:311-319`（图片组的一行）和 `SettingsScreen.kt:390-401` 的 `imageBedSummaryText`，迁到 `feature/imagebed/ui/ImageBedSettingsEntry.kt`。
- **用途**：设置总页"图片"组里的一行：标题"图床"，描述是"本地附件"，或 `connectionSummary` 的结果。点击进入图床设置页。
- **依赖**：`ImageBedConfigStore`、`core/ui/components.SettingsRow`、`R`。
- **使用方**（迁移后）：app 的 Settings 导航 entry，作为 `SettingsRoute(imageBedEntry = ...)` 的 slot。
- **是否有必要存在**：有。采用 90-settings 一节第 4.4 节的签名。
- **问题与改法**：摘要依赖 `ImageUploadTarget` 和凭据状态，是 imagebed 的知识。小 ViewModel 只做 `store.settings.stateIn(null)`。不与 `ImageBedSettingsViewModel` 合并，后者带测试状态和八个 setter。

```kotlin
class ImageBedSettingsEntryViewModel internal constructor(store: ImageBedConfigStore) : ViewModel() {
    internal val settings: StateFlow<ImageBedSettings?>
    companion object { internal fun factory(store: ImageBedConfigStore): ViewModelProvider.Factory }
}

@Composable
fun ImageBedSettingsEntry(viewModel: ImageBedSettingsEntryViewModel, onClick: () -> Unit)
```

`settings == null` 时显示"本地附件"。`main` 的 `SettingsViewModel.settings` 初值是 `AppSettings()`（目标默认本地附件），首帧显示的就是这句，这样与 `main` 一致。

### 新增 feature/imagebed/ImageBedModule.kt

- **来源 -> 目标**：新文件。替代 `LoomaApp.kt:169` 的 `imageUploader`。
- **用途**：持有 imagebed 的全部实现，对外暴露 `ImageInserter` 实例和两个 ViewModel factory。
- **依赖**：core/note 的 `NoteRepository`、`core/s3.S3Client`、本 feature 的实现。
- **使用方**：`LoomaApp`。
- **是否有必要存在**：有。架构规则 第 3 条。

```kotlin
class ImageBedModule(context: Context, notes: NoteRepository, s3: S3Client) {
    private val store = ImageBedConfigStore(context)
    private val uploader = ImageBedUploader(s3)
    val inserter: ImageInserter = DefaultImageInserter(context.applicationContext, store, notes, uploader)
    val settingsViewModelFactory: ViewModelProvider.Factory get() = ImageBedSettingsViewModel.factory(store, uploader)
    val settingsEntryViewModelFactory: ViewModelProvider.Factory get() = ImageBedSettingsEntryViewModel.factory(store)
}
```

`LoomaApp`：

```kotlin
val imageBed by lazy { ImageBedModule(this, noteRepository, s3Client) }
```

50-note 一节写的是 `imageBedModule.inserter`，90-settings 一节写的是 `app.imageBed`。本节采用 `imageBed`，50-note 的 `NoteModule` 构造处请改成 `imageBed.inserter`（共享文件变更）。

### 对外契约

本区域暴露：

```kotlin
// feature/imagebed/api
interface ImageInserter { suspend fun insert(image: Uri, note: NoteId): ImageInsertResult }
sealed interface ImageInsertResult { Inserted(markdown: String); Failed(failure: ImageInsertFailure, detail: String?) }
enum class ImageInsertFailure { NotConfigured, UnsupportedImage, ImageTooLarge, Storage, Network, Rejected, Unknown }

// feature/imagebed（给 app）
class ImageBedModule(context, notes, s3) {
    val inserter: ImageInserter
    val settingsViewModelFactory: ViewModelProvider.Factory
    val settingsEntryViewModelFactory: ViewModelProvider.Factory
}
@Composable fun ImageBedSettingsRoute(viewModel: ImageBedSettingsViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
@Composable fun ImageBedSettingsEntry(viewModel: ImageBedSettingsEntryViewModel, onClick: () -> Unit)
```

app 侧拼装：

```kotlin
entry<LoomaRoute.ImageBedSettings> {
    val vm: ImageBedSettingsViewModel = viewModel(factory = app.imageBed.settingsViewModelFactory)
    ImageBedSettingsRoute(vm, onNavigateUp = { if (backStack.size > 1) backStack.removeLastOrNull() })
}
```

本区域消费：

```kotlin
// core/note（请 第 7 步 采纳；名字可改，语义不能少）
suspend fun NoteRepository.writeAttachment(
    note: NoteId,
    stem: String,
    extension: String,
    bytes: ByteArray,
): String
    // 按 note.vaultId 定位 vault，与当前 vault 不一致时抛异常。
    // 取 VaultWriteCoordinator 写锁。
    // 目录：.obsidian/app.json 的 attachmentFolderPath（原 resolveAttachmentDirectory）。
    // 文件：<stem>.<ext>，同名同内容复用，否则 "<stem> N.<ext>"（原 selectAttachmentFile）。
    // 原子写入（原 writeBytesAtomically），让附件索引失效（原 invalidateAttachmentIndex）。
    // 返回能被 resolveImageSource 解析回该文件、按 newLinkFormat 选出的引用，
    // 已做 encodeWikiImagePath，不含 "![[" "]]"（原 resolveAttachmentReference，内部用 hasOtherAttachmentNamed）。
    // 失败抛 IOException。

// core/model
data class NoteId(val vaultId: VaultId, val path: NotePath)

// core/s3、core/s3/ui —— 见第 9 步
S3Client.testConnection(config, prefix: String); S3Client.uploadBytes(...); S3Exception; S3ErrorKind; S3PutCondition
S3RequestSigner.objectUrl(config, key, encodeKey); S3RequestSigner.sha256Hex; S3RequestSigner.hex
S3EndpointKeys; readS3Endpoint; writeS3Endpoint
S3ConnectionTestState; S3ConfigTextField; S3TestConnectionRow; S3TestFeedback; s3ErrorMessageRes; s3ErrorDetailFor

// core/ui/components
FeaturePage, FeatureStatusCard, FeatureStatus, FeatureAction, SectionHeader, ErrorBanner, SettingsRow, SettingsSwitchRow, rememberExpandedSheetState
```

imagebed 不再需要 core/note 的 `writeBytesAtomically`、`invalidateAttachmentIndex`、`resolveImageSource`、`encodeWikiImagePath`、`hasOtherAttachmentNamed`、`VaultFileOps`，也不再直接用 `VaultWriteCoordinator`。这些全部留在 core/note 内部。

共享文件变更：

- `data/note/` -> core/note：接收 `ImageUploader.kt:160-470` 的附件函数（约 310 行），新增 `writeAttachment`。
- `feature/note/NoteViewModel.kt`（50-note 一节）：`imageUploader: ImageUploader` -> `images: ImageInserter`；删 `settingsRepository.settings.first()` 和 `toNoteError()`。
- `LoomaNavGraph.kt`：`:374` 的 lambda 构造改 factory；`:452` 的 `imageUploader = app.imageUploader` 由 note 一节改为 `NoteModule` 注入。
- 50-note 一节的 `imageBedModule.inserter` 改为 `imageBed.inserter`。

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 | 越界的 import | 打破办法 |
|---|---|---|
| `data/image/ImageUploader.kt:7-10` | `data.note.encodeWikiImagePath`、`hasOtherAttachmentNamed`、`invalidateAttachmentIndex`、`resolveImageSource`、`writeBytesAtomically`（core/note 内部函数） | 附件写入整体移到 core/note，imagebed 只调 `writeAttachment` |
| `data/image/ImageUploader.kt:16`、`:93` | `data.vault.VaultWriteCoordinator`、`requireCurrentVault()` | 锁和 vault 定位由 core/note 的 `writeAttachment` 负责 |
| `data/image/ImageUploader.kt:12-14`、`ImageBedUploader.kt:9`、`ImageLinkFormatter.kt:5-6`、`S3Signer.kt:5` | `data.settings.AppSettings`、`ImageUploadTarget`、`S3ImageBedConfig`、`ImageLinkFormat`（全局设置） | 类型移进 imagebed，配置由 `ImageBedConfigStore` 读 |
| `data/image/ImageBedUploader.kt:10` | `domain.sync.RemotePrefix`（imagebed -> sync） | `S3Client.testConnection` 改收 `String`（第 9 步） |
| `feature/note/NoteViewModel.kt:20-22/55` | `data.image.ImageUpload`、`ImageUploadException`、`ImageUploadFailure`、`ImageUploader`（note -> imagebed 内部） | `ImageInserter` |
| `feature/settings/ImageBedSettingsScreen.kt:63-64` | `data.image.ImageLinkFormatter`、`ImageNaming` | 设置页迁进 imagebed，变成 feature 内部引用 |
| `feature/settings/ImageBedSettingsViewModel.kt:8`、`navigation/LoomaNavGraph.kt:374` | `data.image.ImageUploader` | VM 依赖 `ImageBedUploader`，由 `ImageBedModule` 构造 |
| `feature/settings/SettingsScreen.kt` | `data.settings.ImageUploadTarget`（总页读图床配置） | `ImageBedSettingsEntry` slot |

没有设计上的可行性阻碍，前提是 core/note 提供 `writeAttachment`。

两处依赖其他步骤：

- 若 第 7 步 的 core/note 没有 `writeAttachment`，imagebed 无法在不 import core/note 内部函数的前提下写本地附件。这是**可行性阻碍**。建议：第 7 步 把 `ImageUploader.kt:160-470` 的附件函数原样搬进 core/note，外面包一层 `writeAttachment`。函数体不用改，`requireCurrentVault()` 改成按 `NoteId.vaultId` 校验。
- 第 9 步的编号在本步之后，处理办法见本节开头"前置与顺序"。不先做第 9 步时，本步结束后仍有 `ImageBedUploader -> domain.sync.RemotePrefix` 这一条反向依赖，要到第 9 步才断开。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。
2. 依赖方向检查，以下命令都无输出：
   - `git grep -n -E "import com\.example\.looma\.(feature\.(home|note|settings|search|sync|agent)|data\.|domain\.sync|LoomaApp|MainActivity)" -- app/src/main/java/com/example/looma/feature/imagebed`
   - `git grep -n -E "feature\.imagebed\.(data|ui)" -- app/src/main/java/com/example/looma/feature/note`（note 只 import `feature.imagebed.api`）
   - `git grep -n -E "data\.image|ImageUploader\b" -- app/src/main`
   - `git grep -n -E "ImageUploadTarget|S3ImageBedConfig" -- app/src/main/java/com/example/looma/feature/settings`
3. 卸载旧版本后安装 debug 包，连接 vault。
4. 设置总页"图片"行显示"本地附件"。点进图床设置页，状态卡显示"本地附件"，图床单选禁用。
5. 打开笔记，用工具栏插一张 PNG。正文出现 `![[<16 位哈希>.png]]`，阅读模式能显示图片，vault 里有该文件。再插同一张图，不产生新文件。
6. 在 vault 根建 `.obsidian/app.json`，内容 `{"attachmentFolderPath":"./assets","newLinkFormat":"relative"}`。在子文件夹的笔记里插图，文件落在该笔记同级的 `assets/`，引用是相对路径，阅读模式能显示。
7. 图床设置页填 `10.0.2.2` 上的 MinIO，测试连接成功，保存。状态卡显示 bucket 与 endpoint。切到"图床"目标。
8. 在笔记里插图，正文出现 `![](http://10.0.2.2:.../<key>)`，阅读模式能加载。改链接格式为 HTML、加 URL 后缀、关掉编码 URL，再插图，片段随之变化。
9. 打开压缩并转 WebP，插一张 JPEG，桶里对象扩展名是 `.webp`。
10. 打开配置表单，不保存，改一个上传选项开关后关闭表单。再打开表单保存连接配置，确认刚才的选项没有被还原。
11. 把 secret key 改错后插图，笔记页提示"被拒绝"类错误（`Rejected`），不崩溃。

### 未证实

- `ImageUpload.Remote.url`、`objectKey` 在 `app/src/main` 没有读者。测试目录（`ImageBedR2IntegrationTest`）读它们，工作树里测试已删，按 架构规则 不再维护。
- 去掉 `testConnection` 的异常包装后，设置页文案不变。依据是 `s3ErrorMessageRes` 对非 `S3Exception` 一律返回通用错误，`s3ErrorDetailFor` 对通用错误带上 `message`，包装前后 `message` 相同。没有在设备上对比。
- 把压缩判断搬进 `ImageCompressor.prepare` 后，"只转 WebP 且已经是 WebP"时仍不重编码。我按 `ImageBedUploader.kt:65-70` 的条件推断，迁移时需要逐字搬这个条件。

---

## 第 12 步：home 与 trash

本节覆盖 `main` 的 `feature/home/`（21 个文件，含 `components/`）和 `feature/trash/`（3 个文件）。另外给出三个 home 依赖的共享点的去向：`ui/components/SharedTransition.kt`、`ui/components/PageLayout.kt` 里的 `noteGridMargin`、`data/vault/VaultStorageAccess.resolveFolderWithin`。

搜索相关文件和同步状态条迁到 `search`、`sync`，细节由那两节写。本节只写一行去向，以及 home 改为消费什么。

### 前提与假设

- `core/note` 的确切 API 由 第 7 步 定义。本节假设它提供下面"对外契约"里列出的那批方法。名字不同时按语义对上即可。
- `core/index` 提供只读的 `NoteIndex`：当前 vault 的笔记列表元数据（摘要、封面、片段）、文件夹列表、不可读数量、版本号，以 `StateFlow` 暴露，订阅 `NoteChange` 自动更新。
- `SectionHeader`、`LoomaMarkdown`、`LoomaAsyncImage`、`formatDateTime`、`formatFileSize` 假设已随 `core/ui/components`、`core/ui/markdown` 一起迁移（另一节负责）。
- `LoomaIcon` 已删除。本区域所有 `LoomaIcon(iconRes = X, contentDescription = Y, ...)` 一律改为 `Icon(painterResource(X), contentDescription = Y, ...)`，下文不再逐处写。
- `ErrorBanner` 只剩 slot 版本。本区域三处 `ErrorBanner(message, actionLabel, actionEnabled, onAction)` 改为 `ErrorBanner(message) { ErrorBannerAction(label, onClick, enabled) }`。

### 目标结构

```
core/index/
  NoteSort.kt                 新增：排序枚举与比较器（home 与 search 共用）
core/ui/notecard/             新增：笔记卡片套件（home 与 search 共用）
  NoteCard.kt                 卡片外壳、颜色、渐隐 Markdown 预览、标签 chip
  NoteGrid.kt                 瀑布流网格、外边距、间距、内边距
  NoteSharedBounds.kt         原 ui/components/SharedTransition.kt
feature/home/
  HomeModule.kt
  HomeTree.kt                 原 HomeFiles.kt
  HomeSelection.kt            原 HomeSelectionMachine.kt + HomeUiState 里的 HomeSelection
  HomeMessage.kt              原 HomeUiState 里的 HomeUndo / HomeNotice / HomeMessage / MovedNote
  HomeUiState.kt
  HomeViewModel.kt
  HomeScreen.kt               HomeRoute + HomeScreen + 横幅 + FAB 菜单 + 排序面板
  HomeMoveTargetPicker.kt     新增：原 HomeScreen.rememberVaultFolderPicker + resolveFolderWithin
  HomePreviews.kt
  components/
    HomeDialogs.kt  HomeFilesGrid.kt  HomeFolderCard.kt  HomeFolderTopBar.kt
    HomeRecentRow.kt  HomeRootTopBar.kt  HomeSelectionBar.kt  HomeTopBar.kt
  trash/
    TrashUiState.kt  TrashViewModel.kt  TrashScreen.kt
```

home 没有 `api/` 包。没有其他 feature 消费 home。对外只有 `HomeModule`、`HomeRoute`、`TrashRoute` 三个 public 符号，其余全部 `internal`。

### 五个问题的结论

**1. HomeViewModel 的依赖。** 改为 `HomeViewModel(notes: NoteRepository, index: NoteIndex)`。`FolderRepository` 只转发给 `NoteRepository`，删掉，文件夹操作直接调 `core/note`。`SearchHistoryRepository`、`SemanticSearchRepository` 连同 `HomeSearchController` 整体迁到 `search` 自己的 ViewModel。`SyncRepository` 的两个用途分别消失：状态条迁到 `sync` 的 slot；`vaultMutatedEvents` 触发的刷新改由 `core/index` 订阅 `NoteChange` 自动完成，前提是 sync 的写入走 `core/note`（见"未证实"）。

搜索 slot 与返回键、多选的交互：

- `main` 里搜索覆盖层是 M3 `ExpandedFullScreenSearchBar`。它展开后自己处理返回键并折叠，`HomeRoute` 的 `NavigationBackHandler` 只在 `Selection` 或 `Folder` 模式启用，从不考虑搜索。迁移后组件树结构不变，所以行为不变。
- 搜索与多选在 `main` 里本来就互斥：`Selection` 模式下顶栏换成 `HomeSelectionBar`，没有输入框，`Folder` 模式的搜索按钮也不在；搜索展开时覆盖层盖住列表，无法长按。两者之间没有状态耦合，迁移后也不需要。
- `main` 里 `refresh()` 会取消搜索任务、比较前后笔记列表决定是否保留结果（`preserveSearch`、`resultsStale`）。这部分是"笔记列表变了要不要重搜"，迁移后由 search 的 ViewModel 订阅 `NoteIndex` 自己决定，home 不参与。
- 唯一需要 home 拥有的是 `SearchBarState`。它同时驱动 home 的顶栏（`AppBarWithSearch`、滚动行为、按 `progress` 渐隐的菜单与头像、文件夹顶栏的搜索按钮）和 search 的覆盖层。home 在 `HomeScreen` 里 `rememberSearchBarState()`，作为参数传给两个 slot。
- home 传给 slot 的另外三个值是 `isGridMode`、`sort`、`visible`（原 `homeVisible`）。`sort` 用 `core/index` 的 `NoteSort`，所以 search 不依赖 home。
- 输入框和覆盖层之间共享的状态（`TextFieldState`、提交后把焦点移到结果区的计数）全部在 search 内部。app 在 Home 导航 entry 里取一次 search 的 ViewModel，同一个实例传给两个 slot。

**2. 四个文件是否值得存在。**

- `HomeSelectionMachine.kt`：规则本身值得保留（同一次点击在选择模式和普通模式含义不同）。`HomeSelectionEvent` 和 `HomeSelectionOutcome` 两个 sealed 类型只为把参数送进一个函数再拆出来，删掉。规则改为 `HomeSelection` 上的四个扩展函数，返回 `null` 表示"不在选择模式，调用方去打开"。并入 `HomeSelection.kt`。
- `HomeUndo`：值得保留。它给"可撤销的操作"命名，在 ViewModel 的执行与 Screen 的 snackbar 两处使用，6 个分支各自调用不同的 `core/note` 方法。与 `HomeNotice`、`HomeMessage`、`MovedNote` 一起移到 `HomeMessage.kt`，内容不变。
- `HomeFiles.kt`：`HomeVaultIndex` 值得保留。它按父目录分组、为三种排序各预排一次、补齐只出现在笔记路径里的隐式文件夹、生成面包屑，这是 home 专属的视图模型。改名 `HomeTree`，避免和 `core/index` 的 `NoteIndex` 混淆。可删的部分：`HomeRecentItem`（`markdown` 字段恒等于 `note.markdownSnippet`）、`HomeFolderItem`（与 `VaultFolder` 去掉 `vaultId` 后相同，直接用 `VaultFolder`）、`noteCountUnder`（只有测试在用）。
- `HomePreviews.kt`：保留，作为 UI 不变的人工比对手段。删掉"搜索结果"预览（迁到 search 或丢弃），其余 5 个改为传空 slot。`HomeNoteItem` 删除后改用 `core/index` 的条目类型造数据。

**3. `noteGridMargin` 与 `resolveFolderWithin`。**

- `noteGridMargin` 在 `main` 里不只 home 用。search 的 `HomeSearchResults.kt:46,107` 和 `HomeSemanticSearchControls.kt:61` 也用，而且搜索结果复用 `HomeNoteCard` 与 `HomeNoteGrid`。所以它属于"笔记卡片网格"这个共享概念。放进新的 `core/ui/notecard/NoteGrid.kt`，命名为 `NoteGridDefaults.margin()`，与网格、间距、卡片放在一起。`core/ui/components/PageLayout.kt` 里不再有它，这一点与 架构规则 一致。
- `resolveFolderWithin` 只有 home 的"移动到"选择器在用。`core/vault` 已经保留了 `resolveVaultDirectory(uri): File?`。把"目录相对 vault 根目录换算成 `FolderPath`"写成 home 私有函数，放在新文件 `HomeMoveTargetPicker.kt`。

**4. Trash 并入 home。** 理由：

- trash 只依赖 `core/note` 的回收站操作，home 的删除与"撤销删除"调用的是同一组操作（`RestoreNotes`）。两者属于同一个"笔记库管理"职责。架构规则 也把回收站列在 home 一行。
- 单独成 feature 需要一个 `TrashModule`，它只持有一个 `NoteRepository` 再造一个 factory，属于只转发的一层（规则 8）。
- 没有任何 feature 需要 trash 的 api。
- 页面仍然独立：`LoomaRoute.Trash`、独立的 `TrashViewModel` 和 `TrashUiState`（规则 4：一个页面一个 ViewModel）。代码放在 `feature/home/trash/`，由 `HomeModule` 提供 factory。

**5. SharedTransition。** `noteSharedBounds` 与 `noteSharedBoundsKey` 被 home（`HomeFilesGrid.kt:147`）和 note（`NoteScreen.kt:163`）共同使用，两边必须用同一个 key 才能接上动画，所以留在 core。移到 `core/ui/notecard/NoteSharedBounds.kt`。key 函数改为接收 `NoteId`，两边不再各自拼字符串。`LocalSharedTransitionScope` 仍由 app 的 `LoomaNavGraph` 在 `SharedTransitionLayout` 里提供。最近卡片行和搜索结果在 `main` 里不挂 shared bounds，保持不变。

---

### core/index/NoteSort.kt（新增）

- **来源 -> 目标**：拆分自 `HomeUiState.kt` 的 `HomeSort` 与 `orderedByNote` -> `core/index/NoteSort.kt`
- **用途**：笔记列表的三种排序及其比较器。home 用它排列表，search 用它让关键字结果跟随 home 的排序（`main` 的 `setSort` 会重排搜索结果）。
- **依赖**：`core/index` 的列表条目类型
- **使用者**：`HomeTree`、`HomeViewModel`、`HomeScreen` 排序面板；search 的关键字结果
- **是否有必要存在**：有。两个 feature 共用的概念，放在它们共同依赖的 core。
- **问题与改法**：`main` 用 `listKey`（`vaultId/path` 字符串）做并列时的次序，改用 `id.path.relativePath`，同一时刻只有一个 vault。
- **关键代码**：

```kotlin
enum class NoteSort { LAST_MODIFIED, TITLE, TITLE_DESCENDING }

fun <T> List<T>.sortedByNote(sort: NoteSort, summaryOf: (T) -> NoteSummary): List<T>
```

### core/ui/notecard/NoteCard.kt（新增）

- **来源 -> 目标**：拆分自 `feature/home/components/HomeNoteCard.kt` 的 `HomeNoteCard` 外壳、`HomeFadedMarkdownPreview`、`HomeCardColors`、`homeCardColors`、`HomeChip`、`SearchMatch.highlighted` 之外的部分
- **用途**：笔记卡片的外观：圆角、选中边框和配色动画、封面图、标题、标签 chip。正文区是 slot，home 放渐隐的 Markdown 预览，search 放路径、章节和高亮片段。
- **依赖**：`core/ui/theme`、`core/ui/markdown`（`LoomaMarkdown`、`MarkdownDensity`）、`core/ui/image`（`LoomaAsyncImage`）、`R`
- **使用者**：`HomeFilesGrid`、`HomeRecentRow`（用颜色与预览）、`HomeFolderCard`（用颜色）；search 的结果网格
- **是否有必要存在**：有。增加布局，且被两个 feature 使用。不抽出来 search 就要复制约 200 行卡片代码。
- **问题与改法**：`main` 里 `HomeNoteCard` 通过 `search: HomeSearchResult?` 参数在一个函数里分叉两种正文，导致 home 的组件依赖搜索类型（`domain.search.SearchMatch`、`HomeSearchResult`）。改为正文 slot，分叉消失。`SearchMatch.highlighted` 随 search 走。
- **关键代码**：

```kotlin
@Immutable
data class NoteCardColors(val container: Color, val title: Color, val body: Color)

@Composable
fun noteCardColors(isSelected: Boolean): NoteCardColors

@Composable
fun NoteCard(
    title: AnnotatedString,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    coverPath: String? = null,
    titleMaxLines: Int = 2,
    tags: List<AnnotatedString> = emptyList(),
    tagMaxLines: Int = 1,
    body: @Composable ColumnScope.(NoteCardColors) -> Unit,
)

@Composable
fun FadedMarkdownPreview(
    markdown: String,
    bodyColor: Color,
    containerColor: Color,
    emptyTextStyle: TextStyle,
    modifier: Modifier = Modifier,
    previewTypography: LoomaPreviewTypography? = null,
    onSelectedContainer: Boolean = false,
)
```

### core/ui/notecard/NoteGrid.kt（新增）

- **来源 -> 目标**：`feature/home/components/HomeNoteGrid.kt` 全部 + `ui/components/PageLayout.kt` 的 `noteGridMargin` -> `core/ui/notecard/NoteGrid.kt`
- **用途**：笔记瀑布流：网格模式按 150dp 自适应列，列表模式在紧凑窗口单列、否则 360dp 自适应列。统一卡片间距 8dp、左右外边距（紧凑 8dp，否则 16dp）、底部给 FAB 留 96dp。
- **依赖**：`core/ui/components`（`isCompactWindow`）
- **使用者**：`HomeFilesGrid`、`HomeScreen` 横幅区；search 的结果网格与语义搜索控件
- **是否有必要存在**：有。增加布局约束，被两个 feature 使用。
- **问题与改法**：`HomeCardGap` 改名 `NoteGridDefaults.Gap`，`noteGridMargin()` 改为 `NoteGridDefaults.margin()`，`homeGridPadding` 改为 `NoteGridDefaults.contentPadding`。其余原样。
- **关键代码**：

```kotlin
object NoteGridDefaults {
    val Gap: Dp
    @Composable fun margin(): Dp
    @Composable fun contentPadding(bottom: Dp = FabClearance, extra: PaddingValues = PaddingValues(0.dp)): PaddingValues
}

@Composable
fun NoteGrid(
    isGridMode: Boolean,
    modifier: Modifier = Modifier,
    state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    contentPadding: PaddingValues = NoteGridDefaults.contentPadding(),
    content: LazyStaggeredGridScope.() -> Unit,
)
```

### core/ui/notecard/NoteSharedBounds.kt

- **来源 -> 目标**：`ui/components/SharedTransition.kt` -> `core/ui/notecard/NoteSharedBounds.kt`
- **用途**：列表卡片与笔记页之间的共享边界动画。卡片端圆角 20dp 渐变到页面端 0dp，页面端按 `scaleToBounds` 裁切。没有 `SharedTransitionScope` 或处于预览时直接返回原 Modifier。
- **依赖**：`androidx.navigation3.ui.LocalNavAnimatedContentScope`、`core/model`（`NoteId`）
- **使用者**：`HomeFilesGrid.kt:147`、`feature/note/NoteScreen.kt:163`、`LoomaNavGraph.kt:527`（提供 `LocalSharedTransitionScope`）
- **是否有必要存在**：有。两个 feature 必须共用同一 key 约定。
- **问题与改法**：key 由调用方用 `vaultId.value` 和 `relativePath` 拼接，两边各写一遍，容易不一致。改为接收 `NoteId`。
- **关键代码**：

```kotlin
val LocalSharedTransitionScope: ProvidableCompositionLocal<SharedTransitionScope?>

@Composable
fun Modifier.noteSharedBounds(id: NoteId, isExpanded: Boolean = false, cardCornerRadius: Dp = 20.dp): Modifier
```

### HomeFiles.kt

- **来源 -> 目标**：`feature/home/HomeFiles.kt` -> `feature/home/HomeTree.kt`
- **用途**：把 `NoteIndex` 的扁平列表变成可浏览的树。按父目录分组文件夹和笔记，为三种排序各排一次，补齐只在笔记路径中出现的中间目录，生成面包屑，取最近 10 篇。`HomeFilesState` 是当前目录的一屏数据。
- **依赖**：`core/model`（`FolderPath`、`NotePath`、`VaultFolder`）、`core/index`（列表条目、`NoteSort`）
- **使用者**：`HomeViewModel`、`HomePreviews`、`HomeFilesGrid`；测试 `HomeVaultIndexTest`、`HomeStateMachineTest`
- **是否有必要存在**：有。home 专属的派生视图模型，逻辑非平凡。
- **问题与改法**：
  - 改名 `HomeTree`，原因见结论 2。
  - 删 `HomeRecentItem`，`recents: List<IndexedNote>`。原因：`markdown` 字段恒等于 `note.markdownSnippet`。
  - 删 `HomeFolderItem`，用 `VaultFolder`。原因：字段重复，`build` 里本来就先构造 `VaultFolder` 再转换。
  - 删 `noteCountUnder`。原因：只有测试调用。
  - `NotePath.parentFolder()`、`FolderPath.parentFolder()` 移到 `core/model` 的 `NotePath`、`FolderPath` 上作为成员。原因：路径的基本运算，note 的重定位也需要。
  - `HomeTree.build` 接收 `NoteListing`（`core/index`）而不是 `folders + notes` 两个参数。
  - `HomeVaultIndex.Empty` 删除，ViewModel 用 `HomeTree?` 表示"尚未加载"。
- **关键代码**：

```kotlin
@Immutable
internal data class HomeFilesState(
    val path: FolderPath = FolderPath.Root,
    val crumbs: List<HomeCrumb> = emptyList(),
    val recents: List<IndexedNote> = emptyList(),
    val folders: List<VaultFolder> = emptyList(),
    val notes: List<IndexedNote> = emptyList(),
)

internal class HomeTree private constructor(...) {
    val ids: Set<NoteId>
    fun notes(sort: NoteSort): List<IndexedNote>
    fun contains(path: FolderPath): Boolean
    fun files(path: FolderPath, sort: NoteSort): HomeFilesState
    fun recents(): List<IndexedNote>
    companion object { fun build(listing: NoteListing): HomeTree }
}
```

### HomeSelectionMachine.kt

- **来源 -> 目标**：`feature/home/HomeSelectionMachine.kt` + `HomeUiState.kt` 的 `HomeSelection` -> 合并为 `feature/home/HomeSelection.kt`
- **用途**：多选规则。普通模式点击笔记打开、点击文件夹进入；长按进入选择模式；选择模式中点击笔记切换选中、点击文件夹改选文件夹；笔记与文件夹不能同时选。
- **依赖**：`core/model`
- **使用者**：`HomeViewModel.onSelectionEvent`、`HomeRoute`（构造事件）；测试 `HomeSelectionMachineTest`、androidTest `HomeVaultActionsTest`
- **是否有必要存在**：规则有必要，两个包装类型没有。
- **问题与改法**：
  - 删 `HomeSelectionEvent` 和 `HomeSelectionOutcome`。原因：Route 把点击包成事件，ViewModel 交给 reducer，再把结果拆成三种分支执行，中间两层只转发。改为四个返回 `HomeSelection?` 的扩展函数，`null` 表示不在选择模式。
  - 选中笔记的 key 从 `listKey: String` 改为 `NoteId`。原因：字符串 key 只是为了跨 vault 唯一，`NoteId` 本身就包含 vaultId。
  - `BackgroundTapped` 直接对应 `clearSelection()`，不需要单独规则。
- **关键代码**：

```kotlin
internal sealed interface HomeSelection {
    data object None : HomeSelection
    data class Notes(val ids: Set<NoteId>) : HomeSelection
    data class Folder(val folder: VaultFolder) : HomeSelection
}

internal fun HomeSelection.tapNote(id: NoteId): HomeSelection?
internal fun HomeSelection.longPressNote(id: NoteId): HomeSelection
internal fun HomeSelection.tapFolder(folder: VaultFolder): HomeSelection?
internal fun HomeSelection.longPressFolder(folder: VaultFolder): HomeSelection
internal fun HomeSelection.keepAlive(tree: HomeTree): HomeSelection
```

### HomeUiState.kt

- **来源 -> 目标**：`feature/home/HomeUiState.kt` -> 拆分到 `HomeUiState.kt`、`HomeMessage.kt`、`HomeSelection.kt`、`core/index/NoteSort.kt`；搜索部分迁到 search
- **用途**：home 页面的完整 UI 状态：vault 名与根路径、当前目录内容、布局与排序、加载与忙碌标记、错误、选择、对话框、snackbar 消息、卡住的重定位。
- **依赖**：`core/model`、`core/note`（`NoteProperties`、`StalledRelocation`）、`core/index`
- **使用者**：`HomeViewModel`、`HomeScreen`、各 components、`HomePreviews`、`LoomaNavGraph`（启动门读 `isLoading`）
- **是否有必要存在**：有。
- **问题与改法**：
  - 删 `search: HomeSearchUiState`、`HomeSemanticSearch`。迁到 search。
  - 删 `syncBanner` 与 `HomeSyncBanner`。迁到 sync。
  - 删 `notes: List<HomeNoteItem>`。它只给搜索提供候选和给 `selectedNotes` 查找；搜索走了，`selectedNotes` 改从 `HomeTree` 查。
  - 删 `HomeNoteItem`。字段（`summary`、`coverPath`、`markdownSnippet`）与 `core/index` 条目一致，直接用。`fileName` 改为 home 私有扩展 `NoteId.fileName`。
  - 删 `pendingOpen: HomePendingOpen` 与 `onPendingOpenHandled`。原因：架构规则 规则 4 禁止在 State 里做导航握手。点击打开改为 ViewModel 返回 `NoteId?`；新建改为 `suspend fun createNote(): NoteId?`，Route 在协程里拿到结果后调 `onCreatedNote`。
  - `HomeSort` 改用 `NoteSort`。
  - `vaultName` 从 `vault.name` 派生，`vaultId`、`vaultRootPath` 合成一个 `vault: Vault?`。
  - `finishProperties`、`applyDialogError` 留在本文件，原样。
  - `HomeFileDialog` 原样。`LoadingProperties` 是非 data class，靠引用相等判断请求是否过期，保留这一意图。
- **关键代码**：

```kotlin
internal data class HomeUiState(
    val vault: Vault? = null,
    val files: HomeFilesState = HomeFilesState(),
    val isGridMode: Boolean = true,
    val sort: NoteSort = NoteSort.LAST_MODIFIED,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val busy: HomeBusy = HomeBusy.Idle,
    val error: HomeError? = null,
    val recentReveal: RecentReveal? = null,
    val selection: HomeSelection = HomeSelection.None,
    val selectedNotes: List<IndexedNote> = emptyList(),
    val dialog: HomeFileDialog? = null,
    val message: HomeMessage? = null,
    val stalledRelocation: StalledRelocation? = null,
) {
    val vaultName: String get() = vault?.name ?: "Looma"
    val topBarMode: HomeTopBarMode
}
```

`HomeUiState` 需要是 public 吗：`LoomaNavGraph` 读 `uiState.first { !it.isLoading }` 释放启动门。改为 `HomeViewModel` 暴露 `val isReady: Flow<Boolean>` 后，`HomeUiState` 可以 `internal`。

### HomeMessage.kt（新增，拆自 HomeUiState.kt）

- **来源 -> 目标**：`HomeUiState.kt` 的 `HomeUndo`、`MovedNote`、`HomeMessage`、`HomeNotice` -> `feature/home/HomeMessage.kt`
- **用途**：一次操作完成后的提示与可选撤销。`generation` 保证相同内容的连续两条消息也会触发 snackbar。
- **依赖**：`core/model`
- **使用者**：`HomeViewModel`、`HomeScreen.homeNoticeText`
- **是否有必要存在**：有，见结论 2。
- **问题与改法**：`HomeNotice.Restored` 在 home 里没有生产者，删除（trash 有自己的提示）。其余原样迁移，只改 package/import。

### HomeViewModel.kt

- **来源 -> 目标**：`feature/home/HomeViewModel.kt` -> `feature/home/HomeViewModel.kt`（重写）
- **用途**：home 的唯一 ViewModel。从 `NoteIndex` 派生目录树与当前一屏数据，处理浏览、排序、多选、新建、重命名、移动、删除、属性、撤销、卡住重定位的放弃与恢复。
- **依赖**：`core/note`（`NoteRepository`、`VaultFileException`、`VaultFileFailure`、`RelocationStalledException`）、`core/index`（`NoteIndex`、`NoteSort`）、`core/ui/markdown`（`warmMarkdownPreview`）
- **使用者**：`HomeRoute`、`HomeModule`、`LoomaNavGraph`；androidTest `HomeVaultActionsTest`
- **是否有必要存在**：有。
- **问题与改法**：
  - 删 `searchHistoryRepository`、`semanticSearchRepository`、`searchController` 以及 `setQuery`、`setSemanticSearch`、`retrySemanticSearch`、`onSearchOpened`、`onSearchClosed`、`unloadSemanticModel`、`recordSearch` 七个转发方法。迁到 search。
  - 删 `syncRepository`、`dismissedSyncAtMillis`、`dismissSyncBanner`、`syncBannerFor`。迁到 sync。
  - 删 `folderRepository`。文件夹操作改调 `notes`。
  - 删 `index`、`indexedListing`、`applyIndexChange`（约 40 行增量合并）和 `refresh()` 里的手动状态拼装（约 80 行）。原因：`core/index` 已经订阅 `NoteChange` 并维护列表，home 再维护一份副本是重复。改为 `combine(index.listing → HomeTree, notes.stalledRelocation, local)` 派生 `uiState`。路径回退到根、选择剔除已删笔记、`recentReveal` 失效，全部在派生函数里算，不再在三处手写同步。
  - `refresh(force)` 只剩：`notes.recoverRelocations()` 再 `index.refresh(force)`，失败时写 `HomeError.LoadFailed`。`ON_RESUME` 与下拉刷新调用它。
  - `finishAction` 不再 `refresh().join()`。原因：写操作经 `core/note` 发出 `NoteChange`，列表自动更新。只清空选择与对话框、设置消息。
  - `finishNoteBatch` 里手动写 `stalledRelocation` 删除。原因：改由 `notes.stalledRelocation` 派生。
  - `reportStalledRelocation` 改为：清对话框，`notes.recoverRelocations()`，再按 `notes.stalledRelocation.value` 是否为空给出 Completed 或 Unfinished。
  - `onSelectionEvent` 拆成 `onNoteClick(id): NoteId?`、`onNoteLongClick(id)`、`onFolderClick(folder)`、`onFolderLongClick(folder)`、`clearSelection()`。
  - `createNote(title)` 改为 `suspend fun createNote(title: String): NoteId?`，内部仍设置 `busy` 和 `recentReveal`。
  - `runBusyAction` 与 `runDialogAction` 结构几乎相同，合并为一个 `runAction(dialogId: Long?, block)`。
  - `warmMarkdownPreview` 在 `HomeTree` 构建时对新条目调用，放进 `flowOn(Dispatchers.Default)` 的 map 里。ViewModel 依赖 `core/ui/markdown` 是向下依赖，可接受。
- **关键代码**：

```kotlin
class HomeViewModel internal constructor(
    private val notes: NoteRepository,
    private val index: NoteIndex,
) : ViewModel() {
    private val local = MutableStateFlow(HomeLocalState())
    private val tree: Flow<HomeTree?> = index.listing
        .map { listing -> listing?.let(HomeTree::build) }
        .flowOn(Dispatchers.Default)

    internal val uiState: StateFlow<HomeUiState> =
        combine(index.listing, tree, notes.stalledRelocation, local, ::toUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    val isReady: Flow<Boolean>

    fun refresh(force: Boolean = false)
    fun openFolder(path: FolderPath)
    fun navigateUp()
    fun toggleLayout()
    fun setSort(sort: NoteSort)
    fun onNoteClick(id: NoteId): NoteId?
    fun onNoteLongClick(id: NoteId)
    fun onFolderClick(folder: VaultFolder)
    fun onFolderLongClick(folder: VaultFolder)
    fun clearSelection()
    suspend fun createNote(title: String): NoteId?
    fun onRecentRevealed(request: RecentReveal)
    fun startRename(); fun confirmRename(dialog: HomeFileDialog.Rename, name: String)
    fun startProperties()
    fun startNewFolder(); fun confirmNewFolder(name: String)
    fun startFolderRename(); fun confirmRenameFolder(name: String)
    fun startFolderDelete(); fun confirmDeleteFolder()
    fun moveSelectionTo(target: FolderPath?)
    fun deleteSelected()
    fun undo(action: HomeUndo)
    fun startAbandonStalledRelocation(); fun confirmAbandonStalledRelocation()
    fun dismissDialog()
    fun onMessageShown()

    companion object {
        internal fun factory(notes: NoteRepository, index: NoteIndex): ViewModelProvider.Factory
    }
}

private data class HomeLocalState(
    val path: FolderPath = FolderPath.Root,
    val sort: NoteSort = NoteSort.LAST_MODIFIED,
    val isGridMode: Boolean = true,
    val isRefreshing: Boolean = false,
    val busy: HomeBusy = HomeBusy.Idle,
    val error: HomeError? = null,
    val recentReveal: RecentReveal? = null,
    val selection: HomeSelection = HomeSelection.None,
    val dialog: HomeFileDialog? = null,
    val message: HomeMessage? = null,
)
```

### HomeScreen.kt

- **来源 -> 目标**：`feature/home/HomeScreen.kt` -> `feature/home/HomeScreen.kt`；`rememberVaultFolderPicker` 拆到 `HomeMoveTargetPicker.kt`；`HomeSyncBannerView` 迁到 sync
- **用途**：`HomeRoute` 把 ViewModel 接到 UI，处理生命周期、返回键、导航回调。`HomeScreen` 是无状态页面：Scaffold、三种顶栏切换、下拉刷新、横幅区、文件网格、FAB 菜单、排序面板、snackbar 与撤销、对话框。
- **依赖**：`core/ui/components`、`core/ui/notecard`、`core/ui/theme`、`core/note`（`StalledRelocation`）、`core/vault`（`VaultStorageAccess`，经 `HomeMoveTargetPicker`）
- **使用者**：`LoomaNavGraph`、`HomePreviews`
- **是否有必要存在**：有。
- **问题与改法**：
  - 删 `HomeSearchActions`。删 `HomeBrowseActions` 里的 `onOpenSyncSettings`、`onDismissSyncBanner`。
  - 删 Route 参数 `onOpenSearchResult`、`onManageSemanticSearch`、`onOpenSyncSettings`。这些导航回调由 app 直接传给 search 和 sync 的 slot。
  - 新增 Route 参数 `storage: VaultStorageAccess`，给移动选择器用。
  - 新增三个 slot 参数（见"对外契约"）。`HomeScreen` 自己 `rememberSearchBarState()`，组出 `inputField` 交给顶栏与覆盖层两处。
  - `inputField` 里的折叠态尾部按钮（`HomeListControls`）由 home 自己包一层 `AnimatedVisibility(visible = bar.currentValue != Expanded && topBarMode == Root)`。原先这段条件在 `HomeSearchField` 内部，迁移后 search 只负责把 `trailing()` 放进尾部。
  - 横幅区：同步横幅改为 `syncBanner: (@Composable () -> Unit)?`。可空的原因：`hasBanners` 决定网格顶部内边距放在横幅列还是网格上（网格在没有横幅时要能滚到顶栏下方），home 必须知道同步横幅此刻是否存在。app 依据 sync 状态传 `null` 或内容。
  - `LaunchedEffect(state.pendingOpen)` 删除。`onNoteClick = { viewModel.onNoteClick(it)?.let(onOpenNote) }`，`onCreateNoteClick = { scope.launch { viewModel.createNote(untitled)?.let(onCreatedNote) } }`。
  - `LifecycleEventEffect(ON_PAUSE) { unloadSemanticModel() }` 删除，移进 search 覆盖层 slot。
  - `homeVisible` 在 `HomeRoute` 里由 `LocalNavAnimatedContentScope` 算出，原样传给覆盖层 slot。
  - `noteGridMargin()` 改为 `NoteGridDefaults.margin()`。
  - 返回键逻辑原样：`isBackEnabled = topBarMode != Root`，选择模式下清空选择，否则回上级目录。
- **关键代码**：

```kotlin
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    storage: VaultStorageAccess,
    onOpenNote: (NoteId) -> Unit,
    onCreatedNote: (NoteId) -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    searchField: @Composable (bar: SearchBarState, trailing: @Composable () -> Unit) -> Unit,
    searchOverlay: @Composable (bar: SearchBarState, inputField: @Composable () -> Unit, isGridMode: Boolean, sort: NoteSort, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    syncBanner: (@Composable () -> Unit)? = null,
    loadingFeedbackEnabled: Boolean = true,
)
```

### HomeMoveTargetPicker.kt（新增）

- **来源 -> 目标**：`HomeScreen.kt` 的 `rememberVaultFolderPicker` + `data/vault/VaultStorageAccess.resolveFolderWithin` -> `feature/home/HomeMoveTargetPicker.kt`
- **用途**：多选后点"移动"，打开系统目录选择器。用户选的目录必须在当前 vault 内，换算成 vault 内的 `FolderPath` 交给 ViewModel；不在 vault 内时回传 `null`，ViewModel 提示无效目标。
- **依赖**：`core/vault`（`VaultStorageAccess.resolveVaultDirectory`）、`core/model`
- **使用者**：`HomeRoute`
- **是否有必要存在**：有。增加行为（SAF 结果换算与 vault 边界检查）。
- **问题与改法**：`main` 在 composable 里 `remember { VaultStorageAccess(context) }` 自建实例。改为 `HomeModule` 持有 app 传入的 `VaultStorageAccess`，`HomeRoute` 增加 `storage` 参数。不复用 vault feature 的 `rememberVaultFolderChooser`：那个流程包含全部文件权限申请和 vault 级错误类型，到移动这一步权限必然已有。
- **关键代码**：

```kotlin
@Composable
internal fun rememberMoveTargetPicker(
    storage: VaultStorageAccess,
    vaultRoot: String?,
    onPicked: (FolderPath?) -> Unit,
): () -> Unit

private fun File.folderPathWithin(root: String): FolderPath?
```

### HomePreviews.kt

- **来源 -> 目标**：`feature/home/HomePreviews.kt` -> `feature/home/HomePreviews.kt`
- **用途**：Android Studio 预览：网格、列表深色、空库、文件夹内、选择模式。
- **依赖**：`core/model`、`core/index`、`core/ui/theme`
- **使用者**：无（仅 IDE）
- **是否有必要存在**：有，见结论 2。
- **问题与改法**：删 `HomeSearchResultsPreview` 与 `searchNotes` 调用。`previewState` 改用 `HomeTree.build(NoteListing(...))`。`HomeScreen` 调用补三个空 slot：`searchField = { _, trailing -> trailing() }`、`searchOverlay = { _, _, _, _, _ -> }`、`syncBanner = null`。

### HomeSearch.kt

迁到 search（`HomeSearchResult`、`searchNotes`、`mergeSearchMatches`、`semanticAvailability`）。home 改为不持有任何搜索结果类型，只把 `SearchBarState`、`isGridMode`、`NoteSort` 交给 `searchOverlay` slot。

### HomeSearchController.kt

迁到 search，成为 search 自己的 ViewModel 逻辑，候选笔记直接读 `NoteIndex.listing`。home 不再转发任何搜索方法，只消费 `searchField` 与 `searchOverlay` 两个 slot。

### components/HomeSearchOverlay.kt

迁到 search（`HomeSearchState`、`HomeSearchOverlay`、`HomeSearchField`、`homeSearchBarColors`）。home 消费 `searchField(bar, trailing)` 与 `searchOverlay(bar, inputField, isGridMode, sort, visible)`；`HomeRootTopBar` 仍需要的 `homeSearchBarColors()` 见下文 `HomeRootTopBar.kt`。

### components/HomeSearchResults.kt

迁到 search。它用的网格与卡片改为 `core/ui/notecard` 的 `NoteGrid` 与 `NoteCard`，home 不消费它。

### components/HomeSemanticSearchControls.kt

迁到 search。它在覆盖层内部渲染，home 不消费它。

### 同步状态条（HomeScreen.kt 的 HomeSyncBannerView + HomeUiState 的 HomeSyncBanner + HomeViewModel 的 syncBannerFor/dismissSyncBanner）

迁到 sync，成为 sync 的状态条 slot。home 消费 `syncBanner: (@Composable () -> Unit)?`，放在横幅列的最后一项。

### components/HomeDialogs.kt

- **来源 -> 目标**：`feature/home/components/HomeDialogs.kt` -> 同名
- **用途**：home 的全部对话框：重命名笔记、新建文件夹、重命名文件夹共用的文本输入框，笔记属性，删除文件夹确认（显示将移入回收站的笔记数），放弃卡住重定位确认。
- **依赖**：`core/note`（`NoteProperties`、`StalledRelocation`）、`core/ui/format`、`core/ui/theme`（`TABULAR_FIGURES`）
- **使用者**：`HomeScreen`
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### components/HomeFilesGrid.kt

- **来源 -> 目标**：`feature/home/components/HomeFilesGrid.kt` -> 同名
- **用途**：当前目录的网格内容。根目录依次是"最近"横排、文件夹、笔记三个分区；子目录先文件夹后笔记，空目录显示提示。新建笔记后滚到最近行里对应卡片（`recentReveal`）。
- **依赖**：`core/ui/notecard`（`NoteGrid`、`NoteCard`、`FadedMarkdownPreview`、`noteSharedBounds`）、`core/ui/components`（`SectionHeader`）、`core/model`
- **使用者**：`HomeScreen`
- **是否有必要存在**：有。
- **问题与改法**：
  - `HomeNoteCard(note, ...)` 改为 `NoteCard(title = AnnotatedString(note.summary.title), coverPath = note.coverPath, tags = ...) { colors -> FadedMarkdownPreview(...) }`。原 `HomeNoteCard` 非搜索分支的参数原样搬过来。这段 home 版正文可写成本文件里的 `private fun HomeNoteCard`，参数只剩 note、选中、点击。
  - `noteSharedBounds(noteSharedBoundsKey(...))` 改为 `noteSharedBounds(note.id)`。
  - 选择判断改为 `note.id in selection.ids`。
  - 删掉 `HomeNoteCard.kt` 后，`HomeNoteGrid`、`homeGridPadding`、`HomeCardGap` 改用 `NoteGridDefaults`。

### components/HomeFolderCard.kt

- **来源 -> 目标**：`feature/home/components/HomeFolderCard.kt` -> 同名
- **用途**：文件夹在网格模式下是单张卡片，在列表模式下是一组分段列表项，选中时显示勾选标记。
- **依赖**：`core/ui/notecard`（`noteCardColors`）、`core/model`
- **使用者**：`HomeFilesGrid`
- **是否有必要存在**：有。
- **问题与改法**：`HomeFolderItem` 改 `VaultFolder`，`homeCardColors` 改 `noteCardColors`。其余原样。

### components/HomeFolderTopBar.kt

- **来源 -> 目标**：`feature/home/components/HomeFolderTopBar.kt` -> 同名
- **用途**：子目录顶栏：返回、标题与面包屑副标题、右侧搜索按钮和布局排序按钮。高度按搜索框占位文字测量，保证从根顶栏切过来时高度一致。
- **依赖**：`core/ui/theme`
- **使用者**：`HomeTopBar`
- **是否有必要存在**：有。
- **问题与改法**：搜索按钮只调 `searchBarState.animateToExpanded()`，不接触搜索内容，留在 home。占位文字 `R.string.home_search_placeholder` 被 home 与 search 共用，字符串资源同属 `:app` 的 `R`，不构成 feature 依赖。

### components/HomeNoteCard.kt

- **来源 -> 目标**：拆分到 `core/ui/notecard/NoteCard.kt`（外壳、颜色、预览、chip）；home 版正文并入 `HomeFilesGrid.kt` 私有函数；搜索版正文和 `SearchMatch.highlighted` 迁到 search；文件删除
- **用途**：见上面 `NoteCard.kt`。
- **依赖**：`domain.search.SearchMatch`、`HomeSearchResult`（搜索分支）、`ui.markdown`、`ui.image`
- **使用者**：`HomeFilesGrid`、`HomeSearchResults`、`HomeRecentRow` 与 `HomeFolderCard`（颜色和预览）
- **是否有必要存在**：作为 home 文件没有。
- **问题与改法**：原因见 `NoteCard.kt`。

### components/HomeNoteGrid.kt

- **来源 -> 目标**：`core/ui/notecard/NoteGrid.kt`；文件删除
- 其余见 `NoteGrid.kt`。

### components/HomeRecentRow.kt

- **来源 -> 目标**：`feature/home/components/HomeRecentRow.kt` -> 同名
- **用途**：根目录顶部"最近"横向列表，固定宽 168dp 的小卡片，标题一行加 96dp 高的渐隐预览。
- **依赖**：`core/ui/notecard`（`noteCardColors`、`FadedMarkdownPreview`）
- **使用者**：`HomeFilesGrid`
- **是否有必要存在**：有。
- **问题与改法**：`HomeRecentItem` 改 `IndexedNote`，`item.markdown` 改 `note.markdownSnippet`；`selection: Set<String>` 改 `Set<NoteId>`。

### components/HomeRootTopBar.kt

- **来源 -> 目标**：`feature/home/components/HomeRootTopBar.kt` -> 同名
- **用途**：根目录顶栏：`AppBarWithSearch`，左菜单、中间搜索框、右头像，搜索展开时左右按钮随 `progress` 渐隐。
- **依赖**：`core/ui/theme`
- **使用者**：`HomeTopBar`
- **是否有必要存在**：有。
- **问题与改法**：它调用 `homeSearchBarColors()`，该函数在 `HomeSearchOverlay.kt` 里，会迁到 search。改法：把 `homeSearchBarColors(progress)` 与 `homeSearchInputFieldColors()` 移到 `core/ui/theme`，命名 `loomaSearchBarColors`、`loomaSearchInputFieldColors`。原因：它们只组合 `LoomaTokens.colors.searchField` 与 `page`，home 顶栏和 search 覆盖层必须一致，否则展开折叠时颜色跳变。

### components/HomeSelectionBar.kt

- **来源 -> 目标**：`feature/home/components/HomeSelectionBar.kt` -> 同名
- **用途**：选择模式顶栏：关闭、标题（选中数或文件夹名）、重命名、移动、属性（单选笔记时）、删除。
- **依赖**：`core/ui/theme`
- **使用者**：`HomeTopBar`
- **是否有必要存在**：有。
- **问题与改法**：`selection.item.name` 改 `selection.folder.name`。其余原样。

### components/HomeTopBar.kt

- **来源 -> 目标**：`feature/home/components/HomeTopBar.kt` -> 同名
- **用途**：按 `HomeTopBarMode` 在三种顶栏之间淡入淡出；`HomeListControls` 是布局切换与排序两个按钮。
- **依赖**：无项目内代码（除 `R`）
- **使用者**：`HomeScreen`
- **是否有必要存在**：有。`HomeTopBarHost` 增加切换动画，`HomeListControls` 在根顶栏输入框尾部与文件夹顶栏两处使用。
- **问题与改法**：无，原样迁移，只改 package/import。

### trash/TrashUiState.kt

- **来源 -> 目标**：`feature/trash/TrashUiState.kt` -> `feature/home/trash/TrashUiState.kt`
- **用途**：回收站列表、加载与失败、行级与批量忙碌状态。
- **依赖**：无
- **使用者**：`TrashViewModel`、`TrashScreen`
- **是否有必要存在**：有。
- **问题与改法**：
  - 新增 `message: TrashMessage?`。原因：`main` 的 ViewModel 用 `onFinished` 回调把结果交回 Route，Route 再决定提示与撤销，结果没进状态，违反 UDF。改为与 home 相同的消息模式。
  - `TrashConfirm` 现在定义在这里却由 Screen 的 `remember` 持有，旋转屏幕会丢。移进状态，由 ViewModel 的 `askDelete`、`askEmpty`、`dismissConfirm` 管理。
  - `canRestoreAll` 与 `canEmptyTrash` 定义相同，合并为 `canBulk`。
- **关键代码**：

```kotlin
internal sealed interface TrashNotice {
    data object Restored : TrashNotice
    data object RestoreFailed : TrashNotice
    data object Deleted : TrashNotice
    data object ActionFailed : TrashNotice
    data class RestoredAll(val outcome: TrashBulkOutcome) : TrashNotice
    data class Emptied(val outcome: TrashBulkOutcome) : TrashNotice
    data object Undone : TrashNotice
    data object UndoFailed : TrashNotice
}

internal data class TrashMessage(val notice: TrashNotice, val undo: NoteId? = null, val generation: Long)

internal data class TrashUiState(
    val items: List<TrashEntry> = emptyList(),
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val busy: TrashBusy = TrashBusy.None,
    val confirm: TrashConfirm? = null,
    val message: TrashMessage? = null,
)
```

### trash/TrashViewModel.kt

- **来源 -> 目标**：`feature/trash/TrashViewModel.kt` -> `feature/home/trash/TrashViewModel.kt`
- **用途**：加载回收站，单条恢复（可撤销，撤销即重新删除）、单条彻底删除、全部恢复、清空。
- **依赖**：`core/note`（`NoteRepository`、`TrashedNote`、`TrashBulkOutcome`）
- **使用者**：`TrashRoute`、`HomeModule`
- **是否有必要存在**：有。
- **问题与改法**：
  - 五个方法去掉 `onFinished` 参数，结果写入 `message`。新增 `onMessageShown()`、`undo(id: NoteId)`。
  - 五个方法都是"检查忙碌、设忙碌、try、finally 清忙碌并 load"，抽成一个私有 `runAction(busy, block)`。
  - `trashAgain` 改名 `undo`，内部调 `notes.trashNote(id)`。
- **关键代码**：

```kotlin
class TrashViewModel internal constructor(private val notes: NoteRepository) : ViewModel() {
    internal val uiState: StateFlow<TrashUiState>
    fun load()
    fun restore(trashId: String)
    fun undo(id: NoteId)
    fun askDelete(entry: TrashEntry); fun confirmDelete()
    fun askEmpty(); fun confirmEmpty()
    fun dismissConfirm()
    fun restoreAll()
    fun onMessageShown()
    companion object { internal fun factory(notes: NoteRepository): ViewModelProvider.Factory }
}
```

### trash/TrashScreen.kt

- **来源 -> 目标**：`feature/trash/TrashScreen.kt` -> `feature/home/trash/TrashScreen.kt`
- **用途**：回收站页面：可折叠大标题顶栏、全部恢复与清空操作、列表行（标题、摘要、原路径、删除时间、恢复与删除按钮）、两个确认对话框、snackbar。
- **依赖**：`core/ui/components`（`DelayedLoadingIndicator`、`LoadingPage`、`MessagePage`、`PageMaxWidth`、`pageMargin`、`rememberDelayedVisibility`）、`core/ui/format`、`core/ui/theme`、`core/note`（`TrashBulkOutcome`）
- **使用者**：`LoomaNavGraph`
- **是否有必要存在**：有。
- **问题与改法**：
  - `TrashRoute` 里约 80 行回调拼装与 `rememberCoroutineScope` 删除。改为 `LaunchedEffect(state.message)` 展示 snackbar，用户点撤销时调 `viewModel.undo(id)`，最后 `onMessageShown()`。写法与 `HomeScreen` 一致。
  - `emptyTrashFeedback` 并入 `trashNoticeText(notice)`（`@Composable`，用 `pluralStringResource`），不再为测试单独 `internal`。
  - `confirm` 改读 `state.confirm`。
  - `home_error_action` 字符串继续共用，同属 `:app` 的 `R`。
- **关键代码**：

```kotlin
@Composable
fun TrashRoute(viewModel: TrashViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
```

### HomeModule.kt（新增）

- **来源 -> 目标**：新增 `feature/home/HomeModule.kt`
- **用途**：home 的装配点。持有 app 传入的 core 实例，向 app 暴露两个页面的 ViewModel factory 和移动选择器要用的 `VaultStorageAccess`。
- **依赖**：`core/note`、`core/index`、`core/vault`
- **使用者**：`LoomaApp`（`by lazy` 构造）、`LoomaNavGraph`
- **是否有必要存在**：架构规则 规则 3 要求。
- **关键代码**：

```kotlin
class HomeModule(
    private val notes: NoteRepository,
    private val index: NoteIndex,
    val storage: VaultStorageAccess,
) {
    val homeViewModelFactory: ViewModelProvider.Factory get() = HomeViewModel.factory(notes, index)
    val trashViewModelFactory: ViewModelProvider.Factory get() = TrashViewModel.factory(notes)
}
```

### 对外契约

本区域暴露（全部给 app）：

```kotlin
class HomeModule(notes: NoteRepository, index: NoteIndex, storage: VaultStorageAccess) {
    val homeViewModelFactory: ViewModelProvider.Factory
    val trashViewModelFactory: ViewModelProvider.Factory
    val storage: VaultStorageAccess
}

class HomeViewModel { val isReady: Flow<Boolean> }

@Composable fun HomeRoute(
    viewModel: HomeViewModel,
    storage: VaultStorageAccess,
    onOpenNote: (NoteId) -> Unit,
    onCreatedNote: (NoteId) -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    searchField: @Composable (bar: SearchBarState, trailing: @Composable () -> Unit) -> Unit,
    searchOverlay: @Composable (bar: SearchBarState, inputField: @Composable () -> Unit, isGridMode: Boolean, sort: NoteSort, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    syncBanner: (@Composable () -> Unit)? = null,
    loadingFeedbackEnabled: Boolean = true,
)

@Composable fun TrashRoute(viewModel: TrashViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
```

本区域新增到 core、供他人使用：`core/index/NoteSort`、`core/ui/notecard/{NoteCard, NoteCardColors, noteCardColors, FadedMarkdownPreview, NoteGrid, NoteGridDefaults, noteSharedBounds, LocalSharedTransitionScope}`、`core/ui/theme/{loomaSearchBarColors, loomaSearchInputFieldColors}`、`NotePath.parentFolder()`、`FolderPath.parentFolder()`。

本区域消费的 core API（第 7 步 需要提供，名字可调）：

```kotlin
// core/index
data class IndexedNote(val summary: NoteSummary, val coverPath: String?, val markdownSnippet: String)
data class NoteListing(
    val vault: Vault,
    val notes: List<IndexedNote>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val version: Long,
)
interface NoteIndex {
    val listing: StateFlow<NoteListing?>
    suspend fun refresh(force: Boolean)
}

// core/note
class NoteRepository {
    val stalledRelocation: StateFlow<StalledRelocation?>
    suspend fun recoverRelocations()
    suspend fun abandonStalledRelocation(journalId: String)
    suspend fun createNote(title: String, folder: FolderPath): NoteId
    suspend fun renameNote(id: NoteId, name: String): RenameOutcome
    suspend fun relocateNotes(ids: List<NoteId>, target: FolderPath): Map<NoteId, NotePath>
    suspend fun restoreLocations(moves: Map<NoteId, NotePath>): Int
    suspend fun trashNote(id: NoteId): String
    suspend fun properties(id: NoteId): NoteProperties
    suspend fun createFolder(parent: FolderPath, name: String): VaultFolder
    suspend fun renameFolder(path: FolderPath, name: String): VaultFolder
    suspend fun moveFolder(path: FolderPath, destination: FolderPath): VaultFolder
    suspend fun folderNotePaths(path: FolderPath, vaultId: VaultId): List<NotePath>
    suspend fun deleteFolder(path: FolderPath, vaultId: VaultId, expected: List<NotePath>): FolderDeleteOutcome
    suspend fun deleteEmptyFolder(path: FolderPath, vaultId: VaultId): Boolean
    suspend fun listTrashed(): List<TrashedNote>
    suspend fun restoreTrashed(trashId: String): NoteId
    suspend fun restoreTrashed(trashIds: List<String>, vaultId: VaultId? = null): TrashBulkOutcome
    suspend fun deleteTrashed(trashId: String)
    suspend fun deleteTrashed(trashIds: List<String>): TrashBulkOutcome
}
class VaultFileException(val failure: VaultFileFailure) : IOException
class RelocationStalledException(val stalled: StalledRelocation) : Exception
```

本区域消费的其他 feature：没有直接 import。search 和 sync 的内容只通过 `HomeRoute` 的 slot 参数进入，由 app 拼装。app 侧写法示意：

```kotlin
entry<LoomaRoute.Home>(...) {
    val home: HomeViewModel = viewModel(factory = app.home.homeViewModelFactory)
    val search: HomeSearchViewModel = viewModel(factory = app.search.homeSearchFactory)
    val sync by app.sync.statusBar.collectAsStateWithLifecycle()
    HomeRoute(
        viewModel = home,
        storage = app.home.storage,
        searchField = { bar, trailing -> HomeSearchField(search, bar, trailing) },
        searchOverlay = { bar, field, grid, sort, visible ->
            HomeSearchOverlay(search, bar, field, grid, sort, visible,
                onOpenResult = { id, passage -> backStack.add(LoomaRoute.Note.from(id, passage = passage)) },
                onManage = { backStack.add(LoomaRoute.SemanticSearchSettings) })
        },
        syncBanner = sync?.let { bar -> { SyncStatusBar(bar, onView = { ... }, onDismiss = app.sync::dismissStatus) } },
        ...
    )
}
```

search 与 sync 的 api 名字以它们各自的章节为准。home 只要求：`searchField` 把 `trailing()` 放进输入框尾部；`searchOverlay` 自己处理 `visible`、展开折叠、返回键、`ON_PAUSE` 释放模型；`syncBanner` 为 `null` 时不显示同步横幅。

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import，以及打破方法：

| 文件 | import 的符号 | 打破方法 |
|---|---|---|
| `HomeViewModel.kt` | `data.search.SearchHistoryRepository`、`data.search.SemanticSearchRepository` | 搜索逻辑迁到 search，home 改用 slot |
| `HomeViewModel.kt` | `data.sync.SyncRepository`、`SyncStatus`、`SyncActiveWork`、`domain.sync.SyncPhase`、`SyncRunOutcome` | 状态条迁到 sync slot；`vaultMutatedEvents` 刷新改由 `core/index` 订阅 `NoteChange` |
| `HomeViewModel.kt` | `data.folder.FolderRepository` | 删除，直接调 `core/note` |
| `HomeViewModel.kt` | `data.note.NoteIndexChange`、`NoteListEntry`（`main` 里都是 `internal`） | 改用 `core/index` 的 `NoteListing` 派生 |
| `HomeSearchController.kt` | `data.search.*`、`data.note.NoteRepository.search` | 整个文件迁到 search |
| `HomeSearch.kt` | `data.search.SemanticWorkState`、`domain.search.*` | 整个文件迁到 search |
| `components/HomeNoteCard.kt` | `domain.search.SearchMatch`、`feature.home.HomeSearchResult` | 卡片外壳进 core，搜索正文进 search |
| `HomeScreen.kt` | `ui.components.noteGridMargin` | `core/ui/notecard/NoteGridDefaults.margin()` |
| `HomeScreen.kt` | `data.vault.VaultStorageAccess.resolveFolderWithin` | `HomeMoveTargetPicker.kt` 私有换算 + `core/vault.resolveVaultDirectory` |
| `HomeFilesGrid.kt` | `ui.components.noteSharedBounds`、`noteSharedBoundsKey` | 移到 `core/ui/notecard`，改收 `NoteId` |
| `HomeRootTopBar.kt` | `homeSearchBarColors`（同包，但文件迁走） | 移到 `core/ui/theme` |
| `HomeSearchResults.kt`、`HomeSemanticSearchControls.kt` | `ui.components.DelayedContent`（已删除） | 随 search 迁移时处理，见 search 章节 |
| `TrashViewModel.kt`、`TrashScreen.kt` | `data.note.NoteRepository`、`TrashBulkOutcome` | 改 import `core/note` |

没有可行性阻塞。有两处设计上需要 第 7 步 配合，否则 home 的 ViewModel 仍要自己维护列表：

- `core/index` 必须暴露当前 vault 的完整列表 `StateFlow<NoteListing?>`，并提供 `refresh(force)` 做磁盘扫描。`main` 的 `listNotes` 把扫描、重定位恢复、结果缓存揉在一起，拆开后 home 的派生才成立。
- `core/note` 必须把卡住的重定位做成 `StateFlow<StalledRelocation?>`。`main` 里它只出现在 `listNotes` 返回值和异常里，home 靠手动写进状态。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。
2. `git grep -n -E "data\.(search|sync|folder)|domain\.(search|sync)" -- app/src/main/java/com/example/looma/feature/home` 无输出。
3. `git grep -n -E "feature\.(search|sync)" -- app/src/main/java/com/example/looma/feature/home` 无输出。
4. `app/src/test/.../feature/home/`（`HomeSelectionMachineTest`、`HomeStateMachineTest`、`HomeVaultIndexTest`、`HomePropertiesTest`；`HomeSearchTest` 随 search）、`app/src/test/.../feature/trash/TrashFeedbackTest`、`app/src/androidTest/.../feature/home/HomeVaultActionsTest` 引用的类型已删除或改名。按 架构规则 不写测试，这些文件在本步一并删除，否则 `testDebugUnitTest` 编译失败。
5. 在设备上逐项对比迁移前后：
   - 根目录：最近行、文件夹、笔记三段；网格与列表切换；三种排序。
   - 进入子目录：面包屑、返回键回上级、顶栏滚动隐藏。
   - 长按进入多选，点击切换，返回键清空选择；文件夹与笔记互斥。
   - 新建笔记直接进入编辑页，返回后最近行滚到新卡片。
   - 点击网格卡片进入笔记，有共享边界动画；返回同样有。
   - 重命名、移动（选 vault 外目录时提示无效）、删除、属性，snackbar 撤销各一次。
   - 搜索：根顶栏点搜索框展开、子目录顶栏点搜索按钮展开；返回键先折叠搜索；结果网格边距与 home 一致；切换 home 排序后关键字结果顺序跟随；从搜索结果进入笔记；进入后台再回来模型被释放。
   - 同步进行中横幅出现、网格不被顶栏遮挡；失败横幅可关闭；无横幅时网格能滚到顶栏下方。
   - 在 vault 外用文件管理器改一篇笔记，回到 app 触发 `ON_RESUME` 后列表更新。
   - 回收站：恢复后撤销、彻底删除、全部恢复、清空；旋转屏幕后确认对话框仍在。

### 未证实

- `ExpandedFullScreenSearchBar` 展开时在独立窗口里先拿到返回事件。依据是 `main` 的 `HomeRoute` 从不为搜索处理返回键，而 Folder 模式下它的返回处理是启用的；如果搜索不先拿到返回事件，展开搜索时按返回会回上级目录。没有读 M3 源码，也没有在设备上确认 `main` 的实际行为。迁移不改变这棵组件树，所以无论结论如何，行为与 `main` 相同。
- sync 下载写入是否经过 `core/note` 并发出 `NoteChange`。`main` 的 `SyncRepository.kt:217` 用 `onLocalMutated` 单独通知 home 刷新，说明当时的写入路径不更新 home 的列表。如果 第 7 步 之后 sync 仍绕过 `core/note`，需要 sync 写完调用 `NoteIndex.refresh()`，home 侧不变。
- 搜索结果需要跟随 home 的排序，这是从 `HomeViewModel.setSort` 重排 `search.results` 推断的。语义搜索结果不重排（`semanticSearch != Off` 时跳过），search 章节需保持这一点。
- `TextFieldState` 放进 search 的 ViewModel 是 Compose 官方允许的做法，本节据此让两个 slot 共享输入。search 章节可能选择别的方式，只要两个 slot 签名不变，home 不受影响。
- `warmMarkdownPreview` 的收益没有测量。如果 `core/ui/markdown` 迁移时去掉了预热缓存，这一步直接删掉即可。

---

## 第 13 步：note

本步把 `feature/note`（24 个文件）和 `app` 里的 `domain/markdown`（4 个文件）迁到 `feature/note`，并改写 note 与导航、设置、图床、Weave 之间的接口。UI 外观不变。

### 前置条件

- `core/note` 已完成（第 7 步）。本步按下文"消费的 api"使用它。名字以 第 7 步 为准，本节只列出 note 需要的能力。
- `core/index` 已完成，能按 `NoteId` 返回 `Flow<WikiContext>`。
- `imagebed` 已发布 `ImageInserter`（签名见"对外契约"）。若 imagebed 晚于本步，先在 `imagebed/api` 建接口，由旧 `ImageUploader` 包一层临时实现。
- `core/ui/markdown`（原 `ui/markdown`、`ui/image`）已迁移。
- `core/ui/components` 还缺 `SectionHeader.kt` 和 `SharedTransition.kt`（`noteSharedBounds`、`noteSharedBoundsKey`）。它们 home 和 note 都用，需先迁入 core。这两项不在 架构规则 的已迁移列表里。
- `search` 的 Weave slot 可以晚于本步。本步先定义 `NoteWeaveHost`，app 层在 search 完成前传空 slot。

### 目标目录

```
feature/note/
  api/        NoteWeaveHost.kt
  domain/     MarkdownEditing.kt, ToolbarItem.kt, TitleEdit.kt
  data/       NoteEditorPreferences.kt, ToolbarOrder.kt
  ui/         NoteViewModel.kt, NoteUiState.kt, NoteDraft.kt, SaveScheduler.kt,
              NoteScreen.kt, NoteModeScroll.kt, DraftExport.kt,
              NoteEditorSettings.kt (给设置页的 slot 和它的 ViewModel)
  ui/editor/  NoteBuffer.kt, NoteEditorController.kt
  ui/components/ BacklinksSection, NoteBodyEditor, NoteFormatBar, NoteNavigator,
              NoteNotices, NoteScrollbars, NoteTitleField, NoteTopBar, WikiLinkPanel
  NoteModule.kt
:markdown-core  domain/markdown/ImageSource.kt
```

### 问题 1：NoteViewModel 的依赖

`main` 的 `NoteViewModel(NoteRepository, SettingsRepository, ImageUploader, …)` 有四处越界：

1. 通过 `SettingsRepository` 读全局配置。只用到三项：`showInlineTitle`、`toolbarOrder`、`keepEmptyNotes`。
2. 通过 `ImageUploader.upload(uri, settings, notePath)` 上传图片。它把全部 `AppSettings` 传给图床，并自己拼 `![[name]]`。
3. `confirmWeave(vault, Connection, VaultEvidence)` 让 note 直接依赖 search 的内部类型。
4. 通过 `NoteRepository.wikiContext` / `imageContext` 手动刷新派生数据，共 6 处 `refreshWiki()`、3 处 `imageContext()`。

三项配置的读者（在 `main` 全量搜索 `app/src/main/java`）：

| 配置 | 读者 | 写者 | 归属 |
|---|---|---|---|
| `showInlineTitle` | `NoteViewModel`、`NoteScreen`、`NoteModeScrollState` | `feature/settings/SettingsScreen.kt:279` | note |
| `toolbarOrder` | `NoteViewModel`、`NoteFormatBar` | `SettingsScreen.kt:375`、`SettingsSheets.kt:66 ToolbarOrderSheet` | note |
| `keepEmptyNotes` | 只有 `NoteViewModel.load()`（`NoteUiState.shouldDiscardEmpty`） | `SettingsScreen.kt:270` | note |

三项都只有 note 读，按规则 6 归 note，存在 note 自己的 DataStore（`note_editor`）。设置页这三行和 `ToolbarOrderSheet` 搬到 note 的 `NoteEditorSettingsSection`，作为 slot 交给设置总页。

新依赖：

```kotlin
class NoteViewModel internal constructor(
    private val notes: NoteRepository,            // core/note：读、带 revision 保存、重命名、冲突副本、丢弃、图片解析、changes
    private val index: NoteIndex,                 // core/index：wikiContext(id): Flow<WikiContext>
    private val prefs: NoteEditorPreferences,     // feature/note/data
    private val images: ImageInserter,            // imagebed.api
    initialId: NoteId,
    isNewNote: Boolean,
    passage: PassageAnchor?,
    savedStateHandle: SavedStateHandle,
) : ViewModel()
```

- `VaultEvidence`、`Connection`、`Vault` 从 ViewModel 消失。Weave 通过 `NoteWeaveHost` 拿到一个"在锁内校验、插入、保存、失败回滚"的操作。
- `SettingsRepository` 消失。`keepEmptyNotes` 在离开时 `prefs.prefs.first()` 读一次，不进 UiState。
- `ImageUploader` 换成 `ImageInserter`。片段格式（`![[x]]` 或 `![](url)`）由 imagebed 决定。

### 问题 2：保存管线与 UDF

`main` 的管线：

1. 正文真相在 sora 的 `Content` 里。`NoteEditorState` 包住它，`NoteDraft` 持有 `NoteEditorState` 并记录 `baseline` 和 `revision`。ViewModel 持有 `NoteDraft`，通过 `viewModel.editor` 把缓冲区交给 UI。
2. 用户输入或 UI 命令修改 `Content`，`contentVersion` 自增。ViewModel 用 `snapshotFlow { draft.editor to draft.contentVersion }` 观察，脏了就调 `SaveScheduler.onEdit()`。
3. `SaveScheduler` 2 秒防抖，最长 15 秒必触发，然后 `enqueue { saveCurrent() }`。
4. `enqueue` 在 `editorWrites: Mutex` 下串行执行。`operationGeneration` 在"从磁盘重新载入"时自增，作废排队中的操作。
5. `saveCurrent` 用 `NoteWriteMode.Checked(revision)` 写盘，循环到不脏为止。外部改动抛 `NoteChangedExternallyException`，状态变 `Conflict`，同时写冲突副本。
6. `ON_PAUSE`/`ON_STOP` 调 `onEnterBackground()` 立即保存。
7. 返回键：`LoomaNavGraph.NoteBackHandler` 调 `requestLeave(clearFocus, onAlreadySaved)`。干净时直接返回。否则 `saveThenLeave` 保存（或丢弃空的新笔记），成功后 `leave = Ready`，`NoteRoute` 的 `LaunchedEffect` 读到 `Ready` 调 `consumeLeaveReady()` 再 `navigateUp()`。失败则 `leave = Blocked`，弹 `NoteLeaveDialog`。

结论：正文的单一真相是对的。正文只存在于 sora `Content`，UiState 从不复制正文。这和 Compose `TextFieldState` 放在 ViewModel 里的官方做法一致，保留。问题在周边的重复状态和握手标记：

| 重复或握手 | 位置 | 改法 |
|---|---|---|
| `fileName` 与 VM 私有的 `currentId` 各存一份，每次改 id 都要手动 `fileName = fileNameOf(currentId)`（6 处） | VM | UiState 存 `noteId`，`fileName` 用 getter 派生 |
| `showInlineTitle`/`toolbarOrder` 用 `collect { update }` 手动同步 | VM `init` | `combine(_state, prefs.prefs, wiki, images)` 派生 |
| `keepEmptyNotes` 在 load 时拷进 UiState | VM `load()` | 删字段，离开时读 prefs |
| `wiki` 靠 6 处 `refreshWiki()` 手动刷新 | VM | `currentId.flatMapLatest { index.wikiContext(it) }` |
| `imageContext` 在 load、retarget、rename 后各取一次 | VM | `currentId.mapLatest { notes.imageResolver(it) }` |
| `imageInsertion` 片段放进 state，UI 插入后回调 `onImageInserted()` | VM + Screen | VM 持有缓冲区，直接 `buffer.insertAtSelection(snippet)`。UI 只需在回调里请求焦点 |
| `leave = Ready` 让 UI 读后导航 | VM + Screen | `requestLeave(clearFocus, onLeft)`，VM 保存成功后调 `onLeft()`。`NoteLeave` 只留 `Idle/Saving/Blocked` |
| `rename: NoteRename` 让 UI 读后改返回栈 | VM + Screen | 删除。app 层订阅 `NoteChange.Moved` 改返回栈（见问题 5） |
| `titleCommit: Deferred<TitleCommitResult>` 让离开等待重命名 | VM | 删除。`kotlinx.coroutines.sync.Mutex` 按 FIFO 授锁，重命名先入队，离开后入队，离开时读 VM 字段 `lastTitleResult` 即可 |
| `pendingEditorWrites` 是 Compose `mutableIntStateOf`，但只被 `requiresSaveBeforeLeaving` 命令式读取 | VM | 改成普通 `Int` |
| `retargetVersion`、`initialStartPending`、`onRouteStarted(id, version)` | VM + Route | 删除。VM 订阅 `notes.changes` 的 `Moved` 自己换 id。`ON_START` 只调 `onStart()` 在干净时重读磁盘 |
| `matchesPassage` 让 UI 在 `LaunchedEffect` 里命令式问 VM | Screen | `passage` 作为 VM 构造参数。load 后 VM 判定，写入 `passageStart: Int?` 或发 `NoteNotice.PassageChanged` |
| `imageUploadError`、`titleError`、`renameNotice` 三个一次性消息、三个 `onXxxShown` | VM | 合并为 `notices: List<NoteNotice>` 和一个 `onNoticeShown(notice)` |
| `titleBuffer` 在导航 entry 里 `rememberSaveable` 再传进来；`titleFocused` 只写不读 | `LoomaNavGraph.kt:457-480` | `titleBuffer` 移进 `NoteRoute`（entry 装饰器已按 entry 保存状态）。`titleFocused` 删 |
| `NoteEditorState` 同时装文本缓冲和 `CodeEditor` View 绑定、滚动、header 偏移 | VM 持有 | 拆成 VM 持有的 `NoteBuffer` 和 UI `remember` 的 `NoteEditorController`（见下文） |

`SaveScheduler` 保留。它实现"防抖 + 最长等待"，Flow 自带的 `debounce` 没有最长等待。

`isLoading`、`loadFailed`、`readOnlyPreview` 三个字段能组合出非法状态，改成 `load: NoteLoad` 密封类型。

UI 直接改缓冲区的路径（格式命令、插入 wiki 链接、阅读模式勾选框、撤销重做）保留。它们和键盘输入一样是编辑器输入，保存管线通过 `version` 看到它们。

### 问题 3：哪些文件值得存在

| 文件 | 结论 | 原因 |
|---|---|---|
| `NoteMode.kt` | 并入 `NoteModeScroll.kt` | 一行枚举，只在 mode 切换与滚动相关代码里用 |
| `NoteModeScroll.kt` + `NoteModeScrollState.kt` | 合并为 `ui/NoteModeScroll.kt` 一个类 | `NoteModeScroll` 只被 `NoteModeScrollState` 私有持有，两层之间没有独立的使用者 |
| `ReadingAnchor.kt` | 并入 `NoteModeScroll.kt` | 只被滚动代码使用 |
| `NoteTitle.kt` | 保留，改名 `domain/TitleEdit.kt` | 标题规则被 `NoteTitleField` 和 VM 两处使用，命名了一个概念 |
| `DraftExport.kt` | 保留 | 有行为：先写暂存文件再走 SAF，进程被杀后 `pending` 仍能恢复 |
| `NoteBuffer.kt`（`applyMarkdownCommand`） | 删除，变成 `NoteBuffer.apply(command)` | 一个函数，只转调 `MarkdownEditing.replacement` |
| `NoteTextField.kt` | 并入 `NoteTitleField.kt`，改 `private` | 只有 `NoteTitleField` 一个调用方。它有行为（插入手柄超时），所以不删 |
| `NoteDraft.kt` | 保留 | 有行为：基线、revision、脏检查、重命名后变基 |
| `SaveScheduler.kt` | 保留 | 有行为 |

### 问题 4：domain/markdown 的去向

| 文件 | 去向 | 理由 |
|---|---|---|
| `MarkdownEditing.kt` | `feature/note/domain` | 只有 note 用。`NoteScreen` 依赖 `internal` 的 `FenceIndex` 和三参 `formatState`，留在 `:app` 内不用放宽可见性 |
| `ToolbarItem.kt` | `feature/note/domain` | 工具栏是 note 的概念。设置页改由 note 的 slot 编辑，不再 import |
| `ToolbarOrder.kt` | `feature/note/data` | 只是 DataStore 的编码和恢复 |
| `ImageSource.kt` | `:markdown-core` 的 `domain/markdown/ImageSource.kt`，删掉 `ImageContext` | `ImageSize`、`splitImageSize` 解析 markdown 图片语法 `\|WxH`。`ImageSource` 是图片引用解析后的结果。用户有 core/note、core/ui/image、core/ui/markdown、home、imagebed，都能依赖 `:markdown-core`。包名不变，多数 import 不用改 |

imagebed 对 `ImageSource` 的依赖：`ImageUploader.resolveAttachmentReference` 调 `data/note` 的 `internal resolveImageSource`，校验生成的引用能解析回刚写的文件。这是 core/note 内部逻辑外泄。改法：core/note 的附件写入 api 直接返回可用的引用字符串（架构规则 已把"附件写入"划给 core/note），imagebed 不再碰 `resolveImageSource`。

### 问题 5：导航契约

`main` 的做法：

- `LoomaRoute.Note(vaultId, relativePath, isNew, visitId, retargetVersion, passage)`。
- `visitId` 是 `clazzContentKey`，同一篇笔记在返回栈出现两次时各有独立 ViewModel。改路径后 key 不变，ViewModel 保留。
- 重命名成功后 VM 设 `rename`，`NoteRoute` 读到后调 `backStack.retargetNoteVisits(from, to, route.visitId)`。它把栈里所有指向 `from` 的 entry 改成 `to`，非发起方的 `retargetVersion + 1`。
- 非发起方 entry 回到前台时 `ON_START` 调 `onRouteStarted(id, retargetVersion)`，VM 比较版本后换 id 并重读磁盘（重命名会改写链接）。

问题：

- 只覆盖 note 页内的重命名。home、agent tools 移动或重命名笔记时返回栈不会更新。
- 版本号是在路由里传递的握手。

改法：

- 删除 `retargetVersion`。保留 `visitId` 和 `passage`。
- `retargetNoteVisits` 去掉 `originatingVisitId` 参数，留在 `app/navigation`。路由需要更新，进程被杀后恢复才会打开新路径。
- app 层在 `LoomaNavGraph` 顶层订阅 `notes.changes`，收到 `NoteChange.Moved` 就改返回栈。所有来源的移动都走这一条。
- 每个 `NoteViewModel` 自己订阅 `Moved(from == currentId)`，换 id，干净时重读磁盘。发起重命名的 VM 已用 `rebaseAfterRename` 处理自身，收到自己的事件时 id 已相同，直接忽略。
- `NoteBackHandler` 留在 `app/navigation`，因为它用了 `LoomaNavGraph.kt` 私有的 `LocalSceneBackState`。它只读 `uiState.leave == Blocked`，并调 `requestLeave(clearFocus, onLeft = navigateUp)`。
- 删除 `LoomaNavGraph.kt:77` 未使用的 `import titleEditFor`。

```kotlin
@Serializable
data class Note(
    val vaultId: String,
    val relativePath: String,
    val isNew: Boolean = false,
    val visitId: String = UUID.randomUUID().toString(),
    val passage: PassageAnchor? = null,
) : LoomaRoute

internal fun MutableList<NavKey>.retargetNoteVisits(from: NoteId, to: NoteId)

// LoomaNavGraph 顶层
LaunchedEffect(notes) {
    notes.changes.filterIsInstance<NoteChange.Moved>().collect { backStack.retargetNoteVisits(it.from, it.to) }
}
```

若 core/note 对文件夹移动只发一条批量事件，`retargetNoteVisits` 需要按路径前缀改写。这取决于 第 7 步 的 `NoteChange` 定义。

---

### 逐文件说明

#### `domain/markdown/ImageSource.kt`

- **来源 -> 目标**：拆分。`ImageSize`、`splitImageSize`、`ImageSource` -> `:markdown-core/.../domain/markdown/ImageSource.kt`。`ImageContext` 删除。
- **用途**：`ImageSize` 解析 `|300x200` 尺寸后缀。`ImageSource` 表示解析后的图片：本地文件路径或 https 地址。`ImageContext` 是 vault 根目录加笔记文件路径，给 UI 构造解析器用。
- **依赖**：无。
- **使用方**：`data/note/ImageReference.kt`、`NoteCover.kt`、`VaultRelocation.kt`、`NoteFileStore.kt`（`ImageContext`）、`data/image/ImageUploader.kt`、`feature/home/components/HomeNoteCard.kt`、`ui/image/LoomaAsyncImage.kt`、`ui/markdown/MarkdownImage.kt`、`LoomaMarkdownImage.kt`、`feature/note/NoteUiState.kt`。
- **是否有必要存在**：是。被多处使用。
- **问题与改法**：
  - `splitImageSize` 是 `internal`，跨模块后 `ui/markdown` 和 core/note 用不到。改 `public`。
  - `ImageContext` 只为让 `NoteScreen` 调 core 内部的 `resolveImageSource`。改由 core/note 提供 `NoteImageResolver`，删除 `ImageContext`。
- **关键代码**：

```kotlin
// :markdown-core
fun splitImageSize(reference: String): Pair<String, ImageSize?>
```

#### `domain/markdown/ToolbarItem.kt`

- **来源 -> 目标**：`feature/note/domain/ToolbarItem.kt`，`internal`。
- **用途**：工具栏按钮枚举。`id` 用于持久化，`DEFAULT_ORDER` 是默认顺序。
- **依赖**：无。
- **使用方**：`NoteUiState`、`NoteScreen`、`NoteFormatBar`、`data/settings/AppSettings.kt`、`SettingsRepository.kt`、`feature/settings/SettingsScreen.kt`、`SettingsSheets.kt`、`SettingsViewModel.kt`。
- **是否有必要存在**：是。
- **问题与改法**：全局设置和设置页 import 它。设置项搬进 note 后只剩 note 内部使用，可设 `internal`。
- **关键代码**：无，只改 package。

#### `domain/markdown/ToolbarOrder.kt`

- **来源 -> 目标**：`feature/note/data/ToolbarOrder.kt`，`internal`。
- **用途**：把工具栏顺序编码成逗号分隔字符串，恢复时去重并把新增按钮补到末尾。
- **依赖**：`ToolbarItem`。
- **使用方**：`data/settings/SettingsRepository.kt`。
- **是否有必要存在**：是。它有行为（补齐新按钮）。
- **问题与改法**：改由 `NoteEditorPreferences` 调用。其余原样。
- **关键代码**：无。

#### `domain/markdown/MarkdownEditing.kt`

- **来源 -> 目标**：`feature/note/domain/MarkdownEditing.kt`。
- **用途**：格式命令（加粗、标题、列表、代码块、表格等）的纯文本变换，以及计算光标处的格式状态供工具栏高亮。`FenceIndex` 缓存代码围栏位置，让格式状态计算不必每次全文扫描。
- **依赖**：无。
- **使用方**：`NoteBuffer.kt`、`NoteScreen.kt`、`NoteFormatBar.kt`。
- **是否有必要存在**：是。
- **问题与改法**：不进 `:markdown-core`。只有 note 用，且 note 用到 `internal` 成员，移模块要放宽可见性。`MarkdownEditing.apply` 和两参 `formatState` 只有测试使用，保留给测试。
- **关键代码**：无。

#### `feature/note/NoteTitle.kt`

- **来源 -> 目标**：`feature/note/domain/TitleEdit.kt`。
- **用途**：判断标题输入是否需要重命名：空则恢复原名，与原名或上次提交相同则忽略，否则返回新名。
- **依赖**：无。
- **使用方**：`NoteViewModel`、`components/NoteTitleField.kt`、`navigation/LoomaNavGraph.kt`（未使用的 import）。
- **是否有必要存在**：是。两处使用。
- **问题与改法**：删除导航里未用的 import。可设 `internal`。
- **关键代码**：无。

#### 新增 `feature/note/data/NoteEditorPreferences.kt`

- **来源 -> 目标**：新文件。取代 `SettingsRepository` 里与 note 有关的三项。
- **用途**：note 自己的 DataStore，文件名 `note_editor`。
- **依赖**：`ToolbarItem`、`ToolbarOrder`、DataStore。
- **使用方**：`NoteViewModel`、`NoteEditorSettingsViewModel`。
- **是否有必要存在**：是。规则 6。
- **问题与改法**：键名沿用 `main` 的 `SettingsPreferences` 键名。DataStore 文件换了，用户已有的这三项会回到默认值。本项目处于个人开发阶段，不写迁移。
- **关键代码**：

```kotlin
internal data class NoteEditorPrefs(
    val showInlineTitle: Boolean = true,
    val keepEmptyNotes: Boolean = false,
    val toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
)

internal class NoteEditorPreferences(context: Context) {
    val prefs: Flow<NoteEditorPrefs>
    suspend fun setShowInlineTitle(value: Boolean)
    suspend fun setKeepEmptyNotes(value: Boolean)
    suspend fun setToolbarOrder(order: List<ToolbarItem>)
}
```

#### `feature/note/NoteEditorState.kt`

- **来源 -> 目标**：拆分到 `ui/editor/NoteBuffer.kt` 和 `ui/editor/NoteEditorController.kt`。
- **用途**：包住 sora `Content`。负责文本版本号、选区镜像、撤销重做状态；还负责绑定 `CodeEditor` View、布局就绪状态、header 折叠偏移、滚动指标、IME 焦点。
- **依赖**：sora-editor。
- **使用方**：`NoteDraft`、`NoteBuffer.kt`、`NoteModeScroll(State)`、`NoteScreen`、`components/NoteBodyEditor.kt`、`NoteReadScrollbar.kt`。
- **是否有必要存在**：是，但职责过多。
- **问题与改法**：
  - ViewModel 持有的对象里装着 `CodeEditor` View 引用、header 偏移、滚动指标。旋转屏幕后 View 重建，header 偏移却留在 VM，两者不一致。View 引用也不该挂在 VM 持有的对象上。
  - 改法：`NoteBuffer` 只装文本（`Content`、`version`、`selection`、`canUndo/canRedo/isEmpty`、`replaceRange`、`undo/redo`、`apply(command)`、`insertAtSelection`）。VM 通过 `NoteDraft` 持有它。
  - `NoteEditorController` 在 UI `remember(buffer)`，装 attach/detach、布局阶段、header、滚动、`captureScrollPosition`、`scrollToY`、`verticalTopFor`、焦点。
  - 外部编辑遇到输入法组合文本时要 `restartInput()`，撤销在绑定时要走 `editor.undo()`。为此 `NoteBuffer` 暴露一个 `binding: EditorBinding?`，由 controller 在 attach 时设置、detach 时清空。VM 只看到接口，不看到 View。
- **关键代码**：

```kotlin
@Stable
internal class NoteBuffer(initialText: String = "", initialSelection: TextRange = TextRange.Zero) {
    val content: Content
    val version: Long
    val selection: TextRange
    val canUndo: Boolean
    val canRedo: Boolean
    val isEmpty: Boolean
    val length: Int
    internal var binding: EditorBinding?
    fun snapshot(): String
    fun replaceRange(start: Int, end: Int, replacement: String, newSelection: TextRange? = null)
    fun insertAtSelection(snippet: String)
    fun apply(command: MarkdownCommand)
    fun setSelection(range: TextRange)
    fun undo()
    fun redo()
}

internal interface EditorBinding {
    fun beforeExternalEdit()
    fun applySelection(range: TextRange)
    fun undo(): Boolean
    fun redo(): Boolean
}

@Stable
internal class NoteEditorController(val buffer: NoteBuffer) : EditorBinding {
    val headerOffsetPx: Float
    var headerHeightPx: Float
    val scrollMetrics: EditorScrollMetrics
    val isLayoutReady: Boolean
    val totalScrollOffsetY: Float
    fun attach(editor: CodeEditor, onScrollChanged: (Int) -> Unit)
    fun detach(editor: CodeEditor)
    fun requestFocus()
    fun clearFocus()
    fun expandHeader()
    fun dragHeaderBy(delta: Float)
    fun prepareHeaderForScroll(atTop: Boolean)
    fun captureScrollPosition(): EditScrollPosition?
    suspend fun awaitLayoutReady(): CodeEditor
    fun scrollToY(y: Int)
    fun scrollToFraction(fraction: Float)
    fun verticalTopFor(offset: Int): Float
    fun verticalBottomFor(offset: Int): Float
}
```

#### `feature/note/NoteBuffer.kt`

- **来源 -> 目标**：删除，逻辑并入 `NoteBuffer.apply(command)`。
- **用途**：把 `MarkdownEditing.replacement` 的结果写回缓冲区。
- **依赖**：`MarkdownEditing`、`NoteEditorState`。
- **使用方**：`NoteScreen.kt:854`。
- **是否有必要存在**：否。单函数转发。
- **问题与改法**：文件名与新类 `NoteBuffer` 冲突，先删此文件再建新类。
- **关键代码**：见上。

#### `feature/note/NoteDraft.kt`

- **来源 -> 目标**：`ui/NoteDraft.kt`。
- **用途**：记录最后一次写盘的内容（基线）和 revision，判断缓冲区是否脏。重命名后若磁盘内容被链接改写，没有本地编辑就替换缓冲区，有本地编辑就报冲突。
- **依赖**：`NoteEditorState`、`Note`、`NoteRevision`。
- **使用方**：`NoteViewModel`。
- **是否有必要存在**：是。
- **问题与改法**：持有类型从 `NoteEditorState` 改为 `NoteBuffer`。`replaceFromDisk` 每次新建缓冲区对象，UI 的 `remember(buffer)` 依赖这一点重置格式状态和预览，保留此行为。删掉只有一处调用的 `replaceFromDisk(note: Note, …)` 重载。
- **关键代码**：

```kotlin
internal class NoteDraft {
    val buffer: NoteBuffer
    val revision: NoteRevision
    val isDirty: Boolean
    fun replaceFromDisk(content: String, revision: NoteRevision, selection: TextRange = TextRange.Zero)
    fun markWritten(content: String, revision: NoteRevision)
    fun rebaseAfterRename(note: Note): NoteSaveProblem.Conflict?
}
```

#### `feature/note/SaveScheduler.kt`

- **来源 -> 目标**：`ui/SaveScheduler.kt`。
- **用途**：编辑后 2 秒无新编辑则保存，连续编辑最长 15 秒必保存。
- **依赖**：协程。
- **使用方**：`NoteViewModel`。
- **是否有必要存在**：是。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### `feature/note/NoteUiState.kt`

- **来源 -> 目标**：`ui/NoteUiState.kt`。
- **用途**：页面状态和保存问题、离开状态、错误类型的定义，以及几个纯状态变换。
- **依赖**：`ImageContext`、`ToolbarItem`、`NoteId`、`NotePath`、`NoteRevision`、`WikiContext`。
- **使用方**：`NoteViewModel`、`NoteScreen`、`components/NoteNotices.kt`、`navigation/LoomaNavGraph.kt`（`NoteLeave`）。
- **是否有必要存在**：是。
- **问题与改法**：见问题 2 的表。具体：
  - 删 `fileName` 存储字段，改 getter。
  - 删 `keepEmptyNotes`、`imageInsertion`、`rename`、`NoteRename`、`ImageInsertion`、`NoteLeave.Ready`。
  - `isLoading/loadFailed/readOnlyPreview` 合并为 `load`。
  - 三个一次性消息合并为 `notices`。
  - `NoteImageError` 与 imagebed 的失败枚举一一对应，删除，直接用 `ImageInsertFailure`。
  - `imageContext` 换成 `images: NoteImageResolver?`。
  - `shouldDiscardEmpty` 改为接收 `keepEmptyNotes` 参数。
- **关键代码**：

```kotlin
sealed interface NoteLoad {
    data object Loading : NoteLoad
    data object Failed : NoteLoad
    data class ReadOnly(val preview: String) : NoteLoad
    data object Ready : NoteLoad
}

enum class NoteLeave { Idle, Saving, Blocked }

sealed interface NoteNotice {
    data class TitleFailed(val error: NoteTitleError) : NoteNotice
    data class ImageFailed(val failure: ImageInsertFailure, val detail: String?) : NoteNotice
    data class Renamed(val linksUpdated: Int, val linksFailed: Int) : NoteNotice
    data object PassageChanged : NoteNotice
}

data class NoteUiState(
    val noteId: NoteId,
    val isNewNote: Boolean,
    val load: NoteLoad = NoteLoad.Loading,
    val saveProblem: NoteSaveProblem? = null,
    val exceedsSizeLimit: Boolean = false,
    val conflictCopy: NotePath? = null,
    val leave: NoteLeave = NoteLeave.Idle,
    val isRenaming: Boolean = false,
    val isInsertingImage: Boolean = false,
    val passageStart: Int? = null,
    val notices: List<NoteNotice> = emptyList(),
    val wiki: WikiContext = WikiContext.Empty,
    val images: NoteImageResolver? = null,
    val showInlineTitle: Boolean = true,
    val toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
) {
    val fileName: String get() = noteId.path.relativePath.substringAfterLast('/').substringBeforeLast('.')
}
```

#### `feature/note/NoteViewModel.kt`

- **来源 -> 目标**：`ui/NoteViewModel.kt`。
- **用途**：单篇笔记的读、自动保存、冲突处理、重命名、离开前保存、插入图片、Weave 插入。
- **依赖**（`main`）：`data.note.*`、`data.settings.SettingsRepository`、`data.image.*`、`data.assistant.Connection/VaultEvidence/addition`、`domain.model.*`、`domain.search.PassageAnchor`、`domain.wiki.WikiContext`。
- **使用方**：`NoteScreen`、`components/WeaveAction.kt`、`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：是。
- **问题与改法**：
  - 依赖按问题 1 替换。
  - 内部状态按问题 2 简化：用 `MutableStateFlow<NoteId>` 存当前 id，`uiState` 用 `combine` 派生，删 `titleCommit`、`retargetVersion`、`initialStartPending`、`wikiRefreshJob`、`refreshWiki()`。
  - `confirmWeave` 改成通用的 `insertAndSave(plan)`，VM 不再认识 Weave。
  - `uploadImage` 改成 `insertImage(uri, onInserted)`，结果直接写进缓冲区。
  - `onRouteStarted(id, version)` 改成 `onStart()`。
  - `consumeLeaveReady`、`onRenameNavigated`、`onImageInserted`、三个 `onXxxShown` 删除。
  - `matchesPassage` 改为 load 后内部判定。
  - `savedStateHandle` 保存选区的逻辑保留。
- **关键代码**：

```kotlin
class NoteViewModel internal constructor(/* 见问题 1 */) : ViewModel() {
    val uiState: StateFlow<NoteUiState>
    internal val buffer: NoteBuffer

    fun load()
    fun onStart()
    fun onBackground()
    fun commitTitle(raw: String)
    fun insertImage(uri: Uri, onInserted: () -> Unit)
    fun retrySave()
    fun overwrite()
    fun reloadFromDisk()
    fun requestLeave(clearFocus: () -> Unit, onLeft: () -> Unit)
    fun saveThenLeave(force: Boolean, onLeft: () -> Unit)
    fun dismissLeaveBlocked()
    fun onNoticeShown(notice: NoteNotice)
    fun prepareToOpenLinkedNote(): Boolean
    internal suspend fun insertAndSave(plan: suspend (source: String) -> NoteInsertion?): Boolean

    companion object {
        internal fun factory(
            notes: NoteRepository,
            index: NoteIndex,
            prefs: NoteEditorPreferences,
            images: ImageInserter,
            id: NoteId,
            isNew: Boolean,
            passage: PassageAnchor?,
        ): ViewModelProvider.Factory
    }
}
```

`insertAndSave` 的语义：在 `editorWrites` 锁内取快照，调 `plan(source)`。返回 null 或快照已变化则放弃。否则插入、`saveCurrent`，保存失败则删掉插入的文本并返回 false。这与 `main` 的 `confirmWeave` 行为一致，只是校验逻辑由调用方提供。

#### `feature/note/NoteMode.kt`、`ReadingAnchor.kt`、`NoteModeScroll.kt`、`NoteModeScrollState.kt`

- **来源 -> 目标**：合并为 `ui/NoteModeScroll.kt`。
- **用途**：阅读和编辑两种模式切换时保持阅读位置。阅读模式记录可见块和块内比例（`ReadingAnchor`），编辑模式记录首行源码偏移（`EditScrollPosition`）。切换后等布局或预览就绪再滚到对应位置。也处理从搜索结果打开指定段落、大纲跳转、给 Weave 提供当前焦点位置。
- **依赖**：`NoteEditorState`、`:markdown-core` 的 `ReadingBlock`、`ReadingBlocks`、`PreparedMarkdown`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：合并后的一个类有必要。拆成两层没有必要。
- **问题与改法**：
  - `NoteModeScroll` 只被 `NoteModeScrollState` 私有持有，合并为 `NoteModeScrollState`。
  - 构造参数从 `NoteEditorState` 改为 `NoteEditorController`。
  - `showInlineTitle` 在每个方法里传一遍，改为构造参数，或由 `rememberNoteModeScrollState(controller, showInlineTitle)` 传入。
- **关键代码**：

```kotlin
internal enum class NoteMode { Read, Edit }

@Stable
internal class NoteModeScrollState(
    val readScroll: LazyListState,
    private val editor: NoteEditorController,
    private val hasHeader: () -> Boolean,
) {
    val pendingModeScroll: ModeScrollRequest?
    fun navigateToRange(mode: NoteMode, source: String, range: TextRange)
    fun currentFocus(mode: NoteMode, preview: PreparedMarkdown?): TextRange?
    fun prepareModeToggle(current: NoteMode, preview: PreparedMarkdown?): NoteMode
    fun canShowOpeningPreview(previewIsCurrent: Boolean, passageReady: Boolean): Boolean
    suspend fun openPassage(offset: Int, preview: PreparedMarkdown.Ready)
    suspend fun applyPendingScroll(request: ModeScrollRequest?, preview: PreparedMarkdown?)
}
```

#### `feature/note/DraftExport.kt`

- **来源 -> 目标**：`ui/DraftExport.kt`。
- **用途**：保存失败或冲突时，把当前草稿导出为用户选定位置的 `.md`。先写到 `noBackupFilesDir` 暂存，再走 SAF `CreateDocument`。
- **依赖**：`R`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### `feature/note/NoteScreen.kt`

- **来源 -> 目标**：`ui/NoteScreen.kt`。
- **用途**：`NoteRoute` 收集状态、处理生命周期、图片选择器、加载和错误页。`NoteWorkspace` 是主界面：顶栏、保存横幅、阅读/编辑切换、预览准备、格式状态计算、wiki 链接面板、工具栏、snackbar。
- **依赖**：`data.note.resolveImageSource`、`domain.markdown.*`、`domain.search.PassageAnchor`、`domain.wiki.WikiContext`、`ui.components.*`、`ui.markdown.*`、`ui.theme.*`、本 feature 的 components。
- **使用方**：`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：是。
- **问题与改法**：
  - `NoteRoute` 参数删掉 `titleBuffer`、`noteId`、`retargetVersion`、`onTitleFocusChange`、`onRenameNavigate`、`passage`。这些改由 VM 状态提供，或在内部 `rememberSaveable`。
  - `weaveAction: @Composable (() -> TextRange?) -> Unit` 改成 `weave: @Composable (NoteWeaveHost) -> Unit`。`NoteRoute` 内 `remember(viewModel, modeScroll)` 构造 host 实现。
  - `LaunchedEffect(state.rename, leaveReady)` 删除。
  - `resolveImageSource` 调用改为 `state.images?.resolve(link, refresh)`，供给 `LocalImageSourceResolver` / `LocalImageSourceRetryResolver`。
  - 三个消息 `LaunchedEffect` 合并为一个，读 `state.notices.firstOrNull()`。
  - 图片插入的 `LaunchedEffect(state.imageInsertion)` 删除。选择器回调改成 `viewModel.insertImage(uri) { controller.requestFocus() }`。
  - `LoomaIcon` 改 `Icon(painterResource(..))`，components 同理。
  - 文件约 900 行。`NoteReadBody`、`NoteEditFormatBar`、状态页三个小组件可以拆到 `ui/components/`。这不是必须的。
- **关键代码**：

```kotlin
@Composable
fun NoteRoute(
    viewModel: NoteViewModel,
    onNavigateUp: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    modifier: Modifier = Modifier,
    weave: @Composable (NoteWeaveHost) -> Unit = {},
)
```

#### `components/BacklinksSection.kt`

- **来源 -> 目标**：`ui/components/BacklinksSection.kt`，改 `internal`。
- **用途**：阅读模式底部的反向链接列表。
- **依赖**：`domain.wiki.Backlink`（随 第 7 步 进 core/index）、`ui.components.SectionHeader`、`LoomaIcon`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：`LoomaIcon` 改 `Icon`。`SectionHeader` 需先迁入 core/ui/components。
- **关键代码**：无。

#### `components/NoteBodyEditor.kt`

- **来源 -> 目标**：`ui/components/NoteBodyEditor.kt`。
- **用途**：用 `AndroidView` 嵌入自定义 `CodeEditor`。处理配色、字体、可折叠的 header（内联标题）、输入法组合文本、触摸拖动 header、编辑模式滚动条。
- **依赖**：`NoteEditorState`、`ui.components.PageMaxWidth/pageMargin`、`ui.theme.LoomaTokens/rememberNoteBodyTypeface`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：参数 `editorState: NoteEditorState` 改为 `controller: NoteEditorController`。只用到 attach/detach/header/isEmpty/isLayoutReady，都在 controller 或 `controller.buffer` 上。
- **关键代码**：无。

#### `components/NoteFormatBar.kt`

- **来源 -> 目标**：`ui/components/NoteFormatBar.kt`。
- **用途**：按 `toolbarOrder` 排列的格式工具栏。按格式状态高亮，图片上传时显示延迟出现的进度。
- **依赖**：`MarkdownCommand`、`MarkdownFormatState`、`MarkdownInlineStyle`、`MarkdownBlockStyle`、`ToolbarItem`、`LoomaIcon`、`rememberDelayedVisibility`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：`ToolbarItem.InsertFile` 在枚举里但被 `filterNot` 永远过滤，也有一个永远不会显示的分支（`NoteFormatBar.kt:76,115`）。这是死代码。是否删除这个枚举值由操作者决定，删除会影响已保存的顺序字符串（`restore` 会忽略未知 id，不会崩）。
- **关键代码**：无。

#### `components/NoteNavigator.kt`

- **来源 -> 目标**：`ui/components/NoteNavigator.kt`。
- **用途**：顶栏的大纲按钮，列出标题，点击后跳转到源码范围。
- **依赖**：`:markdown-core` 的 `MarkdownNavigation`、`PreparedMarkdown`，`DelayedLoadingIndicator`、`LoomaIcon`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：`LoomaIcon` 改 `Icon`。其余原样。
- **关键代码**：无。

#### `components/NoteNotices.kt`

- **来源 -> 目标**：`ui/components/NoteNotices.kt`。
- **用途**：保存失败或冲突的横幅（重试、导出、重新载入、覆盖），以及离开被阻止时的对话框。
- **依赖**：`NoteUiState`、`ErrorBanner`、`ErrorBannerAction`、`pageMargin`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### `components/NoteReadScrollbar.kt`

- **来源 -> 目标**：`ui/components/NoteScrollbars.kt`。
- **用途**：阅读模式（`LazyListState`）和编辑模式（sora 滚动指标）共用的可拖动滚动条。
- **依赖**：`NoteEditorState`。
- **使用方**：`NoteScreen`（阅读）、`NoteBodyEditor`（编辑）。
- **是否有必要存在**：是。
- **问题与改法**：编辑滚动条改读 `NoteEditorController.scrollMetrics` 并调 `scrollToFraction`。文件名改成能涵盖两者的名字。
- **关键代码**：无。

#### `components/NoteTextField.kt`

- **来源 -> 目标**：并入 `ui/components/NoteTitleField.kt`，改 `private`。
- **用途**：`BasicTextField` 包装，控制插入手柄在无障碍超时后隐藏。
- **依赖**：无项目内依赖。
- **使用方**：只有 `NoteTitleField`。
- **是否有必要存在**：有行为，保留代码，不单独成文件。
- **问题与改法**：见上。
- **关键代码**：无。

#### `components/NoteTitleField.kt`

- **来源 -> 目标**：`ui/components/NoteTitleField.kt`。
- **用途**：标题输入。失焦或按完成时提交，空标题恢复原名，出错时恢复原名，新笔记首次进入时全选并弹键盘，组件销毁时若仍聚焦则补一次提交。
- **依赖**：`NoteTitleError`、`titleEditFor`、`NoteTextField`。
- **使用方**：`NoteScreen`（顶栏标题和内联标题两处）。
- **是否有必要存在**：是。
- **问题与改法**：销毁时补提交依赖 `requestLeave` 先 `clearFocus()` 同步触发 `commitTitle`，再入队离开操作。去掉 `titleCommit` 后，这个顺序靠 Mutex 的 FIFO 保证，要在验证里覆盖（见"验证"）。
- **关键代码**：无。

#### `components/NoteTopBar.kt`

- **来源 -> 目标**：`ui/components/NoteTopBar.kt`。
- **用途**：返回、标题、动作区（大纲和 Weave）、模式切换按钮。
- **依赖**：`NoteMode`、`LoomaIcon`、`LoomaTokens`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：参数名 `weaveAction` 实际承载大纲和 Weave 两个按钮，改名 `actions`。`LoomaIcon` 改 `Icon`。
- **关键代码**：无。

#### `components/WikiLinkPanel.kt`

- **来源 -> 目标**：`ui/components/WikiLinkPanel.kt`。
- **用途**：编辑模式下的 wiki 链接选择面板，模糊过滤候选笔记，生成最短且不歧义的引用。
- **依赖**：`domain.wiki.WikiNote`、`wikiNameOf`、`wikiPathOf`（随 第 7 步 迁移）、`LoomaIcon`、`LoomaTokens`。
- **使用方**：`NoteScreen`。
- **是否有必要存在**：是。
- **问题与改法**：`LoomaIcon` 改 `Icon`。其余原样。
- **关键代码**：无。

#### `components/WeaveAction.kt`

- **来源 -> 目标**：移到 `search` feature，作为 note 的 Weave slot 内容，详见 search 一节。它对 note 只依赖 `feature.note.api.NoteWeaveHost`。

#### 新增 `feature/note/api/NoteWeaveHost.kt`

- **来源 -> 目标**：新文件。
- **用途**：note 页提供给 Weave slot 的能力：当前笔记 id、正文快照、当前焦点位置、打开链接前的保存准备、在锁内校验并插入保存。
- **依赖**：`NoteId`、Compose `TextRange`。
- **使用方**：search 的 Weave slot、app 导航装配。
- **是否有必要存在**：是。它是 note 与 search 之间唯一的接口。
- **问题与改法**：无。
- **关键代码**：

```kotlin
package com.example.looma.feature.note.api

data class NoteInsertion(val at: Int, val text: String)

interface NoteWeaveHost {
    val noteId: NoteId
    fun text(): String
    fun focus(): TextRange?
    fun prepareToOpenLinkedNote(): Boolean
    suspend fun insertAndSave(plan: suspend (source: String) -> NoteInsertion?): Boolean
}
```

search 侧 `confirm` 的写法：`host.insertAndSave { source -> if (evidence.linkStillValid(vault, suggestion, source)) NoteInsertion(at, suggestion.addition(source)) else null }`。

#### 新增 `feature/note/ui/NoteEditorSettings.kt`

- **来源 -> 目标**：新文件。内容来自 `feature/settings/SettingsScreen.kt` 的三行设置和 `SettingsSheets.kt` 的 `ToolbarOrderSheet`，以及 `SettingsViewModel.setToolbarOrder` 等。
- **用途**：设置总页上"编辑器"分组的 slot 内容，由 note 自己的 ViewModel 驱动。
- **依赖**：`NoteEditorPreferences`、`ToolbarItem`。
- **使用方**：app 导航把它传给 settings 的 slot 参数。
- **是否有必要存在**：是。规则 5 和 6。
- **问题与改法**：外观照搬 `main` 的行和 sheet。settings 一节需要在总页留一个 `editorSettings: @Composable () -> Unit` 参数。
- **关键代码**：

```kotlin
class NoteEditorSettingsViewModel internal constructor(prefs: NoteEditorPreferences) : ViewModel() {
    val uiState: StateFlow<NoteEditorPrefs>
    fun setShowInlineTitle(value: Boolean)
    fun setKeepEmptyNotes(value: Boolean)
    fun setToolbarOrder(order: List<ToolbarItem>)
}

@Composable
fun NoteEditorSettingsSection(viewModel: NoteEditorSettingsViewModel, modifier: Modifier = Modifier)
```

#### 新增 `feature/note/NoteModule.kt`

```kotlin
class NoteModule(
    context: Context,
    private val notes: NoteRepository,
    private val index: NoteIndex,
    private val images: ImageInserter,
) {
    private val prefs = NoteEditorPreferences(context)

    fun noteViewModelFactory(id: NoteId, isNew: Boolean, passage: PassageAnchor?): ViewModelProvider.Factory
    fun editorSettingsViewModelFactory(): ViewModelProvider.Factory
}
```

`LoomaApp` 里 `val noteModule by lazy { NoteModule(this, noteRepository, noteIndex, imageBedModule.inserter) }`。

---

### 对外契约

本区域暴露：

```kotlin
// feature/note
class NoteModule { fun noteViewModelFactory(...); fun editorSettingsViewModelFactory() }
class NoteViewModel { val uiState: StateFlow<NoteUiState>; fun requestLeave(clearFocus, onLeft); ... }
class NoteEditorSettingsViewModel
@Composable fun NoteRoute(viewModel, onNavigateUp, onOpenNote, modifier, weave: @Composable (NoteWeaveHost) -> Unit)
@Composable fun NoteEditorSettingsSection(viewModel, modifier)

// feature/note/api
interface NoteWeaveHost
data class NoteInsertion(val at: Int, val text: String)
```

`NoteUiState`、`NoteLeave` 公开，因为 `app/navigation/NoteBackHandler` 读 `leave`。

本区域消费：

```kotlin
// core/note（名字以 第 7 步 为准）
suspend fun readForEdit(id: NoteId, recover: Boolean = false): EditableNote      // 原 editorDocument；抛 UnsupportedNoteEncoding(preview)
suspend fun save(id: NoteId, content: String, mode: NoteWriteMode): Note          // 抛 NoteChangedExternallyException(actualRevision)、NoteTooLargeException
suspend fun rename(id: NoteId, name: String): RenameOutcome                       // note, linksUpdated, linksFailed；抛 VaultFileException、RelocationStalledException
suspend fun saveConflictCopy(id: NoteId, content: String, previous: ConflictCopy?): ConflictCopy
suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy)
suspend fun discard(id: NoteId, expectedRevision: NoteRevision)
suspend fun imageResolver(id: NoteId): NoteImageResolver
val changes: Flow<NoteChange>                                                     // 至少要有 Moved(from: NoteId, to: NoteId)

class NoteImageResolver {
    fun resolve(reference: String, refreshAttachments: Boolean = false): ImageSource?
}

// core/index
fun wikiContext(id: NoteId): Flow<WikiContext>                                    // 含 backlinks、linkables、resolve、localNote

// core/model（建议，search 一节确认）
@Serializable data class PassageAnchor(val revision: String, val start: Int, val end: Int)

// imagebed.api
interface ImageInserter {
    suspend fun insert(image: Uri, note: NoteId): ImageInsertResult
}
sealed interface ImageInsertResult {
    data class Inserted(val markdown: String) : ImageInsertResult
    data class Failed(val failure: ImageInsertFailure, val detail: String? = null) : ImageInsertResult
}
enum class ImageInsertFailure { NotConfigured, UnsupportedImage, ImageTooLarge, Storage, Network, Rejected, Unknown }

// :markdown-core
ImageSource, ImageSize, splitImageSize, PreparedMarkdown, ReadingBlock(s), MarkdownNavigation, CHECKED, UNCHECKED, MARKER_LENGTH
```

`ImageInserter` 按 `note.vaultId` 定位 vault，不读"当前 vault"。`main` 的 `ImageUploader.saveAttachment` 用 `requireCurrentVault()`，vault 切换的瞬间可能写错位置。

### 反向依赖与可行性

`main` 中本区域违反目标方向的 import，以及打破办法：

| 文件 | 越界的 import | 打破办法 |
|---|---|---|
| `feature/note/NoteViewModel.kt` | `data.assistant.Connection`、`VaultEvidence`、`addition`（search 内部） | `insertAndSave(plan)` + `NoteWeaveHost` |
| `feature/note/NoteViewModel.kt` | `data.image.ImageUpload`、`ImageUploadException`、`ImageUploadFailure`、`ImageUploader`（imagebed 内部） | `ImageInserter` |
| `feature/note/NoteViewModel.kt` | `data.settings.SettingsRepository`（全局设置） | `NoteEditorPreferences` |
| `feature/note/NoteViewModel.kt` | `domain.search.PassageAnchor`（search） | 移到 core/model |
| `feature/note/NoteScreen.kt` | `data.note.resolveImageSource`（core 内部函数） | `NoteImageResolver` |
| `feature/note/NoteScreen.kt` | `domain.search.PassageAnchor` | 同上 |
| `feature/note/components/WeaveAction.kt` | `data.assistant.*`、`feature.note.NoteViewModel` | 移到 search，只依赖 `NoteWeaveHost` |
| `data/settings/AppSettings.kt`、`SettingsRepository.kt` | `domain.markdown.ToolbarItem`、`ToolbarOrder`（note 概念） | 三项配置搬进 note |
| `feature/settings/SettingsScreen.kt`、`SettingsSheets.kt`、`SettingsViewModel.kt` | `domain.markdown.ToolbarItem` | 设置总页改用 note 的 `NoteEditorSettingsSection` slot |
| `data/image/ImageUploader.kt` | `data.note.resolveImageSource`、`encodeWikiImagePath`（core 内部） | core/note 的附件写入直接返回引用 |
| `data/note/NoteFileStore.kt`、`NoteRepository.kt` | `domain.markdown.ImageContext` | 删 `ImageContext`，改 `NoteImageResolver` |
| `navigation/LoomaNavGraph.kt` | `feature.note.titleEditFor`（未使用）、`feature.note.components.WeaveAction`（feature 内部组件） | 删 import；Weave 改由 search 提供 |

没有可行性阻塞。以下两点依赖其他步骤的设计，不满足时有退路：

- core/note 若不提供 `changes` 里的 `Moved`，返回栈改写退回 `main` 的做法：VM 构造时接收 `onMoved: (NoteId, NoteId) -> Unit`，app 层传 `backStack::retargetNoteVisits`。这样只覆盖 note 页内重命名，与 `main` 相同。
- core/index 若只提供一次性 `suspend wikiContext(id)`，VM 在 `currentId` 变化和每次保存成功后各取一次，等同 `main`，但仍不进 UiState 以外的地方。

### 验证

1. `cd android; .\gradlew.bat :markdown-core:compileKotlin :app:compileDebugKotlin` 通过。
2. 在 `app/src/main/java/com/example/looma/feature/note` 下搜索，以下结果都为空：`import com.example.looma.data.settings`、`import com.example.looma.data.assistant`、`import com.example.looma.data.image`、`import com.example.looma.feature.search`（`api` 除外）、`resolveImageSource`、`retargetVersion`、`NoteLeave.Ready`。
3. 在全量 `app/src/main/java` 搜索 `ToolbarItem`，只出现在 `feature/note`。
4. 现有测试 `NoteTitleTest`、`NoteUiStateTest`、`ReadingAnchorTest`、`SaveSchedulerTest`、`WikiLinkPanelTest`、`MarkdownEditingTest`、`ToolbarOrderTest`、`LoomaRouteTest` 随包名移动。引用已删 API 的用例（`NoteUiStateTest` 里的 `shouldDiscardEmpty` 签名、`LoomaRouteTest` 里的 `retargetVersion`）改签名或删掉。不新增测试。运行 `.\gradlew.bat :markdown-core:test :app:testDebugUnitTest`。
5. 在应用里确认：
   - 打开笔记，输入后约 2 秒自动保存，返回列表能看到新内容。
   - 改标题后按返回：重命名完成后才离开，列表显示新名；有反链时 snackbar 提示更新了几处链接。
   - 从笔记 A 通过链接打开 B，在 B 里改名，返回 A 再点同一链接能打开 B。
   - 在 home 或 Ask（agent 工具）里移动一篇已在返回栈里的笔记，返回到该笔记时路径正确、能继续保存。
   - 用外部应用改同一文件制造冲突：出现横幅，重试、导出、重新载入、覆盖都可用；返回时弹离开对话框。
   - 新建空笔记直接返回：关闭"保留空笔记"时文件被删除，打开时保留。
   - 在设置页切换"内联标题"、调整工具栏顺序，回到已打开的笔记立即生效。
   - 插入图片：本地附件和图床两种目标都能插入，未配置图床时 snackbar 提示。
   - 从搜索结果打开段落：阅读模式滚到对应位置；内容已变化时提示"段落已变化"。
   - Weave 插入链接后自动保存，保存失败时插入的文本被撤回。
   - 旋转屏幕：正文、选区、模式保留。

### 未证实

- `NoteChange` 是否包含 `Moved`，文件夹移动是逐篇还是批量发事件，由 第 7 步 决定。本节按逐篇写。
- `kotlinx.coroutines.sync.Mutex` 按 FIFO 授锁是官方文档所述行为。去掉 `titleCommit` 后"先重命名后离开"的顺序依赖它，并依赖 `clearFocus()` 同步触发 `NoteTitleField` 的提交。这个顺序没有在设备上验证。
- `NoteEditorState` 拆分后，旋转屏幕时 header 折叠偏移会重置为展开。`main` 里它留在 VM，但 View 的滚动位置本来就会丢。我判断新行为更一致，没有实测。
- `PassageAnchor` 放 core/model 是本节的建议。search 一节可能另有安排。
- `ToolbarItem.InsertFile` 是否计划启用不清楚，所以只标为死代码，没有要求删除。
- 设置页三项改存新的 DataStore 文件后，现有用户的值会回到默认。按 `android/AGENTS.md` 的个人开发阶段约定不做迁移。

---

## 第 14 步：search

前置：`core/model`、`core/vault`、`core/ui` 已迁移。`core/note`（`NoteChange`）、`core/index`、`core/localmodel` 已按各自章节落地。本步把关键字搜索、搜索历史、语义索引、混合检索和 Weave 收进 `feature/search`。home、note、agent、settings 只通过 api 包、slot 或回调接触它。

### 1. 目标结构

```
feature/search/
  SearchModule.kt
  api/
    NoteSearcher.kt      NoteSearcher, KeywordHit, SearchMatch
    VaultRetriever.kt    VaultRetriever, RetrievedPassage, SemanticResult
  domain/
    NoteSearch.kt        searchNote()（纯函数）
    SemanticChunks.kt    semanticChunks(), cappedForModel()
    WeaveLinks.kt        linkAddition(), Connection.addition(), 插入点校验
  data/
    SearchDatabase.kt    Room looma_search.db：SearchHistoryEntity + SearchHistoryDao
    SearchHistoryRepository.kt
    SearchPreferences.kt DataStore looma_search_prefs：embeddingBackend
    KeywordSearcher.kt   原 NoteRepository.search 与 LexicalReader，实现 NoteSearcher
    HybridRetriever.kt   原 VaultPassageRetriever 的检索部分，实现 VaultRetriever
    semantic/
      EmbeddingModel.kt  EmbeddingModelCatalog + 模型文件、后端、会话
      PassageVectorStore.kt
      SemanticIndex.kt   原 SemanticSearchRepository：维护与查询
      SemanticIndexSync.kt  订阅 NoteChange 和扫描结果
      SemanticWork.kt
      SemanticWorkers.kt
    weave/
      WeaveEngine.kt     原 VaultEvidence 中仍被使用的部分
      WeaveFeedbackStore.kt
  ui/
    home/   HomeSearch.kt, HomeSearchViewModel.kt, SearchResults.kt, SemanticSearchControls.kt
    weave/  WeaveAction.kt, WeaveViewModel.kt
    settings/ SemanticSearchSettingsScreen.kt, SemanticSearchSettingsViewModel.kt
```

`api/` 只放给其他 feature 用的接口和数据类型。三个页面级 Composable（home 搜索 slot、note 的 weave slot、语义设置页）是 `ui/` 下的 public 函数，只由 app 层调用。

### 2. 共享类型先下沉

#### `domain/search/PassageAnchor.kt`

- **来源 -> 目标**：-> `core/model/PassageAnchor.kt`。共享文件变更，单独说明。
- **用途**：一段笔记的位置。它记录文件 revision（SHA-256）和字符区间。`matches()` 判断当前文件内容是否仍是那个 revision，区间是否落在代理对边界上。
- **依赖**：`NoteRevision`。
- **使用方**：`navigation/LoomaRoute.kt:60`（`Note.passage`），`NoteScreen.kt:131/281`，`NoteViewModel.kt:71`，`HomeSearch.kt`，`PassageVectorStore`，`SemanticSearchRepository`，`VaultEvidence`。
- **是否有必要存在**：有。路由、note、search 三处共用这个概念。
- **问题与改法**：放在 `domain/search` 会让 note 和导航依赖 search。改放 `core/model`。其余原样。

#### `domain/search/NoteSearch.kt`

- **来源 -> 目标**：拆分。`plainText`、`hasInlineSyntax`、`MAX_MARKDOWN_CONTEXT_CHARS` -> `:markdown-core` 的 `domain/markdown/PlainText.kt`（改为 public）。其余 -> `feature/search/domain/NoteSearch.kt`。
- **用途**：关键字匹配的纯函数。`searchNote` 在标题、标签、正文里找关键字，正文逐行匹配，先去掉 Markdown 语法再截取带省略号的上下文，返回高亮区间。另有 `BufferedReader` 版本，边读边匹配，避免整篇读入。
- **依赖**：`:markdown-core` 的 `forEachLineRange`、`frontmatterEnd`、`isFrontmatterOpening/Closing`；`NoteId`。
- **使用方**：`NoteRepository.kt:196/202/225`（search 实现），`HomeSearch.kt:56`（只给预览用），`data/index/SearchSignature.kt`（`plainText`、`hasInlineSyntax`），测试 `NoteSearchTest`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `SearchSignature` 在 core/index，却 import 了这里的 `plainText` 和 `hasInlineSyntax`。这是 core -> feature 的反向依赖。两者是纯 Markdown 文本处理，移到 `:markdown-core`。
  - `SearchableNote` 只是 `(id, title, tags)` 三元组，调用方每次都从列表项现造一遍（5 处）。`KeywordSearcher` 改为自己从 core/index 取候选，`SearchableNote` 降为 `internal`。
  - `NoteSearchMatch(id, hit)` 和 `NoteSearchHit` 是两层包装。合并为 api 的 `KeywordHit`。

```kotlin
// feature/search/api/NoteSearcher.kt
data class SearchMatch(val text: String, val ranges: List<IntRange>)

data class KeywordHit(
    val id: NoteId,
    val title: SearchMatch?,
    val tags: List<SearchMatch>,
    val body: List<SearchMatch>,
)

interface NoteSearcher {
    suspend fun search(query: String, limit: Int = Int.MAX_VALUE): List<KeywordHit>
}
```

#### `data/index/SearchSignature.kt`（core/index 章节负责落地，这里说明 search 的需求）

- **来源 -> 目标**：-> `core/index/SearchSignature.kt`，改为 public。
- **用途**：每篇笔记正文的 4096 位布隆签名。索引时由 `fromBody` 计算并存进 `looma_index.db`。搜索时 `prepare(keyword).mayContain(bytes)` 快速排除不可能命中的笔记。
- **依赖**：`:markdown-core`（迁移后的 `plainText`、`hasInlineSyntax`）。
- **使用方**：`VaultIndexer.kt:182`、`RoomNoteIndex.kt`、`NoteRepository.kt`（索引写入与 search）、`VaultEvidence.kt:132/465`。
- **是否有必要存在**：有。签名在扫描时顺手计算，放 core/index 不用再读一遍文件。
- **问题与改法**：只需打破对 `domain/search` 的 import，见上一条。search 通过 core/index 的 `searchSignatures(vaultId)` 读取。

#### `data/inference/ModelFileDownloader.kt`

- **来源 -> 目标**：-> `core/localmodel/ModelFileDownloader.kt`（agent-models 章节负责）。search 只消费 `ModelFileDownloader`、`ModelFileSpec`。
- **用途**：按 spec 断点续传下载模型文件，校验 SHA-256，原子替换。
- **使用方**：`EmbeddingModelFile`（search），`LocalModelRepository.kt:46`（agent）。
- **是否有必要存在**：有，两个 feature 共用。
- **问题与改法**：同时把 `data/search/SemanticSearchWork.kt` 里的 `selectWorkInfo` 移到 `core/localmodel`（同一文件或 `ModelDownloadWork.kt`）。它现在被 `LocalModelRepository.kt:15/109` 引用，是 agent -> search 内部的依赖。

### 3. 配置与数据库

#### `data/search/SearchHistoryDao.kt` 与 `SearchHistoryEntity`

- **来源 -> 目标**：`SearchHistoryDao.kt` 与 `data/index/NoteIndexEntities.kt` 里的 `SearchHistoryEntity` -> `feature/search/data/SearchDatabase.kt`。
- **用途**：每个 vault 的搜索历史表 `search_history`，主键 `(vaultId, key)`。DAO 提供最近 N 条、upsert、按时间保留前 N 条、清空。
- **依赖**：Room。
- **使用方**：`NoteIndexDatabase.kt:10/40`，`LoomaApp.kt:87`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 表挂在 `looma_index.db`，`NoteIndexDatabase` 因此 import 了 `data.search.SearchHistoryDao`（core -> feature）。改为 search 自己的库 `looma_search.db`，version 1，不写迁移。core/index 章节要从 `NoteIndexDatabase` 删掉这张表和 `searchHistoryDao()`。
  - 历史不需要跨库 JOIN，分库无代价。
  - `clear(vaultId)` 在 main 无调用方（`SearchHistoryRepository.clear()` 也无调用方）。删除。

```kotlin
@Entity(tableName = "search_history", primaryKeys = ["vaultId", "key"])
internal data class SearchHistoryEntity(val vaultId: String, val key: String, val query: String, val lastUsedAt: Long)

@Dao
internal interface SearchHistoryDao {
    @Query("SELECT query FROM search_history WHERE vaultId = :vaultId ORDER BY lastUsedAt DESC LIMIT :limit")
    suspend fun recent(vaultId: String, limit: Int): List<String>
    @Upsert suspend fun upsert(entry: SearchHistoryEntity)
    @Query("DELETE FROM search_history WHERE vaultId = :vaultId AND key NOT IN (SELECT key FROM search_history WHERE vaultId = :vaultId ORDER BY lastUsedAt DESC LIMIT :keep)")
    suspend fun prune(vaultId: String, keep: Int)
}

@Database(entities = [SearchHistoryEntity::class], version = 1, exportSchema = true)
internal abstract class SearchDatabase : RoomDatabase() {
    abstract fun history(): SearchHistoryDao
    companion object {
        fun create(context: Context): SearchDatabase =
            Room.databaseBuilder(context, SearchDatabase::class.java, "looma_search.db").build()
    }
}
```

#### `data/search/SearchHistoryRepository.kt`

- **来源 -> 目标**：-> `feature/search/data/SearchHistoryRepository.kt`，`internal`。
- **用途**：按当前 vault 读写搜索历史。写入前把查询规范化（trim、折叠空白、小写、截 120 字）作为去重键，写后只保留 20 条。
- **依赖**：`VaultRepository`、`SearchHistoryDao`。
- **使用方**：`HomeSearchController`，`LoomaApp`。
- **是否有必要存在**：有。它加了规范化、保留条数和"当前 vault"这层行为。
- **问题与改法**：删除无人调用的 `clear()`。`requireCurrentVault()` 保留（core/vault 已有）。其余原样。

#### 新文件 `feature/search/data/SearchPreferences.kt`

- **来源 -> 目标**：从 `data/settings/SettingsRepository`、`SettingsPreferences` 拆出 `embeddingBackend` 字段（与 第 18 步 第 33、85 行一致）。
- **用途**：search 自己的 DataStore `looma_search_prefs`，只存 embedding 后端。
- **使用方**：`EmbeddingModel`、语义设置页 ViewModel。
- **问题与改法**：main 的 `SemanticSearchRepository` 为读这一项依赖全局 `SettingsRepository`。改读本文件。键名沿用 `key_embedding_backend`。不迁移旧值，开发期重装即可。

```kotlin
internal class SearchPreferences(context: Context) {
    private val store = context.searchDataStore
    val embeddingBackend: Flow<EmbeddingBackend> = store.data.map { prefs ->
        prefs[KEY]?.let { name -> EmbeddingBackend.entries.firstOrNull { it.name == name } } ?: EmbeddingBackend.CPU
    }.distinctUntilChanged()
    suspend fun setEmbeddingBackend(backend: EmbeddingBackend) { store.edit { it[KEY] = backend.name } }
    private companion object { val KEY = stringPreferencesKey("key_embedding_backend") }
}
private val Context.searchDataStore by preferencesDataStore("looma_search_prefs")
```

### 4. 关键字搜索

#### `NoteRepository.search`、`searchCandidateOnDisk`、`signatureStamp`、`metadataMatch`、`LexicalReader`、`verifiedSignatures`（来自 `data/note/NoteRepository.kt:79-252`）

- **来源 -> 目标**：-> `feature/search/data/KeywordSearcher.kt`，实现 `NoteSearcher`。
- **用途**：在当前 vault 并行（IO 限 8 路，`SEARCH_IO_PARALLELISM`）逐篇搜索。先用索引里的签名排除；签名说不含但文件 fingerprint 没变时，用 inode/ctime/size 戳和内存 LRU（4096 项）复核签名，避免误判。`LexicalReader` 是同一套缓存的"按需读取全文"入口，供 Weave 使用。
- **依赖**：core/index 的 `searchSignatures(vaultId)`、候选列表；core/note 的文件读取；`SearchSignature`；`searchNote`。
- **使用方**：`HomeSearchController.kt:188`，`VaultPassageRetriever.kt:59`，`VaultToolSupport.kt:38`，`VaultEvidence.kt:133/466`。
- **是否有必要存在**：有。
- **问题与改法**：
  - core/note 里装着搜索算法、搜索缓存和 `domain.search` 的类型。这是 core -> feature 的反向依赖。整段搬进 search。core/note 只需对外提供按文件读 Markdown 的函数。
  - 候选列表由调用方传入，每个调用方都要先拿列表再造 `SearchableNote`。改为 `KeywordSearcher` 自己从 core/index 取当前 vault 的笔记。
  - `evidenceNotes(vault)`（5 秒列表缓存）只服务 search 和 agent 工具。core/index 读 Room 已经够快，删除这层缓存。agent 工具改读 core/index。

```kotlin
internal class KeywordSearcher(
    private val vaults: VaultRepository,
    private val catalog: NoteCatalog,      // core/index，名字以 第 7 步 为准
    private val files: MarkdownFiles,      // core/note 的只读文件访问，名字以 第 7 步 为准
) : NoteSearcher {
    override suspend fun search(query: String, limit: Int): List<KeywordHit>
    suspend fun search(vault: Vault, notes: List<CatalogNote>, query: String): List<KeywordHit>
    fun lexicalReader(vault: Vault): LexicalReader
}
```

### 5. 语义索引

#### `data/search/EmbeddingModelFile.kt`

- **来源 -> 目标**：`EmbeddingModelCatalog` -> `data/semantic/EmbeddingModel.kt`。`EmbeddingModelFile` 类删除。`EmbeddingModelSpec` 类型别名删除，直接用 `ModelFileSpec`。
- **用途**：`EmbeddingModelCatalog` 列出 CPU 模型和按 SoC 区分的 NPU 模型（文件名、大小、SHA-256、URL），并按设备判断 NPU 是否可用。
- **依赖**：`ModelFileDownloader`、`ModelFileSpec`（core/localmodel），`EmbeddingBackend`（`:embedding`）。
- **使用方**：`SemanticSearchRepository`，`SemanticSearchSettingsViewModel.kt:8/34`，测试。
- **是否有必要存在**：Catalog 有。`EmbeddingModelFile` 没有。它只把每个方法转发给 `ModelFileDownloader`，唯一的附加是 `activeSpec` 默认参数，而这个默认值依赖 `SemanticSearchRepository` 里的 `@Volatile currentBackend`。
- **问题与改法**：删掉 `EmbeddingModelFile` 后，所有调用显式传 spec。`currentBackend` 这个可变字段随之消失，后端只从 `SearchPreferences.embeddingBackend` 读。`allSpecs()` 在 main 无调用方，删除。

```kotlin
internal class EmbeddingModel(
    private val context: Context,
    private val preferences: SearchPreferences,
    private val session: LocalModelSession,
    directory: File,
) {
    private val files = ModelFileDownloader(directory)
    val supported: Boolean get() = Process.is64Bit()
    val npuSupported: Boolean get() = EmbeddingModelCatalog.supportsNpu()
    val backend: Flow<EmbeddingBackend> = preferences.embeddingBackend.map(EmbeddingModelCatalog::effectiveBackend)
    val spec: Flow<ModelFileSpec> = backend.map(EmbeddingModelCatalog::resolve).distinctUntilChanged()
    suspend fun setBackend(backend: EmbeddingBackend): Boolean   // 返回是否真的改变
    suspend fun exists(): Boolean
    suspend fun isReady(): Boolean                              // exists && open() != null
    suspend fun download(onProgress: suspend (Int) -> Unit)
    suspend fun delete()
    suspend fun <T> use(releaseWhenIdle: Boolean, block: suspend (EmbeddingGemma) -> T): T
    suspend fun release()
}
```

`openEmbeddingModel` 的 NPU 失败回退 CPU 逻辑原样进 `use`。

#### `data/search/SemanticChunks.kt`

- **来源 -> 目标**：-> `feature/search/domain/SemanticChunks.kt`。
- **用途**：用 GFM 解析器把正文按块切成不超过 512 字符的段，段上带标题路径作为 section。语义索引和 Weave 的词法匹配都按这个切分。
- **依赖**：`:markdown-core` 的 `WikiImageFlavour`、`frontmatterEnd`；`org.intellij.markdown`。
- **使用方**：`SemanticSearchRepository`、`VaultEvidence`，测试。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

#### `data/search/PassageVectorStore.kt`

- **来源 -> 目标**：-> `feature/search/data/semantic/PassageVectorStore.kt`。保持独立 SQLite（架构规则 规定）。
- **用途**：存向量。`documents` 记每篇笔记已嵌入的 revision，`passages` 记段落区间与 section，`vectors` 按输入哈希去重存 768 维 float。`dirty`、`initialized`、`vault_state`、`skipped` 记录增量更新和完整度。`rank` 与 `rankRelated` 在 SQL 取出向量后做点积排序。
- **依赖**：`NoteId`、`NotePath`、`NoteRevision`、`VaultId`、`PassageAnchor`、`EmbeddingGemma.DIMENSIONS`。
- **使用方**：`SemanticSearchRepository`、`SemanticSearchWork`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 为了扫描对账（见第 7 节），`documents` 加 `size INTEGER, modified INTEGER` 两列，`replace()` 写入嵌入时读到的文件 fingerprint。新增 `fun fingerprints(vault): Map<NotePath, FileFingerprint>`。表结构变化不写迁移，装过旧版需卸载重装。
  - `ensureStateTables` 是早期补表逻辑。version 1 且不迁移，直接并进 `onCreate`，删掉 `onOpen` 覆写。
  - `rank` 与 `rankRelated` 的 SQL 和游标解码重复。抽出 `private fun forEachPassage(vault, ids, checkActive, row: (NoteId, PassageAnchor, String, FloatBuffer) -> Unit)`。

#### `data/search/SemanticSearchWork.kt`

- **来源 -> 目标**：-> `feature/search/data/semantic/SemanticWork.kt`。`SemanticVaultTarget` 删除。`selectWorkInfo` 移到 core/localmodel。
- **用途**：WorkManager 调度。模型下载是唯一任务 `semantic-embedding-model`，索引是每 vault 一个 `semantic-index-<id>`。它把 `WorkInfo` 和向量库状态合成 `SemanticWorkState`（Idle/Queued/Running/Partial/Ready/Cancelled/Failed/Unavailable）。
- **依赖**：`VaultRepository`、`EmbeddingModel`、`PassageVectorStore`、WorkManager。
- **使用方**：`SemanticSearchRepository`、`SemanticSearchWorkers`、`VaultEvidence`、`HomeSearch`、语义设置页。
- **是否有必要存在**：有。
- **问题与改法**：
  - `SemanticVaultTarget(id, rootPath)` 与新的 `core/model.Vault(id, rootPath)` 字段完全相同，`matches()` 就是相等比较。删除，直接比较 `Vault`。Worker 输入数据还原为 `Vault(VaultId(id), path)`。
  - `vaults.currentVaultFlow` -> `vaults.currentVault`；`getCurrentVault()` -> `currentVault.first()`。
  - `modelState` 现在用 `modelVersion` 计数器加 `combine(..., embeddingBackend)` 来触发重算，判定时却读 `@Volatile currentBackend`。改为 `combine(observe(MODEL), modelVersion, model.spec) { info, _, spec -> ... model.isReady(spec) }`，不再读可变字段。
  - 新增一个派生流 `availability`，合并模型状态、`hasIndex`、索引状态。main 有 4 处各自写这套映射：`HomeSearch.semanticAvailability`，`HomeSearchController.kt:95-104`，`VaultEvidence.kt:364-401` 的四个 status 函数，设置页 `semanticStatus`。前三处改用 `availability`。

```kotlin
internal enum class SemanticAvailability { Unsupported, ModelMissing, ModelDownloading, IndexMissing, Indexing, Partial, Ready }

internal class SemanticWork(context: Context, vaults: VaultRepository, model: EmbeddingModel, store: PassageVectorStore) {
    val modelState: Flow<SemanticWorkState>
    val indexState: Flow<SemanticWorkState>
    val hasIndex: Flow<Boolean>
    val availability: Flow<SemanticAvailability>
    suspend fun enqueueDownload()
    suspend fun cancelDownload()
    suspend fun notifyModelChanged()
    suspend fun enqueueIndex()
    suspend fun enqueueUpdates(vault: Vault)
    suspend fun cancelIndex()
    fun cacheChanged()
}
```

#### `data/search/SemanticSearchWorkers.kt`

- **来源 -> 目标**：-> `feature/search/data/semantic/SemanticWorkers.kt`。
- **用途**：两个 `CoroutineWorker`。一个下载模型，一个全量或增量重建索引。它们以前台通知显示进度并带取消按钮，进度每 400 ms 最多更新一次。vault 切换时以 `VAULT_CHANGED` 失败，IO 错误重试两次。
- **依赖**：main 里有 `LoomaApp`、`MainActivity`、`R`。
- **使用方**：WorkManager（按类名反射创建）。
- **是否有必要存在**：有。
- **问题与改法**：
  - `(applicationContext as LoomaApp).semanticSearchRepository` 是 feature -> app。改为在 search 里定义 `SearchModule.Owner` 接口，`LoomaApp` 实现它，Worker 写 `(applicationContext as SearchModule.Owner).search.semantic`。
  - 通知点击用 `Intent(context, MainActivity::class.java)`，也是 feature -> app。改为 `context.packageManager.getLaunchIntentForPackage(context.packageName)`，再加原来的三个 flag。
  - 类的包名会变。WorkManager 按类名持久化任务，旧任务在新版里会实例化失败。开发期卸载重装。

#### `data/search/SemanticSearchRepository.kt`

- **来源 -> 目标**：-> `feature/search/data/semantic/SemanticIndex.kt`。模型相关部分进 `EmbeddingModel`。与笔记同步的入口进 `SemanticIndexSync`。
- **用途**：语义索引的核心。维护：全量重建、按 dirty 增量更新、单篇切段嵌入并在写入前复核 revision。查询：`search`（查询向量对段落排序）和 `searchRelated`（用源笔记的段落向量或选中段落做多向量相关度）。查询时发现锚点过期会标 dirty 并排队增量更新。
- **依赖**：`NoteRepository`（`readSearchSource`、`listNotes`）、`VaultRepository`、`SettingsRepository`、`LocalModelSession`、`IndexDelta`、`EmbeddingGemma`、`PassageVectorStore`、`SemanticSearchWork`。
- **使用方**：`LoomaApp.kt:75-93/126/155`，`HomeViewModel`、`HomeSearchController`，`SemanticSearchSettingsViewModel`，`VaultEvidence`，`VaultPassageRetriever`，`SemanticSearchTool`，Worker。
- **是否有必要存在**：有。
- **问题与改法**：
  - 依赖全局 `SettingsRepository`，改读 `SearchPreferences`（经 `EmbeddingModel`）。
  - 依赖 core/index 内部类型 `IndexDelta`（`recordChanges`、`filesChanged`），由 `LoomaApp` 塞进 `NoteRepository`、`RoomNoteIndex` 的回调。改为 search 订阅 `NoteChange`，见第 7 节。三个方法合并成 `markChanged(vault, paths)` 和 `reconcile(listing)`。
  - vault 切换保护按第 7 节改写。
  - `search()` 与 `searchRelated()` 从"取排序结果"到"标记过期并返回"之后的 25 行完全相同。抽成 `private suspend fun collectHits(vault, ids, ranked): List<SemanticSearchHit>`。
  - `rebuildIndex` 读 `notes.listNotes(vault)` 只为拿 id 列表和完整度。改读 core/index 的列表。
  - `relatedDocumentTitle` 参数在 main 只有 `VaultEvidence.search` 传（那个函数是死代码，见第 8 节）。删除该参数。
  - 构造参数的默认值（`VaultRepository(context)`、`SettingsRepository(context)`、`LocalModelSession()`）会悄悄造出第二个实例。去掉默认值。

```kotlin
internal class SemanticIndex(
    private val vaults: VaultRepository,
    private val catalog: NoteCatalog,
    private val files: MarkdownFiles,
    private val model: EmbeddingModel,
    private val store: PassageVectorStore,
    val work: SemanticWork,
) {
    suspend fun markChanged(vault: Vault, paths: Collection<NotePath>)
    suspend fun reconcile(listing: CatalogListing)
    suspend fun rebuild(target: Vault, incremental: Boolean, onProgress: suspend (Int, Int) -> Unit)
    suspend fun search(query: String, notes: Collection<NoteId>): List<SemanticSearchHit>
    suspend fun searchRelated(source: NoteId, revision: NoteRevision.Known?, title: String, body: String,
        focusedPassage: String?, notes: Collection<NoteId>): List<SemanticSearchHit>
}

internal data class SemanticSearchHit(val id: NoteId, val anchor: PassageAnchor, val section: String, val excerpt: String, val similarity: Double)
internal class SemanticModelMissingException : IOException()
internal class SemanticIndexMissingException : IOException()
internal class SemanticIndexIncompleteException : IOException()
internal class SemanticVaultChangedException : IOException()
```

### 6. 混合检索与 Weave

#### `data/assistant/WeaveFeedbackStore.kt`

- **来源 -> 目标**：-> `feature/search/data/weave/WeaveFeedbackStore.kt`。
- **用途**：独立 SQLite `weave-feedback.db`。按"源笔记 -> 目标笔记"记 Pinned 或 Hidden，让 Weave 置顶或隐藏某条建议。
- **依赖**：`NoteId`、`NotePath`。
- **使用方**：`LoomaApp.kt:95`，`VaultEvidence`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。`VaultEvidence` 里 `feedback: WeaveFeedbackStore? = null` 的可空只为测试方便，迁移后改为非空。

#### `data/assistant/VaultEvidence.kt`

- **来源 -> 目标**：拆分。`related`、`resolve`、`togglePin`、`hideConnection`、`unhideAllConnections`、`findLexicalConnections`、`terms`、`cleanForLexical` -> `feature/search/data/weave/WeaveEngine.kt`。`linkStillValid`、`Connection.addition`、`linkAddition` -> `feature/search/domain/WeaveLinks.kt`。`search()`、`EvidenceSet`、`checkVault`、`score` 删除。
- **用途**：Weave 的推荐引擎。对一篇笔记（或选中的一段）同时跑语义相关度和 TF-IDF 词法匹配，合并打分，带上共享标签、命中词、是否已链接、是否置顶。它还负责插入前的校验：目标仍存在、wiki 路径仍解析到同一篇、插入后正好多一条指向它的链接。
- **依赖**：`NoteRepository`（`evidenceNotes`、`lexicalReader`、`readSearchSource`、`wikiContext`）、`VaultRepository`、`SemanticSearchRepository`、`SearchSignature`、`semanticChunks`、`MarkdownIndex`、`NotePassage`、`wikiPathOf`、`WeaveFeedbackStore`、`android.util.LruCache`。
- **使用方**：`LoomaApp.kt:96`，`LoomaNavGraph.kt:484`（传给 `WeaveAction`），`WeaveAction.kt`，`NoteViewModel.kt:17-18/366-389`（`confirmWeave`）。
- **是否有必要存在**：拆后的两部分都有。
- **问题与改法**：
  - `search(scope, query)`（约 110 行）和 `EvidenceSet` 在 main 没有调用方。它们是旧 VaultAgent 的残留，删除。`checkVault` 只被它调用，一起删。
  - `scope()` 和 `EvidenceScope` 只在 `related` 内部用，改为私有局部；`EvidenceScope.documents` 的 LRU 只活一次调用，改为 `related` 里的局部 `HashMap`，去掉 `android.util.LruCache` 依赖。
  - 语义状态映射四个函数改读 `SemanticWork.availability`，见上文。
  - `NoteViewModel.confirmWeave(vault, suggestion, evidence: VaultEvidence)` 让 note 依赖 search 内部类。改为 note 提供通用的"在锁内按计划插入并保存"，校验逻辑留在 search（见第 9 节 WeaveAction）。
  - `Evidence.source` 的默认值由 `similarity` 推导，但所有构造处都显式传了 `source`。删除默认值。

```kotlin
internal class WeaveEngine(
    private val vaults: VaultRepository,
    private val catalog: NoteCatalog,
    private val files: MarkdownFiles,
    private val keyword: KeywordSearcher,
    private val semantic: SemanticIndex,
    private val feedback: WeaveFeedbackStore,
) {
    suspend fun related(vault: Vault, source: NoteId, buffer: String, passage: NotePassage?, excludeLinked: Boolean): WeaveSuggestions
    suspend fun resolve(vault: Vault, hit: Evidence): Evidence?
    suspend fun planInsertion(vault: Vault, suggestion: Connection, buffer: String): TextInsertion?
    suspend fun togglePin(source: NoteId, target: NoteId): Boolean
    suspend fun hide(source: NoteId, target: NoteId)
    suspend fun unhideAll(source: NoteId): Int
}
```

`planInsertion` 是 `linkStillValid` 加 `addition` 的合体：校验通过返回插入点和文本（api 的 `TextInsertion`，见第 9 节），否则返回 `null`。

#### `data/assistant/hybrid/VaultPassageRetriever.kt`

- **来源 -> 目标**：拆分。检索部分（先语义，失败或为空再按词关键字）-> `feature/search/data/HybridRetriever.kt`，实现 `VaultRetriever`。按 token 预算裁剪和编号 `P1..Pn` 留在 agent 的 `HybridAskOrchestrator`。
- **用途**：给 Firebase hybrid 问答取证据段落。
- **依赖**：`SemanticSearchRepository`、`NoteRepository`（`evidenceNotes`、`search`）、`VaultRepository`、`TokenEstimator`（agent）。
- **使用方**：`LoomaApp.kt:126`，`HybridAskOrchestrator.kt:33/128`。
- **是否有必要存在**：检索部分有。它同时被 hybrid 问答使用，`SemanticSearchTool` 也要同样的语义调用。
- **问题与改法**：
  - token 预算是 agent 的概念，`TokenEstimator` 留在 agent。search 只返回按相关度排序的段落。
  - `Triple<String, String, String>` 改为具名类型 `RetrievedPassage`。
  - `SemanticSearchTool` 现在捕获 search 的 4 个 internal 异常和 `LocalModelBusyException`。改由 `VaultRetriever.semantic()` 返回 `SemanticResult`，agent 只做文案映射。

```kotlin
// feature/search/api/VaultRetriever.kt
data class RetrievedPassage(val id: NoteId, val section: String, val text: String, val anchor: PassageAnchor?, val score: Double?)

sealed interface SemanticResult {
    data class Hits(val passages: List<RetrievedPassage>) : SemanticResult
    data object ModelMissing : SemanticResult
    data object IndexMissing : SemanticResult
    data object VaultChanged : SemanticResult
    data object ModelBusy : SemanticResult
    data class Failed(val message: String?) : SemanticResult
}

interface VaultRetriever {
    suspend fun semantic(query: String, limit: Int): SemanticResult
    suspend fun passages(query: String, limit: Int): List<RetrievedPassage>
}
```

### 7. 语义索引与笔记同步

main 有三条从笔记到派生索引的调用，全部由 `LoomaApp.kt:69-84` 塞进 note/index：

| main 调用 | 时机 | 作用 |
|---|---|---|
| `RoomNoteIndex(beforeCommit = recordChanges(delta))` | 索引事务提交前，同步 | 把改动路径写进 `dirty` |
| `NoteRepository(onFilesChanged = filesChanged(vault, delta))` | 每次索引更新后 | 有 dirty 且模型在时排队增量任务 |
| `NoteRepository(onVaultScanned = resumeUpdates(vault, partial))` | 全库扫描后 | 更新 partial 标记，有 dirty 就排队 |

新做法：`SemanticIndexSync` 在 app scope 里收两个流，core/note 和 core/index 不再知道 search。

1. **app 内写入**：订阅 core/note 的 `changes: Flow<NoteChange>`。取出 vaultId 和受影响路径（写入、删除、移动的源和目标），调用 `markChanged`。它等于 main 的 `recordChanges + filesChanged`。
2. **外部改动与崩溃缺口**：main 的 `recordChanges` 在索引事务里同步执行，崩溃也不丢标记。改成异步订阅后，"已发出未收到"的改动会在崩溃时丢失。外部文件管理器的改动也不经过 core/note。两者都靠扫描后对账补上：core/index 每次全库扫描完成后发出一个列表，`reconcile` 对比列表 fingerprint 与 `documents` 表的 fingerprint，不一致的、列表里有而库里没有的、库里有而列表里没有的，都标 dirty。它同时更新 partial 标记并按需排队。它等于 main 的 `resumeUpdates`，再加对账。

```kotlin
internal class SemanticIndexSync(
    private val vaults: VaultRepository,
    private val noteChanges: Flow<NoteChange>,
    private val scans: Flow<CatalogListing>,
    private val semantic: SemanticIndex,
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            noteChanges.collect { change ->
                val vault = vaults.currentVault.first()?.takeIf { it.id == change.vaultId } ?: return@collect
                runCatchingIo { semantic.markChanged(vault, change.touchedPaths()) }
            }
        }
        scope.launch { scans.collect { runCatchingIo { semantic.reconcile(it) } } }
    }
}

internal suspend fun SemanticIndex.markChanged(vault: Vault, paths: Collection<NotePath>) {
    if (!model.supported || paths.isEmpty() || !store.enabled(vault.id)) return
    store.mark(vault.id, paths)
    if (model.exists()) work.enqueueUpdates(vault)
}
```

`runCatchingIo` 是 `LoomaApp.updateSemanticIndex` 的搬家版：重新抛出 `CancellationException`，其余异常记日志。`touchedPaths()` 按 第 7 步 的 `NoteChange` 定义写一个 `when`。

**vault 切换保护**：`SemanticVaultTarget` 删除，直接比较 `Vault`（id 和 rootPath 都是构造参数，`name` 是派生属性，不参与 equals）。

```kotlin
suspend fun rebuild(target: Vault, incremental: Boolean, onProgress: suspend (Int, Int) -> Unit) = withContext(Dispatchers.IO) {
    coroutineScope {
        val watcher = launch {
            vaults.currentVault.first { it != target }
            throw SemanticVaultChangedException()
        }
        try {
            indexMutex.withLock {
                if (vaults.currentVault.first() != target) throw SemanticVaultChangedException()
                try {
                    if (incremental && store.initialized(target.id)) updatePending(target, onProgress)
                    else rebuildAll(target, onProgress)
                } finally {
                    withContext(NonCancellable) { model.release() }
                }
            }
        } finally {
            watcher.cancel()
        }
    }
}
```

其余 5 处 `SemanticVaultTarget(vault).matches(vaults.getCurrentVault())` 统一改成 `vaults.currentVault.first() == vault`。

### 8. 语义设置页

#### `feature/settings/SemanticSearchSettingsViewModel.kt`

- **来源 -> 目标**：-> `feature/search/ui/settings/SemanticSearchSettingsViewModel.kt`。
- **用途**：语义设置页的状态和命令：后端选择，模型下载/取消/删除，索引开始/取消。每个命令有 Submitting 防重入和 Failed 提示。
- **依赖**：`SemanticSearchRepository`、`EmbeddingModelCatalog`、`SemanticWorkState`、`EmbeddingBackend`。
- **使用方**：`LoomaNavGraph.kt:351-352`。
- **是否有必要存在**：有。
- **问题与改法**：
  - VM 对外暴露 6 个独立 StateFlow，`SemanticSearchSettingsRoute` 在 Composable 里拼 `SemanticSearchSettingsUiState`。违反"一个页面一个 uiState"。改为 VM 内 `combine` 出单个 `uiState`。
  - `vaultName` 由导航层传入。改为 VM 读 `vaults.currentVault`。
  - `SemanticSettingsOperation` 是两处共用的"命令加防重入"，有行为，保留为 VM 内私有类。它的 `status` 不再单独 `stateIn`，并进 `combine`。
  - LoomaNavGraph 用 `viewModel { SemanticSearchSettingsViewModel(repo) }`，没用已有的 `factory`。统一走 `SearchModule.semanticSettingsFactory`。

```kotlin
internal class SemanticSearchSettingsViewModel(
    vaults: VaultRepository,
    private val model: EmbeddingModel,
    private val work: SemanticWork,
) : ViewModel() {
    val uiState: StateFlow<SemanticSearchSettingsUiState>
    fun setBackend(backend: EmbeddingBackend)
    fun startModel(); fun cancelModel(); fun deleteModel()
    fun startIndex(); fun cancelIndex()
    companion object {
        fun factory(vaults: VaultRepository, model: EmbeddingModel, work: SemanticWork): ViewModelProvider.Factory
    }
}
```

`setBackend` 里"取消下载、释放模型、写配置、通知模型变化"的顺序原样保留在 `EmbeddingModel.setBackend` 加 `work` 调用里。

#### `feature/settings/SemanticSearchSettingsScreen.kt`

- **来源 -> 目标**：-> `feature/search/ui/settings/SemanticSearchSettingsScreen.kt`。
- **用途**：两步式状态卡（1/2 下载模型，2/2 建索引）、底部操作按钮、NPU/CPU 后端选择、删除确认。开始任务时请求一次通知权限。
- **依赖**：`FeaturePage`、`FeatureStatusCard`、`SectionHeader`、`formatFileSize`、`LoomaIcon`、`LoomaTheme`。
- **使用方**：`LoomaNavGraph.kt:354`。
- **是否有必要存在**：有。
- **问题与改法**：
  - Route 改为 `SemanticSearchSettingsRoute(viewModel, onNavigateUp)`，直接 `collectAsStateWithLifecycle(viewModel.uiState)`。
  - `LoomaIcon` 改 `Icon(painterResource(..))`。`ui.format.formatFileSize` 改为 core/ui 的新位置。
  - 其余 UI 原样。

### 9. 页面 slot

#### `feature/home/HomeSearch.kt`

- **来源 -> 目标**：拆分。`HomeSearchResult` -> `feature/search/ui/home/HomeSearchViewModel.kt` 的 `SearchResult`。`semanticAvailability` 删除（由 `SemanticWork.availability` 替代）。`orderedBy` -> `SearchResults.kt` 的显示排序。`toSearchableNote`、`mergeSearchMatches` 删除。`searchNotes` 删除。
- **用途**：home 搜索结果的数据形状和几个转换函数。
- **使用方**：`HomeSearchController`，`HomeScreen.kt:113/178`，`HomeNoteCard.kt:42/56`，`HomeSearchResults.kt`，`HomePreviews.kt:36/168`，测试。
- **是否有必要存在**：拆后只剩 `SearchResult` 一个类型。
- **问题与改法**：
  - `searchNotes` 只被 Preview 用，靠 `markdownSnippet` 造假结果。Preview 改用手写的 `SearchResult` 列表，函数删除。
  - `mergeSearchMatches` 和 `toSearchableNote` 是"home 列表项 <-> 搜索类型"的来回转换。`HomeSearchViewModel` 直接从 core/index 取候选后，不再需要。

#### `feature/home/HomeSearchController.kt`

- **来源 -> 目标**：-> `feature/search/ui/home/HomeSearchViewModel.kt`。
- **用途**：home 搜索的全部逻辑：输入防抖 180 ms，关键字和语义两种模式，语义可用性观察，失败重试，搜索历史记录与加载，关闭搜索时释放 embedding 模型。
- **依赖**：`NoteRepository`、`SearchHistoryRepository`、`SemanticSearchRepository`、`HomeUiState`（直接改 home 的 `MutableStateFlow`）。
- **使用方**：`HomeViewModel.kt:52-273`（9 个转发方法，加 refresh/applyIndexChange 里的 `resultsStale`、`preserveSearch`、`scheduleSearch` 协调）。
- **是否有必要存在**：有，改成独立 ViewModel。
- **问题与改法**：
  - 它拿着 `HomeViewModel` 的 `MutableStateFlow<HomeUiState>` 直接写，两个类共享一份可变状态。`HomeViewModel` 还要在 refresh 里手动协调 `resultsStale`、`preserveSearch`、`clearSearch`、`scheduleSearch`、`loadRecentSearches`。改为 `HomeSearchViewModel` 自己持有状态，home 的 `HomeUiState.search`、`HomeSearchUiState`、`HomeSemanticSearch` 和那 9 个方法全部删除。
  - 手工管理的 `searchJob`、`semanticAvailabilityJob`、`previousAvailability`、`wasIndexReady` 改为 Flow 派生：`combine(query, semanticOn, availability, retry, catalog listing)` 后 `mapLatest` 执行搜索。查询变化时先 `delay(180)`，其他输入变化立即重跑。笔记列表变化会自动重跑，替代 `resultsStale`/`preserveSearch`。
  - 候选笔记从 core/index 的当前 vault 列表取，不再读 home 的 `notes`。
  - 关键字结果按 home 的排序显示。排序是显示规则，VM 存原始结果，`SearchResults` 里 `remember(results, order)` 排序。语义结果保持相关度顺序。
  - `HomeRoute` 的 `LifecycleEventEffect(ON_PAUSE) { unloadSemanticModel() }` 搬进 search 的 Overlay。

```kotlin
internal enum class SemanticMode { Off, Unsupported, Checking, NeedsModel, NeedsIndex, Updating, Partial, Ready, SearchFailed;
    val showsResults get() = this == Ready || this == Updating || this == Partial
}

internal data class SearchResult(
    val id: NoteId, val title: String, val path: NotePath, val modifiedAt: Instant, val tags: Set<String>,
    val titleMatch: SearchMatch?, val tagMatches: List<SearchMatch>, val matches: List<SearchMatch>,
    val passage: PassageAnchor? = null, val section: String = "",
)

internal data class HomeSearchUiState(
    val vaultName: String = "",
    val query: String = "",
    val semantic: SemanticMode = SemanticMode.Off,
    val isSearching: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val recentSearches: List<String> = emptyList(),
)

internal class HomeSearchViewModel(
    vaults: VaultRepository,
    catalog: NoteCatalog,
    keyword: KeywordSearcher,
    semantic: SemanticIndex,
    history: SearchHistoryRepository,
) : ViewModel() {
    val uiState: StateFlow<HomeSearchUiState>
    fun setQuery(value: String)
    fun setSemantic(enabled: Boolean)
    fun retrySemantic()
    fun onOpened()
    fun onClosed()
    fun record()
    fun releaseModel()
    companion object { fun factory(...): ViewModelProvider.Factory }
}
```

#### `feature/home/components/HomeSearchOverlay.kt`

- **来源 -> 目标**：-> `feature/search/ui/home/HomeSearch.kt`。
- **用途**：M3 `ExpandedFullScreenSearchBar` 的展开态，加上折叠态的输入框 `HomeSearchField`。`HomeSearchState` 把 `SearchBarState`、`TextFieldState` 和收起动作捆在一起。它处理焦点：展开时不自动弹键盘，提交后把焦点移到结果区。
- **依赖**：`HomeSearchActions`、`HomeSearchUiState`、`HomeSemanticSearch`、`LoomaIcon`、`LoomaTokens`。
- **使用方**：`HomeScreen.kt:98-100/300/320-331/426`，`HomeTopBarHost`（拿 `search.bar`）。
- **是否有必要存在**：有，它是 slot 的主体。
- **问题与改法**：
  - 折叠态输入框长在 home 的顶栏里（`HomeRootTopBar`、`HomeFolderTopBar` 用 `SearchBarState` 做滚动和透明度），展开态盖在整个页面上，两者必须共享同一个 `SearchBarState` 和 `TextFieldState`。所以 slot 分成两块加一个共享的 `SearchBarState`，见下方签名。
  - `HomeSearchState` 改名 `HomeSearch`，并持有 `HomeSearchViewModel`。`rememberHomeSearch(factory)` 在 Home 的 NavEntry 里创建 VM，VM 随 Home entry（按 vault 区分）销毁。
  - "搜索是否激活"不需要回传。home 已经拿着 `SearchBarState`，需要时读 `bar.currentValue == SearchBarValue.Expanded`。main 里 home 也只通过 `SearchBarState.progress` 和返回键使用它。
  - "打开笔记"是导航，走回调 `onOpenNote(NoteId, PassageAnchor?)`，由 app 传入。回调前先 `viewModel.record()`，和 main 一致。
  - `onManageSemanticSearch` 同理改为回调 `onManageSemantic`。
  - `LoomaIcon` 改 `Icon(painterResource(..))`。

```kotlin
// feature/search/ui/home/HomeSearch.kt
@Stable
class HomeSearch internal constructor(
    val bar: SearchBarState,
    internal val field: TextFieldState,
    internal val viewModel: HomeSearchViewModel,
    internal val collapse: () -> Unit,
)

enum class ResultOrder { Modified, Title, TitleDescending }

@Composable
fun rememberHomeSearch(factory: ViewModelProvider.Factory): HomeSearch

@Composable
fun HomeSearch.Field(showCollapsedActions: Boolean, collapsedActions: @Composable () -> Unit)

@Composable
fun HomeSearch.Overlay(
    visible: Boolean,
    gridMode: Boolean,
    order: ResultOrder,
    onOpenNote: (NoteId, PassageAnchor?) -> Unit,
    onManageSemantic: () -> Unit,
)
```

home 一侧（home 章节落地，这里给出 search 需要的形状）：

```kotlin
@Composable
fun HomeScreen(
    state: HomeUiState,
    actions: HomeActions,
    searchBarState: SearchBarState,
    searchField: @Composable (showCollapsedActions: Boolean, collapsedActions: @Composable () -> Unit) -> Unit,
    searchOverlay: @Composable (visible: Boolean, isGridMode: Boolean, sort: HomeSort) -> Unit,
    modifier: Modifier = Modifier,
)
```

app 的 Home entry：

```kotlin
val search = rememberHomeSearch(app.search.homeSearchFactory)
HomeRoute(
    viewModel = homeViewModel,
    searchBarState = search.bar,
    searchField = { show, collapsed -> search.Field(show, collapsed) },
    searchOverlay = { visible, grid, sort ->
        search.Overlay(
            visible = visible,
            gridMode = grid,
            order = sort.toResultOrder(),
            onOpenNote = { id, passage -> backStack.add(LoomaRoute.Note.from(id, passage = passage)) },
            onManageSemantic = {
                if (backStack.lastOrNull() == LoomaRoute.Home) backStack.add(LoomaRoute.SemanticSearchSettings)
            },
        )
    },
    ...
)
```

`HomeSort.toResultOrder()` 是 app 层的一行映射，home 和 search 互不 import。

#### `feature/home/components/HomeSemanticSearchControls.kt`

- **来源 -> 目标**：-> `feature/search/ui/home/SemanticSearchControls.kt`。
- **用途**：搜索面板顶部的"语义搜索"开关行，下面按状态显示提示和"管理"或"重试"按钮。
- **依赖**：`HomeSemanticSearch`、`DelayedContent`、`noteGridMargin`。
- **使用方**：`HomeSearchOverlay.kt:194`。
- **是否有必要存在**：有。
- **问题与改法**：`HomeSemanticSearch` 改 `SemanticMode`。`DelayedContent` 已删除，改用 `DelayedVisibility`。`noteGridMargin` 见下一条。

#### `feature/home/components/HomeSearchResults.kt`

- **来源 -> 目标**：-> `feature/search/ui/home/SearchResults.kt`。
- **用途**：搜索面板正文。空查询时显示最近搜索或提示，搜索中显示延迟加载指示，无结果显示提示，有结果按网格或列表显示卡片。
- **依赖**：`HomeSearchResult`、`HomeNoteGrid`、`homeGridPadding`、`gridItems`、`HomeNoteCard`、`noteGridMargin`、`SectionHeader`、`DelayedContent`、`DelayedLoadingIndicator`、`LoomaIcon`。
- **使用方**：`HomeSearchOverlay.kt:204`，`HomePreviews.kt:166`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 结果卡片复用 home 的 `HomeNoteCard(search = result)`，网格复用 `HomeNoteGrid`、`homeGridPadding`、`noteGridMargin`。search 不能 import home。外观又必须不变。改法：把卡片外框（`Card`、选中色、标题行、标签 chip）和笔记网格（`NoteGrid`、`noteGridPadding`、`noteGridMargin`）放进 `core/ui/notes/`。home 的笔记卡和 search 的结果卡都用这套外框，各自填正文。`HomeNoteCard` 的 `search` 参数和 `SearchMatch.highlighted` 移到 search 的 `SearchResultCard`。这是共享文件变更，需要 home 章节配合。
  - `DelayedContent` 改 `DelayedVisibility`。

```kotlin
// core/ui/notes（与 home 章节共同落地）
@Composable fun NoteGrid(gridMode: Boolean, contentPadding: PaddingValues, content: LazyStaggeredGridScope.() -> Unit)
@Composable fun noteGridMargin(): Dp
@Composable fun noteGridPadding(bottom: Dp = 0.dp, extra: PaddingValues = PaddingValues()): PaddingValues
@Composable fun NoteCardFrame(selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier, content: @Composable ColumnScope.(NoteCardColors) -> Unit)
@Composable fun NoteChip(label: AnnotatedString, onSelectedCard: Boolean, maxLines: Int)
```

#### `feature/note/components/WeaveAction.kt`

- **来源 -> 目标**：拆分。UI -> `feature/search/ui/weave/WeaveAction.kt`。加载、置顶、隐藏、取消隐藏、打开、确认插入的状态与逻辑 -> `feature/search/ui/weave/WeaveViewModel.kt`。
- **用途**：笔记顶栏的 Weave 按钮和底部表单。表单列出相关笔记，可按"整篇/选中段落"、"隐藏已链接"筛选，支持置顶、隐藏、复制全部链接、预览插入位置并确认插入 `[[链接]]`。
- **依赖**：`VaultEvidence`、`Connection`、`Evidence`、`WeaveSuggestions`、`addition`、`NoteViewModel`（`editor.snapshot()`、`prepareToOpenLinkedNote()`、`confirmWeave()`）、`MarkdownNavigation`、`NotePassage`、`ErrorBanner`、`DelayedLoadingIndicator`、`LoomaIcon`、`LoomaMarkdown`、`LoomaTokens`。
- **使用方**：`LoomaNavGraph.kt:482-491`，通过 `NoteRoute(weaveAction = ...)`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 它 import `feature.note.NoteViewModel`，是 search -> note。改为 search 定义一个小接口 `WeaveEditor`，app 层用 NoteViewModel 的公开方法实现它。note 不 import search，search 不 import note。
  - `NoteViewModel.confirmWeave` 里的链接校验和插入文本计算属于 search。note 只需要提供通用的 `insertAndSave(plan)`：在编辑锁内拿当前正文调用 `plan`，`plan` 返回 `null` 就放弃，否则插入、保存、保存失败回滚。search 把 `WeaveEngine.planInsertion` 作为 `plan` 传进去。
  - 表单状态（`dialogState`、`refresh`、`passage`、`scoped`、`excludeLinked`）和所有 `scope.launch { repository.xxx }` 写在 Composable 里，违反 UDF。移进 `WeaveViewModel`。纯视觉状态（菜单展开、全部展开、单卡展开、"已复制"提示）留在 `remember`。复制到剪贴板需要 `Context`，留在 UI。
  - `WeaveViewModel` 用 `viewModel(key = "weave:${noteId.path}", factory = ...)` 创建，落在 Note entry 的 ViewModelStore 里。
  - `LoomaIcon` 改 `Icon(painterResource(..))`。
  - 签名里的 `vault: Vault` 由 VM 自己从 `currentVault` 取，slot 不再传。

```kotlin
// feature/search/api/WeaveEditor.kt
data class TextInsertion(val at: Int, val text: String)

interface WeaveEditor {
    fun snapshot(): String
    fun prepareToLeave(): Boolean
    suspend fun insertAndSave(plan: suspend (source: String) -> TextInsertion?): Boolean
}

// feature/search/ui/weave/WeaveAction.kt
@Composable
fun WeaveAction(
    noteId: NoteId,
    editor: WeaveEditor,
    focus: () -> TextRange?,
    factory: (NoteId) -> ViewModelProvider.Factory,
    onOpenPassage: (NoteId, PassageAnchor) -> Unit,
    onOpenSemanticSettings: () -> Unit,
)

internal class WeaveViewModel(private val noteId: NoteId, vaults: VaultRepository, private val engine: WeaveEngine) : ViewModel() {
    val uiState: StateFlow<WeaveUiState>
    fun open(source: String, focus: TextRange?)
    fun refresh(source: String)
    fun setScoped(scoped: Boolean, source: String)
    fun setExcludeLinked(exclude: Boolean, source: String)
    fun togglePin(target: NoteId, source: String)
    fun hide(target: NoteId, source: String)
    fun unhideAll(source: String)
    fun preview(item: Connection)
    fun back()
    fun confirm(editor: WeaveEditor, onDone: () -> Unit)
    fun openNote(item: Connection, editor: WeaveEditor, onOpen: (NoteId, PassageAnchor) -> Unit)
    fun close()
}
```

`TextInsertion` 放在 api 包，因为 app 层的适配器要用它。`WeaveEngine.planInsertion` 也返回这个类型。

app 的 Note entry：

```kotlin
weaveAction = { focus ->
    WeaveAction(
        noteId = noteId,
        editor = remember(noteViewModel) {
            object : WeaveEditor {
                override fun snapshot() = noteViewModel.snapshot()
                override fun prepareToLeave() = noteViewModel.prepareToOpenLinkedNote()
                override suspend fun insertAndSave(plan: suspend (String) -> TextInsertion?) =
                    noteViewModel.insertAndSave(noteId) { source -> plan(source)?.let { it.at to it.text } }
            }
        },
        focus = focus,
        factory = app.search::weaveFactory,
        onOpenPassage = { id, anchor -> backStack.add(LoomaRoute.Note.from(id, passage = anchor)) },
        onOpenSemanticSettings = {
            if (backStack.lastOrNull() != LoomaRoute.SemanticSearchSettings) backStack.add(LoomaRoute.SemanticSearchSettings)
        },
    )
}
```

note 章节需要提供 `snapshot(): String`、`prepareToOpenLinkedNote(): Boolean`（已有）、`suspend fun insertAndSave(expected: NoteId, plan: suspend (String) -> Pair<Int, String>?): Boolean`，并删掉 `confirmWeave`。

### 10. `SearchModule` 与 LoomaApp

新文件 `feature/search/SearchModule.kt`。

```kotlin
class SearchModule(
    context: Context,
    private val scope: CoroutineScope,
    private val vaults: VaultRepository,
    private val files: MarkdownFiles,
    private val noteChanges: Flow<NoteChange>,
    private val catalog: NoteCatalog,
    modelSession: LocalModelSession,
) {
    interface Owner { val search: SearchModule }

    private val directory = context.noBackupFilesDir.resolve("semantic-search")
    private val database by lazy { SearchDatabase.create(context) }
    private val history by lazy { SearchHistoryRepository(vaults, database.history()) }
    private val preferences = SearchPreferences(context)
    internal val model by lazy { EmbeddingModel(context, preferences, modelSession, directory) }
    private val store by lazy { PassageVectorStore(context, directory.resolve("passages-${EmbeddingModelCatalog.VECTOR_SPACE_ID}.db")) }
    internal val work by lazy { SemanticWork(context, vaults, model, store) }
    internal val semantic by lazy { SemanticIndex(vaults, catalog, files, model, store, work) }
    private val keyword by lazy { KeywordSearcher(vaults, catalog, files) }
    private val weave by lazy { WeaveEngine(vaults, catalog, files, keyword, semantic, WeaveFeedbackStore(context)) }

    val noteSearcher: NoteSearcher get() = keyword
    val retriever: VaultRetriever by lazy { HybridRetriever(vaults, keyword, semantic, catalog) }

    val homeSearchFactory: ViewModelProvider.Factory get() = HomeSearchViewModel.factory(vaults, catalog, keyword, semantic, history)
    val semanticSettingsFactory: ViewModelProvider.Factory get() = SemanticSearchSettingsViewModel.factory(vaults, model, work)
    fun weaveFactory(noteId: NoteId): ViewModelProvider.Factory = WeaveViewModel.factory(noteId, vaults, weave)

    fun startIndexSync() = SemanticIndexSync(vaults, noteChanges, catalog.scans, semantic).start(scope)
}
```

LoomaApp：

```kotlin
class LoomaApp : Application(), SearchModule.Owner, ... {
    override val search by lazy {
        SearchModule(this, appScope, vault.repository, note.files, note.changes, index.catalog, modelSession)
    }
    override fun onCreate() {
        super.onCreate()
        search.startIndexSync()
    }
}
```

`startIndexSync()` 必须在 `onCreate` 里调，否则用户没进搜索页时写入的改动要等下次扫描对账才补上。构造本身只建 lazy 字段，代价很小。

删除：`LoomaApp.kt:69-84` 的三个回调，`updateSemanticIndex`，`searchHistoryRepository`、`semanticSearchRepository`、`weaveFeedbackStore`、`evidence` 四个字段。agent 的 `SemanticSearchTool`、`KeywordSearchTool`（经 `VaultToolGateway.search`）、`HybridAskOrchestrator` 改接 `search.noteSearcher` 和 `search.retriever`，由 agent 章节落地。

### 对外契约

本区域暴露（`feature/search/api`）：

```kotlin
data class SearchMatch(val text: String, val ranges: List<IntRange>)
data class KeywordHit(val id: NoteId, val title: SearchMatch?, val tags: List<SearchMatch>, val body: List<SearchMatch>)
interface NoteSearcher { suspend fun search(query: String, limit: Int = Int.MAX_VALUE): List<KeywordHit> }

data class RetrievedPassage(val id: NoteId, val section: String, val text: String, val anchor: PassageAnchor?, val score: Double?)
sealed interface SemanticResult { /* Hits, ModelMissing, IndexMissing, VaultChanged, ModelBusy, Failed */ }
interface VaultRetriever {
    suspend fun semantic(query: String, limit: Int): SemanticResult
    suspend fun passages(query: String, limit: Int): List<RetrievedPassage>
}

data class TextInsertion(val at: Int, val text: String)
interface WeaveEditor {
    fun snapshot(): String
    fun prepareToLeave(): Boolean
    suspend fun insertAndSave(plan: suspend (source: String) -> TextInsertion?): Boolean
}
```

给 app 层的 UI 入口（`feature/search/ui`）：`rememberHomeSearch`、`HomeSearch.Field`、`HomeSearch.Overlay`、`ResultOrder`、`WeaveAction`、`SemanticSearchSettingsRoute`。路由 `LoomaRoute.SemanticSearchSettings` 留在 app。

语义可用性（`SemanticAvailability`）不进 api。main 里只有 home 搜索、Weave 和设置页读它，三者都在 search 内。设置总页的语义入口按 第 18 步 只显示静态文案。

消费别人的 api（名字以对应章节为准）：

| 来源 | 需要的能力 |
|---|---|
| `core/model` | `Vault`、`VaultId`、`NoteId`、`NotePath`、`NoteRevision`、`PassageAnchor`（本步下沉） |
| `core/vault` | `VaultRepository.currentVault`、`requireCurrentVault()` |
| `core/note` | `changes: Flow<NoteChange>`，能取 vaultId 和受影响路径；只读文件访问：按 `(vault, id)` 读出 `StoredMarkdown(content, revision)`（2 MiB 上限、`requireUtf8`），取 `File`，开 `BufferedReader`；`NoteTooLargeException`、`VaultFileException(NOT_FOUND)` |
| `core/index` | 当前 vault 的笔记列表 `CatalogListing(vault, notes, complete)`，`CatalogNote(id, title, path, tags, modifiedAt, fingerprint)`；`observe(vault): Flow<CatalogListing>`；`scans: Flow<CatalogListing>`（每次全库扫描完成后发出）；`searchSignatures(vaultId)`；`wikiContext(id)`；`SearchSignature` |
| `core/localmodel` | `LocalModelSession`、`LocalModelBusyException`、`ModelFileDownloader`、`ModelFileSpec`、`selectWorkInfo` |
| `core/ui` | `FeaturePage`、`FeatureStatusCard`、`ErrorBanner`、`DelayedLoadingIndicator`、`DelayedVisibility`、`SectionHeader`、`LoomaTokens`、markdown 渲染、`formatFileSize`，以及本步新增的 `core/ui/notes` |
| `:markdown-core` | `PlainText.kt`（本步移入）、`MarkdownIndex`、`MarkdownNavigation`、`NotePassage`、`WikiImageFlavour`、frontmatter 工具 |
| `:embedding` | `EmbeddingGemma`、`EmbeddingBackend` |

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 -> 被 import 的符号 | 方向 | 打破办法 |
|---|---|---|
| `data/search/SemanticSearchWorkers.kt` -> `LoomaApp`、`MainActivity` | feature -> app | `SearchModule.Owner` 接口；`getLaunchIntentForPackage` |
| `data/search/SemanticSearchRepository.kt` -> `data.settings.SettingsRepository` | feature -> 全局配置 | `SearchPreferences` |
| `data/search/SemanticSearchRepository.kt` -> `data.index.IndexDelta` | feature -> core 内部类型 | 订阅 `NoteChange` 加扫描对账 |
| `data/index/SearchSignature.kt` -> `domain.search.plainText`、`hasInlineSyntax`、`MAX_MARKDOWN_CONTEXT_CHARS` | core -> feature | 三者移到 `:markdown-core` |
| `data/note/NoteRepository.kt` -> `domain.search.searchNote`、`NoteSearchMatch`、`SearchableNote`，`data.index.SearchSignature`（用于搜索） | core -> feature | 搜索实现与 `LexicalReader` 移进 `KeywordSearcher` |
| `data/index/NoteIndexDatabase.kt` -> `data.search.SearchHistoryDao` | core -> feature | 搜索历史改用 `looma_search.db` |
| `data/assistant/local/LocalModelRepository.kt` -> `data.search.selectWorkInfo` | agent -> search 内部 | `selectWorkInfo` 移到 core/localmodel |
| `data/assistant/tools/SemanticSearchTool.kt` -> `SemanticSearchRepository`、`SemanticIndexMissingException`、`SemanticModelMissingException`、`SemanticVaultChangedException`、`SearchableNote` | agent -> search 内部 | `VaultRetriever.semantic()` 返回 `SemanticResult` |
| `data/assistant/tools/VaultToolSupport.kt` -> `NoteSearchMatch`、`SearchableNote` | agent -> search 内部 | `NoteSearcher` 与 `KeywordHit` |
| `data/assistant/hybrid/HybridAskOrchestrator.kt` -> `VaultPassageRetriever` | agent -> search 内部 | `VaultRetriever.passages()`，预算裁剪留在 agent |
| `feature/home/HomeViewModel.kt` -> `SearchHistoryRepository`、`SemanticSearchRepository` | home -> search 内部 | 搜索 slot 自带 VM，home 不再持有 |
| `feature/home/HomeSearchController.kt`、`HomeSearch.kt` -> `data.search.*`、`domain.search.*` | home -> search 内部 | 移入 search |
| `feature/home/components/HomeNoteCard.kt` -> `domain.search.SearchMatch`、`HomeSearchResult` | home -> search | 卡片外框进 `core/ui/notes`，搜索卡归 search |
| `feature/note/NoteViewModel.kt` -> `data.assistant.VaultEvidence`、`Connection`、`addition`，`domain.search.PassageAnchor` | note -> search 内部 | `insertAndSave(plan)`；`PassageAnchor` 进 core/model |
| `feature/note/NoteScreen.kt` -> `domain.search.PassageAnchor` | note -> search | core/model |
| `feature/note/components/WeaveAction.kt` -> `feature.note.NoteViewModel` | search -> note | `WeaveEditor`，app 层适配 |
| `feature/settings/SemanticSearchSettings*.kt` -> `data.search.*` | settings -> search 内部 | 移入 search |
| `navigation/LoomaRoute.kt` -> `domain.search.PassageAnchor` | app，合法 | 改 import 为 core/model |
| `HomeSearchResults.kt`、`HomeSemanticSearchControls.kt` -> `ui.components.DelayedContent`、`noteGridMargin` | 引用已删除的符号 | `DelayedVisibility`；`core/ui/notes` |

可行性：没有必须改设计才能打破的依赖。有三处依赖其他章节提供能力，任一缺失都会让本步无法按上面写：

1. **扫描结果流**。core/index 要发出"全库扫描完成"的列表，带 fingerprint 和完整度。没有它，外部文件管理器改动和崩溃缺口都不会进语义索引，属于功能回退。可行性阻碍（条件性）：第 7 步 必须提供 `scans` 或等价的"索引变化流"。如果 第 7 步 选择暴露覆盖扫描增量的 `Flow<IndexChange>`（main 的 `noteIndexChanges` 已经覆盖写入和扫描），search 改订阅它，对账只保留崩溃补偿。
2. **结果卡外框**。search 结果要和 home 卡片外观一致，需要 home 章节同意把卡片外框和网格放进 `core/ui/notes`。否则只能在 search 里复制一份 `HomeNoteCard` 的外框代码，外观一致但有重复。
3. **note 的插入接口**。note 章节要提供 `snapshot()` 和 `insertAndSave(plan)`，并删除 `confirmWeave`。

### 验证

1. 在 `android/` 下运行 `.\gradlew.bat :app:assembleDebug`，编译通过。
2. 依赖方向检查，以下命令都应无结果：
   - `git grep -nE "import com.example.looma.feature\.search\.(data|domain|ui)" -- app/src/main/java/com/example/looma/feature app/src/main/java/com/example/looma/core | Select-String -NotMatch "feature/search/"`
   - `git grep -nE "import com.example.looma.feature\." -- app/src/main/java/com/example/looma/core`
   - `git grep -nE "import com.example.looma.(LoomaApp|MainActivity|feature\.(home|note|agent|settings))" -- app/src/main/java/com/example/looma/feature/search`
   - `git grep -n "SemanticVaultTarget\|currentVaultFlow\|getCurrentVault\|SettingsRepository\|EmbeddingModelFile\b" -- app/src/main/java/com/example/looma/feature/search`
3. 卸载旧版后安装（Room 表移动、向量库加列、Worker 类名变化都不迁移）。
4. 在 app 上确认：
   - home 点搜索框，展开为全屏搜索，顶部有"语义搜索"开关。输入关键字后出现结果，标题、标签、正文命中有高亮。切换 home 排序后关键字结果顺序跟着变。
   - 回车提交后关闭再打开，最近搜索里有这条。`adb shell run-as com.example.looma ls databases` 里有 `looma_search.db`，`looma_index.db` 里没有 `search_history` 表。
   - 点结果打开笔记。语义结果打开时定位到段落。
   - 设置 > 语义搜索：下载模型、建索引都有通知和进度，取消可用。NPU 设备能切换后端，重启后选择仍在（来自 `looma_search_prefs`）。
   - 索引完成后打开开关，搜一个只在含义上相关的词，有结果。编辑一篇笔记保存，等后台增量任务完成后再搜，结果反映新内容。用文件管理器改一篇笔记，下拉刷新 home 后同样能搜到新内容。
   - 索引中切换 vault，任务以"已取消"结束，不写入新 vault。
   - 笔记页点 Weave，表单列出相关笔记；置顶、隐藏、取消隐藏、复制链接、预览、插入都可用，插入后正文末尾或段落处多一条 `[[链接]]` 且已保存。
   - Ask 页使用 `search_vault`、`keyword_search` 工具有结果；hybrid 模式能取到证据段落。

### 未证实

- `NoteChange` 的实际形状。本章只假设能取出 vaultId 和受影响路径。
- core/index 的 api 名字和字段（`NoteCatalog`、`CatalogListing`、`CatalogNote.fingerprint`、`scans`、`observe`）都是本章为说明需求起的名字。
- core/note 只读文件访问（本章叫 `MarkdownFiles`）是否对外暴露 `File` 和 `BufferedReader`。如果只暴露 `read()`，`KeywordSearcher` 的流式匹配和 stat 戳复核要退化为整篇读取，搜索变慢但结果相同。
- `core/model.Vault` 的 `equals` 只包含 `id` 和 `rootPath`。架构规则 说 `name` 由路径推导，本章据此推断。
- `VaultRepository.currentVault` 在 vault 不变时是否会重复发出相同值。`first { it != target }` 不受影响，但 `HomeSearchViewModel` 的 `combine` 需要 `distinctUntilChanged`。
- home 章节是否同意把卡片外框和 `noteGridMargin` 放进 `core/ui/notes`。
- 测试目录里引用本区域旧符号的文件：`EmbeddingModelFileTest`、`SearchHistoryTest`、`SemanticChunksTest`、`SemanticSearchLifecycleTest`、`NoteSearchTest`、`HomeSearchTest`、`HomeStateMachineTest`、`VaultAgentToolsTest`，以及 androidTest 的 `HomeSearchBarFocusTest`、`HomeVaultActionsTest`、`VaultIdentityTest`。架构规则 规定不写测试，它们会让 `testDebugUnitTest` 编译失败，需要另行决定删除或改写。`assembleDebug` 不受影响。
- `VaultEvidence.search()` 无调用方的结论来自 `git grep main -- app/src/main/java`，没有检查反射或测试以外的入口。

---

## 第 15 步：sync

本步把 S3 双向同步整体迁到 `feature/sync`：领域模型与规划器、同步引擎、本地文件操作、WorkManager 任务、同步设置页、首页同步状态条和设置总页的同步摘要。同步状态表从 `looma_index.db` 移到 sync 自己的 `looma_sync.db`。同步配置从全局 `SettingsRepository` 移到 sync 自己的 DataStore。`NoteRepository : SyncNoteAccess` 这条 note -> sync 的反向依赖改为 sync 持有的适配器。

前置：

- 第 9 步（`core/s3`、`core/security`、`core/s3/ui`）已完成。
- `core/vault`、`core/model` 已迁移。
- core/note（第 7 步）已提供本节"对外契约"里列出的四个函数。若未提供，见"反向依赖与可行性"。
- home 一节已把 `HomeRoute` 的同步横幅改成 `syncBanner: (@Composable () -> Unit)?` slot。settings 一节已把总页同步组改成 `syncEntry` slot。

目标结构：

```
feature/sync/
  SyncModule.kt
  SyncHost.kt
  domain/SyncModels.kt
  domain/SyncPlanner.kt
  domain/SyncFileFilter.kt
  domain/SyncStatus.kt              (新增：SyncStatus、SyncLastRun、SyncActiveWork)
  data/SyncConfig.kt                (原 data/settings/SyncSettings.kt + SyncTarget)
  data/SyncConfigStore.kt           (新增，DataStore looma_sync_prefs)
  data/SyncDatabase.kt              (新增，looma_sync.db)
  data/SyncStateDao.kt
  data/SyncStateEntities.kt
  data/SyncNoteBridge.kt            (新增，替代 NoteRepository : SyncNoteAccess)
  data/SyncLocalStore.kt
  data/SyncEngine.kt
  data/SyncRepository.kt
  data/SyncErrors.kt                (新增：异常类型 + 统一错误文案映射)
  data/SyncWork.kt
  data/SyncWorker.kt
  ui/SyncSettingsScreen.kt
  ui/SyncSettingsViewModel.kt
  ui/SyncConfigSheet.kt
  ui/SyncPreviewSheet.kt
  ui/SyncStatusBar.kt               (原 HomeSyncBannerView + HomeSyncBanner + syncBannerFor)
  ui/SyncStatusBarViewModel.kt
  ui/SyncSettingsEntry.kt           (原 SettingsScreen.syncSummaryText)
```

公开给 app 的只有：`SyncModule`、`SyncHost`、`SyncSettingsRoute`、`SyncStatusBar`、`SyncStatusBarViewModel`、`SyncStatusBarState`、`SyncSettingsEntry`、`SyncSettingsEntryViewModel`、`SyncSettingsViewModel`。其余 `internal`。

不建 `SyncStatusSource` 接口。`main` 里读同步状态的只有三处：首页状态条、设置总页摘要、同步设置页。三者都迁进 sync 自己的 ui，没有其他 feature 读同步状态。按 架构规则 第 8 条，没有外部使用方的接口不建。以后有 feature 需要时再从 `SyncRepository.status` 抽一个。

### domain/sync/SyncModels.kt -> feature/sync/domain/SyncModels.kt

- **来源 -> 目标**：`domain/sync/SyncModels.kt` -> `feature/sync/domain/SyncModels.kt`。
- **用途**：同步的纯 Kotlin 模型。`SyncRelativePath` 是校验过的 vault 相对路径，`RemotePrefix` 是规范化的远端前缀并负责路径与对象 key 互转。`LocalFileSnapshot`、`RemoteObjectSnapshot`、`SyncBaseline` 是规划器的三路输入。`SyncPlanItem` 列出每种动作，`SyncPlan` 汇总计数与字节数。`SyncRunOutcome`、`SyncPhase` 是运行结果和进度阶段。
- **依赖**：`SyncFileFilter`。
- **使用方**：`SyncPlanner`、`SyncFileFilter`、`data/sync/*`、`data/s3/S3Client.kt`、`S3EndpointConfig.kt`、`data/image/ImageBedUploader.kt`（`RemotePrefix`）、`feature/settings/SyncSettingsScreen.kt`、`SyncConfigSheet.kt`、`SyncPreviewSheet.kt`、`SettingsScreen.kt`（`SyncRunOutcome`）、`feature/home/HomeViewModel.kt`（`SyncPhase`、`SyncRunOutcome`）。
- **是否有必要存在**：有。
- **问题与改法**：core/s3、imagebed、settings、home 对它的 import 在各自步骤里消失（见"反向依赖与可行性"）。本文件原样迁移，只改 package/import。

### domain/sync/SyncFileFilter.kt -> feature/sync/domain/SyncFileFilter.kt

- **来源 -> 目标**：同名迁到 `feature/sync/domain`。
- **用途**：决定哪些文件参与同步：拒绝隐藏段、`..`、Windows 非法字符、超过 40 层、单段超过 255 字节、临时文件和系统垃圾文件。定义单文件上限 100 MiB，并按扩展名推断上传时的 Content-Type。
- **依赖**：`SyncRelativePath`。
- **使用方**：`SyncModels.kt`、`SyncEngine.kt`、`SyncLocalStore.kt`、`data/s3/S3Client.kt`（`MAX_SYNC_FILE_BYTES` 作默认参数）。
- **是否有必要存在**：有。
- **问题与改法**：`isIncluded` 只转发到 `isValidSyncFile`，`main` 里没有调用方。改法：删除 `isIncluded`。其余原样迁移。

### domain/sync/SyncPlanner.kt -> feature/sync/domain/SyncPlanner.kt

- **来源 -> 目标**：同名迁到 `feature/sync/domain`。
- **用途**：三路比较（本地、远端、上次同步基线）产出 `SyncPlan`。处理大小写冲突、首次同步不删除、"racily clean"窗口（2 s 内修改的文件强制按变更处理），用纯 MD5 ETag 判断内容相同。`needsLocalHash` 决定哪些本地文件要先算摘要。
- **依赖**：`SyncModels`。
- **使用方**：`SyncEngine.kt`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### 新增 feature/sync/domain/SyncStatus.kt

- **来源 -> 目标**：新文件。`SyncStatus` 来自 `data/sync/SyncRepository.kt:41`，`SyncActiveWork` 来自 `data/sync/SyncWork.kt`，`SyncLastRun` 新增。
- **用途**：同步状态的界面无关模型。`SyncLastRun` 是上一次运行的摘要，由 Room 实体映射而来。
- **依赖**：`core/model.Vault`、`SyncRunOutcome`、`SyncPhase`、`S3SyncConfig`。
- **使用方**（迁移后）：`SyncRepository`、`SyncSettingsViewModel`、`SyncStatusBarViewModel`、`SyncSettingsEntryViewModel`、`SyncSettingsScreen`。
- **是否有必要存在**：有。它替代 UI 对 Room 实体的直接依赖。
- **问题与改法**：
  - `main` 的 `SyncStatus.lastState` 是 Room 实体 `SyncVaultStateEntity`，`SyncSettingsScreen.kt:44/401/589` 直接 import 实体，并用字符串比较 `lastOutcome == SyncRunOutcome.FAILED.name`（`SyncSettingsScreen.kt:236/353`、`HomeViewModel.kt:755`、`SettingsScreen.kt:410`）。改法：Repository 把实体映射成 `SyncLastRun`，`outcome` 是枚举。
  - `SyncStatus.targetKey` 只在 Repository 内部用，UI 不读。改法：删字段。
  - "已配置"判断 `!credentialsUnavailable && config.isConfigured` 在 `SyncSettingsScreen.kt:147/228`、`SyncRepository` 多处重复。改法：`SyncStatus.isConfigured` 派生属性。
  - 实体的 `lastDeletedLocal`、`lastDeletedRemote` 只写不读。改法：`SyncLastRun` 不带这两项，实体也删这两列（Room version 1，无迁移）。

```kotlin
internal sealed interface SyncActiveWork {
    data object Queued : SyncActiveWork
    data class Running(val phase: SyncPhase, val completed: Int, val total: Int) : SyncActiveWork
}

internal data class SyncLastRun(
    val atMillis: Long,
    val outcome: SyncRunOutcome,
    val uploaded: Int,
    val downloaded: Int,
    val conflicts: Int,
    val failed: Int,
    val skipped: Int,
    val errorMessage: String?,
)

internal data class SyncStatus(
    val vault: Vault?,
    val config: S3SyncConfig,
    val credentialsUnavailable: Boolean,
    val hasCompletedInitialSync: Boolean,
    val activeWork: SyncActiveWork?,
    val lastRun: SyncLastRun?,
) {
    val isConfigured: Boolean get() = !credentialsUnavailable && config.s3.isConfigured
}
```

### data/settings/SyncSettings.kt -> feature/sync/data/SyncConfig.kt

- **来源 -> 目标**：`data/settings/SyncSettings.kt` -> `feature/sync/data/SyncConfig.kt`。新增 `SyncTarget`。
- **用途**：用户填写的同步目标：S3 端点和远端前缀。`SyncTarget` 是校验后可直接用于运行的目标：端点、规范化前缀、状态表主键。
- **依赖**：`core/s3.S3EndpointConfig`、`RemotePrefix`。
- **使用方**：`SettingsRepository`、`SettingsPreferences`、`AppSettings`、`SyncEngine`、`SyncRepository`、`SyncSettingsScreen`、`SyncSettingsViewModel`、`SyncConfigSheet`、`SettingsScreen`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 六个连接字段与 `isConfigured` 和 `S3ImageBedConfig`、`S3EndpointConfig` 重复。改法：组合 `val s3: S3EndpointConfig`。UI 里 `config.bucket` 改成 `config.s3.bucket`。
  - "取配置 -> 检查凭据可用 -> 检查已配置 -> 规范化前缀，失败抛 `InvalidConfig` -> 算 targetKey"这串逻辑在 `SyncRepository.kt:141-145/168-174/199-205/292-294` 和 `SyncEngine.kt:304-310` 写了五次。改法：收敛到一个函数 `SyncConfigState.target(): SyncTarget?`，运行路径拿到 `null` 就抛 `SyncNotConfiguredException`。前缀非法和未配置在 `main` 里抛不同异常，但两者最后映射到同一个文案 `settings_sync_err_invalid_config`（`SyncRepository.kt:301-303`、`S3SettingsComponents.kt:150`），合并不改变用户可见行为。
  - `S3EndpointConfig.targetKey(prefix)` 从 core/s3 移到这里，成为 `SyncTarget.key` 的计算。

```kotlin
internal data class S3SyncConfig(
    val s3: S3EndpointConfig = S3EndpointConfig(region = "auto", pathStyle = false),
    val remotePrefix: String = "",
)

internal data class SyncConfigState(
    val config: S3SyncConfig,
    val credentialsUnavailable: Boolean,
) {
    fun target(): SyncTarget? {
        if (credentialsUnavailable || !config.s3.isConfigured) return null
        val prefix = RemotePrefix.normalizeOrNull(config.remotePrefix) ?: return null
        return SyncTarget(config.s3, prefix)
    }
}

internal data class SyncTarget(val endpoint: S3EndpointConfig, val prefix: RemotePrefix) {
    val key: String = syncTargetKey(endpoint, prefix)
}

internal fun syncTargetKey(endpoint: S3EndpointConfig, prefix: RemotePrefix): String  // 原 S3EndpointConfig.targetKey 的函数体
```

`S3EndpointConfig` 的构造参数需要默认值（`endpoint = ""` 等），第 9 步迁移时一起加。

### 新增 feature/sync/data/SyncConfigStore.kt

- **来源 -> 目标**：新文件。内容来自 `SettingsPreferences.kt` 的 `saveSyncConfig`、同步字段读取，以及 `SettingsRepository.kt:64-73` 的映射。
- **用途**：sync 自己的 Preferences DataStore，文件名 `looma_sync_prefs`。读出 `SyncConfigState`，保存 `S3SyncConfig`。凭据经 `core/s3` 的 `readS3Endpoint` / `writeS3Endpoint` 加密，别名 `looma_sync_s3_credentials_v1`。
- **依赖**：`core/s3.S3EndpointKeys`、`readS3Endpoint`、`writeS3Endpoint`、DataStore。
- **使用方**（迁移后）：`SyncRepository`、`SyncSettingsViewModel`（经 Repository）。
- **是否有必要存在**：有。架构规则 第 6 条要求 sync 拥有自己的配置。
- **问题与改法**：
  - `main` 的 `SyncRepository.status` 订阅整个 `AppSettings` 再 `distinctUntilChanged`，改主题也会重算同步状态。改法：只订阅本 store。
  - 键名沿用 `main` 的字符串（`key_sync_s3_endpoint`、`key_sync_s3_region`、`key_sync_s3_bucket`、`key_sync_s3_credentials_v1`、`key_sync_s3_remote_prefix`、`key_sync_s3_path_style`），与 90-settings 一节的表一致。文件是新的，旧配置不带过来。
  - IO 异常时发空 Preferences，与 `SettingsPreferences.kt:72-78` 一致。

```kotlin
internal class SyncConfigStore(context: Context) {
    val state: Flow<SyncConfigState>
    suspend fun save(config: S3SyncConfig)
}
```

### data/sync/SyncStateEntities.kt -> feature/sync/data/SyncStateEntities.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：两张 Room 表。`sync_entry` 存每个文件的同步基线（本地 SHA-256、大小、mtime，远端 ETag、大小、mtime，同步时间），主键 `(vaultId, targetKey, path)`。`sync_vault_state` 存每个 vault 与目标的最近一次运行摘要和"是否完成首次同步"。
- **依赖**：无项目内代码。
- **使用方**：`SyncStateDao`、`SyncEngine`、`SyncRepository`、`data/index/NoteIndexDatabase.kt:11-13/24-25`、`feature/settings/SyncSettingsScreen.kt`（`SyncVaultStateEntity`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 删 `SyncVaultStateEntity.lastDeletedLocal`、`lastDeletedRemote`（只写不读）。
  - UI 不再 import 实体（见 `SyncStatus`）。
  - 从 `NoteIndexDatabase` 的 `entities` 列表移除，进 `SyncDatabase`。`NoteIndexDatabase` 属于 core/index 一节，这里只列出要删的两行实体和 `syncStateDao()`（共享文件变更）。

### data/sync/SyncStateDao.kt -> feature/sync/data/SyncStateDao.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：读写两张同步表。按 `(vaultId, targetKey)` 取全部基线、upsert 单条、删单条，读、观察、upsert 运行摘要。
- **依赖**：实体。
- **使用方**：`SyncEngine`、`SyncRepository`、`NoteIndexDatabase`、`LoomaApp.kt:176`。
- **是否有必要存在**：有。
- **问题与改法**：`upsertEntries` 没有调用方。改法：删除。其余原样迁移。

### 新增 feature/sync/data/SyncDatabase.kt

- **来源 -> 目标**：新文件。
- **用途**：sync 自己的 Room 库 `looma_sync.db`，只含两张同步表。
- **依赖**：实体、`SyncStateDao`。
- **使用方**：`SyncModule`。
- **是否有必要存在**：有。架构规则 规定 sync 用 `looma_sync.db`。
- **问题与改法**：`version = 1`，`exportSchema = true`，schema 会写到 `app/schemas/com.example.looma.feature.sync.data.SyncDatabase/1.json`。同步表和笔记索引表不做 JOIN，`main` 也没有跨表查询，分库没有代价。装过旧版本的设备需要先卸载。

```kotlin
@Database(entities = [SyncEntryEntity::class, SyncVaultStateEntity::class], version = 1, exportSchema = true)
internal abstract class SyncDatabase : RoomDatabase() {
    abstract fun syncStateDao(): SyncStateDao

    companion object {
        fun create(context: Context): SyncDatabase =
            Room.databaseBuilder(context.applicationContext, SyncDatabase::class.java, "looma_sync.db").build()
    }
}
```

`SyncModule` 用 `by lazy` 持有它，单例由 `LoomaApp` 保证，不再需要 `@Volatile instance` 双检锁。

### 新增 feature/sync/data/SyncNoteBridge.kt（替代 NoteRepository : SyncNoteAccess）

- **来源 -> 目标**：新文件。替代 `data/sync/SyncEngine.kt:75-82` 的 `SyncNoteAccess` 接口和 `data/note/NoteRepository.kt:62/423-438` 的实现，以及 `SyncEngine.kt:162-178/233-246` 里 "markdown 进笔记列表、其他文件只记一个标志" 的分类逻辑和 `SyncLocalStore.kt:289-293` 的回收站调用。
- **用途**：sync 访问笔记的唯一入口。同步前让 core/note 恢复未完成的重定位并报告卡住的重定位。同步后把改动的路径按 `.md` 与否分类，把 markdown 路径转成 `NotePath` 交给 core/note 重新索引，非 markdown 改动只通知附件索引失效。删除本地 markdown 时走 core/note 的回收站。
- **依赖**：core/note 的 `NoteRepository`（public API，见"对外契约"）、`SyncRelativePath`、`SyncFileFilter`。
- **使用方**（迁移后）：`SyncEngine`、`SyncLocalStore`（经 Engine 传参）。
- **是否有必要存在**：有。它有行为：路径分类、类型转换、把四个 core/note 调用收在一个地方。它让 core/note 不再知道 sync。
- **问题与改法**：
  - `main` 的 `NoteRepository` 实现了 sync 定义的 `SyncNoteAccess`，core/note 因此 import `data.sync.SyncNoteAccess`（`NoteRepository.kt:12`）。改法：core/note 删掉 `: SyncNoteAccess` 和两个 `override`，改为提供普通的 public 函数。sync 在自己的包里写这个适配器去调它们。
  - 不保留 `SyncNoteAccess` 接口。它在 `main` 里只有一个实现，唯一的第二个实现在 `SyncEngineR2IntegrationTest` 的假对象里。架构规则 不写测试，接口没有用处。
  - `SyncEngine.kt:244` 直接调 core/note 的 `internal invalidateAttachmentIndex(root)`，`SyncLocalStore.kt:290` 直接 `VaultFileOps(root).trash(target)`。两处都是 core/note 的内部实现外泄。改法：改走本适配器，适配器调 core/note 的 public 函数。
  - 回收站调用的锁：`main` 在 `VaultWriteCoordinator.write` 里先比较 SHA-256 再 `trash`，保证比较和删除之间文件不被改。`VaultWriteCoordinator` 的 `Mutex` 不可重入，所以 core/note 的回收站函数不能在 sync 已持锁时再取锁。改法：core/note 提供 `trashIf(vault, path, condition)`，由它取锁，在锁内先跑 `condition(file)` 再移入回收站。sync 把摘要比较作为 `condition` 传入。

```kotlin
internal class SyncNoteBridge(private val notes: NoteRepository) {
    suspend fun prepare(vault: Vault): StalledRelocation? = notes.recoverRelocations(vault)

    suspend fun publish(
        vault: Vault,
        changed: Collection<SyncRelativePath>,
        removed: Collection<SyncRelativePath>,
    ) {
        val changedNotes = changed.filter(SyncFileFilter::isMarkdownPath).map { NotePath(it.value) }
        val removedNotes = removed.filter(SyncFileFilter::isMarkdownPath).map { NotePath(it.value) }
        val attachmentsChanged = (changed + removed).any { !SyncFileFilter.isMarkdownPath(it) }
        notes.applyExternalChanges(vault, changedNotes, removedNotes, attachmentsChanged)
    }

    suspend fun trashIfUnchanged(vault: Vault, path: SyncRelativePath, expectedSha256: String): ExternalTrashResult =
        notes.trashIf(vault, NotePath(path.value)) { file ->
            SyncLocalStore.computeFileDigests(file) {}.sha256.equals(expectedSha256, ignoreCase = true)
        }
}
```

`SyncEngine` 不再维护 `mutatedNonMarkdown` 标志，只收集 `changedLocalPaths` 与 `removedLocalPaths`（含非 markdown），交给 `publish` 分类。

### data/sync/SyncLocalStore.kt -> feature/sync/data/SyncLocalStore.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：同步在本地 vault 上的全部文件操作，每一步都防符号链接和越出 vault 根。广度优先扫描本地文件；流式计算 SHA-256 与 MD5 并检测计算期间文件是否被改；在 `.looma/sync-tmp/` 建暂存文件并清理残留；把下载的暂存文件原子提交到目标，内容不同且本地已改时先写同目录冲突副本 `<name> (conflicted copy yyyy-MM-dd HHmmss).<ext>`；按摘要条件删除本地文件并清理空父目录。
- **依赖**：`data.note.VaultFileOps`、`data.s3.S3RequestSigner`（`hex`）、`domain.sync.*`。
- **使用方**：`SyncEngine`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `deleteLocalIfUnchanged` 对 markdown 调 `VaultFileOps(canonicalRoot).trash(target)`。改法：拆成两条路径。markdown 由 `SyncEngine` 调 `SyncNoteBridge.trashIfUnchanged`（core/note 取锁）。非 markdown 仍在本文件里，在 `VaultWriteCoordinator.write` 内比较摘要后 `Files.deleteIfExists`。两条路径之后都调 `pruneEmptyParents`（改 internal，在 `VaultWriteCoordinator.write` 内调用）。
  - `S3RequestSigner.hex` 只是十六进制编码，import 自 core/s3，方向正确，保留。
  - 冲突副本命名与 core/note 的冲突副本（`NoteFileStore`）格式相同但实现独立。sync 的版本处理任意扩展名和 255 字节文件名上限，note 的版本只处理 `.md` 和 72 字符上限。两者规则不同，不合并。

### data/sync/SyncEngine.kt -> feature/sync/data/SyncEngine.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：一次同步的执行者。`preview` 只扫描、列远端、规划，不改任何东西。`sync` 在规划后逐项执行：上传（`IfNotExists` 或 `IfMatch`）、下载到暂存再提交、解决冲突、条件删除本地或远端、更新基线。连续 3 次瞬时错误或认证、配置、时钟偏差类错误终止整次运行，其他错误计为失败项继续。结束时把本地改动交给笔记层重新索引，并写入运行摘要。
- **依赖**：`data.note.invalidateAttachmentIndex`、`data.s3.*`、`data.settings.S3SyncConfig`、`data.vault.VaultWriteCoordinator`、`domain.model.*`、`domain.sync.*`。
- **使用方**：`SyncRepository`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `noteRepository: SyncNoteAccess` 改为 `notes: SyncNoteBridge`。`invalidateAttachmentIndex(root)` 删除，由 `SyncNoteBridge.publish` 负责。
  - `preview(vault, config)`、`sync(vault, config)` 的 `config: S3SyncConfig` 改为 `target: SyncTarget`。`preparePlan` 里重复的配置校验（`SyncEngine.kt:304-310`）删除。`S3SyncConfig.toEndpointConfig()`（`SyncEngine.kt:66-73`）删除。
  - `SyncPreview(vaultId, targetKey, plan)` 只有 `plan` 被 UI 读（`SyncPreviewSheet.kt:122`）。改法：`preview` 直接返回 `SyncPlan`，删 `SyncPreview`。
  - `SyncRunSummary` 由 `sync` 返回，`SyncRepository.runSync` 和 `SyncWorker` 都不读。改法：删类型，`sync` 返回 `Unit`。运行结果已经写进 `sync_vault_state`。
  - `onLocalMutated` 回调只用于触发首页刷新（`SyncRepository.kt:217`）。core/note 的 `applyExternalChanges` 会发出 `NoteChange`，core/index 自己更新。改法：删 `onLocalMutated`。
  - `formatError` 默认值和 Repository 传入的 `mapErrorMessage` 是两套文案规则。改法：Engine 直接用 `SyncErrors.kt` 的统一函数，删参数（见 `SyncErrors`）。
  - `S3Client.uploadFile/downloadToFile` 的 `maxBytes` 现在必须传 `SyncFileFilter.MAX_SYNC_FILE_BYTES`；`listAllObjects` 传 `target.prefix.value`。
  - `TRANSIENT_S3_ERROR_KINDS` 删除，改用 `S3ErrorKind.isTransient`。
  - 三个异常 `SyncStalledRelocationException`、`SyncVaultChangedException`、`SyncNotConfiguredException` 移到 `SyncErrors.kt`。

```kotlin
internal class SyncEngine(
    private val s3: S3Client,
    private val dao: SyncStateDao,
    private val notes: SyncNoteBridge,
    private val errors: SyncErrorText,
) {
    suspend fun preview(vault: Vault, target: SyncTarget, checkActive: () -> Unit): SyncPlan
    suspend fun sync(
        vault: Vault,
        target: SyncTarget,
        checkVaultStillActive: suspend () -> Unit,
        onProgress: suspend (SyncPhase, Int, Int) -> Unit,
    )
}
```

### 新增 feature/sync/data/SyncErrors.kt

- **来源 -> 目标**：新文件。合并 `SyncEngine.kt:59-64` 的三个异常、`SyncRepository.kt:297-311` 的 `mapErrorMessage`、`SyncSettingsViewModel.kt:189-195` 的 `syncErrorMessageRes`。
- **用途**：把同步过程中的异常映射成文案资源和可选细节。Repository 写入数据库的错误文本和设置页显示的错误文本用同一套规则。
- **依赖**：`core/s3.S3Exception`、`core/s3/ui.s3ErrorMessageRes`、`s3ErrorDetailFor`、`R`、`Context`。
- **使用方**（迁移后）：`SyncEngine`、`SyncRepository`、`SyncSettingsViewModel`、`SyncWorker`（异常类型）。
- **是否有必要存在**：有。`main` 里两套映射规则不一致：`mapErrorMessage` 对未细分的 S3 错误返回原始 `error.message`；`syncErrorMessageRes` 返回"通用错误"文案并把 message 放进括号。合并后两处一致。
- **问题与改法**：统一为 `syncErrorMessageRes(error)` + `s3ErrorDetailFor(error, res)`，写数据库时拼成 `"文案 (细节)"`，与设置页 `s3FailureMessage` 的格式相同。这改变了存库文本的格式（多了文案前缀），首页状态条不显示这段文本，设置页"失败"卡片的 `note` 会显示新格式。

```kotlin
internal class SyncStalledRelocationException(val stalled: StalledRelocation) : IOException(...)
internal class SyncVaultChangedException : IOException(...)
internal class SyncNotConfiguredException : IOException(...)

@StringRes internal fun syncErrorMessageRes(error: Throwable): Int

internal class SyncErrorText(private val context: Context) {
    fun format(error: Throwable): String
}
```

### data/sync/SyncRepository.kt -> feature/sync/data/SyncRepository.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：同步的协调者。把当前 vault、同步配置、WorkManager 任务状态、上次运行摘要合成 `status` 流。提供测试连接、首次同步预览、排队同步、取消同步，以及 Worker 调用的 `runSync`。同一 vault 的预览与运行用一把 `Mutex` 串行。运行中若当前 vault 切换，立即中止。任何终止都记录运行摘要（取消、失败）。
- **依赖**：`data.note.NoteRepository`、`data.s3.*`、`data.settings.S3SyncConfig`、`SettingsRepository`、`data.vault.VaultRepository`、`domain.model.*`、`domain.sync.*`、`R`。
- **使用方**：`LoomaApp.kt:170`、`SyncWorker.kt:38`、`feature/home/HomeViewModel.kt:41/68/75`、`feature/settings/SettingsViewModel.kt:22/32`、`SyncSettingsViewModel.kt:44`、`navigation/LoomaNavGraph.kt:231/307/363`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `settingsRepository: SettingsRepository` 改为 `config: SyncConfigStore`。
  - `noteRepository: NoteRepository` 改为 `notes: SyncNoteBridge`（只传给 Engine）。
  - `httpClient` 改为注入的 `S3Client`，不再自己 `S3Client(httpClient)`。
  - `vaultRepository.currentVaultFlow` -> `currentVault`，`getCurrentVault()` -> `currentVault.first()`。
  - `vaultMutatedEvents` 删除。首页改由 core/index 的 `NoteChange` 订阅更新（40-home 一节已按此写）。
  - 五处配置校验收敛成 `config.state.first().target() ?: throw SyncNotConfiguredException()`。`targetKeyFor` 删除。
  - `status` 里实体映射成 `SyncLastRun`。
  - `mapErrorMessage` 删除，改用 `SyncErrorText`。
  - `previewFirstSync` 返回 `SyncPlan`。
  - `testConnection(config)` 返回 `Result<Unit>`。保留，VM 据此更新测试状态。前缀非法时 `main` 抛 `S3Exception(InvalidConfig)`，保留此行为，因为测试的是未保存的草稿配置，不能走 `SyncConfigState.target()`。

```kotlin
internal class SyncRepository(
    private val context: Context,
    private val vaults: VaultRepository,
    private val config: SyncConfigStore,
    private val dao: SyncStateDao,
    private val engine: SyncEngine,
    private val s3: S3Client,
    private val work: SyncWork,
    private val errors: SyncErrorText,
) {
    val status: Flow<SyncStatus>
    suspend fun saveConfig(config: S3SyncConfig)
    suspend fun testConnection(config: S3SyncConfig): Result<Unit>
    suspend fun previewFirstSync(): SyncPlan
    suspend fun enqueueSync()
    suspend fun cancelSync()
    suspend fun runSync(target: SyncVaultTarget, onProgress: suspend (SyncPhase, Int, Int) -> Unit)
}
```

`saveConfig` 加在 Repository 上，让 `SyncSettingsViewModel` 只依赖一个对象。

### data/sync/SyncWork.kt -> feature/sync/data/SyncWork.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。`SyncActiveWork` 移到 `domain/SyncStatus.kt`。
- **用途**：封装 WorkManager。每个 vault 一个唯一任务名 `vault-sync-<id>`，要求联网，`KEEP` 去重。把任务状态和进度（阶段、已完成、总数）映射成 `SyncActiveWork`。`SyncVaultTarget` 记录任务针对的 vault id 与路径，用于判断 vault 是否已切换。
- **依赖**：`domain.model.Vault`、`VaultId`、`SyncPhase`、`SyncWorker`。
- **使用方**：`SyncRepository`、`SyncWorker`（常量和 `SyncVaultTarget`）。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。

### data/sync/SyncWorker.kt -> feature/sync/data/SyncWorker.kt

- **来源 -> 目标**：同名迁到 `feature/sync/data`。
- **用途**：WorkManager 的 `CoroutineWorker`。以前台服务（`dataSync` 类型）运行同步，通知里显示阶段和进度，带"取消"按钮，点击通知回到 app。进度上报节流 400 ms。瞬时 S3 错误最多重试 2 次。vault 已切换时以 `vault_changed` 失败结束。
- **依赖**：`LoomaApp`、`MainActivity`、`R`、`data.s3.S3ErrorKind`、`S3Exception`、`SyncWork` 常量、`SyncVaultTarget`、`VaultId`、`SyncPhase`。
- **使用方**：`SyncWork`（`OneTimeWorkRequestBuilder<SyncWorker>`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - `(applicationContext as LoomaApp).syncRepository`（`SyncWorker.kt:38`）让 feature import app。改法：sync 定义 `interface SyncHost { val sync: SyncModule }`，`LoomaApp` 实现它，Worker 写 `(applicationContext as SyncHost).sync.repository`。依赖方向变成 app -> feature。`data/search/SemanticSearchWorkers.kt:58` 和 `data/assistant/local/GenerationModelDownloadWorker.kt:33` 有同样问题，建议 search 和 agent 两节用同一做法。
  - `Intent(context, MainActivity::class.java)`（`SyncWorker.kt:108`）让 feature import app。改法：`context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(...)`。另外两个 Worker 同理。
  - 备选：`LoomaApp` 实现 `Configuration.Provider` 注册 `DelegatingWorkerFactory`，每个 Module 提供自己的 `WorkerFactory`。它更彻底，但要在 manifest 里移除默认的 `WorkManagerInitializer`，改动面更大。本节选 `SyncHost`。
  - 瞬时判断改用 `error.kind.isTransient`。

```kotlin
interface SyncHost {
    val sync: SyncModule
}
```

### feature/settings/SyncSettingsViewModel.kt -> feature/sync/ui/SyncSettingsViewModel.kt

- **来源 -> 目标**：同名迁到 `feature/sync/ui`。
- **用途**：同步设置页的状态：同步状态、连接测试状态、首次同步预览状态、提交动作状态。提供保存配置、测试连接、加载预览、开始同步、取消同步。
- **依赖**：`data.settings.S3SyncConfig`、`SettingsRepository`、`data.sync.*`、`R`、`S3SettingsComponents`。
- **使用方**：`SyncSettingsScreen.kt`、`navigation/LoomaNavGraph.kt:362-363`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 构造参数 `(syncRepository, settingsRepository)` 改为 `(repository: SyncRepository)`，保存配置走 `repository.saveConfig`。
  - `SyncSettingsUiState.vaultName` 由 `status.vault.name` 派生，同时 `SyncSettingsRoute` 还收一个 `vaultName` 参数做兜底（`SyncSettingsScreen.kt:89`）。兜底只在 `status == null` 时生效，此时状态卡显示加载中，标题不渲染。改法：删 UiState 的 `vaultName` 字段和 Route 的 `vaultName` 参数，Screen 里写 `status?.vault?.name.orEmpty()`。
  - `SyncPreviewState.Ready(preview: SyncPreview)` 改为 `Ready(plan: SyncPlan)`。
  - `syncErrorMessageRes` 移到 `SyncErrors.kt`。
  - `errorDetailFor` 只转发到 `s3ErrorDetailFor`。改法：删除，直接调。
  - `factory(...)` 只收 `SyncRepository`。navigation 里改用 `viewModel(factory = app.sync.settingsViewModelFactory)`，不再用 lambda 构造。
  - `saveConfig` 是 `suspend`，由配置表单的协程等待完成后关表单。这是 UI 局部状态，不是导航，保持不变。

```kotlin
class SyncSettingsViewModel internal constructor(private val repository: SyncRepository) : ViewModel() {
    internal val uiState: StateFlow<SyncSettingsUiState>
    companion object {
        internal fun factory(repository: SyncRepository): ViewModelProvider.Factory
    }
}

internal data class SyncSettingsUiState(
    val status: SyncStatus?,
    val testState: S3ConnectionTestState,
    val previewState: SyncPreviewState,
    val actionState: SyncActionState,
)
```

### feature/settings/SyncSettingsScreen.kt -> feature/sync/ui/SyncSettingsScreen.kt

- **来源 -> 目标**：同名迁到 `feature/sync/ui`。
- **用途**：同步设置页。状态卡显示正在同步（含进度）、凭据不可用、未配置、就绪、失败、部分成功、已取消。操作区按状态显示取消、配置、测试连接、首次预览或立即同步或重试。下方是冲突、跳过、待首次同步提示，存储配置入口，可折叠的使用说明。开始同步时在 Android 13+ 请求一次通知权限。
- **依赖**：`data.settings.S3SyncConfig`、`data.sync.SyncActiveWork`、`SyncStatus`、`SyncVaultStateEntity`、`domain.sync.*`、`ui.components.*`、`ui.format.formatDateTime`、`ui.theme.LoomaTheme`、`R`。
- **使用方**：`navigation/LoomaNavGraph.kt:365`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `last: SyncVaultStateEntity` 全部改为 `last: SyncLastRun`。`last.lastOutcome == SyncRunOutcome.FAILED.name` 改为 `last.outcome == SyncRunOutcome.FAILED`。字段名 `lastUploaded` -> `uploaded` 等，按上面的数据类改。
  - `!status.credentialsUnavailable && status.config.isConfigured` 改为 `status.isConfigured`。
  - `status.config.bucket`/`endpoint` 改为 `status.config.s3.bucket`/`endpoint`。
  - 删 `vaultName` 参数（见 ViewModel）。
  - `LoomaIcon` 改 `Icon(painterResource(...))`。`formatDateTime`、`FeaturePage` 等按 core/ui 一节的新位置改 import。
  - 预览函数里构造的 `SyncVaultStateEntity` 改成 `SyncLastRun`。
  - 只有 `SyncSettingsRoute` 需要 public，`SyncSettingsScreen` 和其余私有函数保持 `internal`/`private`。

### feature/settings/SyncConfigSheet.kt -> feature/sync/ui/SyncConfigSheet.kt

- **来源 -> 目标**：同名迁到 `feature/sync/ui`。
- **用途**：编辑同步目标的底部表单：endpoint、region、bucket、access key、secret key、远端前缀、path-style 开关。前缀非法时禁用测试和保存。任何字段变化都清空上次测试结果。保存失败显示错误。
- **依赖**：`data.settings.S3SyncConfig`、`domain.sync.RemotePrefix`、`ui.components.ErrorBanner`、`ui.theme.LoomaTokens`、`S3SettingsComponents`、settings 的 `SettingsSwitchRow`、`rememberExpandedSheetState`。
- **使用方**：`SyncSettingsScreen.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `draftConfig()` 改为构造 `S3SyncConfig(s3 = S3EndpointConfig(...), remotePrefix = ...)`。
  - `ErrorBanner(message = ...)` 只剩 slot 版本，按 core/ui 一节的写法改。
  - `SettingsSwitchRow`、`rememberExpandedSheetState` 由 90-settings 一节移到 `core/ui/components` 并改 public，这里改 import。

### feature/settings/SyncPreviewSheet.kt -> feature/sync/ui/SyncPreviewSheet.kt

- **来源 -> 目标**：同名迁到 `feature/sync/ui`。
- **用途**：首次同步前的预览表单：加载中、失败可重试、就绪三种状态。就绪时显示上传、下载、已一致、冲突、跳过的数量和字节数，列出最多若干条示例项，确认后开始同步。
- **依赖**：`domain.sync.SyncPlan`、`SyncPlanItem`、`ui.components.*`、`ui.format.formatFileSize`、`ui.theme.LoomaTokens`、`S3SettingsComponents`、`SyncPreviewState`、`SyncActionState`。
- **使用方**：`SyncSettingsScreen.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `previewState.preview.plan` 改为 `previewState.plan`。
  - `formatFileSize(context, n)` 按 core/ui 一节删除，改 `Formatter.formatFileSize(context, n)`。
  - `LoomaIcon`、`ErrorBanner` 同上。

### feature/settings/S3SettingsComponents.kt -> core/s3/ui/S3SettingsComponents.kt

见第 9 步。sync 只改 import。

### 首页同步状态条 -> feature/sync/ui/SyncStatusBar.kt + SyncStatusBarViewModel.kt

- **来源 -> 目标**：`feature/home/HomeScreen.kt:731-818` 的 `HomeSyncBannerView`，`feature/home/HomeUiState.kt` 的 `HomeSyncBanner` 与 `HomeUiState.syncBanner`，`feature/home/HomeViewModel.kt:66-80/727-760` 的 `syncRepository.status` 订阅、`dismissedSyncAtMillis`、`dismissSyncBanner`、`syncBannerFor`，拆到 `feature/sync/ui/SyncStatusBar.kt`（composable 与状态类型）和 `SyncStatusBarViewModel.kt`。
- **用途**：首页笔记列表上方的同步横幅。同步排队或进行中时显示卡片、进度文字和波浪进度条，带"查看"按钮。上次同步失败、部分成功或有冲突时显示错误横幅，点"查看"先关闭横幅再进同步设置页。关闭按上次同步时间记忆，同一次结果不再出现。
- **依赖**：`SyncRepository.status`、`ErrorBanner`、`LoomaTokens`、`R`。
- **使用方**（迁移后）：app 的 Home 导航 entry，作为 `HomeRoute(syncBanner = ...)` 的 slot 内容。
- **是否有必要存在**：有。它是 sync 给 home 的 slot。
- **问题与改法**：
  - home 必须知道横幅此刻是否存在（决定顶部内边距放在横幅列还是网格），所以 slot 可空（40-home 一节）。这要求 app 在组合 slot 之前读到"有没有横幅"。改法：`SyncStatusBarViewModel` 暴露 `StateFlow<SyncStatusBarState?>`，app 在 entry 里收集它，为 `null` 时传 `syncBanner = null`。slot 内容仍由 sync 自己的 ViewModel 驱动，home ViewModel 不知道它。
  - 关闭记忆 `dismissedSyncAtMillis` 放在 `SyncStatusBarViewModel` 里。它的 `viewModel()` 作用域是 Home 的 nav entry，与 `main` 放在 `HomeViewModel` 的生命周期相同。
  - 40-home 一节的 app 侧示意写的是 `app.sync.statusBar.collectAsStateWithLifecycle()` 和 `app.sync::dismissStatus`，那是模块级状态，关闭记忆会跨页面存活，和 `main` 不同。请按本节的写法改那段示意（共享文件变更，见"对外契约"）。
  - 派生规则用 `SyncLastRun.outcome` 枚举，不再比字符串。

```kotlin
sealed interface SyncStatusBarState {
    data class Syncing(val completed: Int, val total: Int) : SyncStatusBarState
    data class Failed(val syncAtMillis: Long) : SyncStatusBarState
    data class Conflicts(val count: Int, val syncAtMillis: Long) : SyncStatusBarState
}

class SyncStatusBarViewModel internal constructor(repository: SyncRepository) : ViewModel() {
    private val dismissedAt = MutableStateFlow<Long?>(null)
    val state: StateFlow<SyncStatusBarState?> =
        combine(repository.status, dismissedAt, ::barFor)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun dismiss()
    companion object { internal fun factory(repository: SyncRepository): ViewModelProvider.Factory }
}

@Composable
fun SyncStatusBar(state: SyncStatusBarState, onView: () -> Unit, onDismiss: () -> Unit)
```

`barFor` 是 `main` 的 `syncBannerFor` 原样搬来，`dismissedSyncAtMillis` 改为参数。`dismiss()` 取当前 `state.value` 的 `syncAtMillis` 写入 `dismissedAt`；`Syncing` 或 `null` 时不做事，与 `main` 相同。

### 设置总页同步摘要 -> feature/sync/ui/SyncSettingsEntry.kt

- **来源 -> 目标**：`feature/settings/SettingsScreen.kt:301-309`（同步组的一行）和 `SettingsScreen.kt:404-425` 的 `syncSummaryText`，`SettingsViewModel.kt:22/31-35` 的 `syncStatus`，迁到 `feature/sync/ui/SyncSettingsEntry.kt`。
- **用途**：设置总页"同步"组里的一行：标题"同步"，描述按状态显示同步中、凭据不可用、未配置、失败、冲突数，或已配置的 bucket 与 endpoint。点击进入同步设置页。
- **依赖**：`SyncRepository.status`、`core/ui/components.SettingsRow`、`R`。
- **使用方**（迁移后）：app 的 Settings 导航 entry，作为 `SettingsRoute(syncEntry = ...)` 的 slot。
- **是否有必要存在**：有。采用 90-settings 一节第 4.4 节的签名。
- **问题与改法**：摘要规则是 sync 的领域判断，留在 settings 会让 settings 依赖 `SyncStatus`、`SyncRunOutcome`。改法：搬进 sync。小 ViewModel 只做 `repository.status.stateIn(null)`，不能和 `SyncSettingsViewModel` 合并，因为后者带测试、预览、提交等状态，总页用不到。

```kotlin
class SyncSettingsEntryViewModel internal constructor(repository: SyncRepository) : ViewModel() {
    internal val status: StateFlow<SyncStatus?>
    companion object { internal fun factory(repository: SyncRepository): ViewModelProvider.Factory }
}

@Composable
fun SyncSettingsEntry(viewModel: SyncSettingsEntryViewModel, onClick: () -> Unit)
```

### 新增 feature/sync/SyncModule.kt

- **来源 -> 目标**：新文件。替代 `LoomaApp.kt:170-178` 的 `syncRepository`。
- **用途**：持有 sync 的全部实现，对外只暴露三个 ViewModel factory 和 Worker 用的 Repository。
- **依赖**：`core/vault.VaultRepository`、core/note 的 `NoteRepository`、`core/s3.S3Client`、本 feature 的实现。
- **使用方**：`LoomaApp`、`SyncWorker`（经 `SyncHost`）。
- **是否有必要存在**：有。架构规则 第 3 条。

```kotlin
class SyncModule(
    context: Context,
    vaults: VaultRepository,
    notes: NoteRepository,
    s3: S3Client,
) {
    private val database by lazy { SyncDatabase.create(context) }
    private val errors = SyncErrorText(context)
    internal val repository by lazy {
        val dao = database.syncStateDao()
        SyncRepository(
            context = context,
            vaults = vaults,
            config = SyncConfigStore(context),
            dao = dao,
            engine = SyncEngine(s3, dao, SyncNoteBridge(notes), errors),
            s3 = s3,
            work = SyncWork(context),
            errors = errors,
        )
    }
    val settingsViewModelFactory: ViewModelProvider.Factory get() = SyncSettingsViewModel.factory(repository)
    val settingsEntryViewModelFactory: ViewModelProvider.Factory get() = SyncSettingsEntryViewModel.factory(repository)
    val statusBarViewModelFactory: ViewModelProvider.Factory get() = SyncStatusBarViewModel.factory(repository)
}
```

`LoomaApp`：

```kotlin
class LoomaApp : Application(), SingletonImageLoader.Factory, SyncHost {
    override val sync by lazy { SyncModule(this, vaultRepository, noteRepository, s3Client) }
}
```

### 对外契约

本区域暴露给 app：

```kotlin
// feature/sync
class SyncModule(context, vaults, notes, s3) {
    val settingsViewModelFactory: ViewModelProvider.Factory
    val settingsEntryViewModelFactory: ViewModelProvider.Factory
    val statusBarViewModelFactory: ViewModelProvider.Factory
}
interface SyncHost { val sync: SyncModule }

@Composable fun SyncSettingsRoute(viewModel: SyncSettingsViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
@Composable fun SyncSettingsEntry(viewModel: SyncSettingsEntryViewModel, onClick: () -> Unit)
@Composable fun SyncStatusBar(state: SyncStatusBarState, onView: () -> Unit, onDismiss: () -> Unit)
class SyncStatusBarViewModel { val state: StateFlow<SyncStatusBarState?>; fun dismiss() }
sealed interface SyncStatusBarState
```

没有其他 feature 依赖 sync 的 api。

app 侧拼装：

```kotlin
entry<LoomaRoute.Home>(...) {
    val syncBar: SyncStatusBarViewModel = viewModel(factory = app.sync.statusBarViewModelFactory)
    val bar by syncBar.state.collectAsStateWithLifecycle()
    val openSync = { if (backStack.lastOrNull() == LoomaRoute.Home) backStack.add(LoomaRoute.SyncSettings) }
    HomeRoute(
        ...,
        syncBanner = bar?.let { state -> { SyncStatusBar(state, onView = openSync, onDismiss = syncBar::dismiss) } },
    )
}

entry<LoomaRoute.SyncSettings> {
    val vm: SyncSettingsViewModel = viewModel(factory = app.sync.settingsViewModelFactory)
    SyncSettingsRoute(vm, onNavigateUp = { if (backStack.size > 1) backStack.removeLastOrNull() })
}
```

本区域消费：

```kotlin
// core/vault
val currentVault: Flow<Vault?>
suspend fun requireCurrentVault(): Vault
VaultWriteCoordinator.write(vault) { ... }

// core/s3, core/s3/ui —— 见第 9 步

// core/note（请 第 7 步 采纳；名字可改，语义不能少）
suspend fun NoteRepository.recoverRelocations(vault: Vault): StalledRelocation?
    // 原 prepareForSync：取写锁，恢复未完成的重定位（retryStalled = true），返回仍卡住的那一个

suspend fun NoteRepository.applyExternalChanges(
    vault: Vault,
    changed: List<NotePath>,
    removed: List<NotePath>,
    attachmentsChanged: Boolean,
)
    // 原 applyExternalNoteChanges + invalidateAttachmentIndex：取写锁，重新索引，
    // attachmentsChanged 时让附件索引失效，并发出 NoteChange（home 依赖它刷新）

suspend fun NoteRepository.trashIf(vault: Vault, path: NotePath, condition: (File) -> Boolean): ExternalTrashResult
    // 取写锁；文件不存在返回 Missing；condition 为 false 或目标是目录返回 Kept；否则移入 .looma/trash 返回 Trashed，并发出 NoteChange

enum class ExternalTrashResult { Trashed, Missing, Kept }

// core/model（随 core/note 迁移）
data class StalledRelocation(val journalId: String, ...)
@JvmInline value class NotePath(val relativePath: String)
```

`trashIf` 之后 sync 还会调一次 `applyExternalChanges(removed = ...)`。core/note 若在 `trashIf` 里已发出移除事件，第二次对同一路径的移除应当无害（幂等）。

共享文件变更：

- `data/index/NoteIndexDatabase.kt`（core/index 一节）：删 `SyncEntryEntity::class`、`SyncVaultStateEntity::class` 和 `syncStateDao()`。
- `data/note/NoteRepository.kt`（core/note 一节）：删 `: SyncNoteAccess`、`import data.sync.SyncNoteAccess`，两个 `override` 改成上面的 public 函数。
- `第 14 步` 的 app 侧示意：`syncBanner` 一行改成上面的写法。
- `第 18 步` 第 4.4/4.5 节的 `SyncSettingsEntry` 签名与本节一致，不用改。
- `LoomaNavGraph.kt`：删 `syncRepository = app.syncRepository`（`:231`）、`SettingsViewModel(app.settingsRepository, app.syncRepository)` 的第二个参数（`:307`），`SyncSettings` entry 按上面改。

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 | 越界的 import | 打破办法 |
|---|---|---|
| `data/note/NoteRepository.kt:12/62` | `data.sync.SyncNoteAccess`（core/note -> sync） | 删接口实现，core/note 提供 public 函数，sync 的 `SyncNoteBridge` 调用 |
| `data/sync/SyncEngine.kt:3` | `data.note.invalidateAttachmentIndex`（core/note 内部函数） | 并入 `applyExternalChanges(attachmentsChanged)` |
| `data/sync/SyncLocalStore.kt:3` | `data.note.VaultFileOps`（core/note 内部类） | markdown 删除走 `NoteRepository.trashIf` |
| `data/sync/SyncEngine.kt:9`、`SyncRepository.kt:9-10` | `data.settings.S3SyncConfig`、`SettingsRepository`（全局设置） | `SyncConfigStore` |
| `data/sync/SyncWorker.kt:18-19` | `LoomaApp`、`MainActivity`（feature -> app） | `SyncHost`；launch intent |
| `data/index/NoteIndexDatabase.kt:11-13` | `data.sync.SyncEntryEntity`、`SyncStateDao`、`SyncVaultStateEntity`（core/index -> sync） | 同步表移入 `SyncDatabase` |
| `data/s3/S3Client.kt`、`S3EndpointConfig.kt` | `domain.sync.*`（core -> sync） | 第 9 步已处理 |
| `data/image/ImageBedUploader.kt:10` | `domain.sync.RemotePrefix`（imagebed -> sync） | 第 9 步 + 第 11 步已处理 |
| `feature/home/HomeViewModel.kt:18-19` 等 | `data.sync.SyncRepository`、`SyncStatus`、`SyncActiveWork`、`domain.sync.SyncPhase`、`SyncRunOutcome`（home -> sync 内部） | 状态条 slot；刷新改由 `NoteChange` |
| `feature/settings/SettingsScreen.kt:42`、`SettingsViewModel.kt:11-12` | `data.sync.SyncRepository`、`SyncStatus`、`domain.sync.SyncRunOutcome`（settings -> sync 内部） | `SyncSettingsEntry` slot |
| `feature/settings/SyncSettingsScreen.kt:44` | `data.sync.SyncVaultStateEntity`（UI -> Room 实体） | `SyncLastRun` |

没有可行性阻碍，前提是 core/note 提供上面三个函数。

如果 第 7 步 的 core/note 暂时没有这三个函数：

- `recoverRelocations` 与 `applyExternalChanges` 可以先在 core/note 里保留 `main` 的 `prepareForSync`、`applyExternalNoteChanges` 函数体，只去掉 `override` 和接口，改成 public。这是最小改动。
- `trashIf` 是新函数。临时做法是 sync 在自己持锁时调 core/note 的 public 回收站函数，但它必须是不取锁的版本，否则 `VaultWriteCoordinator` 的 `Mutex` 会死锁（不可重入）。所以 core/note 至少要提供一个"调用方已持锁"的回收站函数或 `trashIf`。二者都没有时，这一项是**可行性阻碍**：sync 无法在不碰 core/note 内部的前提下把 markdown 移进回收站。建议 第 7 步 直接提供 `trashIf`。

`NoteChange` 能否让首页在同步后刷新，取决于 `applyExternalChanges` 是否发出 `NoteChange`，以及 core/index 是否订阅它。40-home 一节已把这列为未证实项。若不满足，`SyncNoteBridge.publish` 之后需要调 core/index 的刷新函数，sync 不用改其他地方。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。构建会生成 `app/schemas/com.example.looma.feature.sync.data.SyncDatabase/1.json`。
2. 依赖方向检查，以下命令都无输出：
   - `git grep -n -E "import com\.example\.looma\.(feature\.(home|note|settings|search|agent|imagebed)|LoomaApp|MainActivity|data\.)" -- app/src/main/java/com/example/looma/feature/sync`
   - `git grep -n -E "feature\.sync|data\.sync|domain\.sync" -- app/src/main/java/com/example/looma/core app/src/main/java/com/example/looma/feature/home app/src/main/java/com/example/looma/feature/settings`
   - `git grep -n "SyncNoteAccess" -- app/src/main`
   - `git grep -n "SyncVaultStateEntity" -- app/src/main/java/com/example/looma/feature/sync/ui`
3. 卸载旧版本后安装 debug 包，连接 vault。
4. 设置总页"同步"行显示"未配置"。点进同步设置页，状态卡显示未配置。
5. 打开配置表单，填 `10.0.2.2` 上的 MinIO，前缀填 `../x` 时测试与保存按钮禁用。填合法前缀后测试连接显示成功，保存后状态卡显示"就绪"和 bucket、前缀。
6. 点"预览首次同步"，表单显示上传数与字节数。确认后首页出现同步横幅和进度条，系统通知显示阶段与进度。完成后横幅消失（无冲突时）。
7. 在远端改一篇已同步的笔记，再本地改同一篇，立即同步。首页出现冲突横幅；点"查看"进入同步设置页，返回首页横幅不再出现；vault 里出现 `(conflicted copy ...)` 文件，首页列表能看到它（验证 `NoteChange` 刷新）。
8. 在远端删除一篇已同步的笔记后同步，本地笔记进入回收站页（验证 `trashIf`）。
9. 下载一张远端图片附件后，打开引用它的笔记，图片能显示（验证 `attachmentsChanged`）。
10. 用 `adb shell run-as com.example.looma ls databases` 确认有 `looma_sync.db`，且 `looma_index.db` 的 schema 里没有 `sync_entry`。

### 未证实

- `SyncEngineR2IntegrationTest`、`SyncLocalStoreTest`、`SyncFilterAndPrefixTest` 是 `SyncRunSummary`、`SyncPreview.vaultId/targetKey`、`SyncNoteAccess` 第二实现的唯一使用者。我只搜了 `app/src/main`，测试目录在工作树里已被删除，按 架构规则 不再维护。
- 合并错误映射后，存库的错误文本格式改变（见 `SyncErrors`）。我推断用户只在同步设置页的失败卡片里看到这段文本，没有在设备上确认其他位置。
- `getLaunchIntentForPackage` 返回的 intent 加上 `FLAG_ACTIVITY_CLEAR_TOP or SINGLE_TOP` 后，行为与 `Intent(context, MainActivity::class.java)` 相同。`main` 的 manifest 里 `MainActivity` 是唯一带 `MAIN`/`LAUNCHER` 的 activity，所以目标相同；launch intent 额外带 `CATEGORY_LAUNCHER`，我推断不影响回到已有任务，未在设备上验证。
- `SyncStatusBarViewModel` 用 `WhileSubscribed(5_000)` 时，首页切到别的页面超过 5 s 再回来，`dismissedAt` 仍保留（它是 VM 字段，不随订阅停止而清空）。这与 `main` 一致，我推断成立。
- `trashIf` 同时发出移除事件、随后 `applyExternalChanges` 再报一次移除，core/index 能幂等处理。这取决于 第 7 步 的实现。

---

## 第 16 步：agent（模型）与 core/localmodel

本章覆盖两块：
- `core/localmodel`：原 `data/inference/`，被 search 和 agent 共用。
- `feature/agent/models/`：原 `data/assistant/{api,firebase,local}/`、`AnswerModel.kt`、`LocalGenerator.kt`、`ModelCatalog.kt`、`ThinkingCapabilities.kt` 和 `feature/models/`。

agent 的 runtime、Ask 页面、会话压缩、tools、skills、历史由另一章负责。本章只规定模型子区域对它们暴露什么。

前置：`core/ui/theme`、`core/ui/components` 已迁移。`core/security/CredentialCipher` 先于本步落地。`main` 与 `dev` 指向同一提交 `db2d46d`，两者的 `app/src/debug` 和 `app/src/release` 都有 `FirebaseAppCheckProvider.kt`。

### 目标包结构

```
core/localmodel/
  LocalModelSession.kt        原 data/inference/LocalModelSession.kt
  ModelFileDownloader.kt      原 data/inference/ModelFileDownloader.kt
feature/agent/
  AgentModule.kt              （本章只给模型部分的成员）
  llm/                        LLM 契约（由 runtime 章节落地，见“对外契约”第 3 条）
  models/
    AnswerModel.kt            AnswerModel、ModelSource、HybridStrategy、GeneratorAvailability、ModelChoice 及其解析、ModelProvider、AnswerModels
    ThinkingCapabilities.kt
    ModelChoiceStore.kt       新增，DataStore looma_agent_prefs
    ModelSettingsRepository.kt 从 ModelCatalog.kt 拆出
    local/   GenerationModelCatalog.kt、LocalModelRepository.kt、GenerationModelDownloadWorker.kt、LocalGenerator.kt
    api/     ApiConnection.kt、ApiConnectionStore.kt、ApiConnectionRepository.kt、ApiProtocol.kt、KtorApiClient.kt、ApiModelProvider.kt
    firebase/ FirebaseBootstrap.kt、FirebaseErrors.kt、HybridRoutingPolicy.kt、NanoBackend.kt、FirebaseCloudBackend.kt、FirebaseHybridModelProvider.kt
    ui/      ModelComponents.kt、ModelSettingsViewModel.kt、ApiConnectionEditViewModel.kt、ModelSettingsScreen.kt、LocalModelsScreen.kt、ApiConnectionsScreen.kt、ApiConnectionEditScreen.kt
app/src/debug/java/com/example/looma/feature/agent/models/firebase/FirebaseAppCheckProvider.kt
app/src/release/java/com/example/looma/feature/agent/models/firebase/FirebaseAppCheckProvider.kt
```

### data/inference/LocalModelSession.kt → core/localmodel/LocalModelSession.kt

- **来源 -> 目标**：`core/localmodel/LocalModelSession.kt`。
- **用途**：串行管理两个本地模型会话，Embedding（语义检索）和 Generation（LiteRT-LM 问答）。每种模型一把 `Mutex`，`use` 在锁内运行调用方的加载与推理，结束后按 `idleMillis` 定时关闭。低内存设备上同一时刻只保留一种模型。`leaseGeneration` 让一次多步 agent 回合期间生成模型不被空闲回收，Embedding 此时要么等待（`waitForGeneration`）要么抛 `LocalModelBusyException`。
- **依赖**：无项目内 import。只有 kotlinx.coroutines 和 `java.io.IOException`。
- **使用方**：`LoomaApp.kt:90`（唯一构造处，传 `lowMemory = ::isLowMemoryDevice`）、`LoomaApp.kt:93`（传给 `SemanticSearchRepository`）、`LoomaApp.kt:97`（传给 `LocalGenerator`）、`LoomaApp.onTrimMemory`（`releaseIdle()`）；`data/search/SemanticSearchRepository.kt:43/125/151/403`；`data/assistant/LocalGenerator.kt`；`data/assistant/tools/SemanticSearchTool.kt:59`（捕获 `LocalModelBusyException`）。
- **是否有必要存在**：有。它是 search 与 agent 共享的唯一互斥点。
- **问题与改法**：
  1. 已经通用。它不 import search 或 assistant 的任何类型，`Model { Embedding, Generation }` 只是两种模型角色的名字。两者的策略不对称（Embedding 让路给 Generation），把枚举抽象成任意 key 不会减少代码，保留枚举。
  2. 构造参数 `lowMemory` 的默认值 `{ false }` 删除。`SemanticSearchRepository.kt:43` 的 `session: LocalModelSession = LocalModelSession()` 默认值也必须删除（search 章节）。默认值会悄悄造出第二个实例，两个实例之间没有互斥，低内存设备上两个模型可能同时驻留。改成必传后，编译器保证全应用只有 `LoomaApp` 那一个实例。
  3. `LocalModelBusyException` 留在本文件。agent 的 `SemanticSearchTool` 捕获它是 feature 依赖 core，方向合法。
- **关键代码**（只改 package 和默认值，签名如下）：

```kotlin
package com.example.looma.core.localmodel

internal class LocalModelBusyException : IOException("The local model is busy")

internal class LocalModelSession(private val lowMemory: () -> Boolean) {
    enum class Model { Embedding, Generation }

    suspend fun <T> use(
        model: Model,
        idleMillis: Long?,
        onClose: () -> Unit,
        waitForGeneration: Boolean = false,
        block: suspend () -> T,
    ): T

    suspend fun <T> leaseGeneration(block: suspend () -> T): T
    suspend fun release(model: Model)
    fun releaseIdle()
}
```

### data/inference/ModelFileDownloader.kt → core/localmodel/ModelFileDownloader.kt

- **来源 -> 目标**：`core/localmodel/ModelFileDownloader.kt`，`ModelFileSpec` 同文件。
- **用途**：把一个模型文件（文件名、字节数、SHA-256、URL）下载到指定目录。支持断点续传（`Range`），写 `.partial` 文件，校验哈希后原子改名发布。`open` 首次打开时校验哈希并缓存结果。每个文件名一把锁。
- **依赖**：无项目内 import。Ktor OkHttp 引擎。
- **使用方**：`data/search/EmbeddingModelFile.kt:4/5/9/100`（`EmbeddingModelSpec` 是 `ModelFileSpec` 的 typealias）；`data/assistant/local/LocalModelRepository.kt:14/47`；`data/assistant/local/GenerationModelCatalog.kt:5`（`GenerationModelSpec.file`）。
- **是否有必要存在**：有。search 和 agent 两处使用，不能放进任一 feature。
- **问题与改法**：
  1. 放 `core/localmodel`。它只服务本地模型文件，和 `LocalModelSession` 同属"本地模型"这一概念，不另开 `core/download`。
  2. 公开的 `file(spec)` 与私有 `targetFile(spec)` 是同一个函数。删除 `targetFile`，内部改调 `file`。
  3. 每次 `download` 新建一个 `HttpClient(OkHttp)`，没有复用 `core/s3` 的 `httpClient`。这是有意的：它需要 `callTimeout(0)` 以支持几 GB 的长下载。保留，不注入。
- **关键代码**：签名不变，只改 package。

```kotlin
package com.example.looma.core.localmodel

internal data class ModelFileSpec(val fileName: String, val bytes: Long, val sha256: String, val url: String)

internal class ModelFileDownloader(private val directory: File) {
    fun exists(spec: ModelFileSpec): Boolean
    fun partialProgress(spec: ModelFileSpec): Int
    fun file(spec: ModelFileSpec): File
    suspend fun open(spec: ModelFileSpec): File?
    suspend fun delete(spec: ModelFileSpec)
    suspend fun download(spec: ModelFileSpec, onProgress: suspend (Int) -> Unit)
}
```

### data/assistant/AnswerModel.kt → feature/agent/models/AnswerModel.kt

- **来源 -> 目标**：`feature/agent/models/AnswerModel.kt`。并入原 `AskViewModel.kt` 第 717-749 行的 `normalizeChoice`、`keptChoice`、`restoredChoice`，以及 `ThinkingCapabilities.clampEffort`。
- **用途**：模型子区域的领域类型。`AnswerModel` 描述一个可选的问答模型（来源、支持的思考强度、可用性、混合策略）。`ModelChoice` 是用户的选择（模型 + 强度 + 策略）。`LlmBackendProvider` 是三类来源（Firebase 混合、本地 LiteRT-LM、API）的共同接口，`AnswerModels` 把它们合并成一个列表并按模型找到后端。
- **依赖**：`data.assistant.runtime.LlmRuntimeBackend`。
- **使用方**：`LoomaApp.kt:113`；`feature/ask/AskViewModel.kt`、`AskScreen.kt`、`components/AskComposer.kt`、`AskModelSheet.kt`、`AskLabels.kt`；`data/settings/SettingsRepository.kt:4`（`ModelChoice`）；本区域的 `ApiModelProvider`、`FirebaseHybridModelProvider`、`LocalGenerator`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. `LlmBackendProvider` 改名 `ModelProvider`。它提供的是"模型及其后端"，名字里的 Backend 和 `LlmRuntimeBackend` 重复。
  2. `AnswerModels.models` 是 `Flow`，另有 `installed()` 读各 provider 的 `.value` 拼出同步快照。两者是同一状态的两个入口。改为一个 `StateFlow`（构造时传 module 的 `scope`），`installed()` 删除，调用方读 `models.value`。`providers.isEmpty()` 分支删除，列表在 `AgentModule` 里固定为 3 个。
  3. 选择解析（`restoredChoice` 等）目前私有在 `AskViewModel` 里。`ModelSettings` 页的默认模型和 Ask 页用的是同一条存储（见 `ModelChoiceStore`），解析规则应在模型子区域。移来后 Ask 和模型设置共用。`ThinkingCapabilities.clampEffort` 只被这段逻辑用，改为 `AnswerModel` 的扩展函数一起移来。
  4. 与 runtime 的包循环：`AnswerModel.kt` 用 `runtime.LlmRuntimeBackend`，而 `runtime.LlmGenerateRequest` 用本文件的 `ThinkingEffort`。改法：`ThinkingEffort` 移到 `feature/agent/llm/`（与 `LlmRuntimeBackend` 同包），models 和 runtime 都只向 `llm` 依赖。见“对外契约”第 3 条。
- **关键代码**：

```kotlin
package com.example.looma.feature.agent.models

internal enum class ModelSource { Hybrid, Local, Api }
internal enum class HybridStrategy { Auto, OnDevice, Cloud }
internal sealed interface GeneratorAvailability { /* 不变 */ }
internal data class AnswerModel( /* 字段不变 */ )
internal data class ModelChoice(val model: AnswerModel, val effort: ThinkingEffort, val strategy: HybridStrategy? = model.defaultStrategy)

internal fun AnswerModel.clampEffort(effort: ThinkingEffort?): ThinkingEffort
internal fun AnswerModel.choose(effort: ThinkingEffort?, strategy: HybridStrategy?, keepUnsupportedStrategy: Boolean = false): ModelChoice
internal fun List<AnswerModel>.restore(stored: StoredModelChoice): ModelChoice?
internal fun List<AnswerModel>.keep(previous: ModelChoice?): ModelChoice?

internal interface ModelProvider {
    val models: StateFlow<List<AnswerModel>>
    fun refresh() {}
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit> = Result.success(Unit)
}

internal class AnswerModels(private val providers: List<ModelProvider>, scope: CoroutineScope) {
    val models: StateFlow<List<AnswerModel>> =
        combine(providers.map { it.models }) { lists -> lists.flatMap { it } }
            .stateIn(scope, SharingStarted.Eagerly, providers.flatMap { it.models.value })
    fun refresh()
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit>
}
```

### data/assistant/ThinkingCapabilities.kt → feature/agent/models/ThinkingCapabilities.kt

- **来源 -> 目标**：`feature/agent/models/ThinkingCapabilities.kt`。`clampEffort` 移出（见上）。
- **用途**：按 provider 和模型 id 的前缀判断一个 API 模型是否支持思考，并把 `ThinkingEffort` 翻译成 Gemini 的 thinking level 或 OpenAI 的 `reasoning_effort`。
- **依赖**：`AnswerModel`、`ThinkingEffort`、`ApiProvider`。
- **使用方**：`api/ApiModelProvider.kt`、`api/ApiProtocol.kt:200/202/701/702`、`firebase/FirebaseCloudBackend.kt:107`、`feature/ask/AskViewModel.kt:724`（`clampEffort`）。
- **是否有必要存在**：有。三个文件共用的规则表。
- **问题与改法**：`clampEffort` 移走后，剩下的函数都依赖 `ApiProvider`，`import` 改到 `models.api.ApiProvider`。其余原样迁移。

### data/assistant/ModelCatalog.kt → 拆分

- **来源 -> 目标**：拆分到三处，文件名 `ModelCatalog` 删除（它和 `GenerationModelCatalog` 撞名，内容也不是目录）：
  - `ApiProvider`、`ConnectionStatus`、`ApiModel`、`ApiConnection`、`apiModelId` → `models/api/ApiConnection.kt`。
  - `LocalModelState`、`LocalModelEntry` → `models/local/LocalModelRepository.kt` 顶部（只有它产生这两个类型）。
  - `ModelSettingsRepository` 接口删除。`LoomaModelSettingsRepository` 的连接部分拆到新文件 `models/api/ApiConnectionRepository.kt`，本地模型与默认模型部分留在 `models/ModelSettingsRepository.kt`。`LocalImport` 随后者。
- **用途**：原文件同时装着 API 连接的数据类型、本地模型列表的 UI 类型，以及模型设置页背后的仓库（缓存连接、测试连接、拉取模型列表、下载/删除/导入本地模型、默认模型）。
- **依赖**：`api.ApiConnectionStore`、`api.KtorApiClient`、`firebase.FirebaseHybridModelProvider`、`local.LocalModelRepository`、`LocalGenerator`。
- **使用方**：`LoomaApp.kt:100-110`；`feature/models/*`（全部 7 个）；`api/ApiConnectionStore.kt`、`ApiModelProvider.kt`、`ApiProtocol.kt`、`KtorApiClient.kt`、`local/LocalModelRepository.kt`；`ThinkingCapabilities.kt`。
- **是否有必要存在**：接口 `ModelSettingsRepository` 没有：只有一个实现，测试已删，第 8 条要求删除。实现拆分后两个类都增加行为，保留。
- **问题与改法**：
  1. **连接列表有两个真相来源**。`mutableConnections` 在 `init` 里异步从 DataStore 读一次（第 123 行），之后内存是真相，写入时另起协程持久化（第 211 行）。两个问题：
     - 加载完成前 `connections.value` 是空列表。`ApiConnectionEditViewModel` 第 33 行同步读 `.value` 找连接，找不到就当成新建草稿。进程被杀后 Nav3 直接恢复到 `ApiConnectionEdit` 页时会触发：用户看到空表单，保存会多出一条连接。
     - `persistConnections` 和 `testConnection`/`fetchModels` 各自 `launch` 写 DataStore，彼此没有顺序，旧快照可能晚于新快照写入。
     改法：`ApiConnectionRepository.connections` 的类型改为 `StateFlow<List<ApiConnection>?>`，`null` 表示未加载。内存仍是真相（`Checking` 状态是瞬时的，不落盘），所有持久化在一把 `Mutex` 里写"锁内读到的最新快照"，后写的一定是新的。编辑页等到非 `null` 后再填表单（见 `ApiConnectionEditViewModel`）。
  2. **`testConnection(id)`/`fetchModels(id)` 依赖前一行 `saveConnection` 已同步更新内存**（`ApiConnectionEditViewModel.test()`）。改为直接传 `ApiConnection`：`test(connection)` 先保存再测试，同一个协程内完成，顺序显式。
  3. **未捕获异常会让应用崩溃**。`scope` 是 `SupervisorJob() + Dispatchers.Main.immediate`，没有 `CoroutineExceptionHandler`。`ApiConnectionStore.saveConnections` 在 Keystore 失败时抛 `IOException`（`S3CredentialCipher.encryptText`），`local.delete` 可能抛 `IOException`，都会在 `launch` 里未捕获。改法：仓库不再自建 scope，用 `AgentModule` 传入的 `scope`（`SupervisorJob() + Dispatchers.Default` 加一个记日志的 `CoroutineExceptionHandler`）。持久化失败时保留内存状态，记日志。
  4. **`clearMissingDefault`（第 223 行）和 `deleteLocal` 里的清空默认值是多余写入**。默认 id 找不到对应模型时，Ask 的 `restore` 回落到第一个模型，模型设置页也没有选中项，和清空后的表现相同。删除这两处写入，默认值只在用户选择时写。代价：用户删掉默认模型后又重新下载同一个，它会再次成为默认。
  5. **默认模型来自全局设置**：`defaultModel = settingsRepository.settings.map { it.askModelId }`、`saveDefaultModel = settingsRepository::setAskModelId`（`LoomaApp.kt:106-107`）。改为 agent 自己的 `ModelChoiceStore`。
  6. `firebaseModelId` 由 `firebaseConfigured` 推出，和 provider 重复判断。改为 `AgentModule` 计算一次后传给 `ModelSettingsViewModel`。
- **关键代码**：

```kotlin
package com.example.looma.feature.agent.models.api

internal enum class ApiProvider(val defaultBaseUrl: String) { OpenAiCompatible(".."), Anthropic(".."), Gemini(".."), Custom("") }
internal sealed interface ConnectionStatus { Unchecked; Checking; Ok; Failed }
internal data class ApiModel(val id: String, val enabled: Boolean)
internal data class ApiConnection( /* 字段与 draft() 不变 */ )
internal fun apiModelId(connectionId: String, modelId: String): String = "api:$connectionId:$modelId"
```

```kotlin
package com.example.looma.feature.agent.models.api

internal class ApiConnectionRepository(
    private val store: ApiConnectionStore,
    private val client: KtorApiClient,
    private val scope: CoroutineScope,
) {
    val connections: StateFlow<List<ApiConnection>?>
    fun save(connection: ApiConnection)
    fun delete(id: String)
    fun test(connection: ApiConnection)
    fun fetchModels(connection: ApiConnection)
}
```

```kotlin
package com.example.looma.feature.agent.models

internal enum class LocalImport { Idle, Running, Failed }

internal class ModelSettingsRepository(
    private val local: LocalModelRepository,
    private val generator: LocalGenerator,
    private val choices: ModelChoiceStore,
    private val scope: CoroutineScope,
) {
    val localModels: StateFlow<List<LocalModelEntry>>
    val localImport: StateFlow<LocalImport>
    val defaultModelId: Flow<String?>
    fun download(id: String)
    fun cancelDownload(id: String)
    fun deleteLocal(id: String)
    fun importLocal(uri: Uri)
    fun setDefault(modelId: String)
}
```

`ModelSettingsRepository` 保留的理由：导入要在页面关闭后继续（`viewModelScope` 会取消它），删除前要先让 `LocalGenerator` 释放引擎，导入成功且没有默认值时把导入的模型设为默认（第 150 行）。这些是跨 `LocalModelRepository`、`LocalGenerator`、`ModelChoiceStore` 的行为。

### 新增 feature/agent/models/ModelChoiceStore.kt

- **来源 -> 目标**：新增。取代 `data/settings/SettingsRepository.kt:120-136`（`setAskModel`、`setAskModelId`）和 `SettingsPreferences.kt` 的 `KEY_ASK_MODEL`/`KEY_ASK_EFFORT`/`KEY_ASK_STRATEGY`。
- **用途**：保存问答模型的选择：模型 id、思考强度、混合策略。Ask 页每次选择时写入；模型设置页"默认模型"写同一个 id。两页本来就共用这条记录（`main` 里 `askModelId` 就是默认模型）。
- **依赖**：`ModelChoice`、`ThinkingEffort`、`HybridStrategy`。
- **使用方**（迁移后）：`ModelSettingsRepository`、Ask 的 ViewModel。
- **是否有必要存在**：有。架构规则 第 6 条：谁读配置谁拥有它。
- **问题与改法**：
  1. DataStore 文件名用 settings 章节已定的 `looma_agent_prefs`（`第 18 步` 第 37 和 86 行）。key 名沿用 `key_ask_model`、`key_ask_effort`、`key_ask_strategy`。不做迁移，旧值随全局设置文件一起作废。
  2. 存储层直接存枚举名，读出时解析成 `ThinkingEffort?`/`HybridStrategy?`，调用方不再拿字符串（`main` 里 `AskViewModel` 自己 `entries.firstOrNull { it.name == .. }`）。
  3. `looma_agent_prefs` 若 Ask 章节也要放别的 key，`preferencesDataStore(name = "looma_agent_prefs")` 委托在整个应用里只能声明一次，否则运行时报"多个 DataStore 指向同一文件"。两章需约定由本文件持有委托，或合成一个 `AgentPreferences`。
  4. `setDefault(id)` 保持 `main` 语义：保留当前强度，清空策略。
- **关键代码**：

```kotlin
package com.example.looma.feature.agent.models

internal data class StoredModelChoice(
    val modelId: String? = null,
    val effort: ThinkingEffort? = null,
    val strategy: HybridStrategy? = null,
)

internal class ModelChoiceStore(context: Context) {
    val stored: Flow<StoredModelChoice>
    suspend fun save(choice: ModelChoice)
    suspend fun setDefault(modelId: String)
}
```

### data/assistant/local/GenerationModelCatalog.kt → feature/agent/models/local/GenerationModelCatalog.kt

- **来源 -> 目标**：`models/local/GenerationModelCatalog.kt`。
- **用途**：从 `assets/models/generation.json` 读可下载的 LiteRT-LM 模型清单（URL、SHA-256、大小、最低内存、是否支持思考、多语言描述），并按设备总内存判断是否推荐。
- **依赖**：`data.inference.ModelFileSpec`。
- **使用方**：`local/LocalModelRepository.kt`；`local/GenerationModelDownloadWorker.kt`（经 `repository.catalog`）。
- **是否有必要存在**：有。它给 asset 清单这个概念命名，两处使用。
- **问题与改法**：无，原样迁移，只改 package/import（`ModelFileSpec` 改 `core.localmodel`）。

### data/assistant/local/LocalModelRepository.kt → feature/agent/models/local/LocalModelRepository.kt

- **来源 -> 目标**：`models/local/LocalModelRepository.kt`。`LocalModelState`、`LocalModelEntry` 移入本文件。
- **用途**：管理 `noBackupFilesDir/generation/` 下的本地生成模型：目录模型（WorkManager 下载）和一个用户导入的 `imported.litertlm`。`entries` 给设置页（含下载进度），`installed` 给 `LocalGenerator`（只含已就绪文件）。
- **依赖**：`data.assistant.LocalModelEntry`/`LocalModelState`、`data.inference.ModelFileDownloader`、**`data.search.selectWorkInfo`**。
- **使用方**：`LoomaApp.kt:91`（`internal val localModelRepository`，供 Worker 取用）；`LocalGenerator`；`LoomaModelSettingsRepository`；`GenerationModelDownloadWorker.kt:33`；`feature/models/ModelComponents.kt:52`（`IMPORTED_MODEL_ID`）。
- **是否有必要存在**：有。
- **问题与改法**：
  1. **反向依赖**：第 15 行 import `data.search.selectWorkInfo`，agent 依赖 search 的内部函数。改法：内联。这里的 unique work 用 `ExistingWorkPolicy.KEEP`，同名下至多一个未结束的任务，`selectWorkInfo` 对 FAILED/CANCELLED 的优先级在本处不改变结果（`currentEntries` 先检查文件是否存在）。写成 `infos.firstOrNull { !it.state.isFinished } ?: infos.lastOrNull()`。
  2. 第 52-56 行把旧的 `answer-model.litertlm` 搬到新位置，是数据迁移。按 架构规则 第 7 条删除，连同 `LEGACY_FILE_NAME`。
  3. `installed` 由 `entries.map { currentInstalled() }` 再扫一遍文件系统。可以直接从 `entries` 里 `state == Ready` 的项派生（id 去掉 `local:` 前缀查 `catalog.spec`）。属于可选简化，行为相同。
- **关键代码**：签名不变。

### data/assistant/local/GenerationModelDownloadWorker.kt → feature/agent/models/local/GenerationModelDownloadWorker.kt

- **来源 -> 目标**：`models/local/GenerationModelDownloadWorker.kt`。类名不变（WorkManager 按类名反射创建，改名会让已入队任务失效，但个人开发阶段可以接受，这里不改只是没必要）。
- **用途**：前台 Worker，下载一个目录模型，发带进度和取消按钮的通知，网络错误重试两次。
- **依赖**：**`LoomaApp`**、**`MainActivity`**、`R`。
- **使用方**：`LocalModelRepository.download`（入队）。
- **是否有必要存在**：有。
- **问题与改法**：
  1. **反向依赖**：第 33 行 `(applicationContext as LoomaApp).localModelRepository`。改为 `(applicationContext as AgentModule.Host).agent.localModelRepository`，与 `第 19 步` 的 Host 方案一致。
  2. **反向依赖**：第 75 行 `Intent(context, MainActivity::class.java)`。改为 `context.packageManager.getLaunchIntentForPackage(context.packageName)` 再加原来的三个 flag。语义相同：打开应用主入口。
  3. 第 87 行取消按钮用了 search 的字符串 `R.string.semantic_work_cancel`。资源在同一 `:app` 模块，编译不受影响。若 search 章节改名该字符串，这里会断。建议在 `values/strings.xml` 和 `values-zh/strings.xml` 把它改名为共享的 `work_cancel`（共享文件变更，单独说明）。
- **关键代码**：无签名变化。

### data/assistant/LocalGenerator.kt → feature/agent/models/local/LocalGenerator.kt

- **来源 -> 目标**：`models/local/LocalGenerator.kt`。
- **用途**：本地 LiteRT-LM 的 `ModelProvider`。把已安装文件映射成 `AnswerModel`，按需创建 `Engine`（先试 GPU，失败记入 SharedPreferences 后用 CPU），缓存一次对话以便多轮只发送增量消息，流式输出文本、思考和工具调用。也负责导入外部 `.litertlm` 文件（复制后在 CPU 上试初始化验证）。所有引擎操作都在 `LocalModelSession.use(Generation)` 里进行。
- **依赖**：`local.InstalledLocalModel`/`LocalModelRepository`；`runtime.ContextLimits`、`InferenceOrigin`、`InferenceTrace`、`LlmError`、`LlmEvent`、`LlmFinishReason`、`LlmGenerateRequest`、`LlmMessage`、`LlmRole`、`LlmRuntimeBackend`、`LlmToolCall`、`ThinkingStreamParser`；`tools.ToolSpec`；`data.inference.LocalModelSession`。
- **使用方**：`LoomaApp.kt:97/104/115`；`LoomaModelSettingsRepository`（`import`、`releaseIfUsing`）。
- **是否有必要存在**：有。
- **问题与改法**：
  1. `scope` 默认值自建 `CoroutineScope`，改为必传，用 module 的 scope。
  2. `LocalModelSession` import 改 `core.localmodel`。runtime 和 tools 的类型改 import `feature.agent.llm`（随 runtime 章节）。
  3. SharedPreferences 文件 `local_generation` 只存 GPU 失败标记，在 IO 线程的引擎初始化里同步读。它属于 agent 自己，保留，不并进 DataStore。
  4. 其余原样迁移。

### data/assistant/api/ApiProtocol.kt → feature/agent/models/api/ApiProtocol.kt

- **来源 -> 目标**：`models/api/ApiProtocol.kt`。
- **用途**：三种 HTTP 协议（OpenAI 兼容、Anthropic、Gemini）的请求构造与 SSE 事件解析，包括工具调用、思考块和思考强度参数。`ApiProvider.protocol()` 选择实现。
- **依赖**：`ApiConnection`、`ApiProvider`、`GeminiThinking`、`ThinkingCapabilities`、`ThinkingEffort`；`runtime.LlmFinishReason`、`LlmError`、`LlmMessage`、`LlmReasoningBlock`、`LlmRole`、`LlmToolCall`；`tools.ToolSpec`。
- **使用方**：`api/KtorApiClient.kt`。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。875 行三个协议同文件，可按协议拆成三个文件，非必须。

### data/assistant/api/KtorApiClient.kt → feature/agent/models/api/KtorApiClient.kt

- **来源 -> 目标**：`models/api/KtorApiClient.kt`。
- **用途**：用共享的 Ktor `HttpClient` 执行 `ApiProtocol` 构造的请求。`listModels` 拉模型 id 列表；`stream` 逐行读 SSE，累积分片的工具调用和思考签名，转成 `LlmEvent`。网络异常映射为 `LlmError.Offline`，401/403/429 分别映射。
- **依赖**：`ApiConnection`、`ThinkingEffort`；`runtime.LlmFinishReason`、`LlmError`、`LlmEvent`、`LlmException`、`LlmMessage`、`LlmReasoningBlock`、`LlmToolCall`、`ThinkingStreamParser`；`tools.ToolSpec`。
- **使用方**：`LoomaApp.kt:99`；`LoomaModelSettingsRepository`（`testConnection`、`listModels`）；`ApiRuntimeBackend`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. `testConnection` 只是 `listModels(connection).map { }`，按第 8 条删除，`ApiConnectionRepository.test` 直接调 `listModels`。
  2. `stream` 和 `execute` 末尾的 `catch (IOException)` 与 `catch (Exception)` 映射到同一个结果，删掉 `IOException` 分支。
- **关键代码**：

```kotlin
internal class KtorApiClient(private val httpClient: HttpClient) {
    suspend fun listModels(connection: ApiConnection): Result<List<String>>
    fun stream(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        responseMimeType: String? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): Flow<LlmEvent>
}
```

### data/assistant/api/ApiConnectionStore.kt → feature/agent/models/api/ApiConnectionStore.kt

- **来源 -> 目标**：`models/api/ApiConnectionStore.kt`。
- **用途**：把 API 连接列表（名称、协议、地址、状态、模型开关）存成 JSON 写进 DataStore `looma_api_connections`；所有连接的 API key 合成一个 JSON 对象，加密后存另一个 key。
- **依赖**：`ApiConnection`、`ApiModel`、`ApiProvider`、`ConnectionStatus`；**`data.settings.S3CredentialCipher`**（第 14、57、60、136 行）。
- **使用方**：`LoomaApp.kt:98`；`LoomaModelSettingsRepository`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. **反向依赖**：用 settings 的 `S3CredentialCipher`。改为构造参数注入 `core.security.CredentialCipher`。密钥别名 `looma_api_keys_v1` 从 `S3CredentialCipher.API_KEYS_ALIAS` 移成本文件的私有常量，别名归使用方所有。别名值不变，已有密文仍能解开。
  2. DataStore 文件名 `looma_api_connections` 保持不变，已有连接不丢。它和 `looma_agent_prefs` 是 agent 的两个 DataStore 文件，架构规则 第 6 条允许。
  3. 解密失败时 `decodeApiKeys` 返回空表，下一次保存会删除密文 key，所有 API key 永久丢失。这是 Keystore 密钥失效时的既有行为，密文本来就解不开，不改。
- **关键代码**（`CredentialCipher` 的方法名按 core/security 章节定稿替换）：

```kotlin
internal class ApiConnectionStore(context: Context, private val cipher: CredentialCipher) {
    val connections: Flow<List<ApiConnection>>
    suspend fun saveConnections(connections: List<ApiConnection>)

    private companion object {
        const val KEY_ALIAS = "looma_api_keys_v1"
    }
}
```

### data/assistant/api/ApiModelProvider.kt → feature/agent/models/api/ApiModelProvider.kt

- **来源 -> 目标**：`models/api/ApiModelProvider.kt`，`ApiRuntimeBackend` 同文件。
- **用途**：API 来源的 `ModelProvider`。把每个连接里启用的模型映射成 `AnswerModel`（连接失败时标为不可用），按 id 找到连接后创建 `ApiRuntimeBackend`。后者把 `LlmGenerateRequest` 交给 `KtorApiClient.stream`，`stop()` 取消当前流。
- **依赖**：`AnswerModel`、`ApiConnection`、`ConnectionStatus`、`GeneratorAvailability`、`LlmBackendProvider`、`ModelSource`、`ThinkingCapabilities`、`ThinkingEffort`、`apiModelId`；`runtime.*`。
- **使用方**：`LoomaApp.kt:111/115`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. 构造参数原是 `modelSettingsRepository.connections`（`LoomaApp.kt:111`），模型提供方依赖设置页仓库。改为 `ApiConnectionRepository.connections`，类型变为 `StateFlow<List<ApiConnection>?>`，内部 `orEmpty()`。
  2. `scope` 默认值删除，用 module 的 scope。

### FirebaseAppCheckProvider.kt（debug 与 release 两个 source set）

- **来源 -> 目标**：
  - `app/src/debug/java/com/example/looma/data/assistant/firebase/FirebaseAppCheckProvider.kt` → `app/src/debug/java/com/example/looma/feature/agent/models/firebase/FirebaseAppCheckProvider.kt`
  - `app/src/release/java/com/example/looma/data/assistant/firebase/FirebaseAppCheckProvider.kt` → `app/src/release/java/com/example/looma/feature/agent/models/firebase/FirebaseAppCheckProvider.kt`
- **用途**：同名函数 `createAppCheckProviderFactory()` 在两个 source set 各有一份。debug 返回 `DebugAppCheckProviderFactory`，release 返回 `PlayIntegrityAppCheckProviderFactory`。依赖也按构建类型区分（`debugImplementation(libs.firebase.appcheck.debug)`、`releaseImplementation(libs.firebase.appcheck.playintegrity)`、`"devReleaseImplementation"(libs.firebase.appcheck.debug)`）。
- **依赖**：无项目内 import。
- **使用方**：`firebase/FirebaseBootstrap.kt`。
- **是否有必要存在**：有。这是按构建类型切换实现的唯一办法。
- **问题与改法**：
  1. 两个文件必须同时迁到新 package，否则 `FirebaseBootstrap` 找不到函数。
  2. **当前工作区已删除 debug 那份**（`git status` 显示 `D app/src/debug/.../FirebaseAppCheckProvider.kt`），只剩 release 那份且仍在旧 package。`app/build.gradle.kts` 让 `devRelease` 也编译 `src/debug/java`。所以恢复 Firebase 代码时，若不在 `src/debug/java` 下重建这个文件，`assembleDebug` 和 `assembleDevRelease` 都会因 `createAppCheckProviderFactory` 未解析而失败。release 那份也要移到新 package。
- **关键代码**：

```kotlin
package com.example.looma.feature.agent.models.firebase

internal fun createAppCheckProviderFactory(): AppCheckProviderFactory
```

### data/assistant/firebase/FirebaseBootstrap.kt → feature/agent/models/firebase/FirebaseBootstrap.kt

- **来源 -> 目标**：`models/firebase/FirebaseBootstrap.kt`。
- **用途**：初始化 `FirebaseApp`（没有 `google-services.json` 时返回 `false`），并安装 App Check 提供方。
- **依赖**：`createAppCheckProviderFactory`。
- **使用方**：`LoomaApp.onCreate`（第 64 行）。
- **是否有必要存在**：有。它把 source set 相关的一步和 Firebase 初始化绑在一起。`object` 只有一个函数，改为顶层函数 `initializeFirebase(context): Boolean`。
- **问题与改法**：调用点从 `LoomaApp.onCreate` 移到 `AgentModule` 的 `private val firebaseConfigured by lazy`（与 `第 19 步` 第 543 行一致）。App Check 必须在第一次调用 Firebase AI 之前安装。`firebaseConfigured` 只在构造 `FirebaseHybridModelProvider` 时读取，满足这个顺序。

### data/assistant/firebase/FirebaseErrors.kt、HybridRoutingPolicy.kt、NanoBackend.kt、FirebaseCloudBackend.kt

- **来源 -> 目标**：均移到 `models/firebase/`，文件名不变。
- **用途**：
  - `FirebaseErrors.kt`：把 Firebase AI 的异常和停止原因映射成 `LlmError`。
  - `HybridRoutingPolicy.kt`：混合问答在端侧 Gemini Nano 与云端之间的路由规则（是否在线、Nano 是否就绪、语言、问题长度），以及出错后的升级与降级判断。
  - `NanoBackend.kt`：只在端侧运行的 Firebase `GenerativeModel`，按 JSON schema 输出，忙时退避重试一次。
  - `FirebaseCloudBackend.kt`：云端 Gemini 的 `LlmRuntimeBackend`，支持工具和思考配置，按请求参数缓存最多 8 个 `GenerativeModel`。
- **依赖**：`runtime.*`、`tools.ToolSpec`、`GeminiThinking`、`ThinkingCapabilities`、`ThinkingEffort`。
- **使用方**：`FirebaseHybridModelProvider`；`data/assistant/hybrid/HybridAskOrchestrator.kt`（`HybridRoutingPolicy.decide/escalationFor/degradationFor/NANO_PROMPT_BUDGET_TOKENS`，`provider.cloud`，`provider.nano.answer`）。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。`HybridAskOrchestrator` 归 runtime 章节，它对这些类型的使用是 agent 内部依赖。

### data/assistant/firebase/FirebaseHybridModelProvider.kt → feature/agent/models/firebase/FirebaseHybridModelProvider.kt

- **来源 -> 目标**：`models/firebase/FirebaseHybridModelProvider.kt`。
- **用途**：Firebase 混合来源的 `ModelProvider`。只产出一个模型 `firebase-hybrid`。跟踪端侧 Nano 的状态（未知、不可用、可下载、下载中、就绪），`prepare` 时下载 Nano 并预热。持有 `cloud` 和 `nano` 两个后端给混合编排器用。
- **依赖**：`AnswerModel`、`GeneratorAvailability`、`HybridStrategy`、`LlmBackendProvider`、`ModelSource`、`ThinkingEffort`、`runtime.LlmRuntimeBackend`。
- **使用方**：`LoomaApp.kt:112/115/125`；`HybridAskOrchestrator.kt:32/46/61`；`LoomaModelSettingsRepository`（`MODEL_ID`）。
- **是否有必要存在**：有。
- **问题与改法**：`scope` 默认值删除，用 module 的 scope（Firebase 调用本身切 IO 的地方保持 `Dispatchers.IO`）。其余原样迁移。

### feature/models/ModelComponents.kt → feature/agent/models/ui/ModelComponents.kt

- **来源 -> 目标**：`models/ui/ModelComponents.kt`。
- **用途**：四个模型页共用的小件：`ApiProvider`/`ConnectionStatus` 的文案、导入模型的显示名、`ModelTopBar`、`ConnectionStatusBadge`/`ModelBadge`、`ModelTextField`（固定 label 位置、圆角、单行），以及预览数据 `ModelPreviewData`。
- **依赖**：`LocalModelRepository.IMPORTED_MODEL_ID`、`ApiConnection`、`ApiModel`、`ApiProvider`、`ConnectionStatus`、`LocalModelEntry`、`LocalModelState`；`ui.components.LoomaIcon`。
- **使用方**：`ApiConnectionEditScreen.kt`、`ApiConnectionsScreen.kt`、`LocalModelsScreen.kt`、`ModelSettingsScreen.kt`。
- **是否有必要存在**：有。每个函数都被至少两个页面使用，或固定了样式约束。
- **问题与改法**：`LoomaIcon(iconRes, contentDescription)` 改为 `Icon(painterResource(iconRes), contentDescription)`。其余只改 import。

### feature/models/ModelSettingsViewModel.kt → feature/agent/models/ui/ModelSettingsViewModel.kt

- **来源 -> 目标**：`models/ui/ModelSettingsViewModel.kt`。
- **用途**：模型设置总页、本地模型页、API 连接列表页的状态。三个页面各自创建一个实例（`第 19 步` 已按此写 entry）。
- **依赖**：`ApiConnection`、`LocalImport`、`LocalModelEntry`、`ModelSettingsRepository`。
- **使用方**：`navigation/LoomaNavGraph.kt:383/399/409`；`ModelSettingsScreen.kt`、`LocalModelsScreen.kt`、`ApiConnectionsScreen.kt`。
- **是否有必要存在**：有。
- **UDF 评估**：
  - 已符合：对外只有 `StateFlow<ModelSettingsUiState>`，由 `combine` 派生，`stateIn(WhileSubscribed(5_000))`，事件是方法调用，导航由 Route 回调完成。
  - 一个类服务三个页面。按页面拆成三个 ViewModel 时，`ApiConnectionsViewModel` 只转发 `connections`，第 8 条不允许。保留一个类，每页一个实例。
  - 缺少 `factory`，由 `LoomaNavGraph` 直接 `ModelSettingsViewModel(app.modelSettingsRepository)`。补伴生 `factory`。
  - 初始值读 `repository.firebaseModelId` 等多个 `.value`，改后 `defaultModelId` 来自 DataStore 的 `Flow`，初值 `null`。首帧默认模型单选可能空一帧。`main` 里仓库用 `stateIn(Eagerly)`，首次打开时同样有这一帧，可接受。
- **关键代码**：

```kotlin
internal class ModelSettingsViewModel(
    private val settings: ModelSettingsRepository,
    connections: ApiConnectionRepository,
    firebaseModelId: String?,
) : ViewModel() {
    val uiState: StateFlow<ModelSettingsUiState> = combine(
        settings.localModels,
        connections.connections,
        settings.defaultModelId,
        settings.localImport,
    ) { local, list, defaultId, import ->
        ModelSettingsUiState(local, list.orEmpty(), defaultId, import, firebaseModelId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelSettingsUiState(firebaseModelId = firebaseModelId))

    fun setDefault(modelId: String)
    fun download(id: String)
    fun cancelDownload(id: String)
    fun deleteLocal(id: String)
    fun importLocal(uri: Uri)

    companion object {
        fun factory(settings: ModelSettingsRepository, connections: ApiConnectionRepository, firebaseModelId: String?): ViewModelProvider.Factory =
            viewModelFactory { initializer { ModelSettingsViewModel(settings, connections, firebaseModelId) } }
    }
}
```

`ModelSettingsUiState` 字段不变。

### feature/models/ApiConnectionEditViewModel.kt → feature/agent/models/ui/ApiConnectionEditViewModel.kt

- **来源 -> 目标**：`models/ui/ApiConnectionEditViewModel.kt`。
- **用途**：新增或编辑一个 API 连接。名称、地址、密钥用 `TextFieldState`；协议、模型开关、连接状态在 `uiState`。可测试连接、拉取模型、复制、删除。
- **依赖**：`ApiConnection`、`ApiModel`、`ApiProvider`、`ConnectionStatus`、`ModelSettingsRepository`。
- **使用方**：`navigation/LoomaNavGraph.kt:424`；`ApiConnectionEditScreen.kt`。
- **是否有必要存在**：有。
- **UDF 评估与改法**：
  1. **加载竞态**（第 33 行）：构造时同步读 `repository.connections.value`。见 `ModelCatalog.kt` 第 1 条。改为在 `init` 里 `connections.filterNotNull().first()` 后再填三个 `TextFieldState`，`uiState` 加 `loaded`。`canSave()` 在未加载时返回 `false`。加载通常在一帧内完成，界面不变。
  2. **依赖同步副作用**：`test()`/`fetchModels()` 先 `saveConnection(draft())` 再按 id 操作。改为 `repository.test(draft())`/`repository.fetchModels(draft())`。
  3. `init` 里收集已存连接、合并本地开关的逻辑是派生状态的合理写法，保留。
  4. `duplicate` 返回新 id，Route 用 `onDuplicated(id)` 导航，符合 架构规则 第 4 条。`save` 同步写内存，新页面的 ViewModel 加载时能读到复制品。
  5. `TextFieldState` 放在 ViewModel 里，是 Compose 官方允许的做法，保留。
  6. 依赖从 `ModelSettingsRepository` 改为 `ApiConnectionRepository`。补伴生 `factory(repository, connectionId)`。
- **关键代码**：

```kotlin
@Immutable
internal data class ApiConnectionEditUiState(
    val loaded: Boolean = false,
    val saved: Boolean = false,
    val provider: ApiProvider = ApiProvider.OpenAiCompatible,
    val models: List<ApiModel> = emptyList(),
    val status: ConnectionStatus = ConnectionStatus.Unchecked,
)

internal class ApiConnectionEditViewModel(
    private val repository: ApiConnectionRepository,
    connectionId: String?,
) : ViewModel() {
    val name: TextFieldState
    val baseUrl: TextFieldState
    val apiKey: TextFieldState
    val uiState: StateFlow<ApiConnectionEditUiState>
    fun selectProvider(provider: ApiProvider)
    fun setModelEnabled(modelId: String, enabled: Boolean)
    fun canSave(): Boolean
    fun save()
    fun test()
    fun fetchModels()
    fun duplicate(copyName: String): String
    fun delete()

    companion object {
        fun factory(repository: ApiConnectionRepository, connectionId: String?): ViewModelProvider.Factory
    }
}
```

### feature/models 的四个 Screen

`ModelSettingsScreen.kt`、`LocalModelsScreen.kt`、`ApiConnectionsScreen.kt`、`ApiConnectionEditScreen.kt` → `feature/agent/models/ui/`。

- **用途**：
  - `ModelSettingsScreen`：两张来源卡片（本地、API，带数量摘要）和默认模型单选列表（Firebase 混合、已就绪本地模型、启用的 API 模型）。
  - `LocalModelsScreen`：本地模型列表，下载、取消、删除、导入文件、设为默认，顶部状态卡。
  - `ApiConnectionsScreen`：连接列表，点击进入编辑或新增。
  - `ApiConnectionEditScreen`：编辑表单、协议选择、模型开关列表、测试与拉取、复制与删除确认。
- **依赖**：本区域类型；`ui.components.FeatureAction`/`FeatureActionStyle`/`FeaturePage`/`FeatureProgress`/`FeatureStatus`/`FeatureStatusCard`/`FeatureStatusTone`/`LoomaIcon`/`PageMaxWidth`/`SectionHeader`/`SectionHeaderDefaults`/`pageMargin`；`ui.format.formatFileSize`；`ui.theme.LoomaTheme`/`TABULAR_FIGURES`。
- **使用方**：`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. `LoomaIcon` → `Icon(painterResource(..))`。`ui.components.*` → `core.ui.components.*`，`ui.format` → `core.ui.format`，`ui.theme` → `core.ui.theme`。`SectionHeader` 按 settings 章节放 `core/ui/components`。
  2. 是否把列表改用 `core/ui/components` 的 `SettingsRow`：不改。这些页面用 `SegmentedListItem` 加徽章和尾部操作，`SettingsRow` 没有这些位置，硬套会改外观。
  3. `ModelSettingsScreen` 第 138-178 行的 `defaultModelOptions` 在 Composable 里拼选项，其中 API 模型只在 `status == Ok` 时可选。它要用字符串资源，留在 UI 层是合理的，保留。
  4. 其余只改 import。

### 新增：AgentModule 的模型部分

`第 19 步` 第 573-582 行的 `AgentModule(...)` 构造参数缺 `credentials` 和 `scope`，本章需要两者。下面只列模型相关成员，Ask/runtime 的成员由另一章补。

```kotlin
class AgentModule(
    private val context: Context,
    /* vaults, notes, index, searcher, retriever：见 runtime 章节 */
    httpClient: HttpClient,
    localModels: LocalModelSession,
    credentials: CredentialCipher,
    scope: CoroutineScope,
) {
    interface Host { val agent: AgentModule }

    private val firebaseConfigured by lazy { initializeFirebase(context) }
    internal val localModelRepository by lazy { LocalModelRepository(context, scope) }
    private val localGenerator by lazy { LocalGenerator(context, localModels, localModelRepository, scope) }
    private val apiClient by lazy { KtorApiClient(httpClient) }
    private val apiConnections by lazy { ApiConnectionRepository(ApiConnectionStore(context, credentials), apiClient, scope) }
    internal val firebaseModels by lazy { FirebaseHybridModelProvider(firebaseConfigured, scope) }
    internal val modelChoices by lazy { ModelChoiceStore(context) }
    internal val answerModels by lazy {
        AnswerModels(listOf(firebaseModels, localGenerator, ApiModelProvider(apiConnections.connections, apiClient, scope)), scope)
    }
    private val modelSettings by lazy { ModelSettingsRepository(localModelRepository, localGenerator, modelChoices, scope) }

    val modelSettingsViewModelFactory: ViewModelProvider.Factory
        get() = ModelSettingsViewModel.factory(
            modelSettings,
            apiConnections,
            FirebaseHybridModelProvider.MODEL_ID.takeIf { firebaseConfigured },
        )

    fun apiConnectionEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory =
        ApiConnectionEditViewModel.factory(apiConnections, connectionId)
}
```

`LoomaApp` 里传 `credentials = credentials, scope = appScope`。`appScope` 需要一个记日志的 `CoroutineExceptionHandler`（见 `ModelCatalog.kt` 第 3 条），或 `AgentModule` 内部用 `appScope + handler`。

### 对外契约

1. **对 agent 以外：没有 api 包。** 我在 `main` 里检查了所有可能需要生成模型的地方：
   - `feature/note/components/WeaveAction.kt` 只 import `data.assistant.Connection`、`Evidence`、`EvidenceMatchSource`、`VaultEvidence`、`WeaveSemanticStatus`、`WeaveSuggestions`、`addition`，都是检索类型。`VaultEvidence.kt` 只依赖 search、note、index、vault，不调用任何生成模型。
   - `data/search/` 下没有一处 import `LlmRuntimeBackend`、`AnswerModel` 或 `LocalGenerator`。
   - 结论：生成模型只有 agent 内部用。agent 对外只暴露 `AgentModule` 成员（ViewModel factory、`Host`），不建 `feature/agent/api`。
2. **对 agent 内部（Ask 页、runtime、混合编排器）**：

```kotlin
// feature/agent/models
internal class AnswerModels {
    val models: StateFlow<List<AnswerModel>>
    fun refresh()
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit>
}
internal data class AnswerModel(..)
internal data class ModelChoice(val model: AnswerModel, val effort: ThinkingEffort, val strategy: HybridStrategy?)
internal enum class ModelSource { Hybrid, Local, Api }
internal enum class HybridStrategy { Auto, OnDevice, Cloud }
internal sealed interface GeneratorAvailability
internal fun List<AnswerModel>.restore(stored: StoredModelChoice): ModelChoice?
internal fun List<AnswerModel>.keep(previous: ModelChoice?): ModelChoice?
internal fun AnswerModel.choose(effort: ThinkingEffort?, strategy: HybridStrategy?, keepUnsupportedStrategy: Boolean = false): ModelChoice

internal class ModelChoiceStore {
    val stored: Flow<StoredModelChoice>
    suspend fun save(choice: ModelChoice)
}

// feature/agent/models/firebase（给 HybridAskOrchestrator）
internal class FirebaseHybridModelProvider {
    val cloud: FirebaseCloudBackend
    val nano: NanoBackend
    suspend fun isNanoReady(): Boolean
}
internal object HybridRoutingPolicy { fun decide(signals: RouteSignals): RouteDecision; fun escalationFor(error: LlmError): RouteReason?; fun degradationFor(error: LlmError): RouteReason?; const val NANO_PROMPT_BUDGET_TOKENS: Int }
```

   Ask 的 ViewModel 用 `ModelChoiceStore` 取代 `AskModelSettings` 接口和对 `SettingsRepository`/`AppSettings` 的依赖（`AskViewModel.kt:122-125/155-161/193-210`）。它的 `models.installed()` 改读 `models.value`。

3. **消费 agent 内部 `llm` 契约（由 runtime 章节落地）**：`LlmRuntimeBackend`、`LlmGenerateRequest`、`LlmEvent`、`LlmMessage`、`LlmRole`、`LlmToolCall`、`LlmReasoningBlock`、`LlmFinishReason`、`LlmError`、`LlmException`、`ContextLimits`、`InferenceOrigin`、`InferenceTrace`、`RouteReason`、`ThinkingStreamParser`、`ToolSpec`，以及从本区域移过去的 `ThinkingEffort`。建议它们放 `feature/agent/llm/`，不依赖 models、tools、runtime 的其他代码。这样 models 与 runtime 不再互相 import。`ToolSpec` 目前在 `tools/`，但 `LlmGenerateRequest.tools` 和三个后端都用它，它是纯数据，应随契约移到 `llm`。
4. **消费 core**：`core.localmodel.LocalModelSession`/`LocalModelBusyException`/`ModelFileDownloader`/`ModelFileSpec`；`core.security.CredentialCipher`；`core.ui.components.*`、`core.ui.format.formatFileSize`、`core.ui.theme.*`。
5. **core/localmodel 对 search 的契约**：`LocalModelSession`（Embedding 侧的 `use`、`release`）、`LocalModelBusyException`、`ModelFileDownloader`、`ModelFileSpec`。search 的 `EmbeddingModelSpec` typealias 改指向 `core.localmodel.ModelFileSpec`。
6. **对 settings**：设置总页的"模型"一行。`第 18 步` 第 419 行定为回调 `onModelsClick` + 静态文案，`第 19 步` 第 682 和 706 行又写了 `AgentModule.SettingsRow` slot。这一行没有动态内容，按第 8 条不需要 slot。建议沿用 90 章的回调方案，删除 95 章的 `SettingsRow`。

### 反向依赖与可行性

`main` 里本区域违反目标方向的 import：

| 文件 | 被 import 的符号 | 打破办法 |
|---|---|---|
| `data/assistant/api/ApiConnectionStore.kt:14` | `data.settings.S3CredentialCipher`（`encryptText`、`decryptText`、`API_KEYS_ALIAS`） | 注入 `core.security.CredentialCipher`，别名常量移进本文件 |
| `data/assistant/local/LocalModelRepository.kt:15` | `data.search.selectWorkInfo` | 内联一行 `firstOrNull { !it.state.isFinished } ?: lastOrNull()` |
| `data/assistant/local/GenerationModelDownloadWorker.kt:18` | `LoomaApp` | `AgentModule.Host` |
| `data/assistant/local/GenerationModelDownloadWorker.kt:19` | `MainActivity` | `packageManager.getLaunchIntentForPackage(packageName)` |
| `data/assistant/local/GenerationModelDownloadWorker.kt:87` | 资源 `R.string.semantic_work_cancel`（search 的字符串） | 改名共享 `work_cancel`（共享文件变更） |
| `feature/models/*.kt`（4 个 Screen + `ModelComponents.kt`） | `ui.components.LoomaIcon` | `Icon(painterResource(..))` |
| `data/settings/SettingsRepository.kt:4-5` → 本区域 | `data.assistant.ModelChoice`、`ThinkingEffort` | settings 不再存模型选择，改 `ModelChoiceStore`（settings 章节删除） |
| `LoomaApp.kt:106-107` | 把 `settingsRepository` 的 `askModelId`/`setAskModelId` 接进模型仓库 | 同上 |
| `AnswerModel.kt:3` ↔ `runtime/LlmRuntimeBackend.kt:3` | `runtime.LlmRuntimeBackend` 与 `data.assistant.ThinkingEffort` 互相引用 | 都移到 `feature/agent/llm/`（agent 内部循环，不违反规则，但要和 runtime 章节一起改） |

以下 import 在迁移后方向合法，不需要改设计：`data/search/EmbeddingModelFile.kt` → `ModelFileDownloader`/`ModelFileSpec`（search → core）；`data/search/SemanticSearchRepository.kt` → `LocalModelSession`（search → core）；`data/assistant/tools/SemanticSearchTool.kt` → `LocalModelBusyException`（agent → core）。`LocalModelSession.kt` 和 `ModelFileDownloader.kt` 本身没有项目内 import。

没有无法打破的反向依赖。需要其他章节配合、否则会出 bug 或编译失败的点：

1. **debug 的 `FirebaseAppCheckProvider.kt` 在工作区已删除。** `devRelease` 也编译 `src/debug/java`。恢复 Firebase 代码时必须在 `app/src/debug/java/com/example/looma/feature/agent/models/firebase/` 重建它，否则 debug 和 devRelease 编译失败。不是设计阻碍，是必做项。
2. **`SemanticSearchRepository` 的 `LocalModelSession()` 默认值必须删除**（search 章节）。否则 search 可能在某个构造点拿到独立实例，两个模型的互斥失效，低内存设备上会同时加载两个模型。
3. **`AgentModule` 构造参数要补 `credentials` 和 `scope`**（`第 19 步` 第 573 行）。
4. **`looma_agent_prefs` 的 DataStore 委托只能声明一次。** 本章和 Ask/runtime 章节若都往里写，需共用一个声明。
5. **`core/security` 的 `CredentialCipher` 签名未定。** 本章假设它有"按别名加密字符串、按别名解密、密钥失效时可替换"的能力，与 `S3CredentialCipher.encryptText/decryptText` 等价。别名值 `looma_api_keys_v1` 不变才能读出已有密钥。

### 验证

1. `.\gradlew.bat :app:assembleDebug :app:assembleDevRelease :app:assembleRelease` 全部通过。三个都要跑，因为 `createAppCheckProviderFactory` 在 debug 和 release 两个 source set 各有一份。
2. 依赖检查，以下命令应无输出：
   - `git grep -n -E "com\.example\.looma\.(feature|data)\." -- app/src/main/java/com/example/looma/core/localmodel`
   - `git grep -n -E "S3CredentialCipher|data\.search\.|data\.settings\.|data\.inference\.|LoomaApp|MainActivity" -- app/src/main/java/com/example/looma/feature/agent/models`
   - `git grep -n "LocalModelSession()" -- app/src/main/java`
3. 在 app 上确认：
   - 设置 → 模型：两张卡片的数量摘要正确，默认模型列表显示 Firebase（若配置）、已下载本地模型、启用的 API 模型。
   - 本地模型：下载一个目录模型，通知栏有进度和取消按钮，点通知能回到应用；取消后状态回到未下载；导入一个 `.litertlm` 后列表出现"已导入"；删除正在使用的模型不崩溃。
   - API 连接：新增连接，测试显示"检查中"后变为成功或失败；拉取模型后默认启用前 3 个；复制后跳到副本页面；退出应用重进，连接和 API key 仍在（验证 `CredentialCipher` 别名不变）。
   - 在编辑页旋转屏幕或用开发者选项"不保留活动"杀进程后回到编辑页，表单内容是已保存的连接，不是空草稿。
   - Ask 页选择一个模型和思考强度，回到模型设置页，默认模型单选指向同一个；在模型设置页改默认，Ask 页跟着变。
   - 低内存设备或模拟器：本地模型回答时调用语义搜索工具，返回"Semantic search is paused..."而不是崩溃。

### 未证实

- 我没有读 `FirebaseCloudBackend.kt` 第 136-279 行的消息与 schema 转换细节，只确认了它的依赖和缓存加锁。"原样迁移"的结论基于 import 和公开签名。
- `selectWorkInfo` 内联后行为相同，是按 `ExistingWorkPolicy.KEEP` 和 `currentEntries` 先查文件存在推出来的，没有跑过。
- 把 `FirebaseBootstrap` 推迟到 `AgentModule` 懒加载，我推断不会影响 App Check。依据是 `FirebaseApp` 已由 `FirebaseInitProvider` 自动初始化时 `getApps` 直接返回它，且 App Check 在第一次 Firebase AI 调用之前安装。没有在真机上验证。
- WorkManager 用默认 `WorkerFactory` 反射创建 `GenerationModelDownloadWorker`。改包名后已入队的旧任务会因找不到类而失败一次，我推断这对个人开发阶段无影响。
- `ModelChoiceStore` 的初值是 `null`，模型设置页首帧默认单选可能为空。我推断这一帧和 `main` 首次打开时一样，没有对比截图。

---

## 第 17 步：agent（runtime 与 Ask）

本步迁移 `data/assistant/runtime/`、`sessions/`、`tools/`、`skills/`、`history/`、`hybrid/HybridAskOrchestrator.kt` 和 `feature/ask/`（8 个文件）。路径都相对 `app/src/main/java/com/example/looma/`。行号指 `main` 分支。

前置：
- 第 7 步 core/note 与 core/index 已完成（`NoteStore`、`NoteIndex`、`NoteEntry`、`NoteListing`，见 `第 7 步`）。
- core/ui（`core/ui/components`、`core/ui/markdown`、`core/ui/format`）已完成。
- search 区域提供 `search.api.NoteSearcher`、`search.api.VaultRetriever`（本节在"对外契约"里写出需要的签名）。
- 第 16 步（模型提供方）与本步同时进行。14a 在同一个 `feature/agent` 里提供 `AnswerModels`、`ModelProvider`（原 `LlmBackendProvider`）和模型数据类型。两步共用本节定义的 `agent/llm` 包。

### 设计决定

#### 包布局

```
feature/agent/
  AgentModule.kt              public。持有本 feature 全部实现，对 app 暴露 askFactory(vault) 和 AskRoute 需要的东西
  llm/                        domain（纯 Kotlin + coroutines）。runtime 与 14a 的模型提供方之间的契约
    LlmContract.kt            LlmRuntimeBackend, LlmEvent, LlmMessage, LlmRole, LlmToolCall, LlmReasoningBlock,
                              LlmGenerateRequest, LlmFinishReason, LlmError, LlmException, ContextLimits,
                              InferenceOrigin, InferenceTrace, RouteReason, ToolSpec, collectText()
    TokenEstimator.kt
    ThinkingStreamParser.kt   只被 14a 的 LocalGenerator、KtorApiClient 使用
  runtime/                    domain
    AgentEvents.kt            AgentRequest, AgentEvent
    AgentLoop.kt              原 DefaultAgentRuntimeExecutor，无状态
    ConversationSession.kt    原 DefaultLlmSessionManager，一个会话一个实例
    ContextCompactor.kt       原 Summarization + Truncation 合并
    HybridRouting.kt          原 firebase/HybridRoutingPolicy 的决策部分 + HybridBackends 接口
    HybridAskOrchestrator.kt
    AgentConversation.kt      新增。一个 Ask 页面的会话：系统提示、skills、路由、历史
  chat/                       domain
    ChatModels.kt             ChatMessage, ChatRole, ChatToolCall, ConversationSummary
    ChatReducer.kt            AgentEvent 折叠进 ChatMessage 的纯函数；ChatMessage -> LlmMessage
  tools/                      data（依赖 core/note、core/index、search.api）
    AgentTool.kt              AgentTool, ToolResult, ToolSet（原 ToolsProvider + ToolDispatcher 的分发部分）
    ToolCallParser.kt         原 ToolDispatcher 的 JSON 解析部分，纯函数
    VaultToolSupport.kt       参数规整、路径校验、错误映射
    ReadNoteTool.kt ListNotesTool.kt KeywordSearchTool.kt SemanticSearchTool.kt
    NoteLinksTool.kt CreateNoteTool.kt LoadSkillTool.kt
  skills/
    AgentSkill.kt             domain。AgentSkill, AgentSkillDetail
    SkillParser.kt            domain
    BuiltInSkills.kt          domain
    VaultSkills.kt            data。读写 <vault>/.looma/skills
  data/
    AgentDatabase.kt          looma_agent.db（14a 若有表也放这里）
    AskHistoryDao.kt AskHistoryEntities.kt AskHistoryStore.kt
    AgentPreferences.kt       looma_agent_prefs DataStore
  ask/                        ui
    AskViewModel.kt AskUiState.kt AskRoute.kt
    components/ AskAnswer.kt AskComposer.kt AskHistorySheet.kt AskLabels.kt AskModelSheet.kt AskSkillsSheet.kt
```

domain 包（`llm`、`runtime`、`chat`、`skills` 除 `VaultSkills`）不 import Android、Room、DataStore、core/note。`runtime` 只依赖 `llm`、`chat`、`tools.ToolSet`、`skills.AgentSkill`。`runtime/HybridAskOrchestrator` 依赖 `search.api.VaultRetriever`（接口），不依赖实现。data 包（`tools`、`skills/VaultSkills`、`data/`）依赖 core 和 search.api。

单一 Gradle 模块里 `internal` 不隔离包。domain 不 import data 只能靠约定和"验证"里的 grep 检查。

#### 会话改为每个 ViewModel 一份

`main` 的 `LlmSessionManager` 是 app 单例（`LoomaApp.kt:118`）。它保存对话历史，`AskViewModel` 新建时不清空它。`selectDrawerDestination`（`LoomaNavGraph.kt` 末尾）从 Ask 切到 Notes 会 `backStack.clear()`，Ask 的 ViewModel 被清掉。再回 Ask，页面是空的新对话，但会话里还留着上一段对话。`ensureSession` 只在 `sessionKey` 或系统提示变化时重置后端，从不清空 `history`。所以下一个问题会带着用户看不到的旧上下文发给模型。切换 vault 也一样（系统提示里 vault 名变了，后端被重置，历史仍在）。

改法：`ConversationSession` 不再是单例。`AgentModule.askFactory(vault)` 每次创建一个新的 `AgentConversation`，它持有一个新的 `ConversationSession`。第一次 `ensureSession` 时 `previous == null`，会调用 `backend.resetSession()`，后端的缓存（LocalGenerator 的 KV cache）也一起清掉。这是用户能碰到的 bug，本步顺带修复。

#### 中断就是取消

`main` 的 `DefaultAgentRuntimeExecutor` 用 `activeJob`、`activeBackend` 两个 `AtomicReference` 记录正在跑的循环，`interrupt()` 从外部取消它，再发 `LoopCancelled`。`AskViewModel` 在 `cancel`、`newChat`、`deleteConversation` 里都先取消自己的 `task`，再调用 `executor.interrupt()`（`AskViewModel.kt:460/532/565`）。两套取消做同一件事。

改法：`AgentLoop.run` 返回冷 `Flow`。ViewModel 取消收集它的 Job 就是中断。循环在 `CancellationException` 分支里用 `withContext(NonCancellable) { backend.stop() }` 通知后端停止原生推理，然后重新抛出。`interrupt()`、`resetSession()`、`activeJob`、`activeBackend`、`AgentEvent.LoopCancelled` 全部删除。ViewModel 用 `cancelAndJoin()` 等循环结束，再改写会话历史，避免取消中的 `streamTurn` 在 `finally` 里追加历史时与之竞争。

#### Ask 模型选择只有一个数据源

`main` 的选择逻辑分在三处：`SettingsRepository` 的 `askModelId/askEffort/askStrategy`，ViewModel 里的 `picked` 标记和 `lastStored` 快照（`AskViewModel.kt:175/193-213`），以及加载历史对话时只改内存不写设置（`:514`）。这是 架构规则 第 4 条禁止的手动同步。

改法：
- 三个字段移到 agent 自己的 DataStore `looma_agent_prefs`（与 `第 18 步` 第 37-39、86-88 行一致），类名 `AgentPreferences`。
- `choice` 由 `combine(models.models, preferences.askChoice)` 派生，经纯函数 `resolveChoice` 得出。
- 用户在 Ask 里选模型、选思考强度、选策略，直接写 `AgentPreferences`。
- 加载历史对话时，如果对话记录了模型，也写 `AgentPreferences`。这是一处行为变化：打开旧对话会把它的模型设为当前默认。`main` 里这只是临时选择，下次进 Ask 会回到设置里的模型。换来的是没有 `picked`。如果要保留旧行为，就要在 ViewModel 里加一个 `override: MutableStateFlow<StoredChoice?>`，并在设置变化时清掉它，又回到手动同步。推荐接受行为变化。
- 14a 的 `ModelCatalog`（原 `LoomaApp.kt:106-107` 的 `defaultModel`、`saveDefaultModel`）也改读写 `AgentPreferences.askModelId` 和 `setAskModelId`。两步都在 agent 内，直接共用同一个实例。

#### 工具绑定到页面的 vault

`main` 的每个工具每次执行都调用 `vaults.requireCurrentVault()`。工具集是 app 单例（`LoomaApp.kt:137`）。但 Ask 页面本身已经绑定了一个 vault（`AskViewModel(vault = active)`，nav entry 以 `ask/<vaultId>` 为 key）。

改法：`AgentModule.askFactory(vault)` 为这个 vault 构造 `ToolSet` 和 `VaultSkills`。工具直接用传入的 `vault`，不再查当前 vault。vault 中途断开时，`NoteStore` 和 `NoteIndex` 会抛出异常，由 `runTool` 统一转成 `ToolResult(isError = true)`。`VaultSkillManager` 的 `inMemoryDisabled`（vault 为空时的兜底）随之删除。

### 文件

#### data/assistant/runtime/LlmRuntimeBackend.kt

- **来源 -> 目标**：拆分到 `feature/agent/llm/LlmContract.kt` 和 `feature/agent/llm/TokenEstimator.kt`。
- **用途**：定义 runtime 与模型后端之间的全部类型。后端接口 `LlmRuntimeBackend` 接收一次请求，返回 `LlmEvent` 流（文本增量、思考增量、工具调用、推理来源、结束、失败）。`LlmError` 列出用户可见的失败种类。`TokenEstimator` 按 ASCII 4 字符一个 token、非 ASCII 1 字符一个 token 粗估长度。
- **依赖**：`data.assistant.ThinkingEffort`（14a），`tools.ToolSpec`。
- **使用方**：runtime、sessions、hybrid、AskViewModel、AskLabels、AskAnswer；14a 的 LocalGenerator、ApiModelProvider、ApiProtocol、KtorApiClient、FirebaseCloudBackend、FirebaseErrors、FirebaseHybridModelProvider、HybridRoutingPolicy、NanoBackend；search 的 VaultPassageRetriever（`TokenEstimator`）。
- **是否有必要存在**：有。它是 runtime 与 14a 之间唯一的接口。
- **问题与改法**：
  - 放在 `runtime` 包里，导致 14a 的每个提供方都 import runtime。移到独立的 `llm` 包，runtime 和 14a 都只依赖 `llm`，互不依赖。
  - `ToolSpec` 定义在 tools，14a 的 ApiProtocol、FirebaseCloudBackend 为了它 import tools。`ToolSpec` 移进 `llm`。
  - `ThinkingEffort` 在 14a 的 `AnswerModel.kt` 里，`LlmGenerateRequest` 依赖它。`ThinkingEffort` 是请求参数，移进 `llm`，14a 改 import。
  - `RouteReason` 和 `InferenceTrace` 是混合路由的结果，被 Ask 页面显示，也被 14a 的后端发出（`LlmEvent.Trace`）。留在 `llm`。
  - search 的 `VaultPassageRetriever` 用 `TokenEstimator` 算预算，这是 search -> agent 的反向依赖。改法见 HybridAskOrchestrator 一节：预算由 agent 自己算，search 只返回排好序的段落。
- **关键代码**：

```kotlin
package com.example.looma.feature.agent.llm

internal enum class ThinkingEffort { Off, Low, Medium, High }

internal data class ToolSpec(
    val name: String,
    val description: String,
    val parametersSchemaJson: String = DEFAULT_PARAMETERS_SCHEMA_JSON,
    val readOnly: Boolean = true,
) {
    companion object {
        const val DEFAULT_PARAMETERS_SCHEMA_JSON = """{"type":"object","properties":{}}"""
    }
}

internal interface LlmRuntimeBackend {
    val modelId: String
    val sessionKey: String get() = modelId
    val limits: ContextLimits
    val supportsNativeToolCalling: Boolean get() = false
    fun stream(request: LlmGenerateRequest): Flow<LlmEvent>
    suspend fun <T> withTurn(block: suspend () -> T): T = block()
    suspend fun resetSession() {}
    suspend fun stop() {}
}
```

其余类型（`LlmEvent`、`LlmMessage`、`LlmError` 等）签名不变，只改 package。

#### data/assistant/runtime/ThinkingStreamParser.kt

- **来源 -> 目标**：`feature/agent/llm/ThinkingStreamParser.kt`。
- **用途**：把流式文本里的 `<think>…</think>`、`<thought>…</thought>` 分离成思考和正文两路。标签可能被拆在两个分片之间，它会扣住可能是标签前缀的尾部，等下一片再判断。
- **依赖**：无。
- **使用方**：14a 的 LocalGenerator（`:222`）、KtorApiClient（`:79`）。runtime 自己不用。
- **是否有必要存在**：有。它给流式解析加了状态机行为，被两个提供方共用。
- **问题与改法**：放在 runtime 但 runtime 不用。移到 `llm`，作为 14a 可用的公共工具。
- **关键代码**：无签名变化。

#### data/assistant/runtime/AgentContract.kt

- **来源 -> 目标**：`feature/agent/runtime/AgentEvents.kt`。
- **用途**：定义一次 agent 运行的输入 `AgentRequest` 和过程事件 `AgentEvent`（流式 token、工具开始/结束、上下文压缩、完成、错误）。ViewModel 把事件折叠成聊天消息。
- **依赖**：`ThinkingEffort`、`CompactionResult`。
- **使用方**：DefaultAgentRuntimeExecutor、AgentRuntimeExecutor、HybridAskOrchestrator、AskViewModel。
- **是否有必要存在**：有。
- **问题与改法**：
  - `AgentRequest.responseMimeType`、`maxOutputTokens` 没有调用方设置过（`git grep` 只找到默认值）。`maxSteps` 永远是默认 32。删除这三个字段，32 改为 `AgentLoop` 的常量。
  - `AgentEvent.LoopInitiated`、`StepStarted(label)` 在 ViewModel 里都只做"phase = Thinking"（`AskViewModel.kt:334-339`）。发送前 ViewModel 已经把 phase 设成 Thinking，`ToolCallFinished` 也会设回 Thinking。`label` 从未被读。两个事件删除。
  - `LoopCancelled` 随"中断就是取消"删除。
  - `ContextCompacted(result: CompactionResult)` 里的策略和 token 数没有读者，页面只看 `compactionNotice != null`（`AskScreen.kt` 的 `compacted = state.compactionNotice != null`）。改为 `data object ContextCompacted`。
  - `AgentResponse.finishReason` 没有读者。`LoopTerminated(response)` 改为 `Finished(text, thinking, trace)`，`AgentResponse` 删除。
- **关键代码**：

```kotlin
internal data class AgentRequest(
    val question: String,
    val systemInstruction: String?,
    val thinkingEffort: ThinkingEffort?,
)

internal sealed interface AgentEvent {
    data class StreamToken(val token: String, val thinking: String = "") : AgentEvent
    data class ToolCallStarted(val toolName: String, val argumentsJson: String, val callId: String) : AgentEvent
    data class ToolCallFinished(val toolName: String, val output: String, val isError: Boolean, val callId: String) : AgentEvent
    data object ContextCompacted : AgentEvent
    data class Finished(val text: String, val thinking: String, val trace: InferenceTrace?) : AgentEvent
    data class Error(val error: LlmError) : AgentEvent
}
```

#### data/assistant/runtime/AgentRuntimeExecutor.kt

- **来源 -> 目标**：删除。
- **用途**：`DefaultAgentRuntimeExecutor` 的接口，暴露 `sessionManager`、`executeStream`、`interrupt`、`resetSession`。
- **依赖**：LlmSessionManager、ToolsProvider、LlmRuntimeBackend。
- **使用方**：LoomaApp、HybridAskOrchestrator、AskViewModel。
- **是否有必要存在**：没有。只有一个实现。它还把会话状态（`sessionManager`）挂在执行器上，让调用方绕过执行器直接改历史（`AskViewModel.kt:326/433/483/583/660`，`HybridAskOrchestrator` 的 `present`）。
- **问题与改法**：删除。调用方直接用 `AgentLoop` 类。会话作为参数传入 `AgentLoop.run`，不再挂在执行器上。
- **关键代码**：无。

#### data/assistant/runtime/DefaultAgentRuntimeExecutor.kt

- **来源 -> 目标**：`feature/agent/runtime/AgentLoop.kt`。
- **用途**：agent 循环。最多 32 轮：把用户问题交给会话流式生成，收集工具调用，执行工具，再把结果交回模型；最后一轮禁止工具并要求直接回答。支持两种工具调用方式：后端原生 tool calling，或在系统提示里写出工具清单、从模型输出里解析 `{"tool":…}` JSON（此时会先缓冲以 `{` 开头的输出，避免把 JSON 当正文显示）。只读工具连续出现时并行执行。工具输出按上下文长度的四分之一截断。
- **依赖**：LlmSessionManager、DefaultLlmSessionManager、ContextCompactor、SummarizationContextCompactor、ToolDispatcher、ToolsProvider、ToolSpec、ParsedToolCall、ToolResult。
- **使用方**：LoomaApp（`:119-121`）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 构造参数默认值 `DefaultLlmSessionManager()`、`ToolDispatcher()`、`SummarizationContextCompactor()` 只为测试替换存在。`ContextCompactor?` 可空也从未传 null。改为无参构造，内部 `private val compactor = ContextCompactor()`。
  - 会话从构造参数改为 `run` 的参数。`AgentLoop` 本身无状态，可在 `AgentModule` 里单例。
  - `activeJob`、`activeBackend`、`interrupt`、`resetSession`、`LoopCancelled` 删除（见"中断就是取消"）。
  - `tools: ToolsProvider? = null` 可空。唯一的调用路径都传了工具。改为非空 `ToolSet`。`resolveToolCalls`、`useNativeTools` 里对 null 的判断删除。
  - `toolDispatcher.fromNativeToolCalls` 只是把 `LlmToolCall` 换成同形的 `ParsedToolCall`。`ParsedToolCall` 删除，统一用 `LlmToolCall`（`ToolCallParser` 也返回它）。
  - `executeTools` 里 `results[i]!!` 两处，改为 `awaitAll()` 返回的有序列表。
  - 发送 `ToolCallStarted` 时 `call.id` 可能为空，ViewModel 再兜底生成 UUID（`AskViewModel.kt:363`），工具结束时又按"同名且运行中"找回来。改为循环在发事件前补齐 id（`id.ifBlank { UUID }`），ViewModel 只按 id 匹配。
- **关键代码**：

```kotlin
internal class AgentLoop {
    fun run(
        backend: LlmRuntimeBackend,
        session: ConversationSession,
        request: AgentRequest,
        tools: ToolSet,
    ): Flow<AgentEvent>
}
```

#### data/assistant/sessions/LlmSessionManager.kt

- **来源 -> 目标**：删除。
- **用途**：会话管理接口。
- **依赖**：LlmRuntimeBackend、LlmEvent、LlmMessage、ToolSpec、ThinkingEffort。
- **使用方**：AgentRuntimeExecutor、DefaultAgentRuntimeExecutor、三个 compactor、LoomaApp。
- **是否有必要存在**：没有。只有 `DefaultLlmSessionManager` 一个实现。
- **问题与改法**：删除，调用方直接用 `ConversationSession` 类。
- **关键代码**：无。

#### data/assistant/sessions/DefaultLlmSessionManager.kt

- **来源 -> 目标**：`feature/agent/runtime/ConversationSession.kt`。
- **用途**：保存一段对话的消息历史和当前后端。`ensureSession` 在后端或系统提示变化时重置后端。`streamTurn` 把"历史 + 本轮输入"交给后端，成功后把输入和模型回复追加进历史；`ephemeral` 轮次（压缩摘要）不进历史。`replaceHistory` 用于压缩、重试、加载旧对话和取消后对齐。
- **依赖**：LlmRuntimeBackend 等 llm 类型、ToolSpec、ThinkingEffort。
- **使用方**：LoomaApp（单例）、DefaultAgentRuntimeExecutor。
- **是否有必要存在**：有。它给历史加了"只在成功后追加"和"后端切换时重置"的行为。
- **问题与改法**：
  - 单例导致对话泄漏（见"会话改为每个 ViewModel 一份"）。改为每个 `AgentConversation` 一份。
  - `sessionMutex` 和 `historyLock` 两把锁保护同一份状态。`messages` getter 在 mutex 外用 `synchronized` 读。改为只用一把 `Mutex`，`messages()` 变成 `suspend` 并在锁内取快照。
  - `stopResponse()` 只转发 `currentBackend?.stop()`，调用方是被删的 `interrupt`。删除。
  - 新增 `append(messages)`，给混合路由的端侧回答写历史，代替 `replaceHistory(messages + …)` 的读改写。
- **关键代码**：

```kotlin
internal class ConversationSession {
    val systemInstruction: String?
    suspend fun messages(): List<LlmMessage>
    suspend fun ensure(backend: LlmRuntimeBackend, systemInstruction: String?)
    suspend fun reset()
    suspend fun replaceHistory(messages: List<LlmMessage>)
    suspend fun append(messages: List<LlmMessage>)
    fun streamTurn(
        input: List<LlmMessage>,
        tools: List<ToolSpec> = emptyList(),
        ephemeral: Boolean = false,
        maxOutputTokens: Int? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): Flow<LlmEvent>
}
```

`responseMimeType` 参数删除：没有调用方传过非空值。端侧 Nano 的 JSON 输出由 14a 的 `NanoBackend` 自己设置，不经过会话。

#### data/assistant/sessions/CompactionTypes.kt

- **来源 -> 目标**：删除。
- **用途**：压缩策略枚举和压缩结果（是否压缩、策略、前后 token 数）。
- **依赖**：无。
- **使用方**：compactor、AgentContract、AskViewModel（`compactionNotice`）。
- **是否有必要存在**：没有。结果里只有 `compacted` 被读过。
- **问题与改法**：删除。`ContextCompactor.compactIfNeeded` 返回 `Boolean`。
- **关键代码**：无。

#### data/assistant/sessions/ContextCompactor.kt、SummarizationContextCompactor.kt、TruncationContextCompactor.kt

- **来源 -> 目标**：合并为 `feature/agent/runtime/ContextCompactor.kt`（一个类）。
- **用途**：每轮开始前估算对话长度。超过上下文的 75% 时让模型用一轮 ephemeral 生成写摘要，把历史换成"摘要请求 + 摘要"两条。剩余空间不够写摘要、或摘要为空时，改用截断：保留末尾不超过 50% 上下文的消息，并向前找一条真正的用户提问做锚点，不让历史以孤立的工具结果开头。
- **依赖**：LlmSessionManager、LlmRuntimeBackend、TokenEstimator、collectText、ThinkingEffort。
- **使用方**：DefaultAgentRuntimeExecutor（只用 `SummarizationContextCompactor()` 默认构造，它内部固定以 `TruncationContextCompactor()` 兜底）。
- **是否有必要存在**：接口没有必要。两个实现只以一种固定组合使用，`fallback` 可空、阈值可配都没被用过。
- **问题与改法**：
  - 三个文件合成一个类，`summarize` 和 `truncate` 为私有函数，阈值为常量。
  - 截断的"工具结果"判断用正则匹配 `Tool '<name>' result:` 前缀，这个前缀由 AgentLoop（非原生工具）和 ChatReducer（`toLlmMessages`）生成。三处格式要一致。把前缀生成和判断放在 `ChatReducer.kt` 的一对函数里（`toolResultText`、`isToolResultText`），三处共用。
- **关键代码**：

```kotlin
internal class ContextCompactor {
    suspend fun compactIfNeeded(session: ConversationSession, backend: LlmRuntimeBackend): Boolean
}
```

#### data/assistant/tools/ToolDefinition.kt

- **来源 -> 目标**：`feature/agent/tools/AgentTool.kt`。`ToolSpec` 移到 `llm/LlmContract.kt`。
- **用途**：工具的描述（名字、说明、JSON Schema、是否只读）、执行结果和工具接口。
- **依赖**：`org.json.JSONObject`。
- **使用方**：全部工具、ToolsProvider、ToolDispatcher、runtime、14a 的提供方（`ToolSpec`）。
- **是否有必要存在**：有。`AgentTool` 有七个实现。
- **问题与改法**：`ToolSpec` 移到 `llm`，理由见 LlmRuntimeBackend 一节。
- **关键代码**：

```kotlin
internal data class ToolResult(val output: String, val isError: Boolean = false)

internal interface AgentTool {
    val spec: ToolSpec
    suspend fun execute(args: JSONObject): ToolResult
}
```

#### data/assistant/tools/ToolsProvider.kt

- **来源 -> 目标**：并入 `feature/agent/tools/AgentTool.kt` 的 `ToolSet`。
- **用途**：`fun interface ToolsProvider` 返回工具列表，`DefaultToolsProvider` 包一个固定列表。
- **依赖**：AgentTool。
- **使用方**：LoomaApp、runtime、HybridAskOrchestrator、AskViewModel、ToolDispatcher。
- **是否有必要存在**：没有。唯一实现只包一个列表（第 8 条）。
- **问题与改法**：换成具体类 `ToolSet(tools)`，并吸收 `ToolDispatcher` 里按名字查找、分发和只读判断。
- **关键代码**：

```kotlin
internal class ToolSet(val tools: List<AgentTool>) {
    val specs: List<ToolSpec>
    fun isReadOnly(name: String): Boolean
    fun has(name: String): Boolean
    suspend fun dispatch(call: LlmToolCall): ToolResult
}
```

#### data/assistant/tools/ToolDispatcher.kt

- **来源 -> 目标**：拆分。分发部分并入 `ToolSet`。JSON 解析部分移到 `feature/agent/tools/ToolCallParser.kt`（`object`）。
- **用途**：按名字（忽略大小写、`-`、`_`）找工具，解析参数 JSON，执行并把异常转成错误结果。从模型的纯文本输出里扫描平衡的 `{…}`，识别 `{"tool":…,"arguments":…}` 等几种写法。`extractJsonObject` 还能剥掉 Markdown 代码围栏。
- **依赖**：LlmToolCall、ToolsProvider、AgentTool。
- **使用方**：DefaultAgentRuntimeExecutor、HybridAskOrchestrator（`ToolDispatcher().extractJsonObject`，只为解析 Nano 输出）。
- **是否有必要存在**：有，但它把两件事放在一个无状态的类里。
- **问题与改法**：
  - HybridAskOrchestrator 为了一个 JSON 解析函数 `new` 一个分发器。拆出 `ToolCallParser` 后改为 `ToolCallParser.extractJsonObject(raw)`。
  - `ParsedToolCall` 删除，返回 `LlmToolCall`。
  - `dispatch(provider, call)` 和 `dispatch(provider, name, raw)` 两个重载只有前者被外部调用。合并。
- **关键代码**：

```kotlin
internal object ToolCallParser {
    fun extractToolCalls(raw: String, tools: ToolSet): List<LlmToolCall>
    fun extractJsonObject(raw: String): JSONObject?
}
```

#### data/assistant/tools/VaultToolSupport.kt

- **来源 -> 目标**：`feature/agent/tools/VaultToolSupport.kt`。`VaultToolGateway`、`DefaultVaultToolGateway` 删除。
- **用途**：给工具共用的小函数：`optNonNullString`、笔记路径和文件夹路径规整、拒绝隐藏或越界路径、`executeVaultTool` 把"没有 vault"和异常转成错误结果。`VaultToolGateway` 把 VaultRepository 与 NoteRepository 的六个方法包成一个接口。
- **依赖**：NoteRepository、NoteListResult、VaultRepository、FolderPath、Note、NoteId、Vault、`domain.search.NoteSearchMatch`、`SearchableNote`、WikiContext。
- **使用方**：五个 vault 工具。
- **是否有必要存在**：辅助函数有必要，它们被五个工具共用并加了校验行为。`VaultToolGateway` 没有：一个实现，只转发参数，存在的理由是测试替身（第 7、8 条）。
- **问题与改法**：
  - 删除 gateway，工具直接依赖 core 与 search.api（见下面的工具依赖表）。每个工具的副构造函数 `constructor(vaults, notes)` 一起删除。
  - `DefaultVaultToolGateway.search` 先 `evidenceNotes` 拼候选，再调用 `notes.search`。KeywordSearchTool 自己也调了一次 `evidenceNotes`。拼候选是 search 的事，改为 `NoteSearcher.search(vault, query, limit)` 一次调用。
  - `executeVaultTool` 改名 `runTool`，去掉查当前 vault 的部分（工具已绑定 vault），只保留异常映射。
- **关键代码**：

```kotlin
internal suspend inline fun runTool(fallbackError: String, block: () -> ToolResult): ToolResult
internal fun normalizeNotePath(raw: String): String
internal fun normalizeFolderPath(raw: String): String
internal fun validateVisibleNotePath(path: String): String?
internal fun JSONObject.optNonNullString(key: String): String
```

#### 工具依赖表

| 工具 | `main` 的依赖 | 迁移后依赖 | 调用 |
|---|---|---|---|
| ReadNoteTool | VaultToolGateway -> VaultRepository、NoteRepository.readNote | core/note | `notes.read(NoteId(vault.id, path))` |
| ListNotesTool | VaultToolGateway -> NoteRepository.evidenceNotes | core/index | `index.listCached(vault).items` |
| KeywordSearchTool | VaultToolGateway -> evidenceNotes、NoteRepository.search、`domain.search.NoteSearchMatch` | core/index、search.api | `index.listCached(vault)` 取标题，`searcher.search(vault, query, limit)` |
| SemanticSearchTool | SemanticSearchRepository、VaultRepository、NoteRepository、四个 `Semantic*Exception`、`LocalModelBusyException` | search.api | `retriever.semanticPassages(vault, query, limit)`，捕获 `RetrievalUnavailable` |
| NoteLinksTool | VaultToolGateway -> readNote、wikiContext；`MarkdownIndex` | core/note、core/index、`:markdown-core` | `notes.read(id)`、`index.wikiContext(id)` |
| CreateNoteTool | VaultToolGateway -> createWithContent；`VaultFileException`、`VaultFileFailure` | core/note | `notes.create(title, FolderPath(folder), content, expected = vault.id)` |
| LoadSkillTool | SkillCatalog | skills（同 feature） | `skills.load(name)` |

core/note 的 `NoteStore`、core/index 的 `NoteIndex` 是具体类，按第 7 步的设计它们就是 core 的公开 API。search 只通过 `api` 包里的接口暴露。

#### data/assistant/tools/ReadNoteTool.kt

- **来源 -> 目标**：`feature/agent/tools/ReadNoteTool.kt`。
- **用途**：按相对路径读一篇笔记，返回路径、标题、标签和正文。支持 `offset`、`max_chars` 分段读取长笔记。
- **依赖**：VaultToolGateway（经 NoteRepository、VaultRepository），NoteId、NotePath。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：构造参数改为 `(vault: Vault, notes: NoteStore)`。`gateway.readNote` 改为 `notes.read`。
- **关键代码**：

```kotlin
internal class ReadNoteTool(private val vault: Vault, private val notes: NoteStore) : AgentTool
```

#### data/assistant/tools/ListNotesTool.kt

- **来源 -> 目标**：`feature/agent/tools/ListNotesTool.kt`。
- **用途**：列出 vault 内笔记，可按文件夹前缀和标签过滤，默认最多 100 条。
- **依赖**：VaultToolGateway（`evidenceNotes`）。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：改用 `index.listCached(vault)`。`entry.summary.id`、`summary.title`、`summary.tags` 改为 `NoteEntry` 的 `id`、`title`、`tags`（第 7 步合并了 `NoteListEntry` 与 `NoteSummary`）。
  - 第 7 步提到：`CreateNoteTool` 之后 5 秒内的 `listCached` 靠索引版本失效。core/note 写入时同步更新索引并涨版本，所以新建的笔记能被立即列出。无需额外处理。
- **关键代码**：

```kotlin
internal class ListNotesTool(private val vault: Vault, private val index: NoteIndex) : AgentTool
```

#### data/assistant/tools/KeywordSearchTool.kt

- **来源 -> 目标**：`feature/agent/tools/KeywordSearchTool.kt`。
- **用途**：按关键字在标题、标签、正文里精确搜索，每篇最多给 5 段 400 字以内的片段。
- **依赖**：VaultToolGateway（`evidenceNotes`、`search`）、`NoteSearchMatch`（domain/search）。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：
  - `main` 拼候选两次（工具一次，gateway 一次）。改为 `searcher.search(vault, query, limit)`，候选由 search 内部从 `NoteIndex` 取。
  - 标题仍用 `index.listCached(vault)` 查。它带 5 秒缓存，不会再扫描一次。
  - `NoteSearchMatch`、`NoteSearchHit` 原在 `domain/search`，迁移后属于 feature/search。agent 用到它们，所以它们必须放在 `search.api`。
- **关键代码**：

```kotlin
internal class KeywordSearchTool(
    private val vault: Vault,
    private val index: NoteIndex,
    private val searcher: NoteSearcher,
) : AgentTool
```

#### data/assistant/tools/SemanticSearchTool.kt

- **来源 -> 目标**：`feature/agent/tools/SemanticSearchTool.kt`。
- **用途**：语义检索 vault 段落（默认 8 段，最多 20），输出路径、小节、相似度和摘录。对"模型没装"、"索引没建"、"vault 变了"、"本地模型正在回答"给出不同的错误提示，最后一种提示改用 `keyword_search`。
- **依赖**：SemanticSearchRepository、四个 `Semantic*Exception`、`LocalModelBusyException`（data/inference）、VaultRepository、NoteRepository、SearchableNote。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：
  - 直接依赖 search 的实现类和异常（feature 之间非 api 依赖）。改为 `search.api.VaultRetriever.semanticPassages`，异常改为 api 里的 `RetrievalUnavailable` 密封类型，原四种情况一一对应。
  - `LocalModelBusyException` 由 search 转成 `RetrievalUnavailable.ModelBusy`，agent 不再 import core/localmodel 的异常。
  - 自己拼候选（`evidenceNotes` -> `SearchableNote`）的代码删除，由 search 内部完成。"vault 没有笔记"与"没找到"合并为同一句"没找到"。这句只给模型看，不影响 UI。
- **关键代码**：

```kotlin
internal class SemanticSearchTool(private val vault: Vault, private val retriever: VaultRetriever) : AgentTool
```

#### data/assistant/tools/NoteLinksTool.kt

- **来源 -> 目标**：`feature/agent/tools/NoteLinksTool.kt`。
- **用途**：给出一篇笔记的出链（已解析成路径，未解析的标记 unresolved）和反链。
- **依赖**：VaultToolGateway（`readNote`、`wikiContext`）、`MarkdownIndex`（`:markdown-core`）、NoteId、NotePath。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：改用 `notes.read(id)` 和 `index.wikiContext(id)`。
- **关键代码**：

```kotlin
internal class NoteLinksTool(private val vault: Vault, private val notes: NoteStore, private val index: NoteIndex) : AgentTool
```

#### data/assistant/tools/CreateNoteTool.kt

- **来源 -> 目标**：`feature/agent/tools/CreateNoteTool.kt`。
- **用途**：在 vault 里新建笔记，可指定文件夹（不存在会创建）。把非法路径和重名过多转成模型能看懂的错误。唯一一个非只读工具，所以不会和其他工具并行执行。
- **依赖**：VaultToolGateway（`createWithContent`）、`VaultFileException`、`VaultFileFailure`、FolderPath。
- **使用方**：LoomaApp。
- **是否有必要存在**：有。
- **问题与改法**：`createWithContent(vault, title, content, folder)` 改为 `notes.create(title, FolderPath(folder), content, expected = vault.id)`（第 7 步合并了两个创建方法）。`expected` 保证 vault 中途切换时不会写进别的 vault。异常类型从 core/note 的 `NoteErrors.kt` import。
- **关键代码**：

```kotlin
internal class CreateNoteTool(private val vault: Vault, private val notes: NoteStore) : AgentTool
```

#### data/assistant/tools/LoadSkillTool.kt

- **来源 -> 目标**：拆分。`LoadSkillTool` -> `feature/agent/tools/LoadSkillTool.kt`。`AgentSkillSummary`、`AgentSkillDetail` -> `feature/agent/skills/AgentSkill.kt`。`SkillCatalog` 接口删除。
- **用途**：按名字加载一个已启用 skill 的完整说明。文件里还定义了 skill 的两个数据类型和 `SkillCatalog` 接口。
- **依赖**：无项目内依赖（接口在本文件）。
- **使用方**：LoomaApp；`SkillCatalog` 被 AskViewModel、VaultSkillManager 使用；类型被 skills 包、AskSkillsSheet 使用。
- **是否有必要存在**：工具有必要。`SkillCatalog` 只有 `VaultSkillManager` 一个实现，没有必要。
- **问题与改法**：
  - skill 类型放在 tools 包，导致 skills 包反过来 import tools。移到 skills 包。
  - `SkillCatalog` 删除，工具直接用 `VaultSkills`。
  - `AgentSkillSummary` 改名 `AgentSkill`（它就是页面和系统提示用的 skill）。
- **关键代码**：

```kotlin
internal data class AgentSkill(val name: String, val description: String, val isBuiltIn: Boolean, val enabled: Boolean)
internal data class AgentSkillDetail(val name: String, val description: String, val instructions: String)

internal class LoadSkillTool(private val skills: VaultSkills) : AgentTool
```

#### data/assistant/skills/SkillParser.kt

- **来源 -> 目标**：`feature/agent/skills/SkillParser.kt`。
- **用途**：解析 `SKILL.md`：`---` 包围的 frontmatter 里读 `name`、`description`（去掉成对引号），其后是说明。三项任何一项为空就返回 null。
- **依赖**：AgentSkillDetail。
- **使用方**：BuiltInSkills、VaultSkillManager。
- **是否有必要存在**：有。两处使用。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### data/assistant/skills/BuiltInSkills.kt

- **来源 -> 目标**：`feature/agent/skills/BuiltInSkills.kt`。
- **用途**：三个内置 skill（vault-briefing、note-organizer、wiki-linker）的 SKILL.md 原文，启动时用 SkillParser 解析。
- **依赖**：SkillParser、AgentSkillDetail。
- **使用方**：VaultSkillManager。
- **是否有必要存在**：有。内置 skill 与 vault 自定义 skill 用同一种格式，便于用户复制后覆盖。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### data/assistant/skills/VaultSkillManager.kt

- **来源 -> 目标**：`feature/agent/skills/VaultSkills.kt`。
- **用途**：合并内置 skill 和 `<vault>/.looma/skills/<dir>/SKILL.md` 里的自定义 skill（同名时自定义覆盖内置）。禁用列表存在 `<vault>/.looma/skills-disabled.txt`。对外给出 skill 列表 `StateFlow`、加载说明、切换启用。
- **依赖**：VaultRepository（`getCurrentVault`）、SkillParser、BuiltInSkills、SkillCatalog、Vault。
- **使用方**：LoomaApp（单例）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 每次调用都查当前 vault，vault 为空时用 `inMemoryDisabled`。改为构造时传入 `Vault`，删除兜底分支和 `VaultRepository` 依赖。
  - 单例被所有 vault 共用，`skills` 流在切换 vault 后要等 `refresh` 才更新。每个 Ask 页面一个实例后不再有这个问题。
  - 直接用 `java.io.File` 读写 `.looma/` 下的文件，没有经过 core/note。`.looma/` 是应用状态目录，core/note 和扫描都跳过它，agent 拥有 `.looma/skills*` 合理。写 `skills-disabled.txt` 没有拿 `VaultWriteCoordinator` 的锁。sync 是否同步 `.looma/` 下的这个文件需要 sync 区域确认（见"未证实"）。
  - `enabledSkills()` 每次都重新读盘。它在每次提问时调用一次，开销可接受，保留。
- **关键代码**：

```kotlin
internal class VaultSkills(private val vault: Vault) {
    val skills: StateFlow<List<AgentSkill>>
    suspend fun refresh()
    suspend fun enabled(): List<AgentSkill>
    suspend fun load(name: String): AgentSkillDetail?
    suspend fun setEnabled(name: String, enabled: Boolean)
}
```

#### data/assistant/history/AskHistoryEntities.kt

- **来源 -> 目标**：`feature/agent/data/AskHistoryEntities.kt`。
- **用途**：Room 表 `ask_conversations`（按 vault 和更新时间索引）和 `ask_messages`（外键级联删除）。工具调用列表以 JSON 字符串存在 `toolCallsJson` 列。
- **依赖**：Room。
- **使用方**：AskHistoryDao、AskHistoryRepository、`data/index/NoteIndexDatabase`（`:27`）。
- **是否有必要存在**：有。
- **问题与改法**：从 `looma_index.db` 移到 `looma_agent.db`。core/index 的库不再引用它们（第 7 步已删）。结构不变，version 1。
- **关键代码**：无签名变化。

#### data/assistant/history/AskHistoryDao.kt

- **来源 -> 目标**：`feature/agent/data/AskHistoryDao.kt`。
- **用途**：按 vault 订阅对话列表，读一段对话的消息，事务内整段替换消息，删除对话。
- **依赖**：实体。
- **使用方**：RoomAskHistoryRepository、NoteIndexDatabase（`askHistoryDao()`，`:44`）。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import。
- **关键代码**：无。

#### 新增 feature/agent/data/AgentDatabase.kt

- **来源 -> 目标**：新增。
- **用途**：`looma_agent.db`，含 `ask_conversations`、`ask_messages`。14a 如需表也加在这里。
- **依赖**：实体、DAO。
- **使用方**：AgentModule。
- **是否有必要存在**：有。架构规则 规定 agent 自己的库。
- **问题与改法**：`internal`，由 `AgentModule` `by lazy` 构造一份，不做全局单例。`exportSchema = true`，schema 写到 `app/schemas/.../AgentDatabase/1.json`。
- **关键代码**：

```kotlin
@Database(entities = [AskConversationEntity::class, AskMessageEntity::class], version = 1, exportSchema = true)
internal abstract class AgentDatabase : RoomDatabase() {
    abstract fun askHistoryDao(): AskHistoryDao
    companion object {
        fun build(context: Context): AgentDatabase =
            Room.databaseBuilder(context, AgentDatabase::class.java, "looma_agent.db").build()
    }
}
```

#### data/assistant/history/AskHistoryRepository.kt

- **来源 -> 目标**：`feature/agent/data/AskHistoryStore.kt`。`AskHistoryRepository` 接口、`StoredChatMessage`、`StoredToolCall` 删除。
- **用途**：把实体映射成对话摘要和存储层消息，工具调用编码成 JSON。ViewModel 再把存储层消息映射成页面消息（`AskViewModel.kt` 的 `toStored`、`toChatMessage`、`toStoredCode`、`toStoredError`）。
- **依赖**：AskHistoryDao、实体、`org.json`。
- **使用方**：LoomaApp、AskViewModel、AskHistorySheet（`AskConversationSummary`）。
- **是否有必要存在**：存储类有必要。接口没有：一个 Room 实现加一个 ViewModel 私有的 `NoopAskHistoryRepository`（只作默认参数）。中间类型 `StoredChatMessage` 也没有必要：它与 `ChatMessage` 字段一一对应，只是枚举换成字符串，导致映射写了两遍（实体 <-> Stored <-> Chat）。
- **问题与改法**：
  - 删除接口和 `NoopAskHistoryRepository`，ViewModel 直接用 `AskHistoryStore`。
  - Store 直接在实体与 domain 的 `ChatMessage`、`ConversationSummary` 之间映射。`LlmError` 的编码（`offline`、`failed:<msg>` 等）和 `InferenceOrigin`、`RouteReason` 的名字转换都移进 Store 的私有函数。ViewModel 里四个映射函数删除。
  - `ChatMessage.savedNoteId` 需要 `VaultId` 才能还原。`messages(conversationId, vaultId)` 多一个参数。
- **关键代码**：

```kotlin
internal class AskHistoryStore(private val dao: AskHistoryDao) {
    fun conversations(vaultId: VaultId): Flow<List<ConversationSummary>>
    suspend fun messages(conversationId: String, vaultId: VaultId): List<ChatMessage>
    suspend fun save(summary: ConversationSummary, messages: List<ChatMessage>)
    suspend fun delete(conversationId: String)
}
```

#### 新增 feature/agent/data/AgentPreferences.kt

- **来源 -> 目标**：新增。取代 `SettingsRepository` 的 `askModelId`、`askEffort`、`askStrategy`、`setAskModel`、`setAskModelId`（`SettingsRepository.kt:120-134`，`SettingsPreferences.kt:275-281`）。
- **用途**：agent 自己的 DataStore `looma_agent_prefs`。保存 Ask 使用的模型 id、思考强度、混合策略。
- **依赖**：DataStore。
- **使用方**：AskViewModel；14a 的 ModelCatalog（默认模型）。
- **是否有必要存在**：有。架构规则 第 6 条。
- **问题与改法**：
  - 存原始字符串，不存 `ModelChoice`。`ModelChoice` 依赖 `AnswerModel` 实例，必须在拿到已安装模型列表后才能还原，这一步在 `resolveChoice` 里做。
  - `setAskModelId(null)` 在 `main` 里写空字符串和 `Off`（`SettingsRepository.kt:124-127`）。改为删除三个 key。读取时空字符串与缺失等价，行为不变。
  - key 名沿用 `key_ask_model`、`key_ask_effort`、`key_ask_strategy`。文件换了，旧值不迁移。
- **关键代码**：

```kotlin
internal data class StoredChoice(val modelId: String?, val effort: String?, val strategy: String?)

private val Context.agentDataStore by preferencesDataStore(name = "looma_agent_prefs")

internal class AgentPreferences(context: Context) {
    val askChoice: Flow<StoredChoice>
    val askModelId: Flow<String?>
    suspend fun setAskChoice(choice: ModelChoice)
    suspend fun setAskModelId(id: String?)
}
```

#### data/assistant/hybrid/HybridAskOrchestrator.kt

- **来源 -> 目标**：`feature/agent/runtime/HybridAskOrchestrator.kt`。路由决策部分（原 14a 区域的 `firebase/HybridRoutingPolicy.kt` 里 `decide`、`escalationFor`、`degradationFor`、`isNanoLanguage`、`RouteSignals`、`RouteDecision`、`RouteTarget`、`NANO_PROMPT_BUDGET_TOKENS`、`NANO_MAX_QUESTION_TOKENS`）移到 `feature/agent/runtime/HybridRouting.kt`。
- **用途**：混合模型（Firebase 云端 Gemini + 端侧 Gemini Nano）的问答编排。三种策略：Cloud 直接走 agent 循环；OnDevice 先检索段落，让 Nano 按 JSON 回答并引用段落 id；Auto 先按网络、语言、问题长度、对话是否已用云端决定去向，Nano 拒答或引用校验不过时升级到云端，云端因离线、配额、App Check 失败且尚未输出时降级到 Nano。端侧回答会补上 `[[笔记]]` 引用并写入会话历史。
- **依赖**：`FirebaseHybridModelProvider`（`isNanoReady`、`cloud`、`nano.answer`）、`HybridRoutingPolicy`、`RouteSignals`、`RouteTarget`（14a）；`AgentRuntimeExecutor`；`VaultPassageRetriever`、`VaultPassage`（search）；`ToolDispatcher`；`HybridStrategy`（14a）；runtime 类型。
- **使用方**：LoomaApp（`:122-130`，再包一层 `HybridAsk` fun interface 交给 AskViewModel）。
- **是否有必要存在**：有。它给混合模型加了路由、校验、升级、降级行为。
- **问题与改法**：
  - 直接依赖 14a 的具体类 `FirebaseHybridModelProvider` 和它的两个后端。runtime 在 domain，应只依赖接口。新增 `HybridBackends` 接口（在 `runtime/HybridRouting.kt`），由 14a 的 `FirebaseHybridModelProvider` 实现。
  - `HybridRoutingPolicy` 混了两类东西：Firebase 常量（`CLOUD_MODEL`、`NANO_MAX_OUTPUT_TOKENS`，被 FirebaseCloudBackend、NanoBackend、FirebaseHybridModelProvider 使用）和路由决策（只被本文件使用）。决策部分移到 runtime，常量留在 14a。需要与 14a 对齐。
  - `retriever.retrieve(question, budget)` 依赖 search 的具体类，且 search 用 agent 的 `TokenEstimator` 算预算。改为 `VaultRetriever.passagesFor(vault, question)` 返回排好序、未裁剪的段落（语义检索失败或为空时由 search 内部回退到关键字）。按 token 预算裁剪、截断到 1200 字、编号 `P1..Pn` 移到本文件的私有函数 `budgeted(passages, budgetTokens)`。search 不再依赖 agent。
  - `executor.sessionManager.replaceHistory(messages + …)` 是读改写，改为 `session.append(…)`。
  - 三个入口都先 `send(LoopInitiated)`，`present` 先 `send(StepStarted)`。随事件删除。
  - `RETRIEVE_TOOL = "retrieve_context"` 与 AskViewModel 的 `RETRIEVE_CONTEXT_TOOL` 重复。合成 `runtime` 包里一个常量 `RETRIEVE_CONTEXT_TOOL`。
  - `isOnline: () -> Boolean` 由 app 层传入（`LoomaApp.isOnline` 用 ConnectivityManager）。保留为构造参数，`AgentModule` 从 app 接收。
  - 需要 `vault` 才能调用 `VaultRetriever`。改由 `AgentConversation` 在调用时传入。
- **关键代码**：

```kotlin
internal interface HybridBackends {
    val cloud: LlmRuntimeBackend
    suspend fun isOnDeviceReady(): Boolean
    fun answerOnDevice(systemInstruction: String, prompt: String): Flow<LlmEvent>
}

internal class HybridAskOrchestrator(
    private val loop: AgentLoop,
    private val backends: HybridBackends,
    private val retriever: VaultRetriever,
    private val isOnline: () -> Boolean,
) {
    fun stream(
        vault: Vault,
        strategy: HybridStrategy,
        session: ConversationSession,
        request: AgentRequest,
        tools: ToolSet,
        conversationUsesCloud: Boolean,
    ): Flow<AgentEvent>
}
```

#### 新增 feature/agent/runtime/AgentConversation.kt

- **来源 -> 目标**：新增。吸收 `AskViewModel.kt` 的 `buildSystemInstruction`（`:686-707`）、"混合模型走编排器，否则走循环"的分支（`:332-336`）、`conversationUsesCloud` 的计算（`:300-302`），以及会话历史的改写。
- **用途**：一个 Ask 页面的 agent 会话。持有本 vault 的工具集、skills 和一个 `ConversationSession`。`ask` 构造系统提示（vault 名 + 已启用 skill 列表），按模型来源选编排器或循环。`restore` 用页面消息重建会话历史（加载旧对话、重试、取消后对齐）。
- **依赖**：AgentLoop、HybridAskOrchestrator、ConversationSession、ToolSet、VaultSkills、AnswerModels（14a，取后端）、ChatReducer（`toLlmMessages`）。
- **使用方**：AskViewModel。
- **是否有必要存在**：有。它把三个页面无关的决定移出 ViewModel，并拥有会话的生命周期。ViewModel 不再直接碰 `LlmMessage`。
- **问题与改法**：不是转发层：它增加了系统提示构造、路由选择和会话所有权。
- **关键代码**：

```kotlin
internal class AgentConversation(
    private val vault: Vault,
    private val models: AnswerModels,
    private val loop: AgentLoop,
    private val hybrid: HybridAskOrchestrator,
    private val tools: ToolSet,
    private val skills: VaultSkills,
) {
    fun ask(question: String, choice: ModelChoice, history: List<ChatMessage>): Flow<AgentEvent>
    suspend fun restore(messages: List<ChatMessage>)
    suspend fun reset()
}
```

ViewModel 在调用 `ask` 前已用 `models.backend(choice.model)` 判断过 `NoModel`、`ModelUnavailable`。`ask` 内部若取不到后端（模型在两次调用之间被删除），发 `AgentEvent.Error(LlmError.Failed(null))`。`history` 参数只用来算 `conversationUsesCloud`。

#### 新增 feature/agent/chat/ChatModels.kt 与 ChatReducer.kt

- **来源 -> 目标**：新增。`ChatRole`、`ChatToolCall`、`ChatMessage` 从 `AskViewModel.kt:57-81` 移来。`AskConversationSummary` 改名 `ConversationSummary` 移来。事件折叠逻辑从 `AskViewModel.kt:340-435` 的 `when (event)` 移来。`toLlmMessages` 从 `:757-806` 移来。
- **用途**：聊天消息的 domain 类型，和两个纯函数：把一个 `AgentEvent` 应用到正在流式生成的助手消息上；把页面消息转回模型历史（跳过出错消息和 `retrieve_context` 伪工具，工具结果按 `Tool '<name>' result:` 格式写）。
- **依赖**：llm、runtime 的 `AgentEvent`、core/model 的 `NoteId`。
- **使用方**：AskViewModel、AgentConversation、AskHistoryStore、ContextCompactor、AgentLoop、Ask UI 组件。
- **是否有必要存在**：有。这些类型被 domain、data、ui 三层使用，放在 ui 包会让 data 依赖 ui。
- **问题与改法**：
  - `separateNextThinking`（`:329`）是收集循环里的局部变量。工具调用开始后，下一段思考前要插入空行。纯函数拿不到这个局部变量。改为 `ChatMessage.pendingThinkingBreak`：`ToolCallStarted` 时设为 true，下一次非空思考增量时插入空行并清回 false。Store 不持久化这个字段。备选是让 reducer 返回 `Pair<ChatMessage, Boolean>`，调用方要自己保存第二个值，更难读，不选。
  - 工具结果匹配：循环保证 `callId` 非空后，只按 id 匹配，删除按名字回退（`:368-377`）。
- **关键代码**：

```kotlin
internal enum class ChatRole { User, Assistant }

internal data class ChatToolCall(
    val id: String,
    val toolName: String,
    val argumentsJson: String = "{}",
    val output: String? = null,
    val isError: Boolean = false,
    val isRunning: Boolean = false,
)

internal data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val thinking: String = "",
    val toolCalls: List<ChatToolCall> = emptyList(),
    val isStreaming: Boolean = false,
    val meta: InferenceTrace? = null,
    val error: LlmError? = null,
    val savedNoteId: NoteId? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val pendingThinkingBreak: Boolean = false,
)

internal data class ConversationSummary(
    val id: String,
    val vaultId: VaultId,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val modelId: String?,
    val thinkingEffort: String?,
)

internal fun ChatMessage.apply(event: AgentEvent): ChatMessage
internal fun ChatMessage.finishedOrNull(): ChatMessage?
internal fun List<ChatMessage>.toLlmMessages(): List<LlmMessage>
internal fun toolResultText(name: String, output: String, isError: Boolean): String
internal fun isToolResultText(content: String): Boolean
```

`finishedOrNull` 对应 `finalizeCancelledAssistant` 和 `cancel` 里重复的清理逻辑（`:577-588`、`:631-646`）：停止流式、把运行中的工具标为结束，内容全空时返回 null。

#### feature/ask/AskViewModel.kt

- **来源 -> 目标**：`feature/agent/ask/AskViewModel.kt` 与 `feature/agent/ask/AskUiState.kt`。
- **用途**：Ask 页面的状态和事件。管理模型选择、提问、流式更新消息、重试、取消、新对话、加载和删除历史、把回答存为笔记、启用和停用 skill。
- **依赖**：AnswerModel、AnswerModels、GeneratorAvailability、HybridStrategy、ModelChoice、ModelSource、ThinkingCapabilities、ThinkingEffort（14a）；history、runtime、sessions、tools 的类型；`NoteRepository`；`SettingsRepository`、`AppSettings`；Note、NoteId、NotePath、Vault。
- **使用方**：LoomaNavGraph（`:272-283`）、AskScreen、Ask 组件（`AskIssue`、`AskStatus`、`ChatMessage` 等）。
- **是否有必要存在**：有。
- **问题与改法**：

  依赖：
  - 两个构造函数。主构造用 `AskModelSettings`、`AskNoteSaver`、`HybridAsk` 三个只为测试的接口，副构造把 `NoteRepository`、`SettingsRepository` 包成匿名对象（`:142-166`）。三个接口和副构造全部删除（第 7、8 条）。
  - `history = NoopAskHistoryRepository`、`skills: SkillCatalog? = null`、`hybrid: HybridAsk? = null` 都有默认值或可空，nav 总是传全。改为必填，删除所有 `?.`/`?:` 分支。
  - 迁移后构造参数：`vault`、`conversation: AgentConversation`、`models: AnswerModels`、`preferences: AgentPreferences`、`history: AskHistoryStore`、`skills: VaultSkills`、`notes: NoteStore`。
  - 不再依赖 `SettingsRepository`（settings feature 的内部类，且全局仓库要删）。

  状态（UDF）：
  - `main` 把 `models`、`choice`、`conversations`、`skills` 都在 `init` 里 `collect` 后手动拷进同一个 `MutableStateFlow`（`:178-215`），`refreshModels` 又手动拷一次（`:224-233`）。改为私有 `MutableStateFlow<ChatState>` 只放页面自己产生的状态，其余用 `combine` 派生。
  - `picked`、`lastStored` 删除（见"Ask 模型选择只有一个数据源"）。
  - `compactionNotice: CompactionResult?` 改为 `compacted: Boolean`。
  - `displayIssue` 与 `modelUnavailable` 是派生值，保留为 getter。
  - `AskIssue.Timeout` 只在捕获 `TimeoutCancellationException` 时设置（`:658-662`）。agent、模型提供方和 `LocalModelSession` 里都没有 `withTimeout`，这个分支走不到。删除 `Timeout` 和该分支。字符串 `ask_timeout` 随之无人使用，可删。
  - `conversationEpoch`（`:174`）用来防止"加载旧对话"和"提问"交错。ViewModel 在 `Dispatchers.Main.immediate` 上运行，提问时已 `loadJob?.cancel()`，加载协程在 `ensureActive()` 之后到 `update` 之间没有挂起点，取消不会在中间插入。epoch 删除，只保留 `loadJob` 取消。

  流式处理：
  - 每个事件 `mutable.update { 拷贝整个消息列表 }`，这是合理的 UDF 做法，保留。消息变换改为调用 `ChatMessage.apply(event)`，ViewModel 只负责找到助手消息并替换。
  - 收到 `Finished` 或 `Error` 后保存对话；取消时先 `cancelAndJoin()`，再 `finishedOrNull()` 清理、`conversation.restore(messages)`、保存。
  - `start(phase, failure, streamingAssistantId, action)` 一个函数同时处理流式和保存两种任务，参数靠 `streamingAssistantId == null` 区分分支（`:648-684`）。拆成 `runTurn` 和 `saveMessage` 各自的 `launch`，公共部分只剩"busy 时拒绝"和"结束时 phase = Idle"。
  - `catch (error: Throwable) { if (error !is Exception && error !is LinkageError) throw error }`：`LinkageError` 是为了 LiteRT 原生库加载失败（`UnsatisfiedLinkError`）。这个应由 14a 的 LocalGenerator 转成 `LlmEvent.Failed`，ViewModel 只捕获 `Exception`。需要与 14a 对齐。

  一次性事件：无。打开笔记、管理模型都是 Route 回调。

- **关键代码**：

```kotlin
internal enum class AskIssue { Run, NoModel, ModelUnavailable, Save }

internal sealed interface AskStatus {
    data object Thinking : AskStatus
    data class ToolCalling(val toolName: String) : AskStatus
    data object Compacting : AskStatus
}

internal sealed interface AskPhase {
    data object Idle : AskPhase
    data class Running(val status: AskStatus = AskStatus.Thinking) : AskPhase
    data object Saving : AskPhase
}

internal data class AskUiState(
    val vaultName: String,
    val models: List<AnswerModel> = emptyList(),
    val choice: ModelChoice? = null,
    val messages: List<ChatMessage> = emptyList(),
    val phase: AskPhase = AskPhase.Idle,
    val compacted: Boolean = false,
    val issue: AskIssue? = null,
    val conversationId: String? = null,
    val conversations: List<ConversationSummary> = emptyList(),
    val skills: List<AgentSkill> = emptyList(),
) {
    val busy: Boolean get() = phase != AskPhase.Idle
    val saving: Boolean get() = phase is AskPhase.Saving
    val modelUnavailable: Boolean get() = /* 同 main */
    val displayIssue: AskIssue? get() = issue ?: AskIssue.ModelUnavailable.takeIf { modelUnavailable }
}

private data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val phase: AskPhase = AskPhase.Idle,
    val compacted: Boolean = false,
    val issue: AskIssue? = null,
    val conversationId: String? = null,
)

internal class AskViewModel(
    private val vault: Vault,
    private val conversation: AgentConversation,
    private val models: AnswerModels,
    private val preferences: AgentPreferences,
    private val history: AskHistoryStore,
    private val skills: VaultSkills,
    private val notes: NoteStore,
) : ViewModel() {
    private val chat = MutableStateFlow(ChatState())
    private val conversations = history.conversations(vault.id)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val choice = combine(models.models, preferences.askChoice, ::resolveChoice)

    val state: StateFlow<AskUiState> = combine(chat, models.models, choice, conversations, skills.skills) { c, m, choice, list, s ->
        AskUiState(vault.name, m, choice, c.messages, c.phase, c.compacted, c.issue, c.conversationId, list, s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AskUiState(vault.name))

    fun refreshModels()
    fun select(model: AnswerModel)
    fun setEffort(effort: ThinkingEffort)
    fun setStrategy(strategy: HybridStrategy)
    fun prepareSelectedModel()
    fun refreshSkills()
    fun setSkillEnabled(name: String, enabled: Boolean)
    fun ask(question: String)
    fun retry()
    fun cancel()
    fun newChat()
    fun loadConversation(conversationId: String)
    fun deleteConversation(conversationId: String)
    fun saveMessage(messageId: String, title: String)

    companion object {
        fun factory(
            vault: Vault,
            conversation: AgentConversation,
            models: AnswerModels,
            preferences: AgentPreferences,
            history: AskHistoryStore,
            skills: VaultSkills,
            notes: NoteStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AskViewModel(vault, conversation, models, preferences, history, skills, notes) }
        }
    }
}

internal fun resolveChoice(installed: List<AnswerModel>, stored: StoredChoice): ModelChoice?
```

`resolveChoice` 合并 `main` 的 `restoredChoice` 与 `keptChoice`：存的模型还在就用它（保留不支持的策略，与 `keepUnsupportedStrategy = true` 一致），否则取第一个已安装模型。`normalizeChoice` 留作它的私有辅助。

`ask` 和 `select` 等方法读当前选择时用 `state.value.choice`。`state` 是 `WhileSubscribed`，页面在前台时一定有订阅者。`ask` 在 `choice == null` 时设 `AskIssue.NoModel`，与 `main` 相同。

`refreshModels` 只调用 `models.refresh()`，再在 `choice` 可下载时 `prepareSelectedModel()`。列表更新由 `models.models` 流推送。`main` 里手动比较并拷贝 `installed()` 的代码删除（`:226-230`）。`models.installed()` 只读各提供方 `StateFlow.value`，与 `models.models` 的最新值相同，前提是 14a 的提供方在 `refresh` 后更新自己的 `StateFlow`（见"未证实"）。

`saveMessage` 调 `notes.create(title, FolderPath.Root, message.text, expected = vault.id)`。

`loadConversation` 读消息、`conversation.restore(loaded)`、更新 `chat`，对话记录了模型时调用 `preferences.setAskChoice(...)`。

`newChat`、`deleteConversation`（当前对话）先 `runJob?.cancelAndJoin()`，再 `conversation.reset()`，再清空 `chat`。

`retry` 去掉最后一条助手消息，用其余消息 `conversation.restore(...)`，再以最后一条用户消息重跑。

#### feature/ask/AskScreen.kt

- **来源 -> 目标**：`feature/agent/ask/AskRoute.kt`，函数改名 `AskRoute`，public。
- **用途**：Ask 页面骨架：顶栏（标题取第一条提问、skills、历史、新对话按钮）、底部输入框、空状态或对话列表、历史/skills/模型三个底部弹窗、存为笔记的对话框。保存中拦截返回。打开模型弹窗前先收起键盘，最多等 350 ms。
- **依赖**：AskViewModel、Ask 组件、`GeneratorAvailability`、`NoteId`、`R`、`LoomaIcon`、`LoomaTokens`。
- **使用方**：LoomaNavGraph。
- **是否有必要存在**：有。
- **问题与改法**：
  - 它是 app 层调用的唯一入口，按 home 的做法命名 `AskRoute(viewModel, ...)`，public。其余组件 `internal`。页面内部状态（弹窗开关、保存目标）放在这里，没有再拆一层无状态 `AskScreen`：拆出来只是把十几个回调原样传下去（第 8 条）。
  - `LoomaIcon(R.drawable.x, desc)` 改为 `Icon(painterResource(R.drawable.x), desc)`。
  - `compacted = state.compactionNotice != null` 改为 `state.compacted`。
  - `LaunchedEffect(model) { model.refreshModels() }` 保留：进入页面刷新模型状态是一个 UI 事件。
- **关键代码**：

```kotlin
@Composable
fun AskRoute(
    viewModel: AskViewModel,
    onNavigateUp: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    onManageModels: () -> Unit,
)
```

`AskViewModel` 是 `internal`。Kotlin 不允许 public 函数暴露 internal 参数类型，所以 `AskRoute` 也是 `internal`。app 层与 agent 在同一 Gradle 模块，`internal` 可见。`第 14 步` 把 `HomeRoute` 写成 public，两边的可见性约定需要统一。

#### feature/ask/components/AskAnswer.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskAnswer.kt`。
- **用途**：空状态（vault 名、无模型时的入口）和对话列表。用户气泡、助手消息（Markdown 正文、可折叠思考、工具调用列表、来源与路由原因标签、存为笔记和打开已存笔记）、问题横幅（重试、管理模型）、自动滚到底。
- **依赖**：`LlmError`、`NoteId`、`AskIssue`、`AskStatus`、`ChatMessage`、`ChatRole`、`ChatToolCall`、`DelayedLoadingIndicator`、`ErrorBanner`、`LoomaIcon`、`PageMaxWidth`、`pageMargin`、`LoomaMarkdown`、`MarkdownDensity`、`LoomaTheme`。
- **使用方**：AskScreen。
- **是否有必要存在**：有。
- **问题与改法**：
  - import 改为 `feature.agent.chat.*`、`feature.agent.llm.LlmError`、`core.ui.components.*`、`core.ui.markdown.*`、`core.ui.theme.*`。
  - `LoomaIcon` 改为 `Icon(painterResource(..))`。
  - `onRetry = onRetry.takeIf { issue == AskIssue.Run || issue == AskIssue.Timeout }`（`:279`）去掉 `Timeout`。`AskIssueBanner` 的 `AskIssue.Timeout -> R.string.ask_timeout` 分支删除。
  - `toolActionLabel` 按工具名映射文案，工具名硬编码在 UI。工具名常量在各工具的 `companion object` 里，改为引用 `ReadNoteTool.TOOL_NAME` 等，保证改名时编译报错。
- **关键代码**：无签名变化。

#### feature/ask/components/AskComposer.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskComposer.kt`。
- **用途**：底部输入框，最长 1000 字（`AskQuestionLimit`），发送/停止按钮，模型选择 chip（模型名 + 思考强度）。
- **依赖**：`ModelChoice`、`ThinkingEffort`、`LoomaIcon`、`PageMaxWidth`、`pageMargin`、`LoomaTokens`。
- **使用方**：AskScreen。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import（`ThinkingEffort` 来自 `llm`，`ModelChoice` 来自 14a），`LoomaIcon` 改 `Icon(painterResource(..))`。
- **关键代码**：无。

#### feature/ask/components/AskHistorySheet.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskHistorySheet.kt`。
- **用途**：历史对话底部弹窗：标题、更新时间、当前对话标记、删除。
- **依赖**：`AskConversationSummary`、`LoomaIcon`、`formatDateTime`、`LoomaTokens`。
- **使用方**：AskScreen。
- **是否有必要存在**：有。
- **问题与改法**：`AskConversationSummary` 改为 `ConversationSummary`。`formatDateTime` 从 `core/ui/format` import。`LoomaIcon` 同上。
- **关键代码**：无。

#### feature/ask/components/AskLabels.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskLabels.kt`。
- **用途**：模型来源、思考强度、混合策略、推理来源、路由原因到字符串资源的映射；模型显示名和描述；`SwapText`、`SwapIcon` 两个带切换动画的小组件。
- **依赖**：`AnswerModel`、`HybridStrategy`、`ModelSource`、`ThinkingEffort`、`InferenceOrigin`、`InferenceTrace`、`RouteReason`、`LoomaIcon`。
- **使用方**：AskComposer、AskModelSheet、AskAnswer。`feature/models` 不使用（`git grep` 确认）。
- **是否有必要存在**：有。
- **问题与改法**：
  - 文件名叫 Labels，但放了两个动画组件。`SwapText`、`SwapIcon` 被两个文件使用（AskComposer、AskModelSheet），给"带交叉淡入的文字/图标切换"命名，有必要存在。原样保留在本文件，不另建文件。
  - 若 14a 的模型设置页也需要模型名映射（`nameRes`、`displayLabel`），把这几个函数移到 14a 的模型 ui 包，Ask 从那里 import。目前没有这个需要。
- **关键代码**：无。

#### feature/ask/components/AskModelSheet.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskModelSheet.kt`。
- **用途**：模型选择底部弹窗，两页：模型滚轮（含可下载、下载中、不可用状态和"管理模型"入口）和思考强度页；混合模型额外有策略选择。
- **依赖**：`AnswerModel`、`GeneratorAvailability`、`HybridStrategy`、`ModelChoice`、`ThinkingEffort`、`LoomaIcon`、`LoomaTokens`。
- **使用方**：AskScreen。
- **是否有必要存在**：有。
- **问题与改法**：无，原样迁移，只改 package/import，`LoomaIcon` 改 `Icon(painterResource(..))`。
- **关键代码**：无。

#### feature/ask/components/AskSkillsSheet.kt

- **来源 -> 目标**：`feature/agent/ask/components/AskSkillsSheet.kt`。
- **用途**：skills 底部弹窗：名字、描述、内置/自定义标记、启用开关。
- **依赖**：`AgentSkillSummary`、`LoomaIcon`、`LoomaTokens`。
- **使用方**：AskScreen。
- **是否有必要存在**：有。
- **问题与改法**：`AgentSkillSummary` 改为 `skills.AgentSkill`。`LoomaIcon` 同上。
- **关键代码**：无。

#### 新增 feature/agent/AgentModule.kt

- **来源 -> 目标**：新增。取代 `LoomaApp.kt:118-150` 的 `llmSessionManager`、`agentRuntimeExecutor`、`hybridAsk`、`askHistoryRepository`、`skillCatalog`、`askToolsProvider`，以及 14a 负责的模型相关字段。
- **用途**：agent feature 的装配点。持有数据库、偏好、历史、循环、编排器和 14a 的模型提供方。每次打开 Ask 页面，为该 vault 构造工具集、skills 和会话，返回 ViewModel factory。
- **依赖**：core/vault、core/note、core/index、core/localmodel（交给 14a）、search.api、HttpClient（交给 14a）。
- **使用方**：LoomaApp、LoomaNavGraph。
- **是否有必要存在**：有。架构规则 第 3 条。
- **问题与改法**：模型部分的构造参数和字段由 14a 补充。本节只写 runtime 与 Ask 需要的部分。
- **关键代码**：

```kotlin
class AgentModule(
    private val context: Context,
    private val notes: NoteStore,
    private val index: NoteIndex,
    private val searcher: NoteSearcher,
    private val retriever: VaultRetriever,
    private val isOnline: () -> Boolean,
    /* 14a: modelSession, httpClient, firebaseConfigured */
) {
    private val database by lazy { AgentDatabase.build(context) }
    internal val preferences by lazy { AgentPreferences(context) }
    private val history by lazy { AskHistoryStore(database.askHistoryDao()) }
    private val loop = AgentLoop()
    internal val answerModels: AnswerModels get() = TODO("14a")
    private val hybridBackends: HybridBackends get() = TODO("14a: FirebaseHybridModelProvider")
    private val hybrid by lazy { HybridAskOrchestrator(loop, hybridBackends, retriever, isOnline) }

    internal fun askFactory(vault: Vault): ViewModelProvider.Factory {
        val skills = VaultSkills(vault)
        val tools = ToolSet(
            listOf(
                SemanticSearchTool(vault, retriever),
                ReadNoteTool(vault, notes),
                ListNotesTool(vault, index),
                KeywordSearchTool(vault, index, searcher),
                NoteLinksTool(vault, notes, index),
                CreateNoteTool(vault, notes),
                LoadSkillTool(skills),
            ),
        )
        val conversation = AgentConversation(vault, answerModels, loop, hybrid, tools, skills)
        return AskViewModel.factory(vault, conversation, answerModels, preferences, history, skills, notes)
    }
}
```

工具顺序与 `main` 相同（`LoomaApp.kt:139-147`），它决定了提示里工具清单的顺序。

`askFactory` 在 nav entry 的 `viewModel(factory = ...)` 里调用。Compose 每次重组都会调用它，但 factory 只在 ViewModel 首次创建时被使用，多出来的 `VaultSkills`、`ToolSet` 只是几个轻量对象，没有副作用（`VaultSkills` 构造时不读盘）。如果想避免，在 entry 里 `remember(vault.id) { app.agent.askFactory(vault) }`。

app 层（`LoomaNavGraph` 的 `entry<LoomaRoute.Ask>`）：

```kotlin
val model: AskViewModel = viewModel(factory = remember(active.id) { app.agent.askFactory(active) })
AskRoute(
    viewModel = model,
    onNavigateUp = { if (backStack.size > 1) backStack.removeLastOrNull() },
    onOpenNote = { backStack.add(LoomaRoute.Note.from(it)) },
    onManageModels = { if (backStack.lastOrNull() == LoomaRoute.Ask) backStack.add(LoomaRoute.ModelSettings) },
)
```

### 对外契约

#### 本区域对其他区域暴露

agent 没有 `api` 包。没有其他 feature 消费 agent。对 app 只暴露 `AgentModule`、`AgentModule.askFactory`、`AskRoute`（后两者 `internal`，同模块可见）。

#### 本区域对 14a（同 feature）提供

```kotlin
package com.example.looma.feature.agent.llm
internal enum class ThinkingEffort { Off, Low, Medium, High }
internal data class ToolSpec(...)
internal interface LlmRuntimeBackend { ... }
internal sealed interface LlmEvent { ... }
internal data class LlmMessage(...); internal data class LlmGenerateRequest(...)
internal sealed interface LlmError { ... }; internal class LlmException(val error: LlmError) : Exception()
internal data class ContextLimits(val maxInputTokens: Int, val maxOutputTokens: Int)
internal enum class InferenceOrigin { OnDevice, Cloud, LocalFile }
internal enum class RouteReason { ... }
internal data class InferenceTrace(val origin: InferenceOrigin, val reason: RouteReason? = null)
internal suspend fun Flow<LlmEvent>.collectText(): Result<String>
internal object TokenEstimator { fun text(value: String?): Int; fun message(m: LlmMessage): Int; fun conversation(s: String?, ms: List<LlmMessage>): Int }
internal class ThinkingStreamParser { fun feed(chunk: String): Pair<String, String>; fun flush(): Pair<String, String> }

package com.example.looma.feature.agent.runtime
internal interface HybridBackends {
    val cloud: LlmRuntimeBackend
    suspend fun isOnDeviceReady(): Boolean
    fun answerOnDevice(systemInstruction: String, prompt: String): Flow<LlmEvent>
}

package com.example.looma.feature.agent.data
internal class AgentPreferences(context: Context) {
    val askModelId: Flow<String?>
    suspend fun setAskModelId(id: String?)
}
```

#### 本区域消费 14a（同 feature）

```kotlin
internal enum class ModelSource { Hybrid, Local, Api }
internal enum class HybridStrategy { Auto, OnDevice, Cloud }
internal sealed interface GeneratorAvailability { Ready; Downloadable; Downloading; NeedsImport; Unavailable }
internal data class AnswerModel(id, source, efforts, defaultEffort, availability, strategies, defaultStrategy, displayName, description)
internal data class ModelChoice(val model: AnswerModel, val effort: ThinkingEffort, val strategy: HybridStrategy?)
internal object ThinkingCapabilities { fun clampEffort(model: AnswerModel, preferred: ThinkingEffort?): ThinkingEffort }
internal interface ModelProvider {              // 原 LlmBackendProvider
    val models: StateFlow<List<AnswerModel>>
    fun refresh()
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit>
}
internal class AnswerModels(providers: List<ModelProvider>) {
    val models: Flow<List<AnswerModel>>
    fun refresh()
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit>
}
// FirebaseHybridModelProvider : ModelProvider, HybridBackends
```

`AnswerModels.installed()` 在新 ViewModel 里不再使用。14a 若无其他调用方可删除。

#### 本区域消费 search.api

```kotlin
package com.example.looma.feature.search.api

// NoteSearchMatch、NoteSearchHit 及其片段类型：原 domain/search/NoteSearch.kt 原样移入，字段不变。
// KeywordSearchTool 读 match.id、hit.titleMatch?.text、hit.tagMatches[].text、hit.matches[].text。

interface NoteSearcher {
    suspend fun search(vault: Vault, query: String, limit: Int): List<NoteSearchMatch>
}

data class SemanticPassage(val id: NoteId, val section: String, val excerpt: String, val similarity: Double)
data class RetrievedPassage(val path: NotePath, val section: String, val text: String)

sealed class RetrievalUnavailable : Exception() {
    class ModelMissing : RetrievalUnavailable()
    class IndexMissing : RetrievalUnavailable()
    class VaultChanged : RetrievalUnavailable()
    class ModelBusy : RetrievalUnavailable()
}

interface VaultRetriever {
    suspend fun semanticPassages(vault: Vault, query: String, limit: Int): List<SemanticPassage>  // 失败抛 RetrievalUnavailable
    suspend fun passagesFor(vault: Vault, question: String): List<RetrievedPassage>            // 语义优先、关键字回退，最多 6 段，不抛
}
```

名字和字段由 search 区域最终决定。agent 只要求：候选由 search 自己从 `NoteIndex` 取；语义失败的四种原因可区分；`passagesFor` 不按 token 裁剪。

#### 本区域消费 core

- core/vault：`Vault`、`VaultId`（只用类型，不再调用 `VaultRepository`）。
- core/note：`NoteStore.read`、`NoteStore.create`、`Note`、`VaultFileException`、`VaultFileFailure`。
- core/index：`NoteIndex.listCached`、`NoteIndex.wikiContext`、`NoteEntry`。
- core/model：`NoteId`、`NotePath`、`FolderPath`、`WikiContext`。
- `:markdown-core`：`MarkdownIndex`。
- core/ui：`ErrorBanner`、`DelayedLoadingIndicator`、`PageMaxWidth`、`pageMargin`、`LoomaMarkdown`、`MarkdownDensity`、`formatDateTime`、`LoomaTheme`、`LoomaTokens`。

### 反向依赖与可行性

| `main` 文件 | 被 import 的符号 | 违反的规则 | 打破办法 |
|---|---|---|---|
| `data/index/NoteIndexDatabase.kt:7-9` | `AskConversationEntity`、`AskHistoryDao`、`AskMessageEntity` | core 依赖 feature | 表移到 `AgentDatabase`（`looma_agent.db`）。第 7 步已从 core/index 删除 |
| `data/settings/SettingsRepository.kt` | `data.assistant.ModelChoice`、`ThinkingEffort` | settings 依赖 agent 内部 | 字段移到 `AgentPreferences`，settings 侧删除（`第 18 步` 已定） |
| `feature/ask/AskViewModel.kt:32-33` | `SettingsRepository`、`AppSettings` | agent 依赖 settings 内部 | 改用 `AgentPreferences` |
| `data/assistant/tools/SemanticSearchTool.kt:4-8` | `SemanticSearchRepository`、`SemanticIndexMissingException`、`SemanticModelMissingException`、`SemanticVaultChangedException` | agent 依赖 search 非 api | 改用 `search.api.VaultRetriever`、`RetrievalUnavailable` |
| `data/assistant/tools/SemanticSearchTool.kt:3` | `data.inference.LocalModelBusyException` | 方向合法（feature -> core/localmodel），但让 agent 知道 search 的内部原因 | search 转成 `RetrievalUnavailable.ModelBusy` |
| `data/assistant/tools/VaultToolSupport.kt:9-10` | `domain.search.NoteSearchMatch`、`SearchableNote` | agent 依赖 search 非 api（domain/search 迁到 search） | `NoteSearchMatch` 放进 `search.api`；`SearchableNote` 不再出现在 agent |
| `data/assistant/hybrid/HybridAskOrchestrator.kt`（经 LoomaApp 注入） | `VaultPassageRetriever`、`VaultPassage` | agent 依赖 search 非 api | 改用 `search.api.VaultRetriever.passagesFor` |
| `data/assistant/hybrid/VaultPassageRetriever.kt:3` | `runtime.TokenEstimator` | search 依赖 agent | 预算裁剪移到 `HybridAskOrchestrator.budgeted`，search 不再需要它 |
| `data/assistant/hybrid/HybridAskOrchestrator.kt:4-7` | `FirebaseHybridModelProvider`、`HybridRoutingPolicy`、`RouteSignals`、`RouteTarget` | 同 feature，但 domain 依赖具体 data 类 | `HybridBackends` 接口；路由决策移到 `runtime/HybridRouting.kt` |
| `data/assistant/skills/*.kt` | `tools.AgentSkillDetail`、`tools.AgentSkillSummary`、`tools.SkillCatalog` | 同 feature 包间互相依赖 | skill 类型移到 skills 包 |
| 14a 全部提供方 | `runtime.*`、`tools.ToolSpec` | 同 feature，data 依赖 runtime 内部 | 共享类型移到 `llm` 包，双方只依赖 `llm` |
| `data/assistant/AnswerModel.kt:3` | `runtime.LlmRuntimeBackend` | 同上 | 改 import `llm.LlmRuntimeBackend` |

没有可行性阻碍。以下几处需要和其他区域对齐，不对齐也能编译，但会多出一层适配：
- search 必须把 `NoteSearchMatch`、`NoteSearchHit`、`TextMatch`（原 `domain/search/NoteSearch.kt`）放进 `api` 包。如果 search 不愿暴露这些类型，KeywordSearchTool 改为接收 search 预先格式化的结果。
- 14a 的 `FirebaseHybridModelProvider` 要实现 `HybridBackends`，并把 `HybridRoutingPolicy` 的决策部分交给本节。
- 14a 的 `ModelCatalog` 要改用 `AgentPreferences.askModelId`。

### 验证

1. 编译：在 `android/` 下运行 `.\gradlew.bat :app:assembleDebug`。Room 会生成 `app/schemas/com.example.looma.feature.agent.data.AgentDatabase/1.json`。
2. 依赖方向（都应无结果）：
   - `git grep -nE "import com.example.looma.(data\.assistant|feature\.ask|data\.settings)" -- app/src/main/java/com/example/looma/feature/agent`
   - `git grep -n "import com.example.looma.feature.search" -- app/src/main/java/com/example/looma/feature/agent | Select-String -NotMatch "feature.search.api"`
   - `git grep -nE "import com.example.looma.feature\.agent\.(tools|data|ask)|import android\.|import androidx\.(room|datastore)" -- app/src/main/java/com/example/looma/feature/agent/llm app/src/main/java/com/example/looma/feature/agent/runtime app/src/main/java/com/example/looma/feature/agent/chat`
   - `git grep -n "feature.agent" -- app/src/main/java/com/example/looma/feature/search app/src/main/java/com/example/looma/core`
   - `git grep -nE "NoopAskHistoryRepository|AgentRuntimeExecutor|LlmSessionManager|SkillCatalog|VaultToolGateway|ToolsProvider" -- app/src/main/java`
3. 装机前先卸载旧版本（库和 DataStore 文件都换了）。在 app 上确认：
   - Ask 页面外观与 `main` 一致。模型 chip 显示上次选择的模型和思考强度。
   - 选一个模型，离开 Ask 再回来，选择保留。在模型设置页改默认模型，回到 Ask 后 chip 跟着变。
   - 问"列出我的笔记"，看到 `list_notes` 工具调用和结果。问"新建一篇叫 test 的笔记"，`create_note` 成功，Notes 页出现该笔记。
   - 回答中途点停止，消息停在已输出的位置，不报错。再提问正常。
   - 历史弹窗里出现刚才的对话。新对话后从历史打开它，消息和模型恢复。删除它，列表消失。
   - 会话泄漏修复：在 Ask 里说"记住数字 42"，切到 Notes 再回到 Ask（页面为空），问"我刚才让你记住什么数字"，模型不应答出 42。`main` 上同样步骤会答出 42。
   - skills 弹窗切换启用，vault 的 `.looma/skills-disabled.txt` 随之变化。
   - 混合模型（Firebase 已配置时）：Auto 策略下简单英文问题走端侧，回答带 `[[笔记]]` 引用和"端侧"标签；离线时也能端侧回答。
   - 存为笔记：对话框确认后，按钮变为"打开笔记"，点击跳到该笔记。

### 未证实

- 会话泄漏的复现步骤是按代码推出的：单例 `LlmSessionManager`（`LoomaApp.kt:118`）、`ensureSession` 不清历史、`selectDrawerDestination` 清空返回栈。没有在设备上跑过。
- `AskIssue.Timeout` 不可达的判断基于 `git grep withTimeout` 在 `data/assistant`、`data/inference`、`feature/ask` 里只找到 `AskScreen` 的 `withTimeoutOrNull`（它不抛异常）。如果 Ktor 或 Firebase SDK 内部抛出 `TimeoutCancellationException` 并穿透到 ViewModel，这个分支才会走到。没有核对 SDK 源码。
- `refreshModels` 删掉手动拷贝后，模型列表仍能更新，前提是 14a 各提供方在 `refresh()` 后更新自己的 `models` StateFlow。`LocalGenerator.refresh` 的实现没有读。
- sync 是否同步 `<vault>/.looma/skills/` 和 `skills-disabled.txt`，取决于 `SyncFileFilter`，没有读。如果同步，未加锁的写入可能与同步下载冲突。
- `catch LinkageError` 的来源推断为 LiteRT 原生库加载失败，没有在 LocalGenerator 里确认它是否已自己捕获。
- `ChatMessage.pendingThinkingBreak` 不持久化后，加载旧对话再继续时第一段思考前不会多一个空行分隔。这与 `main` 一致（`main` 的 `separateNextThinking` 也是每轮重置），但没有对比实际显示。
- `第 14 步` 把 `HomeRoute` 写成 public，没有核对 `HomeViewModel` 在那里是否也是 public。本节按 `AskViewModel` 为 `internal` 写，`AskRoute` 因此是 `internal`。

---

## 第 18 步：settings

本步把 `data/settings/` 拆散到各个拥有者，把 `feature/settings/` 缩成三件事：外观配置、语言切换、设置总页和关于页。总页只排版分组，每组的内容来自提供方 feature 的 slot 或一个导航回调。

前置：`core/ui/theme`（含 `ThemePreset`）、`core/vault`、`feature/vault` 已迁移。`feature/note`、`feature/sync`、`feature/imagebed`、`feature/search`、`feature/agent` 各自的配置存储在它们的章节里落地，本章只规定字段去向和 slot 签名。

不属于本章、只需移走的文件：

| main 文件 | 去向 |
|---|---|
| `feature/settings/SemanticSearchSettingsScreen.kt`、`SemanticSearchSettingsViewModel.kt` | `feature/search` |
| `feature/settings/SyncSettingsScreen.kt`、`SyncSettingsViewModel.kt`、`SyncConfigSheet.kt`、`SyncPreviewSheet.kt` | `feature/sync` |
| `feature/settings/ImageBedSettingsScreen.kt`、`ImageBedSettingsViewModel.kt`、`ImageBedConfigSheet.kt` | `feature/imagebed` |
| `feature/settings/S3SettingsComponents.kt` | sync 和 imagebed 共用，见 sync / imagebed 章节 |
| `data/settings/S3CredentialCipher.kt` | `core/security/CredentialCipher`，见 core/security 章节 |

### 1. 字段去向总表

#### 1.1 `AppSettings` 字段

"读取方"和"写入方"来自 `git grep main -- app/src/main/java`，排除 `data/settings/` 自身。

| 字段 | main 读取方 | main 写入方 | 目标拥有者 | 新家 |
|---|---|---|---|---|
| `dynamicColor` | `MainActivity.kt:43`，`SettingsScreen.kt:143` | `SettingsViewModel.setDynamicColor`、`setThemePreset`（顺带关掉） | settings | `feature/settings/api/Appearance.dynamicColor`，存 `feature/settings` 的 `looma_settings_appearance` DataStore |
| `themePreset` | `MainActivity.kt:44`，`SettingsScreen.kt:230/239/360` | `SettingsViewModel.setThemePreset` | settings | 类型已在 `core/ui/theme/ThemePreset`；值存 `Appearance.preset`，同上 DataStore |
| `keepEmptyNotes` | `NoteViewModel.kt:124`，`SettingsScreen.kt:270` | `SettingsViewModel.setKeepEmptyNotes` | note | `feature/note` 编辑器偏好 DataStore（`looma_note_editor`） |
| `showInlineTitle` | `NoteViewModel.kt:109`（再经 `NoteUiState` 给 `NoteScreen`），`SettingsScreen.kt:279` | `SettingsViewModel.setShowInlineTitle` | note | 同上 |
| `toolbarOrder` | `NoteViewModel.kt:110`，`SettingsScreen.kt:376` | `SettingsViewModel.setToolbarOrder` | note | 同上。`ToolbarItem`/`ToolbarOrder` 随 note 章节迁到 `feature/note` |
| `imageUploadTarget` | `ImageUploader.kt:66`，`ImageBedSettingsScreen.kt:233/295`，`SettingsScreen.kt:392` | `ImageBedSettingsViewModel` | imagebed | `feature/imagebed` 的 DataStore（`looma_imagebed`） |
| `imageBed`（`S3ImageBedConfig`） | `ImageUploader.kt:74`，`ImageBedSettingsScreen.kt` 多处，`SettingsScreen.kt:396-399`；`NoteViewModel.kt:238` 把整个 `AppSettings` 传给 `ImageUploader.upload` | `ImageBedSettingsViewModel`（`setS3ImageBed`、`updateS3ImageBedOptions`） | imagebed | 同上。`S3ImageBedConfig`、`ImageLinkFormat`、`ImageUploadTarget`（原 `ImageUploadSettings.kt`）整体迁到 `feature/imagebed`。note 改为调用 `ImageInserter`，不再拿配置 |
| `s3CredentialsUnavailable` | `ImageBedSettingsScreen.kt:115/189/287/401`，`SettingsScreen.kt:394` | 由解密失败派生 | imagebed | imagebed 配置流的派生字段 |
| `embeddingBackend` | `SemanticSearchRepository.kt:52/70/424`；`SemanticSearchSettingsViewModel.kt:26` 经 repository 读 | `SemanticSearchRepository.kt:75` | search | `feature/search` 的 DataStore（`looma_search_prefs`） |
| `isLoaded` | `ImageBedSettingsViewModel.kt:46`（再到 `ImageBedSettingsScreen.kt:211/224/240`） | 映射时恒为 `true` | imagebed | 删除字段。imagebed 的 ViewModel 用 `stateIn` 初值 `null` 表示未加载 |
| `syncConfig`（`S3SyncConfig`） | `SyncRepository.kt:78/141/144/168/171/199/202/266` | `SyncSettingsViewModel.kt:85` | sync | `feature/sync` 的 DataStore（`looma_sync_prefs`）。`S3SyncConfig`（原 `SyncSettings.kt`）迁到 `feature/sync` |
| `syncCredentialsUnavailable` | `SyncRepository.kt:79/141/168/199/266` | 由解密失败派生 | sync | sync 配置流的派生字段 |
| `askModelId` | `LoomaApp.kt:106`（给 `LoomaModelSettingsRepository.defaultModel`），`AskViewModel.kt:196/204` | `AskViewModel.kt:160/266`（`setAskModel`），`LoomaApp.kt:107`（`setAskModelId`） | agent | `feature/agent` 的 DataStore（`looma_agent_prefs`） |
| `askEffort` | `AskViewModel.kt:197/204` | 同上 | agent | 同上 |
| `askStrategy` | `AskViewModel.kt:198/204` | 同上 | agent | 同上 |

`AppSettings.kt` 里的另外两个类型：

| 类型 | main 使用方 | 新家 |
|---|---|---|
| `ThemePreset` | `ui/theme/*`，`SettingsDialogs.kt`，`SettingsScreen.kt`，`SettingsViewModel.kt` | 已在 `core/ui/theme` |
| `AppLanguage` | 只有 `AppLocale.kt`、`SettingsDialogs.kt`、`SettingsScreen.kt` | `feature/settings/data/AppLocale.kt`，见第 3 节 |

#### 1.2 `SettingsPreferences` 的 DataStore key

main 全部 key 都在一个文件 `looma_settings_preferences` 里。拆分后各 feature 用新文件名。key 名字照抄，方便核对。

| key 名 | 常量 | 字段 | 新家 |
|---|---|---|---|
| `key_dynamic_color` | `KEY_DYNAMIC_COLOR` | dynamicColor | settings `looma_settings_appearance` |
| `key_theme_preset` | `KEY_THEME_PRESET` | themePreset | settings `looma_settings_appearance` |
| `key_keep_empty_notes` | `KEY_KEEP_EMPTY_NOTES` | keepEmptyNotes | note `looma_note_editor` |
| `key_show_inline_title` | `KEY_SHOW_INLINE_TITLE` | showInlineTitle | note `looma_note_editor` |
| `key_toolbar_order` | `KEY_TOOLBAR_ORDER` | toolbarOrder | note `looma_note_editor` |
| `key_image_upload_target` | `KEY_IMAGE_UPLOAD_TARGET` | imageUploadTarget | imagebed `looma_imagebed` |
| `key_s3_endpoint` | `KEY_S3_ENDPOINT` | imageBed.endpoint | imagebed |
| `key_s3_region` | `KEY_S3_REGION` | imageBed.region | imagebed |
| `key_s3_bucket` | `KEY_S3_BUCKET` | imageBed.bucket | imagebed |
| `key_s3_access_key` | `KEY_S3_ACCESS_KEY` | 明文旧 key，只供 `migrateS3Credentials` 迁移 | 删除 |
| `key_s3_secret_key` | `KEY_S3_SECRET_KEY` | 同上 | 删除 |
| `key_s3_credentials_v1` | `KEY_S3_CREDENTIALS_V1` | imageBed.accessKey/secretKey 密文 | imagebed，经 `core/security/CredentialCipher` 加解密 |
| `key_s3_path_prefix` | `KEY_S3_PATH_PREFIX` | imageBed.pathPrefix | imagebed |
| `key_s3_public_base_url` | `KEY_S3_PUBLIC_BASE_URL` | imageBed.publicBaseUrl | imagebed |
| `key_s3_path_style` | `KEY_S3_PATH_STYLE` | imageBed.pathStyle | imagebed |
| `key_s3_public_read` | `KEY_S3_PUBLIC_READ` | imageBed.publicRead | imagebed |
| `key_s3_naming_template` | `KEY_S3_NAMING_TEMPLATE` | imageBed.namingTemplate | imagebed |
| `key_s3_link_format` | `KEY_S3_LINK_FORMAT` | imageBed.linkFormat | imagebed |
| `key_s3_custom_link_template` | `KEY_S3_CUSTOM_LINK_TEMPLATE` | imageBed.customLinkTemplate | imagebed |
| `key_s3_url_suffix` | `KEY_S3_URL_SUFFIX` | imageBed.urlSuffix | imagebed |
| `key_s3_encode_url` | `KEY_S3_ENCODE_URL` | imageBed.encodeUrl | imagebed |
| `key_s3_overwrite_existing` | `KEY_S3_OVERWRITE_EXISTING` | imageBed.overwriteExisting | imagebed |
| `key_s3_compress_enabled` | `KEY_S3_COMPRESS_ENABLED` | imageBed.compressEnabled | imagebed |
| `key_s3_compress_quality` | `KEY_S3_COMPRESS_QUALITY` | imageBed.compressQuality（读时 `coerceIn(10, 100)`） | imagebed |
| `key_s3_convert_to_webp` | `KEY_S3_CONVERT_TO_WEBP` | imageBed.convertToWebp | imagebed |
| `key_sync_s3_endpoint` | `KEY_SYNC_S3_ENDPOINT` | syncConfig.endpoint | sync `looma_sync_prefs` |
| `key_sync_s3_region` | `KEY_SYNC_S3_REGION` | syncConfig.region | sync |
| `key_sync_s3_bucket` | `KEY_SYNC_S3_BUCKET` | syncConfig.bucket | sync |
| `key_sync_s3_credentials_v1` | `KEY_SYNC_S3_CREDENTIALS_V1` | syncConfig.accessKey/secretKey 密文（别名 `SYNC_KEY_ALIAS`） | sync，经 `CredentialCipher` |
| `key_sync_s3_remote_prefix` | `KEY_SYNC_S3_REMOTE_PREFIX` | syncConfig.remotePrefix | sync |
| `key_sync_s3_path_style` | `KEY_SYNC_S3_PATH_STYLE` | syncConfig.pathStyle | sync |
| `key_embedding_backend` | `KEY_EMBEDDING_BACKEND` | embeddingBackend | search `looma_search_prefs` |
| `key_ask_model` | `KEY_ASK_MODEL` | askModelId | agent `looma_agent_prefs` |
| `key_ask_effort` | `KEY_ASK_EFFORT` | askEffort | agent |
| `key_ask_strategy` | `KEY_ASK_STRATEGY` | askStrategy | agent |

语言没有 DataStore key。AppCompat 通过 Manifest 里的 `AppLocalesMetadataHolderService`（`autoStoreLocales = true`，已在 main 的 Manifest 确认）自己持久化。

### 2. 文件迁移

按依赖顺序：先共享组件，再 settings 自己的数据，最后页面。

#### `ui/components/SectionHeader.kt`

- **来源 -> 目标**：`ui/components/SectionHeader.kt` -> `core/ui/components/SectionHeader.kt`。架构规则 的已迁移列表里没有它，在本步补上。共享文件变更，单独说明。
- **用途**：分组标题。`SectionHeaderDefaults` 给出组间距 `GroupGap` 和标题到内容的 `ContentGap`。
- **依赖**：无项目内依赖。
- **使用方**：`feature/home/components/HomeFilesGrid.kt`、`HomeSearchResults.kt`，`feature/models/ApiConnectionEditScreen.kt`、`ApiConnectionsScreen.kt`、`LocalModelsScreen.kt`、`ModelSettingsScreen.kt`，`feature/note/components/BacklinksSection.kt`，`feature/settings/AboutScreen.kt`、`ImageBedSettingsScreen.kt`、`SemanticSearchSettingsScreen.kt`、`SettingsComponents.kt`、`SyncSettingsScreen.kt`。
- **是否有必要存在**：有。7 个 feature 共用。
- **问题与改法**：无，原样迁移，只改 package/import。

#### `feature/settings/SettingsComponents.kt`

- **来源 -> 目标**：-> `core/ui/components/SettingsList.kt`。
- **用途**：设置页列表的统一样式。`SettingsGroup` 是"标题加分段列表"，`SettingsRow` 和 `SettingsSwitchRow` 是分段列表项，颜色统一用 `LoomaTokens.colors.card`。`rememberExpandedSheetState` 是只允许 Hidden 和 Expanded 两态的底部表单状态。
- **依赖**：`SectionHeader`、`SectionHeaderDefaults`、`LoomaTokens`。
- **使用方**：
  - `SettingsGroup`、`SettingsRow`、`SettingsSwitchRow`：`SettingsScreen.kt`，`SyncConfigSheet.kt:153`，`ImageBedConfigSheet.kt:154/163`。
  - `rememberExpandedSheetState`：`SettingsSheets.kt:124`，`SyncConfigSheet.kt:89`，`SyncPreviewSheet.kt:50`，`ImageBedConfigSheet.kt:92`，`ImageBedSettingsScreen.kt:630`。
  - 迁移后还会被 `feature/vault`、`feature/note`、`feature/sync`、`feature/imagebed` 的设置 slot 使用。
- **是否有必要存在**：有。它们给多处使用的设置列表样式命名，并约束了 sheet 状态。
- **问题与改法**：
  - 当前在 `feature/settings` 里且是 `internal`，sync、imagebed 的设置页迁走后会反向依赖 settings。改法：放进 `core/ui/components`，改成 public。
  - `SettingsGroupGap` 只是 `SectionHeaderDefaults.GroupGap` 的别名。删除，调用处直接用 `SectionHeaderDefaults.GroupGap`。
  - `AboutScreen.kt` 手写了一遍和 `SettingsGroup` 完全相同的结构（`SectionHeader` 加 `spacedBy(SegmentedGap)` 的 `Column`）。改为调用 `SettingsGroup`。
- **关键代码**：

```kotlin
package com.example.looma.core.ui.components

@Composable
fun rememberExpandedSheetState(): SheetState

@Composable
fun SettingsGroup(title: String, content: @Composable () -> Unit)

@Composable
fun SettingsRow(
    index: Int,
    count: Int,
    title: String,
    description: String? = null,
    hint: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
)

@Composable
fun SettingsSwitchRow(
    index: Int,
    count: Int,
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
)
```

#### `data/settings/AppLocale.kt` 和 `AppSettings.kt` 里的 `AppLanguage`

- **来源 -> 目标**：合并到 `feature/settings/data/AppLocale.kt`。
- **用途**：读和写应用内语言。写入调用 `AppCompatDelegate.setApplicationLocales`，AppCompat 会持久化并重建 Activity。
- **依赖**：无项目内依赖。
- **使用方**：只有 `SettingsScreen.kt:94/100`（以及 `SettingsDialogs.kt` 用 `AppLanguage`）。
- **是否有必要存在**：有。它把 AppCompat 的静态 API 包成本 feature 的语言模型。
- **问题与改法**：
  - main 在 `SettingsRoute` 的组合期间直接调 `AppLocale.current()`，Route 里还直接把 `AppLocale::apply` 当事件。这绕开了 ViewModel。改法：由 `SettingsViewModel` 持有当前语言，见下文。
  - `current()` 手写了 `when`。改为按 `tag` 查 `entries`，加语言时只改枚举。
- **关键代码**：

```kotlin
package com.example.looma.feature.settings.data

internal enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Chinese("zh"),
}

internal object AppLocale {
    fun current(): AppLanguage {
        val language = AppCompatDelegate.getApplicationLocales()[0]?.language
        return AppLanguage.entries.firstOrNull { it.tag != null && it.tag == language } ?: AppLanguage.System
    }

    fun apply(language: AppLanguage)
}
```

#### `data/settings/AppSettings.kt`

- **来源 -> 目标**：删除。字段按第 1 节表格分给各 feature。`ThemePreset` 已在 `core/ui/theme`。`AppLanguage` 并入 `AppLocale.kt`。
- **用途**：main 里把所有 feature 的配置塞进一个数据类。
- **依赖**：`domain.markdown.ToolbarItem`，`embedding.EmbeddingBackend`。
- **使用方**：`MainActivity.kt`，`ImageUploader.kt`，`AskViewModel.kt`，`ImageBedSettings*`，`SettingsScreen.kt`，`SettingsViewModel.kt`。
- **是否有必要存在**：没有。违反 架构规则 规则 6。
- **问题与改法**：任意一个 feature 改配置，所有订阅 `settings` 的地方都会收到新值。例如 `SyncRepository.status` 对整个 `AppSettings` 做 `distinctUntilChanged`，改主题也会重算同步状态。拆分后各自只订阅自己的流。

#### `data/settings/SettingsPreferences.kt` 和 `SettingsRepository.kt`

- **来源 -> 目标**：删除。外观部分重写为 `feature/settings/data/AppearanceStore.kt`。其余部分由各 feature 自己的 store 重写（见对应章节）。
- **用途**：main 的全局 DataStore 读写。`SettingsPreferencesData` 是一层全可空的中间数据类，`SettingsRepository` 再把它映射成 `AppSettings` 并补默认值。
- **依赖**：`S3CredentialCipher`，`data.assistant.ModelChoice`、`ThinkingEffort`，`domain.markdown.ToolbarItem`、`ToolbarOrder`，`embedding.EmbeddingBackend`。
- **使用方**：`LoomaApp.kt:89/93/106/107/174`，`MainActivity.kt:40`，`SemanticSearchRepository.kt:42`，`SyncRepository.kt:54`，`NoteViewModel.kt:54`，`AskViewModel`（经 LoomaNavGraph 注入），`ImageBedSettingsViewModel.kt:29`，`SyncSettingsViewModel.kt:45`，`SettingsViewModel.kt`，`LoomaNavGraph.kt:279/307/363/374/451`。
- **是否有必要存在**：没有。
- **问题与改法**：
  - `SettingsPreferencesData` 只把 key 逐个转写一遍，是规则 8 要删的转发层。新 store 直接从 `Preferences` 映射到领域类型。
  - `migrateS3Credentials` 和两个明文 key 只为旧版本迁移服务。新文件里不会有明文，删除。
  - `SettingsRepository` 引用 `data.assistant.ModelChoice`，是 settings 对 agent 的反向依赖。agent 自己存模型选择后消失。
  - `setThemePreset` 和 `setDynamicColor(false)` 在 ViewModel 里是两次 `edit`，中间会发出一次只改了 preset 的状态。新 store 在同一次 `edit` 里写两个 key。
- **关键代码**：

```kotlin
package com.example.looma.feature.settings.api

data class Appearance(
    val dynamicColor: Boolean = true,
    val preset: ThemePreset = ThemePreset.Default,
)
```

```kotlin
package com.example.looma.feature.settings.data

private val Context.appearanceDataStore by preferencesDataStore(name = "looma_settings_appearance")

internal class AppearanceStore(context: Context) {
    val appearance: Flow<Appearance>

    suspend fun setDynamicColor(enabled: Boolean)

    suspend fun selectPreset(preset: ThemePreset)
}
```

`appearance` 的实现要点：`IOException` 时发 `emptyPreferences()`；preset 按 `name` 查 `ThemePreset.entries`，找不到用 `Default`；`selectPreset` 在一次 `edit` 里写 `key_theme_preset` 并把 `key_dynamic_color` 置 `false`。

#### `data/settings/ImageUploadSettings.kt`、`SyncSettings.kt`

- **来源 -> 目标**：`ImageUploadSettings.kt` -> `feature/imagebed`；`SyncSettings.kt` -> `feature/sync`。
- **用途**：图床配置和同步配置的数据类。
- **依赖**：无。
- **使用方**：imagebed 侧 `ImageBedUploader.kt`、`ImageLinkFormatter.kt`、`ImageUploader.kt`、`S3Signer.kt`、`ImageBed*`；sync 侧 `SyncEngine.kt`、`SyncRepository.kt`、`Sync*`。
- **是否有必要存在**：有，属于各自 feature。
- **问题与改法**：两个类的 `isConfigured` 逻辑相同。是否抽到 `core/s3` 由 sync / imagebed 章节决定。本章只负责移出 settings。

#### `feature/settings/SettingsViewModel.kt`

- **来源 -> 目标**：-> `feature/settings/ui/SettingsViewModel.kt`，重写。
- **用途**：设置总页自己的状态：外观和语言。其他分组的状态全部在 slot 里，由提供方的 ViewModel 驱动。
- **依赖**：`AppearanceStore`，`AppLocale`，`core/ui/theme/ThemePreset`。
- **使用方**：`LoomaNavGraph.kt:307`，`SettingsScreen.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - 依赖 `SyncRepository` 只为了总页的同步摘要。删除，同步摘要改成 sync 提供的 slot。
  - 直接暴露 `settings: StateFlow<AppSettings>`，页面因此拿到所有 feature 的配置。改为 `uiState: StateFlow<SettingsUiState>`，只含外观和语言。
  - `setKeepEmptyNotes`、`setShowInlineTitle`、`setToolbarOrder` 搬到 note 的编辑器设置 ViewModel。
  - 语言：ViewModel 用私有 `MutableStateFlow` 持有当前语言，初值 `AppLocale.current()`。`selectLanguage` 先 `AppLocale.apply`，再更新 flow。导航 entry 的 ViewModel 在 Activity 重建时保留，所以不能只在 init 读一次而不在切换后更新。
- **关键代码**：

```kotlin
package com.example.looma.feature.settings.ui

internal data class SettingsUiState(
    val appearance: Appearance = Appearance(),
    val language: AppLanguage = AppLanguage.System,
)

internal class SettingsViewModel(private val appearance: AppearanceStore) : ViewModel() {
    private val language = MutableStateFlow(AppLocale.current())

    val uiState: StateFlow<SettingsUiState> =
        combine(appearance.appearance, language, ::SettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(language = language.value))

    fun setDynamicColor(enabled: Boolean)
    fun selectThemePreset(preset: ThemePreset)
    fun selectLanguage(selected: AppLanguage)

    companion object {
        fun factory(appearance: AppearanceStore): ViewModelProvider.Factory
    }
}
```

#### `feature/settings/SettingsDialogs.kt`

- **来源 -> 目标**：-> `feature/settings/ui/SettingsDialogs.kt`。
- **用途**：主题和语言的单选对话框，加上 `ThemeSwatch` 色块、`themeName`、`languageName` 三个显示辅助。
- **依赖**：`AppLanguage`，`ThemePreset`，`presetScheme`。
- **使用方**：只有 `SettingsScreen.kt`。
- **是否有必要存在**：有。`SettingsRadioDialog` 被两个对话框共用。
- **问题与改法**：无，原样迁移，只改 package/import（`ThemePreset`、`presetScheme` 改到 `core.ui.theme`，`AppLanguage` 改到 `feature.settings.data`）。

#### `feature/settings/SettingsSheets.kt`

- **来源 -> 目标**：-> `feature/note/ui/settings/ToolbarOrderSheet.kt`。
- **用途**：拖拽排序编辑器工具栏项的底部表单，含拖拽落点计算 `toolbarDropIndex` 和边缘滚动速度 `toolbarEdgeScrollSpeed`。
- **依赖**：`domain.markdown.ToolbarItem`，`rememberExpandedSheetState`，`LoomaIcon`。
- **使用方**：只有 `SettingsScreen.kt:375`。
- **是否有必要存在**：有，但属于 note。
- **问题与改法**：
  - 工具栏顺序是 note 的配置，sheet 放在 settings 会让 settings 依赖 note 的 `ToolbarItem`。改法：搬到 note，由 note 的编辑器设置 slot 打开。
  - `ToolbarItem.iconRes()` 和 `feature/note/components/NoteFormatBar.kt` 各写了一遍图标映射。两者都在 note 之后，可由 note 章节决定是否合并。
  - `LoomaIcon` 改为 `Icon(painterResource(..))`。

#### `feature/settings/SettingsScreen.kt`

- **来源 -> 目标**：-> `feature/settings/ui/SettingsScreen.kt`，重写 Route 和 Screen 的参数。布局、分组顺序和文案不变。
- **用途**：设置总页。大标题顶栏加可滚动的分组列表。分组顺序：vault、外观、语言、笔记（编辑器）、搜索（语义搜索入口和模型入口）、同步、图片、存储权限、关于。
- **依赖（main）**：`feature.vault.*`，`data.sync.SyncStatus`，`domain.sync.SyncRunOutcome`，`data.settings.*`，`domain.markdown.ToolbarItem`，`ui.components.*`，`ui.theme.LoomaTokens`。
- **使用方**：`LoomaNavGraph.kt` 的 `LoomaRoute.Settings` entry。
- **是否有必要存在**：有。
- **问题与改法**：
  - Route 接收 Activity 级 `VaultSetupViewModel`，调用 `rememberVaultPickerActions`、`vaultErrorText`，读 `currentFolderPath`。这是 feature 之间直接依赖实现。改法见第 4 节：vault 组和存储组改为 app 传入的 slot。
  - `syncSummaryText`（约 405-425 行）读 `SyncStatus` 和 `SyncRunOutcome`，是 sync 的领域判断。搬到 sync 的总页 slot。
  - `imageBedSummaryText`（约 390-401 行）读 `ImageUploadTarget`、`s3CredentialsUnavailable`、`imageBed`。搬到 imagebed 的总页 slot。`ImageBedSettingsScreen.kt:401-406` 有一份几乎相同的判断，在 imagebed 章节合并。
  - 笔记组三行和 `ToolbarOrder` overlay 搬到 note 的编辑器设置 slot。`SettingsOverlay` 只剩 `Theme` 和 `Language`。
  - `versionName` 的读取在 `SettingsRoute` 和 `AboutRoute` 各写了一遍。抽成 `feature/settings/ui` 里的 `rememberAppVersionName()`，两处共用。
  - Route 的导航回调都有 `= {}` 默认值，漏传时静默无反应。去掉默认值。
  - `LoomaIcon` 改为 `Icon(painterResource(..))`；`PageMaxWidth`、`pageMargin` 改从 `core/ui/components/PageLayout` 引入。
- **关键代码**：

```kotlin
@Composable
internal fun SettingsRoute(
    viewModel: SettingsViewModel,
    onSemanticSearchClick: () -> Unit,
    onModelsClick: () -> Unit,
    onAboutClick: () -> Unit,
    onNavigateUp: () -> Unit,
    vaultEntry: @Composable () -> Unit,
    editorEntry: @Composable () -> Unit,
    syncEntry: @Composable () -> Unit,
    imageBedEntry: @Composable () -> Unit,
    storageEntry: @Composable () -> Unit,
    modifier: Modifier = Modifier,
)

@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    versionName: String,
    onDynamicColorChange: (Boolean) -> Unit,
    onThemePresetSelect: (ThemePreset) -> Unit,
    onLanguageSelect: (AppLanguage) -> Unit,
    onSemanticSearchClick: () -> Unit,
    onModelsClick: () -> Unit,
    onAboutClick: () -> Unit,
    onNavigateUp: () -> Unit,
    vaultEntry: @Composable () -> Unit,
    editorEntry: @Composable () -> Unit,
    syncEntry: @Composable () -> Unit,
    imageBedEntry: @Composable () -> Unit,
    storageEntry: @Composable () -> Unit,
    modifier: Modifier = Modifier,
)
```

总页的分组写法统一为"总页出组标题，slot 出组内的行"：

```kotlin
SettingsGroup(stringResource(R.string.settings_section_vault)) { vaultEntry() }
SettingsGroup(stringResource(R.string.settings_section_notes)) { editorEntry() }
SettingsGroup(stringResource(R.string.settings_section_sync)) { syncEntry() }
SettingsGroup(stringResource(R.string.settings_section_images)) { imageBedEntry() }
SettingsGroup(stringResource(R.string.settings_section_storage)) { storageEntry() }
```

#### `feature/settings/AboutScreen.kt`

- **来源 -> 目标**：-> `feature/settings/ui/AboutScreen.kt`。
- **用途**：关于页。显示版本卡片和三个外链（源码、问题反馈、许可证）。
- **依赖**：`FeaturePage`、`FeatureAction`、`FeatureStatus`、`FeatureStatusCard`、`SectionHeader`、`LoomaIcon`。
- **使用方**：`LoomaNavGraph.kt` 的 `LoomaRoute.About` entry。
- **是否有必要存在**：有。
- **问题与改法**：
  - `ProjectUrl` 是 `internal`，但只在本文件用。改为 `private`。
  - `SectionHeader` 加 `Column(spacedBy(SegmentedGap))` 改为 `SettingsGroup`。
  - 版本号读取改用 `rememberAppVersionName()`。
  - `LoomaIcon` 改为 `Icon(painterResource(..))`。
  - `AboutLink` 有前置图标，颜色是 `surfaceContainer`，和 `SettingsRow` 不同，保留私有实现。

#### 新增 `feature/settings/SettingsModule.kt`

```kotlin
package com.example.looma.feature.settings

class SettingsModule(context: Context) {
    private val appearanceStore = AppearanceStore(context)

    val appearance: Flow<Appearance> = appearanceStore.appearance

    val settingsViewModelFactory: ViewModelProvider.Factory
        get() = SettingsViewModel.factory(appearanceStore)
}
```

`LoomaApp` 里 `val settings by lazy { SettingsModule(this) }`。`MainActivity` 改为：

```kotlin
val appearance by container.settings.appearance.collectAsStateWithLifecycle(initialValue = Appearance())
LoomaTheme(dynamicColor = appearance.dynamicColor, preset = appearance.preset) { ... }
```

### 3. AppLocale 的处理

- 放在 `feature/settings/data/AppLocale.kt`，`internal`。只有 settings 用它，没有别的 feature 需要知道当前语言。
- 语言不进 DataStore。AppCompat 已经持久化，再存一份会出现两个真相。
- 状态流向：`SettingsViewModel` 私有 `MutableStateFlow<AppLanguage>`，初值 `AppLocale.current()`，经 `combine` 进 `SettingsUiState`。UI 调 `viewModel.selectLanguage(lang)`，ViewModel 先 `AppLocale.apply(lang)` 再更新 flow。
- `MainActivity` 继续是 `AppCompatActivity`。这是 `setApplicationLocales` 应用内切换生效的前提。
- Manifest 里的 `AppLocalesMetadataHolderService` 和 `android:localeConfig="@xml/locales_config"` 原样保留，属于 app 层。

### 4. 设置总页的组装

#### 4.1 每组的来源

| 分组 | 行 | 数据拥有者 | 总页拿到它的方式 |
|---|---|---|---|
| vault | 当前 vault 名、路径、"更改"按钮、错误横幅 | vault（`core/vault` 状态 + `feature/vault` 的错误文案） | slot `vaultEntry`，app 传 `VaultSettingsEntry` |
| 外观 | 动态取色开关、主题 | settings | 自己的 `SettingsUiState.appearance` |
| 语言 | 语言 | settings | 自己的 `SettingsUiState.language` |
| 笔记（编辑器） | 工具栏顺序、保留空笔记、显示行内标题 | note | slot `editorEntry`，app 传 `NoteEditorSettingsEntry` |
| 搜索 | 语义搜索入口 | search | 回调 `onSemanticSearchClick`，描述是静态文案 `settings_semantic_desc` |
| 搜索 | 模型入口 | agent | 回调 `onModelsClick`，描述是静态文案 `models_settings_desc` |
| 同步 | 同步入口和状态摘要 | sync | slot `syncEntry`，app 传 `SyncSettingsEntry` |
| 图片 | 图床入口和摘要 | imagebed | slot `imageBedEntry`，app 传 `ImageBedSettingsEntry` |
| 存储 | 全部文件访问权限状态和"授权"按钮 | vault | slot `storageEntry`，app 传 `StorageAccessEntry` |
| 关于 | 应用名和版本号 | settings | 自己读版本号，回调 `onAboutClick` |

只有静态文案的入口用回调。需要别的 feature 状态才能写出摘要的入口用 slot。

#### 4.2 为什么用 slot，不用 api 摘要

备选方案是 settings 消费 `SyncStatusSource`、imagebed 的配置流，在 `SettingsViewModel` 里拼摘要。它的问题：

- 摘要规则是对方的领域知识。同步摘要要知道 `SyncRunOutcome.FAILED/PARTIAL`、冲突数、凭据不可用。放在 settings 里，sync 改状态模型时 settings 跟着改。
- `SettingsViewModel` 会依赖四五个 feature 的 api，重新变成 main 那样的汇总点。

slot 方案下 `SettingsViewModel` 只依赖自己的 `AppearanceStore`，不知道 slot 存在，符合 架构规则 规则 5。代价是每个 slot 一个小 ViewModel，并且 slot 必须用 `core/ui/components` 的 `SettingsRow`，才能和总页样式一致。这也是 `SettingsList.kt` 要进 core 的原因。

#### 4.3 vault 组：slot 由 app 传入

决定：settings 不依赖 `feature/vault` 的任何东西，也不依赖 `core/vault`。vault 组和存储组都由 `feature/vault` 提供 composable，app 在导航 entry 里作为 slot 传入。

理由：

- 架构规则 规则 2 只允许依赖对方的 `api` 包。`rememberVaultFolderChooser` 和 `vaultErrorText` 是 `feature/vault` 的 UI 实现，放进 api 也不合适。
- 如果 settings 直接用 `core/vault` 的 `status` 再调 `rememberVaultFolderChooser`，settings 就要自己处理 `VaultSetupError`、自己写错误文案、自己决定选完文件夹后怎么连接。这些都是 vault 的流程。
- 两个组共用一个 `VaultSettingsViewModel`。app 在 entry 里创建一次，传给两个 slot。

main 行为与目标的差别：main 的"授权"按钮走 `rememberVaultPickerActions(activityVaultViewModel)`，授权后打开文件夹选择器，选中后只把选择存进 Activity 级 ViewModel 的 `Pending`，设置页上没有确认按钮。目标里 `VaultSetupViewModel` 是页面级的，`Pending` 无法跨页面保留。决定：存储组选中文件夹后直接 `vaults.connect(dir)`。用户在这个流程里明确选了文件夹，直接连接等价于在 VaultSetup 页确认。

`feature/vault` 需要新增的内容（请 vault 章节采纳，名字可调整）：

```kotlin
package com.example.looma.feature.vault.settings

data class VaultSettingsUiState(
    val vault: Vault? = null,
    val unavailable: Boolean = false,
    val hasStorageAccess: Boolean = true,
    val isBusy: Boolean = false,
    val error: VaultSetupError? = null,
)

class VaultSettingsViewModel(
    private val vaults: VaultRepository,
    private val storage: VaultStorageAccess,
) : ViewModel() {
    val uiState: StateFlow<VaultSettingsUiState>

    fun refresh()
    fun connect(directory: File)
    fun showError(error: VaultSetupError)

    companion object {
        fun factory(vaults: VaultRepository, storage: VaultStorageAccess): ViewModelProvider.Factory
    }
}

@Composable
fun VaultSettingsEntry(viewModel: VaultSettingsViewModel, onChangeVaultClick: () -> Unit)

@Composable
fun StorageAccessEntry(viewModel: VaultSettingsViewModel, storage: VaultStorageAccess)
```

实现要点：

- `uiState = combine(vaults.status, hasAccess, local)`。`hasAccess` 是私有 `MutableStateFlow(storage.hasAccess())`，`refresh()` 里调 `vaults.refresh()` 并重读它。
- `VaultSettingsEntry` 里放 `LifecycleEventEffect(ON_RESUME) { viewModel.refresh() }`，替代 main `SettingsRoute` 里的同名逻辑。只在这一个 slot 里放。
- 行标题用 `vault.name`，描述用 `vault.rootPath`。`VaultStatus.Unavailable` 时显示 `vaultErrorText(VaultSetupError.UNAVAILABLE)`；选择器报错时显示对应错误。
- "更改"按钮在 `isBusy` 时禁用。`isBusy` 只在 `connect` 进行中为真。
- `StorageAccessEntry` 用 `rememberVaultFolderChooser(storage, onPicked = viewModel::connect, onError = viewModel::showError)`。

#### 4.4 其他 slot 的签名（请对应章节采纳）

```kotlin
// feature/note
@Composable
fun NoteEditorSettingsEntry(viewModel: NoteEditorSettingsViewModel)

// feature/sync
@Composable
fun SyncSettingsEntry(viewModel: SyncSettingsEntryViewModel, onClick: () -> Unit)

// feature/imagebed
@Composable
fun ImageBedSettingsEntry(viewModel: ImageBedSettingsEntryViewModel, onClick: () -> Unit)
```

- `NoteEditorSettingsEntry` 输出三行（`index` 0 到 2，`count = 3`），自己用 `remember` 管 `ToolbarOrderSheet` 的开关。
- `SyncSettingsEntry` 输出一行，描述用从 `SettingsScreen.kt` 搬过去的 `syncSummaryText`。sync 已有 `SyncStatusSource`，这个小 ViewModel 可以直接包它。
- `ImageBedSettingsEntry` 输出一行，描述用从 `SettingsScreen.kt` 搬过去的 `imageBedSummaryText`。

#### 4.5 app 层的 entry

```kotlin
entry<LoomaRoute.Settings>(metadata = fadeMetadata) {
    val settingsViewModel: SettingsViewModel = viewModel(factory = app.settings.settingsViewModelFactory)
    val vaultSettings: VaultSettingsViewModel = viewModel(factory = app.vault.settingsViewModelFactory)
    val editorSettings: NoteEditorSettingsViewModel = viewModel(factory = app.note.editorSettingsViewModelFactory)
    val syncEntry: SyncSettingsEntryViewModel = viewModel(factory = app.sync.settingsEntryViewModelFactory)
    val imageBedEntry: ImageBedSettingsEntryViewModel = viewModel(factory = app.imageBed.settingsEntryViewModelFactory)
    val openFromSettings: (LoomaRoute) -> Unit = { route ->
        if (backStack.lastOrNull() == LoomaRoute.Settings) backStack.add(route)
    }
    SettingsRoute(
        viewModel = settingsViewModel,
        onSemanticSearchClick = { openFromSettings(LoomaRoute.SemanticSearchSettings) },
        onModelsClick = { openFromSettings(LoomaRoute.ModelSettings) },
        onAboutClick = { openFromSettings(LoomaRoute.About) },
        onNavigateUp = { if (backStack.size > 1) backStack.removeLastOrNull() },
        vaultEntry = { VaultSettingsEntry(vaultSettings, onChangeVaultClick = { openFromSettings(LoomaRoute.VaultSetup) }) },
        editorEntry = { NoteEditorSettingsEntry(editorSettings) },
        syncEntry = { SyncSettingsEntry(syncEntry, onClick = { openFromSettings(LoomaRoute.SyncSettings) }) },
        imageBedEntry = { ImageBedSettingsEntry(imageBedEntry, onClick = { openFromSettings(LoomaRoute.ImageBedSettings) }) },
        storageEntry = { StorageAccessEntry(vaultSettings, app.vault.storage) },
    )
}
```

main 的"更改 vault"判断条件是 `backStack.lastOrNull() != LoomaRoute.VaultSetup`，其他入口是 `== LoomaRoute.Settings`。在设置页上两者等价，统一用后者。

### 5. SectionHeader / SettingsGroup / SettingsRow 放哪

`git grep main` 的结果：

| 符号 | main 使用方（feature） | 目标使用方 |
|---|---|---|
| `SectionHeader`、`SectionHeaderDefaults` | home、models、note、settings（总页、关于、图床、语义搜索、同步） | home、agent、note、settings、imagebed、search、sync |
| `SettingsGroup` | settings 总页 | settings 总页、关于页 |
| `SettingsRow` | settings 总页 | settings、以及 vault / sync / imagebed 的 slot |
| `SettingsSwitchRow` | settings 总页，`SyncConfigSheet`，`ImageBedConfigSheet` | settings、note slot、sync、imagebed |
| `rememberExpandedSheetState` | `SettingsSheets`，`SyncConfigSheet`，`SyncPreviewSheet`，`ImageBedConfigSheet`，`ImageBedSettingsScreen` | note、sync、imagebed |

结论：全部放 `core/ui/components`。`SectionHeader.kt` 原样迁移，`SettingsComponents.kt` 改名 `SettingsList.kt` 并改为 public，`SettingsGroupGap` 删除。models 页面（迁到 agent）目前自己拼 `SegmentedListItem`，是否改用 `SettingsRow` 由 agent 章节决定，本章不强求。

### 对外契约

本区域暴露：

```kotlin
// feature/settings/api
data class Appearance(val dynamicColor: Boolean = true, val preset: ThemePreset = ThemePreset.Default)

// feature/settings
class SettingsModule(context: Context) {
    val appearance: Flow<Appearance>
    val settingsViewModelFactory: ViewModelProvider.Factory
}

// 只给 app 层导航用
@Composable internal fun SettingsRoute(...)   // 签名见第 2 节
@Composable internal fun AboutRoute(onNavigateUp: () -> Unit, modifier: Modifier = Modifier)
```

本区域放进 core 的共享 UI（`core/ui/components`）：`SectionHeader`、`SectionHeaderDefaults`、`SettingsGroup`、`SettingsRow`、`SettingsSwitchRow`、`rememberExpandedSheetState`。

本区域消费：

- `core/ui/theme`：`ThemePreset`、`presetScheme`、`LoomaTokens`。
- `core/ui/components`：`FeaturePage`、`FeatureAction`、`FeatureStatus`、`FeatureStatusCard`、`PageMaxWidth`、`pageMargin`。
- 其他 feature 的内容只通过 app 传入的 `@Composable () -> Unit` slot 进入，settings 不 import 它们。

本区域要求其他章节提供（见第 4.3 和 4.4 节）：`VaultSettingsEntry`、`StorageAccessEntry`、`VaultSettingsViewModel`（vault）；`NoteEditorSettingsEntry`、`NoteEditorSettingsViewModel`、`ToolbarOrderSheet`（note）；`SyncSettingsEntry` 及其 ViewModel（sync）；`ImageBedSettingsEntry` 及其 ViewModel（imagebed）；`CredentialCipher`（core/security）。

### 反向依赖与可行性

main 里本区域违反目标依赖方向的 import：

| 文件 | 被 import 的符号 | 打破办法 |
|---|---|---|
| `feature/settings/SettingsScreen.kt` | `feature.vault.VaultSetupError`、`VaultSetupViewModel`、`rememberVaultPickerActions`、`vaultErrorText` | vault 组、存储组改为 slot（第 4.3 节） |
| `feature/settings/SettingsScreen.kt` | `data.sync.SyncStatus`、`domain.sync.SyncRunOutcome` | 同步摘要搬到 sync 的 slot |
| `feature/settings/SettingsScreen.kt` | `data.settings.ImageUploadTarget` | 图床摘要搬到 imagebed 的 slot |
| `feature/settings/SettingsScreen.kt`、`SettingsViewModel.kt`、`SettingsSheets.kt` | `domain.markdown.ToolbarItem` | 笔记组和 `ToolbarOrderSheet` 搬到 note |
| `feature/settings/SettingsViewModel.kt` | `data.sync.SyncRepository` | 删除依赖 |
| `data/settings/SettingsRepository.kt` | `data.assistant.ModelChoice`、`ThinkingEffort` | 模型选择由 agent 自己存，文件删除 |
| `data/settings/AppSettings.kt` | `domain.markdown.ToolbarItem`、`embedding.EmbeddingBackend` | 文件删除，字段分到 note、search |
| `data/settings/SettingsPreferences.kt` | `S3CredentialCipher`（同包） | 改为各 feature 用 `core/security/CredentialCipher` |
| `ui/theme/Palettes.kt`、`PresetSchemes.kt`、`Theme.kt` | `data.settings.ThemePreset`（core 依赖设置） | 已解决，`ThemePreset` 在 `core/ui/theme` |
| `data/sync/SyncRepository.kt`、`data/image/ImageUploader.kt`、`data/search/SemanticSearchRepository.kt`、`feature/note/NoteViewModel.kt`、`feature/ask/AskViewModel.kt`、`LoomaApp.kt` | `SettingsRepository`、`AppSettings` | 各 feature 改读自己的 store，全局仓库删除 |
| `data/assistant/api/ApiConnectionStore.kt` | `data.settings.S3CredentialCipher` | 改用 `core/security/CredentialCipher` |

没有可行性阻碍。每一处都能在不改设计的前提下打破。

需要注意的两点（不是阻碍）：

- 配置拆到新的 DataStore 文件后，旧文件 `looma_settings_preferences` 不再读取。已装旧版本的设备会丢失主题、编辑器偏好、图床和同步配置，S3 密钥要重新输入。按"不写迁移"的约定接受这一点。若想保住外观，可以让 `AppearanceStore` 沿用文件名 `looma_settings_preferences`，但这个文件里会残留其他 feature 的旧 key，不推荐。
- 存储组"授权"后的行为从"选中文件夹后挂起"变为"选中后直接连接"（第 4.3 节）。

### 验证

1. 静态检查（在 `android/` 下）：
   - `git grep -n "data.settings" -- app/src/main/java` 无结果。
   - `git grep -nE "import com.example.looma.(feature\.(vault|note|sync|imagebed|search|agent)|core\.vault)" -- app/src/main/java/com/example/looma/feature/settings` 无结果。
   - `git grep -n "SettingsGroupGap\|SettingsRepository\|AppSettings" -- app/src/main/java` 无结果。
2. 编译：`.\gradlew.bat :app:assembleDebug`，以及 `.\gradlew.bat :app:lintDebug`。
3. 在 app 上看：
   - 设置页分组顺序和 main 相同：vault、外观、语言、笔记、搜索、同步、图片、存储、关于。每组的文字、开关状态和摘要与 main 一致。
   - 切换动态取色或主题，整个 app 立即换色；选主题后动态取色开关自动关闭。
   - 切换语言后 Activity 重建，语言行显示新语言；返回再进入设置页仍正确。
   - 打开工具栏顺序表单，拖动并保存，进入笔记编辑页，工具栏顺序已变。"保留空笔记""显示行内标题"开关生效。
   - 同步行显示同步状态摘要；图片行显示图床摘要；点击分别进入同步设置和图床设置页。
   - 在系统设置里撤销全部文件访问权限后回到设置页，vault 组显示不可用横幅，存储组显示"授权"按钮。授权并选文件夹后 vault 组显示新 vault。
   - 关于页三个链接可打开，版本号与设置页一致。

### 未证实

- 我推断导航 entry 的 ViewModel 在语言切换引起的 Activity 重建后会保留（`rememberViewModelStoreNavEntryDecorator` 的默认行为），因此语言状态放在 ViewModel 的 `MutableStateFlow` 里并在切换时更新。没有在设备上验证。
- `MainActivity` 用 `Appearance()` 作初值，首帧可能是默认主题，DataStore 读到后再换成用户主题。main 用 `AppSettings()` 初值，行为相同。`LaunchGate` 是否能盖住这一帧，没有验证。
- 单 Gradle 模块下 `internal` 只限模块可见，不能阻止 feature 之间互相 import 实现。feature 边界靠第 1 条静态检查维持。
- `SyncSettingsEntry`、`ImageBedSettingsEntry` 的小 ViewModel 是否可以和 sync、imagebed 已有的 ViewModel 或 api 合并，留给对应章节决定。

---

## 第 19 步：导航与 app 层终态

本步是最后一步。前面各 feature 已有自己的 `<Feature>Module`、页面 ViewModel 和 slot。本步把 `main` 的 `LoomaApp.kt`（204 行）、`MainActivity.kt`、`LaunchGate.kt`、`navigation/LoomaRoute.kt`、`navigation/LoomaNavGraph.kt`（640 行）、`navigation/LoomaNavigationRail.kt` 改成只做装配的 app 层。

app 层在 `main` 里的主要问题：
- `LoomaNavGraph` 直接 `new` 每个页面的 ViewModel，手写 5-9 个 Repository 参数。app 必须知道每个 feature 的内部构造。
- 导航由 Activity 级 `VaultSetupViewModel` 的 `uiState` 驱动。返回栈重置依赖 `VaultSelection.Activated` 和 `onActivationHandled()` 这对握手。
- `NoteBackHandler` 写在导航层，却读 `NoteViewModel.uiState.leave` 并调用 `requestLeave`，导航层依赖了笔记页内部状态。
- 首页加载完成的判断（`homeViewModel.uiState.first { !it.isLoading }`）写在导航层。
- `LoomaApp` 同时是 DI 容器、Coil 配置、网络状态查询和内存档位判断。Worker 通过 `(applicationContext as LoomaApp).xxx` 反向拿依赖。

终态文件：

```
app/src/main/java/com/example/looma/
  LoomaApp.kt               核心单例 + 各 Module，Worker 宿主接口
  MainActivity.kt           splash、主题、onStart 刷新 vault 状态
  LaunchGate.kt             原样
  navigation/
    LoomaRoute.kt           NavKey 定义
    LoomaNavigator.kt       新增：返回栈操作（push/up/replace/reset/rail 选择/重命名重定向）
    LoomaNavGraph.kt        外壳：vault 状态门、rail、返回处理、NavDisplay
    LoomaEntries.kt         新增：每个 NavKey 的 entry，ViewModel 创建和 slot 拼装
    LoomaTransitions.kt     新增：过渡动画 metadata 和 NavDisplay 的三个 transitionSpec
    LoomaNavigationRail.kt  原样（换掉 LoomaIcon）
```

拆分理由：640 行的 `LoomaNavGraph.kt` 混了四件事，vault 门控、rail 与返回、动画参数（约 90 行）、14 个 entry（约 330 行）。slot 拼装后 entry 部分还会变长。按职责拆开后，改一个页面的入参只需看 `LoomaEntries.kt`。返回栈的"只有当前页在栈顶才推入"守卫在 `main` 里重复了 15 次，收进 `LoomaNavigator`。

依赖顺序：`LaunchGate.kt` → `LoomaRoute.kt` → `LoomaNavigator.kt` → `LoomaNavigationRail.kt` → `LoomaTransitions.kt` → `LoomaEntries.kt` → `LoomaNavGraph.kt` → `LoomaApp.kt` → `MainActivity.kt`。

### LaunchGate.kt → LaunchGate.kt

- **来源 -> 目标**：原样迁移。
- **用途**：控制启动页（splash）何时消失。最多保持 1 秒；首页内容就绪、或判定要去 VaultSetup、或首屏不是首页时提前释放。`isReleased` 也用来决定加载指示器是否显示，避免 splash 刚消失就闪一下 loading。
- **依赖**：无。
- **使用方**：`MainActivity.kt`、`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：有。增加行为（截止时间和释放状态）。
- **问题与改法**：无，原样迁移，只改 package/import。

### navigation/LoomaRoute.kt → navigation/LoomaRoute.kt

- **来源 -> 目标**：`LoomaRoute` 保留。`vaultStackReset` 删除。`retargetNoteVisits` 移入 `LoomaNavigator`。
- **用途**：所有页面的 `@Serializable` `NavKey`。`Note` 带 `visitId`（同一篇笔记多次打开各自独立）、`retargetVersion`（重命名后让其他 visit 重新加载）、`passage`（跳到搜索命中的段落）。
- **依赖**：`domain.model.NoteId`，`domain.search.PassageAnchor`，`feature.vault.VaultSelection`/`VaultSetupUiState`/`VaultState`。
- **使用方**：`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  - **反向依赖**：`vaultStackReset` 是 `VaultSetupUiState` 的扩展函数，读 `VaultState` 和 `VaultSelection.Activated`。这些是 vault feature 的 UI 状态，导航不该依赖。改法：删除。重置改由 `core/vault` 的 `VaultStatus` 和 VaultSetup 页的 `onConnected` 回调驱动（见 `LoomaNavGraph.kt`）。
  - `PassageAnchor` 在 `domain/search`，被 note、search、agent 和导航共用，且依赖 `NoteRevision`。改法：移到 `core/model`（和 `NoteId`、`NoteRevision` 放一起）。它必须保持 `@Serializable`，因为它是 `Note` 路由的字段。
  - `NoteId(VaultId(route.vaultId), NotePath(route.relativePath))` 在 NavGraph 里手拼。改法：`Note` 上加计算属性 `noteId`。
  - `models` 的四个路由（`ModelSettings`、`LocalModels`、`ApiConnections`、`ApiConnectionEdit`）现在属于 agent，路由名不变。
- **关键代码**：

```kotlin
@Serializable
sealed interface LoomaRoute : NavKey {
    @Serializable data object VaultSetup : LoomaRoute
    @Serializable data object Home : LoomaRoute
    @Serializable data object Ask : LoomaRoute
    @Serializable data object Trash : LoomaRoute
    @Serializable data object Settings : LoomaRoute
    @Serializable data object About : LoomaRoute
    @Serializable data object SemanticSearchSettings : LoomaRoute
    @Serializable data object SyncSettings : LoomaRoute
    @Serializable data object ImageBedSettings : LoomaRoute
    @Serializable data object ModelSettings : LoomaRoute
    @Serializable data object LocalModels : LoomaRoute
    @Serializable data object ApiConnections : LoomaRoute
    @Serializable data class ApiConnectionEdit(val connectionId: String?) : LoomaRoute

    @Serializable
    data class Note(
        val vaultId: String,
        val relativePath: String,
        val isNew: Boolean = false,
        val visitId: String = UUID.randomUUID().toString(),
        val retargetVersion: Long = 0,
        val passage: PassageAnchor? = null,
    ) : LoomaRoute {
        val noteId: NoteId get() = NoteId(VaultId(vaultId), NotePath(relativePath))

        companion object {
            fun from(id: NoteId, isNew: Boolean = false, passage: PassageAnchor? = null): Note
        }
    }
}
```

### 新增 navigation/LoomaNavigator.kt

- **来源 -> 目标**：新增。收进 `main` 里 `LoomaNavGraph.kt` 的 `selectDrawerDestination`、`LoomaRoute.kt` 的 `retargetNoteVisits`，以及 15 处 `if (backStack.lastOrNull() == X) backStack.add(Y)` 和 13 处 `if (backStack.size > 1) backStack.removeLastOrNull()`。
- **用途**：返回栈的唯一写入口。entry 拿到一个绑定自己的 `EntryNavigator`，只有自己仍在栈顶时 `push`/`up`/`replace` 才生效。这样快速连点或退出动画期间的点击不会重复入栈。
- **依赖**：`LoomaRoute`、`LoomaDestination`、`core.model.NoteId`。
- **使用方**：`LoomaNavGraph.kt`、`LoomaEntries.kt`。
- **是否有必要存在**：有。增加行为（栈顶守卫），被 14 个 entry 使用。
- **问题与改法**：笔记页的栈顶判断按 `visitId` 比较（重命名后 `Note` 路由对象会被替换，按对象相等会误判），所以 `forNote` 单独给出谓词。
- **关键代码**：

```kotlin
internal class LoomaNavigator(private val backStack: NavBackStack<NavKey>) {
    val current: NavKey? get() = backStack.lastOrNull()
    val depth: Int get() = backStack.size

    fun resetTo(root: LoomaRoute) {
        backStack.clear()
        backStack.add(root)
    }

    fun select(destination: LoomaDestination) {
        val route = when (destination) {
            LoomaDestination.Notes -> null
            LoomaDestination.Ask -> LoomaRoute.Ask
            LoomaDestination.Trash -> LoomaRoute.Trash
            LoomaDestination.Settings -> LoomaRoute.Settings
        }
        if (route != null && current == route) return
        resetTo(LoomaRoute.Home)
        if (route != null) backStack.add(route)
    }

    fun popUnlessNote() {
        if (backStack.size > 1 && current !is LoomaRoute.Note) backStack.removeLastOrNull()
    }

    fun retargetNoteVisits(from: NoteId, to: NoteId, originatingVisitId: String)

    fun from(origin: NavKey) = EntryNavigator { current == origin }

    fun forNote(visitId: String) = EntryNavigator { (current as? LoomaRoute.Note)?.visitId == visitId }

    inner class EntryNavigator(val isTop: () -> Boolean) {
        fun push(route: LoomaRoute) { if (isTop()) backStack.add(route) }
        fun up() { if (isTop() && backStack.size > 1) backStack.removeLastOrNull() }
        fun replace(route: LoomaRoute) { if (isTop()) backStack[backStack.lastIndex] = route }
    }
}
```

### navigation/LoomaNavigationRail.kt → navigation/LoomaNavigationRail.kt

- **来源 -> 目标**：原样迁移，替换已删除的 `LoomaIcon`。
- **用途**：一级导航（笔记、问答、回收站、设置）。紧凑窗口用 `ModalWideNavigationRail`（从左侧滑出，标题显示 app 名和 vault 名），中等及以上窗口用常驻 `WideNavigationRail`（顶部按钮切换展开）。`current == null`（二级页面）时不显示。
- **依赖**：`R`，`ui.components.LoomaIcon`（已删除），`ui.theme.LoomaTokens`（`core.ui.theme`）。
- **使用方**：`navigation/LoomaNavGraph.kt`。
- **是否有必要存在**：有。增加布局。
- **问题与改法**：两处 `LoomaIcon(iconRes = x, contentDescription = y)` 改 `Icon(painterResource(x), contentDescription = y)`。其余无，原样迁移，只改 package/import。

### 新增 navigation/LoomaTransitions.kt

- **来源 -> 目标**：从 `LoomaNavGraph.kt` 第 172-202 行（`fadeMetadata`、`noteMetadata`）和第 559-597 行（`NavDisplay` 的 `transitionSpec`/`popTransitionSpec`/`predictivePopTransitionSpec`）原样搬出。
- **用途**：一级页面之间淡入淡出；进入笔记时旧页面淡到 0.85 透明度，预测式返回时笔记页缩到 0.90；其余二级页面水平滑入，预测式返回时缩到 0.92。方向按 LTR/RTL 翻转。
- **依赖**：无项目内依赖。
- **使用方**：`LoomaEntries.kt`（metadata）、`LoomaNavGraph.kt`（spec）。
- **是否有必要存在**：有。给"一级页面过渡"和"笔记过渡"命名，被多个 entry 使用。
- **问题与改法**：无，代码原样搬出，签名改为函数。
- **关键代码**：

```kotlin
internal class LoomaTransitions(
    val fade: Map<String, Any>,
    val note: Map<String, Any>,
    val push: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform,
    val pop: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform,
    val predictivePop: AnimatedContentTransitionScope<Scene<NavKey>>.(Int) -> ContentTransform,
)

@Composable
internal fun rememberLoomaTransitions(): LoomaTransitions
```

### navigation/LoomaNavGraph.kt → 拆分到 LoomaNavGraph.kt、LoomaEntries.kt、LoomaTransitions.kt 和 feature/note

- **来源 -> 目标**：外壳留在 `LoomaNavGraph.kt`。entry 搬到 `LoomaEntries.kt`。动画搬到 `LoomaTransitions.kt`。`NoteBackHandler` 搬到 `feature/note`（成为 `NoteRoute` 的内部实现）。`selectDrawerDestination` 并入 `LoomaNavigator.select`。
- **用途**：app 的唯一导航图。决定启动落在 VaultSetup 还是首页；vault 不可用时把返回栈重置到 VaultSetup；用 `rememberViewModelStoreNavEntryDecorator` 让每个 entry 拥有独立 ViewModel；把 rail、全局返回和笔记的"保存后再离开"返回组合起来；提供 `SharedTransitionLayout` 给笔记卡片动画。
- **依赖**：`LoomaApp`；15 个 feature 页面和 ViewModel 类（见文件头 import）；`feature.note.NoteLeave`/`titleEditFor`；`feature.note.components.WeaveAction`；`feature.vault.VaultSelection`/`VaultState`/`VaultSetupViewModel`；`domain.model.NoteId`/`NotePath`/`VaultId`；`ui.components.LoadingPage`/`LocalSharedTransitionScope`/`isCompactWindow`；`ui.theme.LoomaTokens`。
- **使用方**：`MainActivity.kt`。
- **是否有必要存在**：有。
- **问题与改法**：
  1. **ViewModel 构造**。现在 `viewModel { HomeViewModel(noteRepository = ..., folderRepository = ..., searchHistoryRepository = ..., semanticSearchRepository = ..., syncRepository = ...) }`，app 知道每个 feature 的内部依赖。改法：每个 entry 写 `viewModel(factory = app.<module>.<page>ViewModelFactory)`。需要路由参数的 ViewModel（笔记、Ask、ApiConnectionEdit）用函数 `factory(args)`。
  2. **vault 状态驱动返回栈**。现在读 Activity 级 `VaultSetupViewModel.uiState`，用 `vaultStackReset` 和 `onActivationHandled` 握手。改法：读 `app.vaults.status: StateFlow<VaultStatus>`。规则只有两条：
     - `None` 或 `Unavailable`，且返回栈不是 `[VaultSetup]` → 重置为 `[VaultSetup]`。重置前不渲染 NavDisplay（与 `main` 第 141 行 `if (reset == LoomaRoute.VaultSetup) return` 相同），避免旧 vault 的笔记页闪一帧。
     - 连接成功由 VaultSetup 页的 `onConnected` 回调触发 → 重置为 `[Home]`。`Ready` 状态本身不触发跳转。这与 `main` 一致：`main` 里 `Unavailable → Ready`（用户去系统设置重新授权后回来）也不会自动跳走，要用户在 VaultSetup 页点确认。
     - `VaultSetupViewModel` 从 Activity 级改为 VaultSetup entry 级。Settings 页不再拿它（见第 5 条）。
     - `LifecycleEventEffect(ON_START) { refreshVaultStatus() }` 改为 `MainActivity.onStart()` 里调 `app.vaults.refresh()`。
  3. **首页和 Ask 跟随 vault 切换重建**。`Home` 和 `Ask` 是 `data object`，切换 vault 时 `resetTo(Home)` 前后 key 相同，ViewModel 会被复用。`main` 用 `clazzContentKey = { "home/${vault.id}" }` 解决。保留这个做法，vault id 从 `VaultStatus.Ready` 取。
  4. **`NoteBackHandler` 移进 note feature**。它读 `NoteViewModel.uiState.leave`、调 `requestLeave(clearFocus, onAlreadySaved)`，这些都是笔记页内部协议。改法：`NoteRoute` 新增两个参数 `sceneBackState`（场景的 `NavigationEventState`，预测式返回动画需要）和 `backEnabled`，内部自己注册 `NavigationBackHandler`。导航层只告诉它"现在允许返回"和"离开时调 `onNavigateUp`"。
     - `vaultBusy` 参数删除。`main` 里它防的是"VaultSetup 正在连接时从笔记页返回"。终态下 `VaultSetupViewModel` 只活在 VaultSetup entry 里，笔记页在栈顶时不可能有连接在进行。
     - 全局 `onBack` 里的 `!vaultSetupViewModel.uiState.value.isBusy` 同样删除。连接中禁止返回由 VaultSetup 页自己负责：`isBusy` 时注册一个空的 `NavigationBackHandler`（与 `AskScreen` 第 68-71 行保存中阻止返回的做法相同）。
  5. **设置总页的 slot**。现在 `SettingsRoute(vaultViewModel, settingsViewModel, ...)`，设置页拿 vault 的 ViewModel，`SettingsViewModel` 拿 `syncRepository` 算同步摘要。改法：`SettingsRoute` 只拿自己的 `SettingsViewModel`（外观、语言），其余各组由 slot 传入，slot 内容由提供方 feature 自己的 ViewModel 驱动。页面排列不变：vault → 外观 → 语言 → 笔记 → 搜索（语义搜索、模型）→ 同步 → 图片 → 存储权限 → 关于。只有一个提供方的组整组作为 slot（提供方自己画 `SettingsGroup`）。"搜索"组混了 search 和 agent，改为两个行级 slot，由设置页给出行号和总行数，保证分段圆角不变。
  6. **首页 slot**。现在 `HomeViewModel` 持有 `searchHistoryRepository`、`semanticSearchRepository`、`syncRepository`。改法：`HomeRoute` 接收 `searchSlot` 和 `syncStatusSlot`，由 search 和 sync 的 ViewModel 驱动。`onManageSemanticSearch`、`onOpenSyncSettings`、`onOpenSearchResult` 三个回调从 `HomeRoute` 移到对应 slot。
  7. **笔记页 weave slot**。现在 `WeaveAction(vault, noteId, app.evidence, noteViewModel, focus, ...)` 由导航直接把 `NoteViewModel` 交给 weave。改法：`NoteRoute` 的 `weaveAction` slot 改为接收 note 提供的 `WeaveHost`（note api 的接口），search 的 weave slot 只通过它读正文、取选区、保存后离开、写入链接。
  8. **首页就绪释放 splash**。现在导航层 `homeViewModel.uiState.first { !it.isLoading }`。改法：`HomeRoute` 新增回调 `onContentReady`，首页自己在首次加载完成时调用，导航传 `launchGate::release`。
  9. `isCompactWindow`、`LoadingPage`、`LocalSharedTransitionScope`、`LoomaTokens` 改 import 到 `core.ui.*`。
- **关键代码**（外壳）：

```kotlin
private val LocalSceneBackState = compositionLocalOf<NavigationEventState<SceneInfo<NavKey>>> {
    error("Missing scene back state")
}

@Composable
internal fun LoomaNavGraph(app: LoomaApp, launchGate: LaunchGate, modifier: Modifier = Modifier) {
    val status by app.vaults.status.collectAsStateWithLifecycle()
    val ready = status as? VaultStatus.Ready

    LaunchedEffect(status) {
        if (status !is VaultStatus.Checking && ready == null) launchGate.release()
    }
    if (status is VaultStatus.Checking) {
        LoadingPage(modifier = modifier, loading = launchGate.isReleased)
        return
    }

    val backStack = rememberNavBackStack(if (ready != null) LoomaRoute.Home else LoomaRoute.VaultSetup)
    val navigator = remember(backStack) { LoomaNavigator(backStack) }
    val mustReset = ready == null && backStack.singleOrNull() != LoomaRoute.VaultSetup
    LaunchedEffect(mustReset) { if (mustReset) navigator.resetTo(LoomaRoute.VaultSetup) }
    if (mustReset) return

    val current = backStack.lastOrNull()
    LaunchedEffect(ready, current) {
        if (ready != null && current != LoomaRoute.Home) launchGate.release()
    }

    val railState = rememberWideNavigationRailState()
    val compact = isCompactWindow()
    val scope = rememberCoroutineScope()
    val modalRailOpen = compact && railState.targetValue == WideNavigationRailValue.Expanded
    LaunchedEffect(compact) { if (compact) railState.snapTo(WideNavigationRailValue.Collapsed) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = modalRailOpen,
        onBackCompleted = { scope.launch { railState.collapse() } },
    )

    val shell = NavShell(
        navigator = navigator,
        vault = ready?.vault,
        launchGate = launchGate,
        backEnabled = { backStack.size > 1 && !modalRailOpen },
        sceneBackState = { LocalSceneBackState.current },
        toggleRail = { scope.launch { railState.toggle() } },
    )

    LoomaNavigationRail(
        state = railState,
        compact = compact,
        current = current.toDestination(),
        vaultName = ready?.vault?.name.orEmpty(),
        onSelect = { target ->
            if (compact) scope.launch { railState.collapse() }
            navigator.select(target)
        },
        modifier = modifier.fillMaxSize(),
    ) {
        val transitions = rememberLoomaTransitions()
        val entries = rememberDecoratedNavEntries(
            backStack = backStack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider { loomaEntries(app, shell, transitions) },
        )
        val sceneState = rememberSceneState(
            entries = entries,
            sceneStrategies = listOf(SinglePaneSceneStrategy()),
            onBack = navigator::popUnlessNote,
        )
        val sceneBackState = rememberNavigationEventState(sceneState)
        if (current !is LoomaRoute.Note) {
            NavigationBackHandler(
                state = sceneBackState,
                isBackEnabled = backStack.size > 1 && !modalRailOpen,
                onBackCompleted = navigator::popUnlessNote,
            )
        }
        SharedTransitionLayout {
            CompositionLocalProvider(
                LocalSceneBackState provides sceneBackState,
                LocalSharedTransitionScope provides this,
            ) {
                NavDisplay(
                    sceneState = sceneState,
                    navigationEventState = sceneBackState,
                    modifier = Modifier.fillMaxSize().background(LoomaTokens.colors.page),
                    transitionSpec = transitions.push,
                    popTransitionSpec = transitions.pop,
                    predictivePopTransitionSpec = transitions.predictivePop,
                )
            }
        }
    }
}

internal class NavShell(
    val navigator: LoomaNavigator,
    val vault: Vault?,
    val launchGate: LaunchGate,
    val backEnabled: () -> Boolean,
    val sceneBackState: @Composable () -> NavigationEventState<SceneInfo<NavKey>>,
    val toggleRail: () -> Unit,
)
```

`NavShell` 只是把 entry 需要的导航外壳状态打包传进 `LoomaEntries.kt`，免得 `loomaEntries` 有 7 个参数。如果拆文件后觉得它只是转发，可以把 `loomaEntries` 写回 `LoomaNavGraph.kt` 同文件里的闭包，删掉 `NavShell`。

### 新增 navigation/LoomaEntries.kt

- **来源 -> 目标**：从 `LoomaNavGraph.kt` 第 210-532 行的 `entryProvider { ... }` 搬出并改写。
- **用途**：每个 `NavKey` 对应的页面。每个 entry 做三件事：用对应 Module 的 factory 创建 entry 级 ViewModel；把导航回调接到 `EntryNavigator`；把其他 feature 的 slot 传给宿主页面。
- **依赖**：各 feature 的 `<Feature>Module` 和对外 Route composable；`LoomaRoute`；`LoomaNavigator`；`LoomaTransitions`。
- **使用方**：`LoomaNavGraph.kt`。
- **是否有必要存在**：有。这是 app 层唯一的 slot 拼装处。
- **问题与改法**：见上一节第 1、3-8 条。`ModelSettings`、`LocalModels`、`ApiConnections` 三个 entry 各自创建 `ModelSettingsViewModel`，是 agent 的选择，app 只调 factory。
- **关键代码**（各 Module 的成员名是建议名，以各 feature 章节的定稿为准）：

```kotlin
internal fun EntryProviderScope<NavKey>.loomaEntries(app: LoomaApp, shell: NavShell, transitions: LoomaTransitions) {
    val navigator = shell.navigator
    val vault = shell.vault

    entry<LoomaRoute.VaultSetup> {
        VaultSetupRoute(
            viewModel = viewModel(factory = app.vault.setupViewModelFactory),
            onConnected = { navigator.resetTo(LoomaRoute.Home) },
            modifier = Modifier.fillMaxSize(),
        )
    }

    entry<LoomaRoute.Home>(
        clazzContentKey = { "home/${vault?.id?.value.orEmpty()}" },
        metadata = transitions.fade,
    ) { key ->
        val nav = navigator.from(key)
        HomeRoute(
            viewModel = viewModel(factory = app.home.homeViewModelFactory),
            loadingFeedbackEnabled = shell.launchGate.isReleased,
            onContentReady = shell.launchGate::release,
            onOpenNote = { nav.push(LoomaRoute.Note.from(it)) },
            onCreatedNote = { nav.push(LoomaRoute.Note.from(it, isNew = true)) },
            onMenuClick = shell.toggleRail,
            onSettingsClick = { nav.push(LoomaRoute.Settings) },
            searchSlot = { host ->
                app.search.HomeSearch(
                    host = host,
                    onOpenResult = { id, passage -> nav.push(LoomaRoute.Note.from(id, passage = passage)) },
                    onManageSemanticSearch = { nav.push(LoomaRoute.SemanticSearchSettings) },
                )
            },
            syncStatusSlot = { modifier ->
                app.sync.StatusBanner(
                    onOpenSettings = { nav.push(LoomaRoute.SyncSettings) },
                    modifier = modifier,
                )
            },
        )
    }

    entry<LoomaRoute.Ask>(
        clazzContentKey = { "ask/${vault?.id?.value.orEmpty()}" },
        metadata = transitions.fade,
    ) { key ->
        val active = vault ?: return@entry
        val nav = navigator.from(key)
        AskRoute(
            viewModel = viewModel(factory = app.agent.askViewModelFactory(active)),
            onNavigateUp = nav::up,
            onOpenNote = { nav.push(LoomaRoute.Note.from(it)) },
            onManageModels = { nav.push(LoomaRoute.ModelSettings) },
        )
    }

    entry<LoomaRoute.Trash>(metadata = transitions.fade) { key ->
        TrashRoute(
            viewModel = viewModel(factory = app.home.trashViewModelFactory),
            onNavigateUp = navigator.from(key)::up,
        )
    }

    entry<LoomaRoute.Settings>(metadata = transitions.fade) { key ->
        val nav = navigator.from(key)
        SettingsRoute(
            viewModel = viewModel(factory = app.settings.settingsViewModelFactory),
            onNavigateUp = nav::up,
            onAboutClick = { nav.push(LoomaRoute.About) },
            vaultSection = { app.vault.SettingsVaultSection(onChangeVault = { nav.push(LoomaRoute.VaultSetup) }) },
            noteSection = { app.note.SettingsSection() },
            semanticSearchRow = { position ->
                app.search.SettingsRow(position, onClick = { nav.push(LoomaRoute.SemanticSearchSettings) })
            },
            modelsRow = { position ->
                app.agent.SettingsRow(position, onClick = { nav.push(LoomaRoute.ModelSettings) })
            },
            syncSection = { app.sync.SettingsSection(onClick = { nav.push(LoomaRoute.SyncSettings) }) },
            imageBedSection = { app.imageBed.SettingsSection(onClick = { nav.push(LoomaRoute.ImageBedSettings) }) },
            storageSection = { app.vault.SettingsStorageSection() },
        )
    }

    entry<LoomaRoute.About> { key -> AboutRoute(onNavigateUp = navigator.from(key)::up) }

    entry<LoomaRoute.SemanticSearchSettings> { key ->
        SemanticSearchSettingsRoute(
            viewModel = viewModel(factory = app.search.settingsViewModelFactory),
            onNavigateUp = navigator.from(key)::up,
        )
    }

    entry<LoomaRoute.SyncSettings> { key ->
        SyncSettingsRoute(
            viewModel = viewModel(factory = app.sync.settingsViewModelFactory),
            onNavigateUp = navigator.from(key)::up,
        )
    }

    entry<LoomaRoute.ImageBedSettings> { key ->
        ImageBedSettingsRoute(
            viewModel = viewModel(factory = app.imageBed.settingsViewModelFactory),
            onNavigateUp = navigator.from(key)::up,
        )
    }

    entry<LoomaRoute.ModelSettings> { key ->
        val nav = navigator.from(key)
        ModelSettingsRoute(
            viewModel = viewModel(factory = app.agent.modelSettingsViewModelFactory),
            onOpenLocal = { nav.push(LoomaRoute.LocalModels) },
            onOpenApi = { nav.push(LoomaRoute.ApiConnections) },
            onNavigateUp = nav::up,
        )
    }

    entry<LoomaRoute.LocalModels> { key ->
        LocalModelsRoute(
            viewModel = viewModel(factory = app.agent.modelSettingsViewModelFactory),
            onNavigateUp = navigator.from(key)::up,
        )
    }

    entry<LoomaRoute.ApiConnections> { key ->
        val nav = navigator.from(key)
        ApiConnectionsRoute(
            viewModel = viewModel(factory = app.agent.modelSettingsViewModelFactory),
            onEdit = { nav.push(LoomaRoute.ApiConnectionEdit(it)) },
            onNavigateUp = nav::up,
        )
    }

    entry<LoomaRoute.ApiConnectionEdit> { route ->
        val nav = navigator.from(route)
        ApiConnectionEditRoute(
            viewModel = viewModel(factory = app.agent.apiConnectionEditViewModelFactory(route.connectionId)),
            onDuplicated = { nav.replace(LoomaRoute.ApiConnectionEdit(it)) },
            onNavigateUp = nav::up,
        )
    }

    entry<LoomaRoute.Note>(clazzContentKey = { it.visitId }, metadata = transitions.note) { route ->
        val nav = navigator.forNote(route.visitId)
        NoteRoute(
            viewModel = viewModel(factory = app.note.noteViewModelFactory(route.noteId, isNew = route.isNew)),
            noteId = route.noteId,
            retargetVersion = route.retargetVersion,
            passage = route.passage,
            sceneBackState = shell.sceneBackState(),
            backEnabled = nav.isTop() && shell.backEnabled(),
            onNavigateUp = nav::up,
            onOpenNote = { nav.push(LoomaRoute.Note.from(it)) },
            onRenameNavigate = { from, to -> navigator.retargetNoteVisits(from, to, route.visitId) },
            weaveAction = { host ->
                app.search.WeaveAction(
                    host = host,
                    onOpen = { id, passage -> nav.push(LoomaRoute.Note.from(id, passage = passage)) },
                    onOpenSemanticSettings = { nav.push(LoomaRoute.SemanticSearchSettings) },
                )
            },
        )
    }
}
```

和 `main` 相比的行为差异：
- `main` 的笔记页标题缓冲 `titleBuffer`（`rememberSaveable(saver = TextFieldState.Saver)`）和 `titleFocused` 是在导航层建的。它们只服务于笔记页，移进 `NoteRoute` 内部。`main` 里 `titleFocused` 只写不读（第 458、480 行），`feature.note.titleEditFor` 只 import 未使用（第 77 行），两者都是死代码，直接删。
- `SemanticSearchSettingsRoute` 和 `SyncSettingsRoute` 不再接收 `vaultName`。页面 ViewModel 从 `VaultRepository.currentVault` 自己派生。
- `onSettingsClick` 在 `main` 里的守卫是"栈顶不是 Settings"，其余是"栈顶是本页"。统一成"栈顶是本页"，效果相同。

### MainActivity.kt → MainActivity.kt

- **来源 -> 目标**：保留，去掉 Activity 级 ViewModel。
- **用途**：`AppCompatActivity`（应用内切换语言需要）。装 splash，按 `LaunchGate` 控制 splash 停留，开启 edge-to-edge，读外观设置套 `LoomaTheme`，进入 `LoomaNavGraph`。
- **依赖**：`data.settings.AppSettings`，`feature.vault.VaultSetupViewModel`，`navigation.LoomaNavGraph`，`ui.theme.LoomaTheme`。
- **使用方**：`AndroidManifest.xml`。
- **是否有必要存在**：有。
- **问题与改法**：
  - `vaultSetupViewModel by viewModels` 删除，原因见 `LoomaNavGraph.kt` 第 2 条。
  - `container.settingsRepository.settings` 读全局设置。终态没有全局 `SettingsRepository`。改法：读 settings feature 对外暴露的外观配置 `app.settings.appearance`。
  - vault 状态刷新从导航层 `LifecycleEventEffect(ON_START)` 挪到 `onStart()`。
- **关键代码**：

```kotlin
class MainActivity : AppCompatActivity() {
    private val app get() = application as LoomaApp

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchGate = LaunchGate()
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition { !launchGate.isReleased && launchGate.remainingMillis > 0 }
        lifecycleScope.launch {
            delay(launchGate.remainingMillis.milliseconds)
            launchGate.release()
        }
        enableEdgeToEdge()
        setContent {
            val appearance by app.settings.appearance.collectAsStateWithLifecycle(initialValue = Appearance())
            LoomaTheme(dynamicColor = appearance.dynamicColor, preset = appearance.themePreset) {
                LoomaNavGraph(app = app, launchGate = launchGate)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.vaults.refresh()
    }
}
```

### LoomaApp.kt → LoomaApp.kt

- **来源 -> 目标**：保留，内容换成"核心单例 + 各 Module"。
- **用途**：手动 DI 容器。`by lazy` 持有 core 单例和每个 feature 的 Module；提供 app 级 `CoroutineScope`；在 `onCreate` 启动必须常驻的订阅；`onTrimMemory` 时释放空闲的本地模型；实现 Coil 的 `SingletonImageLoader.Factory`；实现各 feature 定义的 Worker 宿主接口。
- **依赖**：`main` 里 import 了 45 个 `data.*` 类和一个 `feature.ask.HybridAsk`（见文件头）。
- **使用方**：`AndroidManifest.xml`，`MainActivity.kt`，`navigation/LoomaNavGraph.kt`，以及三个 Worker：`data/assistant/local/GenerationModelDownloadWorker.kt`（第 33 行）、`data/search/SemanticSearchWorkers.kt`（第 58 行）、`data/sync/SyncWorker.kt`（第 38 行）。
- **是否有必要存在**：有。
- **问题与改法**：
  1. **app 知道每个 feature 的内部构造**（例如 agent 的 7 个 tool、3 个 model provider、Firebase、会话管理）。改法：每个 feature 一个 Module，内部自己 `by lazy` 构造实现，`LoomaApp` 只传 core 单例和别的 feature 的 api 实例。
  2. **`NoteRepository` 构造时回调 `semanticSearchRepository`**（`main` 第 70-82 行），笔记层通过 lambda 知道语义索引。改法：`core/note` 发出 `changes: Flow<NoteChange>`，`core/index` 和 search 自己订阅。订阅必须在启动时就开始，否则启动后第一批变更没人收。所以 `onCreate` 调 `index.start()` 和 `search.start()`，两者都在 `appScope` 里 launch 收集，重复调用无副作用。
  3. **Worker 反向依赖 `LoomaApp`**。三个 Worker 写 `(applicationContext as LoomaApp).xxx`，feature 依赖了 app。改法：每个带 Worker 的 Module 在自己包里定义宿主接口 `Host { val <name>: <Feature>Module }`，Worker 写 `(applicationContext as SearchModule.Host).search`，`LoomaApp` 实现这些接口。比自定义 `WorkerFactory` 少改 manifest（不用移除 `WorkManagerInitializer`），也不会在 WorkManager 初始化时把所有 Module 提前构造出来。
  4. **`isOnline()`** 只有 agent 的混合问答用。改法：移进 `AgentModule`，用传入的 `Context` 查 `ConnectivityManager`。
  5. **`FirebaseBootstrap.initialize(this)`** 在 `onCreate` 调用，结果 `firebaseConfigured` 传给两个 agent 类。改法：移进 `AgentModule`，作为 `by lazy` 在首次使用 Firebase 时初始化。
  6. **`isLowMemoryDevice()`** 是 `LocalModelSession` 的构造参数，是设备策略。保留在 `LoomaApp`，不另建类。
  7. **`updateSemanticIndex` 的吞异常包装**属于 search 的订阅逻辑，移进 search。
  8. **Coil 配置**移到 `core/ui/image/newLoomaImageLoader`（见第 8 步），`newImageLoader` 一行委托。
  9. **`FolderRepository`** 只转发 `NoteRepository`，按规则 8 删除（由 home/第 7 步 章节处理），这里不再构造。
- **关键代码**（core 类名按 第 7 步 等章节定稿替换）：

```kotlin
class LoomaApp : Application(),
    SingletonImageLoader.Factory,
    SearchModule.Host,
    SyncModule.Host,
    AgentModule.Host {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(this, vaultStorage, appScope) }
    private val notes by lazy { NoteRepository(vaults, appScope) }
    private val index by lazy { NoteIndex(this, vaults, notes, appScope) }
    private val httpClient by lazy { createLoomaHttpClient() }
    private val credentials by lazy { CredentialCipher() }
    private val localModels = LocalModelSession(lowMemory = ::isLowMemoryDevice)

    val vault by lazy { VaultModule(vaults, vaultStorage) }
    val settings by lazy { SettingsModule(this) }
    override val search by lazy { SearchModule(this, vaults, notes, index, localModels, appScope) }
    override val sync by lazy { SyncModule(this, vaults, notes, httpClient, credentials, appScope) }
    val imageBed by lazy { ImageBedModule(this, vaults, httpClient, credentials) }
    override val agent by lazy {
        AgentModule(
            context = this,
            vaults = vaults,
            notes = notes,
            index = index,
            searcher = search.searcher,
            retriever = search.retriever,
            httpClient = httpClient,
            localModels = localModels,
        )
    }
    val home by lazy { HomeModule(vaults, notes, index) }
    val note by lazy { NoteModule(this, vaults, notes, index, imageBed.inserter) }

    override fun onCreate() {
        super.onCreate()
        index.start()
        search.start()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) localModels.releaseIdle()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = newLoomaImageLoader(context)

    private fun isLowMemoryDevice(): Boolean {
        val manager = getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || info.totalMem < LOW_MEMORY_BYTES
    }

    private companion object {
        const val LOW_MEMORY_BYTES = 6_000_000_000L
    }
}
```

`appScope` 不需要取消：`Application` 和进程同寿命。用 `SupervisorJob`，一个订阅崩溃不拖垮其他订阅。

Module 构造顺序没有环：`agent` 依赖 `search` 的 api，`note` 依赖 `imageBed` 的 api，其余只依赖 core。`main` 里 `noteRepository` 和 `semanticSearchRepository` 互相引用（靠 `lazy` 绕过），终态下由 `changes` 流打破。

### 对外契约

app 层不对外暴露 api。它消费以下各 feature 的成员（名字是建议名，以各 feature 章节定稿为准）：

```kotlin
// core/vault（已迁移）
class VaultRepository { val status: StateFlow<VaultStatus>; fun refresh() }

// vault
class VaultModule(vaults: VaultRepository, storage: VaultStorageAccess) {
    val setupViewModelFactory: ViewModelProvider.Factory
    @Composable fun SettingsVaultSection(onChangeVault: () -> Unit)
    @Composable fun SettingsStorageSection()
}
@Composable fun VaultSetupRoute(viewModel: VaultSetupViewModel, onConnected: () -> Unit, modifier: Modifier = Modifier)

// home
class HomeModule { val homeViewModelFactory: ViewModelProvider.Factory; val trashViewModelFactory: ViewModelProvider.Factory }
@Composable fun HomeRoute(
    viewModel: HomeViewModel,
    loadingFeedbackEnabled: Boolean,
    onContentReady: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    onCreatedNote: (NoteId) -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    searchSlot: @Composable (HomeSearchHost) -> Unit,
    syncStatusSlot: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
)

// note（api 包）
interface WeaveHost {
    val noteId: NoteId
    fun selection(): TextRange?
    fun snapshot(): String
    suspend fun prepareToOpenLinkedNote(): Boolean
    suspend fun applyWeave(edit: WeaveEdit): Boolean
}
class NoteModule {
    fun noteViewModelFactory(id: NoteId, isNew: Boolean): ViewModelProvider.Factory
    @Composable fun SettingsSection()
}
@Composable fun NoteRoute(
    viewModel: NoteViewModel,
    noteId: NoteId,
    retargetVersion: Long,
    passage: PassageAnchor?,
    sceneBackState: NavigationEventState<*>,
    backEnabled: Boolean,
    onNavigateUp: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    onRenameNavigate: (NoteId, NoteId) -> Unit,
    weaveAction: @Composable (WeaveHost) -> Unit,
    modifier: Modifier = Modifier,
)

// search
class SearchModule {
    interface Host { val search: SearchModule }
    val searcher: NoteSearcher
    val retriever: VaultRetriever
    val settingsViewModelFactory: ViewModelProvider.Factory
    fun start()
    @Composable fun HomeSearch(host: HomeSearchHost, onOpenResult: (NoteId, PassageAnchor?) -> Unit, onManageSemanticSearch: () -> Unit)
    @Composable fun WeaveAction(host: WeaveHost, onOpen: (NoteId, PassageAnchor?) -> Unit, onOpenSemanticSettings: () -> Unit)
    @Composable fun SettingsRow(position: SettingsRowPosition, onClick: () -> Unit)
}

// sync
class SyncModule {
    interface Host { val sync: SyncModule }
    val settingsViewModelFactory: ViewModelProvider.Factory
    @Composable fun StatusBanner(onOpenSettings: () -> Unit, modifier: Modifier)
    @Composable fun SettingsSection(onClick: () -> Unit)
}

// imagebed
class ImageBedModule {
    val inserter: ImageInserter
    val settingsViewModelFactory: ViewModelProvider.Factory
    @Composable fun SettingsSection(onClick: () -> Unit)
}

// agent
class AgentModule {
    interface Host { val agent: AgentModule }
    fun askViewModelFactory(vault: Vault): ViewModelProvider.Factory
    val modelSettingsViewModelFactory: ViewModelProvider.Factory
    fun apiConnectionEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory
    @Composable fun SettingsRow(position: SettingsRowPosition, onClick: () -> Unit)
}

// settings
class SettingsModule(context: Context) {
    val appearance: Flow<Appearance>
    val settingsViewModelFactory: ViewModelProvider.Factory
}
@Composable fun SettingsRoute(
    viewModel: SettingsViewModel,
    onNavigateUp: () -> Unit,
    onAboutClick: () -> Unit,
    vaultSection: @Composable () -> Unit,
    noteSection: @Composable () -> Unit,
    semanticSearchRow: @Composable (SettingsRowPosition) -> Unit,
    modelsRow: @Composable (SettingsRowPosition) -> Unit,
    syncSection: @Composable () -> Unit,
    imageBedSection: @Composable () -> Unit,
    storageSection: @Composable () -> Unit,
    modifier: Modifier = Modifier,
)

// core/ui/components（由 settings 章节从 feature/settings/SettingsComponents.kt 搬来，slot 提供方要用同样的行样式）
data class SettingsRowPosition(val index: Int, val count: Int)
@Composable fun SettingsGroup(title: String, content: @Composable () -> Unit)
@Composable fun SettingsRow(position: SettingsRowPosition, title: String, description: String? = null, hint: String? = null, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null)
@Composable fun SettingsSwitchRow(position: SettingsRowPosition, title: String, description: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit)

// core/model
@Serializable data class PassageAnchor(val revision: String, val start: Int, val end: Int)
```

slot 的 Composable 写成 Module 的成员函数，方便 app 层用 `app.search.HomeSearch(...)` 调用；它们在函数体里用 `viewModel(factory = ...)` 创建提供方自己的 ViewModel，ViewModel 挂在宿主 entry 的 `ViewModelStore` 上，随宿主页面销毁。

### 反向依赖与可行性

`main` 里 app 层违反目标方向的 import：

| 文件 | 被 import 的符号 | 打破办法 |
|---|---|---|
| `navigation/LoomaRoute.kt` | `feature.vault.VaultSelection`、`VaultSetupUiState`、`VaultState` | 删除 `vaultStackReset`，改读 `core.vault.VaultStatus` + `onConnected` |
| `navigation/LoomaRoute.kt` | `domain.search.PassageAnchor` | 移到 `core/model` |
| `navigation/LoomaNavGraph.kt` | `feature.note.NoteLeave`、`NoteViewModel.requestLeave`、`uiState.leave` | `NoteBackHandler` 移进 note，`NoteRoute` 接收 `sceneBackState`/`backEnabled` |
| `navigation/LoomaNavGraph.kt` | `feature.note.components.WeaveAction` | 改为 search 的 weave slot，经 note api 的 `WeaveHost` |
| `navigation/LoomaNavGraph.kt` | `HomeViewModel.uiState`（读 `isLoading`） | `HomeRoute(onContentReady)` 回调 |
| `navigation/LoomaNavGraph.kt` | `VaultSetupViewModel.uiState.isBusy`、`refreshVaultStatus`、`onActivationHandled` | VaultSetup 页自己阻止返回；`MainActivity.onStart` 调 `vaults.refresh()`；握手删除 |
| `navigation/LoomaNavGraph.kt`、`LoomaNavigationRail.kt` | `ui.components.LoomaIcon` | `Icon(painterResource(..))` |
| `LoomaApp.kt` | `feature.ask.HybridAsk` | 移进 `AgentModule` |
| `MainActivity.kt` | `data.settings.AppSettings` | 改读 `SettingsModule.appearance` |
| `data/search/SemanticSearchWorkers.kt` → `LoomaApp` | `LoomaApp.semanticSearchRepository` | `SearchModule.Host` |
| `data/sync/SyncWorker.kt` → `LoomaApp` | `LoomaApp.syncRepository` | `SyncModule.Host` |
| `data/assistant/local/GenerationModelDownloadWorker.kt` → `LoomaApp` | `LoomaApp.localModelRepository` | `AgentModule.Host` |

app 层依赖 feature 和 core 是允许方向，其余 import 不列出。

需要其他章节配合、否则会出 bug 的点：

1. **可行性阻碍：`onConnected` 必须在 `VaultStatus` 已变成新 vault 的 `Ready` 之后才触发。** 工作区当前的 `feature/vault/VaultSetupViewModel.kt` 在 `vaults.connect()` 返回后立刻置 `connected = true`。但 `status` 由 `combine(...).flowOn(IO).stateIn(...)` 异步更新，此时它可能还是 `None`（首次连接）。若导航此时 `resetTo(Home)`，下一帧 `mustReset` 为真，又被重置回 `[VaultSetup]`，而新的 `VaultSetupViewModel` 的 `connected` 是 false，用户卡在选择页。换 vault 时还会让首页用旧 vault 的 id 做 `contentKey`。`main` 用 `Activated(vault) == status.vault` 比较避开了这个问题。建议：`VaultSetupViewModel` 在 `LocalState` 里记下连接的目录，`connected` 由 `combine` 派生为 `local 已连接 && status is Ready && status.vault.rootPath == 目录.canonicalPath`。这正好符合 架构规则 第 4 条"能派生的状态用 combine 派生"。
2. **首页 sync 状态条 slot 的留白。** `main` 的 `HomeContent`（`HomeScreen.kt` 第 610-650 行）用 `hasBanners = stalled != null || error != null || syncBanner != null` 决定横幅列的上内边距和下方内容是否去掉顶部 inset。slot 化后 home 不知道 sync 条是否有内容。建议 home 用一个自定义 `Layout` 包住横幅列：子项测量总高为 0 时整列高度为 0、不加内边距，并把这个结果交给下方内容决定 inset。不能用"slot 回调告诉宿主是否可见"，那是 State 握手。这一条由 home 章节落实。
3. **`changes` 流的订阅时机。** 若 `core/note` 的 `changes` 是无 replay 的 `SharedFlow`，`index.start()`/`search.start()` 必须在第一次笔记写入之前调用。放在 `LoomaApp.onCreate` 满足这一点，因为任何 Activity 和 Worker 都在它之后运行。第 7 步 和 search 章节需要提供幂等的 `start()`。
4. **单 Gradle 模块下 `internal` 不隔离 feature。** 架构规则 第 2 条要求"实现 internal，只能依赖 api 包"。所有 feature 都在 `:app` 里，Kotlin 的 `internal` 是模块级可见，home 仍能 import note 的 `NoteViewModel` 内部方法，编译器不会拦。这不阻碍迁移，但规则无法被编译器保证。建议仿照 `verifyTypography` 在 `app/build.gradle.kts` 加一个 `verifyFeatureBoundaries` 任务：扫描 `feature/<a>/` 下的 import，凡是 `com.example.looma.feature.<b>.` 且 `<b> != <a>` 且不以 `.api.` 开头的就失败；同时检查 `core/` 下不出现 `com.example.looma.feature.`。这是共享文件（构建脚本）变更，需单独确认。

### 验证

1. `.\gradlew.bat :app:assembleDebug` 通过。
2. `git grep -n -E "as LoomaApp\b" -- app/src/main/java/com/example/looma/feature app/src/main/java/com/example/looma/core` 无结果。
3. `git grep -n -P "import com\.example\.looma\.feature\.[a-z]+\.(?!api\.)" -- app/src/main/java/com/example/looma/navigation` 只命中各 feature 的 `XxxRoute`、`XxxModule` 和 ViewModel 类型，不命中 `NoteLeave`、`VaultState`、`VaultSelection`、`components.`。
4. 在 app 上逐项看：
   - 冷启动：已连接 vault 时 splash 停到首页列表出现，最长 1 秒；未连接时直接进 VaultSetup。
   - 首次连接 vault：选文件夹、确认，进入首页，不会弹回选择页（对应可行性第 1 条）。
   - 设置 → 更换 vault → 选另一个文件夹：回到首页，显示新 vault 的笔记；rail 标题是新 vault 名。
   - 在系统设置里撤销"所有文件访问"权限后切回 app：返回栈重置到 VaultSetup。重新授权回来不自动跳走，点确认后进首页。
   - 笔记页编辑后立刻按返回（含预测式返回手势）：先保存再离开，预测式返回动画仍是缩到 0.90。保存失败时返回被拦住并显示错误。
   - 紧凑窗口打开 rail，按返回先收起 rail，不离开页面。
   - 首页搜索、语义搜索结果点进笔记会滚到命中段落；首页同步状态条点"查看"进同步设置；无横幅时首页列表顶部间距与 `main` 一致（对应可行性第 2 条）。
   - 笔记页 Weave 打开建议、点建议打开链接笔记、确认后链接写入正文。
   - 设置页各组顺序、分段圆角、同步摘要、图床摘要、存储权限按钮与 `main` 一致。
   - 卡片到笔记页的容器变换动画仍在。
   - 后台触发一次同步和语义索引 Worker（例如在同步设置里点同步），能正常完成（对应 Worker 宿主接口）。
5. 若采纳可行性第 4 条，`.\gradlew.bat check` 包含 `verifyFeatureBoundaries` 并通过。

### 未证实

- Nav3 `1.3.0-alpha03` 中 `entryProvider` DSL 的接收者类型名。本文写作 `EntryProviderScope<NavKey>`，本地 Gradle 缓存只有 1.1.1，没核对 alpha03 的源码。若名字不同，`loomaEntries` 的接收者类型跟着改。
- 子 composable 里注册的 `NavigationBackHandler` 会覆盖外层同类 handler，这一点依据 `main` 的 `AskScreen` 第 68-71 行已在用这个模式，没有单独测试 VaultSetup 页的情况。
- `FirebaseBootstrap.initialize` 推迟到首次使用是否安全（例如 App Check 是否要求在 `Application.onCreate` 里初始化）。没读 `FirebaseBootstrap.kt` 和 debug 的 `FirebaseAppCheckProvider.kt`。如果要求早初始化，保留在 `LoomaApp.onCreate` 调 `agent.initializeFirebase()`，代价是 agent Module 在启动时被构造。
- `HomeSearchHost` 的字段（`main` 里 `HomeSearchOverlay` 需要 `SearchBarState`、`inputField`、`isGridMode`、`homeVisible`），以及 `WeaveHost`、`WeaveEdit` 的具体成员，由 home、note、search 章节定稿。本文只确定 slot 的方向和挂载点。
- 回收站并入 home（`app.home.trashViewModelFactory`）是假设，以 home 章节结论为准。
- `MainActivity.onStart()` 刷新与 `main` 的 `LifecycleEventEffect(ON_START)` 时机等价，这是按两者都挂在 Activity 生命周期 `ON_START` 推断。

---

## 第 20 步：收尾

依赖全部步骤。

- **删除 Home 占位页**：`feature/home/HomePlaceholder.kt` 在第 12 步就该删掉，这里确认它已经不在。
- **重建 debug 和 devRelease 的 App Check 文件**：按第 16 步在 `src/debug/java` 和 `src/release/java` 两个 source set 里各放一份 `FirebaseAppCheckProvider.kt`，包名和第 16 步一致。
- **处理测试**：`app/src/test` 和 `app/src/androidTest` 里引用旧符号的测试，删掉或以后重写，由你决定。之后让 `.\gradlew.bat :markdown-core:test :app:testDebugUnitTest` 重新通过。
- **重写 `android/AGENTS.md` 的 Layout 一节**：按新结构写。同时删掉所有已不存在的名字，例如 `LoomaIcon`、`SettingsRepository`、`NoteIndexDatabase`、`raw/keep.xml`，并把「数据库」一条改成四个库。
- **更新 verify skill**：运行 `/maintain-verification-skill`，同步 `.agents/skills/verify/`。更新后，按每一步「验证」里写的场景在模拟器上走一遍。
- **最终检查**：运行 `.\gradlew.bat assembleDebug assembleDevRelease check`，其中 `check` 包含 lint、`verifyTypography` 和 `verifyFeatureBoundaries`。另外确认 `rg "com\.example\.looma\.(data|domain|ui)\." app/src` 搜不到任何结果。
