# TravelWest Live

A Kotlin Android app for live bus arrivals in the TravelWest area. It uses Jetpack Compose and Material 3 for the UI, osmdroid (OpenStreetMap) for the map, Room for the locally cached stop/arrival data, DataStore for preferences and per-widget settings, WorkManager for configurable stop-data checks and widget refreshes, and native `RemoteViews` for a resizable home-screen widget.

## What It Does

- Shows all NaPTAN bus stops for ATCO areas 010, 017, 018, 019, 160, 360, 460 and 920 on a pannable/zoomable map that centres on your location by default.
- Lets you search for and tap a stop to see an arrivals board with a live countdown, a line-notice banner, automatic refresh, and red rows for buses running late.
- Shows live bus locations from TravelWest's `live-bus-locations` endpoint on a map alongside the selected stop.
- Shows route-number pills for stops in lists and lets you filter the widget by route number.
- Lets you mark stops as favourites; favourites get a distinct star marker and can be reordered.
- Provides a resizable widget. You choose which favourites to include and their order; ‹ and › arrows move between them. The widget shows cached arrival times and never uses the network itself.

## Build And Test

This workspace uses a system Gradle install. With Android Studio's JDK and SDK installed at their default Windows locations:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
& 'C:\Program Files\Gradle\bin\gradle.bat' testDebugUnitTest
& 'C:\Program Files\Gradle\bin\gradle.bat' assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with:

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For checks: `gradle.bat ktlintCheck detekt`. The project targets `compileSdk 35`, `minSdk 26`, and Java/Kotlin 17.

## Permissions

`INTERNET` for the feeds, `ACCESS_COARSE_LOCATION` and `ACCESS_FINE_LOCATION` to centre the map on your location. Location is optional — the app falls back to a Bristol-area centre if permission is denied or no fix is available. Map tiles come from the public OpenStreetMap tile server; attribution is shown in Settings.

## Widget Notes

The widget uses Android's native `RemoteViews` with `resizeMode="horizontal|vertical"` and Samsung One UI `widgetStyle="colorful"` / `widgetSize="large"` metadata so One UI can supply its theme and opacity controls. The widget config screen also provides its own colour (light/dark/system), opacity (0–100% in 10% steps) and per-route filtering.

Home-screen widgets cannot handle horizontal swipe gestures (Android reserves them for home-screen paging), so moving between selected stops is done with the ‹ and › arrows.

See [DATA.md](DATA.md) for data sources, refresh policy, and fallback behaviour.
