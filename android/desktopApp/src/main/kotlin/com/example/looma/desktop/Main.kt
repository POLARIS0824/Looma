package com.example.looma.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import coil3.SingletonImageLoader
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.locale.openDesktopLocaleDataStore
import com.example.looma.core.platform.applyWindowsDarkTitleBar
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.core.ui.image.createImageLoader
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.settings.data.AppearanceSettings
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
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
import com.example.looma.shared.resources.desktop_menu_view
import com.example.looma.shared.resources.desktop_menu_zoom_in
import com.example.looma.shared.resources.desktop_menu_zoom_out
import com.example.looma.shared.resources.desktop_tray_hide
import com.example.looma.shared.resources.desktop_tray_quit
import com.example.looma.shared.resources.desktop_tray_show
import com.example.looma.shared.resources.drawer_settings
import com.example.looma.shared.resources.nav_back
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.event.HierarchyEvent
import java.awt.event.HierarchyListener
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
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

internal fun parseCliMarkdownFiles(
    args: Array<String>,
    workingDir: File = File(System.getProperty("user.dir") ?: "."),
): List<File> {
    if (args.isEmpty()) return emptyList()
    val results = LinkedHashMap<String, File>()
    var afterDoubleDash = false
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        if (!afterDoubleDash) {
            when {
                arg == "--" -> {
                    afterDoubleDash = true
                    index++
                    continue
                }
                arg == "--smoke-test" || arg.startsWith("--smoke-test-log=") -> {
                    index++
                    continue
                }
                arg == "--smoke-test-log" -> {
                    index += 2
                    continue
                }
                arg.startsWith("-") -> {
                    index++
                    continue
                }
            }
        }
        if (arg.isNotBlank() && arg.none { Character.isISOControl(it) }) {
            val candidate = runCatching {
                val raw = File(arg)
                val resolved = if (raw.isAbsolute) raw else File(workingDir, arg)
                resolved.canonicalFile
            }.getOrNull()
            if (candidate != null && isSupportedMarkdownFile(candidate)) {
                results.putIfAbsent(candidate.path, candidate)
            }
        }
        index++
    }
    return results.values.toList()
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
    val initialFilesToOpen = parseCliMarkdownFiles(args)
    val appPaths = AppPaths()
    val singleInstance = when (
        val instanceResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(
            baseDir = appPaths.baseDir,
            filesToOpen = initialFilesToOpen,
        )
    ) {
        is SingleInstanceResult.Primary -> instanceResult.guard
        is SingleInstanceResult.Secondary -> return
    }
    SingletonImageLoader.setSafe { context ->
        createImageLoader(context, File(appPaths.cacheSubdirPath("image_cache")))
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
            val container = remember(desktopApp) { DesktopAppContainer(desktopApp) }
            val graph = desktopApp.graph
            val localePreferences = remember {
                AppLocalePreferences(openDesktopLocaleDataStore(appPaths))
            }
            val windowPreferences = remember {
                DesktopWindowPreferences(LoomaPreferencesDataStore.getOrCreate(appPaths, "desktop_window"))
            }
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
            var hostActions by remember { mutableStateOf<DesktopHostActions?>(null) }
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

    val fileOpenChannel = remember {
        Channel<File>(Channel.UNLIMITED).apply {
            initialFilesToOpen.forEach { trySend(it) }
        }
    }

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
        singleInstance.setOnOpenFile { path ->
            fileOpenChannel.trySend(File(path))
        }
        onDispose {
            singleInstance.setOnActivate(null)
            singleInstance.setOnOpenFile(null)
        }
    }

    val shutdownCoordinator = remember(desktopApp, singleInstance) {
        DesktopShutdownCoordinator(
            cancelAppScope = { graph.appScope.cancel() },
            awaitAppScope = { graph.appScope.coroutineContext[Job]?.join() },
            closeDesktopApp = { desktopApp.close() },
            closeSingleInstance = { singleInstance.close() },
            exitApplication = { exitApplication() },
        )
    }
    val requestQuit: () -> Unit = {
        val actions = hostActions
        if (actions != null) {
            actions.onRequestQuit()
        } else {
            shutdownCoordinator.quit()
        }
    }
    val hideWindowToTray: () -> Unit = {
        hostActions?.onWindowBackground?.invoke()
        windowVisible = false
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
    val windowIcons = remember { DesktopWindowIcons.loadWindowIcons() }
    val darkTheme = isSystemInDarkTheme()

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
        val menuViewLabel = stringResource(Res.string.desktop_menu_view)
        val menuZoomInLabel = stringResource(Res.string.desktop_menu_zoom_in)
        val menuZoomOutLabel = stringResource(Res.string.desktop_menu_zoom_out)
        val menuResetZoomLabel = stringResource(Res.string.desktop_menu_reset_zoom)
        val menuGoLabel = stringResource(Res.string.desktop_menu_go)
        val menuBackLabel = stringResource(Res.string.nav_back)
        val menuSettingsLabel = stringResource(Res.string.drawer_settings)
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
                            hideWindowToTray()
                        } else {
                            restoreWindow()
                        }
                    },
                )
                Item(
                    text = menuNewNoteLabel,
                    onClick = {
                        restoreWindow()
                        hostActions?.onNewNote?.invoke()
                    },
                )
                Separator()
                Item(
                    text = trayQuitLabel,
                    onClick = requestQuit,
                )
            }
        }

        Window(
            onCloseRequest = requestQuit,
            visible = windowVisible,
            state = windowState,
            title = appName,
            icon = if (windowIcons.isEmpty()) appIcon else null,
        ) {
            val currentZoomScale by rememberUpdatedState(zoomScale)
            val currentDarkTheme by rememberUpdatedState(darkTheme)
            var dragOverlayState by remember { mutableStateOf<DesktopDragOverlayState>(DesktopDragOverlayState.Hidden) }

            LaunchedEffect(window, zoomScale) {
                window.minimumSize = computeMinimumWindowSize(
                    zoomScale = zoomScale,
                    workArea = currentWindowWorkArea(window),
                )
            }

            LaunchedEffect(window, darkTheme) {
                applyWindowsDarkTitleBar(window, darkTheme)
            }

            LaunchedEffect(window, windowIcons) {
                if (windowIcons.isNotEmpty()) {
                    runCatching {
                        window.iconImages = windowIcons
                    }
                }
            }

            DisposableEffect(window) {
                activeAwtWindow = window
                if (windowIcons.isNotEmpty()) {
                    runCatching {
                        window.iconImages = windowIcons
                    }
                }
                applyWindowsDarkTitleBar(window, currentDarkTheme)
                val hierarchyListener = HierarchyListener { event ->
                    val flags = HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() or
                        HierarchyEvent.SHOWING_CHANGED.toLong()
                    if ((event.changeFlags and flags) != 0L && window.isDisplayable) {
                        applyWindowsDarkTitleBar(window, currentDarkTheme)
                    }
                }
                window.addHierarchyListener(hierarchyListener)
                val disposeMinSizeListener = installWindowMinimumSizeListener(
                    window = window,
                    zoomScaleProvider = { currentZoomScale },
                )
                val disposeDropTarget = installUnifiedDropTarget(
                    component = window.contentPane,
                    onDragStateChanged = { state -> dragOverlayState = state },
                    onUnsupportedDrop = { files -> hostActions?.onUnsupportedDrop?.invoke(files) },
                    onFilesDropped = { classified -> hostActions?.onDropFiles?.invoke(classified) },
                )
                val focusListener = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) {
                        desktopApp.bindings.workRunner.reevaluateNetworkWork()
                        hostActions?.onWindowFocusGained?.invoke()
                    }

                    override fun windowLostFocus(e: WindowEvent?) {
                        hostActions?.onWindowFocusLost?.invoke()
                    }
                }
                window.addWindowFocusListener(focusListener)
                onDispose {
                    window.removeHierarchyListener(hierarchyListener)
                    disposeMinSizeListener()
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
                        onClick = { hostActions?.onNewNote?.invoke() },
                    )
                    Item(
                        text = menuOpenVaultLabel,
                        shortcut = KeyShortcut(Key.O, ctrl = true),
                        onClick = { hostActions?.onOpenVault?.invoke() },
                    )
                    Item(
                        text = menuRefreshVaultLabel,
                        shortcut = KeyShortcut(Key.R, ctrl = true),
                        onClick = { hostActions?.onRefresh?.invoke() },
                    )
                    Separator()
                    if (isTraySupported) {
                        Item(
                            text = menuMinimizeToTrayLabel,
                            onClick = hideWindowToTray,
                        )
                    }
                    Item(
                        text = menuExitLabel,
                        shortcut = KeyShortcut(Key.Q, ctrl = true),
                        onClick = requestQuit,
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
                        onClick = { hostActions?.onNavigateBack?.invoke() },
                    )
                    Item(
                        text = menuSettingsLabel,
                        onClick = { hostActions?.onOpenSettings?.invoke() },
                    )
                }
                Menu(menuHelpLabel, mnemonic = 'H') {
                    Item(
                        text = menuKeyboardShortcutsLabel,
                        onClick = { hostActions?.onShowShortcuts?.invoke() },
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
                    darkTheme = darkTheme,
                    dynamicColor = appearance.dynamicColor,
                    preset = appearance.themePreset,
                ) {
                    DesktopNavHost(
                        container = container,
                        desktopApp = desktopApp,
                        appearanceLoaded = appearance.isLoaded,
                        dragOverlayState = dragOverlayState,
                        fileOpenChannel = fileOpenChannel,
                        onZoomIn = { applyZoom(zoomInScale(zoomScale)) },
                        onZoomOut = { applyZoom(zoomOutScale(zoomScale)) },
                        onZoomReset = { applyZoom(DefaultZoomScale) },
                        onRestoreWindow = restoreWindow,
                        onQuit = shutdownCoordinator::quit,
                        onBindActions = { hostActions = it },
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
