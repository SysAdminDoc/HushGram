/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Keyboard GIFs and stickers in chats (#643): the message box takes the keyboard's pictures and offers them to the chat. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class KeyboardMediaTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String CHAT = "340282366841710300949128137443944319108";
    /** The extra Instagram's issuer puts its share pass in (LX/0seV;->A00 on 460's 386614099). */
    private static final String PASS_EXTRA = "com.instagram.share.ISSUED_MEDIA_TOKEN";
    private static final byte[] GIF_BYTES = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0, 0, 0, 0, ';'};
    private static final byte[] PNG_BYTES = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D};

    private ActivityController<Activity> controller;
    private Activity activity;
    private EditText box;
    private EditText search;
    private final List<Intent> started = new ArrayList<>();
    private final List<Context> startedFrom = new ArrayList<>();
    /** The addresses Instagram's issuer was asked for a pass for, in order. */
    private final List<Uri> passes = new ArrayList<>();

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        KeyboardMedia.resetForTests();
        int id = View.generateViewId();
        KeyboardMedia.idForTests(activity, id);
        box = new EditText(activity);
        box.setId(id);
        search = new EditText(activity);
        search.setId(View.generateViewId());
        KeyboardMedia.starter = (context, intent) -> {
            startedFrom.add(context);
            started.add(intent);
        };
        KeyboardMedia.chat = () -> CHAT;
        KeyboardMedia.pass = (intent, uri) -> {
            passes.add(uri);
            intent.putExtra(PASS_EXTRA, "pass-" + passes.size());
            return true;
        };
        // A still GIF stays a GIF; the test that makes videos stands in its own maker.
        KeyboardMedia.video = (context, gif) -> null;
        // No video for the chat's send either, unless a test stands in its own.
        KeyboardMedia.videoFile = (context, picture) -> null;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.KEYBOARD_MEDIA.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        KeyboardMedia.resetForTests();
        Settings.KEYBOARD_MEDIA.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    /**
     * Off to start, and for any other field, the keyboard gets Instagram's own connection and info.
     * On, a chat's message box adds GIF, PNG and WebP to the kinds it lists and hands back its own
     * connection, which passes everything that isn't a picture on to Instagram's.
     */
    @Test
    public void onlyAChatsMessageBoxTakesTheThreeKindsAndOnlyWhileTheSwitchIsOn() {
        assertEquals(Boolean.FALSE, Settings.KEYBOARD_MEDIA.defaultValue);
        InputConnection stock = new BaseInputConnection(box, true);
        EditorInfo off = new EditorInfo();
        assertSame("off to start", stock, KeyboardMedia.connection(box, off, stock));
        assertNull(off.contentMimeTypes);

        Settings.KEYBOARD_MEDIA.save(true);
        EditorInfo elsewhere = new EditorInfo();
        InputConnection searchStock = new BaseInputConnection(search, true);
        assertSame("another field", searchStock, KeyboardMedia.connection(search, elsewhere, searchStock));
        assertNull(elsewhere.contentMimeTypes);

        EditorInfo info = new EditorInfo();
        info.contentMimeTypes = new String[]{"image/jpeg", "image/png"};
        InputConnection taken = KeyboardMedia.connection(box, info, stock);
        assertNotSame(stock, taken);
        assertEquals(Arrays.asList("image/jpeg", "image/png", "image/gif", "image/webp"), Arrays.asList(info.contentMimeTypes));
        assertTrue("text still goes on to Instagram's connection", taken.commitText("hi", 1));
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_BOXES));

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        EditorInfo paused = new EditorInfo();
        assertSame("paused", stock, KeyboardMedia.connection(box, paused, stock));
        assertNull(paused.contentMimeTypes);
    }

    /**
     * A GIF the keyboard commits goes to Instagram's send screen at the keyboard's own address, never as
     * a copy Instagram owns, which that screen refuses (#643: its preview spins and Share sends nothing),
     * naming the chat on screen and carrying Instagram's share pass for that address. Nothing is sent
     * from here. A file that only claims to be a GIF is refused with a toast and opens nothing.
     */
    @Test
    public void aKeyboardGifGoesToTheSendScreenAsTheKeyboardsOwnFile() throws Exception {
        Settings.KEYBOARD_MEDIA.save(true);
        Uri gif = Uri.parse("content://com.example.keyboard.content/gifs/party.gif");
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        InputConnection connection = KeyboardMedia.connection(box, new EditorInfo(), new BaseInputConnection(box, true));

        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("party", new String[]{"image/gif"})), 0, null));
        Utils.awaitBackgroundTasksForTests();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, started.size());
        Intent send = started.get(0);
        assertEquals(Intent.ACTION_SEND, send.getAction());
        assertEquals(activity.getPackageName(), send.getComponent().getPackageName());
        assertEquals(KeyboardMedia.SEND_SCREEN, send.getComponent().getClassName());
        assertEquals("image/gif", send.getType());
        assertEquals(CHAT, send.getStringExtra(KeyboardMedia.CHAT_EXTRA));
        assertTrue((send.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        Uri offered = send.getParcelableExtra(Intent.EXTRA_STREAM);
        assertEquals("the keyboard's own address", gif, offered);
        assertFalse("no copy of Instagram's own", new File(activity.getCacheDir(), "hushgram-keyboard").exists());
        assertEquals("Instagram issued its share pass for the very address offered", Arrays.asList(offered), passes);
        assertEquals("pass-1", send.getStringExtra(PASS_EXTRA));
        assertEquals(offered, send.getClipData().getItemAt(0).getUri());
        assertSame("started from the chat's activity", activity, startedFrom.get(0));
        assertEquals("no new task from an activity", 0, send.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_OPENED));

        Uri fake = Uri.parse("content://com.example.keyboard.content/gifs/fake.gif");
        shadowOf(activity.getContentResolver()).registerInputStream(fake,
                new ByteArrayInputStream("not a picture".getBytes(StandardCharsets.UTF_8)));
        assertTrue(connection.commitContent(new InputContentInfo(fake, new ClipDescription("fake", new String[]{"image/gif"})), 0, null));
        Utils.awaitBackgroundTasksForTests();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals("nothing more opened", 1, started.size());
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_REFUSED));
        assertEquals("Couldn't add this GIF or sticker", ShadowToast.getTextOfLatestToast());
        assertFalse("a JPEG isn't one of the three", connection.commitContent(
                new InputContentInfo(gif, new ClipDescription("photo", new String[]{"image/jpeg"})), 0, null));
        assertEquals(1, started.size());
    }

    /**
     * With no share pass issued (an unpatched build) nothing opens and the toast says so, since
     * Instagram's send screen may turn the address away without one (its "unsupported file type"
     * toast, and the screen closes). A message box whose context wraps the chat's activity in a
     * theme still opens the screen from that activity, in the chat's task.
     */
    @Test
    public void theSendScreenOpensOnlyWithInstagramsSharePassFromTheChatsActivity() throws Exception {
        Settings.KEYBOARD_MEDIA.save(true);
        EditText themed = new EditText(new ContextThemeWrapper(activity, android.R.style.Theme_DeviceDefault));
        themed.setId(box.getId());
        Uri gif = Uri.parse("content://com.example.keyboard.content/gifs/wave.gif");
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        InputConnection connection = KeyboardMedia.connection(themed, new EditorInfo(), new BaseInputConnection(themed, true));

        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("wave", new String[]{"image/gif"})), 0, null));
        Utils.awaitBackgroundTasksForTests();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, started.size());
        assertSame("started from the activity under the theme", activity, startedFrom.get(0));
        assertEquals("in the chat's task", 0, started.get(0).getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
        assertEquals(started.get(0).getParcelableExtra(Intent.EXTRA_STREAM), passes.get(0));

        KeyboardMedia.pass = (intent, uri) -> false;
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("wave", new String[]{"image/gif"})), 0, null));
        Utils.awaitBackgroundTasksForTests();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals("no pass, no send screen", 1, started.size());
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_REFUSED));
        assertEquals("Couldn't add this GIF or sticker", ShadowToast.getTextOfLatestToast());
        assertFalse("unpatched, the stub issues nothing", KeyboardMedia.issueMediaToken(new Intent(), gif));
    }

    /**
     * An animated GIF goes to the send screen as the video made of it (#643: a GIF went into the chat
     * as a still photo, since Instagram plays only video there), with Instagram's share pass for the
     * video's own address. The video is deleted once the send screen has had it for the hold.
     */
    @Test
    public void anAnimatedGifGoesToTheSendScreenAsItsVideoDeletedAfterTheHold() throws Exception {
        Settings.KEYBOARD_MEDIA.save(true);
        Uri gif = Uri.parse("content://com.example.keyboard.content/gifs/dance.gif");
        Uri made = Uri.parse("content://media/external_primary/video/media/77");
        List<Uri> asked = new ArrayList<>();
        KeyboardMedia.video = (context, address) -> {
            asked.add(address);
            return made;
        };
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        InputConnection connection = KeyboardMedia.connection(box, new EditorInfo(), new BaseInputConnection(box, true));

        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("dance", new String[]{"image/gif"})), 0, null));
        Utils.awaitBackgroundTasksForTests();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals("made from the keyboard's GIF", Arrays.asList(gif), asked);
        assertEquals(1, started.size());
        Intent send = started.get(0);
        assertEquals("video/mp4", send.getType());
        assertEquals(made, send.getParcelableExtra(Intent.EXTRA_STREAM));
        assertEquals(made, send.getClipData().getItemAt(0).getUri());
        assertEquals("the share pass is for the video", Arrays.asList(made), passes);
        assertNull("the named-chat sheet takes no video, so the chat picker opens", send.getStringExtra(KeyboardMedia.CHAT_EXTRA));
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_VIDEOS));
        assertFalse("kept while the send screen copies it", shadowOf(activity.getContentResolver()).getDeletedUris().contains(made));

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(KeyboardMedia.HOLD_MS));
        Utils.awaitBackgroundTasksForTests();
        assertTrue("deleted after the hold", shadowOf(activity.getContentResolver()).getDeletedUris().contains(made));
    }

    /**
     * A keyboard's Tenor address carries the post id in its media key, which Instagram's GIF message
     * names tenor: and the id; a Giphy address carries Giphy's id as it is. Anything else has none.
     */
    @Test
    public void aTenorOrGiphyAddressGivesInstagramsGifIdAndNothingElseDoes() {
        assertEquals("tenor:12409989992265318124", KeyboardGifMessage.idOf(Uri.parse("https://media.tenor.com/rDkkJaMgfuwAAAAC/excited.gif")));
        assertEquals("tenor:16750982996130936929", KeyboardGifMessage.idOf(Uri.parse("https://media1.tenor.com/m/6HdySNL-OGEAAAAC/wave.gif")));
        assertEquals("3o7TKSjRrfIPjeiVyM", KeyboardGifMessage.idOf(Uri.parse("https://media.giphy.com/media/3o7TKSjRrfIPjeiVyM/giphy.gif")));
        assertEquals("3o7TKSjRrfIPjeiVyM", KeyboardGifMessage.idOf(Uri.parse("https://media2.giphy.com/media/v1.Y2lkPTc5MGI3NjEx/3o7TKSjRrfIPjeiVyM/giphy.gif")));
        assertEquals("3o7TKSjRrfIPjeiVyM", KeyboardGifMessage.idOf(Uri.parse("https://i.giphy.com/3o7TKSjRrfIPjeiVyM.gif")));
        assertNull("an old Tenor address has no key", KeyboardGifMessage.idOf(Uri.parse("https://media.tenor.com/images/0123456789abcdef0123456789abcdef/tenor.gif")));
        assertNull("another site", KeyboardGifMessage.idOf(Uri.parse("https://example.com/rDkkJaMgfuwAAAAC/excited.gif")));
        assertNull("not a web address", KeyboardGifMessage.idOf(Uri.parse("content://com.example.keyboard.content/rDkkJaMgfuwAAAAC/excited.gif")));
        assertNull(KeyboardGifMessage.idOf(null));
    }

    /**
     * A GIF with a Tenor address goes straight into the chat holding the message box as Instagram's
     * GIF message, with the GIF's size from its header, and no send screen opens. With no chat on
     * screen holding the box, or a send that doesn't go, it takes the video route as before.
     */
    @Test
    public void aTenorGifGoesToTheChatAsAGifMessageElseTheVideoRoute() throws Exception {
        Settings.KEYBOARD_MEDIA.save(true);
        FrameLayout chatView = new FrameLayout(activity);
        chatView.addView(box);
        Object sender = new Object();
        Object other = new Object();
        KeyboardGifMessage.views = held -> held == sender ? chatView : held == other ? new FrameLayout(activity) : null;
        List<String> sent = new ArrayList<>();
        boolean[] goes = {true};
        KeyboardGifMessage.sends = (held, id, url, width, height, context) -> {
            sent.add((held == sender) + " " + id + " " + url + " " + width + "x" + height + " " + (Long.parseLong(context) > 0));
            return goes[0];
        };
        Uri gif = Uri.parse("content://com.example.keyboard.content/gifs/tenor_gif1.gif");
        Uri link = Uri.parse("https://media.tenor.com/rDkkJaMgfuwAAAAC/excited.gif");
        InputConnection connection = KeyboardMedia.connection(box, new EditorInfo(), new BaseInputConnection(box, true));

        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("party", new String[]{"image/gif"}), link), 0, null));
        settle();
        assertEquals("no chat on screen holds the box yet, so the video route", 1, started.size());
        assertTrue(sent.isEmpty());

        KeyboardGifMessage.sender(other);
        KeyboardGifMessage.sender(sender);
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("party", new String[]{"image/gif"}), link), 0, null));
        settle();
        assertEquals(Arrays.asList("true tenor:12409989992265318124 " + link + " 1x1 true"), sent);
        assertEquals("no send screen", 1, started.size());
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardGifMessage.COUNT_SENT));

        goes[0] = false;
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("party", new String[]{"image/gif"}), link), 0, null));
        settle();
        assertEquals("a send that didn't go takes the video route", 2, started.size());
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardGifMessage.COUNT_SENT));
    }

    /**
     * Samsung Keyboard hands its GIFs and stickers over with no link (#643). Either one goes straight
     * into the chat on screen holding the box as a video, through that chat's own video send with
     * Instagram's clip of the file made for it, and no send screen opens. A send that doesn't go, a
     * build with no clip, or no chat on screen opens the send screen instead, so the pick isn't lost,
     * and the video made for the chat is deleted.
     */
    @Test
    public void aGifOrStickerWithNoLinkGoesToTheChatAsAVideoElseTheSendScreen() throws Exception {
        Settings.KEYBOARD_MEDIA.save(true);
        FrameLayout chatView = new FrameLayout(activity);
        chatView.addView(box);
        Object sender = new Object();
        KeyboardGifMessage.views = held -> held == sender ? chatView : null;
        KeyboardGifMessage.sender(sender);
        List<Uri> asked = new ArrayList<>();
        List<File> madeFiles = new ArrayList<>();
        KeyboardMedia.videoFile = (context, picture) -> {
            asked.add(picture);
            File file = new File(context.getCacheDir(), KeyboardGifVideo.NAME + asked.size() + ".mp4");
            try {
                assertTrue(file.createNewFile());
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
            madeFiles.add(file);
            return new KeyboardGifVideo.Made(file, 3600);
        };
        Object clip = new Object();
        boolean[] described = {true};
        List<String> clipsAsked = new ArrayList<>();
        KeyboardGifMessage.clips = (held, path, length) -> {
            clipsAsked.add((held == sender) + " " + new File(path).getName() + " " + length);
            return described[0] ? clip : null;
        };
        List<String> sent = new ArrayList<>();
        boolean[] goes = {true};
        KeyboardGifMessage.videos = (held, made, path, context) -> {
            sent.add((held == sender) + " " + (made == clip) + " " + new File(path).getName() + " " + (Long.parseLong(context) > 0));
            return goes[0];
        };
        InputConnection connection = KeyboardMedia.connection(box, new EditorInfo(), new BaseInputConnection(box, true));

        Uri gif = Uri.parse("content://com.sec.android.inputmethod.provider/gifs/giphy.gif");
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("gif", new String[]{"image/gif"})), 0, null));
        settle();
        Uri sticker = Uri.parse("content://com.sec.android.inputmethod.provider/stickers/hi.png");
        shadowOf(activity.getContentResolver()).registerInputStream(sticker, new ByteArrayInputStream(PNG_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(sticker, new ClipDescription("sticker", new String[]{"image/png"})), 0, null));
        settle();

        assertEquals("both made into videos for the chat", Arrays.asList(gif, sticker), asked);
        assertEquals(Arrays.asList("true hushgram-gif-1.mp4 3600", "true hushgram-gif-2.mp4 3600"), clipsAsked);
        assertEquals("both sent through the chat's own video send",
                Arrays.asList("true true hushgram-gif-1.mp4 true", "true true hushgram-gif-2.mp4 true"), sent);
        assertTrue("no send screen", started.isEmpty());
        assertEquals(2, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardGifMessage.COUNT_VIDEOS_SENT));
        assertTrue("kept for Instagram's upload", madeFiles.get(0).exists() && madeFiles.get(1).exists());

        goes[0] = false;
        shadowOf(activity.getContentResolver()).registerInputStream(gif, new ByteArrayInputStream(GIF_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(gif, new ClipDescription("gif", new String[]{"image/gif"})), 0, null));
        settle();
        assertEquals("a send that didn't go opens the send screen", 1, started.size());
        assertEquals(CHAT, started.get(0).getStringExtra(KeyboardMedia.CHAT_EXTRA));
        assertFalse("its video is deleted", madeFiles.get(2).exists());

        goes[0] = true;
        described[0] = false;
        shadowOf(activity.getContentResolver()).registerInputStream(sticker, new ByteArrayInputStream(PNG_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(sticker, new ClipDescription("sticker", new String[]{"image/png"})), 0, null));
        settle();
        assertEquals("no clip opens the send screen", 2, started.size());
        assertFalse(madeFiles.get(3).exists());

        described[0] = true;
        chatView.removeView(box);
        shadowOf(activity.getContentResolver()).registerInputStream(sticker, new ByteArrayInputStream(PNG_BYTES));
        assertTrue(connection.commitContent(new InputContentInfo(sticker, new ClipDescription("sticker", new String[]{"image/png"})), 0, null));
        settle();
        assertEquals("no chat on screen holding the box opens the send screen", 3, started.size());
        assertEquals("and makes no video for it", 4, asked.size());
        assertEquals(2, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardGifMessage.COUNT_VIDEOS_SENT));
    }

    /** Runs the background reads and the main thread hops they post until both are quiet. */
    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            Utils.awaitBackgroundTasksForTests();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    /** A short GIF loops in whole turns to three seconds at least and a long one stops at fifteen; the video keeps the GIF's shape in sizes an encoder takes. */
    @Test
    public void aGifsVideoLoopsToThreeSecondsAndKeepsItsShape() {
        assertEquals(3600, KeyboardGifVideo.lengthMs(1200));
        assertEquals(3000, KeyboardGifVideo.lengthMs(100));
        assertEquals(4000, KeyboardGifVideo.lengthMs(4000));
        assertEquals(15000, KeyboardGifVideo.lengthMs(20000));
        assertEquals("a still sticker is held three seconds", 3000, KeyboardGifVideo.lengthMs(0));
        assertArrayEquals("a small GIF grows to 480 across", new int[]{480, 272}, KeyboardGifVideo.sizeFor(220, 124));
        assertArrayEquals("one in range keeps its size", new int[]{496, 288}, KeyboardGifVideo.sizeFor(498, 280));
        assertArrayEquals("a big one shrinks to 720", new int[]{720, 368}, KeyboardGifVideo.sizeFor(1000, 500));
    }
}
