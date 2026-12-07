/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.share;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which of the share sheet's round buttons Buttons on the share sheet leaves out (#252). */
@RunWith(RobolectricTestRunner.class)
public class ShareSheetActionsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final List<String> ROW = Arrays.asList(
            "add_to_your_story", "system_share_sheet", "whatsapp", "copy_link", "download_media", "hatch");

    @After
    public void putBack() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.resetToDefault();
        PauseForTests.resume();
    }

    /** Nothing unticked, and the list Instagram built comes back, the very one. */
    @Test
    public void everyButtonShowsToStart() {
        assertEquals("", Settings.HIDDEN_SHARE_SHEET_BUTTONS.get());
        assertSame(ROW, ShareSheetActions.filter(ROW));
    }

    /** The unticked buttons drop and the rest keep their order. The list Instagram built isn't changed. */
    @Test
    public void hiddenButtonsDropAndTheRestKeepTheirOrder() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("whatsapp,copy_link");
        List<?> shown = ShareSheetActions.filter(ROW);
        assertEquals(Arrays.asList("add_to_your_story", "system_share_sheet", "download_media", "hatch"), shown);
        assertNotSame(ROW, shown);
        assertEquals(6, ROW.size());
    }

    /** Share and Copy link can be hidden like the rest. */
    @Test
    public void shareAndCopyLinkAreOfferedLikeTheRest() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("system_share_sheet,copy_link");
        assertEquals(Arrays.asList("add_to_your_story", "whatsapp", "download_media", "hatch"), ShareSheetActions.filter(ROW));
    }

    /** A downloadable reel's Download, sent in a chat or not, goes by clips_download, and unticking Download hides it too. */
    @Test
    public void downloadHidesAReelsOwnDownloadToo() {
        List<String> chatReel = Arrays.asList("user_sms", "whatsapp", "barcelona", "clips_download");
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("download_media");
        assertEquals(Arrays.asList("user_sms", "whatsapp", "barcelona"), ShareSheetActions.filter(chatReel));
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("user_sms");
        assertEquals(Arrays.asList("whatsapp", "barcelona", "clips_download"), ShareSheetActions.filter(chatReel));
    }

    /**
     * The sheet's Meta AI button, named meta_ai in the row Instagram builds, can be unticked like the rest (#846),
     * and the list labels it.
     */
    @Test
    public void metaAiCanBeLeftOff() {
        List<String> row = Arrays.asList("copy_link", "meta_ai", "whatsapp", "add_to_your_story", "system_share_sheet");
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("meta_ai");
        assertEquals(Arrays.asList("copy_link", "whatsapp", "add_to_your_story", "system_share_sheet"), ShareSheetActions.filter(row));
        assertEquals("meta_ai", ShareSheetActions.join(ShareSheetActions.hidden("meta_ai")));
    }

    /**
     * On some accounts the row names its Meta AI button hatch, and unticking Meta AI hides that one
     * too (#826, #899). Other buttons keep their order.
     */
    @Test
    public void metaAiHidesTheHatchButtonToo() {
        List<String> row = Arrays.asList("whatsapp", "hatch", "copy_link", "system_share_sheet");
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("meta_ai");
        assertEquals(Arrays.asList("whatsapp", "copy_link", "system_share_sheet"), ShareSheetActions.filter(row));
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("copy_link");
        assertEquals(Arrays.asList("whatsapp", "hatch", "system_share_sheet"), ShareSheetActions.filter(row));
    }

    /**
     * #899: Hide Meta AI in the share sheet takes the Meta AI button's name off the row's list, by either name, so the
     * row is built without its slot and WhatsApp sits next to Copy link. The other buttons keep their order, and with
     * the switch off nothing changes.
     */
    @Test
    public void hideMetaAiInTheShareSheetLeavesNoGap() {
        List<String> row = Arrays.asList("add_to_your_story", "system_share_sheet", "whatsapp", "meta_ai", "copy_link");
        List<String> hatch = Arrays.asList("whatsapp", "hatch", "copy_link");
        try {
            assertSame("off to start", row, ShareSheetActions.filter(row));
            Settings.HIDE_META_AI_SHARE_TARGET.save(true);
            assertEquals(Arrays.asList("add_to_your_story", "system_share_sheet", "whatsapp", "copy_link"),
                    ShareSheetActions.filter(row));
            assertEquals(Arrays.asList("whatsapp", "copy_link"), ShareSheetActions.filter(hatch));
            Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("copy_link");
            assertEquals(Arrays.asList("whatsapp"), ShareSheetActions.filter(hatch));
            assertEquals("the saved choice stays the user's own", "copy_link", Settings.HIDDEN_SHARE_SHEET_BUTTONS.get());
        } finally {
            Settings.HIDE_META_AI_SHARE_TARGET.resetToDefault();
        }
    }

    /** A name the choice doesn't know is dropped on reading, so a stray one never hides a button. */
    @Test
    public void unknownNamesHideNothing() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("hatch,,nonsense");
        assertSame(ROW, ShareSheetActions.filter(ROW));
    }

    /** Paused, the row is Instagram's own. */
    @Test
    public void pausedTheRowIsUntouched() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("whatsapp");
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(ROW, ShareSheetActions.filter(ROW));
    }

    @Test
    public void aMissingOrEmptyListGoesThrough() {
        Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("whatsapp");
        assertNull(ShareSheetActions.filter(null));
        List<String> empty = new ArrayList<>();
        assertSame(empty, ShareSheetActions.filter(empty));
    }

    @Test
    public void theChoiceIsKeptInTheListsOrder() {
        assertEquals("add_to_your_story,whatsapp",
                ShareSheetActions.join(ShareSheetActions.hidden("whatsapp, add_to_your_story,whatsapp")));
    }
}
