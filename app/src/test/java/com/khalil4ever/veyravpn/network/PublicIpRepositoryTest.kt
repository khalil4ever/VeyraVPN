package com.khalil4ever.veyravpn.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicIpRepositoryTest {

    @Test
    fun parseCloudflareTraceExtractsIpv4AndCountry() {
        val sample = """
            fl=21f104
            h=1.1.1.1
            ip=185.220.101.4
            ts=1766191000.123
            visit_scheme=https
            loc=FR
        """.trimIndent()

        val parsed = PublicIpRepository.parseCloudflareTrace(sample)
        assertEquals("185.220.101.4" to "FR", parsed)
    }

    @Test
    fun parseCloudflareTraceExtractsIpv6() {
        val sample = "ip=2001:4860:4860::8888\nloc=US\n"
        val parsed = PublicIpRepository.parseCloudflareTrace(sample)
        assertEquals("2001:4860:4860::8888" to "US", parsed)
    }

    @Test
    fun rejectsInvalidOrHtmlPayloads() {
        assertFalse(PublicIpRepository.isValidPublicIpString("<html>Error</html>"))
        assertFalse(PublicIpRepository.isValidPublicIpString("999.1.1.1"))
        assertFalse(PublicIpRepository.isValidPublicIpString(""))
        assertTrue(PublicIpRepository.isValidPublicIpString("102.148.22.14"))
        assertNull(PublicIpRepository.parseCloudflareTrace("<!doctype html><html>Portal</html>"))
    }
}
