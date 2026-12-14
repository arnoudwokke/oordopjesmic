package nl.arnoud.oordopjesmic;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Button button;
    private TextView status;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            button.setText(MicService.running ? "Oordopjesmic UIT" : "Oordopjesmic AAN");
            status.setText(MicService.status);
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(64, 64, 64, 64);

        button = new Button(this);
        button.setTextSize(22);
        button.setOnClickListener(v -> {
            Intent service = new Intent(this, MicService.class);
            if (MicService.running) stopService(service);
            else startForegroundService(service);
        });

        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 48, 0, 0);

        layout.addView(button);
        layout.addView(status);
        setContentView(layout);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
