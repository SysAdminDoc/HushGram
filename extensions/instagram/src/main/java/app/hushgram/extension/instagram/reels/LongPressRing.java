/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.List;

/**
 * Where the floating buttons of a long press go (#943), worked out in pixels with nothing of Android's
 * in it, so it can be checked on its own. Each button is a disc with its label centered under it. They
 * go round the finger on an arc, over it when there's room and under it when there isn't, and no disc
 * covers another disc or a label and no two labels touch. When the arc can't hold them its radius grows
 * a step at a time, then the arc opens wider round the finger, then it turns toward the side of the
 * screen with more room. Near an edge or a corner, where no arc round the finger fits on the screen,
 * the arc that has to move least is moved onto the screen whole, so its buttons keep their spacing.
 * Nothing is made smaller.
 */
final class LongPressRing {
    /** One button: a disc, and its label centered under it after a gap. In pixels. */
    static final class Part {
        final int disc;
        final int labelWidth;
        final int labelHeight;
        final int between;

        Part(int disc, int labelWidth, int labelHeight, int between) {
            this.disc = disc;
            this.labelWidth = labelWidth;
            this.labelHeight = labelHeight;
            this.between = between;
        }

        int width() {
            return Math.max(disc, labelWidth);
        }

        int height() {
            return disc + between + labelHeight;
        }
    }

    /** The part of the screen the buttons stay on and the spacing they keep, in pixels. */
    static final class Room {
        final int left;
        final int top;
        final int right;
        final int bottom;
        /** The least space between a part of one button and a part of another. */
        final int gap;
        /** How far from the finger every disc and label stays. */
        final int clear;
        /** The arc's first radius, how much it grows each step, and the most it grows to. */
        final int radius;
        final int step;
        final int most;
        /** How far the arc may be moved off the finger and still count as round it. */
        final int nudge;

        Room(int left, int top, int right, int bottom, int gap, int clear, int radius, int step, int most, int nudge) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.gap = gap;
            this.clear = clear;
            this.radius = radius;
            this.step = Math.max(1, step);
            this.most = Math.max(radius, most);
            this.nudge = nudge;
        }
    }

    /** Where each button's top left corner goes, in the room's pixels. */
    static final class Layout {
        private final int[] lefts;
        private final int[] tops;

        Layout(int[] lefts, int[] tops) {
            this.lefts = lefts;
            this.tops = tops;
        }

        int count() {
            return lefts.length;
        }

        int left(int button) {
            return lefts[button];
        }

        int top(int button) {
            return tops[button];
        }
    }

    private LongPressRing() {
    }

    /** Lays [parts] out round the finger at ([x], [y]) in [room]. */
    static Layout place(Room room, float x, float y, List<Part> parts) {
        int count = parts.size();
        if (count == 0) return new Layout(new int[0], new int[0]);
        int fx = Math.round(x);
        int fy = Math.round(y);
        Arc best = null;
        for (int direction : directions(room, fx)) {
            for (double span : spans(count)) {
                for (int radius = room.radius; radius <= room.most; radius += room.step) {
                    Arc arc = new Arc(parts, direction, span, radius);
                    if (!arc.apart(room.gap)) continue;
                    // A bigger radius only makes the arc bigger, so none of them fits either.
                    if (!arc.fitsIn(room)) break;
                    arc.moveOnto(room, fx, fy);
                    if (arc.covers(fx, fy, room.clear)) continue;
                    if (arc.moved() <= room.nudge) return arc.layout(fx, fy);
                    if (best == null || arc.moved() < best.moved()) best = arc;
                    break;
                }
            }
        }
        return best != null ? best.layout(fx, fy) : rows(room, fx, fy, parts);
    }

    /**
     * The ways the arc may face, in degrees counterclockwise from the right, the ones tried first first:
     * up, down, then turned toward the side with more room, then turned away from it.
     */
    static int[] directions(Room room, int fx) {
        int toward = fx <= (room.left + room.right) / 2 ? 1 : -1;
        return new int[]{
                90, -90,
                90 - 45 * toward, -90 + 45 * toward, 90 - 90 * toward,
                90 + 45 * toward, -90 - 45 * toward, 90 + 90 * toward,
        };
    }

    /**
     * How far round the finger the arc reaches, in degrees, narrowest first: the arc the buttons had at
     * first, then wider by steps up to a whole ring with even spacing.
     */
    static double[] spans(int count) {
        if (count < 2) return new double[]{0};
        double first = 180.0 * (count - 1) / (count + 1);
        double whole = 360.0 * (count - 1) / count;
        int wider = 0;
        for (int span = 150; span < whole; span += 30) if (span > first) wider++;
        double[] spans = new double[wider + 2];
        int at = 0;
        spans[at++] = first;
        for (int span = 150; span < whole; span += 30) if (span > first) spans[at++] = span;
        spans[at] = whole;
        return spans;
    }

    /** The buttons on one arc round the finger, each column's top left corner relative to the finger, and how far it was moved. */
    private static final class Arc {
        final List<Part> parts;
        final int[] lefts;
        final int[] tops;
        int moveX;
        int moveY;

        Arc(List<Part> parts, int direction, double span, int radius) {
            this.parts = parts;
            int count = parts.size();
            lefts = new int[count];
            tops = new int[count];
            int[] centerX = new int[count];
            int[] centerY = new int[count];
            for (int i = 0; i < count; i++) {
                double angle = Math.toRadians(count < 2 ? direction : direction + span / 2 - span * i / (count - 1));
                centerX[i] = (int) Math.round(radius * Math.cos(angle));
                centerY[i] = (int) Math.round(-radius * Math.sin(angle));
            }
            // The buttons keep the sheet's order reading across, left to right, or down when they're one over the other.
            boolean reverse = count > 1 && (centerX[count - 1] < centerX[0] || centerX[count - 1] == centerX[0] && centerY[count - 1] < centerY[0]);
            for (int i = 0; i < count; i++) {
                int at = reverse ? count - 1 - i : i;
                Part part = parts.get(i);
                lefts[i] = centerX[at] - part.width() / 2;
                tops[i] = centerY[at] - part.height() / 2;
            }
        }

        /** Whether no part of one button comes within [gap] of a part of another. */
        boolean apart(int gap) {
            int[] a = new int[4];
            int[] b = new int[4];
            for (int i = 0; i < lefts.length; i++) {
                for (int j = i + 1; j < lefts.length; j++) {
                    for (int pi = 0; pi < 2; pi++) {
                        if (!rect(i, pi, 0, 0, a)) continue;
                        for (int pj = 0; pj < 2; pj++) {
                            if (rect(j, pj, 0, 0, b) && near(a, b, gap)) return false;
                        }
                    }
                }
            }
            return true;
        }

        /** Whether the arc is no bigger than the room. */
        boolean fitsIn(Room room) {
            int[] box = box();
            return box[2] - box[0] <= room.right - room.left && box[3] - box[1] <= room.bottom - room.top;
        }

        /** Moves the arc round the finger at ([fx], [fy]) the least it takes to be wholly in the room. */
        void moveOnto(Room room, int fx, int fy) {
            int[] box = box();
            moveX = into(fx + box[0], fx + box[2], room.left, room.right);
            moveY = into(fy + box[1], fy + box[3], room.top, room.bottom);
        }

        double moved() {
            return Math.hypot(moveX, moveY);
        }

        /** Whether a disc or a label, once the arc is moved, comes within [clear] of the finger. */
        boolean covers(int fx, int fy, int clear) {
            int[] r = new int[4];
            for (int i = 0; i < lefts.length; i++) {
                for (int part = 0; part < 2; part++) {
                    if (!rect(i, part, fx + moveX, fy + moveY, r)) continue;
                    if (fx > r[0] - clear && fx < r[2] + clear && fy > r[1] - clear && fy < r[3] + clear) return true;
                }
            }
            return false;
        }

        Layout layout(int fx, int fy) {
            int[] left = new int[lefts.length];
            int[] top = new int[tops.length];
            for (int i = 0; i < lefts.length; i++) {
                left[i] = fx + moveX + lefts[i];
                top[i] = fy + moveY + tops[i];
            }
            return new Layout(left, top);
        }

        /** The bounds of every button's column, relative to the finger. */
        private int[] box() {
            int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int i = 0; i < lefts.length; i++) {
                Part part = parts.get(i);
                box[0] = Math.min(box[0], lefts[i]);
                box[1] = Math.min(box[1], tops[i]);
                box[2] = Math.max(box[2], lefts[i] + part.width());
                box[3] = Math.max(box[3], tops[i] + part.height());
            }
            return box;
        }

        /** Button [button]'s disc (part 0) or label (part 1), moved by ([dx], [dy]), into [out]; false when it has no size. */
        private boolean rect(int button, int part, int dx, int dy, int[] out) {
            return LongPressRing.rect(parts.get(button), lefts[button] + dx, tops[button] + dy, part, out);
        }
    }

    /**
     * The disc (part 0) or the label (part 1) of a button whose column's top left corner is at ([left], [top]),
     * as left, top, right, bottom, into [out]: both centered across the column, the way a vertical LinearLayout
     * centering its children puts them. False when the part has no size.
     */
    static boolean rect(Part part, int left, int top, int which, int[] out) {
        int width = part.width();
        if (which == 0) {
            out[0] = left + (width - part.disc) / 2;
            out[1] = top;
            out[2] = out[0] + part.disc;
            out[3] = top + part.disc;
            return part.disc > 0;
        }
        out[0] = left + (width - part.labelWidth) / 2;
        out[1] = top + part.disc + part.between;
        out[2] = out[0] + part.labelWidth;
        out[3] = out[1] + part.labelHeight;
        return part.labelWidth > 0 && part.labelHeight > 0;
    }

    /** Whether rectangles [a] and [b] overlap or come within [gap] of each other. */
    static boolean near(int[] a, int[] b, int gap) {
        return a[0] < b[2] + gap && b[0] < a[2] + gap && a[1] < b[3] + gap && b[1] < a[3] + gap;
    }

    /** How far to move a span from [low] to [high] so it's between [min] and [max]. */
    private static int into(int low, int high, int min, int max) {
        if (low < min) return min - low;
        if (high > max) return max - high;
        return 0;
    }

    /**
     * When no arc fits at all: rows as wide as the room takes, under the finger, or over it when there's
     * no room under it. Every button gets a cell as wide as the widest, so none of them touch.
     */
    private static Layout rows(Room room, int fx, int fy, List<Part> parts) {
        int count = parts.size();
        int widest = 0;
        for (Part part : parts) widest = Math.max(widest, part.width());
        int cell = widest + room.gap;
        int across = Math.max(1, Math.min(count, (room.right - room.left + room.gap) / Math.max(1, cell)));
        int rowCount = (count + across - 1) / across;
        int[] rowHeights = new int[rowCount];
        for (int i = 0; i < count; i++) rowHeights[i / across] = Math.max(rowHeights[i / across], parts.get(i).height());
        int height = room.gap * (rowCount - 1);
        for (int rowHeight : rowHeights) height += rowHeight;
        int width = across * cell - room.gap;
        int left = Math.max(room.left, Math.min(fx - width / 2, room.right - width));
        int top = fy + room.clear;
        if (top + height > room.bottom) top = fy - room.clear - height;
        top = Math.max(room.top, Math.min(top, room.bottom - height));
        int[] lefts = new int[count];
        int[] tops = new int[count];
        int rowTop = top;
        for (int i = 0; i < count; i++) {
            if (i > 0 && i % across == 0) rowTop += rowHeights[i / across - 1] + room.gap;
            lefts[i] = left + (i % across) * cell + (widest - parts.get(i).width()) / 2;
            tops[i] = rowTop;
        }
        return new Layout(lefts, tops);
    }
}
