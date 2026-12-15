/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;

import java.time.Duration;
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
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Translate comments automatically (#920): which comments are asked for, one at a time and at most
 * one a second, never twice, never while the switch is off, and never one in a language left alone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AutoTranslateTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Instagram's comment translation state, by the names the patch reads. */
    enum State { SHOW_ORIGINAL, LOADING, SHOW_TRANSLATION, RETRY_TRANSLATION }

    static final class Comment {
        final String id;
        final String text;
        String second = "post";
        State state = State.SHOW_ORIGINAL;
        boolean offered = true;

        Comment(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    static final class Row {
        final Comment comment;

        Row(Comment comment) {
            this.comment = comment;
        }
    }

    /** The header at the top of the comments, with the post's caption, handed over like a comment row. */
    static final class Header {
        final Comment caption;

        Header(Comment caption) {
            this.caption = caption;
        }
    }

    /** Instagram's feed caption translation state, by its own names. */
    enum CaptionState { Original, Translated, Loading, PartiallyTranslated }

    /**
     * The See translation link under a feed post's caption, made with the state it shows. Instagram
     * makes a new one when the state changes. The patch hands it over as both row and caption.
     */
    static final class Link {
        final String post;
        final String text;
        final CaptionState state;

        Link(String post, CaptionState state) {
            this.post = post;
            this.text = "The caption of " + post + " written in some language or other";
            this.state = state;
        }
    }

    /** Instagram's side: a translate asked moves the comment to LOADING, as a tap on See translation does. */
    static class Instagram implements AutoTranslate.Reads {
        final List<String> asked = new ArrayList<>();
        final List<Long> askedAt = new ArrayList<>();
        int textReads;

        @Override public Object comment(Object row) {
            if (row instanceof Link) return row;
            return row instanceof Row ? ((Row) row).comment : row instanceof Header ? ((Header) row).caption : null;
        }
        @Override public Object state(Object comment) {
            if (comment instanceof Link) return ((Link) comment).state;
            return ((Comment) comment).offered ? ((Comment) comment).state : null;
        }
        @Override public String first(Object comment) {
            return comment instanceof Link ? ((Link) comment).post : ((Comment) comment).id;
        }
        @Override public String second(Object comment) { return comment instanceof Link ? null : ((Comment) comment).second; }
        @Override public String text(Object comment) {
            textReads++;
            return comment instanceof Link ? ((Link) comment).text : ((Comment) comment).text;
        }

        @Override public int translate(Object row) {
            if (row instanceof Link) {
                Link link = (Link) row;
                if (link.state != CaptionState.Original) return 0;
                asked.add(link.post);
                askedAt.add(SystemClock.uptimeMillis());
                return 1;
            }
            Comment comment = (Comment) comment(row);
            if (!comment.offered || comment.state != State.SHOW_ORIGINAL) return 0;
            asked.add(comment.id);
            askedAt.add(SystemClock.uptimeMillis());
            comment.state = State.LOADING;
            return 1;
        }
    }

    private Instagram instagram;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.resetToDefault();
        HookStatus.clear();
        AutoTranslate.resetForTests();
        instagram = new Instagram();
        AutoTranslate.reads = instagram;
    }

    @After
    public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        AutoTranslate.resetForTests();
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static Row row(String id) {
        return new Row(new Comment(id, "Comment " + id + " written in some language or other"));
    }

    /** Runs what the main thread has due now, and what the background hands back, until it's quiet. */
    private static void settle() throws Exception {
        for (int i = 0; i < 6; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Utils.awaitBackgroundTasksForTests();
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void later(long millis) throws Exception {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
        settle();
    }

    /** Instagram draws the row again with what the translate brought back. */
    private static void answered(Row row, State state) {
        row.comment.state = state;
        AutoTranslate.shown(row);
    }

    private static void answered(Header header, State state) {
        header.caption.state = state;
        AutoTranslate.shown(header);
    }

    /** Off to start: nothing is noted or asked, and the hook still says it ran. */
    @Test
    public void offToStartNothingIsAsked() throws Exception {
        assertEquals(Boolean.FALSE, Settings.AUTO_TRANSLATE_COMMENTS.defaultValue);
        assertEquals("", Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.defaultValue);
        AutoTranslate.shown(row("a"));
        AutoTranslate.shown(row("b"));
        later(5000);
        assertEquals(Collections.emptyList(), instagram.asked);
        synchronized (AutoTranslate.LINE) {
            assertTrue(AutoTranslate.LINE.waiting.isEmpty());
            assertTrue(AutoTranslate.LINE.done.isEmpty());
        }
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(FamilyNames.COMMENT_TRANSLATE));
        assertFalse(report, report.contains(AutoTranslate.COUNT_ASKED));
    }

    /** One comment at a time: the next waits for the last one's answer, and then a second after the last ask. */
    @Test
    public void oneAtATimeAndAtMostOneASecond() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row a = row("a");
        Row b = row("b");
        Row c = row("c");
        AutoTranslate.shown(a);
        AutoTranslate.shown(b);
        AutoTranslate.shown(c);
        settle();
        assertEquals(Collections.singletonList("a"), instagram.asked);

        AutoTranslate.shown(a);
        later(3000);
        assertEquals("a drawn again while loading still holds the line", Collections.singletonList("a"), instagram.asked);

        answered(a, State.SHOW_TRANSLATION);
        settle();
        later(1000);
        assertEquals(Arrays.asList("a", "b"), instagram.asked);
        answered(b, State.SHOW_TRANSLATION);
        settle();
        assertEquals("not sooner than a second after b", Arrays.asList("a", "b"), instagram.asked);
        later(1000);
        assertEquals(Arrays.asList("a", "b", "c"), instagram.asked);
        for (int i = 1; i < instagram.askedAt.size(); i++) {
            assertTrue(instagram.askedAt.toString(), instagram.askedAt.get(i) - instagram.askedAt.get(i - 1) >= AutoTranslate.GAP_MILLIS);
        }
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AutoTranslate.COUNT_ASKED));
    }

    /** An answer that never shows holds the line for {@link AutoTranslate#WAIT_MILLIS} at most. */
    @Test
    public void anAnswerThatNeverShowsHoldsTheLineForAWhileOnly() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row a = row("a");
        Row b = row("b");
        AutoTranslate.shown(a);
        AutoTranslate.shown(b);
        settle();
        assertEquals(Collections.singletonList("a"), instagram.asked);
        later(AutoTranslate.WAIT_MILLIS - 1500);
        assertEquals(Collections.singletonList("a"), instagram.asked);
        AutoTranslate.shown(b);
        later(2000);
        assertEquals(Arrays.asList("a", "b"), instagram.asked);
    }

    /** A comment is asked for once: See original, a failed translation or a tap of its own never bring it back. */
    @Test
    public void neverTheSameCommentTwice() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row a = row("a");
        AutoTranslate.shown(a);
        settle();
        answered(a, State.SHOW_TRANSLATION);
        answered(a, State.SHOW_ORIGINAL);
        later(5000);
        assertEquals(Collections.singletonList("a"), instagram.asked);

        Row failed = row("failed");
        AutoTranslate.shown(failed);
        settle();
        answered(failed, State.RETRY_TRANSLATION);
        answered(failed, State.SHOW_ORIGINAL);
        later(5000);
        assertEquals(Arrays.asList("a", "failed"), instagram.asked);

        Row tapped = row("tapped");
        tapped.comment.state = State.SHOW_TRANSLATION;
        AutoTranslate.shown(tapped);
        answered(tapped, State.SHOW_ORIGINAL);
        later(5000);
        assertEquals("translated by a tap first", Arrays.asList("a", "failed"), instagram.asked);

        Row again = new Row(new Comment("a", "the same comment on a new row"));
        AutoTranslate.shown(again);
        later(5000);
        assertEquals("the same IDs on another row", Arrays.asList("a", "failed"), instagram.asked);
    }

    /** A build that keeps the state as its boxed number asks and waits the same way, and never twice. */
    @Test
    public void numberedStatesAreAskedLikeNamedOnes() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        AutoTranslate.reads = new Instagram() {
            @Override public Object state(Object comment) {
                Object state = super.state(comment);
                return state instanceof State ? Integer.valueOf(((State) state).ordinal()) : state;
            }
        };
        Instagram numbered = (Instagram) AutoTranslate.reads;
        Row a = row("a");
        Row b = row("b");
        Row tapped = row("tapped");
        tapped.comment.state = State.SHOW_TRANSLATION;
        AutoTranslate.shown(tapped);
        AutoTranslate.shown(a);
        AutoTranslate.shown(b);
        settle();
        assertEquals(Collections.singletonList("a"), numbered.asked);
        later(3000);
        assertEquals("a loading holds the line", Collections.singletonList("a"), numbered.asked);
        answered(a, State.SHOW_TRANSLATION);
        settle();
        later(1000);
        assertEquals(Arrays.asList("a", "b"), numbered.asked);
        answered(b, State.SHOW_TRANSLATION);
        answered(a, State.SHOW_ORIGINAL);
        answered(tapped, State.SHOW_ORIGINAL);
        later(5000);
        assertEquals(Arrays.asList("a", "b"), numbered.asked);
    }

    /** A comment Instagram doesn't offer to translate, or a row that isn't a comment's, is left as it is. */
    @Test
    public void onlyCommentsInstagramOffersToTranslate() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row mine = row("mine");
        mine.comment.offered = false;
        AutoTranslate.shown(mine);
        AutoTranslate.shown(new Object());
        AutoTranslate.shown(null);
        AutoTranslate.shown(new Row(new Comment(null, "no ID")));
        later(5000);
        assertEquals(Collections.emptyList(), instagram.asked);
    }

    /** Only what showed lately waits: the twelve shown last, and none shown more than half a minute ago. */
    @Test
    public void onlyWhatShowedLatelyWaits() {
        AutoTranslate.Line line = new AutoTranslate.Line();
        for (int i = 0; i < AutoTranslate.MAX_WAITING + 2; i++) {
            assertTrue(line.seen("k" + i, AutoTranslate.ORIGINAL, new Object(), "text", 1000));
        }
        assertEquals(AutoTranslate.MAX_WAITING, line.waiting.size());
        assertFalse("the first two shown went", line.waiting.containsKey("k0") || line.waiting.containsKey("k1"));
        assertFalse("shown again, nothing new", line.seen("k5", AutoTranslate.ORIGINAL, new Object(), "text", 1000));
        assertNull(line.next(1000 + AutoTranslate.STALE_MILLIS + 1));
        assertTrue(line.waiting.isEmpty());
        assertEquals(-1, line.delay(1000 + AutoTranslate.STALE_MILLIS + 1));
    }

    /** The oldest waiting goes first, and one not asked after all frees the line at once. */
    @Test
    public void theOldestGoesFirstAndANotAskedOneFreesTheLine() {
        AutoTranslate.Line line = new AutoTranslate.Line();
        line.seen("a", AutoTranslate.ORIGINAL, new Object(), "text", 1000);
        line.seen("b", AutoTranslate.ORIGINAL, new Object(), "text", 1001);
        AutoTranslate.Waiting first = line.next(2000);
        assertEquals("a", first.key);
        assertNull("one is out", line.next(2000));
        assertTrue(line.delay(2000) > 0);
        line.notAsked("a");
        assertEquals("b", line.next(2000).key);
        assertTrue("a stays done", line.done.containsKey("a"));
    }

    /** Turned off while comments wait, the line empties and nothing more is asked. */
    @Test
    public void turnedOffWhileWaitingStops() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row a = row("a");
        Row b = row("b");
        AutoTranslate.shown(a);
        AutoTranslate.shown(b);
        settle();
        Settings.AUTO_TRANSLATE_COMMENTS.save(false);
        answered(a, State.SHOW_TRANSLATION);
        later(5000);
        assertEquals(Collections.singletonList("a"), instagram.asked);
        synchronized (AutoTranslate.LINE) {
            assertFalse(AutoTranslate.LINE.pumping);
        }
    }

    /** Paused, or before the settings are read, nothing is asked. */
    @Test
    public void pausedAndUnreadyAskNothing() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AutoTranslate.shown(row("a"));
        later(3000);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> AutoTranslate.shown(row("b")));
        later(3000);
        assertEquals(Collections.emptyList(), instagram.asked);
    }

    /** A comment surely in a listed language keeps its text, and doesn't cost the next one its second. */
    @Test
    public void aListedLanguageIsLeftAlone() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.save("Spanish");
        List<String> checked = Collections.synchronizedList(new ArrayList<>());
        AutoTranslate.languages = (text, listed) -> {
            assertFalse("read off the main thread", Utils.isCurrentlyOnMainThread());
            checked.add(listed + ": " + text);
            return text.startsWith("Hola");
        };
        Row spanish = new Row(new Comment("es", "Hola amigos, que tal la tarde"));
        Row french = new Row(new Comment("fr", "Bonjour les amis, belle soirée"));
        AutoTranslate.shown(spanish);
        AutoTranslate.shown(french);
        settle();
        assertEquals(Collections.singletonList("fr"), instagram.asked);
        assertEquals(Arrays.asList("Spanish: Hola amigos, que tal la tarde", "Spanish: Bonjour les amis, belle soirée"), checked);
        assertEquals(State.SHOW_ORIGINAL, spanish.comment.state);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AutoTranslate.COUNT_LEFT));

        AutoTranslate.shown(spanish);
        later(5000);
        assertEquals("checked once", 2, checked.size());
    }

    /** With no languages listed, the classifier isn't asked at all. */
    @Test
    public void noListNoLanguageCheck() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        List<String> checked = Collections.synchronizedList(new ArrayList<>());
        AutoTranslate.languages = (text, listed) -> {
            checked.add(text);
            return true;
        };
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.save(" \n ");
        AutoTranslate.shown(row("a"));
        settle();
        assertEquals(Collections.singletonList("a"), instagram.asked);
        assertEquals(Collections.emptyList(), checked);
    }

    /** A language check that throws lets the comment be translated, and says so. */
    @Test
    public void aThrowingLanguageCheckTranslates() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.save("es");
        AutoTranslate.languages = (text, listed) -> {
            throw new IllegalStateException("no classifier");
        };
        AutoTranslate.shown(row("a"));
        settle();
        assertEquals(Collections.singletonList("a"), instagram.asked);
        String missing = HookStatus.missing(FamilyNames.COMMENT_TRANSLATE).toString();
        assertTrue(missing, missing.contains("'" + AutoTranslate.ASK + "'"));
    }

    /** A row whose translate doesn't ask frees the line for the next comment at once. */
    @Test
    public void aRowThatDoesntAskFreesTheLine() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Row gone = row("gone");
        Row next = row("next");
        AutoTranslate.shown(gone);
        AutoTranslate.shown(next);
        gone.comment.state = State.LOADING;
        settle();
        assertEquals(Collections.singletonList("next"), instagram.asked);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AutoTranslate.COUNT_NOT_ASKED));
    }

    /** Anything Instagram's side throws leaves the comment as it is and says the hook threw. */
    @Test
    public void aThrowingReadIsReported() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        AutoTranslate.reads = new Instagram() {
            @Override public Object comment(Object row) {
                throw new IllegalStateException("the row changed");
            }
        };
        AutoTranslate.shown(row("a"));
        settle();
        String missing = HookStatus.missing(FamilyNames.COMMENT_TRANSLATE).toString();
        assertTrue(missing, missing.contains("'" + AutoTranslate.SHOWN + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /**
     * The caption at the top of the comments waits its turn on the same line as the comments: one
     * at a time, a second apart, once, and not while it's offered no translation. Its key is its
     * text, with no second string when the header hands over none.
     */
    @Test
    public void theCaptionTakesItsTurnWithTheComments() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Comment written = new Comment("A caption written in some language or other", "A caption written in some language or other");
        written.second = null;
        Header header = new Header(written);
        Row a = row("a");
        AutoTranslate.shown(header);
        AutoTranslate.shown(a);
        settle();
        assertEquals(Collections.singletonList(written.id), instagram.asked);
        answered(header, State.SHOW_TRANSLATION);
        settle();
        assertEquals(Collections.singletonList(written.id), instagram.asked);
        later(1000);
        assertEquals(Arrays.asList(written.id, "a"), instagram.asked);
        answered(a, State.SHOW_TRANSLATION);

        answered(header, State.SHOW_ORIGINAL);
        later(5000);
        assertEquals("See original on the caption stays put", Arrays.asList(written.id, "a"), instagram.asked);

        Comment notOffered = new Comment("Another caption", "Another caption");
        notOffered.offered = false;
        AutoTranslate.shown(new Header(notOffered));
        later(5000);
        assertEquals(Arrays.asList(written.id, "a"), instagram.asked);
    }

    /**
     * A feed caption's See translation link takes its turn on the same line, keyed by its post:
     * asked once through its own tap while it's made as Original, done once Instagram draws it as
     * Translated or PartiallyTranslated, and See original afterwards stays put. Drawn again while
     * it's out or done, it reads no text.
     */
    @Test
    public void aFeedCaptionsLinkTakesItsTurnByItsPost() throws Exception {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        Link written = new Link("post1", CaptionState.Original);
        Row a = row("a");
        AutoTranslate.shown(written);
        AutoTranslate.shown(written);
        AutoTranslate.shown(a);
        settle();
        assertEquals(Collections.singletonList("post1"), instagram.asked);
        int reads = instagram.textReads;
        AutoTranslate.shown(written);
        assertEquals("a link out reads no text", reads, instagram.textReads);

        AutoTranslate.shown(new Link("post1", CaptionState.Translated));
        later(1000);
        assertEquals(Arrays.asList("post1", "a"), instagram.asked);
        answered(a, State.SHOW_TRANSLATION);
        reads = instagram.textReads;
        AutoTranslate.shown(new Link("post1", CaptionState.Original));
        later(5000);
        assertEquals("See original on the caption stays put", Arrays.asList("post1", "a"), instagram.asked);
        assertEquals("a link done reads no text", reads, instagram.textReads);

        AutoTranslate.shown(new Link("post2", CaptionState.PartiallyTranslated));
        AutoTranslate.shown(new Link("post2", CaptionState.Original));
        later(5000);
        assertEquals("a caption shown partly translated is done", Arrays.asList("post1", "a"), instagram.asked);

        Settings.AUTO_TRANSLATE_COMMENTS.save(false);
        AutoTranslate.shown(new Link("post3", CaptionState.Original));
        later(5000);
        assertEquals("nothing with the switch off", Arrays.asList("post1", "a"), instagram.asked);
    }

    @Test
    public void aFeedCaptionsStatesReadAsAComments() {
        assertEquals(AutoTranslate.ORIGINAL, AutoTranslate.stateName("Original"));
        assertEquals(AutoTranslate.TRANSLATION, AutoTranslate.stateName("Translated"));
        assertEquals(AutoTranslate.TRANSLATION, AutoTranslate.stateName("PartiallyTranslated"));
        assertEquals("Loading", AutoTranslate.stateName("Loading"));
        assertEquals(AutoTranslate.ORIGINAL, AutoTranslate.stateName(AutoTranslate.ORIGINAL));
        assertEquals(AutoTranslate.RETRY, AutoTranslate.stateName(AutoTranslate.RETRY));
    }

    /** 459 keeps a comment's state as its boxed number, in the order the enum named them. */
    @Test
    public void aNumberedStateReadsAsItsName() {
        assertEquals(AutoTranslate.ORIGINAL, AutoTranslate.nameOf(0));
        assertEquals("LOADING", AutoTranslate.nameOf(1));
        assertEquals(AutoTranslate.TRANSLATION, AutoTranslate.nameOf(2));
        assertEquals(AutoTranslate.RETRY, AutoTranslate.nameOf(3));
        assertNull(AutoTranslate.nameOf(4));
        assertNull(AutoTranslate.nameOf(-1));
        assertNull(AutoTranslate.nameOf(null));
        assertNull(AutoTranslate.nameOf("SHOW_ORIGINAL"));
        assertEquals(AutoTranslate.ORIGINAL, AutoTranslate.nameOf(State.SHOW_ORIGINAL));
        assertEquals(AutoTranslate.TRANSLATION, AutoTranslate.nameOf(CaptionState.PartiallyTranslated));
    }

    /** The log names a comment or caption by a hash of its key, never by its text. */
    @Test
    public void theLogTagHidesTheText() {
        String key = AutoTranslate.keyOf("A caption written in some language", "1790000000000");
        assertEquals(AutoTranslate.tag(key), AutoTranslate.tag(AutoTranslate.keyOf("A caption written in some language", "1790000000000")));
        assertFalse(AutoTranslate.tag(key).contains("caption"));
        assertFalse(AutoTranslate.tag(key).contains("1790000000000"));
        assertFalse(AutoTranslate.tag(key).equals(AutoTranslate.tag(AutoTranslate.keyOf("Another caption", null))));
    }

    @Test
    public void aCommentsKeyIsItsTwoIds() {
        assertNull(AutoTranslate.keyOf(null, "post"));
        assertNull(AutoTranslate.keyOf("", "post"));
        assertEquals("a", AutoTranslate.keyOf("a", null));
        assertFalse(AutoTranslate.keyOf("a", "b").equals(AutoTranslate.keyOf("ab", "")));
    }
}
