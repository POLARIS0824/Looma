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
import com.example.looma.core.locale.openDesktopLocaleDataStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.note.data.NoteEditorPreferences
import com.example.looma.feature.settings.data.AppearanceSettings
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.desktop_menu_clear_selection
import com.example.looma.shared.resources.desktop_menu_edit
import com.example.looma.shared.resources.desktop_menu_exit
import com.example.looma.shared.resources.desktop_menu_file
import com.example.looma.shared.resources.desktop_menu_go
import com.example.looma.shared.resources.desktop_menu_help
import com.example.looma.shared.resources.desktop_menu_keyboard_shortcuts
import com.example.looma.shared.resources.desktop_menu_minimize_to_tray
import com.example.looma.shared.resources.desktop_menu_new_note
import com.example.looma.shared.resources.desktop_menu_open_vault
import com.example.looma.shared.resources.desktop_menu_refresh_vault
import com.example.looma.shared.resources.desktop_menu_reset_zoom
import com.example.looma.shared.resources.desktop_menu_search_notes
import com.example.looma.shared.resources.desktop_menu_select_all
import com.example.looma.shared.resources.desktop_menu_toggle_edit_read
import com.example.looma.shared.resources.desktop_menu_view
import com.example.looma.shared.resources.desktop_menu_zoom_in
import com.example.looma.shared.resources.desktop_menu_zoom_out
import com.example.looma.shared.resources.desktop_tray_hide
import com.example.looma.shared.resources.desktop_tray_quit
import com.example.looma.shared.resources.desktop_tray_show
import com.example.looma.shared.resources.dialog_save
import com.example.looma.shared.resources.nav_back
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.stringResource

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

internal fun ensureSystemProxiesEnabled() {
    if (System.getProperty("java.net.useSystemProxies").isNullOrBlank()) {
        System.setProperty("java.net.useSystemProxies", "true")
    }
}

fun main(args: Array<String>) {
    ensureSystemProxiesEnabled()
    val smokeTestOptions = parseSmokeTestOptions(args)
    if (smokeTestOptions.enabled) {
        val exitCode = runDesktopSmokeTest(logFile = smokeTestOptions.logFile)
        if (exitCode != 0) {
            exitProcess(exitCode)
        }
        return
    }
    val appPaths = AppPaths()
    val singleInstance = when (
        val instanceResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(appPaths.baseDir)
    ) {
        is SingleInstanceResult.Primary -> instanceResult.guard
        is SingleInstanceResult.Secondary -> return
    }
    if (!GraphicsEnvironment.isHeadless()) {
        runCatching {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        }
    }
    try {
        application {
            val defaultVaultDir = remember { File(System.getProperty("user.home"), "Looma") }
            val desktopApp = remember {
                createDesktopGraph(defaultVaultDirectory = defaultVaultDir, appPaths = appPaths)
            }
    val graph = desktopApp.graph
    val vaultProvider = desktopApp.vaultProvider
    val workRunner = desktopApp.bindings.workRunner
    val vaultWatcher = desktopApp.bindings.vaultWatcher
    val localAiPreferences = desktopApp.bindings.localAiPreferences
    val localePreferences = remember {
        AppLocalePreferences(openDesktopLocaleDataStore(appPaths))
    }
    val windowPreferences = remember {
        DesktopWindowPreferences(LoomaPreferencesDataStore.getOrCreate(appPaths, "desktop_window"))
    }
    val noteEditorPreferences = remember { NoteEditorPreferences(appPaths) }
    val initialWindowData = remember {
        clampWindowState(
            data = runBlocking { windowPreferences.readInitial() },
            screens = currentScreenWorkAreas(),
        )
    }
    val language by localePreferences.language.collectAsState(initial = AppLanguage.System)
    val appearance by remember(graph) {
        graph.appearancePreferences?.appearance ?: flowOf(AppearanceSettings(isLoaded = true))
    }.collectAsState(initial = AppearanceSettings())

    var windowVisible by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(initialWindowData.zoomScale) }
    var shellActions by remember { mutableStateOf<DesktopShellActions?>(null) }
    var activeAwtWindow by remember { mutableStateOf<Frame?>(null) }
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

    val restoreWindow: () -> Unit = {
        restoreDesktopWindow(
            awtWindow = activeAwtWindow,
            showWindow = { windowVisible = true },
            clearMinimized = { windowState.isMinimized = false },
        )
    }

    DisposableEffect(singleInstance) {
        singleInstance.setOnActivate {
            SwingUtilities.invokeLater {
                restoreWindow()
            }
        }
        onDispose {
            singleInstance.setOnActivate(null)
        }
    }

    val shutdownCoordinator = remember(desktopApp, singleInstance) {
        DesktopShutdownCoordinator(
            cancelAppScope = { graph.appScope.cancel() },
            closeDesktopApp = { desktopApp.close() },
            closeSingleInstance = { singleInstance.close() },
            exitApplication = { exitApplication() },
        )
    }
    val quitApplication: () -> Unit = shutdownCoordinator::quit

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

    ProvideAppLocale(language = language) {
        val appName = stringResource(Res.string.app_name)
        val trayHideLabel = stringResource(Res.string.desktop_tray_hide)
        val trayShowLabel = stringResource(Res.string.desktop_tray_show)
        val trayQuitLabel = stringResource(Res.string.desktop_tray_quit)
        val menuFileLabel = stringResource(Res.string.desktop_menu_file)
        val menuNewNoteLabel = stringResource(Res.string.desktop_menu_new_note)
        val menuOpenVaultLabel = stringResource(Res.string.desktop_menu_open_vault)
        val menuRefreshVaultLabel = stringResource(Res.string.desktop_menu_refresh_vault)
        val menuMinimizeToTrayLabel = stringResource(Res.string.desktop_menu_minimize_to_tray)
        val menuExitLabel = stringResource(Res.string.desktop_menu_exit)
        val menuEditLabel = stringResource(Res.string.desktop_menu_edit)
        val menuSaveLabel = stringResource(Res.string.dialog_save)
        val menuToggleEditReadLabel = stringResource(Res.string.desktop_menu_toggle_edit_read)
        val menuSelectAllLabel = stringResource(Res.string.desktop_menu_select_all)
        val menuClearSelectionLabel = stringResource(Res.string.desktop_menu_clear_selection)
        val menuViewLabel = stringResource(Res.string.desktop_menu_view)
        val menuZoomInLabel = stringResource(Res.string.desktop_menu_zoom_in)
        val menuZoomOutLabel = stringResource(Res.string.desktop_menu_zoom_out)
        val menuResetZoomLabel = stringResource(Res.string.desktop_menu_reset_zoom)
        val menuGoLabel = stringResource(Res.string.desktop_menu_go)
        val menuBackLabel = stringResource(Res.string.nav_back)
        val menuSearchNotesLabel = stringResource(Res.string.desktop_menu_search_notes)
        val menuHelpLabel = stringResource(Res.string.desktop_menu_help)
        val menuKeyboardShortcutsLabel = stringResource(Res.string.desktop_menu_keyboard_shortcuts)

        if (isTraySupported) {
            Tray(
                icon = appIcon,
                tooltip = appName,
                onAction = restoreWindow,
            ) {
                Item(
                    text = if (windowVisible) trayHideLabel else trayShowLabel,
                    onClick = {
                        if (windowVisible) {
                            windowVisible = false
                        } else {
                            restoreWindow()
                        }
                    },
                )
                Item(
                    text = menuNewNoteLabel,
                    onClick = {
                        restoreWindow()
                        shellActions?.onNewNote?.invoke()
                    },
                )
                Separator()
                Item(
                    text = trayQuitLabel,
                    onClick = quitApplication,
                )
            }
        }

        Window(
            onCloseRequest = quitApplication,
            visible = windowVisible,
            state = windowState,
            title = appName,
            icon = appIcon,
        ) {
            LaunchedEffect(window, zoomScale) {
                window.minimumSize = computeMinimumWindowSize(
                    zoomScale = zoomScale,
                    workArea = currentWindowWorkArea(window),
                )
            }

            DisposableEffect(window) {
                activeAwtWindow = window
                val disposeDropTarget = installMarkdownDropTarget(window.contentPane) { files ->
                    shellActions?.onImportFiles?.invoke(files)
                }
                val focusListener = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) {
                        shellActions?.onWindowFocusGained?.invoke()
                    }

                    override fun windowLostFocus(e: WindowEvent?) = Unit
                }
                window.addWindowFocusListener(focusListener)
                onDispose {
                    window.removeWindowFocusListener(focusListener)
                    disposeDropTarget()
                    if (activeAwtWindow === window) {
                        activeAwtWindow = null
                    }
                }
            }

            MenuBar {
                Menu(menuFileLabel, mnemonic = 'F') {
                    Item(
                        text = menuNewNoteLabel,
                        shortcut = KeyShortcut(Key.N, ctrl = true),
                        onClick = { shellActions?.onNewNote?.invoke() },
                    )
                    Item(
                        text = menuOpenVaultLabel,
                        shortcut = KeyShortcut(Key.O, ctrl = true),
                        onClick = { shellActions?.onOpenVault?.invoke() },
                    )
                    Item(
                        text = menuRefreshVaultLabel,
                        shortcut = KeyShortcut(Key.R, ctrl = true),
                        onClick = { shellActions?.onRefresh?.invoke() },
                    )
                    Separator()
                    if (isTraySupported) {
                        Item(
                            text = menuMinimizeToTrayLabel,
                            onClick = { windowVisible = false },
                        )
                    }
                    Item(
                        text = menuExitLabel,
                        shortcut = KeyShortcut(Key.Q, ctrl = true),
                        onClick = quitApplication,
                    )
                }
                Menu(menuEditLabel, mnemonic = 'E') {
                    Item(
                        text = menuSaveLabel,
                        shortcut = KeyShortcut(Key.S, ctrl = true),
                        onClick = { shellActions?.onSaveNote?.invoke() },
                    )
                    Item(
                        text = menuToggleEditReadLabel,
                        shortcut = KeyShortcut(Key.E, ctrl = true),
                        onClick = { shellActions?.onToggleEditMode?.invoke() },
                    )
                    Separator()
                    Item(
                        text = menuSelectAllLabel,
                        onClick = { shellActions?.onSelectAll?.invoke() },
                    )
                    Item(
                        text = menuClearSelectionLabel,
                        onClick = { shellActions?.onClearSelection?.invoke() },
                    )
                }
                Menu(menuViewLabel, mnemonic = 'V') {
                    Item(
                        text = menuZoomInLabel,
                        shortcut = KeyShortcut(Key.Equals, ctrl = true),
                        onClick = { applyZoom(zoomInScale(zoomScale)) },
                    )
                    Item(
                        text = menuZoomOutLabel,
                        shortcut = KeyShortcut(Key.Minus, ctrl = true),
                        onClick = { applyZoom(zoomOutScale(zoomScale)) },
                    )
                    Item(
                        text = menuResetZoomLabel,
                        shortcut = KeyShortcut(Key.Zero, ctrl = true),
                        onClick = { applyZoom(DefaultZoomScale) },
                    )
                }
                Menu(menuGoLabel, mnemonic = 'G') {
                    Item(
                        text = menuBackLabel,
                        shortcut = KeyShortcut(Key.DirectionLeft, alt = true),
                        onClick = { shellActions?.onNavigateBack?.invoke() },
                    )
                    Item(
                        text = menuSearchNotesLabel,
                        shortcut = KeyShortcut(Key.K, ctrl = true),
                        onClick = { shellActions?.onFocusSearch?.invoke() },
                    )
                }
                Menu(menuHelpLabel, mnemonic = 'H') {
                    Item(
                        text = menuKeyboardShortcutsLabel,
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
                LoomaTheme(
                    dynamicColor = appearance.dynamicColor,
                    preset = appearance.themePreset,
                ) {
                    DesktopShell(
                        graph = graph,
                        vaultProvider = vaultProvider,
                        vaultWatcher = vaultWatcher,
                        localAiPreferences = localAiPreferences,
                        noteEditorPrefs = noteEditorPreferences.prefs,
                        activeWorkFlow = workRunner.activeWork,
                        zoomScale = zoomScale,
                        onZoomIn = { applyZoom(zoomInScale(zoomScale)) },
                        onZoomOut = { applyZoom(zoomOutScale(zoomScale)) },
                        onZoomReset = { applyZoom(DefaultZoomScale) },
                        onQuit = quitApplication,
                        onBindActions = { shellActions = it },
                        ownerWindow = window,
                    )
                }
            }
        }
    }
        }
    } finally {
        singleInstance.close()
    }
}
