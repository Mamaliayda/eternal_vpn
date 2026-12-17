package com.mlmvpn.scanner.store

/**
 * Pinned contract for the upstream MasterHttpRelayVPN-RUST Android package.
 *
 * Its GitHub releases contain per-ABI APKs; APK is used only as a ZIP container. The APK-level
 * digest is verified before extracting the exact ABI's core and tun2proxy libraries. The release
 * tag is used in asset names because upstream versions each APK asset.
 */
internal object MhrvStoreSource {
    const val REPO = "therealaleph/MasterHttpRelayVPN-RUST"
    const val CORE = "libmhrv_rs.so"
    const val TUN2PROXY = "libtun2proxy.so"

    fun source() = StoreSource.GithubRelease(
        repo = REPO,
        assetFor = { abi -> when (abi) {
            "arm64-v8a" -> "mhrv-rs-android-arm64-v8a-{tag}.apk"
            "armeabi-v7a" -> "mhrv-rs-android-armeabi-v7a-{tag}.apk"
            else -> null
        } },
        format = "zip",
        extract = mapOf(
            "lib/arm64-v8a/$CORE" to CORE,
            "lib/arm64-v8a/$TUN2PROXY" to TUN2PROXY,
            "lib/armeabi-v7a/$CORE" to CORE,
            "lib/armeabi-v7a/$TUN2PROXY" to TUN2PROXY,
        ),
    )

    fun engine() = EngineSpec(
        libs = listOf(CORE, TUN2PROXY), mode = EngineSpec.Mode.JNI,
        requires = listOf(
            "Java_com_therealaleph_mhrv_Native_startProxy",
            "Java_com_therealaleph_mhrv_Native_setDataDir",
            "tun2proxy_run_with_cli_args",
        ),
        requiresByLib = mapOf(
            TUN2PROXY to listOf("Java_com_github_shadowsocks_bg_Tun2proxy_stop"),
        ),
    )
}
