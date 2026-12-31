package top.niunaijun.blackbox.proxy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import androidx.annotation.Nullable;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.dispatcher.AppServiceDispatcher;
import top.niunaijun.blackbox.utils.Slog;


public class ProxyService extends Service {
    public static final String TAG = "StubService";
    private static final String ACTION_MEDIA_KEEPALIVE = "com.dx.wifimusicsandbox.ACTION_MEDIA_KEEPALIVE";
    private static final String ACTION_MEDIA_PREV = "com.dx.wifimusicsandbox.ACTION_MEDIA_PREV";
    private static final String ACTION_MEDIA_PLAY_PAUSE = "com.dx.wifimusicsandbox.ACTION_MEDIA_PLAY_PAUSE";
    private static final String ACTION_MEDIA_NEXT = "com.dx.wifimusicsandbox.ACTION_MEDIA_NEXT";
    private static final String MEDIA_CHANNEL_ID = "dx_wifi_sandbox_media_player";
    private static volatile ProxyService sActiveInstance;
    private static final ThreadLocal<Boolean> sInSelfForegroundCall = new ThreadLocal<>();
    private PowerManager.WakeLock mWakeLock;
    private WifiManager.WifiLock mWifiLock;
    private MediaSession mMediaSession;
    private boolean mInForeground = false;
    private String mCachedAppLabel;
    private PendingIntent mCachedContentPi;
    private long mLastPromoteElapsedMs = 0L;
    private String mLastTitle;
    private String mLastText;
    private MediaSession.Token mLastToken;
    private long mLastMediaKeyElapsedMs = 0L;

    public static boolean isSelfForegroundCall() {
        return Boolean.TRUE.equals(sInSelfForegroundCall.get());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sActiveInstance = this;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        sActiveInstance = this;
        return AppServiceDispatcher.get().onBind(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        sActiveInstance = this;
        if (intent == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_MEDIA_KEEPALIVE.equals(action)) {
            enterMediaForegroundInternal(null, null, null, null);
            return START_NOT_STICKY;
        }
        if (ACTION_MEDIA_PREV.equals(action)) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            return START_NOT_STICKY;
        }
        if (ACTION_MEDIA_PLAY_PAUSE.equals(action)) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            return START_NOT_STICKY;
        }
        if (ACTION_MEDIA_NEXT.equals(action)) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
            return START_NOT_STICKY;
        }
        try {
            AppServiceDispatcher.get().onStartCommand(intent, flags, startId);
        } catch (Throwable t) {
            Slog.w(TAG, "AppServiceDispatcher.onStartCommand ignored: " + t.getMessage());
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        releaseMediaSession();
        releaseKeepAliveLocks();
        if (sActiveInstance == this) {
            sActiveInstance = null;
        }
        super.onDestroy();
        AppServiceDispatcher.get().onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        AppServiceDispatcher.get().onConfigurationChanged(newConfig);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AppServiceDispatcher.get().onLowMemory();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        AppServiceDispatcher.get().onTrimMemory(level);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        AppServiceDispatcher.get().onUnbind(intent);
        return false;
    }

    public static void promoteToMediaForeground() {
        promoteToMediaForeground(null);
    }

    public static void promoteToMediaForeground(@Nullable Notification sourceNotif) {
        String title = null;
        String text = null;
        MediaSession.Token externalToken = null;
        android.graphics.drawable.Icon largeIcon = null;
        if (sourceNotif != null && sourceNotif.extras != null) {
            try {
                CharSequence csTitle = sourceNotif.extras.getCharSequence(Notification.EXTRA_TITLE);
                if (csTitle != null && csTitle.length() > 0) title = csTitle.toString();
                CharSequence csText = sourceNotif.extras.getCharSequence(Notification.EXTRA_TEXT);
                if (csText != null && csText.length() > 0) text = csText.toString();
                Object tok = sourceNotif.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
                if (tok instanceof MediaSession.Token) {
                    externalToken = (MediaSession.Token) tok;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    android.graphics.drawable.Icon srcIcon = sourceNotif.getLargeIcon();
                    if (srcIcon != null && (srcIcon.getType() == android.graphics.drawable.Icon.TYPE_BITMAP
                            || srcIcon.getType() == android.graphics.drawable.Icon.TYPE_ADAPTIVE_BITMAP)) {
                        largeIcon = srcIcon;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        ProxyService svc = sActiveInstance;
        if (svc == null) {
            try {
                Context ctx = BlackBoxCore.getContext();
                int bpid = BActivityThread.getAppPid();
                if (ctx != null && bpid >= 0) {
                    Intent i = new Intent(ACTION_MEDIA_KEEPALIVE);
                    i.setClassName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyService(bpid));
                    ctx.startService(i);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        svc.enterMediaForegroundInternal(title, text, externalToken, largeIcon);
    }

    public static void demoteFromMediaForeground() {
        ProxyService svc = sActiveInstance;
        if (svc != null) {
            svc.exitMediaForegroundInternal();
        }
    }

    private void dispatchMediaKey(int keyCode) {
        try {
            long now = SystemClock.uptimeMillis();
            if (now - mLastMediaKeyElapsedMs < 180L) {
                return;
            }
            mLastMediaKeyElapsedMs = now;
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        } catch (Throwable ignored) {
        }
    }

    private String resolveCurrentAppLabel() {
        if (mCachedAppLabel != null) {
            return mCachedAppLabel;
        }
        String vPkg = BActivityThread.getAppPackageName();
        if (vPkg == null || vPkg.isEmpty()) return getString(top.niunaijun.blackbox.R.string.bcore_daemon_notif_title);
        try {
            android.content.pm.ApplicationInfo ai = BlackBoxCore.getBPackageManager().getApplicationInfo(vPkg, 0, BActivityThread.getUserId());
            if (ai != null) {
                CharSequence label = getPackageManager().getApplicationLabel(ai);
                if (label != null && label.length() > 0) {
                    mCachedAppLabel = label.toString();
                    return mCachedAppLabel;
                }
            }
        } catch (Throwable ignored) {
        }
        mCachedAppLabel = vPkg;
        return mCachedAppLabel;
    }

    private PendingIntent resolveContentPendingIntent() {
        if (mCachedContentPi != null) {
            return mCachedContentPi;
        }
        try {
            Intent launchIntent = new Intent(Intent.ACTION_MAIN);
            launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            launchIntent.setPackage(getPackageName());
            launchIntent.setClassName(getPackageName(), "com.dx.wifimusicsandbox.MainActivity");
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                piFlags |= PendingIntent.FLAG_IMMUTABLE;
            }
            mCachedContentPi = PendingIntent.getActivity(this, 41000, launchIntent, piFlags);
        } catch (Throwable ignored) {
        }
        return mCachedContentPi;
    }

    private void ensureMediaSession(String appLabel, String title, String artist) {
        try {
            if (mMediaSession == null) {
                mMediaSession = new MediaSession(this, "DXWifiMusicSandbox");
                mMediaSession.setCallback(new MediaSession.Callback() {
                    @Override
                    public void onPlay() {
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
                    }

                    @Override
                    public void onPause() {
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
                    }

                    @Override
                    public void onSkipToNext() {
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
                    }

                    @Override
                    public void onSkipToPrevious() {
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                    }
                });
            }
            mMediaSession.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title != null ? title : getString(top.niunaijun.blackbox.R.string.bcore_media_meta_title, appLabel))
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist != null ? artist : getString(top.niunaijun.blackbox.R.string.bcore_media_meta_artist))
                    .build());
            mMediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY
                            | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                    .build());
            mMediaSession.setActive(true);
        } catch (Throwable t) {
            Slog.w(TAG, "ensureMediaSession failed: " + t.getMessage());
        }
    }

    private void releaseMediaSession() {
        try {
            if (mMediaSession != null) {
                mMediaSession.setActive(false);
                mMediaSession.release();
                mMediaSession = null;
            }
        } catch (Throwable ignored) {
        }
    }

    private PendingIntent makeActionPendingIntent(String action, int reqCode) {
        Intent i = new Intent(this, this.getClass());
        i.setAction(action);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this, reqCode, i, piFlags);
    }

    private synchronized void enterMediaForegroundInternal(
            @Nullable String sourceTitle,
            @Nullable String sourceText,
            @Nullable MediaSession.Token externalToken,
            @Nullable android.graphics.drawable.Icon largeIcon) {
        try {
            long now = SystemClock.elapsedRealtime();
            boolean sameContent = mInForeground
                    && (sourceTitle == null ? mLastTitle == null : sourceTitle.equals(mLastTitle))
                    && (sourceText == null ? mLastText == null : sourceText.equals(mLastText))
                    && (externalToken == null ? mLastToken == null : externalToken.equals(mLastToken));
            if (sameContent && (now - mLastPromoteElapsedMs) < 5000L) {
                return;
            }
            if (mInForeground && (now - mLastPromoteElapsedMs) < 1000L) {
                return;
            }

            String appLabel = resolveCurrentAppLabel();
            MediaSession.Token sessionToken = externalToken;
            if (sessionToken != null) {
                // Virtual app already owns a real MediaSession (with track info, cover art & seekbar).
                // Release any fallback session so we never duplicate or hijack media buttons.
                releaseMediaSession();
            } else {
                ensureMediaSession(appLabel, sourceTitle, sourceText);
                if (mMediaSession != null) {
                    sessionToken = mMediaSession.getSessionToken();
                }
            }

            // Always use a guaranteed Android framework drawable; in virtual app processes
            // getApplicationInfo().icon can point to a virtual APK resource ID rejected by host NMS.
            int smallIcon = android.R.drawable.ic_media_play;

            PendingIntent contentPi = resolveContentPendingIntent();

            Notification.Builder nb = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? new Notification.Builder(this, MEDIA_CHANNEL_ID)
                    : new Notification.Builder(this);

            String notifTitle = getString(top.niunaijun.blackbox.R.string.bcore_media_notif_title, appLabel);
            String notifText;
            if (sourceTitle != null && !sourceTitle.isEmpty()) {
                notifText = (sourceText != null && !sourceText.isEmpty())
                        ? (sourceTitle + " — " + sourceText)
                        : sourceTitle;
            } else {
                notifText = getString(top.niunaijun.blackbox.R.string.bcore_media_notif_keepalive);
            }

            nb.setSmallIcon(smallIcon)
                    .setContentTitle(notifTitle)
                    .setContentText(notifText)
                    .setSubText(getString(top.niunaijun.blackbox.R.string.bcore_daemon_notif_title))
                    .setOngoing(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setCategory(Notification.CATEGORY_TRANSPORT);

            if (largeIcon != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nb.setLargeIcon(largeIcon);
            }

            if (contentPi != null) {
                nb.setContentIntent(contentPi);
            }

            // Use a custom RemoteViews layout in BOTH compact and expanded slots so OriginOS
            // always renders the directly clickable icon transport buttons (prev / play-pause / next)
            // immediately on pull-down with ZERO expanding needed!
            try {
                android.widget.RemoteViews rv = new android.widget.RemoteViews(
                        BlackBoxCore.getHostPkg(),
                        top.niunaijun.blackbox.R.layout.dx_notification_media_bar
                );
                rv.setTextViewText(top.niunaijun.blackbox.R.id.tv_media_title, notifTitle);
                rv.setTextViewText(top.niunaijun.blackbox.R.id.tv_media_subtitle, notifText);
                rv.setOnClickPendingIntent(
                        top.niunaijun.blackbox.R.id.btn_media_prev,
                        makeActionPendingIntent(ACTION_MEDIA_PREV, 41001)
                );
                rv.setOnClickPendingIntent(
                        top.niunaijun.blackbox.R.id.btn_media_play_pause,
                        makeActionPendingIntent(ACTION_MEDIA_PLAY_PAUSE, 41002)
                );
                rv.setOnClickPendingIntent(
                        top.niunaijun.blackbox.R.id.btn_media_next,
                        makeActionPendingIntent(ACTION_MEDIA_NEXT, 41003)
                );
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    nb.setCustomContentView(rv);
                    nb.setCustomBigContentView(rv);
                    nb.setStyle(new Notification.DecoratedCustomViewStyle());
                } else {
                    nb.setContent(rv);
                }
            } catch (Throwable rvErr) {
                Slog.w(TAG, "RemoteViews media bar fallback: " + rvErr.getMessage());
                nb.addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_previous, "",
                        makeActionPendingIntent(ACTION_MEDIA_PREV, 41001)).build())
                        .addAction(new Notification.Action.Builder(
                                android.R.drawable.ic_media_pause, "",
                                makeActionPendingIntent(ACTION_MEDIA_PLAY_PAUSE, 41002)).build())
                        .addAction(new Notification.Action.Builder(
                                android.R.drawable.ic_media_next, "",
                                makeActionPendingIntent(ACTION_MEDIA_NEXT, 41003)).build());
            }

            Notification notif = nb.build();
            int notifId = 41000 + Math.max(0, BActivityThread.getAppPid());
            sInSelfForegroundCall.set(Boolean.TRUE);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(notifId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else {
                    startForeground(notifId, notif);
                }
            } finally {
                sInSelfForegroundCall.remove();
            }
            mInForeground = true;
            mLastPromoteElapsedMs = now;
            mLastTitle = sourceTitle;
            mLastText = sourceText;
            mLastToken = externalToken;
            acquireKeepAliveLocks();
            Slog.d(TAG, "Promoted ProxyService to MediaStyle mediaPlayback foreground for " + appLabel + " (externalToken=" + (externalToken != null) + ")");
        } catch (Throwable t) {
            Slog.w(TAG, "enterMediaForegroundInternal failed: " + t.getMessage());
        }
    }

    private synchronized void exitMediaForegroundInternal() {
        try {
            if (mInForeground) {
                sInSelfForegroundCall.set(Boolean.TRUE);
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        stopForeground(STOP_FOREGROUND_REMOVE);
                    } else {
                        stopForeground(true);
                    }
                } finally {
                    sInSelfForegroundCall.remove();
                }
                mInForeground = false;
                mLastPromoteElapsedMs = 0L;
            }
        } catch (Throwable ignored) {
        }
        releaseMediaSession();
        releaseKeepAliveLocks();
    }

    private void acquireKeepAliveLocks() {
        try {
            if (mWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    mWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DXWifiSandbox:MediaPlayback");
                    mWakeLock.setReferenceCounted(false);
                }
            }
            if (mWakeLock != null && !mWakeLock.isHeld()) {
                mWakeLock.acquire(4 * 60 * 60 * 1000L);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (mWifiLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                            : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                    mWifiLock = wm.createWifiLock(mode, "DXWifiSandbox:WifiAudio");
                    mWifiLock.setReferenceCounted(false);
                }
            }
            if (mWifiLock != null && !mWifiLock.isHeld()) {
                mWifiLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseKeepAliveLocks() {
        try {
            if (mWakeLock != null && mWakeLock.isHeld()) {
                mWakeLock.release();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (mWifiLock != null && mWifiLock.isHeld()) {
                mWifiLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    public static class P0 extends ProxyService {

    }

    public static class P1 extends ProxyService {

    }

    public static class P2 extends ProxyService {

    }

    public static class P3 extends ProxyService {

    }

    public static class P4 extends ProxyService {

    }

    public static class P5 extends ProxyService {

    }

    public static class P6 extends ProxyService {

    }

    public static class P7 extends ProxyService {

    }

    public static class P8 extends ProxyService {

    }

    public static class P9 extends ProxyService {

    }

    public static class P10 extends ProxyService {

    }

    public static class P11 extends ProxyService {

    }

    public static class P12 extends ProxyService {

    }

    public static class P13 extends ProxyService {

    }

    public static class P14 extends ProxyService {

    }

    public static class P15 extends ProxyService {

    }

    public static class P16 extends ProxyService {

    }

    public static class P17 extends ProxyService {

    }

    public static class P18 extends ProxyService {

    }

    public static class P19 extends ProxyService {

    }

    public static class P20 extends ProxyService {

    }

    public static class P21 extends ProxyService {

    }

    public static class P22 extends ProxyService {

    }

    public static class P23 extends ProxyService {

    }

    public static class P24 extends ProxyService {

    }

    public static class P25 extends ProxyService {

    }

    public static class P26 extends ProxyService {

    }

    public static class P27 extends ProxyService {

    }

    public static class P28 extends ProxyService {

    }

    public static class P29 extends ProxyService {

    }

    public static class P30 extends ProxyService {

    }

    public static class P31 extends ProxyService {

    }

    public static class P32 extends ProxyService {

    }

    public static class P33 extends ProxyService {

    }

    public static class P34 extends ProxyService {

    }

    public static class P35 extends ProxyService {

    }

    public static class P36 extends ProxyService {

    }

    public static class P37 extends ProxyService {

    }

    public static class P38 extends ProxyService {

    }

    public static class P39 extends ProxyService {

    }

    public static class P40 extends ProxyService {

    }

    public static class P41 extends ProxyService {

    }

    public static class P42 extends ProxyService {

    }

    public static class P43 extends ProxyService {

    }

    public static class P44 extends ProxyService {

    }

    public static class P45 extends ProxyService {

    }

    public static class P46 extends ProxyService {

    }

    public static class P47 extends ProxyService {

    }

    public static class P48 extends ProxyService {

    }

    public static class P49 extends ProxyService {

    }
}
