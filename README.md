# Settings Canvas 1.2.0 for Vector

Customize the Android 15 Settings app through a Kotlin companion app and a legacy Xposed API 82 module. Designed around AOSP and LineageOS 22.2, with standard Android Views, Material 3 controls and no Compose or native decoder dependencies.

## Version 1.2.0

The companion app now has a dashboard with a Settings device illustration, search, category tiles and separate configuration pages. The design follows the supplied dashboard reference without copying its launcher-specific functionality. Homepage, images, icons, cards, colors, animation, preview, preset backups and advanced controls each have a dedicated page.

Colors can be selected by touching a saturation/brightness field, adjusting hue, choosing a swatch or reusing a recent color. HEX entry is optional. Up to 24 named local styles can be saved, and configuration can be exported or imported as JSON.

The preset gallery includes Reference, AMOLED Violet, Ocean, Material, Compact, iOS 26, HyperOS, One UI, Pixel Expressive, Nothing and Stock. These are inspired appearance presets, not ports of those operating systems. The iOS-inspired surface uses translucent gradients and outlines; it does not implement Apple's glass rendering engine or live backdrop blur. Presets keep the user's selected media, name and personal text.

### Empty gray cards

The earlier row styling treated the ROM's no-title PreferenceCategory separators as regular entries. It gave them a card background and minimum height, producing blank gray blocks. The new row policy collapses empty nonselectable/category rows while leaving real Settings options intact. Named category headings retain their native presentation. The group corners are calculated from content rows rather than separator positions. The behavior is controlled by Remove empty separators.

Six unit tests cover empty categories, separators, named headings, disabled real options, late-bound titles and custom clickable widgets.

### GIF and animated WebP

Both the banner and avatar now use ImageDecoder.decodeDrawable, preserving native AnimatedImageDrawable playback. Original encoded bytes are kept privately and exposed read-only through the module provider. Imports are limited to 32 MB. Source images are cropped for the visible dimensions, with focus, zoom and resolution controls. A decode pixel budget limits the requested crop; it is not a guarantee of the total native animation memory footprint.

Playback pauses when its view is offscreen, detached, the activity pauses or battery saver is active when the corresponding option is enabled. An explicit playback switch is available. No frame extraction loop or third-party GIF decoder is bundled. Previously selected original GIFs can animate without re-encoding; photos imported by version 1.0 may need to be selected again because that version downscaled and re-encoded them.

### Motion

Configurable fade, slide and spring-style entry effects apply to visible Settings rows and the companion dashboard. Soft press effects and optional Settings subpage entry effects are included. Duration, distance and replay behavior can be adjusted. Motion follows Android's animator enablement and can pause in battery saver. The original touch listener is preserved when a homepage row receives a press effect.

The greeting, search, avatar and banner remain inside the existing homepage scroll content. They scroll completely out of view; no floating or pinned copy is added.

### Official icon

The supplied official gear-and-sliders design is redrawn as XML vector paths, including its cutouts and inner arcs. No JPEG is used as the launcher icon.

- drawable/ic_launcher_foreground.xml: full-color foreground with white and gray geometry.
- drawable/ic_launcher_monochrome.xml: transparent single-color geometry for themed icons.
- mipmap-anydpi-v26: adaptive foreground/background resources.
- mipmap-anydpi-v33: adaptive resources including the monochrome layer.
- drawable/ic_app.xml: standalone full-color fallback vector.

The manifest declares android:icon and android:roundIcon. The foreground is placed inside the adaptive icon safe zone. Android 13 or newer and a launcher with themed-icon support are needed to display wallpaper-based icon colors. Launcher settings determine whether themed icons are enabled.

## Install

Download SettingsCanvas-Vector-debug from a successful Actions run and extract app-debug.apk. Install the APK, enable Settings Canvas in Vector and select only com.android.settings as its scope. Force-stop and reopen Settings so the module is loaded. Normal configuration changes update through a ContentObserver without a device reboot. Initial framework installation follows Vector's own requirements.

Restart Settings requests su access, runs am force-stop com.android.settings with a timeout, checks the exit result and reopens Settings after success. Live configuration updates remain available when root access for the restart is denied.

Configuration migration does not reset an existing 1.1 layout. Export your configuration before replacing a debug installation. Separate hosted builds can have different debug signing certificates; if Android reports an incompatible signature, uninstalling the old debug app is required and removes its local data. JSON style exports contain settings, not image bytes, so retain the original media separately.

## Build

Use JDK 17 or 21 and Android command-line tools. Set ANDROID_HOME, or provide an untracked local.properties with sdk.dir=/absolute/path/to/android-sdk.

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
sdkmanager --licenses
chmod +x gradlew
./gradlew testDebugUnitTest assembleDebug
```

Output: app/build/outputs/apk/debug/app-debug.apk.

Gradle 8.9, AGP 8.7.3 and Kotlin 2.0.21 are pinned. The official Gradle wrapper JAR is included. Dependencies resolve from Google Maven, Maven Central and https://api.xposed.info/. Xposed API 82 is compileOnly. JUnit is a test-only dependency. Minimum SDK is 31 and target SDK is 35.

The Actions workflow runs tests and builds the APK on pushes to main/master, pull requests and manual dispatch. APK artifacts are retained for 14 days. Version 1.2.0 built successfully in https://github.com/AxisWorker/axisworker-settings-canvas/actions/runs/48686633132. Check that run for the exact build and test result. Physical-device behavior of GIFs, scrolling, system page transitions and launcher theming has not been validated in this environment.

## Scope and implementation

The hook targets com.android.settings in its main process. Homepage styles are attached to a SettingsHomepageActivity session. Optional subpage entry motion applies to Settings activities opened while that session exists. Native preference actions, search behavior and avatar navigation stay with Settings.

The scrolling header requires homepage_container directly inside main_content_scrollable_container, as in both lineage-22.2 homepage variants. Unknown hierarchies skip the injected header. Missing classes and IDs are caught. OEM and tablet layouts may need additional resource names. Category renaming changes the homepage label only.

The provider accepts the module UID and UIDs associated with com.android.settings; shared-UID packages therefore share this access. Only fixed read-only media endpoints and the configuration snapshot are exposed. No caller-controlled paths, public storage access, network hooks or SELinux changes are used.

Suggested device checks: confirm empty separators are gone, scroll until the header disappears, test native search/avatar taps, play GIFs in both media slots, verify offscreen and battery-saver pause, change presets while Settings is open, restore Stock, rotate, try light and dark themes and enable themed icons in the launcher.

## References

- https://github.com/JingMatrix/Vector
- https://developer.android.com/reference/android/graphics/ImageDecoder
- https://developer.android.com/reference/android/graphics/drawable/AnimatedImageDrawable
- https://developer.android.com/develop/ui/views/launch/icon_design_adaptive
- https://github.com/LineageOS/android_packages_apps_Settings/tree/lineage-22.2
