/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * #943: where the long press buttons go, worked out on its own in pixels. For a press anywhere on two
 * screens, 720x1600 at density 320 and 1080x2340 at density 450, with five and with six buttons whose
 * labels are as big as a label gets, every disc and label is on the screen, none covers another or the
 * finger, and no two labels touch.
 */
public class LongPressRingTest {
    /** A screen: its size in pixels and its density as a scale. */
    private static final class Screen {
        final String name;
        final int width;
        final int height;
        final float density;

        Screen(String name, int width, int height, int dpi) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.density = dpi / 160f;
        }

        int dp(float value) {
            return Math.round(value * density);
        }

        /** The room the overlay gives the buttons: the screen less the status and navigation bars and an 8dp margin. */
        LongPressRing.Room room() {
            return new LongPressRing.Room(dp(8), dp(24) + dp(8), width - dp(8), height - dp(48) - dp(8),
                    dp(4), dp(8), dp(104), dp(8), dp(200), dp(32));
        }

        /**
         * A button with the longest label there is. A label is at most 84dp wide and two lines tall, so the
         * longest one fills both lines. Its lines are taken half again as tall as its 12sp text, taller than
         * Roboto's, for Thai and Arabic.
         */
        LongPressRing.Part longest() {
            int line = Math.round(12 * density * 1.5f);
            return new LongPressRing.Part(dp(52), dp(84), 2 * line + Math.round(12 * density * 0.25f), dp(4));
        }

        /** A button with a short label on one line, like Speed. */
        LongPressRing.Part shortest() {
            int line = Math.round(12 * density * 1.5f);
            return new LongPressRing.Part(dp(52), dp(32), line + Math.round(12 * density * 0.25f), dp(4));
        }

        /** Six buttons, long labels and short ones taking turns, so the columns differ in width and height. */
        List<LongPressRing.Part> mixed() {
            List<LongPressRing.Part> parts = new ArrayList<>();
            for (int i = 0; i < 6; i++) parts.add(i % 2 == 0 ? longest() : shortest());
            return parts;
        }
    }

    private static final Screen SMALL = new Screen("720x1600 at 320", 720, 1600, 320);
    private static final Screen LARGE = new Screen("1080x2340 at 450", 1080, 2340, 450);

    /** The longest string in the fifteen tables wraps past one line of a label even at a narrow average letter. */
    @Test
    public void theLongestLabelFillsBothLines() throws IOException {
        String longest = longestTranslation();
        float letter = 12 * 0.45f;
        assertTrue(longest, longest.length() * letter > 2 * 84);
    }

    /**
     * A press anywhere on either screen, with five or six buttons of the longest label, and six whose labels
     * differ: all on the screen, none over another, the labels apart.
     */
    @Test
    public void aPressAnywhereLaysTheButtonsOutApart() {
        for (Screen screen : new Screen[]{SMALL, LARGE}) {
            List<List<LongPressRing.Part>> sets = Arrays.asList(
                    Collections.nCopies(5, screen.longest()), Collections.nCopies(6, screen.longest()), screen.mixed());
            for (List<LongPressRing.Part> parts : sets) {
                int checked = 0;
                for (int y : points(screen.height, screen.dp(15))) {
                    for (int x : points(screen.width, screen.dp(15))) {
                        check(screen, parts.size() + " buttons", parts, x, y);
                        checked++;
                    }
                }
                assertTrue(screen.name + ": " + checked + " presses", checked > 1000);
            }
        }
    }

    /** The press from the report, near the top on the left, and the four corners. */
    @Test
    public void theReportedPressAndTheCorners() {
        int[][] presses = {{200, 280}, {0, 0}, {719, 0}, {0, 1599}, {719, 1599}};
        for (int count : new int[]{5, 6}) {
            List<LongPressRing.Part> parts = Collections.nCopies(count, SMALL.longest());
            for (int[] press : presses) check(SMALL, count + " buttons", parts, press[0], press[1]);
        }
    }

    /** In the middle of the screen the buttons go round the finger, none of them under it, the first ones above it. */
    @Test
    public void inTheMiddleTheyGoRoundTheFingerFromAbove() {
        for (Screen screen : new Screen[]{SMALL, LARGE}) {
            for (int count : new int[]{3, 5, 6}) {
                List<LongPressRing.Part> parts = Collections.nCopies(count, screen.longest());
                int x = screen.width / 2;
                int y = screen.height / 2;
                LongPressRing.Layout layout = LongPressRing.place(screen.room(), x, y, parts);
                double nearest = Double.MAX_VALUE;
                double farthest = 0;
                boolean above = false;
                for (int i = 0; i < count; i++) {
                    LongPressRing.Part part = parts.get(i);
                    double cx = layout.left(i) + part.width() / 2.0;
                    double cy = layout.top(i) + part.height() / 2.0;
                    double distance = Math.hypot(cx - x, cy - y);
                    nearest = Math.min(nearest, distance);
                    farthest = Math.max(farthest, distance);
                    if (cy < y) above = true;
                }
                String what = screen.name + ", " + count + " buttons";
                assertTrue(what + ": round the finger, " + nearest + " to " + farthest, farthest - nearest < screen.dp(2));
                assertTrue(what + ": over the finger", above);
                check(screen, what, parts, x, y);
            }
        }
    }

    /**
     * Near the top, where an arc over the finger has no room, the arc turns under it: the middle button sits
     * straight under the finger, and three buttons all go under it.
     */
    @Test
    public void nearTheTopTheyGoUnderTheFinger() {
        for (Screen screen : new Screen[]{SMALL, LARGE}) {
            for (int count : new int[]{3, 5}) {
                List<LongPressRing.Part> parts = Collections.nCopies(count, screen.longest());
                int x = screen.width / 2;
                int y = screen.dp(140);
                LongPressRing.Layout layout = LongPressRing.place(screen.room(), x, y, parts);
                String what = screen.name + ", " + count + " buttons";
                int middle = count / 2;
                int middleX = layout.left(middle) + parts.get(middle).width() / 2;
                assertTrue(what + ": the middle button straight under the finger, at " + middleX, Math.abs(middleX - x) <= 1);
                assertTrue(what + ": the middle button under the finger", layout.top(middle) > y);
                if (count == 3) {
                    for (int i = 0; i < count; i++) assertTrue(what + ": button " + i + " under the finger", layout.top(i) > y);
                }
                check(screen, what, parts, x, y);
            }
        }
    }

    /** A single button sits straight over the finger. */
    @Test
    public void oneButtonSitsOverTheFinger() {
        LongPressRing.Part part = SMALL.longest();
        LongPressRing.Layout layout = LongPressRing.place(SMALL.room(), 360, 800, Collections.singletonList(part));
        assertEquals(1, layout.count());
        assertEquals(360 - part.width() / 2, layout.left(0));
        assertTrue(layout.top(0) + part.height() < 800);
    }

    /** Every disc and label of [parts] laid out for a press at ([x], [y]) is in the room, apart from the others and off the finger. */
    private static void check(Screen screen, String what, List<LongPressRing.Part> parts, int x, int y) {
        LongPressRing.Room room = screen.room();
        LongPressRing.Layout layout = LongPressRing.place(room, x, y, parts);
        String where = screen.name + ", " + what + ", a press at (" + x + "," + y + ")";
        assertEquals(where, parts.size(), layout.count());
        List<int[]> rects = new ArrayList<>();
        List<Integer> owners = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            for (int which = 0; which < 2; which++) {
                int[] r = new int[4];
                assertTrue(LongPressRing.rect(parts.get(i), layout.left(i), layout.top(i), which, r));
                String part = (which == 0 ? "disc " : "label ") + i;
                assertTrue(where + ": " + part + " on the screen " + str(r),
                        r[0] >= room.left && r[1] >= room.top && r[2] <= room.right && r[3] <= room.bottom);
                assertFalse(where + ": " + part + " under the finger " + str(r), x >= r[0] && x < r[2] && y >= r[1] && y < r[3]);
                rects.add(r);
                owners.add(i);
            }
        }
        for (int a = 0; a < rects.size(); a++) {
            for (int b = a + 1; b < rects.size(); b++) {
                if (owners.get(a).equals(owners.get(b))) continue;
                // One pixel apart at least: overlapping or touching both fail.
                assertFalse(where + ": " + str(rects.get(a)) + " and " + str(rects.get(b)) + " touch",
                        LongPressRing.near(rects.get(a), rects.get(b), 1));
            }
        }
    }

    /** Points from 0 to [size] - 1 every [step], both ends included. */
    private static List<Integer> points(int size, int step) {
        List<Integer> points = new ArrayList<>();
        for (int at = 0; at < size - 1; at += step) points.add(at);
        points.add(size - 1);
        return points;
    }

    private static String str(int[] r) {
        return "[" + r[0] + "," + r[1] + "][" + r[2] + "," + r[3] + "]";
    }

    /** The longest translation in the fifteen tables. */
    private static String longestTranslation() throws IOException {
        File tables = new File(root(), "extensions/shared/library/src/main/l10n");
        File[] files = tables.listFiles((dir, name) -> name.endsWith(".tsv"));
        assertTrue("the tables at " + tables, files != null && files.length == 15);
        String longest = "";
        for (File file : files) {
            try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.startsWith("#")) continue;
                    int tab = line.indexOf('\t');
                    if (tab < 0) continue;
                    String translation = line.substring(tab + 1);
                    if (translation.length() > longest.length()) longest = translation;
                }
            }
        }
        return longest;
    }

    private static File root() {
        for (File dir = new File("").getAbsoluteFile(); dir != null; dir = dir.getParentFile()) {
            if (new File(dir, "settings.gradle.kts").isFile() && new File(dir, "provenance.json").isFile()) return dir;
        }
        throw new AssertionError("no repository root above " + new File("").getAbsolutePath());
    }
}
