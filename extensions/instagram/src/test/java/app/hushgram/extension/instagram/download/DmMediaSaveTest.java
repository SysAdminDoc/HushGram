/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.*;

import java.util.Collections;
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
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Save chat photos and videos: main toggle, non-ephemeral safety toggle, and KeepInChat interaction. */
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
        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(true);
        HookStatus.clear();
    }

    @After public void restore() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.resetToDefault();
        Settings.KEEP_IN_CHAT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test public void mainAndSafetyStartOn() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.resetToDefault();
        assertEquals(Boolean.TRUE, Settings.SAVE_DM_MEDIA.defaultValue);
        assertTrue(Settings.SAVE_DM_MEDIA.get());
        assertEquals(Boolean.TRUE, Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.defaultValue);
        assertTrue("available while main switch starts on", Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.isAvailable());
        assertTrue(Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.get());
        Settings.SAVE_DM_MEDIA.save(false);
        assertFalse("unavailable while main switch is off", Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.isAvailable());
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

    @Test public void plainChatPhotoOrVideoGetsSaveRegardlessOfSafetyToggle() {
        reads.plainMedia = true;
        assertTrue(DmMediaSave.offer(false, message, reads));

        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(false);
        assertTrue(DmMediaSave.offer(false, message, reads));
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 2, 0 found, 0 missing. Counted: Save offered 2"), HookStatus.report());
    }

    @Test public void permanentVisualMediaGetsSaveWithSafetyToggleOnOrOff() {
        reads.visual = visual;
        reads.viewMode = "permanent";
        reads.serverViewMode = "permanent";
        assertTrue(DmMediaSave.offer(false, message, reads));

        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(false);
        assertTrue(DmMediaSave.offer(false, message, reads));
    }

    @Test public void ephemeralVisualMediaRespectsSafetyToggle() {
        reads.visual = visual;
        for (String mode : new String[] {"once", "replayable", "", null}) {
            reads.viewMode = mode;
            reads.serverViewMode = mode;
            Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(true);
            assertFalse("safety on skips " + mode, DmMediaSave.offer(false, message, reads));

            Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(false);
            assertTrue("safety off allows " + mode, DmMediaSave.offer(false, message, reads));
        }
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 8, 0 found, 0 missing. Counted: ephemeral media skipped 4, Save offered 4"),
                HookStatus.report());
    }

    @Test public void keepInChatRewritingToPermanentDoesNotBypassSafetyToggle() {
        reads.visual = visual;
        Settings.KEEP_IN_CHAT.save(true);
        // KeepInChat rewrites view_mode in memory to "permanent" while remembering the server mode.
        assertEquals("permanent", KeepInChat.viewMode("once", visual));
        reads.viewMode = "permanent";
        reads.serverViewMode = KeepInChat.storedViewMode(reads.viewMode, visual);
        assertEquals("once", reads.serverViewMode);

        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(true);
        assertFalse("still recognized as ephemeral", DmMediaSave.offer(false, message, reads));

        Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.save(false);
        assertTrue(DmMediaSave.offer(false, message, reads));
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

    @Test public void unpatchedStubsReturnNothing() {
        assertFalse(DmMediaSave.offer(0, message));
        assertFalse(DmMediaSave.hasPlainMedia(message));
        assertNull(DmMediaSave.visualMedia(message));
        assertNull(DmMediaSave.visualViewMode(visual));
        assertTrue(HookStatus.report().isEmpty());
    }

    private static final class FakeNative implements DmMediaSave.Native {
        boolean plainMedia;
        Object visual;
        String viewMode;
        String serverViewMode;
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

        @Override public String visualViewMode(Object visualMedia) {
            calls++;
            return viewMode;
        }

        @Override public String serverViewMode(String mode, Object visualMedia) {
            return serverViewMode;
        }
    }
}
