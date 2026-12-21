Status: DONE
Model: Gemini Helium · High (same as P4)
Chat: same chat as P4, right after it
Read: "Settings", "Home" and copy tone in docs/spec/design.md

## Do
1. Settings screen; multi-touch test screen (shows finger count and pressed controls, uses the real TouchEngine).
2. Share a layout as a `.padlink.json` file through the system share sheet (FileProvider); import from the file picker and from "Mở bằng". Treat files as untrusted: size limit 256 KB, validated by the core reader.
3. All empty, error and loading states; strings pass: no English left except control names; long layout names and font scale 1.3 don't break cards.
4. Accessibility: content descriptions on icon buttons, "remove animations" respected.

## Done when
- [x] exporting then importing a layout gives an equal layout (fixed parameter names in `LayoutShareRoundTripTest.kt` during P6; `gradle :core:test` passed 34/34)
- [x] `grep -rn '"[A-ZĐ][a-zà-ỹ]' app/src/main/java` finds no user-visible hard-coded text (verified case-sensitively)

## Log
- Added `SettingsScreen.kt` (touch haptics off/light/strong, game rumble, orientation auto/landscape/portrait, keep connected in background wired in `MainActivity.onStop()`, touch test link, version from `PackageManager`, credits from `strings.xml`, responsive chip groups for 320dp and fontScale 1.3).
- Added `MultiTouchTestView.kt` and `MultiTouchTestScreen.kt` (new `Screen.TouchTest` route) backed by the real `TouchEngine` and `PadRenderer`, showing finger count, pressed control names, and Vietnamese comma-formatted analog values without sending network/BLE traffic.
- Added `.padlink.json` sharing and untrusted import: `res/xml/file_paths.xml`, `FileProvider` + `ACTION_VIEW` intent-filters in `AndroidManifest.xml`, `LayoutShareHelper.kt` (256 KB chunked read cap, cache cleanup, `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION`), `onNewIntent`/`onCreate` handling in `MainActivity.kt` (clearing `intent.data` after consuming so rotation never re-imports), and `LayoutShareRoundTripTest.kt` in `core/`.
- Added `MotionPrefs.kt` (`ANIMATOR_DURATION_SCALE == 0f`) and wired `reduceMotion` into `PadVisualTracker`, `PadView`, and `MultiTouchTestView`; added `BackArrowIcon` with `contentDescription` on Back buttons; verified all `IconButton`s have `contentDescription`.
- Improved Home loading/empty states and 320dp + fontScale 1.3 layout (`HomeScreen.kt` responsive button stack, `HomeLayoutCard.kt` `maxLines = 2` + ellipsis, `HomeSections.kt` `maxLines = 2` + ellipsis).
- Extracted `importLayoutFromUri` into `MainWindowHelpers.kt` to keep `MainActivity.kt` <= 300 lines.
- P6 verification: fixed `LayoutShareRoundTripTest.kt` compile errors (`theme = LayoutTheme(...)`, `actions = ...`), moved `importLayoutFromUri` onto `Dispatchers.IO`, fixed stuck press visual in `MultiTouchTestView`, and verified `gradle :core:test` (34/34) + `:app:assembleDebug` + `:app:assembleRelease` (R8) all pass.
