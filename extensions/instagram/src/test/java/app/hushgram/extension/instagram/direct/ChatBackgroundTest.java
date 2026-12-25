/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Chat background (#949): a picture behind a chat's messages, the same in every chat or a chat's own, over
 * the list's own background and given back when it's off, paused or the chat goes.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ChatBackgroundTest {
    public static final String ME = "17841400000000001";
    private static final int ROOT_ID = 0x7f000001;
    private static final int LIST_ID = 0x7f000002;
    private static final int LAZY_ID = 0x7f000003;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private FrameLayout root;
    private FrameLayout list;
    private ColorDrawable theirs;
    private final Drawable every = new ColorDrawable(Color.BLUE);

    @Before public void prepare() {
        reset();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        root.setId(ROOT_ID);
        list = new FrameLayout(activity);
        list.setId(LIST_ID);
        theirs = new ColorDrawable(Color.RED);
        list.setBackground(theirs);
        root.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 2000);
        Map<String, Integer> ids = new HashMap<>();
        ids.put(GlassChat.CHAT, ROOT_ID);
        ids.put(GlassChat.MESSAGE_LIST, LIST_ID);
        GlassChat.idsForTests = ids;
        Settings.CHAT_BACKGROUND.save(true);
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        reset();
        GlassChat.idsForTests = null;
        for (File copy : new File[]{ChatBackground.everyChatFile(context()), ChatBackground.chatFile(context(), ME, "340")}) {
            if (copy.exists()) assertTrue(copy.delete());
        }
    }

    private static void reset() {
        Settings.CHAT_BACKGROUND.resetToDefault();
        Settings.CHAT_BACKGROUND_PICTURE.resetToDefault();
        Settings.CHAT_BACKGROUND_CHATS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ChatBackground.resetForTests();
        ChatLocks.resetForTests();
        HookStatus.clear();
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    /** Opens chat [id] on [account], the way Lock messages tells the extension as a chat comes to the front. */
    public static void openChatForTests(String account, String id) {
        ChatAccounts.signInForTests(account);
        ChatLocks.reader = fragment -> id;
        ChatLocks.opened(new Object());
    }

    /** Puts the chat lists back as a fresh start finds them. */
    public static void closeChatsForTests() {
        ChatLocks.resetForTests();
    }

    @Test public void thePictureGoesOverTheListsOwnBackgroundAndComesOffWhenTurnedOff() {
        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, every);
        ChatBackground.check(activity);
        ChatBackground.Cover cover = (ChatBackground.Cover) list.getBackground();
        assertSame(every, cover.picture);
        assertSame("Instagram's background is kept under the picture", theirs, cover.under);
        assertEquals("a light chat gets a light veil", ChatBackground.VEIL_LIGHT, cover.veil);
        ChatBackground.check(activity);
        assertSame("the next frame leaves it as it is", cover, list.getBackground());

        Settings.CHAT_BACKGROUND.save(false);
        ChatBackground.check(activity);
        assertSame("off gives the list its own background back", theirs, list.getBackground());
    }

    @Test public void pausedNothingPickedOrNoChatLeavesTheListAlone() {
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, every);
        ChatBackground.check(activity);
        assertSame("nothing picked", theirs, list.getBackground());

        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ChatBackground.check(activity);
        assertSame("paused", theirs, list.getBackground());
        PauseForTests.resume();

        ChatBackground.check(activity);
        assertTrue(list.getBackground() instanceof ChatBackground.Cover);
        root.setVisibility(View.GONE);
        ChatBackground.check(activity);
        assertSame("the chat went, so the list gets its own back", theirs, list.getBackground());
    }

    @Test public void aChatWithItsOwnPictureShowsItInPlaceOfTheOneForEveryChat() {
        Drawable own = new ColorDrawable(Color.GREEN);
        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        openChatForTests(ME, "340");
        assertTrue(ChatBackground.give(ME, "340", "Dana"));
        assertTrue(ChatBackground.hasOwn(ME, "340"));
        assertFalse("another account's chat of the same id has none", ChatBackground.hasOwn("17841400000000002", "340"));
        assertEquals(ChatBackground.key(ME, "340"), ChatBackground.wanted());

        ChatBackground.showForTests(ChatBackground.key(ME, "340"), own);
        ChatBackground.check(activity);
        assertSame(own, ((ChatBackground.Cover) list.getBackground()).picture);
        List<ChatLocks.Chat> chats = ChatBackground.chats(ME);
        assertEquals(1, chats.size());
        assertEquals("Dana", chats.get(0).name);
        assertEquals("340", ChatBackground.lastChat(ME).id);

        assertTrue(ChatBackground.takeBack(ME, "340"));
        assertEquals("back to the one for every chat", ChatBackground.EVERY_CHAT, ChatBackground.wanted());
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, every);
        ChatBackground.check(activity);
        ChatBackground.Cover cover = (ChatBackground.Cover) list.getBackground();
        assertSame(every, cover.picture);
        assertSame("still Instagram's under it, never our own", theirs, cover.under);
    }

    /** Adds the Compose list Instagram 460 draws some chats' messages in, beside the old list, [visibility] at first. */
    private FrameLayout composeList(int visibility, Drawable own) {
        FrameLayout lazy = new FrameLayout(activity);
        lazy.setId(LAZY_ID);
        lazy.setBackground(own);
        lazy.setVisibility(visibility);
        root.addView(lazy, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        GlassChat.idsForTests.put(GlassChat.LAZY_LIST, LAZY_ID);
        return lazy;
    }

    /**
     * #1124: a chat Instagram draws in its Compose list, with the old list hidden, gets the picture behind the
     * Compose list, not on the hidden one, and the list's own background back when it's off.
     */
    @Test public void aChatDrawnInTheComposeListShowsThePictureThere() {
        Drawable lazyOwn = new ColorDrawable(Color.WHITE);
        FrameLayout lazy = composeList(View.VISIBLE, lazyOwn);
        list.setVisibility(View.GONE);
        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, every);
        ChatBackground.check(activity);
        ChatBackground.Cover cover = (ChatBackground.Cover) lazy.getBackground();
        assertSame(every, cover.picture);
        assertSame("the Compose list's own background is kept under the picture", lazyOwn, cover.under);
        assertSame("the hidden list is left alone", theirs, list.getBackground());

        Settings.CHAT_BACKGROUND.save(false);
        ChatBackground.check(activity);
        assertSame("off gives the Compose list its own background back", lazyOwn, lazy.getBackground());
    }

    /** #1124: a chat that switches from the old list to the Compose list takes the picture along once it's looked for again. */
    @Test public void thePictureFollowsTheChatIntoTheComposeList() {
        Drawable lazyOwn = new ColorDrawable(Color.WHITE);
        FrameLayout lazy = composeList(View.GONE, lazyOwn);
        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, every);
        ChatBackground.check(activity);
        assertTrue("the old list shows first", list.getBackground() instanceof ChatBackground.Cover);

        list.setVisibility(View.GONE);
        lazy.setVisibility(View.VISIBLE);
        ChatBackground.check(activity);
        assertSame("the hidden list gets its own background back", theirs, list.getBackground());
        ShadowLooper.idleMainLooper(ChatBackground.SEARCH_EVERY_MS, TimeUnit.MILLISECONDS);
        ChatBackground.check(activity);
        ChatBackground.Cover cover = (ChatBackground.Cover) lazy.getBackground();
        assertSame(every, cover.picture);
        assertSame(lazyOwn, cover.under);
    }

    @Test public void aGifPlaysWhileItShowsAndStopsWhenItGoes() {
        Playing gif = new Playing();
        Settings.CHAT_BACKGROUND_PICTURE.save("sky.gif");
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, gif);
        ChatBackground.check(activity);
        assertTrue(gif.isRunning());
        ChatBackground.forget();
        assertFalse("the chat left the front", gif.isRunning());
        assertSame(theirs, list.getBackground());
    }

    @Test public void aMissingCopyLeavesTheChatAsItWas() throws Exception {
        Settings.CHAT_BACKGROUND_PICTURE.save("gone.png");
        ChatBackground.check(activity);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        ChatBackground.check(activity);
        assertSame(theirs, list.getBackground());
    }

    @Test public void aVideosCopyShowsAndItsPlayerGoesWithTheChat() throws Exception {
        File copy = ChatBackground.everyChatFile(context());
        byte[] bytes = new byte[4096];
        byte[] head = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
        System.arraycopy(head, 0, bytes, 0, head.length);
        Files.write(copy.toPath(), bytes);
        String path = copy.getPath();
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO, "yes");
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, "40");
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT, "30");
        ShadowMediaMetadataRetriever.addFrame(path, 0, Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888));
        Settings.CHAT_BACKGROUND_PICTURE.save("waves.mp4");

        ChatBackground.check(activity);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        ChatBackground.check(activity);
        assertTrue("read as a video, not turned down as a picture", list.getBackground() instanceof ChatBackground.Cover);
        Drawable shown = ((ChatBackground.Cover) list.getBackground()).picture;
        assertEquals("its first frame's size", 40, shown.getIntrinsicWidth());
        assertEquals(30, shown.getIntrinsicHeight());
        assertTrue("it plays like a GIF does", shown instanceof Animatable);
        ChatBackground.forget();
        assertSame(theirs, list.getBackground());
        assertFalse("nothing plays once the chat leaves the front", ((Animatable) shown).isRunning());
    }

    @Test public void thePictureCoversTheListFromItsMiddleWithoutStretching() {
        assertEquals("a square in a tall list", new Rect(-50, 0, 150, 200), ChatBackground.crop(new Rect(0, 0, 100, 200), 50, 50));
        assertEquals("a tall picture in a wide list", new Rect(0, -50, 200, 250), ChatBackground.crop(new Rect(0, 0, 200, 200), 100, 150));
        assertEquals("no size of its own fills the list", new Rect(0, 0, 10, 20), ChatBackground.crop(new Rect(0, 0, 10, 20), 0, 0));
    }

    @Test public void eachChatsCopyIsNamedForItsAccountAndId() {
        assertEquals("hushgram-chat-background", ChatBackground.everyChatFile(context()).getName());
        assertEquals("hushgram-chat-background-" + ME + "-340", ChatBackground.chatFile(context(), ME, "340").getName());
        assertEquals("hushgram-chat-background-a_b-c_d", ChatBackground.chatFile(context(), "a/b", "c.d").getName());
        assertEquals(context().getFilesDir(), ChatBackground.everyChatFile(context()).getParentFile());
    }

    /** A drawable that plays, the way an animated GIF's does. */
    private static final class Playing extends ColorDrawable implements Animatable {
        private boolean running;

        Playing() {
            super(Color.MAGENTA);
        }

        @Override public void start() {
            running = true;
        }

        @Override public void stop() {
            running = false;
        }

        @Override public boolean isRunning() {
            return running;
        }
    }
}
