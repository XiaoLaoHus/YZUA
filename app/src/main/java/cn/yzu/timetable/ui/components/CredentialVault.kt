package cn.yzu.timetable.ui.components

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedCredentials(val account: String, val password: String)

/**
 * 本机凭据加密保险箱：
 * - 独立于教务缓存 academic-v1.json，仅在用户显式勾选“记住密码”时生效；
 * - 使用 AndroidKeyStore 生成 256 位 AES/GCM 密钥加密密码，不以明文落盘，且受应用 allowBackup=false 保护；
 * - 取消勾选或在“我的”中清除本地数据时彻底删除。
 */
object CredentialVault {
    private const val PREFS_NAME = "yzua_saved_credentials_v1"
    private const val KEY_ENABLED = "remember_password_enabled"
    private const val KEY_ACCOUNT = "saved_account"
    private const val KEY_PASSWORD_ENC = "saved_password_enc"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "yzua_credential_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    fun isRememberEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun load(context: Context): SavedCredentials? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return null
        val account = prefs.getString(KEY_ACCOUNT, null)?.trim().orEmpty()
        val encrypted = prefs.getString(KEY_PASSWORD_ENC, null) ?: return null
        val key = getOrCreateKey() ?: return null
        val password = decrypt(encrypted, key) ?: return null
        return SavedCredentials(account, password)
    }

    fun save(context: Context, account: String, password: String): Boolean {
        val trimmedAccount = account.trim()
        if (trimmedAccount.isEmpty() || password.isEmpty()) return false
        val key = getOrCreateKey() ?: return false
        val encrypted = encrypt(password, key) ?: return false
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_ACCOUNT, trimmedAccount)
            .putString(KEY_PASSWORD_ENC, encrypted)
            .apply()
        return true
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    internal fun encrypt(plainText: String, key: SecretKey): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        "${enc.encodeToString(iv)}:${enc.encodeToString(cipherBytes)}"
    }.getOrNull()

    internal fun decrypt(payload: String, key: SecretKey): String? = runCatching {
        val parts = payload.split(':')
        if (parts.size != 2) return@runCatching null
        val dec = Base64.getDecoder()
        val iv = dec.decode(parts[0])
        val cipherBytes = dec.decode(parts[1])
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@runCatching it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        gen.generateKey()
    }.getOrNull()
}
