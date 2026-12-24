package home.tv;

import android.content.Intent;
import android.graphics.drawable.Drawable;

/** One thing on the home screen: an input or an app. */
final class Item {
    /** Stays the same between restarts, so the saved order can refer to it. */
    final String key;
    final boolean isInput;
    /** What the TV calls it. */
    final String label;
    /** For inputs, the port, such as "HDMI 1". Empty when label already says it. */
    final String port;
    /** For apps, the banner or icon. */
    final Drawable art;
    final boolean artIsBanner;
    /** Tried in order until one opens. */
    final Intent[] open;

    Item(String key, boolean isInput, String label, String port, Drawable art, boolean artIsBanner, Intent... open) {
        this.key = key;
        this.isInput = isInput;
        this.label = label;
        this.port = port;
        this.art = art;
        this.artIsBanner = artIsBanner;
        this.open = open;
    }
}
