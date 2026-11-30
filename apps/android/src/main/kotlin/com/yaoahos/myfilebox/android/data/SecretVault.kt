package com.yaoahos.myfilebox.android.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small Android Keystore-backed AES/GCM helper for credentials at rest.
 *
 * Values are stored as `v1:<base64(iv || ciphertext)>`. Existing plaintext values
 * are returned unchanged so upgrades do not lose an existing session.
 */
object SecretVault {
    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private const val ALIAS = "myfilebox_credentials_v1"
    private const val PREFIX = "v1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Never silently fall back to plaintext. Callers must handle encryption failure. */
    @Volatile var lastFailure: String? = null

    // 冷启动连续解密 prefs / transfers / session / connections 时，原来每次都走
    // KeyStore.getInstance().load().getKey()（一次 Keystore IPC）。密钥生成本身是常驻的，
    // 缓存实例即可；若系统清除了别名，Cipher.init 会抛异常，此时 invalidate 重取。
    @Volatile private var cachedKey: SecretKey? = null

    private fun cachedOrNewKey(): SecretKey = cachedKey ?: synchronized(this) {
        cachedKey ?: key().also { cachedKey = it }
    }

    fun encrypt(value: String): String {
        if (value.isEmpty()) return value
        lastFailure = null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, cachedOrNewKey())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val payload = cipher.iv + encrypted
            PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
        }.getOrElse {
            lastFailure = "凭据加密失败：${it.message ?: "Keystore 不可用"}"
            ""
        }
    }

    fun decrypt(value: String): String = decryptOrNull(value) ?: ""

    /**
     * 与 [decrypt] 相同，但把「密钥不可用 / 密文损坏」单独返回 `null`。
     *
     * 这个区分很重要：Keystore 里的别名会因换机、恢复出厂、部分 ROM 的密钥服务异常
     * 而消失，此时所有密文都解不开。如果调用方拿到空串后当成「用户就是没设密码」，
     * 再把空结果写回偏好，用户花时间配好的连接就永久没了。凡是「解密后要回写」
     * 的场景都必须用这个重载，见 AppViewModel.loadConnections。
     *
     * 不以 `v1:` 开头的旧明文值照旧原样返回，那是升级迁移用的，不是失败。
     */
    fun decryptOrNull(value: String): String? {
        if (value.isEmpty()) return value
        // Legacy plaintext values are read once for migration, but never written again.
        if (!value.startsWith(PREFIX)) return value
        val result = runCatching {
            val payload = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
            if (payload.size <= IV_BYTES) return@runCatching null
            val iv = payload.copyOfRange(0, IV_BYTES)
            val ciphertext = payload.copyOfRange(IV_BYTES, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, cachedOrNewKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrElse {
            cachedKey = null
            lastFailure = "凭据解密失败：${it.message ?: "密钥已变更"}"
            null
        }
        // 一次成功后不要把上一轮的失败原因一直挂着，否则 logcat 里会看到过期的告警。
        if (result != null) lastFailure = null
        return result
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
