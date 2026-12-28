/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The rows added to Instagram's newer pop-up list: a copy of a plain row the list already has, with
 * a callback that runs the listener and closes the list.
 */
public class PopupRowsTest {
    /** What the patch writes for {@link Item}, whose fields are named in constructor order. */
    static final String ITEM_LAYOUT = Item.class.getName()
            + "|A00,A01,A02,A03,A04,A05,A06,A07,A08,A09,A0A,A0B,A0C,A0D,A0E,A0F,A0G,A0H,A0I,A0J,A0K,A0L,A0M,A0N,A0O,A0P,A0Q,A0R";
    /** What the patch writes for {@link Scrambled}, read off its constructor. */
    static final String SCRAMBLED_LAYOUT = Scrambled.class.getName()
            + "|A00,A01,A02,A03,A04,A05,A06,A07,A08,A09,A0A,A0B,A0F,A0E,A0I,A0D,A0G,A0H,A0C,A0J,A0K,A0L,A0P,A0Q,A0R,A0O,A0N,A0M";

    @Before public void itemLayout() {
        PopupRows.reset();
        PopupRows.layout = () -> ITEM_LAYOUT;
    }

    @After public void patchedLayout() {
        PopupRows.reset();
        PopupRows.layout = ProfilePicture::popupItemFields;
    }

    /**
     * Shaped like the pop-up item: 28 fields named in constructor order, an interface callback fifth,
     * a Boolean ahead of the numbers, so the color is the twelfth argument, the highlight the
     * thirteenth, the label the twentieth and the subtitle the twenty-first.
     */
    static final class Item {
        final Object A00, A01, A02, A03;
        final Callback A04, A05, A06;
        final Object A07, A08, A09;
        final Boolean A0A;
        final Integer A0B, A0C, A0D, A0E, A0F, A0G, A0H, A0I;
        final String A0J, A0K, A0L;
        final boolean A0M, A0N, A0O, A0P, A0Q, A0R;

        Item(Object a0, Object a1, Object a2, Object a3, Callback a4, Callback a5, Callback a6, Object a7, Object a8, Object a9,
                Boolean a10, Integer a11, Integer a12, Integer a13, Integer a14, Integer a15, Integer a16, Integer a17, Integer a18,
                String a19, String a20, String a21, boolean a22, boolean a23, boolean a24, boolean a25, boolean a26, boolean a27) {
            A00 = a0; A01 = a1; A02 = a2; A03 = a3; A04 = a4; A05 = a5; A06 = a6; A07 = a7; A08 = a8; A09 = a9;
            A0A = a10; A0B = a11; A0C = a12; A0D = a13; A0E = a14; A0F = a15; A0G = a16; A0H = a17; A0I = a18;
            A0J = a19; A0K = a20; A0L = a21; A0M = a22; A0N = a23; A0O = a24; A0P = a25; A0Q = a26; A0R = a27;
        }
    }

    /**
     * The same arguments as {@link Item}, stored where Instagram's constructor stores them: the
     * highlight goes to A0F, the last number to A0C, and the six booleans out of order.
     */
    static final class Scrambled {
        final Object A00, A01, A02, A03;
        final Callback A04, A05, A06;
        final Object A07, A08, A09;
        final Boolean A0A;
        final Integer A0B, A0C, A0D, A0E, A0F, A0G, A0H, A0I;
        final String A0J, A0K, A0L;
        final boolean A0M, A0N, A0O, A0P, A0Q, A0R;

        Scrambled(Object a0, Object a1, Object a2, Object a3, Callback a4, Callback a5, Callback a6, Object a7, Object a8, Object a9,
                Boolean a10, Integer a11, Integer a12, Integer a13, Integer a14, Integer a15, Integer a16, Integer a17, Integer a18,
                String a19, String a20, String a21, boolean a22, boolean a23, boolean a24, boolean a25, boolean a26, boolean a27) {
            A00 = a0; A01 = a1; A02 = a2; A03 = a3; A04 = a4; A05 = a5; A06 = a6; A07 = a7; A08 = a8; A09 = a9;
            A0A = a10; A0B = a11; A0F = a12; A0E = a13; A0I = a14; A0D = a15; A0G = a16; A0H = a17; A0C = a18;
            A0J = a19; A0K = a20; A0L = a21; A0P = a22; A0Q = a23; A0R = a24; A0O = a25; A0N = a26; A0M = a27;
        }
    }

    /** Shaped like 0qhV: one void method and one boolean one. */
    public interface Callback {
        boolean closes();
        void run();
    }

    static Item row(String label, Integer color, Integer highlight) {
        return new Item(null, null, null, null, null, null, null, null, null, null, Boolean.FALSE, color, highlight, null, highlight, 3,
                null, 3, null, label, null, null, false, true, false, false, true, false);
    }

    static List<String> labels(List<?> items) {
        List<String> labels = new ArrayList<>();
        for (Object item : items) labels.add(((Item) item).A0J);
        return labels;
    }

    static void tap(Object item) {
        Callback click = ((Item) item).A04;
        click.run();
        assertTrue("the list closes after a tap", click.closes());
    }

    @Test public void aPlainRowIsCopiedWithTheNewLabelAndCallback() {
        List<Object> items = new ArrayList<>();
        Item plain = row("Mute", -1, null);
        items.add(plain);
        int[] taps = {0};
        assertTrue(PopupRows.add(items, view -> taps[0]++, "Copy username"));
        assertEquals(Arrays.asList("Mute", "Copy username"), labels(items));
        Item added = (Item) items.get(1);
        assertEquals("the plain row's own values", Integer.valueOf(3), added.A0F);
        assertEquals(Integer.valueOf(-1), added.A0B);
        assertEquals(plain.A0A, added.A0A);
        assertEquals(plain.A0N, added.A0N);
        assertEquals(plain.A0Q, added.A0Q);
        assertEquals("no icon", null, added.A00);
        assertEquals("no subtitle", null, added.A0K);
        tap(added);
        assertEquals(1, taps[0]);
    }

    @Test public void aListHandedOverAgainKeepsOneRowPerLabel() {
        List<Object> items = new ArrayList<>();
        items.add(row("Mute", -1, null));
        assertTrue(PopupRows.add(items, view -> { }, "Copy username"));
        assertTrue(PopupRows.add(items, view -> { }, "Copy username"));
        assertTrue(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(Arrays.asList("Mute", "Copy username", "Copy bio"), labels(items));
    }

    @Test public void anInstagramRowWithTheSameLabelIsNotMistakenForOurs() {
        List<Object> items = new ArrayList<>();
        items.add(row("Copy username", -1, null));
        assertTrue(PopupRows.add(items, view -> { }, "Copy username"));
        assertEquals(Arrays.asList("Copy username", "Copy username"), labels(items));
    }

    @Test public void theTemplateIsThePlainRowNotAHighlightedOne() {
        List<Object> items = new ArrayList<>();
        items.add(row("Report", 7, 7));
        Item plain = row("Mute", -1, null);
        items.add(plain);
        assertTrue(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(Arrays.asList("Report", "Mute", "Copy bio"), labels(items));
    }

    @Test public void withNoPlainRowNothingIsAdded() {
        List<Object> items = new ArrayList<>();
        items.add(row("Report", 7, 7));
        assertFalse(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(1, items.size());
        assertFalse(PopupRows.add(new ArrayList<>(), view -> { }, "Copy bio"));
    }

    @Test public void anItemOfAnotherShapeIsLeftAlone() {
        List<Object> items = new ArrayList<>();
        items.add("not an item");
        items.add(null);
        assertFalse(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(2, items.size());
    }

    /**
     * The field names don't follow the constructor's order: a reader going by the names would take a
     * field holding a number, never null, for the highlight and every row for a highlighted one. With
     * the constructor's own order the plain row is found, and the copy gets every argument back in its place.
     */
    @Test public void anItemIsReadInItsConstructorsOrder() {
        PopupRows.layout = () -> SCRAMBLED_LAYOUT;
        List<Object> items = new ArrayList<>();
        Object extra = new Object();
        Scrambled report = new Scrambled(null, null, null, null, null, null, null, null, null, extra, Boolean.TRUE, 7, 7, 21, 22, 23, 24, 26, 25,
                "Report", "why", null, true, false, false, true, true, false);
        Scrambled plain = new Scrambled(null, null, null, null, null, null, null, null, null, extra, Boolean.FALSE, -1, null, 21, 22, 23, 24, 26, 25,
                "About this account", "about", null, true, false, false, true, true, false);
        items.add(report);
        items.add(plain);
        int[] taps = {0};
        assertTrue(PopupRows.add(items, view -> taps[0]++, "Save profile picture"));
        assertEquals(3, items.size());
        Scrambled added = (Scrambled) items.get(2);
        assertEquals("Save profile picture", added.A0J);
        assertEquals("no subtitle", null, added.A0K);
        assertEquals("no icon", null, added.A00);
        assertEquals("the plain color", Integer.valueOf(-1), added.A0B);
        assertEquals("no highlight", null, added.A0F);
        for (String name : new String[] {"A09", "A0A", "A0C", "A0D", "A0E", "A0G", "A0H", "A0I", "A0L", "A0M", "A0N", "A0O", "A0P", "A0Q", "A0R"}) {
            assertEquals(name, field(plain, name), field(added, name));
        }
        added.A04.run();
        assertTrue("the list closes after a tap", added.A04.closes());
        assertEquals(1, taps[0]);
    }

    @Test public void withoutThePatchesLayoutNothingIsAdded() {
        PopupRows.layout = () -> null;
        List<Object> items = new ArrayList<>();
        items.add(row("Mute", -1, null));
        assertFalse(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(1, items.size());
    }

    @Test public void aLayoutForAnotherClassIsNotUsed() {
        PopupRows.layout = () -> SCRAMBLED_LAYOUT;
        List<Object> items = new ArrayList<>();
        items.add(row("Mute", -1, null));
        assertFalse(PopupRows.add(items, view -> { }, "Copy bio"));
        assertEquals(1, items.size());
    }

    @Test public void aLayoutNamingAFieldTwiceIsNotUsed() {
        PopupRows.layout = () -> ITEM_LAYOUT.replace("A0B", "A0A");
        List<Object> items = new ArrayList<>();
        items.add(row("Mute", -1, null));
        assertFalse(PopupRows.add(items, view -> { }, "Copy bio"));
    }

    private static Object field(Object item, String name) {
        try {
            java.lang.reflect.Field field = item.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(item);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test public void theCallbackIsAProxyThatKeepsItsIdentity() {
        Object proxy = PopupRows.callback(Callback.class, view -> { });
        assertNotNull(proxy);
        assertSame(proxy, proxy);
        assertTrue(proxy.equals(proxy));
        assertEquals(System.identityHashCode(proxy), proxy.hashCode());
        assertFalse(proxy.equals(new Object()));
    }

    @Test public void aCallbackThatIsntOneBooleanAndOneVoidIsRefused() {
        assertEquals(null, PopupRows.callback(Runnable.class, view -> { }));
    }
}
