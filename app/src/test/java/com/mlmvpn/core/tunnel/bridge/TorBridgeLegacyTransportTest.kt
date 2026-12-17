package com.mlmvpn.core.tunnel.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBridgeLegacyTransportTest {
    @Test fun legacyAndVanillaTransportsUseCustomLinesWithoutBundledBridgeLists() {
        assertTrue(BridgeTransport.OBFS2.customWhenBuiltinSelected)
        assertTrue(BridgeTransport.OBFS3.customWhenBuiltinSelected)
        assertTrue(BridgeTransport.SCRAMBLESUIT.customWhenBuiltinSelected)
        assertTrue(BridgeTransport.VANILLA.customWhenBuiltinSelected)
        assertTrue(!BridgeTransport.OBFS4.customWhenBuiltinSelected)
    }

    @Test fun parsesManualOnlyObfs2AndObfs3BridgeLines() {
        val obfs2 = (BridgeLines.parse("obfs2 198.51.100.10:443") as BridgeParse.Ok).bridge
        assertEquals(BridgeTransport.OBFS2, obfs2.transport)
        assertNull(obfs2.fingerprint)

        val obfs3 = (BridgeLines.parse("Bridge obfs3 198.51.100.11:8443") as BridgeParse.Ok).bridge
        assertEquals(BridgeTransport.OBFS3, obfs3.transport)
        assertEquals("198.51.100.11", obfs3.host)
    }

    @Test fun scramblesuitRequiresTheManagedTransportTwentyBytePassword() {
        val missing = BridgeLines.parse("scramblesuit 198.51.100.12:443") as BridgeParse.Bad
        assertEquals(BridgeLineError.MISSING_PASSWORD, missing.error)

        val invalid = BridgeLines.parse("scramblesuit 198.51.100.12:443 password=abc") as BridgeParse.Bad
        assertEquals(BridgeLineError.BAD_PASSWORD, invalid.error)

        val valid = (BridgeLines.parse("scramblesuit 198.51.100.12:443 password=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA") as BridgeParse.Ok).bridge
        assertEquals(BridgeTransport.SCRAMBLESUIT, valid.transport)
        assertTrue(valid.line.contains("password=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
    }

    @Test fun scrambleSuitSecretsHaveDistinctBridgeIds() {
        val a = (BridgeLines.parse("scramblesuit 198.51.100.12:443 password=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA") as BridgeParse.Ok).bridge
        val b = (BridgeLines.parse("scramblesuit 198.51.100.12:443 password=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB") as BridgeParse.Ok).bridge
        assertNotEquals(a.id, b.id)
    }
}
