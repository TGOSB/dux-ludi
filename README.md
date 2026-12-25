# Dux Ludi

A free game guide reader for Android, made for two-screen handhelds such as the AYN Thor. The name is Latin for "guide of the game".

- Keeps guides by game: TXT, HTML, PDF, comics (CBZ, CBR, CB7 and CBT), XLSX and pictures
- Reflows old fixed-width text guides to fit the screen, and leaves maps and tables as they were
- Finds sections, searches, bookmarks, and remembers your place
- Draws, circles and labels things on maps, PDFs and comics
- Detects the game you are playing from RetroArch (also when Avalon or another launcher starts it), Cocoon or Android, and opens its guide
- Fifteen themes, including one that is pure black for OLED screens
- Works with the controller: buttons for pages, sections, contents and bookmarks, and the stick to scroll
- Finds box art for your games, and shows the library as covers or as a list
- Keeps links to wikis and other pages next to your guides
- Shows Reddit's r/SBCGaming Game of the Month, and adds the game to your library
- Shows your RetroAchievements progress beside your guides
- Finds scanned manuals at the Internet Archive for more than 50 systems, and can get them for all your games at once
- Shows what your own [RomM](https://romm.app) server knows about a game, and uses its covers, manuals and walkthroughs. It
  never downloads the games
- Translates text and web guides on the device, and can keep the translation as its own guide
- Answers questions from the open guide, with your own Claude or Gemini key or a model on your own computer. Claude can also
  search the web if you turn that on
- Saves guides from the web for reading offline, including guides spread over several pages
- Goes to your preferred guide site when a game has no guides yet, and can save the guide you open there by itself, or
  download the game's manual
- Can download its own updates, and asks before installing them
- Opens two guides side by side in their own windows
- Opens on the smaller screen, and leaves the controller with the game while you read
- Speaks English, German, Spanish, French, Italian, Polish, Portuguese and Turkish
- No ads, and no account needed

## Privacy

Dux Ludi has no server and no statistics of its own. It goes online when you browse for guides, manuals or
the Game of the Month, and for the parts you use or turn on:

- **Covers** come from RetroArch's collection. GitHub gets the system you choose and jsDelivr the covers you are shown.
  ScreenScraper is a second source once you type in a developer ID, which it gives out on its forum. It gets the game's
  name and the passwords you typed.
- **Check for updates** asks GitHub for the newest release. That happens only when you press it, or twice a day if you turn on
  automatic downloads. Installing always asks first.
- **RetroAchievements** gets your user name and key.
- **RomM** is your own server. It gets the names of your games, and a token that only needs to read (`roms.read`).
- **Answers** send your question and the closest parts of the guide to the service you chose.
- **Translation** runs on the device with Google's ML Kit. It downloads languages from Google and
  [reports usage statistics](https://developers.google.com/ml-kit/android-data-disclosure) to Google, but not until you turn it on.

What the app reads to detect games stays on the device. The keys you type in are stored only on the device and sent only to
the service they belong to.

## Build

You need JDK 21, Gradle 9.6 or newer and the Android SDK (platform 37.2).

    gradle :app:testDebugUnitTest :app:assembleRelease

That makes an app for arm64 devices. Add `-Puniversal` for one that also runs on 32-bit ARM and x86-64.

Without your own key the APK is signed with your machine's debug key. To use a lasting key, set `DUXLUDI_KEYSTORE` to a
PKCS12 file holding a key named `duxludi`, and `DUXLUDI_KEYSTORE_PASSWORD` to its password.

`screentest` is a small separate app that shows which screen receives the controller's buttons.

The app's texts are in `app/src/main/assets/languages`, one file per language, with the English text as the key. Claude wrote
the translations and no native speaker has checked them yet, so corrections are welcome.

Guides belong to the people who wrote them. Save them for your own use and don't share the copies.

## License

Dux Ludi is under the [MIT license](LICENSE). The toolbar icons in `app/src/main/java/app/duxludi/Look.kt` use paths from
Google's [Material Icons](https://github.com/google/material-design-icons), which are under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

CBR files are opened with [libarchive-android](https://github.com/zhanghai/libarchive-android), which is under the Apache
License 2.0, and [libarchive](https://libarchive.org), which is under the BSD license.

Translation uses Google's ML Kit, which the MIT license doesn't cover. It comes under
[Google's own terms](https://developers.google.com/ml-kit/terms).
