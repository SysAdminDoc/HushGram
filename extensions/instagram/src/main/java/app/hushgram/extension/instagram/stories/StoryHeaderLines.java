/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;

/**
 * Helper for the header line switches of the "Hide Follow on stories" patch (#866): leaves lines
 * out of the row under a story's name. They ride on that patch, which already cleans up a story's
 * header, and report under its family.
 *
 * <p>That row cycles through lines of several kinds, and every list of them asks one check whether
 * to show a kind's line for the story. The patch puts {@link #hide} ahead of that check, handed the
 * kind. Three kinds answer to switches here, by their constant names on Instagram 457: the camera
 * tool credit ({@code EFFECT_ATTRIBUTION}, the Layout, Boomerang or Superzoom line, and an effect's
 * name), the app credit ({@code APP_ATTRIBUTION}, Made with Edits and the like, #570), and See
 * translation ({@code TRANSLATION_ATTRIBUTION}).
 */
public final class StoryHeaderLines {
    /** The kind of line the camera tool or effect a story was made with is. */
    static final String CAMERA_CREDIT = "EFFECT_ATTRIBUTION";

    /** The kind of line crediting the app a story was made with, like Made with Edits, is. */
    static final String APP_CREDIT = "APP_ATTRIBUTION";

    /** The kind of line See translation is. */
    static final String TRANSLATION = "TRANSLATION_ATTRIBUTION";

    private StoryHeaderLines() { }

    /**
     * Injected at the start of the check a story's header asks whether to show a line of [kind].
     * True leaves the line out, for the camera tool credit with Hide camera credits on stories on,
     * for the app credit with Hide app credits on stories on and for See translation with Hide See
     * translation on stories on. False for every other kind,
     * with the switch off or paused, or when anything goes wrong, so Instagram's own check answers.
     * Never throws.
     */
    public static boolean hide(Object kind) {
        try {
            HookStatus.invoked(FamilyNames.STORY_FOLLOW);
            if (!(kind instanceof Enum<?>) || !Utils.settingsReady()) return false;
            BooleanSetting setting = switchFor(((Enum<?>) kind).name());
            if (setting == null || !setting.get()) return false;
            Logger.printDebug(() -> "Story header: left the " + ((Enum<?>) kind).name() + " line out");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_FOLLOW, "story header line", failure);
            return false;
        }
    }

    /** The switch that leaves out a line of the kind named [name], or null for a kind none does. */
    static BooleanSetting switchFor(String name) {
        if (CAMERA_CREDIT.equals(name)) return Settings.HIDE_STORY_CAMERA_CREDIT;
        if (APP_CREDIT.equals(name)) return Settings.HIDE_STORY_APP_CREDIT;
        if (TRANSLATION.equals(name)) return Settings.HIDE_STORY_TRANSLATION;
        return null;
    }
}
