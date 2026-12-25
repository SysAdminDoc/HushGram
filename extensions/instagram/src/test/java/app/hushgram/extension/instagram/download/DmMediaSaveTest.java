/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * These tests started as jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import app.hushgram.extension.instagram.direct.KeepInChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Save chat photos and videos: its switch, plain photos and videos only, and never view once or replayable media. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class DmMediaSaveTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private final Object message = new Object();
    private final Object visual = new Object();
    private final FakeNative reads = new FakeNative();

    @Before public void enable() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 30;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.SAVE_DM_MEDIA.save(true);
        HookStatus.clear();
    }

    @After public void restore() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        Settings.KEEP_IN_CHAT.resetToDefault();
        Settings.DOWNLOAD_VOICE_MESSAGES.resetToDefault();
        Settings.CHAT_PHOTO_SAVE_TREE.resetToDefault();
        Settings.CHAT_VIDEO_SAVE_TREE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Like every HushGram switch, it starts off: a plain chat photo gets no Save until it's turned on. */
    @Test public void startsOff() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        assertEquals(Boolean.FALSE, Settings.SAVE_DM_MEDIA.defaultValue);
        assertFalse(Settings.SAVE_DM_MEDIA.get());
        reads.plainMedia = true;
        assertFalse(DmMediaSave.offer(false, message, reads));
    }

    /**
     * A photo or video sent to be viewed once or replayed never gets HushGram's Save, under any
     * combination of the switches: in each of those view modes, kept in the chat by Keep in chat or
     * not, read off a copy Keep in chat doesn't remember, and with a plain photo in the same message.
     */
    @Test public void viewOnceAndReplayableMediaNeverGetSave() {
        List<String> offered = new ArrayList<>();
        for (List<String> on : everySwitchCombination()) {
            for (String mode : EPHEMERAL) {
                for (boolean plainToo : new boolean[] {false, true}) {
                    Object media = new Object();
                    // Keep in chat sees the media as it's read, and remembers it while it's on.
                    KeepInChat.viewMode(mode, media);
                    for (Object seen : new Object[] {media, new Object()}) {
                        reads.plainMedia = plainToo;
                        reads.visual = seen;
                        if (menuOffers(false)) {
                            offered.add(mode + (seen == media ? "" : " copy") + (plainToo ? " with a plain photo" : "") + " " + on);
                        }
                    }
                }
            }
        }
        assertEquals(Collections.emptyList(), offered);
    }

    /**
     * Instagram's own Save asks for a "permanent" view mode, which Keep in chat writes over a view
     * once or replayable photo's in memory. The menu hook takes that Save back off such a photo,
     * under any combination of the switches.
     */
    @Test public void instagramsSaveStaysOffWhatKeepInChatKept() {
        List<String> offered = new ArrayList<>();
        for (List<String> on : everySwitchCombination()) {
            if (!Settings.KEEP_IN_CHAT.get()) continue;
            for (String mode : EPHEMERAL) {
                Object media = new Object();
                assertEquals("permanent", KeepInChat.viewMode(mode, media));
                reads.visual = media;
                if (menuOffers(true)) offered.add(mode + " " + on);
            }
        }
        assertEquals(Collections.emptyList(), offered);
    }

    /** A plain photo or video gets Save from the switch, and Instagram's own yes still stands. */
    @Test public void plainPhotosAndVideosStillGetSave() {
        reads.plainMedia = true;
        assertTrue(menuOffers(false));
        reads.plainMedia = false;
        reads.visual = visual;
        assertTrue("Instagram's own yes for media Keep in chat never touched", menuOffers(true));
        assertFalse(menuOffers(false));
    }

    private static final String[] EPHEMERAL = {"once", "replayable"};

    /** Whether the long-press menu ends up with Save, given Instagram's own answer for the message. */
    private boolean menuOffers(boolean instagramSays) {
        return DirectSaveMenu.offer(instagramSays, message, m -> KeepInChat.keptMedia(reads.visual),
                m -> VoiceMessage.offer(false, m, NO_VOICE), m -> DmMediaSave.offer(false, m, reads));
    }

    private static final VoiceMessage.Native NO_VOICE = new VoiceMessage.Native() {
        @Override public String audio(Object message) { return null; }
        @Override public String viewMode(Object message) { return null; }
    };

    /** Every switch that bears on a chat message's Save: the patch's own, Keep in chat and Download voice messages. */
    private static List<BooleanSetting> chatSaveSwitches() {
        List<BooleanSetting> switches = new ArrayList<>(PatchFamily.DM_MEDIA.switches);
        switches.add(Settings.KEEP_IN_CHAT);
        switches.add(Settings.DOWNLOAD_VOICE_MESSAGES);
        return switches;
    }

    /** Each combination of {@link #chatSaveSwitches}, as the keys it turns on; the switches are set as each one is read. */
    private static Iterable<List<String>> everySwitchCombination() {
        List<BooleanSetting> switches = chatSaveSwitches();
        List<List<String>> combinations = new ArrayList<>();
        for (int combination = 0; combination < 1 << switches.size(); combination++) {
            List<String> on = new ArrayList<>();
            for (int i = 0; i < switches.size(); i++) if ((combination & 1 << i) != 0) on.add(switches.get(i).key);
            combinations.add(on);
        }
        return () -> new java.util.Iterator<List<String>>() {
            private int next;

            @Override public boolean hasNext() { return next < combinations.size(); }

            @Override public List<String> next() {
                List<String> on = combinations.get(next++);
                for (BooleanSetting setting : switches) setting.save(on.contains(setting.key));
                return on;
            }
        };
    }

    @Test public void instagramsYesStandsWithoutReadingMessage() {
        Settings.SAVE_DM_MEDIA.save(false);
        assertTrue(DmMediaSave.offer(true, message, reads));
        assertTrue(DmMediaSave.offer(1, message));
        assertEquals(0, reads.calls);
    }

    @Test public void offPausedOrUnreadyKeepsInstagramsNo() {
        Settings.SAVE_DM_MEDIA.save(false);
        assertFalse(DmMediaSave.offer(false, message, reads));

        Settings.SAVE_DM_MEDIA.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(DmMediaSave.offer(false, message, reads));

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse(DmMediaSave.offer(false, message, reads)));
        assertEquals(0, reads.calls);
    }

    @Test public void plainChatPhotoOrVideoGetsSave() {
        reads.plainMedia = true;
        assertTrue(DmMediaSave.offer(false, message, reads));
        assertTrue(DmMediaSave.offer(false, message, reads));
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 2, 0 found, 0 missing. Counted: Save offered 2"), HookStatus.report());
    }

    /** Visual media keeps Instagram's answer whatever view mode it holds, a real "permanent" included. */
    @Test public void visualMediaNeverGetsSaveFromHere() {
        reads.visual = visual;
        assertFalse(DmMediaSave.offer(false, message, reads));
        reads.plainMedia = true;
        assertFalse("a plain photo beside visual media", DmMediaSave.offer(false, message, reads));
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 1, 0 found, 0 missing. Counted: " + DmMediaSave.SKIPPED_VISUAL + " 1"),
                HookStatus.report());
    }

    @Test public void nonMediaMessageKeepsInstagramsNoUncounted() {
        reads.plainMedia = false;
        reads.visual = null;
        assertFalse(DmMediaSave.offer(false, message, reads));
        assertFalse(DmMediaSave.offer(false, null, reads));
        assertTrue(HookStatus.report().isEmpty());
    }

    @Test public void throwingReadFailsClosed() {
        reads.broken = true;
        assertFalse(DmMediaSave.offer(false, message, reads));
        assertTrue(String.valueOf(HookStatus.report()), HookStatus.report().get(0).contains("chat media menu"));
    }

    /**
     * #1264: a tap on Save for a plain chat photo or video is HushGram's when a folder was picked for
     * that kind, so it goes there and Instagram's saver never sees it. Unpicked, it stays Instagram's.
     */
    @Test public void aPickedChatFolderTakesThePlainPhotoOrVideoTapped() {
        List<String> saved = new ArrayList<>();
        DmMediaSave.Save save = (context, media, video, details) -> {
            assertSame(reads.media, media);
            assertTrue("a chat save forgot it's from a chat", details.chat);
            assertFalse(details.comment);
            saved.add(video ? "video" : "photo");
            return true;
        };
        reads.plainMedia = true;
        assertFalse("nothing was picked", DmMediaSave.save(null, message, reads, save));
        Settings.CHAT_VIDEO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3AMovies");
        assertFalse("a photo went to the chat videos folder", DmMediaSave.save(null, message, reads, save));
        reads.video = true;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        Settings.CHAT_PHOTO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3APictures");
        reads.video = false;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        assertEquals(Arrays.asList("video", "photo"), saved);
        assertTrue(String.valueOf(HookStatus.report()),
                HookStatus.report().get(0).endsWith("Counted: " + DmMediaSave.TAKEN + " 2"));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, a picked folder still took the save", DmMediaSave.save(null, message, reads, save));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals(2, saved.size());
    }

    /** Visual media, a message without media, a read that throws and a failed save never reach Instagram's saver wrongly. */
    @Test public void onlyPlainChatMediaIsTakenAndAFailedSaveIsStillTaken() {
        Settings.CHAT_PHOTO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3APictures");
        DmMediaSave.Save failing = (context, media, video, details) -> false;
        DmMediaSave.Save never = (context, media, video, details) -> {
            throw new AssertionError("saved " + media);
        };
        assertFalse(DmMediaSave.save(null, null, reads, never));
        assertFalse("a message without media", DmMediaSave.save(null, message, reads, never));
        reads.plainMedia = true;
        reads.visual = visual;
        assertFalse("visual media went to the chat folder", DmMediaSave.save(null, message, reads, never));
        reads.visual = null;
        reads.media = null;
        assertFalse("no media to save", DmMediaSave.save(null, message, reads, never));
        reads.media = new Object();
        assertTrue("a save that failed went on to Instagram's saver too", DmMediaSave.save(null, message, reads, failing));
        reads.broken = true;
        assertFalse(DmMediaSave.save(null, message, reads, never));
        assertTrue(String.valueOf(HookStatus.report()), String.valueOf(HookStatus.report()).contains("chat media save check"));
    }

    @Test public void unpatchedStubsReturnNothing() {
        assertFalse(DmMediaSave.offer(0, message));
        assertFalse(DmMediaSave.hasPlainMedia(message));
        assertNull(DmMediaSave.visualMedia(message));
        assertNull(DmMediaSave.plainMedia(message));
        assertFalse("an unpatched build took a chat save", DmMediaSave.save(null, message));
        assertTrue(HookStatus.report().isEmpty());
    }

    private static final class FakeNative implements DmMediaSave.Native {
        boolean plainMedia;
        Object visual;
        Object media = new Object();
        boolean video;
        boolean broken;
        int calls;

        @Override public boolean hasPlainMedia(Object message) {
            calls++;
            if (broken) throw new ClassCastException("not a message");
            return plainMedia;
        }

        @Override public Object visualMedia(Object message) {
            calls++;
            return visual;
        }

        @Override public Object plainMedia(Object message) {
            calls++;
            return media;
        }

        @Override public boolean isVideo(Object media) {
            return video;
        }
    }
}
