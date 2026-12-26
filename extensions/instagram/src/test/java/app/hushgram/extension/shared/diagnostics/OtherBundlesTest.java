/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The report's other_bundles line: another bundle's code patched into the same APK is named by its
 * package with a class count, and HushGram alone says none was found. The APKs here are built by
 * hand with dex files that hold only what a class's name goes through, and their package names are
 * made up.
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {30, 37})
public class OtherBundlesTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    /** What a HushGram build of Instagram defines: Instagram's own code and HushGram's under app.hushgram. */
    private static final List<String> HUSHGRAM_ALONE = Arrays.asList(
            "Lapp/hushgram/extension/instagram/settings/Settings;",
            "Lapp/hushgram/extension/instagram/misc/GlassTabBar;",
            "Lapp/hushgram/extension/shared/Utils;",
            "Lcom/instagram/mainactivity/InstagramMainActivity;",
            "LX/0Ab;",
            "Lapple/pie/NotUnderApp;");

    @After
    public void forget() {
        OtherBundles.useApksForTests(null);
    }

    /** HushGram's own code and Instagram's is no other bundle, and the report says none was found. */
    @Test
    public void hushGramAloneSaysNoneFound() throws IOException {
        // A type the code only refers to, defined nowhere in the app, is no bundle's either.
        File apk = apk(entry("classes.dex", dex(HUSHGRAM_ALONE, "Lapp/someone/extension/OnlyReferred;")));
        OtherBundles.useApksForTests(Collections.singletonList(apk));

        assertEquals("none found", OtherBundles.line());
        assertEquals("Patch health names nothing", "", OtherBundles.found());
        assertTrue(report(), report().contains("\nother_bundles: none found\n"));
    }

    /**
     * A second bundle's classes, in a dex of their own or beside HushGram's, are named by package,
     * most classes first, and a file under assets that only looks like a dex is never read.
     */
    @Test
    public void anotherBundlesPackagesAreNamedWithTheirClassCounts() throws IOException {
        File apk = apk(
                entry("classes.dex", dex(concat(HUSHGRAM_ALONE, "Lapp/revanced/extension/shared/Utils;"))),
                entry("classes2.dex", dex(Arrays.asList(
                        "Lapp/otherbundle/extension/instagram/glass/Bar;",
                        "Lapp/otherbundle/extension/instagram/Hooks;",
                        "Lapp/otherbundle/extension/shared/Utils;"))),
                entry("assets/classes9.dex", "not a dex".getBytes(StandardCharsets.UTF_8)));
        OtherBundles.useApksForTests(Collections.singletonList(apk));

        String expected = "app.otherbundle.extension.instagram (2 classes), app.otherbundle.extension.shared (1 class),"
                + " app.revanced.extension.shared (1 class)";
        assertEquals(expected, OtherBundles.line());
        assertEquals("Patch health names the same ones", expected, OtherBundles.found());
        assertTrue(report(), report().contains("\nother_bundles: " + expected + "\n"));
    }

    /** A split is read too, and past eight packages the rest are counted, not named. */
    @Test
    public void splitsAreReadAndALongListIsCut() throws IOException {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) many.add("Lapp/bundle" + i + "/extension/Hook;");
        File base = apk(entry("classes.dex", dex(HUSHGRAM_ALONE)));
        File split = apk(entry("classes.dex", dex(many)));
        OtherBundles.useApksForTests(Arrays.asList(base, split));

        assertEquals("app.bundle0.extension (1 class), app.bundle1.extension (1 class), app.bundle2.extension (1 class),"
                + " app.bundle3.extension (1 class), app.bundle4.extension (1 class), app.bundle5.extension (1 class),"
                + " app.bundle6.extension (1 class), app.bundle7.extension (1 class), and 2 more", OtherBundles.line());
    }

    /** An APK that can't be read says so in the line, and the report still comes. */
    @Test
    public void codeThatCantBeReadSaysWhy() throws IOException {
        File notZip = folder.newFile("broken.apk");
        Files.write(notZip.toPath(), "not an apk".getBytes(StandardCharsets.UTF_8));
        OtherBundles.useApksForTests(Collections.singletonList(notZip));
        assertEquals("couldn't read the app's code (ZipException)", OtherBundles.line());
        assertNull("Patch health names nothing it couldn't read", OtherBundles.found());

        byte[] notDex = new byte[0x70];
        System.arraycopy("dey\n035\0".getBytes(StandardCharsets.ISO_8859_1), 0, notDex, 0, 8);
        File badDex = apk(entry("classes.dex", notDex));
        OtherBundles.useApksForTests(Collections.singletonList(badDex));
        assertEquals("couldn't read the app's code (IOException)", OtherBundles.line());
        assertTrue(report(), report().contains("\nother_bundles: couldn't read the app's code (IOException)\n"));
    }

    /** This bundle's own root is read off the class itself, so a renamed copy counts its own code as its own. */
    @Test
    public void theOwnRootIsThisBundlesPackage() {
        assertEquals("Lapp/hushgram/", OtherBundles.ownRoot());
        assertEquals("app.someone.extension.instagram", OtherBundles.packageOf("Lapp/someone/extension/instagram/glass/Bar;"));
        assertEquals("app.someone", OtherBundles.packageOf("Lapp/someone/Hook;"));
        assertEquals("app", OtherBundles.packageOf("Lapp/Hook;"));
    }

    /**
     * Has the report and Patch health read one APK at [file] whose dex defines [classes], in place of
     * the app's, for tests in other packages. {@link #readInstalledApp} puts the app's back.
     */
    public static void readAppDefining(File file, String... classes) throws IOException {
        OtherBundles.useApksForTests(Collections.singletonList(apk(file, entry("classes.dex", dex(Arrays.asList(classes))))));
    }

    /** Has the report and Patch health read the installed app's code again. */
    public static void readInstalledApp() {
        OtherBundles.useApksForTests(null);
    }

    private static String report() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        BaseSettings.DEBUG_LOG_FILTERS.save("all");
        return LogBufferManager.buildExportText();
    }

    private static List<String> concat(List<String> first, String... more) {
        List<String> all = new ArrayList<>(first);
        all.addAll(Arrays.asList(more));
        return all;
    }

    private static final class Entry {
        final String name;
        final byte[] bytes;

        Entry(String name, byte[] bytes) {
            this.name = name;
            this.bytes = bytes;
        }
    }

    private static Entry entry(String name, byte[] bytes) {
        return new Entry(name, bytes);
    }

    /** An APK holding [entries], stored as Instagram's dex files are. */
    private File apk(Entry... entries) throws IOException {
        return apk(folder.newFile(), entries);
    }

    /** [file] made an APK holding [entries]. */
    private static File apk(File file, Entry... entries) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (Entry entry : entries) {
                ZipEntry zipEntry = new ZipEntry(entry.name);
                zipEntry.setMethod(ZipEntry.STORED);
                zipEntry.setSize(entry.bytes.length);
                CRC32 crc = new CRC32();
                crc.update(entry.bytes);
                zipEntry.setCrc(crc.getValue());
                zip.putNextEntry(zipEntry);
                zip.write(entry.bytes);
                zip.closeEntry();
            }
        }
        return file;
    }

    /**
     * A dex defining [defined] and referring to [referred] as well: a header, the string, type and
     * class tables, and the names, written in the reverse order of the tables to make the reader
     * sort them. Every other table is empty.
     */
    private static byte[] dex(List<String> defined, String... referred) {
        List<String> strings = concat(defined, referred);
        int count = strings.size();
        int stringIds = 0x70;
        int typeIds = stringIds + 4 * count;
        int classDefs = typeIds + 4 * count;
        int data = classDefs + 32 * defined.size();

        ByteArrayOutputStream names = new ByteArrayOutputStream();
        int[] offsets = new int[count];
        for (int i = count - 1; i >= 0; i--) {
            byte[] utf8 = strings.get(i).getBytes(StandardCharsets.UTF_8);
            offsets[i] = data + names.size();
            names.write(utf8.length); // Every name here is shorter than 128.
            names.write(utf8, 0, utf8.length);
            names.write(0);
        }
        byte[] out = new byte[data + names.size()];
        System.arraycopy("dex\n035\0".getBytes(StandardCharsets.ISO_8859_1), 0, out, 0, 8);
        put(out, 0x20, out.length);
        put(out, 0x38, count);
        put(out, 0x3C, stringIds);
        put(out, 0x40, count);
        put(out, 0x44, typeIds);
        put(out, 0x60, defined.size());
        put(out, 0x64, defined.isEmpty() ? 0 : classDefs);
        for (int i = 0; i < count; i++) {
            put(out, stringIds + 4 * i, offsets[i]);
            put(out, typeIds + 4 * i, i);
        }
        for (int i = 0; i < defined.size(); i++) put(out, classDefs + 32 * i, i);
        byte[] written = names.toByteArray();
        System.arraycopy(written, 0, out, data, written.length);
        return out;
    }

    private static void put(byte[] bytes, int at, int value) {
        bytes[at] = (byte) value;
        bytes[at + 1] = (byte) (value >>> 8);
        bytes[at + 2] = (byte) (value >>> 16);
        bytes[at + 3] = (byte) (value >>> 24);
    }
}
