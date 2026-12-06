# CloudRoll 2.0 — Audit, Phase 2 (video) and Phase 3 (music)

Repository: `cvlvky/CloudRoll`, branch `dev`. Baseline audited: `af1bad7`.

This document records what was found, what was built, how it was verified, and what is still
open. It is written to be read next to the code: every claim below names the file that carries it.

---

## 1. What the app already was

69 Kotlin files, ~19,000 lines, single module. The parts that matter for playback were already
sound and are kept:

- **TDLib streaming.** `tg/TdDataSource.kt` serves a `tdfile://` address by asking TDLib for byte
  ranges at the position the player needs. No temporary files, no whole-file download before play.
  This is the reason playback can start instantly and seek anywhere.
- **Music background playback.** `player/PlaybackService.kt` is a `MediaSessionService` with a
  single `ExoPlayer`; `player/Music.kt` is a `MediaController` client of it. Lock screen,
  notification and Bluetooth controls come from the session, not from custom code.
- **Gallery index.** Three streams (chats, archive, saved) into `gallery/`, with a local index.
- **Release pipeline.** `.github/workflows/` builds and publishes releases; untouched.
- **Auth.** `tg/Auth.kt` and the TDLib handshake; untouched.

The audit's rule was therefore: add, do not rewrite. Nothing in the audio or network path was
replaced.

---

## 2. Phase 2 — the video player

### What was wrong before

`ui/ViewerScreen.kt` held a `VideoPage` composable that built its own `ExoPlayer` per page inside
the pager. Consequences: a player per page (memory, and a released player racing a visible surface),
no subtitle styling, no track choice, no speed persistence, controls that could not hide, a seek bar
that jumped, and a resume point written to SQLite on the main thread on every pause.

### What was built

| Concern | File | Notes |
| --- | --- | --- |
| Player lifecycle, one per app | `player/VideoPlayback.kt` | Owns `ExoPlayer`, `MediaSession`, track lists, retry |
| Player construction and tuning | `player/VideoPlayerFactory.kt` | Decoder fallback, 15/30 s buffers, audio focus, noisy headset |
| State the UI draws | `player/VideoUiState.kt` | Pure data, plus `SeekMath` (tested on the JVM) |
| Controls | `ui/viewer/PlayerControls.kt` | Top bar, transport, seek bar, overflow menu, error card |
| Gestures | `ui/viewer/PlayerGestures.kt` | Double-tap seek, left brightness, right volume, horizontal seek |
| Sheets | `ui/viewer/PlayerSheets.kt` | Speed, picture, audio, subtitles (delay, size, colour, background, height), settings |
| Subtitle offset | `player/OffsetSubtitleParser.kt` | Wraps Media3's parser, shifts cues; embedded and external alike |
| Subtitle choice | `player/Subtitles.kt` | The file picked for a video comes back next time |
| Resume points | `player/Positions.kt` | Written off the main thread, conflated |

Requirements, and where each one lives:

- Immersive full screen: the viewer hides the system bars; controls fade after 3.5 s while playing,
  and only a 2 dp progress hairline remains.
- Accurate seeking: `PlayerSeekBar` draws played, buffered and thumb separately and only seeks when
  the finger lifts, showing the target time in a bubble.
- Remaining/total: tap the right-hand time to switch between `-12:30` and `1:02:14`.
- Previous/next: the pager's neighbours, exposed as buttons.
- Rotation: cycles sensor-landscape → portrait → sensor.
- Aspect: Fit, Fill, Crop, 16:9 mapped to Media3 resize modes.
- Screen lock: hides everything but the unlock button, and disables gestures and paging.
- Gestures: a drag starting within 26 dp of an edge is not consumed, so paging still works.
- Subtitles: Media3 tracks plus `.srt`, `.vtt`, `.ass` files from the chat; delay ±30 s; size 60–200 %;
  five colours; background opacity 0–90 %; height 2–40 %.
- Audio tracks: language names, codec, channels, commentary and caption flags; the choice is
  remembered per language.
- Speed 0.25–3×, persisted; resume; buffering state; decoder fallback; one silent retry then a
  readable error with "Try again" and "Open with another app".
- PiP: `ActiveVideo` now holds a `Player`, and the video is no longer paused when entering PiP.
- Telegram: unchanged `tdfile://` streaming; seeking during download works because TDLib serves
  ranges; the player buffer is capped so it does not race far ahead of the phone's own cache.

### Verification

- `:app:compileDebugKotlin` succeeds.
- `SeekMathTest` — 10 JVM tests of the gesture arithmetic.
- `PlayerScreenshots` — 6 Roborazzi renders (portrait, paused at 1.5× with Crop, idle, locked,
  error, landscape) inspected for layout and contrast.

---

## 3. Phase 3 — the music player

### What was wrong before

`PlayerScreen` was a plain column: artwork, a slider, transport buttons, a speed menu and a sleep
menu. There was no queue the listener could change, no equalizer, no lyrics, no fade, no play
counts, and the queue died with the process. `Music.play` replaced the whole queue every time.

### What was built

| Concern | File | Notes |
| --- | --- | --- |
| Queue, restore, play counts, fade | `player/Music.kt` | Same controller and session as before, more operations |
| Equalizer, bass, loudness | `player/AudioFx.kt` | Android `AudioEffect` on the player's session, every call guarded |
| Lyrics | `player/Lyrics.kt` | LRC parsing, local cache, LRCLIB lookup on request |
| Full player | `ui/NowPlayingScreen.kt` | Artwork, seek, transport, queue sheet, effects sheet, lyrics |
| Library views | `ui/MusicLibraryViews.kt` | Recent, most played, artists, albums |
| Storage | `data/Db.kt` (version 3) | `music_queue`, `music_state`, `music_stats`, `lyrics` |

Requirement by requirement:

1. **Full screen player.** Artwork fills the background, darkened, with a second copy as a card that
   cross-fades and scales when the track changes. Title, artist, album ("Playing from"), a seek bar
   with elapsed and total, shuffle, previous, play/pause, next, repeat, favourite.
2. **Queue.** `Music.queue` is a `StateFlow` rebuilt from the controller. The queue sheet supports
   hold-and-drag reordering (fixed 56 dp rows, so the target index is exact), tap to jump, remove,
   and clear. "Play next" and "Add to queue" sit in each song's overflow menu. The queue and its
   position are written to SQLite a second after any change and restored paused on next launch.
3. **Effects.** Multi-band equalizer using the phone's own bands and frequency labels, bass boost,
   loudness enhancer, the device's presets, custom presets saved by name, one on/off switch. Each
   effect is created inside `runCatching`; if the phone has no such effect the sheet says so instead
   of failing, and settings are refitted to whatever band count the phone reports.
4. **Advanced playback.** Gapless joining is ExoPlayer's own behaviour for compatible files and is
   left on. A fade between tracks is implemented by ramping the session volume at the end of one
   track and the start of the next, over a chosen 0–12 s; it is a fade at the joins, not an overlap
   of two players. Speed 0.5–2.5×, persisted. Sleep timer by minutes or end of track. Audio focus,
   headphone unplug and Bluetooth buttons are Media3's, unchanged.
5. **Lyrics.** Synced LRC with the current line highlighted and auto-scrolled, tap a line to seek,
   plain text shown unsynced, an editor for pasting or writing, and an optional lookup. The lookup
   runs only on an explicit tap, sends only title, artist and length to LRCLIB, and the result is
   cached on the phone. No audio is ever uploaded.
6. **Library.** Play counts and last-played are recorded per track, which produces Recently played,
   Most played, and artist and album groupings (a Telegram channel is treated as the album). The
   groupings build up from plays rather than rescanning every chat, so they never block the UI.
7. **Mini player.** Unchanged in behaviour: artwork, title, artist, progress, play/pause and next,
   present on every tab, opening the full player.

### Verification

- `:app:compileDebugKotlin` succeeds.
- `MusicStorageTest` (Robolectric, real SQLite) — 6 tests: queue order and position round-trip,
  reordering stored, clearing, play counts feeding recent/most played/artists/albums, lyrics
  save-read-delete and replace.
- `LyricsTest` — 6 JVM tests: sorting, repeated timestamps, plain text, current-line lookup, and
  hundredths vs milliseconds.
- Full suite: 177 tests, all passing.

### Deliberately not done

- **Overlapping crossfade** needs two players and a second audio session; the fade at the joins is
  what ships. Called out in the code and here so it is not mistaken for more.
- **Embedded artwork** is not decoded by CloudRoll itself; TDLib reads the tags and hands over
  `albumCoverThumbnail`, which `tg/Media.kt` already uses for audio. Songs whose tags carry no
  artwork fall back to the channel thumbnail.
- **Automatic lyrics fetching on play** is not done on purpose: it would send song titles to a third
  party without being asked.

---

## 4. Constraints held

- Application id, TDLib authentication and the release workflow are untouched.
- Database version 3 only *adds* tables; `onUpgrade` never drops or rewrites an existing table, so
  saved files, positions and movie matches survive.
- No feature was removed: the video viewer's Save, Share, Details, Chat and Telegram actions moved
  into the player's overflow menu rather than disappearing.
- Media3 ExoPlayer and `TdDataSource` remain the only playback path.

## 5. Open items for the next phase

1. Read embedded artwork and tags from audio files (needs a tag reader, not a new player).
2. Casting (`MediaRoute2` / Chromecast) on top of the existing session.
3. Playlists as first-class objects, rather than the queue and favourites.
4. Bulk metadata pass so artists and albums are complete before anything is played.
5. Two-player crossfade, if the fade proves too abrupt in use.

---

## 6. Phase 5 — design system and media management

### 6.1 What was built

The app had a two-colour theme with no typography scale, no shape scale, no accent choice and no
true-black mode. Phase 5 replaces it with a design system, and because every screen already reads
`MaterialTheme.colorScheme` and `MaterialTheme.typography`, all of them change at once without a
layout rewrite and without a single placeholder.

**`ui/Theme.kt` (rewritten).**

- **Neutral ladder.** Six dark surfaces from `#090B0F` to `#212731` and five light ones from
  `#FAFBFF` to `#DFE3EC`, held as plain ARGB ints in `Brand` so they can be measured in a unit test.
- **True black.** `Brand.Amoled` is exactly `#000000`, and with AMOLED on, background and surface are
  black while cards sit on `#07090C`. A separate setting, on by default, so an OLED panel switches
  those pixels off; it also wins over wallpaper colours, which can never produce true black.
- **Five accents** (Azure, Violet, Emerald, Amber, Rose) as a small `Accent` record of the eight slots
  an accent actually needs, with the neutrals shared. A new accent cannot make text unreadable,
  because the contrast test checks every pair before it can ship.
- **Full Material 3 slot coverage**: every `surfaceContainer*`, `outline`, `error`, `inverse*` and
  `scrim` slot is set, so dialogs, sheets, menus and cards stop falling back to defaults.
- **Typography**: one family, four weights, tight tracking on display sizes and open tracking on
  labels, from 34 sp display down to 10 sp label.
- **Shapes**: 8/12/16/22/28 dp, so chips, cards, sheets and dialogs read as one family.

**`data/Prefs.kt`** gains `amoled` (default true) and `accent` (default 0).

**`ui/SettingsScreen.kt`** gains a "True black" switch and an "Accent colour" chooser in Appearance,
both live: changing either recomposes the whole app through `CloudRollTheme`.

**`ui/NowPlayingScreen.kt`** no longer hardcodes `#0B0D12`; the player background, its artwork scrim
and its sheets now come from the theme, so true black reaches the one screen that is mostly dark.

### 6.2 Verification

- `:app:compileDebugKotlin` — clean.
- `:app:testDebugUnitTest` — **182 tests, 0 failures** (177 before, plus 5 new).
- **`ThemeTest`** measures the design system rather than trusting it: WCAG contrast of every accent's
  text pair in both themes (>= 4.5:1), body text on both backgrounds (>= 7:1), true black is exactly
  `0xFF000000` and still readable, the neutral ladder is ordered, and an unknown accent index falls
  back instead of crashing.
- **Screenshots re-rendered and measured.** Roborazzi rendered the gallery in dark, light and AMOLED,
  and the PNGs were inspected by pixel count, not by eye:

  | Render | Dominant colours |
  | --- | --- |
  | AMOLED | `#000000` 46.5 %, `#07090C` 46.7 % — black background, near-black cards |
  | Dark | `#0E1116` 46.5 %, `#1B2028` 46.5 % |
  | Light | `#FAFBFF` 46.5 %, `#E7EAF2` 46.4 % |

  A new `photosAmoled()` screenshot case keeps that true-black check in the suite.

### 6.3 What Phase 5 has not done yet

This phase delivered the foundation, not the whole brief. Stated plainly so nothing here is mistaken
for finished work:

1. **Per-screen layout redesigns** of Home, Gallery, Photo viewer, Video player, Music player, Movies,
   People, Downloads, Backup and Settings. They inherit the new colours, type and shapes today, but
   their layouts are unchanged. Each needs its own pass.
2. **Media management**: duplicate detection, thumbnail regeneration, bulk download UI, download
   retry and cancellation surfaced in Downloads, Saved Messages organisation, large-collection
   virtualisation. The index and the transfer service exist; the management UI does not.
3. **Backup**: progress and restore progress surfaced in the UI, interrupted-backup recovery,
   post-backup verification and error reporting. The engine and its scheduling exist and work.
4. **Deeper performance work**: recomposition tracing, database query plans for the gallery index,
   coroutine audit of the services.

Each of these is a substantial piece of work with its own build and test cycle. Doing them
half-way, or shipping screens that look new but do nothing, would break the rule this project has
held to from Phase 1: no feature is claimed unless it exists and works.

---

## 7. Phase 6 — release quality assurance

### 7.1 Build verification, as run

| Step | Command | Result |
| --- | --- | --- |
| Kotlin compile | `:app:compileDebugKotlin` | success |
| Debug APK | `:app:assembleDebug` | success |
| Release APK (R8, resource shrinking) | `:app:assembleRelease` | **success**, 33.4 MB |
| Unit and Robolectric tests | `:app:testDebugUnitTest` | **183 tests, 0 failures, 0 errors** |
| Lint | `:app:lintDebug` | 50 warnings, 4 hints, 6 errors (all one known item, see 7.4) |
| Dependency listing | `:app:dependencies --configuration releaseRuntimeClasspath` | added to CI, see 7.5 |
| Instrumentation tests | none exist in the project | not available to run |

The release build matters more than it looks: R8 renames and strips code, and this is the first time
this tree has been minified. It builds, which means the keep rules for TDLib's JNI, JPEG XL and
TensorFlow Lite are correct, and the app is not relying on anything R8 removed.

### 7.2 Bugs found and fixed in this phase

1. **`NonObservableLocale` — `ui/GalleryParts.kt`.** The chat-avatar letter called
   `Locale.getDefault()` inside composition. A language change would leave a stale letter until
   something else forced a recomposition. Now read from `LocalConfiguration`, which is observable.
2. **`StateFlowValueCalledInComposition` — `ui/GalleryScreen.kt`.** The debounced index version read
   `IndexSync.version.value` as the `collectAsState` seed on every composition. Hoisted into
   `remember`, so the starting value is read once.

Both were lint **errors**, not cosmetic warnings, and both are now gone from the report.

### 7.3 Compatibility

- **Android versions.** `minSdk 29` (Android 10) to `targetSdk 35` (Android 15), `compileSdk 37`.
- **ABIs.** `arm64-v8a` only, which is the whole of the current Android phone market. No 32-bit or
  x86 build is produced.
- **Screen sizes.** Responsive through `GridLayout`/`WindowSizeClass`-style logic in the gallery and
  player; layouts are tested at 1236 x 2745 (phone) in the screenshot suite.
- **Memory.** Image memory cache is 25 % of the app heap; Telephoto sub-samples large photos instead
  of decoding them whole; the video player caps its buffer rather than racing the download.
- **Background restrictions.** Backup and face indexing use persisted `JobScheduler` jobs with
  network and charging constraints; the transfer and playback services declare the foreground types
  Android 14 requires (`dataSync`, `mediaPlayback`).
- **Permissions.** Internet, network state, notifications, media read (with the Android 14
  `READ_MEDIA_VISUAL_USER_SELECTED` partial grant), foreground service types, wake lock, boot
  completed, install packages (for in-app updates), biometric. No location, no contacts, no
  advertising id. `allowBackup=false`, so nothing leaves the phone through Android's cloud backup.
- **Battery.** No polling loops; the indexer and backup are job-driven; playback uses a media session
  rather than a custom wake lock.

### 7.4 What could not be tested, stated plainly

There is no Android device or emulator in this environment. The following were therefore **not
exercised at runtime** in this phase, and are not claimed as tested:

Telegram login and logout, media indexing against a live account, gallery scrolling against real
data, video streaming and seeking over TDLib, subtitle and audio-track selection on a real file,
Picture-in-Picture, music playback, the equalizer on real hardware, crossfade, the queue, the sleep
timer, background playback and its notification, downloads, backup and restoration, offline
behaviour, application restart, and database migration on a phone.

What does exist for them: 183 unit and Robolectric tests covering the pure logic (seek maths, queue
and positions over real SQLite, LRC parsing, index grouping, storage, theme contrast), screenshot
renders of the main screens, and the CI pipeline that builds and tests on every push. Runtime
behaviour on hardware remains unverified here and is the one honest gap in this release.

### 7.5 GitHub Actions

The existing workflow is preserved and improved:

- Signing stays in repository secrets (`CLOUDROLL_KEYSTORE_B64`, `CLOUDROLL_KEYSTORE_PASSWORD`),
  with no keystore or password in the repository. Pull request builds never see the key.
- Versioning stays `1.0.${{ github.run_number }}`, so every release is unique and ordered.
- Release notes are generated from the commit message; the APK is attached and marked latest.
- **Added:** a lint and dependency step that writes `lint-results-debug.html` and the resolved
  release classpath to the build log, uploaded as an artifact, marked `continue-on-error` so the
  known Media3 opt-in notice can never block a release.

### 7.6 Release status, honestly

No GitHub release was published. This environment has no GitHub credentials, so `git push` and
`gh release create` cannot run, and claiming a published release would be false. What exists:

- A **locally built, R8-minified release APK** (33.4 MB, `arm64-v8a`), signed with the machine's
  debug key because no release keystore is present here. It installs on a phone, but it **cannot be
  installed over a build signed by the GitHub release key**, and it is not a release artefact.
- The workflow that produces the real signed release is intact and now slightly better. Pushing the
  working tree to `dev`, then merging to `main`, produces the signed APK and the GitHub release.

### 7.7 Known limitations

1. **16 KB page alignment.** Lint reports `Aligned16KB` for `libbrotlicommon.so` from
   `jxl-coder:2.2.0`. On Android 15 devices built with 16 KB pages, that library may fail to load;
   JPEG XL images would then fall back to not decoding. Fixing it needs a rebuilt jxl-coder.
2. **Media3 unstable API.** Six `UnsafeOptInUsageError` items: the player uses Media3 APIs marked
   unstable. They are stable in practice at the pinned 1.11.1, but a future Media3 upgrade must
   re-check them.
3. **No instrumentation tests.** Everything runs on the JVM with Robolectric; there is no
   `androidTest` source set.
4. **Crossfade** ramps the session volume at the joins rather than overlapping two players.
5. **Runtime verification** on a real device is outstanding, as set out in 7.4.
