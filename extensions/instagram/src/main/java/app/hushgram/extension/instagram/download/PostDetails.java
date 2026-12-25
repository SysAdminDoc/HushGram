/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.download;

import java.util.Date;

/**
 * What a save knows about the post its media comes from, for the file name: the media's id, who
 * posted it, when it went up, its caption and, for a carousel, which page it is. Each is missing when the route
 * to the save doesn't reach it, and {@link FileNameTemplate} then leaves its token out of the name.
 *
 * <p>Only the value is here. Hushfacebook read these off Facebook's GraphQL trees; the Instagram
 * hook that saves a post reads them off Instagram's own media model and hands them in through
 * {@link #of(String, String, Date)}.
 */
public final class PostDetails {

    /** A save that knows nothing of its post. */
    public static final PostDetails NONE = new PostDetails(null, null, null);

    /** The most pages a carousel can have and still count: more than any carousel Instagram makes. */
    static final int MAX_PAGE = 99;

    /** The media's id as the route handed it over, or null. Used only when it's a number. */
    public final String videoId;

    /** The public parent post's shortcode, or null for a story, profile picture or unknown post. */
    public final String shortcode;

    /** The poster's name, cleaned the way a folder name is and bounded, or null when unknown. */
    public final String owner;

    /** When the post went up, or null when unknown. */
    public final Date posted;

    /** Which page of a carousel the media is, counted from 1, or 0 when it isn't one or that's unknown. */
    public final int page;

    /**
     * Whether it's an account's profile picture rather than a post's media. It has no post time,
     * so Name saves by account and post time names it for the account and the time of the save.
     */
    public final boolean profile;

    /**
     * The post's caption, cleaned the way a folder name is (one line, nothing invisible, no
     * separator) and bounded at {@link #MAX_CAPTION_LENGTH}, or null when the post has none or
     * the route doesn't know it. {@link FileNameTemplate} cuts it again to what the name has room for.
     */
    public final String caption;

    /** The longest caption Instagram takes, in characters. A name only ever uses the start of one. */
    static final int MAX_CAPTION_LENGTH = 2200;

    /**
     * Whether the media was saved from a comment (#959): Comment media folder sends it to a folder
     * of its own ({@link SaveFolder#leaf(PostDetails)}).
     */
    public final boolean comment;

    /**
     * The poster's display name, the one their profile shows over the bio, cleaned the way a
     * folder name is, braces taken out and bounded like {@link #owner}, or null when unknown or
     * blank (#1103).
     */
    public final String displayName;

    /** Where the media was saved from (a post, a reel or a story), for the Download log, or null when unknown. */
    public final SaveLog.Kind from;

    /**
     * Whether the media was saved from a chat (#1264): a voice message, or a photo or video Save in a
     * chat took into HushGram's own save. A folder picked for that kind of chat save takes it
     * ({@link MediaStoreWriter}).
     */
    public final boolean chat;

    PostDetails(String videoId, String owner, Date posted) {
        this(videoId, owner, posted, 0);
    }

    PostDetails(String videoId, String owner, Date posted, int page) {
        this(videoId, owner, posted, page, false);
    }

    private PostDetails(String videoId, String owner, Date posted, int page, boolean profile) {
        this(videoId, owner, posted, page, profile, null);
    }

    private PostDetails(String videoId, String owner, Date posted, int page, boolean profile, String shortcode) {
        this(videoId, owner, posted, page, profile, shortcode, null, false, null, null, false);
    }

    /**
     * Every field. [caption] and [displayName] are taken as they are: only {@link #withCaption}
     * and {@link #withDisplayName} clean them.
     */
    private PostDetails(String videoId, String owner, Date posted, int page, boolean profile, String shortcode,
            String caption, boolean comment, String displayName, SaveLog.Kind from, boolean chat) {
        this.videoId = videoId;
        this.shortcode = shortcode;
        String clean = owner == null ? "" : SaveFolder.clean(owner, FileNameTemplate.MAX_OWNER_CODE_POINTS);
        this.owner = clean.isEmpty() ? null : clean;
        this.posted = posted;
        this.page = page > 0 && page <= MAX_PAGE ? page : 0;
        this.profile = profile;
        this.caption = caption;
        this.comment = comment;
        this.displayName = displayName;
        this.from = from;
        this.chat = chat;
    }

    /**
     * These details for page [page] of a carousel, counted from 1. A page below 1 or past
     * {@link #MAX_PAGE} is no page.
     */
    public PostDetails onPage(int page) {
        int known = page > 0 && page <= MAX_PAGE ? page : 0;
        if (known == this.page) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), known, profile, shortcode,
                caption, comment, displayName, from, chat);
    }

    /** These details for media saved from a comment, which Comment media folder can keep apart (#959). */
    public PostDetails fromComment() {
        if (comment) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, shortcode,
                caption, true, displayName, from, chat);
    }

    /** These details for media saved from a chat, which a chat folder picked for its kind takes (#1264). */
    public PostDetails fromChat() {
        if (chat) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, shortcode,
                caption, comment, displayName, from, true);
    }

    /**
     * These details with [text], the post's caption as its poster wrote it, cleaned for a file name
     * and bounded. Null, blank or a profile picture's is no caption.
     */
    public PostDetails withCaption(String text) {
        String clean = profile || text == null ? "" : SaveFolder.clean(text, MAX_CAPTION_LENGTH);
        String known = clean.isEmpty() ? null : clean;
        if (known == null ? caption == null : known.equals(caption)) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, shortcode,
                known, comment, displayName, from, chat);
    }

    public boolean hasCaption() {
        return caption != null;
    }

    /**
     * These details with [name], the poster's display name as their profile shows it, cleaned for
     * a file name and bounded like the account name. Its braces go, so nothing in it reads as a
     * token. Null or blank is no display name (#1103).
     */
    public PostDetails withDisplayName(String name) {
        String clean = name == null ? ""
                : SaveFolder.clean(name.replace("{", "").replace("}", ""), FileNameTemplate.MAX_OWNER_CODE_POINTS);
        String known = clean.isEmpty() ? null : clean;
        if (known == null ? displayName == null : known.equals(displayName)) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, shortcode,
                caption, comment, known, from, chat);
    }

    public boolean hasDisplayName() {
        return displayName != null;
    }

    /**
     * Records the public post's id separately from this file's media id. A carousel page keeps its
     * child id while taking this from the parent; stories leave it unknown. Only a bounded positive
     * numeric pk is converted, using the same conversion as saved-photo metadata.
     */
    public PostDetails withPostId(String mediaId) {
        String id = of(mediaId, null, null).videoId;
        boolean positive = false;
        if (!profile && FileNameTemplate.isVideoId(id)) {
            for (int index = 0; index < id.length(); index++) positive |= id.charAt(index) != '0';
        }
        String code = positive ? PostMetadata.shortcode(id) : null;
        if (code == null ? shortcode == null : code.equals(shortcode)) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, code, caption,
                comment, displayName, from, chat);
    }

    /**
     * These details for media of [kind], what the Download log files a save under (#1116, #1169).
     * Null leaves it to the save: a comment's, a sound's or a profile picture's, else Other.
     */
    public PostDetails withFrom(SaveLog.Kind kind) {
        if (kind == from) return this;
        return new PostDetails(videoId, owner, posted == null ? null : new Date(posted.getTime()), page, profile, shortcode,
                caption, comment, displayName, kind, chat);
    }

    /** A worker-owned snapshot of the mutable date and all known post identity. */
    PostDetails snapshot() {
        if (this == NONE) return this;
        PostDetails copy = of(videoId, owner, posted == null ? null : new Date(posted.getTime())).onPage(page);
        if (shortcode == null && !profile && caption == null && !comment && displayName == null && from == null && !chat) {
            return copy;
        }
        return new PostDetails(copy.videoId, copy.owner, copy.posted, copy.page, profile, shortcode, caption, comment,
                displayName, from, chat);
    }

    public boolean hasShortcode() {
        return shortcode != null;
    }

    /**
     * A save of [owner]'s profile picture, which knows the account and nothing else. Null [owner]
     * knows nothing.
     */
    public static PostDetails profilePicture(String owner) {
        return owner == null ? NONE : new PostDetails(null, owner, null, 0, true);
    }

    /** A save that knows the media's id and nothing else. */
    public static PostDetails of(String videoId) {
        return videoId == null ? NONE : new PostDetails(videoId, null, null);
    }

    /**
     * A save that knows the media's id [mediaId], its poster's name [owner] and when it was posted
     * [posted], each null when unknown. Instagram writes a media id as {@code <pk>_<owner's id>};
     * the pk before the underscore is the media's own number, so that's the one kept.
     */
    public static PostDetails of(String mediaId, String owner, Date posted) {
        String id = mediaId;
        if (id != null) {
            int underscore = id.indexOf('_');
            if (underscore > 0 && FileNameTemplate.isVideoId(id.substring(0, underscore))
                    && FileNameTemplate.isVideoId(id.substring(underscore + 1))) {
                id = id.substring(0, underscore);
            }
        }
        if (id == null && owner == null && posted == null) return NONE;
        return new PostDetails(id, owner, posted);
    }

    public boolean hasVideoId() {
        return FileNameTemplate.isVideoId(videoId);
    }

    public boolean hasOwner() {
        return owner != null;
    }

    public boolean hasPosted() {
        return posted != null;
    }

    public boolean hasPage() {
        return page > 0;
    }

    @Override
    public String toString() {
        // Never the poster's name or the id: a details object can end up in a diagnostic line.
        return "PostDetails(id " + (hasVideoId() ? "known" : "unknown") + ", poster " + (hasOwner() ? "known" : "unknown")
            + ", posted " + (hasPosted() ? "known" : "unknown") + (hasPage() ? ", page " + page : "")
            + (profile ? ", profile picture" : "") + ")";
    }
}
