/*
 * Copyright 2026 HushPinterest contributors
 * Taken from HushPinterest's
 * extensions/pinterest/src/test/java/app/hushpinterest/extension/pinterest/settings/ReportProblemFormTest.java
 * (https://github.com/SysAdminDoc/HushPinterest, commit 44fb93384a319d8e5d324f51b416efdc3d3147e6).
 * Modified for HushGram (Instagram), 2026.
 *
 * Built on SysAdminDoc/hushfeed (GPL-3.0).
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * Report a problem fills GitHub's bug form by field id, and GitHub drops a value whose id the form
 * doesn't have without a word. Each id the link uses is held to the form in the repository.
 */
public class ReportProblemFormTest {
    @Test
    public void theLinkPointsAtThisRepositorysBugFormAndItsFields() throws IOException {
        assertEquals("SysAdminDoc/HushGram", ReportProblemForm.REPOSITORY);
        File form = new File(root(), ".github/ISSUE_TEMPLATE/bug_report.yml");
        assertTrue("no bug form at " + form, form.isFile());
        String yaml = new String(Files.readAllBytes(form.toPath()), StandardCharsets.UTF_8);
        for (String id : Arrays.asList("versions", "device", "bug_description", "additional_context")) {
            assertTrue("bug_report.yml has no field " + id,
                    Pattern.compile("(?m)^\\s*id:\\s*" + Pattern.quote(id) + "\\s*$").matcher(yaml).find());
        }
    }

    /**
     * The account check form (#1208, #1252) asks what the reports so far left out: when, what Instagram
     * showed, whether a selfie or ID check was done and where, the install type, the red ! switches
     * and the report, whose [PATCHES] section names them.
     */
    @Test
    public void theAccountCheckFormAsksWhatTheReportsLeftOut() throws IOException {
        File form = new File(root(), ".github/ISSUE_TEMPLATE/account_check.yml");
        assertTrue("no account check form at " + form, form.isFile());
        String yaml = new String(Files.readAllBytes(form.toPath()), StandardCharsets.UTF_8);
        assertTrue(Pattern.compile("(?m)^name:.*\\bAccount check or suspension\\s*$").matcher(yaml).find());
        for (String id : Arrays.asList("date", "shown", "check_done", "check_app", "versions", "install_method",
                "red_switches", "diagnostic_report")) {
            assertTrue("account_check.yml has no field " + id,
                    Pattern.compile("(?m)^\\s*id:\\s*" + Pattern.quote(id) + "\\s*$").matcher(yaml).find());
        }
        assertTrue("it says where to do the check", yaml.contains("in the official Instagram app or at instagram.com in a browser, not in HushGram"));
    }

    /** The repository root, found from wherever Gradle runs the test. */
    private static File root() {
        for (File dir = new File("").getAbsoluteFile(); dir != null; dir = dir.getParentFile()) {
            if (new File(dir, "settings.gradle.kts").isFile() && new File(dir, "provenance.json").isFile()) return dir;
        }
        throw new AssertionError("no repository root above " + new File("").getAbsolutePath());
    }
}
