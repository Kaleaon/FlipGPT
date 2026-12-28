# FlipGPT

**A D-pad and feature-phone fork of [WebGPT](https://github.com/MrHuaweiFan/WebGPT), built for
keypad phones like the Schok SC3218 (Android 8.1 Go, 480×800, no touchscreen, no long-press).**

FlipGPT loads the public `chatgpt.com` website inside an Android WebView and puts a keypad-first
control layer over it, on top of upstream WebGPT's WebView switcher, sharing, and download
handling. Nothing in the app requires touch, a swipe, or a long-press.

> **FlipGPT is an independent, unofficial client.** It is not affiliated with, endorsed by, or
> sponsored by OpenAI. It loads the public `chatgpt.com` website inside an Android WebView, the
> same way any general-purpose browser would. "ChatGPT" is a trademark of OpenAI.

- Package: `org.flipgpt.app` (installs alongside WebGPT, whose package is `org.webgpt.app`).
- Upstream: [MrHuaweiFan/WebGPT](https://github.com/MrHuaweiFan/WebGPT), MIT License — see
  [LICENSE](LICENSE). FlipGPT is a fork, not a rewrite; upstream attribution stays intact.
- Builds run on GitHub Actions (`.github/workflows/build-apk.yml`) and produce a debug APK
  artifact. There is no Play Store listing and no published release yet; APKs are delivered as
  direct files. CI builds stamp the run number and short commit into the version name
  (for example `1.1.0-ci123.abcdef0`), so an installed build can be named exactly from
  Settings → About.

## Keypad controls

| Key | What it does |
| --- | --- |
| Left softkey / Menu | Opens the FlipGPT menu (every action below lives there) |
| Right softkey / Back / End | Back: closes an open page menu, pauses typing, then page history, then exit |
| D-pad Up / Down | Scrolls the chat; steps through an open page menu instead |
| D-pad Left / Right | Moves the visible highlight between links, buttons, and fields |
| Center | Activates the highlighted item, or starts typing in a highlighted field |
| Call | Toggles voice mode where the page offers it |
| Search | Find in page |

The menu is long, so it remembers where you left it, wraps at both ends, page-jumps with
Left/Right, and has Recent actions, an A–Z list, and search-by-name doorways. **Keypad help**
in the menu documents every key in the app itself.

Highlights of the keypad layer:

- **Typing without touch.** Type a message, paste, clear, and send/stop from the menu; an
  optional multi-tap mode turns the digit keys into letters (abc/Abc/ABC/123) for phones whose
  IME only sends digits. An unsent draft is kept across restarts, and Back asks before leaving
  one behind.
- **Reading a long chat.** Jump to the latest/top, next/previous message, heading, code block,
  table, link, or image; find in page; text size and page zoom from the menu; read a message
  (or the whole chat) aloud; a buzz when a reply finishes.
- **Acting on a reply.** Copy, share, save, or print a message, section, code block, table,
  list, quote, paragraph, formula, or heading as text/PDF; regenerate; rate a reply; edit your
  own sent message — including controls the page only shows on hover.
- **Chats.** New chat, temporary chat, chat list, search chats, choose model, this chat's
  options (rename/archive/delete/share), bookmarks for chats you return to, share or save the
  whole conversation as text.
- **Images without long-press.** Image actions (share/save) are a menu entry, not a touch
  gesture.
- **Settings in the app.** Settings opens from the menu — no Android Settings → Apps gear
  hunt — and every settings row and the WebView provider picker are D-pad operable with a
  visible focus highlight. Check for updates there downloads a newer GitHub release only after
  asking, and verifies package, version, and signing certificate before offering to install.
- **Staying signed in.** Cookies and site storage persist across restarts; sign-in popups are
  handled in-app and trapped to the keypad like the main page.

## Inherited from WebGPT

- **WebView switcher.** Choose between 13 WebView providers (Android System WebView, Chrome
  channels, Thorium, Mulch, Huawei WebView, Amazon WebView) with a built-in downloader tab —
  the GMS-free value of the upstream app. If the app crashes 3 times in a row, it sends you to
  Settings so you can pick another WebView.
- **Privacy.** Third-party cookies are blocked on the main page; sign-in popups keep them so
  Google sign-in can work. Camera and microphone permissions are requested only when the site
  asks for them.
- **Sharing.** Share text or files to FlipGPT from any app; shared text is copied for pasting
  and files are attached to the chat. "Ask FlipGPT" in the text-selection menu does the same.
- **Downloads.** Generated files, PDFs, and exports land in the `Download` folder.
- **Links** to other sites open in your default browser.

## Known limitations

- **Google sign-in** is sometimes blocked by Google in Android WebViews ("browser or app may
  not be secure"). Email sign-in is the fallback, and trying another WebView can help.
- **Voice dictation** may refuse to start even with permissions granted; switching WebView can
  fix it.
- **On-device verdicts gate claims.** FlipGPT is developed against CI builds; behaviour on a
  given flip phone (its IME, WebView version, softkey delivery) is only proven on that phone.

## For developers

| Document | What it covers |
| --- | --- |
| [BUILD.md](BUILD.md) | How to build and sign the app |
| [WEBSITE_SPECIFICS.md](WEBSITE_SPECIFICS.md) | Everything specific to `chatgpt.com`, and a porting guide |
| [WEBVIEW_SWITCHER.md](WEBVIEW_SWITCHER.md) | How the in-app WebView switcher works |

Tech stack: Kotlin, Material 3, AGP 8.2.2, Gradle 8.5, JDK 17+, compileSdk 34, minSdk 21,
targetSdk 34, androidx.recyclerview, androidx.webkit, androidx.core-splashscreen. No Play
Services. The keypad layer lives in `KeypadLayer.kt` with pure, JVM-tested decision helpers
beside it (`KeyRouting`, `MenuCursor`, `MultiTap`, and friends).

F-Droid / Fastlane metadata lives under `fastlane/metadata/android/en-US/`; the changelog for
a release is `changelogs/<versionCode>.txt`. The screenshots and icon there are still
upstream WebGPT's, pending captures from a real keypad phone.

## Credits

- [WebGPT](https://github.com/MrHuaweiFan/WebGPT) by MrHuaweiFan — the upstream app this forks.
- Based on the [webapp](https://github.com/wskang12138/webapp) template by `wskang12138`.
- Inspired by [duckAssist](https://github.com/diekaiju/duckAssist).
- The WebView switcher is reverse-engineered from Better xCloud.

## License

FlipGPT is free software under the [MIT License](LICENSE), as is upstream WebGPT.
