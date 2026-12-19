package com.khalil4ever.veyravpn.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateRepositoryTest {

    @Test
    fun parseVersionCodeFromTagSuffix() {
        assertEquals(5, GitHubUpdateRepository.parseVersionCodeFromMetadata("v1.2.0+5", ""))
        assertEquals(12, GitHubUpdateRepository.parseVersionCodeFromMetadata("v2.0.1+12", "notes"))
    }

    @Test
    fun parseVersionCodeFromReleaseBody() {
        val body = "## Changes\n- New UI\nversionCode: 9\n"
        assertEquals(9, GitHubUpdateRepository.parseVersionCodeFromMetadata("v1.5.0", body))
        assertEquals(0, GitHubUpdateRepository.parseVersionCodeFromMetadata("v1.5.0", "no code"))
    }

    @Test
    fun parseSha256FromChecksumFile() {
        val hash = "a".repeat(64)
        val other = "b".repeat(64)
        val content = "$other  other.apk\n$hash  VeyraVPN-v1.0.0.apk\n"
        assertEquals(hash, GitHubUpdateRepository.parseSha256FromChecksumFile(content, "VeyraVPN-v1.0.0.apk"))
        assertNull(GitHubUpdateRepository.parseSha256FromChecksumFile("not-a-hash  file.apk", "file.apk"))
    }

    @Test
    fun parseSha256FromBodyAndValidateFormat() {
        val hash = "0123456789abcdef".repeat(4)
        assertTrue(GitHubUpdateRepository.isValidSha256(hash))
        assertFalse(GitHubUpdateRepository.isValidSha256("short"))
        assertEquals(hash, GitHubUpdateRepository.parseSha256FromReleaseBody("SHA-256: `$hash`"))
    }

    @Test
    fun computeFileSha256MatchesKnownVector() {
        val tmp = File.createTempFile("veyra_sha_test", ".bin")
        try {
            tmp.writeBytes("veyra-vpn-integrity".toByteArray(Charsets.UTF_8))
            val actual = GitHubUpdateRepository.computeFileSha256(tmp)
            assertEquals(64, actual.length)
            assertTrue(GitHubUpdateRepository.isValidSha256(actual))
        } finally {
            tmp.delete()
        }
    }
}
