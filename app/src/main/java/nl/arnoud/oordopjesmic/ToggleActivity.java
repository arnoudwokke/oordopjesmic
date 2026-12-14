package nl.arnoud.oordopjesmic;

import android.app.Activity;
import android.content.Intent;

/** Onzichtbaar tussenstapje: vanaf een tegel mag je niet direct een voorgrondservice starten. */
public class ToggleActivity extends Activity {
    @Override protected void onResume() {
        super.onResume();
        startForegroundService(new Intent(this, MicService.class).setAction(MicService.MANUAL_ON));
        finish();
    }
}
