/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.util.List;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.reels.AiLabeledReels;

/**
 * Instagram's Explore sections as far as Hide wide videos in Explore reads into them: a section's
 * content, the posts its grid holds and where its ad goes (#985). Instagram's names for these change
 * with every release, so none is named here: each bridge below answers null as built, and the Hide
 * the Explore grid patch writes its body at patch time, from the parsers that read a section's
 * content and its items. A build where those can't be told keeps the bridges as built, and the
 * grid's single posts are then neither read nor taken out.
 *
 * <p>Every argument is Instagram's own object, handed over as an Object. The written bodies cast it,
 * so a wrong type throws, and {@link ExploreGrid#hide} catches that.
 */
@SuppressWarnings({"unused", "SameReturnValue"})
public final class ExploreModel {
    private ExploreModel() {
    }

    /** The class of a section's content, the part that holds its grid's posts and its ad's place. */
    public static Class<?> contentType() {
        return null;
    }

    /** A section content's {@code medias}: the items its grid lays out, three to a row, in order. */
    public static List<?> items(Object content) {
        return null;
    }

    /** Which of the content's {@link #items} the section's ad takes the place of, or null for none. */
    public static Integer adSlot(Object content) {
        return null;
    }

    /** Moves the content's ad to another of its {@link #items}. */
    public static void setAdSlot(Object content, Integer slot) {
    }

    /** An item's {@code media}, its post, or null for an item that isn't one (an ad, an account, a topic). */
    public static Object media(Object item) {
        return null;
    }

    /** What {@link ExploreGrid} reads through. {@link #PATCHED} is the patch's bridges; tests stand in. */
    interface Reader {
        Class<?> contentType();

        List<?> items(Object content);

        Integer adSlot(Object content);

        void setAdSlot(Object content, Integer slot);

        Object media(Object item);

        /** A post's {@code media_type}: 1 for a photo, 2 for a video, 8 for a carousel. */
        Integer mediaType(Object media);

        /** A post's {@code original_width} and {@code original_height}, in pixels. */
        Integer width(Object media);

        Integer height(Object media);

        /** A post's {@code product_type}: clips for a reel, feed for a post's video, igtv for a long one. */
        String productType(Object media);

        /** A post's {@code longform_title}, which only Instagram's long videos carry. */
        String longformTitle(Object media);

        /** A video's {@code video_duration}, in seconds. */
        Double duration(Object media);

        /** Whether a post carries Instagram's AI label, read the way Hide AI-labeled reels reads it (#174). */
        boolean aiLabeled(Object media);
    }

    static final Reader PATCHED = new Reader() {
        @Override
        public Class<?> contentType() {
            return ExploreModel.contentType();
        }

        @Override
        public List<?> items(Object content) {
            return ExploreModel.items(content);
        }

        @Override
        public Integer adSlot(Object content) {
            return ExploreModel.adSlot(content);
        }

        @Override
        public void setAdSlot(Object content, Integer slot) {
            ExploreModel.setAdSlot(content, slot);
        }

        @Override
        public Object media(Object item) {
            return ExploreModel.media(item);
        }

        @Override
        public Integer mediaType(Object media) {
            return InstagramMedia.mediaType(media);
        }

        @Override
        public Integer width(Object media) {
            return InstagramMedia.originalWidth(media);
        }

        @Override
        public Integer height(Object media) {
            return InstagramMedia.originalHeight(media);
        }

        @Override
        public String productType(Object media) {
            return InstagramMedia.productType(media);
        }

        @Override
        public String longformTitle(Object media) {
            return InstagramMedia.longformTitle(media);
        }

        @Override
        public Double duration(Object media) {
            return InstagramMedia.videoDuration(media);
        }

        @Override
        public boolean aiLabeled(Object media) {
            return AiLabeledReels.labeledPost(media);
        }
    };

    static volatile Reader reader = PATCHED;
}
