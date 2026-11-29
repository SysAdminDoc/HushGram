/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.util.List;
import java.util.Map;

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

    /**
     * Filled in by the patch: the taken_at of the post an item of a keyword search's For you tab
     * holds, read the way the tab's setter reads it and dated through {@link #takenAt}, or null for
     * an item with no post (an account, a tag, a header) or a post that doesn't say.
     */
    static Long tileTakenAt(Object tile) {
        return null;
    }

    /**
     * Filled in by the patch: the tiles of a section of a keyword search's For you tab, read the way
     * the tab's section builder reads them, or null for anything else.
     */
    static List<?> sectionTiles(Object section) {
        return null;
    }

    /**
     * Filled in by the patch: where [tile] sits in [section], one of the section's own tiles, as its
     * row, its column, the rows it's tall and the columns it's wide (-1 for the whole row), read the
     * way Instagram reads them when it lays a section out.
     */
    static int[] tilePlace(Object section, Object tile) {
        return null;
    }

    /** Filled in by the patch: Instagram's place for a tile at [row] and [column] of a section. */
    static Object cell(int row, int column) {
        return null;
    }

    /**
     * Filled in by the patch: a new section made the way Instagram makes one, with [like]'s layout
     * and search context, [tiles] at their [cells] and [rows] rows tall.
     */
    static Object section(Object like, List<?> tiles, Map<?, ?> cells, int rows) {
        return null;
    }
}
