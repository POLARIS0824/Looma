import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.gradle.api.GradleException
import org.gradle.language.jvm.tasks.ProcessResources
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractCreateDistributableTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.w3c.dom.Element
import org.w3c.dom.Node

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
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:${libs.versions.composeMultiplatform.get()}")
}

val loomaVersionName = providers.gradleProperty("looma.versionName").get()
val isWindowsHost = System.getProperty("os.name").orEmpty().lowercase().contains("win")

compose.desktop {
    application {
        mainClass = "com.example.looma.desktop.MainKt"
        jvmArgs(
            "-Djava.net.useSystemProxies=true",
            "-Dlooma.versionName=$loomaVersionName",
        )

        buildTypes.release.proguard {
            isEnabled.set(false)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Looma"
            packageVersion = loomaVersionName
            description = "Local-first Markdown notes"
            vendor = "Looma"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            val baseModules = listOf(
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
            val runtimeModules = if (isWindowsHost) {
                baseModules + "jdk.crypto.mscapi"
            } else {
                baseModules
            }
            modules(*runtimeModules.toTypedArray())

            windows {
                val windowsIcon = project.layout.projectDirectory.file("resources/windows/Looma.ico")
                iconFile.set(windowsIcon)
                menu = true
                menuGroup = "Looma"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "9b4a9a7a-57df-4c5c-9a59-36f03d71d7e2"
                fileAssociation(
                    mimeType = "text/markdown",
                    extension = "md",
                    description = "Markdown Document",
                    iconFile = windowsIcon.asFile,
                )
                fileAssociation(
                    mimeType = "text/markdown",
                    extension = "markdown",
                    description = "Markdown Document",
                    iconFile = windowsIcon.asFile,
                )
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
        val tempDir = Files.createTempDirectory("looma-manifest-merge").toFile()
        try {
            val mergedManifest = File(tempDir, "Looma.merged.manifest")
            val normalizedManifest = File(tempDir, "Looma.normalized.manifest")
            runMtWithRetry(
                task = task,
                mtExe = mtExe,
                args = listOf(
                    mtExe.absolutePath,
                    "-nologo",
                    "-inputresource:${exeFile.absolutePath};#1",
                    "-manifest",
                    manifestFile.absolutePath,
                    "-out:${mergedManifest.absolutePath}",
                ),
                description = "merging ${manifestFile.absolutePath} with ${exeFile.absolutePath}",
            )
            normalizeMergedManifest(mergedManifest, normalizedManifest)
            runMtWithRetry(
                task = task,
                mtExe = mtExe,
                args = listOf(
                    mtExe.absolutePath,
                    "-nologo",
                    "-manifest",
                    normalizedManifest.absolutePath,
                    "-outputresource:${exeFile.absolutePath};#1",
                ),
                description = "embedding ${normalizedManifest.absolutePath} into ${exeFile.absolutePath}",
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun runMtWithRetry(
        task: Task,
        mtExe: File,
        args: List<String>,
        description: String,
    ) {
        val maxAttempts = 5
        for (attempt in 1..maxAttempts) {
            ensureWritable(exeFile)
            val process = ProcessBuilder(args)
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
                "mt.exe (${mtExe.name}) failed (exit code $exitCode, attempt $attempt/$maxAttempts) while $description:\n$output",
            )
        }
    }

    private fun normalizeMergedManifest(source: File, target: File) {
        val asmV3 = "urn:schemas-microsoft-com:asm.v3"
        val compatV1 = "urn:schemas-microsoft-com:compatibility.v1"
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val doc = factory.newDocumentBuilder().parse(source)
        val root = doc.documentElement

        val directChildren = buildList {
            var node: Node? = root.firstChild
            while (node != null) {
                if (node is Element) add(node)
                node = node.nextSibling
            }
        }

        val trustInfos = directChildren.filter { it.localName == "trustInfo" }
        if (trustInfos.size > 1) {
            trustInfos.dropLast(1).forEach { root.removeChild(it) }
        }

        val compatibilities = directChildren.filter { it.localName == "compatibility" }
        if (compatibilities.isNotEmpty()) {
            val supportedIds = linkedMapOf<String, String>()
            for (compat in compatibilities) {
                val nodes = compat.getElementsByTagNameNS("*", "supportedOS")
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as? Element ?: continue
                    val id = el.getAttribute("Id").trim()
                    if (id.isNotEmpty()) {
                        supportedIds.putIfAbsent(id.lowercase(), id)
                    }
                }
                root.removeChild(compat)
            }
            if (supportedIds.isNotEmpty()) {
                val compatEl = doc.createElementNS(compatV1, "compatibility")
                val appEl = doc.createElementNS(compatV1, "application")
                for (id in supportedIds.values) {
                    val osEl = doc.createElementNS(compatV1, "supportedOS")
                    osEl.setAttribute("Id", id)
                    appEl.appendChild(osEl)
                }
                compatEl.appendChild(appEl)
                root.appendChild(compatEl)
            }
        }

        val asmV3Apps = directChildren.filter { it.localName == "application" && it.namespaceURI == asmV3 }
        if (asmV3Apps.isNotEmpty()) {
            val mergedSettings = linkedMapOf<Pair<String, String>, Triple<String, String, String>>()
            for (app in asmV3Apps) {
                val settingsNodes = app.getElementsByTagNameNS("*", "windowsSettings")
                for (i in 0 until settingsNodes.length) {
                    val settingsEl = settingsNodes.item(i) as? Element ?: continue
                    var child: Node? = settingsEl.firstChild
                    while (child != null) {
                        if (child is Element) {
                            val ns = child.namespaceURI.orEmpty()
                            val local = child.localName
                            val text = child.textContent.trim()
                            mergedSettings[ns to local] = Triple(ns, local, text)
                        }
                        child = child.nextSibling
                    }
                }
                root.removeChild(app)
            }
            if (mergedSettings.isNotEmpty()) {
                val appEl = doc.createElementNS(asmV3, "application")
                val settingsEl = doc.createElementNS(asmV3, "windowsSettings")
                for ((ns, local, text) in mergedSettings.values) {
                    val settingEl = if (ns.isNotEmpty()) {
                        doc.createElementNS(ns, local)
                    } else {
                        doc.createElement(local)
                    }
                    settingEl.textContent = text
                    settingsEl.appendChild(settingEl)
                }
                appEl.appendChild(settingsEl)
                root.appendChild(appEl)
            }
        }

        doc.xmlStandalone = true
        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }
        transformer.transform(DOMSource(doc), StreamResult(target))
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

val windowsIconFile = project.layout.projectDirectory.file("resources/windows/Looma.ico")

tasks.named<ProcessResources>("processResources") {
    from(windowsIconFile) {
        into("windows")
    }
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(rootProject.tasks.named("verifyTypography"))
    dependsOn(rootProject.tasks.named("verifyFeatureBoundaries"))
}
