package home.tv;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Sees the remote's buttons in every app. Android only runs it once it has been allowed on the TV.
 * It acts on the buttons picked for the lights and passes every other press on, so the rest of the remote works as always.
 */
public class ButtonWatcher extends AccessibilityService {
    /** Whether Android is running it now. */
    static boolean on;
    /** Gets the next press instead of the TV, to pick a button. */
    static Listener next;

    interface Listener {
        void pressed(String key, String name);
    }

    /** The button being held down that was used here, so that letting go of it isn't passed on either. */
    private String used = "";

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
        String key = Lights.buttonKey(event.getKeyCode(), event.getScanCode());
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            boolean mine = key.equals(used);
            if (mine) used = "";
            return mine;
        }
        if (event.getRepeatCount() > 0) return key.equals(used);
        String name = KeyEvent.keyCodeToString(event.getKeyCode()).replace("KEYCODE_", "");
        // Only while the check screen is open, so that a PIN typed on the remote is never noted.
        if (CheckLog.onChange != null) CheckLog.button(name + " (" + event.getKeyCode() + ", scan " + event.getScanCode() + ")");
        if (isNeeded(event.getKeyCode())) return false;
        Listener listener = next;
        if (listener != null) {
            next = null;
            listener.pressed(key, name);
        } else if (Lights.chosen(this, key) != null) {
            Lights.run(this, key);
        } else if (CheckLog.onChange == null) { // While the check screen is open, buttons only show up there.
            return false;
        }
        used = key;
        return true;
    }

    /** Buttons the TV can't be used without. They can't be picked for the lights. */
    static boolean isNeeded(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
