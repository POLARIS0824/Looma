import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.baselineprofile)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingProp(key: String): String? =
    localProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: System.getenv(key)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.example.looma"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.polaris0824.looma"
        minSdk = 28
        targetSdk = 37
        versionCode = 4
        versionName = providers.gradleProperty("looma.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("en", "zh", "zh-rCN")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        val storePath = signingProp("LOOMA_STORE_FILE")
        val storePw = signingProp("LOOMA_STORE_PASSWORD")
        val alias = signingProp("LOOMA_KEY_ALIAS")
        val keyPw = signingProp("LOOMA_KEY_PASSWORD")
        if (storePath != null && storePw != null && alias != null && keyPw != null && file(storePath).exists()) {
            create("release") {
                storeFile = file(storePath)
                storePassword = storePw
                keyAlias = alias
                keyPassword = keyPw
                enableV3Signing = true
            }
        } else if (signingProp("LOOMA_REQUIRE_SIGNING").equals("true", ignoreCase = true)) {
            throw GradleException(
                "LOOMA_REQUIRE_SIGNING=true but release signing config is incomplete or keystore file does not exist.",
            )
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            optimization {
                enable = true
            }
            proguardFiles("proguard-rules.pro")
            ndk {
                abiFilters += "arm64-v8a"
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
        create("devRelease") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            optimization {
                enable = false
            }
            ndk {
                abiFilters.clear()
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        dex {
            useLegacyPackaging = false
        }
        resources {
            merges += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
            excludes += setOf(
                "DebugProbesKt.bin",
                "META-INF/*.version",
                "META-INF/androidx/**/LICENSE.txt",
                "META-INF/native-image/**",
                "META-INF/org/jetbrains/**",
                "google/protobuf/*.proto",
                "firebase-encoders*.properties",
                "transport-*.properties",
            )
        }
    }
    sourceSets {
        named("devRelease") {
            java.srcDir("src/debug/java")
            kotlin.srcDir("src/debug/java")
        }
    }
}

androidComponents {
    finalizeDsl { extension ->
        extension.buildTypes
            .filter { it.name.startsWith("nonMinified") }
            .forEach { it.optimization.enable = false }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(project(":shared"))
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.profileinstaller)
    implementation(libs.litertlm.android)
    implementation(libs.markdown.renderer.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.work.runtime)
    implementation(libs.google.adk.kotlin.core) {
        exclude(group = "net.sf.kxml", module = "kxml2")
    }
    implementation(libs.google.adk.kotlin.integrations.openai) {
        exclude(group = "net.sf.kxml", module = "kxml2")
    }
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.ratex.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sora.editor)

    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.org.json)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.sqlite.bundled.jvm)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

val verifyTypography = tasks.register("verifyTypography") {
    group = "verification"
    description = "Delegates to root verifyTypography across all KMP and app shell modules."
    dependsOn(rootProject.tasks.named("verifyTypography"))
}

tasks.matching { it.name == "check" }.configureEach { dependsOn(verifyTypography) }

tasks.matching {
    it.name.contains("DevRelease") && it.name.contains("LintVital", ignoreCase = true)
}.configureEach {
    enabled = false
}

val verifyFeatureBoundaries = tasks.register("verifyFeatureBoundaries") {
    group = "verification"
    description = "Delegates to root verifyFeatureBoundaries across all KMP and app shell modules."
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}

tasks.matching { it.name == "check" }.configureEach { dependsOn(verifyFeatureBoundaries) }
