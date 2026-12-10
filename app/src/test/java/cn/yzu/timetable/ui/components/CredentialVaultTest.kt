package cn.yzu.timetable.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class CredentialVaultTest {
    private fun testKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun roundTripsPasswordWithRandomIvAndRejectsTampering() {
        val key = testKey()
        val secret = "Yzu@2026!Pass#中文"

        val c1 = CredentialVault.encrypt(secret, key)
        val c2 = CredentialVault.encrypt(secret, key)
        assertNotNull(c1)
        assertNotNull(c2)
        assertNotEquals("每次加密应使用不同随机 IV", c1, c2)
        assertEquals(secret, CredentialVault.decrypt(c1!!, key))
        assertEquals(secret, CredentialVault.decrypt(c2!!, key))

        // 篡改密文或用错误密钥应返回 null
        assertNull(CredentialVault.decrypt(c1 + "x", key))
        assertNull(CredentialVault.decrypt(c1, testKey()))
        assertNull(CredentialVault.decrypt("corrupted", key))
    }
}
