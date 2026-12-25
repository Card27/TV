package home.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After an update or a restart, which is when a TV may have stopped the two watchers or gone back to its own screen saver. */
public class StartReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        ButtonWatcher.restore(context);
        PlaybackWatcher.restore(context);
        ScreenSaver.restore(context);
    }
}
