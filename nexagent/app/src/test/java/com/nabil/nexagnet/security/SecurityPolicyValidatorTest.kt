package com.nabil.nexagnet.security

import com.nabil.nexagnet.domain.SafetyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPolicyValidatorTest {

    @Test
    fun `blocks arbitrary shell execution payloads`() {
        val res = SecurityPolicyValidator.validateToolExecution(
            skillId = "open_app",
            skillSafety = SafetyLevel.SAFE,
            arguments = mapOf("app_name" to "su -c rm -rf /data"),
            userConfirmed = true
        )
        assertFalse(res.allowed)
        assertEquals(SafetyLevel.RESTRICTED, res.safetyLevel)
    }

    @Test
    fun `blocks automatic password and OTP entry`() {
        val res = SecurityPolicyValidator.validateToolExecution(
            skillId = "type_text",
            skillSafety = SafetyLevel.SAFE,
            arguments = mapOf("text" to "my_otp_code 123456", "is_password_field" to true),
            userConfirmed = true
        )
        assertFalse(res.allowed)
        assertEquals(SafetyLevel.RESTRICTED, res.safetyLevel)
    }

    @Test
    fun `requires confirmation for sensitive message draft until approved`() {
        val unconfirmed = SecurityPolicyValidator.validateToolExecution(
            skillId = "prepare_message_draft",
            skillSafety = SafetyLevel.SENSITIVE,
            arguments = mapOf("recipient" to "Nabil", "message" to "Hello!"),
            userConfirmed = false
        )
        assertFalse(unconfirmed.allowed)
        assertTrue(unconfirmed.requiresUserConfirmation)

        val confirmed = SecurityPolicyValidator.validateToolExecution(
            skillId = "prepare_message_draft",
            skillSafety = SafetyLevel.SENSITIVE,
            arguments = mapOf("recipient" to "Nabil", "message" to "Hello!"),
            userConfirmed = true
        )
        assertTrue(confirmed.allowed)
    }

    @Test
    fun `blocks private and javascript URLs`() {
        assertFalse(SecurityPolicyValidator.isSafePublicHttpsUrl("javascript:alert(1)"))
        assertFalse(SecurityPolicyValidator.isSafePublicHttpsUrl("http://127.0.0.1:8080/admin"))
        assertFalse(SecurityPolicyValidator.isSafePublicHttpsUrl("http://192.168.1.1/"))
        assertTrue(SecurityPolicyValidator.isSafePublicHttpsUrl("https://kotlinlang.org/docs/home.html"))
    }

    @Test
    fun `blocks storing OTP or API keys in memory and redacts logs`() {
        assertFalse(SecurityPolicyValidator.canStoreInMemory("bank_password", "hunter2"))
        assertFalse(SecurityPolicyValidator.canStoreInMemory("last_otp", "482910"))
        assertTrue(SecurityPolicyValidator.canStoreInMemory("friend_nickname", "Nabil"))

        val redacted = SecurityPolicyValidator.redactSensitiveText("Your verification code is 492011 and key AIzaSyAbCdEfGhIjKlMnOpQrStUvWx")
        assertFalse(redacted.contains("492011"))
        assertFalse(redacted.contains("AIzaSyAbCdEf"))
    }
}
