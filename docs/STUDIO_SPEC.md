# Studio rebuild: analysis and spec

_22 Dec 2026 · status: implemented (phases A–F), awaiting on-device checks_

This document records a review of a competitor depth-wallpaper app (9 screenshots from the owner) against Parallax Depth 1.0.0. It sets out what we will build, how, in what order, and how we'll know each part works.

---

## 1. Goal

Give the clock and date the depth of control a dedicated "Studio" offers: precise size and position, many time formats, choosing which digits sit in front of the subject, fonts, colours and gradients, effects, transforms, and a fully independent date. Wrap this in a clearer app layout (Library · Photo · Studio · Settings).

## 2. Competitor feature inventory

| Screen | Feature | What it does | Parallax Depth today | Plan |
|---|---|---|---|---|
| Header | Full-screen preview | Shows the wallpaper full screen | — | **Add** |
| Header | Reset | Restores defaults for the clock | — | **Add**, with confirmation |
| Preview | Phone-shaped preview, collapsible (drag handle) | Bigger preview, or more room for controls | Screen-shaped preview, fixed size | **Add** collapse/expand |
| Basics | Font size %, horizontal %, vertical % (each with reset) | Precise placement | Size and position sliders (0–100 steps), drag | **Rework**: real % values, reset per slider, drag kept |
| Typography | Time format: HHMM, HH:MM, HH.MM, HH:MM:SS, HH/MM, HH MM, HH/MM/SS (+ more) | Separator and seconds | HHMM only | **Add** all, plus "Stacked" (HH over MM) |
| Typography | Depth layering: Standard / Hours forward / Minutes forward | Hours or minutes drawn *in front* of the subject | Whole clock behind, or whole clock on top | **Add** (+ "All in front") |
| Typography | Font family browser with live preview | Choose from many fonts | 5 system fonts in a dropdown | **Add**: browser, 5 system + 18 bundled OFL fonts |
| Typography | Letter spacing (±) | Tight or loose digits | — | **Add** |
| Typography | Font colour + secondary colour (HH/MM split) | Two-tone time | Preset colour pairs + Auto | **Rework**: free colour picker, Auto kept |
| Typography | Gradient: angle, scale, offset | Gradient from font to secondary colour | — | **Add** |
| Effects | Text opacity | Fade the time | — | **Add** |
| Effects | Atmospheric depth: opacity, amount, luma | Tints the text toward the picture's haze, as if it sat in the scene | — | **Add** |
| Effects | Adaptive edge stroke: width, glow, luma | Outline coloured from the picture behind it | Fixed contrast glow | **Add** (glow kept for Auto) |
| Effects | Text shadow: X, Y, blur, colour, opacity | Drop shadow | — | **Add** |
| Effects | Text stroke: width, colour, target (all/HH/MM), fill+stroke or stroke only | Outline or outlined-only digits | — | **Add** |
| Transform | Rotation, stretch, horizontal/vertical skew, bottom skew H, left skew V | Shape the time block | — | **Add** |
| Date | Show date, size %, horizontal %, vertical %, rotation | Date as its own element | Date tied to the clock | **Add** (independent) |
| Date settings | Format: full, short, MM/DD/YYYY, DD.MM.YYYY… | Date layout | One format | **Add** 6 formats |
| Date settings | Date font, colour, All caps | Style the date separately | Shares the clock's font | **Add** |
| Settings | Clock settings | 12/24 h etc. | Follows phone | **Add**: system / 12 h / 24 h, leading zero, where the clock shows |
| Settings | Animation settings | Motion options | Scattered on the main screen | **Move** here |
| Settings | Auto wallpaper ("next change in 1h 24m, 87 favourites") | Rotates favourite wallpapers on a timer | — | **Add**: favourite scenes, interval or every unlock |
| Settings | App & permission | Status and permissions | — | **Add**: depth model status, download or delete, sensor status, set wallpaper |
| Settings | Support & about, Share | Help and sharing | Privacy link only | **Add**: about, licences, privacy, issues, share |
| Nav | Library · Gallery · Studio · Settings | App structure | One long screen | **Add**: Library · Photo · Studio · Settings |

### Deliberately not copied

- **Premium / Lifetime plan and billing.** Monetisation is the owner's business decision, and it needs Play Billing and a policy review. Out of scope.
- **Online wallpaper catalogue ("87 favourites" from their library).** This needs a content backend and licensed images. Our Library holds the user's own scenes, which they can mark as favourites.
- **Social links and "More apps by us".** Not relevant yet.
- **Their bugs.** Their screenshots show the bottom bar drawn several times on the Transform tab, a duplicated "Support & About" row, and a date that lands on top of the digits. We avoid all three: one bottom bar, and the date's default position sits clear of the time.
- **Their fonts, artwork, names and code.** We bundle only SIL Open Font License fonts from google/fonts, with their licence files, and we build everything from the screenshots alone. No decompiling.

## 3. Design decisions

### 3.1 UI: Jetpack Compose
The current XML/View screen would need many custom widgets for tabs, chips, colour and font pickers, and expandable cards. Compose (Material 3) gives all of these, and state-driven UI fits a large settings model. The live preview remains a `GLSurfaceView` hosted in `AndroidView`.

### 3.2 One settings model per scene: `ClockSpec`
Every Studio control maps to one field of an immutable `ClockSpec` data class, saved as JSON in the scene's settings file.

- Positions and sizes are **fractions of the screen**, so they hold on any resolution. Pixel effects (stroke, shadow) are defined for a 1080 px wide screen and scaled to the real one.
- Global options (12/24 h, frame rate, auto wallpaper…) stay in the main settings file.

### 3.3 Rendering pipeline

```
far ──────────────────────────────────────────────────────► near
background (+depth map) │ BACK clock layer │ subject │ FRONT clock layer
```

- The clock painter produces two layers. **Standard** puts everything in BACK. **Hours forward** / **Minutes forward** put those digits in FRONT. **All in front** puts everything in FRONT. The date goes in BACK unless "All in front" is chosen.
- **Two passes.** A layout pass works out every glyph position and transform, and the exact area they cover (including stroke, shadow and glow margins). A draw pass then paints only that strip. So the GPU upload is the strip, not the whole screen. This matters for HH:MM:SS, which redraws every second.
- **Redraw timing.** Every minute, or every second for formats with seconds. Every frame during split-flap flips. Otherwise only when something changes. The frame driver's on-demand drawing is unchanged.

### 3.4 Colour from the picture (Auto, Atmospheric depth, Adaptive edge)
When a scene loads, the renderer keeps a 24×48 **colour** grid of the background layer, following the same cover-fit as drawing. The painter asks it for the average colour behind each element.

- **Auto colour:** near-black text where the picture is bright (mean luminance > 150 of 255), white text otherwise, with a soft glow in the opposite tone.
- **Atmospheric depth:** fill = mix(text colour, backdrop × luma, amount); alpha × opacity. The digits look tinted by the scene's air.
- **Adaptive edge stroke:** stroke colour = backdrop × luma. It's drawn behind the fill, so the outline reads as part of the picture. Glow is a blur of the same colour.

### 3.5 Effects order (per glyph run)
1. edge stroke (behind)
2. fill, with gradient, opacity and shadow (or the Auto glow)
3. text stroke (on top). "Stroke only" skips step 2 for the targeted digits.

### 3.6 Transforms
Order, around the centre of the time block: edge skews (bottom H / left V, as a 4-corner perspective map) → stretch (vertical scale) → skew X/Y → rotation. The date has its own rotation.

### 3.7 Editing comfort
- Drag on the preview moves whichever element (time or date) is nearer your finger.
- Every slider shows its value and has a reset to its default.
- The preview collapses so long tabs (Effects) have room.
- Font browser: each font is shown in its own face with the current time.
- Colour picker: hue, saturation and brightness, hex entry, swatches, and Auto (for font and date colour).

### 3.8 Auto wallpaper
A star on a scene in the Library marks it as a favourite. In Settings, Auto wallpaper (off by default) moves to the next favourite every 15 min / 1 h / 3 h / 6 h / 12 h / 24 h, or on every unlock. The wallpaper engine checks this when it becomes visible or the phone unlocks, so there are no alarms or background jobs. Each scene keeps its own Studio settings.

## 4. Moving settings over from 1.0.0

Existing scenes keep their look. On first load, if a scene has no `clock_spec` but has old keys, it is converted:

| Old | New |
|---|---|
| `clock_type` 1 | `kind = SPLIT_FLAP` |
| `clock_font` 0–4 | `font = sys:condensed / black / thin / serif / mono` |
| `clock_color` 0 / 1–5 | `autoColor = true` / fixed colour + secondary (the old preset pairs) |
| `clock_position` (0–100 → baseline 22–70 %) | `y` = baseline − half the digit height |
| `clock_x` | `x` |
| `clock_size` (0–100 → 0.6–1.4×) | `size` = 0.16 × factor |
| `show_clock` | `visible` and `dateVisible` |
| `subject_in_front` false | `layering = ON_TOP` |

## 5. Performance and battery

- **Still phone:** no frames drawn (unchanged).
- **Minute change:** one strip upload, typically 1080 × ~500 px.
- **HH:MM:SS:** one small strip upload per second. The Settings screen notes that seconds use a little more battery.
- **Effects:** drawn on the CPU only when the clock changes, never per frame.

## 6. Verification

- **CI:** Kotlin compile errors are turned into GitHub annotations (readable without a login), and the job runs unit tests.
- **Unit tests (JVM):** `ClockSpec` JSON round trip and defaults, migration from old keys, time-token layout for every format, colour helpers.
- **Manual checklist on a phone (owner):** each tab's controls visibly change the preview; Hours/Minutes forward put the right digits in front of the subject; seconds tick; split-flap flips; drag moves the nearer element; reset; full-screen preview; auto wallpaper switches at the interval and on unlock; old scenes look the same after the update.

## 7. Phases

| Phase | Scope | Done when |
|---|---|---|
| A | CI error annotations, unit-test setup, Compose build setup | CI green with an empty test |
| B | `ClockSpec`, `FontCatalog`, fonts + licences, migration, unit tests | tests pass |
| C | Two-pass clock painter, front/back layers, colour backdrop, renderer wiring | builds; old UI adapted temporarily |
| D | Compose app: Library · Photo · Studio (6 tabs) · Settings; pickers; full-screen preview; reset | builds; old screens removed |
| E | Favourites + auto wallpaper | builds; tests for the rotation logic |
| F | README / Play docs update, final checks | CI green; checklist handed over |

## 8. Risks and open questions

- **No device testing from the build machine.** Everything is verified by compiling and unit tests; visual tuning needs the owner's feedback.
- **Seconds formats** cost a little battery by nature.
- **Six Caps** (very condensed) is closest to the competitor's tall digits. Other look-alikes depend on taste, and more OFL fonts are easy to add.
- **Open:** should Hours/Minutes forward also apply to the split-flap? Planned: no. Split-flap stays one board, behind or in front.
