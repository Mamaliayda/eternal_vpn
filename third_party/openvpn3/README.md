# Embedded OpenVPN

The pristine source archives are pinned by URL and SHA-256 in `source-lock.json`.
OpenVPN is used under its MPL-2.0 option; upstream license notices remain with each
source tree. Mbed TLS is built statically under Apache-2.0, Asio under BSL-1.0,
the LZ4 library under BSD-2-Clause and fmt under MIT. The app's JNI integration is
in `app/src/main/cpp/openvpn`, outside the upstream source tree.

## Build

Install Android NDK r28 (CI pins `28.2.13676358`) and CMake, then run from the
repository root:

```bash
python3 scripts/build-openvpn.py
```

The script reads `source-lock.json`, downloads source archives only from
`codeload.github.com`, verifies each SHA-256 before extraction, and places the
Mbed TLS framework archive at the submodule path expected by CMake. It builds
`libmlmopenvpn.so` for `arm64-v8a` and `armeabi-v7a` with Android API 24 and 16 KiB
ELF segment alignment. Before installation, it checks each ELF's ABI and the
`OpenVpnNative` JNI markers. Outputs are staged and atomically placed in
`app/src/main/jniLibs/<abi>/`; generated libraries are build artifacts and should
not be committed.

Use `--prepare-only` to download and verify the pinned source closure without
compiling or producing an APK. The Android CI workflows run the full native build
before Gradle packaging. A successful native compile is not a substitute for
device testing of connection, DNS/IPv6, cancellation and handoff behavior.

Keep native API version 1 backward compatible when changing the JNI bridge, or
coordinate any incompatible API change with the app version that consumes it.
