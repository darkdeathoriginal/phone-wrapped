# Phone Wrapped

A native Android app that turns your phone's own usage record into an animated year in review, and saves it as a video you can share.

<p align="center">
  <a href="docs/sample.mp4"><img src="docs/sample.gif" width="300" alt="Sample of the animation: screen time, top app, top five apps, monthly trend, top game, peak hours and unlocks"></a>
</p>

<p align="center"><a href="docs/sample.mp4">Watch the sample in full quality</a>. It uses made-up data.</p>

## What it does

- Plays your year like a story. Tap to move between scenes, hold to pause.
- Saves a 1080 x 1920, 60 fps MP4 on the phone, without sound.
- Lets you hide any app, or mark it as a game.
- Has no internet permission, so your usage data stays on the phone.

## Install

1. Download the APK from the [latest release](../../releases/latest) and open it on a phone with Android 10 or later.
2. Tap **Turn on usage access** and switch it on for Phone Wrapped. If Android says the setting is restricted, open the app's info page in Settings, tap the menu in the top corner and choose **Allow restricted settings**.

You can also watch the sample first without turning anything on.

## Build

Written in Kotlin with no libraries. Needs JDK 17 and Android SDK 36.

```
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It is signed with the debug key, so it installs directly. Use your own key before distributing it. Android 10 or later.

## Code

| File | Job |
|---|---|
| `Stats.kt` | Reads usage from `UsageStatsManager` and works out the numbers |
| `Renderer.kt` | Draws any moment of the animation on a Canvas |
| `PlayerView.kt` | Plays it on screen like a story |
| `Exporter.kt` | Renders the same frames to an MP4 with `MediaCodec` |
| `MainActivity.kt` | The screens |

To change a scene, edit its function in `Renderer.kt`. The player and the video both use it.

## What the numbers cover

- Android stores usage in yearly, monthly, weekly and daily buckets that can start on any date and cannot be split. A bucket that began last year mixes both years, so the app leaves it out. The dates covered are shown in the animation.
- Hour-by-hour detail only goes back about ten days.
- The Secure Folder and work profile are separate users on the phone. The app cannot see them.
- Home screens and apps without a launcher icon are left out of the rankings.
- Many games do not declare themselves as games. Tick "Game" under Choose apps to correct one.

## Permissions

- **Usage access**: turned on by hand in Settings. Needed to read screen time.
- **See all installed apps** (`QUERY_ALL_PACKAGES`): needed to show app names. Google Play restricts this permission.
- There is no internet permission.

## Licence

The code is under the [MIT License](LICENSE). The bundled fonts, Dela Gothic One and Figtree, are under the SIL Open Font License. Their licence texts are in `app/src/main/assets/fonts`.
