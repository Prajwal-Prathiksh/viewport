# Now playing card (now_playing)

The launcher reads media sessions through its notification listener `MediaListenerService` (it reads no
notification). Grant once after a fresh install, over ADB:

    TV_HOST=<tv ip> tools/venv/bin/python tools/tv.py \
      'cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListenerService'

Check: `settings get secure enabled_notification_listeners` lists it. A reinstall over the old APK keeps the grant.
Without it the card never shows (logcat tag `TvHome.NowPlaying` says so once).

Theme keys (theme/config.json): `now_playing`, `now_playing_gallery`, `now_playing_linger_seconds` (10),
`now_playing_recent_minutes` (10), `gallery_idle_minutes_playing` (2).

On Home: Right along the dock to the round Inputs/Settings buttons, Up = the card. OK play/pause, Left/Right
previous/next, hold OK or Menu opens the app, Down back to the button. Up from an app tile still opens the gallery.
