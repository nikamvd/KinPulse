# Design files

| File | What it is | Status |
|---|---|---|
| [`device-screens.md`](device-screens.md) | **Start here for device work.** Spec for adding, connecting, sharing and removing oximeters: behaviour, wording, what is built and what isn't | Approved 2026-12-22 |
| [`device-screens/`](device-screens/) | Pictures of the 16 approved screens (390 × 844 pt at 2×) | Approved |
| [`device-screens.html`](device-screens.html) | The same screens as HTML. Use it for exact sizes, spacing, colours and wording. Links between screens work | Approved |
| [`design-tokens.md`](design-tokens.md) | Colours, type, orb states, motion, spacing, accessibility. Applies to every screen | Current |
| [`bio-orb-screens.html`](bio-orb-screens.html) | First full screen set. Its pairing and device screens are replaced by `device-screens` | Partly replaced |
| [`icon/`](icon/) | App icon master files | Current |
| `ui-directions.html`, `wireframes-v1.html` | Early explorations | Reference only |

If files disagree, trust them in this order: `device-screens.md`, `design-tokens.md`, `device-screens.html`, `bio-orb-screens.html`.
How the app works underneath is in [`../DESIGN.md`](../DESIGN.md) (§19 for devices).

## Rules for any new screen

1. The orb is the reading: one large element per screen, everything else quiet.
2. **Colour shows signal or connection state, never whether a value is good or bad.** No red or green for SpO₂ or pulse.
3. Every state has words as well as colour.
4. "Off" is normal, so it looks calm. Keep amber for things the user can fix.
5. Always show whose reading it is.
6. Simulated data is always labelled.
7. Text for an action says what it does ("Remove oximeter", not "OK").
8. Touch targets are at least 48 dp. Text must still fit at 200% size.
9. Use the shared parts in `shared-ui/.../ui/components/` (`Panel`, `ListRow`, `RadioRow`, `PillButton`, `FlowBar`, `MiniOrb`, `BioOrb`) before making new ones.
