# Worktree change classification

- Branch: `arena/66c2c056-eternal-vpn`
- Base checkout originally reported by Arena: `b6c1583fc52031740b0ac5fa5d52e081d9701fd5`.
- Scanner-only commit: `4322287` (`feat(scanner): add quality funnel and evidence stages`).
- Scanner commit: `4322287`; the non-scanner work below was then preserved in a distinct follow-up commit, `ee670c1` (`chore(app): apply Soft Dusk refresh and standalone cleanup`). It was integrated with the published branch history by merge commit `b31fa5f`; scanner compile fixes followed in `2490d44` and `c08dcf3`.
- Provenance note: the working tree originally started from base `b6c1583`, while the remote branch already contained published scanner/CI work. The broad Dusk/rebrand edits were present locally but did not carry author/source commit metadata. Git cannot establish who introduced them or their original task; the classifications below are content-based. `CHANGELOG.md` and `BUILD_STATUS.md` describe an app-wide Soft Dusk/rebrand effort and earlier CI milestones; the base build references a `chat` module that was absent from the checkout.

## Group A — scanner task (committed separately)

Commit `4322287` contains scanner evidence/range/quality implementation, tests, scanner UI, the report, device checks, and debug/release workflows. A few inseparable Dusk theme/snackbar hunks in `ScannerTab.kt` were included with the scanner UI. Exact paths:

- `.github/workflows/android-apk.yml`
- `.github/workflows/build.yml`
- `CHANGELOG.md`
- `CLEAN_IP_SCANNER_REPORT.md`
- `DEVICE_CHECKLIST.md`
- `app/src/main/java/com/mlmvpn/scanner/data/CfFamily.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/CloudflareRangeSource.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/CloudflareScanner.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/GroupManager.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/IpEvidence.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/ScanScout.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/ScannerManager.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/ScannerQuality.kt`
- `app/src/main/java/com/mlmvpn/scanner/engines/arena/ArenaCleanIp.kt`
- `app/src/main/java/com/mlmvpn/scanner/engines/arena/ArenaEngine.kt`
- `app/src/main/java/com/mlmvpn/scanner/engines/github/GtCleanIp.kt`
- `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt`
- `app/src/main/java/com/mlmvpn/scanner/utils/IpAddress.kt`
- `app/src/main/res/values-fa/strings.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/test/java/com/mlmvpn/scanner/data/IpEvidenceAndRangesTest.kt`
- `app/src/test/java/com/mlmvpn/scanner/data/ScannerQualityTest.kt`

## Group B — separately committed non-scanner work (349 original status entries + this audit file)

These changes are not part of the clean-IP scanner request. They were found already present in the worktree; no user/author provenance is available from Git. The work is recognizable as an app-wide Soft Dusk visual/rebrand pass, supporting feedback/build changes, and removal of chat/update/crash-upload integrations. It is preserved in commit `ee670c1`, separate from scanner commit `4322287`. Some paths (notably `ScannerTab.kt`, strings resources, changelog, and device checklist) are shared with the scanner work; this commit contains the remaining Dusk/layout/branding or app-wide checklist hunks, not the scanner quality feature hunks. No files were discarded. The working tree was clean after the commit.

### App-wide rebrand, Dusk feedback, privacy/update cleanup, or subsystem integration. (39 files)

- ` M` `app/src/main/java/com/mlmvpn/scanner/CrashReporter.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/MainActivity.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/MlmApp.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/MyVpnService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/VpnTileService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/backup/BackupNames.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/backup/BackupStage.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/backup/MainItems.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/crash/CrashText.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/data/CloudAdvice.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/data/CloudVerifyDiag.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/data/IpScanService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/lan/LanDoctor.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/lan/LanNotification.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/lan/LanSetupServer.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/mitm/MitmCertManager.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/openvpn/OpenVpnService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/quick/MlmPoolClient.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/store/StoreCatalog.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/store/StoreChannel.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/store/StoreManager.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/store/StoreModels.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/AppLocaleManager.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/BackgroundGuard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/Donate.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/SafeClip.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/SecretRedactor.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/utils/VpnConfig.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetActionActivity.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetConnect.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetConnectService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetOpen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetPaint.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetPainter.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/WidgetUpdater.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/studio/StudioConfigureActivity.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/studio/StudioModel.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/studio/StudioPainter.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/widget/studio/StudioWidgets.kt`

### App-wide rebrand, Dusk feedback/theme integration, or non-scanner subsystem UI/behavior. (26 files)

- ` M` `app/src/main/java/com/mlmvpn/core/aether/AetherScanService.kt`
- ` M` `app/src/main/java/com/mlmvpn/core/geph/GephAccount.kt`
- ` M` `app/src/main/java/com/mlmvpn/core/geph/GephExits.kt`
- ` M` `app/src/main/java/com/mlmvpn/core/tunnel/PsiphonCleanIps.kt`
- ` M` `app/src/main/java/com/mlmvpn/core/tunnel/TunnelVpnService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/arena/ArenaStudio.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/cfdoctor/CfDoctorReport.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/cfdoctor/DoctorEngine.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/edg/EdgSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/game/booster/session/GameBoostService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/github/GtEngine.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/github/GtGithub.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmApiManager.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmDeployer.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmUsersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmXhttp.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/nahan/NahanSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/proton/ProtonApi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/scout/ScoutAdapter.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/scout/ScoutService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/scout/adapters/GephAdapter.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/scout/adapters/XrayAdapters.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/tgproxy/TgBridgeService.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/tgproxy/TgCleanIp.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/engines/wireguard/WireguardScanService.kt`

### Build/UI milestone notes, outstanding work checklist, and release-signing guidance. (4 files)

- `??` `BUILD_STATUS.md`
- `??` `FIXES_PENDING.md`
- `??` `RELEASE_SIGNING.md`
- `??` `SCREENS_CHECKLIST.md`

### Build/release configuration and standalone checkout adaptation; Android workflows/wrapper support the app build. (7 files)

- ` M` `.gitignore`
- ` M` `app/build.gradle`
- ` M` `app/src/main/AndroidManifest.xml`
- ` M` `build.gradle`
- ` M` `gradle.properties`
- `??` `gradlew`
- ` M` `settings.gradle`

### Font/license resources for the app-wide typography pass. (1 files)

- `??` `app/src/main/assets/licenses/OFL-Vazirmatn.txt`

### Mixed-path remainder: scanner changes are in commit A; remaining lines are app-wide design/branding/checklist work. (5 files)

- ` M` `CHANGELOG.md`
- ` M` `DEVICE_CHECKLIST.md`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt`
- ` M` `app/src/main/res/values-fa/strings.xml`
- ` M` `app/src/main/res/values/strings.xml`

### Native library packaging / dependency documentation and helper tooling. (3 files)

- `??` `app/libs/psiphontunnel-2.0.39-ns.aar`
- `??` `scripts/repackage-psiphon-aar.py`
- ` M` `third_party/README.md`

### Removal of Gereh/chat, automatic update, or remote crash-upload integrations (unrelated to scanner). (9 files)

- ` D` `app/src/main/java/com/mlmvpn/scanner/chat/GerehWipeRunner.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/chat/MlmChat.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/crash/CrashClient.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/crash/CrashUploadJob.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/data/GerehAppLinks.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/data/GerehCloudLink.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/data/GerehConfigLink.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/update/UpdateChecker.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/widget/GerehWidget.kt`

### Soft Dusk UI audit, test, and generated audit reports. (4 files)

- `??` `tools/test_ui_audit.py`
- `??` `tools/ui_audit.py`
- `??` `tools/ui_audit_report.json`
- `??` `tools/ui_audit_report.md`

### Soft Dusk screen, navigation, dialogs, feedback, widgets, settings, or typography migration. (183 files)

- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/AboutScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/AddNodeModal.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/AddNodeScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/AppScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/BaseConfigPicker.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/BpbSettingsModal.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/ChangelogData.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/CloudScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/CloudTab.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/CloudTroubleshootScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/CombineCoach.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/FixedIpScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/FreeConfigWizard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/ui/GerehImportActivity.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/HelpCenterScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/NodesScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/NodesTab.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/NodesWidgets.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/OpenVpnScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/QuickConnectTab.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/QuickServersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/RouteChips.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/SafeWebView.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/ScanGuardHost.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/SplashScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/SubscriptionUsageCard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateCountryScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateInfoScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateServersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateSweepStrip.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateTab.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/VpnGateWidgets.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/WireguardGuard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/WireguardTab.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/amnezia/AmneziaScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/amnezia/AmzParts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/amnezia/AmzServersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/arena/ArenaEntry.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/arena/ArenaRace.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/arena/ArenaScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/arena/ArenaTeams.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/backup/BackupScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cfwarp/CfWarpUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cfwarp/Ipv4ExitUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cfwarp/Nat64ExitUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/CfMethodCard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/CloudReceivedModule.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/CloudUsageModule.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/GatewayRows.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/GatewaySettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/cloud/PanelRows.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioAccountDetailScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioAccountsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioAnalyticsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioAuditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioBulkActionScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioBulkAddScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioBulkUsersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioCentralAccountScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioCentralBulkUsersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioCentralNewUserScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioCentralUserScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioConfigBuilderScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioConfigsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioDashboardScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioExitsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioLocationsEditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioMoreScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioMultiLocationScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioNewUserScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioNodeEditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioNodeGroupEditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioNodeGroupsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioNodesScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioPlanEditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioPlansScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioTemplateEditScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioTemplatesScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioUserDetailScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/StudioUsersScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/design/StudioDesign.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/LocationPicker.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/PortPicker.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/StudioCreateParts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/StudioKit.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/StudioShare.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/parts/VolumeField.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/configstudio/wizard/StudioSetupWizard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/doctor/CfDoctorScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/doctor/CloudDoctorScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/EmergencyKit.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/EmergencyLevel2Screen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/EmergencyLevel3Screen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/GstScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/GstSetupWizard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/emergency/SniConfigPages.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/fenix/FenixScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/flux/FluxScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/game/GameBoostScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/geph/GephAccountScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/geph/GephExitScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/geph/GephInfoScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/geph/GephSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/geph/GephUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/github/GithubTunnelScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/AppIcon.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/BuiltInProfilesScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/DriftingLights.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/ui/home/GerehTileMenu.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/Glass.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/GlassDock.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeConnectionWidget.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeDestinations.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeDrag.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeFolders.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeLayoutStore.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/HomeSearch.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/ModalHost.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/TvFocus.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/home/Wallpapers.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/lan/LanDiagram.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/lan/LanGuideScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/lan/LanScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/lantern/LanternUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/mae/MaeAppIcon.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/mae/MaeCloudGate.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/mae/MaePages.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/mae/MaeScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/mitm/MitmSetupCard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvImportActivity.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvSourcesPage.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/outline/OutlineParts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/outline/OutlineScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/outline/OutlineServersPage.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/proton/ProtonScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/sanction/AntiSanctionScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutParts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/CloudResourcesScreens.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/GeminiExitRow.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/IosAlerts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/IosRefresh.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/IosSettings.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/NetworkSettingPages.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/SettingsIndex.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/SettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/SmartIranPage.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/ui/settings/SoftwareUpdateScreen.kt`
- ` D` `app/src/main/java/com/mlmvpn/scanner/ui/settings/UpdateCheckScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/UsageScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/VpnSettingsScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/settings/WarpIdRelayRow.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/spider/SpiderConfigs.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/spider/SpiderScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/store/StoreScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/sublink/SubLinkDetailScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/sublink/SubLinkFormScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/sublink/SubLinkScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tgproxy/TgDomainPage.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tgproxy/TgProxyScreen.kt`
- `??` `app/src/main/java/com/mlmvpn/scanner/ui/theme/DuskFeedback.kt`
- `??` `app/src/main/java/com/mlmvpn/scanner/ui/theme/DuskLogo.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/theme/IosButtons.kt`
- `??` `app/src/main/java/com/mlmvpn/scanner/ui/theme/SoftDusk.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/theme/Theme.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/theme/Type.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/LadderHandOverCard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/PsiphonPages.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/RegionPickerScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/TorBridgesScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/TransportAdvancedScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/TransportScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/TunnelLogScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/tunnel/WarpIdentityCard.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/urnetwork/UrnetworkUi.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/widgetstudio/StudioParts.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/widgetstudio/WidgetStudioScreen.kt`
- ` M` `app/src/main/java/com/mlmvpn/scanner/ui/windscribe/WindscribeScreen.kt`

### Soft Dusk/rebrand assets, palettes, localization, launcher, widget previews, or removal of Gereh resources. (64 files)

- ` M` `app/src/main/res/drawable/badge_active_bg.xml`
- ` M` `app/src/main/res/drawable/bottom_nav_icon_tint.xml`
- ` M` `app/src/main/res/drawable/chip_bg_blue.xml`
- ` M` `app/src/main/res/drawable/chip_bg_green.xml`
- ` M` `app/src/main/res/drawable/dialog_bg.xml`
- ` D` `app/src/main/res/drawable/gereh_logo.xml`
- ` M` `app/src/main/res/drawable/ic_app_telegram.xml`
- ` M` `app/src/main/res/drawable/ic_app_warp.xml`
- ` M` `app/src/main/res/drawable/ic_app_wireguard.xml`
- ` M` `app/src/main/res/drawable/ic_baseline_close_24.xml`
- ` M` `app/src/main/res/drawable/ic_cloudflare_round.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_bars.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_book.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_layers.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_pad.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_pin.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_radar.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_shield_check.xml`
- ` M` `app/src/main/res/drawable/ic_glyph_swap.xml`
- ` M` `app/src/main/res/drawable/ic_launcher_background.xml`
- `??` `app/src/main/res/drawable/ic_launcher_monochrome.xml`
- ` M` `app/src/main/res/drawable/ic_notification.xml`
- ` M` `app/src/main/res/drawable/nav_drawer_item_bg.xml`
- ` M` `app/src/main/res/drawable/node_icon_bg.xml`
- ` M` `app/src/main/res/drawable/widget_glyph_rocket.xml`
- ` M` `app/src/main/res/drawable/widget_glyph_vpn_lock.xml`
- ` M` `app/src/main/res/drawable/widget_preview_antisanction.xml`
- ` M` `app/src/main/res/drawable/widget_preview_emergency_3.xml`
- ` M` `app/src/main/res/drawable/widget_preview_fronting.xml`
- ` M` `app/src/main/res/drawable/widget_preview_quick.xml`
- ` M` `app/src/main/res/drawable/widget_preview_studio_large.xml`
- ` M` `app/src/main/res/drawable/widget_preview_studio_medium.xml`
- ` M` `app/src/main/res/drawable/widget_preview_studio_small.xml`
- ` M` `app/src/main/res/drawable/widget_preview_warp_on_warp.xml`
- `??` `app/src/main/res/font/softdusk_vazirmatn_bold.ttf`
- `??` `app/src/main/res/font/softdusk_vazirmatn_medium.ttf`
- `??` `app/src/main/res/font/softdusk_vazirmatn_regular.ttf`
- `??` `app/src/main/res/font/softdusk_vazirmatn_semibold.ttf`
- ` M` `app/src/main/res/layout/dialog_edit_node.xml`
- ` M` `app/src/main/res/layout/dialog_share_node.xml`
- ` M` `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- ` M` `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- ` M` `app/src/main/res/mipmap-hdpi/ic_launcher.webp`
- ` M` `app/src/main/res/mipmap-hdpi/ic_launcher_foreground.webp`
- ` M` `app/src/main/res/mipmap-hdpi/ic_launcher_round.webp`
- ` M` `app/src/main/res/mipmap-mdpi/ic_launcher.webp`
- ` M` `app/src/main/res/mipmap-mdpi/ic_launcher_foreground.webp`
- ` M` `app/src/main/res/mipmap-mdpi/ic_launcher_round.webp`
- ` M` `app/src/main/res/mipmap-xhdpi/ic_launcher.webp`
- ` M` `app/src/main/res/mipmap-xhdpi/ic_launcher_foreground.webp`
- ` M` `app/src/main/res/mipmap-xhdpi/ic_launcher_round.webp`
- ` M` `app/src/main/res/mipmap-xxhdpi/ic_launcher.webp`
- ` M` `app/src/main/res/mipmap-xxhdpi/ic_launcher_foreground.webp`
- ` M` `app/src/main/res/mipmap-xxhdpi/ic_launcher_round.webp`
- `??` `app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp`
- `??` `app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.webp`
- `??` `app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp`
- ` M` `app/src/main/res/values-ru/strings.xml`
- ` M` `app/src/main/res/values-zh/strings.xml`
- ` M` `app/src/main/res/values/colors.xml`
- `??` `app/src/main/res/values/dimens.xml`
- ` M` `app/src/main/res/values/themes.xml`
- ` M` `app/src/main/res/xml/file_paths.xml`
- ` D` `app/src/main/res/xml/widget_gereh.xml`

### SoftEther optional log-writer/controller additions. (4 files)

- `??` `app/src/main/java/kittoku/mvc/control/Controller.kt`
- `??` `app/src/main/java/kittoku/mvc/control/LogWriter.kt`
- `??` `app/src/main/java/kittoku/mvc/control/NetworkObserver.kt`
- ` M` `app/src/main/java/kittoku/mvc/service/SoftEtherVpnService.kt`

### Audit file

- `WORKTREE_CLASSIFICATION.md` — path-by-path inventory of all original non-scanner status entries and the scanner commit paths; included in `ee670c1` so the classification remains available.
