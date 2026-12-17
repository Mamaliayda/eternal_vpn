package com.mlmvpn.scanner.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GithubReleaseAssetNameTest {
    @Test
    fun substitutesVersionedReleaseTagAndKeepsAbiSpecificAsset() {
        val source = StoreSource.GithubRelease(
            repo = "therealaleph/MasterHttpRelayVPN-RUST",
            assetFor = { abi -> when (abi) {
                "arm64-v8a" -> "mhrv-rs-android-arm64-v8a-{tag}.apk"
                "armeabi-v7a" -> "mhrv-rs-android-armeabi-v7a-{tag}.apk"
                else -> null
            } },
        )

        assertEquals(
            "mhrv-rs-android-arm64-v8a-v1.9.38.apk",
            source.assetName("arm64-v8a", "v1.9.38"),
        )
        assertEquals(
            "mhrv-rs-android-armeabi-v7a-v1.9.38.apk",
            source.assetName("armeabi-v7a", "v1.9.38"),
        )
        assertNull(source.assetName("x86_64", "v1.9.38"))
    }
}
