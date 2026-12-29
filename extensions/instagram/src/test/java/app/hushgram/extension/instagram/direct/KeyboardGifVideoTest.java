/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.ContextThemeWrapper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;

/** The video Keyboard GIFs and stickers in chats makes of a picture (#643). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class KeyboardGifVideoTest {
    private static final int SIDE = 480;
    private static final int OPAQUE = 0xff3366cc;

    @Test
    public void clearPixelsTakeTheChatsBackgroundAndOpaqueOnesStay() {
        // A theme whose window is see-through has no solid background, so Dark mode decides.
        int dark = KeyboardGifVideo.fillFor(themed(true, android.R.style.Theme_Translucent_NoTitleBar, 0));
        int light = KeyboardGifVideo.fillFor(themed(false, android.R.style.Theme_Translucent_NoTitleBar, 0));
        assertEquals("a dark chat fills black", Color.BLACK, dark);
        assertEquals("a light chat fills white", Color.WHITE, light);
        // Instagram's own background color comes first where the theme has one (here standing in as colorBackground).
        assertEquals("the chat's own background", 0xfffafafa,
                KeyboardGifVideo.fillFor(themed(false, android.R.style.Theme_Material_Light, android.R.attr.colorBackground)));

        // A sticker: its left half clear, its right half opaque.
        byte[] sticker = png((x, y) -> x < SIDE / 2 ? Color.TRANSPARENT : OPAQUE);
        int[] onDark = frame(sticker, dark);
        int[] onLight = frame(sticker, light);
        assertEquals("a clear pixel takes the dark fill", Color.BLACK, onDark[pixel(10, 10)]);
        assertEquals("and the light one", Color.WHITE, onLight[pixel(10, 10)]);
        assertEquals("an opaque pixel stays", OPAQUE, onDark[pixel(SIDE - 10, 10)]);
        assertEquals(OPAQUE, onLight[pixel(SIDE - 10, 10)]);

        // A picture with no clear pixels comes out as it went in, whatever the fill.
        byte[] photo = png((x, y) -> 0xff000000 | (x * 255 / SIDE) << 16 | (y * 255 / SIDE) << 8 | 0x40);
        int[] photoOnDark = frame(photo, dark);
        int[] photoOnLight = frame(photo, light);
        for (int y = 0; y < SIDE; y += 37) {
            for (int x = 0; x < SIDE; x += 41) {
                int expected = 0xff000000 | (x * 255 / SIDE) << 16 | (y * 255 / SIDE) << 8 | 0x40;
                assertEquals("opaque at " + x + "," + y, expected, photoOnDark[pixel(x, y)]);
                assertEquals(expected, photoOnLight[pixel(x, y)]);
            }
        }
    }

    private interface Shade {
        int at(int x, int y);
    }

    private static byte[] png(Shade shade) {
        Bitmap bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) bitmap.setPixel(x, y, shade.at(x, y));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    /** The first frame the video would hold of [picture], filled with [fill]. */
    private static int[] frame(byte[] picture, int fill) {
        KeyboardGifVideo.Frames frames = KeyboardGifVideo.framesOf(picture);
        assertNotNull(frames);
        KeyboardGifVideo.Painter painter = new KeyboardGifVideo.Painter(frames, fill);
        assertEquals("a 480 picture keeps its size", SIDE, painter.width);
        int[] pixels = painter.at(0).clone();
        painter.recycle();
        return pixels;
    }

    private static int pixel(int x, int y) {
        return y * SIDE + x;
    }

    /**
     * The app's context in Dark mode or not, with [theme], whose resources answer [background] for Instagram's
     * background attribute (0 for none).
     */
    private static Context themed(boolean night, int theme, int background) {
        Context app = RuntimeEnvironment.getApplication();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        Context base = app.createConfigurationContext(config);
        Resources plain = base.getResources();
        @SuppressWarnings("deprecation")
        Resources resources = new Resources(plain.getAssets(), plain.getDisplayMetrics(), plain.getConfiguration()) {
            @Override
            public int getIdentifier(String name, String type, String defPackage) {
                return background != 0 && "attr".equals(type) && KeyboardGifVideo.BACKGROUND_ATTRIBUTE.equals(name)
                        ? background : 0;
            }
        };
        return new ContextThemeWrapper(base, theme) {
            @Override
            public Resources getResources() {
                return resources;
            }
        };
    }
}
