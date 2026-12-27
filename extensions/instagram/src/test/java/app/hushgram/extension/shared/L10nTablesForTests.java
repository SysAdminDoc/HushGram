/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared;

import java.util.Map;

/** The generated tables, for a test outside this package. */
public final class L10nTablesForTests {
    private L10nTablesForTests() {
    }

    /** The table for a tag as L10nTranslations keys it ("de", "pt-rbr", "in"), or null. */
    public static Map<String, String> of(String language) {
        return L10nTranslations.of(language);
    }

    /** The table for a tag with every feature's own rows in it, as L10n reads it, or null. */
    public static Map<String, String> withFeatures(String language) {
        app.hushgram.extension.instagram.settings.RegisteredFamily.registerText();
        return L10n.rows(language);
    }
}
