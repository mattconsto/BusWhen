# BusWhen

<p>
  <img src="screenshots/map.jpg" alt="Map" height="400">
  <img src="screenshots/stop.jpg" alt="Stop arrivals" height="400">
  <img src="screenshots/routes.jpg" alt="Routes" height="400">
  <img src="screenshots/settings.jpg" alt="Settings" height="400">
</p>

A Kotlin Android app for live bus arrivals and stop maps, with a resizable home-screen widget. Built with Jetpack Compose, osmdroid, Room, DataStore and WorkManager.

## Features

- Browse NaPTAN stops on a map, search by name, and save favourites.
- Stop boards show live predictions, timetabled rows, line notices and lateness.
- Live bus positions are drawn on the map alongside route geometry.
- A resizable widget shows cached arrivals for chosen favourites, with arrows to move between them and optional route filtering.

## Build

With Android Studio's JDK and SDK at their default Windows locations:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
& 'C:\Program Files\Gradle\bin\gradle.bat' ktlintCheck testDebugUnitTest detekt assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`; install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. The project targets `compileSdk 35`, `minSdk 26`, and Java/Kotlin 17.
