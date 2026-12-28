[![Wizard Player Banner](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/fulllogo.png)](https://github.com/fabian7593/Wizard-Player)

# WIZARD PLAYER ⚡

[Leer en español](https://github.com/fabian7593/Wizard-Player/blob/main/README.es.md)

[![](https://jitpack.io/v/fabian7593/Wizard-Player.svg)](https://jitpack.io/#fabian7593/Wizard-Player)

📌 **Important:**
This is the official documentation for **Wizard Player**, a professional and fully functional library for video playback on Android TV, phones and tablets.
While written in a sarcastic and humorous tone for a more entertaining read, all content is completely valid, useful, and production-ready.

🌐 **See it before you install it:** [**fabian7593.github.io/Wizard-Player**](https://fabian7593.github.io/Wizard-Player/)
Change a setting, watch a real capture and take the line of code. There is also a [9-minute video](https://youtu.be/PEVWQtA4hkM) where Wizard Skull explains every feature ([also in Spanish](https://youtu.be/wUU6l5rL3GI)).

🤝 **Already haunting production:** Wizard Player is the player inside our partner [**Vortex**](https://www.vortexvip.org/en), with more than 200 users watching in production.

🧙 **Who summoned all this:** Arcane Coder (Fabián Rosales). [Resume](https://fabian7593.github.io/) · [LinkedIn](https://www.linkedin.com/in/frosales-softdev/) · [GitHub](https://github.com/fabian7593)

**On the TV, with nothing but the remote.** The sample app and the player, with the focus always in sight: yellow subtitles, another language, another picture size, and back to the beginning.

![The sample app and the player on Android TV, driven with the remote](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/tv-en.gif?raw=true)

| On the phone | The sample app |
|---|---|
| ![The player on a phone](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/player-en.jpg?raw=true) | ![The sample app, with the subtitle settings](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/settings-en.jpg?raw=true) |

## 💀 WIZARD SKULL 🧟‍♀️

<img src="https://github.com/fabian7593/Wizard-Player/blob/main/imgs/icononly.png?raw=true" alt="WIZARDSKULL" width="120"/>

> *"Ah... I knew you'd summon me. I am Wizard Skull, the resurrected will of Arcane Coder, brought back to life after the legendary Programmer's Fast. Three days without sleep, food, drink, smoke, or showers (of course xD), just spewing Kotlin like a mad sorcerer. The result: Wizard Player. Now bow down, apprentice, and behold the most spectral VLC-based player in Android history."*

---

## 🔎 Table of Invocations

* [What is Wizard Player?](#what-is-wizard-player)
* [Bewitching Features](#bewitching-features)
* [How to Install (Summon the Artifact)](#how-to-install-summon-the-artifact)
* [How to Use It (without selling your soul)](#how-to-use-it-without-selling-your-soul)
* [Every Setting (`PlayerConfig`)](#every-setting-playerconfig)
* [Every Text (`PlayerLabels`)](#every-text-playerlabels)
* [Events and Tracking](#events-and-tracking)
* [Floating Window (picture-in-picture)](#floating-window-picture-in-picture)
* [Cast](#cast)
* [The Sample App](#the-sample-app)
* [Coming from 0.1.x](#coming-from-01x)
* [Compatibility](#compatibility)
* [Contribute to the Chaos](#contribute-to-the-chaos)
* [Farewell from the Beyond](#farewell-from-the-beyond)

---

## What is Wizard Player?

Wizard Player is an **open-source library for Android**, created by the mythical [Arcane Coder](https://github.com/fabian7593) during a coding session so intense it almost pierced the existential plane.

It is a single Jetpack Compose function, `WizardVideoPlayer`, with everything a player needs around the VLC engine: controls for touch and for the remote, languages, subtitles, picture size, playlist, resume, and the patience to deal with bad connections. It plays videos like a gray wizard on Android TV, phones, tablets... and according to rumors, even on a smart coffee maker.

It opens whatever VLC opens: MP4, MKV, AVI, HLS, RTSP and company, with the audio tracks and subtitles they carry. Everything you need to feel like you're running your own TV channel… legally, of course *wink wink*.

---

## Bewitching Features

* **VLC inside** (LibVLC 3.7.2): the formats other players refuse to open.
* **Made for the remote**: controls, side panels and focus designed for Android TV.
* **Made for fingers**: −10 / +10 buttons, double tap to seek that adds up with each tap, and a back arrow.
* **Audio, subtitles and picture** in side panels, without stopping the video. Languages are recognized by name or code, and Latin American Spanish is not confused with Spain's.
* **Remembers the language**: what the viewer picks stays for the next episodes.
* **Continue watching**: opens right at the saved second and offers "Start over".
* **Playlist and autoplay**: the next video starts by itself.
* **Survives bad networks**: reopens the stream where it was after a cut, a freeze or a long pause, and can ask you for an alternative address.
* **Subtitles your way**: size, outline, shadow and color.
* **Floating window** (picture-in-picture) and **cast** hooks for your app.
* **Your brand**: accent color, panel color and your logo in the corner (your totally NOT PIRATE brand *wink wink*).
* **Any language**: every text is a parameter.

---

## How to Install (Summon the Artifact)
> *"Ah... the rite of integration. It's not just code... it's a pact."*

### Step 1: Enable JitPack (open the gateway)

In your **`settings.gradle.kts`**, add JitPack to the repositories block:

```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### Step 2: Add the library (absorb the magic)

In the `build.gradle.kts` of the module where you want to use it:

```kotlin
dependencies {
    implementation("com.github.fabian7593:Wizard-Player:1.0.0")
}
```

Your module needs Jetpack Compose enabled, `minSdk` 24 or higher and `compileSdk` 35 or higher.

### Step 3: Don't let Android recreate your activity

The player turns the phone to landscape. Declare these changes in the activity that shows it, or Android will restart it (and the video) on every turn:

```xml
<activity
    android:name=".PlayerActivity"
    android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboard|keyboardHidden|navigation|uiMode" />
```

**R8 / ProGuard:** nothing to do. The rules travel inside the library.

**Size:** VLC carries its own codecs for four kinds of processor, so an APK with all of them is around 200 MB. Publish an App Bundle (each device downloads only its part, about 50 MB) or keep only the ones you need:

```kotlin
android {
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
}
```

---

## How to Use It (without selling your soul)

The whole spell. Only `config` and `onExit` are required:

```kotlin
class PlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WizardVideoPlayer(
                config = PlayerConfig(
                    videoItems = listOf(
                        VideoItem(
                            title = "Big Buck Bunny",
                            url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
                        )
                    ),
                    isTv = DeviceTypeUtils.isTv(this)
                ),
                onExit = { finish() }
            )
        }
    }
}
```

And with a bit more ambition:

```kotlin
WizardVideoPlayer(
    config = PlayerConfig(
        videoItems = listOf(
            VideoItem(
                title = "Episode 1",
                subtitle = "The Chaos Beginning",
                url = "https://yourdarkserver.com/ep1.mkv",
                season = 1,
                episodeNumber = 1,
                lastSecondView = 666 // seconds: it opens right there
            ),
            VideoItem(
                title = "Episode 2",
                url = "https://yourdarkserver.com/ep2.mkv",
                season = 1,
                episodeNumber = 2
            )
        ),
        isTv = DeviceTypeUtils.isTv(context),
        showUnifiedLanguageButton = true,
        preferenceLanguage = "es-mx",
        preferenceSubtitle = "off",
        accentColor = 0xFFB2D732.toInt(),
        watermarkResId = R.drawable.your_logo
    ),
    labels = PlayerLabels(
        exitPrompt = "Press back again to exit... if you dare",
        nextEpisodeLabel = "Next curse"
    ),
    onAudioChanged = { language -> preferences.audio = language },
    onSubtitleChanged = { language -> preferences.subtitles = language },
    onGetCurrentTime = { milliseconds -> history.save(milliseconds) },
    onExit = { seconds ->
        history.save(seconds * 1000)
        showPlayer = false
    }
)
```

The player fills the screen: it turns the phone to landscape, hides the system bars and keeps the screen on. If it lives in the same activity as the rest of your app, put everything back when it closes:

```kotlin
FullscreenManager.setupFullscreenMode(
    activity,
    keepScreenOn = false,
    lockLandscape = false,
    showStatusBar = true,
    consumeInsets = false
)
activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
```

---

## Every Setting (`PlayerConfig`)

> *"Ah, curious mortal... let me explain each arcane scroll of `PlayerConfig`. If you don't define them, default values will be invoked from the code... or the whispers of the underworld."*

### The videos

| Setting | Default | What it does |
|---|---|---|
| `videoItems` | required | Your cursed playlist. Each `VideoItem` takes `title`, `url` and, if you want, `subtitle` (second line), `season`, `episodeNumber` and `lastSecondView` (the second where the viewer's soul left off). |
| `startEpisodeNumber` | `null` | Starts from the video with this `episodeNumber`. |
| `autoPlay` | `true` | Starts by itself and plays the next video at the end, like a possessed demon. `false`: waits for Play, and closes at the end. |
| `playbackProgress` | `180_000` | How often, in **milliseconds**, `onGetCurrentTime` and `onGetCurrentItem` report while playing. |
| `isTv` | `false` | Pass `DeviceTypeUtils.isTv(context)`: it adapts sound and codecs to a TV. The controls (remote or touch) are chosen by themselves. |

### Languages

| Setting | Default | What it does |
|---|---|---|
| `preferenceLanguage` | `"en"` | Audio to choose: `es`, `es-mx` (Latin America), `es-es` (Spain), `en`, `fr`, `pt`, `de`, `it`, `ja`, `ko`, `zh`. Elvish is still in negotiations. |
| `preferenceSubtitle` | `"es"` | Subtitles to choose, with the same codes. `"off"` or `null`: none. |

### Buttons

| Setting | Default | What it does |
|---|---|---|
| `showAudioButton` / `showSubtitleButton` | `true` | A button for each one. |
| `showUnifiedLanguageButton` | `false` | A single "Audio & Subtitles" button instead of those two. |
| `showAspectRatioButton` | `true` | The button to change the picture size. Vital for visual exorcisms. |
| `touchSeekEnabled` | `true` | Double tap on the sides to seek (touch screens). |
| `touchSeekStepSeconds` | `10` | Seconds for each tap and for the −/+ buttons. |

### Picture

| Setting | Default | What it does |
|---|---|---|
| `preferenceVideoSize` | `AUTOFIT` | `AUTOFIT`, `FILL` (no black bars, crops the edges), `CINEMATIC` (2:1), `RATIO_16_9`, `RATIO_4_3`, `RATIO_ULTRAWIDE` (21:9). |
| `enableLegacyAspectRatioAutoDetect` | `false` | Stretches old 4:3 videos to 16:9 while the size is `AUTOFIT`. |

### Subtitle style

| Setting | Default | What it does |
|---|---|---|
| `fontSize` | `MEDIUM` | `XSMALL`, `SMALL`, `MEDIUM`, `HIGH`, depending on your soul size. |
| `borderType` | `BASIC` | Outline: `NONE`, `BASIC`, `NORMAL`. Elegance from the beyond. |
| `hasShadowText` | `true` | Shadow. Wizard Skull loves shadows. |
| `textColor` | `0xffffff` | RGB color, without transparency. |

### Your brand

| Setting | Default | What it does |
|---|---|---|
| `accentColor` | `0xFF3399FF` | Progress bar and the check of the chosen option. A light, saturated color reads best over video. |
| `primaryColor` | `0xFF2C7414` | The flash of a double tap. |
| `panelColor` | `0xF2141B24` | Background of the side panels. Keep it nearly opaque. |
| `watermarkResId` | `null` | Logo in the corner. Your channel, or your face if you're an influencer. |
| `showWatermark` | `true` | Shows or hides that logo. |
| `brandingSize` | `32` | Its size in dp. |

### Connection and leaving the app

| Setting | Default | What it does |
|---|---|---|
| `networkCachingMs` | `7777` | How much video is downloaded ahead: `7777` (about 6 s), `11111` (about 20 s), `15000` (about 45 s) or `25000` (over a minute). |
| `availableMemoryMb` | `null` | Free memory of the device, so the download ahead never takes more than an eighth of it. |
| `reopenAfterPauseMs` | `120_000` | After a pause longer than this, the stream is opened again at the same point, because the server has probably hung up by then. `0`: never. |
| `exitOnBackground` | `false` | When the app is left, the player closes and reports its position, instead of waiting paused. Recommended on TV. |

### Performance and sound (weak TVs, this is for you)

| Setting | Default | What it does |
|---|---|---|
| `preferHardwareDecoding` | `true` | Uses the device's video chip. `false`: the processor does it all. `null`: the player decides. |
| `forceHardwareStrict` | `false` | Never falls back to the processor. |
| `decodePerformance` | `"quality"` | `"quality"`, `"balanced"` or `"performance"`: less detail, less work. |
| `forceNoDropLateFrames` / `forceNoSkipFrames` | `false` | Draws every frame, even late. Only for powerful devices. |
| `forceSoftwareAudio` | `false` | For TVs that go silent with AC3 / EAC3 sound. |
| `normalizeVolume` | `false` | Evens out loud and quiet videos. |
| `stereoDownmix` | `false` | Surround to stereo: clearer voices on two speakers. |

`focusColor`, `inactiveColor`, `diameterButtonCircleDp`, `iconSizeDp` and `castEnabled` are still there so your code compiles, but they do nothing since 1.0.0.

To silence what the player writes to Logcat: `Config.SHOW_LOGS = false`.

---

## Every Text (`PlayerLabels`)

All texts are in English by default, and all of them can be changed. With `stringResource(...)` the player speaks your users' language:

```kotlin
PlayerLabels(
    audioSubtitlesLabel = stringResource(R.string.player_audio_subtitles),
    pictureLabel = stringResource(R.string.player_picture),
    nextEpisodeLabel = stringResource(R.string.player_next),
    exitPrompt = stringResource(R.string.player_exit_prompt),
    errorConnectionMessage = stringResource(R.string.player_no_connection),
    resumingFromLabel = stringResource(R.string.player_resuming_from), // "Resuming from %1$s"
    startOverLabel = stringResource(R.string.player_start_over)
    // ...
)
```

The complete list, already translated into English and Spanish and ready to steal, is in the sample app: [`DemoPlayer.kt`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/java/com/wizardskull/example/player/DemoPlayer.kt), [`values/strings.xml`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/res/values/strings.xml) and [`values-es/strings.xml`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/res/values-es/strings.xml).

---

## Events and Tracking

Wizard Player dispatches events like magic spells. All of them are optional, except `onExit`:

| Event | When it fires | What it brings |
|---|---|---|
| `onExit` | The player has to close: you take it off the screen here | Position in **seconds** |
| `onGetCurrentItem` | A video starts, and every `playbackProgress` | The `VideoItem` |
| `onGetCurrentTime` | Every `playbackProgress`, when changing video and when leaving | Position in **milliseconds** |
| `onDurationKnown` | VLC knows how long the video is | The `VideoItem` and its seconds |
| `onAudioChanged` / `onSubtitleChanged` | The viewer picks another language | Language code (`"off"`: no subtitles) |
| `onAspectRatioChanged` | The picture size is applied, also by itself | Size |
| `onUserSelectedAspectRatio` | The viewer picks a size: save this one | Size |
| `onStreamUrlFailed` | A video could not be opened | Return another address to try, or `null` |
| `onPlaybackStartTimeout` | A video has not started after 20 s | Address and details |
| `onPlaybackRecovered` | A cut or a freeze fixed itself | What it recovered from |
| `onNonFatalError` | Something failed without stopping the player: for Crashlytics and friends | Error and details |
| `onMediaPlayerReady` | The engine is ready | VLC's `LibVLC` and `MediaPlayer`, if you need to touch the entrails |

Careful: if your addresses carry a user or a password, don't write them to any log.

---

## Floating Window (picture-in-picture)

For phones and tablets with Android 8 or later. The window belongs to Android and your activity; the player hides its controls inside it and hands you a remote:

```kotlin
WizardVideoPlayer(
    // ...
    showPictureInPictureButton = true,
    onPictureInPictureClick = { activity.enterPictureInPictureMode(params) },
    isInPictureInPicture = isInWindow,        // from onPictureInPictureModeChanged
    keepPlayingWhenLeaving = { isGoingToWindow }, // true: don't pause, the window is opening
    onPlayerRemoteReady = { remote -> playerRemote = remote }
)
```

`PlayerRemote` has `isPlaying`, `currentPositionSeconds()`, `togglePlayPause()` and `seekBy(seconds)`, for the window's own buttons. Closing the window calls `onExit` with the position. The activity needs `android:supportsPictureInPicture="true"`.

A complete one, with its −10, pause and +10 buttons, ready to copy: [`FloatingWindow.kt`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/java/com/wizardskull/example/player/FloatingWindow.kt).

---

## Cast

The library draws the button and steps aside; sending the video to the other screen is your app's job, with the SDK you prefer:

```kotlin
WizardVideoPlayer(
    // ...
    showCastButton = true,               // never shown on a TV
    onCastButtonClick = { yourCast.chooseDevice() },
    isPreparingCast = yourCast.isConnecting, // pauses meanwhile
    isCasting = yourCast.isPlaying,
    castOverlayContent = { YourCastScreen() },
    localResumeAfterCast = url to seconds, // where to continue on the phone afterwards
    keepPlayerAliveWhileCasting = false    // true only if you cast through this same VLC
)
```

---

## The Sample App

The `app` module is a laboratory for the player: try every setting from the screen, with your remote or your fingers, without writing code. Add your own video by its address, see what every event brings in the **Events** section, and test the floating window and the cast button.

Open the project in Android Studio and run `app`, or:

```bash
./gradlew :app:installDebug
```

It needs JDK 17 or higher. The same app works on TV, phone and tablet, in English and Spanish. On phones and tablets it also works in portrait; only the player turns to landscape, and when you leave it the screen goes back to how you had it.

---

## Coming from 0.1.x

Version 1.0.0 is a new player inside, but your call to `WizardVideoPlayer` should still compile. What to check:

* `onExit` now brings the position in seconds.
* `playbackProgress` is how often the position is reported. It was documented as the resume point, and it never was: that is `VideoItem.lastSecondView`.
* The color of the progress bar is now `accentColor`. `primaryColor` is only the double-tap flash.
* The "Continue watching?" dialog is gone: the video opens at the saved second with a short "Start over" notice. Its texts are `resumingFromLabel` and `startOverLabel`.
* The button for the next video uses `nextEpisodeLabel` instead of `nextLabel`.
* The library no longer asks for permission to read the storage. If you play files from the device, declare it in your app.
* The widgets `AdaptiveNextButton`, `ContinueWatchingDialog`, `ScrollableDialogList` and `TvIconButton` no longer exist.

---

## Compatibility

Android 7.0 (API 24) and later:

* Android TV and Google TV
* Phones
* Tablets
* Vehicles (not approved by the ministry of transportation, but wow)

---

## Contribute to the Chaos

1. Fork it
2. Create a new feature
3. Check it: `./gradlew :WizardPlayerLibrary:testDebugUnitTest`
4. Open a PR with your blood

Found a bug? [Open an issue](https://github.com/fabian7593/Wizard-Player/issues) with the device, the Android version and what you did before the curse.

Or contact Arcane Coder on [LinkedIn](https://www.linkedin.com/in/frosales-softdev/) or [GitHub](https://github.com/fabian7593)... if he ever returns from the limbo of bugs.
Or use a Ouija board. See you at midnight.

**To publish a version** (guardians of the repository only): change `libraryVersion` in `WizardPlayerLibrary/build.gradle.kts`, commit, and push a tag with that same number. JitPack builds it the first time somebody asks for it. To test it before on your computer:

```bash
./gradlew :WizardPlayerLibrary:publishReleasePublicationToMavenLocal
```

---

## Farewell from the Beyond

> *"After implementing Wizard Player, you'll be able to play all your videos with proper copyright and licensing... not like those who use XUI ONE or XTREAM UI for shady content... wink wink..."*

<img src="https://github.com/fabian7593/Wizard-Player/blob/main/imgs/agatha-wink-cat.gif?raw=true" alt="WIZARDSKULL" width="240"/>

> *"May your framerates be smooth, your subtitles perfectly synced, and your codecs never fail... Wizard Skull departs, until the next summoning."*

---

Apache License 2.0 © Arcane Coder

Wizard Player uses [LibVLC](https://www.videolan.org/vlc/libvlc.html), by VideoLAN, under the LGPL 2.1 or later: if you publish an app with it, follow that license too.

The sample videos are open movies by the Blender Foundation: *Elephants Dream* (the one in the screenshots), *Sintel* and *Big Buck Bunny*, under Creative Commons Attribution.
