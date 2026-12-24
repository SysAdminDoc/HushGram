/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.annotation.Nullable;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** Hide my views from (#1217): the stories of the people listed come out of each batch of views and are dropped. */
@RunWith(RobolectricTestRunner.class)
public class StoryViewsHiddenTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        Settings.STORY_VIEWS_HIDDEN_FROM.resetToDefault();
        Settings.VIEW_STORIES_ANONYMOUSLY.resetToDefault();
        StoryViewsHidden.forgetForTests();
    }

    /** A batch here is its own map of stories, keyed as Instagram keys them: media, owner and reel. */
    private static final StorySeen.Batches BATCHES = new StorySeen.Batches() {
        @Override
        public Object empty() {
            return new LinkedHashMap<Object, Object>();
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<Object, Object> stories(Object batch) {
            return (Map<Object, Object>) batch;
        }

        @Override
        public String account(@Nullable Object store) {
            return "1";
        }
    };

    /** A story item the fake reader below reads as "media_owner" plus a username. */
    private static final class Item {
        final String owner;
        final String username;

        Item(String owner, String username) {
            this.owner = owner;
            this.username = username;
        }
    }

    private static final StoryViewsHidden.Reader READER = new StoryViewsHidden.Reader() {
        @Override
        public String ownerId(Object item) {
            return ((Item) item).owner;
        }

        @Override
        public String username(Object item) {
            return ((Item) item).username;
        }
    };

    private static Map<Object, Object> batchOf(String... keys) {
        Map<Object, Object> batch = new LinkedHashMap<>();
        for (String key : keys) batch.put(key, "seen " + key);
        return batch;
    }

    @Test
    public void aListedPersonsStoriesComeOutAndTheRestGoInAFreshBatch() {
        List<String> listed = StoryPriority.accounts("@Ann");
        StoryViewsHidden.bound(new Item("22", "ann"), () -> listed, READER);
        StoryViewsHidden.bound(new Item("33", "Bob"), () -> listed, READER);
        Map<Object, Object> batch = batchOf("101_22_22", "102_33_33", "103_22_22", "104_44_44");

        Object sent = StoryViewsHidden.without(batch, BATCHES, listed);

        assertNotSame("Instagram's own batch is left as it was", batch, sent);
        assertEquals(Arrays.asList("102_33_33", "104_44_44"), Arrays.asList(((Map<?, ?>) sent).keySet().toArray()));
        assertEquals("seen 102_33_33", ((Map<?, ?>) sent).get("102_33_33"));
        assertEquals(4, batch.size());
        assertNull("nothing left, nothing goes", StoryViewsHidden.without(batchOf("101_22_22"), BATCHES, listed));
        Map<Object, Object> others = batchOf("102_33_33", "104_44_44");
        assertSame("no one listed in it, it goes as it came", others, StoryViewsHidden.without(others, BATCHES, listed));
        assertSame("an empty list changes nothing", batch,
                StoryViewsHidden.without(batch, BATCHES, Collections.<String>emptyList()));
    }

    @Test
    public void ownersAreLearnedOnlyWhileTheListHasNames() {
        StoryViewsHidden.bound(new Item("22", "ann"), Collections::emptyList, READER);
        assertNull(StoryViewsHidden.nameOf("22"));
        StoryViewsHidden.bound(new Item("22", "@Ann"), () -> Collections.singletonList("ann"), READER);
        assertEquals("ann", StoryViewsHidden.nameOf("22"));
        assertEquals("22", StoryViewsHidden.ownerOfKey("101_22_9"));
        assertNull(StoryViewsHidden.ownerOfKey("101_22"));
        assertNull(StoryViewsHidden.ownerOfKey("live_22_9"));
    }

    /** Through the send: with View stories anonymously off, the list still keeps a listed person's view back. */
    @Test
    public void theSendDropsTheListedWithTheSwitchOff() {
        Settings.VIEW_STORIES_ANONYMOUSLY.save(false);
        Settings.STORY_VIEWS_HIDDEN_FROM.save("ann");
        StoryViewsHidden.bound(new Item("22", "ann"), StoryViewsHidden::listed, READER);
        Map<Object, Object> batch = batchOf("101_22_22", "102_33_33");

        Object sent = StorySeen.toSend(null, batch, BATCHES, StorySeen::anonymous, () -> false, new StoryMarks(() -> 0L),
                StorySeenTestDiagnostics.NONE);

        assertEquals(Collections.singleton("102_33_33"), ((Map<?, ?>) sent).keySet());
        Settings.STORY_VIEWS_HIDDEN_FROM.save("");
        assertSame(batch, StorySeen.toSend(null, batch, BATCHES, StorySeen::anonymous, () -> false,
                new StoryMarks(() -> 0L), StorySeenTestDiagnostics.NONE));
    }

    /** Counts nothing. */
    private static final class StorySeenTestDiagnostics implements StorySeen.Diagnostics {
        static final StorySeen.Diagnostics NONE = new StorySeenTestDiagnostics();

        @Override public void saw() { }
        @Override public void heldBack() { }
        @Override public void sentMarked() { }
        @Override public void threw(String hook, Throwable failure) {
            throw new AssertionError(hook, failure);
        }
    }
}
