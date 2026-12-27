/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** View transcript reads the caption file the reel's own player loaded, and nothing else (#993). */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = ReelTranscriptTest.Captions.class)
public class ReelTranscriptTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final String HOST_A = "https://scontent-lga3-1.cdninstagram.com";
    private static final String HOST_B = "https://scontent-iad3-2.cdninstagram.com";
    private static final String PATH = "/o1/v/t2/f2/m69/AQN_reel_one.srt";

    private static final String REEL_ONE = "\uFEFF1\r\n"
            + "00:00:04,250 --> 00:00:06,000\r\n"
            + "<i>then</i> we went\r\n"
            + "to the lake\r\n"
            + "\r\n"
            + "2\r\n"
            + "00:00:00,500 --> 00:00:02,000\r\n"
            + "{\\an8}hi &amp; welcome\r\n"
            + "\r\n"
            + "3\r\n"
            + "00:00:06,000 --> 00:00:07,000\r\n"
            + "then we went to the lake\r\n"
            + "\r\n"
            + "4\r\n"
            + "01:02:05,000 --> 01:02:06,000\r\n"
            + "the end\r\n";

    private static final String REEL_TWO = "1\n00:00:01,000 --> 00:00:02,000\nsomeone else's reel\n";

    @After
    public void tearDown() {
        Captions.uri = null;
        ReelTranscript.forgetForTests();
        Settings.TRANSCRIPT_IN_REEL_MENU.resetToDefault();
        HookStatus.clear();
        Utils.setActivity(null);
    }

    /** A reel's Media as the bridge reads it: the address of its caption file. */
    @Implements(value = InstagramMedia.class, isInAndroidSdk = false)
    public static class Captions {
        static String uri;

        @Implementation protected static String subtitlesUri(Object media) { return uri; }
    }

    /**
     * A SubRip file comes out by the time each line starts, without its markup, its entities read,
     * a cue's lines joined, and a line the rolling captions say twice in a row shown once.
     */
    @Test
    public void aSubRipFileComesOutInOrderWithoutMarkupAndSaidOnce() {
        assertEquals("0:00  hi & welcome\n0:04  then we went to the lake\n1:02:05  the end",
                ReelTranscript.transcript(ReelTranscript.cues(REEL_ONE)));
    }

    /** WebVTT reads the same way: its header, notes, cue names and cue settings are left out. */
    @Test
    public void aWebVttFileReadsTheSameWay() {
        String file = "WEBVTT\n\nNOTE made by the captions tool\n\nintro\n00:01.000 --> 00:02.500 align:start position:10%\n"
                + "<v Sam>Good &lt;morning&gt;</v>\n\n00:12.250 --> 00:14.000\nsee you\n";
        List<ReelTranscript.Cue> cues = ReelTranscript.cues(file);
        assertEquals(2, cues.size());
        assertEquals(1000, cues.get(0).start);
        assertEquals("0:01  Good <morning>\n0:12  see you", ReelTranscript.transcript(cues));
        assertEquals(-1, ReelTranscript.millis("not a time"));
        assertTrue("a file with no cues has nothing to show", ReelTranscript.cues("WEBVTT\n\n").isEmpty());
    }

    /**
     * The row shows the file of the reel the menu belongs to, never the one the player loaded ahead
     * for the next reel, with each line's time and Copy all. A host change keeps the file, since Meta's
     * servers hand one address to another, but an address told apart only by its query doesn't match.
     */
    @Test
    public void theRowShowsTheFileOfItsOwnReelWithCopyAll() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Settings.TRANSCRIPT_IN_REEL_MENU.save(true);
        loaded(REEL_ONE, HOST_A + PATH + "?efg=one&oh=00_x");
        loaded(REEL_TWO, HOST_A + "/o1/v/t2/f2/m69/AQN_reel_two.srt?efg=two");

        Captions.uri = HOST_B + PATH + "?efg=one&oh=00_y";
        Object reel = new Object();
        assertTrue(ReelTranscript.fits(reel));
        ReelTranscript.open(activity, reel);

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("no transcript window", dialog);
        assertEquals("Transcript", String.valueOf(Shadows.shadowOf(dialog).getTitle()));
        String expected = "0:00  hi & welcome\n0:04  then we went to the lake\n1:02:05  the end";
        assertEquals(expected, textIn(dialog.getWindow().getDecorView()).getText().toString());
        assertEquals("Copy all", dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals(expected, String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText()));
        String report = String.valueOf(HookStatus.report());
        assertTrue(report, report.contains(ReelTranscript.COUNT_KEPT + " 2"));
        assertTrue(report, report.contains(ReelTranscript.COUNT_SHOWN + " 1"));

        ShadowAlertDialog.reset();
        Captions.uri = "https://scontent.cdninstagram.com/v/subtitles?id=3";
        loaded(REEL_TWO, "https://scontent.cdninstagram.com/v/subtitles?id=2");
        ReelTranscript.open(activity, reel);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a file told apart by its query alone matched another", null, ShadowAlertDialog.getLatestAlertDialog());
        assertEquals("Turn on captions first.", String.valueOf(ShadowToast.getTextOfLatestToast()));
    }

    /**
     * With no caption file loaded for the reel, the row says to turn captions on first. Off, nothing
     * the player loads is kept and no reel gets the row, and neither does a reel without captions.
     */
    @Test
    public void withNoCaptionsLoadedTheRowSaysToTurnThemOn() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String address = HOST_A + PATH;
        Captions.uri = address;
        Object reel = new Object();
        assertFalse("Transcript in the reel menu starts off", ReelTranscript.fits(reel));
        loaded(REEL_ONE, address);

        Settings.TRANSCRIPT_IN_REEL_MENU.save(true);
        assertTrue(ReelTranscript.fits(reel));
        ReelTranscript.open(activity, reel);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a file loaded while off was kept", null, ShadowAlertDialog.getLatestAlertDialog());
        assertEquals("Turn on captions first.", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertTrue(String.valueOf(HookStatus.report()).contains(ReelTranscript.COUNT_NONE + " 1"));

        loaded("not captions at all", address);
        ReelTranscript.open(activity, reel);
        assertEquals(null, ShadowAlertDialog.getLatestAlertDialog());

        Captions.uri = " ";
        assertFalse("a reel without captions gets no row", ReelTranscript.fits(reel));
        Captions.uri = null;
        assertFalse(ReelTranscript.fits(reel));
        assertFalse(ReelTranscript.fits(null));
    }

    /**
     * Nothing here opens a network connection: the transcript is built from the file the player
     * already read. A connection asks the proxy selector first, which fails the test, and the class
     * names nothing a fetch is made with.
     */
    @Test
    public void theTranscriptOpensNoNetworkConnection() throws IOException {
        ProxySelector saved = ProxySelector.getDefault();
        StringBuilder asked = new StringBuilder();
        try {
            ProxySelector.setDefault(new ProxySelector() {
                @Override
                public List<Proxy> select(URI uri) {
                    asked.append(uri).append('\n');
                    throw new AssertionError("a network connection to " + uri);
                }

                @Override
                public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                }
            });
            Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
            Settings.TRANSCRIPT_IN_REEL_MENU.save(true);
            Object reel = new Object();
            Captions.uri = HOST_A + PATH;
            ReelTranscript.open(activity, reel);
            loaded(REEL_ONE, HOST_A + PATH);
            assertTrue(ReelTranscript.fits(reel));
            ReelTranscript.open(activity, reel);
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        } finally {
            ProxySelector.setDefault(saved);
        }
        assertEquals("", asked.toString());
        assertFalse(String.valueOf(HookStatus.report()), String.valueOf(HookStatus.report()).contains("threw"));

        String constants = classBytes(ReelTranscript.class).toLowerCase(Locale.ROOT);
        for (String fetch : new String[] {"java/net/", "javax/net/", "okhttp", "cronet", "openconnection", "httpurlconnection",
                "downloadmanager", "download/mediasave", "download/downloader", "download/dashsave", "whisper"}) {
            if (constants.contains(fetch)) fail("ReelTranscript names " + fetch);
        }
    }

    /** Hands [file] to the patch's entry as the player does, from [address] as an android.net.Uri. */
    private static void loaded(String file, String address) {
        byte[] bytes = file.getBytes(StandardCharsets.UTF_8);
        byte[] buffer = new byte[bytes.length + 16];
        System.arraycopy(bytes, 0, buffer, 0, bytes.length);
        ReelTranscript.loaded(buffer, bytes.length, Uri.parse(address));
    }

    private static TextView textIn(View root) {
        if (root instanceof TextView && ((TextView) root).isTextSelectable()) return (TextView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = textIn(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The class file of [type], its constant pool readable as Latin-1 text. */
    private static String classBytes(Class<?> type) throws IOException {
        String name = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(name)) {
            assertNotNull(name, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int read; (read = in.read(chunk)) > 0; ) out.write(chunk, 0, read);
            return new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
        }
    }
}
