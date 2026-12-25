package com.example.looma

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.locale.applyPlatformLocale
import com.example.looma.core.locale.currentPlatformLocale
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.settings.data.AppearanceSettings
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
            val appearance by app.settings.appearance.collectAsStateWithLifecycle(
                initialValue = AppearanceSettings(),
            )
            val storedLanguage by app.settings.localePreferences.storedLanguage.collectAsStateWithLifecycle(
                initialValue = null,
            )
            val language by app.settings.language.collectAsStateWithLifecycle(
                initialValue = currentPlatformLocale(),
            )
            LaunchedEffect(storedLanguage) {
                storedLanguage?.let(::applyPlatformLocale)
            }
            ProvideAppLocale(language = language) {
                LoomaTheme(
                    dynamicColor = appearance.dynamicColor,
                    preset = appearance.themePreset,
                ) {
                    LoomaNavGraph(
                        app = app,
                        launchGate = launchGate,
                        appearanceLoaded = appearance.isLoaded,
                        modifier = Modifier.semantics { testTagsAsResourceId = true },
                    )
                }
            }
        }
    }
}