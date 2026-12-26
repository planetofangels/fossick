# Fossick

Circle something on your screen to search it, translate it or copy its text. Also recognizes songs. No Google services needed.

Fossick /ˈfɒsɪk/ means to rummage around for something, mostly for gold.

- Tap or circle a picture: Duck.ai explains what's in it, TinEye and Google find where it's from. Bing, Yandex and Brave Leo can be turned on in the settings
- Translate the whole screen or your own text without internet
- Hold on text to copy it
- Find out which song is playing, from the microphone or the phone's own sound
- Search with DuckDuckGo or Startpage
- Send any of it through Tor

Needs Android 11+ and a 64-bit ARM phone. Tested on GrapheneOS. Beta, expect bugs.

## Setup

Install the APK, open it and follow the steps. At the end you can try it on a duck.

Fossick opens when you swipe up from a bottom corner. With 3 buttons, hold the home button. Holding the bar at the bottom works too, but needs the accessibility permission. It's only used to put a small touch area over the bar and can't read your screen.

## What gets sent where

Nothing is sent by just opening the app, and there is no tracking. The app is open source, the services it uses are not:

- Circling a picture opens Duck.ai with the picture attached. It's only asked once you press Ask. If you circle mostly text, it waits for you to choose.
- The other sites get the picture when you open their tab.
- Music detection sends a fingerprint of the sound to Shazam, not the recording.
- Languages come from Mozilla, the list of AI models from Duck.ai, both only when you ask for them.

Cookies and site data are deleted before every search. Found songs are saved on the phone until you delete them.

These services don't officially support this and can break it at any time. Not affiliated with any of them.

## Build

```
./gradlew assembleRelease
```

The translation engine is included. To build it yourself, run `engine/build.sh`.

## License

GPL-3.0. The licenses of everything it's built on are in the app under Settings, Licences.

Duck photo by Wilfredo Rodríguez, CC0.
