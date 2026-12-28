# Building mpvNova Lingo from the terminal

How to compile the APK on a Mac (Linux works the same way, only the paths differ),
install it on an Android TV box or phone, and update the fork from upstream mpvNova.

The fork's in-app updater is switched off (it would offer upstream mpvNova builds),
so new versions always come from building this repo.

## 1. One-time setup

### JDK: Temurin 21

The Gradle daemon is pinned to **Eclipse Temurin (Adoptium) 21** in
`gradle/gradle-daemon-jvm.properties`; other JDKs are refused.

- With Homebrew (asks for an admin password): `brew install --cask temurin@21`
- Without admin: download the macOS `.tar.gz` for JDK 21 from
  https://adoptium.net/temurin/releases/ and unpack it into
  `~/Library/Java/JavaVirtualMachines/`.

Then point `JAVA_HOME` at it, for example in `~/.zshrc`:

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
# or the explicit folder, e.g.
# export JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/jdk-21.0.13.1+2/Contents/Home
```

### Android SDK

The project needs **SDK platform 37.2** and **build-tools 37.0.0**. Install them with
`sdkmanager` (from the Android command-line tools, `brew install --cask android-commandlinetools`):

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
sdkmanager --sdk_root=$ANDROID_HOME "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"
```

Tell Gradle where the SDK is, either with `ANDROID_HOME` as above or a
`local.properties` file in the repo root (git-ignored):

```properties
sdk.dir=/Users/<you>/Library/Android/sdk
```

The mpv/FFmpeg native libraries are already in `app/src/main/jniLibs/`, so there is
nothing to compile with the NDK.

## 2. Build

`gradlew` is not marked executable in git, so run it through `sh`:

```sh
cd ~/Projects/mpvNova
sh ./gradlew :app:assembleDefaultDebug --console=plain -q
```

The first build downloads Gradle and dependencies and takes several minutes; later
builds take about 2 minutes.

APKs land in `app/build/outputs/apk/default/debug/`:

| File | For |
|---|---|
| `app-default-armeabi-v7a-debug.apk` | Mi Box S and other 32-bit TV boxes |
| `app-default-arm64-v8a-debug.apk` | Most phones and tablets, newer TV devices |
| `app-default-universal-debug.apk` | Any device (bigger: contains every ABI) |
| `app-default-x86*-debug.apk` | Emulators, x86 Chromebooks |

Not sure which one a device needs? `adb shell getprop ro.product.cpu.abi`.

The debug build installs as **app.mpvnova.lingo.debug** ("mpvNova Lingo (debug)"),
next to upstream mpvNova, without replacing it.

### Translation without internet

Published builds translate online only. Google ML Kit, which translates on the device, is closed source, and the app
contains GPL code, so an APK with both must not be given to others. For your own devices, add this line to
`local.properties` and build as usual:

```properties
lingo.offlineTranslation=true
```

`-PofflineTranslation=false` turns it off for one build. The code is in `app/src/offline`; `app/src/noOffline` stands in
for it otherwise.

The debug build doesn't update itself. The builds people install come from GitHub: see
[Releases](#6-releases).

## 3. Install on a device

Enable developer options on the device (Settings → About → press *Build* 7 times),
then turn on USB debugging (and network debugging on TV boxes).

```sh
ADB=$ANDROID_HOME/platform-tools/adb
$ADB connect <box-ip>:5555        # TV box over Wi-Fi; accept the prompt on the TV the first time
$ADB install -r app/build/outputs/apk/default/debug/app-default-armeabi-v7a-debug.apk
$ADB shell am start -n app.mpvnova.lingo.debug/app.mpvnova.player.LauncherActivity
```

`-r` keeps settings and saved words. A phone on USB needs no `connect` step.

Without adb: copy the APK to the device (USB stick, LocalSend, a file manager) and
open it there; Android asks to allow installs from that app once.

## 4. Tests and checks

```sh
sh ./gradlew :app:testDefaultDebugUnitTest --tests 'app.mpvnova.player.lingo.*' :app:detekt --console=plain
```

Unit tests cover the Lingo code (subtitles, word picker, translation parsing, Anki
notes). `detekt` is upstream's style checker (max line length 120).

## 5. Updating from upstream mpvNova

The fork keeps its code in `app/src/main/java/app/mpvnova/player/lingo/`, its build
settings in `app/lingo.gradle`, and only small hooks (a few lines each) in upstream
files. To take a new upstream release:

```sh
git fetch upstream
git switch feature/word-lookup
git rebase upstream/main
```

When a hook conflicts, keep upstream's new version of the file and re-add the hook.
To see every upstream file the fork touches, with the exact lines:

```sh
git diff upstream/main...HEAD --stat -- . ':!app/src/main/java/app/mpvnova/player/lingo' ':!app/src/test'
```

The hooks are:

- `MPVActivity.kt`: creates `LingoController`, passes keys to it, destroys it
- `MPVActivityLifecycle.kt`: `lingo.onPlayerInitialized()`
- Settings: `ShellNavigationState.kt` (the `LINGO` category), `ShellRailAdapter.kt`
  (its card), `ShellSettingsHost.kt` (opens `LingoPreferenceFragment`)
- Player AnkiDroid button: `res/layout/player.xml`, `PlayerUiCustomization.kt`,
  `PlayerUiCustomizationApply.kt`, `MPVActivityRefreshUI.kt`, `MPVActivityListenerSetup.kt`
- Updater: `AppUpdateTypes.kt` (the repository it asks), `AppUpdateVersioning.kt` (names of the APK files),
  `AppUpdateManager.kt` and `AppUpdateAvailability.kt` (off in debug builds)
- `AndroidManifest.xml`: AnkiDroid permission and package query
- `app/build.gradle`: last line `apply from: 'lingo.gradle'`
- `.gitignore`: allows the Lingo unit tests

The app name and the "Курл плеер" launcher banner live in `app/src/debug/res/` and
`app/src/release/res/`, which override upstream's resources without editing them.

After the rebase, build, run the checks above and install.

## 6. Releases

Pushing a version tag makes GitHub build, sign and publish the APKs
(`.github/workflows/curl-player-release.yml`). The app then offers them under Settings → App updates.

### Once: the signing key

Android only installs an update signed with the same key as the installed app. **If the key is lost, nobody can
update: everyone has to uninstall and start again.** Keep the file and its password in a password manager.

```sh
keytool -genkeypair -keystore ~/curl-player-release.jks -alias curl-player \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Curl Player"
base64 -i ~/curl-player-release.jks | pbcopy      # copies the key for the first secret below
```

In the GitHub repository, Settings → Secrets and variables → Actions → New repository secret:

| Secret | Value |
|---|---|
| `CURL_KEYSTORE_BASE64` | paste what the second command copied |
| `CURL_STORE_PASSWORD` | the password you chose |
| `CURL_KEY_ALIAS` | `curl-player` |

### Each release

1. Raise `curlVersion` in `app/lingo.gradle`, for example to `0.1.1`, and commit.
2. Tag that commit with the same number and push both:

```sh
git push curl HEAD:main
git tag v0.1.1 && git push curl v0.1.1
```

The workflow stops if the tag and `curlVersion` differ, or a unit test fails. Published builds contain no Curl Cards
address: enter it on the device, in Settings → Language learning.

### A release build on your own machine

Put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `keystore.properties` in the repo root
(git-ignored), then `sh ./gradlew :app:prepareCurlRelease --console=plain -q`. The APKs land in
`app/build/outputs/curl-release/`. A local build includes `lingo.cardsUrl` from `local.properties`, so don't publish it.
With offline translation turned on (see section 2) the task stops; add `-PofflineTranslation=false`.

Releases install as **app.mpvnova.lingo** and debug builds as **app.mpvnova.lingo.debug**: two apps that share nothing.

### In place of upstream mpvNova

Some apps only offer mpvNova, by its app ID, as an external player. `-PasMpvNova` builds a release under that ID
(**app.mpvnova.player**), signed with this machine's debug key:

```sh
sh ./gradlew -PasMpvNova :app:assembleDefaultRelease --console=plain -q
```

Android refuses to install it over upstream mpvNova (another key): uninstall that first, which deletes its settings and
history. This build doesn't update itself; install the next one over it from the same machine. It is for your own
devices only: don't publish it.
