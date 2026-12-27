/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.EnumSet;
import java.util.List;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.diagnostics.OtherBundlesTest;

/**
 * Patch health lists each patch as missing, part missing, attached or not in this build, the missing
 * ones first, and Copy puts the same list on the clipboard as plain text.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class PatchHealthPageTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Before public void start() throws Exception {
        HookStatus.clear();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED, PatchFamily.COMMENT_COPY);
        // Copy comment went in without the comment's author, so three of its parts are missing.
        PatchFamily.commentAuthorForTests = false;
        OtherBundlesTest.readAppDefining(folder.newFile("alone.apk"), HUSHGRAM);
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        HookStatus.clear();
        PatchFamily.inBuildForTests = null;
        PatchFamily.commentAuthorForTests = null;
        OtherBundlesTest.readInstalledApp();
    }

    /** A class of HushGram's own, all a HushGram build defines under app. */
    private static final String HUSHGRAM = "Lapp/hushgram/extension/instagram/settings/Settings;";

    /** Another bundle's classes patched into the same app are named on the top line, and Copy carries them. */
    @Test public void anotherBundleIsNamedOnTheTopLineAndCopyCarriesIt() throws Exception {
        OtherBundlesTest.readAppDefining(folder.newFile("two.apk"), HUSHGRAM,
                "Lapp/otherbundle/extension/instagram/Hooks;", "Lapp/otherbundle/extension/instagram/glass/Bar;");
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PatchHealthPage page = PatchHealthPage.open(controller.get());
            settle();
            assertEquals(View.VISIBLE, page.others.getVisibility());
            assertEquals("Other patch bundles in this app: app.otherbundle.extension.instagram (2 classes)",
                    page.others.getText().toString().replaceAll("[\u2066-\u2069]", ""));
            LinearLayout root = (LinearLayout) page.others.getParent();
            assertEquals("the line under the bar, above the rest", 1, root.indexOfChild(page.others));

            assertTrue(page.copy.performClick());
            settle();
            String copied = copied(controller.get());
            assertTrue(copied, copied.contains("\nother_bundles: app.otherbundle.extension.instagram (2 classes)\n"));
            assertTrue("before the patches", copied.indexOf("other_bundles: ") < copied.indexOf(" missing, "));
            page.dialog.dismiss();
        }
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 2; pass++) {
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
        }
    }

    private static String copied(Context context) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        return clipboard.getPrimaryClip().getItemAt(0).getText().toString();
    }

    @Test public void aHookThatMissedPutsItsPatchFirstAndCopySaysWhatItMissed() throws Exception {
        HookStatus.bound(FamilyNames.HIDE_ADS, "the ad row");
        HookStatus.missingViewId(FamilyNames.HIDE_ADS, "feed_ad_row");
        HookStatus.bound(FamilyNames.FOLLOWING_FEED, "the feed switch");
        HookStatus.missingMember("A family with no patch", "field", "Owner", "gone");

        List<PatchHealthPage.Entry> entries = PatchHealthPage.entries(PatchFamily.inBuildForTests);
        // Every family once, the ones features register from their own folders too, and the one with no patch.
        assertEquals(PatchFamily.values().length + RegisteredFamily.all().size() + 1, entries.size());
        assertEquals(FamilyNames.HIDE_ADS, entries.get(0).name);
        assertEquals(PatchHealthPage.State.MISSING, entries.get(0).state);
        assertEquals(List.of("view id 'feed_ad_row'"), entries.get(0).details);
        assertEquals("a family Hook status knows but no patch names", "A family with no patch", entries.get(1).name);
        assertEquals(PatchHealthPage.State.MISSING, entries.get(1).state);
        assertEquals(FamilyNames.COMMENT_COPY, entries.get(2).name);
        assertEquals(PatchHealthPage.State.PART_MISSING, entries.get(2).state);
        assertEquals(3, entries.get(2).details.size());
        assertEquals(FamilyNames.FOLLOWING_FEED, entries.get(3).name);
        assertEquals(PatchHealthPage.State.ATTACHED, entries.get(3).state);
        for (PatchHealthPage.Entry entry : entries.subList(4, entries.size())) {
            assertEquals(entry.name, PatchHealthPage.State.NOT_IN_BUILD, entry.state);
        }

        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PatchHealthPage page = PatchHealthPage.open(controller.get());
            ShadowLooper.idleMainLooper();
            assertTrue(page.dialog.isShowing());
            assertEquals(entries.size(), page.list.getAdapter().getCount());
            LinearLayout first = (LinearLayout) page.list.getAdapter().getView(0, null, page.list);
            LinearLayout words = (LinearLayout) first.getChildAt(1);
            assertTrue(((TextView) words.getChildAt(0)).getText().toString().contains(FamilyNames.HIDE_ADS));
            assertEquals("Missing\nview id 'feed_ad_row'", ((TextView) words.getChildAt(1)).getText().toString());
            LinearLayout fourth = (LinearLayout) page.list.getAdapter().getView(3, null, page.list);
            assertEquals("Attached", ((TextView) ((LinearLayout) fourth.getChildAt(1)).getChildAt(1)).getText().toString());

            settle();
            assertEquals("HushGram alone names no other bundle", View.GONE, page.others.getVisibility());
            assertTrue(page.copy.performClick());
            settle();
            String copied = copied(controller.get());
            assertTrue(copied, copied.startsWith("HushGram patch health\n"));
            assertTrue(copied, copied.contains("\nother_bundles: none found\n"));
            assertTrue(copied, copied.contains("2 missing, 1 part missing, 1 attached, "
                    + (PatchFamily.values().length + RegisteredFamily.all().size() - 3) + " not in this build\n"));
            assertTrue(copied, copied.contains(FamilyNames.HIDE_ADS + ": missing\n  view id 'feed_ad_row'\n"));
            assertTrue(copied, copied.contains("A family with no patch: missing\n  field Owner#gone\n"));
            assertTrue(copied, copied.contains(FamilyNames.COMMENT_COPY + ": part missing\n  Copy the commenter's username: not in this build"));
            assertTrue(copied, copied.contains(FamilyNames.FOLLOWING_FEED + ": attached\n"));
            assertTrue(copied, copied.contains(FamilyNames.HIDE_PLUS_UPSELL + ": not in this build\n"));
            assertTrue("missing ones come first", copied.indexOf(": missing") < copied.indexOf(": attached"));
            assertEquals("Copied", ShadowToast.getTextOfLatestToast());
            page.dialog.dismiss();
        }
    }

    @Test public void aViewFoundOnALaterPassLeavesItsPatchAttached() {
        HookStatus.missingViewId(FamilyNames.HIDE_ADS, "feed_ad_row");
        HookStatus.recoveredViewId(FamilyNames.HIDE_ADS, "feed_ad_row");
        List<PatchHealthPage.Entry> entries = PatchHealthPage.entries(PatchFamily.inBuildForTests);
        assertEquals(PatchHealthPage.State.PART_MISSING, entries.get(0).state);
        assertEquals(FamilyNames.HIDE_ADS, entries.get(1).name);
        assertEquals(PatchHealthPage.State.ATTACHED, entries.get(1).state);
        assertTrue(entries.get(1).details.isEmpty());
    }
}
