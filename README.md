# Settings Canvas for Vector

Kotlin companion app and legacy Xposed API 82 module targeting the AOSP and LineageOS 22.2 Android 15 Settings homepage. No Compose, native libraries, storage permissions, network permissions or world-readable preference files. The app uses XML, standard Views and Material 3 widgets.

## Build from a terminal

Install JDK 17 or 21 and Android command-line tools. Make the SDK location available through ANDROID_HOME or an untracked local.properties file containing sdk.dir=/absolute/path/to/android-sdk.

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
sdkmanager --licenses
chmod +x gradlew
./gradlew assembleDebug
```

The first build needs internet access to Google Maven, Maven Central, the Gradle distribution server and https://api.xposed.info/. The Xposed dependency is published in the original Xposed Maven repository; JitPack is not required for these coordinates. Gradle 8.9, AGP 8.7.3 and Kotlin 2.0.21 are pinned. The official Gradle wrapper JAR and launchers are included.

APK output: app/build/outputs/apk/debug/app-debug.apk.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

Upload the contents of this project folder to the root of your GitHub repository, including .github/workflows/build.yml and gradle/wrapper/gradle-wrapper.jar. In GitHub, open Actions, select Build Android APK and click Run workflow. Pushes to main or master and pull requests also trigger the build.

On a successful run, download the SettingsCanvas-Vector-debug artifact and extract app-debug.apk. No signing secrets are needed for this debug build. The hosted runner installs JDK 17 and SDK 35 before compiling. The workflow completed successfully on 2026-12-10. The validated build is https://github.com/AxisWorker/axisworker-settings-canvas/actions/runs/48664755427. Hosted runners create a debug keystore for the build; APKs from separate runs can have different signing certificates. Keep a stable keystore if you need to install successive APKs as updates without uninstalling.

## Enable in Vector

With Vector already installed and active, enable Settings Canvas in its manager and select only Settings (com.android.settings) as the scope. Force-stop and reopen Settings after enabling the module so the new process loads the hook. Normal configuration changes do not require a device reboot. Initial framework installation follows Vector's own reboot requirements.

Open Settings Canvas, choose an image and enable the header. Height, radius, margins, dimming, search visibility, avatar visibility, title and rounded preference cards are saved automatically. A ContentObserver refreshes the hooked homepage after changes. Slider changes are published when the slider is released. The Restart Settings button asks the root manager for su access, runs exactly am force-stop com.android.settings, checks the exit result with a timeout, then opens Settings. Without root approval, live updates remain available.

## Implementation

The exported ContentProvider exposes only the snapshot call and a read-only fixed image URI. Access is checked against the Binder caller UID: the module itself and UIDs associated with com.android.settings are accepted. Shared-UID packages therefore have the same access as Settings. There are no write endpoints or caller-controlled filesystem paths. Preferences stay private and are transmitted in a Bundle. This avoids XSharedPreferences and MODE_WORLD_READABLE compatibility issues.

Images are decoded off the UI thread, limited to a 2048-pixel longest edge and re-encoded as a private PNG. A same-directory rename publishes the finished file. Settings reads it through content://dev.gui.settingscanvas.config/image on a worker thread. Only the current bitmap is retained; observers and listeners are removed on activity destruction.

SettingsHomepageActivity.onCreate is hooked using the target process class loader. AOSP and Lineage homepage resource names are looked up dynamically. The image is inserted at index zero in app_bar_container, with AppBarLayout and homepage_container fallbacks. The existing RecyclerView adapter and nested scrolling remain intact. Status bar and cutout insets add only the missing top space relative to the container's screen position. The image uses CENTER_CROP, a GradientDrawable outline and a separate black overlay.

View discovery continues through layout changes, including late fragment creation. Search and avatar visibility, titles and card backgrounds are restored when their options are cleared. Cards style the currently attached homepage RecyclerView rows and apply again as scrolling changes the visible children. Missing ROM-specific containers or IDs are skipped, and hook errors are caught. This is a visual modification; preference click actions stay with Settings.

## Validation and limits

All project XML files were parsed, entry points and dependency coordinates were checked, the wrapper JAR was inspected, and the Unix launcher passed sh -n. The initial local build was blocked by missing SDK tools and DNS restrictions. The complete project was subsequently compiled successfully with ./gradlew assembleDebug on GitHub Actions using JDK 17 and SDK 35. Run 48664755427 produced the SettingsCanvas-Vector-debug APK artifact. No on-device runtime test is claimed.

The source was checked against the lineage-22.2 SettingsHomepageActivity and settings_homepage_container layout. OEM Settings replacements and future homepage variants may need additional IDs. Tablet layouts are best-effort. A missing header container disables injection instead of replacing the screen hierarchy. Android SELinux policy varies by ROM: if provider access is denied by the device policy, inspect Vector and logcat output; this project does not change SELinux policy. It shares data within the same Android user profile.

After installing, verify a large image, all slider endpoints, both themes, search and avatar toggles, clearing the title, disabling the header and cards, scrolling, rotation, root denial and root approval. A real Android 15 device with active Vector is required for runtime validation.

## References

- https://github.com/JingMatrix/Vector
- https://api.xposed.info/reference/de/robv/android/xposed/XposedHelpers.html
- https://github.com/LineageOS/android_packages_apps_Settings/blob/lineage-22.2/src/com/android/settings/homepage/SettingsHomepageActivity.java
- https://github.com/LineageOS/android_packages_apps_Settings/blob/lineage-22.2/res/layout/settings_homepage_container.xml
