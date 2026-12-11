# Settings Canvas 1.1.0 for Vector

A lightweight Kotlin module for the AOSP and LineageOS 22.2 Android 15 Settings homepage. Uses legacy Xposed API 82, standard Android Views and Material 3 controls. The injected Settings UI uses platform Views only. No Compose, storage permissions, network permissions, world-readable files or native libraries.

## What's new

- A scrolling homepage composition inspired by the supplied OnePlus 12R reference: time-aware greeting, subtitle, outlined search, circular avatar and a compact device banner.
- The entire custom header lives inside homepage_container in the existing NestedScrollView. The native app bar is hidden and its scrolling behavior is detached while the custom composition is active. Greeting, search, avatar and banner scroll offscreen with the content. There is no pinned banner, floating copy or scroll-following translation.
- Six presets: Reference, AMOLED Violet, Ocean, Material, Compact and Stock. Presets apply appearance in one operation and preserve the user's photos, display name and personal text. Stock disables customization and restores native styles.
- Expandable configuration sections with a live preview, original-image import, custom avatar, crop focus, zoom, decode resolution, device label, borders, margins and typography.
- Colored category icons with white glyphs and circle, squircle or square backgrounds. Uses the ROM's native icon drawable and preference click action.
- Joined category cards, semantic groups, optional reference ordering, row height, internal padding, group spacing, summary visibility, font selection and per-category title overrides.
- Custom page, card, text, accent, search and border colors. Light-mode adaptation and a system-color preset are available.
- JSON preset export and import using the Android document picker. Presets contain configuration only; images are not embedded.

The actual device name is used unless a custom banner label is entered. The implementation does not add an Infinity Suite preference: that belongs to the reference ROM, not to AOSP Settings. The ROM's available categories remain authoritative.

## Install and use

Download the SettingsCanvas-Vector-debug artifact from a successful GitHub Actions run, extract app-debug.apk and install it. Enable Settings Canvas in Vector with only com.android.settings in its scope. Force-stop and reopen Settings so the module is loaded. Framework installation itself follows Vector's normal reboot requirements.

Open the companion app and choose Reference to reproduce the reference composition, then select your image, avatar and name. Configuration updates are observed live. Restart Settings is available if the ROM needs a fresh activity; it executes exactly su -c am force-stop com.android.settings and reopens Settings after success. Root denial and a timeout are reported.

For images imported in 1.0.0, select the original photo again: the earlier import capped the longest edge at 2048 pixels. Version 1.1 keeps the original encoded image, validates it and decodes a crop for the actual banner dimensions. It uses software ARGB decoding, sRGB color space, density-independent pixels and filtered bitmap drawing. A high-resolution decode cannot restore detail missing from a source photo. The built-in wave banner is a vector-drawn fallback and remains sharp at any screen density.

Imports are limited to 32 MB. GIF and other animated image formats are displayed as static bitmap frames. Zoom and focal position apply to the banner only. Retained images are local to the module and shared with Settings through the read-only provider.

Debug APKs produced by separate hosted runners can use different debug certificates. If Android reports an incompatible signature, uninstall the previous debug app and install the new one; uninstalling removes its local configuration and images. Back up configuration through Export preset first when possible. This is a debug distribution, not a production signing setup.

## Command-line build

Install JDK 17 or 21 and Android command-line tools. Set ANDROID_HOME or provide an untracked local.properties containing sdk.dir=/absolute/path/to/android-sdk.

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
sdkmanager --licenses
chmod +x gradlew
./gradlew assembleDebug
```

Output: app/build/outputs/apk/debug/app-debug.apk.

Gradle 8.9, AGP 8.7.3 and Kotlin 2.0.21 are pinned. The wrapper JAR is included. Dependencies resolve from Google Maven, Maven Central and https://api.xposed.info/. Xposed API 82 is compileOnly and is not bundled into the APK.

## GitHub Actions

The Build Android APK workflow runs on pushes to main or master, pull requests and manual workflow dispatch. It installs SDK 35 and JDK 17, builds with assembleDebug and uploads the APK artifact. No signing secrets are required for the debug build. Artifact retention is 14 days.

Version 1.1.0 compiled successfully with assembleDebug in https://github.com/AxisWorker/axisworker-settings-canvas/actions/runs/48681013018 and produced the SettingsCanvas-Vector-debug artifact. XML resources were parsed and 10,000 deterministic randomized crop-geometry cases stayed within the original image bounds without source upscaling. These checks do not exercise ImageDecoder on a device. No physical-device runtime validation is claimed until the APK is tested with Vector on the target ROM.

## Scope and compatibility

Hooks are restricted to com.android.settings in its main process and to a SettingsHomepageActivity session. Original preference actions and navigation remain with Settings. Native text, backgrounds, visibility and preference order are retained for restoration. Row styling is reapplied after binding so recycled views do not retain another category's title or colors. Missing resource names or classes are caught and skipped.

The scrolling header requires the AOSP or Lineage homepage_container directly inside main_content_scrollable_container. Both legacy and revamp layouts on lineage-22.2 provide this relationship. Unknown hierarchies skip the custom header rather than insert a floating overlay. Tablet and OEM variants may require different containers or preference keys. Renaming known entries does not rename nested pages.

The provider accepts the module UID and UIDs associated with com.android.settings. Shared-UID packages share this access. Configuration is returned as a Bundle; only fixed read-only image endpoints are exposed. No caller-controlled filesystem paths or write endpoints exist. The original legacy header.png remains readable until a new original is selected. Device SELinux policy can still differ; the module does not modify it.

Suggested device checks: scroll until the entire header is gone, rotate, test search and avatar taps, change presets while Settings is open, disable the master switch, clear title overrides, use light and dark themes, inspect first and last group corners while recycling rows, and import/export configuration.

## References

- https://github.com/JingMatrix/Vector
- https://api.xposed.info/reference/de/robv/android/xposed/XposedHelpers.html
- https://github.com/LineageOS/android_packages_apps_Settings/tree/lineage-22.2/src/com/android/settings/homepage
- https://github.com/LineageOS/android_packages_apps_Settings/blob/lineage-22.2/res/layout/settings_homepage_container.xml
- https://github.com/LineageOS/android_packages_apps_Settings/blob/lineage-22.2/res/layout/settings_homepage_container_v2.xml
