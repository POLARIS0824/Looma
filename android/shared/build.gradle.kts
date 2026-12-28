import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

kotlin {
    androidLibrary {
        namespace = "com.example.looma.shared"
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 28

        androidResources {
            enable = true
        }

        withHostTestBuilder {}.configure {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api("org.jetbrains.compose.runtime:runtime:${libs.versions.composeMultiplatform.get()}")
                api("org.jetbrains.compose.foundation:foundation:${libs.versions.composeMultiplatform.get()}")
                api("org.jetbrains.compose.material3:material3:${libs.versions.composeMultiplatform.get()}")
                api("org.jetbrains.compose.ui:ui:${libs.versions.composeMultiplatform.get()}")
                api("org.jetbrains.compose.ui:ui-tooling-preview:${libs.versions.composeMultiplatform.get()}")
                api("org.jetbrains.compose.components:components-resources:${libs.versions.composeMultiplatform.get()}")
                api(libs.androidx.lifecycle.runtime.compose)
                api(libs.androidx.lifecycle.viewmodel)
                api(libs.androidx.lifecycle.viewmodel.compose)
                api(libs.androidx.lifecycle.viewmodel.navigation3)
                api(libs.androidx.navigation3.runtime)
                api(libs.androidx.navigation3.ui)
                api(libs.androidx.navigationevent.compose)
                api(libs.androidx.datastore.preferences.core)
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.core)
                api(libs.kotlinx.serialization.json)
                api(libs.markdown.renderer.core)
                api(libs.markdown.renderer.m3)
                api(libs.coil.compose)
                api(libs.androidx.room.runtime)
                api(libs.androidx.sqlite.bundled)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(libs.coil.network.okhttp)
                api(libs.ktor.client.core)
                api(libs.ktor.client.okhttp)
                api(libs.google.adk.kotlin.core.get().toString()) {
                    exclude(group = "net.sf.kxml", module = "kxml2")
                }
                api(libs.google.adk.kotlin.integrations.openai.get().toString()) {
                    exclude(group = "net.sf.kxml", module = "kxml2")
                }
            }
        }

        val jvmCommonTest by creating {
            dependsOn(commonTest)
            dependencies {
                implementation(libs.junit)
                implementation(libs.ktor.client.mock)
            }
        }

        val androidMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.appcompat)
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.exifinterface)
                implementation(libs.sora.editor)
                api(libs.ratex.compose)
            }
        }

        val androidHostTest by getting {
            dependsOn(jvmCommonTest)
            dependencies {
                implementation(libs.androidx.sqlite.bundled.jvm)
            }
        }

        val desktopMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(libs.jna)
                implementation(libs.jna.platform)
                implementation(libs.jlatexmath)
                api(libs.ratex.compose)
            }
        }

        val desktopTest by getting {
            dependsOn(jvmCommonTest)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.compose.ui:ui-test-junit4:${libs.versions.composeMultiplatform.get()}")
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "${rootProject.projectDir}/app/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.example.looma.shared.resources"
    generateResClass = always
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(rootProject.tasks.named("verifyTypography"))
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}
