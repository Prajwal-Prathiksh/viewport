# Now playing card (now_playing)

The launcher reads media sessions through its notification listener `MediaListenerService` (it reads no
notification). Grant once after a fresh install, over ADB:

    TV_HOST=<tv ip> tools/venv/bin/python tools/tv.py \
      'cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService'

Check: `settings get secure enabled_notification_listeners` lists it. A reinstall over the old APK keeps the grant.
Without it the card never shows (logcat tag `Viewport.NowPlaying` says so once).

Theme keys (theme/config.json): `now_playing`, `now_playing_gallery`, `now_playing_linger_seconds` (10),
`now_playing_recent_minutes` (10), `gallery_idle_minutes_playing` (2).

On Home the music pill sits bottom right while the date and pills show (after OK). Down opens the full-screen scene,
its cover flying out of the pill. In the scene: Up or Back returns, Down cycles Orbit, Tide and Prism, Left/Right seek
±10 s (30 s steps once held 1.8 s), OK play/pause, hold OK (or Info/Menu) opens the visual-sync control, where
Left/Right move the spectrum's delay 20 ms; Channel Up/Down skip tracks.
