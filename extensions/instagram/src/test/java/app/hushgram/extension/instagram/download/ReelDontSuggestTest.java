/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Don't suggest posts from this account in the reel menu (#1077): a tap on our row turns it into
 * Not interested, and the sheet that follows within the window is answered with its author option
 * through the sheet's own pick handler, once, instead of showing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelDontSuggestTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Options named like the menu's, ours among them. */
    private enum Option { HUSHGRAM_DONT_SUGGEST, SEE_FEWER, DOWNLOAD }

    /** One of the sheet's answers. */
    private static final class Answer {
        final String id;

        Answer(String id) {
            this.id = id;
        }
    }

    private final ReelDontSuggest.Bridge original = ReelDontSuggest.bridge;
    private final List<String> picked = new ArrayList<>();
    private List<?> answers = Arrays.asList(new Answer("not_relevant"), new Answer(ReelDontSuggest.AUTHOR), new Answer("uncomfortable"));
    private final Object listener = new Object();
    private final Object dict = new Object();
    private boolean throwing;

    @Before public void setUp() {
        ReelDontSuggest.resetForTests();
        ReelDontSuggest.nowForTests = 1_000L;
        HookStatus.clear();
        ReelDontSuggest.bridge = new ReelDontSuggest.Bridge() {
            @Override public List<?> options(Object from) {
                if (throwing) throw new IllegalStateException("sheet moved");
                assertTrue("handed the sheet's dict", from == dict);
                return answers;
            }

            @Override public String id(Object option) {
                return ((Answer) option).id;
            }

            @Override public void choose(Object to, Object from, Object option) {
                assertTrue("handed the sheet's own handler", to == listener);
                assertTrue("with its dict", from == dict);
                picked.add(((Answer) option).id);
            }
        };
    }

    @After public void tearDown() {
        ReelDontSuggest.bridge = original;
        ReelDontSuggest.resetForTests();
        Settings.REEL_DONT_SUGGEST.resetToDefault();
        HookStatus.clear();
    }

    @Test public void aTapOnOurRowAnswersTheNextSheetWithTheAuthorOption() {
        assertTrue("our row runs as Not interested", ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST));
        ReelDontSuggest.nowForTests = 1_000L + ReelDontSuggest.WINDOW_MS;
        assertTrue("the sheet isn't shown", ReelDontSuggest.pick(listener, dict));
        assertEquals(Arrays.asList(ReelDontSuggest.AUTHOR), picked);
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelDontSuggest.COUNT_PICKED));
    }

    @Test public void aTapIsAnsweredOnce() {
        ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST);
        assertTrue(ReelDontSuggest.pick(listener, dict));
        assertFalse("the next sheet shows", ReelDontSuggest.pick(listener, dict));
        assertEquals(1, picked.size());
    }

    @Test public void otherRowsLeaveTheSheetAlone() {
        for (Object option : new Object[]{Option.SEE_FEWER, Option.DOWNLOAD, "HUSHGRAM_DONT_SUGGEST", null}) {
            assertFalse(String.valueOf(option), ReelDontSuggest.asked(option));
        }
        assertFalse("Not interested's own sheet shows", ReelDontSuggest.pick(listener, dict));
        assertTrue(picked.isEmpty());
    }

    @Test public void aSheetPastTheWindowShowsAndTheTapIsSpent() {
        ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST);
        ReelDontSuggest.nowForTests = 1_001L + ReelDontSuggest.WINDOW_MS;
        assertFalse(ReelDontSuggest.pick(listener, dict));
        ReelDontSuggest.nowForTests = 1_000L;
        assertFalse("a late sheet never takes it", ReelDontSuggest.pick(listener, dict));
        assertTrue(picked.isEmpty());
    }

    @Test public void aSheetWithoutTheAuthorOptionShowsAsInstagramHasIt() {
        answers = Arrays.asList(new Answer("not_relevant"), null, new Answer("uncomfortable"));
        ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST);
        assertFalse(ReelDontSuggest.pick(listener, dict));
        assertTrue(picked.isEmpty());
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelDontSuggest.COUNT_NO_AUTHOR));

        answers = null;
        ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST);
        assertFalse("a build whose stub went unwritten shows the sheet", ReelDontSuggest.pick(listener, dict));
    }

    @Test public void aSheetThatThrowsShowsAndIsReported() {
        throwing = true;
        ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST);
        assertFalse(ReelDontSuggest.pick(listener, dict));
        assertFalse("reported, not thrown", HookStatus.report().isEmpty());
    }

    /** With the switch turned off while the menu was open, a tap on our row still never runs as Download. */
    @Test public void ourRowIsNeverDownloadEvenWithTheSwitchOff() {
        Settings.REEL_DONT_SUGGEST.save(false);
        assertTrue(ReelDontSuggest.asked(Option.HUSHGRAM_DONT_SUGGEST));
        assertFalse(ReelDontSuggest.on());
        Settings.REEL_DONT_SUGGEST.save(true);
        assertTrue(ReelDontSuggest.on());
    }

    /** As built, the menu's bridges add nothing, so the row is offered without a throw. */
    @Test public void theRowIsOfferedOnlyWithTheSwitchOnAndNeverThrows() {
        ReelDontSuggest.row(new Object(), null, new Object(), new Object());
        assertTrue("off, nothing is asked", HookStatus.report().isEmpty());
        Settings.REEL_DONT_SUGGEST.save(true);
        ReelDontSuggest.row(new Object(), null, new Object(), new Object());
        assertEquals("Don't suggest posts from this account", ReelDontSuggest.label());
    }

    @Test public void theRowTakesAPersonWithAMinusElseNotInterestedsEye() {
        assertArrayEquals(ReelDontSuggest.ICON_NAMES, ReelDownload.iconsOf(ReelDontSuggest.OPTION));
        assertEquals("instagram_user_unfollow_outline_24", ReelDontSuggest.ICON_NAMES[0]);
        assertEquals(ReelNotInterestedButton.ICON_NAMES[0], ReelDontSuggest.ICON_NAMES[1]);
    }
}
