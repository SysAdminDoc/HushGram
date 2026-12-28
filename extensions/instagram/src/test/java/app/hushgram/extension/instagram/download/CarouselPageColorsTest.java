/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Choose pages draws its list on HushGram's dialog surface, so its rows read in that surface's
 * colours, not in the text colour of the Instagram screen it opened over (#1275: dark text on the
 * dark surface over Instagram's light screens).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class CarouselPageColorsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Test
    public void rowsReadInTheListsOwnColoursOverALightScreen() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        MediaSave.Item photo = new MediaSave.Item(false, Collections.emptyList(), null, null);
        List<CarouselPages.Page> pages = Arrays.asList(
                new CarouselPages.Page(1, false, photo, null),
                new CarouselPages.Page(2, true, null, null));
        AlertDialog list = CarouselPages.show(activity, pages, "owner");
        assertNotNull(list);
        try {
            ScreenColors colors = ScreenColors.current();
            List<CheckBox> boxes = new ArrayList<>();
            collect(list.getWindow().getDecorView(), boxes);
            assertEquals(2, boxes.size());
            assertEquals("a page that saves reads in the dialog's title colour",
                    colors.title, boxes.get(0).getCurrentTextColor());
            assertEquals("a page left out reads in the dialog's summary colour",
                    colors.summary, boxes.get(1).getCurrentTextColor());
        } finally {
            list.dismiss();
        }
    }

    private static void collect(View view, List<CheckBox> boxes) {
        if (view instanceof CheckBox) boxes.add((CheckBox) view);
        if (!(view instanceof ViewGroup)) return;
        for (int index = 0; index < ((ViewGroup) view).getChildCount(); index++) {
            collect(((ViewGroup) view).getChildAt(index), boxes);
        }
    }
}
