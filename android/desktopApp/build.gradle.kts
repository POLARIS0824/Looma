import java.io.File
import java.nio.file.Files
import org.gradle.api.GradleException
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractCreateDistributableTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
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

            // Explicit jlink module allowlist verified with jdeps --print-module-deps
            // and :desktopApp:suggestRuntimeModules (plus jdk.crypto.ec for TLS/EC).
            modules(
                "java.desktop",
                "java.instrument",
                "java.logging",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.security.jgss",
                "java.sql",
                "java.xml",
                "jdk.crypto.ec",
                "jdk.localedata",
                "jdk.management",
                "jdk.unsupported",
            )

            windows {
                iconFile.set(project.layout.projectDirectory.file("resources/windows/Looma.ico"))
                menu = true
                menuGroup = "Looma"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "9b4a9a7a-57df-4c5c-9a59-36f03d71d7e2"
            }
        }
    }
}

class EmbedWindowsManifestAction(
    private val exeFile: File,
    private val manifestFile: File,
    private val runOnWindows: Boolean,
) : Action<Task> {
    override fun execute(task: Task) {
        if (!runOnWindows) return
        if (!exeFile.isFile) {
            throw GradleException("Expected packaged Windows executable at ${exeFile.absolutePath} before embedding PE manifest.")
        }
        if (!manifestFile.isFile) {
            throw GradleException("Expected Windows PE manifest at ${manifestFile.absolutePath}.")
        }
        val mtExe = locateWindowsSdkMtExe()
            ?: throw GradleException(
                "Could not locate Windows SDK mt.exe to embed ${manifestFile.name} into ${exeFile.name}. " +
                    "Install the Windows 10/11 SDK or add mt.exe to PATH.",
            )
        val maxAttempts = 5
        for (attempt in 1..maxAttempts) {
            ensureWritable(exeFile)
            val process = ProcessBuilder(
                mtExe.absolutePath,
                "-nologo",
                "-inputresource:${exeFile.absolutePath};#1",
                "-manifest",
                manifestFile.absolutePath,
                "-outputresource:${exeFile.absolutePath};#1",
            )
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            if (exitCode == 0) return

            if (attempt < maxAttempts && isRetryableMtFailure(output)) {
                val backoffMs = minOf(500L * attempt, 1_000L)
                task.logger.warn(
                    "mt.exe attempt $attempt/$maxAttempts failed with transient lock/access error " +
                        "(exit code $exitCode); retrying in ${backoffMs}ms...",
                )
                Thread.sleep(backoffMs)
                continue
            }

            throw GradleException(
                "mt.exe failed (exit code $exitCode, attempt $attempt/$maxAttempts) while embedding " +
                    "${manifestFile.absolutePath} into ${exeFile.absolutePath}:\n$output",
            )
        }
    }

    private fun ensureWritable(file: File) {
        file.setWritable(true, false)
        runCatching {
            Files.setAttribute(file.toPath(), "dos:readonly", false)
        }
    }

    private fun isRetryableMtFailure(output: String): Boolean {
        val normalized = output.lowercase()
        return normalized.contains("c101008d") ||
            normalized.contains("access is denied") ||
            normalized.contains("sharing violation") ||
            normalized.contains("being used by another process")
    }

    private fun locateWindowsSdkMtExe(): File? {
        val pathDirs = System.getenv("PATH").orEmpty()
            .split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .map(::File)
        for (dir in pathDirs) {
            val candidate = File(dir, "mt.exe")
            if (candidate.isFile) return candidate
        }

        val sdkRoots = buildList {
            System.getenv("WindowsSdkDir")?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin")) }
            add(File("C:\\Program Files (x86)\\Windows Kits\\10\\bin"))
            add(File("C:\\Program Files\\Windows Kits\\10\\bin"))
            add(File("C:\\Program Files (x86)\\Windows Kits\\8.1\\bin"))
        }
        val archPreference = listOf("x64", "arm64", "x86")
        for (binRoot in sdkRoots) {
            if (!binRoot.isDirectory) continue
            val versionDirs = binRoot.listFiles()
                ?.filter { it.isDirectory && it.name.firstOrNull()?.isDigit() == true }
                ?.sortedWith(
                    compareByDescending<File> { dir ->
                        dir.name.split('.').map { it.toIntOrNull() ?: 0 }.let { parts ->
                            parts.getOrElse(0) { 0 }.toLong() * 1_000_000_000_000L +
                                parts.getOrElse(1) { 0 }.toLong() * 1_000_000_000L +
                                parts.getOrElse(2) { 0 }.toLong() * 1_000_000L +
                                parts.getOrElse(3) { 0 }.toLong()
                        }
                    },
                )
                .orEmpty()
            for (versionDir in versionDirs) {
                for (arch in archPreference) {
                    val candidate = File(File(versionDir, arch), "mt.exe")
                    if (candidate.isFile) return candidate
                }
            }
            for (arch in archPreference) {
                val candidate = File(File(binRoot, arch), "mt.exe")
                if (candidate.isFile) return candidate
            }
        }
        return null
    }
}

val isWindowsHost = System.getProperty("os.name").orEmpty().lowercase().contains("win")
val windowsManifestFile = project.layout.projectDirectory.file("resources/windows/Looma.manifest").asFile

fun configureWindowsManifestEmbedding(taskName: String, binaryVariantDir: String) {
    val exeFile = project.layout.buildDirectory.file("compose/binaries/$binaryVariantDir/app/Looma/Looma.exe").get().asFile
    val manifest = windowsManifestFile
    val runOnWindows = isWindowsHost
    tasks.matching { it.name == taskName }.configureEach {
        inputs.file(manifest)
        doLast(EmbedWindowsManifestAction(exeFile = exeFile, manifestFile = manifest, runOnWindows = runOnWindows))
    }
}

configureWindowsManifestEmbedding("createDistributable", "main")
configureWindowsManifestEmbedding("createReleaseDistributable", "main-release")

fun configureWindowsInstallerAppImage(
    distributableTaskName: String,
    installerTaskNames: Set<String>,
) {
    tasks.withType(AbstractJPackageTask::class.java)
        .matching { it.name in installerTaskNames }
        .configureEach {
            val distributableTask = tasks.named(distributableTaskName, AbstractCreateDistributableTask::class.java)
            dependsOn(distributableTask)
            appImage.set(distributableTask.flatMap { it.destinationDir })
        }
}

configureWindowsInstallerAppImage("createDistributable", setOf("packageMsi", "packageExe"))
configureWindowsInstallerAppImage("createReleaseDistributable", setOf("packageReleaseMsi", "packageReleaseExe"))

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(rootProject.tasks.named("verifyTypography"))
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}
