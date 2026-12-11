# Quiet Home

A small, fast home screen for Android TV. Made for TVs with little memory (it was built on a 1 GB
Haier Android TV 11), and it works on any Android TV or Google TV running Android 7 or newer.

- A large clock and date over a **background that follows the sun**: dawn and dusk come from today's sunrise and sunset where you are, with a slow fade between photos (or your TV's wallpaper, or plain dark)
- Focus rings and buttons take their **accent colour from the current photo**
- **Weather and time zone found automatically** from your internet connection, or for a city you type. Weather from [Open-Meteo](https://open-meteo.com) (free, no account), at most every 30 minutes and only while the home screen is open, with a heads-up like "Rain likely from 4 pm (70%)"
- A **dock** of your favourite apps. Hold OK on one to move, remove or hide it. The last four apps you opened sit beside it
- **Updates from the TV**: Quiet Home checks GitHub twice a day and shows "Update to …"; Android asks you to confirm before installing
- **All apps** one press down, as TV banner cards four across
- **Inputs** button that goes straight to HDMI, AV or the tuner, and a **Wi-Fi** button showing the network you're on
- **Now playing** card with cover art and play/pause/next for Spotify, YouTube and other apps
- No ads, no tracking, no accounts, no background services. Never lists factory or test menus

## Install

### On the TV (no computer)

1. Install **Downloader** from the TV's Play Store and allow it to install unknown apps.
2. In Downloader, enter:
   `https://github.com/VanskieW/quiet-tv-launcher/releases/latest/download/quiet-home.apk`
3. Install it, open **Quiet Home**, and press Home on the remote. If the TV asks which home app to use, pick Quiet Home and choose Always.

You can also download the APK on your phone from the [latest release](https://github.com/VanskieW/quiet-tv-launcher/releases/latest) and send it to the TV with an app like Send Files to TV.

### From a terminal

Turn on Developer options > USB debugging (and Network debugging, if there is one) on the TV. Then, on a computer with `adb` and `curl` on the same Wi-Fi:

```sh
curl -fsSL https://raw.githubusercontent.com/VanskieW/quiet-tv-launcher/main/install.sh | sh -s -- <tv-ip>
```

Or step by step:

```sh
curl -fL -o quiet-home.apk https://github.com/VanskieW/quiet-tv-launcher/releases/latest/download/quiet-home.apk
adb connect <tv-ip>:5555
adb install -r quiet-home.apk
adb shell cmd package set-home-activity io.github.vanskiew.quiettv/.MainActivity
```

### If Home still opens the TV's own launcher

Some TVs keep their stock launcher in charge. Disable it (this changes nothing permanently):

```sh
adb shell pm disable-user --user 0 com.google.android.tvlauncher            # Android TV
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx    # Google TV
```

Undo with `adb shell pm enable <same package>`. Always enable it again **before** uninstalling Quiet Home, or the TV is left without a home screen.

## Use

- **Location, weather and background:** hold the settings button at the end of the dock. Leave the city empty to detect it from your connection.
- **Settings button** (end of the dock): press for the TV's settings, hold for Quiet Home's own.
- **Move an app in the dock:** hold OK on it, choose Move, slide it with the left and right arrows, press OK to drop it.
- **Recent apps** (after the divider): hold OK on one to add it to the dock or remove it from recent.
- **Back** and **Home** return to the dock.

### Now playing and the Wi-Fi name

Android only shares what's playing with apps that have **notification access**, and the Wi-Fi network's name only with apps that have **location access**.

- Now playing: hold the dock's settings button > Now playing > Allow access. Many TVs hide that screen; then run
  `adb shell cmd notification allow_listener io.github.vanskiew.quiettv/io.github.vanskiew.quiettv.NowPlayingListener`
- Wi-Fi name: press the Wi-Fi button once and allow. If the name still doesn't show, turn Location on in the TV's settings.

### Updating from the TV

Press **Update to …** at the top of the home screen (or hold the settings button > Updates). The first time, Android asks you to allow Quiet Home to install apps. Many TVs hide that screen; then run once:
`adb shell appops set io.github.vanskiew.quiettv REQUEST_INSTALL_PACKAGES allow`

Quiet Home reads no notifications and never locates you with that permission; it only asks the media system what's playing while the home screen is open.

### Time-of-day photos

Put four landscape photos in [`app/src/main/assets/photos/`](app/src/main/assets/photos), named `dawn`, `day`, `dusk` and `night` (`.jpg`, `.webp` or `.png`). On GitHub: open that folder, **Add file > Upload files**, drop them in and commit; the next build includes them. Use 1280x720 or 1920x1080 photos under about 500 KB each, and only ones you may share (your own, or free-licence ones from Unsplash or Pexels). Until a photo is there, a drawn scene stands in.

## Privacy

With no city typed, Quiet Home asks [ipinfo.io](https://ipinfo.io) (falling back to [ipwho.is](https://ipwho.is)) for your approximate location, using your connection's public address, at most twice a day. Weather requests go to Open-Meteo with that location. Twice a day Quiet Home asks GitHub's public API for the latest release. Nothing else leaves the TV: no analytics, no accounts.

IP location can be off by a city or more, and a VPN moves it. Type your city in settings if it's wrong.

## Build it yourself

Every push to `main` builds a signed APK with GitHub Actions and publishes it as a release.
In a fork, add a `KEYSTORE_B64` repository secret (a base64 keystore, alias `tvhome`, password
`tvhome-local`) so updates install over each other; without it each build is signed with a
throwaway key.

Plain Java, no libraries: `gradle assembleRelease` with JDK 17 and the Android SDK.

## License

MIT
