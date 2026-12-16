package com.geolith.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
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
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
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

    private final int backgroundColor = Color.rgb(17, 21, 29);
    private final int cardColor = Color.rgb(27, 33, 44);
    private final int primaryText = Color.rgb(242, 245, 250);
    private final int secondaryText = Color.rgb(166, 178, 196);
    private final int accentColor = Color.rgb(100, 190, 150);

    private LinearLayout romList;
    private ScrollView romListScroll;
    private TextView libraryStatus;
    private EditText romSearch;
    private TextView folderStatus;
    private Button folderButton;
    private CheckBox rewindToggle;
    private RadioGroup systemModeGroup;
    private boolean folderPickerInProgress;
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

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(backgroundColor);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(30), dp(22), dp(28));

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(primaryText);
        title.setTextSize(30);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        content.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Neo Geo emulator");
        subtitle.setTextColor(secondaryText);
        subtitle.setTextSize(15);
        subtitle.setPadding(0, dp(3), 0, dp(24));
        content.addView(subtitle);

        addSectionTitle(content, "ROM & BIOS Folder");
        TextView instructions = new TextView(this);
        instructions.setText(
                "Choose one folder containing your Neo Geo game ZIPs and BIOS ZIP. Geolith reads the original files directly and keeps only converted .NEO images in its private library.");
        instructions.setTextColor(secondaryText);
        instructions.setTextSize(14);
        instructions.setPadding(0, 0, 0, dp(12));
        content.addView(instructions);

        folderButton = createButton("Choose ROM folder", true);
        folderButton.setOnClickListener(view -> openRomFolderPicker());
        addButtonTo(content, folderButton);

        folderStatus = new TextView(this);
        folderStatus.setTextColor(secondaryText);
        folderStatus.setTextSize(12);
        folderStatus.setPadding(0, dp(8), 0, dp(8));
        content.addView(folderStatus);

        rewindToggle = new CheckBox(this);
        rewindToggle.setText("Enable automatic Rewind");
        rewindToggle.setTextColor(primaryText);
        rewindToggle.setTextSize(14);
        rewindToggle.setButtonTintList(android.content.res.ColorStateList.valueOf(accentColor));
        boolean rewindEnabled = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(GeolithActivity.PREF_REWIND_ENABLED, true);
        rewindToggle.setChecked(rewindEnabled);
        rewindToggle.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                        .edit().putBoolean(GeolithActivity.PREF_REWIND_ENABLED, checked)
                        .apply());
        content.addView(rewindToggle);

        CheckBox tasControlsToggle = new CheckBox(this);
        tasControlsToggle.setText("Show TAS buttons");
        tasControlsToggle.setTextColor(primaryText);
        tasControlsToggle.setTextSize(14);
        tasControlsToggle.setButtonTintList(
                android.content.res.ColorStateList.valueOf(accentColor));
        boolean tasControlsEnabled = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(GeolithActivity.PREF_TAS_CONTROLS_ENABLED, true);
        tasControlsToggle.setChecked(tasControlsEnabled);
        tasControlsToggle.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                        .edit().putBoolean(
                                GeolithActivity.PREF_TAS_CONTROLS_ENABLED, checked)
                        .apply());
        content.addView(tasControlsToggle);

        TextView modeLabel = new TextView(this);
        modeLabel.setText("Default system mode");
        modeLabel.setTextColor(secondaryText);
        modeLabel.setTextSize(12);
        modeLabel.setPadding(0, dp(8), 0, 0);
        content.addView(modeLabel);

        systemModeGroup = new RadioGroup(this);
        systemModeGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton mvsMode = new RadioButton(this);
        mvsMode.setId(9101);
        mvsMode.setText("Arcade (MVS)");
        mvsMode.setTextColor(primaryText);
        RadioButton aesMode = new RadioButton(this);
        aesMode.setId(9102);
        aesMode.setText("Console (AES)");
        aesMode.setTextColor(primaryText);
        systemModeGroup.addView(mvsMode, new RadioGroup.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        systemModeGroup.addView(aesMode, new RadioGroup.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String savedMode = getSharedPreferences(
                GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                .getString("system_type", "mvs");
        systemModeGroup.check("aes".equalsIgnoreCase(savedMode)
                ? aesMode.getId() : mvsMode.getId());
        systemModeGroup.setOnCheckedChangeListener((group, checkedId) ->
                getSharedPreferences(GeolithActivity.PREFS_NAME, MODE_PRIVATE)
                        .edit().putString("system_type",
                                checkedId == aesMode.getId() ? "aes" : "mvs")
                        .apply());
        content.addView(systemModeGroup);

        libraryStatus = new TextView(this);
        libraryStatus.setTextColor(secondaryText);
        libraryStatus.setTextSize(13);
        libraryStatus.setPadding(0, dp(8), 0, dp(6));
        content.addView(libraryStatus);

        romSearch = new EditText(this);
        romSearch.setSingleLine(true);
        romSearch.setHint("Search supported Neo Geo games");
        romSearch.setTextColor(primaryText);
        romSearch.setHintTextColor(secondaryText);
        romSearch.setTextSize(14);
        romSearch.setPadding(dp(12), dp(6), dp(12), dp(6));
        romSearch.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(accentColor));
        romSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start,
                                                    int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start,
                                                int before, int count) {
                renderRomCatalog();
            }
            @Override public void afterTextChanged(Editable text) { }
        });
        content.addView(romSearch);

        romList = new LinearLayout(this);
        romList.setOrientation(LinearLayout.VERTICAL);
        romListScroll = new ScrollView(this);
        romListScroll.setFillViewport(false);
        romListScroll.setVerticalScrollBarEnabled(true);
        romListScroll.setNestedScrollingEnabled(true);
        romListScroll.setScrollbarFadingEnabled(false);
        romListScroll.setOverScrollMode(ScrollView.OVER_SCROLL_IF_CONTENT_SCROLLS);
        romListScroll.addView(romList, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams romScrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(64));
        romScrollParams.topMargin = dp(4);
        content.addView(romListScroll, romScrollParams);

        addSectionTitle(content, "Replay & TAS");
        TextView replayInstructions = new TextView(this);
        replayInstructions.setText(
                "Record a full match from the in-game REC control. Replay stores both players' inputs by emulated frame and the initial game state, not video or audio. Replays can be imported, exported and played again here.");
        replayInstructions.setTextColor(secondaryText);
        replayInstructions.setTextSize(13);
        replayInstructions.setPadding(0, 0, 0, dp(10));
        content.addView(replayInstructions);

        Button importReplayButton = createButton("Import .ngreplay", true);
        importReplayButton.setOnClickListener(view -> openReplayPicker());
        addButtonTo(content, importReplayButton);

        Button refreshReplayButton = createButton("Refresh Replay Library", false);
        refreshReplayButton.setOnClickListener(view -> refreshReplayLibrary());
        addButtonTo(content, refreshReplayButton);

        replayLibraryStatus = new TextView(this);
        replayLibraryStatus.setTextColor(secondaryText);
        replayLibraryStatus.setTextSize(13);
        replayLibraryStatus.setPadding(0, dp(4), 0, dp(10));
        content.addView(replayLibraryStatus);

        replayList = new LinearLayout(this);
        replayList.setOrientation(LinearLayout.VERTICAL);
        content.addView(replayList);

        TextView legalNote = new TextView(this);
        legalNote.setText("ROMs and BIOS files are not included. Import only files you are legally entitled to use.");
        legalNote.setTextColor(secondaryText);
        legalNote.setTextSize(12);
        legalNote.setPadding(dp(2), dp(8), dp(2), 0);
        content.addView(legalNote);

        scrollView.addView(content);
        setContentView(scrollView);

        // Show the main screen first; the user opens the folder picker manually.
        refreshRomLibrary();
        refreshReplayLibrary();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshReplayLibrary();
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
                if (isFinishing() || isDestroyed()) return;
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
        replayLibraryStatus.setText("Importing and validating Replay…");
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
                    replayLibraryStatus.setText("Replay import failed.");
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
        background.setCornerRadius(dp(14));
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

        Uri previous = getSavedRomFolderUri();
        if (previous != null && !previous.equals(treeUri)) {
            try {
                getContentResolver().releasePersistableUriPermission(previous,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
        }
        getContentResolver().takePersistableUriPermission(treeUri, persistableFlags);
        getPreferences(MODE_PRIVATE).edit()
                .putString("rom_folder_tree_uri", treeUri.toString())
                .apply();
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
        int visibleRows = Math.max(1, Math.min(10, itemCount));
        ViewGroup.LayoutParams params = romListScroll.getLayoutParams();
        params.height = dp(visibleRows * 64);
        romListScroll.setLayoutParams(params);
    }

    private void addRomRow(GameCatalogEntry game, RomEntry source,
                           File converted, boolean available) {
        boolean hasConvertedImage = converted != null && converted.isFile();
        boolean converting = convertingRomSetIds.contains(game.setId);

        LinearLayout card = createCard();
        card.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        name.setText(game.title);
        name.setTextColor(available ? primaryText : secondaryText);
        name.setTextSize(15);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setMaxLines(2);
        name.setPadding(dp(3), dp(2), dp(8), dp(2));
        name.setEnabled(available && !converting);
        name.setAlpha(available && !converting ? 1f : 0.55f);
        header.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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
        }

        card.addView(header);
        TextView details = new TextView(this);
        if (converting) {
            details.setText("Converting…");
        } else if (hasConvertedImage) {
            details.setText("Converted image stored in Geolith • tap to play • hold for copy/delete");
        } else if (source != null) {
            details.setText("ROM archive found • tap to convert and launch");
        } else {
            details.setText("ROM archive not found in the selected folder");
        }
        details.setTextColor(secondaryText);
        details.setTextSize(10);
        details.setPadding(dp(3), dp(1), dp(3), 0);
        card.addView(details);
        addCardTo(romList, card);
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
                    Files.move(temporary.toPath(), destination.toPath(),
                            StandardCopyOption.REPLACE_EXISTING);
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
