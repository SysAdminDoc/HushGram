/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.preference.Preference;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumSet;

import app.hushgram.extension.instagram.direct.ChatBackground;
import app.hushgram.extension.instagram.direct.ChatBackgroundTest;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Chat background (#949): its switch and rows sit together under Messages, wait for the
 * switch, pick a picture or GIF for every chat or for the chat opened last and keep it as it came, and a list
 * takes one off at once. A settings file leaves the pictures out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class ChatBackgroundSettingsTest {
    private static final Uri DOCUMENT = Uri.parse("content://test-documents/sky.png");
    private static final Uri CLIP = Uri.parse("content://test-documents/waves.mp4");
    private static final String ME = ChatBackgroundTest.ME;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        reset();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        for (File copy : new File[]{every(), own()}) {
            if (copy.exists()) assertTrue(copy.delete());
        }
    }

    private static void reset() {
        Settings.CHAT_BACKGROUND.resetToDefault();
        Settings.CHAT_BACKGROUND_PICTURE.resetToDefault();
        Settings.CHAT_BACKGROUND_CHATS.resetToDefault();
        ChatBackgroundTest.closeChatsForTests();
    }

    private static File every() {
        return ChatBackground.everyChatFile(RuntimeEnvironment.getApplication());
    }

    private static File own() {
        return ChatBackground.chatFile(RuntimeEnvironment.getApplication(), ME, "340");
    }

    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private void open() throws Exception {
        open(EnumSet.of(PatchFamily.GLASS_CHAT, PatchFamily.MESSAGES_LOCK));
    }

    private Preference find(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    @Test public void theRowsSitTogetherUnderMessagesAndWaitForTheSwitch() throws Exception {
        open();
        SwitchPreference on = (SwitchPreference) find(Settings.CHAT_BACKGROUND.key);
        Preference every = find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY);
        Preference here = find(HushgramPreferenceFragment.CHAT_BACKGROUND_HERE_KEY);
        Preference remove = find(HushgramPreferenceFragment.REMOVE_CHAT_BACKGROUND_KEY);
        assertNotNull(on);
        assertFalse("off to start", on.isChecked());
        assertEquals("Chat background", on.getTitle().toString());
        PreferenceGroup section = on.getParent();
        assertEquals("Messages", section.getTitle().toString());
        assertEquals(indexIn(section, on) + 1, indexIn(section, every));
        assertEquals(indexIn(section, every) + 1, indexIn(section, here));
        assertEquals(indexIn(section, here) + 1, indexIn(section, remove));

        assertFalse("waits for the switch", every.isEnabled());
        assertFalse(here.isEnabled());
        assertFalse(remove.isEnabled());
        assertEquals("Turn on Chat background to use this choice.", every.getSummary().toString());
        assertTrue(on.getSummary().toString(), on.getSummary().toString().startsWith(
                "Shows a picture, GIF or short video of your own behind a chat's messages. A video plays muted."));
        on.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(every.isEnabled());
        assertEquals("Pick a picture, GIF or short video from your phone to show behind the messages in every chat.",
                every.getSummary().toString());
        assertFalse("no chat opened yet", here.isEnabled());
        assertEquals("Open a chat in Instagram, then come back here to give it a picture of its own.",
                here.getSummary().toString());
        assertFalse("nothing to remove yet", remove.isEnabled());
        assertFalse("a settings file leaves the pictures out", Settings.CHAT_BACKGROUND_PICTURE.includeWithImportExport);
        assertFalse(Settings.CHAT_BACKGROUND_CHATS.includeWithImportExport);
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.CHAT_BACKGROUND_PICTURE.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.CHAT_BACKGROUND_CHATS.key));
    }

    @Test public void withoutLockMessagesOnlyEveryChatIsOffered() throws Exception {
        open(EnumSet.of(PatchFamily.GLASS_CHAT));
        assertNotNull(find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY));
        assertNull("no chat ids to keep a picture by", find(HushgramPreferenceFragment.CHAT_BACKGROUND_HERE_KEY));
        assertNotNull(find(HushgramPreferenceFragment.REMOVE_CHAT_BACKGROUND_KEY));
    }

    @Test public void aPictureForEveryChatIsKeptAsItCameAndTheListTakesItOff() throws Exception {
        Settings.CHAT_BACKGROUND.save(true);
        open();
        Preference every = find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY);
        Preference remove = find(HushgramPreferenceFragment.REMOVE_CHAT_BACKGROUND_KEY);
        byte[] bytes = png();
        ShadowActivity.IntentForResult asked = pick(every, bytes);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.intent.getAction());
        assertEquals("*/*", asked.intent.getType());
        assertArrayEquals("pictures, GIFs and videos", new String[]{"image/*", "video/*"},
                asked.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
        assertEquals("Chat background set.", ShadowToast.getTextOfLatestToast());
        String name = Settings.CHAT_BACKGROUND_PICTURE.savedValue();
        assertFalse(name.isEmpty());
        assertArrayEquals("kept as it came", bytes, Files.readAllBytes(every().toPath()));
        assertEquals(name + " shows behind the messages in every chat. Tap to pick another.", bare(every.getSummary()));
        assertTrue(remove.isEnabled());

        remove.getOnPreferenceClickListener().onPreferenceClick(remove);
        AlertDialog list = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(list);
        assertEquals("Every chat", Shadows.shadowOf(list).getItems()[0].toString());
        Shadows.shadowOf(list).clickOnItem(0);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.CHAT_BACKGROUND_PICTURE.savedValue());
        assertFalse("the copy is gone too", every().exists());
        assertEquals("Chat background removed.", ShadowToast.getTextOfLatestToast());
        assertFalse(remove.isEnabled());
    }

    @Test public void theChatOpenedLastGetsAPictureOfItsOwn() throws Exception {
        Settings.CHAT_BACKGROUND.save(true);
        ChatBackgroundTest.openChatForTests(ME, "340");
        open();
        String chat = ChatBackground.lastChat(ME).name;
        Preference here = find(HushgramPreferenceFragment.CHAT_BACKGROUND_HERE_KEY);
        assertTrue(here.isEnabled());
        assertEquals("Pick a picture, GIF or short video just for " + chat + ". It shows there in place of the one for every chat.",
                bare(here.getSummary()));
        byte[] bytes = png();
        pick(here, bytes);
        assertEquals(chat + " has its own background now.", bare(ShadowToast.getTextOfLatestToast()));
        assertTrue(ChatBackground.hasOwn(ME, "340"));
        assertEquals("the one for every chat stays as it was", "", Settings.CHAT_BACKGROUND_PICTURE.savedValue());
        assertArrayEquals(bytes, Files.readAllBytes(own().toPath()));
        assertEquals(chat + " has a picture of its own. Tap to pick another.", bare(here.getSummary()));

        Preference remove = find(HushgramPreferenceFragment.REMOVE_CHAT_BACKGROUND_KEY);
        assertTrue(remove.isEnabled());
        remove.getOnPreferenceClickListener().onPreferenceClick(remove);
        AlertDialog list = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("only the chat's own, with none for every chat", 1, Shadows.shadowOf(list).getItems().length);
        Shadows.shadowOf(list).clickOnItem(0);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertFalse(ChatBackground.hasOwn(ME, "340"));
        assertFalse(own().exists());
    }

    @Test public void aFileThatIsntAPictureIsTurnedDownInAToast() throws Exception {
        Settings.CHAT_BACKGROUND.save(true);
        open();
        pick(find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY), "not a picture".getBytes(StandardCharsets.UTF_8));
        assertEquals("That isn't a picture or video.", ShadowToast.getTextOfLatestToast());
        assertEquals("", Settings.CHAT_BACKGROUND_PICTURE.savedValue());
        assertFalse(every().exists());
        assertFalse(find(HushgramPreferenceFragment.REMOVE_CHAT_BACKGROUND_KEY).isEnabled());
    }

    @Test public void aShortVideoIsKeptAsItCameForEveryChatOrTheChatOpenedLast() throws Exception {
        Settings.CHAT_BACKGROUND.save(true);
        ChatBackgroundTest.openChatForTests(ME, "340");
        open();
        byte[] bytes = mp4(64 * 1024);
        playable(new File(every().getParentFile(), every().getName() + ".part"));
        pick(find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY), bytes, CLIP);
        assertEquals("Chat background set.", ShadowToast.getTextOfLatestToast());
        assertFalse(Settings.CHAT_BACKGROUND_PICTURE.savedValue().isEmpty());
        assertArrayEquals("kept as it came", bytes, Files.readAllBytes(every().toPath()));
        assertFalse("nothing left half written", new File(every().getParentFile(), every().getName() + ".part").exists());

        String chat = ChatBackground.lastChat(ME).name;
        byte[] own = mp4(32 * 1024);
        playable(new File(own().getParentFile(), own().getName() + ".part"));
        pick(find(HushgramPreferenceFragment.CHAT_BACKGROUND_HERE_KEY), own, CLIP);
        assertEquals(chat + " has its own background now.", bare(ShadowToast.getTextOfLatestToast()));
        assertTrue(ChatBackground.hasOwn(ME, "340"));
        assertArrayEquals(own, Files.readAllBytes(own().toPath()));
    }

    @Test public void aVideoOverTheLimitOrOneAndroidCantPlayIsTurnedDownInAToast() throws Exception {
        Settings.CHAT_BACKGROUND.save(true);
        open();
        Preference every = find(HushgramPreferenceFragment.CHAT_BACKGROUND_KEY);
        File partial = new File(every().getParentFile(), every().getName() + ".part");
        pick(every, mp4(64 * 1024), CLIP);
        assertEquals("no frame Android can read", "Android can't play that video.", ShadowToast.getTextOfLatestToast());
        assertEquals("", Settings.CHAT_BACKGROUND_PICTURE.savedValue());
        assertFalse(every().exists());
        assertFalse(partial.exists());

        playable(partial);
        // The chat picture's limit is 8 MB, read whole. A video is copied in chunks, so it may be 20.
        pick(every, mp4(12 * 1024 * 1024), CLIP);
        assertEquals("Chat background set.", ShadowToast.getTextOfLatestToast());
        assertTrue(every().delete());
        Settings.CHAT_BACKGROUND_PICTURE.save("");
        pick(every, mp4(20 * 1024 * 1024 + 1), CLIP);
        assertEquals("That video is over 20 MB.", ShadowToast.getTextOfLatestToast());
        assertEquals("", Settings.CHAT_BACKGROUND_PICTURE.savedValue());
        assertFalse(every().exists());
        assertFalse(partial.exists());
    }

    /** Taps [row], answers the picker with a file of [bytes], and waits for the copy. */
    private ShadowActivity.IntentForResult pick(Preference row, byte[] bytes) throws Exception {
        return pick(row, bytes, DOCUMENT);
    }

    private ShadowActivity.IntentForResult pick(Preference row, byte[] bytes, Uri document) throws Exception {
        assertTrue(row.isEnabled());
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowActivity.IntentForResult asked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        assertNotNull("the picker opened", asked);
        Shadows.shadowOf(controller.get().getContentResolver()).registerInputStream(document, new ByteArrayInputStream(bytes));
        Shadows.shadowOf(controller.get()).receiveResult(asked.intent, Activity.RESULT_OK, new Intent().setData(document));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return asked;
    }

    /** An MP4's first bytes, then zeros to [size]. */
    static byte[] mp4(int size) {
        byte[] bytes = new byte[size];
        byte[] head = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '2'};
        System.arraycopy(head, 0, bytes, 0, head.length);
        return bytes;
    }

    /** Android reads [file] as a 40 by 30 video with a first frame. */
    static void playable(File file) {
        String path = file.getPath();
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO, "yes");
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, "40");
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT, "30");
        Bitmap frame = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.YELLOW);
        ShadowMediaMetadataRetriever.addFrame(path, 0, frame);
    }

    private static byte[] png() {
        Bitmap bitmap = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.CYAN);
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
}
