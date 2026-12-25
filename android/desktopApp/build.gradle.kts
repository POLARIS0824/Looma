import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.swing)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

val loomaVersionName = providers.gradleProperty("looma.versionName").get()

compose.desktop {
    application {
        mainClass = "com.example.looma.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Looma"
            packageVersion = loomaVersionName
            description = "Local-first Markdown notes"
            vendor = "Looma"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                menuGroup = "Looma"
                perUserInstall = true
                upgradeUuid = "9b4a9a7a-57df-4c5c-9a59-36f03d71d7e2"
            }
        }
    }
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(rootProject.tasks.named("verifyTypography"))
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}
