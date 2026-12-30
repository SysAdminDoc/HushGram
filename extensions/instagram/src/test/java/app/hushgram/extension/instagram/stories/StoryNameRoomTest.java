/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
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
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The name on a story turned into a dot or three (#1052): with Download, Mark as seen and Copy text
 * on, each of HushGram's 48dp header boxes came out of the text box holding the name and the time.
 * A narrow header now gives HushGram's icon buttons 32dp each, a wide one keeps 48dp, and Instagram's
 * own buttons and the Speed button's text keep their size. When that isn't enough, as on the S22 with
 * "@1 mention" in the top bar, the pill says "@1".
 *
 * <p>The header here is the one Instagram lays out from views, scaled down at mdpi: the text box
 * takes what's left (weight 1) beside the button row, which starts with Instagram's 48 px three-dot
 * menu.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w800dp-h1000dp-mdpi")
public class StoryNameRoomTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private LinearLayout header;
    private View text;
    private LinearLayout row;
    private View menu;

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        StoryNameRoom.resetForTests();
        HookStatus.clear();
        int textId = View.generateViewId();
        StoryNameRoom.putIdForTests(activity, textId);

        header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        text = new View(activity);
        text.setId(textId);
        header.addView(text, new LinearLayout.LayoutParams(0, 48, 1f));
        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        menu = new ImageView(activity);
        row.addView(menu, new LinearLayout.LayoutParams(48, 48));
        header.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 48));

        FrameLayout root = new FrameLayout(activity);
        root.addView(header, new FrameLayout.LayoutParams(360, 48));
        activity.setContentView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settle();
    }

    @After
    public void restore() {
        StoryNameRoom.resetForTests();
        StoryMentions.headerIdForTests = 0;
        StoryMentions.titleIdForTests = 0;
        StoryMentions.topBarIdForTests = 0;
        StoryMentions.resetForTests();
        Settings.STORY_MENTIONS_LOOK.resetToDefault();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void settle() {
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
    }

    /** One of HushGram's icon buttons, put in the row the way Download, Copy text and Mark as seen are. */
    private ImageView icon() {
        ImageView button = new ImageView(activity);
        StoryDownloadButton.insert(row, button);
        return button;
    }

    private void width(int px) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) header.getLayoutParams();
        params.width = px;
        header.setLayoutParams(params);
        settle();
    }

    @Test
    public void aNarrowHeaderGivesTheNameTheRoomBack() {
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(32, download.getWidth());
        assertEquals(32, seen.getWidth());
        assertEquals(32, copy.getWidth());
        assertEquals("Instagram's menu keeps its box", 48, menu.getWidth());
        assertEquals("the name gets 48 px back", 360 - 3 * 32 - 48, text.getWidth());
        assertEquals(1, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));

        settle();
        assertEquals("it stays narrow rather than switching back and forth", 32, download.getWidth());
        assertEquals(1, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));
    }

    @Test
    public void aWideHeaderKeepsTheFullBoxes() {
        width(720);
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(48, copy.getWidth());
        assertEquals(720 - 4 * 48, text.getWidth());
        assertEquals(0, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));
    }

    @Test
    public void wideningTheHeaderPutsTheFullBoxesBack() {
        ImageView download = icon();
        ImageView seen = icon();
        icon();
        settle();
        assertEquals(32, download.getWidth());

        width(720);
        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(720 - 4 * 48, text.getWidth());

        width(360);
        assertEquals(32, download.getWidth());
        assertEquals(32, seen.getWidth());
    }

    @Test
    public void theSpeedButtonsTextAndInstagramsOwnButtonsKeepTheirSize() {
        TextView speed = new TextView(activity);
        speed.setText("1x");
        StoryDownloadButton.insert(row, speed);
        ImageView download = icon();
        ImageView own = new ImageView(activity);
        row.addView(own, 0, new LinearLayout.LayoutParams(48, 48));
        settle();

        assertEquals(32, download.getWidth());
        assertEquals(48, speed.getWidth());
        assertEquals(48, own.getWidth());
        assertEquals(48, menu.getWidth());
    }

    @Test
    public void aHeaderWithoutTheTextBoxIsLeftAlone() {
        StoryNameRoom.resetForTests();
        StoryNameRoom.putIdForTests(activity, View.generateViewId());
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(48, copy.getWidth());
    }

    /** The S22 the report was checked on: 1080 px across at 450 dpi, so 384dp. */
    private static final String S22 = "w384dp-h832dp-450dpi";

    private TextView title;
    private ImageView seen;
    private ImageView download;

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private TextView words(String says, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(says);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /**
     * A story's header as p13b showed it on the S22 (#1052): the picture, the name and the time, then
     * the mentions pill in the top bar ("@1 mention"), Mark as seen, Download, the Speed button's 1x
     * and Instagram's menu. The name takes what's left of its line after the time, as Instagram's does.
     */
    private void s22Header(String name) {
        int textId = View.generateViewId();
        int titleId = View.generateViewId();
        int rowId = View.generateViewId();
        StoryNameRoom.resetForTests();
        StoryMentions.resetForTests();
        StoryNameRoom.putIdForTests(activity, textId);
        StoryMentions.headerIdForTests = textId;
        StoryMentions.titleIdForTests = titleId;
        StoryMentions.topBarIdForTests = rowId;

        header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams picture = new LinearLayout.LayoutParams(dp(32), dp(32));
        picture.setMarginEnd(dp(8));
        header.addView(new View(activity), picture);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setId(textId);
        LinearLayout line = new LinearLayout(activity);
        line.setOrientation(LinearLayout.HORIZONTAL);
        title = words(name, true);
        title.setId(titleId);
        line.addView(title, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.setMarginStart(dp(6));
        line.addView(words("9h", false), gap);
        box.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        text = box;
        header.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setId(rowId);
        menu = new ImageView(activity);
        row.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));

        FrameLayout root = new FrameLayout(activity);
        root.addView(header, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(56)));
        activity.setContentView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settle();

        seen = icon();
        download = icon();
        StoryDownloadButton.insert(row, words("1x", true));
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        mentions();
    }

    /** Binds the story's mentions, as each story shown in the header does. */
    private void mentions() {
        StoryMentions.show(header, Collections.singletonList(new StoryMentions.Mention("google", null, null)));
        settle();
        settle();
    }

    private String pill() {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i) instanceof StoryMentions.Pill) return ((TextView) row.getChildAt(i)).getText().toString();
        }
        return null;
    }

    private void assertWhole(String why) {
        assertTrue("the header is laid out", title.getWidth() > 0);
        assertFalse(why + ": \"" + title.getText() + "\" got " + title.getWidth() + " px of " + text.getWidth(),
                StoryMentions.crowdsName((LinearLayout) title.getParent()));
    }

    /**
     * A name this font draws too wide for its line beside "@1 mention" but narrow enough beside "@1",
     * as the S22 drew theeconomist (#1052). A test JVM draws with the fonts of whichever SDK its first
     * native graphics class started, so a name taken from the report fits beside "@1 mention" in one
     * run and not in another (the 0.0.25 pre-gate's whole runtime suite). This one is made to the width.
     */
    private String nameBetweenTheLabels() {
        String letters = "theeconomistweeklyeditionnewsdeskteam";
        s22Header(letters);
        assertEquals("a name this long needs the short label", "@1", pill());
        int room = title.getWidth();
        StoryMentions.Pill label = pillView();
        float givesBack = Layout.getDesiredWidth(label.topBarLabel, label.getPaint())
                - Layout.getDesiredWidth(label.shortLabel(), label.getPaint());
        assertTrue("\"@1\" gives room back: " + givesBack, givesBack > dp(12));

        float target = room - givesBack / 2;
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < letters.length(); i++) {
            if (Layout.getDesiredWidth(name.toString() + letters.charAt(i), title.getPaint()) > target) break;
            name.append(letters.charAt(i));
        }
        float width = Layout.getDesiredWidth(name, title.getPaint());
        assertTrue("\"" + name + "\" is cut beside \"@1 mention\": " + width + " of " + (room - givesBack),
                width > room - givesBack + dp(2));
        return name.toString();
    }

    /**
     * p13b (#1052): on the S22, with "@1 mention" beside Mark as seen, Download and 1x, theeconomist
     * showed as "theecon..." and google as a dot or three, with the buttons already narrow. Now the
     * pill says "@1" once narrow buttons aren't enough, and the name shows whole.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = S22)
    public void onTheS22TheLongPillGivesWaySoTheNameShowsWhole() {
        s22Header(nameBetweenTheLabels());

        assertWhole("the name shows whole");
        assertEquals("the pill says less", "@1", pill());
        assertEquals("the buttons are narrow", dp(32), seen.getWidth());
        assertEquals(dp(32), download.getWidth());
        assertEquals("Instagram's menu keeps its box", dp(48), menu.getWidth());

        settle();
        assertEquals("it stays short rather than switching back and forth", "@1", pill());
        assertWhole("still whole");
    }

    /**
     * A name with room beside "@1 mention" keeps it, and the pill follows the name as stories change:
     * a new name lays out only the header, not the row, and the next story binds its mentions again.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = S22)
    public void aNameWithRoomKeepsTheLongPill() {
        String longer = nameBetweenTheLabels();
        s22Header("ana");
        assertEquals("@1 mention", pill());
        assertWhole("ana fits beside it");

        title.setText(longer);
        settle();
        settle();
        assertEquals("@1", pill());
        assertWhole("the next story's long name");

        title.setText("ana");
        mentions();
        assertEquals("the whole label comes back", "@1 mention", pill());
        assertWhole("ana again");
    }

    /**
     * Instagram's Compose name row (reel_viewer_title_row_compose, an id every 460 build holds and
     * looks up): a Compose view with no name view in it, as wide as the name and the time it draws
     * until its box holds it to the box's own width, when Compose cuts the name.
     */
    private static final class ComposeRow extends View {
        private final int natural;
        private final int tall;

        ComposeRow(Context context, int natural, int tall) {
            super(context);
            this.natural = natural;
            this.tall = tall;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int size = MeasureSpec.getSize(widthSpec);
            int mode = MeasureSpec.getMode(widthSpec);
            int width = mode == MeasureSpec.EXACTLY ? size : mode == MeasureSpec.AT_MOST ? Math.min(natural, size) : natural;
            setMeasuredDimension(width, resolveSize(tall, heightSpec));
        }

        /** True while the box holds the row narrower than its name and time, so the name shows cut. */
        boolean cut() {
            return getWidth() < natural;
        }
    }

    private ComposeRow composeRow;

    /**
     * A story's header as p13e showed it on the S22 (#1052), with the Compose name row: the
     * picture, the name and the time drawn by Compose, then "@1 mention" in the top bar, Mark as
     * seen, Download and Instagram's menu. The Speed button's 1x comes in later, once a video plays.
     */
    private void composeHeader(int natural) {
        int textId = View.generateViewId();
        int composeId = View.generateViewId();
        int rowId = View.generateViewId();
        StoryNameRoom.resetForTests();
        StoryMentions.resetForTests();
        StoryNameRoom.putIdForTests(activity, textId);
        StoryNameRoom.putComposeIdForTests(activity, composeId);
        StoryMentions.headerIdForTests = textId;
        // Instagram has an id for the name, but no view in a Compose header carries it.
        StoryMentions.titleIdForTests = View.generateViewId();
        StoryMentions.topBarIdForTests = rowId;

        header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams picture = new LinearLayout.LayoutParams(dp(32), dp(32));
        picture.setMarginEnd(dp(8));
        header.addView(new View(activity), picture);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setId(textId);
        composeRow = new ComposeRow(activity, natural, dp(17));
        composeRow.setId(composeId);
        box.addView(composeRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        text = box;
        header.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setId(rowId);
        menu = new ImageView(activity);
        row.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));

        FrameLayout root = new FrameLayout(activity);
        root.addView(header, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(56)));
        activity.setContentView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settle();

        seen = icon();
        download = icon();
        Settings.STORY_MENTIONS_LOOK.save(StoryMentionsLook.TOP_BAR);
        mentions();
    }

    /** The Speed button's 1x coming into the row once the header was fitted, as a video story starts. */
    private TextView speed() {
        TextView speed = words("1x", true);
        StoryDownloadButton.insert(row, speed);
        settle();
        settle();
        return speed;
    }

    private StoryMentions.Pill pillView() {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i) instanceof StoryMentions.Pill) return (StoryMentions.Pill) row.getChildAt(i);
        }
        throw new AssertionError("no pill in the top bar");
    }

    /**
     * p13e (#1052): on the S22's video stories, with the Compose name row, the 1x came into the row
     * after the header was first fitted and the name went to "..." beside "@1 mention", which never
     * gave way. The pill now says "@1" there and the name shows whole, and when the next story has no
     * 1x the whole label comes back.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = S22)
    public void onTheS22TheComposeNameGetsRoomWhenTheSpeedButtonComesIn() {
        // A short name first, to see how wide the box is beside "@1 mention" and 1x, and what "@1" gives back.
        composeHeader(dp(40));
        speed();
        assertEquals("a short name keeps the whole label", "@1 mention", pill());
        assertFalse(composeRow.cut());
        int besideLong = text.getWidth();
        StoryMentions.Pill label = pillView();
        int givesBack = label.getWidth() - (int) Math.ceil(Layout.getDesiredWidth(label.shortLabel(), label.getPaint()))
                - label.getCompoundPaddingLeft() - label.getCompoundPaddingRight();
        assertTrue("\"@1\" gives room back: " + givesBack, givesBack > dp(8));

        // A name that fits until 1x comes in, and fits again beside "@1".
        composeHeader(besideLong + givesBack / 2);
        assertEquals("before 1x the name fits beside the whole label", "@1 mention", pill());
        assertFalse("before 1x the name shows whole", composeRow.cut());

        TextView speed = speed();
        assertEquals("the pill says less", "@1", pill());
        assertFalse("the name shows whole: " + composeRow.getWidth() + " px of " + text.getWidth(), composeRow.cut());
        assertEquals("the buttons are narrow", dp(32), seen.getWidth());
        assertEquals(dp(32), download.getWidth());
        assertEquals("the 1x keeps its box", dp(48), speed.getWidth());

        settle();
        assertEquals("it stays short rather than switching back and forth", "@1", pill());
        assertFalse(composeRow.cut());

        // The next story is a photo, so the 1x goes.
        speed.setVisibility(View.GONE);
        settle();
        settle();
        assertEquals("the whole label comes back", "@1 mention", pill());
        assertFalse(composeRow.cut());
    }
}
