/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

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
import org.robolectric.shadows.ShadowLog;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which accounts the stories row puts first, in whose order, and that anything unclear leaves the row as it came (#451). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryPriorityTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A reel: the account's username (or none), its state and its id. */
    private static final class Reel {
        final String name;
        final int state;
        final String id;

        Reel(String name, int state) {
            this(name, state, null);
        }

        Reel(String name, int state, String id) {
            this.name = name;
            this.state = state;
            this.id = id;
        }

        @Override
        public String toString() {
            return name + ":" + state;
        }
    }

    private static final StoryPriority.Reader READER = new StoryPriority.Reader() {
        @Override
        public int seen(Object reel) {
            return reel instanceof Reel ? ((Reel) reel).state : StoryTrayOrder.PINNED;
        }

        @Override
        public String username(Object reel) {
            return reel instanceof Reel ? ((Reel) reel).name : null;
        }

        @Override
        public String reelId(Object reel) {
            return reel instanceof Reel ? ((Reel) reel).id : null;
        }
    };

    /** A highlight rewind tile of [name]'s, which the seen check pins. */
    private static Reel rewind(String name) {
        return new Reel(name, StoryTrayOrder.PINNED, StoryPriority.REWIND_PREFIX + name.hashCode());
    }

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.STORY_PRIORITY.save(true);
        Settings.STORY_PRIORITY_ACCOUNTS.save("zed\nann\nbob");
        HookStatus.clear();
        StoryPriority.resetForTests();
    }

    @After
    public void restore() {
        Settings.STORY_PRIORITY.resetToDefault();
        Settings.STORY_PRIORITY_ACCOUNTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        BaseSettings.DEBUG.resetToDefault();
        PauseForTests.resume();
        HookStatus.clear();
        StoryPriority.resetForTests();
    }

    private static Reel reel(String name, int state) {
        return new Reel(name, state);
    }

    private static List<Object> order(List<Object> tray, String... accounts) {
        return StoryPriority.order(tray, () -> Arrays.asList(accounts), READER);
    }

    @Test
    public void listedAccountsWithAnUnseenStoryGoFirstInTheListsOrder() {
        Reel x = reel("x", 0);
        Reel bob = reel("Bob", 0);
        Reel y = reel("y", 0);
        Reel zed = reel("ZED", 0);
        Reel ann = reel("ann", 0);
        List<Object> tray = Arrays.<Object>asList(x, bob, y, zed, ann);
        List<Object> ordered = order(tray, "zed", "ann", "bob");
        assertEquals(Arrays.<Object>asList(zed, ann, bob, x, y), ordered);
        assertEquals("460's store casts the answer to an ArrayList", ArrayList.class, ordered.getClass());
        assertEquals("the list it was handed is untouched", Arrays.<Object>asList(x, bob, y, zed, ann), tray);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(StoryPriority.MOVED));
        assertTrue(HookStatus.missing(FamilyNames.STORY_PRIORITY).isEmpty());
    }

    @Test
    public void aWatchedStoryFallsBackToInstagramsPlacement() {
        Reel x = reel("x", 0);
        Reel ann = reel("ann", 1);
        Reel bob = reel("bob", 0);
        Reel zed = reel("zed", 1);
        List<Object> tray = Arrays.<Object>asList(x, ann, bob, zed);
        assertEquals(Arrays.<Object>asList(bob, x, ann, zed), order(tray, "zed", "ann", "bob"));
    }

    /**
     * #1271: 460 loads the row a page at a time, a dozen reels with the tray and the rest as the row
     * is scrolled near its end. A listed account past the first page isn't in the first list; once its
     * page comes in, the store hands the whole row back in Instagram's order, and the account goes
     * first in the list's order, the accounts already first keeping theirs.
     */
    @Test
    public void aListedAccountPastTheFirstPageGoesFirstOnceItsPageComesIn() {
        Reel own = reel("me", StoryTrayOrder.OWN);
        Reel bob = reel("bob", 0);
        Reel ann = reel("ann", 0);
        List<Object> firstPage = new ArrayList<>(Collections.<Object>singletonList(own));
        for (int index = 1; index <= 11; index++) {
            firstPage.add(index == 3 ? bob : index == 10 ? ann : reel("r" + index, 0));
        }
        String[] accounts = {"zed", "ann", "bob", "carl"};

        List<Object> shown = order(firstPage, accounts);
        assertEquals(Arrays.asList(own, ann, bob), shown.subList(0, 3));
        assertEquals("; of the rest of the list, 0 watched, 0 only on highlight rewinds, 0 only on other tiles that keep their place"
                + " and 2 not in the row yet", StoryPriority.listedElsewhere(firstPage, Arrays.asList(accounts), READER));

        Reel zed = reel("zed", 0);
        Reel carl = reel("carl", 1);
        List<Object> row = new ArrayList<>(firstPage);
        row.addAll(Arrays.asList(reel("r12", 0), zed, carl, reel("r15", 0)));
        List<Object> ordered = order(row, accounts);
        assertEquals(Arrays.asList(own, zed, ann, bob), ordered.subList(0, 4));
        assertEquals("a watched listed account keeps Instagram's place", 14, ordered.indexOf(carl));
        List<Object> rest = new ArrayList<>(shown.subList(3, shown.size()));
        assertEquals("everything else keeps the order it was shown in", rest, ordered.subList(4, 4 + rest.size()));
        assertEquals("; of the rest of the list, 1 watched, 0 only on highlight rewinds, 0 only on other tiles that keep their place"
                + " and 0 not in the row yet", StoryPriority.listedElsewhere(row, Arrays.asList(accounts), READER));
    }

    /**
     * #1271, the row from the report: two listed accounts past the eighth reel of the first page and
     * two in the next page go first in the list's order. The far-down tiles with a heart are
     * highlight rewinds, reels of their own the seen check pins; they keep their slots, and an
     * account that's in the row only as one is counted apart from one that isn't in the row at all.
     */
    @Test
    public void listedAccountsDeepInTheFirstPageOrInTheNextGoFirstAndRewindTilesStay() {
        String[] accounts = {"google", "theeconomist", "spotify", "nasa", "nba"};
        Reel own = reel("me", StoryTrayOrder.OWN);
        Reel nasa = reel("nasa", 0);
        Reel nba = reel("nba", 0);
        List<Object> firstPage = new ArrayList<>(Collections.<Object>singletonList(own));
        for (int index = 1; index <= 11; index++) {
            firstPage.add(index == 9 ? nasa : index == 11 ? nba : reel("r" + index, 0));
        }
        Reel economistRewind = rewind("theeconomist");
        Reel nbaRewind = rewind("nba");
        Reel googleRewind = rewind("google");

        List<Object> reported = new ArrayList<>(firstPage);
        reported.addAll(Arrays.asList(reel("r12", 0), economistRewind, nbaRewind, googleRewind));
        List<Object> shown = order(reported, accounts);
        assertEquals(Arrays.asList(own, nasa, nba), shown.subList(0, 3));
        assertEquals(Arrays.asList(economistRewind, nbaRewind, googleRewind), shown.subList(13, 16));
        assertEquals("; of the rest of the list, 0 watched, 2 only on highlight rewinds, 0 only on other tiles that keep their place"
                + " and 1 not in the row yet", StoryPriority.listedElsewhere(reported, Arrays.asList(accounts), READER));

        Reel economist = reel("theeconomist", 0);
        Reel google = reel("google", 0);
        List<Object> row = new ArrayList<>(firstPage);
        row.addAll(Arrays.asList(reel("r12", 0), economist, reel("r14", 0), google, economistRewind, nbaRewind, googleRewind));
        List<Object> ordered = order(row, accounts);
        assertEquals(Arrays.asList(own, google, economist, nasa, nba), ordered.subList(0, 5));
        assertEquals("the rewind tiles keep their slots", Arrays.asList(economistRewind, nbaRewind, googleRewind),
                ordered.subList(16, 19));
        assertEquals("; of the rest of the list, 0 watched, 0 only on highlight rewinds, 0 only on other tiles that keep their place"
                + " and 1 not in the row yet", StoryPriority.listedElsewhere(row, Arrays.asList(accounts), READER));
    }

    /**
     * #1271, the row from the second phone check: past a divider near the end of the row come the
     * stories the server adds, then highlight rewinds. A listed account's added story, read as an
     * ordinary one now that its id is checked against its account, goes first; another listed
     * account's rewind keeps its slot and is counted as a rewind; a special tile that isn't a rewind
     * is counted apart. The line is logged once, and a redraw with the same counts logs nothing.
     */
    @Test
    public void aListedStoryPastTheDividerGoesFirstAndARewindStays() {
        BaseSettings.DEBUG.save(true);
        String[] accounts = {"theeconomist", "nba", "natgeo"};
        Reel own = reel("me", StoryTrayOrder.OWN);
        List<Object> row = new ArrayList<>(Collections.<Object>singletonList(own));
        for (int index = 1; index <= 7; index++) row.add(reel("r" + index, 0));
        Reel economist = reel("theeconomist", 0);
        Reel nbaRewind = rewind("nba");
        Reel natgeoSpecial = new Reel("natgeo", StoryTrayOrder.PINNED, "add_to_story");
        row.addAll(Arrays.asList(economist, nbaRewind, natgeoSpecial, reel("google", 0)));

        ShadowLog.reset();
        List<Object> ordered = order(row, accounts);
        assertEquals(Arrays.asList(own, economist, row.get(1)), ordered.subList(0, 3));
        assertSame("the rewind keeps its slot", nbaRewind, ordered.get(9));
        assertSame("so does the special tile", natgeoSpecial, ordered.get(10));
        String line = "Story priority: 1 stories put first; of the rest of the list, 0 watched, 1 only on highlight rewinds,"
                + " 1 only on other tiles that keep their place and 0 not in the row yet";
        assertEquals(line, StoryPriority.lastLine());
        assertEquals("logged once", 1, logged(line));

        order(row, accounts);
        order(new ArrayList<>(row), accounts);
        assertEquals("a redraw with the same counts logs nothing", 1, logged(line));

        row.remove(nbaRewind);
        order(row, accounts);
        assertEquals("new counts log again", "Story priority: 1 stories put first; of the rest of the list, 0 watched,"
                + " 0 only on highlight rewinds, 1 only on other tiles that keep their place and 1 not in the row yet", StoryPriority.lastLine());
    }

    private static int logged(String text) {
        int count = 0;
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) count++;
        }
        return count;
    }

    @Test
    public void yourStoryAndSpecialEntriesKeepTheirSlots() {
        Reel own = reel("me", StoryTrayOrder.OWN);
        Reel ad = reel("zed", StoryTrayOrder.PINNED);
        Reel x = reel("x", 0);
        Reel ann = reel("ann", 0);
        Reel y = reel("y", 1);
        List<Object> tray = Arrays.<Object>asList(own, x, ad, y, ann);
        List<Object> ordered = order(tray, "me", "zed", "ann");
        assertEquals(Arrays.<Object>asList(own, ann, ad, x, y), ordered);
    }

    @Test
    public void accountsNotInTheTrayAndNothingToMoveChangeNothing() {
        List<Object> tray = Arrays.<Object>asList(reel("x", 0), reel("y", 0));
        assertSame(tray, order(tray, "nobody", "ann"));
        List<Object> already = Arrays.<Object>asList(reel("ann", 0), reel("x", 0));
        assertSame(already, order(already, "ann"));
        assertSame(tray, order(tray));
    }

    @Test
    public void unknownItemsAndNullFieldsStayInPlace() {
        Reel noName = reel(null, 0);
        Reel ann = reel("ann", 0);
        Reel x = reel("x", 0);
        List<Object> tray = Arrays.<Object>asList(null, "not a reel", noName, x, ann);
        assertEquals(Arrays.<Object>asList(null, "not a reel", ann, noName, x), order(tray, "ann"));
    }

    @Test
    public void theNamesAreReadOneToALineWithoutTheAtSignOrCase() {
        assertEquals(Arrays.asList("ann", "bob", "carl"), StoryPriority.accounts("  @Ann \r\n\n@@BOB,\ncarl\nann"));
        assertEquals(Collections.emptyList(), StoryPriority.accounts(" \n @ \n"));
        assertEquals(Collections.emptyList(), StoryPriority.accounts(null));
    }

    /** #641: a story menu's row puts a name on a line of its own at the end, or takes just that one off. */
    @Test
    public void theStoryMenuAddsOrRemovesOneName() {
        assertEquals("zed\nann\nbob\ncarl", StoryPriority.with("zed\nann\nbob\n", "carl"));
        assertEquals("carl", StoryPriority.with(" \n", "carl"));
        assertEquals("carl", StoryPriority.with(null, "carl"));
        assertEquals("on the list already", "zed\n@Ann", StoryPriority.with("zed\n@Ann", "ann"));
        assertEquals("@Zed\nbob", StoryPriority.without("@Zed\r\n@@ANN, bob\nann", "Ann"));
        assertEquals("", StoryPriority.without("ann", "@ann"));
        assertEquals("", StoryPriority.without(null, "ann"));
    }

    /** #1188: a number from 1 to 10 after a name ranks it, lower first, a name without one counting as 5. */
    @Test
    public void aNumberAfterANameRanksIt() {
        assertEquals(Arrays.asList("mom", "dad", "aunt", "zed", "friend", "last"),
                StoryPriority.ranked("aunt 3\nZed\n@Mom 1\nfriend\ndad  1\nlast 99\nmom 4"));
        assertEquals("a name of digits alone is a name", Collections.singletonList("123"), StoryPriority.ranked("123"));
        assertEquals("aunt 3", StoryPriority.without("aunt 3\n@Mom 1", "mom"));
        assertEquals("on the list already, ranked", "aunt 3", StoryPriority.with("aunt 3", "@aunt"));

        Reel zed = reel("zed", 0);
        Reel x = reel("x", 0);
        Settings.STORY_PRIORITY_ACCOUNTS.save("zed\nx 1");
        assertEquals(Arrays.<Object>asList(x, zed), StoryPriority.order(Arrays.<Object>asList(zed, x), StoryPriority::accountsWhenOn, READER));
    }

    /**
     * #1271: names typed on one line with spaces between them are each a name, a number still ranks
     * the name before it, and the marks that print nothing or Unicode's other spaces around a copied
     * name don't stop it matching. Read as one name, every name on the line after the first matched
     * nobody.
     */
    @Test
    public void namesOnOneLineAndCopiedMarksStillMatch() {
        assertEquals(Arrays.asList("mom", "ann", "bob", "carl", "dad"), StoryPriority.ranked("ann bob\ncarl  dad 7 mom 1"));
        assertEquals("a no-break space and direction marks",
                Arrays.asList("ann", "bob"), StoryPriority.ranked("\u200eann\u200f\u00a0\n\u2068@Bob\u2069\u202f"));
        assertEquals("a tab and a zero-width space", Arrays.asList("ann", "bob"), StoryPriority.ranked("ann\tb\u200bob"));
        assertEquals("ann\nbob 7", StoryPriority.without("ann zed bob 7", "zed"));
        assertEquals("ann bob", StoryPriority.with("ann bob", "@BOB"));

        Reel x = reel("x", 0);
        Reel ann = reel("ann", 0);
        Reel bob = reel("bob", 0);
        Reel carl = reel("carl", 0);
        Settings.STORY_PRIORITY_ACCOUNTS.save("\u200ecarl\u00a0\nann bob");
        assertEquals(Arrays.<Object>asList(carl, ann, bob, x),
                StoryPriority.order(Arrays.<Object>asList(x, bob, ann, carl), StoryPriority::accountsWhenOn, READER));
    }

    @Test
    public void offPausedAnEmptyListAndUnreadySettingsLeaveTheRowAlone() {
        Reel x = reel("x", 0);
        Reel zed = reel("zed", 0);
        List<Object> tray = Arrays.<Object>asList(x, zed);
        assertEquals(Arrays.<Object>asList(zed, x), StoryPriority.order(tray, StoryPriority::accountsWhenOn, READER));
        Settings.STORY_PRIORITY.save(false);
        assertSame(tray, StoryPriority.order(tray, StoryPriority::accountsWhenOn, READER));
        Settings.STORY_PRIORITY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(tray, StoryPriority.order(tray, StoryPriority::accountsWhenOn, READER));
        PauseForTests.resume();
        Settings.STORY_PRIORITY_ACCOUNTS.save("");
        assertSame(tray, StoryPriority.order(tray, StoryPriority::accountsWhenOn, READER));
    }

    @Test
    public void aFailingReaderGivesTheRowBackAndNullsAreHarmless() {
        List<Object> tray = Arrays.<Object>asList(reel("x", 0), reel("ann", 0));
        StoryPriority.Reader broken = new StoryPriority.Reader() {
            @Override
            public int seen(Object reel) {
                throw new IllegalStateException("boom");
            }

            @Override
            public String username(Object reel) {
                return null;
            }
        };
        assertSame(tray, StoryPriority.order(tray, () -> Arrays.asList("ann"), broken));
        assertEquals(null, StoryPriority.order(null, () -> Arrays.asList("ann"), READER));
    }
}
