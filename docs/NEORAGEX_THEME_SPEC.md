# NeoLith theme specification (NeoRAGEx-inspired)

Display name: **NeoLith**. Inspired by the NeoRAGEx PC interface. Implementation and signed ARM64 release verification are complete; real-device checks are still pending.

This document records the agreed design for a third Geolith presentation theme inspired by the visual layout of NeoRAGEx PC. It is a visual recreation only: Geolith will keep its own Android UI, game catalog, ROM conversion, emulation, Replay/TAS and input code. Do not import NeoRAGEx PC code or bundle its original assets.

## Implementation status

- **Phase 1 — implemented:** main THEME selector (Default / NeoRAGEx), NeoRAGEx setup dialog, separate Default-only Skin and Mode menu entries, validation and persistent SAF read permissions for the preview ZIP and background WebP.
- **Phase 2 — implemented in code:** separate full-screen GAMES and OPTIONS pages; horizontal swipe/page navigation; catalog rows reuse Geolith's actual conversion and launch flow; preview image is loaded on demand from the ZIP by exact set ID, supporting WebP and PNG; background WebP is decoded to a screen-appropriate bitmap; OPTIONS exposes the existing MVS/AES, ROM folder, Replays, Rewind/TAS and theme-file controls; EVENTS records current session actions.
- **Startup window animation — implemented in code:** a single Canvas/ValueAnimator intro traces the GAMELIST and PREVIEW frames on the first NeoRAGEx page only when the app process starts with NeoRAGEx selected. It does not animate OPTIONS or page transitions. It runs once and stops. Its path and timing were re-measured from a screen recording of NeoRAGEx PC (see section 3) and live in `NeoLithIntro`.
- **PC-style OPTIONS menu, buttons and window frames — implemented in code:** plain centred menu text with sub-menus and `BACK TO MAIN` (`NeoLithMenu`), flat blue LAUNCH/IMPORT/EXIT buttons (`NeoLithButtonDrawable`), square #0301EA frames over a dark panel with a faint grid (`NeoLithWindowDrawable`).
- **Menu sounds — implemented in code:** synthesized at run time (`NeoLithSynth`, `NeoLithSounds`), see section 3.1.
- **Still pending:** real-device checks for layout, gesture behavior, preview ZIP compatibility, background sizing and animation timing.

## 1. Theme selection and ownership

Geolith will have two main interface themes:

- **Default** — the existing Geolith home layout. Its existing **Skin** choices (Classic and Neon) and **Mode** choices (Auto, Light and Dark) continue to control only this theme.
- **NeoLith** — a new two-page layout inspired by the supplied NeoRAGEx PC screenshots.

The large **THEME** button on the main screen chooses between **Default** and **NeoLith**. It does not open the existing Skin/Mode picker.

When the user selects **NeoLith**, open a second configuration window with exactly these two file choices:
1. **Previews ZIP** — select the ZIP archive containing game preview images.
2. **Background** — select one background image, preferably WebP.

The configuration window should show the selected filenames and an Apply/Use Theme action. Keep the previously selected files when the window is reopened. The user can change either file independently. Returning to **Default** is always possible from the THEME selector.

The overflow menu's **Skin** and **Mode** options are separate and appear only while **Default** is selected. They must not recolor, restyle or otherwise affect NeoRAGEx. The Mode values for Default are Auto (follow Android's system appearance), Light and Dark.

Persist the main theme, Default skin, Default mode, preview ZIP URI and background URI separately. Use Android's Storage Access Framework and persist read permission for the two selected files. Do not force the user to reselect them on every launch.

## 2. NeoRAGEx page layout

The NeoLith theme has two full-screen pages:

### GAMES page (first page)

- A **GAMELIST** window containing the Geolith catalog, using real game titles and the existing enabled/disabled state.
- A **PREVIEW** window below it, showing the preview belonging to the currently selected catalog set.
- The game list scrolls vertically inside its own window.
- Selecting a game updates the PREVIEW window. Launching a game continues to use Geolith's existing conversion/launch path.

### OPTIONS page (second page)

- An **OPTIONS** window containing Geolith's existing settings/actions, arranged in a NeoRAGEx-inspired menu.
- Existing actions such as Controls, Directories, Video Options, Audio Options, Machine Settings and Misc Options should be reused where applicable. Do not create duplicate settings or a second emulator configuration system.
- Retain the appropriate existing Launch, Import and Exit actions.
- An **EVENTS** window below the options area displays Geolith activity/log messages.

The two pages move horizontally as a single layout: a left swipe from GAMES reveals OPTIONS; a right swipe returns to GAMES. The game list keeps its own vertical scrolling. Horizontal page movement must not accidentally consume vertical list gestures. Add a clear page indicator or equivalent navigation cue.

The first page is the visual entry point. The second page is a separate page, not a continuation of a vertically scrolling home screen.

## 2.1 Interaction details
## 2.2 NeoLith visual refinements

- Remove the GEOLITH title and overflow-menu buttons from the top of both GAMES and OPTIONS. The two windows occupy the recovered vertical space.
- The PREVIEW window has a transparent interior; the chosen background remains visible when no preview image exists. Do not display a separate selected-game name footer.
- Bundle the CC0 Pixel Operator Mono bitmap-style font for NeoLith text. Default-theme typography remains unchanged.
- The right side of GAMELIST uses a custom classic scrollbar: blue up/down arrow buttons, a light track and a blue thumb that can be dragged for fast scrolling. Track taps page-scroll and arrow taps move the list a row at a time.


- The currently selected game row is highlighted yellow.
- Tapping a non-selected row selects it and requests its preview.
- Tapping the already-yellow selected row launches the existing converted .NEO image, or converts the matching source ZIP and launches it after conversion.
- A game row with no compatible source ZIP and no converted .NEO image remains non-launchable.
- The GEOLITH title and overflow button are omitted from both page headers. The OPTIONS list includes a CHANGE THEME item so users can return to Default without restoring the removed header. The bottom GAMES/OPTIONS indicator and swipe navigation remain.
- The background is drawn across a virtual two-page canvas. As the pager scrolls, the background scroll offset follows it, so wide/landscape images reveal a different section on OPTIONS rather than staying fixed.

## 3. Window opening animation

The NeoLith-style window animation runs **only when the app starts**, and **only on the GAMES page** (GAMELIST and PREVIEW). Tapping the screen skips it.

It copies what NeoRAGEx PC does, measured frame by frame from a screen recording (all four PC windows share the same progress value and finish within about 0.2 s of the model):

1. Each window draws its blue frame as **one continuous line, all windows at once, at constant speed, taking about 2.7 s**.
2. The line starts in the **lower-left corner**, runs **right along the bottom edge**, **up the right edge**, **back left along the top edge** and **down the left edge**, closing where it started. (It does *not* start by climbing the left edge.)
3. While the frame is being drawn the window is empty: no dark panel, no content. The window title (GAMELIST, PREVIEW) appears as soon as its top edge is complete.
4. About 0.58 s after the frames close, the dark panels, the list, the preview, the buttons and the text appear together (a 120 ms cross-fade on a phone).

The geometry and timings are in `NeoLithIntro` (pure Java, unit-tested against the measured PC timings); `MainActivity` only draws them. The animation must not run on the OPTIONS page, when moving between GAMES and OPTIONS, when returning to GAMES, or when opening menus/submenus. It plays once per normal app launch, not continuously.

Use lightweight Android drawing/animation primitives. The border is drawn procedurally by a custom Canvas View and a single ValueAnimator, not as a video, GIF, sprite sheet or image sequence. All animation work stops when the intro finishes.

### 3.1 Menu sounds

NeoRAGEx PC plays one short sound when a button is pressed: a very short bright "tick" and, about 30 ms later, a softer "tock" around 3 kHz (70 ms in total). NeoLith reproduces it **without bundling the original audio**:

- `NeoLithSynth` computes the sound from a handful of numbers (deterministic noise, a 3.05 kHz and a 1.9 kHz decaying tone). It was tuned so its energy envelope and spectral centroid (about 4.3 kHz) match the recording; a unit test guards those properties.
- `NeoLithSounds` writes it once as a tiny WAV in the cache folder and plays it with `SoundPool` (immediate, overlapping presses allowed, "sonification" usage so Android mutes it in silent mode).
- Where it plays: menu entries, LAUNCH / IMPORT / EXIT, tapping the already selected game (CLICK); selecting another game and the scrollbar arrows (softer TICK).
- OPTIONS > AUDIO OPTIONS has `SOUNDS < ON/OFF >` and `VOLUME < 25 / 50 / 75 / 100% >`.
- To use your own sample instead, add `res/raw/neolith_click.wav` (and optionally `neolith_tick.wav`); they take priority over the synthesized sound.

### 3.2 OPTIONS menu structure

```
OPTIONS
  CONTROLS         -> PLAYER CONTROLS (info), BACK TO MAIN (Rewind/TAS switches are in the in-game menu)
  DIRECTORIES      -> ROM folder picker
  AUDIO OPTIONS    -> SOUNDS < ON/OFF >, VOLUME < n% >, BACK TO MAIN
  MACHINE SETTINGS -> MVS / AES
  REPLAY & TAS     -> Replay library
  MISC OPTIONS     -> THEME FILES, CHANGE THEME, BACK TO MAIN
```

Entries are plain centred text that turns yellow (#F1FA15) while pressed, with a grey disabled state. Sub-menus show their own title at the top, as on PC. `NeoLithMenu` holds the structure; `MainActivity.onNeoMenuEntry` decides what each entry does, so no Geolith behaviour is duplicated.

## 4. Preview ZIP: recommended format and naming

Use one ordinary ZIP file. Recommended archive name: geolith-previews.zip (the archive filename itself is not important).

Place preview images directly in the ZIP root; do not put them in nested folders. Name each image after the exact lowercase Lithogen catalog set ID, not the display title and not an arbitrary ROM filename.

Example archive contents:

    geolith-previews.zip
      mslug.webp
      kof2002.webp
      kf2k2mp2.webp
      samsho5.webp
      svc.webp

Examples:
- Metal Slug: mslug.webp
- The King of Fighters 2002: kof2002.webp
- The King of Fighters 2002 Magic Plus II: kf2k2mp2.webp

Rules:
- Use lowercase ASCII filenames: <set-id>.webp.
- One image per set ID. Do not include duplicate filenames or directory paths.
- The set ID must match the catalog ID exactly; display titles are not used to locate images.
- A future fallback may use the parent set's preview when a clone has no exact preview, but an exact set-ID preview always takes priority.
- A missing preview is normal: show a neutral empty preview panel rather than an error.

Recommended image properties:
- **WebP lossless** for pixel-art/game screenshots, to preserve sharp edges without JPEG artifacts.
- Around **320 × 224 pixels** (Neo Geo's common game image proportion) is a good starting size. Preserve the source aspect ratio; fit inside the preview window without stretching.
- PNG can be accepted as a fallback format, but WebP is the preferred format to keep the archive compact.
- Keep the ZIP reasonably small. Do not include full-size box art, duplicate screenshots or unrelated files.

Do not require a manifest for the first version. The set ID in the filename is the lookup key.

## 5. Background image

Use one user-selected, static **WebP** image for the NeoRAGEx theme. A recommended starting size for portrait phones is **1080 × 1920**. Keep the important arcade-machine/background subject near the central safe area so it remains visible when the screen crops or scales the image.

The background should:
- be dark enough for blue borders and white/pixel-style text to remain legible;
- contain no baked-in buttons, labels, menus or screenshots of the app UI;
- keep visual detail low behind text and list rows;
- use a normal still image, not a video, animated WebP or GIF.

Scale it to fit the device without distortion. Decode at a size appropriate to the screen density rather than keeping an unnecessarily large full-resolution bitmap in memory. The background affects NeoLith only.

## 6. Keep it light

Prefer the Android APIs and drawing tools already in the project:

- Canvas/custom View for the blue borders and subtle glow.
- ValueAnimator for the one-time border/fade sequence.
- Existing Android layouts and controls for menus, list rows and buttons.
- Android's built-in ZIP/image decoding for preview lookup.
- Lazy-load only the selected game's preview. Do not extract every image from the ZIP or keep all preview bitmaps in RAM.
- Reuse the currently selected preview bitmap and release/replace it when another game is selected.
- Decode the background near the device's display size.
- No Unity, OpenGL scene, Lottie dependency, video background, perpetual animation loop or additional UI framework.

The selected preview ZIP and background should be referenced through persisted SAF URIs. Do not add them to the APK. Read only the needed ZIP entry and decode only the currently requested preview; a small in-memory cache of the current/most recent preview is sufficient.

## 7. Existing behavior that must remain

Changing presentation must not change the underlying Geolith behavior:

- The same Lithogen catalog and real game titles.
- Existing ROM-folder permission, conversion, parent-ROM/BIOS lookup and private .NEO handling.
- MVS/AES selection and existing launch path.
- Existing touch controls and gameplay screen.
- Replays, Play Last, TAS, save states, frame advance and Rewind.
- Existing Settings values and persistent preferences.

The NeoLith theme is only another presentation of the same application. Do not fork or duplicate the emulation or conversion logic.

## 8. Suggested implementation order

1. Add the top-level THEME selector (Default / NeoLith), store the selection, and make Skin/Mode explicitly Default-only.
2. Add the NeoLith configuration window and persistent SAF selection for the previews ZIP and background WebP.
3. Build the two-page GAMES / OPTIONS layout and horizontal navigation, reusing the existing catalog and actions.
4. Add the one-time GAMES-only border and panel animation.
5. Connect lazy preview lookup by set ID and the selected background.
6. Test on the target Android phone for layout fit, gesture conflicts, startup time, memory use, theme persistence and unchanged ROM/gameplay behavior.

Do not describe the NeoRAGEx theme as implemented until the corresponding UI, file selection, animation and device checks have actually been completed.
