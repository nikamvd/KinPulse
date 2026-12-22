# KinPulse — Bio-Orb Design Tokens

Source of truth for the Bio-Orb UI. Screens: `bio-orb-screens.html`. Code: `shared-ui/src/commonMain/kotlin/app/kinpulse/ui/theme/`.

## 1. Principles

1. **The orb is the reading.** One hero element per screen; everything else is quiet.
2. **Colour = signal and connection state, never value judgement.** No red/green for SpO₂ or pulse values (see DESIGN.md §13).
3. **Never colour alone.** Every state has a text label and a distinct motion.
4. **Calm motion.** Beat follows the real pulse; nothing flashes faster than the heart.
5. **Large, light numerals.** Readable at arm's length by older users.

## 2. Colour

### Night (default dark)

| Token | Hex | Use |
|---|---|---|
| `space` | `#03070C` | Background edge |
| `deep` | `#0C1D2B` | Background centre (radial gradient) |
| `text` | `#E6F6F3` | Primary text |
| `text2` | `#E6F6F3` @ 62% | Secondary text |
| `hairline` | `#FFFFFF` @ 8% | Dividers, panel borders |
| `panel` | `#FFFFFF` @ 3.5% | Panel fill |
| `teal` | `#5EEAD4` | Primary accent, steady orb |
| `tealHi` | `#D1FFF4` | Orb highlight |
| `orbLight` / `orbMid` / `orbLow` | `#8FF5E4` / `#4FD9C6` / `#149C90` | Teal orb body, light to shadow (kept light so numerals are readable) |
| `tealMid` | `#0D9488` | Dark accent |
| `tealLow` | `#064E4B` | Labels on the orb |
| `onTeal` | `#022C2A` | Text on orb / teal buttons |
| `amber` | `#FCD34D` | Weak signal (state, not value) |
| `amberMid` | `#D97706` | Weak orb body |
| `idle` | `#94A3B8` → `#1E293B` | No finger / paused / error orb |
| `heart` | `#FB7185` | Pulse icon, recording ring |
| `violet` | `#C4B5FD` | "Simulated data" marker |

### Dawn (light)

| Token | Hex |
|---|---|
| `background` | `#FFFFFF` → `#F4F1EA` (radial) |
| `text` | `#10302D` |
| `text2` | `#10302D` @ 60% |
| `panel` | `#FFFFFF`, border `#10302D` @ 10% |
| Orb | same teal gradient, drop shadow `#0D9488` @ 35% |

Theme follows the system setting; user can override in Settings.

## 3. Orb

| Property | Value |
|---|---|
| Gradient | radial at (35%, 30%): `tealHi` 0% → `orbLight` 18% → `orbMid` 55% → `orbLow` 85% |
| Glow | outer 50 dp `teal` @ 55%, 120 dp @ 22%; inner shadow bottom-right black @ 35% |
| Sizes | Home 150 dp · Live 170 dp · Session 130 dp · Device badge 44 dp |
| Numeral | Sora 200 (ExtraLight), 52–60 sp, colour `onTeal`, unit 16 sp |

### States

| State | Trigger (PLX flags) | Orb | Motion | Label |
|---|---|---|---|---|
| Steady | valid / validated | teal | beat at pulse rate + ripples | "Signal steady" |
| Measuring | MS bit 5 or 6 | teal @ 75% | breathe 2.4 s | "Measuring…" |
| Weak signal | DSS 3,4,5,6,10 or MS 14 | amber | uneven flicker 1.6 s | "Weak signal" + value marked "estimate" |
| No finger | DSS 11/13/15 or MS 13 | grey | breathe 4 s, no number | "No finger detected" |
| Reconnecting | link lost | hollow dashed ring | rotate 6 s | "Reconnecting · Ns" |
| Device error | DSS 1/14, MS 15 | grey @ 50%, static | none | explicit message |

## 4. Motion

| Animation | Spec |
|---|---|
| Beat | period = `60 / pulseRate` s (clamp 0.3–1.5 s). Keyframes: 0% 1.00 → 12% 1.05 → 28% 0.99 → 40% 1.02 → 100% 1.00 |
| Ripple | 3 rings, 2.5 s ease-out, scale 1 → 1.55, opacity 0.8 → 0, staggered by one beat |
| Orbit particles | 3 dots, 14 s linear rotation |
| Breathe | scale 0.98 ↔ 1.01, opacity 0.8 ↔ 1, 2.4–4 s |
| Waveform | scroll left continuously, 25 mm/s equivalent |
| Screen transitions | fade + 8 dp rise, 250 ms, emphasized easing |
| **Reduce motion** | orb static with soft glow; numerals update with 150 ms crossfade; no ripples or orbit |

## 5. Typography (Sora)

| Style | Size / weight | Use |
|---|---|---|
| `orbValue` | 52–60 sp / 200 | Orb numeral |
| `display` | 40 sp / 200 | Timers, result values |
| `title` | 22 sp / 300 | Screen titles |
| `headline` | 17 sp / 300 | Section headings, state titles |
| `body` | 14 sp / 400 | Rows, buttons |
| `label` | 12 sp / 400 | Secondary text, chips |
| `micro` | 10 sp / 400, +12% tracking | Orb unit labels |

Minimum body text 14 sp; all styles scale with system font size (test at 200%).

## 6. Shape and spacing

- Spacing scale: 4, 8, 12, 16, 20, 24, 32 dp. Screen side padding 18 dp.
- Radii: chips/buttons full pill · panels 20 dp · tiles 20 dp.
- Touch targets ≥ 48 dp.
- Navigation: 4-dot pager (Home, Live, History, Devices); active dot stretches to 22 dp pill.

### Vertical layout (added after first device test)

Screens are split into **zones**, and leftover height is shared between them with flexible spacers, so content fills tall phones (iPhone 15: ~760 dp usable) instead of bunching at the top:

| Zone | Contents | Spacing |
|---|---|---|
| Header | greeting / status chip / title | 16 dp from top |
| Hero | the orb + its values | orb = clamp(27–29 % of screen height, 140–230 dp); 24 dp to values on tall screens, 14 dp on small |
| Info | panels | flexible gap above |
| Action | primary buttons | anchored 20 dp above the page dots |

- Flexible spacer weights: Home 1 : 1 (hero centred, panel anchored low); Live 0.8 / 0.5 / 0.5 / 0.6 (orb · waveform · panel · buttons).
- Panel rows 15 dp vertical padding; buttons 54 dp tall; 12 dp between side-by-side buttons; 20 dp side margins.
- List-style screens (Devices, History) stay top-aligned with 24 dp between sections, but their primary action is anchored at the bottom.
- Home and Live don't scroll; sizes scale with height instead. History scrolls.

## 7. Accessibility

- Contrast: `text` on `space` ≈ 17:1; `text2` ≥ 7:1; `onTeal` on orb body ≥ 7:1 (verify mid-gradient).
- Screen reader: orb announces "Oxygen 98 percent, pulse 72, signal steady"; live updates at most every 5 s.
- State changes also trigger a gentle haptic (no sound by default).
