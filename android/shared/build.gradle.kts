import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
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
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.core)
                api(libs.kotlinx.serialization.json)
                api(libs.markdown.renderer.core)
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
                api(libs.ktor.client.core)
                api(libs.ktor.client.okhttp)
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
        }

        val androidHostTest by getting {
            dependsOn(jvmCommonTest)
        }

        val desktopMain by getting {
            dependsOn(jvmCommonMain)
        }

        val desktopTest by getting {
            dependsOn(jvmCommonTest)
        }
    }
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(rootProject.tasks.named("verifyTypography"))
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}
