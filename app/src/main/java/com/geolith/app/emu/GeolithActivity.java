package com.geolith.app.emu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.Rational;
import android.hardware.input.InputManager;
import android.content.pm.ActivityInfo;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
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
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geolith.app.combo.ComboSequence;
import com.geolith.app.touch.ControlLayout;
import com.geolith.app.touch.GameOverlay;
import com.geolith.app.touch.GamepadInput;
import com.geolith.app.touch.HardwareMap;
import com.geolith.app.touch.TouchSettings;
import com.geolith.app.replay.ReplayCodec;
import com.geolith.app.replay.ReplayPlaybackCursor;
import com.geolith.app.replay.ReplayRecording;
import com.geolith.app.replay.ReplayRecorder;
import com.geolith.app.replay.ReplayStore;
import com.geolith.app.state.GameIdentity;
import com.geolith.app.state.SaveStateFile;
import com.geolith.app.state.SaveStateStore;
import com.geolith.app.touch.BackgroundImages;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Minimal Android-native Geolith frontend.
 *
 * Geolith renders one frame per nativeRunFrame call. Java copies the current
 * XRGB frame into a Bitmap and draws it to the SurfaceView. Audio is drained
 * from a small native ring buffer by a separate AudioTrack worker thread.
 */
public final class GeolithActivity extends Activity implements SurfaceHolder.Callback {
    public static final String PREFS_NAME = "geolith_preferences";
    public static final String PREF_REWIND_ENABLED = "rewind_enabled";
    public static final String EXTRA_BIOS_URI = "com.geolith.app.extra.BIOS_URI";
    public static final String EXTRA_NEO_PATH = "com.geolith.app.extra.NEO_PATH";
    public static final String EXTRA_SYSTEM_DIRECTORY = "com.geolith.app.extra.SYSTEM_DIRECTORY";
    public static final String EXTRA_SAVE_DIRECTORY = "com.geolith.app.extra.SAVE_DIRECTORY";
    public static final String EXTRA_SYSTEM_TYPE = "com.geolith.app.extra.SYSTEM_TYPE";
    public static final String EXTRA_REGION = "com.geolith.app.extra.REGION";
    public static final String EXTRA_REPLAY_PATH = "com.geolith.app.extra.REPLAY_PATH";

    /** A Rewind snapshot every three frames; about thirty seconds of them are kept. */
    private static final int REWIND_CAPTURE_FRAMES = 3;
    private static final int REWIND_STEPS = 30 * 60 / REWIND_CAPTURE_FRAMES;
    private static final long REWIND_BYTES = 24L * 1024 * 1024;
    /** One snapshot back each 33 ms: time runs backwards at about one and a half speed. */
    private static final long REWIND_STEP_NANOS = 33_000_000L;
    /** Shorter automatic recordings (ten seconds) are not worth keeping. */
    private static final long AUTO_RECORD_MIN_FRAMES = 600;

    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private TextView statusText;
    private volatile boolean running;
    private volatile boolean coreStarted;
    private volatile boolean surfaceAvailable;
    private Thread loaderThread;
    private Thread renderThread;
    private Thread audioThread;
    private final NeoGeoInputState inputState = new NeoGeoInputState();
    private final int[] touchMasks = new int[2];
    private volatile int selectedPlayer = 1;
    private GameOverlay overlay;
    private TouchSettings touchSettings;
    /** Libretro joypad bit L3, which Geolith reads as the MVS test button. */
    private static final int LIBRETRO_TEST_BIT = 1 << 14;
    private static final int SERVICE_PRESS_FRAMES = 30;
    private static final int REQUEST_BACKGROUND_IMAGE = 7301;
    /** Ten seconds: shorter sessions never overwrite the automatic state. */
    private static final long AUTOSAVE_MIN_FRAMES = 600;

    private final GamepadInput gamepad = new GamepadInput(new GamepadInput.Listener() {
        @Override public void onCommand(HardwareMap.Action action) {
            if (overlay != null) overlay.onCommand(action);
        }
        @Override public void onCommandReleased(HardwareMap.Action action) {
            if (overlay != null) overlay.onCommandReleased(action);
        }
    });
    private InputManager.InputDeviceListener deviceListener;
    private TextView chronoText;
    private volatile Bitmap backgroundBitmap;
    private String backgroundStamp = "";
    private volatile int videoEffect;
    private volatile boolean muted;
    private volatile boolean frameSkip = true;
    private volatile boolean showChrono;
    private volatile boolean resetRequested;
    private volatile int servicePressFrames;
    private volatile boolean autoResumePending;
    private AlertDialog autoStateDialog;
    /** CPU overclock asked for, and what the emulation thread last applied. */
    private volatile int overclock = 100;
    private int overclockApplied = 100;
    private volatile boolean pictureInPicture;
    /** Set while this screen opens another one, which must not shrink the game. */
    private boolean pictureInPictureSuppressed;
    private boolean activityResumed;
    /** Time the system gets to enter Picture in Picture before the game is paused. */
    private static final long PICTURE_IN_PICTURE_GRACE_MILLIS = 1000L;
    private final Runnable stopUnlessShrunk = () -> {
        if (activityResumed || isInPictureInPictureMode()) return;
        surfaceAvailable = false;
        stopCore();
    };
    private final Paint scanlinePaint = new Paint();
    private LinearLayout replayBar;
    private TextView replayText;
    private Button replayPauseButton;
    private Button replaySpeedButton;
    private TextView recordBadge;
    private boolean hudVisible = true;
    private boolean pausedBeforeOverlay;
    private volatile byte[] resumeState;
    private volatile int screenMode;
    private volatile boolean smoothVideo;
    private final Runnable hideStatus = () -> {
        if (statusText != null) statusText.setVisibility(View.GONE);
    };
    private final PauseGate pauseGate = new PauseGate();

    private final RewindHistory rewindHistory = new RewindHistory(REWIND_STEPS, REWIND_BYTES);
    /** Whatever is holding Rewind down: a touch button or the controller. */
    private final Set<String> rewindSources = new HashSet<>();
    private volatile boolean rewindHeld;
    private volatile boolean rewinding;
    /** Emulation thread only. */
    private boolean rewindMoved;
    private int framesSinceCapture;
    private final short[] discardedAudio = new short[4096];

    private final ReplayRecorder recorder = new ReplayRecorder();
    /** 1 starts a recording, -1 ends it; taken by the emulation thread. */
    private volatile int recordRequest;
    private volatile boolean autoRecordPending;
    /** The player pressed stop, so nothing restarts until another game. */
    private volatile boolean autoRecordStopped;
    private boolean recordingAutomatic;

    private volatile ReplayPlaybackCursor playbackCursor;
    private volatile ReplayRecording activeReplay;
    private volatile boolean replayRestartRequested;
    private volatile boolean replayFinished;
    private volatile int replaySpeed = 1;

    /** Live frames of this game, also across minimizing. */
    private volatile long framesPlayed;
    private volatile boolean stateOperationPending;
    private volatile boolean stateSaveRequested;
    private volatile int stateSaveSlot;
    private volatile SaveStateFile pendingStateLoad;
    private volatile boolean audioFlushRequested;
    private volatile GameIdentity identity;
    private String replayPath;
    private Bitmap frameBitmap;
    private int[] framePixels = new int[304 * 224];
    private final Paint bitmapPaint = new Paint();

    private String neoPath;
    private String systemDirectory;
    private String saveDirectory;
    private String systemType;
    private String region;
    private String biosUri;
    private ParcelFileDescriptor biosDescriptor;
    private volatile boolean rewindFeatureEnabled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        readLaunchExtras(getIntent());
        rewindFeatureEnabled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean(PREF_REWIND_ENABLED, false);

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

        WindowManager.LayoutParams windowParams = getWindow().getAttributes();
        windowParams.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(windowParams);

        touchSettings = new TouchSettings(getSharedPreferences(PREFS_NAME, MODE_PRIVATE));
        readDisplaySettings();

        statusText = new TextView(this);
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(12);
        statusText.setGravity(Gravity.CENTER);
        statusText.setMaxWidth(dp(360));
        statusText.setPadding(dp(10), dp(4), dp(10), dp(4));
        statusText.setBackgroundColor(0x99000000);
        statusText.setText("Preparing Geolith (" + systemType.toUpperCase()
                + " / " + region.toUpperCase() + ")…");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        statusParams.setMargins(0, 0, 0, dp(76));

        // Controls go above the video; the menu and editor are added last.
        root.addView(statusText, statusParams);
        overlay = new GameOverlay(this, root, touchSettings, gameActions());
        replayBar = buildReplayBar();
        FrameLayout.LayoutParams replayParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        replayParams.leftMargin = dp(12);
        root.addView(replayBar, root.indexOfChild(overlay.controls()) + 1, replayParams);
        recordBadge = new TextView(this);
        recordBadge.setText("● REC");
        recordBadge.setTextColor(0xffff5252);
        recordBadge.setTextSize(13);
        recordBadge.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        recordBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        badgeParams.leftMargin = dp(10);
        badgeParams.topMargin = dp(6);
        root.addView(recordBadge, root.indexOfChild(overlay.controls()) + 1, badgeParams);
        chronoText = new TextView(this);
        chronoText.setTextColor(Color.WHITE);
        chronoText.setTextSize(16);
        chronoText.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        chronoText.setVisibility(View.GONE);
        FrameLayout.LayoutParams chronoParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        chronoParams.topMargin = dp(2);
        root.addView(chronoText, root.indexOfChild(overlay.controls()) + 1, chronoParams);
        watchControllers();
        applyDisplayOptions();
        updateHudVisibility();
        setContentView(root);

        if (neoPath == null || systemDirectory == null || saveDirectory == null) {
            showStatus("This game launch is missing its ROM or storage path.");
        }
    }

    private void readLaunchExtras(Intent intent) {
        neoPath = intent.getStringExtra(EXTRA_NEO_PATH);
        systemDirectory = intent.getStringExtra(EXTRA_SYSTEM_DIRECTORY);
        saveDirectory = intent.getStringExtra(EXTRA_SAVE_DIRECTORY);
        systemType = intent.getStringExtra(EXTRA_SYSTEM_TYPE);
        region = intent.getStringExtra(EXTRA_REGION);
        replayPath = intent.getStringExtra(EXTRA_REPLAY_PATH);
        biosUri = intent.getStringExtra(EXTRA_BIOS_URI);
        if (systemType == null) systemType = "aes";
        if (region == null) region = "eu";
    }

    /**
     * A game was chosen while this screen already exists, for instance from the
     * ROM list while another game plays in Picture in Picture.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String path = intent.getStringExtra(EXTRA_NEO_PATH);
        if (path == null) return;
        String type = intent.getStringExtra(EXTRA_SYSTEM_TYPE);
        String area = intent.getStringExtra(EXTRA_REGION);
        boolean sameGame = path.equals(neoPath)
                && systemType.equals(type == null ? "aes" : type)
                && region.equals(area == null ? "eu" : area)
                && replayPath == null && intent.getStringExtra(EXTRA_REPLAY_PATH) == null;
        setIntent(intent);
        if (sameGame) return;

        // Close and save the current game under its own name before switching.
        if (autoStateDialog != null) {
            autoStateDialog.dismiss();
            autoStateDialog = null;
        }
        overlay.closeAll();
        releasePhysicalInput();
        surfaceAvailable = false;
        stopCore();

        readLaunchExtras(intent);
        resumeState = null;
        autoResumePending = false;
        identity = null;
        framesPlayed = 0;
        autoRecordStopped = false;
        resetRequested = false;
        servicePressFrames = 0;
        pausedBeforeOverlay = false;
        selectPlayer(1);
        backgroundStamp = null;
        overlay.onGameChanged();
        applyDisplayOptions();
        updateHudVisibility();
        if (surfaceHolder.getSurface().isValid()) {
            surfaceAvailable = true;
            startCore();
        }
    }

    private boolean isPictureInPictureSupported() {
        return getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    private boolean wantsPictureInPicture() {
        return coreStarted && !pictureInPictureSuppressed && !autoResumePending
                && touchSettings.getBoolean(TouchSettings.Flag.PICTURE_IN_PICTURE)
                && isPictureInPictureSupported();
    }

    private PictureInPictureParams pictureInPictureParams() {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(4, 3));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12 and newer shrink the game by themselves on leaving.
            builder.setAutoEnterEnabled(wantsPictureInPicture());
            builder.setSeamlessResizeEnabled(false);
        }
        return builder.build();
    }

    private void updatePictureInPicture() {
        if (!isPictureInPictureSupported()) return;
        try {
            setPictureInPictureParams(pictureInPictureParams());
        } catch (IllegalArgumentException | IllegalStateException exception) {
            android.util.Log.w("Geolith", "Picture in Picture unavailable", exception);
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || !wantsPictureInPicture()) return;
        try {
            enterPictureInPictureMode(pictureInPictureParams());
        } catch (IllegalArgumentException | IllegalStateException exception) {
            android.util.Log.w("Geolith", "Picture in Picture unavailable", exception);
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
                                              Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        pictureInPicture = isInPictureInPictureMode;
        if (isInPictureInPictureMode) {
            // A menu or editor would cover the small window and keep the game paused.
            overlay.closeAll();
            releasePhysicalInput();
            overlay.controls().releaseAll();
            overlay.controls().setVisibility(View.GONE);
            hudVisible = false;
            if (!running && surfaceHolder.getSurface().isValid()) {
                surfaceAvailable = true;
                startCore();
            }
        } else {
            overlay.controls().setVisibility(View.VISIBLE);
            hudVisible = true;
        }
        updateHudVisibility();
        wakeRenderLoopForControl();
    }

    /** Leaves the game. After Picture in Picture the ROM list may be in another task. */
    private void exitGame() {
        pictureInPictureSuppressed = true;
        updatePictureInPicture();
        if (isTaskRoot()) {
            Intent library = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (library != null) {
                library.addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION);
                startActivity(library);
            }
        }
        finish();
    }

    /** The same as pressing the phone's Home button. */
    private void minimizeGame() {
        updatePictureInPicture();
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(home);
        } catch (ActivityNotFoundException exception) {
            moveTaskToBack(true);
        }
    }

    private boolean isReplaySession() {
        return replayPath != null && !replayPath.isEmpty();
    }

    /** Playback controls, kept at the side so they do not cover the game. */
    private LinearLayout buildReplayBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setBackgroundColor(0xb0000000);
        bar.setVisibility(View.GONE);
        replayText = new TextView(this);
        replayText.setTextColor(Color.WHITE);
        replayText.setTextSize(13);
        replayText.setGravity(Gravity.CENTER);
        replayText.setPadding(0, 0, 0, dp(4));
        bar.addView(replayText);

        replayPauseButton = addReplayButton(bar, "❚❚");
        replayPauseButton.setOnClickListener(view -> togglePause());
        replaySpeedButton = addReplayButton(bar, "1x");
        replaySpeedButton.setOnClickListener(view -> {
            replaySpeed = replaySpeed >= 4 ? 1 : replaySpeed * 2;
            audioFlushRequested = true;
            updateReplayBar();
        });
        addReplayButton(bar, "↺").setOnClickListener(view -> {
            replayRestartRequested = true;
            if (replayFinished) pauseGate.setPaused(false);
            wakeRenderLoopForControl();
        });
        addReplayButton(bar, "✕").setOnClickListener(view -> exitGame());
        return bar;
    }

    private Button addReplayButton(LinearLayout bar, String label) {
        Button button = makeButton(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(38));
        params.topMargin = dp(4);
        bar.addView(button, params);
        return button;
    }

    private void updateReplayBar() {
        runOnUiThread(() -> {
            if (replayBar == null) return;
            replayBar.setVisibility(hudVisible && isReplaySession() ? View.VISIBLE : View.GONE);
            ReplayRecording replay = activeReplay;
            ReplayPlaybackCursor cursor = playbackCursor;
            if (replay == null || cursor == null) {
                replayText.setText("REPLAY");
                return;
            }
            double fps = replay.getIdentity().getFrameRateHz();
            replayText.setText("REPLAY\n" + clock((long) (cursor.getCurrentFrame() / fps))
                    + " / " + clock((long) replay.getDurationSeconds()));
            replayPauseButton.setText(pauseGate.isPaused() ? "▶" : "❚❚");
            replaySpeedButton.setText(replaySpeed + "x");
        });
    }

    private static String clock(long seconds) {
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    /** The REC button, the extra buttons, the menu and the controller all end up here. */
    private void toggleRecording() {
        if (isReplaySession()) {
            showStatus("No se puede grabar mientras ves un Replay.");
            return;
        }
        if (!coreStarted || !running) {
            showStatus("Espera a que el juego esté en marcha.");
            return;
        }
        recordRequest = recorder.isRecording() ? -1 : 1;
        wakeRenderLoopForControl();
    }

    /** Emulation thread. */
    private void processRecordRequests() {
        // The MVS test button is not part of a Replay, so it ends the recording.
        if (servicePressFrames > 0) {
            endRecordingBeforeJump();
            return;
        }
        int request = recordRequest;
        recordRequest = 0;
        if (request < 0) {
            autoRecordStopped = true;
            autoRecordPending = false;
            finishRecording(false);
        } else if (request > 0) {
            autoRecordStopped = false;
            autoRecordPending = false;
            startRecording(false);
        }
        // An automatic recording waits until the automatic save has been dealt with.
        if (autoRecordPending && !autoResumePending && pendingStateLoad == null
                && !stateOperationPending) {
            autoRecordPending = false;
            startRecording(true);
        }
    }

    private void startRecording(boolean automatic) {
        if (recorder.isRecording() || identity == null) return;
        try {
            byte[] state = GeolithNative.serializeState();
            if (state == null || state.length == 0) {
                throw new IOException("Geolith no pudo capturar el estado inicial.");
            }
            recorder.start(identity, state, overclockApplied);
            recordingAutomatic = automatic;
            // Rewind must not go back past the first recorded frame.
            rewindHistory.clear();
            framesSinceCapture = 0;
            if (rewindFeatureEnabled) rewindHistory.push(state, 0);
            showRecording(0);
            showStatus(automatic ? "● Grabando (automático)" : "● Grabando");
        } catch (Exception exception) {
            showStatus("No se pudo grabar: " + exception.getMessage());
        }
    }

    private void finishRecording(boolean wait) {
        if (!recorder.isRecording()) return;
        boolean automatic = recordingAutomatic;
        ReplayRecording recording = null;
        try {
            if (automatic && recorder.getFrameCount() < AUTO_RECORD_MIN_FRAMES) recorder.cancel();
            else recording = recorder.finish();
        } catch (RuntimeException exception) {
            recorder.cancel();
            showStatus("No se pudo terminar la grabación: " + exception.getMessage());
        }
        showRecording(-1);
        if (recording == null) return;
        ReplayRecording finished = recording;
        Runnable save = () -> {
            try {
                File file = new ReplayStore(getApplicationContext()).save(finished, automatic);
                showStatus("Replay guardado: " + file.getName());
            } catch (Exception exception) {
                android.util.Log.w("Geolith", "Replay not saved", exception);
                showStatus("No se pudo guardar el Replay: " + exception.getMessage());
            }
        };
        if (wait) save.run();
        else new Thread(save, "Geolith-replay-save").start();
    }

    /** The machine is about to jump, which a recording of button presses cannot follow. */
    private void endRecordingBeforeJump() {
        if (!recorder.isRecording()) return;
        finishRecording(false);
        autoRecordPending = !autoRecordStopped
                && touchSettings.getBoolean(TouchSettings.Flag.AUTO_RECORD);
    }

    /** Frames recorded so far, or -1 when not recording. */
    private void showRecording(long frames) {
        double fps = identity == null ? 59.1856 : identity.getFrameRateHz();
        String label = frames < 0 ? "REC" : "■ " + clock((long) (frames / fps));
        runOnUiThread(() -> {
            if (overlay != null) overlay.setRecordLabel(label);
            if (recordBadge != null) {
                recordBadge.setVisibility(hudVisible && frames >= 0 ? View.VISIBLE : View.GONE);
            }
        });
    }

    // ----- Rewind: hold to go back, let go to play on -----

    private void holdRewind(String source, boolean held) {
        synchronized (rewindSources) {
            boolean changed = held ? rewindSources.add(source) : rewindSources.remove(source);
            if (!changed) return;
            rewindHeld = !rewindSources.isEmpty();
        }
        wakeRenderLoopForControl();
    }

    private void releaseRewind() {
        synchronized (rewindSources) {
            rewindSources.clear();
            rewindHeld = false;
        }
    }

    private boolean canRewind() {
        return coreStarted && rewindFeatureEnabled && !isReplaySession() && !stateOperationPending;
    }

    /** One snapshot back. Emulation thread. */
    private void rewindTick() {
        if (!rewinding) {
            rewinding = true;
            rewindMoved = false;
            audioFlushRequested = true;
        }
        if (rewindHistory.stepBack()) {
            rewindMoved = true;
            showMachineState(rewindHistory.head());
            showStatus("◀◀ Rewind");
        } else {
            showStatus("No hay más historial de Rewind");
        }
    }

    private void finishRewind() {
        rewinding = false;
        if (rewindMoved && recorder.isRecording()) {
            // The recording forgets the frames that have just been undone.
            recorder.truncate(rewindHistory.headTag());
            showRecording(recorder.getFrameCount());
        }
        rewindMoved = false;
        framesSinceCapture = 0;
        audioFlushRequested = true;
    }

    private void captureRewindState() {
        if (!rewindFeatureEnabled) return;
        if (!rewindHistory.isEmpty() && ++framesSinceCapture < REWIND_CAPTURE_FRAMES) return;
        framesSinceCapture = 0;
        byte[] state = GeolithNative.serializeState();
        if (state != null && state.length > 0) {
            rewindHistory.push(state, recorder.isRecording() ? recorder.getFrameCount() : 0);
        }
    }

    /** Restores a state and shows its picture, leaving the machine exactly there. */
    private boolean showMachineState(byte[] state) {
        if (!GeolithNative.unserializeState(state)) return false;
        // The picture is not part of a state: draw one frame, then restore again.
        if (GeolithNative.runFrame(0, 0) >= 0) {
            while (GeolithNative.readAudio(discardedAudio) > 0) { }
            drawFrame();
            GeolithNative.unserializeState(state);
        }
        return true;
    }

    private void processReplayRestart() {
        if (!replayRestartRequested) return;
        replayRestartRequested = false;
        ReplayRecording replay = activeReplay;
        if (replay == null) return;
        if (!showMachineState(replay.getInitialState())) {
            showStatus("No se pudo reiniciar el Replay.");
            return;
        }
        playbackCursor = new ReplayPlaybackCursor(replay);
        replayFinished = false;
        audioFlushRequested = true;
        updateReplayBar();
    }

    private String gameId() {
        String fileName = neoPath == null ? "" : new File(neoPath).getName();
        String baseName = fileName.toLowerCase(Locale.ROOT).endsWith(".neo")
                ? fileName.substring(0, fileName.length() - 4) : fileName;
        String gameId = baseName.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_")
                .replaceAll("^_+|_+$", "");
        if (gameId.isEmpty()) gameId = "neogeo";
        return gameId.length() > 64 ? gameId.substring(0, 64) : gameId;
    }

    /** What the in-game menu and on-screen controls can do with the emulator. */
    private GameOverlay.Game gameActions() {
        return new GameOverlay.Game() {
            @Override public String gameId() { return GeolithActivity.this.gameId(); }
            @Override public String systemType() { return systemType; }
            @Override public boolean isRewindEnabled() { return rewindFeatureEnabled; }
            @Override public void setRewindEnabled(boolean enabled) { setRewindFeature(enabled); }
            @Override public void holdRewind(String source, boolean held) {
                GeolithActivity.this.holdRewind(source, held);
            }
            @Override public boolean isRecording() { return recorder.isRecording(); }
            @Override public void toggleRecording() { GeolithActivity.this.toggleRecording(); }
            @Override public boolean isReplay() { return isReplaySession(); }
            @Override public int player() { return selectedPlayer; }
            @Override public void setPlayer(int player) { selectPlayer(player); }
            @Override public void onTouchMask(int mask) { setTouchButtons(mask); }
            @Override public void saveState() { showSaveStateSlotPicker(true); }
            @Override public void loadState() { showSaveStateSlotPicker(false); }
            @Override public void togglePause() { GeolithActivity.this.togglePause(); }
            @Override public void pauseForOverlay() { GeolithActivity.this.pauseForOverlay(); }
            @Override public void resumeFromOverlay() { GeolithActivity.this.resumeFromOverlay(); }
            @Override public void onDisplayChanged() {
                readDisplaySettings();
                applyDisplayOptions();
                updatePictureInPicture();
                releasePhysicalInput();
                showStatusVisibility();
                wakeRenderLoopForControl();
            }
            @Override public void setHudVisible(boolean visible) {
                hudVisible = visible;
                updateHudVisibility();
            }
            @Override public void minimize() { minimizeGame(); }
            @Override public boolean isPictureInPictureSupported() {
                return GeolithActivity.this.isPictureInPictureSupported();
            }
            @Override public void exit() { exitGame(); }
            @Override public int overclock() { return overclock; }
            @Override public boolean setOverclock(int percent) {
                return GeolithActivity.this.setOverclock(percent);
            }
            @Override public void reset() { requestReset(); }
            @Override public void pressService() { requestServicePress(); }
            @Override public void pickImage() { pickBackgroundImage(); }
            @Override public GamepadInput gamepad() { return gamepad; }
        };
    }

    /** Display options that live outside the render thread. */
    private void applyDisplayOptions() {
        setRequestedOrientation(touchSettings.getBoolean(TouchSettings.Flag.AUTO_ROTATE)
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        showChrono = touchSettings.getBoolean(TouchSettings.Flag.SHOW_CHRONO);
        if (chronoText != null) {
            chronoText.setVisibility(showChrono && hudVisible ? View.VISIBLE : View.GONE);
        }
        updateChrono(framesPlayed);
        String stamp = BackgroundImages.stamp(this, gameId());
        if (!stamp.equals(backgroundStamp)) {
            backgroundStamp = stamp;
            try {
                backgroundBitmap = BackgroundImages.load(this, gameId());
            } catch (OutOfMemoryError error) {
                backgroundBitmap = null;
                showStatus("Not enough memory for the background picture.");
            }
        }
    }

    /** Time played, counted in emulated frames so pauses do not add to it. */
    private void updateChrono(long frame) {
        if (!showChrono) return;
        float fps = coreStarted ? GeolithNative.getFrameRate() : 0f;
        if (!(fps > 1.0f && fps < 240.0f)) fps = 59.1856f;
        long seconds = (long) (Math.max(0L, frame) / fps);
        String text = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
        runOnUiThread(() -> {
            if (chronoText != null) chronoText.setText(text);
        });
    }

    private void pickBackgroundImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        pictureInPictureSuppressed = true;
        updatePictureInPicture();
        try {
            startActivityForResult(intent, REQUEST_BACKGROUND_IMAGE);
        } catch (ActivityNotFoundException exception) {
            pictureInPictureSuppressed = false;
            updatePictureInPicture();
            showStatus("No image picker is available on this device.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        pictureInPictureSuppressed = false;
        updatePictureInPicture();
        if (requestCode == REQUEST_BACKGROUND_IMAGE && resultCode == RESULT_OK
                && data != null && data.getData() != null && overlay != null) {
            overlay.onImagePicked(data.getData());
        }
    }

    private void requestReset() {
        if (!coreStarted || !running) return;
        if (isReplaySession() || stateOperationPending) {
            showStatus("Ahora no se puede reiniciar.");
            return;
        }
        resetRequested = true;
        wakeRenderLoopForControl();
    }

    private void requestServicePress() {
        if (isReplaySession()) {
            showStatus("El botón de servicio no está disponible en un Replay.");
            return;
        }
        servicePressFrames = SERVICE_PRESS_FRAMES;
    }

    private void watchControllers() {
        InputManager manager = (InputManager) getSystemService(INPUT_SERVICE);
        if (manager == null) return;
        deviceListener = new InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int deviceId) { }
            @Override public void onInputDeviceChanged(int deviceId) { }
            @Override public void onInputDeviceRemoved(int deviceId) {
                gamepad.remove(deviceId);
                holdRewind("pad", false);
                applyPhysicalInput();
            }
        };
        manager.registerInputDeviceListener(deviceListener, null);
    }

    private void pauseForOverlay() {
        pausedBeforeOverlay = pauseGate.isPaused();
        pauseGate.setPaused(true);
        releaseRewind();
        releasePhysicalInput();
        updateReplayBar();
    }

    private void resumeFromOverlay() {
        if (!coreStarted) return;
        pauseGate.setPaused(pausedBeforeOverlay);
        updateReplayBar();
    }

    private void setRewindFeature(boolean enabled) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit().putBoolean(PREF_REWIND_ENABLED, enabled).apply();
        rewindFeatureEnabled = enabled;
        if (!enabled) releaseRewind();
        wakeRenderLoopForControl();
        showStatus(enabled ? "Rewind activado: mantén pulsado REWIND" : "Rewind desactivado");
    }

    private void updateHudVisibility() {
        if (chronoText != null) {
            chronoText.setVisibility(hudVisible && showChrono ? View.VISIBLE : View.GONE);
        }
        if (recordBadge != null) {
            recordBadge.setVisibility(
                    hudVisible && recorder.isRecording() ? View.VISIBLE : View.GONE);
        }
        updateReplayBar();
        showStatusVisibility();
    }

    private void showStatusVisibility() {
        if (statusText == null) return;
        if (!hudVisible || (coreStarted
                && !touchSettings.getBoolean(TouchSettings.Flag.SHOW_MESSAGES))) {
            statusText.setVisibility(View.GONE);
        }
    }

    private void readDisplaySettings() {
        screenMode = touchSettings.getInt(TouchSettings.Number.SCREEN_MODE);
        smoothVideo = touchSettings.getBoolean(TouchSettings.Flag.SMOOTH_VIDEO);
        videoEffect = touchSettings.getInt(TouchSettings.Number.EFFECT);
        muted = touchSettings.getBoolean(TouchSettings.Flag.MUTE);
        frameSkip = touchSettings.getBoolean(TouchSettings.Flag.FRAME_SKIP);
    }

    private void togglePause() {
        if (!coreStarted || !running) {
            showStatus("Espera a que el juego esté en marcha.");
            return;
        }
        boolean pause = !pauseGate.isPaused();
        // Play at the end of a Replay starts it over.
        if (!pause && replayFinished) replayRestartRequested = true;
        pauseGate.setPaused(pause);
        if (pause) wakeRenderLoopForControl();
        updateReplayBar();
        showStatus(pause ? "Pausa" : "Continúa");
    }

    private void wakeRenderLoopForControl() {
        if (running) pauseGate.wakeForControl();
    }

    private void showSaveStateSlotPicker(boolean save) {
        if (isReplaySession()) {
            showStatus("Los estados no están disponibles en un Replay.");
            return;
        }
        final String gameId = gameId();
        final String[] labels = new String[SaveStateStore.SLOT_COUNT];
        boolean[] used = new boolean[SaveStateStore.SLOT_COUNT];
        try {
            SaveStateStore store = new SaveStateStore(getApplicationContext());
            java.text.SimpleDateFormat date =
                    new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
            for (int i = 0; i < labels.length; i++) {
                long saved = store.savedAt(gameId, i + 1);
                used[i] = saved > 0;
                labels[i] = "Ranura " + (i + 1) + " • "
                        + (used[i] ? date.format(new java.util.Date(saved)) : "Vacía");
            }
        } catch (Exception exception) {
            showStatus("No se pueden abrir los estados: " + exception.getMessage());
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(save ? "Guardar estado" : "Cargar estado")
                .setItems(labels, (dialog, which) -> {
                    int slot = which + 1;
                    if (save) {
                        if (used[which]) {
                            new AlertDialog.Builder(this)
                                    .setTitle("¿Sobrescribir la ranura " + slot + "?")
                                    .setMessage("El estado guardado en ella se reemplazará.")
                                    .setPositiveButton("Sobrescribir", (confirm, choice) ->
                                            requestSaveState(slot))
                                    .setNegativeButton("Cancelar", null)
                                    .show();
                        } else {
                            requestSaveState(slot);
                        }
                    } else if (used[which]) {
                        requestLoadState(slot);
                    } else {
                        android.widget.Toast.makeText(this, "La ranura " + slot + " está vacía.",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private boolean canUseStates() {
        if (!coreStarted || !running || identity == null) {
            showStatus("Espera a que el juego esté en marcha.");
            return false;
        }
        if (isReplaySession() || stateOperationPending || rewinding) {
            showStatus("Ahora no se pueden usar los estados.");
            return false;
        }
        return true;
    }

    private void requestSaveState(int slot) {
        if (!canUseStates()) return;
        stateOperationPending = true;
        stateSaveSlot = slot;
        stateSaveRequested = true;
        wakeRenderLoopForControl();
    }

    private void requestLoadState(int slot) {
        if (!canUseStates()) return;
        GameIdentity expected = identity;
        stateOperationPending = true;
        Thread worker = new Thread(() -> {
            SaveStateFile state = null;
            String error = null;
            try {
                state = new SaveStateStore(getApplicationContext())
                        .load(expected.getGameId(), slot);
                if (!state.matches(expected)) {
                    throw new IOException("se guardó con otra ROM, BIOS, región o versión del core.");
                }
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }

            final SaveStateFile loadedState = state;
            final String loadError = error;
            runOnUiThread(() -> {
                // Another game may have replaced this one while the file was read.
                if (!running || isFinishing() || isDestroyed() || identity != expected) {
                    stateOperationPending = false;
                    return;
                }
                if (loadError != null) {
                    stateOperationPending = false;
                    showStatus("No se pudo cargar la ranura " + slot + ": " + loadError);
                    return;
                }
                pendingStateLoad = loadedState;
                wakeRenderLoopForControl();
            });
        }, "Geolith-state-load");
        worker.start();
    }

    private void saveStateAsync(int slot, SaveStateFile state) {
        Thread worker = new Thread(() -> {
            String error = null;
            try {
                new SaveStateStore(getApplicationContext()).save(slot, state);
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final String saveError = error;
            runOnUiThread(() -> {
                stateOperationPending = false;
                if (isFinishing() || isDestroyed()) return;
                String message = saveError == null
                        ? "Estado guardado en la ranura " + slot + "."
                        : "No se pudo guardar la ranura " + slot + ": " + saveError;
                showStatus(message);
                android.widget.Toast.makeText(this, message,
                        android.widget.Toast.LENGTH_SHORT).show();
            });
        }, "Geolith-state-save");
        worker.start();
    }

    private void processStateRequests() {
        if (stateSaveRequested) {
            stateSaveRequested = false;
            int slot = stateSaveSlot;
            try {
                byte[] payload = GeolithNative.serializeState();
                if (payload == null || payload.length == 0) {
                    throw new IOException("Geolith no pudo capturar el estado.");
                }
                saveStateAsync(slot, new SaveStateFile(
                        identity, System.currentTimeMillis(), payload));
            } catch (Exception exception) {
                stateOperationPending = false;
                showStatus("No se pudo guardar la ranura " + slot + ": " + exception.getMessage());
            }
        }

        SaveStateFile state = pendingStateLoad;
        if (state != null) {
            pendingStateLoad = null;
            endRecordingBeforeJump();
            if (showMachineState(state.getPayload())) {
                synchronized (this) {
                    inputState.releaseAll();
                    touchMasks[0] = 0;
                    touchMasks[1] = 0;
                }
                audioFlushRequested = true;
                showStatus("Estado cargado");
            } else {
                showStatus("Geolith rechazó el estado guardado.");
            }
            stateOperationPending = false;
        }
    }

    private GameIdentity createIdentity() throws IOException {
        File rom = new File(neoPath);
        return new GameIdentity(
                gameId(), rom.getName(), ReplayCodec.sha256File(rom),
                sha256SelectedBiosContents(),
                GeolithNative.getGeolithVersion(), systemType, region,
                GeolithNative.getFrameRate());
    }

    private void validateReplay(ReplayRecording replay) throws IOException {
        GameIdentity recorded = replay.getIdentity();
        if (!recorded.getRomSha256().equals(identity.getRomSha256())) {
            throw new IOException("es de otra imagen .NEO.");
        }
        if (!recorded.getSystemType().equals(identity.getSystemType())
                || !recorded.getRegion().equals(identity.getRegion())) {
            throw new IOException("se grabó con otro sistema (MVS/AES) o región.");
        }
        if (!recorded.getBiosSha256().equals(identity.getBiosSha256())) {
            throw new IOException("se grabó con otra BIOS.");
        }
        if (!recorded.getCoreVersion().equals(identity.getCoreVersion())) {
            throw new IOException("se grabó con el core Geolith " + recorded.getCoreVersion()
                    + "; esta app usa " + identity.getCoreVersion() + ".");
        }
    }

    private void armReplay(ReplayRecording replay) throws IOException {
        validateReplay(replay);
        if (!GeolithNative.unserializeState(replay.getInitialState())) {
            throw new IOException("Geolith no pudo restaurar el inicio de la grabación.");
        }
        activeReplay = replay;
        playbackCursor = new ReplayPlaybackCursor(replay);
        synchronized (this) {
            inputState.releaseAll();
            touchMasks[0] = 0;
            touchMasks[1] = 0;
        }
        audioFlushRequested = true;
        showStatus("Viendo Replay");
    }

    /** A throw-away save folder, so watching a Replay never touches the real saves. */
    private String replaySandbox() throws IOException {
        File sandbox = new File(getCacheDir(), "replay-sandbox");
        File[] stale = sandbox.listFiles();
        if (stale != null) for (File file : stale) file.delete();
        if (!sandbox.isDirectory() && !sandbox.mkdirs()) {
            throw new IOException("Could not create the Replay folder.");
        }
        return sandbox.getAbsolutePath();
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

    private boolean acceptsLiveInput(int player) {
        return !isReplaySession();
    }

    private synchronized void setTouchButtons(int mask) {
        int player = selectedPlayer;
        if (!acceptsLiveInput(player)) return;
        touchMasks[player - 1] = mask;
        inputState.setButtons(player, NeoGeoInputState.Source.TOUCH, mask);
    }

    /**
     * The first controller drives the selected player and a second controller
     * drives the other one, so swapping players exchanges them.
     */
    private synchronized void applyPhysicalInput() {
        for (int port = 0; port < GamepadInput.PORTS; port++) {
            int player = port == 0 ? selectedPlayer : 3 - selectedPlayer;
            if (!acceptsLiveInput(player)) continue;
            inputState.setButtons(player, NeoGeoInputState.Source.PHYSICAL, gamepad.mask(port));
        }
    }

    private synchronized void releasePhysicalInput() {
        gamepad.clear();
        inputState.releaseSource(NeoGeoInputState.Source.PHYSICAL);
        holdRewind("pad", false);
    }

    private synchronized void selectPlayer(int player) {
        if (player != 1 && player != 2) return;
        if (selectedPlayer == player || isReplaySession()) return;
        inputState.releaseSource(NeoGeoInputState.Source.TOUCH);
        releasePhysicalInput();
        touchMasks[0] = 0;
        touchMasks[1] = 0;
        selectedPlayer = player;
    }

    private boolean acceptsGamepad() {
        return overlay != null && !overlay.isOpen() && overlay.usesController();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (acceptsGamepad() && gamepad.onKey(event)) {
            applyPhysicalInput();
            return true;
        }
        if (overlay != null && overlay.isMenuOpen() && overlay.usesController()
                && gamepad.isMenuPress(event)) {
            overlay.onDismiss();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (acceptsGamepad() && gamepad.onMotion(event)) {
            applyPhysicalInput();
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) overlay.onBack();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            insets.hide(WindowInsets.Type.systemBars());
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceAvailable = true;
        startCore();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // The emulator's internal video size is supplied by Geolith. Redraw even
        // when paused, e.g. after moving in or out of Picture in Picture.
        wakeRenderLoopForControl();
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
            ReplayRecording replay = null;
            try {
                openBiosDocumentForCore();
                int biosFd = biosDescriptor != null ? biosDescriptor.getFd() : -1;
                String saves = saveDirectory;
                if (isReplaySession()) {
                    replay = ReplayCodec.read(new File(replayPath));
                    // Same clock as when it was recorded, or it would drift apart.
                    overclock = replay.getOverclockPercent();
                    saves = replaySandbox();
                } else {
                    overclock = touchSettings.overclock(gameId());
                }
                GeolithNative.setOverclock(overclock);
                overclockApplied = overclock;
                loaded = GeolithNative.startGame(
                        neoPath, systemDirectory, saves, systemType, region, biosFd);
            } catch (Exception exception) {
                releaseBiosDocument();
                showStatus("Geolith could not start: " + exception.getMessage());
                loaderThread = null;
                return;
            }
            if (!loaded) {
                releaseBiosDocument();
                String error = GeolithNative.getLastError();
                showStatus(error == null || error.isEmpty()
                        ? "Geolith could not load this game or its BIOS."
                        : error);
                loaderThread = null;
                return;
            }

            boolean freshStart = false;
            try {
                identity = createIdentity();
                playbackCursor = null;
                activeReplay = null;
                if (replay != null) {
                    armReplay(replay);
                } else {
                    byte[] saved = resumeState;
                    if (saved != null && !GeolithNative.unserializeState(saved)) {
                        showStatus("Could not restore the game after minimizing.");
                    }
                    freshStart = saved == null;
                }
            } catch (Exception exception) {
                GeolithNative.stopGame();
                releaseBiosDocument();
                showStatus((replay == null ? "Geolith could not start: "
                        : "No se puede ver este Replay: ") + exception.getMessage());
                loaderThread = null;
                return;
            }

            if (!surfaceAvailable || isFinishing() || isDestroyed()) {
                GeolithNative.stopGame();
                releaseBiosDocument();
                loaderThread = null;
                return;
            }
            pauseGate.reset();
            rewindHistory.clear();
            rewinding = false;
            rewindMoved = false;
            framesSinceCapture = 0;
            releaseRewind();
            replaySpeed = 1;
            replayFinished = false;
            replayRestartRequested = false;
            recordRequest = 0;
            autoRecordPending = replay == null && !autoRecordStopped
                    && touchSettings.getBoolean(TouchSettings.Flag.AUTO_RECORD);
            coreStarted = true;
            running = true;
            runOnUiThread(this::updatePictureInPicture);
            if (replay == null) {
                showStatus("Geolith running • " + systemType.toUpperCase()
                        + " / " + region.toUpperCase());
            }
            // Before the threads, so an automatic recording waits for this choice.
            if (freshStart) offerAutoState();
            renderThread = new Thread(this::renderLoop, "Geolith-video");
            audioThread = new Thread(this::audioLoop, "Geolith-audio");
            renderThread.start();
            audioThread.start();
            resumeState = null;
            runOnUiThread(() -> {
                updateReplayBar();
                // The menu or editor may already be open (e.g. after minimizing).
                if (overlay.isMenuOpen()) {
                    // Preserve whether the user had already paused before opening the menu.
                    pauseGate.setPaused(true);
                }
            });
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
            if (rewindHeld && canRewind()) {
                long stepStart = System.nanoTime();
                rewindTick();
                if (!sleepNanos(REWIND_STEP_NANOS - (System.nanoTime() - stepStart))) break;
                continue;
            }
            if (rewinding) {
                finishRewind();
                nextFrame = System.nanoTime();
            }

            PauseGate.Permission permission;
            try {
                permission = pauseGate.awaitPermission();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
            if (permission == PauseGate.Permission.STOP || !running) break;

            processStateRequests();
            processResetRequest();
            processOverclockChange();
            processRecordRequests();
            processReplayRestart();
            if (!rewindFeatureEnabled && !rewindHistory.isEmpty()) rewindHistory.clear();
            if (rewindHeld && canRewind()) continue;

            // Control-only wakeups service save, load and Replay requests
            // without advancing the emulated machine.
            if (permission == PauseGate.Permission.CONTROL_ONLY) {
                drawFrame();
                continue;
            }

            long frameStart = System.nanoTime();
            ReplayPlaybackCursor cursor = playbackCursor;
            // A fast Replay emulates several frames for each one it shows.
            int batch = cursor == null ? 1 : replaySpeed;
            boolean replayEnded = false;
            for (int step = 0; step < batch && running; step++) {
                int logicalPlayerOne;
                int logicalPlayerTwo;
                if (cursor != null) {
                    ReplayPlaybackCursor.FrameInput replayInput = cursor.nextFrame();
                    if (replayInput == null) {
                        replayEnded = true;
                        break;
                    }
                    logicalPlayerOne = replayInput.getPlayerOne();
                    logicalPlayerTwo = replayInput.getPlayerTwo();
                } else {
                    logicalPlayerOne = inputState.getButtons(1);
                    logicalPlayerTwo = inputState.getButtons(2);
                }

                int playerOneMask = NeoGeoInputMapper.toLibretroMask(logicalPlayerOne);
                int playerTwoMask = NeoGeoInputMapper.toLibretroMask(logicalPlayerTwo);
                if (servicePressFrames > 0 && cursor == null) {
                    servicePressFrames--;
                    playerOneMask |= LIBRETRO_TEST_BIT;
                }
                if (GeolithNative.runFrame(playerOneMask, playerTwoMask) < 0) {
                    showStatus("Geolith stopped accepting emulated frames.");
                    running = false;
                    break;
                }
                if (cursor == null) {
                    framesPlayed++;
                    if (recorder.isRecording()) {
                        try {
                            recorder.recordFrame(logicalPlayerOne, logicalPlayerTwo);
                            long recorded = recorder.getFrameCount();
                            if (recorded % 60 == 0) showRecording(recorded);
                        } catch (RuntimeException exception) {
                            finishRecording(false);
                            showStatus("La grabación se detuvo: " + exception.getMessage());
                        }
                    }
                    captureRewindState();
                    if (framesPlayed % 30 == 0) updateChrono(framesPlayed);
                }
            }
            if (!running) break;
            if (cursor != null) {
                long frame = cursor.getCurrentFrame();
                if (frame % 30 < batch) {
                    updateReplayBar();
                    updateChrono(frame);
                }
                if (replayEnded || frame >= cursor.getTotalFrames()) {
                    pauseGate.setPaused(true);
                    if (!replayFinished) {
                        replayFinished = true;
                        showStatus("Fin del Replay");
                        updateReplayBar();
                    }
                }
            }
            long emulationNanos = System.nanoTime() - frameStart;
            averageEmulationNanos = averageEmulationNanos == 0
                    ? emulationNanos
                    : (averageEmulationNanos * 7 + emulationNanos) / 8;

            boolean renderThisFrame = pauseGate.isPaused()
                    || !renderEveryOtherFrame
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
            if (!frameSkip) {
                renderEveryOtherFrame = false;
            } else if (!renderEveryOtherFrame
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
                if (!sleepNanos(remaining)) break;
            } else if (remaining < -framePeriod * 3) {
                nextFrame = System.nanoTime();
            }
        }
        // Leaving while Rewind is held must still trim the recording.
        if (rewinding) finishRewind();
    }

    /** False when the thread was interrupted. */
    private static boolean sleepNanos(long nanos) {
        if (nanos <= 0) return true;
        try {
            Thread.sleep(nanos / 1_000_000L, (int) (nanos % 1_000_000L));
            return true;
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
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
                Bitmap background = backgroundBitmap;
                if (background != null && !pictureInPicture) {
                    bitmapPaint.setFilterBitmap(true);
                    canvas.drawBitmap(background, null,
                            new RectF(0f, 0f, canvas.getWidth(), canvas.getHeight()),
                            bitmapPaint);
                }
                // The small window is 4:3, so there the game simply fills it.
                int mode = pictureInPicture ? 1 : screenMode;
                float scale = Math.min((float) canvas.getWidth() / width,
                        (float) canvas.getHeight() / height);
                if (mode == 3) scale = Math.max(1f, (float) Math.floor(scale));
                float outWidth = width * scale;
                float outHeight = height * scale;
                if (mode == 1) {
                    outHeight = Math.min(canvas.getHeight(), canvas.getWidth() * 3f / 4f);
                    outWidth = outHeight * 4f / 3f;
                } else if (mode == 2) {
                    outWidth = canvas.getWidth();
                    outHeight = canvas.getHeight();
                }
                bitmapPaint.setFilterBitmap(smoothVideo);
                float left = (canvas.getWidth() - outWidth) / 2f;
                float top = (canvas.getHeight() - outHeight) / 2f;
                canvas.drawBitmap(frameBitmap, null,
                        new RectF(left, top, left + outWidth, top + outHeight),
                        bitmapPaint);
                drawScanlines(canvas, left, top, outWidth, outHeight, height);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
        } finally {
            if (canvas != null) surfaceHolder.unlockCanvasAndPost(canvas);
        }
    }

    /** Darkens the lower part of every source row, like a CRT. */
    private void drawScanlines(Canvas canvas, float left, float top,
                               float width, float height, int rows) {
        int effect = videoEffect;
        float row = height / rows;
        if (effect == 0 || row < 2f) return;
        scanlinePaint.setColor(effect == 1 ? 0x44000000 : 0x88000000);
        for (int i = 0; i < rows; i++) {
            float y = top + i * row;
            canvas.drawRect(left, y + row * 0.6f, left + width, y + row, scanlinePaint);
        }
    }

    private void processResetRequest() {
        if (!resetRequested) return;
        resetRequested = false;
        endRecordingBeforeJump();
        GeolithNative.reset();
        audioFlushRequested = true;
        showStatus("Juego reiniciado");
    }

    private void processOverclockChange() {
        int wanted = overclock;
        if (wanted == overclockApplied) return;
        // A Replay has a single clock, so a new one starts another recording.
        endRecordingBeforeJump();
        overclockApplied = wanted;
        GeolithNative.setOverclock(wanted);
    }

    private boolean setOverclock(int percent) {
        if (isReplaySession() || rewinding) return false;
        touchSettings.setOverclock(gameId(), percent);
        overclock = percent;
        wakeRenderLoopForControl();
        return true;
    }

    /** On a fresh start, continues from the automatic state as configured. */
    private void offerAutoState() {
        String mode = touchSettings.autoSave();
        if (TouchSettings.AUTOSAVE_OFF.equals(mode)) return;
        SaveStateFile state;
        try {
            state = new SaveStateStore(getApplicationContext()).loadAuto(gameId());
            if (state == null || !state.matches(identity)) return;
        } catch (Exception exception) {
            showStatus("The automatic save could not be read.");
            return;
        }
        autoResumePending = true;
        boolean ask = TouchSettings.AUTOSAVE_ASK.equals(mode);
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (!ask) {
                resumeAutoState(state);
                return;
            }
            autoStateDialog = new AlertDialog.Builder(this)
                    .setTitle("Auto-save")
                    .setMessage("¿Continuar donde lo dejaste?")
                    .setCancelable(false)
                    .setPositiveButton("Continuar", (dialog, which) -> resumeAutoState(state))
                    .setNegativeButton("Empezar de nuevo", (dialog, which) -> {
                        autoResumePending = false;
                        updatePictureInPicture();
                    })
                    .show();
            updatePictureInPicture();
        });
    }

    private void resumeAutoState(SaveStateFile state) {
        updatePictureInPicture();
        // Also kept while the core is still loading: the first frame applies it.
        if (!stateOperationPending) {
            stateOperationPending = true;
            pendingStateLoad = state;
        }
        // Cleared last: the emulation thread must already see the pending load.
        autoResumePending = false;
        wakeRenderLoopForControl();
    }

    /** Called once the emulation threads have stopped. */
    private void writeAutoState() {
        if (autoResumePending || identity == null || isReplaySession()
                || framesPlayed < AUTOSAVE_MIN_FRAMES
                || TouchSettings.AUTOSAVE_OFF.equals(touchSettings.autoSave())) return;
        try {
            byte[] payload = GeolithNative.serializeState();
            if (payload == null || payload.length == 0) return;
            new SaveStateStore(getApplicationContext()).saveAuto(identity.getGameId(),
                    new SaveStateFile(identity, System.currentTimeMillis(), payload));
        } catch (Exception exception) {
            android.util.Log.w("Geolith", "Automatic save failed", exception);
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
            boolean audioPaused = false;
            boolean volumeMuted = false;
            while (running) {
                if (muted != volumeMuted) {
                    volumeMuted = muted;
                    track.setVolume(volumeMuted ? 0f : 1f);
                }
                // Rewinding and fast Replays are silent.
                boolean paused = pauseGate.isPaused() || rewinding || replaySpeed > 1;
                if (audioFlushRequested) {
                    audioFlushRequested = false;
                    try {
                        if (!audioPaused) {
                            track.pause();
                            audioPaused = true;
                        }
                        track.flush();
                        if (!paused) {
                            track.play();
                            audioPaused = false;
                        }
                    } catch (IllegalStateException ignored) {
                    }
                }
                if (paused) {
                    if (!audioPaused) {
                        try {
                            track.pause();
                            audioPaused = true;
                        } catch (IllegalStateException ignored) {
                        }
                    }
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                if (audioPaused) {
                    try {
                        track.play();
                        audioPaused = false;
                    } catch (IllegalStateException ignored) {
                    }
                }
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

    private void openBiosDocumentForCore() throws IOException {
        if (biosUri == null || biosUri.trim().isEmpty()) return;
        ParcelFileDescriptor descriptor =
                getContentResolver().openFileDescriptor(Uri.parse(biosUri), "r");
        if (descriptor == null) {
            throw new IOException("Android could not open the BIOS ZIP from the selected ROM folder.");
        }
        biosDescriptor = descriptor;
    }

    /*
     * Replay metadata hashes the ZIP members, not the physical archive bytes.
     * Duplicate the still-authorized SAF descriptor so hashing does not close
     * the descriptor retained by the active emulator session.
     */
    private String sha256SelectedBiosContents() throws IOException {
        if (biosDescriptor == null) {
            throw new IOException("The selected BIOS ZIP is no longer available.");
        }
        ParcelFileDescriptor duplicate =
                ParcelFileDescriptor.dup(biosDescriptor.getFileDescriptor());
        try {
            // dup() shares the underlying file offset. Rewind explicitly before
            // walking ZIP local headers, regardless of prior provider reads.
            Os.lseek(duplicate.getFileDescriptor(), 0L, OsConstants.SEEK_SET);
        } catch (ErrnoException exception) {
            try {
                duplicate.close();
            } catch (IOException ignored) {
            }
            throw new IOException("Could not rewind the selected BIOS ZIP for Replay validation.",
                    exception);
        }
        return ReplayCodec.sha256ZipContents(
                new ParcelFileDescriptor.AutoCloseInputStream(duplicate));
    }

    private void releaseBiosDocument() {
        ParcelFileDescriptor descriptor = biosDescriptor;
        biosDescriptor = null;
        if (descriptor != null) {
            try {
                descriptor.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void stopCore() {
        boolean replay = isReplaySession();
        boolean keepState = coreStarted && !isFinishing() && !replay;
        running = false;
        pauseGate.stop();
        Thread loader = loaderThread;
        Thread renderer = renderThread;
        Thread audio = audioThread;
        join(loader);
        join(renderer);
        join(audio);
        loaderThread = null;
        renderThread = null;
        audioThread = null;

        // Written before returning: the process may be closed right after.
        finishRecording(true);
        recordRequest = 0;
        autoRecordPending = false;
        releaseRewind();
        rewinding = false;
        rewindHistory.clear();
        stateSaveRequested = false;
        pendingStateLoad = null;
        stateOperationPending = false;
        if (coreStarted) {
            if (renderer == null || !renderer.isAlive()) {
                if (keepState) resumeState = GeolithNative.serializeState();
                writeAutoState();
            }
            GeolithNative.stopGame();
            coreStarted = false;
        }
        playbackCursor = null;
        activeReplay = null;
        releaseBiosDocument();
        synchronized (this) {
            inputState.releaseAll();
            touchMasks[0] = 0;
            touchMasks[1] = 0;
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
            if (statusText == null) return;
            statusText.setText(message);
            statusText.removeCallbacks(hideStatus);
            boolean wanted = !coreStarted
                    || touchSettings.getBoolean(TouchSettings.Flag.SHOW_MESSAGES);
            statusText.setVisibility(hudVisible && wanted ? View.VISIBLE : View.GONE);
            if (coreStarted) statusText.postDelayed(hideStatus, 3000);
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // The small window is not resumed again, e.g. after turning the screen on.
        if (isInPictureInPictureMode() && surfaceHolder != null
                && surfaceHolder.getSurface().isValid()) {
            surfaceAvailable = true;
            startCore();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        statusText.removeCallbacks(stopUnlessShrunk);
        pictureInPictureSuppressed = false;
        updatePictureInPicture();
        if (surfaceHolder != null && surfaceHolder.getSurface().isValid()) {
            surfaceAvailable = true;
            startCore();
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        if (overlay != null) overlay.controls().releaseAll();
        releasePhysicalInput();
        if (wantsPictureInPicture()) {
            // The game keeps running while it shrinks; stop if it never does.
            statusText.postDelayed(stopUnlessShrunk, PICTURE_IN_PICTURE_GRACE_MILLIS);
        } else if (!isInPictureInPictureMode()) {
            surfaceAvailable = false;
            stopCore();
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        // Screen off, the small window closed or the game fully in the background.
        statusText.removeCallbacks(stopUnlessShrunk);
        surfaceAvailable = false;
        stopCore();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (statusText != null) statusText.removeCallbacks(stopUnlessShrunk);
        surfaceAvailable = false;
        stopCore();
        InputManager manager = (InputManager) getSystemService(INPUT_SERVICE);
        if (manager != null && deviceListener != null) {
            manager.unregisterInputDeviceListener(deviceListener);
        }
        super.onDestroy();
    }
}
