package com.geolith.app.emu;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * Minimal Android-native Geolith frontend.
 *
 * Geolith renders one frame per nativeRunFrame call. Java copies the current
 * XRGB frame into a Bitmap and draws it to the SurfaceView. Audio is drained
 * from a small native ring buffer by a separate AudioTrack worker thread.
 */
public final class GeolithActivity extends Activity implements SurfaceHolder.Callback {
    public static final String EXTRA_NEO_PATH = "com.geolith.app.extra.NEO_PATH";
    public static final String EXTRA_SYSTEM_DIRECTORY = "com.geolith.app.extra.SYSTEM_DIRECTORY";
    public static final String EXTRA_SAVE_DIRECTORY = "com.geolith.app.extra.SAVE_DIRECTORY";
    public static final String EXTRA_SYSTEM_TYPE = "com.geolith.app.extra.SYSTEM_TYPE";
    public static final String EXTRA_REGION = "com.geolith.app.extra.REGION";

    private static final int ID_A = 0;      // libretro B maps to Neo Geo A
    private static final int ID_B = 8;      // libretro A maps to Neo Geo B
    private static final int ID_C = 1;      // libretro Y maps to Neo Geo C
    private static final int ID_D = 9;      // libretro X maps to Neo Geo D
    private static final int ID_START = 3;
    private static final int ID_SELECT = 2;
    private static final int ID_UP = 4;
    private static final int ID_DOWN = 5;
    private static final int ID_LEFT = 6;
    private static final int ID_RIGHT = 7;

    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private TextView statusText;
    private volatile boolean running;
    private volatile boolean coreStarted;
    private volatile boolean surfaceAvailable;
    private Thread loaderThread;
    private Thread renderThread;
    private Thread audioThread;
    private int inputMask;
    private Bitmap frameBitmap;
    private int[] framePixels = new int[304 * 224];
    private final Paint bitmapPaint = new Paint();

    private String neoPath;
    private String systemDirectory;
    private String saveDirectory;
    private String systemType;
    private String region;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        neoPath = getIntent().getStringExtra(EXTRA_NEO_PATH);
        systemDirectory = getIntent().getStringExtra(EXTRA_SYSTEM_DIRECTORY);
        saveDirectory = getIntent().getStringExtra(EXTRA_SAVE_DIRECTORY);
        systemType = getIntent().getStringExtra(EXTRA_SYSTEM_TYPE);
        region = getIntent().getStringExtra(EXTRA_REGION);

        if (systemType == null) systemType = "aes";
        if (region == null) region = "eu";

        bitmapPaint.setFilterBitmap(false);
        bitmapPaint.setDither(false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        statusText = new TextView(this);
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(13);
        statusText.setPadding(dp(12), dp(8), dp(12), dp(8));
        statusText.setBackgroundColor(0x99000000);
        statusText.setText("Preparing Geolith (" + systemType.toUpperCase()
                + " / " + region.toUpperCase() + ")…");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        root.addView(statusText, statusParams);

        Button closeButton = makeButton("Close");
        closeButton.setOnClickListener(view -> finish());
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(
                dp(86), dp(44), Gravity.TOP | Gravity.END);
        closeParams.setMargins(dp(8), dp(8), dp(8), 0);
        root.addView(closeButton, closeParams);

        LinearLayout controls = buildControls();
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        controlsParams.setMargins(dp(8), 0, dp(8), dp(8));
        root.addView(controls, controlsParams);

        setContentView(root);

        if (neoPath == null || systemDirectory == null || saveDirectory == null) {
            showStatus("This game launch is missing its ROM or storage path.");
        }
    }

    private LinearLayout buildControls() {
        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setPadding(dp(8), dp(6), dp(8), dp(6));
        panel.setBackgroundColor(0x99000000);

        LinearLayout directions = new LinearLayout(this);
        directions.setOrientation(LinearLayout.VERTICAL);
        directions.setGravity(Gravity.CENTER);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER);
        top.addView(inputButton("UP", ID_UP, 54));
        LinearLayout middle = new LinearLayout(this);
        middle.setGravity(Gravity.CENTER);
        middle.addView(inputButton("LEFT", ID_LEFT, 62));
        middle.addView(inputButton("DOWN", ID_DOWN, 62));
        middle.addView(inputButton("RIGHT", ID_RIGHT, 62));
        directions.addView(top);
        directions.addView(middle);
        panel.addView(directions, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setGravity(Gravity.CENTER);
        LinearLayout row1 = new LinearLayout(this);
        row1.setGravity(Gravity.CENTER);
        row1.addView(inputButton("A", ID_A, 48));
        row1.addView(inputButton("B", ID_B, 48));
        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER);
        row2.addView(inputButton("C", ID_C, 48));
        row2.addView(inputButton("D", ID_D, 48));
        LinearLayout row3 = new LinearLayout(this);
        row3.setGravity(Gravity.CENTER);
        row3.addView(inputButton("START", ID_START, 68));
        row3.addView(inputButton("SELECT", ID_SELECT, 72));
        actions.addView(row1);
        actions.addView(row2);
        actions.addView(row3);
        panel.addView(actions, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.75f));
        return panel;
    }

    private Button inputButton(String label, int inputId, int widthDp) {
        Button button = makeButton(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                dp(widthDp), dp(42));
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        button.setLayoutParams(params);
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                setInput(inputId, true);
                return true;
            }
            if (action == MotionEvent.ACTION_UP ||
                    action == MotionEvent.ACTION_CANCEL) {
                setInput(inputId, false);
                return true;
            }
            return true;
        });
        return button;
    }

    private Button makeButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(11);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setPadding(dp(3), dp(2), dp(3), dp(2));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff30343b));
        return button;
    }

    private synchronized void setInput(int id, boolean down) {
        int bit = 1 << id;
        if (down) inputMask |= bit;
        else inputMask &= ~bit;
        GeolithNative.setInputMask(inputMask);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceAvailable = true;
        startCore();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // The emulator's internal video size is supplied by Geolith.
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceAvailable = false;
        stopCore();
    }

    private synchronized void startCore() {
        if (running || loaderThread != null || neoPath == null ||
                systemDirectory == null || saveDirectory == null) return;

        showStatus("Loading Geolith and checking the Neo Geo BIOS…");
        loaderThread = new Thread(() -> {
            boolean loaded;
            try {
                loaded = GeolithNative.startGame(
                        neoPath, systemDirectory, saveDirectory, systemType, region);
            } catch (Exception exception) {
                showStatus("Geolith could not start: " + exception.getMessage());
                loaderThread = null;
                return;
            }
            if (!loaded) {
                String error = GeolithNative.getLastError();
                showStatus(error == null || error.isEmpty()
                        ? "Geolith could not load this game or its BIOS."
                        : error);
                loaderThread = null;
                return;
            }

            if (!surfaceAvailable || isFinishing() || isDestroyed()) {
                GeolithNative.stopGame();
                loaderThread = null;
                return;
            }
            coreStarted = true;
            running = true;
            showStatus("Geolith running • " + systemType.toUpperCase()
                    + " / " + region.toUpperCase());
            renderThread = new Thread(this::renderLoop, "Geolith-video");
            audioThread = new Thread(this::audioLoop, "Geolith-audio");
            renderThread.start();
            audioThread.start();
            loaderThread = null;
        }, "Geolith-loader");
        loaderThread.start();
    }

    private void renderLoop() {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        } catch (SecurityException ignored) {
        }
        float fps = GeolithNative.getFrameRate();
        if (!(fps > 1.0f && fps < 240.0f)) fps = 59.1856f;
        long framePeriod = (long) (1_000_000_000.0 / fps);
        long nextFrame = System.nanoTime();

        // Keep emulation at its native frame rate, but adapt the screen refresh
        // when the Android Canvas path is too expensive for the device.
        long averageEmulationNanos = 0;
        long averageRenderNanos = 0;
        int renderCounter = 0;
        boolean renderEveryOtherFrame = false;

        while (running) {
            long frameStart = System.nanoTime();
            GeolithNative.runFrame();
            long emulationNanos = System.nanoTime() - frameStart;
            averageEmulationNanos = averageEmulationNanos == 0
                    ? emulationNanos
                    : (averageEmulationNanos * 7 + emulationNanos) / 8;

            boolean renderThisFrame = !renderEveryOtherFrame
                    || (renderCounter++ & 1) == 0;
            if (renderThisFrame) {
                long renderStart = System.nanoTime();
                drawFrame();
                long renderNanos = System.nanoTime() - renderStart;
                averageRenderNanos = averageRenderNanos == 0
                        ? renderNanos
                        : (averageRenderNanos * 7 + renderNanos) / 8;
            }

            long estimatedFullFrameNanos =
                    averageEmulationNanos + averageRenderNanos;
            if (!renderEveryOtherFrame
                    && estimatedFullFrameNanos > framePeriod * 9 / 10) {
                renderEveryOtherFrame = true;
                renderCounter = 0;
            } else if (renderEveryOtherFrame
                    && estimatedFullFrameNanos < framePeriod * 7 / 10) {
                renderEveryOtherFrame = false;
                renderCounter = 0;
            }

            nextFrame += framePeriod;
            long remaining = nextFrame - System.nanoTime();
            if (remaining > 0) {
                try {
                    long millis = remaining / 1_000_000L;
                    int nanos = (int) (remaining % 1_000_000L);
                    Thread.sleep(millis, nanos);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } else if (remaining < -framePeriod * 3) {
                nextFrame = System.nanoTime();
            }
        }
    }

    private void drawFrame() {
        int width = GeolithNative.getVideoWidth();
        int height = GeolithNative.getVideoHeight();
        if (width <= 0 || height <= 0 || width > 320 || height > 256) return;

        int count = width * height;
        if (framePixels.length < count) framePixels = new int[count];
        if (GeolithNative.readVideo(framePixels) < count) return;

        if (frameBitmap == null || frameBitmap.getWidth() != width ||
                frameBitmap.getHeight() != height) {
            if (frameBitmap != null) frameBitmap.recycle();
            frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        frameBitmap.setPixels(framePixels, 0, width, 0, 0, width, height);

        Canvas canvas = null;
        try {
            canvas = surfaceHolder.lockHardwareCanvas();
            if (canvas != null) {
                canvas.drawColor(Color.BLACK);
                float scale = Math.min((float) canvas.getWidth() / width,
                        (float) canvas.getHeight() / height);
                float outWidth = width * scale;
                float outHeight = height * scale;
                float left = (canvas.getWidth() - outWidth) / 2f;
                float top = (canvas.getHeight() - outHeight) / 2f;
                canvas.drawBitmap(frameBitmap, null,
                        new RectF(left, top, left + outWidth, top + outHeight),
                        bitmapPaint);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
        } finally {
            if (canvas != null) surfaceHolder.unlockCanvasAndPost(canvas);
        }
    }

    private void audioLoop() {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        } catch (SecurityException ignored) {
        }
        int sampleRate = GeolithNative.getAudioSampleRate();
        int minBuffer = AudioTrack.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) minBuffer = 16384;

        AudioTrack track = null;
        try {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuffer * 2, 8192),
                    AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                showStatus("Game video is running, but Android audio could not be initialized.");
                track.release();
                track = null;
                return;
            }
            track.play();

            short[] samples = new short[4096];
            while (running) {
                int count = GeolithNative.readAudio(samples);
                if (count > 0) {
                    track.write(samples, 0, count);
                } else {
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        } catch (Exception exception) {
            showStatus("Audio output error: " + exception.getMessage());
        } finally {
            if (track != null) {
                try {
                    track.pause();
                    track.flush();
                    track.stop();
                } catch (IllegalStateException ignored) {
                }
                track.release();
            }
        }
    }

    private void stopCore() {
        running = false;
        Thread loader = loaderThread;
        Thread renderer = renderThread;
        Thread audio = audioThread;
        join(loader);
        join(renderer);
        join(audio);
        loaderThread = null;
        renderThread = null;
        audioThread = null;

        if (coreStarted) {
            GeolithNative.stopGame();
            coreStarted = false;
        }
        synchronized (this) {
            inputMask = 0;
        }
        if (frameBitmap != null) {
            frameBitmap.recycle();
            frameBitmap = null;
        }
    }

    private void join(Thread thread) {
        if (thread == null || thread == Thread.currentThread()) return;
        try {
            thread.join(1200);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private void showStatus(String message) {
        runOnUiThread(() -> {
            if (statusText != null) statusText.setText(message);
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (surfaceHolder != null && surfaceHolder.getSurface().isValid()) {
            surfaceAvailable = true;
            startCore();
        }
    }

    @Override
    protected void onPause() {
        surfaceAvailable = false;
        stopCore();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        surfaceAvailable = false;
        stopCore();
        super.onDestroy();
    }
}
