/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Use the system photo picker: the entry turns into Android's picker only where and when it should. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class SystemPhotoPickerTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The request code the patch hands the POST tab's tap handler. */
    private static final int POST_TAB = 0x4847;

    /**
     * No resolvable picker activity is seeded: on Android 13 and later the picker is the media
     * provider's, and Instagram's manifest doesn't ask to see it, so the version alone decides.
     */
    @Before
    public void reset() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        SystemPhotoPicker.resetForTests();
    }

    @After
    public void restore() {
        Settings.SYSTEM_PHOTO_PICKER.resetToDefault();
        BaseSettings.PAUSED.resetToDefault();
        PauseForTests.resume();
        HookStatus.clear();
        SystemPhotoPicker.resetForTests();
        ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 33);
    }

    /**
     * Off, paused or before Android 13, the flag and the factory are Instagram's. On, the flag says
     * yes, and the factory answers the picker's marked intent once, right after the post gallery's
     * menu arms it with an action, with the menu drawing the picker's icon for that answer only.
     */
    @Test
    public void theFactoryAnswersThePickerOnlyForAnArmedPostMenu() {
        Object action = new Object();
        Drawable stock = new ColorDrawable(1);
        assertFalse("starts off", Settings.SYSTEM_PHOTO_PICKER.get());
        assertFalse("off, the flag is Instagram's", SystemPhotoPicker.showEntry(0));
        assertTrue(SystemPhotoPicker.showEntry(1));
        SystemPhotoPicker.postMenu(action);
        assertNull("off, the factory builds its own entry", SystemPhotoPicker.getPickerIntent());

        Settings.SYSTEM_PHOTO_PICKER.save(true);
        assertTrue("on, the gallery hands its menu an action", SystemPhotoPicker.showEntry(0));
        assertNull("a factory call the post menu didn't arm keeps Google Photos", SystemPhotoPicker.getPickerIntent());
        assertSame(stock, SystemPhotoPicker.entryIcon(stock));

        SystemPhotoPicker.postMenu(action);
        Intent intent = SystemPhotoPicker.getPickerIntent();
        assertNotNull("the armed menu gets the picker", intent);
        assertEquals(SystemPhotoPicker.ACTION_PICK_IMAGES, intent.getAction());
        assertTrue(intent.getBooleanExtra(SystemPhotoPicker.MARKER, false));
        assertNotSame("with the picker's icon", stock, SystemPhotoPicker.entryIcon(stock));
        assertEquals("Photo picker", SystemPhotoPicker.pickerLabel());
        assertNull("one answer per arm", SystemPhotoPicker.getPickerIntent());
        assertSame(stock, SystemPhotoPicker.entryIcon(stock));

        SystemPhotoPicker.postMenu(null);
        assertNull("a menu with no action arms nothing", SystemPhotoPicker.getPickerIntent());
        long[] now = {1_000L};
        SystemPhotoPicker.clock = () -> now[0];
        SystemPhotoPicker.postMenu(action);
        now[0] += SystemPhotoPicker.ARMED_MS;
        assertNull("an old arm answers nothing", SystemPhotoPicker.getPickerIntent());

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, the flag is Instagram's", SystemPhotoPicker.showEntry(0));
        PauseForTests.resume();
        ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 32);
        assertFalse("before Android 13 the flag is Instagram's", SystemPhotoPicker.showEntry(0));
        SystemPhotoPicker.postMenu(action);
        assertNull("and so is the factory", SystemPhotoPicker.getPickerIntent());
    }

    /**
     * The launcher starts only the picker's own intent, from the fragment with Instagram's request
     * code, and hands anything else, or a start that throws, back to Instagram. The result's missing
     * type is filled in for a picker item only, and only while the switch is on.
     */
    @Test
    public void theLaunchAndTheResultTakeOnlyThePickersOwn() {
        Settings.SYSTEM_PHOTO_PICKER.save(true);
        SystemPhotoPicker.postMenu(new Object());
        Intent picker = SystemPhotoPicker.getPickerIntent();
        Host host = new Host();
        assertTrue(SystemPhotoPicker.launch(picker, host, 0x1339));
        assertSame(picker, host.started);
        assertEquals(0x1339, host.request);
        Host other = new Host();
        assertFalse("Instagram's own picker intent", SystemPhotoPicker.launch(new Intent(SystemPhotoPicker.ACTION_PICK_IMAGES), other, 1));
        assertFalse("anything else", SystemPhotoPicker.launch(new Intent(Intent.ACTION_SEND), other, 1));
        assertNull(other.started);
        assertFalse("a start that throws goes on to Instagram's launcher", SystemPhotoPicker.launch(picker, new Refusing(), 1));
        assertFalse("no fragment", SystemPhotoPicker.launch(picker, null, 1));

        Robolectric.setupContentProvider(Types.class, "media");
        Intent picked = new Intent().setData(Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1000000034"));
        assertEquals("image/jpeg", SystemPhotoPicker.resultType(picked, null));
        assertEquals("a type the result carries stays", "video/mp4", SystemPhotoPicker.resultType(picked, "video/mp4"));
        Intent gallery = new Intent().setData(Uri.parse("content://media/external/images/media/12"));
        assertNull("only a picker item is filled in", SystemPhotoPicker.resultType(gallery, null));
        Settings.SYSTEM_PHOTO_PICKER.save(false);
        assertNull("off, nothing is filled in", SystemPhotoPicker.resultType(picked, null));
    }

    /**
     * The post tab's album sheet. Only arguments written on the thread the post gallery armed just
     * now make a picker sheet. That sheet goes on with no albums, lists the row with the picker's
     * label and icon, and its row starts the picker from the gallery's fragment under the gallery's
     * request code, closing the sheet even when the start fails. Every other sheet, album and pick
     * stays Instagram's, and so does everything once the switch is off.
     */
    @Test
    public void theAlbumSheetListsThePickerOnlyForThePostGallery() throws InterruptedException {
        Bundle arguments = new Bundle();
        Object model = new Object();
        Host gallery = new Host();
        Integer icon = 0x7f0802a4;
        SystemPhotoPicker.armSheet(gallery, 0x1339);
        SystemPhotoPicker.sheetConfig(arguments);
        assertFalse("off, the sheet is Instagram's", SystemPhotoPicker.sheetEntry(arguments, 0, model));
        assertTrue(SystemPhotoPicker.sheetEmpty(1, model));
        assertFalse(SystemPhotoPicker.sheetPick(-11, -11));

        Settings.SYSTEM_PHOTO_PICKER.save(true);
        Bundle unclaimed = new Bundle();
        SystemPhotoPicker.sheetConfig(unclaimed);
        assertFalse("a sheet the post gallery didn't arm keeps the argument", SystemPhotoPicker.sheetEntry(unclaimed, 0, model));
        assertTrue(SystemPhotoPicker.sheetEntry(unclaimed, 1, model));
        assertFalse(SystemPhotoPicker.sheetHasEntry(0, model));
        assertEquals("Google Photos", SystemPhotoPicker.sheetLabel("Google Photos", model));

        SystemPhotoPicker.armSheet(gallery, 0x1339);
        SystemPhotoPicker.sheetConfig(arguments);
        assertTrue("the post gallery's sheet lists the picker", SystemPhotoPicker.sheetEntry(arguments, 0, model));
        assertFalse("with no albums it goes on", SystemPhotoPicker.sheetEmpty(1, model));
        assertTrue("the row shows without Google Photos", SystemPhotoPicker.sheetHasEntry(0, model));
        assertEquals("Photo picker", SystemPhotoPicker.sheetLabel("Google Photos", model));
        assertEquals(Integer.valueOf(android.R.drawable.ic_menu_gallery), SystemPhotoPicker.sheetIcon(icon, model));
        Object other = new Object();
        assertTrue("another sheet gives up on no albums as before", SystemPhotoPicker.sheetEmpty(1, other));
        assertSame(icon, SystemPhotoPicker.sheetIcon(icon, other));
        Bundle again = new Bundle();
        SystemPhotoPicker.sheetConfig(again);
        assertFalse("one sheet per arm", SystemPhotoPicker.sheetEntry(again, 0, new Object()));

        assertFalse("an album is Instagram's", SystemPhotoPicker.sheetPick(5, -11));
        assertNull(gallery.started);
        assertTrue("the row opens the picker and closes the sheet", SystemPhotoPicker.sheetPick(-11, -11));
        assertEquals(SystemPhotoPicker.ACTION_PICK_IMAGES, gallery.started.getAction());
        assertTrue(gallery.started.getBooleanExtra(SystemPhotoPicker.MARKER, false));
        assertEquals("from the gallery under its request code", 0x1339, gallery.request);

        Bundle detached = new Bundle();
        Object detachedModel = new Object();
        SystemPhotoPicker.armSheet(new Refusing(), 0x1339);
        SystemPhotoPicker.sheetConfig(detached);
        assertTrue(SystemPhotoPicker.sheetEntry(detached, 0, detachedModel));
        assertTrue("a start that fails still closes the sheet", SystemPhotoPicker.sheetPick(-11, -11));

        Bundle elsewhere = new Bundle();
        SystemPhotoPicker.armSheet(gallery, 0x1339);
        Thread writer = new Thread(() -> SystemPhotoPicker.sheetConfig(elsewhere));
        writer.start();
        writer.join();
        assertFalse("arguments written on another thread aren't claimed", SystemPhotoPicker.sheetEntry(elsewhere, 0, new Object()));
        long[] now = {1_000L};
        SystemPhotoPicker.clock = () -> now[0];
        Bundle old = new Bundle();
        SystemPhotoPicker.armSheet(gallery, 0x1339);
        now[0] += SystemPhotoPicker.ARMED_MS;
        SystemPhotoPicker.sheetConfig(old);
        assertFalse("nor are ones written long after the arm", SystemPhotoPicker.sheetEntry(old, 0, new Object()));
        Bundle story = new Bundle();
        SystemPhotoPicker.armSheet(gallery, 0x1339);
        SystemPhotoPicker.postMenu(new Object());
        SystemPhotoPicker.sheetConfig(story);
        assertFalse("the story tab's album menu drops the arm", SystemPhotoPicker.sheetEntry(story, 0, new Object()));
        assertNotNull("and its menu still lists the picker", SystemPhotoPicker.getPickerIntent());

        Settings.SYSTEM_PHOTO_PICKER.save(false);
        assertTrue("off, the sheet gives up on no albums again", SystemPhotoPicker.sheetEmpty(1, model));
        assertFalse("and the row is Instagram's", SystemPhotoPicker.sheetPick(-11, -11));
    }

    /**
     * The sheet from the phone check: Instagram 460 with the photo permission denied, + then POST,
     * then the album name. The tap arms first thing, then the sheet opener writes the config and runs the
     * sheet's transaction at once, so the view model reads the Google Photos argument and builds its
     * sections before the tap's call returns. The sheet has no device albums, only the Meta apps
     * section, and Google Photos' argument is off; the picker's row still shows, under the picker's
     * label and icon, and opens the picker for the gallery.
     */
    @Test
    public void thePermissionDeniedPostSheetBuiltInsideTheTapListsThePicker() {
        Settings.SYSTEM_PHOTO_PICKER.save(true);
        Host gallery = new Host();
        Bundle arguments = new Bundle();
        Object model = new Object();

        SystemPhotoPicker.armSheet(gallery, 0x1339);
        SystemPhotoPicker.sheetConfig(arguments);
        arguments.putBoolean("args_can_show_google_photos_entry_point", false);
        boolean googlePhotos = arguments.getBoolean("args_can_show_google_photos_entry_point");
        assertTrue("the view model, inside the tap, reads the row on", SystemPhotoPicker.sheetEntry(arguments, googlePhotos ? 1 : 0, model));
        assertFalse("the Meta apps section isn't empty", SystemPhotoPicker.sheetEmpty(0, model));
        assertTrue("no Google Photos app, the row stays", SystemPhotoPicker.sheetHasEntry(0, model));
        assertEquals("Photo picker", SystemPhotoPicker.sheetLabel("Google Photos", model));
        assertEquals(Integer.valueOf(android.R.drawable.ic_menu_gallery), SystemPhotoPicker.sheetIcon(0x7f0802a4, model));
        assertTrue(SystemPhotoPicker.sheetPick(-11, -11));
        assertEquals(0x1339, gallery.request);
        assertTrue(gallery.started.getBooleanExtra(SystemPhotoPicker.MARKER, false));
    }

    /**
     * The order from the phone check: + on Home opens the camera, the story tab's gallery opens its
     * album menu, then POST under the shutter, whose album name opens the sheet from the camera's own
     * gallery, then the story tab again. The story menu lists the picker each time and never leaves
     * an arm behind for a sheet, and the camera's sheet, armed by that second opener right before it
     * opens, lists the picker and starts it from the camera's fragment.
     */
    @Test
    public void storyThenCameraPostThenStoryKeepsEachTabsMenu() {
        Settings.SYSTEM_PHOTO_PICKER.save(true);
        Host story = new Host();
        Host camera = new Host();

        SystemPhotoPicker.armSheet(story, 0x1339);
        SystemPhotoPicker.postMenu(new Object());
        assertNotNull("the story menu lists the picker", SystemPhotoPicker.getPickerIntent());
        Bundle leftover = new Bundle();
        SystemPhotoPicker.sheetConfig(leftover);
        assertFalse("and leaves no arm for a sheet", SystemPhotoPicker.sheetEntry(leftover, 0, new Object()));

        Bundle arguments = new Bundle();
        Object model = new Object();
        SystemPhotoPicker.armCameraSheet(camera, 0x1339);
        SystemPhotoPicker.sheetConfig(arguments);
        assertTrue("the camera's post sheet lists the picker", SystemPhotoPicker.sheetEntry(arguments, 0, model));
        assertFalse(SystemPhotoPicker.sheetEmpty(1, model));
        assertEquals("Photo picker", SystemPhotoPicker.sheetLabel("Google Photos", model));
        assertNull("its sheet isn't a menu", SystemPhotoPicker.getPickerIntent());

        SystemPhotoPicker.armSheet(story, 0x1339);
        SystemPhotoPicker.postMenu(new Object());
        assertNotNull("back on the story tab the menu lists it again", SystemPhotoPicker.getPickerIntent());
        Bundle storySheet = new Bundle();
        SystemPhotoPicker.sheetConfig(storySheet);
        assertFalse(SystemPhotoPicker.sheetEntry(storySheet, 0, new Object()));

        assertTrue("the camera's row opens the picker", SystemPhotoPicker.sheetPick(-11, -11));
        assertNull("not from the story gallery", story.started);
        assertEquals(0x1339, camera.request);
        assertTrue(camera.started.getBooleanExtra(SystemPhotoPicker.MARKER, false));

        SystemPhotoPicker.armCameraSheet(null, 0x1339);
        Bundle detached = new Bundle();
        SystemPhotoPicker.sheetConfig(detached);
        assertFalse("a camera gallery with no fragment arms nothing", SystemPhotoPicker.sheetEntry(detached, 0, new Object()));
    }

    /**
     * Pass 7's POST tab: + on Home, POST under the shutter, then the album name, which showed only
     * From Meta apps. The tab's tap handler hands over its own fragment first thing, and the sheet the
     * tap opens lists the picker. Pass 8: started from the camera's fragment under the camera's code,
     * the pick went into the story gallery the POST tab never shows, so the row now starts the picker
     * from the tab itself under the patch's code. A tab with no parent, as on the older capture
     * screen, leaves the sheet as Instagram's, and so does the switch off.
     */
    @Test
    public void theCamerasPostTabArmsItsSheetWithTheTabItself() {
        Host camera = new Host();
        Tab tab = new Tab(camera);
        Bundle off = new Bundle();
        SystemPhotoPicker.postTabSheet(tab, POST_TAB);
        SystemPhotoPicker.sheetConfig(off);
        assertFalse("off, the sheet is Instagram's", SystemPhotoPicker.sheetEntry(off, 0, new Object()));

        Settings.SYSTEM_PHOTO_PICKER.save(true);
        Bundle arguments = new Bundle();
        Object model = new Object();
        SystemPhotoPicker.postTabSheet(tab, POST_TAB);
        SystemPhotoPicker.sheetConfig(arguments);
        assertTrue("the POST tab's sheet lists the picker", SystemPhotoPicker.sheetEntry(arguments, 0, model));
        assertFalse("with no albums it goes on", SystemPhotoPicker.sheetEmpty(1, model));
        assertEquals("Photo picker", SystemPhotoPicker.sheetLabel("Google Photos", model));
        assertTrue("the row opens the picker and closes the sheet", SystemPhotoPicker.sheetPick(-11, -11));
        assertNull("not from the camera, whose handler takes it into the story gallery", camera.started);
        assertEquals("from the tab under the patch's code", POST_TAB, tab.request);
        assertTrue(tab.started.getBooleanExtra(SystemPhotoPicker.MARKER, false));

        Bundle older = new Bundle();
        SystemPhotoPicker.postTabSheet(new Tab(null), POST_TAB);
        SystemPhotoPicker.sheetConfig(older);
        assertFalse("a tab with no camera behind it keeps Instagram's rows", SystemPhotoPicker.sheetEntry(older, 0, new Object()));
        Bundle nothing = new Bundle();
        SystemPhotoPicker.postTabSheet(new Object(), POST_TAB);
        SystemPhotoPicker.sheetConfig(nothing);
        assertFalse("nor does something that isn't a fragment", SystemPhotoPicker.sheetEntry(nothing, 0, new Object()));
    }

    /**
     * Pass 8: after the pick and Done, Instagram stayed on New post with an empty grid. The pick that
     * comes back to the POST tab under the patch's code goes on to Instagram's post flow, as a photo
     * shared to the Feed does, with its type read off the media provider. Other codes, a closed
     * picker, no item and a tab off its screen start nothing.
     */
    @Test
    public void aPickOnThePostTabGoesOnToThePostFlow() {
        Robolectric.setupContentProvider(Types.class, "media");
        Uri item = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1000000034");
        Intent picked = new Intent().setData(item);
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        Tab tab = new Tab(new Host());
        tab.activity = screen;

        SystemPhotoPicker.postTabResult(tab, POST_TAB, Activity.RESULT_OK, picked);
        assertNull("before the tab armed its sheet, the result is Instagram's", Shadows.shadowOf(screen).getNextStartedActivity());

        Settings.SYSTEM_PHOTO_PICKER.save(true);
        SystemPhotoPicker.postTabSheet(tab, POST_TAB);
        SystemPhotoPicker.postTabResult(tab, 0x1339, Activity.RESULT_OK, picked);
        SystemPhotoPicker.postTabResult(tab, POST_TAB, Activity.RESULT_CANCELED, null);
        SystemPhotoPicker.postTabResult(tab, POST_TAB, Activity.RESULT_OK, new Intent());
        assertNull("another code, a closed picker or no item start nothing", Shadows.shadowOf(screen).getNextStartedActivity());

        SystemPhotoPicker.postTabResult(tab, POST_TAB, Activity.RESULT_OK, picked);
        Intent post = Shadows.shadowOf(screen).getNextStartedActivity();
        assertNotNull("the pick goes on to the post flow", post);
        assertEquals(Intent.ACTION_SEND, post.getAction());
        assertEquals(SystemPhotoPicker.FEED_SHARE, post.getComponent().getClassName());
        assertEquals("image/jpeg", post.getType());
        assertEquals(item, post.getParcelableExtra(Intent.EXTRA_STREAM));
        assertEquals(item, post.getClipData().getItemAt(0).getUri());
        assertTrue((post.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertEquals(1, HookStatus.count(FamilyNames.SYSTEM_PHOTO_PICKER, SystemPhotoPicker.HANDED));

        Tab gone = new Tab(new Host());
        SystemPhotoPicker.postTabResult(gone, POST_TAB, Activity.RESULT_OK, picked);
        assertNull("a tab off its screen starts nothing", Shadows.shadowOf(screen).getNextStartedActivity());
        assertEquals(1, HookStatus.count(FamilyNames.SYSTEM_PHOTO_PICKER, SystemPhotoPicker.HANDED));
    }

    /** Stands in for the gallery fragment: its startActivityForResult, by the name the extension calls. */
    public static final class Host {
        Intent started;
        int request = -1;

        public void startActivityForResult(Intent intent, int request) {
            started = intent;
            this.request = request;
        }
    }

    /**
     * Stands in for the POST tab's fragment, a child of [parent] on [activity]: getParentFragment and
     * getActivity, by the names the extension asks for.
     */
    public static final class Tab {
        final Object parent;
        Object activity;
        Intent started;
        int request = -1;

        Tab(Object parent) {
            this.parent = parent;
        }

        public Object getParentFragment() {
            return parent;
        }

        public Object getActivity() {
            return activity;
        }

        public void startActivityForResult(Intent intent, int request) {
            started = intent;
            this.request = request;
        }
    }

    /** A fragment no longer attached, whose start throws. */
    public static final class Refusing {
        public void startActivityForResult(Intent intent, int request) {
            throw new IllegalStateException("not attached");
        }
    }

    /** MediaProvider's answer for a picker item's type. */
    public static final class Types extends ContentProvider {
        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public String getType(Uri uri) {
            return "image/jpeg";
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int delete(Uri uri, String selection, String[] selectionArgs) {
            return 0;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            return 0;
        }
    }
}
