package com.mlmvpn.scanner.engines.nova

import org.junit.Assert.assertEquals
import org.junit.Test

/** Guards the Store entry against a stale upstream file path. */
class NovaPanelSourceTest {
    @Test
    fun storeTracksTheDeployableFileAtTheUpstreamRepositoryRoot() {
        // IRNova/Nova-Proxy publishes `_worker.js`; `worker.js` returns no blob and silently
        // leaves the Store unable to discover or install current Nova updates.
        assertEquals("_worker.js", NovaPanel.PATH)
    }

    @Test
    fun fetchedSourceMustStillBeRecognizableAsNova() {
        assertEquals(true, NovaPanel.looksLikeNova("IRNova/NovaWorker install/set install.json"))
        assertEquals(false, NovaPanel.looksLikeNova("IRNova /install/set admin/sub-content"))
        assertEquals(false, NovaPanel.looksLikeNova("unrelated worker source"))
    }
}
