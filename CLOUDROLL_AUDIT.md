
---

## Selective port from `dev`: subtitle delay, subtitle styling, swipe sensitivity

Branch `port/player-extras`, based on `main`. Four features were requested; inspecting both branches
showed that two of them were already on `main`, so only the genuine gaps were ported.

### Already on `main`, left untouched

- **Playback position memory.** `Db` has the `positions` table, `Prefs.resumeVideos` gates it, and
  `VideoPage` saves, restores and shows the "Resumed at" card. Re-implementing it would have replaced
  working code and risked the database, so nothing was changed.
- **Subtitle size and a background box.** `styleSubtitles()` and `Prefs.subSize` / `Prefs.subBox`
  already did this. The function was extended, not rewritten.

### Ported

1. **Subtitle delay**, from `dev`'s `OffsetSubtitleParser`. It wraps Media3's own
   `SubtitleParser.Factory`, so the shift reaches the film's embedded tracks and a subtitle file
   picked from a chat alike. Wired into `Players.video()` through
   `DefaultMediaSourceFactory.setSubtitleParserFactory`, which keeps Media3 and the TDLib datasource
   as the foundation and adds no new dependency. Because Media3 parses cues once, a change while
   watching reopens the film at the same second, debounced by 400 ms. The delay is clamped to
   ±30 seconds so a slip of the finger cannot send it far.
2. **Subtitle styling beyond size and box:** text colour, box opacity in four steps, and height in
   three. All four values reach Media3 through `CaptionStyleCompat` and
   `SubtitleView.setBottomPaddingFraction`. With no box, the text keeps an outline so it stays
   readable over a bright scene.
3. **Swipe sensitivity:** `Prefs.gestureSensitivity` (Gentle, Normal, Quick) scales brightness
   (1.3), volume (1.6) and the seek span (three minutes) in `VideoTouch.onScroll`. An unknown value
   falls back to normal rather than disabling the swipes.

### Not ported

`dev`'s player, music screen, equalizer and queue are parallel re-implementations of features `main`
already ships with more (Cast, FFmpeg sound, replay gain, LAN streaming, photo search). They were
not merged. `dev` is unchanged.

### Files

`data/Prefs.kt` (five new values), `player/PlayerLook.kt` (new, pure logic), `player/OffsetSubtitleParser.kt`
(new, from `dev`), `player/Players.kt` (subtitle parser factory), `ui/VideoPage.kt` (styling, swipe
gain, delay reload), `ui/VideoExtras.kt` (subtitle button), `ui/SettingsScreen.kt` (swipe sensitivity row),
`test/.../PlayerLookTest.kt` and `test/.../OffsetSubtitleParserTest.kt` (new).

### Results

`compileDebugKotlin` clean, `assembleDebug` 120.7 MB, **262 tests, 0 failures** (250 existing plus 12
new). The new tests measure the real thing where they can: an SRT is parsed and the cue times are
checked to move by the delay, including the negative clamp at zero. Subtitle rendering, swipe feel
and the reopen-on-delay-change path were **not** verified on a device; there is no device or emulator
here.
