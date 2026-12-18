package com.example.looma.feature.settings.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.R
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.SettingsGroup
import com.example.looma.core.ui.components.SettingsGroupGap
import com.example.looma.core.ui.components.SettingsRow
import com.example.looma.core.ui.components.SettingsSwitchRow
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.ThemePreset
import com.example.looma.core.vault.VaultProblem
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.settings.data.AppLanguage
import com.example.looma.feature.settings.data.AppLocale
import com.example.looma.feature.settings.data.AppearanceSettings

@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    onNavigateUp: () -> Unit,
    onChangeVaultClick: () -> Unit,
    onImageBedClick: () -> Unit,
    onSemanticSearchClick: () -> Unit,
    onModelProvidersClick: () -> Unit,
    onAboutClick: () -> Unit,
    editorSection: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onSyncClick: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var storageSettingsError by remember { mutableStateOf(false) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        storageSettingsError = false
        viewModel.refreshStorageAccess()
    }
    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        storageSettingsError = false
        viewModel.refreshStorageAccess()
    }

    val versionName = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        storageSettingsError = false
        viewModel.refreshStorageAccess()
    }

    val configuration = LocalConfiguration.current
    val language = remember(configuration) { AppLocale.current() }

    SettingsScreen(
        vaultStatus = state.vaultStatus,
        hasStorageAccess = state.hasStorageAccess,
        storageSettingsError = storageSettingsError,
        versionName = versionName,
        appearance = state.appearance,
        language = language,
        onChangeVaultClick = onChangeVaultClick,
        onStorageAccessClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val appSettings = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                    .setData(Uri.parse("package:${context.packageName}"))
                try {
                    settingsLauncher.launch(appSettings)
                } catch (_: ActivityNotFoundException) {
                    try {
                        settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: ActivityNotFoundException) {
                        storageSettingsError = true
                    }
                }
            } else {
                legacyLauncher.launch(VaultStorageAccess.LEGACY_PERMISSIONS)
            }
        },
        onDynamicColorChange = viewModel::setDynamicColor,
        onThemePresetSelect = viewModel::setThemePreset,
        onLanguageSelect = AppLocale::apply,
        onSemanticSearchClick = onSemanticSearchClick,
        onImageBedClick = onImageBedClick,
        onModelProvidersClick = onModelProvidersClick,
        onSyncClick = onSyncClick,
        onAboutClick = onAboutClick,
        onNavigateUp = onNavigateUp,
        editorSection = editorSection,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsScreen(
    vaultStatus: VaultStatus,
    hasStorageAccess: Boolean,
    storageSettingsError: Boolean,
    versionName: String,
    appearance: AppearanceSettings,
    language: AppLanguage,
    onChangeVaultClick: () -> Unit,
    onStorageAccessClick: () -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onThemePresetSelect: (ThemePreset) -> Unit,
    onLanguageSelect: (AppLanguage) -> Unit,
    onSemanticSearchClick: () -> Unit,
    onImageBedClick: () -> Unit,
    onModelProvidersClick: () -> Unit,
    onAboutClick: () -> Unit,
    onNavigateUp: () -> Unit,
    editorSection: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onSyncClick: (() -> Unit)? = null,
) {
    var overlay by remember { mutableStateOf<SettingsOverlay?>(null) }
    val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicColorActive = appearance.dynamicColor && dynamicColorSupported
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val vault = when (vaultStatus) {
        is VaultStatus.Ready -> vaultStatus.vault
        is VaultStatus.Unavailable -> vaultStatus.vault
        VaultStatus.Checking, VaultStatus.None -> null
    }
    val vaultName = vault?.name?.ifBlank { stringResource(R.string.vault_setup_unnamed_folder) }
    val vaultProblem = (vaultStatus as? VaultStatus.Unavailable)?.problem

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = LoomaTokens.colors.page,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.nav_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = LoomaTokens.colors.page,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pageMargin()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = PageMaxWidth)
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = innerPadding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsGroupGap),
            ) {
                SettingsGroup(stringResource(R.string.settings_section_vault)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = vaultName ?: stringResource(R.string.settings_vault_none),
                        description = vault?.rootPath,
                        trailing = {
                            TextButton(
                                onClick = onChangeVaultClick,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(R.string.settings_vault_change))
                            }
                        },
                    )
                    vaultProblem?.let { problem ->
                        ErrorBanner(message = vaultProblemText(problem))
                    }
                }

                SettingsGroup(stringResource(R.string.settings_section_appearance)) {
                    SettingsSwitchRow(
                        index = 0,
                        count = 2,
                        title = stringResource(R.string.settings_dynamic_color),
                        description = stringResource(
                            if (dynamicColorSupported) {
                                R.string.settings_dynamic_color_desc
                            } else {
                                R.string.settings_dynamic_color_unavailable
                            },
                        ),
                        checked = dynamicColorActive,
                        enabled = dynamicColorSupported,
                        onCheckedChange = onDynamicColorChange,
                    )
                    SettingsRow(
                        index = 1,
                        count = 2,
                        title = stringResource(R.string.settings_theme),
                        description = if (dynamicColorActive) {
                            stringResource(R.string.settings_theme_wallpaper)
                        } else {
                            themeName(appearance.themePreset)
                        },
                        hint = if (dynamicColorActive) {
                            stringResource(R.string.settings_theme_wallpaper_hint)
                        } else {
                            null
                        },
                        trailing = {
                            ThemeSwatch(
                                preset = appearance.themePreset,
                                useWallpaper = dynamicColorActive,
                            )
                        },
                        onClick = { overlay = SettingsOverlay.Theme },
                    )
                }

                SettingsGroup(stringResource(R.string.settings_section_language)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(R.string.settings_language),
                        description = languageName(language),
                        onClick = { overlay = SettingsOverlay.Language },
                    )
                }

                editorSection()

                SettingsGroup(stringResource(R.string.settings_section_models)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(R.string.settings_model_providers_title),
                        description = stringResource(R.string.settings_model_providers_desc),
                        onClick = onModelProvidersClick,
                    )
                }

                SettingsGroup(stringResource(R.string.settings_section_search)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(R.string.settings_semantic_title),
                        description = stringResource(R.string.settings_semantic_desc),
                        onClick = onSemanticSearchClick,
                    )
                }

                if (onSyncClick != null) {
                    SettingsGroup(stringResource(R.string.settings_section_sync)) {
                        SettingsRow(
                            index = 0,
                            count = 1,
                            title = stringResource(R.string.settings_sync_title),
                            description = stringResource(R.string.settings_sync_desc),
                            onClick = onSyncClick,
                        )
                    }
                }

                SettingsGroup(stringResource(R.string.settings_section_images)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(R.string.settings_image_bed),
                        description = stringResource(R.string.settings_image_bed_intro),
                        onClick = onImageBedClick,
                    )
                }

                SettingsGroup(stringResource(R.string.settings_section_storage)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(
                            if (hasStorageAccess) {
                                R.string.settings_storage_allowed
                            } else {
                                R.string.settings_storage_denied
                            },
                        ),
                        trailing = if (!hasStorageAccess) {
                            {
                                TextButton(onClick = onStorageAccessClick, shapes = ButtonDefaults.shapes()) {
                                    Text(stringResource(R.string.settings_storage_grant))
                                }
                            }
                        } else {
                            null
                        },
                    )
                    if (storageSettingsError && !hasStorageAccess) {
                        ErrorBanner(message = stringResource(R.string.vault_setup_error_settings))
                    }
                }

                SettingsGroup(stringResource(R.string.settings_section_about)) {
                    SettingsRow(
                        index = 0,
                        count = 1,
                        title = stringResource(R.string.app_name),
                        description = stringResource(R.string.settings_version, versionName),
                        onClick = onAboutClick,
                    )
                }
            }
        }
    }

    when (overlay) {
        SettingsOverlay.Theme -> ThemePresetDialog(
            current = appearance.themePreset,
            onSelect = {
                onThemePresetSelect(it)
                overlay = null
            },
            onDismiss = { overlay = null },
        )
        SettingsOverlay.Language -> LanguageDialog(
            current = language,
            onSelect = {
                onLanguageSelect(it)
                overlay = null
            },
            onDismiss = { overlay = null },
        )
        null -> Unit
    }
}

private sealed interface SettingsOverlay {
    data object Theme : SettingsOverlay
    data object Language : SettingsOverlay
}

@Composable
private fun vaultProblemText(problem: VaultProblem): String = stringResource(
    when (problem) {
        VaultProblem.NoPermission -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            R.string.vault_permission_all_files
        } else {
            R.string.vault_permission_storage
        }
        VaultProblem.NotMounted,
        VaultProblem.OutsidePrimaryStorage,
        VaultProblem.Missing,
        VaultProblem.NotReadWritable,
        -> R.string.settings_vault_unavailable
    },
)

@Preview(showBackground = true, widthDp = 412, heightDp = 1760)
@Composable
private fun SettingsScreenPreview() {
    LoomaTheme(dynamicColor = false) {
        SettingsScreen(
            vaultStatus = VaultStatus.Ready(
                Vault(
                    id = VaultId("preview"),
                    rootPath = "/storage/emulated/0/Documents/My Markdown Vault",
                ),
            ),
            hasStorageAccess = true,
            storageSettingsError = false,
            versionName = "0.2.0",
            appearance = AppearanceSettings(
                dynamicColor = false,
                themePreset = ThemePreset.Default,
                isLoaded = true,
            ),
            language = AppLanguage.System,
            onChangeVaultClick = {},
            onStorageAccessClick = {},
            onDynamicColorChange = {},
            onThemePresetSelect = {},
            onLanguageSelect = {},
            onSemanticSearchClick = {},
            onImageBedClick = {},
            onModelProvidersClick = {},
            onAboutClick = {},
            onNavigateUp = {},
            onSyncClick = {},
            editorSection = {
                SettingsGroup(
                    title = stringResource(R.string.settings_section_notes),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SettingsSwitchRow(
                        index = 0,
                        count = 3,
                        title = stringResource(R.string.settings_show_inline_title),
                        description = stringResource(R.string.settings_show_inline_title_desc),
                        checked = true,
                        enabled = true,
                        onCheckedChange = {},
                    )
                    SettingsSwitchRow(
                        index = 1,
                        count = 3,
                        title = stringResource(R.string.settings_keep_empty_notes),
                        description = stringResource(R.string.settings_keep_empty_notes_desc),
                        checked = false,
                        enabled = true,
                        onCheckedChange = {},
                    )
                    SettingsRow(
                        index = 2,
                        count = 3,
                        title = stringResource(R.string.settings_toolbar_order),
                        description = stringResource(R.string.settings_toolbar_order_desc),
                        trailing = {
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_right),
                                contentDescription = null,
                            )
                        },
                        onClick = {},
                    )
                }
            },
        )
    }
}
