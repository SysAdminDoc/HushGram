/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.ConfigurationBackup;
import app.hushgram.extension.instagram.settings.NavigationTarget;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.PatchFamilyForTests;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The shortcut chat's row in a chat's long press menu (discussion #988): when it shows, what it reads, and what its
 * tap keeps. Only the chat's id and its account's id are kept, per account, out of every export.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ShortcutChatTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String ME = MessagesLockTest.ME;
    private static final String OTHER = "5678";
    private static final String ALICE = "340282366841710300949128";
    private static final String BOB = "340282366841710300949999";

    /** Instagram's menu actions, cut down: Details and Edit pin, built and never offered, among rows it offers. */
    enum Menu { MUTE, DETAILS, EDIT_PIN, DELETE }

    /** A build whose menu has no Edit pin row. */
    enum Bare { MUTE, DETAILS, DELETE }

    /** Instagram's key for a chat: the id is all the extension reads from it. */
    private static final class Key {
        final String id;

        Key(String id) {
            this.id = id;
        }
    }

    @Before
    public void prepare() {
        PauseForTests.resume();
        BaseSettings.PAUSED.save(false);
        PatchFamilyForTests.carry(PatchFamily.REELS_TAB, PatchFamily.MESSAGES_LOCK);
        MessagesLock.resetForTests();
        ChatAccounts.signInForTests(ME);
        HiddenChats.redrawer = (holder, summaries) -> { };
        HiddenChatsMenu.resetForTests();
        HiddenChatsMenu.reader = key -> ((Key) key).id;
        ShortcutChat.resetForTests();
        HookStatus.clear();
    }

    @After
    public void restore() throws Exception {
        ShortcutChat.resetForTests();
        HiddenChatsMenu.resetForTests();
        MessagesLock.resetForTests();
        ChatAccounts.resetForTests();
        PatchFamilyForTests.reset();
        PauseForTests.resume();
        Settings.SHORTCUT_CHAT_TAB_TARGET.resetToDefault();
        Settings.DOUBLE_TAP_HIDDEN_CHATS.resetToDefault();
        HookStatus.clear();
        Utils.awaitBackgroundTasksForTests();
    }

    /** The menu Instagram builds for a chat, with the rows HushGram adds. */
    private static List<Object> built() {
        List<Object> rows = new ArrayList<>(Arrays.asList(Menu.MUTE));
        HiddenChatsMenu.offer(rows, Menu.class);
        return rows;
    }

    /** The labels the menu shows for [rows] once it opens over [id]'s chat. */
    private static String[] labels(List<Object> rows, String id) {
        HiddenChatsMenu.shown(new Key(id), "Alice");
        String[] labels = new String[rows.size()];
        Arrays.fill(labels, "Instagram's");
        HiddenChatsMenu.label(rows, labels);
        return labels;
    }

    private static boolean tap(String id) {
        return HiddenChatsMenu.tap(Menu.EDIT_PIN, new Key(id));
    }

    private static String toast() {
        shadowOf(Looper.getMainLooper()).idle();
        return String.valueOf(ShadowToast.getTextOfLatestToast());
    }

    private static String stored() {
        Context context = Utils.getContext();
        return String.valueOf(context.getSharedPreferences(ShortcutChat.FILE, Context.MODE_PRIVATE).getAll());
    }

    @Test
    public void theMenuGetsTheRowOnceAfterItsOwn() {
        List<Object> rows = built();
        assertEquals(Arrays.asList(Menu.MUTE, Menu.EDIT_PIN), rows);
        HiddenChatsMenu.offer(rows, Menu.class);
        assertEquals("once", Arrays.asList(Menu.MUTE, Menu.EDIT_PIN), rows);
    }

    @Test
    public void hideChatKeepsItsPlaceBeforeTheRow() {
        Settings.DOUBLE_TAP_HIDDEN_CHATS.save(true);
        assertEquals(Arrays.asList(Menu.MUTE, Menu.DETAILS, Menu.EDIT_PIN), built());
    }

    /** Instagram adds rows after its builder, and the row moves past them once the menu is handed its rows (#988). */
    @Test
    public void theRowSitsLastOnceInstagramsLaterRowsAreIn() {
        Settings.DOUBLE_TAP_HIDDEN_CHATS.save(true);
        List<Object> rows = built();
        rows.add(Menu.DELETE);
        ShortcutChat.moveLast(rows);
        assertEquals(Arrays.asList(Menu.MUTE, Menu.DETAILS, Menu.DELETE, Menu.EDIT_PIN), rows);
        ShortcutChat.moveLast(rows);
        assertEquals("once", Arrays.asList(Menu.MUTE, Menu.DETAILS, Menu.DELETE, Menu.EDIT_PIN), rows);
        assertTrue(String.join("\n", HookStatus.report()), HookStatus.report().stream().noneMatch(line -> line.contains("threw")));
    }

    @Test
    public void moveLastLeavesOtherMenusAsTheyAre() {
        List<Object> bare = new ArrayList<>(Arrays.asList(Menu.EDIT_PIN, Menu.MUTE));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ShortcutChat.moveLast(bare);
        assertEquals("paused", Arrays.asList(Menu.EDIT_PIN, Menu.MUTE), bare);
        PauseForTests.resume();

        List<Object> twice = new ArrayList<>(Arrays.asList(Menu.EDIT_PIN, Menu.MUTE, Menu.EDIT_PIN, Menu.DELETE));
        ShortcutChat.moveLast(twice);
        assertEquals("Instagram's own Edit pin too", Arrays.asList(Menu.EDIT_PIN, Menu.MUTE, Menu.EDIT_PIN, Menu.DELETE), twice);

        List<Object> without = new ArrayList<>(Arrays.asList(Menu.MUTE, Menu.DELETE));
        ShortcutChat.moveLast(without);
        assertEquals(Arrays.asList(Menu.MUTE, Menu.DELETE), without);
        ShortcutChat.moveLast(null);
    }

    @Test
    public void pausedOrWithoutTheTabBarPageOrAnAccountTheMenuIsInstagrams() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", Arrays.asList(Menu.MUTE), built());
        PauseForTests.resume();

        PatchFamilyForTests.carry(PatchFamily.MESSAGES_LOCK, PatchFamily.FOLLOWING_FEED);
        assertEquals("no Tab bar page to pick the tab on", Arrays.asList(Menu.MUTE), built());
        PatchFamilyForTests.carry(PatchFamily.GLASS_TAB_BAR, PatchFamily.MESSAGES_LOCK);
        assertEquals(Arrays.asList(Menu.MUTE, Menu.EDIT_PIN), built());

        ChatAccounts.resetForTests();
        assertEquals("no account to keep it for", Arrays.asList(Menu.MUTE), built());
    }

    @Test
    public void aMenuWithoutTheRowIsLeftAsItIs() {
        List<Object> rows = new ArrayList<>(Arrays.asList(Bare.MUTE));
        HiddenChatsMenu.offer(rows, Bare.class);
        assertEquals(Arrays.asList(Bare.MUTE), rows);
        assertFalse(HiddenChatsMenu.tap(Bare.MUTE, new Key(ALICE)));
        assertFalse(ShortcutChat.isSet());
    }

    @Test
    public void theRowReadsSetOrRemoveForTheChatWhoseMenuIsOpen() {
        List<Object> rows = built();
        assertArrayEquals(new String[] {"Instagram's", "Shortcut"}, labels(rows, ALICE));
        assertTrue(tap(ALICE));
        assertArrayEquals(new String[] {"Instagram's", "✓ Shortcut"}, labels(rows, ALICE));
        assertArrayEquals("another chat", new String[] {"Instagram's", "Shortcut"}, labels(rows, BOB));
    }

    /** Set, then another chat in its place, then the same one again clears it. One chat at a time. */
    @Test
    public void aTapSetsReplacesAndClears() {
        assertFalse(ShortcutChat.isSet());
        assertTrue(tap(ALICE));
        assertEquals("Shortcut chat set", toast());
        assertTrue(ShortcutChat.isSet());
        assertEquals(ALICE, ShortcutChat.chosen(ME));

        assertTrue(tap(BOB));
        assertEquals("Shortcut chat set", toast());
        assertEquals("replaced", BOB, ShortcutChat.chosen(ME));

        assertTrue(tap(BOB));
        assertEquals("Shortcut chat removed", toast());
        assertFalse(ShortcutChat.isSet());
        assertEquals("nothing kept", "{}", stored());

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("shortcut chat set 2"));
        assertTrue(report, report.contains("shortcut chat cleared 1"));
    }

    /** The chat's id and its account's id, and nothing more: no name, no username, no message. */
    @Test
    public void onlyTheIdsAreKept() throws Exception {
        HiddenChatsMenu.shown(new Key(ALICE), "Alice Example");
        assertTrue(tap(ALICE));
        Utils.awaitBackgroundTasksForTests();
        String kept = stored();
        assertTrue(kept, kept.contains(ALICE));
        assertTrue(kept, kept.contains(ME));
        assertFalse(kept, kept.contains("Alice Example"));
        assertEquals(kept, 2, Utils.getContext().getSharedPreferences(ShortcutChat.FILE, Context.MODE_PRIVATE)
                .getAll().size());
    }

    /** With another account in front it's as if none were set, and the first account still has it. */
    @Test
    public void anotherAccountInFrontDoesNotSeeIt() {
        assertTrue(tap(ALICE));
        ChatAccounts.signInForTests(OTHER);
        assertFalse(ShortcutChat.isSet());
        assertNull(ShortcutChat.chosen(OTHER));
        assertArrayEquals(new String[] {"Instagram's", "Shortcut"}, labels(built(), ALICE));
        ChatAccounts.signInForTests(ME);
        assertTrue(ShortcutChat.isSet());
        assertEquals(ALICE, ShortcutChat.chosen(ME));
    }

    @Test
    public void otherRowsAreInstagrams() {
        assertFalse(HiddenChatsMenu.tap(Menu.MUTE, new Key(ALICE)));
        assertFalse(HiddenChatsMenu.tap(Menu.DELETE, new Key(ALICE)));
        assertFalse(ShortcutChat.isSet());
    }

    @Test
    public void aChatWithNoIdIsNotSaved() {
        assertTrue(tap(" "));
        assertEquals("Couldn't save the chat.", toast());
        assertFalse(ShortcutChat.isSet());
        assertEquals("{}", stored());
    }

    /** Should Instagram offer Edit pin itself, the menu holds it twice, and from then on the row is Instagram's. */
    @Test
    public void aRowInstagramOffersTooIsLeftToInstagram() {
        List<Object> rows = built();
        rows.add(Menu.EDIT_PIN);
        String[] labels = labels(rows, ALICE);
        assertArrayEquals(new String[] {"Instagram's", "Instagram's", "Instagram's"}, labels);
        assertFalse("Instagram's own Edit pin runs", tap(ALICE));
        assertFalse(ShortcutChat.isSet());
        assertEquals("not offered again", Arrays.asList(Menu.MUTE), built());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("shortcut chat row left to Instagram 1"));
    }

    /** Export carries the tab, never the chat or its account. */
    @Test
    public void exportLeavesTheChatOut() throws Exception {
        assertTrue(tap(ALICE));
        Settings.SHORTCUT_CHAT_TAB_TARGET.save(NavigationTarget.PROFILE);
        String exported = new String(ConfigurationBackup.export(), StandardCharsets.UTF_8);
        assertTrue(exported, exported.contains(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
        assertFalse(exported, exported.contains(ALICE));
        assertFalse(exported, exported.contains(ShortcutChat.FILE + "\""));
        assertFalse(exported, exported.contains("\"" + ShortcutChat.THREAD + "\""));
        assertFalse(exported, exported.contains("\"" + ShortcutChat.OWNER + "\""));
    }

    /** Importing a backup, this phone's own or another's, leaves the chat that's set as it is. */
    @Test
    public void importKeepsTheChat() throws Exception {
        byte[] before = ConfigurationBackup.export();
        assertTrue(tap(ALICE));
        Settings.SHORTCUT_CHAT_TAB_TARGET.save(NavigationTarget.PROFILE);
        ConfigurationBackup.restore(before);
        Utils.awaitBackgroundTasksForTests();
        assertEquals("the tab came back from the file", NavigationTarget.OFF, Settings.SHORTCUT_CHAT_TAB_TARGET.savedValue());
        assertEquals(ALICE, ShortcutChat.chosen(ME));
        ConfigurationBackup.restore(ConfigurationBackup.export());
        Utils.awaitBackgroundTasksForTests();
        assertEquals(ALICE, ShortcutChat.chosen(ME));
    }
}
