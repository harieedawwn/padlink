# Layout model and touch engine (core)

## Units
`1u = shortSide / 100` of the play area. A control stores an anchor `a` (two letters: L/C/R + T/C/B), the offset `x,y` of its **centre** from that anchor edge in u, positive inward (for C: signed, +x right, +y down), and `w,h` in u. This keeps sizes and thumb distance equal on 16:9 and 21:9. The editor re-picks the nearest anchor after a drag; users never see anchors.

## JSON
`seed/presets.json` holds three presets, each with a `landscape` and a `portrait` control list. They pass an overlap check at 16:9, 18:9, 19.5:9, 21:9; keep that check as a test.
```
Layout  { id, name, landscape:[Control], portrait:[Control], theme?:{accent,style,perAbxy}, labels:"xbox"|"ps", opacity:0.3..1, floatingSticks:Boolean, volUp?:Action, volDown?:Action }
Control { id, kind, actions?, side?, a,x,y,w,h, shape?:"circle"|"pill"|"square", label?, color?, mode?, dz?, curve? }
```
- kinds: `button`, `dpad`, `stick` (side L/R), `trigger` (LT/RT). Several `actions` on a button = combo. Actions: A B X Y LB RB LT RT L3 R3 VIEW MENU GUIDE UP DOWN LEFT RIGHT.
- button `mode`: hold (default), toggle, turbo (12 Hz). trigger `mode`: tap (0 or 1), slide, slideInv.
- Reader ignores unknown keys, fills defaults, clamps sizes to 6..100u, caps 40 controls per orientation, and rejects a file without a valid layout with a readable message.
- PlayStation labels: A→✕, B→○, X→□, Y→△, LB/RB→L1/R1, LT/RT→L2/R2, VIEW→Create, MENU→Options. Drawn as vectors, not font glyphs. Signals sent stay the same.

## Touch engine
`TouchEngine.onEvent(pointerId, phase, x, y)` updates one PadState; plain Kotlin, tested without Android.
- Each finger owns one control from down to up. Up to 10 fingers. Several fingers on one button: released when the last lifts.
- Hit test: topmost control containing the point; otherwise the nearest control within 3u of its edge.
- Rolling: a finger that went down on a plain `button` may slide onto another plain `button`; the first is released when the second is hit. Sticks, triggers and D-pad never hand over.
- D-pad: 8 directions, dead centre 20% of the radius, 5° hysteresis at sector borders, keeps tracking outside its circle.
- Stick: output = finger offset / (0.5·w·0.75), clipped to a unit circle, radial dead zone `dz` (default 0.08) rescaled to start at 0, then `|v|^curve` (default 1.0, range 0.5..2.5). Keeps tracking anywhere. `floatingSticks`: the base centres under the first touch inside the control, and drags along when the finger goes past full travel.
- Trigger slide: value follows the finger along the long axis, 0 at the bottom end and 1 at the top, 8% margin at both ends; `slideInv` flips it. Release → 0.
- `cancelAll()` on ACTION_CANCEL, rotation, pause, panel open. After it the state is exactly neutral.
- Volume keys: consumed only on the play screen and only when bound; a press is held at least 40 ms.
