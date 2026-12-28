package com.gathin.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * Minimal NotificationListenerService whose sole purpose is to grant
 * MediaSessionManager.getActiveSessions(...) access so the launcher's
 * Now Playing pill can read active media metadata and transport controls.
 *
 * Enable once via ADB:
 *   adb shell cmd notification allow_listener com.gathin.tvhome/.NowPlayingListener
 */
public class NowPlayingListener extends NotificationListenerService {
}
