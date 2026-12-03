/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The tile and chevron drawing is ported from the southstar21 settings menu (Icons.java), with
 * glyphs added for HushGram's own categories.
 */
package app.hushgram.extension.instagram.settings;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Map;

/**
 * The settings screen's icons, drawn in code: a white glyph on a rounded square with a soft
 * gradient, and the thin chevron. The tile's shape and gradient are the southstar21 menu's; each
 * glyph is drawn for the one category it stands for, and carries that category's colour.
 */
final class SettingsGlyphs {
    private SettingsGlyphs() { }

    /** A category's glyph, with the colour its tile is filled with unless a caller picks another. */
    enum Glyph {
        /** The generic tile, for an icon that has no glyph of its own. */
        PATCH(0xFF5E5CE6),
        RESTART(0xFFFF2D55), RESET(0xFF32ADE6),
        SHIELD(0xFF5E5CE6), SPARKLE(0xFFAF52DE), PLANE(0xFF34C759), BUBBLE(0xFF0A84FF),
        FEED(0xFF32ADE6), COMPASS(0xFF30B0C7), PERSON(0xFF00C7BE), REEL(0xFFFF2D55),
        STORY(0xFFFF6B35), BELL(0xFFFF3B30), DOWNLOAD(0xFF34C759), STORAGE(0xFF8E8E93),
        PLAY(0xFFFF9500), SHARE(0xFF30B0C7), GEAR(0xFF8E8E93), LAYOUT(0xFF5E5CE6),
        TAB_BAR(0xFF0A84FF), BATTERY(0xFF34C759), PAUSE(0xFFFF9500), WARNING(0xFFFF9F0A),
        HISTORY(0xFF30B0C7), BACKUP(0xFF0A84FF), CALENDAR(0xFFFF3B30), INFO(0xFF8E8E93),
        GLASS(0xFF32ADE6);

        final int color;

        Glyph(int color) {
            this.color = color;
        }
    }

    /** The glyph each category icon stands for. An icon that is not here gets {@link Glyph#PATCH}. */
    private static final Map<String, Glyph> BY_ICON = new HashMap<>();

    static {
        BY_ICON.put(SettingsIcons.AI, Glyph.SPARKLE);
        BY_ICON.put(SettingsIcons.PRIVACY, Glyph.SHIELD);
        BY_ICON.put(SettingsIcons.CHATS, Glyph.PLANE);
        BY_ICON.put(SettingsIcons.COMMENTS, Glyph.BUBBLE);
        BY_ICON.put(SettingsIcons.FEED, Glyph.FEED);
        BY_ICON.put(SettingsIcons.EXPLORE, Glyph.COMPASS);
        BY_ICON.put(SettingsIcons.REELS, Glyph.REEL);
        BY_ICON.put(SettingsIcons.STORIES, Glyph.STORY);
        BY_ICON.put(SettingsIcons.DOWNLOADS, Glyph.DOWNLOAD);
        BY_ICON.put(SettingsIcons.STORAGE, Glyph.STORAGE);
        BY_ICON.put(SettingsIcons.PERSON, Glyph.PERSON);
        BY_ICON.put(SettingsIcons.NOTIFICATIONS, Glyph.BELL);
        BY_ICON.put(SettingsIcons.NETWORK, Glyph.SHARE);
        BY_ICON.put(SettingsIcons.PLAYBACK, Glyph.PLAY);
        BY_ICON.put(SettingsIcons.LAYOUT, Glyph.LAYOUT);
        BY_ICON.put(SettingsIcons.TAB_BAR, Glyph.TAB_BAR);
        BY_ICON.put(SettingsIcons.BATTERY, Glyph.BATTERY);
        BY_ICON.put(SettingsIcons.PAUSE, Glyph.PAUSE);
        BY_ICON.put(SettingsIcons.UPDATES, Glyph.WARNING);
        BY_ICON.put(SettingsIcons.ABOUT, Glyph.INFO);
        BY_ICON.put(SettingsIcons.SETTINGS, Glyph.GEAR);
        BY_ICON.put(SettingsIcons.TOOLS, Glyph.BACKUP);
        BY_ICON.put(SettingsIcons.EXPORT, Glyph.BACKUP);
        BY_ICON.put(SettingsIcons.BUILD, Glyph.CALENDAR);
        BY_ICON.put(SettingsIcons.LIQUID_GLASS, Glyph.GLASS);
    }

    /** A white glyph on a rounded square filled with a soft gradient of {@code color}. */
    static Drawable tile(Glyph glyph, int color, float density) {
        return new Tile(glyph, color, density);
    }

    /** The tile in the glyph's own colour. */
    static Drawable tile(Glyph glyph, float density) {
        return new Tile(glyph, glyph.color, density);
    }

    /** A thin "›" in {@code color}, or "‹" when {@code pointsLeft}. */
    static Drawable chevron(int color, float density, boolean pointsLeft) {
        return new Chevron(color, density, pointsLeft);
    }

    /** The glyph for a category's icon. */
    static Glyph forIcon(String icon) {
        Glyph glyph = icon == null ? null : BY_ICON.get(icon);
        return glyph == null ? Glyph.PATCH : glyph;
    }

    private abstract static class Base extends Drawable {
        @Override
        public void setAlpha(int alpha) { }

        @Override
        public void setColorFilter(ColorFilter colorFilter) { }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static final class Tile extends Base {
        private final Glyph glyph;
        private final int color;
        private final float density;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();
        /** The size the fill's gradient was made for, so a redraw at the same size reuses it. */
        private float gradientSize = -1;

        Tile(Glyph glyph, int color, float density) {
            this.glyph = glyph;
            this.color = color;
            this.density = density;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(0xFFFFFFFF);
            solid.setColor(0xFFFFFFFF);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float s = Math.min(w, h);
            canvas.save();
            canvas.translate(getBounds().left + (w - s) / 2f, getBounds().top + (h - s) / 2f);

            if (gradientSize != s) {
                fill.setShader(new LinearGradient(0, 0, 0, s, lighten(color, 0.18f), color, Shader.TileMode.CLAMP));
                gradientSize = s;
            }
            rect.set(0, 0, s, s);
            float corner = s * 0.26f;
            canvas.drawRoundRect(rect, corner, corner, fill);

            stroke.setStrokeWidth(Math.max(1.5f * density, s * 0.075f));
            drawGlyph(canvas, s);
            canvas.restore();
        }

        private void drawGlyph(Canvas canvas, float s) {
            switch (glyph) {
                case RESTART: {
                    rect.set(s * 0.27f, s * 0.27f, s * 0.73f, s * 0.73f);
                    canvas.drawArc(rect, -60, 290, false, stroke);
                    arrowHead(canvas, s * 0.352f, s * 0.324f, s, 320);
                    break;
                }
                case RESET: {
                    rect.set(s * 0.27f, s * 0.27f, s * 0.73f, s * 0.73f);
                    canvas.drawArc(rect, 200, -290, false, stroke);
                    arrowHead(canvas, s * 0.5f, s * 0.27f, s, 180);
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.05f, solid);
                    break;
                }
                case SHIELD: {
                    path.reset();
                    path.moveTo(s * 0.5f, s * 0.2f);
                    path.lineTo(s * 0.75f, s * 0.3f);
                    path.cubicTo(s * 0.75f, s * 0.58f, s * 0.65f, s * 0.72f, s * 0.5f, s * 0.8f);
                    path.cubicTo(s * 0.35f, s * 0.72f, s * 0.25f, s * 0.58f, s * 0.25f, s * 0.3f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    break;
                }
                case BELL: {
                    path.reset();
                    path.moveTo(s * 0.28f, s * 0.64f);
                    path.cubicTo(s * 0.34f, s * 0.58f, s * 0.34f, s * 0.5f, s * 0.34f, s * 0.44f);
                    path.cubicTo(s * 0.34f, s * 0.3f, s * 0.66f, s * 0.3f, s * 0.66f, s * 0.44f);
                    path.cubicTo(s * 0.66f, s * 0.5f, s * 0.66f, s * 0.58f, s * 0.72f, s * 0.64f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.73f, s * 0.04f, solid);
                    break;
                }
                case PERSON: {
                    canvas.drawCircle(s * 0.5f, s * 0.37f, s * 0.13f, stroke);
                    rect.set(s * 0.26f, s * 0.58f, s * 0.74f, s * 0.92f);
                    canvas.drawArc(rect, 195, 150, false, stroke);
                    break;
                }
                case DOWNLOAD: {
                    canvas.drawLine(s * 0.5f, s * 0.24f, s * 0.5f, s * 0.6f, stroke);
                    path.reset();
                    path.moveTo(s * 0.36f, s * 0.48f);
                    path.lineTo(s * 0.5f, s * 0.62f);
                    path.lineTo(s * 0.64f, s * 0.48f);
                    canvas.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(s * 0.26f, s * 0.68f);
                    path.lineTo(s * 0.26f, s * 0.76f);
                    path.lineTo(s * 0.74f, s * 0.76f);
                    path.lineTo(s * 0.74f, s * 0.68f);
                    canvas.drawPath(path, stroke);
                    break;
                }
                case BATTERY: {
                    rect.set(s * 0.2f, s * 0.38f, s * 0.74f, s * 0.62f);
                    canvas.drawRoundRect(rect, s * 0.06f, s * 0.06f, stroke);
                    canvas.drawLine(s * 0.79f, s * 0.46f, s * 0.79f, s * 0.54f, stroke);
                    rect.set(s * 0.26f, s * 0.44f, s * 0.5f, s * 0.56f);
                    canvas.drawRoundRect(rect, s * 0.03f, s * 0.03f, solid);
                    break;
                }
                case INFO: {
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.26f, stroke);
                    canvas.drawLine(s * 0.5f, s * 0.47f, s * 0.5f, s * 0.64f, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.36f, s * 0.04f, solid);
                    break;
                }
                case PLAY: {
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.27f, stroke);
                    path.reset();
                    path.moveTo(s * 0.45f, s * 0.38f);
                    path.lineTo(s * 0.63f, s * 0.5f);
                    path.lineTo(s * 0.45f, s * 0.62f);
                    path.close();
                    canvas.drawPath(path, solid);
                    break;
                }
                case COMPASS: {
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.27f, stroke);
                    path.reset();
                    path.moveTo(s * 0.62f, s * 0.38f);
                    path.lineTo(s * 0.55f, s * 0.55f);
                    path.lineTo(s * 0.38f, s * 0.62f);
                    path.lineTo(s * 0.45f, s * 0.45f);
                    path.close();
                    canvas.drawPath(path, solid);
                    break;
                }
                case SHARE: {
                    float r = s * 0.085f;
                    canvas.drawLine(s * 0.32f, s * 0.5f, s * 0.68f, s * 0.32f, stroke);
                    canvas.drawLine(s * 0.32f, s * 0.5f, s * 0.68f, s * 0.68f, stroke);
                    canvas.drawCircle(s * 0.3f, s * 0.5f, r, solid);
                    canvas.drawCircle(s * 0.7f, s * 0.31f, r, solid);
                    canvas.drawCircle(s * 0.7f, s * 0.69f, r, solid);
                    break;
                }
                case SPARKLE: {
                    sparkle(canvas, s * 0.46f, s * 0.54f, s * 0.22f);
                    sparkle(canvas, s * 0.7f, s * 0.3f, s * 0.08f);
                    break;
                }
                case GEAR: {
                    float outer = s * 0.3f, inner = s * 0.225f;
                    path.reset();
                    for (int i = 0; i < 8; i++) {
                        double mid = Math.toRadians(i * 45 - 90);
                        double[] angles = {mid - Math.toRadians(15), mid - Math.toRadians(9), mid + Math.toRadians(9), mid + Math.toRadians(15)};
                        float[] radii = {inner, outer, outer, inner};
                        for (int j = 0; j < 4; j++) {
                            float x = s * 0.5f + (float) Math.cos(angles[j]) * radii[j];
                            float y = s * 0.5f + (float) Math.sin(angles[j]) * radii[j];
                            if (i == 0 && j == 0) path.moveTo(x, y);
                            else path.lineTo(x, y);
                        }
                    }
                    path.close();
                    canvas.drawPath(path, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.085f, stroke);
                    break;
                }
                case BACKUP: {
                    rect.set(s * 0.22f, s * 0.26f, s * 0.78f, s * 0.42f);
                    canvas.drawRoundRect(rect, s * 0.05f, s * 0.05f, stroke);
                    path.reset();
                    path.moveTo(s * 0.28f, s * 0.42f);
                    path.lineTo(s * 0.28f, s * 0.7f);
                    path.lineTo(s * 0.72f, s * 0.7f);
                    path.lineTo(s * 0.72f, s * 0.42f);
                    canvas.drawPath(path, stroke);
                    canvas.drawLine(s * 0.43f, s * 0.54f, s * 0.57f, s * 0.54f, stroke);
                    break;
                }
                case PLANE: {
                    path.reset();
                    path.moveTo(s * 0.22f, s * 0.47f);
                    path.lineTo(s * 0.78f, s * 0.23f);
                    path.lineTo(s * 0.6f, s * 0.77f);
                    path.lineTo(s * 0.47f, s * 0.55f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    canvas.drawLine(s * 0.47f, s * 0.55f, s * 0.78f, s * 0.23f, stroke);
                    break;
                }
                case BUBBLE: {
                    rect.set(s * 0.2f, s * 0.24f, s * 0.8f, s * 0.66f);
                    canvas.drawRoundRect(rect, s * 0.12f, s * 0.12f, stroke);
                    path.reset();
                    path.moveTo(s * 0.38f, s * 0.66f);
                    path.lineTo(s * 0.34f, s * 0.78f);
                    path.lineTo(s * 0.5f, s * 0.66f);
                    canvas.drawPath(path, stroke);
                    canvas.drawLine(s * 0.35f, s * 0.4f, s * 0.65f, s * 0.4f, stroke);
                    canvas.drawLine(s * 0.35f, s * 0.51f, s * 0.53f, s * 0.51f, stroke);
                    break;
                }
                case FEED: {
                    rect.set(s * 0.24f, s * 0.22f, s * 0.76f, s * 0.78f);
                    canvas.drawRoundRect(rect, s * 0.09f, s * 0.09f, stroke);
                    canvas.drawCircle(s * 0.36f, s * 0.35f, s * 0.04f, solid);
                    canvas.drawLine(s * 0.47f, s * 0.35f, s * 0.64f, s * 0.35f, stroke);
                    rect.set(s * 0.33f, s * 0.48f, s * 0.67f, s * 0.68f);
                    canvas.drawRoundRect(rect, s * 0.04f, s * 0.04f, solid);
                    break;
                }
                case CALENDAR: {
                    rect.set(s * 0.23f, s * 0.27f, s * 0.77f, s * 0.77f);
                    canvas.drawRoundRect(rect, s * 0.09f, s * 0.09f, stroke);
                    canvas.drawLine(s * 0.23f, s * 0.44f, s * 0.77f, s * 0.44f, stroke);
                    canvas.drawLine(s * 0.38f, s * 0.2f, s * 0.38f, s * 0.33f, stroke);
                    canvas.drawLine(s * 0.62f, s * 0.2f, s * 0.62f, s * 0.33f, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.6f, s * 0.055f, solid);
                    break;
                }
                case PAUSE: {
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.27f, stroke);
                    canvas.drawLine(s * 0.43f, s * 0.4f, s * 0.43f, s * 0.6f, stroke);
                    canvas.drawLine(s * 0.57f, s * 0.4f, s * 0.57f, s * 0.6f, stroke);
                    break;
                }
                case REEL: {
                    rect.set(s * 0.23f, s * 0.23f, s * 0.77f, s * 0.77f);
                    canvas.drawRoundRect(rect, s * 0.13f, s * 0.13f, stroke);
                    canvas.drawLine(s * 0.25f, s * 0.41f, s * 0.75f, s * 0.41f, stroke);
                    canvas.drawLine(s * 0.4f, s * 0.41f, s * 0.46f, s * 0.24f, stroke);
                    canvas.drawLine(s * 0.58f, s * 0.41f, s * 0.64f, s * 0.24f, stroke);
                    path.reset();
                    path.moveTo(s * 0.45f, s * 0.5f);
                    path.lineTo(s * 0.6f, s * 0.6f);
                    path.lineTo(s * 0.45f, s * 0.7f);
                    path.close();
                    canvas.drawPath(path, solid);
                    break;
                }
                case STORAGE: {
                    rect.set(s * 0.27f, s * 0.22f, s * 0.73f, s * 0.38f);
                    canvas.drawOval(rect, stroke);
                    canvas.drawLine(s * 0.27f, s * 0.3f, s * 0.27f, s * 0.7f, stroke);
                    canvas.drawLine(s * 0.73f, s * 0.3f, s * 0.73f, s * 0.7f, stroke);
                    rect.set(s * 0.27f, s * 0.4f, s * 0.73f, s * 0.56f);
                    canvas.drawArc(rect, 0, 180, false, stroke);
                    rect.set(s * 0.27f, s * 0.62f, s * 0.73f, s * 0.78f);
                    canvas.drawArc(rect, 0, 180, false, stroke);
                    break;
                }
                case STORY: {
                    rect.set(s * 0.2f, s * 0.2f, s * 0.8f, s * 0.8f);
                    for (int i = 0; i < 3; i++) canvas.drawArc(rect, i * 120 - 80, 90, false, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.13f, solid);
                    break;
                }
                case TAB_BAR: {
                    rect.set(s * 0.23f, s * 0.22f, s * 0.77f, s * 0.78f);
                    canvas.drawRoundRect(rect, s * 0.11f, s * 0.11f, stroke);
                    canvas.drawLine(s * 0.23f, s * 0.6f, s * 0.77f, s * 0.6f, stroke);
                    float dot = s * 0.035f;
                    canvas.drawCircle(s * 0.37f, s * 0.69f, dot, solid);
                    canvas.drawCircle(s * 0.5f, s * 0.69f, dot, solid);
                    canvas.drawCircle(s * 0.63f, s * 0.69f, dot, solid);
                    break;
                }
                case WARNING: {
                    path.reset();
                    path.moveTo(s * 0.5f, s * 0.23f);
                    path.lineTo(s * 0.79f, s * 0.75f);
                    path.lineTo(s * 0.21f, s * 0.75f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    canvas.drawLine(s * 0.5f, s * 0.41f, s * 0.5f, s * 0.55f, stroke);
                    canvas.drawCircle(s * 0.5f, s * 0.65f, s * 0.035f, solid);
                    break;
                }
                case HISTORY: {
                    rect.set(s * 0.27f, s * 0.27f, s * 0.73f, s * 0.73f);
                    canvas.drawArc(rect, 200, -290, false, stroke);
                    arrowHead(canvas, s * 0.5f, s * 0.27f, s, 180);
                    path.reset();
                    path.moveTo(s * 0.5f, s * 0.4f);
                    path.lineTo(s * 0.5f, s * 0.5f);
                    path.lineTo(s * 0.58f, s * 0.56f);
                    canvas.drawPath(path, stroke);
                    break;
                }
                case GLASS: {
                    path.reset();
                    path.moveTo(s * 0.5f, s * 0.2f);
                    path.cubicTo(s * 0.62f, s * 0.36f, s * 0.73f, s * 0.46f, s * 0.73f, s * 0.6f);
                    path.cubicTo(s * 0.73f, s * 0.727f, s * 0.627f, s * 0.83f, s * 0.5f, s * 0.83f);
                    path.cubicTo(s * 0.373f, s * 0.83f, s * 0.27f, s * 0.727f, s * 0.27f, s * 0.6f);
                    path.cubicTo(s * 0.27f, s * 0.46f, s * 0.38f, s * 0.36f, s * 0.5f, s * 0.2f);
                    path.close();
                    canvas.drawPath(path, stroke);
                    rect.set(s * 0.38f, s * 0.5f, s * 0.62f, s * 0.74f);
                    canvas.drawArc(rect, 110, 70, false, stroke);
                    break;
                }
                case LAYOUT: {
                    rect.set(s * 0.22f, s * 0.26f, s * 0.78f, s * 0.74f);
                    canvas.drawRoundRect(rect, s * 0.07f, s * 0.07f, stroke);
                    canvas.drawLine(s * 0.45f, s * 0.26f, s * 0.45f, s * 0.74f, stroke);
                    canvas.drawLine(s * 0.45f, s * 0.5f, s * 0.78f, s * 0.5f, stroke);
                    break;
                }
                case PATCH:
                default: {
                    float a = s * 0.25f, b = s * 0.53f, size = s * 0.22f, r = s * 0.06f;
                    rect.set(a, a, a + size, a + size);
                    canvas.drawRoundRect(rect, r, r, solid);
                    rect.set(b, a, b + size, a + size);
                    canvas.drawRoundRect(rect, r, r, stroke);
                    rect.set(a, b, a + size, b + size);
                    canvas.drawRoundRect(rect, r, r, stroke);
                    rect.set(b, b, b + size, b + size);
                    canvas.drawRoundRect(rect, r, r, solid);
                    break;
                }
            }
        }

        /** A four-point star centred at (x, y), {@code r} from the centre to a point. */
        private void sparkle(Canvas canvas, float x, float y, float r) {
            float in = r * 0.28f;
            path.reset();
            path.moveTo(x, y - r);
            path.lineTo(x + in, y - in);
            path.lineTo(x + r, y);
            path.lineTo(x + in, y + in);
            path.lineTo(x, y + r);
            path.lineTo(x - in, y + in);
            path.lineTo(x - r, y);
            path.lineTo(x - in, y - in);
            path.close();
            canvas.drawPath(path, solid);
        }

        /** Small open arrow head at (x, y) pointing along {@code angle} degrees. */
        private void arrowHead(Canvas canvas, float x, float y, float s, float angle) {
            float len = s * 0.12f;
            double a = Math.toRadians(angle);
            double left = a + Math.toRadians(150), right = a - Math.toRadians(150);
            path.reset();
            path.moveTo(x + (float) Math.cos(left) * len, y + (float) Math.sin(left) * len);
            path.lineTo(x, y);
            path.lineTo(x + (float) Math.cos(right) * len, y + (float) Math.sin(right) * len);
            canvas.drawPath(path, stroke);
        }

        private static int lighten(int color, float amount) {
            int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
            r += Math.round((255 - r) * amount);
            g += Math.round((255 - g) * amount);
            b += Math.round((255 - b) * amount);
            return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
        }
    }

    private static final class Chevron extends Base {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final boolean pointsLeft;

        Chevron(int color, float density, boolean pointsLeft) {
            this.pointsLeft = pointsLeft;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth((pointsLeft ? 2.4f : 2f) * density);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            float cx = getBounds().left + w / 2f, cy = getBounds().top + h / 2f;
            float dx = Math.min(w, h) * 0.18f, dy = Math.min(w, h) * 0.36f;
            if (pointsLeft) dx = -dx;
            path.reset();
            path.moveTo(cx - dx, cy - dy);
            path.lineTo(cx + dx, cy);
            path.lineTo(cx - dx, cy + dy);
            canvas.drawPath(path, paint);
        }
    }
}
