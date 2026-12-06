package com.gathin.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * now_playing: Android only hands the active media sessions (MediaSessionManager.getActiveSessions) to an app whose
 * notification listener the owner allowed. This listener exists for that and nothing else: it reads no
 * notification. Granted over ADB:
 * cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListenerService
 */
public class MediaListenerService extends NotificationListenerService {
}
