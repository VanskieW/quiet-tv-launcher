package io.github.vanskiew.quiettv;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Android lets the home screen see which app is playing media
 * (MediaSessionManager requires an enabled notification listener). It reads no notifications.
 */
public class NowPlayingListener extends NotificationListenerService {
}
