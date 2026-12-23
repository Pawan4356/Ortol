# Ortol Design System

Ortol's look in one place: colour, type, shape, spacing, motion and the components built from them.
Every value here comes from the app's code (`shared/src/commonMain/kotlin/com/music/ortol/shared/ui/theme/`
and `ui/components/`), so you can carry the system into another app and get the same feel.

The base is **Material 3 Expressive**, kept softer, rounder and more artwork-led than stock Material.

---

## 1. Principles

1. **Artwork leads.** The cover art of what's playing tints the whole UI. Chrome stays quiet so the music stands out.
2. **Soft and round.** Corners are generous (16–32dp). Hard edges only appear on lyrics text and dividers.
3. **Motion means something.** Things rise into place, springs settle, and colour changes cross-fade. Nothing snaps,
   and nothing moves when the system asks for reduced motion.
4. **Calm empty states.** An empty screen gets a small sleeping cat and one plain sentence, never an error-red wall.
5. **Works offline.** Every screen has a version that needs no network. Online-only extras, such as magic shuffle,
   step aside quietly.

---

## 2. Colour

![Palette](docs/design/palette.svg)

### Seeds

The UI is generated from a single **seed colour** using Material Color Utilities (via `materialkolor`).
The tonal palette, surfaces, containers and on-colours all come from the seed.

| Token | Hex | Use |
|---|---|---|
| `DefaultThemeColor` | `#6750A4` | Default seed (purple) |
| Teal | `#006A6A` | Preset |
| Green | `#386A20` | Preset |
| Rose | `#8C4A60` | Preset |
| Red | `#9C4146` | Preset |
| Gold | `#765A00` | Preset |
| `ArtworkFallbackSeedColor` | `#4285F4` | Used when artwork has no usable colour, which switches the palette to monochrome |

### Brand

| Token | Hex | Use |
|---|---|---|
| Ink | `#0F1326` | App-icon backdrop, splash, dark brand surfaces |
| Glyph | `#FFFFFF` | The two linked rings of the logo |

### Dynamic colour

- **From artwork:** the seed comes from the current song's cover. The palette style follows the cover's chroma:
  dull covers get Neutral or Monochrome, vivid ones get Vibrant or Expressive.
- **Palette styles:** Tonal Spot (default), Vibrant, Expressive, Rainbow, Fruit Salad, Monochrome, Neutral,
  Content, and Dynamic (picked from the artwork).
- **Legibility guard:** if a generated scheme fails contrast checks, it falls back to the default seed
  (`ColorSchemeLegibility.kt`).
- **Contrast level:** 0.0–1.0, passed straight to the scheme generator.
- **Pure black:** an optional dark variant that sets surfaces to `#000000`, for OLED screens.
- **Colour transitions:** when the seed changes, every scheme role is interpolated with
  `motionScheme.defaultEffectsSpec()` rather than swapped (`ColorSchemeMotion.kt`).

To recreate it: pick a seed, generate a Material 3 scheme (light and dark) with Tonal Spot, and animate between
schemes when the seed changes.

---

## 3. Typography

![Type scale](docs/design/type-scale.svg)

The font is the platform's system sans-serif, chosen per locale (`localeAwareSystemFontFamily`), so CJK, Arabic
and Indic scripts get proper fonts. Users can switch fonts in Appearance settings. Headlines are **bolder** than
stock Material, which gives the expressive feel.

| Role | Weight | Size / line height | Tracking |
|---|---|---|---|
| displayLarge | Bold | 57 / 64 | -0.25 |
| displayMedium | Bold | 45 / 52 | 0 |
| displaySmall | Bold | 36 / 44 | 0 |
| headlineLarge | Bold | 32 / 40 | 0 |
| headlineMedium | Bold | 28 / 36 | 0 |
| headlineSmall | Bold | 24 / 32 | 0 |
| titleLarge | SemiBold | 22 / 28 | 0 |
| titleMedium | SemiBold | 16 / 24 | 0.15 |
| titleSmall | SemiBold | 14 / 20 | 0.1 |
| bodyLarge | Regular | 16 / 24 | 0.5 |
| bodyMedium | Regular | 14 / 20 | 0.25 |
| bodySmall | Regular | 12 / 16 | 0.4 |
| labelLarge | Medium | 14 / 20 | 0.1 |
| labelMedium | Medium | 12 / 16 | 0.5 |
| labelSmall | Medium | 11 / 16 | 0.5 |

All sizes are in sp. **Lyrics** use their own size setting (`lyricsTextSize`, pinch to zoom) with a bold active
line and dimmed inactive lines.

---

## 4. Shape

![Shapes](docs/design/shapes.svg)

### Material shape scale (`OrtolShapes`)

| Token | Radius |
|---|---|
| extraSmall | 16dp |
| small | 20dp |
| medium | 24dp |
| large | 28dp |
| extraLarge | 32dp |

### Component shapes (`ComponentShapes`)

| Component | Radius |
|---|---|
| Small thumbnail (list rows) | 8dp |
| Thumbnail / grid cell | 12dp |
| Card | 20dp |
| Menu group | 20dp |
| Menu item | 8dp |
| Menu container | 28dp |
| Search bar | 24dp outside, 6dp per item |
| Bottom sheet | 32dp on the top corners |
| Album art (player) | 32dp |

### Expressive shapes

Material 3 Expressive `MaterialShapes` are used for playful surfaces:

- **Cookie:** the most used. Mini-player artwork, avatars and play buttons. It can rotate slowly while playing.
- **Sunny, Clover, SoftBurst, Puffy, Bun:** loading indicators, badges and generated playlist covers.
- **Toggleable button shapes:** icon buttons morph from round to squircle when checked
  (`IconButtonDefaults.toggleableShapes()`).

---

## 5. Spacing and layout

`MdSpacing` uses a 4dp base:

| Token | Value |
|---|---|
| xxs | 4dp |
| xs | 8dp |
| sm | 16dp |
| md | 24dp |
| lg | 32dp |
| xl | 48dp |

- Screen content uses `sm` (16dp) gutters, with `md`/`lg` between sections.
- Grid cells are inset 4dp from each other.
- Touch targets are at least 48dp; desktop compact controls go down to 40dp.
- Layouts adapt between phone (bottom nav), tablet (rail) and desktop (sidebar plus top bar), with a density
  scale factor setting for every surface.

---

## 6. Motion

![Motion](docs/design/motion.svg)

Built on **`MotionScheme.expressive()`**: spatial springs that slightly overshoot, and effect springs (colour,
alpha) that don't.

| Pattern | Spec | Where |
|---|---|---|
| **Staggered entrance** (`Modifier.expressiveEntrance(index)`) | `slowSpatialSpec`, 24dp rise, scale 0.96→1, fade 0→1, +70ms per index | Lists, cards, empty states, lyrics |
| **Bouncy press** | `spring(dampingRatio = 0.6, stiffness = 500)` | Player buttons, chips |
| **Settle** | `spring(dampingRatio = 0.8–0.9, stiffness = 600–700)` | Sheets, queue rows, removals (shrink plus scale to 0.85) |
| **Fade in / out** | `spring(StiffnessMediumLow)` in, `spring(StiffnessMedium)` out | Overlays, snackbars |
| **Short tweens** | 120–200ms for state flips, 320–500ms for crossfades, 1000ms for ambient loops | Icons, artwork, shimmer |
| **Colour scheme** | `defaultEffectsSpec()` interpolation of every role | Song changes |
| **Shimmer** | Moving highlight over placeholder shapes | Loading |

**Reduced motion.** `rememberReducedMotion()` follows the OS setting. Entrances, loops and colour animations
snap to their final state, and the empty-state cat holds still.

**Haptics.** Toggles fire an on/off tick (`hapticManager.toggle(on)`) and presses a click
(`HapticEvent.PRESS`). Haptics can be turned off in settings.

---

## 7. Signature surfaces

### Player

- **Backgrounds:** blurred artwork (default), solid, gradient, animated gradient, liquid.
- **Artwork:** compact, fullscreen or canvas (looping video cover), 32dp corners, swipe to change song.
- **Sliders:** default, wavy, squiggly, slim, linear and linear-wavy. The wavy and squiggly progress bars animate
  while playing.
- **Controls:** a connected button group (shuffle, repeat, sleep timer, lyrics). Checked buttons morph shape and
  take the primary colour.
- **Shuffle modes:** off, then shuffle (rounded shuffle icon), then **magic shuffle** (sparkle icon, adds online
  recommendations; only when online).

### Mini player

Expressive variant: cookie-shaped artwork that can rotate, an optional progress ring, and configurable buttons.

### Lyrics

Synced lines scroll so the active line sits at an anchor point. The edges fade (`fadingEdge`) and blur
progressively near the top. Word-by-word highlighting is used where the provider supports it.

### Empty states

![Empty state](docs/design/empty-state.gif)

`EmptyStateAnimation`: a 12-frame sleeping cat (100ms a frame) sized to the space it's given, with a centred
`bodyLarge` message underneath. It's used on empty library pages and when lyrics aren't found.

### Menus and sheets

A 28dp container holding 20dp groups of 8dp items, an icon and a label per row, and 32dp top corners on bottom
sheets.

---

## 8. Iconography

- **Style:** Material Symbols, **Rounded** by default (`OrtolIcons.Rounded`). Outlined icons are for secondary
  actions and Filled ones for selected states.
- **Size:** 24dp standard, 18dp in compact desktop bars, 20dp in menus.
- **Logo:** two linked rings, drawn as white strokes on Ink (`branding/ortol-flat.svg`).

---

## 9. Accessibility

- Contrast is checked on every generated scheme, with a fallback to the default seed.
- Visible focus outlines (`Modifier.focusOutline`) for keyboard, D-pad and TV.
- Live regions announce state changes, such as "Lyrics not found" and the shuffle state.
- Text scales with the system font size, and lyrics also support pinch to zoom.
- Every animation respects reduced motion.

---

## 10. Porting cheat-sheet

```kotlin
// Compose Multiplatform / Jetpack Compose
MaterialExpressiveTheme(
    colorScheme = dynamicColorScheme(seedColor = Color(0xFF6750A4), isDark = dark, style = PaletteStyle.TonalSpot),
    typography = /* the table in section 3, system font */,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(16.dp), small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(32.dp),
    ),
    motionScheme = MotionScheme.expressive(),
) { /* app */ }
```

```css
/* Web */
:root {
  --ortol-seed: #6750A4;  --ortol-ink: #0F1326;
  --radius-xs: 16px; --radius-sm: 20px; --radius-md: 24px; --radius-lg: 28px; --radius-xl: 32px;
  --space-1: 4px; --space-2: 8px; --space-3: 16px; --space-4: 24px; --space-5: 32px; --space-6: 48px;
  --spring-bouncy: cubic-bezier(.34, 1.56, .64, 1);   /* close to dampingRatio 0.6 */
  --spring-settle: cubic-bezier(.2, .9, .3, 1);
  --enter-rise: 24px; --enter-stagger: 70ms;
}
@media (prefers-reduced-motion: reduce) { * { animation: none !important; transition: none !important; } }
```
