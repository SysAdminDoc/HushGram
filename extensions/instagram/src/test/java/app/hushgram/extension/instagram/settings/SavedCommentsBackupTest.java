/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.comment.SavedCommentsRows;
import app.hushgram.extension.instagram.download.SavedProfiles;
import app.hushgram.extension.instagram.download.SavedProfilesRows;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * Saved comments in a settings file (#1243): the export carries the list with each comment's folder
 * while Save comments is in the build, an import adds back the ones missing, and Undo takes them off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SavedCommentsBackupTest {
    private static final String LINK = "https://www.instagram.com/p/AbC_1-x/";

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private Context context;

    @Before public void start() {
        context = RuntimeEnvironment.getApplication();
        SavedCommentsRows.clear(context);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.COMMENT_COPY);
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        ConfigurationBackup.forgetUndo();
        PatchFamily.inBuildForTests = null;
        SavedCommentsRows.clear(context);
        SavedProfilesRows.clear(context);
        SavedProfilesRows.forget();
    }

    /**
     * The file has the list newest first, each comment with its folder, and an import adds the
     * missing ones and files one saved here in no folder into the file's. Undo takes both back.
     */
    @Test public void theExportCarriesTheCommentsAndAnImportPutsThemBack() throws Exception {
        SavedCommentsRows.save(context, "11", "first one", "amy", LINK, 1_000L, "Funny");
        SavedCommentsRows.save(context, "22", "second one", "zed", "", 2_000L, "");
        byte[] exported = ConfigurationBackup.export();
        JSONObject root = new JSONObject(new String(exported, StandardCharsets.UTF_8));
        assertEquals("project, schema, settings and the comments", 4, root.length());
        assertTrue(root.getJSONObject("settings").has(Settings.SAVE_COMMENTS.key));
        JSONArray listed = root.getJSONArray(ConfigurationBackup.COMMENTS);
        assertEquals(2, listed.length());
        assertEquals("newest first", "second one", listed.getJSONObject(0).getString("text"));
        assertFalse("no folder, no field", listed.getJSONObject(0).has("folder"));
        JSONObject amy = listed.getJSONObject(1);
        assertEquals("11", amy.getString("id"));
        assertEquals("amy", amy.getString("username"));
        assertEquals(LINK, amy.getString("link"));
        assertEquals(1_000L, amy.getLong("time"));
        assertEquals("Funny", amy.getString("folder"));

        // Another phone, with a comment of its own and the first one saved in no folder.
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.clear(context);
        SavedCommentsRows.save(context, "33", "mine", "kim", "", 5_000L, "");
        SavedCommentsRows.save(context, "11", "first one", "amy", LINK, 500L, "");
        ConfigurationBackup.Result result = ConfigurationBackup.restore(exported);
        assertEquals(1, result.comments);
        assertEquals(0, result.profiles);
        assertEquals("Imported " + result.applied + " settings. Saved comments added: 1.",
                HushgramPreferenceFragment.configurationReceipt(false, result));
        List<SavedComments.Saved> all = SavedComments.all(context);
        assertEquals(Arrays.asList("mine", "second one", "first one"), texts(all));
        assertEquals("kept its own time", 500L, all.get(2).time);
        assertEquals("filed in the file's folder", "Funny", all.get(2).folder);
        assertEquals("", all.get(1).folder);

        assertTrue("an import of comments alone still offers Undo", ConfigurationBackup.canUndo());
        assertEquals(1, ConfigurationBackup.undo().comments);
        all = SavedComments.all(context);
        assertEquals("Undo takes back what the file added", Arrays.asList("mine", "first one"), texts(all));
        assertEquals("and the folder it filed", "", all.get(1).folder);

        assertEquals(1, ConfigurationBackup.restore(exported).comments);
        assertEquals("the same file again adds nothing", 0, ConfigurationBackup.restore(exported).comments);
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.forget();
        assertEquals("and the list's file has them", Arrays.asList("mine", "second one", "first one"),
                texts(SavedComments.all(context)));
    }

    /**
     * A file with nothing saved keeps the shape a build from before reads, a build without Save
     * comments leaves the list out and doesn't take it in, and both lists go in one file.
     */
    @Test public void nothingSavedOrNoListInTheBuildLeavesTheCommentsOut() throws Exception {
        assertEquals(3, new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).length());
        SavedCommentsRows.save(context, "1", "kept", "amy", "", 1_000L, "");
        byte[] commented = ConfigurationBackup.export();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VOICE_MESSAGE);
        assertEquals(3, new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).length());
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.clear(context);
        assertEquals(0, ConfigurationBackup.restore(commented).comments);
        assertTrue(SavedComments.all(context).isEmpty());

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.PROFILE_PICTURE);
        SavedCommentsRows.save(context, "1", "kept", "amy", "", 1_000L, "");
        SavedProfilesRows.save(context, "9", "zed", "", "", 2_000L);
        byte[] both = ConfigurationBackup.export();
        JSONObject root = new JSONObject(new String(both, StandardCharsets.UTF_8));
        assertEquals(5, root.length());
        assertEquals(1, root.getJSONArray(ConfigurationBackup.PROFILES).length());
        assertEquals(1, root.getJSONArray(ConfigurationBackup.COMMENTS).length());
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.clear(context);
        SavedProfilesRows.clear(context);
        ConfigurationBackup.Result result = ConfigurationBackup.restore(both);
        assertEquals(1, result.profiles);
        assertEquals(1, result.comments);
        assertEquals("Imported " + result.applied + " settings. Saved profiles added: 1. Saved comments added: 1.",
                HushgramPreferenceFragment.configurationReceipt(false, result));
        assertEquals(1, SavedProfiles.all(context).size());
    }

    /**
     * A comment the list couldn't have saved is left out and the rest come in. A post link of another
     * shape or a folder that isn't text is dropped and the comment kept, and a file of the wrong shape
     * is refused whole.
     */
    @Test public void anImportLeavesOutCommentsTheListCouldntHaveSaved() throws Exception {
        String tooLong = new String(new char[4001]).replace('\0', 'a');
        JSONArray entries = new JSONArray()
                .put(comment("1", "good", "good.one_2").put("link", LINK).put("folder", "  Later  ").put("time", 9_000L))
                .put(comment("2", "elsewhere", "amy").put("link", "https://example.com/p/AbC/").put("time", 8_000L))
                .put(comment("3", "odd folder", "amy").put("folder", 12).put("time", 7_000L))
                .put(new JSONObject().put("text", "bare"))
                .put(comment("4", "   ", "amy"))
                .put(comment("5", tooLong, "amy"))
                .put(comment("5-5", "dash", "amy"))
                .put(comment("6", "space", "has space"))
                .put(comment("7", "words", "amy").put("time", "yesterday"))
                .put(comment("8", "early", "amy").put("posted", -1))
                .put(comment("9", "number", "amy").put("username", 12))
                .put(new JSONObject().put("text", 12));
        assertEquals(4, ConfigurationBackup.restore(file(entries)).comments);
        List<SavedComments.Saved> all = SavedComments.all(context);
        assertEquals(Arrays.asList("good", "elsewhere", "odd folder", "bare"), texts(all));
        assertEquals(LINK, all.get(0).link);
        assertEquals("Later", all.get(0).folder);
        assertEquals("", all.get(1).link);
        assertEquals("", all.get(2).folder);
        assertEquals("", all.get(3).id);
        assertEquals(0L, all.get(3).time);

        int before = all.size();
        rejected(file(new JSONArray().put(comment("20", "fine", "amy")).put("not a comment")));
        rejected("{\"project\":\"HushGram\",\"schema\":1,\"settings\":{},\"comments\":{}}".getBytes(StandardCharsets.UTF_8));
        rejected("{\"project\":\"HushGram\",\"schema\":1,\"settings\":{},\"comments\":[],\"extra\":1}"
                .getBytes(StandardCharsets.UTF_8));
        rejected("{\"project\":\"HushGram\",\"schema\":1,\"settings\":{},\"profiles\":[],\"comments\":[],\"extra\":1}"
                .getBytes(StandardCharsets.UTF_8));
        assertEquals("a refused file adds nothing", before, SavedComments.all(context).size());
        assertEquals("a file with both lists has five keys", 0, ConfigurationBackup.restore(
                "{\"project\":\"HushGram\",\"schema\":1,\"settings\":{},\"profiles\":[],\"comments\":[]}"
                        .getBytes(StandardCharsets.UTF_8)).comments);
    }

    /** A full list of long comments still makes a file, with the newest of them that fit. */
    @Test public void aLongListKeepsTheNewestThatFit() throws Exception {
        String text = new String(new char[3_000]).replace('\0', 'w');
        List<SavedComments.Saved> many = new ArrayList<>();
        for (int at = 0; at < SavedComments.MAX_COMMENTS; at++) {
            many.add(SavedComments.fromBackup(comment(String.valueOf(1_000_000_000L + at), at + text, "user_" + at)
                    .put("time", 1_000L + at)));
        }
        assertEquals(SavedComments.MAX_COMMENTS, SavedComments.merge(context, many).added.size());
        byte[] exported = ConfigurationBackup.export();
        assertTrue(exported.length + " bytes", exported.length <= ConfigurationBackup.MAX_BYTES);
        JSONArray listed = new JSONObject(new String(exported, StandardCharsets.UTF_8)).getJSONArray(ConfigurationBackup.COMMENTS);
        assertTrue(listed.length() + " comments", listed.length() > 100 && listed.length() < SavedComments.MAX_COMMENTS);
        assertEquals("the newest first", 1_000L + SavedComments.MAX_COMMENTS - 1, listed.getJSONObject(0).getLong("time"));
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.clear(context);
        assertEquals(listed.length(), ConfigurationBackup.restore(exported).comments);
    }

    private static JSONObject comment(String id, String text, String username) throws Exception {
        return new JSONObject().put("id", id).put("text", text).put("username", username).put("time", 1_000L);
    }

    private static byte[] file(JSONArray comments) throws Exception {
        return new JSONObject().put("project", "HushGram").put("schema", 1).put("settings", new JSONObject())
                .put(ConfigurationBackup.COMMENTS, comments).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void rejected(byte[] file) {
        try {
            ConfigurationBackup.restore(file);
            fail("a file of the wrong shape was taken");
        } catch (IOException expected) {
        }
    }

    private static List<String> texts(List<SavedComments.Saved> comments) {
        List<String> texts = new ArrayList<>();
        for (SavedComments.Saved saved : comments) texts.add(saved.text);
        return texts;
    }
}
