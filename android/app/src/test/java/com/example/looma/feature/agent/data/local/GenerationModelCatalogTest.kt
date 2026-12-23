package com.example.looma.feature.agent.data.local

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationModelCatalogTest {
    private val assetJson: String by lazy {
        val candidates = listOf(
            File("src/main/assets/models/generation.json"),
            File("app/src/main/assets/models/generation.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate assets/models/generation.json from ${File(".").absolutePath}")
        file.readText(Charsets.UTF_8)
    }

    @Test
    fun parsesBundledGenerationJsonWithGemma4SpecsAndSha256() {
        val models = GenerationModelCatalog.parseJson(assetJson)
        assertEquals(2, models.size)

        val catalog = GenerationModelCatalog(
            modelsProvider = { models },
            totalRamBytesProvider = { 8_000_000_000L },
        )

        val e2b = catalog.spec("gemma-4-e2b")
        assertNotNull(e2b)
        requireNotNull(e2b)
        assertEquals("Gemma 4 E2B", e2b.name)
        assertEquals("181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c", e2b.sha256)
        assertEquals(2_588_147_712L, e2b.bytes)
        assertEquals(6_000_000_000L, e2b.minRamBytes)
        assertEquals(true, e2b.supportsThinking)
        assertTrue(e2b.recommended)
        assertEquals("gemma-4-e2b.litertlm", e2b.file.fileName)
        assertTrue(e2b.url.startsWith("https://"))
        assertTrue(e2b.description["en"].orEmpty().isNotBlank())
        assertTrue(e2b.description["zh"].orEmpty().isNotBlank())

        val e4b = catalog.spec("gemma-4-e4b")
        assertNotNull(e4b)
        requireNotNull(e4b)
        assertEquals("Gemma 4 E4B", e4b.name)
        assertEquals("0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0", e4b.sha256)
        assertEquals(3_659_530_240L, e4b.bytes)
        assertEquals(8_000_000_000L, e4b.minRamBytes)
        assertEquals(true, e4b.supportsThinking)
        assertFalse(e4b.recommended)
        assertEquals("gemma-4-e4b.litertlm", e4b.file.fileName)
        assertTrue(e4b.url.startsWith("https://"))
        assertTrue(e4b.description["en"].orEmpty().isNotBlank())
        assertTrue(e4b.description["zh"].orEmpty().isNotBlank())

        assertNull(catalog.spec("unknown-model"))
    }

    @Test
    fun fitsDeviceEvaluatesMinRamThresholdsAndUnknownRam() {
        val models = GenerationModelCatalog.parseJson(assetJson)
        val e2b = models.single { it.id == "gemma-4-e2b" }
        val e4b = models.single { it.id == "gemma-4-e4b" }

        val ram4Gb = GenerationModelCatalog({ models }, { 4_000_000_000L })
        assertFalse(ram4Gb.fitsDevice(e2b))
        assertFalse(ram4Gb.fitsDevice(e4b))

        val ram6Gb = GenerationModelCatalog({ models }, { 6_000_000_000L })
        assertTrue(ram6Gb.fitsDevice(e2b))
        assertFalse(ram6Gb.fitsDevice(e4b))

        val ram8Gb = GenerationModelCatalog({ models }, { 8_000_000_000L })
        assertTrue(ram8Gb.fitsDevice(e2b))
        assertTrue(ram8Gb.fitsDevice(e4b))

        val unknownRam = GenerationModelCatalog({ models }, { 0L })
        assertTrue(unknownRam.fitsDevice(e2b))
        assertTrue(unknownRam.fitsDevice(e4b))
    }

    @Test
    fun localizedDescriptionPrefersExactTagThenLanguageThenEnglish() {
        val spec = GenerationModelSpec(
            id = "test",
            name = "Test",
            url = "https://example.com/test.litertlm",
            sha256 = "a".repeat(64),
            bytes = 123L,
            description = mapOf(
                "en" to "English description",
                "zh" to "Chinese generic",
                "zh-TW" to "Traditional Chinese",
            ),
        )

        assertEquals("Traditional Chinese", spec.localizedDescription(Locale.forLanguageTag("zh-TW")))
        assertEquals("Chinese generic", spec.localizedDescription(Locale.SIMPLIFIED_CHINESE))
        assertEquals("English description", spec.localizedDescription(Locale.FRENCH))

        val noEnglish = spec.copy(description = mapOf("ja" to "Japanese only"))
        assertEquals("Japanese only", noEnglish.localizedDescription(Locale.JAPANESE))
        assertNull(noEnglish.localizedDescription(Locale.GERMAN))
    }

    @Test
    fun parseJsonIgnoresUnknownFields() {
        val json = """
            {
              "schemaVersion": 99,
              "models": [
                {
                  "id": "custom-1",
                  "name": "Custom 1",
                  "url": "https://example.com/custom.litertlm",
                  "sha256": "deadbeef",
                  "bytes": 1024,
                  "futureField": true
                }
              ]
            }
        """.trimIndent()

        val parsed = GenerationModelCatalog.parseJson(json)
        assertEquals(1, parsed.size)
        assertEquals("custom-1", parsed.single().id)
        assertEquals(0L, parsed.single().minRamBytes)
        assertNull(parsed.single().supportsThinking)
    }
}
