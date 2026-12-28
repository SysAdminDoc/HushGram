/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.instagram.stories.StoryCopyText;
import app.hushgram.extension.instagram.stories.StoryFullReel;
import app.hushgram.extension.instagram.stories.StoryHighlight;
import app.hushgram.extension.instagram.stories.StoryMentions;
import app.hushgram.extension.instagram.stories.StorySeenButton;
import app.hushgram.extension.instagram.stories.StoryListHold;
import app.hushgram.extension.instagram.reels.StoryWhole;
import app.hushgram.extension.instagram.stories.StoryLinks;
import app.hushgram.extension.instagram.stories.StoryLoop;
import app.hushgram.extension.instagram.stories.StoryPriority;
import app.hushgram.extension.instagram.stories.StorySpeed;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Download in the menu of anyone's story.
 *
 * <p>A story's menu is a list of labels, and a tap hands the tapped label to a handler that
 * compares it with each of Instagram's own. Instagram offers a save only on your own stories. The
 * patch adds a label of its own:
 *
 * <ul>
 *   <li>Each builder of the menu tells {@link #building} which story's menu it's building, then
 *       hands its labels through {@link #labels} ({@link #labelList} for your own highlights'
 *       menu, a list) before the menu shows them. With the switch on,
 *       the menu gets Download at the end. A photo story with music, which Instagram serves as a
 *       video, gets Download as video and Download as photo instead, and a filmed video gets
 *       Download and Download as photo, which saves the still Instagram shows before it plays (#215).
 *   <li>Each handler asks {@link #save} first. A tap on Download saves the story from the
 *       addresses its Media already holds, through {@link MediaSave}: a video at the Download
 *       quality, a photo at its largest size. Download as photo saves the picture even when the
 *       story has a video. Any other label goes on to Instagram.
 * </ul>
 *
 * <p>With Loop a story in the build and its switch off, the menu also gets Loop this story last,
 * whatever the Download switch says, and a tap on it loops that story through {@link StoryLoop}
 * (#610). The row reads Stop looping this story once it loops.
 *
 * <p>With Speed in the story menu on, a video story's menu also gets Playback speed after that,
 * whatever the Download switch says, and a tap on it opens the speeds through {@link StorySpeed}
 * (#621). The story stays paused until that list closes.
 *
 * <p>With Copy text in the story menu on, the menu of a story whose Media it can read gets Copy text
 * after that, whatever the Download switch says, and a tap on it copies the words Instagram read in
 * the story, or opens Google Lens on it, through {@link StoryCopyText} (#789).
 *
 * <p>With Links in the story menu on, the menu of a story with a link sticker gets Links after
 * that, whatever the Download switch says, and a tap on it lists the story's links through {@link
 * StoryLinks}. The story stays paused until that list closes.
 *
 * <p>With Details in a post's menu on, the menu of a story whose account it can read gets Copy
 * username after that, whatever the Download switch says, and a tap puts the poster's username on
 * the clipboard, as Details does for a post (#839).
 *
 * <p>With Stories priority in the build, the menu of a story whose account it can read gets Add to
 * Stories priority last, whatever the switches say, and a tap on it puts that account on the list
 * through {@link StoryPriority} and turns the switch on (#641). The row reads Remove from Stories
 * priority once the account is there. Your own highlights' menu doesn't get it.
 *
 * <p>With Highlight cover and details on, the menu of a highlight gets View the cover, whatever the
 * Download switch says, and a tap opens the highlight's cover full screen through
 * {@link StoryHighlight} (#1035).
 *
 * <p>Every hook fails open: until the settings are ready, while HushGram is paused, with the switch
 * off, or when something throws, the menu is Instagram's own.
 */
public final class StoryDownload {
    private StoryDownload() {
    }

    /** The source a story save's lines carry in the diagnostic report. */
    private static final String SOURCE = "StoryDownload";

    /** The step a failed read of a story's music flag is reported under. */
    static final String MUSIC_CHECK = "story music check";

    /** What a tap on one of HushGram's rows saves. */
    enum Choice { STORY, VIDEO, PHOTO }

    /** Instagram's media type for a photo, which a story keeps as the type it was posted as. */
    static final int POSTED_PHOTO = 1;

    /** The rows a story's menu gets: Download alone, or two that tell the video and the picture apart. */
    enum Rows {
        DOWNLOAD(Choice.STORY),
        VIDEO_AND_PHOTO(Choice.VIDEO, Choice.PHOTO),
        DOWNLOAD_AND_PHOTO(Choice.STORY, Choice.PHOTO);

        final Choice[] choices;

        Rows(Choice... choices) {
            this.choices = choices;
        }
    }

    /**
     * What a story's menu is built for, under the fixed name the diagnostic report counts it by,
     * and the rows it gets.
     */
    enum Kind {
        UNREAD("story not read", Rows.DOWNLOAD),
        PHOTO("photo", Rows.DOWNLOAD),
        FLAGGED("video flagged as a photo with music", Rows.VIDEO_AND_PHOTO),
        POSTED_AS_PHOTO("video posted as a photo", Rows.VIDEO_AND_PHOTO),
        POSTED_AS_VIDEO("video posted as a video", Rows.DOWNLOAD_AND_PHOTO),
        NO_POSTED_TYPE("video with no posted type", Rows.DOWNLOAD_AND_PHOTO);

        final String counted;
        final Rows rows;

        Kind(String counted, Rows rows) {
            this.counted = counted;
            this.rows = rows;
        }
    }

    /** The story menu whose labels are being built, held weakly so a closed menu can go. */
    private static volatile WeakReference<Object> building = new WeakReference<>(null);

    /**
     * Remembers [menu], the class running the story menu whose labels a builder is about to
     * return, for {@link #labels}. Never throws.
     */
    public static void building(Object menu) {
        try {
            building = new WeakReference<>(menu);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu", t);
        }
    }

    /**
     * The labels [labels] of a story's menu, with HushGram's rows at the end when the switch is on:
     * Download, Download as video and Download as photo for a photo story with music, or Download
     * and Download as photo for a filmed video. Loop this story goes after them when the story gets
     * it ({@link #loopLabel}), then Playback speed ({@link #speedLabel}), then Copy text
     * ({@link #copyTextLabel}), and Add to Stories priority last ({@link #priorityLabel}). A menu that has the rows already is left alone.
     * Then the whole menu goes in Menu order's order for stories ({@link MenuItems#orderStory}, #1016). Never throws.
     */
    public static CharSequence[] labels(CharSequence[] labels) {
        try {
            HookStatus.invoked(FamilyNames.STORY_DOWNLOAD);
            if (labels == null) return labels;
            Object menu = building.get();
            return MenuItems.orderStory(atTop(withFullReel(withCover(withWhole(withPriority(withUsername(withLinks(withCopyText(withSpeed(withLoop(
                    on() ? labels(labels, rows(menu)) : labels, menu), menu), menu), menu), menu), menu)), menu), menu), menu), menu);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu", t);
            return labels;
        }
    }

    /** [labels] with Loop this story at the end when the story [menu] is open on gets it. */
    private static CharSequence[] withLoop(CharSequence[] labels, Object menu) {
        String loop = loopLabel(menu);
        if (loop == null || MenuItems.hidesOwn("STORY_LOOP") || hasLoop(Arrays.asList(labels))) return labels;
        return plus(labels, loop);
    }

    /** [labels] with Playback speed at the end when the story [menu] is open on gets it. */
    private static CharSequence[] withSpeed(CharSequence[] labels, Object menu) {
        String speed = speedLabel(menu);
        if (speed == null || MenuItems.hidesOwn("PLAYBACK_SPEED") || hasSpeed(Arrays.asList(labels))) return labels;
        return plus(labels, speed);
    }

    /** [labels] with Copy text at the end when the story [menu] is open on gets it. */
    private static CharSequence[] withCopyText(CharSequence[] labels, Object menu) {
        String copy = copyTextLabel(menu);
        if (copy == null || MenuItems.hidesOwn("COPY_TEXT") || hasCopyText(Arrays.asList(labels))) return labels;
        return plus(labels, copy);
    }

    /** [labels] with Links at the end when the story [menu] is open on has a link sticker. */
    private static CharSequence[] withLinks(CharSequence[] labels, Object menu) {
        String links = linksLabel(menu);
        if (links == null || has(Arrays.asList(labels), links)) return labels;
        return plus(labels, links);
    }

    /** Links for the story [menu] is open on, or null when its menu doesn't get the row. */
    @Nullable
    private static String linksLabel(Object menu) {
        if (menu == null || MenuItems.hidesOwn("STORY_LINKS")) return null;
        return StoryLinks.menuLabel(InstagramMedia.storyMedia(menu));
    }

    /** [labels] with Copy username at the end when the story [menu] is open on gets it (#839). */
    private static CharSequence[] withUsername(CharSequence[] labels, Object menu) {
        String copy = usernameLabel(menu);
        if (copy == null || MenuItems.hidesOwn("COPY_USERNAME") || hasUsername(Arrays.asList(labels))) return labels;
        return plus(labels, copy);
    }

    /** [labels] with Add to Stories priority at the end when the story [menu] is open on gets it. */
    private static CharSequence[] withPriority(CharSequence[] labels, Object menu) {
        String priority = priorityLabel(menu);
        if (priority == null || MenuItems.hidesOwn("PRIORITY") || hasPriority(Arrays.asList(labels))) return labels;
        return plus(labels, priority);
    }

    /**
     * [labels] with Show the whole story at the end, or Fill the screen while the story shows whole,
     * when the story on screen gets it (#845).
     */
    private static CharSequence[] withWhole(CharSequence[] labels) {
        String whole = StoryWhole.menuLabel(Utils.getActivity());
        if (whole == null || MenuItems.hidesOwn("STORY_WHOLE") || hasWhole(Arrays.asList(labels))) return labels;
        return plus(labels, whole);
    }

    /**
     * [labels] with View the cover at the end when [menu] opened on a highlight and Highlight cover
     * and details is on (#1035).
     */
    private static CharSequence[] withCover(CharSequence[] labels, Object menu) {
        String cover = StoryHighlight.menuLabel(menu);
        if (cover == null || MenuItems.hidesOwn("HIGHLIGHT_COVER") || hasCover(Arrays.asList(labels))) return labels;
        return plus(labels, cover);
    }

    /**
     * [labels] with Watch full reel at the end when the story [menu] is open on shares a reel whose
     * line Watch full reel in the menu took off the story (#1067).
     */
    private static CharSequence[] withFullReel(CharSequence[] labels, Object menu) {
        String row = fullReelLabel(menu);
        if (row == null || has(Arrays.asList(labels), row)) return labels;
        return plus(labels, row);
    }

    /** Watch full reel for the story [menu] is open on, or null when its menu doesn't get the row. */
    @Nullable
    private static String fullReelLabel(Object menu) {
        if (menu == null || MenuItems.hidesOwn("FULL_REEL")) return null;
        return StoryFullReel.menuLabel(InstagramMedia.storyMedia(menu));
    }

    /** Whether [labels] has View the cover already. */
    private static boolean hasCover(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && StoryHighlight.isMenuLabel((CharSequence) label)) return true;
        }
        return false;
    }

    /** Whether [labels] has Show the whole story or Fill the screen already. */
    private static boolean hasWhole(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && StoryWhole.isMenuLabel((CharSequence) label)) return true;
        }
        return false;
    }

    /**
     * [labels] with the rows of the story buttons that sit in the menu first (#1012): Mark as seen
     * ({@link StorySeenButton#menuLabel}), then the accounts the story mentions
     * ({@link StoryMentions#menuLabel}). A menu's rows are labels with no room for an icon at the end
     * of a row, so each is a row of its own, at the top where the buttons were. A menu that has them
     * already is left alone.
     */
    private static CharSequence[] atTop(CharSequence[] labels, Object menu) {
        List<String> top = topRows(menu, Arrays.asList(labels));
        if (top.isEmpty()) return labels;
        CharSequence[] more = new CharSequence[top.size() + labels.length];
        for (int i = 0; i < top.size(); i++) more[i] = top.get(i);
        System.arraycopy(labels, 0, more, top.size(), labels.length);
        return more;
    }

    /** The rows {@link #atTop} adds for the story [menu] is open on, leaving out those [labels] has. */
    private static List<String> topRows(Object menu, List<?> labels) {
        List<String> top = new ArrayList<>(2);
        if (menu == null) return top;
        Object media = InstagramMedia.storyMedia(menu);
        if (media == null) return top;
        String seen = StorySeenButton.menuLabel(media);
        if (seen != null && !has(labels, seen)) top.add(seen);
        String mentions = StoryMentions.menuLabel(media);
        if (mentions != null && !has(labels, mentions)) top.add(mentions);
        return top;
    }

    /** Whether [labels] has [row], however the menu styled it. */
    private static boolean has(List<?> labels, String row) {
        for (Object label : labels) {
            if (label instanceof CharSequence && row.contentEquals((CharSequence) label)) return true;
        }
        return false;
    }

    private static CharSequence[] plus(CharSequence[] labels, String row) {
        CharSequence[] more = Arrays.copyOf(labels, labels.length + 1);
        more[labels.length] = row;
        return more;
    }

    static CharSequence[] labels(CharSequence[] labels, Rows which) {
        List<String> rows = new ArrayList<>(which.choices.length);
        for (Choice choice : which.choices) {
            if (!MenuItems.hidesOwn(menuItem(choice))) rows.add(label(choice));
        }
        if (rows.isEmpty()) return labels;
        for (CharSequence label : labels) {
            if (label != null && rows.get(0).contentEquals(label)) return labels;
        }
        CharSequence[] more = Arrays.copyOf(labels, labels.length + rows.size());
        for (int i = 0; i < rows.size(); i++) more[labels.length + i] = rows.get(i);
        return more;
    }

    /** The item of Items in the three-dot menus that leaves the row for [choice] out (#707). */
    static String menuItem(Choice choice) {
        switch (choice) {
            case VIDEO: return "DOWNLOAD_VIDEO";
            case PHOTO: return "DOWNLOAD_PHOTO";
            default: return "DOWNLOAD";
        }
    }

    /**
     * The labels [labels] of a highlight's menu on your own profile, which Instagram builds as a
     * list where other story menus build an array (#339). HushGram's rows go at its end, as
     * {@link #labels} adds them. A list that has the rows already is left alone. Never throws.
     */
    public static void labelList(List<Object> labels) {
        try {
            HookStatus.invoked(FamilyNames.STORY_DOWNLOAD);
            if (labels == null) return;
            Object menu = building.get();
            if (on()) addRows(labels, labels(new CharSequence[0], rows(menu)));
            String loop = loopLabel(menu);
            if (loop != null && !MenuItems.hidesOwn("STORY_LOOP") && !hasLoop(labels)) labels.add(loop);
            String speed = speedLabel(menu);
            if (speed != null && !MenuItems.hidesOwn("PLAYBACK_SPEED") && !hasSpeed(labels)) labels.add(speed);
            String copy = copyTextLabel(menu);
            if (copy != null && !MenuItems.hidesOwn("COPY_TEXT") && !hasCopyText(labels)) labels.add(copy);
            String links = linksLabel(menu);
            if (links != null && !has(labels, links)) labels.add(links);
            String whole = StoryWhole.menuLabel(Utils.getActivity());
            if (whole != null && !MenuItems.hidesOwn("STORY_WHOLE") && !hasWhole(labels)) labels.add(whole);
            String cover = StoryHighlight.menuLabel(menu);
            if (cover != null && !MenuItems.hidesOwn("HIGHLIGHT_COVER") && !hasCover(labels)) labels.add(cover);
            String fullReel = fullReelLabel(menu);
            if (fullReel != null && !has(labels, fullReel)) labels.add(fullReel);
            labels.addAll(0, topRows(menu, labels));
            inMenuOrder(labels, menu);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu", t);
        }
    }

    /** Puts [labels], a highlight's list, in Menu order's order for stories where it stands (#1016). */
    private static void inMenuOrder(List<Object> labels, Object menu) {
        for (Object label : labels) {
            if (!(label instanceof CharSequence)) return;
        }
        CharSequence[] sorted = MenuItems.orderStory(labels.toArray(new CharSequence[0]), menu);
        for (int i = 0; i < sorted.length; i++) labels.set(i, sorted[i]);
    }

    /**
     * The item of Menu order (#1016) [label] is when it's one of HushGram's own rows in a story's
     * menu: a Download row, Loop this story, Playback speed, Copy text, Copy username, Add to Stories
     * priority or Show the whole story. {@link MenuItems#STAYS} for the rows of the story buttons at
     * the top (#1012), which keep their place, and null for a label that's none of HushGram's.
     */
    @Nullable
    public static String menuItemOf(@Nullable CharSequence label, @Nullable Object menu) {
        if (label == null) return null;
        for (Choice choice : Choice.values()) {
            if (label(choice).contentEquals(label)) return menuItem(choice);
        }
        List<CharSequence> one = Collections.singletonList(label);
        if (hasLoop(one)) return "STORY_LOOP";
        if (hasSpeed(one)) return "PLAYBACK_SPEED";
        if (hasCopyText(one)) return "COPY_TEXT";
        if (StoryLinks.isMenuLabel(label)) return "STORY_LINKS";
        if (hasUsername(one)) return "COPY_USERNAME";
        if (hasPriority(one)) return "PRIORITY";
        if (hasWhole(one)) return "STORY_WHOLE";
        if (hasCover(one)) return "HIGHLIGHT_COVER";
        if (StoryFullReel.isMenuLabel(label)) return "FULL_REEL";
        Object media = menu == null ? null : InstagramMedia.storyMedia(menu);
        if (media != null && (StorySeenButton.isMenuLabel(label, media) || StoryMentions.isMenuLabel(label, media))) {
            return MenuItems.STAYS;
        }
        return null;
    }

    /** Adds [more], HushGram's Download rows, to [labels] unless its first row is there already. */
    private static void addRows(List<Object> labels, CharSequence[] more) {
        for (Object label : labels) {
            if (label instanceof CharSequence && more[0].toString().contentEquals((CharSequence) label)) return;
        }
        labels.addAll(Arrays.asList(more));
    }

    /**
     * Loop this story, or Stop looping this story once it loops, for the story [menu] is open on,
     * or null when its menu doesn't get the row: Loop a story isn't in the build, its switch is on,
     * or the story has no media ID.
     */
    @Nullable
    static String loopLabel(Object menu) {
        if (menu == null || !StoryLoop.offersRow()) return null;
        Object media = InstagramMedia.storyMedia(menu);
        if (InstagramMedia.mediaId(media) == null) return null;
        Context context = Utils.getContext();
        return StoryLoop.looping(media) ? L10n.t(context, "Stop looping this story") : L10n.t(context, "Loop this story");
    }

    /** Whether [labels] has Loop this story or Stop looping this story already. */
    private static boolean hasLoop(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && isLoop((CharSequence) label)) return true;
        }
        return false;
    }

    /** Whether [label] is Loop this story or Stop looping this story, however the menu styled it. */
    private static boolean isLoop(CharSequence label) {
        Context context = Utils.getContext();
        return L10n.t(context, "Loop this story").contentEquals(label)
                || L10n.t(context, "Stop looping this story").contentEquals(label);
    }

    /**
     * Playback speed for the story [menu] is open on, or null when its menu doesn't get the row:
     * Speed in the story menu is off or not in the build, or the story has no video to speed up.
     */
    @Nullable
    static String speedLabel(Object menu) {
        if (menu == null || !StorySpeed.offersRow()) return null;
        Object media = InstagramMedia.storyMedia(menu);
        if (media == null) return null;
        if (ReelDownload.renditions(media).isEmpty() && InstagramMedia.dashManifest(media) == null) return null;
        return StorySpeed.menuLabel();
    }

    /** Whether [labels] has Playback speed already. */
    private static boolean hasSpeed(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && StorySpeed.isMenuLabel((CharSequence) label)) return true;
        }
        return false;
    }

    /**
     * Copy text for the story [menu] is open on, or null when its menu doesn't get the row: Copy text
     * in the story menu is off, or the story's Media can't be read.
     */
    @Nullable
    static String copyTextLabel(Object menu) {
        if (menu == null || !StoryCopyText.offersRow()) return null;
        if (InstagramMedia.storyMedia(menu) == null) return null;
        return StoryCopyText.menuLabel();
    }

    /** Whether [labels] has Copy text already. */
    private static boolean hasCopyText(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && StoryCopyText.isMenuLabel((CharSequence) label)) return true;
        }
        return false;
    }

    /**
     * Copy username for the story [menu] is open on, or null when its menu doesn't get the row: Details
     * in a post's menu is off or isn't in the build, or the story's account can't be read (#839).
     */
    @Nullable
    static String usernameLabel(Object menu) {
        if (menu == null || !PostInfo.on() || !SettingsStatus.videoDownload()) return null;
        if (storyUsername(menu) == null) return null;
        return L10n.t(Utils.getContext(), "Copy username");
    }

    /** The username of whoever posted the story [menu] is open on, or null when it can't be read. */
    @Nullable
    private static String storyUsername(Object menu) {
        Object media = InstagramMedia.storyMedia(menu);
        Object user = media == null ? null : InstagramMedia.owner(media);
        String name = user == null ? null : InstagramMedia.username(user);
        return name == null || name.trim().isEmpty() ? null : name;
    }

    /** Whether [labels] has Copy username already. */
    private static boolean hasUsername(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && isUsername((CharSequence) label)) return true;
        }
        return false;
    }

    /** Whether [label] is Copy username, however the menu styled it. */
    private static boolean isUsername(CharSequence label) {
        return L10n.t(Utils.getContext(), "Copy username").contentEquals(label);
    }

    /** Puts the username of whoever posted the story [menu] is open on on the clipboard, and says so. */
    private static void copyUsername(Object menu) {
        Context context = Utils.getContext();
        String name = storyUsername(menu);
        try {
            if (name == null) throw new IllegalStateException("the story's account can't be read");
            Utils.setClipboard(context, L10n.t(context, "Username"), name);
            Utils.showToastShort(L10n.t(context, "Username copied"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story copy username", failure);
            Utils.showToastShort(L10n.t(context, "Couldn't copy the username"));
        }
    }

    /**
     * Add to Stories priority, or Remove from Stories priority once the account is on the list, for
     * the story [menu] is open on, or null when its menu doesn't get the row: Stories priority isn't
     * in the build, or the story's account can't be read.
     */
    @Nullable
    static String priorityLabel(Object menu) {
        if (menu == null || !StoryPriority.offersRow()) return null;
        return StoryPriority.menuLabel(author(menu));
    }

    /** The username of whoever posted the story [menu] is open on, or null. */
    @Nullable
    private static String author(Object menu) {
        Object media = InstagramMedia.storyMedia(menu);
        if (media == null) return null;
        Object user = InstagramMedia.owner(media);
        return user == null ? null : InstagramMedia.username(user);
    }

    /** Whether [labels] has Add to Stories priority or Remove from Stories priority already. */
    private static boolean hasPriority(List<?> labels) {
        for (Object label : labels) {
            if (label instanceof CharSequence && StoryPriority.isMenuLabel((CharSequence) label)) return true;
        }
        return false;
    }

    /** Puts the account of the story [menu] is open on first in the stories row, or takes it off, and says which. */
    private static void togglePriority(Object menu) {
        Context context = Utils.getContext().getApplicationContext();
        Boolean listed = StoryPriority.toggle(author(menu));
        String said = listed == null ? L10n.t(context, "Stories priority didn't change")
                : listed ? L10n.t(context, "Added to Stories priority") : L10n.t(context, "Removed from Stories priority");
        Feedback.show(context, said, false);
    }

    /** Loops the story [menu] is open on, or takes its loop off, and says which. */
    private static void toggleLoop(Object menu) {
        Context context = Utils.getContext().getApplicationContext();
        Boolean loops = StoryLoop.toggle(InstagramMedia.storyMedia(menu));
        String said = loops == null ? L10n.t(context, "Loop didn't change")
                : loops ? L10n.t(context, "Looping this story") : L10n.t(context, "This story plays once");
        Feedback.show(context, said, false);
    }

    /**
     * The rows for the story [menu] is open on, counting what the story was for the diagnostic
     * report. Download alone when it can't tell. Never throws.
     */
    static Rows rows(Object menu) {
        try {
            Kind kind = kind(menu == null ? null : InstagramMedia.storyMedia(menu));
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, kind.counted);
            return kind.rows;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, MUSIC_CHECK, t);
            return Rows.DOWNLOAD;
        }
    }

    /**
     * What [media], a story's Media, is. A photo story with music reaches the menu as a video. Only
     * some uploads flag it as one, and Instagram's own story viewer tells it from a filmed video by
     * the type it was posted as, a photo (#98). Without a video there's only the picture to save,
     * whatever the story says, so it keeps its one Download.
     */
    static Kind kind(Object media) {
        if (media == null) return Kind.UNREAD;
        if (ReelDownload.renditions(media).isEmpty() && InstagramMedia.dashManifest(media) == null) return Kind.PHOTO;
        if (Boolean.TRUE.equals(InstagramMedia.storyImageWithMusic(media))) return Kind.FLAGGED;
        Integer posted = InstagramMedia.originalMediaType(media);
        if (posted == null) return Kind.NO_POSTED_TYPE;
        return posted == POSTED_PHOTO ? Kind.POSTED_AS_PHOTO : Kind.POSTED_AS_VIDEO;
    }

    /**
     * Saves the story [menu] is open on when [label], the tapped one, is one of HushGram's rows and
     * the switch is on, and answers whether it did, in which case Instagram's handler is skipped. A
     * save that can't start says so. Loop this story loops the story instead, or takes its loop off,
     * Playback speed opens the speeds, and Show the whole story fits the story inside the screen or
     * fills it again. Never throws.
     */
    public static boolean save(CharSequence label, Object menu) {
        try {
            if (label == null) return false;
            Object media = menu == null ? null : InstagramMedia.storyMedia(menu);
            if (StorySeenButton.isMenuLabel(label, media)) {
                StorySeenButton.fromMenu(media);
                return true;
            }
            if (StoryMentions.isMenuLabel(label, media)) {
                StoryMentions.fromMenu(media);
                return true;
            }
            if (StoryLoop.offersRow() && isLoop(label)) {
                toggleLoop(menu);
                return true;
            }
            if (StorySpeed.offersRow() && StorySpeed.isMenuLabel(label)) {
                StorySpeed.fromMenu();
                return true;
            }
            if (StoryPriority.offersRow() && StoryPriority.isMenuLabel(label)) {
                togglePriority(menu);
                return true;
            }
            if (StoryCopyText.offersRow() && StoryCopyText.isMenuLabel(label)) {
                StoryCopyText.copy(InstagramMedia.storyMedia(menu));
                return true;
            }
            if (StoryLinks.isMenuLabel(label) && StoryLinks.fromMenu(media)) return true;
            if (StoryWhole.offersRow() && StoryWhole.isMenuLabel(label)) {
                StoryWhole.toggle(Utils.getActivity());
                return true;
            }
            if (isUsername(label) && usernameLabel(menu) != null) {
                copyUsername(menu);
                return true;
            }
            if (StoryHighlight.isMenuLabel(label) && StoryHighlight.fromMenu(menu, media)) return true;
            if (StoryFullReel.isMenuLabel(label) && StoryFullReel.fromMenu(media)) return true;
            if (!on()) return false;
            Choice choice = choice(label);
            if (choice == null) return false;
            start(choice, InstagramMedia.storyMedia(menu));
            return true;
        } catch (Throwable t) {
            // It runs inside Instagram's click dispatch, where a throw ends the app. Instagram's
            // handler goes ahead instead, and passes over a label it doesn't know.
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu", t);
            return false;
        }
    }

    /**
     * Runs [listener], the dismiss listener the story menu's handler was given, after {@link #save}
     * handled the tap. Instagram hands it on to what its own row opens, which plays the story again
     * when it's done, and the sheet doesn't run it after a row tap, so the story stayed paused once
     * one of HushGram's rows closed the menu (#610). With Playback speed's list open it runs once the
     * list closes, so the story waits for the pick (#621). Never throws.
     */
    public static void menuClosed(Object listener) {
        try {
            if (!(listener instanceof DialogInterface.OnDismissListener)) return;
            DialogInterface.OnDismissListener dismiss = (DialogInterface.OnDismissListener) listener;
            if (StorySpeed.afterList(() -> dismissed(dismiss))) return;
            if (StoryMentions.afterList(() -> dismissed(dismiss))) return;
            if (StoryLinks.afterList(() -> dismissed(dismiss))) return;
            dismiss.onDismiss(null);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu closed", t);
        }
    }

    /** Runs [dismiss] after the speed list, the mentions list or the links list closed. Never throws. */
    private static void dismissed(DialogInterface.OnDismissListener dismiss) {
        try {
            dismiss.onDismiss(null);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu closed", t);
        }
    }

    /**
     * The story button's tap (#400): the save the menu's Download row runs, for [media], the story's
     * Media, whatever the Download on stories switch says. A photo story with music, which the menu
     * gives Download as video and Download as photo, gets the same two in a list under [button]
     * first, and the one picked saves that story (#726). The story holds still while the list is
     * open. A save that can't start says so. Never throws.
     */
    public static void saveStory(@Nullable View button, Object media) {
        try {
            Kind kind = media == null ? Kind.UNREAD : kind(media);
            if (kind.rows != Rows.VIDEO_AND_PHOTO || button == null || !button.isAttachedToWindow()) {
                start(Choice.STORY, media);
                return;
            }
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, BUTTON_ASKED);
            Choice[] choices = kind.rows.choices;
            PopupMenu list = new PopupMenu(button.getContext(), button);
            for (int at = 0; at < choices.length; at++) list.getMenu().add(0, at, at, label(choices[at]));
            list.setOnMenuItemClickListener(row -> {
                picked(choices[row.getItemId()], media);
                return true;
            });
            GlassMenu.pop(list, button);
            StoryListHold.over(list);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story button", t);
        }
    }

    /** What's counted when the story button asks whether to save a photo story with music as a video or a photo (#726). */
    static final String BUTTON_ASKED = "story button asked video or photo";

    /**
     * The story button's press and hold on a reel with more than one story (#745): a list under
     * [button] with Download, which saves [media] as a tap does, and Save all, which saves [stories],
     * the Media of each story of the reel in order. The story holds still while the list is open, so
     * Download saves the one on screen. [more] rows follow, as Highlight cover and details adds on a
     * highlight (#1035), and Save all is left out when [stories] holds fewer than two. Never throws.
     */
    public static void askWithRows(View button, Object media, List<Object> stories, List<Row> more) {
        askAll(button, media, stories, StoryDownload::saveStories, more);
    }

    static void ask(View button, Object media, List<?> stories, Consumer<List<?>> all) {
        askAll(button, media, stories, all, Collections.emptyList());
    }

    /** One more row of the story button's list: its label, and what a tap runs, or null for a greyed line that only says something. */
    public static final class Row {
        public final String label;
        @Nullable public final Runnable run;

        public Row(String label, @Nullable Runnable run) {
            this.label = label;
            this.run = run;
        }
    }

    /** The first id of [askAll]'s added rows: Download is 0 and Save all 1. */
    private static final int MORE = 2;

    static void askAll(View button, Object media, List<?> stories, Consumer<List<?>> all, List<Row> more) {
        try {
            if (!button.isAttachedToWindow()) {
                saveStory(button, media);
                return;
            }
            PopupMenu list = new PopupMenu(button.getContext(), button);
            list.getMenu().add(0, 0, 0, L10n.t("Download"));
            if (stories.size() > 1) list.getMenu().add(0, 1, 1, L10n.t("Save all"));
            for (int at = 0; at < more.size(); at++) {
                Row row = more.get(at);
                list.getMenu().add(0, MORE + at, MORE + at, row.label).setEnabled(row.run != null);
            }
            list.setOnMenuItemClickListener(row -> {
                int id = row.getItemId();
                if (id == 0) saveStory(button, media);
                else if (id == 1) all.accept(stories);
                else if (id - MORE < more.size() && more.get(id - MORE).run != null) more.get(id - MORE).run.run();
                return true;
            });
            GlassMenu.pop(list, button);
            StoryListHold.over(list);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story button", t);
        }
    }

    /** What's counted when View the cover opens a highlight's cover (#1035). */
    static final String COVER_VIEWED = "highlight cover viewed";

    /**
     * Opens [sizes], a highlight's cover, full screen the way View profile picture opens a picture,
     * with a Save button that saves the largest under [owner]'s name (#1035). Save does nothing once
     * [allowed] answers no. Says so when the viewer can't open. Never throws.
     */
    public static void viewCover(Context context, List<MediaSave.Rendition> sizes, @Nullable String owner,
                                 BooleanSupplier allowed) {
        try {
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, COVER_VIEWED);
            PostDetails details = PostDetails.of(null, owner, null);
            ProfilePicture.Save save = (at, renditions, ignored) -> MediaSave.savePictureBySize(at, renditions, details);
            if (!ProfilePictureViewer.open(context, sizes, owner, save, allowed)) ProfilePictureViewer.notOpened(context);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "highlight cover", t);
        }
    }

    /** Saves each of [stories] in order, as a carousel's pages are. A save that can't start says so. Never throws. */
    private static void saveStories(List<?> stories) {
        Context context = Utils.getContext().getApplicationContext();
        try {
            boolean started = true;
            for (List<MediaSave.Item> batch : batches(stories)) {
                started &= MediaSave.saveBatch(context, batch, null);
            }
            if (!started) Feedback.show(context, L10n.t(context, "Download failed"), true);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story save all", t);
            Feedback.show(context, L10n.t(context, "Download failed"), true);
        }
    }

    /**
     * Plain values from each of [stories], read now on the tap, cut into batches the saver takes: a
     * reel can hold more stories than one batch has room for.
     */
    static List<List<MediaSave.Item>> batches(List<?> stories) {
        List<List<MediaSave.Item>> batches = new ArrayList<>();
        List<MediaSave.Item> batch = null;
        for (Object media : stories) {
            if (batch == null || batch.size() == MediaSave.MAX_BATCH_PAGES) {
                batch = new ArrayList<>();
                batches.add(batch);
            }
            batch.add(item(media));
        }
        return batches;
    }

    /** What's saved for [media]: its video when it has one, else its picture. One that can't be read fails on the worker. */
    private static MediaSave.Item item(Object media) {
        try {
            List<MediaSave.Rendition> videos = ReelDownload.renditions(media);
            String manifest = InstagramMedia.dashManifest(media);
            if (!videos.isEmpty() || manifest != null) return new MediaSave.Item(true, videos, manifest, details(media));
            return new MediaSave.Item(false, pictures(media), null, details(media));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story save all", failure);
            return new MediaSave.Item(true, null, null, null);
        }
    }

    /** A row picked in the story button's list: saves [media] as [choice] says. Never throws. */
    private static void picked(Choice choice, Object media) {
        try {
            start(choice, media);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story button", t);
        }
    }

    /** Runs the save [choice] names for [media], or hands the story to the external downloader. */
    private static void start(Choice choice, Object media) {
        Context context = Utils.getContext().getApplicationContext();
        if (choice == Choice.STORY && media != null
                && ExternalDownload.handOff(context, ExternalDownload.storyLink(media), FamilyNames.STORY_DOWNLOAD)) {
            return;
        }
        boolean started = media != null && (choice == Choice.PHOTO ? savePhoto(context, media) : saveMedia(context, media));
        if (!started) {
            Feedback.show(context, L10n.t(context, "Download failed"), true);
        }
    }

    /** Starts the save of [media]: its video when it has one, else its picture. */
    private static boolean saveMedia(Context context, Object media) {
        List<MediaSave.Rendition> videos = ReelDownload.renditions(media);
        String manifest = InstagramMedia.dashManifest(media);
        PostDetails details = details(media);
        if (!videos.isEmpty() || manifest != null) {
            final int files = videos.size();
            final boolean dash = manifest != null;
            Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE,
                    () -> "story video download tapped: " + files + " file(s)" + (dash ? " and a manifest" : ", no manifest"));
            return MediaSave.saveVideo(context, videos, manifest, details);
        }
        return savePhoto(context, media);
    }

    /**
     * Starts the save of [media]'s picture, at its largest size, even when it has a video too, whose
     * first frame saves when that's larger ({@link MediaSave#saveStoryPicture}).
     */
    private static boolean savePhoto(Context context, Object media) {
        List<MediaSave.Rendition> pictures = pictures(media);
        final int sizes = pictures.size();
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "story photo download tapped: " + sizes + " size(s)");
        return MediaSave.saveStoryPicture(context, pictures, ReelDownload.renditions(media),
                InstagramMedia.dashManifest(media), details(media));
    }

    /**
     * A story has a numeric story URL, not a public post shortcode, and seldom a caption. Without one
     * the words Instagram read in it stand in (#1172), the ones Copy text in its menu copies.
     */
    static PostDetails details(Object media) {
        PostDetails details = ReelDownload.details(media).withPostId(null).withFrom(SaveLog.Kind.STORY);
        if (media == null || details.hasCaption()) return details;
        return details.withCaption(StoryCopyText.words(InstagramMedia.accessibilityCaption(media)));
    }

    /** The sizes [media] lists for its picture, with the size each states. Never null. */
    static List<MediaSave.Rendition> pictures(Object media) {
        Object versions = InstagramMedia.imageVersions(media);
        List<?> candidates = versions == null ? null : InstagramMedia.imageCandidates(versions);
        if (candidates == null) return Collections.emptyList();
        List<MediaSave.Rendition> pictures = new ArrayList<>(candidates.size());
        for (Object candidate : candidates) {
            if (candidate == null) continue;
            String url = InstagramMedia.candidateUrl(candidate);
            if (url == null || url.isEmpty()) continue;
            pictures.add(new MediaSave.Rendition(url, InstagramMedia.candidateWidth(candidate),
                    InstagramMedia.candidateHeight(candidate), 0));
        }
        return pictures;
    }

    /**
     * The sizes of a cover and the places they came from, for the log.
     * {@code sources} is as long as {@code sizes}, and each entry names the field it was read from.
     */
    static final class Cover {
        final List<MediaSave.Rendition> sizes = new ArrayList<>();
        final List<String> sources = new ArrayList<>();

        /** The place the largest size came from, as {@link MediaSave#savePictureBySize} picks it, or "none". */
        String chosenSource() {
            int best = -1;
            for (int i = 0; i < sizes.size(); i++) {
                if (best < 0 || MediaSave.biggerPicture(sizes.get(i), sizes.get(best))) best = i;
            }
            if (best < 0) return "none";
            MediaSave.Rendition r = sizes.get(best);
            return sources.get(best) + (r.width > 0 && r.height > 0 ? " " + r.width + "x" + r.height : "");
        }

        /**
         * Whether the cover is the video's first frame: a first frame still, which {@link #cover}
         * keeps only when it shares the cover's file, is one of its sizes.
         */
        boolean firstFrame() {
            return sources.contains("first_frame") || sources.contains("igtv_first_frame");
        }

        /** A line for the log: how many sizes, per place, and where the largest is from. */
        String summary() {
            StringBuilder places = new StringBuilder();
            for (int i = 0; i < sizes.size(); i++) {
                String source = sources.get(i);
                int count = 0;
                for (String other : sources) if (other.equals(source)) count++;
                if (sources.indexOf(source) == i) places.append(places.length() == 0 ? "" : ", ").append(source).append(' ').append(count);
            }
            return sizes.size() + " picture size(s) (" + places + "), largest from " + chosenSource();
        }
    }

    /**
     * Every size [media] states for its cover: its {@code image_versions2} candidates, and the stills
     * in {@code additional_candidates} (the first frame, the IGTV first frame and the smart frame)
     * that keep the candidates' proportions and are the same picture. A smart frame is cropped, and
     * a still of other proportions isn't the cover, so one is left out, and so is every still when
     * the candidates state no size to compare with. A reel with a custom cover keeps a first frame
     * that is a different picture from it, and Instagram states nothing that says which a reel has, so a
     * still counts only when the file in its address is one of the candidates' files. Any doubt,
     * such as an address that names no file, leaves it out. A build where the stills can't be read
     * gives the candidates alone. Never null, never throws.
     */
    static Cover cover(Object media) {
        Cover cover = new Cover();
        for (MediaSave.Rendition candidate : pictures(media)) {
            cover.sizes.add(candidate);
            cover.sources.add("candidates");
        }
        try {
            MediaSave.Rendition base = null;
            for (MediaSave.Rendition r : cover.sizes) {
                if (r.width > 0 && r.height > 0 && (base == null || (long) r.width * r.height > (long) base.width * base.height)) base = r;
            }
            Object versions = base == null ? null : InstagramMedia.imageVersions(media);
            Object more = versions == null ? null : InstagramMedia.additionalCandidates(versions);
            if (more == null) return cover;
            Object[] frames = {InstagramMedia.firstFrame(more), InstagramMedia.igtvFirstFrame(more), InstagramMedia.smartFrame(more)};
            String[] names = {"first_frame", "igtv_first_frame", "smart_frame"};
            Set<String> assets = new HashSet<>();
            for (MediaSave.Rendition r : cover.sizes) {
                String asset = assetOf(r.url);
                if (asset != null) assets.add(asset);
            }
            for (int i = 0; i < frames.length; i++) {
                if (frames[i] == null) continue;
                String url = InstagramMedia.candidateUrl(frames[i]);
                int width = InstagramMedia.candidateWidth(frames[i]);
                int height = InstagramMedia.candidateHeight(frames[i]);
                if (url == null || url.isEmpty() || width <= 0 || height <= 0) continue;
                // Same proportions as the candidates', within 2 percent.
                if (Math.abs((long) width * base.height - (long) height * base.width) * 50L > (long) height * base.width) continue;
                String asset = assetOf(url);
                if (asset == null || !assets.contains(asset)) {
                    HookStatus.counted(FamilyNames.REEL_DOWNLOAD, "cover still left out, not the cover's picture");
                    continue;
                }
                cover.sizes.add(new MediaSave.Rendition(url, width, height, 0));
                cover.sources.add(names[i]);
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "cover stills", t);
        }
        return cover;
    }

    /**
     * The file a picture's address names: the last part of its path without the extension, which is
     * what two sizes of one upload share. Null when the address names none.
     */
    @Nullable
    static String assetOf(@Nullable String url) {
        if (url == null) return null;
        int end = url.length();
        int query = url.indexOf('?');
        if (query >= 0) end = query;
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < end) end = fragment;
        String path = url.substring(0, end);
        int slash = path.lastIndexOf('/');
        String file = path.substring(slash + 1);
        int dot = file.lastIndexOf('.');
        if (dot > 0) file = file.substring(0, dot);
        return file.isEmpty() ? null : file;
    }

    /** The row for [choice], in the app's language. */
    static String label(Choice choice) {
        switch (choice) {
            case VIDEO: return L10n.t(Utils.getContext(), "Download as video");
            case PHOTO: return L10n.t(Utils.getContext(), "Download as photo");
            default: return L10n.t(Utils.getContext(), "Download");
        }
    }

    /** Which of HushGram's rows [label] is, however the menu styled it, or null for Instagram's own. */
    static Choice choice(CharSequence label) {
        for (Choice choice : Choice.values()) {
            if (label(choice).contentEquals(label)) return choice;
        }
        return null;
    }

    /**
     * Whether a story's menu gets Download: Download on stories is on, or the Download button sits in
     * the menu (#1012), where this row stands for it.
     */
    private static boolean on() {
        try {
            if (!Utils.settingsReady()) return false;
            return Settings.DOWNLOAD_STORIES.get() || Settings.DOWNLOAD_BUTTON_ON_STORIES.get()
                    && StoryButtonsPlace.now() == StoryButtonsPlace.MENU;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story menu switch", t);
            return false;
        }
    }
}
