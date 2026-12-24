package pl.agentmonitor.live;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class MonitorBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (!context.getSharedPreferences("monitor", Context.MODE_PRIVATE)
                .getBoolean("automatic", false)) return;
        Intent launch = new Intent(context, FastDisplayActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(launch);
    }
}
