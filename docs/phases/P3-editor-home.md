Status: DONE
Model: Gemini 4 Neon · Medium. Interface craft; Helium tends to miss visual details.
Chat: new
Read: docs/spec/design.md, docs/spec/layouts.md; open design/preview-layouts.png once

## Do
1. Editor exactly as in design.md: direct drag, snapping, handles, docked inspector, separate width and height, undo and redo, add grid, layout settings with volume keys.
2. Themes: accents, custom picker, three styles, per-button colour, separate ABXY colours, PlayStation labels as vectors.
3. Home finished: cards, menu actions, create, duplicate, delete with undo snackbar.
4. Put editor logic (select, move, resize, snap, undo) in `:core` as pure functions with tests; UI only calls them.

## Done when
- [x] a control can be made 60u wide and 10u high with the sliders and with the handles
- [x] the inspector never overlaps the selected control, in both orientations, on a 360×640 dp screen
- [x] tests: anchor re-pick keeps the position within 0.1u, snap, resize limits, 50 undo steps
- [x] contrast rule for ink is tested for all accents and styles

## Log
- Core (`CapPalette`, `EditorSnap`, `ControlTemplates`, `EditorPlacement`, `EditorEngine`): pure editor reducer (select with overlap cycling, drag + 2u grid/centre/edge/mirror snap + anchor re-pick, 3 resize handles + 6..100u independent width/height, 50-step undo/redo, add/ABXY cluster/duplicate/delete, orientation conversion, non-overlapping inspector placement) and pure ARGB/HSL contrast math (`>= 4.5:1`).
- Renderer & theme: `PadPalette` delegates to `CapPalette`; `PadRenderer` renders non-square circular buttons as ovals so 60u×10u caps display accurately; `PadGlyphs` draws PlayStation vector glyphs and maps L1/R1/L2/R2/Create/Options.
- Editor UI (`EditorScreen`, `EditorCanvas`, `EditorToolbar`, `EditorInspector`, `EditorColorTab`, `EditorFunctionTab`, `AddControlSheet`, `LayoutSettingsSheet`, `ColorPickerDialog`): direct-manipulation pad editor with collapsing toolbar, non-overlapping docked inspector, hue-ring + lightness + hex picker, 20-control visual add grid, layout settings with volume-key pickers + 0.15s note, auto-save on exit.
- Home UI (`HomeScreen`, `HomeLayoutCard`, `HomeSections`, `LayoutListOps`): settings gear icon, card menu (long-press / ⋮: rename, duplicate, share JSON, delete with undo snackbar), preset edit creates a copy, create new layout, import JSON from file.
- Verified: `gradle :core:test :app:assembleDebug -q` passed locally (including `EditorEngineTest` and `CapPaletteContrastTest` across all 9 seed accents, 4 ABXY colours, custom extremes, and all 3 styles). Not tested on a real phone.
