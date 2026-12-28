package com.geolith.app.touch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Background pictures shown in the empty space around the game. One general
 * picture and optionally one per game, already framed to the screen shape.
 */
public final class BackgroundImages {
    public static final String GENERAL = "default";
    private static final int MAX_SIDE = 2400;

    private BackgroundImages() { }

    private static File file(Context context, String name) {
        return new File(new File(context.getFilesDir(), "backgrounds"), name + ".jpg");
    }

    public static boolean exists(Context context, String name) {
        return file(context, name).isFile();
    }

    public static void remove(Context context, String name) {
        file(context, name).delete();
    }

    private static File effective(Context context, String gameId) {
        File own = file(context, "game-" + gameId);
        return own.isFile() ? own : file(context, GENERAL);
    }

    /** Changes whenever the picture a game shows changes. */
    public static String stamp(Context context, String gameId) {
        File chosen = effective(context, gameId);
        return chosen.isFile() ? chosen.getName() + "@" + chosen.lastModified() : "";
    }

    /** The game's own picture, else the general one, else null. */
    public static Bitmap load(Context context, String gameId) {
        File chosen = effective(context, gameId);
        return chosen.isFile() ? BitmapFactory.decodeFile(chosen.getPath()) : null;
    }

    /** Reads a picked image upright and no larger than the screen needs. */
    static Bitmap decode(Context context, Uri uri) throws IOException {
        ImageDecoder.Source source =
                ImageDecoder.createSource(context.getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, unused) -> {
            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetSampleSize(Math.max(1, (longest + MAX_SIDE - 1) / MAX_SIDE));
        });
    }

    static void save(Context context, String name, Bitmap bitmap) throws IOException {
        File target = file(context, name);
        File directory = target.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("No se pudo crear la carpeta de fondos.");
        }
        File temporary = new File(directory, name + ".tmp");
        try (OutputStream out = new FileOutputStream(temporary)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                throw new IOException("No se pudo guardar la imagen.");
            }
        }
        if (!temporary.renameTo(target)) throw new IOException("No se pudo guardar la imagen.");
    }
}
