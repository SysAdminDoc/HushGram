/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumSet;

import app.hushgram.extension.instagram.feed.LikePicture;
import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Heart picture (#937): the rows under Grow the heart wait for Change the like animation, pick a
 * picture or GIF with Android's file picker and keep it as it came, say a refused file in a toast,
 * and the remove row takes the picture away. A settings file leaves the picture out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class LikePictureSettingsTest {
    private static final Uri DOCUMENT = Uri.parse("content://test-documents/heart.png");

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        Settings.CHANGE_LIKE_ANIMATION.resetToDefault();
        Settings.GROW_LIKE_HEART.resetToDefault();
        Settings.LIKE_ANIMATION.resetToDefault();
        Settings.LIKE_PICTURE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.CHANGE_LIKE_ANIMATION.resetToDefault();
        Settings.GROW_LIKE_HEART.resetToDefault();
        Settings.LIKE_ANIMATION.resetToDefault();
        Settings.LIKE_PICTURE.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        File copy = copy();
        if (copy.exists()) assertTrue(copy.delete());
    }

    private static File copy() {
        return LikePicture.file(RuntimeEnvironment.getApplication());
    }

    private void open() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.LIKE_ANIMATION);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference find(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    @Test public void theRowsSitUnderGrowTheHeartAndWaitForTheSwitch() throws Exception {
        open();
        SwitchPreference change = (SwitchPreference) find(Settings.CHANGE_LIKE_ANIMATION.key);
        Preference grow = find(Settings.GROW_LIKE_HEART.key);
        Preference picture = find(HushgramPreferenceFragment.LIKE_PICTURE_KEY);
        Preference remove = find(HushgramPreferenceFragment.REMOVE_LIKE_PICTURE_KEY);
        assertNotNull(picture);
        assertNotNull(remove);
        assertEquals("Heart picture", picture.getTitle().toString());
        assertEquals("Remove the heart picture", remove.getTitle().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), change);
        assertSame(section, categoryHolding(page.getPreferenceScreen(), picture));
        assertEquals("right under Grow the heart", indexIn(section, grow) + 1, indexIn(section, picture));
        assertEquals(indexIn(section, picture) + 1, indexIn(section, remove));

        assertFalse("waits for the switch", picture.isEnabled());
        assertFalse(remove.isEnabled());
        assertEquals("Turn on Change the like animation to use this choice.", picture.getSummary().toString());
        change.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(picture.isEnabled());
        assertEquals("Pick a picture or GIF from your phone to pop up in place of the heart when you double tap a post.",
                picture.getSummary().toString());
        assertFalse("nothing to remove yet", remove.isEnabled());
        assertFalse("a settings file leaves it out", Settings.LIKE_PICTURE.includeWithImportExport);
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.LIKE_PICTURE.key));
    }

    @Test public void aPickedPictureIsKeptAsItCameAndTheRemoveRowTakesItAway() throws Exception {
        Settings.CHANGE_LIKE_ANIMATION.save(true);
        open();
        Preference picture = find(HushgramPreferenceFragment.LIKE_PICTURE_KEY);
        Preference remove = find(HushgramPreferenceFragment.REMOVE_LIKE_PICTURE_KEY);
        byte[] bytes = png();
        ShadowActivity.IntentForResult asked = pick(picture, bytes);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.intent.getAction());
        assertEquals("pictures and GIFs", "image/*", asked.intent.getType());

        assertEquals("Heart picture set.", ShadowToast.getTextOfLatestToast());
        String name = Settings.LIKE_PICTURE.savedValue();
        assertFalse(name.isEmpty());
        assertArrayEquals("kept as it came", bytes, Files.readAllBytes(copy().toPath()));
        assertEquals(name + " pops up in place of the heart, even with an animation picked above. Tap to pick another.",
                bare(picture.getSummary()));
        assertTrue(remove.isEnabled());
        assertEquals("The heart goes back to the animation picked above, or to Instagram's own.",
                remove.getSummary().toString());

        remove.getOnPreferenceClickListener().onPreferenceClick(remove);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.LIKE_PICTURE.savedValue());
        assertFalse("the copy is gone too", copy().exists());
        assertFalse(remove.isEnabled());
        assertEquals("Heart picture removed.", ShadowToast.getTextOfLatestToast());
        assertEquals("Pick a picture or GIF from your phone to pop up in place of the heart when you double tap a post.",
                picture.getSummary().toString());
    }

    @Test public void aFileThatIsntAPictureIsTurnedDownInAToast() throws Exception {
        Settings.CHANGE_LIKE_ANIMATION.save(true);
        open();
        pick(find(HushgramPreferenceFragment.LIKE_PICTURE_KEY), "not a picture".getBytes(StandardCharsets.UTF_8));
        assertEquals("That isn't a picture.", ShadowToast.getTextOfLatestToast());
        assertEquals("", Settings.LIKE_PICTURE.savedValue());
        assertFalse(copy().exists());
        assertFalse(find(HushgramPreferenceFragment.REMOVE_LIKE_PICTURE_KEY).isEnabled());
    }

    @Test public void eachRefusalSaysWhatWentWrong() {
        assertEquals("That picture is over 8 MB.",
                HushgramPreferenceFragment.likePictureRefusal(HeaderPicture.Refusal.TOO_LARGE));
        assertEquals("That isn't a picture.",
                HushgramPreferenceFragment.likePictureRefusal(HeaderPicture.Refusal.NOT_A_PICTURE));
        assertEquals("Couldn't save the picture.",
                HushgramPreferenceFragment.likePictureRefusal(HeaderPicture.Refusal.NOT_SAVED));
        assertEquals("Couldn't read that picture.",
                HushgramPreferenceFragment.likePictureRefusal(HeaderPicture.Refusal.UNREADABLE));
    }

    /** Taps [row], answers the picker with a file of [bytes], and waits for the copy. */
    private ShadowActivity.IntentForResult pick(Preference row, byte[] bytes) throws Exception {
        assertTrue(row.isEnabled());
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowActivity.IntentForResult asked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        assertNotNull("the picker opened", asked);
        Shadows.shadowOf(controller.get().getContentResolver()).registerInputStream(DOCUMENT, new ByteArrayInputStream(bytes));
        Shadows.shadowOf(controller.get()).receiveResult(asked.intent, Activity.RESULT_OK, new Intent().setData(DOCUMENT));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return asked;
    }

    private static byte[] png() {
        Bitmap bitmap = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.MAGENTA);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes));
        return bytes.toByteArray();
    }

    /** [text] without the direction marks L10n.isolate puts around a name. */
    private static String bare(CharSequence text) {
        StringBuilder kept = new StringBuilder();
        for (int at = 0; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c < 0x2066 || c > 0x2069) kept.append(c);
        }
        return kept.toString();
    }

    private static int indexIn(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == row) return i;
        }
        return -1;
    }

    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
            if (child instanceof PreferenceGroup) {
                PreferenceCategory found = categoryHolding((PreferenceGroup) child, row);
                if (found != null) return found;
            }
        }
        return null;
    }
}
