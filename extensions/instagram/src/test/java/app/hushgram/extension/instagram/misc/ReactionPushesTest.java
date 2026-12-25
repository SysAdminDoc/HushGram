/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** Which pushes Mute reaction notifications (#1248) keeps out of the shade, and when it leaves every push alone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class ReactionPushesTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;

    private final Object shown = new Object();
    private final Object muted = new Object();

    /** Stands in for Instagram: the check is the push's category itself. */
    private final class Push implements ReactionPushes.Native {
        int asked;

        public String category(Object check) {
            asked++;
            return (String) check;
        }

        public Object suppressed() { return muted; }
    }

    @Before public void clear() {
        HookStatus.clear();
    }

    @Test public void aReactionsPushStaysOutOfTheShade() {
        assertSame(muted, ReactionPushes.result(shown, "direct_v2_user_reaction", ON, new Push()));
        assertEquals(1, HookStatus.count(FamilyNames.NOTIFICATION_GROUPS, ReactionPushes.MUTED));
    }

    @Test public void aLikeOnYourMessageStaysOutToo() {
        assertSame(muted, ReactionPushes.result(shown, "direct_v2_like", ON, new Push()));
    }

    @Test public void otherPushesShow() {
        for (String category : new String[] {"direct_v2_message", "direct_v2_delete_item", "like", "comment", "", "DIRECT_V2_LIKE"}) {
            assertSame(category, shown, ReactionPushes.result(shown, category, ON, new Push()));
        }
        assertEquals(0, HookStatus.count(FamilyNames.NOTIFICATION_GROUPS, ReactionPushes.MUTED));
    }

    @Test public void offEveryPushShowsWithoutReadingIt() {
        Push push = new Push();
        assertSame(shown, ReactionPushes.result(shown, "direct_v2_user_reaction", OFF, push));
        assertEquals(0, push.asked);
    }

    @Test public void aPushWithoutACategoryOrWithoutInstagramsAnswerShows() {
        assertSame(shown, ReactionPushes.result(shown, null, ON, new Push()));
        ReactionPushes.Native noAnswer = new ReactionPushes.Native() {
            public String category(Object check) { return "direct_v2_like"; }
            public Object suppressed() { return null; }
        };
        assertSame(shown, ReactionPushes.result(shown, "direct_v2_like", ON, noAnswer));
    }

    @Test public void aFailureShowsThePushAndIsReported() {
        ReactionPushes.Native broken = new ReactionPushes.Native() {
            public String category(Object check) { throw new IllegalStateException("the push went away"); }
            public Object suppressed() { return muted; }
        };
        assertSame(shown, ReactionPushes.result(shown, "direct_v2_like", ON, broken));
        assertFalse(HookStatus.report().toString(), HookStatus.missing(FamilyNames.NOTIFICATION_GROUPS).isEmpty());
    }

    @Test public void unfilledReadersLeaveEveryPushAndTheSwitchStartsOff() {
        assertFalse(Settings.MUTE_REACTION_PUSHES.defaultValue);
        Settings.MUTE_REACTION_PUSHES.save(true);
        try {
            assertSame(shown, ReactionPushes.result(shown, new Object()));
        } finally {
            Settings.MUTE_REACTION_PUSHES.resetToDefault();
        }
    }
}
