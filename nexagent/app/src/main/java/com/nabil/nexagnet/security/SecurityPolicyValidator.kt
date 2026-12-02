package com.nabil.nexagnet.security

import com.nabil.nexagnet.domain.SafetyLevel
import java.net.InetAddress
import java.net.URI

data class SecurityValidationResult(
    val allowed: Boolean,
    val requiresUserConfirmation: Boolean,
    val safetyLevel: SafetyLevel,
    val reason: String
)

/**
 * Security Agent policy engine:
 * - Blocks arbitrary shell/code execution, dangerous URI schemes, and private/SSRF targets.
 * - Blocks automatic submission of OTPs, passwords, or payment authorizations.
 * - Requires explicit user confirmation for sensitive actions (messaging, payments, deletions, public posts).
 * - Sanitizes logs and memory entries to avoid leaking keys or secrets.
 */
object SecurityPolicyValidator {

    private val blockedShellPatterns = listOf(
        Regex("""\b(su|sh|bash|ash|zsh|chmod|chown|rm\s+-rf|dd\s+if=|reboot|setprop|pm\s+install|am\s+start\s+--user)\b""", RegexOption.IGNORE_CASE),
        Regex("""(Runtime\.getRuntime|ProcessBuilder|DexClassLoader|PathClassLoader)""", RegexOption.IGNORE_CASE)
    )

    private val sensitiveActionKeywords = listOf(
        "send_message", "draft_and_send", "payment", "purchase", "checkout", "pay",
        "delete_file", "account_change", "post_public", "share_screen_cloud", "transfer_money"
    )

    private val otpOrPasswordKeywords = listOf(
        "otp", "one-time password", "verification code", "pin code", "cvv", "card number",
        "password", "passcode", "secret key", "private key", "seed phrase", "mnemonic"
    )

    /** Visible button labels that commit something irreversible: tapping them always asks the user first. */
    private val sensitiveClickLabels = Regex(
        """\b(send|pay|buy|purchase|order|place order|checkout|confirm payment|transfer|delete|remove account|post|publish|tweet|submit payment)\b|পাঠান|পেমেন্ট|কিনুন|অর্ডার|ডিলিট""",
        RegexOption.IGNORE_CASE
    )

    private val apiKeyRegex = Regex("""AIza[0-9A-Za-z\-_]{20,}""")
    private val otpRegex = Regex("""\b\d{4,8}\b""")

    fun validateToolExecution(
        skillId: String,
        skillSafety: SafetyLevel,
        arguments: Map<String, Any?>,
        userConfirmed: Boolean
    ): SecurityValidationResult {
        // 1. Block restricted skills or shell/code payloads anywhere in arguments
        if (skillSafety == SafetyLevel.RESTRICTED) {
            return SecurityValidationResult(
                allowed = false,
                requiresUserConfirmation = false,
                safetyLevel = SafetyLevel.RESTRICTED,
                reason = "Skill '$skillId' is restricted by NexAgent Security Policy."
            )
        }

        val serializedArgs = arguments.entries.joinToString(" ") { "${it.key}=${it.value}" }
        // Free-text fields (what the user wants to say or search) can legitimately contain words like "reboot";
        // only structural arguments are scanned for shell payloads.
        val freeTextKeys = setOf("message", "text", "query", "reply", "label", "title")
        val structuralArgs = arguments.entries.filter { it.key !in freeTextKeys }
            .joinToString(" ") { "${it.key}=${it.value}" }
        if (blockedShellPatterns.any { it.containsMatchIn(structuralArgs) }) {
            return SecurityValidationResult(
                allowed = false,
                requiresUserConfirmation = false,
                safetyLevel = SafetyLevel.RESTRICTED,
                reason = "Blocked potential shell or dynamic code execution payload."
            )
        }

        // 2. Block automatic OTP / password submission
        val lowerCombined = "$skillId $serializedArgs".lowercase()
        if (skillId == "type_text" || skillId == "fill_form") {
            val isPasswordTarget = (arguments["is_password_field"] as? Boolean) == true
            if (isPasswordTarget) {
                return SecurityValidationResult(
                    allowed = false,
                    requiresUserConfirmation = false,
                    safetyLevel = SafetyLevel.RESTRICTED,
                    reason = "Automatic password or OTP field entry is prohibited by Security Policy."
                )
            }
            if (otpOrPasswordKeywords.any { lowerCombined.contains(it) }) {
                return SecurityValidationResult(
                    allowed = false,
                    requiresUserConfirmation = false,
                    safetyLevel = SafetyLevel.RESTRICTED,
                    reason = "Detected sensitive credential/OTP keyword; manual user entry required."
                )
            }
        }

        // 3. Validate URLs for Web skills
        val urlArg = arguments["url"] as? String
        if (!urlArg.isNullOrBlank() && !isSafePublicHttpsUrl(urlArg)) {
            return SecurityValidationResult(
                allowed = false,
                requiresUserConfirmation = false,
                safetyLevel = SafetyLevel.RESTRICTED,
                reason = "Blocked unsafe or private network URL: only public http(s) URLs are permitted."
            )
        }

        // 4. Enforce explicit confirmation on SENSITIVE skills or sensitive intents
        val clickLabel = when (skillId) {
            "click_by_text" -> (arguments["label"] as? String).orEmpty()
            "click_element" -> {
                val i = (arguments["index"] as? Number)?.toInt() ?: (arguments["index"] as? String)?.toIntOrNull()
                if (i != null) com.nabil.nexagnet.automation.AccessibilityBridge.labelAt(i) else ""
            }
            else -> ""
        }
        val needsConfirmation = skillSafety == SafetyLevel.SENSITIVE ||
            sensitiveActionKeywords.any { skillId.contains(it, ignoreCase = true) } ||
            (clickLabel.isNotEmpty() && sensitiveClickLabels.containsMatchIn(clickLabel))

        if (needsConfirmation && !userConfirmed) {
            return SecurityValidationResult(
                allowed = false,
                requiresUserConfirmation = true,
                safetyLevel = SafetyLevel.SENSITIVE,
                reason = "User confirmation required before executing '$skillId'."
            )
        }

        return SecurityValidationResult(
            allowed = true,
            requiresUserConfirmation = false,
            safetyLevel = skillSafety,
            reason = "Approved by Security Agent."
        )
    }

    fun isSafePublicHttpsUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host.endsWith(".local") || host == "169.254.169.254") return false

        // Reject literal private/loopback IP addresses without doing DNS resolution on the main thread
        val isIpLiteral = host.all { it.isDigit() || it == '.' } || host.contains(":")
        if (isIpLiteral) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress) {
                return false
            }
        }
        return true
    }

    fun canStoreInMemory(key: String, value: String): Boolean {
        val combined = "$key $value".lowercase()
        if (otpOrPasswordKeywords.any { combined.contains(it) }) return false
        if (apiKeyRegex.containsMatchIn(value)) return false
        return true
    }

    fun redactSensitiveText(input: String): String {
        var sanitized = apiKeyRegex.replace(input, "[REDACTED_API_KEY]")
        if (sanitized.contains("otp", ignoreCase = true) ||
            sanitized.contains("verification code", ignoreCase = true) ||
            sanitized.contains("পিন", ignoreCase = true)
        ) {
            sanitized = otpRegex.replace(sanitized, "[REDACTED_CODE]")
        }
        return sanitized
    }
}
