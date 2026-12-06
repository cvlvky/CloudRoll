# Open-source integration — CloudRoll 2.0, Phase 4

Branch `dev`. Every version below was read from `app/build.gradle.kts` in this tree, not from
memory. Where a number is an estimate it says so; where it was measured it says how.

---

## 1. What is already in the app

| Library | Version in the app | Role | Licence |
| --- | --- | --- | --- |
| AndroidX Media3 (`media3-exoplayer`, `media3-ui`, `media3-session`) | 1.11.1 | Player, media session, subtitles, track selection | Apache 2.0 |
| Coil 3 (`coil-compose`, `coil-network-okhttp`, `coil-gif`, `coil-svg`) | 3.6.3 | All image loading, memory cache, animation, SVG | Apache 2.0 |
| Telephoto (`zoomable-image-coil3`) | **0.19.0** (was 0.16.0) | Pinch-zoom and sub-sampled photo viewing | Apache 2.0 |
| TDLib via `dev.g000sha256:tdl-coroutines` | 15.0.0 | Telegram client and file access | TDLib: BSL-1.0; wrapper: Apache 2.0 |
| jxl-coder | 2.2.0 | JPEG XL decoding | Apache 2.0 |
| profileinstaller | 1.4.1 | AOT profiles | Apache 2.0 |
| ML Kit face detection, TensorFlow Lite | 16.1.7 / 2.16.1 | On-device faces | Proprietary ML Kit / Apache 2.0 |

So four of the seven projects under review were already integrated before this phase, and one of
them (Media3) is the foundation the app is built on. Phase 4 is therefore an audit of currency plus
a small number of targeted changes, not a round of new dependencies.

---

## 2. Evaluation, project by project

### 2.1 AndroidX Media3 — already integrated, kept, current

- **Maintenance.** Stable 1.11.1 (25 November 2026); 1.12.0 is at release candidate. The app is on
  the current stable, not a stale one.
- **Licence.** Apache 2.0, no obligation beyond attribution.
- **Compatibility.** minSdk 21; the app is minSdk 29, compileSdk 37, Kotlin 2.x, JVM 17. No issue.
- **Size.** `media3-exoplayer` + `media3-ui` + `media3-session` contribute roughly 2–3 MB of dex;
  `media3-ui` is only used for `PlayerView`-free pieces, but it also carries the subtitle and track
  classes the player uses.
- **Native libraries.** None. Media3 decodes through the platform's MediaCodec, so no `.so` ships.
- **Duplicate?** It is the player. There is nothing to duplicate.
- **Verdict: keep as is.** No 1.12.0-rc upgrade: release candidates are not put into a shipping app
  for a version that changes nothing the app needs.

### 2.2 mpv — rejected

- **Maintenance.** Active (0.41.x line, releases through 2026).
- **Licence.** mpv is GPLv2-or-later. libmpv can be built LGPL, but the standard builds are GPL, and
  linking it makes the whole application GPL. CloudRoll is not currently GPL.
- **Compatibility.** No Maven artifact. It needs the NDK, a C toolchain, CMake and a per-ABI build
  kept in sync with upstream, and a JNI surface written by hand. Kotlin interop is not the problem;
  the build is.
- **Size.** Roughly 20–40 MB per ABI once libmpv and its FFmpeg are included (estimate; it depends
  on which decoders are compiled in). With four ABIs that is the difference between a 40 MB and a
  150 MB download.
- **Native libraries.** Yes: `libmpv.so` plus FFmpeg libraries per ABI.
- **Duplicate?** Completely. It is a second player with a second rendering path.
- **Why it would break things here.** The app's streaming depends on `TdDataSource`, a Media3
  `DataSource` that asks TDLib for byte ranges. Media3 accepts it directly. libmpv does not take a
  Media3 data source: it needs a custom `avio_alloc_context` bridge written in C, which means
  re-implementing the streaming path that currently works, and re-testing seeking while a file is
  still downloading.
- **Verdict: not integrated.** Nothing in the product needs mpv's renderer. The one thing mpv would
  add is libass-quality ASS subtitle rendering, which is covered below under FFmpeg.

### 2.3 FFmpeg — rejected

- **Maintenance.** Very active (7.x/8.x line).
- **Licence.** LGPL 2.1+ by default; GPL 2+ the moment `--enable-gpl` is used (x264 and friends). An
  LGPL build must keep the libraries dynamically linked and replaceable, which is a shipping
  constraint, not a checkbox.
- **Compatibility.** No official Android Maven artifact. Media3's `media3-decoder-ffmpeg` exists but
  is experimental and not published as a stable artifact; using it means building FFmpeg yourself.
- **Size.** A minimal decoder-only build is around 8–15 MB per ABI; adding libass and the extra
  demuxers pushes it higher (estimate).
- **Native libraries.** Yes, per ABI.
- **Duplicate?** For decoding, yes: the platform already decodes H.264, HEVC, VP9, AV1, VP8, MP3,
  AAC, FLAC, Opus and Vorbis through MediaCodec, which is what every Telegram video and song uses.
- **What it would genuinely add.** (a) libass: full ASS/SSA typesetting — karaoke timing, positioned
  signs, vector drawing. Media3's `SsaParser` handles text, timing and basic styling but not the
  full typesetting model. (b) Software decoding of exotic codecs (older RealMedia, some 10-bit
  profiles on devices without hardware support).
- **Verdict: not integrated.** A ~10–30 MB per-ABI increase to improve the rendering of a minority of
  subtitle files is the wrong trade for a client whose main job is playing Telegram media, and the
  experimental Media3 decoder is not something to ship. If full ASS ever becomes a real complaint,
  the honest route is a decoder-only FFmpeg build with libass, added behind an optional flavour —
  and this document is the place that decision would be recorded.

### 2.4 Coil — already integrated, current, unchanged

- **Maintenance.** 3.6.3 (18 September 2026), the current release.
- **Licence.** Apache 2.0.
- **Compatibility.** Kotlin 2.x, Compose, minSdk 21. Fine.
- **Size.** About 1 MB of dex for the modules in use.
- **Native libraries.** None.
- **Duplicate?** It is the only image loader; `ImageSupport` builds the single app-wide
  `ImageLoader` with GIF/WebP animation, SVG and JPEG XL decoders and a memory cache at 25 % of the
  app's heap.
- **Disk cache: considered and rejected.** Coil can keep a disk cache, and adding one is a two-line
  change. It is the wrong change here: every Telegram picture Coil loads is already a file TDLib has
  downloaded and cached on disk. A Coil disk cache would store a second copy of the same bytes,
  doubling the storage of the photo library to save a decode. The memory cache already prevents the
  expensive part (re-decoding while scrolling). Network posters from TMDB are small and few; they
  are re-fetched rarely enough that the trade does not justify doubling local storage.
- **Verdict: keep as is.**

### 2.5 Telephoto — already integrated, **upgraded 0.16.0 → 0.19.0**

- **Maintenance.** 0.19.0 (April 2026) is current; the app was on 0.16.0.
- **Licence.** Apache 2.0.
- **Compatibility.** Compose 1.7+, Coil 3. The existing `ViewerScreen` code
  (`rememberZoomableImageState`, `rememberZoomableState(ZoomSpec(maxZoomFactor = 8f))`) compiles
  unchanged against 0.19.0 — verified by building this tree, not assumed.
- **Size.** A few hundred KB of dex.
- **Native libraries.** None; sub-sampling uses the platform's `ImageDecoder`.
- **Duplicate?** It is the zoom implementation; there is no second one.
- **Why upgrade.** Three minor versions of gesture fixes and sub-sampling improvements on the one
  screen that handles 50 MP originals. Same API, so no code churn and no risk to the viewer.
- **Verdict: upgraded, build and tests green.**

### 2.6 TDLib — already integrated, kept, streaming preserved

- **Maintenance.** TDLib is actively released; the app reaches it through `tdl-coroutines` 15.0.0,
  which tracks current TDLib.
- **Licence.** Boost Software License 1.0 — permissive, no copyleft, no attribution burden beyond
  the notice.
- **Compatibility.** Ships `libtdjson.so` per ABI; the wrapper is Kotlin coroutines over the JSON
  interface.
- **Size.** The largest native component in the app by far (roughly 10–20 MB per ABI). It is already
  paid for and is not part of any decision here.
- **Duplicate?** It is the client. Nothing replaces it.
- **Verdict: untouched.** `TdDataSource` continues to serve `tdfile://` ranges to Media3, which is
  the reason playback starts before a file has finished downloading and seeking works mid-download.

### 2.7 AndroidX WorkManager — evaluated, **not integrated**

- **Maintenance.** 2.12.0 (23 September 2026), stable and well maintained.
- **Licence.** Apache 2.0.
- **Compatibility.** minSdk 14/21; would work with this app.
- **Size.** Roughly 300–500 KB of dex plus Room and its runtime as transitive dependencies
  (estimate).
- **Native libraries.** None.
- **Duplicate?** Yes — this is the crux. The app already schedules background work with
  `JobScheduler`, which is the same underlying mechanism WorkManager uses below API 31:
  - `backup/BackupJob.kt` schedules a **persisted** periodic job every three hours, with
    `setRequiresCharging` and unmetered-network constraints taken from the Backup settings, so it
    survives reboot and respects Doze exactly as WorkManager would.
  - It also registers a **content-trigger job** on `MediaStore.Images` and `MediaStore.Video`, so a
    photo taken with the camera wakes the backup within twenty seconds. WorkManager has no
    content-URI trigger at all; moving to it would *lose* that behaviour and force a polling design
    instead.
  - `faces/FaceJob.kt` uses the same pattern.
- **What WorkManager would add.** Expedited work, retry with backoff, and work chaining. None of the
  three is needed: the backup job stops itself before the system deadline and reschedules, and the
  face indexer is already incremental.
- **Verdict: not integrated.** Adding it would be a second scheduler next to a working one, a
  dependency the app does not need, and a regression in how quickly a new photo is backed up. The
  requirement "reliable backup scheduling" is already met by persisted `JobScheduler` jobs with
  content triggers, which is stronger than what WorkManager offers for this case.

---

## 3. Decisions in one table

| Project | In the app before | Decision | Reason |
| --- | --- | --- | --- |
| AndroidX Media3 | 1.11.1 | Keep, current stable | It is the player; platform decoders; no native libs |
| mpv | No | **Reject** | GPLv2+, +20–40 MB/ABI, second renderer, breaks the TdDataSource streaming bridge |
| FFmpeg | No | **Reject** | +8–30 MB/ABI for libass and exotic codecs; Media3's SsaParser covers normal ASS |
| Coil | 3.6.3 | Keep, current | Only image loader; disk cache rejected to avoid duplicating TDLib's bytes |
| Telephoto | 0.16.0 | **Upgrade to 0.19.0** | Current, same API, better sub-sampling on large photos |
| TDLib | 15.0.0 wrapper | Keep, untouched | The client itself; streaming datasource preserved |
| WorkManager | No | **Reject** | Duplicates the persisted JobScheduler jobs, and cannot do content-URI triggers |

No dependency was added. One was brought up to date. The dependency list in `app/build.gradle.kts`
is otherwise byte-for-byte what it was, which is the outcome the brief asks for: integrate
selectively, and only where the existing architecture falls short.

---

## 4. The ten improvement areas, and what actually delivers each

| Area | Delivered by | Where |
| --- | --- | --- |
| Video playback | Media3 ExoPlayer + `TdDataSource` + tuned `LoadControl`, decoder fallback | `player/VideoPlayback.kt`, `player/VideoPlayerFactory.kt` |
| Audio playback | Media3 `MediaSessionService`, same ExoPlayer stack | `player/PlaybackService.kt`, `player/Music.kt` |
| Subtitle handling | Media3 `DefaultSubtitleParserFactory` (SubRip, WebVTT, SSA/ASS, TTML, PGS, DVB) wrapped by a delay shifter | `player/OffsetSubtitleParser.kt` |
| Audio-track selection | Media3 `Tracks` API, persisted per language | `player/VideoPlayback.kt`, `player/VideoUiState.kt` |
| Thumbnail extraction | TDLib thumbnails, `albumCoverThumbnail` for audio, `Minithumbnail` for lists | `tg/Media.kt` |
| Media metadata | TDLib `title`/`performer`, chat as album, play counts in SQLite | `tg/Media.kt`, `data/Db.kt` |
| Image loading | Coil 3 with GIF/WebP, SVG and JPEG XL decoders | `images/ImageSupport.kt` |
| Image caching | Coil memory cache at 25 % of heap; TDLib's own file cache for the bytes | `images/ImageSupport.kt` |
| Background downloads | Foreground `dataSync` service | `transfer/TransferService.kt` |
| Reliable backup scheduling | Persisted `JobScheduler` periodic job + MediaStore content triggers | `backup/BackupJob.kt` |

---

## 5. Verification

- `:app:compileDebugKotlin` — clean with Telephoto 0.19.0.
- `:app:assembleDebug` — full build, resources and manifest included. **BUILD SUCCESSFUL**.
- `:app:testDebugUnitTest` — **177 tests, 0 failures, 0 errors**, the whole suite: the Phase 2 seek
  maths and player screenshots, the Phase 3 queue, storage and lyrics tests, and the gallery, saved,
  faces, movies and transfer suites that existed before either phase.
- No behaviour in the player, the viewer, the gallery or the backup path was changed by this phase
  beyond the Telephoto version, so the regression surface is deliberately tiny.

### What the APK costs today (measured, not estimated)

Unpacked `app-debug.apk` (arm64-v8a, debug, unminified): **114.4 MB**, of which **39.0 MB is native
code**:

| Native library | Size |
| --- | --- |
| `libtdjsonjava.so` (TDLib) | 20.9 MB |
| `libface_detector_v2_jni.so` (ML Kit) | 8.1 MB |
| `libjxlcoder.so` + `libjxl.so` (JPEG XL) | 5.2 MB |
| `libtensorflowlite_jni.so` | 3.2 MB |

That is the concrete reason mpv and FFmpeg stay out: the app already carries 39 MB of native code
per ABI, and either engine would add another 20–40 MB on top for capabilities the product does not
need. A release build is substantially smaller than this debug figure because R8 strips unused code
and resources; the native figure does not change.

## 6. Phase 5

Phase 5 added no dependency. The redesign is built on Compose, Material 3 and the libraries already
listed above; the only new code is the design system in `ui/Theme.kt` and its tests. The evaluation in
sections 2 and 3 therefore stands unchanged.

## 7. If a decision here has to be revisited

- **Telephoto rollback:** set the coordinate back to `0.16.0` in `app/build.gradle.kts`; no code
  change is needed in either direction, because the API used is identical in both versions.
- **mpv or FFmpeg, if ever:** add them as a separate product flavour so the main APK keeps its size,
  and record the licence consequence (GPL for mpv) before shipping.
- **Casting:** `media3-cast` would be the correct component, but it needs a Cast receiver
  application id registered with Google. Without one, a cast button would be a button that does
  nothing, so it is deliberately absent.
