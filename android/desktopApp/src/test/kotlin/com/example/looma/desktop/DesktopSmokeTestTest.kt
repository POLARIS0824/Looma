package com.example.looma.desktop

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSmokeTestTest {
    @Test
    fun parseSmokeTestOptionsHandlesDisabledAndEnabledForms() {
        val disabled = parseSmokeTestOptions(emptyArray())
        assertFalse(disabled.enabled)
        assertNull(disabled.logFile)

        val enabledInline = parseSmokeTestOptions(arrayOf("--smoke-test", "--smoke-test-log=/tmp/smoke.log"))
        assertTrue(enabledInline.enabled)
        assertEquals(File("/tmp/smoke.log"), enabledInline.logFile)

        val enabledSplit = parseSmokeTestOptions(arrayOf("--smoke-test-log", "/tmp/smoke2.log", "--smoke-test"))
        assertTrue(enabledSplit.enabled)
        assertEquals(File("/tmp/smoke2.log"), enabledSplit.logFile)
    }

    @Test
    fun ensureSystemProxiesEnabledSetsTrueOnlyWhenUnset() {
        val original = System.getProperty("java.net.useSystemProxies")
        try {
            System.clearProperty("java.net.useSystemProxies")
            ensureSystemProxiesEnabled()
            assertEquals("true", System.getProperty("java.net.useSystemProxies"))

            System.setProperty("java.net.useSystemProxies", "false")
            ensureSystemProxiesEnabled()
            assertEquals("false", System.getProperty("java.net.useSystemProxies"))
        } finally {
            if (original == null) {
                System.clearProperty("java.net.useSystemProxies")
            } else {
                System.setProperty("java.net.useSystemProxies", original)
            }
        }
    }

    @Test
    fun runDesktopSmokeTestPassesAllChecksAndWritesLogFile() {
        val original = System.getProperty("java.net.useSystemProxies")
        val tempDir = Files.createTempDirectory("looma-smoke-unit-test").toFile()
        try {
            System.clearProperty("java.net.useSystemProxies")
            ensureSystemProxiesEnabled()
            val logFile = tempDir.resolve("smoke.log")
            val exitCode = runDesktopSmokeTest(logFile = logFile)
            assertEquals(0, exitCode)
            val content = logFile.readText()
            assertTrue("Expected TLS/EC check in log:\n$content", content.contains("[PASS] tls-and-ec"))
            assertTrue("Expected memory monitor check in log:\n$content", content.contains("[PASS] system-memory-monitor"))
            assertTrue("Expected Room SQLite check in log:\n$content", content.contains("[PASS] room-sqlite-index-db"))
            assertTrue("Expected CredentialCipher check in log:\n$content", content.contains("[PASS] credential-cipher"))
            assertTrue("Expected locale data check in log:\n$content", content.contains("[PASS] locale-data"))
            assertTrue("Expected bundled skills check in log:\n$content", content.contains("[PASS] bundled-skills"))
            assertTrue("Expected SQLite memory FTS5 check in log:\n$content", content.contains("[PASS] sqlite-memory-fts5"))
            assertTrue("Expected PassageVectorStore check in log:\n$content", content.contains("[PASS] passage-vector-store"))
            assertTrue("Expected DesktopAppGraph check in log:\n$content", content.contains("[PASS] desktop-app-graph"))
        } finally {
            if (original == null) {
                System.clearProperty("java.net.useSystemProxies")
            } else {
                System.setProperty("java.net.useSystemProxies", original)
            }
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun runDesktopSmokeTestFailsTlsCheckWhenSystemProxiesDisabled() {
        val original = System.getProperty("java.net.useSystemProxies")
        val tempDir = Files.createTempDirectory("looma-smoke-proxy-fail-test").toFile()
        try {
            System.setProperty("java.net.useSystemProxies", "false")
            val logFile = tempDir.resolve("smoke.log")
            val exitCode = runDesktopSmokeTest(logFile = logFile)
            assertEquals(1, exitCode)
            val content = logFile.readText()
            assertTrue("Expected TLS/EC check failure in log:\n$content", content.contains("[FAIL] tls-and-ec"))
        } finally {
            if (original == null) {
                System.clearProperty("java.net.useSystemProxies")
            } else {
                System.setProperty("java.net.useSystemProxies", original)
            }
            tempDir.deleteRecursively()
        }
    }
}
