/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Toasts above the tab bar (#1084): HushGram's own toasts, as {@link Utils#showToast} shows them, sit a gap above the
 * tab bar in its look while the switch is on, one after another for as long as Android's would, and stay Android's
 * with the switch off, HushGram paused, or no tab bar shown.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
public class BarToastTest {
    private static final int BAR_ID = 0x7f0b0130;
    private static final int BAR_COLOR = 0xff123456;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private LinearLayout bar;

    @Before
    public void prepare() {
        HookStatus.clear();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.GLASS_TAB_BAR.save(false);
        GlassTabBar.idForTests(GlassTabBar.TAB_BAR, BAR_ID);
        BarToast.install();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        FrameLayout root = new FrameLayout(activity);
        bar = new LinearLayout(activity);
        bar.setId(BAR_ID);
        bar.setBackgroundColor(BAR_COLOR);
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.BOTTOM));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        GlassTabBar.nowInFront(activity);
    }

    @After
    public void restore() {
        BarToast.resetForTests();
        Utils.setToastSpot(null);
        GlassMenu.resetForTests();
        GlassTabBar.resetForTests();
        GlassTabBar.idForTests(GlassTabBar.TAB_BAR, null);
        controller.pause().stop().destroy();
        Settings.TOASTS_ABOVE_TAB_BAR.resetToDefault();
        Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Off by default: a toast is Android's, as it always was, with no window of HushGram's over the bar. */
    @Test
    public void offTheToastIsAndroidsAsBefore() {
        assertEquals(Boolean.FALSE, Settings.TOASTS_ABOVE_TAB_BAR.defaultValue);
        Utils.showToast("Saved", Toast.LENGTH_SHORT);
        ShadowLooper.idleMainLooper();
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("Saved", ShadowToast.getTextOfLatestToast());
        assertNull(BarToast.shownForTests());
    }

    /**
     * On, a toast sits in the middle a gap above Instagram's bar, in the bar's own color with text that reads on it,
     * never taking a touch or the keyboard. A second one waits for the first to go, and each stays as long as
     * Android's would.
     */
    @Test
    public void onItSitsAboveTheBarInItsColorsOneAfterAnother() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Utils.showToast("Saved", Toast.LENGTH_SHORT);
        // On the main thread the toast shows at once, its time running from here.
        long shownAt = SystemClock.uptimeMillis();
        Utils.showToast("Already saved", Toast.LENGTH_LONG);
        ShadowLooper.idleMainLooper();
        assertEquals("no toast of Android's", 0, ShadowToast.shownToastCount());
        Dialog first = BarToast.shownForTests();
        assertNotNull("shown above the bar", first);
        assertTrue(first.isShowing());
        assertEquals("Saved", words(first).getText().toString());
        assertEquals("white on the bar's dark blue", BarToast.TEXT_ON_DARK, words(first).getCurrentTextColor());
        assertEquals(BAR_COLOR, ((GradientDrawable) first.getWindow().getDecorView().getBackground()).getColor().getDefaultColor());

        WindowManager.LayoutParams where = first.getWindow().getAttributes();
        assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, where.gravity);
        int[] at = new int[2];
        bar.getLocationOnScreen(at);
        View decor = activity.getWindow().getDecorView();
        int[] screen = new int[2];
        decor.getLocationOnScreen(screen);
        assertTrue("the bar is laid out", at[1] > 0 && at[1] < screen[1] + decor.getHeight());
        assertEquals("a gap above the bar's top", screen[1] + decor.getHeight() - at[1] + dp(BarToast.GAP_DP), where.y);
        assertTrue("takes no touch", (where.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertTrue("takes no keyboard", (where.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        assertEquals("dims nothing", 0, where.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        assertTrue(where.width > 0 && where.width <= decor.getWidth() - 2 * dp(BarToast.SIDE_DP));

        // Watched every 10 ms: up and its turn until about when Android's would go, then gone.
        StringBuilder seen = new StringBuilder();
        long goneAt = -1;
        while (goneAt < 0 && SystemClock.uptimeMillis() - shownAt <= BarToast.SHORT_MS + 100) {
            long now = SystemClock.uptimeMillis() - shownAt;
            boolean turn = BarToast.shownForTests() == first;
            boolean up = first.isShowing();
            seen.append(now).append(turn ? 'T' : 't').append(up ? 'U' : 'u').append(' ');
            if (!turn || !up) goneAt = now;
            else idleFor(10);
        }
        assertTrue("stays as long as Android's: " + seen, goneAt >= BarToast.SHORT_MS - 50 && goneAt <= BarToast.SHORT_MS + 10);
        idleFor(Math.max(0, shownAt + BarToast.SHORT_MS - SystemClock.uptimeMillis()));
        assertFalse("gone when Android's would be", first.isShowing());
        assertNull("a pause before the next: " + seen, BarToast.shownForTests());
        idleFor(BarToast.BETWEEN_MS);
        Dialog second = BarToast.shownForTests();
        assertNotNull(second);
        assertEquals("Already saved", words(second).getText().toString());
        idleFor(BarToast.LONG_MS);
        assertFalse(second.isShowing());
        assertNull(BarToast.shownForTests());
        assertEquals(0, ShadowToast.shownToastCount());
        String line = reportLine(FamilyNames.GLASS_TAB_BAR);
        assertTrue(line, line.contains(BarToast.COUNT_SHOWN + " 2"));
    }

    /** On the glass pill the toast is the pill's glass under Tint color, see-through over a blur and firmer without. */
    @Test
    public void onTheGlassPillItIsThePillsGlass() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.LIGHT);
        Settings.GLASS_TAB_BAR_OPACITY.save(100);
        GlassTabBar.apply(activity);
        ShadowLooper.idleMainLooper();
        assertTrue("the bar wears the glass", GlassTabBar.wearsGlass(bar));
        for (boolean blurs : new boolean[] {true, false}) {
            GlassMenu.blursForTests = blurs;
            Utils.showToast("Saved", Toast.LENGTH_SHORT);
            ShadowLooper.idleMainLooper();
            Dialog shown = BarToast.shownForTests();
            assertNotNull(shown);
            assertEquals("blurred " + blurs, GlassTabBar.glassFill(GlassTabBar.GLASS_LIGHT, false, blurs, 1f),
                    ((GradientDrawable) shown.getWindow().getDecorView().getBackground()).getColor().getDefaultColor());
            assertEquals("dark text on light glass", BarToast.TEXT_ON_LIGHT, words(shown).getCurrentTextColor());
            idleFor(BarToast.SHORT_MS + BarToast.BETWEEN_MS);
            assertNull(BarToast.shownForTests());
        }
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /** With no tab bar shown, or HushGram paused, the toast is Android's again. */
    @Test
    public void noBarShownOrPausedLeavesItToAndroid() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        bar.setVisibility(View.GONE);
        ShadowLooper.idleMainLooper();
        Utils.showToast("No bar", Toast.LENGTH_SHORT);
        ShadowLooper.idleMainLooper();
        assertNull(BarToast.shownForTests());
        assertEquals("No bar", ShadowToast.getTextOfLatestToast());

        bar.setVisibility(View.VISIBLE);
        ShadowLooper.idleMainLooper();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(BarToast.wanted());
        Utils.showToast("Paused", Toast.LENGTH_SHORT);
        ShadowLooper.idleMainLooper();
        assertNull(BarToast.shownForTests());
        assertEquals("Paused", ShadowToast.getTextOfLatestToast());
        assertEquals(2, ShadowToast.shownToastCount());
    }

    /** The activity going behind takes its toast with it, and a toast cut short makes way for the next at once. */
    @Test
    public void leavingTheScreenOrCuttingItShortTakesItAway() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Runnable cut = Utils.toastSpot(activity.getApplicationContext(), "Saving", false);
        assertNotNull(cut);
        Utils.toastSpot(activity.getApplicationContext(), "Saved", false);
        Dialog first = BarToast.shownForTests();
        assertNotNull(first);
        cut.run();
        assertFalse(first.isShowing());
        Dialog next = BarToast.shownForTests();
        assertNotNull("the next one at once", next);
        assertEquals("Saved", words(next).getText().toString());
        BarToast.leaving(activity);
        assertFalse("gone with its screen", next.isShowing());
        idleFor(BarToast.SHORT_MS + BarToast.BETWEEN_MS);
        assertNull(BarToast.shownForTests());
    }

    /** Instagram's messages too (#1084) starts off, under Toasts above the tab bar. */
    @Test
    public void instagramsMessagesTooStartsOffUnderToastsAboveTheTabBar() {
        assertEquals(Boolean.FALSE, Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.defaultValue);
        assertEquals(Collections.singletonList(Settings.TOASTS_ABOVE_TAB_BAR), Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.getParentSettings());
        Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.save(true);
        assertFalse("not without Toasts above the tab bar", BarToast.instagramsWanted());
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        assertTrue(BarToast.instagramsWanted());
    }

    /** With the choice off, Instagram's toast is made and shown by Android as before, its words and all. */
    @Test
    public void choiceOffInstagramsToastIsAndroidsAsBefore() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Toast toast = BarToast.makeText(activity, "Link copied", Toast.LENGTH_SHORT);
        assertEquals("Link copied", BarToast.words(toast).toString());
        BarToast.offer(toast);
        ShadowLooper.idleMainLooper();
        assertNull(BarToast.shownForTests());
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("Link copied", ShadowToast.getTextOfLatestToast());
    }

    /**
     * With the choice on, the words of Instagram's toast show above the bar in place of it, made from text or a string
     * id, one after the other, and cancelling the toast takes its words away.
     */
    @Test
    public void choiceOnTheBarToastTakesInstagramsWords() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.save(true);
        Toast copied = BarToast.makeText(activity, "Link copied", Toast.LENGTH_SHORT);
        Toast cancelled = BarToast.makeText(activity, android.R.string.cancel, Toast.LENGTH_LONG);
        BarToast.offer(copied);
        BarToast.offer(cancelled);
        ShadowLooper.idleMainLooper();
        assertEquals("no toast of Android's", 0, ShadowToast.shownToastCount());
        Dialog first = BarToast.shownForTests();
        assertNotNull(first);
        assertEquals("Link copied", words(first).getText().toString());
        BarToast.cancel(copied);
        assertFalse("cancelled with Instagram's toast", first.isShowing());
        Dialog second = BarToast.shownForTests();
        assertNotNull("the next one at once", second);
        assertEquals(activity.getText(android.R.string.cancel).toString(), words(second).getText().toString());
        idleFor(BarToast.LONG_MS + BarToast.BETWEEN_MS);
        assertNull(BarToast.shownForTests());
        assertEquals(0, ShadowToast.shownToastCount());
        String line = reportLine(FamilyNames.GLASS_TAB_BAR);
        assertTrue(line, line.contains(BarToast.COUNT_INSTAGRAMS + " 2"));
    }

    /**
     * Instagram's own toast is a box of its own drawn in the middle of the screen: its words show above the bar. A toast
     * with no words in it, or shown with no tab bar, is Android's as before.
     */
    @Test
    @SuppressWarnings("deprecation")
    public void instagramsOwnBoxGivesItsWordsAndOneWithoutWordsStays() {
        Settings.TOASTS_ABOVE_TAB_BAR.save(true);
        Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.save(true);
        Toast box = new Toast(activity);
        LinearLayout drawn = new LinearLayout(activity);
        drawn.addView(new ImageView(activity));
        TextView text = new TextView(activity);
        text.setText("Added to your story");
        drawn.addView(text);
        box.setView(drawn);
        BarToast.offer(box);
        ShadowLooper.idleMainLooper();
        Dialog shown = BarToast.shownForTests();
        assertNotNull(shown);
        assertEquals("Added to your story", words(shown).getText().toString());
        assertEquals(0, ShadowToast.shownToastCount());
        BarToast.cancel(box);
        assertNull(BarToast.shownForTests());

        Toast picture = new Toast(activity);
        picture.setView(new ImageView(activity));
        BarToast.offer(picture);
        ShadowLooper.idleMainLooper();
        assertNull("no words to show", BarToast.shownForTests());
        assertEquals(1, ShadowToast.shownToastCount());

        bar.setVisibility(View.GONE);
        ShadowLooper.idleMainLooper();
        BarToast.offer(BarToast.makeText(activity, "No bar", Toast.LENGTH_SHORT));
        ShadowLooper.idleMainLooper();
        assertNull(BarToast.shownForTests());
        assertEquals(2, ShadowToast.shownToastCount());
        assertEquals("No bar", ShadowToast.getTextOfLatestToast());
    }

    private static TextView words(Dialog dialog) {
        TextView found = find(dialog.getWindow().getDecorView());
        assertNotNull("the toast's text", found);
        return found;
    }

    private static TextView find(View view) {
        if (view instanceof TextView) return (TextView) view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = find(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private static String reportLine(String family) {
        for (String line : HookStatus.report()) {
            if (line.startsWith(family + ":")) return line;
        }
        return "";
    }

    private static void idleFor(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private int dp(int dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }
}
