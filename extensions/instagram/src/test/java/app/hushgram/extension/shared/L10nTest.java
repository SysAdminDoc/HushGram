/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.os.LocaleList;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * How the catalog picks a language: the phone's list in order, a region falling back to its
 * language, both codes Indonesian goes by, English for everything else, and the pseudo-locales.
 * And that none of it touches the language Instagram itself runs in.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class L10nTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final String KEY = "Hide ads";

    /** A language with no table, so its phone reads English. French was this one until it got its table (#1265). */
    private static final Locale DUTCH = new Locale("nl", "NL");

    @Test
    public void everyLanguageTheBundleCarriesHasATableWithTheKey() {
        assertEquals(Arrays.asList("ar", "de", "es", "fr", "in", "it", "ko", "pt-rbr", "ru", "th", "tr", "uk", "vi", "zh", "zh-rtw"), Arrays.asList(L10nTranslations.LANGUAGES));
        for (String language : L10nTranslations.LANGUAGES) {
            Map<String, String> table = L10nTranslations.of(language);
            assertNotNull(language, table);
            assertTrue(language + " has no row for " + KEY, table.containsKey(KEY));
        }
        assertNull("a language with no table has a table", L10nTranslations.of("nl"));
    }

    @Test
    public void aLanguageAnswersInItsOwnTable() {
        for (String language : L10nTranslations.LANGUAGES) {
            Locale locale = locale(language);
            assertEquals(language, table(language).get(KEY), L10n.t(in(locale), KEY));
        }
    }

    @Test
    public void aRegionFallsBackToItsLanguageAndBrazilianPortugueseStaysBrazilian() {
        assertEquals(table("de").get(KEY), L10n.t(in(new Locale("de", "AT")), KEY));
        assertEquals(table("es").get(KEY), L10n.t(in(new Locale("es", "MX")), KEY));
        assertEquals(table("tr").get(KEY), L10n.t(in(new Locale("tr", "CY")), KEY));
        // Only Brazil has a Portuguese table. Portugal's Portuguese isn't Brazil's, so a phone set
        // to it reads English rather than a neighbour's spelling it never asked for.
        assertEquals(table("pt-rbr").get(KEY), L10n.t(in(new Locale("pt", "BR")), KEY));
        assertEquals(KEY, L10n.t(in(new Locale("pt", "PT")), KEY));
    }

    @Test
    public void indonesianAnswersToBothOfItsCodes() {
        // Android reports the old code "in", a desktop JVM the new "id".
        String indonesian = table("in").get(KEY);
        assertEquals(indonesian, L10nTranslations.of("id").get(KEY));
        assertEquals(indonesian, L10n.t(in(new Locale("in", "ID")), KEY));
        assertEquals(indonesian, L10n.t(in(Locale.forLanguageTag("id-ID")), KEY));
    }

    @Test
    public void traditionalChineseUsesTaiwansTableForItsScriptAndRegions() {
        String translated = table("zh-rtw").get(KEY);
        assertEquals("隱藏廣告", translated);
        for (String tag : Arrays.asList("zh-TW", "zh-Hant", "zh-Hant-TW", "zh-HK", "zh-MO", "zh-Hant-CN")) {
            Context chinese = in(Locale.forLanguageTag(tag));
            assertEquals(tag, translated, L10n.t(chinese, KEY));
            assertEquals(tag, Locale.TAIWAN, L10n.textLocale(chinese));
            assertEquals(tag, "other", L10n.pluralCategory(chinese, 1));
            assertEquals(tag, "已匯入 2 項設定。", L10n.f(chinese, "Imported %1$d settings.", 2));
            assertEquals(tag, "unknown setting", L10n.t(chinese, "unknown setting"));
        }
        assertEquals(translated, L10n.t(in(Locale.TRADITIONAL_CHINESE), KEY));
    }

    /** #659: Simplified Chinese, and Chinese with no script or a mainland region, read Simplified. */
    @Test
    public void simplifiedAndUnspecifiedChineseUseTheSimplifiedTable() {
        String translated = table("zh").get(KEY);
        assertEquals("隐藏广告", translated);
        for (String tag : Arrays.asList("zh", "zh-CN", "zh-SG", "zh-Hans", "zh-Hans-CN", "zh-Hans-TW", "zh-Hans-HK")) {
            Context chinese = in(Locale.forLanguageTag(tag));
            assertEquals(tag, translated, L10n.t(chinese, KEY));
            assertEquals(tag, Locale.CHINESE, L10n.textLocale(chinese));
            assertEquals(tag, "已导入 2 项设置。", L10n.f(chinese, "Imported %1$d settings.", 2));
            assertEquals(tag, "unknown setting", L10n.t(chinese, "unknown setting"));
        }
        assertEquals(translated, L10n.t(in(Locale.SIMPLIFIED_CHINESE), KEY));
        assertEquals(translated, L10n.t(in(Locale.SIMPLIFIED_CHINESE, Locale.GERMANY), KEY));
        assertEquals(translated, L10n.t(in(Locale.SIMPLIFIED_CHINESE, Locale.TAIWAN), KEY));
        // Chinese as a later choice behind a language with no table reads Simplified too.
        assertEquals(translated, L10n.t(in(Locale.JAPAN, Locale.CHINA), KEY));
        assertEquals(table("zh-rtw").get(KEY), L10n.t(in(DUTCH, Locale.TAIWAN), KEY));
        assertEquals(table("zh-rtw").get(KEY), L10n.t(in(Locale.TAIWAN, Locale.SIMPLIFIED_CHINESE), KEY));
        assertEquals(KEY, L10n.t(in(Locale.US, Locale.TAIWAN), KEY));
    }

    /** The two tables name Instagram's screens the way Instagram does on each side of the strait. */
    @Test
    public void theSimplifiedTableUsesInstagramsMainlandLabels() {
        Map<String, String> simplified = table("zh");
        assertEquals(table("zh-rtw").keySet(), simplified.keySet());
        assertEquals("隐藏精选快拍", simplified.get("Hide highlights"));
        assertEquals("隐藏 Reels 标签页", simplified.get("Hide the Reels tab"));
        for (Map.Entry<String, String> row : simplified.entrySet()) {
            String text = row.getValue();
            for (String taiwan : Arrays.asList("限时动态", "贴文", "个人档案", "追踪中", "帐号", "帐户", "「", "」")) {
                assertFalse(row.getKey() + " keeps Taiwan's " + taiwan + ": " + text, text.contains(taiwan));
            }
        }
    }

    @Test
    public void aSecondLanguageAnswersWhenTheFirstHasNoTable() {
        // Android reads string resources down the whole list, and so does the catalog.
        assertEquals(table("de").get(KEY), L10n.t(in(DUTCH, Locale.GERMANY), KEY));
        assertEquals("the first language with a table wins", table("es").get(KEY),
                L10n.t(in(Locale.JAPAN, new Locale("es", "ES"), Locale.GERMANY), KEY));
        assertEquals(Arrays.asList("nl-rnl", "nl", "de-rde", "de"), L10n.tags(in(DUTCH, Locale.GERMANY)));
    }

    /**
     * English is the language the keys are written in, so it answers wherever the phone lists it.
     * An English-first phone with German second read every string in German, which Android's own
     * lookup never gives it.
     */
    @Test
    public void englishAnswersWhereThePhoneListsIt() {
        assertEquals(KEY, L10n.t(in(Locale.US, Locale.GERMANY), KEY));
        assertEquals(KEY, L10n.t(in(DUTCH, Locale.US, Locale.GERMANY), KEY));
        assertEquals("the English list word, not German's", "a, b, and c",
                L10n.join(in(Locale.US, Locale.GERMANY), Arrays.asList("a", "b", "c")));
        assertEquals(table("de").get(KEY), L10n.t(in(DUTCH, Locale.GERMANY, Locale.US), KEY));
    }

    /** Portugal's Portuguese first and Brazil's second: the Brazilian table answers. */
    @Test
    public void aSecondRegionOfTheSameLanguageIsStillTried() {
        assertEquals(table("pt-rbr").get(KEY), L10n.t(in(new Locale("pt", "PT"), new Locale("pt", "BR")), KEY));
        assertEquals(Arrays.asList("pt-rpt", "pt", "pt-rbr"),
                L10n.tags(in(new Locale("pt", "PT"), new Locale("pt", "BR"))));
    }

    /**
     * With no table for the phone's first language, the second one's text comes out, and so do
     * its list word and its plural rule. Tested only where the two languages were the same, a
     * rule read from the phone's first language passed.
     */
    @Test
    public void aSecondLanguagesTextTakesItsOwnListWordAndPluralRule() {
        assertEquals("a, b und c", L10n.join(in(DUTCH, Locale.GERMANY), Arrays.asList("a", "b", "c")));
        Context indonesianSecond = in(DUTCH, new Locale("in", "ID"));
        // Dutch calls 1 "one", and Indonesian has no such form.
        assertEquals("other", L10n.pluralCategory(indonesianSecond, 1));
        assertEquals("one", L10n.pluralCategory(in(DUTCH, Locale.US), 1));
    }

    @Test
    public void aSentenceStartIsRaisedPastAQuoteOrAnIsolateMark() {
        char quote = (char) 0x201E;
        assertEquals(quote + "Speichern", L10n.capitalize(in(Locale.GERMANY), quote + "speichern"));
        char isolate = (char) 0x2068;
        assertEquals(isolate + "Photo", L10n.capitalize(in(Locale.US), isolate + "photo"));
        assertEquals("3 Things", L10n.capitalize(in(Locale.US), "3 things"));
        assertEquals("...", L10n.capitalize(in(Locale.US), "..."));
    }

    /**
     * What goes in an isolate stays in it: its own isolate marks come out and its line breaks
     * become spaces, since either could end the isolate a report leaves out before the text does.
     */
    @Test
    public void anIsolatedValueCannotEndItsIsolateEarly() {
        String open = String.valueOf((char) 0x2068);
        String close = String.valueOf((char) 0x2069);
        assertEquals(open + "Movies/Clips" + close, L10n.isolate("Movies/Clips"));
        assertEquals(open + "Ana and Bo" + close, L10n.isolate("Ana⁩ and⁦ Bo⁧"));
        assertEquals(open + "a b c d e f" + close, L10n.isolate("a\nb\rc d e\u0085f"));
        assertEquals(open + close, L10n.isolate("⁨⁩"));
        assertEquals("", L10n.isolate(""));
    }

    /** A format's numbers come out the phone's way even when its sentence is English. */
    @Test
    public void aFormatWritesItsNumbersThePhonesWay() {
        assertEquals("4,2 MB", L10n.f(in(DUTCH), "%1$.1f MB", 4.2));
        assertEquals("4.2 MB", L10n.f(in(Locale.US), "%1$.1f MB", 4.2));
    }

    @Test
    public void englishAndEveryLanguageWithNoTableReadTheEnglish() {
        assertEquals(KEY, L10n.t(in(Locale.US), KEY));
        assertEquals(KEY, L10n.t(in(DUTCH), KEY));
        assertEquals(KEY, L10n.t(in(Locale.JAPAN, DUTCH), KEY));
        // A string nobody translated is its own English, never an empty label.
        assertEquals("Not a key of any table", L10n.t(in(Locale.GERMANY), "Not a key of any table"));
        assertEquals("", L10n.t(in(Locale.GERMANY), ""));
        assertNull(L10n.t(in(Locale.GERMANY), (String) null));
    }

    @Test
    public void withNoContextTheDefaultLocaleAnswers() {
        SettingsContextRule.withoutContext(() -> assertEquals(KEY, L10n.t(KEY)));
    }

    @Test
    public void aFormatFillsTheTranslationAndFallsBackToTheEnglishWhenItCant() {
        String german = table("de").get("Full report saved to %1$s");
        assertNotNull(german);
        assertEquals(String.format(german, "Movies/Instagram"), L10n.f(in(Locale.GERMANY), "Full report saved to %1$s", "Movies/Instagram"));
        // Numbers are written the phone's way even in English: a Dutch phone reads 4,2.
        assertEquals("4,2 MB of 9 MB", L10n.f(in(DUTCH), "%1$s of %2$s",
                String.format(L10n.locale(in(DUTCH)), "%.1f MB", 4.2), "9 MB"));
    }

    @Test
    public void aListIsJoinedInTheLanguageTheTextCameOutIn() {
        List<String> three = Arrays.asList("a", "b", "c");
        assertEquals("a", L10n.join(in(Locale.US), Arrays.asList("a")));
        assertEquals("a and b", L10n.join(in(Locale.US), Arrays.asList("a", "b")));
        assertEquals("a, b, and c", L10n.join(in(Locale.US), three));
        assertEquals("a, b und c", L10n.join(in(Locale.GERMANY), three));
        assertEquals("a, b y c", L10n.join(in(new Locale("es", "ES")), three));
        assertEquals("a, b ve c", L10n.join(in(new Locale("tr", "TR")), three));
        assertEquals("a, b e c", L10n.join(in(new Locale("pt", "BR")), three));
        // Android calls Indonesian "in", which ICU knows as "id".
        String indonesian = L10n.join(in(new Locale("in", "ID")), three);
        assertTrue(indonesian, indonesian.contains(" dan c"));
        // A Dutch phone has no Dutch table, so the sentence is English and so is its "and".
        assertEquals("a, b, and c", L10n.join(in(DUTCH), three));
        // French has its table (#1265), so its sentences take French's own "et".
        assertEquals("a, b et c", L10n.join(in(Locale.FRANCE), three));
    }

    @Test
    public void aSentenceStartIsRaisedTheWayTheLanguageDoesIt() {
        assertEquals("Indir", L10n.capitalize(in(Locale.US), "indir"));
        // Turkish raises i to a dotted capital.
        assertEquals((char) 0x0130 + "ndir", L10n.capitalize(in(new Locale("tr", "TR")), "indir"));
        assertEquals("", L10n.capitalize(in(Locale.US), ""));
    }

    @Test
    public void aCountTakesTheFormItsLanguageGivesIt() {
        String one = "%1$s. It was set when you patched, so Pause can't turn it off. To rule it out, patch "
                + "again and leave out that patch.";
        String other = "%1$s. They were set when you patched, so Pause can't turn them off. To rule one out, "
                + "patch again and leave out the patch in brackets after it.";
        assertEquals(String.format(one, "x"), L10n.quantity(in(Locale.US), 1, one, other, "x"));
        assertEquals(String.format(other, "x"), L10n.quantity(in(Locale.US), 2, one, other, "x"));
        // Indonesian has no singular form, so even one item takes the other row.
        Context indonesian = in(new Locale("in", "ID"));
        assertEquals("other", L10n.pluralCategory(indonesian, 1));
        assertEquals(String.format(table("in").get(other), "x"), L10n.quantity(indonesian, 1, one, other, "x"));
        // The form follows the language the text is in: Hindi calls 0 "one", English doesn't, and
        // a Hindi phone reads English here. French was the example until it got its table (#1265).
        Locale hindi = new Locale("hi", "IN");
        assertEquals("one", android.icu.text.PluralRules.forLocale(hindi).select(0));
        assertEquals("other", L10n.pluralCategory(in(hindi), 0));
        assertEquals(String.format(other, "x"), L10n.quantity(in(hindi), 0, one, other, "x"));
        // A language with a form English lacks keeps it as a |category row of the other form.
        Map<String, String> polish = new java.util.HashMap<>();
        polish.put(other, "o");
        polish.put(other + "|few", "f");
        assertEquals("f", L10n.pluralRow("few", one, other, polish));
        assertEquals("o", L10n.pluralRow("many", one, other, polish));
        assertEquals(one, L10n.pluralRow("one", one, other, polish));
    }

    /**
     * #1265: French says the one form for 0 as well as 1, and calls a round million "many", a form
     * English hasn't. A count in figures reads the other form there ("1000000 comptes"), so French
     * keeps no |many rows and the lookup falls back to the other row. Expected words are French
     * grammar, not read from the table. Android 17's ICU, since older ones have no French "many".
     */
    @Test
    @Config(sdk = 37)
    public void frenchSaysTheOneFormForZeroAndTheOtherForAMillion() {
        Context french = in(Locale.FRANCE);
        String one = "%1$d account";
        String other = "%1$d accounts";
        assertEquals("one", L10n.pluralCategory(french, 0));
        assertEquals("one", L10n.pluralCategory(french, 1));
        assertEquals("other", L10n.pluralCategory(french, 2));
        assertEquals("many", L10n.pluralCategory(french, 1000000));
        assertNull("French needs no |many row", table("fr").get(other + "|many"));
        assertEquals("0 compte", L10n.quantity(french, 0, one, other));
        assertEquals("1 compte", L10n.quantity(french, 1, one, other));
        assertEquals("2 comptes", L10n.quantity(french, 2, one, other));
        assertEquals("1000000 comptes", L10n.quantity(french, 1000000, one, other));
        assertEquals("1 mention", L10n.quantity(french, 1, "1 mention", "%1$d mentions"));
    }

    /**
     * A one form with no number of its own ("1 mention") only ever means one. Russian and
     * Ukrainian call 21, 31 and 101 "one" too, so 21 mentions read as "1" until any count but 1
     * took the other form.
     */
    @Test
    public void aOneFormWithNoNumberIsNeverSaidOfTwentyOne() {
        Context russian = in(new Locale("ru", "RU"));
        assertEquals("one", L10n.pluralCategory(russian, 21));
        String one = "1 mention";
        String other = "%1$d mentions";
        assertEquals(table("ru").get(one), L10n.quantity(russian, 1, one, other));
        assertEquals(String.format(table("ru").get(other), 21L), L10n.quantity(russian, 21, one, other));
        Context ukrainian = in(new Locale("uk", "UA"));
        assertEquals(String.format(table("uk").get(other), 31L), L10n.quantity(ukrainian, 31, one, other));
        // A one form that carries the number keeps the language's own choice for 21.
        String counted = "Loading older messages. %1$d message so far.";
        String counteds = "Loading older messages. %1$d messages so far.";
        assertEquals(String.format(table("ru").get(counted), 21L), L10n.quantity(russian, 21, counted, counteds));
    }

    /** Ukrainian takes another noun form for 2 to 4, kept as a |few row of the other form. */
    @Test
    public void ukrainianCountsOfTwoToFourTakeTheirOwnForm() {
        Context ukrainian = in(new Locale("uk", "UA"));
        String one = "%1$d account";
        String other = "%1$d accounts";
        assertEquals("few", L10n.pluralCategory(ukrainian, 3));
        assertEquals(String.format(table("uk").get(other + "|few"), 3L), L10n.quantity(ukrainian, 3, one, other));
        assertEquals(String.format(table("uk").get(other + "|many"), 5L), L10n.quantity(ukrainian, 5, one, other));
        assertEquals(String.format(table("uk").get(one), 21L), L10n.quantity(ukrainian, 21, one, other));
        assertNotEquals(table("uk").get(other + "|few"), table("uk").get(other + "|many"));
    }

    /**
     * Counts of 2 to 4 in Ukrainian say "сповіщення", not the "сповіщень" of 5 and up. The table
     * had the 2-to-4 form only for accounts until 2026-12-12, so "3 сповіщень" showed for three
     * notifications. Expected words are Ukrainian grammar, not read from the table.
     */
    @Test
    public void ukrainianTwoToFourReadsRightOnEveryCountedRow() {
        Context ukrainian = in(new Locale("uk", "UA"));
        assertEquals("3 сповіщення", L10n.quantity(ukrainian, 3, "%d notification", "%d notifications"));
        assertEquals("5 сповіщень", L10n.quantity(ukrainian, 5, "%d notification", "%d notifications"));
        assertEquals("2 слова", L10n.quantity(ukrainian, 2, "%1$d word", "%1$d words"));
        assertEquals("Скопійовано 4 повідомлення.",
                L10n.quantity(ukrainian, 4, "Copied %1$d message.", "Copied %1$d messages."));
        assertEquals("Вимкнено 2 типи сповіщень.", L10n.quantity(ukrainian, 2,
                "%1$d notification type is muted.", "%1$d notification types are muted."));
        assertEquals("Опубліковано понад 3 дні тому", L10n.quantity(ukrainian, 3,
                "Posted more than %1$s day ago", "Posted more than %1$s days ago"));
        assertEquals("Опубліковано понад 7 днів тому", L10n.quantity(ukrainian, 7,
                "Posted more than %1$s day ago", "Posted more than %1$s days ago"));
        assertEquals("Коротші за 2 секунди", L10n.quantity(ukrainian, 2,
                "Shorter than %1$s second", "Shorter than %1$s seconds"));
    }

    @Test
    public void enXaDrawsEveryStringAccentedLongerAndBracketed() {
        Context accented = in(new Locale("en", "XA"));
        String shown = L10n.t(accented, KEY);
        assertTrue(shown, shown.startsWith("[") && shown.endsWith("]"));
        assertTrue("en-XA isn't longer: " + shown, shown.length() > KEY.length() * 4 / 3);
        assertFalse("en-XA left the letters plain: " + shown, shown.contains("sponsored"));
        // Placeholders come through whole, so the values put in them read as they are.
        String formatted = L10n.f(accented, "Full report saved to %1$s", "Movies/Instagram");
        assertTrue(formatted, formatted.contains("Movies/Instagram"));
        assertEquals(L10n.pseudolocalize(L10n.ACCENTED, "%1$s of %2$s"), L10n.t(accented, "%1$s of %2$s"));
        assertTrue(L10n.t(accented, "%1$s of %2$s").startsWith("[%1$s "));
        // Second in the list, a pseudo-locale is never reached.
        assertEquals(table("de").get(KEY), L10n.t(in(Locale.GERMANY, new Locale("en", "XA")), KEY));
    }

    @Test
    public void arXbDrawsEveryWordMirroredAndLeavesTheValuesAlone() {
        Context mirrored = in(new Locale("ar", "XB"));
        String shown = L10n.t(mirrored, KEY);
        char override = (char) 0x202E;
        char mark = (char) 0x200F;
        assertEquals("one override per word: " + shown, 2, count(shown, override));
        assertEquals("it has to open with a right-to-left mark, or the line runs left to right", mark, shown.charAt(0));
        String formatted = L10n.f(mirrored, "Full report saved to %1$s", "Movies/Instagram");
        assertTrue(formatted, formatted.contains("Movies/Instagram"));
        assertFalse(formatted, formatted.contains(override + "Movies"));
    }

    @Test
    public void anIsolatedValueIsWrappedInFirstStrongIsolates() {
        String isolated = L10n.isolate("580.0.0.51.74");
        assertEquals((char) 0x2068, isolated.charAt(0));
        assertEquals((char) 0x2069, isolated.charAt(isolated.length() - 1));
        assertEquals("580.0.0.51.74", isolated.substring(1, isolated.length() - 1));
        assertEquals("", L10n.isolate(""));
        assertEquals("", L10n.isolate(null));
    }

    /**
     * The catalog reads the phone's languages and never sets one: Instagram's own screens keep the
     * language Instagram chose, whatever HushGram's text comes out in.
     */
    @Test
    public void readingTheCatalogLeavesInstagramsLanguageAlone() {
        Context application = RuntimeEnvironment.getApplication();
        Locale defaultBefore = Locale.getDefault();
        LocaleList appBefore = application.getResources().getConfiguration().getLocales();

        for (Locale locale : new Locale[]{Locale.GERMANY, new Locale("tr", "TR"), new Locale("en", "XA"),
                new Locale("ar", "XB"), new Locale("in", "ID"), Locale.FRANCE, Locale.TAIWAN,
                Locale.forLanguageTag("zh-Hant"), Locale.SIMPLIFIED_CHINESE}) {
            Context phone = in(locale);
            L10n.t(phone, KEY);
            L10n.f(phone, "Full report saved to %1$s", "x");
            L10n.join(phone, Arrays.asList("a", "b", "c"));
            L10n.capitalize(phone, "indir");
            L10n.quantity(phone, 2, "%1$d", "%1$d");
            assertEquals(locale, phone.getResources().getConfiguration().getLocales().get(0));
        }
        assertEquals(defaultBefore, Locale.getDefault());
        assertEquals(appBefore, application.getResources().getConfiguration().getLocales());
    }

    /**
     * Instagram sets its own language on the application, and an activity or a dialog can carry
     * another. Every lookup answers in the application's, whichever of them asks, or a Back label
     * and the title beside it come out in two languages.
     */
    @Test
    @Config(qualifiers = "de")
    public void anActivitysOwnLanguageNeverReachesTheText() {
        Context englishActivity = configured(Locale.US);
        assertEquals(Locale.US, englishActivity.getResources().getConfiguration().getLocales().get(0));
        assertEquals(table("de").get(KEY), L10n.t(englishActivity, KEY));
        assertEquals(table("de").get("Cancel"), L10n.t(englishActivity, "Cancel"));
        assertEquals("a, b und c", L10n.join(englishActivity, Arrays.asList("a", "b", "c")));
        assertEquals(Locale.GERMANY.getLanguage(), L10n.locale(englishActivity).getLanguage());

        Context germanActivity = configured(Locale.GERMANY);
        RuntimeEnvironment.setQualifiers("en-rUS");
        assertEquals(KEY, L10n.t(germanActivity, KEY));
        assertEquals("Cancel", L10n.t(germanActivity, "Cancel"));
    }

    /** The same English is looked up again after the phone's languages change. */
    @Test
    public void aChangedLanguageListIsNeverAnsweredFromTheLastOne() {
        assertEquals(table("de").get(KEY), L10n.t(in(Locale.GERMANY), KEY));
        assertEquals(table("tr").get(KEY), L10n.t(in(new Locale("tr", "TR")), KEY));
        assertEquals(KEY, L10n.t(in(Locale.US), KEY));
        assertNotEquals(table("de").get(KEY), KEY);
    }

    /**
     * Settings language (#947): a picked table answers whatever Instagram runs in, with its own list
     * word and capitals, and English picked reads English on a German Instagram. Blank, or a pick the
     * bundle has no table for, goes back to Instagram's languages.
     */
    @Test
    public void aPickedLanguageAnswersWhateverInstagramRunsIn() {
        Context english = in(Locale.US);
        Context german = in(Locale.GERMANY);
        BaseSettings.SETTINGS_LANGUAGE.save("de");
        assertEquals(table("de").get(KEY), L10n.t(english, KEY));
        assertEquals("a, b und c", L10n.join(english, Arrays.asList("a", "b", "c")));
        assertEquals(Arrays.asList("de"), L10n.tags(english));
        BaseSettings.SETTINGS_LANGUAGE.save("tr");
        assertEquals((char) 0x0130 + "ndir", L10n.capitalize(english, "indir"));
        BaseSettings.SETTINGS_LANGUAGE.save("pt-rbr");
        assertEquals(table("pt-rbr").get(KEY), L10n.t(german, KEY));
        BaseSettings.SETTINGS_LANGUAGE.save("ar");
        assertEquals(table("ar").get(KEY), L10n.t(german, KEY));
        BaseSettings.SETTINGS_LANGUAGE.save("en");
        assertEquals(KEY, L10n.t(german, KEY));
        assertEquals(Locale.ENGLISH, L10n.textLocale(german));
        // The #947 phone: Arabic everywhere, English picked, and the settings read English.
        assertEquals(KEY, L10n.t(in(new Locale("ar", "EG")), KEY));
        BaseSettings.SETTINGS_LANGUAGE.save("xx");
        assertEquals(table("de").get(KEY), L10n.t(german, KEY));
        BaseSettings.SETTINGS_LANGUAGE.save("");
        assertEquals(table("de").get(KEY), L10n.t(german, KEY));
        assertEquals(KEY, L10n.t(english, KEY));
    }

    /** A pick waits until settings may be read, and stays while HushGram is paused. */
    @Test
    public void aPickWaitsForSettingsAndOutlastsAPause() {
        BaseSettings.SETTINGS_LANGUAGE.save("de");
        SettingsContextRule.beforeThePauseIsDecided(() -> assertEquals(KEY, L10n.t(in(Locale.US), KEY)));
        SettingsContextRule.withoutContext(() -> assertEquals(KEY, L10n.t(in(Locale.US), KEY)));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertEquals(table("de").get(KEY), L10n.t(in(Locale.US), KEY));
        } finally {
            PauseForTests.resume();
        }
    }

    /** The list offers English and every table, each named in its own language and none twice. */
    @Test
    public void everyLanguageThePickerOffersIsNamedInItself() {
        List<String> expected = new ArrayList<>();
        expected.add("en");
        expected.addAll(Arrays.asList(L10nTranslations.LANGUAGES));
        assertEquals(expected, L10nLanguages.tags());
        Set<String> names = new HashSet<>();
        for (String tag : L10nLanguages.tags()) {
            String name = L10nLanguages.name(tag);
            assertNotEquals(tag + " has no name of its own", tag, name);
            assertTrue(tag + " shares its name with another", names.add(name));
        }
        assertEquals("English", L10nLanguages.name("en"));
        assertEquals("Deutsch", L10nLanguages.name("de"));
    }

    /** The picked language decides which way these screens read; with no pick, the phone does. */
    @Test
    public void thePickedLanguageDecidesWhichWayTheScreensRead() {
        Context english = in(Locale.US);
        Context arabic = in(new Locale("ar", "EG"));
        assertFalse(L10n.rightToLeft(english));
        assertTrue(L10n.rightToLeft(arabic));
        BaseSettings.SETTINGS_LANGUAGE.save("ar");
        assertTrue(L10n.rightToLeft(english));
        BaseSettings.SETTINGS_LANGUAGE.save("en");
        assertFalse(L10n.rightToLeft(arabic));
        BaseSettings.SETTINGS_LANGUAGE.save("de");
        assertFalse(L10n.rightToLeft(arabic));
    }

    @After
    public void forgetThePick() {
        BaseSettings.SETTINGS_LANGUAGE.resetToDefault();
    }

    private static Map<String, String> table(String language) {
        Map<String, String> table = L10nTranslations.of(language);
        assertNotNull(language, table);
        return table;
    }

    private static Locale locale(String tag) {
        switch (tag) {
            case "pt-rbr":
                return new Locale("pt", "BR");
            case "zh-rtw":
                return Locale.TAIWAN;
            case "in":
                return new Locale("in", "ID");
            default:
                return new Locale(tag);
        }
    }

    /**
     * A context whose phone is set to these languages, in this order. L10n reads the application's
     * configuration whichever context it is given, so this one stands in as its own application.
     */
    static Context in(Locale... locales) {
        Context configured = configured(locales);
        return new ContextWrapper(configured) {
            @Override
            public Context getApplicationContext() {
                return this;
            }
        };
    }

    /** A context in these languages that belongs to the test's application, as an activity's does. */
    private static Context configured(Locale... locales) {
        Context base = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(base.getResources().getConfiguration());
        configuration.setLocales(new LocaleList(locales));
        return base.createConfigurationContext(configuration);
    }

    private static int count(String text, char wanted) {
        int count = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == wanted) count++;
        }
        return count;
    }
}
