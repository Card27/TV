package home.tv;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Notices when an app on the TV plays or pauses. Android only tells apps that may read notifications, which is why
 * this is a notification listener; it ignores the notifications themselves. It can't see what an HDMI device plays.
 */
public class PlaybackWatcher extends NotificationListenerService {
    /** Whether Android is running it now. */
    static boolean on;

    private static final Handler restarter = new Handler(Looper.getMainLooper());
    private static boolean restoring;

    /** Whether the TV still lets it see playback, even if it isn't running. */
    static boolean allowed(Context context) {
        String list = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return list != null && list.contains("home.tv/");
    }

    /** After an update, some TVs don't start it again although it is still allowed. This asks Android to. */
    static void restore(Context context) {
        final Context app = context.getApplicationContext();
        if (on || restoring || !allowed(app)) return;
        restoring = true;
        // Android may be about to start it anyway.
        restarter.postDelayed(new Runnable() {
            @Override public void run() {
                if (on || !allowed(app)) {
                    restoring = false;
                    return;
                }
                // Android ignores the second request unless the first one came before it.
                ask("requestUnbind", app);
                restarter.postDelayed(new Runnable() {
                    @Override public void run() {
                        restoring = false;
                        ask("requestRebind", app);
                    }
                }, 1000);
            }
        }, 4000);
    }

    /** By name, because the app is compiled against an older version. requestUnbind came with Android 14. */
    private static void ask(String request, Context app) {
        try {
            NotificationListenerService.class.getMethod(request, ComponentName.class)
                    .invoke(null, new ComponentName(app, PlaybackWatcher.class));
        } catch (ReflectiveOperationException e) {
            Log.w("TVHome", request + " did not work", e);
        }
    }

    private final Handler handler = new Handler();
    private Mood mood;
    private MediaSessionManager manager;
    private final List<Session> sessions = new ArrayList<Session>();
    private final MediaSessionManager.OnActiveSessionsChangedListener changes =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
        @Override public void onActiveSessionsChanged(List<MediaController> now) { watch(now); }
    };

    private final class Session extends MediaController.Callback {
        final MediaController controller;
        String last = "";

        Session(MediaController controller) {
            this.controller = controller;
        }

        @Override public void onPlaybackStateChanged(PlaybackState state) { note(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { note(); }

        void note() {
            PlaybackState state = controller.getPlaybackState();
            MediaMetadata about = controller.getMetadata();
            mood.heard(controller.getSessionToken(), controller.getPackageName(), moment(state));
            long length = about == null ? 0 : about.getLong(MediaMetadata.METADATA_KEY_DURATION);
            String text = controller.getPackageName() + ": " + name(state)
                    + (length > 0 ? ", " + Math.max(1, length / 60000) + " min long" : ", no length given");
            // Apps repeat the same state many times while playing.
            if (text.equals(last)) return;
            last = text;
            CheckLog.playback(text);
        }

        private String moment(PlaybackState state) {
            if (state == null) return Lights.STOPPED;
            switch (state.getState()) {
                case PlaybackState.STATE_PLAYING: return Lights.PLAYING;
                case PlaybackState.STATE_PAUSED: return Lights.PAUSED;
                case PlaybackState.STATE_NONE:
                case PlaybackState.STATE_STOPPED:
                case PlaybackState.STATE_ERROR: return Lights.STOPPED;
                default: return null;
            }
        }

        private String name(PlaybackState state) {
            if (state == null) return "nothing";
            switch (state.getState()) {
                case PlaybackState.STATE_PLAYING: return "playing";
                case PlaybackState.STATE_PAUSED: return "paused";
                case PlaybackState.STATE_BUFFERING: return "loading";
                case PlaybackState.STATE_STOPPED: return "stopped";
                case PlaybackState.STATE_NONE: return "nothing";
                default: return "state " + state.getState();
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mood = new Mood(this);
    }

    @Override
    public void onListenerConnected() {
        on = true;
        manager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (manager == null) return;
        ComponentName me = new ComponentName(this, PlaybackWatcher.class);
        try {
            manager.removeOnActiveSessionsChangedListener(changes);
            manager.addOnActiveSessionsChangedListener(changes, me, handler);
            watch(manager.getActiveSessions(me));
        } catch (SecurityException e) { // Access was taken away a moment ago.
            on = false;
        }
    }

    // Android 7 and up. No @Override because the app is compiled against an older version.
    public void onListenerDisconnected() {
        stop();
    }

    @Override
    public void onDestroy() {
        stop();
        mood.stop();
        super.onDestroy();
    }

    private void stop() {
        on = false;
        if (manager != null) manager.removeOnActiveSessionsChangedListener(changes);
        watch(null);
    }

    /** Follows these sessions and drops the ones that are gone. */
    private void watch(List<MediaController> now) {
        List<Session> gone = new ArrayList<Session>(sessions);
        if (now != null) for (MediaController controller : now) {
            Session known = null;
            for (Session session : sessions)
                if (session.controller.getSessionToken().equals(controller.getSessionToken())) known = session;
            if (known != null) {
                gone.remove(known);
                continue;
            }
            Session session = new Session(controller);
            sessions.add(session);
            controller.registerCallback(session, handler);
            session.note();
        }
        for (Session session : gone) {
            session.controller.unregisterCallback(session);
            sessions.remove(session);
            mood.heard(session.controller.getSessionToken(), session.controller.getPackageName(), Lights.STOPPED);
            if (now != null) CheckLog.playback(session.controller.getPackageName() + ": closed");
        }
    }
}
