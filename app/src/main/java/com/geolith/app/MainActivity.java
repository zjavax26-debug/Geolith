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
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.geolith.app.emu.GeolithNative;
import com.geolith.app.emu.GeolithActivity;
import com.geolith.app.replay.ReplayCodec;
import com.geolith.app.replay.ReplayRecording;
import com.geolith.app.replay.ReplayStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int REQUEST_IMPORT_ROM = 1001;
    private static final int REQUEST_IMPORT_NEO = 1004;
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
    private TextView folderStatus;
    private Button folderButton;
    private CheckBox rewindToggle;
    private boolean folderPickerInProgress;
    private List<RomEntry> currentRomEntries = new ArrayList<>();
    // Retained only for legacy helper methods; these controls are no longer
    // shown because ROMs are discovered from the persisted folder grant.
    private Button importButton;
    private LinearLayout neoList;
    private Button importNeoButton;
    private File pendingNeoExportFile;
    private Uri pendingNeoFolder;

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

        libraryStatus = new TextView(this);
        libraryStatus.setTextColor(secondaryText);
        libraryStatus.setTextSize(13);
        libraryStatus.setPadding(0, dp(8), 0, dp(6));
        content.addView(libraryStatus);

        romList = new LinearLayout(this);
        romList.setOrientation(LinearLayout.VERTICAL);
        romListScroll = new ScrollView(this);
        romListScroll.setFillViewport(false);
        romListScroll.setVerticalScrollBarEnabled(true);
        romListScroll.setScrollbarFadingEnabled(false);
        romListScroll.setOverScrollMode(ScrollView.OVER_SCROLL_IF_CONTENT_SCROLLS);
        romListScroll.addView(romList, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams romScrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(620));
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

        if (getSavedRomFolderUri() == null) {
            openRomFolderPicker();
        } else {
            refreshRomLibrary();
        }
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
                childrenUri, projection, null, null,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME + " COLLATE NOCASE")) {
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

    private void refreshRomLibrary() {
        if (romList == null || libraryStatus == null) return;
        Uri treeUri = getSavedRomFolderUri();
        if (treeUri == null) {
            currentRomEntries = new ArrayList<>();
            folderStatus.setText("No folder selected. Choose the folder containing your ROM ZIPs and BIOS.");
            libraryStatus.setText("ROM folder access is required.");
            romList.removeAllViews();
            addInfoCard(romList, "Choose a ROM folder",
                    "Android will remember this folder permission until you change it.");
            return;
        }

        libraryStatus.setText("Scanning ROM folder…");
        Thread worker = new Thread(() -> {
            List<RomEntry> entries = null;
            String error = null;
            try {
                entries = readRomFolder(treeUri);
            } catch (Exception exception) {
                error = exception.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = exception.getClass().getSimpleName();
                }
            }
            final List<RomEntry> loaded = entries;
            final String scanError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                romList.removeAllViews();
                if (scanError != null) {
                    currentRomEntries = new ArrayList<>();
                    folderStatus.setText("Saved folder access is unavailable.");
                    libraryStatus.setText(scanError);
                    addInfoCard(romList, "Cannot read ROM folder", scanError);
                    return;
                }
                currentRomEntries = loaded == null ? new ArrayList<>() : loaded;
                String folderName;
                try {
                    folderName = DocumentsContract.getTreeDocumentId(treeUri);
                } catch (Exception ignored) {
                    folderName = "Selected folder";
                }
                folderStatus.setText("Folder access saved • " + folderName);
                int gameCount = 0;
                int biosCount = 0;
                for (RomEntry entry : currentRomEntries) {
                    if (entry.bios) biosCount++;
                    else gameCount++;
                    addRomRow(entry);
                }
                libraryStatus.setText(gameCount + " ROM ZIP(s) • " + biosCount
                        + " BIOS ZIP(s) • Converted images are kept by Geolith");
                if (currentRomEntries.isEmpty()) {
                    addInfoCard(romList, "No ZIP files found",
                            "Place your Neo Geo ROM ZIPs and neogeo.zip / aes.zip in this folder, then refresh.");
                }
            });
        }, "Geolith-ROM-folder-scan");
        worker.start();
    }

    private void addRomRow(RomEntry entry) {
        LinearLayout card = createCard();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        name.setText(entry.bios ? entry.name + "  •  BIOS" : entry.name);
        name.setTextColor(primaryText);
        name.setTextSize(15);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setPadding(dp(3), dp(6), dp(8), dp(6));
        header.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        File converted = entry.bios ? null : getConvertedFile(entry);
        if (!entry.bios) {
            TextView ready = new TextView(this);
            ready.setText("Ready");
            ready.setTextSize(12);
            ready.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            ready.setPadding(dp(9), dp(5), dp(9), dp(5));
            ready.setBackgroundColor(converted != null && converted.isFile()
                    ? 0xff245844 : 0xff343b46);
            ready.setTextColor(converted != null && converted.isFile()
                    ? 0xffa9f0c9 : 0xff8d98a8);
            ready.setEnabled(converted != null && converted.isFile());
            header.addView(ready);
            name.setClickable(true);
            name.setFocusable(true);
            name.setOnClickListener(view -> {
                File existing = getConvertedFile(entry);
                if (existing.isFile()) {
                    launchReadyRom(existing);
                } else {
                    confirmRomConversion(entry);
                }
            });
            name.setOnLongClickListener(view -> {
                File existing = getConvertedFile(entry);
                if (!existing.isFile()) return false;
                showConvertedRomActions(entry, existing);
                return true;
            });
        } else {
            name.setClickable(false);
            name.setFocusable(false);
        }
        card.addView(header);

        TextView details = new TextView(this);
        if (entry.bios) {
            details.setText("Used automatically by Geolith • original ZIP stays in this folder");
        } else {
            details.setText(converted != null && converted.isFile()
                    ? "Converted image is stored in Geolith • hold the name for copy/delete"
                    : "Original ZIP is read directly • tap the name to convert it to .NEO");
        }
        details.setTextColor(secondaryText);
        details.setTextSize(11);
        details.setPadding(dp(3), dp(3), dp(3), dp(2));
        card.addView(details);
        addCardTo(romList, card);
    }

    private String getRomSetId(RomEntry entry) {
        String lower = entry.name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".zip")) return null;
        String id = lower.substring(0, lower.length() - 4);
        return id.matches("[a-z0-9][a-z0-9_-]*") ? id : null;
    }

    private File getConvertedFile(RomEntry entry) {
        String setId = getRomSetId(entry);
        return new File(getConvertedDirectory(), (setId == null ? "invalid_rom" : setId) + ".neo");
    }

    private void confirmRomConversion(RomEntry entry) {
        String setId = getRomSetId(entry);
        if (setId == null) {
            Toast.makeText(this, "This ZIP filename is not a valid Neo Geo set ID.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Convert ROM to .NEO?")
                .setMessage("Convert " + entry.name + " and keep the generated .NEO image permanently in Geolith? The original ZIP will not be copied or changed.")
                .setPositiveButton("Convert", (dialog, which) -> convertRomFromFolder(entry))
                .setNegativeButton("Not now", (dialog, which) -> refreshRomLibrary())
                .show();
    }

    private void convertRomFromFolder(RomEntry entry) {
        String setId = getRomSetId(entry);
        if (setId == null) return;
        libraryStatus.setText("Converting " + entry.name + "…");
        Thread worker = new Thread(() -> {
            File temporary = new File(getConvertedDirectory(), setId + ".tmp.neo");
            File destination = new File(getConvertedDirectory(), setId + ".neo");
            String error = null;
            boolean success = false;
            try (ParcelFileDescriptor descriptor =
                         getContentResolver().openFileDescriptor(entry.uri, "r")) {
                if (descriptor == null) throw new IOException("Android could not open " + entry.name + ".");
                if (!GeolithNative.load()) {
                    throw new IOException("The Geolith/Lithogen ARM64 native libraries are unavailable.");
                }
                if (GeolithNative.findLithogenGame(setId) < 0) {
                    throw new IOException("This set is not in the Lithogen conversion database: " + setId + ".");
                }
                String result = GeolithNative.convertRomZipToNeo(
                        "/proc/self/fd/" + descriptor.getFd(),
                        temporary.getAbsolutePath(), setId);
                success = result != null && result.startsWith("OK:");
                if (!success) throw new IOException(result == null
                        ? "Lithogen returned no conversion result." : result);
                if (!temporary.isFile() || temporary.length() == 0L) {
                    throw new IOException("Lithogen reported success but did not create a valid .NEO file.");
                }
                Files.move(temporary.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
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
                if (isFinishing() || isDestroyed()) return;
                libraryStatus.setText(converted
                        ? "Ready: " + entry.name + " → " + setId + ".neo"
                        : "Conversion failed: " + resultMessage);
                refreshRomLibrary();
                if (converted) {
                    Toast.makeText(this, "Converted " + setId + ".neo. Tap the ROM name to play.",
                            Toast.LENGTH_LONG).show();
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

    private void showConvertedRomActions(RomEntry entry, File neoFile) {
        new AlertDialog.Builder(this)
                .setTitle(entry.name)
                .setItems(new String[] {"Save a .NEO copy", "Delete the .NEO image"}, (dialog, which) -> {
                    if (which == 0) {
                        beginNeoExport(neoFile);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Delete converted image?")
                                .setMessage("Delete " + neoFile.getName() + " from Geolith? The original ZIP in your folder will remain untouched.")
                                .setPositiveButton("Delete", (confirm, choice) -> {
                                    if (neoFile.delete()) {
                                        Toast.makeText(this, "Deleted " + neoFile.getName(),
                                                Toast.LENGTH_SHORT).show();
                                        refreshRomLibrary();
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
            try (java.util.zip.ZipFile zip =
                         new java.util.zip.ZipFile("/proc/self/fd/" + descriptor.getFd())) {
                if ("mvs".equalsIgnoreCase(systemType)) {
                    String[] required = {"sp-s2.sp1", "000-lo.lo", "sfix.sfix", "sm1.sm1"};
                    java.util.HashSet<String> names = new java.util.HashSet<>();
                    java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        names.add(entries.nextElement().getName().toLowerCase(Locale.ROOT));
                    }
                    for (String member : required) {
                        if (!names.contains(member)) {
                            throw new IOException("neogeo.zip is missing the required MVS BIOS member: " + member);
                        }
                    }
                    return "eu";
                }
                boolean eu = false;
                boolean jp = false;
                boolean lo = false;
                java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName().toLowerCase(Locale.ROOT);
                    if (name.equals("neo-epo.bin")) eu = true;
                    else if (name.equals("neo-po.bin")) jp = true;
                    else if (name.equals("000-lo.lo")) lo = true;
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
        String systemType = "mvs";
        Uri biosUri;
        String region;
        try {
            try {
                biosUri = findBiosUriForSystem("mvs");
                region = inspectBiosRegion(biosUri, "mvs");
            } catch (IOException noMvs) {
                systemType = "aes";
                biosUri = findBiosUriForSystem("aes");
                region = inspectBiosRegion(biosUri, "aes");
            }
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

    private void openRomPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"
        });
        startActivityForResult(intent, REQUEST_IMPORT_ROM);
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

        if (requestCode == REQUEST_IMPORT_NEO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importNeoFile(data.getData());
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

        if (requestCode != REQUEST_IMPORT_ROM || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }

        Uri uri = data.getData();
        String fileName = queryDisplayName(uri);
        if (fileName == null) {
            Toast.makeText(this, "Could not read the selected file name.", Toast.LENGTH_LONG).show();
            return;
        }

        fileName = fileName.substring(fileName.lastIndexOf('/') + 1);
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".zip")
                || !fileName.substring(0, fileName.length() - 4)
                        .matches("(?i)[a-z0-9][a-z0-9_-]*")) {
            Toast.makeText(this,
                    "Choose a ZIP named with its Neo Geo set ID, for example mslug.zip.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        // Normalize set archive names; Android file paths are case-sensitive.
        fileName = fileName.toLowerCase(Locale.ROOT);
        File target = new File(getRomDirectory(), fileName);
        if (target.exists()) {
            final String selectedName = fileName;
            new AlertDialog.Builder(this)
                    .setTitle("Replace ROM archive?")
                    .setMessage(selectedName + " is already in your library. Replace it?")
                    .setPositiveButton("Replace", (dialog, which) -> copyRomArchive(uri, target))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            copyRomArchive(uri, target);
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    return cursor.getString(index);
                }
            }
        } catch (Exception ignored) {
        }

        String fallback = uri.getLastPathSegment();
        if (fallback != null && fallback.contains(":")) {
            fallback = fallback.substring(fallback.lastIndexOf(':') + 1);
        }
        return fallback;
    }

    private File getRomDirectory() {
        File directory = new File(getFilesDir(), "roms");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("Could not create the ROM directory.");
        }
        return directory;
    }

    private void copyRomArchive(Uri uri, File target) {
        importButton.setEnabled(false);
        libraryStatus.setText("Importing " + target.getName() + "…");

        Thread worker = new Thread(() -> {
            File temporary = new File(target.getParentFile(), target.getName() + ".importing");
            boolean success = false;
            String message;

            try (InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                if (input == null) {
                    throw new IOException("The selected file could not be opened.");
                }

                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.flush();

                if (temporary.length() == 0) {
                    throw new IOException("The selected ZIP file is empty.");
                }

                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                success = true;
                message = "Imported " + target.getName() + ".";
            } catch (Exception exception) {
                temporary.delete();
                message = "Import failed: " + exception.getMessage();
            }

            final boolean imported = success;
            final String resultMessage = message;
            runOnUiThread(() -> {
                importButton.setEnabled(true);
                libraryStatus.setText(resultMessage);
                Toast.makeText(this, resultMessage, Toast.LENGTH_LONG).show();
                if (imported) {
                    refreshRomLibrary();
                }
            });
        }, "Geolith-ROM-import");
        worker.start();
    }

    private void refreshRomLibrary() {
        romList.removeAllViews();

        File[] archives = getRomDirectory().listFiles((directory, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(".zip"));
        if (archives == null) {
            archives = new File[0];
        }
        Arrays.sort(archives, Comparator.comparing(
                File::getName, String.CASE_INSENSITIVE_ORDER));

        File mvsBios = null;
        File aesBios = null;
        int gameCount = 0;
        for (File archive : archives) {
            if (archive.getName().equalsIgnoreCase("neogeo.zip")) {
                mvsBios = archive;
            } else if (archive.getName().equalsIgnoreCase("aes.zip")) {
                aesBios = archive;
            } else {
                gameCount++;
            }
        }

        libraryStatus.setText(gameCount + " game archive(s) • "
                + (mvsBios == null ? "MVS BIOS not imported" : "MVS BIOS ZIP imported")
                + (aesBios == null ? "" : " • AES BIOS ZIP imported"));

        if (mvsBios != null) addRomRow(mvsBios, true);
        if (aesBios != null) addRomRow(aesBios, true);
        for (File archive : archives) {
            String name = archive.getName();
            if (!name.equalsIgnoreCase("neogeo.zip") && !name.equalsIgnoreCase("aes.zip")) {
                addRomRow(archive, false);
            }
        }

        if (archives.length == 0) {
            addInfoCard(romList, "No ROM archives yet",
                    "Import a game ZIP and neogeo.zip. If it contains neo-epo.bin or neo-po.bin plus 000-lo.lo, Geolith can also prepare AES mode without a separate aes.zip. An imported aes.zip is still accepted.");
        } else if (gameCount == 0) {
            addInfoCard(romList, "No games imported yet",
                    "BIOS ZIP imported. Inspect its contents before launching: Geolith requires specific system and region BIOS members.");
        }
        refreshNeoLibrary();
    }

    private void addRomRow(File archive, boolean bios) {
        LinearLayout card = createCard();

        TextView title = new TextView(this);
        title.setText(bios ? "NEO GEO BIOS" : archive.getName());
        title.setTextColor(primaryText);
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView details = new TextView(this);
        details.setText(bios ? archive.getName()
                : "Original ZIP preserved; conversion creates a separate .NEO image.");
        details.setTextColor(secondaryText);
        details.setTextSize(12);
        details.setPadding(0, dp(5), 0, 0);
        card.addView(details);

        if (bios) {
            Button inspectButton = createButton("Inspect BIOS contents", false);
            inspectButton.setOnClickListener(view -> inspectBiosArchive(archive));
            addButtonTo(card, inspectButton);
        } else {
            Button convertButton = createButton("Convert & Play", false);
            convertButton.setOnClickListener(view -> validateAndConvertRom(archive, convertButton));
            addButtonTo(card, convertButton);
        }

        addCardTo(romList, card);
    }

    private void inspectBiosArchive(File archive) {
        Thread worker = new Thread(() -> {
            StringBuilder report = new StringBuilder();
            String name = archive.getName().toLowerCase(Locale.ROOT);
            if (name.equals("neogeo.zip")) {
                report.append("Geolith MVS (Europe) requires these members in neogeo.zip:")
                        .append("\n• sp-s2.sp1")
                        .append("\n• 000-lo.lo")
                        .append("\n• sfix.sfix")
                        .append("\n• sm1.sm1");
            } else {
                report.append("This is the AES BIOS archive. Geolith loads aes.zip for Console (AES) mode.");
            }

            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(archive)) {
                java.util.HashMap<String, java.util.zip.ZipEntry> entries = new java.util.HashMap<>();
                java.util.Enumeration<? extends java.util.zip.ZipEntry> enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    java.util.zip.ZipEntry entry = enumeration.nextElement();
                    if (!entry.isDirectory()) entries.putIfAbsent(entry.getName(), entry);
                }
                if (name.equals("neogeo.zip")) {
                    String[] required = { "sp-s2.sp1", "000-lo.lo", "sfix.sfix", "sm1.sm1" };
                    report.append("\n\nGeolith MVS filename check:");
                    for (String requiredName : required) {
                        report.append("\n").append(entries.containsKey(requiredName) ? "Present: " : "Missing: ")
                                .append(requiredName);
                    }
                    report.append("\n\nAES BIOS members usable from this same archive:");
                    String[] aesMembers = { "neo-epo.bin", "neo-po.bin", "000-lo.lo" };
                    for (String member : aesMembers) {
                        report.append("\n").append(entries.containsKey(member) ? "Present: " : "Missing: ")
                                .append(member);
                    }
                }
                report.append("\n\nZIP members (").append(entries.size()).append("):");
                int shown = 0;
                for (String entry : entries.keySet()) {
                    if (shown++ >= 24) {
                        report.append("\n… additional members omitted");
                        break;
                    }
                    java.util.zip.ZipEntry zipEntry = entries.get(entry);
                    report.append("\n• ").append(entry);
                    if (zipEntry != null && zipEntry.getSize() >= 0) {
                        report.append(" — ").append(zipEntry.getSize()).append(" bytes");
                    }
                }
            } catch (IOException exception) {
                report.append("\n\nCould not inspect BIOS ZIP: ").append(exception.getMessage());
            }

            final String result = report.toString();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(this)
                        .setTitle("BIOS inspection")
                        .setMessage(result)
                        .setPositiveButton("OK", null)
                        .show();
            });
        }, "Geolith-BIOS-inspection");
        worker.start();
    }

    private void validateAndConvertRom(File archive, Button convertButton) {
        String fileName = archive.getName();
        String setId = fileName.substring(0, fileName.length() - 4)
                .toLowerCase(Locale.ROOT);

        convertButton.setEnabled(false);
        libraryStatus.setText("Preparing " + archive.getName() + " for Geolith…");

        Thread worker = new Thread(() -> {
            String message;
            boolean converted = false;
            File output = null;
            try {
                if (!GeolithNative.load()) {
                    message = "The Geolith/Lithogen ARM64 native libraries are not available in this build.";
                } else if (GeolithNative.findLithogenGame(setId) < 0) {
                    message = "This ROM set is not in the current conversion database: " + setId
                            + ". The original ZIP was left untouched.";
                } else {
                    File outputDirectory = getConvertedDirectory();
                    output = new File(outputDirectory, setId + ".neo");
                    if (output.exists() && !output.delete()) {
                        throw new IOException("Could not replace the previous converted image.");
                    }

                    // First use exact reference CRCs. If only CRCs differ, Lithogen
                    // retries in its non-strict mode automatically. Missing ROMs,
                    // unknown sets and other hard errors still stop the conversion.
                    String result = GeolithNative.convertRomZipToNeo(
                            archive.getAbsolutePath(),
                            output.getAbsolutePath(),
                            setId);
                    converted = result != null && result.startsWith("OK:");
                    if (converted) {
                        message = "The cartridge image was converted and saved in the Converted ROM Library.\n"
                                + "Image: " + output.getName()
                                + "\nThe source ZIP was not modified. You can open or export this .NEO image later.";
                    } else {
                        if (output.exists()) output.delete();
                        message = result == null
                                ? "Lithogen returned no conversion result." : result;
                    }
                }
            } catch (Exception exception) {
                if (output != null && output.exists()) output.delete();
                message = "Could not prepare this ROM: " + exception.getMessage();
            }

            final String resultMessage = message;
            final boolean success = converted;
            final File convertedFile = output;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                convertButton.setEnabled(true);
                libraryStatus.setText(success
                        ? "Converted and saved: " + setId + ".neo"
                        : "Could not open: " + setId);
                if (success) refreshNeoLibrary();
                new AlertDialog.Builder(this)
                        .setTitle(success ? "ROM ready" : "Could not open ROM")
                        .setMessage(resultMessage)
                        .setPositiveButton(success ? "Choose system & play" : "OK",
                                (dialog, which) -> {
                                    if (success && convertedFile != null) {
                                        showSystemTypePicker(convertedFile);
                                    }
                                })
                        .setNegativeButton(success ? "Close" : "Dismiss", null)
                        .show();
            });
        }, "Geolith-ROM-conversion");
        worker.start();
    }


    private void showSystemTypePicker(File neoFile) {
        String[] systems = {
                "Arcade (MVS) — uses neogeo.zip; recommended for many hacks",
                "Console (AES) — uses aes.zip or AES BIOS files inside neogeo.zip"
        };
        int defaultChoice = new File(getRomDirectory(), "neogeo.zip").isFile() ? 0 : 1;
        new AlertDialog.Builder(this)
                .setTitle("Choose Neo Geo system")
                .setSingleChoiceItems(systems, defaultChoice, (dialog, which) -> {
                    dialog.dismiss();
                    launchGeolithGame(neoFile, which == 0 ? "mvs" : "aes");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void launchGeolithGame(File neoFile, String systemType) {
        try {
            File saveDirectory = getSaveDirectory();
            String region = prepareGeolithSystemDirectory(systemType);
            File biosDirectory = new File(getFilesDir(), "geolith-system");

            Intent intent = new Intent(this, GeolithActivity.class);
            intent.putExtra(GeolithActivity.EXTRA_NEO_PATH, neoFile.getAbsolutePath());
            intent.putExtra(GeolithActivity.EXTRA_SYSTEM_DIRECTORY, biosDirectory.getAbsolutePath());
            intent.putExtra(GeolithActivity.EXTRA_SAVE_DIRECTORY, saveDirectory.getAbsolutePath());
            intent.putExtra(GeolithActivity.EXTRA_SYSTEM_TYPE, systemType);
            intent.putExtra(GeolithActivity.EXTRA_REGION, region);
            startActivity(intent);
        } catch (IOException exception) {
            new AlertDialog.Builder(this)
                    .setTitle("Could not start Geolith")
                    .setMessage(exception.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    /**
     * Stages BIOS archives under the exact names expected by Geolith.
     * If aes.zip is absent, a minimal AES archive is derived from the AES BIOS
     * members already present in neogeo.zip. The source ZIP remains untouched.
     *
     * @return the BIOS region selected for the staged archive.
     */
    private String prepareGeolithSystemDirectory(String systemType) throws IOException {
        File sourceDirectory = getRomDirectory();
        File biosDirectory = new File(getFilesDir(), "geolith-system");
        if (!biosDirectory.isDirectory() && !biosDirectory.mkdirs()) {
            throw new IOException("Could not create Geolith's BIOS staging directory.");
        }

        File sourceMvs = new File(sourceDirectory, "neogeo.zip");
        File stagedMvs = new File(biosDirectory, "neogeo.zip");
        if (sourceMvs.isFile()) {
            copyFileAtomically(sourceMvs, stagedMvs);
        } else {
            stagedMvs.delete();
            if ("mvs".equalsIgnoreCase(systemType)) {
                throw new IOException("MVS mode requires neogeo.zip. Import it in the ROM library first.");
            }
        }

        File sourceAes = new File(sourceDirectory, "aes.zip");
        File stagedAes = new File(biosDirectory, "aes.zip");
        if (sourceAes.isFile()) {
            copyFileAtomically(sourceAes, stagedAes);
            return getAesRegionFromArchive(stagedAes);
        }

        if ("aes".equalsIgnoreCase(systemType)) {
            if (!sourceMvs.isFile()) {
                throw new IOException("AES mode requires aes.zip, or neogeo.zip containing neo-po.bin / neo-epo.bin and 000-lo.lo.");
            }
            return createAesArchiveFromMvs(sourceMvs, stagedAes);
        }

        stagedAes.delete();
        return "eu";
    }

    private void copyFileAtomically(File source, File destination) throws IOException {
        File temporary = new File(destination.getParentFile(), destination.getName() + ".tmp");
        try (InputStream input = new FileInputStream(source);
             OutputStream output = new FileOutputStream(temporary, false)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.flush();
        } catch (IOException exception) {
            temporary.delete();
            throw exception;
        }
        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private String getAesRegionFromArchive(File archive) throws IOException {
        boolean hasEuBios = false;
        boolean hasJapanBios = false;
        boolean hasZoomRom = false;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(archive)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (name.equals("neo-epo.bin")) hasEuBios = true;
                else if (name.equals("neo-po.bin")) hasJapanBios = true;
                else if (name.equals("000-lo.lo")) hasZoomRom = true;
            }
        } catch (IOException exception) {
            throw new IOException("Could not read AES BIOS archive: " + archive.getName(), exception);
        }

        if (!hasZoomRom) {
            throw new IOException(archive.getName() + " is missing required member 000-lo.lo.");
        }
        if (hasEuBios) return "eu";
        if (hasJapanBios) return "jp";
        throw new IOException(archive.getName()
                + " must contain neo-epo.bin (Europe/export) or neo-po.bin (Japan).");
    }

    private String createAesArchiveFromMvs(File mvsArchive, File aesDestination)
            throws IOException {
        File temporary = new File(aesDestination.getParentFile(), aesDestination.getName() + ".tmp");
        String[] members = { "neo-epo.bin", "neo-po.bin", "000-lo.lo" };
        java.util.HashMap<String, java.util.zip.ZipEntry> found = new java.util.HashMap<>();

        try (java.util.zip.ZipFile source = new java.util.zip.ZipFile(mvsArchive)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = source.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory()) {
                    found.putIfAbsent(entry.getName().toLowerCase(Locale.ROOT), entry);
                }
            }

            if (!found.containsKey("000-lo.lo")) {
                throw new IOException("neogeo.zip does not contain 000-lo.lo, so it cannot provide the AES BIOS.");
            }
            if (!found.containsKey("neo-epo.bin") && !found.containsKey("neo-po.bin")) {
                throw new IOException("neogeo.zip does not contain neo-epo.bin or neo-po.bin, so it cannot provide the AES BIOS.");
            }

            try (java.util.zip.ZipOutputStream output =
                         new java.util.zip.ZipOutputStream(new FileOutputStream(temporary, false))) {
                for (String member : members) {
                    java.util.zip.ZipEntry sourceEntry = found.get(member);
                    if (sourceEntry == null) continue;

                    output.putNextEntry(new java.util.zip.ZipEntry(member));
                    try (InputStream input = source.getInputStream(sourceEntry)) {
                        byte[] buffer = new byte[32 * 1024];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            output.write(buffer, 0, count);
                        }
                    }
                    output.closeEntry();
                }
            }
        } catch (IOException exception) {
            temporary.delete();
            throw new IOException("Could not prepare AES BIOS from neogeo.zip: "
                    + exception.getMessage(), exception);
        }

        Files.move(temporary.toPath(), aesDestination.toPath(),
                StandardCopyOption.REPLACE_EXISTING);
        return getAesRegionFromArchive(aesDestination);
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

    private void openNeoPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                "application/octet-stream",
                "application/x-neo",
                "application/neo"
        });
        startActivityForResult(intent, REQUEST_IMPORT_NEO);
    }

    private void importNeoFile(Uri uri) {
        String displayName = queryDisplayName(uri);
        if (displayName == null) {
            Toast.makeText(this, "Could not read the selected .NEO file name.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        String fileName = displayName.replace('\\', '/');
        fileName = fileName.substring(fileName.lastIndexOf('/') + 1).trim();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".neo")) {
            Toast.makeText(this, "Choose a Geolith .NEO cartridge image.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        fileName = fileName.replaceAll("[^A-Za-z0-9._ -]", "_");
        if (fileName.isEmpty() || fileName.equalsIgnoreCase(".neo")) {
            Toast.makeText(this, "The selected .NEO file name is invalid.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        File target = new File(getConvertedDirectory(), fileName);
        if (target.exists()) {
            new AlertDialog.Builder(this)
                    .setTitle("Replace cartridge image?")
                    .setMessage(fileName + " already exists in the Converted ROM Library. Replace it?")
                    .setPositiveButton("Replace", (dialog, which) -> copyNeoImage(uri, target))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            copyNeoImage(uri, target);
        }
    }

    private void copyNeoImage(Uri uri, File target) {
        if (importNeoButton != null) importNeoButton.setEnabled(false);
        libraryStatus.setText("Importing " + target.getName() + "…");

        Thread worker = new Thread(() -> {
            File temporary = new File(target.getParentFile(), target.getName() + ".importing");
            boolean success = false;
            String message;
            try (InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                if (input == null) {
                    throw new IOException("The selected file could not be opened.");
                }
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.flush();
                if (temporary.length() == 0) {
                    throw new IOException("The selected .NEO file is empty.");
                }
                Files.move(temporary.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                success = true;
                message = "Imported " + target.getName() + ".";
            } catch (Exception exception) {
                temporary.delete();
                message = "Import failed: " + exception.getMessage();
            }

            final boolean imported = success;
            final String resultMessage = message;
            runOnUiThread(() -> {
                if (importNeoButton != null) importNeoButton.setEnabled(true);
                libraryStatus.setText(resultMessage);
                Toast.makeText(this, resultMessage, Toast.LENGTH_LONG).show();
                if (imported) refreshNeoLibrary();
            });
        }, "Geolith-NEO-import");
        worker.start();
    }

    private void refreshNeoLibrary() {
        if (neoList == null) return;
        neoList.removeAllViews();

        File[] images = getConvertedDirectory().listFiles((directory, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(".neo"));
        if (images == null) images = new File[0];
        Arrays.sort(images, Comparator.comparing(
                File::getName, String.CASE_INSENSITIVE_ORDER));

        if (images.length == 0) {
            addInfoCard(neoList, "No .NEO images yet",
                    "Images created from converted ZIP archives and imported .NEO files will appear here.");
            return;
        }
        for (File image : images) {
            addNeoRow(image);
        }
    }

    private void addNeoRow(File image) {
        LinearLayout card = createCard();

        TextView title = new TextView(this);
        title.setText(image.getName());
        title.setTextColor(primaryText);
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView details = new TextView(this);
        details.setText(String.format(Locale.US, "%.2f MB • Geolith cartridge image",
                image.length() / (1024.0 * 1024.0)));
        details.setTextColor(secondaryText);
        details.setTextSize(12);
        details.setPadding(0, dp(5), 0, dp(7));
        card.addView(details);

        Button openButton = createButton("Open in Geolith", true);
        openButton.setOnClickListener(view -> showSystemTypePicker(image));
        addButtonTo(card, openButton);

        Button saveButton = createButton("Save .NEO copy", false);
        saveButton.setOnClickListener(view -> beginNeoExport(image));
        addButtonTo(card, saveButton);

        addCardTo(neoList, card);
    }

    private void beginNeoExport(File image) {
        if (!image.isFile()) {
            Toast.makeText(this, "The .NEO image is no longer available.",
                    Toast.LENGTH_LONG).show();
            refreshNeoLibrary();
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
