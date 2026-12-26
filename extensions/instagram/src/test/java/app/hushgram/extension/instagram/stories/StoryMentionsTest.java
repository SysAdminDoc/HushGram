/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ui.Dim;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** See who a story mentions: the pill under the name, the list it opens, and a row opening a profile. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryMentionsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** An account as a stand-in mention holds it. */
    static final class Account {
        final String username;
        final String fullName;
        final String picture;

        Account(String username, String fullName, String picture) {
            this.username = username;
            this.fullName = fullName;
            this.picture = picture;
        }
    }

    /** The page is its media view, the story is its list of accounts, and each mention is its account. */
    static final class Reads implements StoryMentions.Reads {
        boolean throwing;

        @Override public View itemView(Object page) {
            return (View) page;
        }

        @Override public Object media(Object item) {
            if (throwing) throw new IllegalStateException("the story went away");
            return item;
        }

        @Override public List<?> mentions(Object media) {
            return (List<?>) media;
        }

        @Override public Object mentionUser(Object mention) {
            return mention;
        }

        @Override public String username(Object user) {
            return ((Account) user).username;
        }

        @Override public String fullName(Object user) {
            return ((Account) user).fullName;
        }

        @Override public String picture(Object user) {
            return ((Account) user).picture;
        }
    }

    /** What the list asked of the story viewer, in order, and of which viewer. */
    static final class PlaybackRecorder implements StoryMentions.Playback {
        final List<String> asked = new ArrayList<>();
        final List<Object> viewers = new ArrayList<>();
        boolean throwing;

        @Override public void hold(Object viewer) {
            asked.add("hold");
            viewers.add(viewer);
            if (throwing) throw new IllegalStateException("the viewer went away");
        }

        @Override public void play(Object viewer) {
            asked.add("play");
            viewers.add(viewer);
        }
    }

    /** Which profiles a tap asked the story's own screen to open, over which viewer, and what it answered. */
    static final class ProfilesRecorder implements StoryMentions.Profiles {
        final List<String> asked = new ArrayList<>();
        final List<Object> viewers = new ArrayList<>();
        boolean opens = true;
        boolean throwing;

        @Override public boolean openInApp(Object viewer, String username) {
            asked.add(username);
            viewers.add(viewer);
            if (throwing) throw new IllegalStateException("the story's screen went away");
            return opens;
        }
    }

    private static final Account ANA = new Account("ana", "Ana Lima", "https://scontent.cdninstagram.com/ana.jpg");
    private static final Account BO = new Account("bo.k", null, null);

    private final Reads reads = new Reads();
    private final PlaybackRecorder playback = new PlaybackRecorder();
    private final ProfilesRecorder profiles = new ProfilesRecorder();
    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private LinearLayout header;
    private FrameLayout itemView;

    @Before
    public void open() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SHOW_STORY_MENTIONS.save(true);
        StoryMentions.resetForTests();
        StoryMentions.readsForTests = reads;
        StoryMentions.playbackForTests = playback;
        HookStatus.clear();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        root = new FrameLayout(activity);
        header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setId(View.generateViewId());
        StoryMentions.headerIdForTests = header.getId();
        TextView name = new TextView(activity);
        name.setText("someone");
        header.addView(name);
        itemView = new FrameLayout(activity);
        root.addView(itemView);
        root.addView(header);
        activity.setContentView(root);
    }

    @After
    public void close() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        controller.close();
        StoryMentions.readsForTests = null;
        StoryMentions.playbackForTests = null;
        StoryMentions.profilesForTests = null;
        StoryMentions.picturesForTests = null;
        StoryMentions.headerIdForTests = 0;
        StoryMentions.titleIdForTests = 0;
        StoryMentions.topBarIdForTests = 0;
        StoryMentions.resetForTests();
        Settings.SHOW_STORY_MENTIONS.resetToDefault();
        Settings.STORY_MENTIONS_LOOK.resetToDefault();
        StoryButtonsPlace.menuInBuildForTests = null;
        Utils.setActivity(null);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void theSwitchStartsOffAndIsTheFamilysOnly() {
        Settings.SHOW_STORY_MENTIONS.resetToDefault();
        assertFalse(Settings.SHOW_STORY_MENTIONS.get());
        assertEquals(Arrays.asList(Settings.SHOW_STORY_MENTIONS, Settings.RED_STORY_MENTIONS), PatchFamily.STORY_MENTIONS.switches);
        assertEquals(FamilyNames.STORY_MENTIONS, PatchFamily.STORY_MENTIONS.patchName);
    }

    @Test
    public void redStoryMentionsStartsOffAndDrawsTheTextWhite() {
        Settings.RED_STORY_MENTIONS.resetToDefault();
        assertFalse(Settings.RED_STORY_MENTIONS.get());
        bind(ANA);
        assertEquals(android.graphics.Color.WHITE, pill().getCurrentTextColor());
    }

    @Test
    public void redStoryMentionsDrawsTheTextInInstagramsRed() {
        try {
            Settings.RED_STORY_MENTIONS.save(true);
            bind(ANA);
            assertEquals(0xFFFF3040, pill().getCurrentTextColor());
            Settings.RED_STORY_MENTIONS.save(false);
            bind(ANA, BO);
            assertEquals("a later bind puts it back", android.graphics.Color.WHITE, pill().getCurrentTextColor());
        } finally {
            Settings.RED_STORY_MENTIONS.resetToDefault();
        }
    }

    @Test
    public void twoMentionsPutAPillUnderTheName() {
        bind(ANA, BO);
        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        assertEquals(View.VISIBLE, pill.getVisibility());
        assertEquals("2 mentions", pill.getText().toString());
        assertEquals("2 mentions, see who this story mentions", pill.getContentDescription().toString());
        assertEquals("the pill goes after the name", header.getChildCount() - 1, header.indexOfChild(pill));
        assertTrue(HookStatus.missing(FamilyNames.STORY_MENTIONS).toString(), HookStatus.missing(FamilyNames.STORY_MENTIONS).isEmpty());
    }

    @Test
    public void oneMentionIsSingular() {
        bind(ANA);
        assertEquals("1 mention", pill().getText().toString());
    }

    /** The same account twice, or one with no username, counts once or not at all. */
    @Test
    public void repeatsAndBlankUsernamesCountOnce() {
        bind(ANA, ANA, new Account("  ", "No one", null), new Account(null, null, null));
        assertEquals("1 mention", pill().getText().toString());
    }

    @Test
    public void aStoryWithNoMentionsGetsNoPill() {
        bind();
        assertNull(pill());
        StoryMentions.bind(itemView, null);
        idle();
        assertNull(pill());
    }

    /** The page shows a story with mentions and then one without, and the pill goes away. */
    @Test
    public void aLaterStoryWithNoneHidesThePill() {
        bind(ANA, BO);
        StoryMentions.Pill pill = pill();
        bind();
        assertEquals(View.GONE, pill.getVisibility());
        bind(BO);
        assertEquals("the same pill comes back", pill, pill());
        assertEquals(View.VISIBLE, pill.getVisibility());
        assertEquals("1 mention", pill.getText().toString());
    }

    @Test
    public void switchedOffOrPausedThePillHides() {
        bind(ANA);
        StoryMentions.Pill pill = pill();
        Settings.SHOW_STORY_MENTIONS.save(false);
        bind(ANA);
        assertEquals(View.GONE, pill.getVisibility());

        Settings.SHOW_STORY_MENTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        bind(ANA);
        assertEquals(View.GONE, pill.getVisibility());
    }

    /** Instagram builds the header after the bind; the pill goes in once it's there. */
    @Test
    public void aHeaderBuiltLateStillGetsThePill() {
        root.removeView(header);
        StoryMentions.bind(itemView, Arrays.asList(ANA, BO));
        idle();
        assertNull(pill());
        root.addView(header);
        shadowOf(Looper.getMainLooper()).idleFor(StoryMentions.TRIES[1], TimeUnit.MILLISECONDS);
        assertNotNull(pill());
        assertEquals("2 mentions", pill().getText().toString());
    }

    /** A page bound again before its header showed gets the newer story's pill, not the older one's. */
    @Test
    public void aNewerBindWins() {
        StoryMentions.bind(itemView, Arrays.asList(ANA, BO));
        StoryMentions.bind(itemView, Collections.singletonList(BO));
        idle();
        assertEquals("1 mention", pill().getText().toString());
    }

    @Test
    public void tappingThePillListsTheAccountsAndARowOpensTheProfile() {
        bind(ANA, BO);
        assertTrue(pill().performClick());
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        View content = dialog.getWindow().getDecorView();
        assertNotNull("Ana's full name", find(content, view -> view instanceof TextView && "Ana Lima".contentEquals(((TextView) view).getText())));
        assertNotNull("Ana's username", find(content, view -> view instanceof TextView && "@ana".contentEquals(((TextView) view).getText())));
        assertNotNull("Bo's username alone", find(content, view -> view instanceof TextView && "@bo.k".contentEquals(((TextView) view).getText())));

        View row = find(content, view -> "Ana Lima, @ana".contentEquals(String.valueOf(view.getContentDescription())));
        assertNotNull(row);
        assertTrue(row.performClick());
        Intent started = shadowOf(activity).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_VIEW, started.getAction());
        assertEquals("https://www.instagram.com/ana/", started.getDataString());
        assertEquals("opens inside Instagram, with no chooser", activity.getPackageName(), started.getPackage());
        assertFalse("the list closes", dialog.isShowing());
    }

    /**
     * Instagram's story viewer takes every touch on a story before the header sees it (#125), so a
     * tap on the pill is caught where the activity dispatches it: each of its events is answered as
     * handled, Instagram never sees them, and the list opens.
     */
    @Test
    public void aTapOnThePillOpensTheListBeforeInstagramSeesIt() {
        bind(ANA, BO);
        float[] center = layOut(pill());
        assertTrue("the finger going down", StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], center[1])));
        assertTrue("a wobble inside the slop", StoryMentions.touch(activity, event(MotionEvent.ACTION_MOVE, center[0] + 1, center[1])));
        assertNull("nothing opens before the finger comes up", ShadowDialog.getLatestDialog());
        assertTrue("the finger coming up", StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0] + 1, center[1])));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(StoryMentions.PILL_TAPPED + " 1"));
        assertTrue(report, report.contains(StoryMentions.LIST_SHOWN + " 1"));
        assertTrue(report, report.contains(StoryMentions.PILL_SHOWN + " "));
        assertFalse("the next touch elsewhere is Instagram's", StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, 1, 1)));
    }

    /**
     * On 450 the story viewer's views carry a context that doesn't lead back to the activity (the
     * emulator's report counted "list not shown, no activity" for a tap). The pill is found by the
     * window it's in, and the list opens on the activity the touch went through.
     */
    @Test
    public void aPillWhoseContextIsntTheActivitysStillOpensTheList() {
        Context plain = new ContextThemeWrapper(activity.getApplicationContext(), android.R.style.Theme_DeviceDefault);
        root.removeView(header);
        header = new LinearLayout(plain);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setId(StoryMentions.headerIdForTests);
        TextView name = new TextView(plain);
        name.setText("someone");
        header.addView(name);
        root.addView(header);
        bind(ANA, BO);
        float[] center = layOut(pill());
        assertTrue("the finger going down", StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], center[1])));
        assertTrue("the finger coming up", StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], center[1])));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(StoryMentions.PILL_TAPPED + " 1"));
        assertTrue(report, report.contains(StoryMentions.LIST_SHOWN + " 1"));
        assertFalse(report, report.contains(StoryMentions.LIST_NO_ACTIVITY));
    }

    /** A touch that doesn't go down on the pill is Instagram's, every event of it. */
    @Test
    public void aTouchBesideThePillIsInstagrams() {
        bind(ANA);
        float[] center = layOut(pill());
        float below = center[1] + pill().getHeight() * 2;
        assertFalse(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], below)));
        assertFalse("it ends on the pill, but didn't start there", StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], center[1])));
        assertNull(ShadowDialog.getLatestDialog());
    }

    /** A finger that goes down on the pill and drags off is no tap: the touch stays HushGram's and nothing opens. */
    @Test
    public void aDragFromThePillOpensNothing() {
        bind(ANA);
        float[] center = layOut(pill());
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], center[1])));
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_MOVE, center[0], center[1] + 200)));
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], center[1])));
        assertNull(ShadowDialog.getLatestDialog());
    }

    /** A hidden pill, on a story with no mentions, takes no touch. */
    @Test
    public void aHiddenPillTakesNoTouch() {
        bind(ANA);
        float[] center = layOut(pill());
        bind();
        assertEquals(View.GONE, pill().getVisibility());
        assertFalse(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], center[1])));
        assertFalse(StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], center[1])));
        assertNull(ShadowDialog.getLatestDialog());
    }

    @Test
    public void aRowShowsTheAccountsPicture() throws Exception {
        List<String> asked = new ArrayList<>();
        StoryMentions.picturesForTests = (context, url, size) -> {
            asked.add(url);
            return Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        };
        bind(ANA, BO);
        pill().performClick();
        Utils.awaitBackgroundTasksForTests();
        idle();
        assertEquals("only Ana has a picture", Collections.singletonList(ANA.picture), asked);
        View content = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNotNull(find(content, view -> view instanceof ImageView && ((ImageView) view).getDrawable() instanceof BitmapDrawable));
    }

    @Test
    public void aThrowingReadKeepsInstagramsHeaderAndIsReported() {
        reads.throwing = true;
        bind(ANA);
        assertNull(pill());
        String missing = HookStatus.missing(FamilyNames.STORY_MENTIONS).toString();
        assertTrue(missing, missing.contains("'story header'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void aProfileLinkKeepsTheUsernameWhole() {
        assertEquals("https://www.instagram.com/a.b_c/", StoryMentions.profileLink("a.b_c").toString());
        assertEquals("https://www.instagram.com/a%2Fb/", StoryMentions.profileLink("a/b").toString());
    }

    /**
     * #151: with the name in a row of its own, the pill goes at the end of that row, so the column
     * doesn't grow and the name stays where Instagram put it.
     */
    @Test
    public void withTheNameInARowThePillGoesAtTheEndOfIt() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = new TextView(activity);
        title.setId(View.generateViewId());
        title.setText("someone");
        TextView time = new TextView(activity);
        time.setText("2h");
        row.addView(title);
        row.addView(time);
        header.removeAllViews();
        header.addView(row);
        StoryMentions.titleIdForTests = title.getId();

        bind(ANA, BO);

        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        assertSame("the pill isn't in the name's row", row, pill.getParent());
        assertEquals("the pill goes after the time", row.getChildCount() - 1, row.indexOfChild(pill));
        assertEquals("the column grew", 1, header.getChildCount());
        layOut(pill);
        idle();
        assertSame("a pill that fits left the name's row", row, pill.getParent());
        assertFalse(StoryMentions.crowdsName(row));
        bind(BO);
        assertSame("a later story made a second pill", pill, pill());
        assertEquals("1 mention", pill.getText().toString());
    }

    /**
     * Instagram's name row shrinks the name to make room, so on the S22 a highlight's "January 16"
     * plus the pill left "creatives" showing only its verified badge. When a layout shows the name
     * cut short, the pill goes under the header, lined up with the name, and the name gets its
     * whole width back.
     */
    @Test
    public void aPillThatCutsTheNameShortGoesUnderTheHeader() {
        root.removeView(header);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout headerRow = new FrameLayout(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = new TextView(activity);
        title.setId(View.generateViewId());
        title.setSingleLine(true);
        title.setText("creatives");
        TextView time = new TextView(activity);
        time.setSingleLine(true);
        time.setText("January 16");
        // Like Instagram's: the name takes what the row has left once everything else is measured.
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(time);
        header.removeAllViews();
        header.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Room for the name and the time, not the pill too.
        int room = wanted(title) + wanted(time) + 2;
        FrameLayout.LayoutParams besideTheAvatar = new FrameLayout.LayoutParams(room, ViewGroup.LayoutParams.WRAP_CONTENT);
        besideTheAvatar.leftMargin = 88;
        headerRow.addView(header, besideTheAvatar);
        column.addView(headerRow);
        root.addView(column);
        StoryMentions.titleIdForTests = title.getId();
        layOut(header);
        assertFalse("the name is cut short before there's a pill", StoryMentions.crowdsName(row));

        bind(ANA, BO);
        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        // The first layout with the pill in the row is what moves it.
        layOut(header);
        idle();

        assertSame("the pill stayed in the row", column, pill.getParent());
        assertEquals("the pill isn't right under the header's row", column.indexOfChild(headerRow) + 1, column.indexOfChild(pill));
        // A name view that starts at its row's edge puts the pill at the header's edge too.
        assertEquals("the pill doesn't line up with the name", 88,
                ((LinearLayout.LayoutParams) pill.getLayoutParams()).getMarginStart());
        layOut(pill);
        assertTrue("the row had room for the pill, so this proves nothing",
                wanted(title) + wanted(time) + pill.getWidth() > room);
        assertFalse("the name is still cut short", StoryMentions.crowdsName(row));
        assertTrue("the pill isn't below the header", pill.getTop() >= headerRow.getBottom());
        String missing = HookStatus.missing(FamilyNames.STORY_MENTIONS).toString();
        assertFalse(missing, missing.contains("threw"));
        bind(BO);
        assertSame("a later story made a second pill", pill, pill());
        assertSame("a later story moved the pill back", column, pill.getParent());
        assertEquals("1 mention", pill.getText().toString());
        bind();
        assertEquals(View.GONE, pill.getVisibility());
    }

    /** What [text] needs across to show whole. */
    private static int wanted(TextView text) {
        return (int) Math.ceil(android.text.Layout.getDesiredWidth(text.getText(), text.getPaint()))
                + text.getCompoundPaddingLeft() + text.getCompoundPaddingRight();
    }

    /**
     * #405: on Instagram 453 the name's row is a Compose view with no name view in it, and the
     * header centers the name's column, so a pill under the name moved the name up under the
     * progress bars. With the header's row inside a column, the pill goes right under that row,
     * lined up with the name's text (the row keeps an inset before it, so lined up with the row's
     * edge the pill sat left of the name on the S22), and the name's column keeps what it had.
     */
    @Test
    public void withAComposeNameRowThePillGoesUnderTheHeader() {
        root.removeView(header);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        View progress = new View(activity);
        column.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 3));
        FrameLayout headerRow = new FrameLayout(activity);
        header.removeAllViews();
        View composeTitleRow = new View(activity);
        header.addView(composeTitleRow, new LinearLayout.LayoutParams(280, 34));
        FrameLayout attribution = new FrameLayout(activity);
        header.addView(attribution, new LinearLayout.LayoutParams(362, 75));
        FrameLayout.LayoutParams besideTheAvatar = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        besideTheAvatar.leftMargin = 88;
        headerRow.addView(header, besideTheAvatar);
        column.addView(headerRow);
        root.addView(column);
        layOut(header);
        assertEquals(88, header.getLeft());

        bind(ANA, BO);

        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        assertSame("the pill isn't under the header", column, pill.getParent());
        assertEquals("the pill isn't right under the header's row", column.indexOfChild(headerRow) + 1, column.indexOfChild(pill));
        assertEquals("the name's column grew", 2, header.getChildCount());
        // The Compose row keeps a little room before its text, and the pill lines up with the text, not the row.
        assertEquals("the pill doesn't line up with the name's text", 88 + Dim.dp(StoryMentions.COMPOSE_NAME_INSET_DP),
                ((LinearLayout.LayoutParams) pill.getLayoutParams()).getMarginStart());
        layOut(pill);
        assertTrue("the pill isn't below the header", pill.getTop() >= headerRow.getBottom());
        assertEquals("2 mentions", pill.getText().toString());
        bind(BO);
        assertSame("a later story made a second pill", pill, pill());
        assertEquals("1 mention", pill.getText().toString());
        bind();
        assertEquals(View.GONE, pill.getVisibility());
    }

    /**
     * On 454 the header's row is as tall as its tallest box while a one-line name ends far above the
     * row's foot, so the pill under the row sat a pill's height from the name (#510). It goes a little
     * under what shows above it instead, and moves when the name grows a second line.
     */
    @Test
    public void thePillSitsCloseUnderANameThatEndsHighInATallRow() {
        root.removeView(header);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(new View(activity), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 3));
        FrameLayout headerRow = new FrameLayout(activity);
        // The avatar, to the side: as tall as the name isn't, and nothing that shows over the pill.
        headerRow.addView(new View(activity), new FrameLayout.LayoutParams(60, 90));
        header.removeAllViews();
        View composeTitleRow = new View(activity);
        header.addView(composeTitleRow, new LinearLayout.LayoutParams(280, 34));
        header.addView(new FrameLayout(activity), new LinearLayout.LayoutParams(34, 0));
        FrameLayout.LayoutParams besideTheAvatar = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        besideTheAvatar.leftMargin = 88;
        headerRow.addView(header, besideTheAvatar);
        column.addView(headerRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 130));
        root.addView(column);
        layOut(header);

        bind(ANA);

        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        assertSame("the pill isn't under the header", column, pill.getParent());
        // The 22dp a phone draws it at, as Robolectric's text measures it all but a whole target.
        pill.getLayoutParams().height = Dim.dp(22);
        layOut(pill);
        idle();
        layOut(pill);
        int gap = Dim.dp(4);
        assertEquals("the pill isn't close under the name", headerRow.getTop() + 34 + gap, pill.getTop());
        assertEquals("the column grew past the row", headerRow.getBottom(), Math.max(headerRow.getBottom(), pill.getBottom()));

        composeTitleRow.getLayoutParams().height = 80;
        composeTitleRow.requestLayout();
        layOut(pill);
        idle();
        layOut(pill);
        assertEquals("the pill didn't move for the second line", headerRow.getTop() + 80 + gap, pill.getTop());

        // In the row's empty foot the finger keeps its room around the pill, and the name is still Instagram's.
        float[] center = layOut(pill);
        int[] at = new int[2];
        pill.getLocationInWindow(at);
        float onName = at[1] - gap - 1;
        assertFalse("a tap on the name went to the pill",
                StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], onName)));
        float between = at[1] - 1;
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], between)));
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], between)));
        assertNotNull("the tap didn't open the list", ShadowDialog.getLatestDialog());
    }

    /**
     * The pill is drawn small, and a finger gets the room around it, up to the 48dp Android asks of
     * a target. A tap on the name just above it is still Instagram's.
     */
    @Test
    public void aTapJustAboveThePillTapsItButNotOnTheName() {
        bind(ANA);
        StoryMentions.Pill pill = pill();
        // Robolectric's text measures the pill 47 px tall at any size, all but a whole target,
        // so it gets the 22dp a phone draws it at.
        pill.getLayoutParams().height = Dim.dp(22);
        float[] center = layOut(pill);
        int target = Dim.dp(StoryMentions.MIN_TARGET_DP);
        assertTrue("the pill is drawn smaller than a target", pill.getHeight() < target);
        int[] at = new int[2];
        pill.getLocationInWindow(at);
        int pillTop = at[1];
        int pillRight = at[0] + pill.getWidth();
        View name = header.getChildAt(0);
        name.getLocationInWindow(at);
        int nameBottom = at[1] + name.getHeight();
        // Straight above the pill: the name runs the column's whole width, so its own middle is
        // far to the side of a pill that starts at the left.
        float nameX = center[0];
        assertTrue("the name isn't above the pill", at[0] <= nameX && nameX < at[0] + name.getWidth());
        assertTrue("no room between the name and the pill", nameBottom < pillTop);
        float onName = nameBottom - 1;
        assertTrue("the name is out of the pill's reach, so this proves nothing: pill top " + pillTop + ", height "
                        + pill.getHeight() + ", target " + target + ", name bottom " + nameBottom + ", x " + nameX + " of " + pillRight,
                pillTop - onName < (target - pill.getHeight()) / 2f && nameX < pillRight);

        assertFalse("a tap on the name went to the pill",
                StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, nameX, onName)));
        float between = pillTop - 1;
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], between)));
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], between)));
        assertNotNull("the tap didn't open the list", ShadowDialog.getLatestDialog());
    }

    private AlertDialog openedList() {
        assertTrue(pill().performClick());
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        return dialog;
    }

    private void tapAccount(AlertDialog dialog, String description) {
        View row = find(dialog.getWindow().getDecorView(), view -> description.contentEquals(String.valueOf(view.getContentDescription())));
        assertNotNull(row);
        assertTrue(row.performClick());
    }

    /** #403: the list comes back when the story does, so the next account is one tap away. */
    @Test
    public void theListComesBackAfterAProfileWhenTheStoryReturns() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        assertFalse(first.isShowing());
        StoryMentions.Pill pill = pill();
        pill.setVisibility(View.GONE);
        idle();
        pill.setVisibility(View.VISIBLE);
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
        assertNotNull(find(again.getWindow().getDecorView(), view -> "@bo.k".equals(textOf(view))));
    }

    /**
     * #403 follow-up: a tap on an account opens the profile in the story's own screen, the way the
     * story's tap on a mention does, and no link opens. A story from an instagram.com link shows in
     * the screen links open in, and the profile's link took that screen over. The profile covers
     * the story in its screen, and when Back brings the story back its list opens again.
     */
    @Test
    public void aRowOpensTheProfileInTheStorysOwnScreen() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        StoryMentions.profilesForTests = profiles;
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        assertEquals(Collections.singletonList("ana"), profiles.asked);
        assertSame("over the story the list held", viewer, profiles.viewers.get(0));
        assertNull("no link opens", shadowOf(activity).getNextStartedActivity());
        assertFalse("the list closes", first.isShowing());
        assertEquals("the profile doesn't play the story", Collections.singletonList("hold"), playback.asked);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(StoryMentions.PROFILE_IN_STORY));

        StoryMentions.Pill pill = pill();
        pill.setVisibility(View.GONE);
        idle();
        pill.setVisibility(View.VISIBLE);
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("Back brings the list back", again.isShowing());
        assertNotNull(find(again.getWindow().getDecorView(), view -> "@bo.k".equals(textOf(view))));
    }

    /** With no viewer known, a route that can't open it, or one that throws, the profile's link opens as before. */
    @Test
    public void whereTheStorysScreenCantOpenTheProfileItsLinkDoes() {
        StoryMentions.profilesForTests = profiles;
        bind(ANA, BO);
        tapAccount(openedList(), "Ana Lima, @ana");
        assertTrue("with no viewer known nothing is asked", profiles.asked.isEmpty());
        assertLinkOpened("https://www.instagram.com/ana/");

        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        profiles.opens = false;
        tapAccount(openedList(), "@bo.k");
        assertEquals(Collections.singletonList("bo.k"), profiles.asked);
        assertLinkOpened("https://www.instagram.com/bo.k/");

        profiles.throwing = true;
        tapAccount(openedList(), "Ana Lima, @ana");
        assertEquals(Arrays.asList("bo.k", "ana"), profiles.asked);
        assertLinkOpened("https://www.instagram.com/ana/");
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(StoryMentions.PROFILE_ROUTE));
        assertTrue(report, report.contains(StoryMentions.PROFILE_BY_LINK));
    }

    private void assertLinkOpened(String link) {
        Intent started = shadowOf(activity).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_VIEW, started.getAction());
        assertEquals(link, started.getDataString());
        assertEquals(activity.getPackageName(), started.getPackage());
    }

    /** #403 again: the viewer brings back the pages beside the story first, and one of them mentions others. */
    @Test
    public void aStoryBesideItComingBackFirstDoesntEndTheComeBack() {
        FrameLayout beside = new FrameLayout(activity);
        FrameLayout besideItem = new FrameLayout(activity);
        LinearLayout besideHeader = new LinearLayout(activity);
        besideHeader.setOrientation(LinearLayout.VERTICAL);
        besideHeader.setId(header.getId());
        TextView besideName = new TextView(activity);
        besideName.setText("someone else");
        besideHeader.addView(besideName);
        beside.addView(besideItem);
        beside.addView(besideHeader);
        beside.setTranslationX(5000f);
        FrameLayout page = new FrameLayout(activity);
        root.removeAllViews();
        page.addView(itemView);
        page.addView(header);
        root.addView(beside);
        root.addView(page);
        idle();
        bind(ANA, BO);
        StoryMentions.bind(besideItem, Collections.singletonList(BO));
        idle();
        StoryMentions.Pill besidePill = StoryMentions.pillIn(besideHeader);
        assertNotNull(besidePill);
        assertTrue("laid out beside the story", besidePill.isShown());
        assertFalse("but not on the screen", StoryMentions.onScreen(besidePill));
        assertTrue(StoryMentions.onScreen(pill()));

        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        root.setVisibility(View.GONE);
        idle();
        root.setVisibility(View.VISIBLE);
        idle();

        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
    }

    /**
     * #403 on 453: the profile opens in an activity you can see through, so the story's activity
     * only goes behind it and its pill never leaves the screen.
     */
    @Test
    public void theListComesBackWhenTheStoryComesBackToTheFront() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        controller.pause();
        idle();
        assertSame("nothing opens while the profile has the screen", first, ShadowDialog.getLatestDialog());
        assertTrue("the pill never left", StoryMentions.onScreen(pill()));
        controller.resume();
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
        assertNotNull(find(again.getWindow().getDecorView(), view -> "@bo.k".equals(textOf(view))));
    }

    /**
     * #403 on the S22: a post opened from the profile took the last touch, and the pill, whose
     * context doesn't lead to the story's activity, found no activity to open the list in when Back
     * came to the story. The list opens in the activity it was left from.
     */
    @Test
    public void theListComesBackAfterATapOnTheProfile() {
        Context plain = new ContextThemeWrapper(activity.getApplicationContext(), android.R.style.Theme_DeviceDefault);
        root.removeView(header);
        header = new LinearLayout(plain);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setId(StoryMentions.headerIdForTests);
        TextView name = new TextView(plain);
        name.setText("someone");
        header.addView(name);
        root.addView(header);
        bind(ANA, BO);
        float[] center = layOut(pill());
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_DOWN, center[0], center[1])));
        assertTrue(StoryMentions.touch(activity, event(MotionEvent.ACTION_UP, center[0], center[1])));
        AlertDialog first = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(first);
        tapAccount(first, "Ana Lima, @ana");
        controller.pause();
        idle();

        ActivityController<Activity> profile = Robolectric.buildActivity(Activity.class).setup();
        try {
            assertFalse("a tap on a post is Instagram's", StoryMentions.touch(profile.get(), event(MotionEvent.ACTION_DOWN, 1, 1)));
            assertFalse(StoryMentions.touch(profile.get(), event(MotionEvent.ACTION_UP, 1, 1)));
            profile.pause();
            controller.resume();
            idle();
        } finally {
            profile.close();
        }

        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(StoryMentions.LIST_NO_ACTIVITY));
    }

    @Test
    public void thePillAndTheActivityBothComingBackOpenTheListOnce() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        StoryMentions.Pill pill = pill();
        controller.pause();
        pill.setVisibility(View.GONE);
        idle();
        controller.resume();
        pill.setVisibility(View.VISIBLE);
        idle();
        assertEquals("the first list and one more", 2, ShadowDialog.getShownDialogs().size());
        assertTrue(ShadowDialog.getLatestDialog().isShowing());
    }

    @Test
    public void theActivityComingBackAfterCloseOpensNothing() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        controller.pause();
        controller.resume();
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        again.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        controller.pause();
        controller.resume();
        idle();
        assertSame("Close ends it", again, ShadowDialog.getLatestDialog());
        assertFalse(again.isShowing());
    }

    /** #403: the story waits under the list, past a photo's time, and plays on when Close ends it. */
    @Test
    public void theListHoldsTheStoryUntilCloseEndsIt() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        AlertDialog list = openedList();
        assertEquals(Collections.singletonList("hold"), playback.asked);
        assertSame(viewer, playback.viewers.get(0));
        assertTrue("Instagram's resume waits", StoryMentions.holdsStory(viewer));
        assertFalse("another viewer's doesn't", StoryMentions.holdsStory(new Object()));
        assertFalse(StoryMentions.holdsStory(null));

        list.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        assertEquals(Arrays.asList("hold", "play"), playback.asked);
        assertSame(viewer, playback.viewers.get(1));
        assertFalse("nothing holds it now", StoryMentions.holdsStory(viewer));
    }

    @Test
    public void backPlaysTheStoryOnAsCloseDoes() {
        // Held here: the viewer is only weakly held, and a GC between the calls would leave nothing to hold.
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA);
        openedList().cancel();
        idle();
        assertEquals(Arrays.asList("hold", "play"), playback.asked);
        assertEquals(Arrays.asList(viewer, viewer), playback.viewers);
    }

    /**
     * #403: a profile opened from the list doesn't play the story, and neither does the resume
     * Instagram makes as the story comes back. On the S22 a video played on from that resume under
     * the list that opened again, and ran the story out.
     */
    @Test
    public void aProfileFromTheListHoldsTheStoryAgainAsItComesBack() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        idle();
        assertEquals("the profile doesn't play it", Collections.singletonList("hold"), playback.asked);
        controller.pause();
        idle();
        controller.resume();
        StoryMentions.viewerShown(viewer);
        assertTrue("the resume as the story comes back waits for the list", StoryMentions.holdsStory(viewer));
        assertFalse("another viewer's doesn't", StoryMentions.holdsStory(new Object()));
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue(again.isShowing());
        assertEquals(Arrays.asList("hold", "hold"), playback.asked);
        assertSame(viewer, playback.viewers.get(1));
        assertTrue(StoryMentions.holdsStory(viewer));

        shadowOf(Looper.getMainLooper()).idleFor(StoryMentions.COMEBACK_HOLD_MS, TimeUnit.MILLISECONDS);
        assertEquals("the list came back, so nothing plays it", Arrays.asList("hold", "hold"), playback.asked);
        again.cancel();
        idle();
        assertEquals("Back plays it on", Arrays.asList("hold", "hold", "play"), playback.asked);
        assertFalse(StoryMentions.holdsStory(viewer));
    }

    /** #403: a story back from a profile whose list doesn't open again plays on after a moment. */
    @Test
    public void theStoryPlaysWhenItsListStaysAway() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        tapAccount(openedList(), "Ana Lima, @ana");
        idle();
        assertTrue(StoryMentions.holdsStory(viewer));
        idle();
        assertEquals(Collections.singletonList("hold"), playback.asked);

        shadowOf(Looper.getMainLooper()).idleFor(StoryMentions.COMEBACK_HOLD_MS, TimeUnit.MILLISECONDS);
        assertEquals(Arrays.asList("hold", "play"), playback.asked);
        assertSame(viewer, playback.viewers.get(1));
        assertFalse("Instagram's resumes run again", StoryMentions.holdsStory(viewer));
    }

    /** A resume while the profile still has the screen leaves the story held until it comes back. */
    @Test
    public void aResumeBehindTheProfileWaitsForTheStoryToComeBack() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        tapAccount(openedList(), "Ana Lima, @ana");
        controller.pause();
        idle();
        assertTrue(StoryMentions.holdsStory(viewer));
        shadowOf(Looper.getMainLooper()).idleFor(StoryMentions.COMEBACK_HOLD_MS, TimeUnit.MILLISECONDS);
        assertEquals("nothing plays it under the profile", Collections.singletonList("hold"), playback.asked);

        controller.resume();
        idle();
        assertTrue("the list is open again", ShadowDialog.getLatestDialog().isShowing());
        shadowOf(Looper.getMainLooper()).idleFor(StoryMentions.COMEBACK_HOLD_MS, TimeUnit.MILLISECONDS);
        assertEquals(Arrays.asList("hold", "hold"), playback.asked);
    }

    /** #403: Home and back leaves the list up, and the resume Instagram makes as the story returns waits for it. */
    @Test
    public void homeAndBackKeepsTheStoryHeld() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        AlertDialog list = openedList();
        controller.pause().stop();
        idle();
        controller.restart().start().resume();
        StoryMentions.viewerShown(viewer);
        idle();
        assertSame("no second list", list, ShadowDialog.getLatestDialog());
        assertTrue("the list is still up", list.isShowing());
        assertTrue("so the story's resume waits", StoryMentions.holdsStory(viewer));
        assertEquals("held once and never played", Collections.singletonList("hold"), playback.asked);
    }

    /** With no viewer seen, the list holds nothing and Instagram's resume runs as it always did. */
    @Test
    public void noViewerSeenHoldsNothing() {
        bind(ANA);
        AlertDialog list = openedList();
        assertTrue(list.isShowing());
        assertFalse(StoryMentions.holdsStory(new Object()));
        list.cancel();
        idle();
        assertTrue(playback.asked.toString(), playback.asked.isEmpty());
    }

    @Test
    public void aHoldThatThrowsStillOpensTheList() {
        playback.throwing = true;
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA);
        assertTrue(openedList().isShowing());
        String missing = HookStatus.missing(FamilyNames.STORY_MENTIONS).toString();
        assertTrue(missing, missing.contains("story mentions list") && missing.contains("IllegalStateException"));
        assertEquals(Collections.singletonList(viewer), playback.viewers);
    }

    @Test
    public void theListStaysClosedWhileTheProfileIsStillUp() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        idle();
        bind(ANA, BO);
        assertFalse("the pill never went away, so the profile still has the screen", ((AlertDialog) ShadowDialog.getLatestDialog()).isShowing());
    }

    @Test
    public void closingTheListEndsTheComeBack() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        first.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        StoryMentions.Pill pill = pill();
        pill.setVisibility(View.GONE);
        idle();
        pill.setVisibility(View.VISIBLE);
        idle();
        assertSame("Close ends it", first, ShadowDialog.getLatestDialog());
    }

    @Test
    public void anotherStoryEndsTheComeBack() {
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        StoryMentions.Pill pill = pill();
        pill.setVisibility(View.GONE);
        idle();
        bind(BO);
        idle();
        assertSame("a story with other mentions doesn't open the list", first, ShadowDialog.getLatestDialog());
        bind(ANA, BO);
        idle();
        assertSame("and the old list is forgotten", first, ShadowDialog.getLatestDialog());
    }

    /**
     * #403 again: watching the profile's own story, which mentions other accounts, opens it in a
     * viewer of its own. That story doesn't end the wait, and the list opens again when the first
     * story comes back.
     */
    @Test
    public void aStoryOpenedFromTheProfileDoesntEndTheComeBack() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        pill().setVisibility(View.GONE);
        idle();

        StoryMentions.viewerShown(new Object());
        bind(BO);
        idle();
        assertSame("the profile's story doesn't open the list", first, ShadowDialog.getLatestDialog());

        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
    }

    /**
     * #403 on 456: the profile's story shows in a screen of its own while the list's story is behind
     * the profile, and nothing says a new viewer came to the front, so the last viewer shown is still
     * the list's. That story's mentions ended the wait, and Back to the first story left the list
     * closed. A story on another screen never ends it.
     */
    @Test
    public void aStoryOnTheProfilesOwnScreenDoesntEndTheComeBack() {
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        controller.pause();
        idle();

        ActivityController<Activity> profileStory = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity other = profileStory.get();
            FrameLayout otherRoot = new FrameLayout(other);
            LinearLayout otherHeader = new LinearLayout(other);
            otherHeader.setOrientation(LinearLayout.VERTICAL);
            otherHeader.setId(StoryMentions.headerIdForTests);
            TextView name = new TextView(other);
            name.setText("ana");
            otherHeader.addView(name);
            FrameLayout otherItem = new FrameLayout(other);
            otherRoot.addView(otherItem);
            otherRoot.addView(otherHeader);
            other.setContentView(otherRoot);
            StoryMentions.bind(otherItem, Arrays.asList(BO));
            idle();
            assertTrue("the profile's story has its own pill on the screen",
                    StoryMentions.onScreen(StoryMentions.pillIn(otherHeader)));
            assertSame("the profile's story doesn't open the list", first, ShadowDialog.getLatestDialog());
            profileStory.pause();
        } finally {
            profileStory.close();
        }

        controller.resume();
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue("the list is open again", again.isShowing());
    }

    /** The look starts under the name, as the pill was before there was a choice (#468). */
    @Test
    public void theLookStartsUnderTheNameAndIsntASwitch() {
        Settings.STORY_MENTIONS_LOOK.resetToDefault();
        assertEquals(StoryMentionsLook.UNDER_NAME, Settings.STORY_MENTIONS_LOOK.get());
        assertFalse(PatchFamily.STORY_MENTIONS.switches.contains(Settings.STORY_MENTIONS_LOOK));
        LinearLayout bar = topBar();
        bind(ANA);
        assertSame("under the name, the top bar's left alone", header, pill().getParent());
        assertEquals(1, bar.getChildCount());
    }

    /** In the top bar the pill goes left of Instagram's buttons and reads "@1 mention" (#468). */
    @Test
    public void theTopBarLookPutsThePillBeforeTheMenu() {
        LinearLayout bar = topBar();
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        bind(ANA, BO);
        StoryMentions.Pill pill = pill();
        assertNotNull(pill);
        assertSame(bar, pill.getParent());
        assertEquals("first, before the menu", 0, bar.indexOfChild(pill));
        assertEquals("@2 mentions", pill.getText().toString());
        assertEquals("a screen reader still hears it in words", "2 mentions, see who this story mentions",
                pill.getContentDescription().toString());
        assertEquals("nothing goes under the name", 1, header.getChildCount());

        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR_SHORT);
        bind(ANA);
        assertSame("the same pill, now short", pill, pill());
        assertEquals("@1", pill.getText().toString());
    }

    /** A change of look moves the pill on the next story, and only one pill is ever left. */
    @Test
    public void aNewLookMovesThePill() {
        LinearLayout bar = topBar();
        bind(ANA);
        StoryMentions.Pill under = pill();
        assertSame(header, under.getParent());
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        bind(ANA);
        StoryMentions.Pill top = pill();
        assertSame(bar, top.getParent());
        assertNull("the old pill went", under.getParent());
        assertEquals(1, header.getChildCount());

        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.UNDER_NAME);
        bind(ANA, BO);
        assertSame(header, pill().getParent());
        assertEquals("2 mentions", pill().getText().toString());
        assertEquals("the top bar is back to Instagram's", 1, bar.getChildCount());
    }

    /**
     * #1012: in the story menu the story gets no pill. The menu's first row counts the accounts, a
     * tap on it opens the list along the bottom holding the story, and the menu's own close waits
     * until the list goes. A story that mentions no one gets no row, and nor does another look, or
     * a build without the story menu's rows, where the pill goes back under the name.
     */
    @Test
    public void theStoryMenuLookCountsTheMentionsInTheMenusFirstRow() {
        StoryButtonsPlace.menuInBuildForTests = true;
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.MENU);
        Utils.setActivity(activity);
        Object viewer = new Object();
        StoryMentions.viewerShown(viewer);
        bind(ANA, BO);
        assertNull("no pill on the story", pill());
        List<Account> story = Arrays.asList(ANA, BO);
        assertEquals("@2 mentions", StoryMentions.menuLabel(story));
        assertNull("no one mentioned, no row", StoryMentions.menuLabel(Collections.emptyList()));
        assertTrue(StoryMentions.isMenuLabel("@2 mentions", story));
        assertFalse(StoryMentions.isMenuLabel("Download", story));

        assertTrue(StoryMentions.fromMenu(story));
        AlertDialog list = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(list.isShowing());
        android.view.WindowManager.LayoutParams window = list.getWindow().getAttributes();
        assertEquals("along the bottom", android.view.Gravity.BOTTOM, window.gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK);
        assertEquals(Collections.singletonList("hold"), playback.asked);
        int[] closed = {0};
        assertTrue("the menu's close waits for the list", StoryMentions.afterList(() -> closed[0]++));
        assertEquals(0, closed[0]);
        View close = find(list.getWindow().getDecorView(), view -> view instanceof android.widget.Button && "Close".equals(textOf(view)));
        assertTrue(close.performClick());
        idle();
        assertEquals("the menu's close runs once the list goes", 1, closed[0]);
        assertEquals(Arrays.asList("hold", "play"), playback.asked);
        assertFalse("no list, nothing waits", StoryMentions.afterList(() -> closed[0]++));
        assertEquals(1, closed[0]);

        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        assertNull("another look has no row", StoryMentions.menuLabel(story));
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.MENU);
        StoryButtonsPlace.menuInBuildForTests = false;
        assertNull("without the story menu's rows, no row", StoryMentions.menuLabel(story));
        assertEquals(StoryMentionsLook.UNDER_NAME, StoryMentions.look());
        bind(ANA);
        assertSame("and the pill is back under the name", header, pill().getParent());
    }

    /** With no top bar to go in, the pill stays under the name and says what it does there. */
    @Test
    public void noTopBarKeepsThePillUnderTheName() {
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        bind(ANA);
        assertSame(header, pill().getParent());
        assertEquals("1 mention", pill().getText().toString());
    }

    /**
     * From the top bar the list is a sheet floating just above the bottom, with a Close as wide as
     * it (#468), a small gap to the screen's sides and bottom (#525).
     */
    @Test
    public void theTopBarPillsListIsASheetAlongTheBottom() {
        topBar();
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        bind(ANA, BO);
        assertTrue(pill().performClick());
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        android.view.WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
        assertEquals(android.view.Gravity.BOTTOM, window.gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK);
        assertEquals(android.view.Gravity.CENTER_HORIZONTAL, window.gravity & android.view.Gravity.HORIZONTAL_GRAVITY_MASK);
        int screen = dialog.getContext().getResources().getDisplayMetrics().widthPixels;
        int gap = Dim.dp(StoryMentions.GLASS_GAP_DP);
        assertEquals("a gap to each side", Math.min(screen - 2 * gap, Dim.dp(StoryMentions.GLASS_WIDEST_DP)), window.width);
        assertEquals("and to the bottom", gap, window.y);
        View content = dialog.getWindow().getDecorView();
        assertNotNull("its title", find(content, view -> "Story mentions".equals(textOf(view))));
        assertNotNull("what it lists", find(content, view -> "Accounts mentioned in this story".equals(textOf(view))));
        assertNull("no dialog title", find(content, view -> "Mentioned in this story".equals(textOf(view))));
        assertNotNull("Ana's row", find(content, view -> "Ana Lima, @ana".contentEquals(String.valueOf(view.getContentDescription()))));
        View close = find(content, view -> view instanceof android.widget.Button && "Close".equals(textOf(view)));
        assertNotNull(close);
        assertEquals("as wide as the sheet", ViewGroup.LayoutParams.MATCH_PARENT, close.getLayoutParams().width);
        assertTrue(close.performClick());
        assertFalse("Close closes it", dialog.isShowing());
    }

    /**
     * The sheet is a pane of glass (#525): its window's background is the tint, rounded the same at
     * every corner so the blur behind it is too, see-through where the phone blurs the story and
     * nearly solid where it can't. The rows show the glass through them; the centered list's don't.
     */
    @Test
    public void theSheetIsGlassOverTheStory() {
        topBar();
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        bind(ANA, BO);
        boolean canBlur = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S;
        for (boolean blurring : new boolean[] {true, false}) {
            StoryMentions.blursForTests = blurring;
            assertTrue(pill().performClick());
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            View decor = dialog.getWindow().getDecorView();
            android.graphics.drawable.GradientDrawable glass = gradientIn(decor.getBackground());
            assertNotNull("the window's background is the tint", glass);
            assertEquals("one corner all round", Dim.dp(StoryMentions.GLASS_CORNER_DP), glass.getCornerRadius(), 0.01f);
            // The blur behind a window takes its corners from this outline, and only from a round rect.
            android.graphics.Outline outline = new android.graphics.Outline();
            glass.setBounds(0, 0, Dim.dp(300), Dim.dp(200));
            glass.getOutline(outline);
            assertEquals(Dim.dp(StoryMentions.GLASS_CORNER_DP), outline.getRadius(), 0.01f);
            int tint = glass.getColor().getDefaultColor();
            assertEquals("the sheet's own colour", ScreenColors.DEFAULT.dialog & 0x00FFFFFF, tint & 0x00FFFFFF);
            boolean blurred = blurring && canBlur;
            assertEquals("see-through only over a blur", blurred ? StoryMentions.GLASS_ALPHA : StoryMentions.CLEAR_ALPHA, tint >>> 24);
            assertEquals(StoryMentions.GLASS_DIM, dialog.getWindow().getAttributes().dimAmount, 0.001f);
            View row = find(decor, view -> "Ana Lima, @ana".contentEquals(String.valueOf(view.getContentDescription())));
            android.graphics.drawable.GradientDrawable card = (android.graphics.drawable.GradientDrawable)
                    ((android.graphics.drawable.RippleDrawable) row.getBackground()).getDrawable(0);
            assertEquals("a row lets the glass through", StoryMentions.ROW_GLASS_ALPHA, card.getColor().getDefaultColor() >>> 24);
            dialog.dismiss();
        }

        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.UNDER_NAME);
        bind(ANA, BO);
        assertTrue(pill().performClick());
        AlertDialog list = (AlertDialog) ShadowDialog.getLatestDialog();
        View row = find(list.getWindow().getDecorView(), view -> "Ana Lima, @ana".contentEquals(String.valueOf(view.getContentDescription())));
        android.graphics.drawable.GradientDrawable card = (android.graphics.drawable.GradientDrawable)
                ((android.graphics.drawable.RippleDrawable) row.getBackground()).getDrawable(0);
        assertEquals("the centered list's rows stay solid", ScreenColors.DEFAULT.card, card.getColor().getDefaultColor());
    }

    /** The gradient [drawable] is, or the one a window wrapped it in (an inset, or a layer under a blur), else null. */
    private static android.graphics.drawable.GradientDrawable gradientIn(android.graphics.drawable.Drawable drawable) {
        if (drawable instanceof android.graphics.drawable.GradientDrawable) return (android.graphics.drawable.GradientDrawable) drawable;
        if (drawable instanceof android.graphics.drawable.DrawableWrapper) {
            return gradientIn(((android.graphics.drawable.DrawableWrapper) drawable).getDrawable());
        }
        if (drawable instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable layers = (android.graphics.drawable.LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                android.graphics.drawable.GradientDrawable found = gradientIn(layers.getDrawable(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** A row in the sheet opens the profile and the sheet comes back with the story, as the list does. */
    @Test
    public void theSheetComesBackWithTheStory() {
        topBar();
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR_SHORT);
        bind(ANA, BO);
        AlertDialog first = openedList();
        tapAccount(first, "Ana Lima, @ana");
        assertFalse(first.isShowing());
        StoryMentions.Pill pill = pill();
        pill.setVisibility(View.GONE);
        idle();
        pill.setVisibility(View.VISIBLE);
        idle();
        AlertDialog again = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, again);
        assertTrue(again.isShowing());
        View content = again.getWindow().getDecorView();
        assertNotNull("still the sheet", find(content, view -> "Story mentions".equals(textOf(view))));
    }

    /** A top bar row of buttons beside the header, the way 453's header holds Follow and the menu. */
    private LinearLayout topBar() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setId(View.generateViewId());
        View menu = new View(activity);
        menu.setLayoutParams(new LinearLayout.LayoutParams(Dim.dp(24), Dim.dp(24)));
        bar.addView(menu);
        root.addView(bar);
        StoryMentions.topBarIdForTests = bar.getId();
        return bar;
    }

    private static String textOf(View view) {
        return view instanceof TextView ? String.valueOf(((TextView) view).getText()) : null;
    }

    private void bind(Account... mentioned) {
        StoryMentions.bind(itemView, Arrays.asList(mentioned));
        idle();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private StoryMentions.Pill pill() {
        return StoryMentions.pillIn(header);
    }

    /** Lays the screen out at a phone's size and answers [view]'s center in the window. */
    private float[] layOut(View view) {
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 1080, 2400);
        assertTrue("the pill has a size", view.getWidth() > 0 && view.getHeight() > 0);
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return new float[] {at[0] + view.getWidth() / 2f, at[1] + view.getHeight() / 2f};
    }

    private static MotionEvent event(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        return MotionEvent.obtain(now, now, action, x, y, 0);
    }

    private static View find(View at, Predicate<View> wanted) {
        if (wanted.test(at)) return at;
        if (at instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) at;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), wanted);
                if (found != null) return found;
            }
        }
        return null;
    }
}
