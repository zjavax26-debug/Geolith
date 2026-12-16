package com.geolith.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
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
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.geolith.app.emu.GeolithNative;
import com.geolith.app.emu.GeolithActivity;
import com.geolith.app.replay.ReplayCodec;
import com.geolith.app.replay.ReplayRecording;
import com.geolith.app.replay.ReplayStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity {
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

    private LinearLayout romList;
    private ScrollView romListScroll;
    private TextView libraryStatus;
    private EditText romSearch;
    private TextView folderStatus;
    private CheckBox rewindToggle;
    private CheckBox tasControlsToggle;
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

        loadAppearancePreferences();
        setTheme(isDarkTheme()
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        applyAppearanceColors();
        applySystemBarColors();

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
        rewindToggle = createCheckToggle("REWIND");
        tasControlsToggle = createCheckToggle("TAS");
        themeButton = createButton("THEME", false);
        themeButton.setOnClickListener(view -> showMainThemePicker());
        LinearLayout.LayoutParams rewindQuickParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        rewindQuickParams.setMargins(0, 0, dp(5), dp(10));
        toggleRow.addView(rewindToggle, rewindQuickParams);
        LinearLayout.LayoutParams tasQuickParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        tasQuickParams.setMargins(dp(5), 0, dp(5), dp(10));
        toggleRow.addView(tasControlsToggle, tasQuickParams);
        LinearLayout.LayoutParams themeQuickParams = new LinearLayout.LayoutParams(
                0, dp(50), 1f);
        themeQuickParams.setMargins(dp(5), 0, 0, dp(10));
        toggleRow.addView(themeButton, themeQuickParams);
        content.addView(toggleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        boolean rewindEnabled = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(GeolithActivity.PREF_REWIND_ENABLED, true);
        rewindToggle.setChecked(rewindEnabled);
        rewindToggle.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                        .edit().putBoolean(GeolithActivity.PREF_REWIND_ENABLED, checked)
                        .apply());

        boolean tasEnabled = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(GeolithActivity.PREF_TAS_CONTROLS_ENABLED, true);
        tasControlsToggle.setChecked(tasEnabled);
        tasControlsToggle.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                        .edit().putBoolean(GeolithActivity.PREF_TAS_CONTROLS_ENABLED, checked)
                        .apply());

        replaysButton = createButton("REPLAYS", false);
        addButtonTo(content, replaysButton);
        replaysButton.setOnClickListener(view -> showReplayWindow());

        setContentView(content);
        refreshRomLibrary();
    }

    private void loadAppearancePreferences() {
        android.content.SharedPreferences preferences =
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE);
        selectedMainTheme = preferences.getString(PREF_MAIN_UI_THEME, "default");
        if (!"neorag ex".equals(selectedMainTheme)
                && !"neoragex".equals(selectedMainTheme)) {
            selectedMainTheme = "default";
        } else {
            selectedMainTheme = "neoragex";
        }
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

    private void applySystemBarColors() {
        boolean dark = isDarkTheme();
        getWindow().setStatusBarColor(backgroundColor);
        getWindow().setNavigationBarColor(backgroundColor);
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        if (!dark) {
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

    private CheckBox createCheckToggle(String label) {
        CheckBox toggle = new CheckBox(this);
        toggle.setText(label);
        toggle.setTextColor(primaryText);
        toggle.setTextSize(14);
        toggle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        toggle.setSingleLine(true);
        toggle.setMaxLines(1);
        toggle.setHorizontallyScrolling(true);
        toggle.setIncludeFontPadding(false);
        toggle.setGravity(Gravity.CENTER);
        toggle.setMinWidth(0);
        toggle.setMinHeight(dp(50));
        toggle.setPadding(dp(2), 0, dp(2), 0);
        toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(accentColor));
        toggle.setBackground(roundedBackground(cardColor, borderColor, 14, 1));
        return toggle;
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
        String[] themes = {"Default", "NeoRAGEx"};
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

        Button backgroundButton = createButton("SELECT BACKGROUND WEBP", false);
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
                .setTitle("NEORAGEX SETUP")
                .setView(content)
                .setPositiveButton("USE NEORAGEX", null)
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
                Toast.makeText(this, "Select both the previews ZIP and background WebP.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            selectedMainTheme = "neoragex";
            getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                    .edit().putString(PREF_MAIN_UI_THEME, selectedMainTheme).apply();
            neoRagexConfigDialog.dismiss();
            // The NeoRAGEx page layout is the next implementation step. Until
            // it is added, retain the working Default screen as a safe fallback.
            Toast.makeText(this, "NeoRAGEx setup saved. Its screen layout is being added next.",
                    Toast.LENGTH_LONG).show();
            recreate();
        });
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
                ? "application/zip" : "image/webp");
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
            neoBackgroundStatus.setText(uri == null ? "No WebP selected"
                    : getDocumentDisplayName(uri));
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
        String displayName = getDocumentDisplayName(uri);
        String lowerName = displayName.toLowerCase(Locale.ROOT);
        String mimeType = getContentResolver().getType(uri);
        String preferenceKey;
        if (requestCode == REQUEST_SELECT_NEO_PREVIEWS) {
            boolean zipName = lowerName.endsWith(".zip");
            boolean zipMime = mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("zip");
            if (!zipName && !zipMime) {
                throw new IOException("Choose a ZIP file containing the game previews.");
            }
            validatePreviewZip(uri);
            preferenceKey = PREF_NEO_PREVIEWS_URI;
        } else {
            boolean webpName = lowerName.endsWith(".webp");
            boolean webpMime = "image/webp".equalsIgnoreCase(mimeType);
            if (!webpName && !webpMime) {
                throw new IOException("Choose a WebP image for the NeoRAGEx background.");
            }
            validateWebpImage(uri);
            preferenceKey = PREF_NEO_BACKGROUND_URI;
        }

        int persistableFlags = grantedFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if (persistableFlags == 0) persistableFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        getContentResolver().takePersistableUriPermission(uri, persistableFlags);

        Uri previous = getSavedNeoThemeAsset(preferenceKey);
        getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .edit().putString(preferenceKey, uri.toString()).apply();
        if (previous != null && !previous.equals(uri)) {
            try {
                getContentResolver().releasePersistableUriPermission(previous,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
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

    private void validateWebpImage(Uri uri) throws IOException {
        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open the background image.");
            android.graphics.BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("The selected WebP image could not be read.");
        }
    }

    private void showThemeWindow() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(4));

        TextView skinHeading = new TextView(this);
        skinHeading.setText("SKIN");
        skinHeading.setTextColor(primaryText);
        skinHeading.setTextSize(12);
        skinHeading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        content.addView(skinHeading);

        RadioGroup skinGroup = new RadioGroup(this);
        skinGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton classic = new RadioButton(this);
        classic.setId(9201);
        classic.setText("Classic");
        classic.setTextColor(primaryText);
        RadioButton neon = new RadioButton(this);
        neon.setId(9202);
        neon.setText("Neon");
        neon.setTextColor(primaryText);
        skinGroup.addView(classic);
        skinGroup.addView(neon);
        skinGroup.check("neon".equals(selectedSkin) ? neon.getId() : classic.getId());
        content.addView(skinGroup);

        TextView modeHeading = new TextView(this);
        modeHeading.setText("MODE");
        modeHeading.setTextColor(primaryText);
        modeHeading.setTextSize(12);
        modeHeading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        modeHeading.setPadding(0, dp(12), 0, 0);
        content.addView(modeHeading);

        RadioGroup modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton automatic = new RadioButton(this);
        automatic.setId(9211);
        automatic.setText("Auto");
        automatic.setTextColor(primaryText);
        RadioButton light = new RadioButton(this);
        light.setId(9212);
        light.setText("Light");
        light.setTextColor(primaryText);
        RadioButton dark = new RadioButton(this);
        dark.setId(9213);
        dark.setText("Dark");
        dark.setTextColor(primaryText);
        modeGroup.addView(automatic, new RadioGroup.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeGroup.addView(light, new RadioGroup.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeGroup.addView(dark, new RadioGroup.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int modeId = "light".equals(selectedThemeMode) ? light.getId()
                : ("dark".equals(selectedThemeMode) ? dark.getId() : automatic.getId());
        modeGroup.check(modeId);
        content.addView(modeGroup);

        new AlertDialog.Builder(this)
                .setTitle("THEME")
                .setView(content)
                .setPositiveButton("APPLY", (dialog, which) -> {
                    selectedSkin = skinGroup.getCheckedRadioButtonId() == neon.getId()
                            ? "neon" : "classic";
                    int checkedMode = modeGroup.getCheckedRadioButtonId();
                    selectedThemeMode = checkedMode == light.getId() ? "light"
                            : (checkedMode == dark.getId() ? "dark" : "auto");
                    getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                            .edit()
                            .putString(PREF_UI_SKIN, selectedSkin)
                            .putString(PREF_THEME_MODE, selectedThemeMode)
                            .apply();
                    recreate();
                })
                .setNegativeButton("CANCEL", null)
                .show();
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
    protected void onResume() {
        super.onResume();
        if (replayDialog != null && replayDialog.isShowing()) {
            refreshReplayLibrary();
        }
        if (romList != null && !folderPickerInProgress) {
            refreshRomLibrary();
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

    private void addSectionTitle(LinearLayout parent, String text) {
        TextView heading = new TextView(this);
        heading.setText(text);
        heading.setTextColor(primaryText);
        heading.setTextSize(18);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setPadding(0, dp(8), 0, dp(10));
        parent.addView(heading);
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
                    addInfoCard(romList, "Game catalog unavailable", loadCatalogError);
                    setRomListViewportHeight(1);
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
                    Toast.makeText(this, requestCode == REQUEST_SELECT_NEO_PREVIEWS
                            ? "Previews ZIP saved." : "Background WebP saved.",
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
