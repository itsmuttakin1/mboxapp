package com.mbox.app.security

import android.util.Base64
import java.net.URI

object InputValidator {

    private val USERNAME_REGEX = Regex("^[a-z0-9_]{3,20}$")
    private val RESERVED_USERNAMES = setOf(
        "admin", "administrator", "root", "system", "support", "mbox", "moderator",
        "mod", "staff", "official", "security", "api", "firebase", "null", "undefined"
    )

    const val MAX_BASE64_LENGTH = 165_000 // ~120 KB binary image

    fun normalizeUsername(raw: String): String = raw.trim().lowercase()

    fun validateUsernameFormat(raw: String): ValidationResult {
        val normalized = normalizeUsername(raw)
        if (normalized.isEmpty()) {
            return ValidationResult(false, "Username is required")
        }
        if (!USERNAME_REGEX.matches(normalized)) {
            return ValidationResult(false, "Use 3–20 lowercase letters, numbers, or underscores")
        }
        if (normalized in RESERVED_USERNAMES) {
            return ValidationResult(false, "This username is reserved")
        }
        return ValidationResult(true, "")
    }

    fun validateFullName(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.length < 2 || trimmed.length > 50) {
            return ValidationResult(false, "Full name must be 2–50 characters")
        }
        if (trimmed.contains('<') || trimmed.contains('>')) {
            return ValidationResult(false, "Invalid characters in name")
        }
        return ValidationResult(true, "")
    }

    fun isSafeStreamUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val baseUrl = url.trim().substringBefore('|').trim()
        val uri = try {
            URI(baseUrl)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https" || scheme == "rtsp") && !uri.host.isNullOrBlank()
    }

    fun isSafeWebUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
    }

    fun isSafeHttpsUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    fun isValidImageBase64(encoded: String?): Boolean {
        if (encoded.isNullOrBlank()) return true
        if (encoded.length > MAX_BASE64_LENGTH) return false
        val clean = encoded.substringAfter("base64,", encoded)
        return try {
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            isImageMagicBytes(bytes)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Checks magic bytes for JPEG, PNG, or WebP only. Rejects SVG, HTML, or executable payloads.
     */
    fun isImageMagicBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isWebp = bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        return isJpeg || isPng || isWebp
    }

    data class ValidationResult(val isValid: Boolean, val errorMessage: String)
}
