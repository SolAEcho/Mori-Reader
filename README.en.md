# Mori Reader

[简体中文](README.md) | **English**

A Markdown and Mermaid reader for Android. Open a folder, read it in its original structure, and pick up each document at the paragraph where you left off.

**[Download the latest APK](https://github.com/SolAEcho/Mori-Reader/releases/latest)** · Requires Android 11 or later

> The app's interface is currently in Simplified Chinese only.

## Features

- **Browse by folder**: keeps your directory structure, supports hidden folders starting with `.`, and lets you add several libraries.
- **Remembers your place**: positions are saved by paragraph and survive renaming or moving a file.
- **Full rendering**: tables, math (KaTeX), syntax highlighting, Mermaid diagrams, and common Obsidian syntax (wikilinks, embeds, callouts, highlights, tags, footnotes).
- **Viewer**: open a table, image, diagram, code block or formula full screen to zoom, pan and rotate. Wide tables can be read sideways even with the phone locked to portrait.
- **WebDAV sync**: one-way sync of a server folder to your phone, readable offline.
- **Search**: searches file names and contents, and jumps to the matching passage.
- **Reading appearance**: white, paper and black themes, adjustable font size, line height and margins, with Noto Serif SC built in.
- **Open from other apps**: open a single file in Mori Reader from a file manager or another app.

Supported formats: `.md` `.markdown` `.mmd` `.mermaid`, plus `.txt` `.csv` `.tsv` `.svg` `.png` `.jpg` `.webp` `.gif`. The second group is hidden from the file tree by default and can be turned on in Settings (设置).

## Install and use

1. Download the APK from [Releases](https://github.com/SolAEcho/Mori-Reader/releases/latest) and open it on your phone. Android may ask you to allow installs from unknown sources.
2. Go to Library (书库) and add a folder on your phone, or enter a WebDAV server address and account.
3. Pick a document and start reading. Tap the screen to show or hide the top and bottom bars.

## Permissions and privacy

- **Read-only**: the app never modifies your files and never writes to the WebDAV server.
- **All files access**: used only to read folders on your phone, including hidden ones. It isn't needed if you only use WebDAV or open files from other apps.
- **Network**: used for WebDAV sync and for remote images in documents. Remote images can be turned off in Settings.
- **Passwords**: WebDAV passwords are stored encrypted on the phone and excluded from system backups.

Reading positions stay on the device and aren't synced between devices.

## Development

These documents are in Chinese:

- Technical plan: [docs/technical-plan.md](docs/technical-plan.md)
- Glossary: [GLOSSARY.md](GLOSSARY.md)
- Decision records: [docs/adr/](docs/adr/)

### Setup

You need JDK 17, Node 22 or later, and the Android SDK. Set the SDK path in `local.properties` at the repo root (Android Studio creates it when you open the project).

```powershell
cd reader-web; npm ci; cd ..
```

### Common commands

| Purpose | Command |
|---|---|
| Install the debug build on a phone | `.\gradlew installDebug` |
| Build the release version | `.\gradlew assembleRelease`; the APK is in `app/build/outputs/apk/release/` |
| Native unit tests | `.\gradlew testDebugUnitTest` |
| Work on the document page in a browser | `cd reader-web; npm run dev`, then open <http://127.0.0.1:5173/> |
| Document page unit tests | `cd reader-web; npm test` |
| Browser tests and screenshots | `cd reader-web; npm run e2e`; screenshots go to `test-results/` |

adb is in the SDK's `platform-tools` directory.

### Release signing

The key and passwords live outside the repo, in `C:\Users\<username>\.mori-reader\`: `mori-reader.jks` and `keystore.properties`. **Back up the whole folder.** Without it, new versions can't be installed over existing ones, only after uninstalling. If the folder is missing, release builds are unsigned and can't be installed.

Before releasing a new version, increase `versionCode` by 1 in `app/build.gradle.kts` and update `versionName`.

### Use the document page from your computer on the phone

1. Run `npm run dev` and `adb reverse tcp:5173 tcp:5173`.
2. In the debug build's Settings, turn on "使用电脑上的正文网页" (use the document page from the computer), then open a document.

Changes to `reader-web/src` then reload immediately. Open `chrome://inspect` in desktop Chrome to inspect the page on the phone.

### Change colors

Edit only `design/tokens.json`, then run `cd reader-web; npm run tokens` to update both the CSS and the Kotlin code.

## License

Released under the [MIT License](LICENSE). Bundled third-party software and fonts keep their own licenses, listed in the app under Settings (设置) → 开源许可.
