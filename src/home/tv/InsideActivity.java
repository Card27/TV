package home.tv;

import android.app.Activity;
import android.graphics.Color;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Way 2: draws the input's picture in this app. Back closes it. */
public class InsideActivity extends Activity {
    private TvView tv;
    private TextView status;
    private String name;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        name = getIntent().getStringExtra("name");
        String id = getIntent().getStringExtra("id");
        Uri uri = getIntent().getData();

        FrameLayout frame = new FrameLayout(this);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0xCC14213A);
        status.setTextSize(18);
        status.setPadding(32, 16, 32, 16);
        try {
            tv = new TvView(this);
            tv.setCallback(new TvView.TvInputCallback() {
                @Override public void onConnectionFailed(String inputId) { report("could not connect to the input"); }
                @Override public void onDisconnected(String inputId) { report("the input disconnected"); }
                @Override public void onVideoAvailable(String inputId) { report("picture available"); }
                @Override public void onVideoUnavailable(String inputId, int reason) {
                    report(reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING
                            ? "switching" : "no picture (reason " + reason + ")");
                }
            });
            frame.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        } catch (RuntimeException e) {
            tv = null;
            report("failed: " + e);
        }
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        corner.setMargins(96, 0, 0, 54);
        frame.addView(status, corner);
        setContentView(frame);

        if (tv != null) {
            report("waiting for a picture");
            try {
                tv.tune(id, uri);
            } catch (RuntimeException e) {
                report("failed: " + e);
            }
        }
    }

    private void report(String what) {
        String line = name + ", way 2: " + what + ".";
        MainActivity.lastResult = line;
        status.setText(line + " Press Back to return.");
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (tv != null) tv.reset();
        finish();
    }
}
