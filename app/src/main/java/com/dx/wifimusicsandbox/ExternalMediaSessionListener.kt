package com.dx.wifimusicsandbox

import android.service.notification.NotificationListenerService

/**
 * Optional lightweight MediaSession observer service.
 * When granted Notification Access by the user, MediaSessionManager.getActiveSessions()
 * allows AudioMonitor to identify exact non-sandbox external music apps currently playing
 * even when Shizuku is not running.
 */
class ExternalMediaSessionListener : NotificationListenerService()
