package com.geolith.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.Base64;
import android.util.SparseArray;

import java.text.Normalizer;
import java.util.Arrays;

/** Compact 8x8 bitmap glyph atlas used by the NeoLith interface. */
public final class NeoRageFontAtlas {
    private static final int GLYPH_SIZE = 8;
    private static final int ATLAS_COLUMNS = 16;

    // Atlas2 character order, including Spanish Latin-1 glyphs. The last six
    // characters complete printable ASCII and use small hand-authored patterns.
    private static final String CHARACTERS =
            " !¡\"#$%&'\u0060()[]*+,-./:;<=>?¿@_0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzáéíóúüñÁÉÍÓÚÜÑ\\^{}|~";

    // Eight row bytes per glyph, encoded once to keep the source compact.
    private static final String GLYPH_DATA =
            "AAAAAAAAAAAAGBgYGAAYGAAqICz88BAeANhIAAAAAAAABEZ8xnzEQAAQfpB8EvwQAOKk6BAuSo4AYJCQYJaYdADAQAAAAAAA" +
            "AICAYQABAwEAYMCAgIDAYADAYCAgIGDAABwQEBAQHAAAOAgICAg4AADCZDgYLEaCABAQEP4QEBAAAAAAAGAgAAAAAAB+AAAA" +
            "AAAAAABgYAAABgwYMGDAgAAwMAAAMDAAADAwADAwECAADjjg4DgOAAAAfgAAfgAAAHAcBwcccAAAPG5uHBgAGAAAHx8YGBgf" +
            "HxgYGJifnwAxMTAYNR8KAAB87sbGxu58ADgYGBgYGDwAPGZmDhw4fgA8ZgYcBmY8ABw8bEx+DAwAfmBgfAZmPAA8ZmB8ZmY8" +
            "AH5GBgwMGBgAPGZmPGZmPAA8ZmY+BgY8ADhsxsb+xsYA/MbG/MbG/AB8xsbAxsZ8APzOxsbGzvwA/sDA/MDA/gD+wMD8wMDA" +
            "AHzGwN7GxnwAxsbG/sbGxgA8GBgYGBg8AAYGBgbGxnwAxszY8PzOxgDAwMDAwMD+AMbu/tbGxsYA5vb+3s7GxgB87sbGxu58" +
            "APzGxvzAwMAAfMbGxv7EegD8xsb8yMzGAHzGwHwGxnwAfhgYGBgYGADGxsbGxu58AMbGbGw4OBAAxsbG1v7uxgDG7Hg4fM6G" +
            "AMLmfDgYGBgA/g4cOHDg/gAAADgMPGw+AGBgYHxmZnwAAAA8ZmBmPAAGBgY+ZmY+AAAAPGZ+YDwADBgYfhgYGAA+ZmY+BmY8" +
            "AMDAwPjMzMwAGAAYGBgYGAAMAAwMDGw4AGBkbHh8bmYAGBgYGBgYGAAAAHx+ampqAAAAfGZmZmYAAAA8ZmZmPAAAAPjMzPjA" +
            "AAAAPmZmPgYAAABseHBgYAAAAH5gfgZ+ABgYPBgYGAwAAGZmZmZmPAAAZmYkPBgYAACEhLT8zMwAAEJmPBg8ZgAAQmI2Hhw4" +
            "AAB+Dhw4cH7+8BAQCAgICEIEBAQEDDgw/ggICAgYcGAQEFRUkpKSEAAAAAABAgEAAACo/IwAgKACBAQECBh4cAgMPEBAQD4+" +
            "GDAgQEBgPBwIECAgIBAeDoSEhJy2plxYAADBwAMBAMYAAODA8CAAGBgIbIqKCHhwAEQofBD+EBAACh81GDAwMAB8xrqiusZ8" +
            "AEBA8KDwGLDi4mbDZ8yGAKgIDPz+Bg4A"
            ;

    private static final int FALLBACK_INDEX = CHARACTERS.indexOf('?');
    private static final int[] LATIN1_INDEX = new int[256];
    private static final Bitmap ATLAS;
    private static final Rect[] SOURCE_RECTS;
    private static final RectF DESTINATION = new RectF();
    private static final Paint ATLAS_PAINT = new Paint();
    private static final SparseArray<PorterDuffColorFilter> COLOR_FILTERS =
            new SparseArray<>(8);

    static {
        Arrays.fill(LATIN1_INDEX, FALLBACK_INDEX);
        for (int i = 0; i < CHARACTERS.length(); i++) {
            char character = CHARACTERS.charAt(i);
            if (character < LATIN1_INDEX.length) {
                LATIN1_INDEX[character] = i;
            }
        }

        ATLAS_PAINT.setFilterBitmap(false);
        ATLAS_PAINT.setAntiAlias(false);
        ATLAS_PAINT.setDither(false);

        byte[] glyphBytes = Base64.decode(GLYPH_DATA, Base64.NO_WRAP);
        if (glyphBytes.length != CHARACTERS.length() * GLYPH_SIZE) {
            throw new IllegalStateException("NeoRage glyph data does not match its character table.");
        }

        int rows = (CHARACTERS.length() + ATLAS_COLUMNS - 1) / ATLAS_COLUMNS;
        ATLAS = Bitmap.createBitmap(
                ATLAS_COLUMNS * GLYPH_SIZE,
                rows * GLYPH_SIZE,
                Bitmap.Config.ARGB_8888);

        for (int glyphIndex = 0; glyphIndex < CHARACTERS.length(); glyphIndex++) {
            int baseX = (glyphIndex % ATLAS_COLUMNS) * GLYPH_SIZE;
            int baseY = (glyphIndex / ATLAS_COLUMNS) * GLYPH_SIZE;
            for (int row = 0; row < GLYPH_SIZE; row++) {
                int rowBits = glyphBytes[glyphIndex * GLYPH_SIZE + row] & 0xff;
                for (int column = 0; column < GLYPH_SIZE; column++) {
                    if ((rowBits & (1 << (7 - column))) != 0) {
                        ATLAS.setPixel(baseX + column, baseY + row, 0xffffffff);
                    }
                }
            }
        }

        SOURCE_RECTS = new Rect[CHARACTERS.length()];
        for (int i = 0; i < SOURCE_RECTS.length; i++) {
            int left = (i % ATLAS_COLUMNS) * GLYPH_SIZE;
            int top = (i / ATLAS_COLUMNS) * GLYPH_SIZE;
            SOURCE_RECTS[i] = new Rect(left, top, left + GLYPH_SIZE, top + GLYPH_SIZE);
        }
    }

    private NeoRageFontAtlas() {
    }

    /**
     * Applies bitmap glyphs to supported characters. Non-Latin Unicode symbols
     * (such as the page navigation dots) remain rendered by Android's text engine.
     */
    public static CharSequence styledText(CharSequence source) {
        if (source == null || source.length() == 0) {
            return "";
        }

        String normalized = Normalizer.normalize(source, Normalizer.Form.NFC);
        SpannableString result = new SpannableString(normalized);

        for (int i = 0; i < normalized.length(); i++) {
            char character = normalized.charAt(i);
            if (character == '\n' || character == '\r' || character == '\t') {
                continue;
            }

            if (character >= LATIN1_INDEX.length) {
                // Preserve symbols such as ● and ○ in the platform font.
                continue;
            }

            result.setSpan(
                    new GlyphSpan(LATIN1_INDEX[character]),
                    i,
                    i + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }

    private static PorterDuffColorFilter colorFilter(int color) {
        synchronized (COLOR_FILTERS) {
            PorterDuffColorFilter filter = COLOR_FILTERS.get(color);
            if (filter == null) {
                filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
                COLOR_FILTERS.put(color, filter);
            }
            return filter;
        }
    }

    private static final class GlyphSpan extends ReplacementSpan {
        private final int glyphIndex;

        GlyphSpan(int glyphIndex) {
            this.glyphIndex = glyphIndex;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end,
                           Paint.FontMetricsInt fontMetrics) {
            int cellSize = Math.max(1, Math.round(paint.getTextSize()));
            if (fontMetrics != null) {
                int ascent = -Math.max(1, Math.round(cellSize * 0.875f));
                int descent = Math.max(0, Math.round(cellSize * 0.125f));
                fontMetrics.ascent = ascent;
                fontMetrics.descent = descent;
                fontMetrics.top = ascent;
                fontMetrics.bottom = descent;
            }
            return cellSize;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            float cellSize = Math.max(1f, paint.getTextSize());
            float glyphTop = y - cellSize * 0.875f;
            DESTINATION.set(x, glyphTop, x + cellSize, glyphTop + cellSize);
            ATLAS_PAINT.setColorFilter(colorFilter(paint.getColor()));
            canvas.drawBitmap(ATLAS, SOURCE_RECTS[glyphIndex], DESTINATION, ATLAS_PAINT);
        }
    }
}
