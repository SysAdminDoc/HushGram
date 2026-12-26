/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

/**
 * Stops the video page a feed carousel's page change leaves, for Tap to play's carousel hook (#229).
 *
 * <p>Instagram's own page listener does this when the page you swipe to is a photo: it asks the
 * carousel whether the page before is a video and, when it is, has the feed's video controller stop
 * the feed's video. The two stubs take those same two steps, the first through the listener's
 * carousel and the second through the controller the listener's helper holds. A stub works in its
 * own parameters, since the build compiles its {@code return} into its parameter's register and
 * leaves it no local to lend.
 *
 * <p>Apart from {@link TapToPlay} for the reason {@link ReelStateReader} is: a stub the phone's
 * verifier refused would take the class Instagram's player calls on every start down with it. Only
 * {@link TapToPlay#carouselPageWaits} reaches this class, inside its try.
 */
final class CarouselPageReader {
    private CarouselPageReader() { }

    /**
     * Stops the feed's video when the listener's page [page] is a video: {@link Boolean#TRUE} when
     * it asked for the stop, {@link Boolean#FALSE} when the page is no video, or {@link
     * TapToPlay#NOT_PATCHED} while a stub is unfilled.
     */
    static Object stopIfVideo(Object listener, int page) {
        Object video = videoPage(listener, page);
        if (!Boolean.TRUE.equals(video)) return video;
        return stopVideo(listener) == TapToPlay.NOT_PATCHED ? TapToPlay.NOT_PATCHED : Boolean.TRUE;
    }

    /** Filled in by the patch: whether page [page] of the listener's carousel is a video, as a Boolean. */
    static Object videoPage(Object listener, int page) {
        return TapToPlay.NOT_PATCHED;
    }

    /** Filled in by the patch: has the feed's video controller stop the feed's video, and returns the controller. */
    static Object stopVideo(Object listener) {
        return TapToPlay.NOT_PATCHED;
    }
}
