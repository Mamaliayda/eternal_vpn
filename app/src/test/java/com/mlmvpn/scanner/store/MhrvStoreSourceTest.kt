package com.mlmvpn.scanner.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MhrvStoreSourceTest {
    @Rule @JvmField val temporaryFolder = TemporaryFolder()

    @Test
    fun selectsVersionedUpstreamApkByDeviceAbi() {
        val source = MhrvStoreSource.source()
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

    @Test
    fun packageExtractsBothLibrariesForEachSupportedAbi() {
        val source = MhrvStoreSource.source()
        assertEquals(setOf(MhrvStoreSource.CORE, MhrvStoreSource.TUN2PROXY), source.extract.values.toSet())
        for (abi in listOf("arm64-v8a", "armeabi-v7a")) {
            assertTrue("$abi core missing", "lib/$abi/${MhrvStoreSource.CORE}" in source.extract)
            assertTrue("$abi tun2proxy missing", "lib/$abi/${MhrvStoreSource.TUN2PROXY}" in source.extract)
        }
    }

    @Test
    fun apkZipExtractionFindsTheTwoFilesForEitherSupportedAbi() {
        val source = MhrvStoreSource.source()
        for (abi in listOf("arm64-v8a", "armeabi-v7a")) {
            val apk = temporaryFolder.newFile("$abi.apk")
            ZipOutputStream(FileOutputStream(apk)).use { zip ->
                for (lib in listOf(MhrvStoreSource.CORE, MhrvStoreSource.TUN2PROXY)) {
                    zip.putNextEntry(ZipEntry("lib/$abi/$lib"))
                    zip.write("fixture:$abi:$lib".toByteArray())
                    zip.closeEntry()
                }
            }

            val extracted = StoreNet.extract(apk, "zip", source.extract, temporaryFolder.newFolder(abi))
            assertEquals(setOf(MhrvStoreSource.CORE, MhrvStoreSource.TUN2PROXY), extracted.keys)
            for (lib in listOf(MhrvStoreSource.CORE, MhrvStoreSource.TUN2PROXY)) {
                assertEquals("fixture:$abi:$lib", File(extracted.getValue(lib).path).readText())
            }
        }
    }

    @Test
    fun keepsUpstreamJniContractChecksForBothLibraries() {
        val engine = MhrvStoreSource.engine()
        assertEquals(listOf(MhrvStoreSource.CORE, MhrvStoreSource.TUN2PROXY), engine.libs)
        assertTrue("Java_com_therealaleph_mhrv_Native_startProxy" in engine.requires)
        assertTrue("tun2proxy_run_with_cli_args" in engine.requires)
        assertTrue(
            "Java_com_github_shadowsocks_bg_Tun2proxy_stop" in
                engine.requiresByLib.getValue(MhrvStoreSource.TUN2PROXY),
        )
    }
}
