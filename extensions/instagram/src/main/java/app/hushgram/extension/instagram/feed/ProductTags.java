/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The shopping on posts and profiles, for the "Hide suggested posts" patch's Hide shopping switch:
 * the shopping bag on a post with products tagged in it, the product bubbles a tap on the photo
 * shows, the View shop bar under the photo and the Shop button on a profile.
 *
 * <p>Instagram gives a post one indicator in its corner, picked in a fixed order: a fundraiser, a
 * reel, the products tagged in it, the people tagged in it and so on. The patch hands
 * {@link #indicator} Instagram's answer to whether the post's products get it, right before
 * Instagram acts on that answer. While Hide shopping is on the answer comes back as no, and
 * Instagram goes on down its order, to the people tagged in the post or to no indicator at all.
 *
 * <p>The rest goes the way Instagram has it for a post or profile with nothing to sell, so nothing
 * leaves a gap: {@link #tags} takes the products out of the tags a tap shows, {@link #shopBar} answers
 * no to Instagram's check for the View shop bar, and {@link #profileButtons} takes the Shop button out
 * of a profile's buttons before Instagram lays them out.
 */
public final class ProductTags {
    /** The name Instagram 450 gives the indicator of a post's products. */
    static final String PRODUCTS = "PRODUCTS";

    /**
     * The diagnostic counter route: each post asked about as a list of one, the ones whose products
     * would get the indicator as that kind, and the ones whose indicator went.
     */
    static final String ROUTE = "Product tag indicator";

    /** The name Instagram 460 gives the View shop bar among the bars under a post. */
    static final String SHOPPING = "SHOPPING";

    /** The name Instagram 460 gives the Shop button among a profile's buttons. */
    static final String SHOP = "SHOP";

    /** The reason the counters give a tagged product taken out of a post's tags. */
    static final String PRODUCT_TAG = "product tag";

    /** The counter route of the tags a tap on a post shows: each list, and the products taken out. */
    static final String TAGS_ROUTE = "Product tags";

    /** The counter route of the View shop bar: each post asked about as a list of one. */
    static final String SHOP_BAR_ROUTE = "View shop bar";

    /** The counter route of a profile's buttons: each list of them, and the Shop buttons taken out. */
    static final String SHOP_BUTTON_ROUTE = "Profile Shop button";

    /** Whether Hide shopping takes the indicator away right now. Tests stand in. */
    static volatile BooleanSupplier hides = ProductTags::hiding;

    /** Whether a tag is a tagged product, as {@link #isProductTag} says. Tests stand in. */
    static volatile Predicate<Object> productTag = ProductTags::isProductTag;

    private ProductTags() {
    }

    static boolean hiding() {
        return Utils.settingsReady() && Settings.HIDE_FEED_SHOPPING.get();
    }

    /**
     * Injected between Instagram's check of a post's products and the branch on it, with the check's
     * answer (a boolean, passed as an int). Answers 0 for a yes while Hide shopping is on, and the
     * answer itself otherwise, or when anything goes wrong. Never throws, and never waits for the
     * settings: before they're ready the indicator stays.
     */
    public static int indicator(int products) {
        try {
            HookStatus.invoked(FamilyNames.FEED_SUGGESTIONS);
            FeedFilterCounters.sawList(ROUTE, 1);
            if (products == 0) return products;
            FeedFilterCounters.sawKind(ROUTE, PRODUCTS);
            if (!hides.getAsBoolean()) return products;
            FeedFilterCounters.removed(ROUTE, 1, PRODUCTS);
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "Product tag indicator", failure);
            return products;
        }
    }

    /**
     * Injected right before Instagram lays the tags of a post's photo out, the ones a tap shows, with
     * their list. Answers a list without the tagged products while Hide shopping is on, so a tap shows
     * the people tagged and no product bubble, and the list itself otherwise or when anything goes
     * wrong. Instagram's own list is never changed. Never throws.
     */
    public static List<?> tags(List<?> tags) {
        try {
            HookStatus.invoked(FamilyNames.FEED_SUGGESTIONS);
            if (tags == null || tags.isEmpty()) return tags;
            FeedFilterCounters.sawList(TAGS_ROUTE, tags.size());
            if (!hides.getAsBoolean()) return tags;
            Predicate<Object> product = productTag;
            List<Object> kept = new ArrayList<>(tags.size());
            for (Object tag : tags) {
                if (!product.test(tag)) kept.add(tag);
            }
            int removed = tags.size() - kept.size();
            if (removed == 0) return tags;
            FeedFilterCounters.removed(TAGS_ROUTE, removed, PRODUCT_TAG);
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "Product tags", failure);
            return tags;
        }
    }

    /**
     * Whether a tag is a tagged product. The patch writes the body, an instance check of Instagram's
     * product tag. False as built, so no tag goes.
     */
    public static boolean isProductTag(Object tag) {
        return false;
    }

    /**
     * Injected between Instagram's check of whether a post gets the View shop bar under its photo and
     * the branch on it, with the check's answer (a boolean, passed as an int). Answers 0 for a yes
     * while Hide shopping is on, which takes Instagram's path for a post with no shop, and the answer
     * itself otherwise, or when anything goes wrong. Never throws.
     */
    public static int shopBar(int shop) {
        try {
            HookStatus.invoked(FamilyNames.FEED_SUGGESTIONS);
            FeedFilterCounters.sawList(SHOP_BAR_ROUTE, 1);
            if (shop == 0) return shop;
            FeedFilterCounters.sawKind(SHOP_BAR_ROUTE, SHOPPING);
            if (!hides.getAsBoolean()) return shop;
            FeedFilterCounters.removed(SHOP_BAR_ROUTE, 1, SHOPPING);
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "View shop bar", failure);
            return shop;
        }
    }

    /**
     * Injected first thing where Instagram splits a profile's buttons into the row and the rest, with
     * the list of their kinds. Answers a list without the Shop button while Hide shopping is on, so
     * the row is laid out as for a profile with no shop, and the list itself otherwise or when
     * anything goes wrong. Instagram's own list is never changed. Never throws.
     */
    public static List<?> profileButtons(List<?> buttons) {
        try {
            HookStatus.invoked(FamilyNames.FEED_SUGGESTIONS);
            if (buttons == null || buttons.isEmpty()) return buttons;
            FeedFilterCounters.sawList(SHOP_BUTTON_ROUTE, buttons.size());
            List<Object> kept = new ArrayList<>(buttons.size());
            for (Object button : buttons) {
                if (isShop(button)) {
                    FeedFilterCounters.sawKind(SHOP_BUTTON_ROUTE, SHOP);
                } else {
                    kept.add(button);
                }
            }
            int removed = buttons.size() - kept.size();
            if (removed == 0 || !hides.getAsBoolean()) return buttons;
            FeedFilterCounters.removed(SHOP_BUTTON_ROUTE, removed, SHOP);
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "Profile Shop button", failure);
            return buttons;
        }
    }

    private static boolean isShop(Object button) {
        return button instanceof Enum && SHOP.equals(((Enum<?>) button).name());
    }
}
