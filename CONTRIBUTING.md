# Contributing to Settings Canvas

Build and run the existing unit tests with `./gradlew testDebugUnitTest assembleDebug`. For device validation, enable the module only for Android Settings in Vector. Run `bash tools/smoke-settings-pages.sh` with an authorized test device connected to ADB. A skipped page is unavailable through the public intent on that ROM.

For preset changes, add the display name and adjustments in `Presets.kt` or `EffectRecipes.kt`. Keep the settings keys in `Config.kt` and test application, undo and backup restore. Avoid storing device-specific values in presets.

For ROM changes, attach the About diagnostics export to your report. Include the Android version, ROM build and affected screen. Reproduce with Canvas enabled and with customization paused. Record whether the homepage hook and subpage hook were observed, and test normal back navigation.
