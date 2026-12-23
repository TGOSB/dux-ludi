# Dux Ludi

A free game guide reader for Android, made for two-screen handhelds such as the AYN Thor. The name is Latin for "guide of the game".

- Keeps guides by game: TXT, HTML, PDF, CBZ, XLSX and pictures
- Reflows old fixed-width text guides to fit the screen, and leaves maps and tables as they were
- Finds sections, searches, bookmarks, and remembers your place
- Draws, circles and labels things on maps, PDFs and comics
- Detects the game you are playing from RetroArch, Cocoon or Android, and opens its guide
- Ten themes, including one that is pure black for OLED screens
- Saves guides from the web for reading offline, including guides spread over several pages
- Opens on the smaller screen, and leaves the controller with the game while you read
- No accounts, no ads, no tracking. The app only uses the internet when you browse for a guide, and what it reads to detect games stays on your device

## Build

You need JDK 21, Gradle 9.6 or newer and the Android SDK (platform 37.2).

    gradle :app:testDebugUnitTest :app:assembleRelease

Without your own key the APK is signed with your machine's debug key. To use a lasting key, set `DUXLUDI_KEYSTORE` to a
PKCS12 file holding a key named `duxludi`, and `DUXLUDI_KEYSTORE_PASSWORD` to its password.

`screentest` is a small separate app that shows which screen receives the controller's buttons.

Guides belong to the people who wrote them. Save them for your own use and don't share the copies.

## License

Dux Ludi is under the [MIT license](LICENSE). The toolbar icons in `app/src/main/java/app/duxludi/Look.kt` use paths from
Google's [Material Icons](https://github.com/google/material-design-icons), which are under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
