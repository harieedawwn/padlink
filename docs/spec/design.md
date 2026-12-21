# Design

Concept: the shell and caps of a real controller. True black surface, matte molded caps with one lighter rim. The pad is the product; all other UI stays quiet. `design/preview-layouts.png` is the target for the pad.

## Pad
- Styles: `tinted` (default; dark tint of the accent, accent ink, safest for OLED), `solid`, `outline`. Colours derived from one accent:
  tinted fill = mix(#0B0B0C, accent, 20%), rim = 55%, ink = accent · solid fill = accent, rim = 25% toward black, ink = 82% toward black · outline: no fill, rim and ink = accent.
- 9 accents in `seed/themes.json`, a custom colour picker (hue ring + lightness + hex field), a switch "Màu riêng cho A B X Y", and an optional colour per button. Ink always keeps ≥ 4.5:1 on its cap: compute it, lighten or darken if needed.
- Pressed: cap scales to 0.94 and brightens 18% in 40 ms, returns in 90 ms ease-out. Stick knob follows the finger with no easing. A slide trigger fills with the value.
- One "•••" control (id `chrome`, 10u circle) sits at C,B y=7 in landscape and C,T y=9 in portrait, neutral grey, always present, not editable.

## App UI
- Background #000000, surfaces #141416 and #1E1E21, text #F3F1EC, secondary #A9A6A0, accent = the user's accent. Radius 20 for sheets, 14 for cards and fields, full round only for toggles and chips. One 4dp spacing scale. System font. Sizes 13/15/17/22/28; weights 400 and 600.
- Material 3 components restyled through the theme; ripple stays. No gradients, glow, glass, coloured shadows, emoji, badges above titles, decorative icons in tiles, or hint boxes explaining buttons.
- Touch targets ≥ 48dp. All text fits at 320dp width and font scale 1.3.
- Motion: only transform and opacity, 120-220 ms, ease-out; respects "remove animations".

## Screens
**Home** (one scroll, both orientations): title row with a settings icon; a connection row with state text and one primary button "Kết nối" / "Ngắt"; then layouts as large live previews drawn by the same renderer (one column in portrait, two in landscape). Tap a preview = play. Each card shows its name and a "Sửa" button; long press or ⋮ : Đổi tên, Nhân bản, Chia sẻ, Xoá. Presets can be edited; editing one creates a copy. Last row: "Tạo bố cục mới" and "Nhập từ tệp". Playing without a connection is allowed (try mode): the panel shows "Chưa kết nối".

**Connect sheet**: three rows, each with one plain line: Bluetooth "Không cần cài gì trên PC", Wi-Fi "Cần mở PadLink PC, cùng mạng", Cáp USB "Ít trễ nhất, cần mở PadLink PC". Choosing one shows its live state and only the steps still missing. PCs found on the network appear as a tappable list; the last used PC reconnects by itself.

**Play**: only the pad. "•••" or Back opens a small panel: connection state with ms, switch layout, edit, lock orientation, exit. Opening it releases all controls.

**Editor**: works directly on the pad at real size.
- Tap selects, drag moves with snapping to a 2u grid, to other controls' centres and edges, and to the mirror position, with a guide line. A second tap on overlapping controls selects the one below.
- Handles: right edge = width, top edge = height, corner = both.
- Inspector: a compact panel that docks to the side away from the selection (bottom or top in portrait), so it never covers the control. Three tabs: **Kích thước** (toggle "Khoá tỉ lệ": on = one slider "Cỡ"; off = two sliders "Rộng" and "Cao", each with − and + and a number), **Màu** (accents, custom, "Áp dụng cho tất cả"), **Chức năng** (action(s), kiểu bấm hold/toggle/turbo, label text, shape; stick: dead zone, curve; trigger: chạm / kéo / kéo ngược).
- Toolbar: Xong, Hoàn tác, Làm lại, Thêm, Nhân bản, Xoá, Cài đặt bố cục. It collapses while dragging.
- Thêm: a grid of every control drawn at small size: hai cần, D-pad, cụm ABXY (adds four buttons), A B X Y LB RB, LT/RT chạm, LT/RT kéo, View, Menu, Home, L3, R3, nút combo.
- Cài đặt bố cục: tên, phím tăng âm lượng, phím giảm âm lượng (any action), nhãn Xbox/PlayStation, cần nổi, kiểu nút, độ đậm. Under the volume fields one line: "Android giữ phím âm lượng khoảng 0,15 giây, hợp với nút không cần bấm gấp."
- Landscape and portrait are edited separately; the editor follows the phone's orientation. "Tạo lại từ chiều kia" converts the other orientation.
- Leaving with changes saves automatically; undo covers mistakes.

**Settings**: rung khi chạm (tắt/nhẹ/mạnh), rung từ game, hướng màn hình (tự xoay/ngang/dọc), giữ kết nối khi ra ngoài, thử cảm ứng đa điểm, giới thiệu (version, credits).

Copy tone: standard, friendly Vietnamese, short; buttons say what they do. Errors say what to do next.
