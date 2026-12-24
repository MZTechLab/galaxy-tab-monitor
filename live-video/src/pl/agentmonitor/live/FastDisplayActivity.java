package pl.agentmonitor.live;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.SystemClock;
import android.content.SharedPreferences;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

public final class FastDisplayActivity extends Activity implements SurfaceHolder.Callback {
    private volatile Socket connection;
    private volatile Socket audioSocket;
    private Thread audioWorker;
    private volatile boolean closed;
    private volatile Rect imageArea;
    private DataOutputStream replies;
    private boolean touching, dragging, scrolling;
    private int downX, downY;
    private float scrollY;
    private int dragThreshold;
    private String host, token;
    private boolean automatic;
    private TextView waiting;


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences settings = getSharedPreferences("monitor", MODE_PRIVATE);
        String requestedHost = getIntent().getStringExtra("host");
        String requestedToken = getIntent().getStringExtra("touchToken");
        if (getIntent().getBooleanExtra("configure", false) && requestedHost != null
                && requestedToken != null && requestedToken.matches("[a-f0-9]{32}")) {
            settings.edit().putString("host", requestedHost).putString("token", requestedToken)
                    .putBoolean("automatic", true).commit();
        }
        automatic = requestedHost == null || getIntent().getBooleanExtra("configure", false);
        host = requestedHost != null ? requestedHost : settings.getString("host", null);
        token = requestedToken != null ? requestedToken : settings.getString("token", null);
        dragThreshold = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView view = new SurfaceView(this);
        view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE);
        view.getHolder().addCallback(this);
        if (token != null) {
            view.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent event) {
                    return forwardTouch(event);
                }
            });
        }
        FrameLayout root = new FrameLayout(this);
        root.addView(view);
        waiting = new TextView(this);
        waiting.setGravity(Gravity.CENTER);
        waiting.setTextSize(24);
        waiting.setBackgroundColor(android.graphics.Color.BLACK);
        waiting.setTextColor(android.graphics.Color.WHITE);
        waiting.setText(host == null ? "Monitor nie jest skonfigurowany"
                                     : "Czekam na sygnał z komputera");
        root.addView(waiting, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    @Override public void surfaceCreated(final SurfaceHolder holder) {
        new Thread(new Runnable() {
            @Override public void run() {
                while (!closed && host != null) {
                    receive(holder);
                    if (!automatic) {
                        runOnUiThread(new Runnable() { @Override public void run() { finish(); } });
                        return;
                    }
                    if (!closed) SystemClock.sleep(2000);
                }
            }
        }, "fast-display").start();
    }

    private void receive(SurfaceHolder holder) {
        if (host == null || closed) return;
        try {
            Socket socket = new Socket();
            connection = socket;
            try {
                if (closed) return;
                socket.connect(new InetSocketAddress(host, 8560), 5000);
                socket.setSoTimeout(5000);
                socket.setTcpNoDelay(true);
                DataInputStream input = new DataInputStream(socket.getInputStream());
                synchronized (this) {
                    replies = new DataOutputStream(socket.getOutputStream());
                    if (token != null) replies.write(token.getBytes("US-ASCII"));
                }
                byte[] image = new byte[512 * 1024];
                Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
                Rect target = new Rect();
                boolean first = true;
                while (!closed) {
                    int length = input.readInt();
                    if (length <= 0 || length > image.length) throw new IOException("Invalid frame size");
                    input.readFully(image, 0, length);
                    Bitmap bitmap = BitmapFactory.decodeByteArray(image, 0, length);
                    if (bitmap == null) throw new IOException("Invalid JPEG");
                    Canvas canvas = null;
                    try {
                        canvas = holder.lockCanvas();
                        if (canvas == null) break;
                        canvas.drawColor(android.graphics.Color.BLACK);
                        float scale = Math.min((float)canvas.getWidth() / bitmap.getWidth(),
                                               (float)canvas.getHeight() / bitmap.getHeight());
                        int width = Math.round(bitmap.getWidth() * scale);
                        int height = Math.round(bitmap.getHeight() * scale);
                        int x = (canvas.getWidth() - width) / 2;
                        int y = (canvas.getHeight() - height) / 2;
                        target.set(x, y, x + width, y + height);
                        if (!target.equals(imageArea)) imageArea = new Rect(target);
                        canvas.drawBitmap(bitmap, null, target, paint);
                    } finally {
                        if (canvas != null) holder.unlockCanvasAndPost(canvas);
                        bitmap.recycle();
                    }
                    synchronized (this) { replies.write(1); }
                    if (first) {
                        startAudio();
                        first = false;
                        showWaiting(false);
                    }
                }
            } finally { socket.close(); }
        } catch (IOException error) {
            if (!closed && !automatic) Log.w("FastDisplay", "Connection ended", error);
        } finally {
            synchronized (this) {
                replies = null;
                imageArea = null;
                touching = dragging = scrolling = false;
            }
            showWaiting(true);
        }
    }

    private synchronized void startAudio() {
        if (token == null || audioWorker != null || closed) return;
        audioWorker = new Thread(new Runnable() {
            @Override public void run() {
                while (!closed) {
                    receiveAudio();
                    if (!closed) SystemClock.sleep(2000);
                }
            }
        }, "monitor-audio");
        audioWorker.start();
    }

    private void receiveAudio() {
        AudioTrack track = null;
        try {
            Socket socket = new Socket();
            audioSocket = socket;
            try {
                if (closed) return;
                socket.connect(new InetSocketAddress(host, 8561), 2000);
                socket.setSoTimeout(3000);
                socket.getOutputStream().write(token.getBytes("US-ASCII"));
                int format = AudioFormat.ENCODING_PCM_16BIT;
                int channels = AudioFormat.CHANNEL_OUT_STEREO;
                int size = AudioTrack.getMinBufferSize(44100, channels, format);
                if (size <= 0) throw new IOException("PCM format unavailable");
                track = new AudioTrack(AudioManager.STREAM_MUSIC, 44100, channels,
                        format, size, AudioTrack.MODE_STREAM);
                if (track.getState() != AudioTrack.STATE_INITIALIZED)
                    throw new IOException("AudioTrack initialization failed");
                DataInputStream input = new DataInputStream(socket.getInputStream());
                byte[] audio = new byte[3528];
                input.readFully(audio);
                track.play();
                Log.i("FastDisplayAudio", "PCM stereo 44100 Hz playing");
                while (!closed) {
                    int offset = 0;
                    while (offset < audio.length) {
                        int written = track.write(audio, offset, audio.length - offset);
                        if (written <= 0) throw new IOException("AudioTrack write failed");
                        offset += written;
                    }
                    input.readFully(audio);
                }
            } finally { socket.close(); }
        } catch (IOException ignored) {
            // The PC audio option may be disabled or temporarily disconnected.
        } finally {
            if (track != null) track.release();
        }
    }

    private void showWaiting(final boolean visible) {
        runOnUiThread(new Runnable() { @Override public void run() {
            if (!closed) waiting.setVisibility(visible ? View.VISIBLE : View.GONE);
        } });
    }

    private synchronized boolean forwardTouch(MotionEvent event) {
        Rect area = imageArea;
        if (area == null || replies == null || closed) return true;
        int action = event.getActionMasked();
        int x = (int) event.getX(), y = (int) event.getY();
        try {
            if (action == MotionEvent.ACTION_DOWN) {
                touching = area.contains(x, y);
                dragging = scrolling = false;
                downX = x;
                downY = y;
            } else if (touching && action == MotionEvent.ACTION_POINTER_DOWN &&
                    event.getPointerCount() == 2) {
                if (dragging) sendTouch(4, x, y, area);
                dragging = false;
                scrolling = true;
                scrollY = (event.getY(0) + event.getY(1)) / 2;
            } else if (touching && action == MotionEvent.ACTION_MOVE) {
                if (scrolling && event.getPointerCount() == 2) {
                    float centerY = (event.getY(0) + event.getY(1)) / 2;
                    int centerX = (int) ((event.getX(0) + event.getX(1)) / 2);
                    while (Math.abs(centerY - scrollY) >= 30) {
                        boolean up = centerY > scrollY;
                        sendTouch(up ? 5 : 6, centerX, (int) centerY, area);
                        scrollY += up ? 30 : -30;
                    }
                } else if (!scrolling) {
                    if (!dragging && Math.max(Math.abs(x - downX), Math.abs(y - downY)) >= dragThreshold) {
                        sendTouch(2, downX, downY, area);
                        dragging = true;
                    }
                    if (dragging) sendTouch(3, x, y, area);
                }
            } else if (touching && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                if (!scrolling && !dragging && action == MotionEvent.ACTION_UP) {
                    sendTouch(2, downX, downY, area);
                    sendTouch(4, downX, downY, area);
                } else if (dragging) {
                    sendTouch(4, x, y, area);
                }
                touching = dragging = scrolling = false;
            }
        } catch (IOException error) { disconnect(); }
        return true;
    }

    private void sendTouch(int message, int x, int y, Rect area) throws IOException {
        int desktopX = Math.max(0, Math.min(1279, (x - area.left) * 1280 / area.width()));
        int desktopY = Math.max(0, Math.min(719, (y - area.top) * 720 / area.height()));
        replies.write(new byte[] {(byte) message, (byte)(desktopX >> 8), (byte)desktopX,
                                  (byte)(desktopY >> 8), (byte)desktopY});
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) { disconnect(); }
    @Override protected void onPause() { super.onPause(); disconnect(); finish(); }
    private void disconnect() {
        closed = true;
        Socket audio = audioSocket;
        if (audio != null) try { audio.close(); } catch (IOException ignored) {}
        Socket socket = connection;
        if (socket != null) try { socket.close(); } catch (IOException ignored) {}
    }
}
