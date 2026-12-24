package pl.agentmonitor.live;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Local launch screen; Wi-Fi playback needs no USB/ADB once installed. */
public final class ConnectActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        final SharedPreferences saved = getSharedPreferences("connection", MODE_PRIVATE);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setGravity(Gravity.CENTER_VERTICAL);
        form.setPadding(64, 32, 64, 32);
        TextView title = new TextView(this);
        title.setText("Agent Monitor — obraz z komputera");
        title.setTextSize(28);
        form.addView(title);
        TextView label = new TextView(this);
        label.setText("Adres IP komputera lub pełny adres strumienia HTTP / RTSP");
        form.addView(label);
        final EditText host = new EditText(this);
        host.setSingleLine(true);
        host.setHint("np. 192.0.2.10");
        host.setText(saved.getString("host", ""));
        form.addView(host);
        Button connect = new Button(this);
        connect.setText("Połącz — test 5 minut");
        form.addView(connect);
        connect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String address = host.getText().toString().trim();
                String url;
                if (address.matches("[A-Za-z0-9][A-Za-z0-9.-]*")) {
                    url = "rtsp://" + address + ":8554/live";
                } else {
                    android.net.Uri uri = android.net.Uri.parse(address);
                    String scheme = uri.getScheme();
                    if (uri.getHost() == null || !("rtsp".equals(scheme) ||
                            "http".equals(scheme) || "https".equals(scheme))) {
                        host.setError("Wpisz adres IP lub pełny adres HTTP / RTSP");
                        return;
                    }
                    url = address;
                }
                saved.edit().putString("host", address).commit();
                Intent intent = new Intent(ConnectActivity.this, LiveActivity.class);
                intent.putExtra("url", url);
                intent.putExtra("seconds", 300);
                startActivity(intent);
            }
        });
        setContentView(form);
    }
}
