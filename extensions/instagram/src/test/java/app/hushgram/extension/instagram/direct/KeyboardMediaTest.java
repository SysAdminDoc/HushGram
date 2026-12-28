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
import java.nio.file.Files;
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
    private static final String PROVIDER = "com.instagram.fileprovider";
    /** The extra Instagram's issuer puts its share pass in (LX/0seV;->A00 on 460's 386614099). */
    private static final String PASS_EXTRA = "com.instagram.share.ISSUED_MEDIA_TOKEN";
    private static final byte[] GIF_BYTES = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0, 0, 0, 0, ';'};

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
        KeyboardMedia.authority = context -> PROVIDER;
        KeyboardMedia.chat = () -> CHAT;
        KeyboardMedia.pass = (intent, uri) -> {
            passes.add(uri);
            intent.putExtra(PASS_EXTRA, "pass-" + passes.size());
            return true;
        };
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
     * A GIF the keyboard commits is copied from its content address into the cache, byte for byte,
     * and Instagram's send screen opens with the copy through Instagram's FileProvider, naming the
     * chat on screen. Nothing is sent from here. A file that only claims to be a GIF is refused with
     * a toast and opens nothing.
     */
    @Test
    public void aKeyboardGifIsCopiedIntoTheCacheAndOfferedToTheChatOnScreen() throws Exception {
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
        assertEquals("content", offered.getScheme());
        assertEquals(PROVIDER, offered.getAuthority());
        assertEquals(Arrays.asList("cache", KeyboardMedia.FOLDER), offered.getPathSegments().subList(0, 2));
        File folder = new File(activity.getCacheDir(), KeyboardMedia.FOLDER);
        File copy = new File(folder, offered.getLastPathSegment());
        assertTrue(copy.getName(), copy.getName().endsWith(".gif"));
        assertArrayEquals(GIF_BYTES, Files.readAllBytes(copy.toPath()));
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
        assertEquals("only the real GIF was kept", 1, folder.listFiles().length);
        assertEquals(1, HookStatus.count(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.COUNT_REFUSED));
        assertEquals("Couldn't add this GIF or sticker", ShadowToast.getTextOfLatestToast());
        assertFalse("a JPEG isn't one of the three", connection.commitContent(
                new InputContentInfo(gif, new ClipDescription("photo", new String[]{"image/jpeg"})), 0, null));
        assertEquals(1, started.size());
    }

    /**
     * Instagram's send screen turns away a file of Instagram's own FileProvider without its share
     * pass (#643: its "unsupported file type" toast, and the screen closes), so with no pass issued
     * nothing opens and the toast says so. A message box whose context wraps the chat's activity in a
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
}
