package com.mobilebot.security

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class TrafficRadarZeroLeakTest {

    @BeforeEach
    fun setUp() {
        NetworkSafetyGuard.resetRadarForTesting()
    }

    @AfterEach
    fun tearDown() {
        NetworkSafetyGuard.resetRadarForTesting()
    }

    @Test
    fun `Cerrojo Offline Total blocks all external URLs while keeping Radar log accurate`() {
        assertFalse(NetworkSafetyGuard.isZeroOutboundLocked())
        assertTrue(NetworkSafetyGuard.validateUrl("https://es.wikipedia.org/wiki/Kotlin").isSuccess)

        NetworkSafetyGuard.setZeroOutboundLock(true)
        assertTrue(NetworkSafetyGuard.isZeroOutboundLocked())

        val blocked = NetworkSafetyGuard.validateUrl("https://es.wikipedia.org/wiki/Stellar")
        assertTrue(blocked.isFailure)
        assertTrue(blocked.exceptionOrNull()?.message.orEmpty().contains("Cerrojo Offline Total", ignoreCase = true))

        val snap = NetworkSafetyGuard.trafficSnapshot()
        val wiki = snap.firstOrNull { it.host == "es.wikipedia.org" }
        assertTrue(wiki != null)
        assertEquals(1, wiki!!.allowedCount)
        assertEquals(1, wiki.blockedCount)
        assertEquals("Web Sandbox", wiki.category)

        val proof = NetworkSafetyGuard.exportPrivacyProofReport()
        assertTrue(proof.contains("Cerrojo Offline Total: ACTIVO"))
        assertTrue(proof.contains("es.wikipedia.org"))
    }

    @Test
    fun `User host blacklist blocks specific domains without affecting other domains`() {
        NetworkSafetyGuard.blockHost("tracker.example.com")
        val blocked = NetworkSafetyGuard.validateUrl("https://tracker.example.com/pixel")
        assertTrue(blocked.isFailure)

        val allowed = NetworkSafetyGuard.validateUrl("https://horizon-testnet.stellar.org/")
        assertTrue(allowed.isSuccess)

        val snap = NetworkSafetyGuard.trafficSnapshot()
        val trackerRec = snap.first { it.host == "tracker.example.com" }
        assertTrue(trackerRec.userBlocked)
        assertEquals(1, trackerRec.blockedCount)

        val stellarRec = snap.first { it.host == "horizon-testnet.stellar.org" }
        assertEquals("Stellar / Blockchain", stellarRec.category)
        assertEquals(1, stellarRec.allowedCount)

        NetworkSafetyGuard.unblockHost("tracker.example.com")
        assertTrue(NetworkSafetyGuard.validateUrl("https://tracker.example.com/ok").isSuccess)
    }
}
