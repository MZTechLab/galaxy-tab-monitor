package pl.agentmonitor.settings;

import android.app.Activity;
import android.os.Bundle;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

/** Reversible screen-timeout setting for Android 4.0, with its normal provider API. */
public final class ScreenSettings extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            SharedPreferences saved = getSharedPreferences("original", MODE_PRIVATE);
            String key = Settings.System.SCREEN_OFF_TIMEOUT;
            int before = Settings.System.getInt(getContentResolver(), key);
            boolean restore = "restore".equals(getIntent().getStringExtra("mode"));
            if (!saved.contains("timeout") && !saved.edit().putInt("timeout", before).commit())
                throw new IllegalStateException("cannot save original setting");
            int after = restore ? saved.getInt("timeout", before) : Integer.MAX_VALUE;
            if (!Settings.System.putInt(getContentResolver(), key, after))
                throw new IllegalStateException("cannot change setting");
            Log.i("AgentScreenSettings", "screen_off_timeout: " + before + " -> " +
                    Settings.System.getInt(getContentResolver(), key));
        } catch (Exception error) {
            Log.e("AgentScreenSettings", "Failed to update timeout", error);
        }
        finish();
    }
}
