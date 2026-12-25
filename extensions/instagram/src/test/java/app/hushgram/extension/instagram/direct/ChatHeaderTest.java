/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.HashMap;
import java.util.Map;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Both of Instagram's chat headers, built the way the code reads them (#1214, #1205): the old one, a row in the chat's
 * header bar with the back button, the name and the row of call buttons, and the centered one, a frame in that bar
 * drawn in Compose with a plain view moved onto each of its round buttons. One model names the header and finds where
 * our buttons go and the name on each, and the parts that put buttons in the header or glaze it read it.
 */
@RunWith(RobolectricTestRunner.class)
public class ChatHeaderTest {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private LinearLayout screen;
    private LinearLayout bar;
    private FrameLayout chat;

    @Before
    public void build() {
        HookStatus.clear();
        ChatHeader.resetForTests();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        screen = new LinearLayout(activity);
        screen.setOrientation(LinearLayout.VERTICAL);
        bar = new LinearLayout(activity);
        bar.setId(View.generateViewId());
        chat = new FrameLayout(activity);
        chat.setId(View.generateViewId());
        screen.addView(bar, new LinearLayout.LayoutParams(MATCH, 132));
        screen.addView(chat, new LinearLayout.LayoutParams(MATCH, 1800));
        activity.setContentView(screen);
        Map<String, Drawable> icons = new HashMap<>();
        icons.put(ChatPager.BUTTON_ICONS[0], new ColorDrawable(Color.WHITE));
        ChatPager.iconsForTests = icons;
    }

    @After
    public void restore() {
        MessagesLock.idsForTests = null;
        GlassChat.idsForTests = null;
        ChatPager.iconsForTests = null;
        ChatHeader.resetForTests();
        HookStatus.clear();
    }

    /** The ids both lookups use, the chat lock's and the glass's. */
    private void ids(Map<String, Integer> ids) {
        ids.put(ChatHeader.BAR, bar.getId());
        ids.put(ChatHeader.CHAT, chat.getId());
        MessagesLock.idsForTests = new HashMap<>(ids);
        GlassChat.idsForTests = new HashMap<>(ids);
    }

    /** The old header as Instagram inflates it into the chat's header bar: back, the name and its line, the row. */
    private TextView oldHeader(LinearLayout row) {
        ImageView back = new ImageView(activity);
        back.setId(View.generateViewId());
        LinearLayout nameArea = new LinearLayout(activity);
        nameArea.setId(View.generateViewId());
        nameArea.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(activity);
        title.setId(View.generateViewId());
        title.setText("Sam");
        TextView subtitle = new TextView(activity);
        subtitle.setId(View.generateViewId());
        nameArea.addView(title);
        nameArea.addView(subtitle);
        row.setId(View.generateViewId());
        row.addView(new ImageView(activity), new LinearLayout.LayoutParams(66, 66));
        row.addView(new ImageView(activity), new LinearLayout.LayoutParams(66, 66));
        bar.addView(back, new LinearLayout.LayoutParams(66, 66));
        bar.addView(nameArea, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 66));
        Map<String, Integer> ids = new HashMap<>();
        ids.put(ChatHeader.BACK, back.getId());
        ids.put(ChatHeader.NAME_AREA, nameArea.getId());
        ids.put(ChatHeader.TITLES[0], title.getId());
        ids.put(ChatHeader.SUBTITLE, subtitle.getId());
        ids.put(ChatHeader.BUTTON_ROW, row.getId());
        ids(ids);
        return title;
    }

    /**
     * The centered header as Instagram puts it in the chat's header bar: a frame with the ComposeView first, then a
     * plain view per button, sized and moved onto it, the three-dot button's on the right. The old header's ids are
     * in the build all the same.
     */
    private FrameLayout centeredHeader() {
        FrameLayout frame = new FrameLayout(activity);
        frame.addView(new SeenChoiceButtonTest.ComposeView(activity), new FrameLayout.LayoutParams(MATCH, 132));
        frame.addView(new View(activity), new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
        View more = new View(activity);
        frame.addView(more, new FrameLayout.LayoutParams(110, 110, Gravity.TOP | Gravity.LEFT));
        more.setTranslationX(950);
        more.setTranslationY(11);
        bar.addView(frame, new LinearLayout.LayoutParams(MATCH, 132));
        Map<String, Integer> ids = new HashMap<>();
        ids.put(ChatHeader.BACK, View.generateViewId());
        ids.put(ChatHeader.NAME_AREA, View.generateViewId());
        ids.put(ChatHeader.TITLES[0], View.generateViewId());
        ids.put(ChatHeader.SUBTITLE, View.generateViewId());
        ids.put(ChatHeader.BUTTON_ROW, View.generateViewId());
        ids(ids);
        return frame;
    }

    @Test
    public void theOldHeaderHasItsRowAndItsName() {
        LinearLayout row = new LinearLayout(activity);
        TextView title = oldHeader(row);
        ShadowLooper.idleMainLooper();

        ChatHeader header = ChatHeader.of(chat);
        assertNotNull(header);
        assertEquals(ChatHeader.OLD, header.kind);
        assertFalse(header.centered());
        assertSame("our buttons join the row of call buttons", row, header.buttons);
        assertSame("the name", title, header.title);
        assertSame("the bar holds the whole header", bar, header.holder);
        assertSame(header.holder, ChatHeader.of(chat, GlassChat::id, GlassChat.REACH).holder);

        assertSame("the glass takes the same header", bar, GlassChat.find(activity));
        assertSame("the long press and the export read the same name", title, ChatPager.titleIn(chat));
        assertEquals("Sam", ChatPager.nameIn(chat));
        ImageView ours = ChatPager.placeButton(chat);
        assertNotNull(ours);
        assertSame("first in the row, as before", row, ours.getParent());
        assertEquals(0, row.indexOfChild(ours));
        assertEquals("chat header: old", ChatHeader.reportLine(activity));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(FloatingHeader.PLACED));
    }

    @Test
    public void theCenteredHeaderHasItsFrameAndNoNameView() {
        FrameLayout frame = centeredHeader();
        ShadowLooper.idleMainLooper();

        ChatHeader header = ChatHeader.of(chat);
        assertNotNull(header);
        assertEquals(ChatHeader.CENTERED, header.kind);
        assertTrue(header.centered());
        assertSame("our buttons go in the frame it's drawn in", frame, header.buttons);
        assertNull("Compose draws the name, there's no view of it", header.title);
        assertSame("the bar holds the whole header", bar, header.holder);

        assertSame("the glass takes the same header", bar, GlassChat.find(activity));
        assertNull(ChatPager.titleIn(chat));
        ImageView ours = ChatPager.placeButton(chat);
        assertNotNull(ours);
        assertSame("in the frame", frame, ours.getParent());
        assertTrue(ChatHeader.holdsCentered(ours));
        assertEquals("left of the three-dot button", 950f - 110f, ours.getTranslationX(), 0f);
        assertEquals("chat header: centered", ChatHeader.reportLine(activity));
    }

    @Test
    public void theReportNamesTheLastChatsHeaderOnceItsClosed() {
        assertNull("no chat seen yet, no line", ChatHeader.reportLine(activity));
        centeredHeader();
        ShadowLooper.idleMainLooper();
        assertNotNull(ChatHeader.of(chat));

        chat.setVisibility(View.GONE);
        assertEquals("chat header: no chat open, the last one had the centered header", ChatHeader.reportLine(activity));
        assertEquals("chat header: no chat open, the last one had the centered header", ChatHeader.reportLine(null));
    }

    @Test
    public void aChatWithNeitherHeaderYetHasNone() {
        ids(new HashMap<>());
        ShadowLooper.idleMainLooper();

        assertNull(ChatHeader.of(chat));
        assertNull(GlassChat.find(activity));
        assertNull(ChatPager.placeButton(chat));
        assertEquals("chat header: none found in the open chat", ChatHeader.reportLine(activity));
    }
}
