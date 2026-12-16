package app.justread.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadPilotEncryptedBackupTest {
    // Produced offline by Dart EncryptedLocalBackupCodec.encrypt(LocalBackupCodec.encode(...)).
    // Twelve Unicode code points, including one surrogate pair. No Android encryption in the fixture.
    private val password = "口令-12345678𠀀"
    private val encrypted = """
        {
          "format":"read-pilot-local-encrypted","version":1,
          "kdf":{"algorithm":"PBKDF2-HMAC-SHA256","iterations":210000,"salt":"iB7f9jDnr2tE2rdwTyQ1qQ=="},
          "cipher":{"algorithm":"AES-256-GCM","nonce":"eHB59agfUc6huKiE",
            "ciphertext":"kHE/Gxun2FJHTQ/BUlbivYDH7OU00OoRDEUdoNL4DYfsm6GC6zV9DoiEeryynqkW57xni4K/DPWLMOVnkRKa8BWuHb2WCVS/n5TUo0sMMOyVJHpXIhlihbqZb19kZU5XxjgaWElP/qe+wV1UPtaCSC1mZmy4jpCieBnIQzNqr1bweW3+AdOLBkzMTAS65IR8KyDHYkf9pFvm6zOJn6Ikh0AlWHLPxSLWECyKQklPp7YszbL4lH3tOBPldTSmbn2oP1QUb7VdN4Xykn7/mYdnyjtJ11m11CzXfrE1SJZ2j9RZUeNTQZtZK61NypaKOmpaYB5sCa9pjx4e1Vy4sjBEoBjdP7UhVMOmDgNVLFKHysvCPMSOBNaGHhYVUr2/mf71ayMmnOIZ+2zSN64puedTaA1Od/5wbv8oUrYYDVP6ZA+q81Gq1uDaONKlqv29UthRweSeKpPb8wDViWZEG0FoGGCmgF9DyudL0PpUPNp6K2F6xSamO9VjxT+qwhB4kUymsjdtEyzR2KcEBTh78Si90k7iYexi/HK+U0LMburP3zgGovAOjctQJlfi8b1Q4OYoO58S3QrR7+PS6aDWkQRWHxTQDvwoiz3TfT9JCu7fPEXF6r+QN4GHKUEv7AQszI3vnUbSS6ZA1f3NQeL5cjZOej1h8X442y74DNt9fGit/zgA+zrekiQUDO4MITu4Z5eVzrT/CUakPwXxETsXSNo+9yoXuPD1Gvzrm8niCD6UmkqfcpGYzMtFCc+DYUlLbdP/qu4zMPvz8BAeO+myGXI+esBNVai5pBz+PMWD9S1QK9pGL4SX6hemAJQIarCutYyeAAWTBd88nc1c3er2OT5VQ3ah04k+bwVro7jH",
            "mac":"SClsZnXMQpwTbmT+zz985Q=="}
        }
    """.trimIndent()

    @Test
    fun decryptsDartCiphertextAndDetachedTagAndClearsThePassword() {
        val secret = password.toCharArray()
        val result = BackupCodec.decode(encrypted.encodeToByteArray(), secret)
        assertTrue(secret.all { it == '\u0000' })
        assertEquals("山", result.books.single().title)
        assertEquals(listOf("一行。"), result.chapters["local-1-0"]?.get("local-1-0-0"))
        assertEquals("dark", result.settings?.theme)
        assertEquals(19f, result.settings?.fontSize)
    }

    private fun reject(text: String, passphrase: String? = password): String {
        val secret = passphrase?.toCharArray()
        val failure = assertThrows(IllegalStateException::class.java) {
            BackupCodec.preview(text.encodeToByteArray(), secret)
        }
        if (secret != null) assertTrue(secret.all { it == '\u0000' })
        return failure.message.orEmpty()
    }

    @Test
    fun rejectsWrongPasswordAndModifiedCiphertextOrTagWithoutLeakingDetails() {
        val wrong = reject(encrypted, "incorrect password")
        assertTrue(wrong.contains("密码"))
        assertEquals(wrong, reject(encrypted.replace("kHE/G", "aHE/G")))
        assertEquals(wrong, reject(encrypted.replace("SClsZn", "AClsZn")))
        reject(encrypted, null)
        reject(encrypted, "too-short")
        reject(encrypted, "x".repeat(129))
        reject(encrypted, "invalid\u0000password")
    }

    @Test
    fun enforcesTheFlutterEnvelopeLimitWithAnOtherwiseValidExport() {
        val bytes = ByteArray(16 * 1024 * 1024 + 1) { 32 }
        encrypted.encodeToByteArray().copyInto(bytes)
        val secret = password.toCharArray()
        assertThrows(IllegalStateException::class.java) { BackupCodec.preview(bytes, secret) }
        assertTrue(secret.all { it == '\u0000' })
    }

    @Test
    fun acceptsOnlyAReadPilotPlainDocumentAfterAuthentication() {
        // Same Dart encryptor and password, but the plaintext is the native envelope {"payload":{}}.
        reject("""{"format":"read-pilot-local-encrypted","version":1,
            "kdf":{"algorithm":"PBKDF2-HMAC-SHA256","iterations":210000,"salt":"0QKN3phRZPEul412AWYkKw=="},
            "cipher":{"algorithm":"AES-256-GCM","nonce":"wjsb5gTnVwQ11vGe",
            "ciphertext":"1on41JxheJSbURN+QLM=","mac":"rbgOjQ073DiMDrAv4TEBLA=="}}""")
    }

    @Test
    fun rejectsUnsupportedOrAmbiguousCryptoMetadataEvenWithAnAuthenticCiphertext() {
        for ((original, invalid) in listOf(
            "\"version\":1" to "\"version\":2",
            "read-pilot-local-encrypted" to "read-pilot-local",
            "PBKDF2-HMAC-SHA256" to "PBKDF2-HMAC-SHA1",
            "AES-256-GCM" to "AES-128-GCM",
            "210000" to "2147483647",
            "iB7f9jDnr2tE2rdwTyQ1qQ==" to "YQ==",
            "eHB59agfUc6huKiE" to "not base64",
            "SClsZnXMQpwTbmT+zz985Q==" to "YQ==",
            "\"kdf\":" to "\"payload\":{},\"kdf\":",
            "\"nonce\":" to "\"extra\":true,\"nonce\":",
            "210000" to "\"210000\"",
            "\"version\":1" to "\"version\":2,\"version\":1",
        )) {
            val forged = encrypted.replace(original, invalid)
            assertTrue(forged != encrypted)
            reject(forged)
        }
    }
}
