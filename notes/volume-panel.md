# Custom volume panel: tested, dropped (2026-12-06)

Goal: replace the stock volume panel with our own bar (liquid glass, Day/Night) in every app and on HDMI.
Outcome: our own bar can be drawn **over** TCL's panel in every app, but TCL's panel cannot be **hidden** without
root or disabling SystemUI. The owner wanted only ours or nothing, so the experiment was removed: code, theme key,
TV flag file and commits. The TV's settings, disabled list and accessibility services were checked against a
backup made before the test, and they match.

TV: TCL 55QM6K (G08), Google TV 14 / SDK 34, firmware UTT2.250416.001 AU14. Audio: soundbar on HDMI 4 over eARC,
with HDMI-CEC volume control on.

## How the volume path works on this TV

- **The panel is TCL's, not Google's.** `com.tcl.volume.TclVolumeDialogImpl` / `TclVolumeFunction` live inside
  `com.android.systemui` (log tags `volume.TclVolumeDialogImpl`, `volume.tclvolumeFunction`). It is a SystemUI
  plugin (`com.android.systemui.plugins.tcl.TclVolumeController`).
- **TV remote Volume key:** handled by the firmware in `interceptKeyBeforeQueueing`
  (`WindowManager: dispatching volume key in handleVolumeKey`). The key is then **not passed to the user**, so an
  accessibility service never sees Volume Up/Down/Mute (`onKeyEvent` never fires for them, which we checked with a
  log line). AudioService applies it with flags 4097 (`FLAG_SHOW_UI | FLAG_FROM_KEY`), TCL's panel opens, and
  `TclHdmiControlService` sends CEC `<User Control Pressed> Volume up/down/mute` to the soundbar (05:44).
- **The soundbar answers** with CEC `<Report Audio Status> 50:7A:xx` (bit 7 = mute, low 7 bits = level 0–100).
  The TV applies it with `setStreamDeviceVolume(3, 0x40000 hdmi_arc, level, flag 256)`, where flag 256 is
  `FLAG_HDMI_SYSTEM_AUDIO_VOLUME` and has no SHOW_UI.
- **Soundbar remote:** only the `<Report Audio Status>` arrives (flags 256), and **TCL's panel does not open**.
  Android still broadcasts `android.media.VOLUME_CHANGED_ACTION`.
- **Holding the TV remote's key:** while any accessibility service filters keys (`HomeKeyService`, needed for the
  remapped tv+/Netflix/Prime/Apple TV/TV buttons), the firmware doesn't repeat a held volume key: one or two steps
  and then it stops. The launcher's existing `volume_pauses_filter` switch (pause the filter for 4 s after a volume
  change) brings the ramp back, but for those 4 s the remapped buttons do their stock action. This was **left off**.
- **During a hold, the TV's own number is wrong.** AudioService guesses ahead by about 3 per repeat (6 → 9 → 12,
  sometimes 0) between the soundbar's real one-step reports (7, 8). Any UI that reads `getStreamVolume` jumps
  around. Fix if this is ever picked up again: accept only ±1 moves, and take the settled value about 450 ms after
  the last change.
- **Mute:** `STREAM_MUTE_CHANGED_ACTION` follows the soundbar's mute bit. While muted, TCL leaves a small
  slashed-speaker icon blinking at the right edge (box x 1750–1837, y 645–732 on 1920×1080), shown and hidden by
  `MSG_ACTION_HIDE_MUTE`.
- **TCL's volume panel position:** a slim vertical bar at the right edge, about x 1750–1835, y 340–735.

## What we tried

1. **Change the volume from the shell without the UI flag** (`cmd media_session volume --stream 3 --adj raise`):
   refused, with `SecurityException: com.android.server.media from uid 2000 not allowed to perform
   AUDIO_MEDIA_VOLUME`. Over ADB we can only change the volume with `input keyevent`, which shows the panel.
2. **Catch the keys in the accessibility helper** and call `adjustStreamVolume(STREAM_MUSIC, dir, 0)`: never runs,
   because the firmware keeps the volume keys (see above). This is the same firmware behaviour as upstream #1100 on a TCL G03.
3. **Draw our own bar over TCL's** (`TYPE_ACCESSIBILITY_OVERLAY` from `HomeKeyService`, driven by
   `VOLUME_CHANGED_ACTION` / `STREAM_MUTE_CHANGED_ACTION`, registered with `RECEIVER_NOT_EXPORTED`). **It worked**
   on Home, in YouTube and for the soundbar remote. The accessibility overlay layer draws above TCL's volume window.
   It needed:
   - an opaque bar slightly bigger than TCL's;
   - a hide delay longer than TCL's 3 s timeout (3.6 s);
   - the ±1 filter above;
   - a round mute badge over TCL's blinking mute icon for as long as the TV is muted.

   The owner rejected it because TCL's panel is still drawn underneath.

## Why TCL's panel can't be hidden (checked in the TV's own SystemUI code, pulled and read with dexdump)

- **No setting turns it off.** It only looks at:
  - `tcl_device_out_type` (output device mode): picks the panel style, and it also decides where the sound goes;
  - a "T-Link" flag: `isEnableShowCecDialog()` only logs "don't show UI", then the panel shows anyway.

  `showArcUI` returns early only when the music stream isn't routed to hdmi_arc.
- **Its plugin interface** (`TclVolumeController`) and Android's own volume controller hook
  (`setVolumeController`, STATUS_BAR_SERVICE) only accept system-signed / TCL-signed code.
- **A runtime resource overlay on SystemUI** would need a system-signed or preinstalled overlay.
- **What would actually remove it, all rejected:**
  - root, plus a hook that no-ops `TclVolumeDialogImpl`: a locked bootloader, a wiped TV, likely Widevine
    L1 lost (streaming apps drop to low quality), redone after every update;
  - `pm disable-user com.android.systemui`: on the never-disable list, possible boot loop (#884);
  - changing `tcl_device_out_type`: risks moving audio off the soundbar;
  - turning off CEC volume control (`hdmi_control_volume_control_enabled=0`): the TV remote stops controlling
    the soundbar, and TCL still shows a panel.
- **The only stock way to see no TCL panel at all:** change the volume with the soundbar's own remote.

## If this is ever revisited

The overlay code was in a local commit that has since been deleted on purpose. Rebuild it from the notes above:
- a key helper broadcast receiver;
- the accessibility overlay;
- the ±1 settle filter;
- the mute badge;
- an off-by-default switch;
- positions computed from the screen size rather than fixed pixels.

A TCL firmware update that moves its panel would let parts of it show around ours.
