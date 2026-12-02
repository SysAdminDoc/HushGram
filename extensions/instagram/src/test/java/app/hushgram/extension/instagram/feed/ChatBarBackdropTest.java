/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #966: a chat's glass message bar shows the chat's theme picture behind wherever it sits. Instagram draws that
 * picture beside the view holding the messages, not in it, so the glass showed the theme's colour in its place, the
 * same wherever the keyboard moved the bar.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33)
public class ChatBarBackdropTest {
    private static final int WIDE = 1080;
    private static final int TALL = 2000;
    private static final int BAR = 150;
    /** Where the picture turns from pink at the top to green at the bottom. */
    private static final int SPLIT = 1400;
    private static final int PINK = 0xffe890b8;
    private static final int GREEN = 0xff2e8b57;
    /** The theme's colour on Instagram's pill, which the glass is tinted from (#683). */
    private static final int PILL = 0xff6b7b4f;
    private static final int BLUE = 0xff2060ff;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private FrameLayout thread;
    private FrameLayout messages;
    private FrameLayout holder;
    private FrameLayout box;

    @Before
    public void prepare() {
        resetSwitches();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        // As Instagram 457 lays a chat out: the theme picture, then the view holding the messages and the bar.
        thread = new FrameLayout(activity);
        LinearLayout picture = new LinearLayout(activity);
        picture.setOrientation(LinearLayout.VERTICAL);
        View top = new View(activity);
        top.setBackgroundColor(PINK);
        picture.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SPLIT));
        View bottom = new View(activity);
        bottom.setBackgroundColor(GREEN);
        picture.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        thread.addView(picture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        messages = new FrameLayout(activity);
        messages.setId(View.generateViewId());
        messages.addView(new View(activity), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        holder = new FrameLayout(activity);
        box = new FrameLayout(activity);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(40);
        pill.setColor(PILL);
        box.setBackground(pill);
        box.addView(new View(activity), new FrameLayout.LayoutParams(40, 40));
        holder.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BAR));
        messages.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BAR, Gravity.BOTTOM));
        thread.addView(messages, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.setContentView(thread);
        layout();
    }

    @After
    public void restore() {
        resetSwitches();
    }

    private static void resetSwitches() {
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_CHAT_BOX_OPACITY.resetToDefault();
        Settings.GLASS_CHAT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
        thread.measure(View.MeasureSpec.makeMeasureSpec(WIDE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(TALL, View.MeasureSpec.EXACTLY));
        thread.layout(0, 0, WIDE, TALL);
    }

    private void frame() {
        box.getViewTreeObserver().dispatchOnPreDraw();
    }

    private void glaze(boolean dark) {
        GlassTopBar.glazeBox(box, messages.getId(), dark, () -> true, FamilyNames.GLASS_CHAT);
        frame();
        assertTrue(GlassTopBar.boxShowing(box));
        assertTrue(GlassTopBar.recorded(box));
    }

    /** What the bar's glass last recorded under its middle, full size and unblurred. */
    private int behindBar() {
        Bitmap drawn = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888);
        assertTrue("no recording to replay", GlassTopBar.replayBackdrop(box, new Canvas(drawn)));
        return drawn.getPixel(50, 25);
    }

    private static void assertColour(String what, int expected, int found) {
        assertEquals(what + ": " + Integer.toHexString(found), Integer.toHexString(expected), Integer.toHexString(found));
    }

    @Test
    public void theBarAtTheBottomShowsThePicturesBottom() {
        glaze(false);

        assertColour("the picture's green behind the bar", GREEN, behindBar());
    }

    /** The keyboard pushes the bar up the screen: the glass records again and shows the picture there. */
    @Test
    public void aBarPushedUpTheScreenShowsThePictureBehindItsNewPlace() {
        glaze(false);
        int recorded = GlassTopBar.recordings(box);

        holder.setTranslationY(-1000);
        frame();

        assertTrue("not recorded again", GlassTopBar.recordings(box) > recorded);
        assertColour("the picture's pink behind the bar's new place", PINK, behindBar());
    }

    /**
     * Instagram moves the whole view holding the messages, the bar inside it where it was: the bar sits somewhere
     * else on the picture, so the glass records again at once.
     */
    @Test
    public void aBarMovedWithTheMessagesRecordsAgainAtOnce() {
        glaze(false);
        int recorded = GlassTopBar.recordings(box);

        messages.setTranslationY(-1000);
        frame();

        assertEquals("recorded again in the same frame", recorded + 1, GlassTopBar.recordings(box));
        assertColour("the picture's pink behind the bar's new place", PINK, behindBar());
    }

    /**
     * A view behind holding glass of HushGram's own is left out: that glass records the messages, this bar with them,
     * and the two would draw each other without end on a phone.
     */
    @Test
    public void aViewBehindHoldingOurGlassIsLeftOut() {
        FrameLayout header = new FrameLayout(activity);
        View glass = new View(activity);
        glass.setBackground(new OwnGlass(BLUE));
        header.addView(glass, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        thread.addView(header, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        layout();
        glaze(false);

        assertColour("the picture, not the glass", GREEN, behindBar());
        assertTrue(GlassTopBar.holdsGlass(header));
    }

    /** A view behind with more in it than the glass looks through is left out, as it can't be sure of it. */
    @Test
    public void aViewBehindTooBigToLookThroughIsLeftOut() {
        FrameLayout crowd = new FrameLayout(activity);
        for (int i = 0; i <= GlassTopBar.BEHIND_SCAN; i++) {
            View one = new View(activity);
            one.setBackgroundColor(BLUE);
            crowd.addView(one, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        thread.addView(crowd, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        layout();
        glaze(false);

        assertColour("the picture, not the crowd", GREEN, behindBar());
    }

    /** A plain view behind the messages is drawn with the picture: a view the chat lays over it shows too. */
    @Test
    public void aPlainViewBehindIsDrawn() {
        View over = new View(activity);
        over.setBackgroundColor(BLUE);
        thread.addView(over, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        layout();
        glaze(false);

        assertColour("the view over the picture", BLUE, behindBar());
        assertTrue(!GlassTopBar.holdsGlass(over));
    }

    /** A story's reply box, kept dark, keeps the dark it always had: only a chat's message bar reaches behind. */
    @Test
    public void aDarkBoxKeepsItsDark() {
        glaze(true);

        assertColour("dark", Color.BLACK, behindBar());
    }

    /** A fill on the view holding the messages hides the picture, so the glass shows the bar's colour there. */
    @Test
    public void aFilledMessagesViewHidesThePicture() {
        messages.setBackground(new ColorDrawable(Color.WHITE));
        glaze(false);

        assertColour("the bar's own colour", PILL, behindBar());
    }

    /** Stands in for a drawable of HushGram's own glass: its class sits in HushGram's packages. */
    private static final class OwnGlass extends ColorDrawable {
        OwnGlass(int colour) {
            super(colour);
        }
    }
}
