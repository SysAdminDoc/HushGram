/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.direct.SeenChoices.Choice;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A chat's header with HushGram's buttons in it (#802): on a narrow phone the check mark, the eye and the
 * chat menu pushed the name out of the bar and the last call button past the screen's edge. They fold into
 * More there, and stay as they were where the bar has room.
 */
@RunWith(RobolectricTestRunner.class)
public class ChatHeaderFitTest {
    /** Held here because ThreadSeen keeps a receipt's session weakly: an inline one could be
     * collected between the hold and the tap, and the tap then said "Couldn't mark as read". */
    private final ThreadSeenTest.Session session = new ThreadSeenTest.Session("a1");
    /** Every size here is at density 3, so 48dp is 144 pixels. */
    private static final int BUTTON = 144;
    private static final int TALL = 2400;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private int wide;
    private FrameLayout root;
    private LinearLayout bar;
    private LinearLayout nameArea;
    private LinearLayout row;
    private final List<ImageView> calls = new ArrayList<>();
    private MarkReadButtonTest.FakeChatScreen fragment;
    private ThreadSeenTest.FakeChats chats;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        Settings.SEEN_PER_CHAT.save(true);
        Settings.JUMP_IN_CHAT.save(true);
        HookStatus.clear();
        ThreadSeen.forgetMarks();
        ShadowToast.reset();
        chats = new ThreadSeenTest.FakeChats();
        Map<String, Drawable> icons = new HashMap<>();
        icons.put(MarkReadButton.ICONS[0], new ColorDrawable(Color.WHITE));
        icons.put(SeenChoiceButton.SENDS[0], new ColorDrawable(Color.GREEN));
        icons.put(SeenChoiceButton.HOLDS[0], new ColorDrawable(Color.RED));
        icons.put(ChatPager.BUTTON_ICONS[0], new ColorDrawable(Color.BLUE));
        icons.put(ChatHeaderFit.MORE_ICONS[0], new ColorDrawable(Color.GRAY));
        ChatPager.iconsForTests = icons;
        ChatLocks.reader = screen -> "t1";
        ChatAccounts.signInForTests("a1");
    }

    @After
    public void restore() {
        if (fragment != null) {
            ChatPager.closed(fragment);
            MarkReadButton.closed(fragment);
        }
        MarkReadButton.resetForTests();
        ChatLocks.resetForTests();
        MessagesLock.idsForTests = null;
        ChatPager.iconsForTests = null;
        Settings.READ_WITHOUT_SEEN_RECEIPT.resetToDefault();
        Settings.MARK_READ_IN_CHAT.resetToDefault();
        Settings.SEEN_PER_CHAT.resetToDefault();
        Settings.JUMP_IN_CHAT.resetToDefault();
        Settings.CHAT_HEADER_MENU.resetToDefault();
        Settings.HIDE_CALL_BUTTONS.resetToDefault();
        CallButtons.access = CallButtons.PATCHED;
        HeaderMenu.resetForTests();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ThreadSeen.forgetMarks();
        ShadowLooper.idleMainLooper();
        HookStatus.clear();
    }

    /**
     * Instagram's chat header on a phone [dp] wide: back and the picture at 48dp each, the area holding the
     * name weighted to fill what's left, then the row of three 48dp call buttons. The chat's own view sits
     * under the bar.
     */
    private void header(int dp) {
        RuntimeEnvironment.setQualifiers("w" + dp + "dp-h800dp-xxhdpi");
        wide = dp * 3;
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(new ImageView(activity), new LinearLayout.LayoutParams(BUTTON, BUTTON));
        bar.addView(new ImageView(activity), new LinearLayout.LayoutParams(BUTTON, BUTTON));
        nameArea = new LinearLayout(activity);
        nameArea.setId(View.generateViewId());
        bar.addView(nameArea, new LinearLayout.LayoutParams(0, BUTTON, 1f));
        row = new LinearLayout(activity);
        row.setId(View.generateViewId());
        calls.clear();
        for (int i = 0; i < 3; i++) {
            ImageView call = new ImageView(activity);
            call.setPadding(36, 36, 36, 36);
            calls.add(call);
            row.addView(call, new LinearLayout.LayoutParams(BUTTON, BUTTON));
        }
        bar.addView(row, new LinearLayout.LayoutParams(WRAP, BUTTON));
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(bar, new LinearLayout.LayoutParams(MATCH, BUTTON));
        FrameLayout chat = new FrameLayout(activity);
        column.addView(chat, new LinearLayout.LayoutParams(MATCH, MATCH));
        root = new FrameLayout(activity);
        root.addView(column, new FrameLayout.LayoutParams(MATCH, MATCH));
        activity.setContentView(root);
        fragment = new MarkReadButtonTest.FakeChatScreen(chat);

        Map<String, Integer> ids = new HashMap<>();
        ids.put(ChatPager.BUTTON_ROW, row.getId());
        ids.put(ChatPager.NAME_AREA, nameArea.getId());
        MessagesLock.idsForTests = ids;
        settle();
    }

    /** The chat comes to the front: the chat lock reads it, then the check mark, the eye and the chat menu go in. */
    private void open() {
        ChatLocks.opened(fragment);
        MarkReadButton.opened(fragment);
        ChatPager.opened(fragment);
        settle();
    }

    /** Instagram sends a receipt of the chat on the first account, and the hold keeps it for the check mark. */
    private void held() {
        assertTrue(ThreadSeen.hold(new ThreadSeenTest.Receipt("t1", "m1"), session,
                () -> true, () -> false, () -> false, () -> true, chats, () -> 5_000L));
        settle();
    }

    /** Lays the screen out and draws until the bar stops changing, the way frames follow each other. */
    private void settle() {
        for (int frame = 0; frame < 4; frame++) {
            ShadowLooper.idleMainLooper();
            root.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(TALL, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, wide, TALL);
            root.getViewTreeObserver().dispatchOnPreDraw();
        }
        ChatHeaderFit.dirty(row);
        assertFalse("the bar kept changing", root.getViewTreeObserver().dispatchOnPreDraw());
    }

    private View ours(String tag) {
        View found = row.findViewWithTag(tag);
        assertNotNull(tag + " isn't in the row", found);
        return found;
    }

    private View more() {
        return row.findViewWithTag(ChatHeaderFit.MORE_TAG);
    }

    private static boolean shows(View view) {
        return view != null && view.getVisibility() == View.VISIBLE;
    }

    /** Every call button shows whole, inside the row and the bar. */
    private void assertCallButtonsFit() {
        assertTrue("the row runs past the bar: " + row.getRight() + " of " + bar.getWidth(), row.getRight() <= bar.getWidth());
        for (ImageView call : calls) {
            assertEquals(View.VISIBLE, call.getVisibility());
            assertTrue("a call button is cut off: it ends at " + call.getRight() + " in a row " + row.getWidth() + " wide",
                    call.getRight() <= row.getWidth());
        }
    }

    private List<String> titles(Menu menu) {
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < menu.size(); i++) titles.add(String.valueOf(menu.getItem(i).getTitle()));
        return titles;
    }

    private Menu tapMore() {
        assertTrue(more().performClick());
        PopupMenu popup = ShadowPopupMenu.getLatestPopupMenu();
        assertNotNull("More opened nothing", popup);
        return popup.getMenu();
    }

    /** The reporter's phone, 360dp wide with a receipt held: all three of ours fold into More and the name comes back. */
    @Test
    public void aNarrowPhoneFoldsOursIntoMoreAndEveryCallButtonFits() {
        header(360);
        open();
        held();

        View more = more();
        assertTrue("no More", shows(more));
        assertEquals("More sits where ours did", 0, row.indexOfChild(more));
        assertEquals("laid out like the call buttons", BUTTON, more.getLayoutParams().width);
        assertEquals("More", String.valueOf(more.getContentDescription()));
        assertFalse(shows(ours(MarkReadButton.TAG)));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertTrue("More says a Seen is held", more.getForeground() instanceof ChatHeaderFit.HeldDot);
        assertCallButtonsFit();
        assertEquals("the name gets what's left of the bar", wide - 2 * BUTTON - 4 * BUTTON, nameArea.getWidth());
    }

    @Test
    public void aWideHeaderKeepsEveryButton() {
        header(600);
        open();
        held();

        assertFalse(shows(more()));
        assertTrue(shows(ours(MarkReadButton.TAG)));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
        assertCallButtonsFit();
        assertTrue("the name has room: " + nameArea.getWidth(), nameArea.getWidth() >= 240);
    }

    /**
     * At 420dp the eye and the menu fit, and the check mark showing up for a held receipt is one too many.
     * The eye and the menu fold, and the check mark stays on the bar beside More, where it's seen (#924).
     */
    @Test
    public void theCheckMarkComingAndGoingStaysBesideMore() {
        header(420);
        open();
        assertFalse(shows(more()));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
        assertFalse("nothing held yet", shows(ours(MarkReadButton.TAG)));

        held();
        assertTrue(shows(more()));
        assertTrue("the check mark stays on the bar", shows(ours(MarkReadButton.TAG)));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertNull("no dot, the check mark is right there", more().getForeground());
        assertCallButtonsFit();
        assertEquals("the name keeps 84dp", wide - 2 * BUTTON - 5 * BUTTON, nameArea.getWidth());

        Menu menu = tapMore();
        assertEquals("More lists Mark as read first too, apart from the Always choices", "Mark as read",
                titles(menu).get(0));
        assertEquals(6, menu.size());
        ShadowPopupMenu.getLatestPopupMenu().dismiss();

        assertTrue(ours(MarkReadButton.TAG).performClick());
        settle();
        assertEquals("Marked as read", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertFalse("let go through Instagram's own sender", ThreadSeen.hasHeld("a1", "t1", 0));
        assertFalse("the receipt went, so the bar has room again", shows(more()));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
        assertFalse(shows(ours(MarkReadButton.TAG)));
        assertCallButtonsFit();
    }

    /** At 384dp the check mark and More leave the name one button's room, and the check mark keeps its place. */
    @Test
    public void theCheckMarkStaysWhileTheNameKeepsOneButtonOfRoom() {
        header(384);
        open();
        held();

        assertTrue(shows(more()));
        assertTrue(shows(ours(MarkReadButton.TAG)));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertCallButtonsFit();
        assertEquals("the name keeps 48dp", BUTTON, nameArea.getWidth());
    }

    /**
     * The picture lays out wider after the first fold, as Instagram's header can: the name's room drops under
     * one button, so the check mark goes into More with the dot, and the diagnostics say so.
     */
    @Test
    public void theCheckMarkFoldsWhenTheNameLosesItsRoomLater() {
        BaseSettings.DEBUG.save(true);
        try {
            header(400);
            open();
            held();
            assertTrue(shows(ours(MarkReadButton.TAG)));
            assertNull(more().getForeground());

            ShadowLog.reset();
            View picture = bar.getChildAt(1);
            picture.getLayoutParams().width = BUTTON + 60;
            picture.requestLayout();
            ChatHeaderFit.dirty(row);
            settle();

            assertTrue(shows(more()));
            assertFalse("the check mark went into More", shows(ours(MarkReadButton.TAG)));
            assertTrue(more().getForeground() instanceof ChatHeaderFit.HeldDot);
            assertCallButtonsFit();
            assertTrue("the diagnostics name the change", logged("folded 3 buttons into More"));
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    private static boolean logged(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) return true;
        }
        return false;
    }

    /**
     * At 360dp not even the check mark and More fit, so all three fold, and More wears a dot while Mark as
     * read is in it, which goes once the receipt does.
     */
    @Test
    public void aNarrowPhoneDotsMoreWhileASeenIsHeld() {
        header(360);
        open();
        assertTrue("the eye and the menu fold on their own here", shows(more()));
        assertNull("nothing held, no dot", more().getForeground());

        held();
        assertFalse(shows(ours(MarkReadButton.TAG)));
        assertTrue(more().getForeground() instanceof ChatHeaderFit.HeldDot);

        Menu menu = tapMore();
        assertEquals("Mark as read", titles(menu).get(0));
        assertTrue(menu.performIdentifierAction(menu.getItem(0).getItemId(), 0));
        settle();
        assertEquals("Marked as read", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertTrue("the eye and the menu stay folded", shows(more()));
        assertNull("the dot went with the receipt", more().getForeground());
    }

    /** With the chat menu off, the check mark and the eye fit side by side where the check mark and More would. */
    @Test
    public void theCheckMarkAndTheEyeShareTheBarWithoutMore() {
        Settings.JUMP_IN_CHAT.save(false);
        header(400);
        open();
        assertTrue(shows(ours(SeenChoiceButton.TAG)));

        held();
        assertFalse("no More for one button", shows(more()));
        assertTrue(shows(ours(MarkReadButton.TAG)));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertCallButtonsFit();
        assertEquals("the name keeps 64dp", wide - 2 * BUTTON - 5 * BUTTON, nameArea.getWidth());
    }

    @Test
    public void moreHoldsEverythingTheFoldedButtonsDo() {
        header(360);
        open();
        held();

        Menu menu = tapMore();
        List<String> titles = titles(menu);
        assertEquals(6, titles.size());
        assertEquals("Mark as read", titles.get(0));
        assertEquals("Use the HushGram setting", titles.get(1));
        assertEquals("Always hold Seen in this chat", titles.get(2));
        assertEquals("Always send Seen in this chat", titles.get(3));
        assertEquals("Jump to the first message", titles.get(4));
        assertEquals("Jump to a date", titles.get(5));
        assertTrue("the chat's own choice is checked", menu.getItem(1).isChecked());
        assertFalse(menu.getItem(2).isChecked());
        assertNotNull("the Seen choices carry glyphs, so they line up with the chat menu's lines", menu.getItem(2).getIcon());
        assertNotNull(menu.getItem(4).getIcon());

        assertTrue(menu.performIdentifierAction(menu.getItem(3).getItemId(), 0));
        ShadowLooper.idleMainLooper();
        assertEquals("Seen goes out in this chat", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertEquals(Choice.SEND, ThreadSeen.choiceOf("a1", "t1"));
        assertTrue("choosing sends nothing by itself", chats.sent.isEmpty());

        menu = tapMore();
        assertTrue("the new choice is checked", menu.getItem(menu.size() - 3).isChecked());
        assertEquals("the receipt held before the choice can still go once", "Mark as read", titles(menu).get(0));
    }

    /**
     * #924: Mark as read in More lets the held Seen go once and leaves the chat on the setting, so the next
     * receipt is held again; picking Always send was the only way before, and it stayed.
     */
    @Test
    public void markAsReadInMoreSendsOnceAndKeepsTheChatsChoice() {
        header(360);
        open();
        held();

        Menu menu = tapMore();
        assertEquals("Mark as read", titles(menu).get(0));
        assertFalse("a one-time action, never checked like a choice", menu.getItem(0).isChecked());
        assertTrue(menu.performIdentifierAction(menu.getItem(0).getItemId(), 0));
        settle();
        assertEquals("Marked as read", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));
        assertEquals("the chat still follows the setting", Choice.SWITCH, ThreadSeen.choiceOf("a1", "t1"));
        assertTrue("so its next Seen is held again", ThreadSeen.holdsHere("a1", "t1"));

        menu = tapMore();
        assertEquals("nothing held, so no Mark as read", "Use the HushGram setting", titles(menu).get(0));
    }

    /** Folding one button into one button gains nothing, so a lone button of ours stays itself. */
    @Test
    public void aLoneButtonOfOursStays() {
        Settings.SEEN_PER_CHAT.save(false);
        header(360);
        open();

        assertNull(more());
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
    }

    @Test
    public void leavingTheChatTakesMoreOut() {
        header(360);
        open();
        held();
        assertTrue(shows(more()));

        ChatPager.closed(fragment);
        MarkReadButton.closed(fragment);
        settle();
        assertNull(more());
        assertEquals("only Instagram's buttons are left", 3, row.getChildCount());
        fragment = null;
    }

    /** Without the name's area in the header nothing is known about the room, so nothing folds, as before #802. */
    @Test
    public void withNoNameInTheHeaderNothingFolds() {
        header(360);
        Map<String, Integer> ids = new HashMap<>(MessagesLock.idsForTests);
        ids.remove(ChatPager.NAME_AREA);
        MessagesLock.idsForTests = ids;
        open();
        held();

        assertNull(more());
        assertTrue(shows(ours(MarkReadButton.TAG)));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
    }

    // ---- the chat menu (#966) ----------------------------------------------------------------------

    /**
     * Instagram binds its three buttons as [kinds], each with its own glyph, its own name and a tap counter, the way
     * its header binder does before HushGram's buttons go in.
     */
    private int[] bind(String... kinds) {
        CallButtons.access = model -> model.toString();
        final int[] taps = new int[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            final int at = i;
            ImageView call = calls.get(i);
            call.setImageDrawable(new ColorDrawable(Color.WHITE));
            call.setContentDescription("Instagram " + kinds[i]);
            call.setOnClickListener(tapped -> taps[at]++);
            CallButtons.bound(call, kinds[i]);
        }
        settle();
        return taps;
    }

    /** The reporter's ask: the calls they picked wait under one More, in their order, with room to spare on the bar. */
    @Test
    public void instagramsButtonsPickedForTheMenuWaitUnderMoreInTheirOrder() {
        Settings.CHAT_HEADER_MENU.save("AUDIO_CALL,BLEND,VIDEO_CALL");
        header(600);
        int[] taps = bind("VIDEO_CALL", "AUDIO_CALL", "INFO");
        open();

        assertTrue("More comes for the menu even with room to spare", shows(more()));
        assertFalse(shows(calls.get(0)));
        assertFalse(shows(calls.get(1)));
        assertTrue("a button left out of the menu stays on the bar", shows(calls.get(2)));
        assertTrue("ours stay where there's room", shows(ours(SeenChoiceButton.TAG)));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
        assertNull("no dot, nothing of ours folded", more().getForeground());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HeaderMenu.MOVED + " 2"));

        Menu menu = tapMore();
        assertEquals("the picked order, by Instagram's own names",
                java.util.Arrays.asList("Instagram AUDIO_CALL", "Instagram VIDEO_CALL"), titles(menu));
        assertNotNull("with the button's glyph", menu.getItem(0).getIcon());
        assertTrue(menu.performIdentifierAction(menu.getItem(1).getItemId(), 0));
        ShadowLooper.idleMainLooper();
        assertEquals("the line taps Instagram's own button", 1, taps[0]);
        assertEquals(0, taps[1]);
        assertFalse("which stays out of sight", shows(calls.get(0)));
    }

    /**
     * D#966: with all five buttons moved, nothing was left on the bar, so the row had no width and More was never
     * made. The menu vanished with every button in it. More shows now and lists all five in the order picked.
     */
    @Test
    public void allFiveMovedStillShowMoreWithEveryButtonInTheirOrder() {
        Settings.CHAT_HEADER_MENU.save("BLEND,SEEN,VIDEO_CALL,HISTORY,AUDIO_CALL");
        header(600);
        int[] taps = bind("VIDEO_CALL", "AUDIO_CALL", "BLEND");
        open();

        assertTrue("More shows with every button moved", shows(more()));
        assertEquals("one More", 1, countMore());
        for (ImageView call : calls) assertFalse("Instagram's buttons are in the menu", shows(call));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertTrue("the row has room for More", row.getWidth() > 0);

        Menu menu = tapMore();
        assertEquals("all five, in the order picked", java.util.Arrays.asList("Instagram BLEND",
                "Use the HushGram setting", "Always hold Seen in this chat", "Always send Seen in this chat",
                "Instagram VIDEO_CALL", "Jump to the first message", "Jump to a date", "Instagram AUDIO_CALL"), titles(menu));
        assertTrue(menu.performIdentifierAction(menu.getItem(7).getItemId(), 0));
        ShadowLooper.idleMainLooper();
        assertEquals("the line taps Instagram's own audio call", 1, taps[1]);
    }

    /** On a narrow phone ours still fold for room, listed after the menu's own buttons, and the check mark stays. */
    @Test
    public void ourButtonsFoldForRoomAfterTheMenusOwn() {
        Settings.CHAT_HEADER_MENU.save("VIDEO_CALL");
        header(360);
        bind("VIDEO_CALL", "AUDIO_CALL", "BLEND");
        open();
        held();

        assertTrue(shows(more()));
        assertEquals("one More for both", 1, countMore());
        assertFalse(shows(calls.get(0)));
        assertTrue(shows(calls.get(1)));
        assertTrue(shows(calls.get(2)));
        assertTrue("the check mark stays beside More", shows(ours(MarkReadButton.TAG)));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertCallButtonsVisibleFit();
        assertEquals("the name keeps 72dp", wide - 2 * BUTTON - 4 * BUTTON, nameArea.getWidth());

        assertEquals(java.util.Arrays.asList("Instagram VIDEO_CALL", "Mark as read", "Use the HushGram setting",
                "Always hold Seen in this chat", "Always send Seen in this chat", "Jump to the first message",
                "Jump to a date"), titles(tapMore()));
    }

    /** The chat history button and the eye go under More when picked, the check mark doesn't, and the eye's lines work. */
    @Test
    public void historyAndTheEyePickedForTheMenuLeaveTheBar() {
        Settings.CHAT_HEADER_MENU.save("HISTORY,SEEN");
        header(600);
        open();
        held();

        assertTrue(shows(more()));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));
        assertFalse(shows(ours(SeenChoiceButton.TAG)));
        assertTrue("the check mark isn't one of the menu's, so it shows as before", shows(ours(MarkReadButton.TAG)));
        assertCallButtonsFit();

        Menu menu = tapMore();
        assertEquals(java.util.Arrays.asList("Jump to the first message", "Jump to a date", "Mark as read",
                "Use the HushGram setting", "Always hold Seen in this chat", "Always send Seen in this chat"), titles(menu));
        assertTrue(menu.performIdentifierAction(menu.getItem(5).getItemId(), 0));
        ShadowLooper.idleMainLooper();
        assertEquals(Choice.SEND, ThreadSeen.choiceOf("a1", "t1"));
    }

    /** Emptying the list gives Instagram's buttons and ours back on their next bind, and More goes. */
    @Test
    public void anEmptyMenuPutsEverythingBack() {
        Settings.CHAT_HEADER_MENU.save("VIDEO_CALL,HISTORY");
        header(600);
        bind("VIDEO_CALL", "AUDIO_CALL", "INFO");
        open();
        assertTrue(shows(more()));
        assertFalse(shows(calls.get(0)));
        assertFalse(shows(ours(ChatPager.BUTTON_TAG)));

        Settings.CHAT_HEADER_MENU.resetToDefault();
        CallButtons.bound(calls.get(0), "VIDEO_CALL");
        settle();
        assertFalse(shows(more()));
        assertTrue(shows(ours(ChatPager.BUTTON_TAG)));
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertCallButtonsFit();
    }

    /** Without a glyph for More there's nothing to open the menu from, so the picked buttons stay on the bar. */
    @Test
    public void withNoMoreTheMenusButtonsStayOnTheBar() {
        ChatPager.iconsForTests.remove(ChatHeaderFit.MORE_ICONS[0]);
        Settings.CHAT_HEADER_MENU.save("VIDEO_CALL,SEEN");
        header(600);
        bind("VIDEO_CALL", "AUDIO_CALL", "INFO");
        open();

        assertNull(more());
        assertCallButtonsFit();
        assertTrue(shows(ours(SeenChoiceButton.TAG)));
        assertNull(HeaderMenu.inMenu(calls.get(0)));
    }

    /** With Glass in chats on, More opens as a pane of glass whose lines do what the plain menu's do. */
    @Test
    public void withGlassInChatsMoreOpensAsGlass() {
        Settings.GLASS_CHAT.save(true);
        try {
            Settings.CHAT_HEADER_MENU.save("VIDEO_CALL");
            header(600);
            int[] taps = bind("VIDEO_CALL", "AUDIO_CALL", "INFO");
            open();

            assertTrue(more().performClick());
            ShadowLooper.idleMainLooper();
            android.app.Dialog glass = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertNotNull("More opened no glass", glass);
            assertTrue(glass.isShowing());
            View line = findLine(glass.getWindow().getDecorView(), "Instagram VIDEO_CALL");
            assertNotNull("the glass lists the picked call", line);
            assertTrue(line.performClick());
            ShadowLooper.idleMainLooper();
            assertEquals(1, taps[0]);
            assertFalse("a tap closes it", glass.isShowing());
        } finally {
            Settings.GLASS_CHAT.resetToDefault();
        }
    }

    /** Glass menus (#966) puts More on glass too, with Glass in chats off. */
    @Test
    public void withGlassMenusMoreOpensAsGlassToo() {
        Settings.GLASS_MENUS.save(true);
        try {
            Settings.CHAT_HEADER_MENU.save("VIDEO_CALL");
            header(600);
            int[] taps = bind("VIDEO_CALL", "AUDIO_CALL", "INFO");
            open();

            assertTrue(more().performClick());
            ShadowLooper.idleMainLooper();
            android.app.Dialog glass = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertNotNull("More opened no glass", glass);
            assertTrue(glass.isShowing());
            View line = findLine(glass.getWindow().getDecorView(), "Instagram VIDEO_CALL");
            assertNotNull(line);
            assertTrue(line.performClick());
            ShadowLooper.idleMainLooper();
            assertEquals(1, taps[0]);
        } finally {
            Settings.GLASS_MENUS.resetToDefault();
        }
    }

    /** The line in [root] whose menu item is titled [title]. */
    private static View findLine(View root, String title) {
        if (root.getTag() instanceof android.view.MenuItem
                && title.equals(String.valueOf(((android.view.MenuItem) root.getTag()).getTitle()))) {
            return root;
        }
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = findLine(group.getChildAt(i), title);
            if (found != null) return found;
        }
        return null;
    }

    private int countMore() {
        int count = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (ChatHeaderFit.MORE_TAG.equals(row.getChildAt(i).getTag())) count++;
        }
        return count;
    }

    /** Every call button still showing shows whole, inside the row and the bar. */
    private void assertCallButtonsVisibleFit() {
        assertTrue("the row runs past the bar: " + row.getRight() + " of " + bar.getWidth(), row.getRight() <= bar.getWidth());
        for (ImageView call : calls) {
            if (call.getVisibility() != View.VISIBLE) continue;
            assertTrue("a call button is cut off: it ends at " + call.getRight() + " in a row " + row.getWidth() + " wide",
                    call.getRight() <= row.getWidth());
        }
    }
}
