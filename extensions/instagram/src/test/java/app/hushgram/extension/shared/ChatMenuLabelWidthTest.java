/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The shortcut chat's row in a chat's long press menu fits uncut in English and every table (#988). On a 720 px wide
 * screen the menu draws its rows in Roboto at 32 px and cuts at about 180 px: Add labels and Organize fit, Set
 * reminder and Mark as read end in an ellipsis, and Set as the shortcut chat showed as "Set as the...".
 */
public class ChatMenuLabelWidthTest {
    /** Roboto Regular's advance widths at 32 px, for printable ASCII from the space to the tilde. */
    private static final int[] ASCII = {
            8, 8, 10, 20, 19, 24, 20, 6, 11, 11, 14, 18, 6, 10, 9, 13,
            18, 18, 18, 18, 18, 18, 18, 18, 18, 18, 8, 7, 16, 17, 17, 15,
            29, 21, 20, 21, 21, 19, 18, 22, 23, 9, 17, 20, 18, 29, 23, 22,
            20, 22, 20, 18, 20, 20, 20, 28, 20, 19, 19, 9, 13, 9, 13, 16,
            10, 17, 17, 16, 17, 16, 12, 17, 17, 7, 7, 16, 7, 27, 17, 17,
            17, 17, 11, 16, 11, 17, 16, 24, 16, 15, 15, 11, 9, 12, 22,
    };

    /** Noto Sans Thai UI's consonants average 21 px at 32 px, Noto Naskh Arabic UI's joined letters 15. */
    private static final int THAI = 24, ARABIC = 16, ELLIPSIS = 21, FULL = 32;

    private static final String CUT = "…";

    /** The widest text the menu showed before its ellipsis, so the room a row has is at least this. */
    private static final int ROOM = Math.min(width("Set remind" + CUT), width("Mark as un" + CUT));

    private static final Pattern L10N = Pattern.compile("L10n\\.t\\(\"([^\"]+)\"\\)");

    @Test
    public void theModelReadsInstagramsOwnRowsTheWayTheEmulatorShowedThem() {
        for (String shown : new String[] {"Add labels", "Organize", "Delete", "Block", "Mute"}) {
            assertTrue(shown + " is " + width(shown) + " against " + ROOM, width(shown) <= ROOM);
        }
        for (String cut : new String[] {"Set reminder", "Mark as read", "Mark as unread", "Set as the shortcut chat"}) {
            assertTrue(cut + " is " + width(cut) + " against " + ROOM, width(cut) > ROOM);
        }
        assertEquals("a Vietnamese tone sits on its letter", width("Loi tat"), width("Lối tắt"));
        assertEquals(4 * FULL, width("快捷聊天"));
    }

    @Test
    public void theShortcutChatRowFitsInEveryLanguage() throws IOException {
        List<String> labels = labels();
        assertEquals("the row's two labels: " + labels, 2, labels.size());
        Set<String> cut = new TreeSet<>();
        for (String english : labels) {
            if (width(english) > ROOM) cut.add("en\t" + english + "\t" + width(english));
            for (String language : L10nTranslations.LANGUAGES) {
                Map<String, String> table = L10nCatalogTest.readTable(language);
                String translated = table.get(english);
                assertTrue(language + " lacks " + english, translated != null);
                if (width(translated) > ROOM) cut.add(language + "\t" + translated + "\t" + width(translated));
            }
        }
        assertEquals("labels past the " + ROOM + " px the menu has", new TreeSet<String>(), cut);
    }

    /** The keys {@code ShortcutChat.label} picks the row's label from. */
    private static List<String> labels() throws IOException {
        File file = new File(L10nCatalogTest.root(),
                "extensions/instagram/src/main/java/app/hushgram/extension/instagram/direct/ShortcutChat.java");
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        int start = text.indexOf("static void label(");
        assertTrue("no label method in " + file, start >= 0);
        int end = text.indexOf("\n    }\n", start);
        Matcher call = L10N.matcher(text.substring(start, end));
        List<String> keys = new ArrayList<>();
        while (call.find()) keys.add(call.group(1));
        return keys;
    }

    /**
     * [text]'s width in px at the menu's size. A mark sitting on a letter takes no room, and a Latin letter with marks
     * is as wide as the letter under them.
     */
    static int width(String text) {
        int width = 0;
        for (int at = 0; at < text.length(); ) {
            int point = text.codePointAt(at);
            at += Character.charCount(point);
            if (Character.getType(point) == Character.NON_SPACING_MARK) continue;
            if (Character.UnicodeScript.of(point) == Character.UnicodeScript.LATIN && point > 0x7E) {
                point = Normalizer.normalize(new String(Character.toChars(point)), Normalizer.Form.NFD).codePointAt(0);
            }
            if (point == 0x131) point = 'i';
            else if (point == 0x111) point = 'd';
            else if (point == 0x110) point = 'D';
            Character.UnicodeScript script = Character.UnicodeScript.of(point);
            if (point >= 0x20 && point <= 0x7E) width += ASCII[point - 0x20];
            else if (point == 0x2026) width += ELLIPSIS;
            else if (script == Character.UnicodeScript.THAI) width += THAI;
            else if (script == Character.UnicodeScript.ARABIC) width += ARABIC;
            else width += FULL;
        }
        return width;
    }
}
