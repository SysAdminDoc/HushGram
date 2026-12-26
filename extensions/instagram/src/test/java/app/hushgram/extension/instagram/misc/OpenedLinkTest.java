/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicLong;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** Which links name a post, and how long the filters leave that post in. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class OpenedLinkTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A media pk and the shortcode Instagram writes for it. */
    private static final String PK = "3456789012345678901";
    private static final String ID = PK + "_25025320";
    private static final String CODE = OpenedLink.codeOfId(PK);

    private final AtomicLong now = new AtomicLong(1_000L);

    @Before
    public void start() {
        OpenedLink.useForTests(media -> (String) media, now::get);
        HookStatus.clear();
    }

    @After
    public void restore() {
        OpenedLink.useForTests(null, null);
        Settings.HIDE_REELS_TAB.resetToDefault();
        HookStatus.clear();
    }

    /** A code is the media pk in the URL alphabet, most significant letter first. */
    @Test
    public void aCodeIsThePkInTheUrlAlphabet() {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        BigInteger value = BigInteger.ZERO;
        for (char letter : CODE.toCharArray()) {
            value = value.multiply(BigInteger.valueOf(64)).add(BigInteger.valueOf(alphabet.indexOf(letter)));
        }
        assertEquals(new BigInteger(PK), value);
        assertEquals(11, CODE.length());
        assertEquals(CODE, OpenedLink.codeOfId(ID));
        assertEquals("B", OpenedLink.codeOfId("1"));
        assertEquals("BA", OpenedLink.codeOfId("64"));
        assertNull(OpenedLink.codeOfId("12a"));
        assertNull(OpenedLink.codeOfId("0"));
        assertNull(OpenedLink.codeOfId("99999999999999999999"));
        assertNull(OpenedLink.codeOfId(""));
    }

    /** Web links name the post after p, reel, reels or tv, also behind a name, on Instagram's hosts only. */
    @Test
    public void webLinksNameThePostTheyOpen() {
        assertEquals(CODE, code("https://www.instagram.com/reel/" + CODE + "/?igsh=abc"));
        assertEquals(CODE, code("https://instagram.com/p/" + CODE));
        assertEquals(CODE, code("https://m.instagram.com/reels/" + CODE + "/"));
        assertEquals(CODE, code("https://www.instagram.com/someone/p/" + CODE + "/"));
        assertEquals(CODE, code("http://instagr.am/tv/" + CODE));
        assertEquals(CODE, code("HTTPS://WWW.INSTAGRAM.COM/reel/" + CODE));
        assertNull("a share link's code only the server reads", code("https://www.instagram.com/share/reel/BAabcdefghijk"));
        assertNull("a profile", code("https://www.instagram.com/someone/"));
        assertNull("a sound page", code("https://www.instagram.com/reels/audio/123456/"));
        assertNull("another host", code("https://example.com/reel/" + CODE));
        assertNull("no code", code("https://www.instagram.com/reel/"));
        assertNull(code("mailto:someone@example.com"));
        assertNull(OpenedLink.codeIn(null));
    }

    /** Instagram's own links name the post by its short_url, media_id or, for media and clips_home, id. */
    @Test
    public void appLinksNameThePostTheyOpen() {
        assertEquals(CODE, code("instagram://clips_home?short_url=" + CODE));
        assertEquals(CODE, code("instagram://clips_home?media_id=" + ID));
        assertEquals(CODE, code("instagram://clips_home?id=" + ID));
        assertEquals(CODE, code("instagram://media?id=" + ID));
        assertNull("a place's id isn't a post's", code("instagram://location?id=" + PK));
        assertNull(code("instagram://clips_home"));
    }

    /** A private post's link carries a longer code that starts with the post's own. */
    @Test
    public void aLongerPrivateCodeNamesThePostItStartsWith() {
        assertTrue(OpenedLink.names(CODE, CODE));
        assertTrue(OpenedLink.names(CODE + "abcdefghijklmnopqrstuvwxyz12", CODE));
        String other = CODE.substring(0, 10) + (CODE.charAt(10) == 'A' ? 'B' : 'A');
        assertFalse(OpenedLink.names(CODE, other));
        assertFalse(OpenedLink.names(other + "abcdefghijklmnopqrstuvwxyz12", CODE));
        assertFalse(OpenedLink.names(CODE, OpenedLink.codeOfId("3456789012345678902")));
        assertFalse("a code too short to tell", OpenedLink.names("BAAAAAAAAAA", "BAA"));
        assertFalse(OpenedLink.names(CODE, null));
    }

    /** The linked post is left in for two minutes, and no other post is. */
    @Test
    public void theLinkedPostIsLeftInForTwoMinutes() {
        OpenedLink.openForTests(Uri.parse("https://www.instagram.com/reel/" + CODE + "/"));

        assertTrue(OpenedLink.active());
        assertTrue(OpenedLink.keeps(ID, "route", "filter"));
        assertTrue(OpenedLink.keepsId(PK, "route", "filter"));
        assertFalse("another post", OpenedLink.keeps("3456789012345678902_25025320", "route", "filter"));
        assertFalse(OpenedLink.keeps(null, "route", "filter"));

        now.addAndGet(OpenedLink.KEEP_MS);
        assertTrue(OpenedLink.keeps(ID, "route", "filter"));
        now.incrementAndGet();
        assertFalse(OpenedLink.active());
        assertFalse(OpenedLink.keeps(ID, "route", "filter"));
        assertFalse(OpenedLink.keepsId(PK, "route", "filter"));
    }

    /** The launcher's link is read from its intent, and a link to no post forgets the last one. */
    @Test
    public void theLauncherHandsOverItsLink() {
        OpenedLink.launched(launcher("https://www.instagram.com/p/" + CODE + "/"));
        assertTrue(OpenedLink.keeps(ID, "route", "filter"));

        OpenedLink.launched(launcher("https://www.instagram.com/someone/"));
        assertFalse(OpenedLink.active());
        assertFalse(OpenedLink.keeps(ID, "route", "filter"));

        OpenedLink.launched(null);
        assertFalse(OpenedLink.active());
    }

    /**
     * A story's web link names the story by its whole pk, and keeps that story only: no other story,
     * a shorter pk whose code starts the same among them, and no post or reel. A highlight's link
     * names none.
     */
    @Test
    public void aStoryLinkKeepsThatStoryOnly() {
        assertEquals(CODE, story("https://www.instagram.com/stories/someone/" + PK + "/?igsh=abc"));
        assertEquals(CODE, story("https://instagram.com/stories/someone/" + PK));
        assertNull("a highlight", story("https://www.instagram.com/stories/highlights/" + PK + "/"));
        assertNull("an account's stories", story("https://www.instagram.com/stories/someone/"));
        assertNull("a code isn't a story's pk", story("https://www.instagram.com/stories/someone/" + CODE + "/"));
        assertNull("another host", story("https://example.com/stories/someone/" + PK + "/"));
        assertNull("a post", story("https://www.instagram.com/p/" + CODE + "/"));
        assertNull(OpenedLink.storyCodeIn(null));

        OpenedLink.launched(launcher("https://www.instagram.com/stories/someone/" + PK + "/"));
        assertTrue(OpenedLink.keepsStory(ID, "route", "filter"));
        assertFalse("another story", OpenedLink.keepsStory("3456789012345678902_25025320", "route", "filter"));
        String shorter = String.valueOf(Long.parseLong(PK) / 64);
        assertEquals(CODE.substring(0, 10), OpenedLink.codeOfId(shorter));
        assertFalse("a shorter pk whose code starts the same", OpenedLink.keepsStory(shorter, "route", "filter"));
        assertFalse(OpenedLink.keepsStory(null, "route", "filter"));
        assertFalse("a story's link keeps no post or reel", OpenedLink.keeps(ID, "route", "filter"));
        assertFalse(OpenedLink.keepsId(PK, "route", "filter"));
        assertFalse(OpenedLink.active());

        now.addAndGet(OpenedLink.KEEP_MS + 1);
        assertFalse(OpenedLink.keepsStory(ID, "route", "filter"));

        OpenedLink.launched(launcher("https://www.instagram.com/p/" + CODE + "/"));
        assertTrue(OpenedLink.keeps(ID, "route", "filter"));
        assertFalse("a post's link keeps no story", OpenedLink.keepsStory(ID, "route", "filter"));
    }

    /**
     * With Hide the Reels tab on, a clips_home link naming a reel opens it over Home, the answer
     * Instagram gives a link whose reel opens there. Off, or for a link naming no reel, the answer
     * stays. The reel is kept either way.
     */
    @Test
    public void aReelLinkOpensOverHomeWhileTheReelsTabIsHidden() {
        Uri link = Uri.parse("instagram://clips_home?short_url=" + CODE);
        assertEquals(1, OpenedLink.inTab(1, link));
        assertTrue(OpenedLink.keeps(ID, "route", "filter"));

        Settings.HIDE_REELS_TAB.save(true);
        assertEquals(0, OpenedLink.inTab(1, link));
        assertEquals(0, OpenedLink.inTab(0, link));
        assertEquals(0, OpenedLink.inTab(1, Uri.parse("instagram://clips_home?media_list=" + ID)));
        assertEquals("a link to the tab itself", 1, OpenedLink.inTab(1, Uri.parse("instagram://clips_home")));
        assertEquals(1, OpenedLink.inTab(1, null));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("reel links opened over Home"));
    }

    private static String code(String link) {
        return OpenedLink.codeIn(Uri.parse(link));
    }

    private static String story(String link) {
        return OpenedLink.storyCodeIn(Uri.parse(link));
    }

    private static Activity launcher(String link) {
        return Robolectric.buildActivity(Activity.class, new Intent(Intent.ACTION_VIEW, Uri.parse(link))).create().get();
    }
}
