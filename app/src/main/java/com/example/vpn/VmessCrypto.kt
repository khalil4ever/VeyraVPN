package com.example.vpn

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object VmessCrypto {
    private const val VMESS_MAGIC_UUID = "c48619fe-8f02-49e0-b9e9-edf763e17e21"

    private val KDF_ROOT_KEY: ByteArray = "VMess AEAD KDF".toByteArray(Charsets.US_ASCII)

    val SALT_AUTH_ID: ByteArray = "AES Auth ID Encryption".toByteArray(Charsets.US_ASCII)
    val SALT_HDR_LEN_KEY: ByteArray = "VMess Header AEAD Key_Length".toByteArray(Charsets.US_ASCII)
    val SALT_HDR_LEN_IV: ByteArray = "VMess Header AEAD Nonce_Length".toByteArray(Charsets.US_ASCII)
    val SALT_HDR_KEY: ByteArray = "VMess Header AEAD Key".toByteArray(Charsets.US_ASCII)
    val SALT_HDR_IV: ByteArray = "VMess Header AEAD Nonce".toByteArray(Charsets.US_ASCII)
    val SALT_RESP_LEN_KEY: ByteArray = "AEAD Resp Header Len Key".toByteArray(Charsets.US_ASCII)
    val SALT_RESP_LEN_IV: ByteArray = "AEAD Resp Header Len IV".toByteArray(Charsets.US_ASCII)
    val SALT_RESP_KEY: ByteArray = "AEAD Resp Header Key".toByteArray(Charsets.US_ASCII)
    val SALT_RESP_IV: ByteArray = "AEAD Resp Header IV".toByteArray(Charsets.US_ASCII)

    const val SECURITY_AES_128_GCM: Int = 3

    data class SealedVmessRequest(
        val sealedHeaderBytes: ByteArray,
        val reqBodyKey: ByteArray,
        val reqBodyIv: ByteArray,
        val respAuth: Byte,
    )

    fun uuidToBytes(uuid: UUID): ByteArray {
        val bb = ByteBuffer.allocate(16)
        bb.putLong(uuid.mostSignificantBits)
        bb.putLong(uuid.leastSignificantBits)
        return bb.array()
    }

    fun computeCmdKey(uuid: UUID): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        md.update(uuidToBytes(uuid))
        md.update(VMESS_MAGIC_UUID.toByteArray(Charsets.US_ASCII))
        return md.digest()
    }

    fun sha256(data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(data)
    }

    fun kdf(inputKey: ByteArray, vararg path: ByteArray): ByteArray {
        var currentHash: (ByteArray) -> ByteArray = { data ->
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(KDF_ROOT_KEY, "HmacSHA256"))
            mac.doFinal(data)
        }
        for (salt in path) {
            val parentHash = currentHash
            val normalizedKey = if (salt.size > 64) parentHash(salt) else salt
            val ipad = ByteArray(64)
            val opad = ByteArray(64)
            for (i in 0 until 64) {
                val b = if (i < normalizedKey.size) normalizedKey[i].toInt() and 0xFF else 0
                ipad[i] = (b xor 0x36).toByte()
                opad[i] = (b xor 0x5C).toByte()
            }
            currentHash = { data ->
                val innerInput = ByteArray(64 + data.size)
                System.arraycopy(ipad, 0, innerInput, 0, 64)
                System.arraycopy(data, 0, innerInput, 64, data.size)
                val innerDigest = parentHash(innerInput)
                val outerInput = ByteArray(64 + innerDigest.size)
                System.arraycopy(opad, 0, outerInput, 0, 64)
                System.arraycopy(innerDigest, 0, outerInput, 64, innerDigest.size)
                parentHash(outerInput)
            }
        }
        return currentHash(inputKey)
    }

    fun kdf16(inputKey: ByteArray, vararg path: ByteArray): ByteArray {
        return kdf(inputKey, *path).copyOf(16)
    }

    fun kdf12(inputKey: ByteArray, vararg path: ByteArray): ByteArray {
        return kdf(inputKey, *path).copyOf(12)
    }

    fun createAuthId(
        cmdKey: ByteArray,
        timestampSec: Long = System.currentTimeMillis() / 1000L,
        rng: SecureRandom = SecureRandom(),
    ): ByteArray {
        val pt = ByteArray(16)
        val bb = ByteBuffer.wrap(pt)
        bb.putLong(timestampSec)
        val rand = ByteArray(4)
        rng.nextBytes(rand)
        bb.put(rand)
        val crc = CRC32()
        crc.update(pt, 0, 12)
        bb.putInt(crc.value.toInt())

        val authKey = kdf16(cmdKey, SALT_AUTH_ID)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(authKey, "AES"))
        return cipher.doFinal(pt)
    }

    fun fnv1a32(data: ByteArray, length: Int = data.size): Int {
        var hash = -2128831035
        for (i in 0 until length) {
            hash = (hash xor (data[i].toInt() and 0xFF)) * 16777619
        }
        return hash
    }

    fun aesGcmEncrypt(
        key: ByteArray,
        iv: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(plaintext)
    }

    fun aesGcmDecrypt(
        key: ByteArray,
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    fun chunkNonce(baseIv16: ByteArray, chunkIndex: Int): ByteArray {
        val iv = ByteArray(12)
        iv[0] = ((chunkIndex ushr 8) and 0xFF).toByte()
        iv[1] = (chunkIndex and 0xFF).toByte()
        System.arraycopy(baseIv16, 2, iv, 2, 10)
        return iv
    }

    fun buildAeadTcpRequestHeader(
        uuid: UUID,
        dstIp: ByteArray,
        dstPort: Int,
        rng: SecureRandom = SecureRandom(),
        timestampSec: Long = System.currentTimeMillis() / 1000L,
        command: Byte = 0x01,
    ): SealedVmessRequest {
        val reqBodyIv = ByteArray(16).also { rng.nextBytes(it) }
        val reqBodyKey = ByteArray(16).also { rng.nextBytes(it) }
        val respAuthArr = ByteArray(1).also { rng.nextBytes(it) }
        val respAuth = respAuthArr[0]
        val padLen = rng.nextInt(16)
        val padding = ByteArray(padLen).also { rng.nextBytes(it) }

        val rawLen = 45 + padLen + 4
        val rawHeader = ByteArray(rawLen)
        val bb = ByteBuffer.wrap(rawHeader)
        bb.put(0x01)
        bb.put(reqBodyIv)
        bb.put(reqBodyKey)
        bb.put(respAuth)
        bb.put(0x01)
        bb.put(((padLen shl 4) or SECURITY_AES_128_GCM).toByte())
        bb.put(0x00)
        bb.put(command)
        bb.putShort(dstPort.toShort())
        bb.put(0x01)
        bb.put(dstIp, 0, 4)
        if (padLen > 0) {
            bb.put(padding)
        }
        val checksum = fnv1a32(rawHeader, rawLen - 4)
        bb.putInt(checksum)

        val cmdKey = computeCmdKey(uuid)
        val authId = createAuthId(cmdKey, timestampSec, rng)
        val connectionNonce = ByteArray(8).also { rng.nextBytes(it) }

        val headerLenBytes = byteArrayOf(
            ((rawLen ushr 8) and 0xFF).toByte(),
            (rawLen and 0xFF).toByte(),
        )
        val lenKey = kdf16(cmdKey, SALT_HDR_LEN_KEY, authId, connectionNonce)
        val lenIv = kdf12(cmdKey, SALT_HDR_LEN_IV, authId, connectionNonce)
        val encLen = aesGcmEncrypt(lenKey, lenIv, headerLenBytes, authId)

        val hdrKey = kdf16(cmdKey, SALT_HDR_KEY, authId, connectionNonce)
        val hdrIv = kdf12(cmdKey, SALT_HDR_IV, authId, connectionNonce)
        val encHdr = aesGcmEncrypt(hdrKey, hdrIv, rawHeader, authId)

        val out = ByteArray(authId.size + encLen.size + connectionNonce.size + encHdr.size)
        var pos = 0
        System.arraycopy(authId, 0, out, pos, authId.size)
        pos += authId.size
        System.arraycopy(encLen, 0, out, pos, encLen.size)
        pos += encLen.size
        System.arraycopy(connectionNonce, 0, out, pos, connectionNonce.size)
        pos += connectionNonce.size
        System.arraycopy(encHdr, 0, out, pos, encHdr.size)

        return SealedVmessRequest(
            sealedHeaderBytes = out,
            reqBodyKey = reqBodyKey,
            reqBodyIv = reqBodyIv,
            respAuth = respAuth,
        )
    }
}
