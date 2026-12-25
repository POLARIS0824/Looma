plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

val loomaSourceRoots: List<Pair<String, File>> = listOf(
    "shared/commonMain" to file("shared/src/commonMain/kotlin/com/example/looma"),
    "shared/jvmCommonMain" to file("shared/src/jvmCommonMain/kotlin/com/example/looma"),
    "shared/androidMain" to file("shared/src/androidMain/kotlin/com/example/looma"),
    "shared/desktopMain" to file("shared/src/desktopMain/kotlin/com/example/looma"),
    "app/main" to file("app/src/main/java/com/example/looma"),
    "desktopApp/main" to file("desktopApp/src/main/kotlin/com/example/looma"),
)

val verifyTypography = tasks.register("verifyTypography") {
    group = "verification"
    description = "Fails when a screen hardcodes a font size, weight or family instead of using LoomaTokens."
    val roots = loomaSourceRoots
    val exempt = listOf("core/ui/theme/", "core/ui/markdown/")
    roots.forEach { (_, dir) ->
        if (dir.exists()) inputs.dir(dir)
    }
    doLast {
        val forbidden = listOf(
            "fontSize =",
            "lineHeight =",
            "fontWeight =",
            "fontFamily =",
            "FontWeight.",
            "TextStyle(",
        )
        val offenders = mutableListOf<String>()
        roots.forEach { (label, sourceDir) ->
            if (!sourceDir.exists()) return@forEach
            sourceDir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val relative = file.relativeTo(sourceDir).invariantSeparatorsPath
                    if (exempt.none { relative.startsWith(it) }) {
                        file.readLines().forEachIndexed { index, line ->
                            val code = line.substringBefore("//")
                            if (forbidden.any { code.contains(it) }) {
                                offenders += "$label/$relative:${index + 1}  ${line.trim()}"
                            }
                        }
                    }
                }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "字体值只能写在 ui/theme/LoomaTokens.kt 里，下面这些地方自己写了：\n" +
                    offenders.joinToString("\n"),
            )
        }
    }
}

val verifyFeatureBoundaries = tasks.register("verifyFeatureBoundaries") {
    group = "verification"
    description = "Fails when core/feature or KMP platform dependency boundaries are violated."
    val roots = loomaSourceRoots
    val forbidAndroidLabels = setOf(
        "shared/commonMain",
        "shared/jvmCommonMain",
        "shared/desktopMain",
    )
    val forbidNonComposeAndroidxLabels = setOf("desktopApp/main")
    val forbidJvmLabels = setOf("shared/commonMain")
    roots.forEach { (_, dir) ->
        if (dir.exists()) inputs.dir(dir)
    }
    doLast {
        val featureImport = Regex("""^import com\.example\.looma\.feature\.(\w+)\.(\w+)""")
        val dataImport = Regex("""^import com\.example\.looma\.data\.""")
        val indexImport = Regex("""^import com\.example\.looma\.core\.index\.""")
        val strictAndroidImport = Regex("""^import (android|androidx)\.""")
        val sharedForbiddenAndroidImport = Regex(
            """^import (android\.|androidx\.(?!(room|sqlite|datastore)\.)|androidx\.room\.withTransaction\b|androidx\.datastore\.preferences\.(preferencesDataStore|preferencesDataStoreFile|SharedPreferencesMigration)\b)""",
        )
        val desktopForbiddenAndroidImport = Regex(
            """^import (android\.|androidx\.(?!(compose|room|sqlite|datastore)\.)|androidx\.room\.withTransaction\b|androidx\.datastore\.preferences\.(preferencesDataStore|preferencesDataStoreFile|SharedPreferencesMigration)\b)""",
        )
        val jvmImport = Regex("""^import (java|javax)\.""")
        val offenders = mutableListOf<String>()
        roots.forEach { (label, sourceDir) ->
            if (!sourceDir.exists()) return@forEach
            val forbidAndroidAll = label in forbidAndroidLabels
            val forbidDesktopAndroid = label in forbidNonComposeAndroidxLabels
            val forbidJvmAll = label in forbidJvmLabels
            sourceDir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val relative = file.relativeTo(sourceDir).invariantSeparatorsPath
                    val owner = when {
                        relative.startsWith("core/") -> "core"
                        relative.startsWith("feature/") -> relative.split('/')[1]
                        else -> null
                    }
                    val forbidIndex = relative.startsWith("core/note/") || relative.startsWith("core/model/")
                    val strictMarkdownBoundary = relative.startsWith("core/markdown/")
                    file.readLines().forEachIndexed { index, line ->
                        val trimmed = line.trim()
                        if (strictMarkdownBoundary && strictAndroidImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        } else if (forbidAndroidAll && sharedForbiddenAndroidImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        }
                        if (forbidDesktopAndroid && desktopForbiddenAndroidImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        }
                        if (forbidJvmAll && jvmImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        }
                        if (owner == null) return@forEachIndexed
                        if (dataImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        }
                        if (forbidIndex && indexImport.containsMatchIn(trimmed)) {
                            offenders += "$label/$relative:${index + 1}  $trimmed"
                        }
                        val match = featureImport.find(trimmed) ?: return@forEachIndexed
                        val (feature, layer) = match.destructured
                        val allowed = owner != "core" && (feature == owner || layer == "api")
                        if (!allowed) offenders += "$label/$relative:${index + 1}  $trimmed"
                    }
                }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException("Feature boundary violations:\n" + offenders.joinToString("\n"))
        }
    }
}
