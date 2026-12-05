/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** The newer tab bar's icons take the picked color, selected and not, and give it back (#187). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AccentTabIconsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int BAR = 0x7f0b4099;
    private static final int ICON = 0x7f0b40a5;
    private static final int[] SELECTED = {android.R.attr.state_selected};
    private static final int[] PLAIN = {};
    private static final int WHITE = 0xffffffff;
    private static final int GRAY = 0xff737373;
    private static final int ON_DARK = 0xff85a1ff;
    private static final int ON_LIGHT = 0xff3143e3;

    private Activity activity;

    @Before
    public void prepare() {
        reset();
        activity = Robolectric.buildActivity(Activity.class).create().get();
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
    }

    @After
    public void reset() {
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_ICONS.resetToDefault();
        AccentTabIcons.resetForTests();
        HookStatus.clear();
    }

    private static ColorStateList instagrams(int selected, int plain) {
        return new ColorStateList(new int[][] {SELECTED, PLAIN}, new int[] {selected, plain});
    }

    private ImageView icon(ColorStateList tint) {
        ImageView icon = new ImageView(activity);
        icon.setId(ICON);
        icon.setImageTintList(tint);
        return icon;
    }

    private static int shade(int link, AccentHue hue, int alpha) {
        return (alpha << 24) | (AccentColor.swap(link, hue) & 0xffffff);
    }

    private static void assertTint(ImageView icon, int selected, int plain) {
        ColorStateList now = icon.getImageTintList();
        assertEquals("the tab you're on", Integer.toHexString(selected), Integer.toHexString(now.getColorForState(SELECTED, 0)));
        assertEquals("the other tabs", Integer.toHexString(plain), Integer.toHexString(now.getColorForState(PLAIN, 0)));
    }

    @Test
    public void bothStatesTakeThePickedColor() {
        ColorStateList theirs = instagrams(WHITE, GRAY);
        ImageView icon = icon(theirs);

        assertTrue(AccentTabIcons.tint(icon));
        assertTint(icon, shade(ON_DARK, AccentHue.TEAL, 0xff), shade(ON_LIGHT, AccentHue.TEAL, 0x99));
        assertTrue("counted", HookStatus.report().toString().contains(AccentTheme.NEWER_TAB_ICONS));

        ColorStateList given = icon.getImageTintList();
        assertFalse("the next frame leaves it", AccentTabIcons.tint(icon));
        assertSame(given, icon.getImageTintList());
    }

    @Test
    public void theSwitchOffGivesInstagramsTintBack() {
        ColorStateList theirs = instagrams(WHITE, GRAY);
        ImageView icon = icon(theirs);
        AccentTabIcons.tint(icon);

        Settings.ACCENT_ICONS.save(false);
        assertTrue(AccentTabIcons.tint(icon));
        assertSame(theirs, icon.getImageTintList());
        assertFalse(AccentTabIcons.tint(icon));
        assertSame(theirs, icon.getImageTintList());

        Settings.ACCENT_ICONS.save(true);
        Settings.ACCENT_COLOR.save(false);
        icon.setImageTintList(theirs);
        assertFalse("accent off", AccentTabIcons.tint(icon));
        assertSame(theirs, icon.getImageTintList());
    }

    /** Instagram sets the tint again when the bar is rebuilt or the theme changes: that tint is the one kept. */
    @Test
    public void aTintInstagramSetsLaterIsTintedAndKept() {
        ImageView icon = icon(instagrams(WHITE, GRAY));
        AccentTabIcons.tint(icon);

        ColorStateList light = instagrams(GlassTabBar.ICON_ON_LIGHT, GRAY);
        icon.setImageTintList(light);
        assertTrue(AccentTabIcons.tint(icon));
        assertTint(icon, shade(ON_LIGHT, AccentHue.TEAL, 0xff), shade(ON_LIGHT, AccentHue.TEAL, 0x99));

        AccentTabIcons.putBack();
        assertSame(light, icon.getImageTintList());
    }

    @Test
    public void anotherPickedColorIsTakenAtTheNextFrame() {
        ImageView icon = icon(instagrams(WHITE, GRAY));
        AccentTabIcons.tint(icon);

        Settings.ACCENT_HUE.save(AccentHue.PURPLE);
        assertTrue(AccentTabIcons.tint(icon));
        assertTint(icon, shade(ON_DARK, AccentHue.PURPLE, 0xff), shade(ON_LIGHT, AccentHue.PURPLE, 0x99));
    }

    /** A colored tint, no tint and a list of another kind are left as Instagram set them. */
    @Test
    public void nothingNeutralIsLeftAlone() {
        ColorStateList blue = instagrams(0xff0095f6, 0xff4a5df9);
        ImageView colored = icon(blue);
        assertFalse(AccentTabIcons.tint(colored));
        assertFalse(AccentTabIcons.tint(colored));
        assertSame(blue, colored.getImageTintList());

        ImageView none = icon(null);
        assertFalse(AccentTabIcons.tint(none));
        assertNull(none.getImageTintList());
        assertNull(AccentTheme.newerTabIcon(null));
    }

    @Test
    public void theIconsAreFoundUnderTheBar() {
        FrameLayout bar = new FrameLayout(activity);
        LinearLayout tabs = new LinearLayout(activity);
        FrameLayout tab = new FrameLayout(activity);
        ImageView home = icon(null);
        View label = new View(activity);
        label.setId(ICON);
        ImageView badge = new ImageView(activity);
        bar.addView(tabs);
        tabs.addView(tab);
        tab.addView(home);
        tab.addView(label);
        tab.addView(badge);

        assertEquals(Collections.singletonList(home), AccentTabIcons.icons(bar, ICON));
        assertEquals(Collections.emptyList(), AccentTabIcons.icons(new FrameLayout(activity), ICON));
    }

    @Test
    public void eachFrameTintsTheBarOnScreen() {
        FrameLayout root = new FrameLayout(activity);
        LinearLayout bar = new LinearLayout(activity);
        bar.setId(BAR);
        ImageView home = icon(instagrams(WHITE, GRAY));
        ImageView reels = icon(instagrams(WHITE, GRAY));
        bar.addView(home);
        bar.addView(reels);
        root.addView(bar);
        activity.setContentView(root);
        AccentTabIcons.idsForTests(BAR, ICON);
        AccentTabIcons.Session session = new AccentTabIcons.Session();

        assertTrue(AccentTabIcons.apply(activity, session, true));
        for (ImageView icon : Arrays.asList(home, reels)) {
            assertTint(icon, shade(ON_DARK, AccentHue.TEAL, 0xff), shade(ON_LIGHT, AccentHue.TEAL, 0x99));
        }
        assertFalse("nothing new", AccentTabIcons.apply(activity, session, false));

        AccentTabIcons.idsForTests(0, ICON);
        assertFalse("no tab bar id", AccentTabIcons.apply(activity, new AccentTabIcons.Session(), true));
    }

    /** The glass draws its icons in one color (#875), which takes the picked color's shade too. */
    @Test
    public void theGlassIconsTakeThePickedColor() {
        assertEquals(shade(ON_DARK, AccentHue.TEAL, 0xff), AccentTheme.glassTabIcons(Color.WHITE));
        assertEquals(shade(ON_LIGHT, AccentHue.TEAL, 0xff), AccentTheme.glassTabIcons(GlassTabBar.ICON_ON_LIGHT));

        Settings.ACCENT_ICONS.save(false);
        assertEquals(Color.WHITE, AccentTheme.glassTabIcons(Color.WHITE));
        Settings.ACCENT_ICONS.save(true);
        Settings.ACCENT_COLOR.save(false);
        assertEquals(GlassTabBar.ICON_ON_LIGHT, AccentTheme.glassTabIcons(GlassTabBar.ICON_ON_LIGHT));
    }
}
