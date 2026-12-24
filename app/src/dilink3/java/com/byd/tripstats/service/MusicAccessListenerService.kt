package com.byd.tripstats.service

import android.service.notification.NotificationListenerService

/**
 * Never runs: switched off in the manifest. Its approval is what lets the music controls see the
 * media sessions; see `util/MusicAccess`. Reads no notifications.
 */
class MusicAccessListenerService : NotificationListenerService()
