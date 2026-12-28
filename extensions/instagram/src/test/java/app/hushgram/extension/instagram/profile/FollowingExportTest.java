/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Export usernames (#1254, #826): the accounts your own Following list last built its rows from are
 * kept, and the settings row saves their usernames as a CSV file, nothing more loaded.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class FollowingExportTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Instagram's kinds of list as the binder holds them: enum constants, of which only the name is read. */
    enum Kind { FOLLOWERS, FOLLOWING, FOLLOWING_SIMPLIFIED, MUTUAL_FOLLOWERS }

    private final Object ana = new Object();
    private final Object bo = new Object();
    private final Object nameless = new Object();
    private final Object quoted = new Object();

    /** A list as the patch reads it: its kind, whose it is, who's looking, and each account's username. */
    private class FakeList implements Unfollowers.Parts {
        Object kind = Kind.FOLLOWING;
        String owner = "1001";
        String viewer = "1001";
        final Object binder = new Object();
        final Map<Object, String> names = new HashMap<>();

        FakeList() {
            names.put(ana, "ana");
            names.put(bo, " bo.b ");
            names.put(nameless, null);
            names.put(quoted, "a,\"b\"");
        }

        @Override public Object binder(Object list) { return binder; }
        @Override public Object kind(Object binder) { return kind; }
        @Override public String owner(Object binder) { return owner; }
        @Override public String viewer(Object binder) { return viewer; }
        @Override public Boolean hasMore(Object list) { return null; }
        @Override public Object ownerAccount(Object list) { return null; }
        @Override public Integer followerCount(Object user) { return null; }
        @Override public String id(Object user) { return null; }
        @Override public String username(Object user) { return names.get(user); }
    }

    private final List<String[]> saved = new ArrayList<>();
    private boolean saves = true;
    private FollowingExport.Saver saverBefore;
    private FollowingExport.Clock clockBefore;
    private Unfollowers.Parts partsBefore;

    @Before
    public void prepare() {
        FollowingExport.forget();
        saverBefore = FollowingExport.saver;
        clockBefore = FollowingExport.clock;
        partsBefore = FollowingExport.parts;
        FollowingExport.saver = (context, name, text) -> {
            saved.add(new String[] {name, text});
            return saves;
        };
        FollowingExport.clock = () -> at(2026, 12, 24, 14, 5);
        HookStatus.clear();
        ShadowToast.reset();
    }

    @After
    public void restore() {
        FollowingExport.forget();
        FollowingExport.saver = saverBefore;
        FollowingExport.clock = clockBefore;
        FollowingExport.parts = partsBefore;
        HookStatus.clear();
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute);
        return calendar.getTimeInMillis();
    }

    /** Only your own Following lists are kept, as a copy that Instagram's later changes leave alone. */
    @Test
    public void onlyYourOwnFollowingListIsKept() {
        FakeList parts = new FakeList();
        List<Object> users = new ArrayList<>(Arrays.asList(ana, bo));
        Object list = new Object();

        for (Kind kind : new Kind[] {Kind.FOLLOWERS, Kind.MUTUAL_FOLLOWERS}) {
            parts.kind = kind;
            assertFalse(kind.name(), FollowingExport.seen(users, list, parts));
        }
        parts.kind = Kind.FOLLOWING;
        parts.owner = "2002";
        assertFalse("someone else's Following list", FollowingExport.seen(users, list, parts));
        assertEquals(Collections.emptyList(), FollowingExport.usernames(parts));
        parts.owner = "1001";
        assertFalse("not a list", FollowingExport.seen("ana", list, parts));
        assertFalse("no list", FollowingExport.seen(users, null, parts));

        for (Kind kind : new Kind[] {Kind.FOLLOWING, Kind.FOLLOWING_SIMPLIFIED}) {
            parts.kind = kind;
            assertTrue(kind.name(), FollowingExport.seen(users, list, parts));
        }
        users.add(quoted);
        assertEquals("the copy, not Instagram's list", Arrays.asList("ana", "bo.b"), FollowingExport.usernames(parts));
        assertTrue(FollowingExport.seen(users, list, parts));
        assertEquals(Arrays.asList("ana", "bo.b", "a,\"b\""), FollowingExport.usernames(parts));
    }

    /** Each username once, in the list's order, an account with none left out, and the CSV quoting what it must. */
    @Test
    public void theFileListsEachUsernameOnceUnderItsHeading() {
        FakeList parts = new FakeList();
        assertTrue(FollowingExport.seen(Arrays.asList(bo, nameless, ana, null, bo, quoted), new Object(), parts));
        List<String> names = FollowingExport.usernames(parts);
        assertEquals(Arrays.asList("bo.b", "ana", "a,\"b\""), names);
        assertEquals("username\nbo.b\nana\n\"a,\"\"b\"\"\"\n", FollowingExport.csv(names));
        assertEquals("username\n", FollowingExport.csv(Collections.emptyList()));
        assertEquals("HushGram following 2026-12-24 1405.csv", FollowingExport.fileName(at(2026, 12, 24, 14, 5)));
    }

    /**
     * The row's tap saves the file and says how many it saved, where it went and that scrolling loads more,
     * asks to open the list when none was seen, and says when it fails.
     */
    @Test
    public void theRowSavesTheFileAndSaysHowItWent() throws Exception {
        FakeList parts = new FakeList();
        FollowingExport.parts = parts;
        Context context = RuntimeEnvironment.getApplication();

        FollowingExport.export(context);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertEquals("Open your Following list first.", ShadowToast.getTextOfLatestToast());
        assertTrue("nothing written", saved.isEmpty());

        FollowingExport.seen(Arrays.asList(ana, bo), new Object());
        FollowingExport.export(context);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertEquals(1, saved.size());
        assertEquals("HushGram following 2026-12-24 1405.csv", saved.get(0)[0]);
        assertEquals("username\nana\nbo.b\n", saved.get(0)[1]);
        assertTrue("how many (#1254)", ShadowToast.showedToast("Saved 2 usernames."));
        assertTrue(ShadowToast.showedToast(android.os.Build.VERSION.SDK_INT < 29
                ? "Usernames saved in the app's Download folder." : "Usernames saved in Downloads/HushGram."));
        assertTrue(ShadowToast.showedToast("HushGram following 2026-12-24 1405.csv"));
        assertEquals("that scrolling loads more (#1254)", "Scroll further to load more.", ShadowToast.getTextOfLatestToast());

        saves = false;
        FollowingExport.export(context);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertEquals(2, saved.size());
        assertEquals("Couldn't save the usernames.", ShadowToast.getTextOfLatestToast());

        FollowingExport.export(null);
        assertEquals(2, saved.size());
    }
}
