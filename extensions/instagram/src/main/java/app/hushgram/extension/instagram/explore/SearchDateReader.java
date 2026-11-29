/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

/**
 * What the Hide the Explore grid patch fills in for Filter search results by date (#898): a search
 * result's posting time, read the way Instagram reads it off a post in its results.
 *
 * <p>Apart from {@link SearchDates} for the reason SearchRecommendationReader is: a stub the phone's
 * verifier refused would take the class the results builder calls down with it. Only SearchDates
 * reaches this class, inside its try.
 */
final class SearchDateReader {
    private SearchDateReader() { }

    /** Filled in by the patch: [post]'s taken_at in seconds since 1970, or null when it doesn't say. */
    static Long takenAt(Object post) {
        return null;
    }
}
