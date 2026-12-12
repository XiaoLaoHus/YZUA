package cn.yzu.timetable.weather

import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

class QWeatherJwtTest {
    private val pkcs8Prefix = byteArrayOf(
        0x30, 0x2E, 0x02, 0x01, 0x00,
        0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70,
        0x04, 0x22, 0x04, 0x20,
    )
    private val x509Prefix = byteArrayOf(
        0x30, 0x2A, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x03, 0x21, 0x00,
    )

    @Test
    fun basePointSatisfiesEd25519CurveEquation() {
        val bx = Ed25519Signer.BASE_X
        val by = Ed25519Signer.BASE_Y
        val p = Ed25519Signer.P
        val d = Ed25519Signer.D
        val bx2 = bx.multiply(bx).mod(p)
        val by2 = by.multiply(by).mod(p)
        val lhs = by2.subtract(bx2).mod(p)
        val rhs = BigInteger.ONE.add(d.multiply(bx2).mod(p).multiply(by2).mod(p)).mod(p)
        assertEquals(lhs, rhs)
        assertFalse("BASE_X 应为正偶数解", bx.testBit(0))
    }

    @Test
    fun rfc8032TestVector1MatchesExactly() {
        val seed = hexToBytes("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val expectedPub = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val expectedSig = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
            "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"

        assertEquals(expectedPub, bytesToHex(Ed25519Signer.publicKey(seed)))
        assertEquals(expectedSig, bytesToHex(Ed25519Signer.sign(seed, ByteArray(0))))
    }

    @Test
    fun rfc8032TestVector2MatchesExactly() {
        val seed = hexToBytes("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
        val expectedPub = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"
        val expectedSig = "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
            "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"

        assertEquals(expectedPub, bytesToHex(Ed25519Signer.publicKey(seed)))
        assertEquals(expectedSig, bytesToHex(Ed25519Signer.sign(seed, byteArrayOf(0x72))))
    }

    @Test
    fun jwtFromPemCrossVerifiesWithJdk17Ed25519AndChecksClaims() {
        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pkcs8Base64 = Base64.getEncoder().encodeToString(keyPair.private.encoded)
        val pem = "-----BEGIN PRIVATE KEY-----\n$pkcs8Base64\n-----END PRIVATE KEY-----"

        val now = 1_750_000_000L
        val jwt = Ed25519Signer.buildQWeatherJwt(
            kid = "CRED-KID-01",
            sub = "PROJ-SUB-99",
            privateKeyPem = pem,
            nowEpochSec = now,
            ttlSeconds = 900L,
        )

        val parts = jwt.split('.')
        assertEquals(3, parts.size)

        val urlDecoder = Base64.getUrlDecoder()
        val header = JsonParser.parseString(String(urlDecoder.decode(parts[0]), Charsets.UTF_8)).asJsonObject
        assertEquals("EdDSA", header.get("alg").asString)
        assertEquals("CRED-KID-01", header.get("kid").asString)

        val payload = JsonParser.parseString(String(urlDecoder.decode(parts[1]), Charsets.UTF_8)).asJsonObject
        assertFalse(payload.has("iss"))
        assertEquals("PROJ-SUB-99", payload.get("sub").asString)
        assertEquals(now - 30L, payload.get("iat").asLong)
        assertEquals(now + 900L, payload.get("exp").asLong)

        val jdkPublicKey = KeyFactory.getInstance("Ed25519")
            .generatePublic(X509EncodedKeySpec(keyPair.public.encoded))
        val signature = Signature.getInstance("Ed25519").apply {
            initVerify(jdkPublicKey)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.UTF_8))
        }
        assertTrue("JDK 17 Ed25519 必须能验签纯 Kotlin 生成的 JWT", signature.verify(urlDecoder.decode(parts[2])))

        val extractedSeed = Ed25519Signer.extractSeedFromPem(pem)
        val derivedPub = Ed25519Signer.publicKey(extractedSeed)
        val jdkRawPub = keyPair.public.encoded.copyOfRange(keyPair.public.encoded.size - 32, keyPair.public.encoded.size)
        assertArrayEquals(jdkRawPub, derivedPub)
    }

    @Test
    fun supportsOptionalIssEscapedNewlinePemAndRaw32ByteBase64() {
        val seed = hexToBytes("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val pkcs8Der = pkcs8Prefix + seed
        val escapedPem = "-----BEGIN PRIVATE KEY-----\\n${Base64.getEncoder().encodeToString(pkcs8Der)}\\n-----END PRIVATE KEY-----"
        val rawSeedBase64 = Base64.getEncoder().encodeToString(seed)

        assertArrayEquals(seed, Ed25519Signer.extractSeedFromPem(escapedPem))
        assertArrayEquals(seed, Ed25519Signer.extractSeedFromPem(rawSeedBase64))

        val now = 1_760_000_000L
        val jwtFromPem = Ed25519Signer.buildQWeatherJwt(
            kid = "KID-A",
            sub = "SUB-B",
            iss = "ISS-C",
            privateKeyPem = escapedPem,
            nowEpochSec = now,
            ttlSeconds = 600L,
        )
        val jwtFromRaw = Ed25519Signer.buildQWeatherJwt(
            kid = "KID-A",
            sub = "SUB-B",
            iss = "ISS-C",
            privateKeyPem = rawSeedBase64,
            nowEpochSec = now,
            ttlSeconds = 600L,
        )
        assertEquals(jwtFromPem, jwtFromRaw)

        val parts = jwtFromPem.split('.')
        val urlDecoder = Base64.getUrlDecoder()
        val payload = JsonParser.parseString(String(urlDecoder.decode(parts[1]), Charsets.UTF_8)).asJsonObject
        assertEquals("ISS-C", payload.get("iss").asString)
        assertEquals("SUB-B", payload.get("sub").asString)
        assertEquals(now - 30L, payload.get("iat").asLong)
        assertEquals(now + 600L, payload.get("exp").asLong)

        val jdkPub = KeyFactory.getInstance("Ed25519")
            .generatePublic(X509EncodedKeySpec(x509Prefix + Ed25519Signer.publicKey(seed)))
        val verifier = Signature.getInstance("Ed25519").apply {
            initVerify(jdkPub)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.UTF_8))
        }
        assertTrue(verifier.verify(urlDecoder.decode(parts[2])))
    }

    @Test
    fun rejectsMalformedPrivateKeyPrefixOrLength() {
        val bad48 = ByteArray(48) { 0x11 }
        val badPrefixError = runCatching {
            Ed25519Signer.extractSeedFromPem(Base64.getEncoder().encodeToString(bad48))
        }.exceptionOrNull()
        assertTrue(badPrefixError is IllegalArgumentException)

        val shortKeyError = runCatching {
            Ed25519Signer.extractSeedFromPem(Base64.getEncoder().encodeToString(ByteArray(16)))
        }.exceptionOrNull()
        assertTrue(shortKeyError is IllegalArgumentException)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append(((b.toInt() ushr 4) and 0x0F).toString(16))
            append((b.toInt() and 0x0F).toString(16))
        }
    }
}
