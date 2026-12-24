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
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowToast;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.direct.SeenChoices.Choice;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The eye in a chat's header while Choose Seen in each chat is on (#13). */
@RunWith(RobolectricTestRunner.class)
public class SeenChoiceButtonTest {
    /** Held here because ThreadSeen keeps a receipt's session weakly: an inline one could be
     * collected between the hold and the tap, and the tap then said "Couldn't mark as read". */
    private final ThreadSeenTest.Session session = new ThreadSeenTest.Session("a1");
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private LinearLayout row;
    private MarkReadButtonTest.FakeChatScreen fragment;
    private ThreadSeenTest.FakeChats chats;

    /** The chat laid out as in MarkReadButtonTest, signed in to the first account, with the switch on. */
    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        Settings.SEEN_PER_CHAT.save(true);
        HookStatus.clear();
        ThreadSeen.forgetMarks();
        ShadowToast.reset();
        chats = new ThreadSeenTest.FakeChats();

        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout actionBar = new FrameLayout(activity);
        row = new LinearLayout(activity);
        row.setId(View.generateViewId());
        ImageView call = new ImageView(activity);
        call.setPadding(9, 9, 9, 9);
        row.addView(call, new LinearLayout.LayoutParams(66, 66));
        actionBar.addView(row);
        FrameLayout chat = new FrameLayout(activity);
        column.addView(actionBar);
        column.addView(chat);
        activity.setContentView(column);
        fragment = new MarkReadButtonTest.FakeChatScreen(chat);

        Map<String, Integer> ids = new HashMap<>();
        ids.put(ChatPager.BUTTON_ROW, row.getId());
        MessagesLock.idsForTests = ids;
        Map<String, Drawable> icons = new HashMap<>();
        icons.put(MarkReadButton.ICONS[0], new ColorDrawable(Color.WHITE));
        icons.put(SeenChoiceButton.SENDS[0], new ColorDrawable(Color.GREEN));
        icons.put(SeenChoiceButton.HOLDS[0], new ColorDrawable(Color.RED));
        ChatPager.iconsForTests = icons;
        ChatLocks.reader = screen -> "t1";
        ChatAccounts.signInForTests("a1");
    }

    @After
    public void restore() {
        MarkReadButton.closed(fragment);
        MarkReadButton.resetForTests();
        ChatLocks.resetForTests();
        MessagesLock.idsForTests = null;
        ChatPager.iconsForTests = null;
        Settings.READ_WITHOUT_SEEN_RECEIPT.resetToDefault();
        Settings.MARK_READ_IN_CHAT.resetToDefault();
        Settings.SEEN_PER_CHAT.resetToDefault();
        Settings.GLASS_MENUS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ThreadSeen.forgetMarks();
        ShadowLooper.idleMainLooper();
        HookStatus.clear();
    }

    /** The chat comes to the front, the chat lock reading its id and account first. */
    private void open() {
        ChatLocks.opened(fragment);
        MarkReadButton.opened(fragment);
    }

    /** Instagram sends a receipt of [thread] on the first account, and the hold keeps it for the check mark. */
    private void held(String thread) {
        assertTrue(ThreadSeen.hold(new ThreadSeenTest.Receipt(thread, "m1"), session,
                () -> true, () -> false, () -> false, () -> true, chats, () -> 5_000L));
        ShadowLooper.idleMainLooper();
    }

    private ImageView eye() {
        return (ImageView) row.findViewWithTag(SeenChoiceButton.TAG);
    }

    private View checkMark() {
        return row.findViewWithTag(MarkReadButton.TAG);
    }

    private static int color(ImageView view) {
        return ((ColorDrawable) view.getDrawable()).getColor();
    }

    private static String toast() {
        ShadowLooper.idleMainLooper();
        return String.valueOf(ShadowToast.getTextOfLatestToast());
    }

    private static void assertNothingReported() {
        assertTrue(HookStatus.missing(FamilyNames.THREAD_SEEN).toString(),
                HookStatus.missing(FamilyNames.THREAD_SEEN).isEmpty());
    }

    @Test
    public void theEyeSitsAfterTheCheckMarkAndShowsWhatTheChatDoes() {
        open();
        assertEquals(3, row.getChildCount());
        assertEquals(MarkReadButton.TAG, row.getChildAt(0).getTag());
        ImageView eye = eye();
        assertEquals(1, row.indexOfChild(eye));
        assertEquals("laid out like the call buttons", 66, eye.getLayoutParams().width);
        assertEquals(View.VISIBLE, eye.getVisibility());
        assertEquals("the switch holds Seen", "Seen held in this chat", String.valueOf(eye.getContentDescription()));
        assertEquals(Color.RED, color(eye));

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        SeenChoiceButton.refresh();
        assertEquals("Seen goes out in this chat", String.valueOf(eye.getContentDescription()));
        assertEquals(Color.GREEN, color(eye));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        SeenChoiceButton.refresh();
        assertEquals("paused, the eye goes", View.GONE, eye.getVisibility());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SeenChoiceButton.refresh();
        assertEquals(View.VISIBLE, eye.getVisibility());
        assertNothingReported();
    }

    /**
     * Instagram's floating chat header has no row of call buttons (#1214). The eye goes in the frame it's drawn in,
     * left of the view Instagram sizes and moves to its three-dot button, the same size, even when the eye was
     * picked for the chat menu, which that header has none of ours for. Until Instagram shows a button the eye
     * stays invisible, so it never sits over the back button.
     */
    @Test
    public void theEyeGoesBesideTheFloatingHeadersButtons() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(activity);
        bar.setId(View.generateViewId());
        FrameLayout frame = new FrameLayout(activity);
        frame.addView(new ComposeView(activity), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 132));
        frame.addView(new View(activity), new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
        View more = new View(activity);
        frame.addView(more, new FrameLayout.LayoutParams(110, 110, Gravity.TOP | Gravity.LEFT));
        more.setTranslationX(950);
        more.setTranslationY(11);
        bar.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout chat = new FrameLayout(activity);
        column.addView(bar);
        column.addView(chat);
        activity.setContentView(column);
        fragment = new MarkReadButtonTest.FakeChatScreen(chat);
        Map<String, Integer> ids = new HashMap<>();
        ids.put(FloatingHeader.HEADER, bar.getId());
        MessagesLock.idsForTests = ids;
        Settings.CHAT_HEADER_MENU.save(HeaderMenu.SEEN);
        try {
            open();
            ImageView eye = (ImageView) frame.findViewWithTag(SeenChoiceButton.TAG);
            assertNotNull("the eye is in the floating header", eye);
            assertEquals(View.VISIBLE, eye.getVisibility());
            assertEquals("the size of Instagram's button", 110, eye.getLayoutParams().width);
            assertEquals("left of it", 950f - 110f, eye.getTranslationX(), 0f);
            assertEquals(11f, eye.getTranslationY(), 0f);
            String report = HookStatus.report().toString();
            assertTrue(report, report.contains(FloatingHeader.PLACED));

            more.getLayoutParams().width = 0;
            FloatingHeader.lay(frame);
            assertEquals("no button of Instagram's to line up with", View.INVISIBLE, eye.getVisibility());
            more.getLayoutParams().width = 110;
            more.setTranslationX(900);
            FloatingHeader.lay(frame);
            assertEquals(View.VISIBLE, eye.getVisibility());
            assertEquals("it follows the button", 900f - 110f, eye.getTranslationX(), 0f);
        } finally {
            Settings.CHAT_HEADER_MENU.resetToDefault();
        }
    }

    /** Stands in for the ComposeView Instagram draws its floating chat header in, by the end of its name. */
    static final class ComposeView extends View {
        ComposeView(android.content.Context context) {
            super(context);
        }
    }

    @Test
    public void withItsSwitchOffThereIsNoEye() {
        Settings.SEEN_PER_CHAT.save(false);
        open();
        ShadowLooper.idleMainLooper(60, TimeUnit.SECONDS);
        assertNull(eye());
        assertNotNull("the check mark is its own switch's", checkMark());
        assertEquals(2, row.getChildCount());
    }

    @Test
    public void aChatWhoseAccountIsntKnownShowsNoEye() {
        ChatAccounts.reader = screen -> null;
        open();
        ImageView eye = eye();
        assertNotNull(eye);
        assertEquals("a choice would belong to no chat", View.GONE, eye.getVisibility());
    }

    @Test
    public void aTapOpensTheChatsThreeChoicesWithItsOwnChecked() {
        open();
        ImageView eye = eye();
        assertTrue(eye.performClick());
        PopupMenu popup = SeenChoiceButton.shownForTests();
        assertNotNull(popup);
        Menu menu = popup.getMenu();
        assertEquals(3, menu.size());
        assertEquals("Use the HushGram setting", String.valueOf(menu.getItem(0).getTitle()));
        assertEquals("Always hold Seen in this chat", String.valueOf(menu.getItem(1).getTitle()));
        assertEquals("Always send Seen in this chat", String.valueOf(menu.getItem(2).getTitle()));
        assertTrue(menu.getItem(0).isChecked());
        assertFalse(menu.getItem(1).isChecked());
        assertFalse(menu.getItem(2).isChecked());
        popup.dismiss();

        assertTrue(ThreadSeen.choose("a1", "t1", Choice.SEND));
        assertTrue(eye.performClick());
        menu = SeenChoiceButton.shownForTests().getMenu();
        assertFalse(menu.getItem(0).isChecked());
        assertTrue(menu.getItem(2).isChecked());
        assertNothingReported();
    }

    /** #924: a held Seen puts Mark as read first in the eye's menu, and it goes once with the chat's choice kept. */
    @Test
    public void markAsReadComesFirstAndLeavesTheChatsChoice() {
        open();
        held("t1");
        assertTrue(eye().performClick());
        Menu menu = SeenChoiceButton.shownForTests().getMenu();
        assertEquals(4, menu.size());
        assertEquals("Mark as read", String.valueOf(menu.getItem(0).getTitle()));
        assertFalse("a one-time action, never checked like a choice", menu.getItem(0).isChecked());
        assertEquals("Always send Seen in this chat", String.valueOf(menu.getItem(3).getTitle()));
        assertTrue("the chat's own choice is still the checked one", menu.getItem(1).isChecked());

        assertTrue(menu.performIdentifierAction(menu.getItem(0).getItemId(), 0));
        assertEquals("Marked as read", toast());
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));
        assertEquals("the chat still follows the setting", Choice.SWITCH, ThreadSeen.choiceOf("a1", "t1"));
        assertTrue("so its next Seen is held again", ThreadSeen.holdsHere("a1", "t1"));

        assertTrue(eye().performClick());
        assertEquals("nothing held, only the choices", 3, SeenChoiceButton.shownForTests().getMenu().size());
        assertNothingReported();
    }

    /** #924: with the check mark's switch off, a held Seen is still kept for the eye's Mark as read. */
    @Test
    public void withTheCheckMarkOffTheEyesMenuStillMarksRead() {
        Settings.MARK_READ_IN_CHAT.save(false);
        open();
        assertTrue(ThreadSeen.hold(new ThreadSeenTest.Receipt("t1", "m1"), session,
                () -> true, () -> false, () -> false, chats, () -> 5_000L));
        ShadowLooper.idleMainLooper();
        assertNull("no check mark of its own", checkMark());

        assertTrue(eye().performClick());
        Menu menu = SeenChoiceButton.shownForTests().getMenu();
        assertEquals("Mark as read", String.valueOf(menu.getItem(0).getTitle()));
        assertTrue(menu.performIdentifierAction(menu.getItem(0).getItemId(), 0));
        assertEquals("Marked as read", toast());
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", "t1"));
        assertNothingReported();
    }

    /** With Glass menus on (#966) the eye's menu opens as glass: a line still picks, and leaving the chat closes it. */
    @Test
    public void withGlassMenusTheEyesMenuOpensAsGlass() {
        Settings.GLASS_MENUS.save(true);
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        open();
        assertTrue(eye().performClick());
        Dialog glass = ShadowDialog.getLatestDialog();
        assertNotNull("shown as glass", glass);
        assertTrue(glass.isShowing());
        assertNull("the plain menu never opened", ShadowPopupMenu.getLatestPopupMenu());
        View hold = line(glass.getWindow().getDecorView(), "Always hold Seen in this chat");
        assertNotNull(hold);
        assertTrue(hold.performClick());
        assertEquals("Seen held in this chat", toast());
        assertEquals(Choice.HOLD, ThreadSeen.choiceOf("a1", "t1"));
        assertFalse("a tap closes it", glass.isShowing());
        assertNull("and lets go of the menu", SeenChoiceButton.shownForTests());

        assertTrue(eye().performClick());
        Dialog again = ShadowDialog.getLatestDialog();
        assertTrue(again.isShowing());
        MarkReadButton.closed(fragment);
        ShadowLooper.idleMainLooper();
        assertFalse("leaving the chat closes it", again.isShowing());
        assertNothingReported();
    }

    /** The line in [root] whose menu item is titled [title], or null. */
    private static View line(View root, String title) {
        if (root.getTag() instanceof MenuItem && title.equals(String.valueOf(((MenuItem) root.getTag()).getTitle()))) {
            return root;
        }
        if (!(root instanceof ViewGroup)) return null;
        for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            View found = line(((ViewGroup) root).getChildAt(i), title);
            if (found != null) return found;
        }
        return null;
    }

    @Test
    public void pickingAChoiceChangesTheEyeAndSaysSo() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        open();
        ImageView eye = eye();
        assertEquals(Color.GREEN, color(eye));

        assertTrue(eye.performClick());
        assertTrue(SeenChoiceButton.shownForTests().getMenu().performIdentifierAction(1, 0));
        assertEquals("Seen held in this chat", toast());
        assertEquals(Choice.HOLD, ThreadSeen.choiceOf("a1", "t1"));
        assertEquals(Color.RED, color(eye));
        assertEquals("Seen held in this chat", String.valueOf(eye.getContentDescription()));

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        SeenChoiceButton.pick("a1", "t1", Choice.SEND);
        assertEquals("Seen goes out in this chat", toast());
        assertEquals("the chat's own choice beats the switch", Color.GREEN, color(eye));

        SeenChoiceButton.pick("a1", "t1", Choice.SWITCH);
        assertEquals("This chat uses the setting", toast());
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", "t1"));
        assertEquals(Color.RED, color(eye));
        assertTrue("choosing sends nothing by itself", chats.sent.isEmpty());
        assertNothingReported();
    }

    @Test
    public void choosingSendHidesAHeldChatsCheckMark() {
        open();
        held("t1");
        View check = checkMark();
        assertEquals(View.VISIBLE, check.getVisibility());

        SeenChoiceButton.pick("a1", "t1", Choice.SEND);
        assertEquals(View.GONE, check.getVisibility());
        assertTrue("the held receipt doesn't go out", chats.sent.isEmpty());
        SeenChoiceButton.pick("a1", "t1", Choice.SWITCH);
        assertEquals(View.VISIBLE, check.getVisibility());
    }

    @Test
    public void aChoiceForNoChatIsntSaved() {
        SeenChoiceButton.pick(null, "t1", Choice.HOLD);
        assertEquals("Couldn't save the choice", toast());
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", "t1"));

        open();
        ImageView eye = eye();
        ChatLocks.resetForTests();
        assertTrue(eye.performClick());
        assertNull("no menu for a chat that's gone", SeenChoiceButton.shownForTests());
        assertEquals("Couldn't save the choice", toast());
    }

    @Test
    public void leavingTheChatTakesTheEyeAndItsMenuOut() {
        open();
        assertTrue(eye().performClick());
        assertNotNull(SeenChoiceButton.shownForTests());
        MarkReadButton.closed(fragment);
        assertNull(eye());
        assertNull(SeenChoiceButton.shownForTests());
        ShadowLooper.idleMainLooper(60, TimeUnit.SECONDS);
        assertNull("it doesn't come back once the chat is gone", eye());
    }

    @Test
    public void anEyeTakenOutOfTheRowComesBackAfterTheCheckMark() {
        open();
        ShadowLooper.idleMainLooper(60, TimeUnit.SECONDS);
        row.removeAllViews();
        ShadowLooper.idleMainLooper();
        assertNotNull("the eye didn't come back", eye());
        assertEquals(0, row.indexOfChild(checkMark()));
        assertEquals(1, row.indexOfChild(eye()));
        assertEquals(2, row.getChildCount());
    }
}
