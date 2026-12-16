package com.geolith.app.emu;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.geolith.app.combo.ComboSequence;
import com.geolith.app.replay.ReplayCodec;
import com.geolith.app.replay.ReplayPlaybackCursor;
import com.geolith.app.replay.ReplayRecording;
import com.geolith.app.replay.ReplayRecorder;
import com.geolith.app.replay.ReplayStore;
import com.geolith.app.state.SaveStateFile;
import com.geolith.app.state.SaveStateStore;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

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
    public static final String PREF_TAS_CONTROLS_ENABLED = "tas_controls_enabled";
    public static final String EXTRA_BIOS_URI = "com.geolith.app.extra.BIOS_URI";
    public static final String EXTRA_NEO_PATH = "com.geolith.app.extra.NEO_PATH";
    public static final String EXTRA_SYSTEM_DIRECTORY = "com.geolith.app.extra.SYSTEM_DIRECTORY";
    public static final String EXTRA_SAVE_DIRECTORY = "com.geolith.app.extra.SAVE_DIRECTORY";
    public static final String EXTRA_SYSTEM_TYPE = "com.geolith.app.extra.SYSTEM_TYPE";
    public static final String EXTRA_REGION = "com.geolith.app.extra.REGION";
    public static final String EXTRA_REPLAY_PATH = "com.geolith.app.extra.REPLAY_PATH";

    private static final int ID_A = ComboSequence.A;
    private static final int ID_B = ComboSequence.B;
    private static final int ID_C = ComboSequence.C;
    private static final int ID_D = ComboSequence.D;
    private static final int ID_START = ComboSequence.START;
    private static final int ID_SELECT = ComboSequence.SELECT;
    private static final double MIN_REWIND_AVAILABLE_SECONDS = 0.25;
    private static final int ID_UP = ComboSequence.UP;
    private static final int ID_DOWN = ComboSequence.DOWN;
    private static final int ID_LEFT = ComboSequence.LEFT;
    private static final int ID_RIGHT = ComboSequence.RIGHT;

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
    private Button playerOneButton;
    private Button playerTwoButton;
    private Button replayRecordButton;
    private Button replayStopButton;
    private Button replayPlayButton;
    private Button saveStateButton;
    private Button loadStateButton;
    private Button pauseButton;
    private Button frameAdvanceButton;
    private Button rewindButton;
    private Button continueButton;
    private Button branchPlayerOneButton;
    private Button branchPlayerTwoButton;
    private Button editFrameButton;
    private Button editEventsButton;
    private TextView replayTimelineText;
    private SeekBar replayTimeline;
    private boolean timelineTracking;
    private final FrameAdvanceGate frameAdvanceGate = new FrameAdvanceGate();
    private final RewindBuffer rewindBuffer = new RewindBuffer();
    private final int[] rewindInputPair = new int[2];
    private final short[] rewindDiscardedAudio = new short[4096];
    private volatile boolean rewindRequested;
    private volatile boolean rewindPaused;
    private volatile boolean rewindInitializationFailed;
    private volatile boolean rewindNativeFrameOffsetKnown;
    private volatile long rewindNativeFrameOffset;
    private volatile long lastExecutedFrameIndex = -1;
    private final ReplayRecorder replayRecorder = new ReplayRecorder();
    private volatile boolean stateOperationPending;
    private volatile boolean stateSaveRequested;
    private volatile int stateSaveSlot;
    private volatile SaveStateFile pendingStateLoad;
    private volatile boolean recordStartRequested;
    private volatile boolean recordStopRequested;
    private volatile boolean playLastRequested;
    private volatile boolean tasBranchStartRequested;
    private volatile int tasBranchStartPlayer;
    private volatile int tasTakeoverPlayer;
    private volatile boolean audioFlushRequested;
    private volatile ReplayPlaybackCursor playbackCursor;
    private volatile ReplayRecording activePlaybackReplay;
    private volatile boolean replaySeekRequested;
    private volatile boolean replaySeekInProgress;
    private volatile long requestedReplaySeekFrame;
    private volatile ReplayRecording lastReplay;
    private volatile File lastReplayFile;
    private volatile File activeReplayFile;
    private volatile boolean replaySavingPending;
    private ReplayRecording.Metadata replayMetadata;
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
    private boolean tasControlsEnabled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        neoPath = getIntent().getStringExtra(EXTRA_NEO_PATH);
        systemDirectory = getIntent().getStringExtra(EXTRA_SYSTEM_DIRECTORY);
        saveDirectory = getIntent().getStringExtra(EXTRA_SAVE_DIRECTORY);
        systemType = getIntent().getStringExtra(EXTRA_SYSTEM_TYPE);
        region = getIntent().getStringExtra(EXTRA_REGION);
        replayPath = getIntent().getStringExtra(EXTRA_REPLAY_PATH);
        biosUri = getIntent().getStringExtra(EXTRA_BIOS_URI);
        rewindFeatureEnabled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean(PREF_REWIND_ENABLED, true);
        tasControlsEnabled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean(PREF_TAS_CONTROLS_ENABLED, true);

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

        // Keep the player touch controls anchored to the bottom. The Replay/TAS
        // panel gets its own bounded scroll viewport above them, so its lower
        // rows can never be drawn underneath P1/P2 or the arcade buttons.
        LinearLayout controls = buildControls();
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        controlsParams.setMargins(dp(8), 0, dp(8), dp(8));
        root.addView(controls, controlsParams);

        LinearLayout replayBar = buildReplayControls();
        ScrollView replayScroll = new ScrollView(this);
        replayScroll.setFillViewport(false);
        replayScroll.setVerticalScrollBarEnabled(true);
        replayScroll.setScrollbarFadingEnabled(false);
        replayScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        replayScroll.setClipToPadding(false);
        replayScroll.setPadding(0, 0, 0, dp(3));
        replayScroll.addView(replayBar, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.WRAP_CONTENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        replayScroll.setVisibility(tasControlsEnabled ? View.VISIBLE : View.GONE);

        FrameLayout.LayoutParams replayParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                dp(96),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        replayParams.setMargins(dp(4), dp(50), dp(4), 0);
        root.addView(replayScroll, replayParams);

        // Rewind is a separate live-game control, not part of Replay/TAS.
        LinearLayout rewindControls = buildRewindControls();
        FrameLayout.LayoutParams rewindControlsParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        rewindControlsParams.setMargins(0, 0, dp(8), dp(48));
        root.addView(rewindControls, rewindControlsParams);

        // Measure the actual bottom control panel after layout, then use only
        // the free vertical space above it for Replay/TAS and live Rewind.
        // This adapts to landscape phones, tablets and different screen sizes.
        root.addOnLayoutChangeListener((view, left, top, right, bottom,
                                       oldLeft, oldTop, oldRight, oldBottom) -> {
            if (controls.getHeight() <= 0) return;
            FrameLayout.LayoutParams rewindParams =
                    (FrameLayout.LayoutParams) rewindControls.getLayoutParams();
            int rewindBottomMargin = bottom - controls.getTop() + dp(5);
            if (rewindParams.bottomMargin != rewindBottomMargin) {
                rewindParams.bottomMargin = rewindBottomMargin;
                rewindControls.setLayoutParams(rewindParams);
            }

            if (replayScroll.getVisibility() != View.VISIBLE
                    || replayScroll.getTop() <= 0) return;
            int available = controls.getTop() - replayScroll.getTop() - dp(52);
            int viewportHeight = Math.max(dp(72), Math.min(dp(220), available));
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) replayScroll.getLayoutParams();
            if (params.height != viewportHeight) {
                params.height = viewportHeight;
                replayScroll.setLayoutParams(params);
            }
        });

        setContentView(root);

        if (neoPath == null || systemDirectory == null || saveDirectory == null) {
            showStatus("This game launch is missing its ROM or storage path.");
        }
    }

    private LinearLayout buildControls() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(4), dp(4), dp(4), dp(4));
        container.setBackgroundColor(0x99000000);

        LinearLayout playerSelector = new LinearLayout(this);
        playerSelector.setOrientation(LinearLayout.HORIZONTAL);
        playerSelector.setGravity(Gravity.CENTER);
        playerOneButton = makeButton("P1 INPUT");
        playerTwoButton = makeButton("P2 INPUT");
        LinearLayout.LayoutParams p1Params = new LinearLayout.LayoutParams(0, dp(36), 1f);
        p1Params.setMargins(dp(3), 0, dp(3), dp(4));
        LinearLayout.LayoutParams p2Params = new LinearLayout.LayoutParams(0, dp(36), 1f);
        p2Params.setMargins(dp(3), 0, dp(3), dp(4));
        playerSelector.addView(playerOneButton, p1Params);
        playerSelector.addView(playerTwoButton, p2Params);
        playerOneButton.setOnClickListener(view -> selectPlayer(1));
        playerTwoButton.setOnClickListener(view -> selectPlayer(2));
        container.addView(playerSelector);

        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setOrientation(LinearLayout.HORIZONTAL);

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
        container.addView(panel);
        updatePlayerSelector();
        return container;
    }

    private LinearLayout buildReplayControls() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(4), dp(3), dp(4), dp(3));
        panel.setBackgroundColor(0xcc171b22);

        LinearLayout replayRow = new LinearLayout(this);
        replayRow.setOrientation(LinearLayout.HORIZONTAL);
        replayRow.setGravity(Gravity.CENTER);
        replayRecordButton = makeButton("REC");
        replayStopButton = makeButton("STOP");
        replayPlayButton = makeButton("PLAY LAST");

        LinearLayout.LayoutParams replayParams = new LinearLayout.LayoutParams(
                dp(78), dp(38));
        replayParams.setMargins(dp(2), 0, dp(2), dp(3));
        replayRow.addView(replayRecordButton, new LinearLayout.LayoutParams(
                replayParams.width, replayParams.height));
        replayRow.addView(replayStopButton, new LinearLayout.LayoutParams(
                replayParams.width, replayParams.height));
        replayRow.addView(replayPlayButton, new LinearLayout.LayoutParams(
                dp(94), replayParams.height));
        panel.addView(replayRow);

        LinearLayout transportRow = new LinearLayout(this);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER);
        pauseButton = makeButton("PAUSE");
        frameAdvanceButton = makeButton("STEP 1F");
        LinearLayout.LayoutParams transportParams = new LinearLayout.LayoutParams(
                dp(112), dp(36));
        transportParams.setMargins(dp(2), 0, dp(2), dp(3));
        transportRow.addView(pauseButton, new LinearLayout.LayoutParams(
                transportParams.width, transportParams.height));
        transportRow.addView(frameAdvanceButton, new LinearLayout.LayoutParams(
                transportParams.width, transportParams.height));
        panel.addView(transportRow);

        LinearLayout timelineRow = new LinearLayout(this);
        timelineRow.setOrientation(LinearLayout.HORIZONTAL);
        timelineRow.setGravity(Gravity.CENTER_VERTICAL);
        replayTimelineText = new TextView(this);
        replayTimelineText.setTextColor(Color.WHITE);
        replayTimelineText.setTextSize(10);
        replayTimelineText.setGravity(Gravity.CENTER);
        replayTimelineText.setText("Frame —");
        LinearLayout.LayoutParams timelineTextParams = new LinearLayout.LayoutParams(
                dp(104), dp(34));
        timelineRow.addView(replayTimelineText, timelineTextParams);
        replayTimeline = new SeekBar(this);
        replayTimeline.setMax(10000);
        timelineRow.addView(replayTimeline, new LinearLayout.LayoutParams(
                dp(164), dp(34)));
        replayTimelineText.setVisibility(View.GONE);
        replayTimeline.setVisibility(View.GONE);
        replayTimeline.setEnabled(false);
        replayTimeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || !timelineTracking) return;
                ReplayRecording replay = activePlaybackReplay;
                if (replay == null) return;
                long target = frameForTimelineProgress(progress, replay.getFrameCount());
                replayTimelineText.setText("Frame " + target + " / " + replay.getFrameCount());
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                timelineTracking = true;
                if (!frameAdvanceGate.isPaused()) {
                    frameAdvanceGate.setPaused(true);
                    updateFrameControlButtons();
                    showStatus("Paused for timeline seeking • Frame "
                            + (playbackCursor == null ? 0 : playbackCursor.getCurrentFrame()));
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                timelineTracking = false;
                requestReplaySeek(frameForTimelineProgress(
                        seekBar.getProgress(),
                        activePlaybackReplay == null ? 1 : activePlaybackReplay.getFrameCount()));
                updateTasButtons();
            }
        });
        panel.addView(timelineRow);

        LinearLayout editRow = new LinearLayout(this);
        editRow.setOrientation(LinearLayout.HORIZONTAL);
        editRow.setGravity(Gravity.CENTER);
        editFrameButton = makeButton("EDIT INPUT RANGE");
        editEventsButton = makeButton("EVENT LIST");
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(0, dp(34), 1f);
        editParams.setMargins(dp(2), 0, dp(2), dp(3));
        editRow.addView(editFrameButton, editParams);
        editRow.addView(editEventsButton, editParams);
        panel.addView(editRow);

        LinearLayout branchRow = new LinearLayout(this);
        branchRow.setOrientation(LinearLayout.HORIZONTAL);
        branchRow.setGravity(Gravity.CENTER);
        branchPlayerOneButton = makeButton("BRANCH P1");
        branchPlayerTwoButton = makeButton("BRANCH P2");
        LinearLayout.LayoutParams branchParams = new LinearLayout.LayoutParams(
                dp(112), dp(34));
        branchParams.setMargins(dp(2), 0, dp(2), dp(3));
        branchRow.addView(branchPlayerOneButton, new LinearLayout.LayoutParams(
                branchParams.width, branchParams.height));
        branchRow.addView(branchPlayerTwoButton, new LinearLayout.LayoutParams(
                branchParams.width, branchParams.height));
        panel.addView(branchRow);

        LinearLayout stateRow = new LinearLayout(this);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER);
        saveStateButton = makeButton("SAVE STATE");
        loadStateButton = makeButton("LOAD STATE");
        LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(
                dp(126), dp(36));
        stateParams.setMargins(dp(2), 0, dp(2), 0);
        stateRow.addView(saveStateButton, new LinearLayout.LayoutParams(
                stateParams.width, stateParams.height));
        stateRow.addView(loadStateButton, new LinearLayout.LayoutParams(
                stateParams.width, stateParams.height));
        panel.addView(stateRow);

        replayRecordButton.setOnClickListener(view -> requestRecordStart());
        replayStopButton.setOnClickListener(view -> requestRecordStop());
        replayPlayButton.setOnClickListener(view -> requestPlayLast());
        saveStateButton.setOnClickListener(view -> showSaveStateSlotPicker(true));
        loadStateButton.setOnClickListener(view -> showSaveStateSlotPicker(false));
        pauseButton.setOnClickListener(view -> togglePause());
        frameAdvanceButton.setOnClickListener(view -> requestFrameAdvance());
        branchPlayerOneButton.setOnClickListener(view -> requestTasBranch(1));
        branchPlayerTwoButton.setOnClickListener(view -> requestTasBranch(2));
        editFrameButton.setOnClickListener(view -> showInputRangeEditor());
        editEventsButton.setOnClickListener(view -> showReplayEventEditor());

        replayStopButton.setEnabled(false);
        replayPlayButton.setEnabled(false);
        pauseButton.setEnabled(false);
        frameAdvanceButton.setEnabled(false);
        branchPlayerOneButton.setEnabled(false);
        branchPlayerTwoButton.setEnabled(false);
        editFrameButton.setEnabled(false);
        editEventsButton.setEnabled(false);
        return panel;
    }

    private LinearLayout buildRewindControls() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        row.setBackgroundColor(0xcc171b22);

        rewindButton = makeButton("REWIND");
        continueButton = makeButton("CONTINUE");
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                dp(96), dp(36));
        buttonParams.setMargins(dp(2), 0, dp(2), 0);
        row.addView(rewindButton, new LinearLayout.LayoutParams(
                buttonParams.width, buttonParams.height));
        row.addView(continueButton, new LinearLayout.LayoutParams(
                buttonParams.width, buttonParams.height));

        rewindButton.setOnClickListener(view -> requestRewind());
        continueButton.setOnClickListener(view -> continueFromRewind());
        rewindButton.setEnabled(false);
        continueButton.setEnabled(false);
        return row;
    }

    private void togglePause() {
        if (!coreStarted || !running) {
            showStatus("Wait until the game is running before pausing.");
            return;
        }
        if (replaySeekRequested || replaySeekInProgress || rewindRequested) {
            showStatus("Wait until the current rewind or Replay seek finishes.");
            return;
        }
        if (rewindPaused) {
            continueFromRewind();
            return;
        }
        boolean pause = !frameAdvanceGate.isPaused();
        frameAdvanceGate.setPaused(pause);
        if (pause) wakeRenderLoopForControl();
        updateFrameControlButtons();
        updateTasButtons();
        showStatus(pause
                ? "Paused • Frame " + (lastExecutedFrameIndex + 1)
                : "Emulation resumed.");
    }

    private void requestFrameAdvance() {
        if (!coreStarted || !running) {
            showStatus("The game is not running.");
            return;
        }
        if (stateOperationPending || replaySeekRequested || replaySeekInProgress
                || rewindRequested || rewindPaused) {
            showStatus("Finish rewind with CONTINUE before advancing a frame.");
            return;
        }
        if (!frameAdvanceGate.requestSingleStep()) {
            showStatus("Pause the game before using Frame Advance.");
            return;
        }
        showStatus("Advancing exactly one emulated frame…");
    }

    private static final int TIMELINE_PROGRESS_MAX = 10000;

    private long frameForTimelineProgress(int progress, long totalFrames) {
        long lastFrame = Math.max(0L, totalFrames - 1L);
        return (lastFrame * Math.max(0, Math.min(TIMELINE_PROGRESS_MAX, progress))
                + TIMELINE_PROGRESS_MAX / 2L) / TIMELINE_PROGRESS_MAX;
    }

    private void updateReplayTimeline() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || replayTimeline == null
                    || replayTimelineText == null) return;
            ReplayRecording replay = activePlaybackReplay;
            ReplayPlaybackCursor cursor = playbackCursor;
            boolean visible = replay != null && cursor != null;
            replayTimeline.setVisibility(visible ? View.VISIBLE : View.GONE);
            replayTimelineText.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (!visible) {
                replayTimeline.setEnabled(false);
                return;
            }
            long total = replay.getFrameCount();
            boolean seeking = replaySeekRequested || replaySeekInProgress;
            long displayedFrame = seeking ? requestedReplaySeekFrame : cursor.getCurrentFrame();
            long current = Math.min(displayedFrame, Math.max(0L, total - 1L));
            int progress = total <= 1 ? 0 : (int) Math.min(TIMELINE_PROGRESS_MAX,
                    (current * TIMELINE_PROGRESS_MAX + (total - 1L) / 2L) / (total - 1L));
            if (!timelineTracking) {
                replayTimeline.setProgress(progress);
                replayTimelineText.setText((seeking ? "Seeking " : "Frame ")
                        + displayedFrame + " / " + total);
            }
            boolean enabled = coreStarted && running
                    && tasTakeoverPlayer == 0 && !replayRecorder.isRecording()
                    && !replaySeekRequested && !replaySeekInProgress
                    && !stateOperationPending && !replaySavingPending;
            replayTimeline.setEnabled(enabled);
        });
    }

    private void requestReplaySeek(long targetFrame) {
        ReplayRecording replay = activePlaybackReplay;
        ReplayPlaybackCursor cursor = playbackCursor;
        if (!coreStarted || !running || replay == null || cursor == null) {
            showStatus("Start a Replay before seeking through its timeline.");
            updateReplayTimeline();
            return;
        }
        if (!frameAdvanceGate.isPaused()) {
            showStatus("Pause the Replay before moving to another frame.");
            updateReplayTimeline();
            return;
        }
        if (tasTakeoverPlayer != 0 || replayRecorder.isRecording()
                || replaySeekRequested || replaySeekInProgress || stateOperationPending
                || replaySavingPending) {
            showStatus("Timeline seeking is unavailable during a TAS recording or another operation.");
            updateReplayTimeline();
            return;
        }
        if (targetFrame < 0 || targetFrame >= replay.getFrameCount()) {
            showStatus("Choose a frame inside the Replay.");
            updateReplayTimeline();
            return;
        }
        if (targetFrame == cursor.getCurrentFrame()) {
            updateReplayTimeline();
            return;
        }
        requestedReplaySeekFrame = targetFrame;
        replaySeekRequested = true;
        replaySeekInProgress = true;
        updateReplayTimeline();
        showStatus("Seeking to frame " + targetFrame + "…");
        wakeRenderLoopForControl();
    }

    private void processReplaySeekRequest() {
        if (!replaySeekRequested) return;
        replaySeekRequested = false;
        long targetFrame = requestedReplaySeekFrame;
        ReplayRecording replay = activePlaybackReplay;
        byte[] rollbackState = null;
        byte[] initialState = null;
        boolean restoredPreviousPosition = false;
        try {
            ReplayPlaybackCursor currentCursor = playbackCursor;
            if (replay == null || currentCursor == null || !frameAdvanceGate.isPaused()
                    || tasTakeoverPlayer != 0 || replayRecorder.isRecording()) {
                throw new IOException("The Replay is no longer in a seekable paused state.");
            }
            if (targetFrame < 0 || targetFrame >= replay.getFrameCount()) {
                throw new IOException("The requested frame is outside this Replay.");
            }

            rollbackState = GeolithNative.serializeState();
            if (rollbackState == null || rollbackState.length == 0) {
                throw new IOException("Geolith could not preserve the current state before seeking.");
            }
            initialState = replay.getInitialState();
            if (!GeolithNative.unserializeState(initialState)) {
                String reason = GeolithNative.getLastError();
                throw new IOException(reason == null || reason.isEmpty()
                        ? "Geolith rejected the Replay's initial state." : reason);
            }

            ReplayPlaybackCursor rebuiltCursor = new ReplayPlaybackCursor(replay);
            short[] discardedAudio = new short[4096];
            long finalNativeFrame = -1;
            for (long frame = 0; frame < targetFrame; frame++) {
                ReplayPlaybackCursor.FrameInput input = rebuiltCursor.nextFrame();
                if (input == null) throw new IOException("Replay ended while rebuilding the target frame.");
                finalNativeFrame = GeolithNative.runFrame(
                        NeoGeoInputMapper.toLibretroMask(input.getPlayerOne()),
                        NeoGeoInputMapper.toLibretroMask(input.getPlayerTwo()));
                if (finalNativeFrame < 0) {
                    throw new IOException("Geolith stopped while rebuilding the Replay timeline.");
                }
                int drained;
                do {
                    drained = GeolithNative.readAudio(discardedAudio);
                } while (drained >= discardedAudio.length);
                if ((frame + 1L) % 300L == 0L) {
                    showStatus("Seeking Replay • " + (frame + 1L) + " / " + targetFrame);
                }
            }

            playbackCursor = rebuiltCursor;
            lastExecutedFrameIndex = finalNativeFrame;
            inputState.releaseAll();
            touchMasks[0] = 0;
            touchMasks[1] = 0;
            audioFlushRequested = true;
            showStatus("Replay paused • frame " + targetFrame + " / " + replay.getFrameCount()
                    + " • branch P1 or P2 to take over here");
            updateTasButtons();
        } catch (Exception exception) {
            if (rollbackState != null) {
                restoredPreviousPosition = GeolithNative.unserializeState(rollbackState);
            }
            if (!restoredPreviousPosition) {
                playbackCursor = null;
                activePlaybackReplay = null;
                updateReplayButtons(false, false, false);
            }
            String message = exception.getMessage();
            if (message == null || message.trim().isEmpty()) {
                message = exception.getClass().getSimpleName();
            }
            showStatus("Replay seek failed: " + message
                    + (restoredPreviousPosition ? " Previous position restored."
                    : " Playback was stopped because the previous state could not be restored."));
        } finally {
            if (rollbackState != null) java.util.Arrays.fill(rollbackState, (byte) 0);
            if (initialState != null) java.util.Arrays.fill(initialState, (byte) 0);
            replaySeekInProgress = false;
            updateReplayTimeline();
            updateFrameControlButtons();
            updateTasButtons();
        }
    }

    private void updateFrameControlButtons() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            boolean active = coreStarted && running;
            boolean paused = frameAdvanceGate.isPaused();
            boolean seeking = replaySeekRequested || replaySeekInProgress;
            if (pauseButton != null) {
                pauseButton.setEnabled(active && !seeking && !rewindPaused && !rewindRequested);
                pauseButton.setText(rewindPaused ? "PAUSED" : (paused ? "RESUME" : "PAUSE"));
            }
            if (frameAdvanceButton != null) {
                frameAdvanceButton.setEnabled(active && paused && !stateOperationPending
                        && !seeking && !rewindRequested && !rewindPaused);
            }
            updateTasButtons();
            updateReplayTimeline();
            updateRewindButtons();
        });
    }

    private void updateTasButtons() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            boolean enabled = coreStarted && running && frameAdvanceGate.isPaused()
                    && playbackCursor != null && tasTakeoverPlayer == 0
                    && !tasBranchStartRequested && !stateOperationPending
                    && !replaySavingPending && !replayRecorder.isRecording()
                    && !replaySeekRequested && !replaySeekInProgress;
            boolean idle = enabled && !timelineTracking;
            if (branchPlayerOneButton != null) branchPlayerOneButton.setEnabled(idle);
            if (branchPlayerTwoButton != null) branchPlayerTwoButton.setEnabled(idle);
            ReplayPlaybackCursor cursor = playbackCursor;
            boolean canEdit = idle && cursor != null && cursor.peekNextFrame() != null;
            if (editFrameButton != null) editFrameButton.setEnabled(canEdit);
            if (editEventsButton != null) editEventsButton.setEnabled(idle);
        });
    }

    private static final int REPLAY_EVENT_PAGE_SIZE = 32;
    private static final String[] REPLAY_BUTTON_LABELS = {
            "UP", "DOWN", "LEFT", "RIGHT", "A", "B", "C", "D", "START", "SELECT", "COIN"
    };
    private static final int[] REPLAY_BUTTON_MASKS = {
            ComboSequence.UP, ComboSequence.DOWN, ComboSequence.LEFT, ComboSequence.RIGHT,
            ComboSequence.A, ComboSequence.B, ComboSequence.C, ComboSequence.D,
            ComboSequence.START, ComboSequence.SELECT, ComboSequence.COIN
    };

    private void showReplayEventEditor() {
        ReplayRecording source = activePlaybackReplay;
        ReplayPlaybackCursor cursor = playbackCursor;
        if (!coreStarted || !running || source == null || cursor == null
                || !frameAdvanceGate.isPaused() || tasTakeoverPlayer != 0
                || replaySeekRequested || replaySeekInProgress || timelineTracking
                || replayRecorder.isRecording() || replaySavingPending
                || stateOperationPending) {
            showStatus("Pause a linear Replay before editing its event list.");
            updateTasButtons();
            return;
        }
        ArrayList<ReplayRecording.InputEvent> draft =
                new ArrayList<>(source.getEvents());
        showReplayEventListDialog(source, draft, 0);
    }

    private void showReplayEventListDialog(ReplayRecording source,
                                           ArrayList<ReplayRecording.InputEvent> draft,
                                           int requestedPage) {
        if (draft.isEmpty()) {
            showStatus("A Replay must keep its frame-zero input event.");
            return;
        }
        draft.sort((left, right) -> Long.compare(left.getFrame(), right.getFrame()));
        int pageCount = Math.max(1, (draft.size() + REPLAY_EVENT_PAGE_SIZE - 1)
                / REPLAY_EVENT_PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
        int startIndex = page * REPLAY_EVENT_PAGE_SIZE;
        int endIndex = Math.min(draft.size(), startIndex + REPLAY_EVENT_PAGE_SIZE);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(10), dp(6), dp(10), dp(4));

        TextView summary = new TextView(this);
        summary.setText(draft.size() + " input events • " + source.getFrameCount()
                + " frames • Page " + (page + 1) + " / " + pageCount
                + "\nTap an event to edit its frame or P1/P2 inputs.");
        summary.setTextColor(Color.DKGRAY);
        summary.setTextSize(13);
        summary.setPadding(dp(4), dp(4), dp(4), dp(8));
        content.addView(summary);

        Button addEventButton = makeButton("ADD EVENT");
        content.addView(addEventButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38)));

        LinearLayout findEventRow = new LinearLayout(this);
        findEventRow.setOrientation(LinearLayout.HORIZONTAL);
        findEventRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText findFrameInput = new EditText(this);
        findFrameInput.setSingleLine(true);
        findFrameInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        findFrameInput.setHint("Exact event frame");
        findFrameInput.setTextSize(13);
        findEventRow.addView(findFrameInput, new LinearLayout.LayoutParams(
                0, dp(40), 1f));
        Button findEventButton = makeButton("FIND");
        findEventButton.setTextSize(11);
        LinearLayout.LayoutParams findButtonParams = new LinearLayout.LayoutParams(
                dp(76), dp(40));
        findButtonParams.leftMargin = dp(5);
        findEventRow.addView(findEventButton, findButtonParams);
        content.addView(findEventRow);

        LinearLayout pageRow = new LinearLayout(this);
        pageRow.setOrientation(LinearLayout.HORIZONTAL);
        pageRow.setGravity(Gravity.CENTER);
        Button previousPage = makeButton("PREVIOUS");
        Button nextPage = makeButton("NEXT");
        previousPage.setEnabled(page > 0);
        nextPage.setEnabled(page + 1 < pageCount);
        pageRow.addView(previousPage, new LinearLayout.LayoutParams(0, dp(34), 1f));
        pageRow.addView(nextPage, new LinearLayout.LayoutParams(0, dp(34), 1f));
        content.addView(pageRow);

        ScrollView eventScroll = new ScrollView(this);
        eventScroll.setFillViewport(false);
        LinearLayout eventRows = new LinearLayout(this);
        eventRows.setOrientation(LinearLayout.VERTICAL);
        for (int index = startIndex; index < endIndex; index++) {
            final int eventIndex = index;
            ReplayRecording.InputEvent event = draft.get(index);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(3), dp(2), dp(3), dp(2));

            TextView eventText = new TextView(this);
            eventText.setText(formatReplayEvent(event));
            eventText.setTextColor(Color.WHITE);
            eventText.setTextSize(12);
            eventText.setPadding(dp(7), dp(8), dp(5), dp(8));
            eventText.setBackgroundColor(0xff252b35);
            eventText.setClickable(true);
            eventText.setFocusable(true);
            eventText.setOnClickListener(view -> {
                AlertDialog parent = (AlertDialog) view.getTag();
                if (parent != null) parent.dismiss();
                showReplayEventEntryDialog(source, draft, eventIndex, page);
            });
            row.addView(eventText, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Button editButton = makeButton("EDIT");
            editButton.setTextSize(11);
            editButton.setOnClickListener(view -> {
                AlertDialog parent = (AlertDialog) row.getTag();
                if (parent != null) parent.dismiss();
                showReplayEventEntryDialog(source, draft, eventIndex, page);
            });
            row.addView(editButton, new LinearLayout.LayoutParams(dp(56), dp(38)));

            Button deleteButton = makeButton("DEL");
            deleteButton.setTextSize(11);
            deleteButton.setEnabled(event.getFrame() != 0);
            deleteButton.setOnClickListener(view -> new AlertDialog.Builder(this)
                    .setTitle("Delete input event?")
                    .setMessage("Delete the input change at frame " + event.getFrame()
                            + "? The previous held inputs will remain active until the next event.")
                    .setPositiveButton("Delete", (dialog, which) -> {
                        draft.remove(eventIndex);
                        AlertDialog parent = (AlertDialog) row.getTag();
                        if (parent != null) parent.dismiss();
                        showReplayEventListDialog(source, draft, page);
                    })
                    .setNegativeButton("Cancel", null)
                    .show());
            row.addView(deleteButton, new LinearLayout.LayoutParams(dp(54), dp(38)));
            eventRows.addView(row);
        }
        eventScroll.addView(eventRows, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(310));
        scrollParams.topMargin = dp(4);
        content.addView(eventScroll, scrollParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Replay Event List")
                .setView(content)
                .setPositiveButton("Save New Replay", null)
                .setNegativeButton("Close", null)
                .create();
        for (int i = startIndex; i < endIndex; i++) {
            View row = eventRows.getChildAt(i - startIndex);
            row.setTag(dialog);
            View text = ((LinearLayout) row).getChildAt(0);
            text.setTag(dialog);
        }
        addEventButton.setOnClickListener(view -> {
            dialog.dismiss();
            showReplayEventEntryDialog(source, draft, -1, page);
        });
        findEventButton.setOnClickListener(view -> {
            long targetFrame;
            try {
                targetFrame = Long.parseLong(findFrameInput.getText().toString().trim());
            } catch (NumberFormatException exception) {
                findFrameInput.setError("Enter a valid frame number.");
                return;
            }
            int low = 0;
            int high = draft.size() - 1;
            int foundIndex = -1;
            while (low <= high) {
                int middle = low + (high - low) / 2;
                long eventFrame = draft.get(middle).getFrame();
                if (eventFrame == targetFrame) {
                    foundIndex = middle;
                    break;
                }
                if (eventFrame < targetFrame) low = middle + 1;
                else high = middle - 1;
            }
            if (foundIndex < 0) {
                findFrameInput.setError("No event exists at frame " + targetFrame + ".");
                return;
            }
            dialog.dismiss();
            showReplayEventListDialog(source, draft,
                    foundIndex / REPLAY_EVENT_PAGE_SIZE);
        });
        previousPage.setOnClickListener(view -> {
            dialog.dismiss();
            showReplayEventListDialog(source, draft, page - 1);
        });
        nextPage.setOnClickListener(view -> {
            dialog.dismiss();
            showReplayEventListDialog(source, draft, page + 1);
        });
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    try {
                        ReplayRecording edited = source.withEditedEvents(draft);
                        ReplayPlaybackCursor cursor = playbackCursor;
                        long resumeFrame = cursor == null ? 0L
                                : Math.min(cursor.getCurrentFrame(), edited.getFrameCount() - 1L);
                        dialog.dismiss();
                        saveEditedReplayAsync(edited, resumeFrame,
                                "Replay event list saved • " + edited.getEvents().size()
                                        + " events • original unchanged");
                    } catch (Exception exception) {
                        String message = exception.getMessage();
                        if (message == null || message.trim().isEmpty()) {
                            message = exception.getClass().getSimpleName();
                        }
                        summary.setText("Could not save this event list: " + message);
                    }
                }));
        dialog.show();
    }

    private void showReplayEventEntryDialog(ReplayRecording source,
                                            ArrayList<ReplayRecording.InputEvent> draft,
                                            int eventIndex,
                                            int returnPage) {
        boolean adding = eventIndex < 0;
        ReplayRecording.InputEvent original = adding ? null : draft.get(eventIndex);
        long frame;
        int p1Mask;
        int p2Mask;
        if (adding) {
            ReplayPlaybackCursor current = playbackCursor;
            long preferred = current == null ? 0L
                    : Math.min(current.getCurrentFrame(), source.getFrameCount() - 1L);
            java.util.HashSet<Long> occupied = new java.util.HashSet<>();
            for (ReplayRecording.InputEvent event : draft) occupied.add(event.getFrame());
            frame = -1L;
            for (long candidate = preferred; candidate < source.getFrameCount(); candidate++) {
                if (!occupied.contains(candidate)) { frame = candidate; break; }
            }
            if (frame < 0) {
                for (long candidate = 1; candidate < preferred; candidate++) {
                    if (!occupied.contains(candidate)) { frame = candidate; break; }
                }
            }
            if (frame < 0) {
                showStatus("No unused frame is available for another input event.");
                showReplayEventListDialog(source, draft, returnPage);
                return;
            }
            try {
                ReplayRecording preview = source.withEditedEvents(draft);
                ReplayPlaybackCursor previewCursor = new ReplayPlaybackCursor(preview);
                previewCursor.seekToFrame(frame);
                ReplayPlaybackCursor.FrameInput input = previewCursor.peekNextFrame();
                p1Mask = input == null ? 0 : input.getPlayerOne();
                p2Mask = input == null ? 0 : input.getPlayerTwo();
            } catch (Exception exception) {
                showStatus("Could not inspect the selected frame: " + exception.getMessage());
                showReplayEventListDialog(source, draft, returnPage);
                return;
            }
        } else {
            frame = original.getFrame();
            p1Mask = original.getPlayerOne();
            p2Mask = original.getPlayerTwo();
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout editor = new LinearLayout(this);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setPadding(dp(18), dp(8), dp(18), dp(6));

        TextView instructions = new TextView(this);
        instructions.setTextColor(Color.DKGRAY);
        instructions.setTextSize(13);
        instructions.setText(adding
                ? "Add a new complete P1/P2 input snapshot. The chosen frame must be unused."
                : "Change the event's frame or complete P1/P2 input snapshots. Frame zero is required and cannot be moved.");
        editor.addView(instructions);

        TextView frameLabel = new TextView(this);
        frameLabel.setText("Frame");
        frameLabel.setTextColor(Color.DKGRAY);
        frameLabel.setPadding(0, dp(8), 0, 0);
        editor.addView(frameLabel);
        EditText frameInput = new EditText(this);
        frameInput.setSingleLine(true);
        frameInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        frameInput.setText(String.valueOf(frame));
        frameInput.setSelectAllOnFocus(true);
        editor.addView(frameInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        CheckBox[] p1Checks = new CheckBox[REPLAY_BUTTON_LABELS.length];
        CheckBox[] p2Checks = new CheckBox[REPLAY_BUTTON_LABELS.length];
        addReplayEventInputChecks(editor, "PLAYER 1", p1Mask, p1Checks);
        addReplayEventInputChecks(editor, "PLAYER 2", p2Mask, p2Checks);
        scroll.addView(editor, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(adding ? "Add Replay Event" : "Edit Replay Event")
                .setView(scroll)
                .setPositiveButton(adding ? "Add Event" : "Save Event", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    long newFrame;
                    try {
                        newFrame = Long.parseLong(frameInput.getText().toString().trim());
                    } catch (NumberFormatException exception) {
                        frameInput.setError("Enter a valid frame number.");
                        return;
                    }
                    if (newFrame < 0 || newFrame >= source.getFrameCount()) {
                        frameInput.setError("Frame must be between 0 and "
                                + (source.getFrameCount() - 1L) + ".");
                        return;
                    }
                    if (original != null && original.getFrame() == 0 && newFrame != 0) {
                        frameInput.setError("The frame-zero event cannot be moved.");
                        return;
                    }
                    if (adding && newFrame == 0) {
                        frameInput.setError("Frame zero already contains the required initial event.");
                        return;
                    }
                    for (int i = 0; i < draft.size(); i++) {
                        if (i != eventIndex && draft.get(i).getFrame() == newFrame) {
                            frameInput.setError("Another event already uses this frame.");
                            return;
                        }
                    }
                    if (adding && draft.size() >= ReplayRecording.MAX_EVENTS) {
                        frameInput.setError("The Replay has reached its event limit.");
                        return;
                    }

                    int editedP1 = getReplayEventInputMask(p1Checks);
                    int editedP2 = getReplayEventInputMask(p2Checks);
                    ReplayRecording.InputEvent replacement =
                            new ReplayRecording.InputEvent(newFrame, editedP1, editedP2);
                    if (adding) draft.add(replacement);
                    else draft.set(eventIndex, replacement);
                    draft.sort((left, right) -> Long.compare(left.getFrame(), right.getFrame()));
                    dialog.dismiss();
                    showReplayEventListDialog(source, draft, returnPage);
                }));
        dialog.show();
    }

    private void addReplayEventInputChecks(LinearLayout parent,
                                          String title,
                                          int initialMask,
                                          CheckBox[] checks) {
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(Color.DKGRAY);
        heading.setTextSize(14);
        heading.setPadding(0, dp(10), 0, dp(2));
        parent.addView(heading);
        for (int i = 0; i < REPLAY_BUTTON_LABELS.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(REPLAY_BUTTON_LABELS.length, i + 2); j++) {
                CheckBox check = new CheckBox(this);
                check.setText(REPLAY_BUTTON_LABELS[j]);
                check.setTextSize(13);
                check.setChecked((initialMask & REPLAY_BUTTON_MASKS[j]) != 0);
                check.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                checks[j] = check;
                row.addView(check);
            }
            parent.addView(row);
        }
    }

    private int getReplayEventInputMask(CheckBox[] checks) {
        int mask = 0;
        for (int i = 0; i < checks.length; i++) {
            if (checks[i] != null && checks[i].isChecked()) {
                mask |= REPLAY_BUTTON_MASKS[i];
            }
        }
        return mask;
    }

    private String formatReplayEvent(ReplayRecording.InputEvent event) {
        return "Frame " + event.getFrame()
                + "\nP1: " + formatReplayInputMask(event.getPlayerOne())
                + "\nP2: " + formatReplayInputMask(event.getPlayerTwo());
    }

    private String formatReplayInputMask(int mask) {
        if (mask == 0) return "—";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < REPLAY_BUTTON_LABELS.length; i++) {
            if ((mask & REPLAY_BUTTON_MASKS[i]) == 0) continue;
            if (result.length() > 0) result.append(" + ");
            result.append(REPLAY_BUTTON_LABELS[i]);
        }
        return result.toString();
    }

    private void showInputRangeEditor() {
        ReplayRecording source = activePlaybackReplay;
        ReplayPlaybackCursor cursor = playbackCursor;
        if (!coreStarted || !running || source == null || cursor == null
                || !frameAdvanceGate.isPaused() || tasTakeoverPlayer != 0
                || replaySeekRequested || replaySeekInProgress || timelineTracking
                || replayRecorder.isRecording() || replaySavingPending) {
            showStatus("Pause a linear Replay at the frame where the edit should begin.");
            updateTasButtons();
            return;
        }
        ReplayPlaybackCursor.FrameInput frameInput = cursor.peekNextFrame();
        if (frameInput == null) {
            showStatus("The Replay has ended. Seek to an earlier frame to edit it.");
            return;
        }

        final long startFrame = cursor.getCurrentFrame();
        final long defaultEndFrame = Math.min(source.getFrameCount() - 1L,
                startFrame + 29L);
        final String[] labels = {"UP", "DOWN", "LEFT", "RIGHT", "A", "B", "C", "D",
                "START", "SELECT", "COIN"};
        final int[] masks = {ComboSequence.UP, ComboSequence.DOWN, ComboSequence.LEFT,
                ComboSequence.RIGHT, ComboSequence.A, ComboSequence.B, ComboSequence.C,
                ComboSequence.D, ComboSequence.START, ComboSequence.SELECT, ComboSequence.COIN};
        final CheckBox[] checks = new CheckBox[labels.length];

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        LinearLayout editor = new LinearLayout(this);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setPadding(dp(18), dp(8), dp(18), dp(4));

        TextView help = new TextView(this);
        help.setTextColor(Color.DKGRAY);
        help.setTextSize(14);
        help.setText("Set one player's complete input state from the starting frame "
                + startFrame + " through the inclusive end frame. The other player keeps "
                + "their original input changes. The selected player's original input "
                + "returns on the following frame. The source Replay is never modified.");
        editor.addView(help);

        TextView startLabel = new TextView(this);
        startLabel.setText("Starting frame: " + startFrame
                + " (move the Replay timeline to choose another start)");
        startLabel.setTextColor(Color.DKGRAY);
        startLabel.setTextSize(13);
        startLabel.setPadding(0, dp(10), 0, dp(3));
        editor.addView(startLabel);

        TextView endLabel = new TextView(this);
        endLabel.setText("End frame (inclusive)");
        endLabel.setTextColor(Color.DKGRAY);
        endLabel.setTextSize(13);
        editor.addView(endLabel);

        EditText endFrameInput = new EditText(this);
        endFrameInput.setSingleLine(true);
        endFrameInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        endFrameInput.setText(String.valueOf(defaultEndFrame));
        endFrameInput.setSelectAllOnFocus(true);
        endFrameInput.setHint("Last frame to modify");
        editor.addView(endFrameInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        RadioGroup playerGroup = new RadioGroup(this);
        playerGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton p1 = new RadioButton(this);
        p1.setId(7101);
        p1.setText("Player 1");
        RadioButton p2 = new RadioButton(this);
        p2.setId(7102);
        p2.setText("Player 2");
        playerGroup.addView(p1);
        playerGroup.addView(p2);
        playerGroup.check(selectedPlayer == 2 ? p2.getId() : p1.getId());
        editor.addView(playerGroup);

        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(labels.length, i + 2); j++) {
                CheckBox check = new CheckBox(this);
                check.setText(labels[j]);
                check.setTextSize(13);
                check.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                checks[j] = check;
                row.addView(check);
            }
            editor.addView(row);
        }

        Runnable loadSelectedPlayerMask = () -> {
            int selected = playerGroup.getCheckedRadioButtonId() == p2.getId() ? 2 : 1;
            int mask = selected == 1 ? frameInput.getPlayerOne() : frameInput.getPlayerTwo();
            for (int i = 0; i < checks.length; i++) {
                checks[i].setChecked((mask & masks[i]) != 0);
            }
        };
        playerGroup.setOnCheckedChangeListener((group, checkedId) -> loadSelectedPlayerMask.run());
        loadSelectedPlayerMask.run();
        scroll.addView(editor, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Edit Input Range")
                .setView(scroll)
                .setPositiveButton("Save New Replay", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    String endText = endFrameInput.getText().toString().trim();
                    long endFrame;
                    try {
                        endFrame = Long.parseLong(endText);
                    } catch (NumberFormatException exception) {
                        endFrameInput.setError("Enter a valid frame number.");
                        return;
                    }
                    if (endFrame < startFrame || endFrame >= source.getFrameCount()) {
                        endFrameInput.setError("Choose a frame from " + startFrame
                                + " to " + (source.getFrameCount() - 1L) + ".");
                        return;
                    }
                    int player = playerGroup.getCheckedRadioButtonId() == p2.getId() ? 2 : 1;
                    int replacementMask = 0;
                    for (int i = 0; i < checks.length; i++) {
                        if (checks[i].isChecked()) replacementMask |= masks[i];
                    }
                    try {
                        ReplayRecording edited = source.withInputRangeOverride(
                                startFrame, endFrame, player, replacementMask);
                        dialog.dismiss();
                        saveEditedReplayAsync(edited, startFrame, endFrame, player);
                    } catch (Exception exception) {
                        String message = exception.getMessage();
                        if (message == null || message.trim().isEmpty()) {
                            message = exception.getClass().getSimpleName();
                        }
                        help.setText("Could not prepare edited Replay: " + message);
                    }
                }));
        dialog.show();
    }

    private void saveEditedReplayAsync(ReplayRecording edited, long startFrame,
                                       long endFrame, int player) {
        selectedPlayer = player;
        saveEditedReplayAsync(edited, startFrame,
                "Edited Replay saved • frames " + startFrame + "–" + endFrame
                        + " • P" + player + " • original unchanged");
    }

    private void saveEditedReplayAsync(ReplayRecording edited, long resumeFrame,
                                       String successMessage) {
        if (edited == null || replaySavingPending) return;
        replaySavingPending = true;
        updateReplayButtons(false, true, playbackCursor != null);
        updateReplayTimeline();
        updateTasButtons();
        showStatus("Saving edited Replay without changing the original…");
        Thread worker = new Thread(() -> {
            File saved = null;
            String error = null;
            try {
                saved = new ReplayStore(getApplicationContext()).saveEdited(edited);
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final File savedFile = saved;
            final String saveError = error;
            runOnUiThread(() -> {
                replaySavingPending = false;
                if (isFinishing() || isDestroyed()) return;
                if (saveError != null) {
                    showStatus("Could not save edited Replay: " + saveError);
                    updateReplayTimeline();
                    updateTasButtons();
                    return;
                }

                lastReplay = edited;
                lastReplayFile = savedFile;
                activeReplayFile = savedFile;
                activePlaybackReplay = edited;
                ReplayPlaybackCursor editedCursor = new ReplayPlaybackCursor(edited);
                editedCursor.seekToFrame(Math.max(0L,
                        Math.min(resumeFrame, edited.getFrameCount() - 1L)));
                playbackCursor = editedCursor;
                updatePlayerSelector();
                audioFlushRequested = true;
                updateReplayButtons(false, false, true);
                updateReplayTimeline();
                updateTasButtons();
                showStatus(successMessage);
                android.widget.Toast.makeText(this, savedFile.getName(),
                        android.widget.Toast.LENGTH_LONG).show();
            });
        }, "Geolith-replay-edit-save");
        worker.start();
    }

    private void requestTasBranch(int player) {
        if (player != 1 && player != 2) return;
        if (!coreStarted || !running || playbackCursor == null) {
            showStatus("Start a Replay before creating a TAS branch.");
            return;
        }
        if (!frameAdvanceGate.isPaused()) {
            showStatus("Pause the Replay at the exact frame where the branch should begin.");
            return;
        }
        if (stateOperationPending || replaySavingPending || replayRecorder.isRecording()
                || replaySeekRequested || replaySeekInProgress
                || tasTakeoverPlayer != 0 || tasBranchStartRequested) {
            showStatus("Finish the current recording or state operation first.");
            return;
        }
        File source = activeReplayFile;
        if (source == null || !source.isFile()) {
            showStatus("The source Replay file is unavailable; reopen it from the Replay Library.");
            return;
        }
        tasBranchStartPlayer = player;
        tasBranchStartRequested = true;
        updateTasButtons();
        wakeRenderLoopForControl();
        showStatus("Preparing TAS branch for P" + player
                + " at frame " + playbackCursor.getCurrentFrame() + "…");
    }

    private void wakeRenderLoopForControl() {
        frameAdvanceGate.wakeForControl();
    }

    private boolean isRewindModeEligible() {
        return rewindFeatureEnabled && coreStarted && running
                && playbackCursor == null && activePlaybackReplay == null
                && !replayRecorder.isRecording() && !recordStartRequested
                && !recordStopRequested && !playLastRequested
                && !tasBranchStartRequested && tasTakeoverPlayer == 0
                && !stateOperationPending && !replaySavingPending;
    }

    /** Starts or clears the live rewind ring when the current mode changes. */
    private void syncRewindBufferMode() {
        if (!rewindFeatureEnabled) {
            boolean changed = rewindBuffer.isActive() || rewindPaused;
            if (rewindBuffer.isActive()) rewindBuffer.clear();
            rewindNativeFrameOffsetKnown = false;
            rewindInitializationFailed = false;
            if (rewindPaused) {
                rewindPaused = false;
                frameAdvanceGate.setPaused(false);
            }
            if (changed) updateRewindButtons();
            return;
        }
        if (!isRewindModeEligible()) {
            boolean historyWasActive = rewindBuffer.isActive();
            if (historyWasActive) {
                rewindBuffer.clear();
                rewindNativeFrameOffsetKnown = false;
            }
            rewindInitializationFailed = false;
            if (historyWasActive) updateRewindButtons();
            return;
        }
        if (!rewindBuffer.isActive() && !rewindInitializationFailed) {
            byte[] initialState = null;
            try {
                initialState = GeolithNative.serializeState();
                if (initialState == null || initialState.length == 0) {
                    throw new IOException("Geolith could not capture its initial rewind checkpoint.");
                }
                float fps = GeolithNative.getFrameRate();
                if (!(fps > 1.0f && fps < 240.0f)) fps = 59.1856f;
                rewindBuffer.start(fps, initialState);
                rewindNativeFrameOffsetKnown = false;
                showStatus("Rewind ready • rolling 5-second history is being captured");
            } catch (Exception exception) {
                rewindInitializationFailed = true;
                showStatus("Rewind is unavailable: " + exception.getMessage());
            } finally {
                if (initialState != null) java.util.Arrays.fill(initialState, (byte) 0);
            }
            updateRewindButtons();
        }
    }

    private void requestRewind() {
        if (!coreStarted || !running || !isRewindModeEligible()
                || rewindRequested || !rewindBuffer.isActive()) {
            showStatus("Rewind is available during ordinary live gameplay, not Replay or TAS.");
            return;
        }
        if (!rewindBuffer.canStepBackOneCheckpoint()) {
            showStatus("There is no earlier rewind checkpoint. Press CONTINUE to resume.");
            return;
        }
        rewindRequested = true;
        frameAdvanceGate.pauseAndCancelSteps();
        audioFlushRequested = true;
        updateFrameControlButtons();
        showStatus("Rewinding to the previous saved checkpoint…");
        wakeRenderLoopForControl();
    }

    /** Called only on the emulation thread, at a controlled frame boundary. */
    private boolean processRewindRequest() {
        if (!rewindRequested) return false;
        rewindRequested = false;
        frameAdvanceGate.pauseAndCancelSteps();

        RewindBuffer.RewindPlan plan = rewindBuffer.createPreviousCheckpointPlan();
        if (plan == null) {
            rewindPaused = true;
            showStatus("No earlier checkpoint is available. Press CONTINUE to resume.");
            updateFrameControlButtons();
            return true;
        }

        byte[] rollbackState = null;
        long oldFrame = rewindBuffer.getCurrentFrame();
        long rebuildStartNanos = System.nanoTime();
        long rebuiltFrames = 0L;
        long videoRefreshNativeFrame = -1L;
        boolean restoredPreviousPosition = false;
        try {
            rollbackState = GeolithNative.serializeState();
            if (rollbackState == null || rollbackState.length == 0) {
                throw new IOException("Geolith could not preserve the current state before rewinding.");
            }

            audioFlushRequested = true;
            byte[] checkpointState = plan.getCheckpointState();
            if (!GeolithNative.unserializeState(checkpointState)) {
                String reason = GeolithNative.getLastError();
                throw new IOException(reason == null || reason.isEmpty()
                        ? "Geolith rejected the rewind checkpoint." : reason);
            }

            for (long frame = plan.getCheckpointFrame();
                 frame < plan.getTargetFrame(); frame++) {
                rewindBuffer.readInputs(frame, rewindInputPair);
                long nativeFrame = GeolithNative.runFrame(
                        NeoGeoInputMapper.toLibretroMask(rewindInputPair[0]),
                        NeoGeoInputMapper.toLibretroMask(rewindInputPair[1]));
                if (nativeFrame < 0) {
                    throw new IOException("Geolith stopped while rebuilding the rewind target.");
                }
                lastExecutedFrameIndex = nativeFrame;
                rebuiltFrames++;

                int drained;
                do {
                    drained = GeolithNative.readAudio(rewindDiscardedAudio);
                } while (drained >= rewindDiscardedAudio.length);
            }

            /*
             * Loading a save state restores the machine registers but does not
             * ask the libretro core to emit a new video frame. Render one
             * neutral frame to refresh its video buffer, then restore the exact
             * target state before presenting that buffer. The displayed image
             * changes immediately while gameplay remains paused at the chosen
             * checkpoint.
             */
            byte[] displayState = GeolithNative.serializeState();
            if (displayState == null || displayState.length == 0) {
                throw new IOException("Geolith could not preserve the selected rewind frame for display.");
            }
            try {
                videoRefreshNativeFrame = GeolithNative.runFrame(0, 0);
                if (videoRefreshNativeFrame < 0) {
                    throw new IOException("Geolith could not refresh the restored video frame.");
                }
                // The frontend frame counter stays monotonic while the emulated
                // state moves to an earlier logical frame. Recalculate the offset.
                rewindNativeFrameOffset =
                        videoRefreshNativeFrame + 1L - plan.getTargetFrame();
                rewindNativeFrameOffsetKnown = true;
                int drained;
                do {
                    drained = GeolithNative.readAudio(rewindDiscardedAudio);
                } while (drained >= rewindDiscardedAudio.length);

                if (!GeolithNative.unserializeState(displayState)) {
                    String reason = GeolithNative.getLastError();
                    throw new IOException(reason == null || reason.isEmpty()
                            ? "Geolith could not restore the exact paused rewind state."
                            : reason);
                }
            } finally {
                java.util.Arrays.fill(displayState, (byte) 0);
            }

            rewindBuffer.setCurrentFrame(plan.getTargetFrame());
            lastExecutedFrameIndex = plan.getTargetFrame() - 1L
                    + (rewindNativeFrameOffsetKnown ? rewindNativeFrameOffset : 0L);
            inputState.releaseAll();
            touchMasks[0] = 0;
            touchMasks[1] = 0;
            rewindPaused = true;
            audioFlushRequested = true;

            double movedSeconds = (oldFrame - plan.getTargetFrame())
                    / Math.max(1.0, GeolithNative.getFrameRate());
            long elapsedMillis = (System.nanoTime() - rebuildStartNanos) / 1_000_000L;
            double memoryMb = rewindBuffer.getMemoryBytes() / (1024.0 * 1024.0);
            showStatus(String.format(Locale.US,
                    "Rewound %.1fs • paused • %d frames rebuilt in %d ms\n"
                            + "History RAM %.1f MB • snapshots avg %d ms / max %d ms",
                    movedSeconds, rebuiltFrames, elapsedMillis, memoryMb,
                    rewindBuffer.getLastCaptureMillis(), rewindBuffer.getMaxCaptureMillis()));
        } catch (Exception exception) {
            if (rollbackState != null) {
                restoredPreviousPosition = GeolithNative.unserializeState(rollbackState);
            }
            if (restoredPreviousPosition && videoRefreshNativeFrame >= 0L) {
                rewindNativeFrameOffset = videoRefreshNativeFrame + 1L - oldFrame;
                rewindNativeFrameOffsetKnown = true;
            }
            if (restoredPreviousPosition && rewindNativeFrameOffsetKnown) {
                lastExecutedFrameIndex = oldFrame - 1L + rewindNativeFrameOffset;
            }
            if (!restoredPreviousPosition && rollbackState != null) {
                rewindBuffer.clear();
                rewindInitializationFailed = true;
            }
            rewindPaused = true;
            String reason = exception.getMessage();
            if (reason == null || reason.trim().isEmpty()) {
                reason = exception.getClass().getSimpleName();
            }
            showStatus("Rewind failed: " + reason
                    + (restoredPreviousPosition ? " • previous game state restored"
                    : " • game remains paused"));
        } finally {
            if (rollbackState != null) java.util.Arrays.fill(rollbackState, (byte) 0);
            plan.release();
            audioFlushRequested = true;
            updateFrameControlButtons();
            updateRewindButtons();
        }
        return true;
    }

    private void continueFromRewind() {
        if (!rewindFeatureEnabled || !coreStarted || !running || !rewindPaused || stateOperationPending
                || rewindRequested || replaySeekRequested || replaySeekInProgress) return;
        rewindBuffer.commitBranch();
        rewindPaused = false;
        frameAdvanceGate.setPaused(false);
        audioFlushRequested = true;
        updateFrameControlButtons();
        updateRewindButtons();
        showStatus("Continued from the selected point • later history discarded");
    }

    private void updateRewindButtons() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (rewindButton != null) {
                rewindButton.setText("REWIND");
                boolean allowed = coreStarted && running && isRewindModeEligible()
                        && rewindBuffer.isActive()
                        && rewindBuffer.canStepBackOneCheckpoint()
                        && !rewindRequested;
                rewindButton.setEnabled(allowed);
            }
            if (continueButton != null) {
                continueButton.setEnabled(rewindFeatureEnabled && coreStarted && running
                        && rewindPaused && !rewindRequested && !stateOperationPending
                        && !replaySeekRequested && !replaySeekInProgress);
            }
        });
    }

    private void captureRewindCheckpointIfNeeded(int logicalPlayerOne,
                                                 int logicalPlayerTwo,
                                                 long nativeFrame) {
        if (!rewindBuffer.isActive()) return;
        if (!rewindNativeFrameOffsetKnown) {
            rewindNativeFrameOffset = nativeFrame - rewindBuffer.getCurrentFrame();
            rewindNativeFrameOffsetKnown = true;
        }
        boolean due = rewindBuffer.recordFrame(logicalPlayerOne, logicalPlayerTwo);
        if (!due) return;

        byte[] checkpoint = null;
        long captureStart = System.nanoTime();
        try {
            checkpoint = GeolithNative.serializeState();
            long captureNanos = System.nanoTime() - captureStart;
            if (checkpoint == null || checkpoint.length == 0) {
                throw new IOException("Geolith returned an empty rewind checkpoint.");
            }
            rewindBuffer.addCheckpoint(checkpoint, captureNanos);
            updateRewindButtons();
        } catch (Exception exception) {
            rewindBuffer.clear();
            rewindNativeFrameOffsetKnown = false;
            rewindInitializationFailed = true;
            rewindPaused = false;
            showStatus("Rewind disabled after a checkpoint error: " + exception.getMessage());
            updateRewindButtons();
        } finally {
            if (checkpoint != null) java.util.Arrays.fill(checkpoint, (byte) 0);
        }
    }

    private void finishReplayRecording() {
        recordStopRequested = false;
        boolean wasBranch = tasTakeoverPlayer != 0;
        if (replayRecorder.getFrameCount() < 1) {
            replayRecorder.cancel();
            if (wasBranch) tasTakeoverPlayer = 0;
            updateReplayButtons(false, false, playbackCursor != null);
            updateTasButtons();
            showStatus("Replay cancelled • no emulated frames were recorded.");
            return;
        }
        try {
            ReplayRecording completed = replayRecorder.finish();
            if (wasBranch) {
                tasTakeoverPlayer = 0;
                showStatus("TAS branch captured • saving independent Replay…");
            }
            saveReplayAsync(completed);
            updateTasButtons();
        } catch (Exception exception) {
            replayRecorder.cancel();
            if (wasBranch) tasTakeoverPlayer = 0;
            showStatus("Could not finish Replay: " + exception.getMessage());
            updateReplayButtons(false, false, playbackCursor != null);
            updateTasButtons();
        }
    }

    private void processTasBranchStart() {
        tasBranchStartRequested = false;
        int player = tasBranchStartPlayer;
        tasBranchStartPlayer = 0;
        try {
            ReplayPlaybackCursor cursor = playbackCursor;
            if (cursor == null || !frameAdvanceGate.isPaused()) {
                throw new IOException("The Replay must remain paused at a frame boundary.");
            }
            ReplayPlaybackCursor.FrameInput nextInput = cursor.peekNextFrame();
            if (nextInput == null) {
                throw new IOException("The source Replay has already reached its final frame.");
            }
            File source = activeReplayFile;
            if (source == null || !source.isFile()) {
                throw new IOException("The original Replay file could not be found.");
            }

            byte[] state = GeolithNative.serializeState();
            if (state == null || state.length == 0) {
                throw new IOException("Geolith could not capture the branch starting state.");
            }
            try {
                ReplayRecording.BranchInfo branchInfo = new ReplayRecording.BranchInfo(
                        ReplayCodec.sha256File(source), cursor.getCurrentFrame());
                replayRecorder.startBranch(replayMetadata, state, branchInfo);
            } finally {
                java.util.Arrays.fill(state, (byte) 0);
            }

            inputState.releaseAll();
            touchMasks[0] = 0;
            touchMasks[1] = 0;
            selectedPlayer = player;
            tasTakeoverPlayer = player;
            updatePlayerSelector();
            updateReplayButtons(true, false, true);
            updateTasButtons();
            showStatus("TAS BRANCH P" + player + " • source frame "
                    + cursor.getCurrentFrame() + " • paused; resume or STEP 1F to continue");
        } catch (Exception exception) {
            tasTakeoverPlayer = 0;
            updateReplayButtons(false, false, playbackCursor != null);
            updateTasButtons();
            showStatus("Could not create TAS branch: " + exception.getMessage());
        }
    }

    private void processReplayRequests() {
        if (recordStopRequested && replayRecorder.isRecording()) {
            finishReplayRecording();
        }

        if (tasBranchStartRequested) {
            processTasBranchStart();
        }

        if (recordStartRequested) {
            recordStartRequested = false;
            try {
                byte[] startState = GeolithNative.serializeState();
                if (startState == null || startState.length == 0) {
                    throw new IOException("Geolith could not capture the Replay start state.");
                }
                replayRecorder.start(replayMetadata, startState);
                java.util.Arrays.fill(startState, (byte) 0);
                recordStopRequested = false;
                updateReplayButtons(true, false, false);
                showStatus("REC • recording both players at native frame boundaries");
            } catch (Exception exception) {
                showStatus("Could not start Replay: " + exception.getMessage());
                updateReplayButtons(false, false, false);
            }
        }

        if (playLastRequested) {
            playLastRequested = false;
            ReplayRecording replay = lastReplay;
            try {
                if (replay == null) throw new IOException("No saved Replay is available.");
                activeReplayFile = lastReplayFile;
                armLoadedReplay(replay);
            } catch (Exception exception) {
                playbackCursor = null;
                activePlaybackReplay = null;
                showStatus("Could not play Replay: " + exception.getMessage());
                updateReplayButtons(false, false, false);
            }
        }

        if (replaySeekRequested) {
            processReplaySeekRequest();
        }
    }

    private void showSaveStateSlotPicker(boolean save) {
        final String[] labels = new String[SaveStateStore.SLOT_COUNT];
        boolean[] available = new boolean[SaveStateStore.SLOT_COUNT];
        try {
            SaveStateStore store = new SaveStateStore(getApplicationContext());
            for (int i = 0; i < labels.length; i++) {
                int slot = i + 1;
                available[i] = store.exists(slot);
                labels[i] = "Slot " + slot + (available[i] ? " • Saved" : " • Empty");
            }
        } catch (Exception exception) {
            showStatus("Save-state library unavailable: " + exception.getMessage());
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(save ? "Save State" : "Load State")
                .setItems(labels, (dialog, which) -> {
                    int slot = which + 1;
                    if (save) {
                        if (available[which]) {
                            new AlertDialog.Builder(this)
                                    .setTitle("Overwrite Slot " + slot + "?")
                                    .setMessage("The existing save state in this slot will be replaced.")
                                    .setPositiveButton("Overwrite", (confirm, choice) ->
                                            requestSaveState(slot))
                                    .setNegativeButton("Cancel", null)
                                    .show();
                        } else {
                            requestSaveState(slot);
                        }
                    } else if (available[which]) {
                        requestLoadState(slot);
                    } else {
                        android.widget.Toast.makeText(this, "Slot " + slot + " is empty.",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestSaveState(int slot) {
        if (!coreStarted || !running || replayMetadata == null) {
            showStatus("Wait until the game is running before saving a state.");
            return;
        }
        if (stateOperationPending || playbackCursor != null || replayRecorder.isRecording()
                || recordStartRequested || playLastRequested || rewindRequested) {
            showStatus("Finish the current Replay or rewind operation before using save states.");
            return;
        }
        stateOperationPending = true;
        stateSaveSlot = slot;
        stateSaveRequested = true;
        updateFrameControlButtons();
        wakeRenderLoopForControl();
        showStatus("Capturing save state for Slot " + slot + "…");
    }

    private void requestLoadState(int slot) {
        if (!coreStarted || !running || replayMetadata == null) {
            showStatus("Wait until the game is running before loading a state.");
            return;
        }
        if (stateOperationPending || playbackCursor != null || replayRecorder.isRecording()
                || recordStartRequested || playLastRequested || rewindRequested) {
            showStatus("Finish the current Replay or rewind operation before using save states.");
            return;
        }

        stateOperationPending = true;
        updateFrameControlButtons();
        showStatus("Checking save state in Slot " + slot + "…");
        Thread worker = new Thread(() -> {
            SaveStateFile state = null;
            String error = null;
            try {
                state = new SaveStateStore(getApplicationContext()).load(slot);
                if (!state.matches(replayMetadata)) {
                    throw new IOException("Slot " + slot
                            + " belongs to a different ROM, BIOS, region or Geolith core version.");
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
                if (!running || isFinishing() || isDestroyed()) {
                    stateOperationPending = false;
                    updateFrameControlButtons();
                    return;
                }
                if (loadError != null) {
                    stateOperationPending = false;
                    updateFrameControlButtons();
                    showStatus("Could not load Slot " + slot + ": " + loadError);
                    return;
                }
                pendingStateLoad = loadedState;
                wakeRenderLoopForControl();
                showStatus("Restoring Slot " + slot + " at the next frame boundary…");
            });
        }, "Geolith-state-load");
        worker.start();
    }

    private void saveStateAsync(int slot, SaveStateFile state) {
        showStatus("Writing Slot " + slot + "…");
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
                updateFrameControlButtons();
                if (isFinishing() || isDestroyed()) return;
                if (saveError == null) {
                    showStatus("Saved state • Slot " + slot);
                    android.widget.Toast.makeText(this, "Saved state to Slot " + slot + ".",
                            android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    showStatus("Could not save Slot " + slot + ": " + saveError);
                }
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
                    throw new IOException("Geolith could not capture the current machine state.");
                }
                SaveStateFile state = new SaveStateFile(
                        replayMetadata, System.currentTimeMillis(), payload);
                java.util.Arrays.fill(payload, (byte) 0);
                saveStateAsync(slot, state);
            } catch (Exception exception) {
                stateOperationPending = false;
                updateFrameControlButtons();
                showStatus("Could not capture Slot " + slot + ": " + exception.getMessage());
            }
        }

        SaveStateFile state = pendingStateLoad;
        if (state != null) {
            pendingStateLoad = null;
            try {
                byte[] payload = state.getPayload();
                boolean loaded = GeolithNative.unserializeState(payload);
                java.util.Arrays.fill(payload, (byte) 0);
                if (!loaded) {
                    String reason = GeolithNative.getLastError();
                    throw new IOException(reason == null || reason.isEmpty()
                            ? "Geolith rejected the save state." : reason);
                }
                inputState.releaseAll();
                touchMasks[0] = 0;
                touchMasks[1] = 0;
                rewindBuffer.clear();
                rewindPaused = false;
                rewindNativeFrameOffsetKnown = false;
                rewindInitializationFailed = false;
                audioFlushRequested = true;
                stateOperationPending = false;
                updateFrameControlButtons();
                showStatus("Save state restored • " + state.getMetadata().getGameId().toUpperCase(Locale.ROOT));
            } catch (Exception exception) {
                stateOperationPending = false;
                updateFrameControlButtons();
                showStatus("Could not restore save state: " + exception.getMessage());
            }
        }
    }

    private void requestRecordStart() {
        if (!coreStarted || !running || replayMetadata == null) {
            showStatus("Wait until the game is ready before recording.");
            return;
        }
        if (stateOperationPending || playbackCursor != null
                || replayRecorder.isRecording() || recordStartRequested
                || rewindRequested || rewindPaused) {
            showStatus("Press CONTINUE and finish the current operation before recording.");
            return;
        }
        recordStartRequested = true;
        wakeRenderLoopForControl();
        replayRecordButton.setEnabled(false);
        replayStopButton.setEnabled(true);
        showStatus("Preparing Replay start state…");
    }

    private void requestRecordStop() {
        if (recordStartRequested && !replayRecorder.isRecording()) {
            recordStartRequested = false;
            recordStopRequested = false;
            updateReplayButtons(false, false, false);
            showStatus("Replay start cancelled before the first frame.");
            wakeRenderLoopForControl();
            return;
        }
        if (!replayRecorder.isRecording()) return;
        recordStopRequested = true;
        wakeRenderLoopForControl();
        replayStopButton.setEnabled(false);
        showStatus("Finishing Replay at the next frame boundary…");
    }

    private void requestPlayLast() {
        if (rewindRequested || rewindPaused) {
            showStatus("Press CONTINUE before starting Replay playback.");
            return;
        }
        if (stateOperationPending) {
            showStatus("Finish the save-state operation before starting Replay playback.");
            return;
        }
        ReplayRecording replay = lastReplay;
        if (replay == null) {
            showStatus("No saved Replay is available in this session yet.");
            return;
        }
        if (replayRecorder.isRecording() || recordStartRequested
                || playbackCursor != null || playLastRequested) {
            showStatus("Stop the current Replay before starting another playback.");
            return;
        }
        playLastRequested = true;
        wakeRenderLoopForControl();
        replayPlayButton.setEnabled(false);
        showStatus("Restoring the Replay start state…");
    }

    private void updateReplayButtons(boolean recording, boolean saving, boolean playing) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (replayRecordButton != null) replayRecordButton.setEnabled(!recording && !saving && !playing);
            if (replayStopButton != null) replayStopButton.setEnabled(recording);
            if (replayPlayButton != null) replayPlayButton.setEnabled(
                    lastReplay != null && !recording && !saving && !playing);
            updateReplayTimeline();
        });
    }

    private void saveReplayAsync(ReplayRecording replay) {
        replaySavingPending = true;
        updateReplayButtons(false, true, playbackCursor != null);
        showStatus("Saving compact .ngreplay file…");
        Thread worker = new Thread(() -> {
            File savedFile = null;
            String error = null;
            try {
                savedFile = new ReplayStore(getApplicationContext()).save(replay);
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final File resultFile = savedFile;
            final String saveError = error;
            runOnUiThread(() -> {
                replaySavingPending = false;
                if (saveError == null) {
                    lastReplay = replay;
                    lastReplayFile = resultFile;
                    showStatus("Replay saved • " + resultFile.getName());
                    updateReplayButtons(false, false, playbackCursor != null);
                    android.widget.Toast.makeText(this,
                            "Saved Replay: " + resultFile.getName(),
                            android.widget.Toast.LENGTH_LONG).show();
                } else {
                    showStatus("Could not save Replay: " + saveError);
                    updateReplayButtons(false, false, playbackCursor != null);
                }
                updateTasButtons();
            });
        }, "Geolith-replay-save");
        worker.start();
    }

    private ReplayRecording.Metadata createReplayMetadata() throws IOException {
        File rom = new File(neoPath);
        String fileName = rom.getName();
        String baseName = fileName.toLowerCase(Locale.ROOT).endsWith(".neo")
                ? fileName.substring(0, fileName.length() - 4) : fileName;
        String gameId = baseName.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_")
                .replaceAll("^_+|_+$", "");
        if (gameId.isEmpty()) gameId = "neogeo";
        if (gameId.length() > 64) gameId = gameId.substring(0, 64);
        double fps = GeolithNative.getFrameRate();
        return new ReplayRecording.Metadata(
                gameId, fileName, ReplayCodec.sha256File(rom),
                sha256SelectedBiosContents(),
                GeolithNative.getGeolithVersion(), systemType, region, fps);
    }

    private void validateReplayForCurrentGame(ReplayRecording replay) throws IOException {
        ReplayRecording.Metadata metadata = replay.getMetadata();
        if (!metadata.getRomSha256().equalsIgnoreCase(ReplayCodec.sha256File(new File(neoPath)))) {
            throw new IOException("This Replay belongs to a different .NEO image.");
        }
        if (!metadata.getSystemType().equalsIgnoreCase(systemType)
                || !metadata.getRegion().equalsIgnoreCase(region)) {
            throw new IOException("Replay BIOS mode or region does not match the selected game session.");
        }
        if (!metadata.getBiosSha256().equalsIgnoreCase(
                sha256SelectedBiosContents())) {
            throw new IOException("Replay was recorded with different BIOS contents.");
        }
        String coreVersion = GeolithNative.getGeolithVersion();
        if (!metadata.getCoreVersion().equals(coreVersion)) {
            throw new IOException("Replay was recorded with Geolith core " + metadata.getCoreVersion()
                    + "; this build uses " + coreVersion + ".");
        }
        if (Math.abs(metadata.getFrameRateHz() - GeolithNative.getFrameRate()) > 0.05) {
            throw new IOException("Replay frame rate does not match this Geolith session.");
        }
    }

    private void armLoadedReplay(ReplayRecording replay) throws IOException {
        rewindBuffer.clear();
        rewindPaused = false;
        rewindNativeFrameOffsetKnown = false;
        rewindInitializationFailed = false;
        validateReplayForCurrentGame(replay);
        if (!GeolithNative.unserializeState(replay.getInitialState())) {
            String reason = GeolithNative.getLastError();
            throw new IOException(reason == null || reason.isEmpty()
                    ? "Geolith could not restore the Replay start state." : reason);
        }
        audioFlushRequested = true;
        lastReplay = replay;
        activePlaybackReplay = replay;
        playbackCursor = new ReplayPlaybackCursor(replay);
        if (activeReplayFile == null && lastReplayFile != null) {
            activeReplayFile = lastReplayFile;
        }
        inputState.releaseAll();
        touchMasks[0] = 0;
        touchMasks[1] = 0;
        updateReplayButtons(false, false, true);
        updateTasButtons();
        showStatus("Replay playing • " + replay.getMetadata().getGameId().toUpperCase(Locale.ROOT));
    }

    private Button inputButton(String label, int inputId, int widthDp) {
        Button button = makeButton(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                dp(widthDp), dp(42));
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        button.setLayoutParams(params);
        final int[] pressedPlayer = {0};
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pressedPlayer[0] = selectedPlayer;
                setInput(pressedPlayer[0], inputId, true);
                return true;
            }
            if (action == MotionEvent.ACTION_UP ||
                    action == MotionEvent.ACTION_CANCEL) {
                if (pressedPlayer[0] != 0) {
                    setInput(pressedPlayer[0], inputId, false);
                    pressedPlayer[0] = 0;
                }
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

    private synchronized void setInput(int player, int buttonMask, boolean down) {
        if (player != 1 && player != 2) return;
        if (playbackCursor != null
                && (tasTakeoverPlayer == 0 || tasTakeoverPlayer != player)) return;
        int index = player - 1;
        if (down) touchMasks[index] |= buttonMask;
        else touchMasks[index] &= ~buttonMask;
        inputState.setButtons(player, NeoGeoInputState.Source.TOUCH, touchMasks[index]);
    }

    private synchronized void selectPlayer(int player) {
        if (player != 1 && player != 2) return;
        if (selectedPlayer == player || playbackCursor != null) return;
        inputState.releaseSource(NeoGeoInputState.Source.TOUCH);
        touchMasks[0] = 0;
        touchMasks[1] = 0;
        selectedPlayer = player;
        updatePlayerSelector();
    }

    private void updatePlayerSelector() {
        runOnUiThread(() -> {
            if (playerOneButton == null || playerTwoButton == null) return;
            int active = 0xff286c56;
            int inactive = 0xff30343b;
            playerOneButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    selectedPlayer == 1 ? active : inactive));
            playerTwoButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    selectedPlayer == 2 ? active : inactive));
        });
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
                openBiosDocumentForCore();
                int biosFd = biosDescriptor != null ? biosDescriptor.getFd() : -1;
                loaded = GeolithNative.startGame(
                        neoPath, systemDirectory, saveDirectory, systemType, region, biosFd);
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

            try {
                replayMetadata = createReplayMetadata();
                if (replayPath != null && !replayPath.isEmpty()) {
                    activeReplayFile = new File(replayPath);
                    lastReplayFile = activeReplayFile;
                    ReplayRecording replay = ReplayCodec.read(activeReplayFile);
                    armLoadedReplay(replay);
                } else {
                    lastReplay = null;
                    lastReplayFile = null;
                    activeReplayFile = null;
                    playbackCursor = null;
                    updateReplayButtons(false, false, false);
                    updateTasButtons();
                }
            } catch (Exception exception) {
                GeolithNative.stopGame();
                releaseBiosDocument();
                showStatus("Replay could not start: " + exception.getMessage());
                loaderThread = null;
                return;
            }

            if (!surfaceAvailable || isFinishing() || isDestroyed()) {
                GeolithNative.stopGame();
                releaseBiosDocument();
                loaderThread = null;
                return;
            }
            frameAdvanceGate.reset();
            rewindBuffer.clear();
            rewindRequested = false;
            rewindPaused = false;
            rewindNativeFrameOffsetKnown = false;
            rewindInitializationFailed = false;
            lastExecutedFrameIndex = -1;
            coreStarted = true;
            running = true;
            updateFrameControlButtons();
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
            FrameAdvanceGate.Permission permission;
            try {
                permission = frameAdvanceGate.awaitPermission();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
            if (permission == FrameAdvanceGate.Permission.STOP || !running) break;

            processStateRequests();
            processReplayRequests();
            syncRewindBufferMode();
            boolean rewindHandled = processRewindRequest();
            if (rewindHandled) {
                drawFrame();
                continue;
            }

            // Control-only wakeups service save/load/Replay/rewind requests
            // without advancing the emulated machine.
            if (permission == FrameAdvanceGate.Permission.CONTROL_ONLY) {
                drawFrame();
                continue;
            }

            long frameStart = System.nanoTime();
            int logicalPlayerOne;
            int logicalPlayerTwo;
            ReplayPlaybackCursor cursor = playbackCursor;
            if (cursor != null) {
                ReplayPlaybackCursor.FrameInput replayInput = cursor.nextFrame();
                if (replayInput == null) {
                    playbackCursor = null;
                    activePlaybackReplay = null;
                    inputState.releaseAll();
                    touchMasks[0] = 0;
                    touchMasks[1] = 0;
                    showStatus("Replay finished • live controls are available");
                    updateReplayButtons(false, false, false);
                    // Do not execute an unrecorded neutral frame after the Replay.
                    continue;
                } else {
                    logicalPlayerOne = replayInput.getPlayerOne();
                    logicalPlayerTwo = replayInput.getPlayerTwo();
                    if (tasTakeoverPlayer == 1) {
                        logicalPlayerOne = inputState.getButtons(1);
                    } else if (tasTakeoverPlayer == 2) {
                        logicalPlayerTwo = inputState.getButtons(2);
                    }
                }
            } else {
                logicalPlayerOne = inputState.getButtons(1);
                logicalPlayerTwo = inputState.getButtons(2);
            }

            int playerOneMask = NeoGeoInputMapper.toLibretroMask(logicalPlayerOne);
            int playerTwoMask = NeoGeoInputMapper.toLibretroMask(logicalPlayerTwo);
            long nativeFrame = GeolithNative.runFrame(playerOneMask, playerTwoMask);
            if (nativeFrame < 0) {
                showStatus("Geolith stopped accepting emulated frames.");
                running = false;
                break;
            }
            lastExecutedFrameIndex = nativeFrame;
            captureRewindCheckpointIfNeeded(logicalPlayerOne, logicalPlayerTwo, nativeFrame);
            if (frameAdvanceGate.isPaused()) {
                showStatus("Paused • Frame " + (nativeFrame + 1));
            }
            if (replayRecorder.isRecording()) {
                try {
                    replayRecorder.recordFrame(logicalPlayerOne, logicalPlayerTwo);
                    long recordedFrames = replayRecorder.getFrameCount();
                    if (recordedFrames % 300 == 0) {
                        showStatus("REC • " + recordedFrames + " frames • "
                                + String.format(Locale.US, "%.1f s",
                                recordedFrames / replayMetadata.getFrameRateHz()));
                    }
                } catch (RuntimeException exception) {
                    recordStopRequested = true;
                    showStatus("Replay recording stopped: " + exception.getMessage());
                }
            }
            if (recordStopRequested && replayRecorder.isRecording()) {
                finishReplayRecording();
            }
            if (cursor != null && cursor.getCurrentFrame() >= cursor.getTotalFrames()) {
                playbackCursor = null;
                activePlaybackReplay = null;
                if (tasTakeoverPlayer == 0) {
                    inputState.releaseAll();
                    touchMasks[0] = 0;
                    touchMasks[1] = 0;
                    showStatus(frameAdvanceGate.isPaused()
                            ? "Replay finished • paused at frame " + cursor.getTotalFrames()
                            : "Replay finished • live controls are available");
                } else {
                    showStatus("Source Replay finished • TAS branch continues with live controls");
                }
                updateReplayButtons(replayRecorder.isRecording(), false, false);
                updateTasButtons();
            }
            ReplayPlaybackCursor timelineCursor = playbackCursor;
            if (timelineCursor != null && (frameAdvanceGate.isPaused()
                    || timelineCursor.getCurrentFrame() % 6L == 0L)) {
                updateReplayTimeline();
            }
            long emulationNanos = System.nanoTime() - frameStart;
            averageEmulationNanos = averageEmulationNanos == 0
                    ? emulationNanos
                    : (averageEmulationNanos * 7 + emulationNanos) / 8;

            boolean renderThisFrame = frameAdvanceGate.isPaused()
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
            boolean audioPaused = false;
            while (running) {
                boolean paused = frameAdvanceGate.isPaused();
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
        running = false;
        frameAdvanceGate.stop();
        rewindBuffer.clear();
        rewindRequested = false;
        rewindPaused = false;
        rewindNativeFrameOffsetKnown = false;
        rewindInitializationFailed = false;
        Thread loader = loaderThread;
        Thread renderer = renderThread;
        Thread audio = audioThread;
        join(loader);
        join(renderer);
        join(audio);
        loaderThread = null;
        renderThread = null;
        audioThread = null;

        if (replayRecorder.isRecording()) {
            try {
                ReplayRecording completed = replayRecorder.finish();
                saveReplayAsync(completed);
            } catch (Exception exception) {
                replayRecorder.cancel();
            }
        }
        recordStartRequested = false;
        recordStopRequested = false;
        playLastRequested = false;
        tasBranchStartRequested = false;
        tasBranchStartPlayer = 0;
        tasTakeoverPlayer = 0;
        stateSaveRequested = false;
        pendingStateLoad = null;
        stateOperationPending = false;
        playbackCursor = null;
        activePlaybackReplay = null;
        replaySeekRequested = false;
        replaySeekInProgress = false;
        if (pauseButton != null) {
            pauseButton.setText("PAUSE");
            pauseButton.setEnabled(false);
        }
        if (frameAdvanceButton != null) frameAdvanceButton.setEnabled(false);
        if (branchPlayerOneButton != null) branchPlayerOneButton.setEnabled(false);
        if (branchPlayerTwoButton != null) branchPlayerTwoButton.setEnabled(false);
        if (coreStarted) {
            GeolithNative.stopGame();
            coreStarted = false;
        }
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
