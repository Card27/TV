package home.tv;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Sees the remote's buttons in every app. Android only runs it once it has been allowed on the TV.
 * For now it only notes them for the check screen and passes every press on, so the remote works as always.
 */
public class ButtonWatcher extends AccessibilityService {
    /** Whether Android is running it now. */
    static boolean on;

    @Override
    protected void onServiceConnected() {
        on = true;
    }

    @Override
    public void onDestroy() {
        on = false;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            String name = KeyEvent.keyCodeToString(event.getKeyCode()).replace("KEYCODE_", "");
            CheckLog.button(name + " (" + event.getKeyCode() + ", scan " + event.getScanCode() + ")");
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
