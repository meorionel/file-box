package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test

class PeerIdentityTest {
    private val id = "01234567-89ab-4cde-8fab-0123456789ab"

    @Test fun advertisedIdentitySurvivesRenamingAndNsdCollision() {
        assertEquals("device:$id", peerIdentity("Different name", id.uppercase()))
        assertEquals("device:$id", peerIdentity("Filebox-Phone-$id (2)"))
        assertEquals("device:$id", peerIdentity("Filebox-Web-Computer-$id"))
    }

    @Test fun doesNotMergeSameModelOrTrustMalformedIdentity() {
        assertEquals("service:Filebox-Phone", peerIdentity("Filebox-Phone", "../../bad"))
        assertNotEquals(peerIdentity("Filebox-Phone-$id"), peerIdentity("Filebox-Phone-01234567-89ab-4cde-8fab-0123456789ac"))
        assertEquals("device:$id", peerIdentity("Filebox-Phone-$id", "invalid"))
    }
}
