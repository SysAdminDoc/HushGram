/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.direct.ViewerConfigs;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A reel tapped in a chat that has a Blend opens in a viewer named like the Blend's (#982). The reel
 * filters took it for Instagram's picks and could take the tapped reel out, so the Blend's next one
 * played. The viewer's analytics module now tells the extension the name it built, and the filters
 * leave that very name alone, while the Blend's own viewer is filtered as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ChatViewerReelsTest {
    /** A Reels item carrying its post's media id, as the patch-filled stubs read Instagram's item. */
    static final class Clip {
        final String id;

        Clip(String id) {
            this.id = id;
        }
    }

    private static final String BLEND_MODULE = "clips_viewer_clips_blend";
    private static final BooleanSupplier ON = () -> true;
    private static final Function<Object, String> IDS = item -> item instanceof Clip ? ((Clip) item).id : null;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private SharedPreferences file;

    @Before
    public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
        ViewerConfigs.install();
        file = RuntimeEnvironment.getApplication().getSharedPreferences("chat_viewer_reels_test", Context.MODE_PRIVATE);
        file.edit().clear().commit();
        SeenReels.use(file);
    }

    @After
    public void restore() {
        ViewerConfigs.reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
        file.edit().clear().commit();
        SeenReels.use(null);
    }

    /** The name a viewer builds, "clips_viewer_" and where it was opened, a new String each time as Instagram's StringBuilder makes it. */
    private static String built(String module) {
        return new StringBuilder("clips_viewer_").append(module.substring("clips_viewer_".length())).toString();
    }

    private static List<Object> items(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    /** The reel the friend sent, already seen, stays in the chat's viewer, which the seen filter leaves alone. */
    @Test
    public void aChatsBlendViewerKeepsTheReelYouTapped() {
        String chat = built(BLEND_MODULE);
        ViewerChat.moduleBuilt(chat, ViewerConfigs.CHATS_BLEND);
        SeenReels.watched("sent", ON);

        assertFalse(PaidPartnershipReels.pickedByInstagram(chat));
        List<Object> page = items(new Clip("sent"), new Clip("next"));
        assertSame(page, SeenReels.page(page, chat, ON, IDS));
        List<Object> added = items(new Clip("sent"), new Clip("next"));
        assertSame(added, SeenReels.added(added, chat, 4, ON, IDS));
    }

    /** Instagram can open the chat's viewer without the chat's id, and the reel you tapped stays there too (#1230). */
    @Test
    public void aChatWithoutAnIdKeepsTheReelYouTapped() {
        String chat = built(BLEND_MODULE);
        ViewerChat.moduleBuilt(chat, ViewerConfigs.CHATS_BLEND_WITHOUT_ID);
        SeenReels.watched("sent", ON);

        assertFalse(PaidPartnershipReels.pickedByInstagram(chat));
        List<Object> added = items(new Clip("next"), new Clip("sent"));
        assertSame(added, SeenReels.added(added, chat, 0, ON, IDS));
    }

    /** A Blend opened from the inbox holds no chat, so Instagram picks its reels and the filters still read it. */
    @Test
    public void theBlendItselfIsStillFiltered() {
        String blend = built(BLEND_MODULE);
        ViewerChat.moduleBuilt(blend, ViewerConfigs.BLEND);
        SeenReels.watched("seen", ON);

        assertTrue(PaidPartnershipReels.pickedByInstagram(blend));
        Clip fresh = new Clip("fresh");
        assertEquals(Collections.singletonList(fresh), SeenReels.page(items(new Clip("seen"), fresh), blend, ON, IDS));
    }

    /** Only the very name the chat's viewer built is left alone: another viewer named the same is the Blend's. */
    @Test
    public void anotherViewerWithTheSameNameIsStillFiltered() {
        String chat = built(BLEND_MODULE);
        ViewerChat.moduleBuilt(chat, ViewerConfigs.CHATS_BLEND);
        String blend = built(BLEND_MODULE);
        SeenReels.watched("seen", ON);

        assertEquals(chat, blend);
        assertTrue(PaidPartnershipReels.pickedByInstagram(blend));
        assertTrue(PaidPartnershipReels.pickedByInstagram(BLEND_MODULE));
        Clip fresh = new Clip("fresh");
        assertEquals(Collections.singletonList(fresh), SeenReels.page(items(new Clip("seen"), fresh), blend, ON, IDS));
    }

    /** A reel tapped in a chat before its Blend loads opens as the chat's, which no filter reads anyway. */
    @Test
    public void aChatsOwnViewerIsKnownToo() {
        String chat = built("clips_viewer_direct");
        ViewerChat.moduleBuilt(chat, ViewerConfigs.CHAT);

        assertTrue(ViewerChat.fromChat(chat));
        assertFalse(PaidPartnershipReels.pickedByInstagram(chat));
    }
}
