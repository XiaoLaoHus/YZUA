package cn.yzu.timetable.weather

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64

/**
 * 纯 Kotlin 实现的 RFC 8032 Ed25519 签名器与和风天气 EdDSA JWT 生成器。
 *
 * 项目 minSdk = 26，而 Android JCA 直到 API 33 才内置 Ed25519，因此基于
 * [BigInteger] 与 SHA-512 自行实现曲线运算，确保全版本 Android 与 JVM 单元测试行为一致。
 */
object Ed25519Signer {
    internal val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    internal val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    internal val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)
    private val TWO_D: BigInteger = D.shiftLeft(1).mod(P)

    internal val BASE_Y: BigInteger = BigInteger.valueOf(4)
        .multiply(BigInteger.valueOf(5).modInverse(P))
        .mod(P)
    internal val BASE_X: BigInteger = BigInteger(
        "15112221349535400772501151409588531511454012693041857206046113283949847762202",
    )

    internal data class ExtPoint(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger,
    )

    internal val IDENTITY: ExtPoint = ExtPoint(
        x = BigInteger.ZERO,
        y = BigInteger.ONE,
        z = BigInteger.ONE,
        t = BigInteger.ZERO,
    )

    internal val BASE_POINT: ExtPoint = ExtPoint(
        x = BASE_X,
        y = BASE_Y,
        z = BigInteger.ONE,
        t = BASE_X.multiply(BASE_Y).mod(P),
    )

    private val PKCS8_ED25519_PREFIX = byteArrayOf(
        0x30, 0x2E, 0x02, 0x01, 0x00,
        0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70,
        0x04, 0x22, 0x04, 0x20,
    )

    private val PEM_MARKER_REGEX = Regex("-----(?:BEGIN|END)[^\\r\\n-]*-----")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /** RFC 8032 Section 5.1.4 完整统一扩展坐标点加（同样适用于倍点）。 */
    internal fun pointAdd(p1: ExtPoint, p2: ExtPoint): ExtPoint {
        val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
        val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
        val c = p1.t.multiply(TWO_D).mod(P).multiply(p2.t).mod(P)
        val d = p1.z.shiftLeft(1).multiply(p2.z).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return ExtPoint(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P),
        )
    }

    internal fun scalarMul(point: ExtPoint, scalar: BigInteger): ExtPoint {
        require(scalar >= BigInteger.ZERO) { "Ed25519 标量不能为负数" }
        var result = IDENTITY
        var addend = point
        var k = scalar
        while (k > BigInteger.ZERO) {
            if (k.testBit(0)) {
                result = pointAdd(result, addend)
            }
            addend = pointAdd(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    internal fun encodePoint(point: ExtPoint): ByteArray {
        val zInv = point.z.modInverse(P)
        val x = point.x.multiply(zInv).mod(P)
        val y = point.y.multiply(zInv).mod(P)
        val encoded = bigIntToLittleEndian32(y)
        if (x.testBit(0)) {
            encoded[31] = (encoded[31].toInt() or 0x80).toByte()
        }
        return encoded
    }

    /** 根据 32 字节私钥种子派生 32 字节 Ed25519 公钥。 */
    fun publicKey(seed32: ByteArray): ByteArray {
        require(seed32.size == 32) { "Ed25519 私钥种子必须为 32 字节，实际为 ${seed32.size}" }
        val h = sha512(seed32)
        val s = clampedScalar(h)
        return encodePoint(scalarMul(BASE_POINT, s))
    }

    /** 按 RFC 8032 Section 5.1.6 对消息执行 Ed25519 签名，返回 64 字节 R || S。 */
    fun sign(seed32: ByteArray, message: ByteArray): ByteArray {
        require(seed32.size == 32) { "Ed25519 私钥种子必须为 32 字节，实际为 ${seed32.size}" }
        val h = sha512(seed32)
        val s = clampedScalar(h)
        val prefix = h.copyOfRange(32, 64)
        val publicKeyBytes = encodePoint(scalarMul(BASE_POINT, s))

        val r = bytesToLittleEndianBigInt(sha512(prefix, message)).mod(L)
        val rBytes = encodePoint(scalarMul(BASE_POINT, r))
        val k = bytesToLittleEndianBigInt(sha512(rBytes, publicKeyBytes, message)).mod(L)
        val sValue = r.add(k.multiply(s)).mod(L)
        val sBytes = bigIntToLittleEndian32(sValue)

        return ByteArray(64).apply {
            System.arraycopy(rBytes, 0, this, 0, 32)
            System.arraycopy(sBytes, 0, this, 32, 32)
        }
    }

    /**
     * 从 PEM 或单行 Base64 中提取 32 字节 Ed25519 私钥种子。
     * 支持 48 字节 PKCS#8 DER（自动校验 ASN.1 前缀）或原始 32 字节种子。
     */
    fun extractSeedFromPem(pemOrBase64: String): ByteArray {
        val cleaned = pemOrBase64
            .trim()
            .replace("\\r", "\n")
            .replace("\\n", "\n")
            .replace(PEM_MARKER_REGEX, "")
            .replace(WHITESPACE_REGEX, "")
        require(cleaned.isNotEmpty()) { "Ed25519 私钥不能为空" }
        val decoded = Base64.getDecoder().decode(cleaned)
        return when (decoded.size) {
            32 -> decoded
            48 -> {
                require(hasPkcs8Ed25519Prefix(decoded)) { "不支持的 Ed25519 PKCS#8 私钥前缀" }
                decoded.copyOfRange(16, 48)
            }
            else -> throw IllegalArgumentException("Ed25519 私钥长度无效：${decoded.size} 字节（期望 32 或 48 字节）")
        }
    }

    /** 构造和风天气 JWT（EdDSA），用于 Authorization: Bearer <token>。 */
    fun buildQWeatherJwt(
        kid: String,
        sub: String,
        privateKeyPem: String,
        iss: String = "",
        nowEpochSec: Long = System.currentTimeMillis() / 1000L,
        ttlSeconds: Long = 900L,
    ): String {
        val cleanKid = kid.trim()
        val cleanSub = sub.trim()
        val cleanIss = iss.trim()
        require(cleanKid.isNotEmpty()) { "和风天气 JWT kid 不能为空" }
        require(cleanSub.isNotEmpty()) { "和风天气 JWT sub 不能为空" }
        require(ttlSeconds > 0L) { "和风天气 JWT 有效期必须大于 0" }

        val headerJson = """{"alg":"EdDSA","kid":"${escapeJson(cleanKid)}"}"""
        val iat = nowEpochSec - 30L
        val exp = nowEpochSec + ttlSeconds
        val payloadJson = buildString {
            append('{')
            if (cleanIss.isNotEmpty()) {
                append("\"iss\":\"").append(escapeJson(cleanIss)).append("\",")
            }
            append("\"sub\":\"").append(escapeJson(cleanSub)).append("\",")
            append("\"iat\":").append(iat).append(',')
            append("\"exp\":").append(exp)
            append('}')
        }

        val urlEncoder = Base64.getUrlEncoder().withoutPadding()
        val headerB64 = urlEncoder.encodeToString(headerJson.toByteArray(Charsets.UTF_8))
        val payloadB64 = urlEncoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val signingInput = "$headerB64.$payloadB64"
        val signature = sign(extractSeedFromPem(privateKeyPem), signingInput.toByteArray(Charsets.UTF_8))
        val sigB64 = urlEncoder.encodeToString(signature)
        return "$signingInput.$sigB64"
    }

    private fun hasPkcs8Ed25519Prefix(der: ByteArray): Boolean {
        if (der.size < PKCS8_ED25519_PREFIX.size) return false
        for (i in PKCS8_ED25519_PREFIX.indices) {
            if (der[i] != PKCS8_ED25519_PREFIX[i]) return false
        }
        return true
    }

    private fun clampedScalar(sha512Digest: ByteArray): BigInteger {
        val clamped = sha512Digest.copyOfRange(0, 32)
        clamped[0] = (clamped[0].toInt() and 0xF8).toByte()
        clamped[31] = (clamped[31].toInt() and 0x7F).toByte()
        clamped[31] = (clamped[31].toInt() or 0x40).toByte()
        return bytesToLittleEndianBigInt(clamped)
    }

    private fun sha512(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-512")
        for (part in parts) {
            digest.update(part)
        }
        return digest.digest()
    }

    private fun bytesToLittleEndianBigInt(bytes: ByteArray): BigInteger {
        val bigEndian = ByteArray(bytes.size)
        for (i in bytes.indices) {
            bigEndian[bytes.size - 1 - i] = bytes[i]
        }
        return BigInteger(1, bigEndian)
    }

    private fun bigIntToLittleEndian32(value: BigInteger): ByteArray {
        require(value >= BigInteger.ZERO) { "不能将负数编码为 32 字节无符号小端序" }
        val out = ByteArray(32)
        val bigEndian = value.toByteArray()
        var src = bigEndian.size - 1
        var dst = 0
        while (src >= 0 && dst < 32) {
            out[dst++] = bigEndian[src--]
        }
        return out
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }
}
