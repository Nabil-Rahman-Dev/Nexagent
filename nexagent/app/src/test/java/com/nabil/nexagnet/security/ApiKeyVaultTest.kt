package com.nabil.nexagnet.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ApiKeyVaultTest {

    @Test
    fun `encrypt save read mask and delete BYOK api key`() {
        val tempFile = File.createTempFile("nexagent_vault_test", ".enc")
        tempFile.deleteOnExit()

        val vault = ApiKeyVault(storageFile = tempFile, cipher = InMemoryAesGcmCipher())
        assertFalse(vault.hasApiKey())

        val sampleKey = "AIzaSyTestExampleKey9876543210"
        vault.saveApiKey(sampleKey)

        assertTrue(vault.hasApiKey())
        assertEquals(sampleKey, vault.readApiKey())

        val storedCiphertext = tempFile.readText()
        assertNotEquals(sampleKey, storedCiphertext)
        assertFalse(storedCiphertext.contains("AIzaSy"))

        val preview = vault.maskedKeyPreview()
        assertEquals("AIza••••••••3210", preview)

        assertTrue(vault.deleteApiKey())
        assertFalse(vault.hasApiKey())
        assertNull(vault.readApiKey())
    }

    @Test
    fun `tampered ciphertext fails GCM authentication cleanly`() {
        val tempFile = File.createTempFile("nexagent_tamper_test", ".enc")
        tempFile.deleteOnExit()

        val vault = ApiKeyVault(storageFile = tempFile, cipher = InMemoryAesGcmCipher())
        vault.saveApiKey("AIzaSyValidKey1234567890")
        tempFile.writeText("dGFtcGVyZWQtY2lwaGVydGV4dC1wYXlsb2Fk")

        assertNull(vault.readApiKey())
    }
}
