package test.gestures;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.MotionEvent;
import android.widget.TextView;

// Standalone fixture, installed only on a test device. Never part of the app.
public class TouchActivity extends Activity {
    private TextView status;
    private int count;

    public void onCreate(Bundle state) {
        super.onCreate(state);
        status = new TextView(this);
        status.setText(getPackageName() + "\n");
        status.setBackgroundColor(Color.rgb(30, 33, 36));
        status.setTextColor(Color.WHITE);
        status.setTextSize(15);
        status.setPadding(48, 160, 48, 48);
        setContentView(status);
        if (android.os.Build.VERSION.SDK_INT >= 33 && getIntent().getBooleanExtra("permission", false)) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) return true;
        if (++count > 32) {
            count = 1;
            status.setText("");
        }
        String line = MotionEvent.actionToString(action) + " " + (int)event.getRawX() + " "
                + (int)event.getRawY() + " " + (event.getEventTime() - event.getDownTime());
        status.append(line + "\n");
        android.util.Log.i(getPackageName(), line);
        return true;
    }
}
