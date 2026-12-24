package pl.agentmonitor.live;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.media.MediaPlayer;
import android.graphics.Color;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.util.HashMap;

/** API 15 test: USB-forwarded MPEG-TS -> loopback HTTP -> vendor MediaPlayer. */
public final class LiveActivity extends Activity implements SurfaceHolder.Callback,
        MediaPlayer.OnPreparedListener, MediaPlayer.OnErrorListener,
        MediaPlayer.OnInfoListener, MediaPlayer.OnVideoSizeChangedListener {
    private static final String TAG = "AgentLive";
    private final Handler ui = new Handler();
    private MediaPlayer player;
    private TextView status;
    private ServerSocket httpServer, inputServer;
    private volatile Socket httpClient, inputClient;
    private volatile boolean closed;
    private volatile long bytes;
    private long started, streamStarted;
    private boolean prepared;
    private boolean rtsp;
    private String remoteUrl;
    private String tunnelHost;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        started = SystemClock.elapsedRealtime();
        rtsp = getIntent().getBooleanExtra("rtsp", false);
        remoteUrl = getIntent().getStringExtra("url");
        tunnelHost = getIntent().getStringExtra("tunnelHost");
        if (tunnelHost != null) rtsp = true;
        if (remoteUrl != null) {
            android.net.Uri uri = android.net.Uri.parse(remoteUrl);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || !("rtsp".equals(scheme) || "http".equals(scheme) ||
                    "https".equals(scheme))) {
                Log.e(TAG, "Expected an HTTP(S) or RTSP URL");
                finish();
                return;
            }
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        SurfaceView video = new SurfaceView(this);
        video.getHolder().addCallback(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0x99000000);
        status.setTextSize(18);
        root.addView(status, new FrameLayout.LayoutParams(-1, -2));
        setContentView(root);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        try {
            if (remoteUrl == null) {
            // Loopback only: input is reached from PC by adb forward, never by Wi-Fi.
            httpServer = new ServerSocket(27183, 1, InetAddress.getByName("127.0.0.1"));
            inputServer = new ServerSocket(27184, 1, InetAddress.getByName("127.0.0.1"));
            new Thread(new Runnable() { public void run() {
                if (rtsp) rtspBridge(); else bridge();
            } }, "usb-video-bridge").start();
            message("Ready: " + (rtsp ? "RTSP" : "MPEG-TS") + " via USB");
            } else message("Connecting over IP: " + remoteUrl);
        } catch (IOException error) { message("Server error: " + error); finish(); }
        int seconds = Math.max(10, Math.min(300, getIntent().getIntExtra("seconds", 75)));
        ui.postDelayed(new Runnable() { public void run() { finish(); } }, seconds * 1000L);
        ui.postDelayed(tick, 2000);
    }

    private void message(final String value) {
        Log.i(TAG, value);
        ui.post(new Runnable() { public void run() { if (!closed) status.setText(value); } });
    }

    private void bridge() {
        try {
            httpClient = httpServer.accept();
            httpClient.setSoTimeout(15000);
            InputStream request = httpClient.getInputStream();
            int matched = 0, total = 0;
            byte[] end = {13, 10, 13, 10};
            while (matched < 4) {
                int b = request.read();
                if (b < 0 || ++total > 16384) throw new IOException("invalid HTTP request");
                matched = b == end[matched] ? matched + 1 : (b == 13 ? 1 : 0);
            }
            httpClient.setSoTimeout(0);
            OutputStream out = httpClient.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                    "Connection: close\r\nCache-Control: no-store\r\n\r\n").getBytes("US-ASCII"));
            out.flush();
            message("Player connected; waiting for PC encoder");
            inputClient = inputServer.accept();
            inputClient.setTcpNoDelay(true);
            streamStarted = SystemClock.elapsedRealtime();
            InputStream in = inputClient.getInputStream();
            byte[] buffer = new byte[16384];
            int count;
            while (!closed && (count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
                bytes += count;
            }
            message("PC stream ended, bytes=" + bytes);
        } catch (IOException error) { if (!closed) message("Bridge: " + error); }
        finally { close(httpClient); close(inputClient); }
    }

    private void rtspBridge() {
        while (!closed) {
            Socket local = null, remote = null;
            try {
                local = httpServer.accept();
                httpClient = local;
                message("RTSP player connected; waiting for PC tunnel");
                if (tunnelHost == null) {
                    remote = inputServer.accept();
                } else {
                    remote = new Socket();
                    inputClient = remote;
                    remote.connect(new InetSocketAddress(tunnelHost, 8558), 5000);
                }
                inputClient = remote;
                local.setTcpNoDelay(true);
                remote.setTcpNoDelay(true);
                streamStarted = SystemClock.elapsedRealtime();
                final Socket source = local, destination = remote;
                Thread requests = new Thread(new Runnable() { public void run() {
                    try { copy(source.getInputStream(), destination.getOutputStream(), false); }
                    catch (IOException ignored) {}
                    finally { close(source); close(destination); }
                } }, "rtsp-requests");
                requests.start();
                copy(remote.getInputStream(), local.getOutputStream(), true);
            } catch (IOException error) { if (!closed) Log.i(TAG, "RTSP tunnel: " + error); }
            finally { close(local); close(remote); }
        }
    }
    private void copy(InputStream in, OutputStream out, boolean countBytes) throws IOException {
        byte[] buffer = new byte[16384];
        int n;
        while (!closed && (n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            if (countBytes) bytes += n;
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (closed || player != null || (httpServer == null && remoteUrl == null)) return;
        try {
            player = new MediaPlayer();
            player.setOnPreparedListener(this);
            player.setOnErrorListener(this);
            player.setOnInfoListener(this);
            player.setOnVideoSizeChangedListener(this);
            player.setDisplay(holder);
            HashMap<String, String> headers = new HashMap<String, String>();
            headers.put("x-cache-config", "64/256/0");
            if (remoteUrl != null) streamStarted = SystemClock.elapsedRealtime();
            player.setDataSource(this, android.net.Uri.parse(remoteUrl != null ? remoteUrl :
                    (rtsp ? "rtsp://127.0.0.1:27183/live" : "http://127.0.0.1:27183/live.ts")), headers);
            player.prepareAsync();
        } catch (IOException error) { message("Player setup: " + error); }
    }
    @Override public void onPrepared(MediaPlayer mp) {
        prepared = true;
        mp.start();
        message("PLAYING " + mp.getVideoWidth() + "x" + mp.getVideoHeight() +
                " prepareAfterStreamMs=" + (SystemClock.elapsedRealtime() - streamStarted));
    }
    @Override public boolean onError(MediaPlayer mp, int what, int extra) {
        prepared = false;
        message("PLAYER ERROR what=" + what + " extra=" + extra);
        return true;
    }
    @Override public boolean onInfo(MediaPlayer mp, int what, int extra) {
        Log.i(TAG, "info=" + what + " extra=" + extra);
        return false;
    }
    @Override public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
        message("Decoder video size " + width + "x" + height);
    }
    private final Runnable tick = new Runnable() { public void run() {
        if (closed) return;
        if (player != null && prepared) {
            message("LIVE posMs=" + player.getCurrentPosition() + " playing=" + player.isPlaying() +
                    (remoteUrl == null ? " bytes=" + bytes : " IP") +
                    " appMs=" + (SystemClock.elapsedRealtime() - started));
        } else Log.i(TAG, "waiting bytes=" + bytes);
        ui.postDelayed(this, 2000);
    }};

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        Log.i(TAG, "Surface size " + width + "x" + height);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LOW_PROFILE | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) { shutdown(); }
    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        recreate();
    }
    @Override public void onPause() { super.onPause(); shutdown(); finish(); }
    @Override public void onDestroy() { shutdown(); super.onDestroy(); }
    private void shutdown() {
        if (closed) return;
        closed = true;
        ui.removeCallbacksAndMessages(null);
        close(httpClient); close(inputClient);
        try { if (httpServer != null) httpServer.close(); } catch (IOException ignored) {}
        try { if (inputServer != null) inputServer.close(); } catch (IOException ignored) {}
        if (player != null) { player.release(); player = null; }
        Log.i(TAG, "Closed bytes=" + bytes);
    }
    private static void close(Socket socket) {
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    }
}
