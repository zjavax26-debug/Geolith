package com.geolith.app;

import android.app.Activity;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.text.Editable;
import android.text.TextWatcher;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.util.Log;
import android.util.LruCache;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.geolith.app.emu.GeolithNative;
import com.geolith.app.emu.GeolithActivity;
import com.geolith.app.replay.ReplayCodec;
import com.geolith.app.replay.ReplayRecording;
import com.geolith.app.replay.ReplayStore;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity {
    private static boolean appProcessSessionStarted;
    private static final int REQUEST_EXPORT_NEO = 1005;
    private static final int REQUEST_IMPORT_REPLAY = 1006;
    private static final int REQUEST_EXPORT_REPLAY = 1007;
    private static final int REQUEST_SELECT_ROM_FOLDER = 1008;
    private static final int REQUEST_SELECT_NEO_PREVIEWS = 1009;
    private static final int REQUEST_SELECT_NEO_BACKGROUND = 1010;

    private static final String PREF_MAIN_UI_THEME = "main_ui_theme";
    private static final String PREF_NEO_PREVIEWS_URI = "neoragex_previews_uri";
    private static final String PREF_NEO_BACKGROUND_URI = "neoragex_background_uri";
    private static final String PREF_UI_SKIN = "ui_skin";
    private static final String PREF_THEME_MODE = "theme_mode";
    private static final String PREF_NEOLITH_INTRO_BORDER_MS = "neolith_intro_border_ms";
    private static final String PREF_NEOLITH_INTRO_DELAY_MS = "neolith_intro_content_delay_ms";
    private static final String PREF_NEOLITH_INTRO_FADE_MS = "neolith_intro_content_fade_ms";
    private static final int MIN_NEOLITH_BORDER_MS = 500;
    private static final int MAX_NEOLITH_BORDER_MS = 6000;
    private static final int MIN_NEOLITH_DELAY_MS = 0;
    private static final int MAX_NEOLITH_DELAY_MS = 3000;
    private static final int MIN_NEOLITH_FADE_MS = 0;
    private static final int MAX_NEOLITH_FADE_MS = 1000;
    private static final int MAX_NEOLITH_LOG_LINES = 120;
    /** Highlight yellow measured on the NeoRAGEx PC interface. */
    private static final int NEO_YELLOW = Color.rgb(241, 250, 21);
    private static final int NEO_DISABLED = Color.rgb(112, 113, 128);
    private static final int MAX_PREVIEW_ARCHIVE_FILES = 10000;
    private static final int MAX_PREVIEW_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final long MAX_PREVIEW_CACHE_BYTES = 256L * 1024L * 1024L;

    private int backgroundColor;
    private int cardColor;
    private int primaryText;
    private int secondaryText;
    private int accentColor;
    private int borderColor;
    private String selectedMainTheme = "default";
    private String selectedSkin = "classic";
    private String selectedThemeMode = "auto";
    private String selectedSystemMode = "mvs";
    private AlertDialog neoRagexConfigDialog;
    private TextView neoPreviewsStatus;
    private TextView neoBackgroundStatus;

    private FrameLayout neoRoot;
    private NeoLithBackgroundView neoBackgroundImage;
    private NeoRagexScrollBar neoRagexScrollBar;
    private ImageView neoPreviewImage;
    private TextView neoPreviewPlaceholder;
    private TextView neoFooter;
    private TextView neoGameListHeading;
    private LinearLayout neoEventsList;
    private ScrollView neoEventsScroll;
    private LinearLayout neoGamesPage;
    private LinearLayout neoGameListWindow;
    private LinearLayout neoPreviewWindow;
    private Bitmap neoLithBarritaBitmap;
    // Per-side variants keep the 23-pixel axis perpendicular to the frame,
    // always pointing from the outside edge toward the window interior.
    private Bitmap neoLithBarritaTopBitmap;
    private Bitmap neoLithBarritaBottomBitmap;
    private Bitmap neoLithBarritaLeftBitmap;
    private Bitmap neoLithBarritaRightBitmap;
    private View neoIntroOverlay;
    private ValueAnimator neoIntroAnimator;
    private NeoRagexPager neoPager;
    private NeoLithSounds neoSounds;
    private Bitmap neoBackgroundBitmap;
    private String neoBackgroundLoadedUri;
    private String neoBackgroundRequestedUri;
    private boolean neoBackgroundLoadInProgress;
    private final NeoLithMenu neoMenu = new NeoLithMenu();
    private TextView neoMenuTitle;
    private LinearLayout neoMenuItems;
    private int neoIntroRetries;
    private long neoIntroBorderMs = NeoLithIntro.BORDER_MS;
    private long neoIntroContentDelayMs = NeoLithIntro.CONTENT_DELAY_MS;
    private long neoIntroContentFadeMs = NeoLithIntro.CONTENT_FADE_MS;
    private String neoCatalogAnnounced = "";
    private GameCatalogEntry neoSelectedGame;
    private TextView neoSelectedRomLabel;
    private boolean neoSelectedRomAvailable;
    private long neoPreviewRequestId;
    private final LruCache<String, Bitmap> neoPreviewCache =
            new LruCache<String, Bitmap>(6 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null || value.isRecycled() ? 0 : value.getByteCount();
                }
            };
    private long neoBackgroundRequestId;
    private final ArrayList<String> neoLogMessages = new ArrayList<>();
    private volatile boolean neoLogCaptureActive;
    private java.lang.Process neoLogcatProcess;
    private Thread neoLogcatThread;
    private final Set<String> previewCachePreparing =
            Collections.synchronizedSet(new HashSet<>());

    private LinearLayout romList;
    private ScrollView romListScroll;
    private TextView libraryStatus;
    private EditText romSearch;
    private TextView folderStatus;
    private Button arcadeModeButton;
    private Button consoleModeButton;
    private Button replaysButton;
    private Button themeButton;
    private AlertDialog replayDialog;
    private boolean folderPickerInProgress;
    private final Object romFolderLock = new Object();
    private List<RomEntry> currentRomEntries = new ArrayList<>();
    private List<GameCatalogEntry> gameCatalog = new ArrayList<>();
    private final Set<String> convertingRomSetIds =
            Collections.synchronizedSet(new HashSet<>());
    private File pendingNeoExportFile;

    private LinearLayout replayList;
    private TextView replayLibraryStatus;
    private File pendingReplayExportFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean firstActivityInProcess = !appProcessSessionStarted;
        appProcessSessionStarted = true;

        loadAppearancePreferences();
        boolean neoRagexActive = "neoragex".equals(selectedMainTheme);
        setTheme(neoRagexActive || isDarkTheme()
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        if (neoRagexActive) {
            applyNeoRagexColors();
            // Allow NeoLith to draw into the physical display cutout area.
            // The default mode may leave a black strip around the camera cutout
            // on Android versions before the enforced edge-to-edge behaviour.
            WindowManager.LayoutParams windowParams = getWindow().getAttributes();
            windowParams.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(windowParams);

            // NeoLith applies immersive flags after setContentView(), once
            // its root view has been attached to the Window decor.
        } else {
            applyAppearanceColors();
        }
        if (neoRagexActive) {
            buildNeoRagexUi(firstActivityInProcess);
            refreshRomLibrary();
            return;
        }

        // The home screen itself never scrolls. Only the game list has a
        // ScrollView, while the controls remain fixed at the bottom.
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(backgroundColor);
        content.setPadding(dp(20), dp(10), dp(20), dp(10));
        content.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("GEOLITH");
        title.setTextColor(primaryText);
        title.setTextSize(30);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        Button menuButton = createButton("⋮", false);
        menuButton.setTextSize(25);
        menuButton.setMinWidth(dp(48));
        menuButton.setPadding(dp(6), 0, dp(6), dp(4));
        menuButton.setContentDescription("More options");
        menuButton.setOnClickListener(view -> showMainMenu(menuButton));
        header.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(46)));
        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        romSearch = new EditText(this);
        romSearch.setSingleLine(true);
        romSearch.setHint("Buscar juego...");
        romSearch.setTextColor(primaryText);
        romSearch.setHintTextColor(secondaryText);
        romSearch.setTextSize(17);
        romSearch.setPadding(dp(16), dp(7), dp(14), dp(7));
        romSearch.setCompoundDrawablesRelativeWithIntrinsicBounds(
                android.R.drawable.ic_menu_search, 0, 0, 0);
        romSearch.setCompoundDrawablePadding(dp(10));
        romSearch.setBackground(roundedBackground(cardColor, borderColor, 22, 1));
        romSearch.setCompoundDrawableTintList(
                android.content.res.ColorStateList.valueOf(secondaryText));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        searchParams.topMargin = dp(10);
        searchParams.bottomMargin = dp(10);
        content.addView(romSearch, searchParams);
        romSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start,
                                                    int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start,
                                                int before, int count) {
                renderRomCatalog();
            }
            @Override public void afterTextChanged(Editable text) { }
        });

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        arcadeModeButton = createButton("ARCADE", true);
        consoleModeButton = createButton("CONSOLE", false);
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        modeParams.setMargins(0, 0, dp(6), 0);
        modeRow.addView(arcadeModeButton, modeParams);
        LinearLayout.LayoutParams consoleParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        consoleParams.setMargins(dp(6), 0, 0, 0);
        modeRow.addView(consoleModeButton, consoleParams);

        String savedMode = getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getString("system_type", "mvs");
        selectedSystemMode = "aes".equalsIgnoreCase(savedMode) ? "aes" : "mvs";
        arcadeModeButton.setOnClickListener(view -> setSystemMode("mvs"));
        consoleModeButton.setOnClickListener(view -> setSystemMode("aes"));
        updateSystemModeButtons();
        LinearLayout.LayoutParams modeRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        modeRowParams.bottomMargin = dp(10);
        content.addView(modeRow, modeRowParams);

        libraryStatus = new TextView(this);
        libraryStatus.setVisibility(View.GONE);
        content.addView(libraryStatus);
        folderStatus = new TextView(this);
        folderStatus.setVisibility(View.GONE);
        content.addView(folderStatus);

        LinearLayout gameCard = createCard();
        gameCard.setPadding(dp(8), dp(4), dp(8), dp(4));
        romList = new LinearLayout(this);
        romList.setOrientation(LinearLayout.VERTICAL);
        romListScroll = new ScrollView(this);
        romListScroll.setFillViewport(false);
        romListScroll.setVerticalScrollBarEnabled(true);
        romListScroll.setNestedScrollingEnabled(true);
        romListScroll.setScrollbarFadingEnabled(false);
        romListScroll.setOverScrollMode(ScrollView.OVER_SCROLL_IF_CONTENT_SCROLLS);
        romListScroll.addView(romList, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        gameCard.addView(romListScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams gameCardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        gameCardParams.bottomMargin = dp(10);
        content.addView(gameCard, gameCardParams);

        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        themeButton = createButton("THEME", false);
        themeButton.setOnClickListener(view -> showMainThemePicker());
        LinearLayout.LayoutParams themeQuickParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        themeQuickParams.setMargins(0, 0, 0, dp(10));
        toggleRow.addView(themeButton, themeQuickParams);
        content.addView(toggleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        replaysButton = createButton("REPLAYS", false);
        addButtonTo(content, replaysButton);
        replaysButton.setOnClickListener(view -> showReplayWindow());

        setContentView(content);
        applySystemBarColors();
        refreshRomLibrary();
    }

    private void loadAppearancePreferences() {
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        selectedMainTheme = preferences.getString(PREF_MAIN_UI_THEME, "default");
        selectedMainTheme = "neoragex".equalsIgnoreCase(selectedMainTheme)
                ? "neoragex" : "default";
        selectedSkin = preferences.getString(PREF_UI_SKIN, "classic");
        selectedThemeMode = preferences.getString(PREF_THEME_MODE, "auto");
        if (!"neon".equals(selectedSkin)) selectedSkin = "classic";
        if (!"light".equals(selectedThemeMode) && !"dark".equals(selectedThemeMode)) {
            selectedThemeMode = "auto";
        }
    }

    private boolean isDarkTheme() {
        if ("dark".equals(selectedThemeMode)) return true;
        if ("light".equals(selectedThemeMode)) return false;
        int night = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyAppearanceColors() {
        boolean dark = isDarkTheme();
        if ("neon".equals(selectedSkin)) {
            if (dark) {
                backgroundColor = Color.rgb(16, 19, 34);
                cardColor = Color.rgb(28, 32, 52);
                primaryText = Color.rgb(248, 246, 255);
                secondaryText = Color.rgb(185, 181, 207);
                accentColor = Color.rgb(177, 75, 255);
                borderColor = Color.rgb(63, 49, 87);
            } else {
                backgroundColor = Color.rgb(249, 245, 255);
                cardColor = Color.WHITE;
                primaryText = Color.rgb(27, 19, 43);
                secondaryText = Color.rgb(101, 87, 125);
                accentColor = Color.rgb(126, 55, 207);
                borderColor = Color.rgb(224, 211, 242);
            }
        } else if (dark) {
            backgroundColor = Color.rgb(17, 21, 29);
            cardColor = Color.rgb(27, 33, 44);
            primaryText = Color.rgb(242, 245, 250);
            secondaryText = Color.rgb(166, 178, 196);
            accentColor = Color.rgb(100, 190, 150);
            borderColor = Color.rgb(54, 62, 76);
        } else {
            backgroundColor = Color.rgb(248, 248, 248);
            cardColor = Color.WHITE;
            primaryText = Color.rgb(20, 20, 20);
            secondaryText = Color.rgb(96, 96, 96);
            accentColor = Color.rgb(39, 94, 74);
            borderColor = Color.rgb(221, 221, 221);
        }
    }

    private void applyNeoRagexColors() {
        backgroundColor = Color.rgb(2, 5, 22);
        cardColor = Color.argb(224, 3, 9, 35);
        primaryText = Color.rgb(242, 244, 255);
        secondaryText = Color.rgb(174, 188, 231);
        accentColor = Color.rgb(15, 57, 255);
        borderColor = Color.rgb(13, 48, 234);
    }

    private void applySystemBarColors() {
        boolean neoLith = "neoragex".equals(selectedMainTheme);
        android.view.Window window = getWindow();
        window.setStatusBarColor(backgroundColor);
        window.setNavigationBarColor(backgroundColor);

        // NeoLith draws its frame from the physical top edge. On Android 11+
        // hiding system bars alone is not enough: decor fitting can still leave
        // their old inset as an empty strip. Disable decor fitting explicitly.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            // Only configure edge-to-edge layout here. System bars are hidden
            // by the legacy immersive flags below, after the decor is attached.
            // Avoid touching WindowInsetsController during Activity onCreate:
            // some OEM Android 12 decor implementations are not ready yet.
            window.setDecorFitsSystemWindows(!neoLith);
        }

        // Keep the legacy immersive flags as a compatibility fallback and to
        // preserve sticky immersive behaviour on device-specific Android builds.
        if (neoLith) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            window.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        }

        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        int immersiveFlags = View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

        flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                | immersiveFlags);

        if (neoLith) {
            flags |= immersiveFlags;
        } else if (!isDarkTheme()) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    private GradientDrawable roundedBackground(int fill, int stroke, int radiusDp,
                                               int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) drawable.setStroke(dp(strokeDp), stroke);
        return drawable;
    }

    private void setSystemMode(String mode) {
        selectedSystemMode = "aes".equalsIgnoreCase(mode) ? "aes" : "mvs";
        getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .edit().putString("system_type", selectedSystemMode).apply();
        updateSystemModeButtons();
    }

    private void updateSystemModeButtons() {
        styleModeButton(arcadeModeButton, "mvs".equals(selectedSystemMode));
        styleModeButton(consoleModeButton, "aes".equals(selectedSystemMode));
    }

    private void styleModeButton(Button button, boolean selected) {
        if (button == null) return;
        button.setTextColor(selected ? backgroundColor : primaryText);
        button.setBackground(roundedBackground(
                selected ? accentColor : cardColor,
                selected ? accentColor : borderColor, 20, selected ? 0 : 1));
    }

    private void showMainMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Choose ROM folder");
        menu.getMenu().add("Change Theme");
        if ("default".equals(selectedMainTheme)) {
            menu.getMenu().add("Skin");
            menu.getMenu().add("Mode");
        }
        menu.setOnMenuItemClickListener(item -> {
            String itemTitle = item.getTitle().toString();
            if ("Choose ROM folder".equals(itemTitle)) {
                openRomFolderPicker();
                return true;
            }
            if ("Change Theme".equals(itemTitle)) {
                showMainThemePicker();
                return true;
            }
            if ("Skin".equals(itemTitle) && "default".equals(selectedMainTheme)) {
                showDefaultSkinPicker();
                return true;
            }
            if ("Mode".equals(itemTitle) && "default".equals(selectedMainTheme)) {
                showDefaultModePicker();
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showMainThemePicker() {
        String[] themes = {"Default", "NeoLith"};
        int selected = "neoragex".equals(selectedMainTheme) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("THEME")
                .setSingleChoiceItems(themes, selected, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 0) {
                        selectedMainTheme = "default";
                        getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                                .edit().putString(PREF_MAIN_UI_THEME, selectedMainTheme).apply();
                        recreate();
                    } else {
                        showNeoRagexConfigDialog();
                    }
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void showNeoRagexConfigDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(6), dp(18), dp(4));

        Button previewsButton = createButton("SELECT PREVIEWS ZIP", true);
        content.addView(previewsButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        neoPreviewsStatus = new TextView(this);
        neoPreviewsStatus.setTextColor(secondaryText);
        neoPreviewsStatus.setTextSize(12);
        neoPreviewsStatus.setPadding(dp(4), dp(5), dp(4), dp(12));
        content.addView(neoPreviewsStatus);

        Button backgroundButton = createButton("SELECT BACKGROUND IMAGE", false);
        content.addView(backgroundButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        neoBackgroundStatus = new TextView(this);
        neoBackgroundStatus.setTextColor(secondaryText);
        neoBackgroundStatus.setTextSize(12);
        neoBackgroundStatus.setPadding(dp(4), dp(5), dp(4), dp(8));
        content.addView(neoBackgroundStatus);

        previewsButton.setOnClickListener(view -> openNeoThemeAssetPicker(
                REQUEST_SELECT_NEO_PREVIEWS));
        backgroundButton.setOnClickListener(view -> openNeoThemeAssetPicker(
                REQUEST_SELECT_NEO_BACKGROUND));
        updateNeoThemeAssetLabels();

        neoRagexConfigDialog = new AlertDialog.Builder(this)
                .setTitle("NEOLITH SETUP")
                .setView(content)
                .setPositiveButton("USE NEOLITH", null)
                .setNegativeButton("CANCEL", (dialog, which) -> {
                    neoRagexConfigDialog = null;
                    neoPreviewsStatus = null;
                    neoBackgroundStatus = null;
                })
                .create();
        neoRagexConfigDialog.setOnDismissListener(dialog -> {
            neoRagexConfigDialog = null;
            neoPreviewsStatus = null;
            neoBackgroundStatus = null;
        });
        neoRagexConfigDialog.show();
        neoRagexConfigDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Uri previews = getSavedNeoThemeAsset(PREF_NEO_PREVIEWS_URI);
            Uri background = getSavedNeoThemeAsset(PREF_NEO_BACKGROUND_URI);
            if (previews == null || background == null) {
                Toast.makeText(this, "Select the previews ZIP and a PNG or WebP background.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            boolean alreadyUsingNeoRagex = "neoragex".equals(selectedMainTheme);
            selectedMainTheme = "neoragex";
            getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                    .edit().putString(PREF_MAIN_UI_THEME, selectedMainTheme).apply();
            neoRagexConfigDialog.dismiss();
            if (alreadyUsingNeoRagex) {
                loadNeoRagexBackground();
                if (neoSelectedGame != null) loadNeoPreview(neoSelectedGame);
                addNeoEvent("Theme files updated");
            } else {
                recreate();
            }
        });
    }

    private void buildNeoRagexUi(boolean playStartupIntro) {
        libraryStatus = new TextView(this);
        libraryStatus.setVisibility(View.GONE);
        folderStatus = new TextView(this);
        folderStatus.setVisibility(View.GONE);

        neoRoot = new FrameLayout(this);
        neoRoot.setFitsSystemWindows(false);
        neoRoot.setBackgroundColor(Color.rgb(2, 5, 22));

        int pageWidth = getResources().getDisplayMetrics().widthPixels;
        neoBackgroundImage = new NeoLithBackgroundView(this);
        neoBackgroundImage.setPageWidth(pageWidth);
        neoRoot.addView(neoBackgroundImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        neoPager = new NeoRagexPager(this);
        neoPager.setFillViewport(true);
        neoPager.setHorizontalScrollBarEnabled(false);
        neoPager.setVerticalScrollBarEnabled(false);
        neoPager.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout pages = new LinearLayout(this);
        pages.setOrientation(LinearLayout.HORIZONTAL);
        pages.setLayoutParams(new ViewGroup.LayoutParams(
                pageWidth * 2, ViewGroup.LayoutParams.MATCH_PARENT));

        neoGamesPage = buildNeoGamesPage(pageWidth);
        LinearLayout optionsPage = buildNeoOptionsPage(pageWidth);
        if (playStartupIntro) neoGamesPage.setAlpha(0f);
        pages.addView(neoGamesPage, new LinearLayout.LayoutParams(
                pageWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        pages.addView(optionsPage, new LinearLayout.LayoutParams(
                pageWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        neoPager.addView(pages, new HorizontalScrollView.LayoutParams(
                pageWidth * 2, ViewGroup.LayoutParams.MATCH_PARENT));
        neoPager.setPageWidth(pageWidth);
        neoRoot.addView(neoPager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        neoFooter = buildNeoFooter();
        FrameLayout.LayoutParams footerParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        footerParams.leftMargin = dp(11);
        footerParams.rightMargin = dp(3);
        footerParams.bottomMargin = dp(3);
        neoRoot.addView(neoFooter, footerParams);

        int footerWidth = Math.max(dp(1), pageWidth - dp(14));
        neoFooter.measure(
                View.MeasureSpec.makeMeasureSpec(footerWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        // Preview keeps its existing 1dp bottom margin. footerHeight + 4dp of
        // page padding therefore leaves exactly 2dp above the footer text.
        int pageBottomPadding = neoFooter.getMeasuredHeight() + dp(4);
        neoGamesPage.setPadding(dp(3), dp(11), dp(3), pageBottomPadding);
        optionsPage.setPadding(dp(3), dp(11), dp(3), pageBottomPadding);

        setContentView(neoRoot);
        neoRoot.post(this::applySystemBarColors);
        neoSounds = new NeoLithSounds(this);
        // Report the actual audio-output initialization result in EVENTS so a
        // silent device can be diagnosed without needing Logcat.
        neoRoot.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed() && neoSounds != null) {
                addNeoEvent("Audio output: " + neoSounds.getOutputStatus());
            }
        }, 700L);
        renderNeoMenu();
        startNeoLogCapture();
        prepareNeoPreviewCacheAsync(getSavedNeoThemeAsset(PREF_NEO_PREVIEWS_URI));
        loadNeoRagexBackground();
        addNeoEvent("NEOLITH theme started");
        neoPager.post(() -> {
            if (neoPager != null) neoPager.scrollTo(0, 0);
            if (playStartupIntro && neoRoot != null) {
                playNeoRagexStartupIntro();
            }
        });
    }

    private LinearLayout buildNeoGamesPage(int pageWidth) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(3), dp(11), dp(3), 0);

        // NeoLith starts directly with the game-list window.
        neoGameListWindow = createNeoWindow("GAMELIST");
        LinearLayout gamesWindow = neoGameListWindow;
        neoGameListHeading = (TextView) gamesWindow.getChildAt(0);
        romList = new LinearLayout(this);
        romList.setOrientation(LinearLayout.VERTICAL);
        romListScroll = new ScrollView(this);
        romListScroll.setFillViewport(false);
        romListScroll.setVerticalScrollBarEnabled(false);
        romListScroll.setScrollbarFadingEnabled(false);
        romListScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        romListScroll.addView(romList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout listViewport = new FrameLayout(this);
        listViewport.setClipChildren(false);
        listViewport.setClipToPadding(false);
        FrameLayout.LayoutParams listScrollParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        listScrollParams.rightMargin = dp(22);
        listViewport.addView(romListScroll, listScrollParams);
        neoRagexScrollBar = new NeoRagexScrollBar(this);
        FrameLayout.LayoutParams quickScrollParams = new FrameLayout.LayoutParams(
                dp(22), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT);
        quickScrollParams.bottomMargin = -dp(2);
        quickScrollParams.rightMargin = -dp(1);
        listViewport.addView(neoRagexScrollBar, quickScrollParams);
        neoRagexScrollBar.bind(romListScroll);
        LinearLayout.LayoutParams viewportParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        // Place the fast-scroll bar 23dp from the physical right edge of the
        // screen rather than flush with the outside edge of the NeoLith frame.
        viewportParams.rightMargin = -dp(2);
        gamesWindow.addView(listViewport, viewportParams);
        LinearLayout.LayoutParams gamesParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(510));
        // Top edge 11dp + 510dp height = bottom edge at y=521dp.
        gamesParams.bottomMargin = dp(9);
        page.addView(gamesWindow, gamesParams);

        neoPreviewWindow = createNeoWindow("PREVIEW", true);
        LinearLayout previewWindow = neoPreviewWindow;
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.setBackgroundColor(Color.TRANSPARENT);
        neoPreviewImage = new ImageView(this);
        neoPreviewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams imageParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        // Use the full frame interior; FIT_CENTER keeps the preview's aspect ratio.
        imageParams.setMargins(0, 0, 0, 0);
        previewFrame.addView(neoPreviewImage, imageParams);
        neoPreviewPlaceholder = neoLabel("SELECT A GAME", 13, false);
        neoPreviewPlaceholder.setGravity(Gravity.CENTER);
        previewFrame.addView(neoPreviewPlaceholder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        previewWindow.addView(previewFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.39f);
        previewParams.bottomMargin = dp(1);
        page.addView(previewWindow, previewParams);

        return page;
    }

    /**
     * Start-up animation, a copy of what NeoRAGEx PC does (see {@link NeoLithIntro}):
     * each window traces its own frame from the lower-left corner, along the
     * bottom, up the right side, back along the top and down the left side; the
     * title shows once the top edge is drawn and the contents appear a moment
     * after the frames close. Tapping the screen skips it.
     */
    private void playNeoRagexStartupIntro() {
        if (neoRoot == null || neoGamesPage == null
                || neoGameListWindow == null || neoPreviewWindow == null) {
            if (neoGamesPage != null) neoGamesPage.setAlpha(1f);
            return;
        }
        // The frames are traced over the real windows, so wait until both have
        // been measured. If layout never settles, just show the interface.
        if (neoGameListWindow.getWidth() <= 0 || neoPreviewWindow.getWidth() <= 0) {
            if (++neoIntroRetries > 30) {
                neoGamesPage.setAlpha(1f);
                return;
            }
            neoRoot.postDelayed(this::playNeoRagexStartupIntro, 16L);
            return;
        }

        loadNeoLithIntroTimingPreferences();
        final long introDurationMs = NeoLithIntro.totalMs(
                neoIntroBorderMs, neoIntroContentDelayMs, neoIntroContentFadeMs);

        NeoRagexIntroOverlay overlay = new NeoRagexIntroOverlay(this);
        neoIntroOverlay = overlay;
        neoRoot.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (neoFooter != null) neoFooter.bringToFront();
        neoGamesPage.setAlpha(0f);
        overlay.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                neoRoot.post(() -> {
                    if (neoIntroAnimator != null) neoIntroAnimator.end();
                });
            }
            return true;
        });

        neoIntroAnimator = ValueAnimator.ofFloat(0f, 1f);
        neoIntroAnimator.setInterpolator(new LinearInterpolator());
        neoIntroAnimator.setDuration(introDurationMs);
        neoIntroAnimator.addUpdateListener(animation -> {
            long elapsed = Math.round(animation.getAnimatedFraction() * introDurationMs);
            overlay.setElapsed(elapsed);
            if (neoGamesPage != null) {
                neoGamesPage.setAlpha(NeoLithIntro.contentAlpha(elapsed,
                        neoIntroBorderMs, neoIntroContentDelayMs, neoIntroContentFadeMs));
            }
        });
        neoIntroAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                removeNeoIntroOverlay();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                removeNeoIntroOverlay();
            }
        });
        neoIntroAnimator.start();
    }

    private void removeNeoIntroOverlay() {
        if (neoRoot != null && neoIntroOverlay != null) {
            neoRoot.removeView(neoIntroOverlay);
        }
        neoIntroOverlay = null;
        neoIntroAnimator = null;
        if (neoGamesPage != null) neoGamesPage.setAlpha(1f);
    }

    private final class NeoRagexIntroOverlay extends View {
        private long elapsedMs;
        private final Paint borderPaint = new Paint();
        private final Path edgeClipPath = new Path();
        private final float[] segments = new float[16];
        private final float[] progressBounds = new float[4];
        private final int[] overlayLocation = new int[2];
        private final int[] viewLocation = new int[2];

        NeoRagexIntroOverlay(android.content.Context context) {
            super(context);
            setWillNotDraw(false);
            setClickable(true);
            setFocusable(false);

            borderPaint.setStyle(Paint.Style.FILL);
            borderPaint.setFilterBitmap(true);
            borderPaint.setDither(true);
        }

        void setElapsed(long milliseconds) {
            elapsedMs = milliseconds;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            getLocationInWindow(overlayLocation);
            drawWindow(canvas, neoGameListWindow);
            drawWindow(canvas, neoPreviewWindow);
        }

        private void drawWindow(Canvas canvas, LinearLayout window) {
            if (window == null || window.getWidth() <= 0 || window.getHeight() <= 0) return;

            // The centre line defines the same perimeter used by NeoLithIntro.
            float half = dp(NeoLithWindowDrawable.BORDER_DP) / 2f;
            float border = half * 2f;
            window.getLocationInWindow(viewLocation);
            float left = viewLocation[0] - overlayLocation[0] + half;
            float top = viewLocation[1] - overlayLocation[1] + half;
            float right = left + window.getWidth() - 2f * half;
            float bottom = top + window.getHeight() - 2f * half;

            float frameLeft = left - half;
            float frameTop = top - half;
            float frameRight = right + half;
            float frameBottom = bottom + half;

            float progress = NeoLithIntro.borderProgress(elapsedMs, neoIntroBorderMs);
            int count = NeoLithIntro.segments(left, top, right, bottom, progress, segments);

            for (int i = 0; i < count; i++) {
                float x1 = segments[i * 4];
                float y1 = segments[i * 4 + 1];
                float x2 = segments[i * 4 + 2];
                float y2 = segments[i * 4 + 3];

                Bitmap edgeBitmap;
                RectF destination;
                RectF progressClip = new RectF();

                // NeoLithIntro segment order: bottom, right, top, left.
                switch (i) {
                    case NeoLithWindowDrawable.EDGE_BOTTOM:
                        edgeBitmap = neoLithBarritaBottomBitmap;
                        destination = new RectF(frameLeft, frameBottom - border,
                                frameRight, frameBottom);

                        break;
                    case NeoLithWindowDrawable.EDGE_RIGHT:
                        edgeBitmap = neoLithBarritaRightBitmap;
                        destination = new RectF(frameRight - border, frameTop,
                                frameRight, frameBottom);

                        break;
                    case NeoLithWindowDrawable.EDGE_TOP:
                        edgeBitmap = neoLithBarritaTopBitmap;
                        destination = new RectF(frameLeft, frameTop,
                                frameRight, frameTop + border);

                        break;
                    case NeoLithWindowDrawable.EDGE_LEFT:
                        edgeBitmap = neoLithBarritaLeftBitmap;
                        destination = new RectF(frameLeft, frameTop,
                                frameLeft + border, frameBottom);

                        break;
                    default:
                        continue;
                }

                // Reveal the complete starting mitre wedge as soon as this
                // edge begins, then reveal its terminal wedge when it reaches
                // the next corner. The edge polygon still owns the diagonal.
                NeoLithIntro.edgeRevealBounds(i, x2, y2,
                        frameLeft, frameTop, frameRight, frameBottom,
                        border, progressBounds);
                progressClip.set(progressBounds[0], progressBounds[1],
                        progressBounds[2], progressBounds[3]);

                // Intersect the reveal rectangle with the same 45-degree
                // polygon used by the static frame, preserving the shared cut.
                NeoLithWindowDrawable.setEdgeClipPath(edgeClipPath,
                        frameLeft, frameTop, frameRight, frameBottom,
                        border, i);
                canvas.save();
                canvas.clipPath(edgeClipPath);
                canvas.clipRect(progressClip);
                canvas.drawBitmap(edgeBitmap, null, destination, borderPaint);
                canvas.restore();
            }

            // The title shows as soon as the top edge has been drawn.
            if (window.getChildCount() > 0
                    && NeoLithIntro.titleVisible(right - left, bottom - top, progress)) {
                View heading = window.getChildAt(0);
                heading.getLocationInWindow(viewLocation);
                canvas.save();
                canvas.translate(viewLocation[0] - overlayLocation[0],
                        viewLocation[1] - overlayLocation[1]);
                heading.draw(canvas);
                canvas.restore();
            }
        }
    }

    private LinearLayout buildNeoOptionsPage(int pageWidth) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(3), dp(11), dp(3), 0);

        // OPTIONS starts directly at its menu, with no app header. The menu is
        // laid out like NeoRAGEx PC: plain centred text that turns yellow while
        // pressed, sub-menus with their own title and a BACK TO MAIN entry.
        LinearLayout optionsWindow = createNeoWindow("OPTIONS");
        LinearLayout menuBox = new LinearLayout(this);
        menuBox.setOrientation(LinearLayout.VERTICAL);
        neoMenuTitle = neoLabel("", 14, false);
        neoMenuTitle.setGravity(Gravity.CENTER);
        menuBox.addView(neoMenuTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36)));
        neoMenuItems = new LinearLayout(this);
        neoMenuItems.setOrientation(LinearLayout.VERTICAL);
        neoMenuItems.setGravity(Gravity.CENTER);
        menuBox.addView(neoMenuItems, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        optionsWindow.addView(menuBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams optionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.48f);
        // Leave a small top inset so OPTIONS does not touch the screen edge.
        optionsParams.bottomMargin = dp(8);
        page.addView(optionsWindow, optionsParams);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button launch = neoButton("LAUNCH", true);
        launch.setOnClickListener(view -> {
            playNeoSound(NeoLithSynth.Kind.CLICK);
            launchSelectedNeoGame();
        });
        Button importButton = neoButton("IMPORT", false);
        importButton.setOnClickListener(view -> {
            playNeoSound(NeoLithSynth.Kind.CLICK);
            openReplayPicker();
        });
        Button exit = neoButton("EXIT", false);
        exit.setOnClickListener(view -> {
            playNeoSound(NeoLithSynth.Kind.CLICK);
            finish();
        });
        addWeightedNeoButton(actionRow, launch, 0, dp(4));
        addWeightedNeoButton(actionRow, importButton, dp(4), dp(4));
        addWeightedNeoButton(actionRow, exit, dp(4), 0);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        actionParams.bottomMargin = dp(8);
        page.addView(actionRow, actionParams);

        LinearLayout eventsWindow = createNeoWindow("EVENTS");
        neoEventsList = new LinearLayout(this);
        neoEventsList.setOrientation(LinearLayout.VERTICAL);
        neoEventsScroll = new ScrollView(this);
        neoEventsScroll.setFillViewport(false);
        neoEventsScroll.setVerticalScrollBarEnabled(true);
        neoEventsScroll.setScrollbarFadingEnabled(false);
        neoEventsScroll.addView(neoEventsList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        eventsWindow.addView(neoEventsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams eventsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.52f);
        eventsParams.bottomMargin = dp(1);
        page.addView(eventsWindow, eventsParams);

        return page;
    }

    private void ensureNeoLithBarritaBitmaps() {
        if (neoLithBarritaBitmap == null || neoLithBarritaBitmap.isRecycled()) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            neoLithBarritaBitmap = BitmapFactory.decodeResource(
                    getResources(), R.drawable.neolith_barrita, options);
            if (neoLithBarritaBitmap == null) {
                throw new IllegalStateException("Could not decode NeoLith bar frame image.");
            }
        }
        // barrita.png is 23x1. Its 23-pixel axis is the frame thickness,
        // not the length of an edge. Rotate it for top/bottom and mirror it
        // for the two opposite sides so the long axis always points inward.
        if (neoLithBarritaTopBitmap == null || neoLithBarritaTopBitmap.isRecycled()) {
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setRotate(90f); // outer top -> inner bottom
            neoLithBarritaTopBitmap = Bitmap.createBitmap(
                    neoLithBarritaBitmap, 0, 0,
                    neoLithBarritaBitmap.getWidth(), neoLithBarritaBitmap.getHeight(),
                    matrix, false);
        }
        if (neoLithBarritaBottomBitmap == null || neoLithBarritaBottomBitmap.isRecycled()) {
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setRotate(-90f); // outer bottom -> inner top
            neoLithBarritaBottomBitmap = Bitmap.createBitmap(
                    neoLithBarritaBitmap, 0, 0,
                    neoLithBarritaBitmap.getWidth(), neoLithBarritaBitmap.getHeight(),
                    matrix, false);
        }
        if (neoLithBarritaLeftBitmap == null || neoLithBarritaLeftBitmap.isRecycled()) {
            // The original x-axis points from the outer left edge inward.
            neoLithBarritaLeftBitmap = neoLithBarritaBitmap;
        }
        if (neoLithBarritaRightBitmap == null || neoLithBarritaRightBitmap.isRecycled()) {
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(-1f, 1f); // outer right -> inner left
            neoLithBarritaRightBitmap = Bitmap.createBitmap(
                    neoLithBarritaBitmap, 0, 0,
                    neoLithBarritaBitmap.getWidth(), neoLithBarritaBitmap.getHeight(),
                    matrix, false);
        }
    }

    private LinearLayout createNeoWindow(String title) {
        return createNeoWindow(title, false);
    }

    private LinearLayout createNeoWindow(String title, boolean transparentFill) {
        ensureNeoLithBarritaBitmaps();
        final int borderPx = dp(NeoLithWindowDrawable.BORDER_DP);
        final int titleHeightPx = dp(NeoLithWindowDrawable.TITLE_BAR_DP);

        LinearLayout window = new LinearLayout(this);
        window.setOrientation(LinearLayout.VERTICAL);

        // Reserve the inside edge of the frame for the content. The heading is
        // pulled upward so that it sits on top of the frame instead of below it.
        window.setPadding(borderPx + dp(4), borderPx,
                borderPx + dp(4), borderPx + dp(4));
        window.setBackground(new NeoLithWindowDrawable(
                getResources().getDisplayMetrics().density,
                0xb800061f,
                false,
                neoLithBarritaTopBitmap,
                neoLithBarritaBottomBitmap,
                neoLithBarritaLeftBitmap,
                neoLithBarritaRightBitmap));
        window.setClipToPadding(false);
        window.setClipChildren(false);

        TextView heading = neoLabel(title, 12, true);
        heading.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        heading.setIncludeFontPadding(false);
        heading.setPadding(0, 0, 0, 0);

        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, titleHeightPx);
        headingParams.topMargin = -borderPx;
        headingParams.bottomMargin = borderPx - titleHeightPx;
        // Move the label back over the left part of the frame.
        headingParams.leftMargin = -borderPx + dp(30);
        window.addView(heading, headingParams);
        return window;
    }

    private TextView neoLabel(String text, int sizeSp, boolean bold) {
        TextView label = new TextView(this);
        label.setText(NeoRageFontAtlas.styledText(text));
        label.setTextColor(primaryText);
        label.setTextSize(sizeSp);
        label.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        label.setIncludeFontPadding(false);
        return label;
    }

    /** LAUNCH / IMPORT / EXIT. NeoRAGEx PC draws all three the same way. */
    private Button neoButton(String text, boolean highlighted) {
        Button button = new Button(this);
        button.setText(NeoRageFontAtlas.styledText(text));
        button.setAllCaps(false);
        button.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_pressed}, {}},
                new int[]{NEO_YELLOW, Color.WHITE}));
        button.setTextSize(13);
        button.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(5), 0, dp(5), 0);
        button.setStateListAnimator(null);
        button.setBackground(new NeoLithButtonDrawable(
                getResources().getDisplayMetrics().density));
        return button;
    }

    private void playNeoSound(NeoLithSynth.Kind kind) {
        if (neoSounds != null) neoSounds.play(kind);
    }

    private NeoLithMenu.State neoMenuState() {
        NeoLithMenu.State state = new NeoLithMenu.State();
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        if (neoSounds != null) {
            state.sounds = neoSounds.isEnabled();
            state.volumePercent = neoSounds.volumePercent();
        }
        return state;
    }

    /** Fills the OPTIONS window with the current page of the menu. */
    private void renderNeoMenu() {
        if (neoMenuItems == null || neoMenuTitle == null) return;
        NeoLithMenu.Page page = neoMenu.page(neoMenuState());
        neoMenuTitle.setText(NeoRageFontAtlas.styledText(page.title == null ? "" : page.title));
        neoMenuItems.removeAllViews();
        for (NeoLithMenu.Entry entry : page.entries) {
            TextView item = neoLabel(entry.label, 14, false);
            item.setGravity(Gravity.CENTER);
            item.setSingleLine(true);
            item.setTextColor(new android.content.res.ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled},
                            {android.R.attr.state_pressed}, {}},
                    new int[]{NEO_DISABLED, NEO_YELLOW, primaryText}));
            item.setEnabled(entry.enabled);
            item.setClickable(entry.enabled);
            item.setOnClickListener(view -> onNeoMenuEntry(entry));
            neoMenuItems.addView(item, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        }
    }

    private void onNeoMenuEntry(NeoLithMenu.Entry entry) {
        playNeoSound(NeoLithSynth.Kind.CLICK);
        if (neoMenu.open(entry.id)) {
            renderNeoMenu();
            return;
        }
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        switch (entry.id) {
            case NeoLithMenu.BACK:
                neoMenu.back();
                renderNeoMenu();
                break;
            case NeoLithMenu.DIRECTORIES:
                openRomFolderPicker();
                break;
            case NeoLithMenu.MACHINE:
                showNeoMachineSettings();
                break;
            case NeoLithMenu.REPLAY:
                showReplayWindow();
                break;
            case NeoLithMenu.TOUCH_CONTROLS:
                showNeoControlsInfo();
                break;
            case NeoLithMenu.SOUNDS:
                if (neoSounds != null) {
                    neoSounds.setEnabled(!neoSounds.isEnabled());
                    // Switching them back on is confirmed with a click.
                    playNeoSound(NeoLithSynth.Kind.CLICK);
                }
                renderNeoMenu();
                break;
            case NeoLithMenu.SOUND_VOLUME:
                if (neoSounds != null) {
                    neoSounds.setVolumePercent(
                            NeoLithMenu.nextVolume(neoSounds.volumePercent()));
                    playNeoSound(NeoLithSynth.Kind.CLICK);
                }
                renderNeoMenu();
                break;
            case NeoLithMenu.THEME_FILES:
                showNeoRagexConfigDialog();
                break;
            case NeoLithMenu.CHANGE_THEME:
                showMainThemePicker();
                break;
            case NeoLithMenu.INTRO_TIMING:
                showNeoLithIntroTimingSettings();
                break;
            default:
                break;
        }
    }

    private void addWeightedNeoButton(LinearLayout parent, Button button,
                                      int leftMargin, int rightMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        params.setMargins(leftMargin, 0, rightMargin, 0);
        parent.addView(button, params);
    }

    private TextView buildNeoFooter() {
        TextView footer = neoLabel("Snk-NeoFighters Team", 12, false);
        footer.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        footer.setSingleLine(true);
        footer.setEllipsize(android.text.TextUtils.TruncateAt.END);
        footer.setPadding(0, 0, 0, 0);
        footer.setClickable(false);
        footer.setFocusable(false);
        return footer;
    }

    private void loadNeoLithIntroTimingPreferences() {
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        neoIntroBorderMs = clampNeoIntroTiming(preferences.getInt(
                PREF_NEOLITH_INTRO_BORDER_MS, (int) NeoLithIntro.BORDER_MS),
                MIN_NEOLITH_BORDER_MS, MAX_NEOLITH_BORDER_MS);
        neoIntroContentDelayMs = clampNeoIntroTiming(preferences.getInt(
                PREF_NEOLITH_INTRO_DELAY_MS, (int) NeoLithIntro.CONTENT_DELAY_MS),
                MIN_NEOLITH_DELAY_MS, MAX_NEOLITH_DELAY_MS);
        neoIntroContentFadeMs = clampNeoIntroTiming(preferences.getInt(
                PREF_NEOLITH_INTRO_FADE_MS, (int) NeoLithIntro.CONTENT_FADE_MS),
                MIN_NEOLITH_FADE_MS, MAX_NEOLITH_FADE_MS);
    }

    private static int clampNeoIntroTiming(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private void showNeoLithIntroTimingSettings() {
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        int[] values = {
                clampNeoIntroTiming(preferences.getInt(PREF_NEOLITH_INTRO_BORDER_MS,
                        (int) NeoLithIntro.BORDER_MS), MIN_NEOLITH_BORDER_MS, MAX_NEOLITH_BORDER_MS),
                clampNeoIntroTiming(preferences.getInt(PREF_NEOLITH_INTRO_DELAY_MS,
                        (int) NeoLithIntro.CONTENT_DELAY_MS), MIN_NEOLITH_DELAY_MS, MAX_NEOLITH_DELAY_MS),
                clampNeoIntroTiming(preferences.getInt(PREF_NEOLITH_INTRO_FADE_MS,
                        (int) NeoLithIntro.CONTENT_FADE_MS), MIN_NEOLITH_FADE_MS, MAX_NEOLITH_FADE_MS)
        };

        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView note = neoLabel("NEOLITH THEME ONLY · APPLIES ON NEXT START", 10, true);
        note.setTextColor(secondaryText);
        settings.addView(note, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addNeoLithTimingControl(settings, "BORDER DRAW TIME", MIN_NEOLITH_BORDER_MS,
                MAX_NEOLITH_BORDER_MS, 100, values, 0);
        addNeoLithTimingControl(settings, "CONTENT DELAY", MIN_NEOLITH_DELAY_MS,
                MAX_NEOLITH_DELAY_MS, 20, values, 1);
        addNeoLithTimingControl(settings, "CONTENT FADE", MIN_NEOLITH_FADE_MS,
                MAX_NEOLITH_FADE_MS, 10, values, 2);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.addView(settings, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("STARTUP ANIMATION")
                .setView(scroll)
                .setPositiveButton("SAVE", (dialog, which) -> {
                    preferences.edit()
                            .putInt(PREF_NEOLITH_INTRO_BORDER_MS, values[0])
                            .putInt(PREF_NEOLITH_INTRO_DELAY_MS, values[1])
                            .putInt(PREF_NEOLITH_INTRO_FADE_MS, values[2])
                            .apply();
                    addNeoEvent("NeoLith startup timing saved");
                    renderNeoMenu();
                })
                .setNeutralButton("DEFAULTS", (dialog, which) -> {
                    preferences.edit()
                            .putInt(PREF_NEOLITH_INTRO_BORDER_MS, (int) NeoLithIntro.BORDER_MS)
                            .putInt(PREF_NEOLITH_INTRO_DELAY_MS, (int) NeoLithIntro.CONTENT_DELAY_MS)
                            .putInt(PREF_NEOLITH_INTRO_FADE_MS, (int) NeoLithIntro.CONTENT_FADE_MS)
                            .apply();
                    addNeoEvent("NeoLith startup timing restored");
                    renderNeoMenu();
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void addNeoLithTimingControl(LinearLayout parent, String title,
                                         int min, int max, int step,
                                         int[] values, int valueIndex) {
        TextView valueLabel = neoLabel(title + " < " + values[valueIndex] + " ms >", 11, true);
        valueLabel.setPadding(0, dp(10), 0, 0);
        parent.addView(valueLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        android.widget.SeekBar seekBar = new android.widget.SeekBar(this);
        seekBar.setMax(Math.max(0, (max - min) / step));
        seekBar.setProgress((values[valueIndex] - min) / step);
        seekBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean fromUser) {
                values[valueIndex] = min + progress * step;
                valueLabel.setText(NeoRageFontAtlas.styledText(
                        title + " < " + values[valueIndex] + " ms >"));
            }

            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) { }
        });
        parent.addView(seekBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
    }

    private void showNeoMachineSettings() {
        String[] systems = {"Arcade (MVS)", "Console (AES)"};
        int checked = "aes".equals(selectedSystemMode) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("MACHINE SETTINGS")
                .setSingleChoiceItems(systems, checked, (dialog, which) -> {
                    setSystemMode(which == 1 ? "aes" : "mvs");
                    addNeoEvent(which == 1 ? "System set to AES" : "System set to MVS");
                    dialog.dismiss();
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void showNeoControlsInfo() {
        new AlertDialog.Builder(this)
                .setTitle("CONTROLS")
                .setMessage("Touch controls, layout editing, Rewind and TAS buttons are set up while a game is running: tap MENU.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void launchSelectedNeoGame() {
        GameCatalogEntry game = neoSelectedGame;
        if (game == null) {
            Toast.makeText(this, "Select a game first.", Toast.LENGTH_SHORT).show();
            return;
        }
        File converted = getConvertedFile(game);
        if (converted.isFile()) {
            addNeoEvent("Launching " + game.title);
            launchReadyRom(converted);
            return;
        }
        RomEntry source = findRomEntryByName(game.setId + ".zip");
        if (source == null) {
            Toast.makeText(this, "The ROM ZIP for this game is not in the selected folder.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        addNeoEvent("Converting " + game.title);
        convertRomFromFolder(game, source);
    }

    private void addNeoEvent(String message) {
        if (message == null || message.trim().isEmpty()) return;
        // Keep existing app diagnostics, but route them through the same
        // Android log stream as the native Geolith core.
        Log.i("Geolith", message);
    }

    private void startNeoLogCapture() {
        if (neoLogCaptureActive || (neoLogcatThread != null && neoLogcatThread.isAlive())) {
            return;
        }
        neoLogCaptureActive = true;

        neoLogcatThread = new Thread(() -> {
            java.lang.Process process = null;
            try {
                String pid = Integer.toString(android.os.Process.myPid());
                process = new ProcessBuilder(
                        "/system/bin/logcat",
                        "-v", "time",
                        "--pid=" + pid,
                        "Geolith:V",
                        "*:S")
                        .redirectErrorStream(true)
                        .start();
                neoLogcatProcess = process;

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (neoLogCaptureActive && (line = reader.readLine()) != null) {
                        appendNeoLogLine(line);
                    }
                }

                if (neoLogCaptureActive) {
                    appendNeoLogLine("Logcat stopped (exit "
                            + process.waitFor() + ").");
                }
            } catch (Exception exception) {
                if (neoLogCaptureActive) {
                    String detail = exception.getMessage();
                    appendNeoLogLine("Logcat unavailable: "
                            + (detail == null ? exception.getClass().getSimpleName() : detail));
                }
            } finally {
                if (process != null) process.destroy();
                if (neoLogcatProcess == process) neoLogcatProcess = null;
            }
        }, "Geolith-NeoLogcat");
        neoLogcatThread.setDaemon(true);
        neoLogcatThread.start();
    }

    private void appendNeoLogLine(String message) {
        if (message == null || message.trim().isEmpty()) return;
        if (Thread.currentThread() != getMainLooper().getThread()) {
            runOnUiThread(() -> appendNeoLogLine(message));
            return;
        }

        boolean followTail = neoEventsScroll == null
                || neoEventsScroll.getChildCount() == 0
                || neoEventsScroll.getScrollY() + neoEventsScroll.getHeight()
                >= neoEventsScroll.getChildAt(0).getHeight() - dp(24);

        // Logcat lines start with "12-22 21:56:30.270 I/Geolith (14933): ".
        // NeoRAGEx PC lists only the message, which also fits a narrow screen.
        String text = message.replaceFirst(
                "^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d+\\s+[A-Z]/[^:]*:\\s*", "");
        if (text.trim().isEmpty()) return;

        neoLogMessages.add(text);
        if (neoLogMessages.size() > MAX_NEOLITH_LOG_LINES) {
            neoLogMessages.remove(0);
            if (neoEventsList != null && neoEventsList.getChildCount() > 0) {
                neoEventsList.removeViewAt(0);
            }
        }

        if (neoEventsList == null) return;
        TextView line = neoLabel(text, 9, false);
        line.setPadding(dp(3), dp(2), dp(3), dp(2));
        neoEventsList.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (followTail && neoEventsScroll != null) {
            neoEventsScroll.post(() -> neoEventsScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void stopNeoLogCapture() {
        neoLogCaptureActive = false;
        java.lang.Process process = neoLogcatProcess;
        neoLogcatProcess = null;
        if (process != null) process.destroy();

        Thread reader = neoLogcatThread;
        neoLogcatThread = null;
        if (reader != null) reader.interrupt();
    }

    private void loadNeoRagexBackground() {
        Uri uri = getSavedNeoThemeAsset(PREF_NEO_BACKGROUND_URI);
        File storedBackground = getSavedNeoBackgroundFile(uri);
        final String requestedKey = uri == null ? null : uri.toString();
        final long request;

        synchronized (this) {
            if (uri == null) {
                ++neoBackgroundRequestId;
                neoBackgroundLoadInProgress = false;
                neoBackgroundRequestedUri = null;
                neoBackgroundLoadedUri = null;
                neoBackgroundBitmap = null;
                if (neoBackgroundImage != null) neoBackgroundImage.setBitmap(null);
                return;
            }

            // Keep the decoded bitmap alive while the activity remains alive.
            // Minimizing/resuming will not reopen and decode the same app file.
            if (neoBackgroundBitmap != null && !neoBackgroundBitmap.isRecycled()
                    && requestedKey.equals(neoBackgroundLoadedUri)) {
                return;
            }
            if (neoBackgroundLoadInProgress
                    && requestedKey.equals(neoBackgroundRequestedUri)) {
                return;
            }
            request = ++neoBackgroundRequestId;
            neoBackgroundLoadInProgress = true;
            neoBackgroundRequestedUri = requestedKey;
        }

        Thread worker = new Thread(() -> {
            Bitmap bitmap = null;
            String error = null;
            boolean loadedFromAppStorage = storedBackground != null;
            String loadedKey = requestedKey;
            try {
                File localWallpaper = storedBackground;
                // Migrate wallpapers selected by older versions. New selections
                // already save the image under files/neolith-theme.
                if (localWallpaper == null
                        && "content".equalsIgnoreCase(uri.getScheme())) {
                    try {
                        localWallpaper = copyNeoBackgroundToAppStorage(uri);
                        Uri localUri = Uri.fromFile(localWallpaper);
                        loadedKey = localUri.toString();
                        getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                                .edit().putString(PREF_NEO_BACKGROUND_URI,
                                        localUri.toString()).apply();
                        try {
                            getContentResolver().releasePersistableUriPermission(uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (SecurityException | IllegalArgumentException ignored) {
                        }
                    } catch (IOException migrationError) {
                        Log.w("NeoLith", "Could not migrate the old wallpaper to app storage.",
                                migrationError);
                    }
                }
                loadedFromAppStorage = localWallpaper != null;
                bitmap = loadedFromAppStorage
                        ? decodeNeoBackgroundFile(localWallpaper, 1400, 2200)
                        : decodeSampledBitmap(uri, 1400, 2200);
                if (bitmap == null) {
                    throw new IOException("The saved wallpaper could not be decoded.");
                }
            } catch (Exception exception) {
                error = exception.getMessage();
            }

            Bitmap result = bitmap;
            String loadError = error;
            boolean fromAppStorage = loadedFromAppStorage;
            String completedKey = loadedKey;
            runOnUiThread(() -> {
                synchronized (MainActivity.this) {
                    if (request != neoBackgroundRequestId) {
                        if (result != null && !result.isRecycled()) result.recycle();
                        return;
                    }
                    neoBackgroundLoadInProgress = false;
                    neoBackgroundRequestedUri = null;
                    if (isFinishing() || isDestroyed() || neoBackgroundImage == null) {
                        if (result != null && !result.isRecycled()) result.recycle();
                        return;
                    }
                    if (result != null) {
                        neoBackgroundBitmap = result;
                        neoBackgroundLoadedUri = completedKey;
                        neoBackgroundImage.setBitmap(result);
                        addNeoEvent(fromAppStorage
                                ? "Background loaded from app storage"
                                : "Background loaded");
                    } else {
                        addNeoEvent("Background could not load: "
                                + (loadError == null ? "unknown error" : loadError));
                    }
                }
            });
        }, "Geolith-Neo-background");
        worker.start();
    }

    private void loadNeoPreview(GameCatalogEntry game) {
        if (neoPreviewImage == null || neoPreviewPlaceholder == null) return;
        neoSelectedGame = game;
        long request = ++neoPreviewRequestId;
        if (game == null) {
            neoPreviewImage.setImageDrawable(null);
            neoPreviewPlaceholder.setText(
                    NeoRageFontAtlas.styledText("SELECT A GAME"));
            neoPreviewPlaceholder.setVisibility(View.VISIBLE);
            return;
        }

        Uri previewsUri = getSavedNeoThemeAsset(PREF_NEO_PREVIEWS_URI);
        if (previewsUri != null) prepareNeoPreviewCacheAsync(previewsUri);
        if (previewsUri == null) {
            neoPreviewImage.setImageDrawable(null);
            neoPreviewPlaceholder.setText(NeoRageFontAtlas.styledText("NO PREVIEW"));
            neoPreviewPlaceholder.setVisibility(View.VISIBLE);
            return;
        }

        String cacheKey = previewsUri.toString() + "|"
                + game.setId.toLowerCase(Locale.ROOT);
        Bitmap cached = neoPreviewCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            neoPreviewImage.setImageBitmap(cached);
            neoPreviewPlaceholder.setVisibility(View.GONE);
            return;
        }

        // Keep the previous preview visible until the next image is ready.
        // Do not replace it with a temporary loading label.
        neoPreviewPlaceholder.setVisibility(View.GONE);

        Thread worker = new Thread(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = decodeNeoPreview(previewsUri, game.setId);
                if (bitmap != null && !bitmap.isRecycled()) {
                    neoPreviewCache.put(cacheKey, bitmap);
                }
            } catch (Exception ignored) {
            }

            Bitmap result = bitmap;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || request != neoPreviewRequestId
                        || neoPreviewImage == null || neoPreviewPlaceholder == null) {
                    // Keep stale-but-valid results in the cache for a quick revisit.
                    return;
                }

                if (result != null && !result.isRecycled()) {
                    neoPreviewImage.setImageBitmap(result);
                    neoPreviewPlaceholder.setVisibility(View.GONE);
                } else {
                    neoPreviewImage.setImageDrawable(null);
                    neoPreviewPlaceholder.setText(
                            NeoRageFontAtlas.styledText("NO PREVIEW"));
                    neoPreviewPlaceholder.setVisibility(View.VISIBLE);
                }
            });
        }, "Geolith-Neo-preview");
        worker.setPriority(Thread.NORM_PRIORITY - 1);
        worker.start();
    }

    private Bitmap decodeNeoPreview(Uri previewsUri, String setId) throws IOException {
        if (previewsUri == null) return null;
        String baseName = setId.toLowerCase(Locale.ROOT);
        File cacheDirectory = getNeoPreviewCacheDirectory(previewsUri);
        File completeMarker = new File(cacheDirectory, ".complete");

        // Once extraction finishes, previews are simple local file reads. This
        // avoids reopening and decompressing the entire ZIP for every selection.
        if (isCurrentNeoPreviewCache(cacheDirectory)) {
            File webp = new File(cacheDirectory, baseName + ".webp");
            if (webp.isFile()) {
                Bitmap result = decodeSampledBitmapFile(webp, 720, 504);
                if (result != null) return result;
            }
            File png = new File(cacheDirectory, baseName + ".png");
            if (png.isFile()) {
                Bitmap result = decodeSampledBitmapFile(png, 720, 504);
                if (result != null) return result;
            }
            File bmp = new File(cacheDirectory, baseName + ".bmp");
            return bmp.isFile() ? decodeSampledBitmapFile(bmp, 720, 504) : null;
        }

        // First-run fallback: decode this selection directly while the
        // background extraction worker prepares the rest of the archive.
        String webpName = baseName + ".webp";
        String pngName = baseName + ".png";
        String bmpName = baseName + ".bmp";
        byte[] pngFallback = null;
        byte[] bmpFallback = null;
        try (InputStream input = getContentResolver().openInputStream(previewsUri);
             java.util.zip.ZipInputStream zip = input == null ? null
                     : new java.util.zip.ZipInputStream(input)) {
            if (zip == null) throw new IOException("Could not open previews ZIP.");
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory() || entry.getName().contains("/")
                        || entry.getName().contains("\\")) {
                    continue;
                }
                String entryName = entry.getName();
                if (webpName.equalsIgnoreCase(entryName)) {
                    byte[] bytes = readZipEntryLimited(zip, MAX_PREVIEW_IMAGE_BYTES);
                    Bitmap webp = decodeBitmapBytes(bytes, 720, 504);
                    if (webp != null) return webp;
                } else if (pngName.equalsIgnoreCase(entryName) && pngFallback == null) {
                    pngFallback = readZipEntryLimited(zip, MAX_PREVIEW_IMAGE_BYTES);
                } else if (bmpName.equalsIgnoreCase(entryName) && bmpFallback == null) {
                    bmpFallback = readZipEntryLimited(zip, MAX_PREVIEW_IMAGE_BYTES);
                }
            }
        }
        if (pngFallback != null) return decodeBitmapBytes(pngFallback, 720, 504);
        return bmpFallback == null ? null : decodeBitmapBytes(bmpFallback, 720, 504);
    }

    private Bitmap decodeSampledBitmapFile(File file, int maxWidth, int maxHeight) {
        if (file == null || !file.isFile()) return null;
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".bmp")) {
            try (InputStream input = new FileInputStream(file)) {
                return decodeBmpBytes(readZipEntryLimited(input, MAX_PREVIEW_IMAGE_BYTES),
                        maxWidth, maxHeight);
            } catch (IOException ignored) {
                return null;
            }
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, maxWidth, maxHeight);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private File getNeoPreviewCacheDirectory(Uri previewsUri) throws IOException {
        if (previewsUri == null) throw new IOException("No previews ZIP is selected.");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(previewsUri.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder("archive-");
            for (byte value : digest) {
                name.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            }
            return new File(new File(getCacheDir(), "neolith-previews"), name.toString());
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IOException("SHA-256 is unavailable for the preview cache.", exception);
        }
    }

    private void prepareNeoPreviewCacheAsync(Uri previewsUri) {
        if (previewsUri == null) return;
        final File cacheDirectory;
        try {
            cacheDirectory = getNeoPreviewCacheDirectory(previewsUri);
        } catch (IOException exception) {
            Log.w("Geolith", "Could not create preview cache path.", exception);
            return;
        }
        if (isCurrentNeoPreviewCache(cacheDirectory)) return;
        File oldMarker = new File(cacheDirectory, ".complete");
        if (oldMarker.exists()) deleteNeoPreviewDirectory(cacheDirectory);

        String cacheKey = previewsUri.toString();
        if (!previewCachePreparing.add(cacheKey)) return;

        Thread worker = new Thread(() -> {
            try {
                int count = extractNeoPreviewArchive(previewsUri, cacheDirectory);
                Log.i("Geolith", "Preview cache ready: " + count + " images.");
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && neoSelectedGame != null) {
                        loadNeoPreview(neoSelectedGame);
                    }
                });
            } catch (Exception exception) {
                Log.w("Geolith", "Preview archive extraction failed.", exception);
            } finally {
                previewCachePreparing.remove(cacheKey);
            }
        }, "Geolith-PreviewCache");
        worker.setPriority(Thread.NORM_PRIORITY - 1);
        worker.start();
    }

    private int extractNeoPreviewArchive(Uri previewsUri, File cacheDirectory)
            throws IOException {
        File parent = cacheDirectory.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Could not create the preview cache directory.");
        }

        File staging = new File(parent, cacheDirectory.getName() + ".tmp");
        deleteNeoPreviewDirectory(staging);
        if (!staging.mkdirs()) {
            throw new IOException("Could not create the temporary preview cache.");
        }

        int extracted = 0;
        int imageEntriesSeen = 0;
        long totalBytes = 0L;
        byte[] buffer = new byte[32 * 1024];

        try {
            try (InputStream input = getContentResolver().openInputStream(previewsUri);
                 java.util.zip.ZipInputStream zip = input == null ? null
                         : new java.util.zip.ZipInputStream(input)) {
                if (zip == null) throw new IOException("Could not open the previews ZIP.");

                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    String entryName = entry.getName();
                    if (entryName.contains("/") || entryName.contains("\\")) continue;

                    String lowerName = entryName.toLowerCase(Locale.ROOT);
                    if (!lowerName.matches("[a-z0-9][a-z0-9._-]*\\.(webp|png|bmp)$")) {
                        continue;
                    }
                    imageEntriesSeen++;
                    if (imageEntriesSeen > MAX_PREVIEW_ARCHIVE_FILES) {
                        throw new IOException("The previews ZIP contains too many images.");
                    }

                    File destination = new File(staging, lowerName);
                    long entryBytes = 0L;
                    boolean oversized = false;
                    try (BufferedOutputStream output = new BufferedOutputStream(
                            new FileOutputStream(destination))) {
                        int amount;
                        while ((amount = zip.read(buffer)) != -1) {
                            entryBytes += amount;
                            totalBytes += amount;
                            if (totalBytes > MAX_PREVIEW_CACHE_BYTES) {
                                throw new IOException("The previews ZIP exceeds the 256 MB cache limit.");
                            }
                            if (entryBytes <= MAX_PREVIEW_IMAGE_BYTES) {
                                output.write(buffer, 0, amount);
                            } else {
                                oversized = true;
                            }
                        }
                        output.flush();
                    }

                    if (oversized || entryBytes == 0L) {
                        destination.delete();
                    } else {
                        extracted++;
                    }
                }
            }

            if (extracted == 0) {
                throw new IOException("No top-level PNG, WebP or BMP previews were found.");
            }

            File marker = new File(staging, ".complete");
            try (FileOutputStream output = new FileOutputStream(marker)) {
                output.write(("2:" + extracted).getBytes(StandardCharsets.UTF_8));
                output.flush();
            }

            deleteNeoPreviewDirectory(cacheDirectory);
            if (!staging.renameTo(cacheDirectory)) {
                throw new IOException("Could not finalize the preview cache directory.");
            }
            return extracted;
        } catch (IOException exception) {
            deleteNeoPreviewDirectory(staging);
            throw exception;
        }
    }

    private boolean deleteNeoPreviewDirectory(File file) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteNeoPreviewDirectory(child);
            }
        }
        return file.delete();
    }

    private byte[] readZipEntryLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int count;
        int total = 0;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new IOException("Preview image is too large.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    /**
     * Android's BitmapFactory support for BMP varies by platform. Decode the
     * common uncompressed Windows BMP formats here so BMP thumbnails work on
     * every supported Android version without an additional image library.
     */
    private Bitmap decodeBmpBytes(byte[] bytes, int maxWidth, int maxHeight) {
        if (bytes == null || bytes.length < 54
                || bytes[0] != 'B' || bytes[1] != 'M') return null;

        int pixelOffset = readBmpInt(bytes, 10);
        int dibSize = readBmpInt(bytes, 14);
        if (dibSize < 40 || 14L + dibSize > bytes.length) return null;

        int width = readBmpInt(bytes, 18);
        int signedHeight = readBmpInt(bytes, 22);
        int planes = readBmpShort(bytes, 26);
        int bitsPerPixel = readBmpShort(bytes, 28);
        int compression = readBmpInt(bytes, 30);
        if (width <= 0 || signedHeight == 0 || signedHeight == Integer.MIN_VALUE
                || planes != 1 || compression != 0
                || (bitsPerPixel != 8 && bitsPerPixel != 16
                && bitsPerPixel != 24 && bitsPerPixel != 32)) {
            return null;
        }

        int height = Math.abs(signedHeight);
        boolean topDown = signedHeight < 0;
        long rowStride = ((((long) width * bitsPerPixel) + 31L) / 32L) * 4L;
        if (pixelOffset < 14L + dibSize || pixelOffset > bytes.length
                || rowStride <= 0L
                || rowStride > ((long) bytes.length - pixelOffset) / height) return null;

        int[] palette = null;
        if (bitsPerPixel == 8) {
            int colorsUsed = readBmpInt(bytes, 46);
            int paletteCount = colorsUsed > 0 ? colorsUsed : 256;
            if (paletteCount < 1 || paletteCount > 256
                    || 14L + dibSize + paletteCount * 4L > pixelOffset) return null;
            palette = new int[paletteCount];
            int paletteOffset = 14 + dibSize;
            for (int i = 0; i < paletteCount; i++) {
                int offset = paletteOffset + i * 4;
                palette[i] = Color.rgb(bytes[offset + 2] & 0xff,
                        bytes[offset + 1] & 0xff, bytes[offset] & 0xff);
            }
        }

        double scale = Math.min(1.0, Math.min(
                maxWidth / (double) width, maxHeight / (double) height));
        int outputWidth = Math.max(1, (int) Math.round(width * scale));
        int outputHeight = Math.max(1, (int) Math.round(height * scale));
        int[] pixels = new int[outputWidth * outputHeight];

        for (int y = 0; y < outputHeight; y++) {
            int sourceY = (int) ((long) y * height / outputHeight);
            int storedY = topDown ? sourceY : height - 1 - sourceY;
            int rowOffset = (int) (pixelOffset + (long) storedY * rowStride);
            for (int x = 0; x < outputWidth; x++) {
                int sourceX = (int) ((long) x * width / outputWidth);
                int red, green, blue;
                if (bitsPerPixel == 8) {
                    int index = bytes[rowOffset + sourceX] & 0xff;
                    if (index >= palette.length) return null;
                    int color = palette[index];
                    red = Color.red(color);
                    green = Color.green(color);
                    blue = Color.blue(color);
                } else if (bitsPerPixel == 16) {
                    int value = readBmpShort(bytes, rowOffset + sourceX * 2);
                    red = ((value >> 10) & 31) * 255 / 31;
                    green = ((value >> 5) & 31) * 255 / 31;
                    blue = (value & 31) * 255 / 31;
                } else {
                    int offset = rowOffset + sourceX * (bitsPerPixel / 8);
                    blue = bytes[offset] & 0xff;
                    green = bytes[offset + 1] & 0xff;
                    red = bytes[offset + 2] & 0xff;
                }
                pixels[y * outputWidth + x] = Color.rgb(red, green, blue);
            }
        }
        return Bitmap.createBitmap(pixels, outputWidth, outputHeight, Bitmap.Config.RGB_565);
    }

    private int readBmpInt(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff)
                | ((bytes[offset + 1] & 0xff) << 8)
                | ((bytes[offset + 2] & 0xff) << 16)
                | ((bytes[offset + 3] & 0xff) << 24);
    }

    private int readBmpShort(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private boolean isCurrentNeoPreviewCache(File cacheDirectory) {
        File marker = new File(cacheDirectory, ".complete");
        if (!marker.isFile()) return false;
        try (InputStream input = new FileInputStream(marker)) {
            return input.read() == '2' && input.read() == ':';
        } catch (IOException ignored) {
            return false;
        }
    }

    private Bitmap decodeBitmapBytes(byte[] bytes, int maxWidth, int maxHeight) {
        if (bytes != null && bytes.length >= 2 && bytes[0] == 'B' && bytes[1] == 'M') {
            return decodeBmpBytes(bytes, maxWidth, maxHeight);
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, maxWidth, maxHeight);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private Bitmap decodeSampledBitmap(Uri uri, int maxWidth, int maxHeight) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open selected image.");
            BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Selected image could not be decoded.");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, maxWidth, maxHeight);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not reopen selected image.");
            return BitmapFactory.decodeStream(input, null, options);
        }
    }

    private int calculateInSampleSize(int width, int height, int maxWidth, int maxHeight) {
        int sample = 1;
        while ((width / sample) > maxWidth * 2 || (height / sample) > maxHeight * 2) {
            sample *= 2;
        }
        return sample;
    }

    private final class NeoRagexScrollBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path triangle = new Path();
        private ScrollView scrollView;
        private float thumbTop;
        private float thumbHeight;
        private float dragOffset;
        private boolean dragging;

        NeoRagexScrollBar(android.content.Context context) {
            super(context);
            paint.setStyle(Paint.Style.FILL);
            arrowPaint.setColor(Color.WHITE);
            arrowPaint.setStyle(Paint.Style.FILL);
            setContentDescription("Fast game list scrolling");
        }

        void bind(ScrollView target) {
            scrollView = target;
            target.setOnScrollChangeListener((View view, int x, int y, int oldX, int oldY) ->
                    invalidate());
            target.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) ->
                    invalidate());
        }

        private int maxScroll() {
            if (scrollView == null || scrollView.getChildCount() == 0) return 0;
            return Math.max(0, scrollView.getChildAt(0).getHeight() - scrollView.getHeight());
        }

        private float arrowHeight() {
            return Math.min(dp(24), Math.max(dp(18), getHeight() * 0.07f));
        }

        private float trackTop() {
            return arrowHeight();
        }

        private float trackBottom() {
            return Math.max(trackTop(), getHeight() - arrowHeight());
        }

        private void calculateThumb() {
            float trackHeight = Math.max(1f, trackBottom() - trackTop());
            int max = maxScroll();
            if (max <= 0 || scrollView == null || scrollView.getHeight() <= 0) {
                thumbHeight = trackHeight;
                thumbTop = trackTop();
                return;
            }
            float ratio = scrollView.getHeight()
                    / (float) Math.max(scrollView.getHeight(),
                            scrollView.getChildAt(0).getHeight());
            thumbHeight = Math.max(dp(28), trackHeight * ratio);
            thumbHeight = Math.min(trackHeight, thumbHeight);
            float free = Math.max(0f, trackHeight - thumbHeight);
            thumbTop = trackTop() + free * (scrollView.getScrollY() / (float) max);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            if (width <= 0f || height <= 0f) return;

            float arrow = arrowHeight();
            paint.setColor(Color.rgb(222, 229, 246));
            canvas.drawRect(0, 0, width, height, paint);
            paint.setColor(Color.rgb(6, 91, 240));
            canvas.drawRect(0, 0, width, arrow, paint);
            canvas.drawRect(0, height - arrow, width, height, paint);

            paint.setColor(Color.rgb(0, 43, 170));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, paint);
            paint.setStyle(Paint.Style.FILL);
            drawArrow(canvas, width * 0.5f, arrow * 0.5f, true);
            drawArrow(canvas, width * 0.5f, height - arrow * 0.5f, false);

            calculateThumb();
            paint.setColor(Color.rgb(0, 88, 238));
            canvas.drawRect(dp(2), thumbTop + dp(1),
                    width - dp(2), thumbTop + thumbHeight - dp(1), paint);
            paint.setColor(Color.rgb(81, 157, 255));
            canvas.drawRect(dp(3), thumbTop + dp(2),
                    Math.max(dp(4), width * 0.36f),
                    thumbTop + thumbHeight - dp(2), paint);
            paint.setColor(Color.rgb(0, 39, 158));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            canvas.drawRect(dp(2), thumbTop + dp(1), width - dp(2),
                    thumbTop + thumbHeight - dp(1), paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawArrow(Canvas canvas, float centerX, float centerY, boolean up) {
            float halfW = dp(5);
            float halfH = dp(3);
            triangle.reset();
            if (up) {
                triangle.moveTo(centerX, centerY - halfH);
                triangle.lineTo(centerX - halfW, centerY + halfH);
                triangle.lineTo(centerX + halfW, centerY + halfH);
            } else {
                triangle.moveTo(centerX - halfW, centerY - halfH);
                triangle.lineTo(centerX + halfW, centerY - halfH);
                triangle.lineTo(centerX, centerY + halfH);
            }
            triangle.close();
            canvas.drawPath(triangle, arrowPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (scrollView == null || maxScroll() <= 0) return true;
            float y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    ViewParent downParent = getParent();
                    if (downParent != null) downParent.requestDisallowInterceptTouchEvent(true);
                    calculateThumb();
                    if (y < trackTop()) {
                        playNeoSound(NeoLithSynth.Kind.TICK);
                        scrollView.smoothScrollBy(0, -dp(34));
                    } else if (y > trackBottom()) {
                        playNeoSound(NeoLithSynth.Kind.TICK);
                        scrollView.smoothScrollBy(0, dp(34));
                    } else if (y >= thumbTop && y <= thumbTop + thumbHeight) {
                        dragging = true;
                        dragOffset = y - thumbTop;
                    } else {
                        int page = Math.max(dp(80), scrollView.getHeight() - dp(40));
                        scrollView.smoothScrollBy(0, y < thumbTop ? -page : page);
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        float trackHeight = Math.max(1f, trackBottom() - trackTop());
                        float free = Math.max(1f, trackHeight - thumbHeight);
                        float newTop = Math.max(trackTop(),
                                Math.min(trackBottom() - thumbHeight, y - dragOffset));
                        float fraction = (newTop - trackTop()) / free;
                        scrollView.scrollTo(0, Math.round(maxScroll() * fraction));
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    ViewParent upParent = getParent();
                    if (upParent != null) upParent.requestDisallowInterceptTouchEvent(false);
                    performClick();
                    return true;
                default:
                    return true;
            }
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }
    }

    private final class NeoLithBackgroundView extends View {
        private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG
                | Paint.DITHER_FLAG);
        private final RectF destination = new RectF();
        private Bitmap bitmap;
        private int pageWidth;
        private int pageScroll;

        NeoLithBackgroundView(android.content.Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        void setPageWidth(int width) {
            pageWidth = Math.max(1, width);
            invalidate();
        }

        void setPageScroll(int scrollX, int width) {
            if (width > 0) pageWidth = width;
            pageScroll = Math.max(0, scrollX);
            invalidate();
        }

        void setBitmap(Bitmap next) {
            Bitmap previous = bitmap;
            bitmap = next;
            invalidate();
            if (previous != null && previous != next && !previous.isRecycled()) {
                previous.recycle();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(Color.rgb(2, 5, 22));
            Bitmap current = bitmap;
            if (current == null || current.isRecycled()
                    || getWidth() <= 0 || getHeight() <= 0) {
                return;
            }

            // Treat the two pages as one wide canvas. Center-crop the selected
            // image across that canvas, then reveal its next section as OPTIONS
            // slides into view. Landscape images therefore behave like a panorama.
            float virtualWidth = Math.max(getWidth() * 2f, pageWidth * 2f);
            float scale = Math.max(virtualWidth / current.getWidth(),
                    getHeight() / (float) current.getHeight());
            float drawnWidth = current.getWidth() * scale;
            float drawnHeight = current.getHeight() * scale;
            float left = (virtualWidth - drawnWidth) * 0.5f - pageScroll;
            float top = (getHeight() - drawnHeight) * 0.5f;
            destination.set(left, top, left + drawnWidth, top + drawnHeight);
            canvas.drawBitmap(current, null, destination, imagePaint);
        }
    }

    private final class NeoRagexPager extends HorizontalScrollView {
        private float downX;
        private float downY;
        private int pageWidth;

        NeoRagexPager(android.content.Context context) {
            super(context);
            setSmoothScrollingEnabled(true);
        }

        void setPageWidth(int width) {
            pageWidth = Math.max(1, width);
        }

        int getPageWidth() {
            return pageWidth;
        }

        @Override
        protected void onScrollChanged(int left, int top, int oldLeft, int oldTop) {
            super.onScrollChanged(left, top, oldLeft, oldTop);
            if (neoBackgroundImage != null) {
                neoBackgroundImage.setPageScroll(left, pageWidth);
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (Math.abs(dx) > dp(14) && Math.abs(dx) > Math.abs(dy)) {
                    return true;
                }
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX;
                int target;
                if (Math.abs(dx) > dp(48)) {
                    target = dx < 0 ? 1 : 0;
                } else {
                    target = getScrollX() >= pageWidth / 2 ? 1 : 0;
                }
                smoothScrollTo(target * pageWidth, 0);
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    private void showDefaultSkinPicker() {
        String[] skins = {"Classic", "Neon"};
        int checked = "neon".equals(selectedSkin) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("SKIN")
                .setSingleChoiceItems(skins, checked, (dialog, which) -> {
                    selectedSkin = which == 1 ? "neon" : "classic";
                    getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                            .edit().putString(PREF_UI_SKIN, selectedSkin).apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void showDefaultModePicker() {
        String[] modes = {"Auto", "Light", "Dark"};
        int checked = "light".equals(selectedThemeMode) ? 1
                : ("dark".equals(selectedThemeMode) ? 2 : 0);
        new AlertDialog.Builder(this)
                .setTitle("MODE")
                .setSingleChoiceItems(modes, checked, (dialog, which) -> {
                    selectedThemeMode = which == 1 ? "light"
                            : (which == 2 ? "dark" : "auto");
                    getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                            .edit().putString(PREF_THEME_MODE, selectedThemeMode).apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void openNeoThemeAssetPicker(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(requestCode == REQUEST_SELECT_NEO_PREVIEWS
                ? "application/zip" : "image/*");
        if (requestCode == REQUEST_SELECT_NEO_BACKGROUND) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES,
                    new String[] {"image/png", "image/webp"});
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception exception) {
            Toast.makeText(this, "Could not open the file picker: "
                    + exception.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private Uri getSavedNeoThemeAsset(String preferenceKey) {
        String value = getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getString(preferenceKey, null);
        if (value == null || value.trim().isEmpty()) return null;
        try {
            return Uri.parse(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void updateNeoThemeAssetLabels() {
        if (neoPreviewsStatus != null) {
            Uri uri = getSavedNeoThemeAsset(PREF_NEO_PREVIEWS_URI);
            neoPreviewsStatus.setText(uri == null ? "No ZIP selected"
                    : getDocumentDisplayName(uri));
        }
        if (neoBackgroundStatus != null) {
            Uri uri = getSavedNeoThemeAsset(PREF_NEO_BACKGROUND_URI);
            File storedBackground = getSavedNeoBackgroundFile(uri);
            neoBackgroundStatus.setText(uri == null ? "No background selected"
                    : (storedBackground != null
                            ? "Stored in app • " + storedBackground.getName()
                            : getDocumentDisplayName(uri)));
        }
    }

    private String getDocumentDisplayName(Uri uri) {
        if (uri == null) return "Not selected";
        try (Cursor cursor = getContentResolver().query(uri,
                new String[] {android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                        android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        String tail = uri.getLastPathSegment();
        return tail == null ? "Selected file" : tail;
    }

    private void saveNeoThemeAsset(Uri uri, int grantedFlags, int requestCode)
            throws IOException {
        if (uri == null) throw new IOException("Android returned an empty file location.");

        String preferenceKey;
        Uri savedUri;
        if (requestCode == REQUEST_SELECT_NEO_PREVIEWS) {
            String displayName = getDocumentDisplayName(uri);
            String lowerName = displayName.toLowerCase(Locale.ROOT);
            String mimeType = getContentResolver().getType(uri);
            boolean zipName = lowerName.endsWith(".zip");
            boolean zipMime = mimeType != null
                    && mimeType.toLowerCase(Locale.ROOT).contains("zip");
            if (!zipName && !zipMime) {
                throw new IOException("Choose a ZIP file containing the game previews.");
            }
            validatePreviewZip(uri);

            int persistableFlags = grantedFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (persistableFlags == 0) {
                throw new IOException("Android did not grant persistent read access to the previews ZIP.");
            }
            getContentResolver().takePersistableUriPermission(uri, persistableFlags);
            preferenceKey = PREF_NEO_PREVIEWS_URI;
            savedUri = uri;
        } else {
            // Copy the selected image into app-private storage immediately.
            // The app will not depend on the external provider URI at startup.
            File storedBackground = copyNeoBackgroundToAppStorage(uri);
            invalidateNeoBackgroundBitmapForReplacement();
            preferenceKey = PREF_NEO_BACKGROUND_URI;
            savedUri = Uri.fromFile(storedBackground);
        }

        Uri previous = getSavedNeoThemeAsset(preferenceKey);
        getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .edit().putString(preferenceKey, savedUri.toString()).apply();

        if (requestCode == REQUEST_SELECT_NEO_PREVIEWS) {
            prepareNeoPreviewCacheAsync(savedUri);
        }
        // Older app versions stored a provider URI for the wallpaper. Release
        // that grant now that the replacement is safely inside app storage.
        if (previous != null && !previous.equals(savedUri)
                && "content".equalsIgnoreCase(previous.getScheme())) {
            try {
                getContentResolver().releasePersistableUriPermission(previous,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
        }
    }

    private void validatePreviewZip(Uri uri) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(uri);
             java.util.zip.ZipInputStream zip = input == null ? null
                     : new java.util.zip.ZipInputStream(input)) {
            if (zip == null) throw new IOException("Could not open the previews ZIP.");
            if (zip.getNextEntry() == null) {
                throw new IOException("The previews ZIP is empty or unreadable.");
            }
        } catch (SecurityException exception) {
            throw new IOException("Android did not grant access to the previews ZIP.", exception);
        }
    }

    /**
     * Copies a selected PNG or WebP wallpaper to private app storage and
     * atomically replaces the previous cached wallpaper.
     */
    private File copyNeoBackgroundToAppStorage(Uri sourceUri) throws IOException {
        String extension = validateNeoBackgroundImage(sourceUri);
        File directory = new File(getFilesDir(), "neolith-theme");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the NeoLith wallpaper folder.");
        }

        File temporary = new File(directory, "background-" + System.nanoTime() + ".tmp");
        File destination = new File(directory, "background." + extension);
        try {
            try (InputStream input = getContentResolver().openInputStream(sourceUri);
                 OutputStream output = new BufferedOutputStream(new FileOutputStream(temporary))) {
                if (input == null) throw new IOException("Could not reopen the selected wallpaper.");
                byte[] buffer = new byte[16 * 1024];
                int amount;
                while ((amount = input.read(buffer)) != -1) {
                    output.write(buffer, 0, amount);
                }
                output.flush();
            }

            validateNeoBackgroundImageFile(temporary);
            try {
                Files.move(temporary.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            File otherFormat = new File(directory,
                    "background." + ("png".equals(extension) ? "webp" : "png"));
            if (otherFormat.exists()) otherFormat.delete();
            return destination;
        } catch (IOException | RuntimeException exception) {
            temporary.delete();
            if (exception instanceof IOException) throw (IOException) exception;
            throw new IOException("Could not store the NeoLith wallpaper.", exception);
        }
    }

    /** Returns the detected file extension after checking the real image signature. */
    private String validateNeoBackgroundImage(Uri uri) throws IOException {
        byte[] header = new byte[12];
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open the background image.");
            int offset = 0;
            while (offset < header.length) {
                int amount = input.read(header, offset, header.length - offset);
                if (amount < 0) break;
                offset += amount;
            }
        }
        boolean png = (header[0] & 0xff) == 0x89
                && header[1] == 'P' && header[2] == 'N' && header[3] == 'G'
                && header[4] == 0x0d && header[5] == 0x0a
                && header[6] == 0x1a && header[7] == 0x0a;
        boolean webp = header[0] == 'R' && header[1] == 'I'
                && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E'
                && header[10] == 'B' && header[11] == 'P';
        if (!png && !webp) {
            throw new IOException("Choose a valid PNG or WebP image for the NeoLith background.");
        }

        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not reopen the background image.");
            android.graphics.BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("The selected background image could not be decoded.");
        }
        return png ? "png" : "webp";
    }

    private void validateNeoBackgroundImageFile(File file) throws IOException {
        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("The copied background image could not be decoded.");
        }
    }

    /**
     * Forces the next wallpaper load to decode a replaced local file even when
     * the URI remains the same (for example, replacing background.webp by
     * selecting another WebP image).
     */
    private void invalidateNeoBackgroundBitmapForReplacement() {
        synchronized (this) {
            ++neoBackgroundRequestId;
            neoBackgroundLoadInProgress = false;
            neoBackgroundRequestedUri = null;
            neoBackgroundLoadedUri = null;
            // Keep the currently displayed bitmap until the replacement has
            // decoded; NeoLithBackgroundView recycles it when the new one wins.
        }
    }

    private File getSavedNeoBackgroundFile(Uri uri) {
        if (uri == null || !"file".equalsIgnoreCase(uri.getScheme())
                || uri.getPath() == null) return null;
        try {
            File candidate = new File(uri.getPath()).getCanonicalFile();
            File directory = new File(getFilesDir(), "neolith-theme").getCanonicalFile();
            String directoryPath = directory.getPath() + File.separator;
            if (!candidate.getPath().startsWith(directoryPath) || !candidate.isFile()) {
                return null;
            }
            return candidate;
        } catch (IOException ignored) {
            return null;
        }
    }

    /** Decodes a local PNG/WebP wallpaper while preserving PNG transparency. */
    private Bitmap decodeNeoBackgroundFile(File file, int maxWidth, int maxHeight) {
        if (file == null || !file.isFile()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, maxWidth, maxHeight);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }


    private void showReplayWindow() {
        if (replayDialog != null && replayDialog.isShowing()) {
            return;
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(6), dp(4), dp(6), dp(4));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button importButton = createButton("IMPORT", true);
        importButton.setOnClickListener(view -> openReplayPicker());
        Button refreshButton = createButton("REFRESH", false);
        refreshButton.setOnClickListener(view -> refreshReplayLibrary());
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                0, dp(46), 1f);
        actionParams.setMargins(0, 0, dp(5), dp(8));
        actions.addView(importButton, actionParams);
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(
                0, dp(46), 1f);
        refreshParams.setMargins(dp(5), 0, 0, dp(8));
        actions.addView(refreshButton, refreshParams);
        content.addView(actions);

        replayLibraryStatus = new TextView(this);
        replayLibraryStatus.setTextColor(secondaryText);
        replayLibraryStatus.setTextSize(12);
        replayLibraryStatus.setPadding(dp(2), dp(2), dp(2), dp(8));
        content.addView(replayLibraryStatus);

        replayList = new LinearLayout(this);
        replayList.setOrientation(LinearLayout.VERTICAL);
        ScrollView replayScroll = new ScrollView(this);
        replayScroll.setFillViewport(false);
        replayScroll.setVerticalScrollBarEnabled(true);
        replayScroll.setScrollbarFadingEnabled(false);
        replayScroll.addView(replayList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int screenHeightDp = Math.round(
                getResources().getDisplayMetrics().heightPixels
                        / getResources().getDisplayMetrics().density);
        int replayListHeightDp = Math.max(160, Math.min(340,
                Math.round(screenHeightDp * 0.45f)));
        content.addView(replayScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(replayListHeightDp)));

        replayDialog = new AlertDialog.Builder(this)
                .setTitle("REPLAYS")
                .setView(content)
                .setNegativeButton("CLOSE", null)
                .create();
        replayDialog.setOnDismissListener(dialog -> {
            replayDialog = null;
            replayList = null;
            replayLibraryStatus = null;
        });
        replayDialog.show();
        refreshReplayLibrary();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && "neoragex".equals(selectedMainTheme)) {
            applySystemBarColors();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if ("neoragex".equals(selectedMainTheme)) {
            applySystemBarColors();
        }
        if (replayDialog != null && replayDialog.isShowing()) {
            refreshReplayLibrary();
        }
        if (romList != null && !folderPickerInProgress) {
            refreshRomLibrary();
        }
        if ("neoragex".equals(selectedMainTheme) && neoBackgroundImage != null
                && (neoBackgroundBitmap == null || neoBackgroundBitmap.isRecycled())) {
            loadNeoRagexBackground();
        }
    }

    private void refreshReplayLibrary() {
        if (replayList == null || replayLibraryStatus == null) return;

        replayLibraryStatus.setText("Loading Replay Library…");
        Thread worker = new Thread(() -> {
            List<File> files = null;
            String error = null;
            try {
                files = new ReplayStore(getApplicationContext()).list();
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }

            final List<File> loadedFiles = files;
            final String loadError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()
                        || replayDialog == null || !replayDialog.isShowing()
                        || replayList == null || replayLibraryStatus == null) return;
                replayList.removeAllViews();
                if (loadError != null) {
                    replayLibraryStatus.setText("Replay Library unavailable.");
                    addInfoCard(replayList, "Could not load Replays", loadError);
                    return;
                }
                int count = loadedFiles == null ? 0 : loadedFiles.size();
                replayLibraryStatus.setText(count + " Replay file(s)");
                if (count == 0) {
                    addInfoCard(replayList, "No Replays yet",
                            "Start a game, press REC, play, then press STOP. The completed .ngreplay file will appear here.");
                    return;
                }
                for (File file : loadedFiles) addReplayRow(file);
            });
        }, "Geolith-replay-library");
        worker.start();
    }

    private void addReplayRow(File file) {
        LinearLayout card = createCard();

        TextView title = new TextView(this);
        title.setText(file.getName());
        title.setTextColor(primaryText);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView details = new TextView(this);
        details.setText(String.format(Locale.US, "%.1f KB • Tap to validate and view Replay details",
                file.length() / 1024.0));
        details.setTextColor(secondaryText);
        details.setTextSize(12);
        details.setPadding(0, dp(5), 0, 0);
        card.addView(details);

        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(view -> loadReplayDetails(file));
        addCardTo(replayList, card);
    }

    private void loadReplayDetails(File file) {
        Toast.makeText(this, "Validating Replay…", Toast.LENGTH_SHORT).show();
        Thread worker = new Thread(() -> {
            ReplayRecording replay = null;
            String error = null;
            try {
                replay = ReplayCodec.read(file);
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final ReplayRecording loadedReplay = replay;
            final String loadError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (loadError != null) {
                    new AlertDialog.Builder(this)
                            .setTitle("Invalid Replay")
                            .setMessage(loadError)
                            .setPositiveButton("OK", null)
                            .show();
                } else {
                    showReplayDetails(file, loadedReplay);
                }
            });
        }, "Geolith-replay-details");
        worker.start();
    }

    private void showReplayDetails(File file, ReplayRecording replay) {
        ReplayRecording.Metadata metadata = replay.getMetadata();
        StringBuilder details = new StringBuilder();
        details.append(metadata.getSystemType().toUpperCase(Locale.ROOT))
                .append(" / ").append(metadata.getRegion().toUpperCase(Locale.ROOT))
                .append("\n").append(replay.getFrameCount()).append(" frames • ")
                .append(String.format(Locale.US, "%.1f seconds", replay.getDurationSeconds()))
                .append("\n").append(replay.getEvents().size()).append(" input changes");
        if (replay.isBranch()) {
            ReplayRecording.BranchInfo branch = replay.getBranchInfo();
            details.append("\n\nTAS branch")
                    .append("\nSource frame: ").append(branch.getSourceFrame())
                    .append("\nSource Replay SHA-256: ")
                    .append(branch.getSourceReplaySha256());
        }

        new AlertDialog.Builder(this)
                .setTitle(metadata.getGameId().toUpperCase(Locale.ROOT)
                        + (replay.isBranch() ? " • TAS BRANCH" : ""))
                .setMessage(details.toString())
                .setPositiveButton("Play Replay",
                        (dialog, which) -> launchReplay(file, replay))
                .setNeutralButton("Export",
                        (dialog, which) -> beginReplayExport(file))
                .setNegativeButton("Delete",
                        (dialog, which) -> confirmDeleteReplay(file))
                .show();
    }

    private void launchReplay(File replayFile, ReplayRecording replay) {
        Toast.makeText(this, "Preparing Replay and checking its ROM/BIOS…",
                Toast.LENGTH_SHORT).show();
        Thread worker = new Thread(() -> {
            File rom = null;
            Uri bios = null;
            String preparedRegion = null;
            String error = null;
            try {
                ReplayRecording.Metadata metadata = replay.getMetadata();
                rom = findRomForReplay(metadata);
                bios = findBiosUriForSystem(metadata.getSystemType());
                preparedRegion = inspectBiosRegion(bios, metadata.getSystemType());
                if (!preparedRegion.equalsIgnoreCase(metadata.getRegion())) {
                    throw new IOException("Replay requires BIOS region " + metadata.getRegion()
                            + ", but the selected BIOS resolves to " + preparedRegion + ".");
                }
                getSaveDirectory();
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }

            final File matchedRom = rom;
            final Uri matchedBios = bios;
            final String resolvedRegion = preparedRegion;
            final String launchError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (launchError != null) {
                    new AlertDialog.Builder(this)
                            .setTitle("Could not play Replay")
                            .setMessage(launchError)
                            .setPositiveButton("OK", null)
                            .show();
                    return;
                }
                ReplayRecording.Metadata metadata = replay.getMetadata();
                Intent intent = new Intent(this, GeolithActivity.class);
                intent.putExtra(GeolithActivity.EXTRA_NEO_PATH, matchedRom.getAbsolutePath());
                intent.putExtra(GeolithActivity.EXTRA_SYSTEM_DIRECTORY,
                        new File(getCacheDir(), "geolith-live-bios").getAbsolutePath());
                intent.putExtra(GeolithActivity.EXTRA_SAVE_DIRECTORY,
                        new File(getFilesDir(), "geolith-saves").getAbsolutePath());
                intent.putExtra(GeolithActivity.EXTRA_SYSTEM_TYPE, metadata.getSystemType());
                intent.putExtra(GeolithActivity.EXTRA_REGION, resolvedRegion);
                intent.putExtra(GeolithActivity.EXTRA_BIOS_URI, matchedBios.toString());
                intent.putExtra(GeolithActivity.EXTRA_REPLAY_PATH, replayFile.getAbsolutePath());
                startActivity(intent);
            });
        }, "Geolith-replay-launch");
        worker.start();
    }

    private File findRomForReplay(ReplayRecording.Metadata metadata) throws IOException {
        File expected = new File(getConvertedDirectory(), metadata.getRomFileName());
        if (expected.isFile()
                && metadata.getRomSha256().equalsIgnoreCase(ReplayCodec.sha256File(expected))) {
            return expected;
        }

        File[] candidates = getConvertedDirectory().listFiles((directory, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(".neo"));
        if (candidates != null) {
            for (File candidate : candidates) {
                if (metadata.getRomSha256().equalsIgnoreCase(ReplayCodec.sha256File(candidate))) {
                    return candidate;
                }
            }
        }
        throw new IOException("The exact .NEO image used by this Replay is not in the Converted ROM Library. Import that image first.");
    }

    private void openReplayPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                "application/octet-stream",
                "application/x-geolith-replay"
        });
        startActivityForResult(intent, REQUEST_IMPORT_REPLAY);
    }

    private void importReplayFile(Uri uri) {
        if (replayLibraryStatus != null) {
            replayLibraryStatus.setText("Importing and validating Replay…");
        }
        Thread worker = new Thread(() -> {
            String error = null;
            String importedFileName = null;
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("The selected file could not be opened.");
                ReplayRecording replay = ReplayCodec.read(input);
                File saved = new ReplayStore(getApplicationContext()).save(replay);
                importedFileName = saved.getName();
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final String importError = error;
            final String savedName = importedFileName;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (importError == null) {
                    Toast.makeText(this, "Imported Replay: " + savedName,
                            Toast.LENGTH_LONG).show();
                    refreshReplayLibrary();
                } else {
                    if (replayLibraryStatus != null) {
                        replayLibraryStatus.setText("Replay import failed.");
                    }
                    Toast.makeText(this, "Could not import Replay: " + importError,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "Geolith-replay-import");
        worker.start();
    }

    private void beginReplayExport(File file) {
        pendingReplayExportFile = file;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, file.getName());
        startActivityForResult(intent, REQUEST_EXPORT_REPLAY);
    }

    private void writeReplayExport(Uri destination) {
        File source = pendingReplayExportFile;
        pendingReplayExportFile = null;
        if (source == null || !source.isFile()) {
            Toast.makeText(this, "Replay file is no longer available.", Toast.LENGTH_LONG).show();
            return;
        }
        Thread worker = new Thread(() -> {
            String error = null;
            try (InputStream input = new FileInputStream(source);
                 OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) throw new IOException("The selected destination could not be opened.");
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.flush();
            } catch (Exception exception) {
                error = exception.getMessage();
            }
            final String exportError = error;
            runOnUiThread(() -> {
                if (exportError == null) {
                    Toast.makeText(this, "Replay exported.", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Replay export failed: " + exportError,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "Geolith-replay-export");
        worker.start();
    }

    private void confirmDeleteReplay(File file) {
        new AlertDialog.Builder(this)
                .setTitle("Delete Replay?")
                .setMessage("This will permanently delete " + file.getName() + ".")
                .setPositiveButton("Delete", (dialog, which) -> deleteReplay(file))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deleteReplay(File file) {
        Thread worker = new Thread(() -> {
            String error = null;
            try {
                new ReplayStore(getApplicationContext()).delete(file);
            } catch (Exception exception) {
                error = exception.getMessage();
            }
            final String deleteError = error;
            runOnUiThread(() -> {
                if (deleteError == null) {
                    Toast.makeText(this, "Replay deleted.", Toast.LENGTH_SHORT).show();
                    refreshReplayLibrary();
                } else {
                    Toast.makeText(this, "Could not delete Replay: " + deleteError,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "Geolith-replay-delete");
        worker.start();
    }

    private void addInfoCard(LinearLayout parent, String heading, String description) {
        LinearLayout card = createCard();
        TextView title = new TextView(this);
        title.setText(heading);
        title.setTextColor(primaryText);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView details = new TextView(this);
        details.setText(description);
        details.setTextColor(secondaryText);
        details.setTextSize(13);
        details.setPadding(0, dp(6), 0, 0);
        card.addView(details);
        addCardTo(parent, card);
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(14), dp(15), dp(14));

        GradientDrawable background = new GradientDrawable();
        background.setColor(cardColor);
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), borderColor);
        card.setBackground(background);
        return card;
    }

    private Button createButton(String text, boolean primary) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? backgroundColor : primaryText);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), dp(8), dp(16), dp(8));

        GradientDrawable background = new GradientDrawable();
        background.setColor(primary ? accentColor : cardColor);
        background.setCornerRadius(dp(12));
        button.setBackground(background);
        return button;
    }

    private void addButtonTo(LinearLayout parent, Button button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(9);
        parent.addView(button, params);
    }

    private void addCardTo(LinearLayout parent, LinearLayout card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        parent.addView(card, params);
    }

    private boolean isSavedRomFolder(Uri expected) {
        Uri current = getSavedRomFolderUri();
        return expected == null ? current == null : expected.equals(current);
    }

    private Uri getSavedRomFolderUri() {
        String value = getPreferences(MODE_PRIVATE).getString("rom_folder_tree_uri", null);
        if (value == null || value.trim().isEmpty()) return null;
        try {
            return Uri.parse(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void openRomFolderPicker() {
        if (folderPickerInProgress) return;
        folderPickerInProgress = true;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_SELECT_ROM_FOLDER);
        } catch (Exception exception) {
            folderPickerInProgress = false;
            Toast.makeText(this, "Could not open the folder picker: "
                    + exception.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void saveSelectedRomFolder(Uri treeUri, int grantedFlags) throws IOException {
        if (treeUri == null) throw new IOException("Android returned an empty folder location.");
        int persistableFlags = grantedFlags
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if ((persistableFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            persistableFlags |= Intent.FLAG_GRANT_READ_URI_PERMISSION;
        }

        synchronized (romFolderLock) {
            Uri previous = getSavedRomFolderUri();
            // Acquire and remember the new permission before releasing the old one.
            getContentResolver().takePersistableUriPermission(treeUri, persistableFlags);
            getPreferences(MODE_PRIVATE).edit()
                    .putString("rom_folder_tree_uri", treeUri.toString())
                    .apply();

            if (previous != null && !previous.equals(treeUri)) {
                try {
                    getContentResolver().releasePersistableUriPermission(previous,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (SecurityException ignored) {
                }
                clearConvertedNeoImages();
                Toast.makeText(this, "Previous folder's converted .NEO files were deleted.",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    private List<RomEntry> readRomFolder(Uri treeUri) throws IOException {
        if (treeUri == null) throw new IOException("Choose the folder containing your ROMs and BIOS ZIPs.");
        String rootDocumentId;
        try {
            rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (Exception exception) {
            throw new IOException("The saved ROM folder permission is no longer valid. Choose the folder again.", exception);
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, rootDocumentId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        ArrayList<RomEntry> result = new ArrayList<>();
        try (Cursor cursor = getContentResolver().query(
                childrenUri, projection, null, null, null)) {
            if (cursor == null) throw new IOException("Android could not list the selected ROM folder.");
            int idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            if (idIndex < 0 || nameIndex < 0) {
                throw new IOException("The selected folder provider returned incomplete file information.");
            }
            while (cursor.moveToNext()) {
                String name = cursor.getString(nameIndex);
                if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".zip")) continue;
                if (mimeIndex >= 0 && DocumentsContract.Document.MIME_TYPE_DIR.equals(
                        cursor.getString(mimeIndex))) continue;
                String documentId = cursor.getString(idIndex);
                if (documentId == null) continue;
                boolean bios = name.equalsIgnoreCase("neogeo.zip")
                        || name.equalsIgnoreCase("aes.zip");
                Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, documentId);
                result.add(new RomEntry(name, documentUri, bios));
            }
        } catch (SecurityException exception) {
            throw new IOException("Android no longer grants access to the selected ROM folder. Choose it again.", exception);
        } catch (IllegalArgumentException exception) {
            throw new IOException("The selected storage provider cannot list this folder.", exception);
        }
        result.sort(Comparator.comparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private List<GameCatalogEntry> readGameCatalog() throws IOException {
        if (!GeolithNative.load()) {
            throw new IOException("The Geolith/Lithogen ARM64 native libraries are unavailable.");
        }
        int count = GeolithNative.getLithogenGameCount();
        if (count <= 0) throw new IOException("The Geolith game catalog is empty.");

        ArrayList<GameCatalogEntry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String[] item = GeolithNative.getLithogenGameInfo(i);
            if (item == null || item.length < 3
                    || item[0] == null || item[0].trim().isEmpty()
                    || item[1] == null || item[1].trim().isEmpty()) {
                continue;
            }
            result.add(new GameCatalogEntry(
                    item[0].toLowerCase(Locale.ROOT), item[1],
                    item[2] == null || item[2].isEmpty() ? null : item[2]));
        }
        result.sort(Comparator.comparing(
                game -> game.title, String.CASE_INSENSITIVE_ORDER));
        if (result.isEmpty()) throw new IOException("No compatible games were returned by Lithogen.");
        return result;
    }

    private void refreshRomLibrary() {
        if (romList == null || libraryStatus == null) return;
        Uri treeUri = getSavedRomFolderUri();
        libraryStatus.setText("Loading Geolith game catalog…");

        Thread worker = new Thread(() -> {
            List<GameCatalogEntry> catalog = null;
            List<RomEntry> entries = new ArrayList<>();
            String catalogError = null;
            String folderError = null;
            try {
                catalog = readGameCatalog();
            } catch (Exception exception) {
                catalogError = exception.getMessage();
                if (catalogError == null || catalogError.trim().isEmpty()) {
                    catalogError = exception.getClass().getSimpleName();
                }
            }
            if (treeUri != null) {
                try {
                    entries = readRomFolder(treeUri);
                    // Ignore late results from a folder that has since been changed.
                    if (isSavedRomFolder(treeUri)) {
                        pruneOrphanedNeoImages(treeUri, entries);
                    }
                } catch (Exception exception) {
                    folderError = exception.getMessage();
                    if (folderError == null || folderError.trim().isEmpty()) {
                        folderError = exception.getClass().getSimpleName();
                    }
                }
            }

            final List<GameCatalogEntry> loadedCatalog = catalog;
            final List<RomEntry> loadedEntries = entries;
            final String loadCatalogError = catalogError;
            final String scanError = folderError;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!isSavedRomFolder(treeUri)) return;
                romList.removeAllViews();

                if (loadCatalogError != null) {
                    gameCatalog = new ArrayList<>();
                    currentRomEntries = new ArrayList<>();
                    libraryStatus.setText("Could not load the Geolith game catalog.");
                    if ("neoragex".equals(selectedMainTheme)) {
                        addNeoEmptyRow("CATALOG UNAVAILABLE");
                        addNeoEvent("Catalog error: " + loadCatalogError);
                    } else {
                        addInfoCard(romList, "Game catalog unavailable", loadCatalogError);
                        setRomListViewportHeight(1);
                    }
                    return;
                }

                gameCatalog = loadedCatalog == null
                        ? new ArrayList<>() : loadedCatalog;
                currentRomEntries = scanError == null
                        ? loadedEntries : new ArrayList<>();

                if (treeUri == null) {
                    folderStatus.setText("No folder selected. Choose the folder containing your ROM ZIPs and BIOS.");
                } else if (scanError != null) {
                    folderStatus.setText("Saved folder access is unavailable.");
                } else {
                    String folderName;
                    try {
                        folderName = DocumentsContract.getTreeDocumentId(treeUri);
                    } catch (Exception ignored) {
                        folderName = "Selected folder";
                    }
                    folderStatus.setText("Folder access saved • " + folderName);
                }

                renderRomCatalog();
                if (scanError != null) {
                    libraryStatus.setText("The catalog is available, but the ROM folder could not be read: "
                            + scanError);
                }
            });
        }, "Geolith-ROM-catalog-scan");
        worker.start();
    }

    private void renderRomCatalog() {
        if (romList == null || libraryStatus == null) return;
        if ("neoragex".equals(selectedMainTheme)) {
            renderNeoRagexCatalog();
            return;
        }
        romList.removeAllViews();

        if (gameCatalog.isEmpty()) {
            addInfoCard(romList, "No compatible games",
                    "The Geolith/Lithogen catalog could not be loaded.");
            setRomListViewportHeight(1);
            return;
        }

        String query = romSearch == null || romSearch.getText() == null
                ? "" : romSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        int visibleCount = 0;
        int availableCount = 0;
        int biosCount = 0;
        for (RomEntry entry : currentRomEntries) {
            if (entry.bios) biosCount++;
        }

        for (GameCatalogEntry game : gameCatalog) {
            RomEntry source = findRomEntryByName(game.setId + ".zip");
            File converted = getConvertedFile(game);
            boolean hasConvertedImage = converted.isFile();
            boolean available = hasConvertedImage || source != null;
            if (available) availableCount++;

            if (!query.isEmpty()
                    && !game.title.toLowerCase(Locale.ROOT).contains(query)
                    && !game.setId.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            addRomRow(game, source, converted, available);
            visibleCount++;
        }

        if (visibleCount == 0) {
            addInfoCard(romList, "No matching games",
                    "Try another game title or set name.");
            visibleCount = 1;
        }
        setRomListViewportHeight(visibleCount);
        libraryStatus.setText(gameCatalog.size() + " supported Neo Geo ROM sets • "
                + availableCount + " available in this folder • "
                + biosCount + " BIOS ZIP(s)");
    }

    private void setRomListViewportHeight(int itemCount) {
        if (romListScroll == null) return;
        ViewGroup.LayoutParams params = romListScroll.getLayoutParams();
        params.width = ViewGroup.LayoutParams.MATCH_PARENT;
        params.height = ViewGroup.LayoutParams.MATCH_PARENT;
        romListScroll.setLayoutParams(params);
    }

    private void addRomRow(GameCatalogEntry game, RomEntry source,
                           File converted, boolean available) {
        boolean converting = convertingRomSetIds.contains(game.setId);

        TextView name = new TextView(this);
        name.setText(game.title);
        name.setTextColor(available ? primaryText : secondaryText);
        name.setTextSize(16);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setMinHeight(dp(50));
        name.setPadding(dp(8), dp(7), dp(8), dp(7));
        name.setEnabled(available && !converting);
        name.setAlpha(available && !converting ? 1f : 0.52f);

        if (available && !converting) {
            name.setClickable(true);
            name.setFocusable(true);
            name.setOnClickListener(view -> {
                File currentImage = getConvertedFile(game);
                if (currentImage.isFile()) {
                    launchReadyRom(currentImage);
                } else if (source != null) {
                    convertRomFromFolder(game, source);
                }
            });
            name.setOnLongClickListener(view -> {
                File currentImage = getConvertedFile(game);
                if (!currentImage.isFile()) return false;
                showConvertedRomActions(game, currentImage);
                return true;
            });
        } else {
            name.setClickable(false);
            name.setFocusable(false);
            if (converting) name.setText(game.title + "  ·  …");
        }
        romList.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        View divider = new View(this);
        divider.setBackgroundColor(borderColor);
        romList.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private void renderNeoRagexCatalog() {
        renderNeoRagexCatalog(true);
    }

    private void renderNeoRagexCatalog(boolean announce) {
        if (romList == null) return;
        romList.removeAllViews();
        neoSelectedRomLabel = null;
        neoSelectedRomAvailable = false;
        if (gameCatalog.isEmpty()) {
            addNeoEmptyRow("CATALOG UNAVAILABLE");
            addNeoEvent("Game catalog unavailable");
            return;
        }

        if (neoSelectedGame == null || !containsGameSet(neoSelectedGame.setId)) {
            neoSelectedGame = gameCatalog.get(0);
            loadNeoPreview(neoSelectedGame);
        }

        updateNeoGameListHeading();

        int availableCount = 0;
        for (GameCatalogEntry game : gameCatalog) {
            RomEntry source = findRomEntryByName(game.setId + ".zip");
            File converted = getConvertedFile(game);
            boolean available = converted.isFile() || source != null;
            if (available) availableCount++;
            addNeoRagexGameRow(game, source, converted, available);
        }
        if (libraryStatus != null) {
            libraryStatus.setText(gameCatalog.size() + " supported Neo Geo ROM sets");
        }
        // The list is rebuilt on every selection and on resume; only report it
        // in EVENTS when something actually changed.
        String signature = gameCatalog.size() + "/" + availableCount;
        if (announce && neoEventsList != null && !signature.equals(neoCatalogAnnounced)) {
            neoCatalogAnnounced = signature;
            addNeoEvent("Game catalog ready: " + gameCatalog.size() + " sets");
        }
    }

    private void updateNeoGameListHeading() {
        if (neoGameListHeading == null) return;
        int selectedPosition = 0;
        if (neoSelectedGame != null) {
            for (int i = 0; i < gameCatalog.size(); i++) {
                if (neoSelectedGame.setId.equals(gameCatalog.get(i).setId)) {
                    selectedPosition = i + 1;
                    break;
                }
            }
        }
        String heading = "GAMELIST (" + selectedPosition + "/" + gameCatalog.size() + ")";
        neoGameListHeading.setText(NeoRageFontAtlas.styledText(heading));
    }

    private boolean containsGameSet(String setId) {
        if (setId == null) return false;
        for (GameCatalogEntry game : gameCatalog) {
            if (setId.equals(game.setId)) return true;
        }
        return false;
    }

    private void addNeoEmptyRow(String title) {
        TextView empty = neoLabel(title, 13, true);
        empty.setPadding(dp(8), dp(12), dp(8), dp(12));
        romList.addView(empty);
    }

    private void addNeoRagexGameRow(GameCatalogEntry game, RomEntry source,
                                    File converted, boolean available) {
        boolean converting = convertingRomSetIds.contains(game.setId);
        boolean selected = neoSelectedGame != null
                && neoSelectedGame.setId.equals(game.setId);

        // The whole row remains a touch target, but the yellow selection only
        // sits behind the ROM name instead of filling the list's full width.
        FrameLayout row = new FrameLayout(this);
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(game.title);
        row.setAlpha(converting ? 0.65f : 1f);

        TextView label = neoLabel(game.title, 14, selected || available);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setIncludeFontPadding(false);
        // Tight selection inset: none on the left or bottom, 1 dp on top/right.
        label.setPadding(0, dp(1), dp(1), 0);
        label.setBackgroundColor(selected ? NEO_YELLOW : Color.TRANSPARENT);
        label.setTextColor(selected ? Color.rgb(5, 8, 25)
                : (available ? primaryText : Color.rgb(162, 161, 168)));
        FrameLayout.LayoutParams labelParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        row.addView(label, labelParams);
        row.addOnLayoutChangeListener((view, left, top, right, bottom,
                                       oldLeft, oldTop, oldRight, oldBottom) -> {
            int maxLabelWidth = Math.max(dp(48), right - left - dp(12));
            if (label.getMaxWidth() != maxLabelWidth) label.setMaxWidth(maxLabelWidth);
        });
        if (selected) {
            neoSelectedRomLabel = label;
            neoSelectedRomAvailable = available;
        }

        row.setOnClickListener(view -> {
            boolean isCurrentlySelected = neoSelectedGame != null
                    && game.setId.equals(neoSelectedGame.setId);
            if (isCurrentlySelected) {
                playNeoSound(NeoLithSynth.Kind.CLICK);
                if (convertingRomSetIds.contains(game.setId)) {
                    Toast.makeText(this, "This game is already being converted.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                File currentImage = getConvertedFile(game);
                if (currentImage.isFile()) {
                    addNeoEvent("Launching " + game.title);
                    launchReadyRom(currentImage);
                } else if (source != null) {
                    addNeoEvent("Converting " + game.title);
                    convertRomFromFolder(game, source);
                } else {
                    Toast.makeText(this, "The ROM ZIP for this game is not available.",
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }

            playNeoSound(NeoLithSynth.Kind.TICK);

            // Restore only the previous label, then highlight this one.
            // No rows are removed, recreated, or re-scanned during selection.
            if (neoSelectedRomLabel != null) {
                neoSelectedRomLabel.setBackgroundColor(Color.TRANSPARENT);
                neoSelectedRomLabel.setTextColor(neoSelectedRomAvailable
                        ? primaryText : Color.rgb(162, 161, 168));
                neoSelectedRomLabel.setTypeface(Typeface.create(
                        Typeface.MONOSPACE,
                        neoSelectedRomAvailable ? Typeface.BOLD : Typeface.NORMAL));
            }

            neoSelectedGame = game;
            label.setBackgroundColor(NEO_YELLOW);
            label.setTextColor(Color.rgb(5, 8, 25));
            label.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            neoSelectedRomLabel = label;
            neoSelectedRomAvailable = available;

            updateNeoGameListHeading();
            loadNeoPreview(game);
            addNeoEvent("Selected " + game.title);
        });
        row.setOnLongClickListener(view -> {
            if (converted != null && converted.isFile()) {
                showConvertedRomActions(game, converted);
                return true;
            }
            return false;
        });
        // Keep a precise 13 dp blank gap after each ROM name. The yellow
        // selection remains limited to the text itself and does not cover this gap.
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(13);
        romList.addView(row, rowParams);
    }

    private File getConvertedFile(GameCatalogEntry game) {
        return new File(getConvertedDirectory(), game.setId + ".neo");
    }

    private RomEntry findRomEntryByName(String fileName) {
        for (RomEntry entry : currentRomEntries) {
            if (entry.name.equalsIgnoreCase(fileName)) return entry;
        }
        return null;
    }

    private void addAuxiliaryZipDescriptor(String fileName, Uri primaryUri,
                                             List<Uri> openedUris,
                                             List<ParcelFileDescriptor> descriptors,
                                             List<Integer> fileDescriptors)
            throws IOException {
        RomEntry auxiliary = findRomEntryByName(fileName);
        if (auxiliary == null || auxiliary.uri.equals(primaryUri)
                || openedUris.contains(auxiliary.uri)) {
            return;
        }
        ParcelFileDescriptor descriptor =
                getContentResolver().openFileDescriptor(auxiliary.uri, "r");
        if (descriptor == null) {
            throw new IOException("Android could not open auxiliary archive " + fileName + ".");
        }
        openedUris.add(auxiliary.uri);
        descriptors.add(descriptor);
        fileDescriptors.add(descriptor.getFd());
    }

    private static int[] toIntArray(List<Integer> values) {
        int[] result = new int[values.size()];
        for (int i = 0; i < values.size(); i++) result[i] = values.get(i);
        return result;
    }

    private void convertRomFromFolder(GameCatalogEntry game, RomEntry entry) {
        final String setId = game.setId;
        final Uri sourceFolderUri = getSavedRomFolderUri();
        if (sourceFolderUri == null) return;
        if (!convertingRomSetIds.add(setId)) return;
        renderRomCatalog();
        addNeoEvent("Converting " + game.title);

        Thread worker = new Thread(() -> {
            File temporary = new File(getConvertedDirectory(), setId + ".tmp.neo");
            File destination = getConvertedFile(game);
            String error = null;
            boolean success = false;
            try (ParcelFileDescriptor descriptor =
                         getContentResolver().openFileDescriptor(entry.uri, "r")) {
                if (descriptor == null) {
                    throw new IOException("Android could not open " + entry.name + ".");
                }
                if (!GeolithNative.load()) {
                    throw new IOException("The Geolith/Lithogen ARM64 native libraries are unavailable.");
                }
                if (GeolithNative.findLithogenGame(setId) < 0) {
                    throw new IOException("This set is not in the Geolith/Lithogen catalog: " + setId + ".");
                }

                ArrayList<ParcelFileDescriptor> auxiliaryDescriptors = new ArrayList<>();
                try {
                    ArrayList<Uri> openedUris = new ArrayList<>();
                    ArrayList<Integer> auxiliaryFileDescriptors = new ArrayList<>();
                    if (game.parent != null && !game.parent.trim().isEmpty()) {
                        addAuxiliaryZipDescriptor(game.parent + ".zip", entry.uri,
                                openedUris, auxiliaryDescriptors, auxiliaryFileDescriptors);
                    }
                    addAuxiliaryZipDescriptor("neogeo.zip", entry.uri,
                            openedUris, auxiliaryDescriptors, auxiliaryFileDescriptors);

                    // All original ZIP archives stay in the selected folder.
                    String result = GeolithNative.convertRomZipToNeo(
                            descriptor.getFd(), toIntArray(auxiliaryFileDescriptors),
                            temporary.getAbsolutePath(), setId);
                    success = result != null && result.startsWith("OK:");
                    if (!success) {
                        throw new IOException(result == null
                                ? "Lithogen returned no conversion result." : result);
                    }
                    if (!temporary.isFile() || temporary.length() == 0L) {
                        throw new IOException("Lithogen reported success but did not create a valid .NEO file.");
                    }
                    synchronized (romFolderLock) {
                        Uri activeFolderUri = getSavedRomFolderUri();
                        if (activeFolderUri == null || !activeFolderUri.equals(sourceFolderUri)) {
                            throw new IOException("The ROM folder changed during conversion. Select the game again.");
                        }
                        Files.move(temporary.toPath(), destination.toPath(),
                                StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    for (ParcelFileDescriptor auxiliary : auxiliaryDescriptors) {
                        try {
                            auxiliary.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            } catch (Exception exception) {
                temporary.delete();
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
                success = false;
            }

            final boolean converted = success;
            final String resultMessage = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    convertingRomSetIds.remove(setId);
                    return;
                }
                convertingRomSetIds.remove(setId);
                renderRomCatalog();
                if (converted) {
                    addNeoEvent("Converted " + game.title);
                    Toast.makeText(this, "Converted " + game.title + " • launching",
                            Toast.LENGTH_SHORT).show();
                    launchReadyRom(destination);
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle("Could not convert ROM")
                            .setMessage(resultMessage)
                            .setPositiveButton("OK", null)
                            .show();
                }
            });
        }, "Geolith-ROM-conversion");
        worker.start();
    }

    private void showConvertedRomActions(GameCatalogEntry game, File neoFile) {
        new AlertDialog.Builder(this)
                .setTitle(game.title)
                .setItems(new String[] {"Save a .NEO copy", "Delete the .NEO image"}, (dialog, which) -> {
                    if (which == 0) {
                        beginNeoExport(neoFile);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Delete converted image?")
                                .setMessage("Delete the converted image for " + game.title
                                        + "? The original ZIP in your folder will remain untouched.")
                                .setPositiveButton("Delete", (confirm, choice) -> {
                                    if (neoFile.delete()) {
                                        Toast.makeText(this, "Deleted " + neoFile.getName(),
                                                Toast.LENGTH_SHORT).show();
                                        renderRomCatalog();
                                    } else {
                                        Toast.makeText(this, "Could not delete the .NEO image.",
                                                Toast.LENGTH_LONG).show();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private Uri findBiosUriForSystem(String systemType) throws IOException {
        Uri mvs = null;
        Uri aes = null;
        for (RomEntry entry : currentRomEntries) {
            if (entry.name.equalsIgnoreCase("neogeo.zip")) mvs = entry.uri;
            else if (entry.name.equalsIgnoreCase("aes.zip")) aes = entry.uri;
        }
        if ("mvs".equalsIgnoreCase(systemType)) {
            if (mvs == null) throw new IOException("MVS mode requires neogeo.zip in the selected ROM folder.");
            return mvs;
        }
        if (aes != null) return aes;
        if (mvs != null) return mvs;
        throw new IOException("AES mode requires aes.zip, or neogeo.zip with AES BIOS members.");
    }

    private String inspectBiosRegion(Uri biosUri, String systemType) throws IOException {
        try (ParcelFileDescriptor descriptor =
                     getContentResolver().openFileDescriptor(biosUri, "r")) {
            if (descriptor == null) throw new IOException("Android could not open the BIOS ZIP.");
            ParcelFileDescriptor duplicate =
                    ParcelFileDescriptor.dup(descriptor.getFileDescriptor());
            try {
                Os.lseek(duplicate.getFileDescriptor(), 0L, OsConstants.SEEK_SET);
            } catch (ErrnoException exception) {
                try {
                    duplicate.close();
                } catch (IOException ignored) {
                }
                throw new IOException("Could not rewind the selected BIOS ZIP.", exception);
            }
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    new ParcelFileDescriptor.AutoCloseInputStream(duplicate))) {
                if ("mvs".equalsIgnoreCase(systemType)) {
                    // Let the Geolith core perform the authoritative BIOS
                    // filename/CRC checks, including verified alternate names.
                    if (zip.getNextEntry() == null) {
                        throw new IOException("The MVS BIOS ZIP is empty or unreadable.");
                    }
                    return "eu";
                }
                boolean eu = false;
                boolean jp = false;
                boolean lo = false;
                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    String name = entry.getName().toLowerCase(Locale.ROOT);
                    if (name.equals("neo-epo.bin")) eu = true;
                    else if (name.equals("neo-po.bin")) jp = true;
                    else if (name.equals("000-lo.lo")) lo = true;
                    zip.closeEntry();
                }
                if (!lo || (!eu && !jp)) {
                    throw new IOException("The AES BIOS ZIP needs 000-lo.lo and either neo-epo.bin or neo-po.bin.");
                }
                return eu ? "eu" : "jp";
            }
        } catch (SecurityException exception) {
            throw new IOException("Android no longer grants access to the BIOS ZIP.", exception);
        }
    }

    private void launchReadyRom(File neoFile) {
        String systemType = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getString("system_type", "mvs");
        Uri biosUri;
        String region;
        try {
            biosUri = findBiosUriForSystem(systemType);
            region = inspectBiosRegion(biosUri, systemType);
            addNeoEvent("Launching " + neoFile.getName());
            launchGeolithGame(neoFile, systemType, biosUri, region);
        } catch (IOException exception) {
            new AlertDialog.Builder(this)
                    .setTitle("BIOS unavailable")
                    .setMessage(exception.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void launchGeolithGame(File neoFile, String systemType,
                                   Uri biosUri, String region) throws IOException {
        File saveDirectory = getSaveDirectory();
        File biosLinkDirectory = new File(getCacheDir(), "geolith-live-bios");

        Intent intent = new Intent(this, GeolithActivity.class);
        intent.putExtra(GeolithActivity.EXTRA_NEO_PATH, neoFile.getAbsolutePath());
        intent.putExtra(GeolithActivity.EXTRA_SYSTEM_DIRECTORY, biosLinkDirectory.getAbsolutePath());
        intent.putExtra(GeolithActivity.EXTRA_SAVE_DIRECTORY, saveDirectory.getAbsolutePath());
        intent.putExtra(GeolithActivity.EXTRA_SYSTEM_TYPE, systemType);
        intent.putExtra(GeolithActivity.EXTRA_REGION, region);
        intent.putExtra(GeolithActivity.EXTRA_BIOS_URI, biosUri.toString());
        startActivity(intent);
    }

    private static final class RomEntry {
        final String name;
        final Uri uri;
        final boolean bios;

        RomEntry(String name, Uri uri, boolean bios) {
            this.name = name;
            this.uri = uri;
            this.bios = bios;
        }
    }

    private static final class GameCatalogEntry {
        final String setId;
        final String title;
        final String parent;

        GameCatalogEntry(String setId, String title, String parent) {
            this.setId = setId;
            this.title = title;
            this.parent = parent;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_SELECT_NEO_PREVIEWS
                || requestCode == REQUEST_SELECT_NEO_BACKGROUND) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                try {
                    saveNeoThemeAsset(data.getData(), data.getFlags(), requestCode);
                    updateNeoThemeAssetLabels();
                    if ("neoragex".equals(selectedMainTheme)) {
                        if (requestCode == REQUEST_SELECT_NEO_BACKGROUND) {
                            loadNeoRagexBackground();
                        } else if (neoSelectedGame != null) {
                            loadNeoPreview(neoSelectedGame);
                        }
                        addNeoEvent(requestCode == REQUEST_SELECT_NEO_PREVIEWS
                                ? "Preview archive changed" : "Background changed");
                    }
                    Toast.makeText(this, requestCode == REQUEST_SELECT_NEO_PREVIEWS
                            ? "Previews ZIP saved." : "Background image saved in app storage.",
                            Toast.LENGTH_SHORT).show();
                } catch (Exception exception) {
                    Toast.makeText(this, "Could not use the selected file: "
                            + exception.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
            return;
        }

        if (requestCode == REQUEST_SELECT_ROM_FOLDER) {
            folderPickerInProgress = false;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                try {
                    saveSelectedRomFolder(data.getData(), data.getFlags());
                    addNeoEvent("ROM folder changed");
                    refreshRomLibrary();
                } catch (Exception exception) {
                    Toast.makeText(this, "Could not remember this folder: "
                            + exception.getMessage(), Toast.LENGTH_LONG).show();
                }
            } else if (getSavedRomFolderUri() == null) {
                folderStatus.setText("No ROM folder selected. Choose a folder to use Geolith.");
            }
            return;
        }

        if (requestCode == REQUEST_IMPORT_REPLAY) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importReplayFile(data.getData());
            }
            return;
        }

        if (requestCode == REQUEST_EXPORT_REPLAY) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                writeReplayExport(data.getData());
            } else {
                pendingReplayExportFile = null;
            }
            return;
        }

        if (requestCode == REQUEST_EXPORT_NEO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                writeNeoExport(data.getData());
            } else {
                pendingNeoExportFile = null;
            }
            return;
        }

        return;
    }


    private File getSaveDirectory() throws IOException {
        File directory = new File(getFilesDir(), "geolith-saves");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create Geolith's save-data directory.");
        }
        return directory;
    }

    private File getConvertedDirectory() {
        File directory = new File(getFilesDir(), "converted-neo");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IllegalStateException("Could not create the converted ROM directory.");
        }
        return directory;
    }

    private void clearConvertedNeoImages() {
        File[] files = getConvertedDirectory().listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".neo")) {
                if (!file.delete()) {
                    Toast.makeText(this, "Could not delete " + file.getName(),
                            Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    private void pruneOrphanedNeoImages(Uri scannedFolder,
                                           List<RomEntry> folderEntries) {
        synchronized (romFolderLock) {
            if (!isSavedRomFolder(scannedFolder)) return;

            Set<String> sourceRomNames = new HashSet<>();
            for (RomEntry entry : folderEntries) {
                String lower = entry.name.toLowerCase(Locale.ROOT);
                if (!entry.bios && lower.endsWith(".zip")) {
                    sourceRomNames.add(lower.substring(0, lower.length() - 4));
                }
            }

            File[] convertedFiles = getConvertedDirectory().listFiles();
            if (convertedFiles == null) return;
            for (File converted : convertedFiles) {
                String lower = converted.getName().toLowerCase(Locale.ROOT);
                if (!converted.isFile() || !lower.endsWith(".neo")) continue;
                String setId = lower.substring(0, lower.length() - 4);
                if (!sourceRomNames.contains(setId)) {
                    // Source ZIP was removed or renamed in the selected folder.
                    converted.delete();
                }
            }
        }
    }

    private void beginNeoExport(File image) {
        if (!image.isFile()) {
            Toast.makeText(this, "The .NEO image is no longer available.",
                    Toast.LENGTH_LONG).show();
            refreshRomLibrary();
            return;
        }
        pendingNeoExportFile = image;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, image.getName());
        startActivityForResult(intent, REQUEST_EXPORT_NEO);
    }

    private void writeNeoExport(Uri destination) {
        File source = pendingNeoExportFile;
        pendingNeoExportFile = null;
        if (source == null || !source.isFile()) {
            Toast.makeText(this, "The .NEO image is no longer available.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        Thread worker = new Thread(() -> {
            String error = null;
            try (FileInputStream input = new FileInputStream(source);
                 OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) {
                    throw new IOException("The selected destination could not be opened.");
                }
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.flush();
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }

            final String exportError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (exportError == null) {
                    Toast.makeText(this, "Saved .NEO image: " + source.getName(),
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Could not save .NEO image: " + exportError,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "Geolith-NEO-export");
        worker.start();
    }

    @Override
    protected void onDestroy() {
        stopNeoLogCapture();
        if (neoSounds != null) {
            neoSounds.release();
            neoSounds = null;
        }
        neoPreviewCache.evictAll();
        if (neoIntroAnimator != null) {
            neoIntroAnimator.cancel();
            neoIntroAnimator = null;
        }
        if (neoBackgroundImage != null) {
            neoBackgroundImage.setBitmap(null);
            neoBackgroundImage = null;
        }
        neoBackgroundBitmap = null;
        neoBackgroundLoadedUri = null;
        neoBackgroundRequestedUri = null;
        neoBackgroundLoadInProgress = false;
        if (neoPreviewImage != null) {
            if (neoPreviewImage.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
                Bitmap preview = ((android.graphics.drawable.BitmapDrawable)
                        neoPreviewImage.getDrawable()).getBitmap();
                neoPreviewImage.setImageDrawable(null);
                if (preview != null && !preview.isRecycled()) preview.recycle();
            }
            neoPreviewImage = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
