package com.example.data.api

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnFeedPreservationTest {

    @Test
    fun pasteDecryptorRoundTripAes256Gcm() {
        val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val plainJson = """{"_streamVaultVpnFeed":true,"versionCode":43,"servers":[]}"""

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val combined = iv + ct
        val payloadB64 = Base64.getEncoder().encodeToString(combined)
        val keyB64 = Base64.getEncoder().encodeToString(keyBytes)

        val decrypted = PasteDecryptor.decryptAes256GcmToUtf8(payloadB64, keyB64)
        assertEquals(plainJson, decrypted)
    }

    @Test(expected = java.io.IOException::class)
    fun pasteDecryptorRejectsCaptivePortalHtml() {
        val keyB64 = Base64.getEncoder().encodeToString(ByteArray(32))
        PasteDecryptor.decryptAes256GcmToUtf8("<!doctype html><html>Login</html>", keyB64)
    }

    @Test
    fun vpnServerDtoPreservesEndpointAndSniResolution() {
        val srv = VpnServerDto(
            id = "srv_1",
            profileName = "Test Node",
            serverHost = "node.internal.net",
            serverPort = 443,
            tlsMode = "tls",
            sniHost = "sni.edge.net",
            wsHostHeader = "ws.edge.net",
            httpProxyHost = "example.com",
            httpProxyPort = 8080
        )
        // Placeholder proxy host ignored; real server host/port preserved
        assertEquals("node.internal.net", srv.effectiveEndpointHost)
        assertEquals(443, srv.effectiveEndpointPort)
        assertEquals("sni.edge.net", srv.effectiveSniHost)
        assertTrue(srv.isTlsEnabled)

        val plainWs = srv.copy(tlsMode = "none", useSslSniTunnel = false)
        assertFalse(plainWs.isTlsEnabled)
    }
}
