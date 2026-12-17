# Upstream Android cores

The APK retains the full set of VPN engines. Xray, OpenVPN, URnetwork and Windscribe native
libraries are built or staged from pinned, verified upstream inputs during CI. Psiphon's AAR is
checked in after a verified namespace relocation so the two gomobile runtimes do not collide.
The SoftEther client is vendored as Kotlin source, with missing controller classes restored from
upstream. Native build outputs are generated for packaging and are not checked into the source tree.

## OpenVPN 3 JNI core

`libmlmopenvpn.so` uses the app-specific JNI bridge in `app/src/main/cpp/openvpn`. Its OpenVPN,
Mbed TLS (including the pinned framework submodule), Asio, LZ4 and fmt sources are locked by URL
and SHA-256 in `third_party/openvpn3/source-lock.json`. The Android workflows run
`scripts/build-openvpn.py` for arm64-v8a and armeabi-v7a; see `third_party/openvpn3/README.md`.
No desktop binary or unrelated OpenVPN library is substituted.

## URnetwork Android core

`liburnetwork.so` is the app's Go CLI wrapper around URnetwork's unmodified SDK. Its SDK and local
replacement repositories are checked out at pinned commits in both Android workflows, then
`scripts/build-urnetwork.py` cross-compiles for Android arm64 without cgo and verifies the
expected CLI/process contract before packaging. See `third_party/urnetwork-core/README.md`.

## Kittoku SoftEther client

The vendored SoftEther VPN client uses source from Kittoku's Minimum VPN Client. Its
controller, network observer and optional log writer are kept under
`app/src/main/java/kittoku/mvc/control/`; the AndroidX DocumentFile dependency supports the
log writer's Storage Access Framework output.

- Repository: <https://github.com/kittoku/Minimum-VPN-Client-for-SoftEther-VPN>
- Pinned upstream commit: `289fa2d4afb6ff4de8e597a175b75affd8fb8889`
- License: Apache-2.0 (see upstream `LICENSE`; SoftEther protocol attribution is in its
  `SOFTETHER_LICENSE`)

## Xray Android library

The app uses the `libv2ray` API from AndroidLibXrayLite v26.5.9, including the process-finder
hook implemented by `VlessXrayInjector.kt`. The Android APK workflow checks out the source at
commit `1314c9af79518a03300803019c8264c737bb3596`, builds its AAR with gomobile and the
Android NDK, and places it in `app/libs/libv2ray.aar` before Gradle runs. The upstream source
already includes its geoip/geosite data assets.

- Repository: <https://github.com/2dust/AndroidLibXrayLite>
- Release: <https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.5.9>
- Source commit: `1314c9af79518a03300803019c8264c737bb3596`
- License: LGPL-3.0 (see the upstream repository)

To build this dependency locally, check out that commit, install Go 1.26, JDK 17, Android
SDK/NDK 28.2.13676358, then run `gomobile init` and
`gomobile bind -v -androidapi 24 -trimpath -ldflags='-s -w -buildid=' ./` from the source
checkout. Copy its generated `libv2ray.aar` to `app/libs/` before building the app.

## Windscribe WSNet

Windscribe's native WSNet library implements the account API used by the Windscribe engine.
The workflow builds `wsnet.aar` from pinned upstream source commit
`aa297ca6a6d3238c236d42c165f7668ca897795d`, using its matching public vcpkg registry snapshot
`6e88a8e7aa1db0f0239f9b243c7667f2bbacf9a6`, then copies it to `app/libs/wsnet.aar` before
Gradle runs. The Android build script packages arm64-v8a, armeabi-v7a, x86 and x86_64.

- Repository: <https://github.com/Windscribe/wsnet>
- vcpkg registry: <https://github.com/Windscribe/ws-vcpkg-registry>
- License: GPL-2.0 (see the upstream repository)

The separate WStunnel proxy is not part of WSNet's AAR. CI extracts `libwg-go.so` from the
pinned official Windscribe Android v4.3 APK using `scripts/install-windscribe-wsproxy.py`,
which checks the APK/library digests, ELF ABI and the exact JNI symbols before renaming it to
`libwsproxy.so`. See `third_party/windscribe/PROXY.md` for provenance and hashes.

## Psiphon Android library 2.0.39

The APK consumes the relocated AAR at `app/libs/psiphontunnel-2.0.39-ns.aar`. Psiphon and
Xray are both gomobile builds: each normally bundles the same Java runtime classes (`go.Seq`,
`go.Universe`, `go.error`) and native library name (`libgojni.so`). Including both pristine
AARs causes duplicate classes and duplicate native-library paths. Picking one at packaging
time is not safe because the libraries contain different Go programs; the missing one would
fail when its core is used.

The included Psiphon AAR keeps both VPN engines available. Its gomobile runtime is relocated
from `go` to `pg`, and its native library is renamed from `libgojni.so` to `libpgjni.so`.
The Xray runtime remains unchanged. The transformation is performed by
`scripts/repackage-psiphon-aar.py` and verified against the packaged classes and native
symbols for all four ABIs.

The upstream artifact is published in Psiphon's Android Maven repository:

- Repository: <https://github.com/Psiphon-Labs/psiphon-tunnel-core-Android-library>
- Source path: `ca/psiphon/psiphontunnel/2.0.39/psiphontunnel-2.0.39.aar`
- Pinned source commit: `7ba832f9d693b69889e6c1582dac2d3e5b51e6ad`
- Upstream AAR SHA-256: `7bcbb09ed53ac44f858298253eeb77c1baf7fefd105a8d1ef4eee3a148dd7ac1`
- Relocated AAR SHA-256: `92abbb3e884decd194d5abd52cee4bb7d057264d5bd060af6b852cf5b20ee2a9`

To reproduce the bundled artifact, retrieve the upstream AAR from the pinned repository
commit and run:

```bash
python3 scripts/repackage-psiphon-aar.py /path/to/psiphontunnel-2.0.39.aar
```

The script writes a `-ns.aar` sibling. The upstream project is GPL-3.0; its source and
license are available at the pinned repository above. The relocation script is included in
this repository as the corresponding modification to the upstream artifact.
