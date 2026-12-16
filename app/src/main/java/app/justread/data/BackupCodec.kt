@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.justread.data

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.ReaderSettings
import app.justread.domain.ShelfGroup
import app.justread.domain.StylePreset
import app.justread.domain.TextRule
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 备份内容。[appearance] 与 [appearanceVersion] 一起说明外观：
 * - 版本号缺失：0.2.2 及更早版本导出的备份，light / white / dark 都是旧固定偏好，恢复时一律归一为跟随系统。
 * - 版本号为 [BackupCodec.APPEARANCE_VERSION]：外观是用户的明确选择，只接受跟随系统、白天、夜晚。
 * 已知边界：0.2.2 及更早版本的客户端按严格 JSON 解析，遇到版本号字段会解析失败，旧版本读不了新版导出的备份；新版读旧版备份不受影响。
 */
@Serializable
data class BackupPayload(
    @EncodeDefault val format: String = BackupCodec.FORMAT,
    val books: List<Book> = emptyList(),
    val chapters: Map<String, Map<String, List<String>>> = emptyMap(),
    val notes: List<Note> = emptyList(),
    val groups: List<ShelfGroup> = emptyList(),
    val settings: ReaderSettings? = null,
    val marks: List<ReaderMark> = emptyList(),
    val presets: List<StylePreset> = emptyList(),
    val textRules: List<TextRule> = emptyList(),
    val activities: List<ActivityEntry> = emptyList(),
    val noteDrafts: Map<String, String> = emptyMap(),
    val appearance: String? = null,
    val appearanceVersion: Int? = null,
)

@Serializable
data class BackupEnvelope(
    @EncodeDefault val format: String = BackupCodec.FORMAT,
    val encrypted: Boolean = false,
    val kdf: String? = null,
    val iterations: Int? = null,
    val salt: String? = null,
    val iv: String? = null,
    val ciphertext: String? = null,
    val payload: BackupPayload? = null,
)

data class BackupPreview(
    val books: List<Book>,
    val hasSettings: Boolean,
)

object BackupCodec {
    const val FORMAT = "justread-backup-v1"
    /** 备份里外观语义版本号的当前值；字段含义见 [BackupPayload]。 */
    const val APPEARANCE_VERSION = 1
    const val ITERATIONS = 210_000
    internal const val MAX_FILE_BYTES = 32 * 1024 * 1024
    private const val KDF = "PBKDF2-HMAC-SHA256"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    private val json = Json {
        maxNestingDepth = 16
        exceptionsWithDebugInfo = false
    }
    private val random = SecureRandom()

    /**
     * 把备份内容写成文件：[password] 为空时明文，否则加密，用完即清空。
     * 先校验内容（[BackupPayload.validate]）。带外观的载荷没有外观语义版本号时补当前版本号，
     * 保证新版写出的每个备份都能与旧备份区分（见 [BackupPayload]）；调用方写出的其他版本号仍由校验拒绝。
     */
    fun encode(payload: BackupPayload, password: CharArray?): ByteArray = try {
        val versioned = if (payload.appearance != null && payload.appearanceVersion == null) {
            payload.copy(appearanceVersion = APPEARANCE_VERSION)
        } else {
            payload
        }
        versioned.validate()
        val envelope = if (password == null || password.isEmpty()) {
            BackupEnvelope(payload = versioned)
        } else {
            val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
            val iv = ByteArray(IV_BYTES).also(random::nextBytes)
            val plain = json.encodeToString(BackupPayload.serializer(), versioned).encodeToByteArray()
            val encrypted = try {
                check(plain.size + TAG_BYTES <= MAX_FILE_BYTES / 4 * 3) { "加密备份文件过大。" }
                cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
            } finally {
                plain.fill(0)
            }
            BackupEnvelope(
                encrypted = true, kdf = KDF, iterations = ITERATIONS,
                salt = b64(salt), iv = b64(iv), ciphertext = b64(encrypted),
            )
        }
        json.encodeToString(BackupEnvelope.serializer(), envelope).encodeToByteArray().also {
            check(it.size <= MAX_FILE_BYTES) { "备份文件过大。" }
        }
    } finally {
        password?.fill('\u0000')
    }

    fun preview(bytes: ByteArray, password: CharArray?): BackupPreview {
        val payload = decode(bytes, password)
        return BackupPreview(payload.books, payload.settings != null)
    }

    fun decode(bytes: ByteArray, password: CharArray?): BackupPayload = try {
        val payload = parse(bytes) { text ->
            // The two strict schemas are disjoint. Only a parse failure tries the other schema;
            // authentication or validation failures must never fall back to a different format.
            val envelope = try {
                json.decodeFromString<BackupEnvelope>(text)
            } catch (_: SerializationException) {
                return@parse decodeReadPilot(text, bytes.size, password)
            }
            check(envelope.format == FORMAT) { "无法识别的备份版本。" }
            if (envelope.encrypted) {
                decrypt(envelope, password)
            } else {
                check(envelope.kdf == null && envelope.iterations == null && envelope.salt == null &&
                    envelope.iv == null && envelope.ciphertext == null) { "备份加密信息与内容不符。" }
                envelope.payload ?: error("备份里没有书目。")
            }
        }
        payload.validate()
        payload
    } finally {
        password?.fill('\u0000')
    }

    private inline fun <T> parse(bytes: ByteArray, decode: (String) -> T): T {
        check(bytes.isNotEmpty()) { "备份文件为空。" }
        check(bytes.size <= MAX_FILE_BYTES) { "备份文件过大。" }
        return try {
            decode(bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (failure: IllegalStateException) {
            throw failure
        } catch (_: Exception) {
            error("这不是受支持的备份文件，或内容已损坏。")
        }
    }

    private fun decodeReadPilot(text: String, size: Int, password: CharArray?): BackupPayload {
        val envelope = ReadPilotBackup.encryptedOrNull(json, text, size)
        if (envelope == null) {
            check(size <= ReadPilotBackup.MAX_PLAIN_BYTES) { "本地备份超过 10 MiB。" }
            return ReadPilotBackup.decodePlain(json, text)
        }
        check(envelope.kdf.algorithm == KDF && envelope.kdf.iterations == ITERATIONS) { "备份密钥派生参数无效。" }
        val salt = unbase64(envelope.kdf.salt, SALT_BYTES)
        val iv = unbase64(envelope.cipher.nonce, IV_BYTES)
        val tag = unbase64(envelope.cipher.mac, TAG_BYTES)
        check(password != null && Character.codePointCount(password, 0, password.size) in 12..128) {
            "这个备份需要 12–128 个字符的密码。"
        }
        val encrypted = unbase64(envelope.cipher.ciphertext)
        check(encrypted.size in 1..ReadPilotBackup.MAX_PLAIN_BYTES) { "备份密文长度无效。" }
        // Dart stores the GCM tag separately. Authenticate the complete message in one call,
        // then accept only a plain Read Pilot v1 document (never another envelope).
        return decrypt(password, salt, iv, encrypted + tag) { ReadPilotBackup.decodePlain(json, it) }
    }

    private fun decrypt(envelope: BackupEnvelope, password: CharArray?): BackupPayload {
        check(envelope.payload == null) { "加密备份不能同时包含明文。" }
        check(envelope.kdf == KDF && envelope.iterations == ITERATIONS) { "备份密钥派生参数无效。" }
        val salt = unbase64(envelope.salt, SALT_BYTES)
        val iv = unbase64(envelope.iv, IV_BYTES)
        check(password != null && password.isNotEmpty()) { "这个备份有密码。" }
        val encrypted = unbase64(envelope.ciphertext)
        check(encrypted.size > TAG_BYTES) { "备份密文无效。" }
        return decrypt(password, salt, iv, encrypted) { json.decodeFromString<BackupPayload>(it) }
    }

    private inline fun decrypt(
        password: CharArray, salt: ByteArray, iv: ByteArray, encrypted: ByteArray,
        decode: (String) -> BackupPayload,
    ): BackupPayload {
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(encrypted)
        } catch (_: GeneralSecurityException) {
            error("密码不对，或备份已损坏。")
        }
        return try {
            parse(plain, decode)
        } finally {
            plain.fill(0)
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        // Native v1 supports short passphrases, including backups made before the migration.
        check('\u0000' !in password && Character.codePointCount(password, 0, password.size) <= 128) {
            "备份密码最多 128 个字符，且不能包含空字符。"
        }
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, iv))
            }
        } finally {
            key.fill(0)
        }
    }

    private fun b64(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)

    private fun unbase64(value: String?, size: Int? = null): ByteArray {
        check(!value.isNullOrEmpty() && (size == null || value.length == (size + 2) / 3 * 4)) { "备份加密字段无效。" }
        val bytes = try {
            java.util.Base64.getDecoder().decode(value)
        } catch (_: IllegalArgumentException) {
            error("备份加密字段无效。")
        }
        check(size == null || bytes.size == size) { "备份加密字段长度无效。" }
        return bytes
    }
}
