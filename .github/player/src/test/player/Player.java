package test.player;

import android.app.Activity;
import android.content.Intent;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;

public class Player extends Activity {
    private MediaSession session;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        session = new MediaSession(this, "test");
        session.setActive(true);
        report(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        report(intent);
    }

    /** "state" is one of the numbers in PlaybackState: 1 stopped, 2 paused, 3 playing. */
    private void report(Intent intent) {
        session.setPlaybackState(new PlaybackState.Builder().setState(intent.getIntExtra("state", 0), 0, 1).build());
    }
}
