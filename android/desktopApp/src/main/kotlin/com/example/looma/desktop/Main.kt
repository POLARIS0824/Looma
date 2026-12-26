package com.example.looma.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.locale.createDesktopLocaleDataStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.core.ui.theme.LoomaTheme
import java.awt.Dimension
import java.io.File
import kotlin.math.roundToInt
import kotlin.system.exitProcess
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private class LoomaTrayIconPainter : Painter() {
    override val intrinsicSize: Size = Size(32f, 32f)

    override fun DrawScope.onDraw() {
        drawRoundRect(
            color = Color(0xFF3E6373),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(size.width * 0.25f, size.height * 0.25f),
        )
        drawRoundRect(
            color = Color(0xFFF6F8FA),
            topLeft = Offset(size.width * 0.28f, size.height * 0.22f),
            size = Size(size.width * 0.18f, size.height * 0.56f),
            cornerRadius = CornerRadius(2f, 2f),
        )
        drawRoundRect(
            color = Color(0xFFF6F8FA),
            topLeft = Offset(size.width * 0.28f, size.height * 0.62f),
            size = Size(size.width * 0.44f, size.height * 0.16f),
            cornerRadius = CornerRadius(2f, 2f),
        )
    }
}

fun main(args: Array<String>) {
    val smokeTestOptions = parseSmokeTestOptions(args)
    if (smokeTestOptions.enabled) {
        val exitCode = runDesktopSmokeTest(logFile = smokeTestOptions.logFile)
        if (exitCode != 0) {
            exitProcess(exitCode)
        }
        return
    }
    application {
    val appPaths = remember { AppPaths() }
    val defaultVaultDir = remember { File(System.getProperty("user.home"), "Looma") }
    val desktopApp = remember { createDesktopGraph(defaultVaultDir, appPaths = appPaths) }
    val graph = desktopApp.graph
    val vaultProvider = desktopApp.vaultProvider
    val workRunner = desktopApp.bindings.workRunner
    val localAiPreferences = desktopApp.bindings.localAiPreferences
    val localePreferences = remember {
        val prefsFile = File(File(System.getProperty("user.home"), ".looma"), "looma_locale.preferences_pb")
        AppLocalePreferences(createDesktopLocaleDataStore(prefsFile))
    }
    val windowPreferences = remember {
        DesktopWindowPreferences(LoomaPreferencesDataStore.getOrCreate(appPaths, "desktop_window"))
    }
    val initialWindowData = remember { runBlocking { windowPreferences.readInitial() } }
    val language by localePreferences.language.collectAsState(initial = AppLanguage.System)

    var windowVisible by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(initialWindowData.zoomScale) }
    var shellActions by remember { mutableStateOf<DesktopShellActions?>(null) }
    val appScope = rememberCoroutineScope()

    val windowState = rememberWindowState(
        placement = if (initialWindowData.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = if (initialWindowData.xDp != null && initialWindowData.yDp != null) {
            WindowPosition.Absolute(initialWindowData.xDp.dp, initialWindowData.yDp.dp)
        } else {
            WindowPosition.PlatformDefault
        },
        size = DpSize(initialWindowData.widthDp.dp, initialWindowData.heightDp.dp),
    )

    val quitApplication: () -> Unit = {
        desktopApp.close()
        graph.appScope.cancel()
        exitApplication()
    }

    val applyZoom: (Float) -> Unit = { target ->
        val coerced = coerceZoomScale(target)
        zoomScale = coerced
        appScope.launch { windowPreferences.saveZoomScale(coerced) }
    }

    LaunchedEffect(windowState) {
        snapshotFlow {
            Triple(windowState.size, windowState.position, windowState.placement)
        }.collectLatest { (size, position, placement) ->
            delay(250L)
            val absolute = position as? WindowPosition.Absolute
            windowPreferences.saveBounds(
                widthDp = size.width.value,
                heightDp = size.height.value,
                xDp = absolute?.x?.value,
                yDp = absolute?.y?.value,
                maximized = placement == WindowPlacement.Maximized,
            )
        }
    }

    val appIcon = remember { LoomaTrayIconPainter() }

    if (isTraySupported) {
        Tray(
            icon = appIcon,
            tooltip = "Looma",
            onAction = { windowVisible = true },
        ) {
            Item(
                text = if (windowVisible) "Hide Looma" else "Show Looma",
                onClick = { windowVisible = !windowVisible },
            )
            Item(
                text = "New Note",
                onClick = {
                    windowVisible = true
                    shellActions?.onNewNote?.invoke()
                },
            )
            Separator()
            Item(
                text = "Quit Looma",
                onClick = quitApplication,
            )
        }
    }

    Window(
        onCloseRequest = quitApplication,
        visible = windowVisible,
        state = windowState,
        title = "Looma",
        icon = appIcon,
    ) {
        LaunchedEffect(window) {
            window.minimumSize = Dimension(MinWindowWidthDp.roundToInt(), MinWindowHeightDp.roundToInt())
        }

        DisposableEffect(window) {
            val disposeDropTarget = installMarkdownDropTarget(window.contentPane) { files ->
                shellActions?.onImportFiles?.invoke(files)
            }
            onDispose { disposeDropTarget() }
        }

        MenuBar {
            Menu("File", mnemonic = 'F') {
                Item(
                    text = "New Note",
                    shortcut = KeyShortcut(Key.N, ctrl = true),
                    onClick = { shellActions?.onNewNote?.invoke() },
                )
                Item(
                    text = "Open Vault...",
                    shortcut = KeyShortcut(Key.O, ctrl = true),
                    onClick = { shellActions?.onOpenVault?.invoke() },
                )
                Item(
                    text = "Refresh Vault",
                    shortcut = KeyShortcut(Key.R, ctrl = true),
                    onClick = { shellActions?.onRefresh?.invoke() },
                )
                Separator()
                if (isTraySupported) {
                    Item(
                        text = "Minimize to Tray",
                        onClick = { windowVisible = false },
                    )
                }
                Item(
                    text = "Exit",
                    shortcut = KeyShortcut(Key.Q, ctrl = true),
                    onClick = quitApplication,
                )
            }
            Menu("Edit", mnemonic = 'E') {
                Item(
                    text = "Save",
                    shortcut = KeyShortcut(Key.S, ctrl = true),
                    onClick = { shellActions?.onSaveNote?.invoke() },
                )
                Item(
                    text = "Toggle Edit / Read",
                    shortcut = KeyShortcut(Key.E, ctrl = true),
                    onClick = { shellActions?.onToggleEditMode?.invoke() },
                )
                Separator()
                Item(
                    text = "Select All",
                    shortcut = KeyShortcut(Key.A, ctrl = true),
                    onClick = { shellActions?.onSelectAll?.invoke() },
                )
                Item(
                    text = "Clear Selection",
                    shortcut = KeyShortcut(Key.Escape),
                    onClick = { shellActions?.onClearSelection?.invoke() },
                )
            }
            Menu("View", mnemonic = 'V') {
                Item(
                    text = "Zoom In",
                    shortcut = KeyShortcut(Key.Equals, ctrl = true),
                    onClick = { applyZoom(zoomInScale(zoomScale)) },
                )
                Item(
                    text = "Zoom Out",
                    shortcut = KeyShortcut(Key.Minus, ctrl = true),
                    onClick = { applyZoom(zoomOutScale(zoomScale)) },
                )
                Item(
                    text = "Reset Zoom",
                    shortcut = KeyShortcut(Key.Zero, ctrl = true),
                    onClick = { applyZoom(DefaultZoomScale) },
                )
            }
            Menu("Go", mnemonic = 'G') {
                Item(
                    text = "Back",
                    shortcut = KeyShortcut(Key.DirectionLeft, alt = true),
                    onClick = { shellActions?.onNavigateBack?.invoke() },
                )
                Item(
                    text = "Search Notes",
                    shortcut = KeyShortcut(Key.K, ctrl = true),
                    onClick = { shellActions?.onFocusSearch?.invoke() },
                )
            }
            Menu("Help", mnemonic = 'H') {
                Item(
                    text = "Keyboard Shortcuts",
                    onClick = { shellActions?.onShowShortcuts?.invoke() },
                )
            }
        }

        val baseDensity = LocalDensity.current
        val scaledDensity = remember(baseDensity, zoomScale) {
            Density(
                density = baseDensity.density * zoomScale,
                fontScale = baseDensity.fontScale,
            )
        }

        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            ProvideAppLocale(language = language) {
                LoomaTheme {
                    DesktopShell(
                        graph = graph,
                        vaultProvider = vaultProvider,
                        localAiPreferences = localAiPreferences,
                        activeWorkFlow = workRunner.activeWork,
                        zoomScale = zoomScale,
                        onZoomIn = { applyZoom(zoomInScale(zoomScale)) },
                        onZoomOut = { applyZoom(zoomOutScale(zoomScale)) },
                        onZoomReset = { applyZoom(DefaultZoomScale) },
                        onQuit = quitApplication,
                        onBindActions = { shellActions = it },
                    )
                }
            }
        }
    }
    }
}
