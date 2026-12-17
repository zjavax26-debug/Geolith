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
            " !¡\"#$%&'\\u0060()[]*+,-./:;<=>?¿@_0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzáéíóúüñÁÉÍÓÚÜÑ\\^{}|~";

    // Eight row bytes per glyph, encoded once to keep the source compact.
    private static final String GLYPH_DATA =
            "AAAAAAAAAAAYGBgYGAAYABgAGBgYGBgAZmYkAAAAAABsbP5s/mxsABh+wHwG/BgAxswYMGDGhgA4bDh23Mx2ABgYMAAAAAAAMBgMAAAAAAAMGDAwMBgMADAYDAwMGDAAPDAwMDAwPAA8DAwMDAw8AABmPP88ZgAAABgYfhgYAAAAAAAAGBgwAAAAAH4AAAAAAAAAAAAYGAAGDBgwYMAAAAAYGAAYGAAAABgYABgYMAAGDBgwGAwGAAAAfgB+AAAAYDAYDBgwYAB8xgwYGAAYABgAGBgwYz4AfMbe3tzAfgAAAAAAAAD+AHzGztbmxnwAGDh4GBgYfgB8xgYcYMD+AHzGBjwGxnwADh42Zv8GBgD+wPwGBsZ8ADxgwPzGxnwA/sYMGDAwMAB8xsZ8xsZ8AHzGxn4GDHgAPGbD///DwwD8xsb8xsb8AD5jwMDAYz4A+MzGxsbM+AD+wMD8wMD+AP7AwPzAwMAAPmPAz8NjPgDDw8P/w8PDAH4YGBgYGH4AHwYGBsbGfADGzNjw2MzGAMDAwMDAwP4Aw+f/28PDwwDD4/Pbz8fDADxmw8PDZjwA/MbG/MDAwAA8ZsPD224/APzGxvzYzMYAfMbAfAbGfAD/GBgYGBgYAMPDw8PDw34Aw8PDw2Y8GADDw8Pb/+fDAMNmPBg8ZsMAw2Y8GBgYGAD+BgwYMGD+AAAAfAZ+xn4AwMD8xsbG/AAAAHzGwMZ8AAYGfsbGxn4AAAB8xv7AfAAeMHwwMDAwAAB+xsZ+BnwAwMD8xsbGxgAYADgYGBg8AAwAHAwMzHgAwMDM2PDYzAA4GBgYGBg8AAAA7P7W1sYAAAD8xsbGxgAAAHzGxsZ8AAD8xsb8wMAAAH7Gxn4GBwAAANzmwMDAAAAAfsB8BvwAMDB8MDA2HAAAAMbGxsZ+AAAAxsbGbDgAAADG1tb+bAAAAMZsOGzGAADGxsZ+BnwAAAD+DDhg/gAMGHwGfsZ+AAwYfMb+wHwADBg4GBgYPAAMGHzGxsZ8AAwYxsbGxn4AZgDGxsbGfgB23AD8xsbGAAwYPGb/w8MADBj+wPzA/gAMGH4YGBh+AAwYPGbDZjwADBjDw8PDfgBmAMPDw8N+AHbcw+Pzz8MAwGAwGAwGAwAQOGzGAAAAAA4YGHAYGA4AcBgYDhgYcAAYGBgYGBgYAAAAMkwAAAAA";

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
