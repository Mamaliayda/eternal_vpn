# Checked-row UI source audit

- Actionable checklist: 1160/1166 complete
- N/A rows excluded: 40
- Device checks pending: 6
- Checked rows scanned: 1160
- Rows with source references: 1159
- Unique files scanned: 222
- Unresolved findings: 0
- Material component defaults reviewed under the root Soft Dusk ColorScheme: 38
- Explicitly documented platform/background Toast deferrals: 0

| Category | Unresolved hits |
|---|---:|

| File:line | Category | Finding | Checked rows |
|---|---|---|---|
| `app/src/main/java/com/mlmvpn/scanner/engines/edg/EdgSettingsScreen.kt:114` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 67, 1447 |
| `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmSettingsScreen.kt:52` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 68, 1449 |
| `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmSettingsScreen.kt:125` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 68, 1449 |
| `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmSettingsScreen.kt:130` | `material_default_colors_review` | `Button( // dusk-ok: primary or outlined action intentionally inherits Soft Dusk Material action roles` | 68, 1449 |
| `app/src/main/java/com/mlmvpn/scanner/engines/mlm/MlmUsersScreen.kt:85` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 69, 70, 428, 429, 430, 1295, 1450 |
| `app/src/main/java/com/mlmvpn/scanner/engines/nahan/NahanSettingsScreen.kt:105` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 71, 72, 431, 432, 433, 1296, 1451 |
| `app/src/main/java/com/mlmvpn/scanner/ui/BpbSettingsModal.kt:72` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 90, 450, 451 |
| `app/src/main/java/com/mlmvpn/scanner/ui/CloudTab.kt:2066` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 100, 466, 467, 468, 1299, 1401, 1456 |
| `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt:825` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 119, 120, 121, 488, 489, 490, 491, 492, 493, 494, 495, 1301, 1459 |
| `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt:875` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 119, 120, 121, 488, 489, 490, 491, 492, 493, 494, 495, 1301, 1459 |
| `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt:944` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 119, 120, 121, 488, 489, 490, 491, 492, 493, 494, 495, 1301, 1459 |
| `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt:1213` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 119, 120, 121, 488, 489, 490, 491, 492, 493, 494, 495, 1301, 1459 |
| `app/src/main/java/com/mlmvpn/scanner/ui/GameTab.kt:1293` | `material_default_colors_review` | `Surface( // dusk-ok: root MlmVpnTheme supplies Soft Dusk surface roles; this surface intentionally inherits them` | 119, 120, 121, 488, 489, 490, 491, 492, 493, 494, 495, 1301, 1459 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:1118` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:1923` | `material_default_colors_review` | `is ScanPreflight.Verdict.OwnVpn -> TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:1933` | `material_default_colors_review` | `is ScanPreflight.Verdict.ForeignVpn -> TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:1942` | `material_default_colors_review` | `else -> TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:2044` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent dialog dismiss action; child label explicitly uses DuskTheme.muted` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:2076` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent dialog dismiss action; child label explicitly uses DuskTheme.muted` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:2112` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent dialog dismiss action; child label explicitly uses DuskTheme.muted` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt:2149` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 156, 551, 552, 553, 554, 555, 1304, 1463 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:882` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:969` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:978` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:993` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:1024` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:1033` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/aether/AetherScreen.kt:1048` | `material_default_colors_review` | `Switch( // dusk-ok: checked and unchecked states intentionally use the Soft Dusk Material semantic roles` | 185, 186, 602, 603, 604, 605, 606, 607, 608, 609, 610, 611, 612, 613, 614, 615, 616, 617, 618, 619, 620, 621, 622, 623, 624, 625, 626, 627, 628, 1306, 1464 |
| `app/src/main/java/com/mlmvpn/scanner/ui/mitm/MitmSetupCard.kt:559` | `material_default_colors_review` | `OutlinedButton( // dusk-ok: primary or outlined action intentionally inherits Soft Dusk Material action roles` | 1017, 1018, 1019, 1020, 1021 |
| `app/src/main/java/com/mlmvpn/scanner/ui/mitm/MitmSetupCard.kt:584` | `material_default_colors_review` | `OutlinedButton( // dusk-ok: primary or outlined action intentionally inherits Soft Dusk Material action roles` | 1017, 1018, 1019, 1020, 1021 |
| `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvScreen.kt:576` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 315, 316, 1024, 1025, 1026, 1027, 1028, 1029, 1030, 1314, 1487 |
| `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvSourcesPage.kt:410` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 317, 1031, 1032, 1033, 1034, 1035, 1036, 1315, 1488 |
| `app/src/main/java/com/mlmvpn/scanner/ui/npv/NpvSourcesPage.kt:477` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 317, 1031, 1032, 1033, 1034, 1035, 1036, 1315, 1488 |
| `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt:80` | `material_default_colors_review` | `TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 334, 335, 1317 |
| `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt:128` | `material_default_colors_review` | `if (history.isNotEmpty()) TextButton( // dusk-ok: label explicitly uses DuskTheme.primary; text button surface is transparent` | 334, 335, 1317 |
| `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt:199` | `material_default_colors_review` | `history.forEach { previous -> TextButton( // dusk-ok: transparent text action intentionally inherits Soft Dusk primary; nested label may set its own token` | 334, 335, 1317 |
| `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt:260` | `material_default_colors_review` | `if (adapter != null) TextButton( // dusk-ok: transparent action inherits the Soft Dusk primary role` | 334, 335, 1317 |
| `app/src/main/java/com/mlmvpn/scanner/ui/scout/ScoutScreen.kt:265` | `material_default_colors_review` | `if (!ui.running && adapter?.built == true) TextButton( // dusk-ok: transparent action inherits the Soft Dusk primary role` | 334, 335, 1317 |

## Unresolved references

