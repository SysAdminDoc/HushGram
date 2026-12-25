/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * The [HOME TOP] report's line on the Stories tray floating over Home (#1163): where it sits against the foot of
 * Home's top bar, how many stories its list holds and how many of its pictures loaded, by counts only, and which
 * of HushGram's looks at the top of Home were on.
 */
@RunWith(RobolectricTestRunner.class)
public class FloatingTrayReportTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's list of stories, found by its class's name. */
    public static final class RecyclerView extends LinearLayout {
        public RecyclerView(Context context) {
            super(context);
        }

        public Adapter getAdapter() {
            return new Adapter();
        }
    }

    /** Holds more stories than the list lays out. */
    public static final class Adapter {
        public int getItemCount() {
            return 9;
        }
    }

    @Test
    public void saysWhereTheTraySitsAndWhatItLoaded() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        View bar = new View(activity);
        root.addView(bar, new FrameLayout.LayoutParams(1080, 300));
        FrameLayout overlay = new FrameLayout(activity);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(1080, 400);
        under.topMargin = 220;
        root.addView(overlay, under);
        LinearLayout tray = new LinearLayout(activity);
        overlay.addView(tray, new FrameLayout.LayoutParams(1080, 400));
        RecyclerView list = new RecyclerView(activity);
        tray.addView(list, new LinearLayout.LayoutParams(1080, 400));
        ImageView loaded = new ImageView(activity);
        loaded.setImageDrawable(new BitmapDrawable(activity.getResources(), Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)));
        ImageView waiting = new ImageView(activity);
        waiting.setImageDrawable(new ColorDrawable(0xff000000));
        ImageView empty = new ImageView(activity);
        TextView label = new TextView(activity);
        label.setText("Your story");
        list.addView(loaded, new LinearLayout.LayoutParams(200, 200));
        list.addView(waiting, new LinearLayout.LayoutParams(200, 200));
        list.addView(empty, new LinearLayout.LayoutParams(200, 200));
        list.addView(label, new LinearLayout.LayoutParams(200, 60));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 1920);

        String line = FloatingTrayReport.describe(overlay, bar);
        assertTrue(line, line.startsWith("tray "));
        assertTrue(line, line.contains(", its top 80 under the bar"));
        assertTrue(line, line.contains(", 4 stories laid out of 9"));
        assertTrue(line, line.contains(", pictures 3, with one to show 1, shown 1, labels 1"));
        assertFalse("no text is read", line.contains("Your story"));

        loaded.setAlpha(0f);
        bar.setVisibility(View.GONE);
        line = FloatingTrayReport.describe(overlay, bar);
        assertTrue(line, line.contains(", no top bar showing"));
        assertTrue(line, line.contains(", pictures 3, with one to show 1, shown 0"));
    }

    @Test
    public void anEmptyOrMissingOverlaySaysSo() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertEquals("no floating tray on screen", FloatingTrayReport.describe(null, null));
        assertEquals("nothing floating, the overlay is empty", FloatingTrayReport.describe(new FrameLayout(activity), null));
    }

    @Test
    public void theLookLandsInTheReport() {
        HomeTopReport.forgetForTests();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FloatingTrayReport.look(activity);
        String notes = String.join("\n", HomeTopReport.notes());
        assertTrue(notes, notes.contains(FloatingTrayReport.WHO + ": no floating tray on screen"));
        HomeTopReport.forgetForTests();
    }

    @Test
    public void namesTheLooksOnAtTheTopOfHome() {
        assertEquals("no Home looks on", FloatingTrayReport.looks());
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        Settings.KEEP_HOME_PLACE.save(true);
        try {
            assertEquals("looks on: See-through status bar, Keep your place in Home", FloatingTrayReport.looks());
        } finally {
            Settings.SEE_THROUGH_STATUS_BAR.resetToDefault();
            Settings.KEEP_HOME_PLACE.resetToDefault();
        }
    }
}
