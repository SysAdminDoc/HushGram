/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * When Hide shopping takes the shopping bag off a post with products tagged in it, the products out
 * of the tags a tap shows, the View shop bar off a post and the Shop button off a profile.
 */
@RunWith(RobolectricTestRunner.class)
public class ProductTagsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private FeedFilterCounters.Snapshot counters;
    private HookStatus.Snapshot hooks;

    @Before
    public void switchOn() {
        Settings.HIDE_FEED_SHOPPING.save(true);
        counters = FeedFilterCounters.snapshotAndClear();
        hooks = HookStatus.snapshotAndClear();
    }

    @After
    public void restore() {
        ProductTags.hides = ProductTags::hiding;
        ProductTags.productTag = ProductTags::isProductTag;
        PauseForTests.resume();
        Settings.HIDE_FEED_SHOPPING.resetToDefault();
        FeedFilterCounters.restore(counters);
        HookStatus.restore(hooks);
    }

    private static String report() {
        return String.join("\n", FeedFilterCounters.report());
    }

    @Test
    public void aPostsProductsLoseTheIndicatorWhileTheSwitchIsOn() {
        assertEquals(0, ProductTags.indicator(1));
        assertEquals(ProductTags.ROUTE + ": 1 lists, 1 items, 1 removed. Last reason: PRODUCTS. Removed: PRODUCTS 1. "
                + "Kinds: PRODUCTS 1", report());
    }

    @Test
    public void aPostWithoutProductsGoesOnAsItWas() {
        assertEquals(0, ProductTags.indicator(0));
        assertEquals(ProductTags.ROUTE + ": 1 lists, 1 items, 0 removed", report());
    }

    @Test
    public void offPausedOrNotReadyTheIndicatorStays() {
        Settings.HIDE_FEED_SHOPPING.save(false);
        assertEquals("off", 1, ProductTags.indicator(1));
        Settings.HIDE_FEED_SHOPPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 1, ProductTags.indicator(1));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("settings not ready", 1, ProductTags.indicator(1)));
        assertEquals(ProductTags.ROUTE + ": 3 lists, 3 items, 0 removed. Kinds: PRODUCTS 3", report());
        assertEquals("the control: on, the same post loses it", 0, ProductTags.indicator(1));
    }

    @Test
    public void aCheckThatThrowsKeepsTheIndicatorAndSaysSo() {
        ProductTags.hides = () -> {
            throw new IllegalStateException("settings went away");
        };
        assertEquals(1, ProductTags.indicator(1));
        String hooks = String.join("\n", HookStatus.report());
        assertTrue(hooks, hooks.contains("Product tag indicator"));
        assertTrue(hooks, hooks.contains(IllegalStateException.class.getName()));
        assertEquals(ProductTags.ROUTE + ": 1 lists, 1 items, 0 removed. Kinds: PRODUCTS 1", report());
    }

    /** A tagged product as the stand-in for ProductTags.isProductTag tells it apart. */
    private static final class Product {
    }

    /** A profile's button kinds, named as Instagram 460 names them. */
    private enum Button {
        FOLLOW, MESSAGE, SHOP, CHAINING_ICON
    }

    @Test
    public void aTapShowsThePeopleTaggedWithoutTheProducts() {
        ProductTags.productTag = tag -> tag instanceof Product;
        Object person = "person";
        Object other = "other person";
        List<Object> tags = new ArrayList<>(Arrays.asList(new Product(), person, new Product(), other));
        List<Object> before = new ArrayList<>(tags);

        assertEquals(Arrays.asList(person, other), ProductTags.tags(tags));
        assertEquals("Instagram's own list stays as it was", before, tags);
        assertEquals(ProductTags.TAGS_ROUTE + ": 1 lists, 4 items, 2 removed. Last reason: " + ProductTags.PRODUCT_TAG
                + ". Removed: " + ProductTags.PRODUCT_TAG + " 2", report());
    }

    @Test
    public void tagsWithoutProductsAreHandedBackAsTheyAre() {
        ProductTags.productTag = tag -> tag instanceof Product;
        List<Object> people = Arrays.asList("person", "other person");
        assertSame(people, ProductTags.tags(people));
        List<Object> none = Collections.emptyList();
        assertSame(none, ProductTags.tags(none));
        assertNull(ProductTags.tags(null));
        assertEquals(ProductTags.TAGS_ROUTE + ": 1 lists, 2 items, 0 removed", report());
    }

    @Test
    public void offPausedOrNotReadyTheProductsStay() {
        ProductTags.productTag = tag -> tag instanceof Product;
        List<Object> tags = Arrays.asList(new Product(), "person");
        Settings.HIDE_FEED_SHOPPING.save(false);
        assertSame("off", tags, ProductTags.tags(tags));
        Settings.HIDE_FEED_SHOPPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", tags, ProductTags.tags(tags));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame("settings not ready", tags, ProductTags.tags(tags)));
        assertEquals("the control: on, the product goes", 1, ProductTags.tags(tags).size());
    }

    /** As built, before the patch writes its body, the stub calls nothing a product, so no tag goes. */
    @Test
    public void theUnpatchedStubKeepsEveryTag() {
        assertFalse(ProductTags.isProductTag(new Product()));
        List<Object> tags = Arrays.asList(new Product(), "person");
        assertSame(tags, ProductTags.tags(tags));
    }

    @Test
    public void aStandInThatThrowsKeepsTheTagsAndSaysSo() {
        ProductTags.productTag = tag -> {
            throw new IllegalStateException("the tag went away");
        };
        List<Object> tags = Arrays.asList(new Product(), "person");
        assertSame(tags, ProductTags.tags(tags));
        String hooks = String.join("\n", HookStatus.report());
        assertTrue(hooks, hooks.contains("Product tags"));
        assertTrue(hooks, hooks.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void aPostLosesItsViewShopBarWhileTheSwitchIsOn() {
        assertEquals(0, ProductTags.shopBar(1));
        assertEquals(ProductTags.SHOP_BAR_ROUTE + ": 1 lists, 1 items, 1 removed. Last reason: SHOPPING. "
                + "Removed: SHOPPING 1. Kinds: SHOPPING 1", report());
    }

    @Test
    public void aPostWithoutAShopGoesOnAsItWas() {
        assertEquals(0, ProductTags.shopBar(0));
        assertEquals(ProductTags.SHOP_BAR_ROUTE + ": 1 lists, 1 items, 0 removed", report());
    }

    @Test
    public void offPausedOrNotReadyTheViewShopBarStays() {
        Settings.HIDE_FEED_SHOPPING.save(false);
        assertEquals("off", 1, ProductTags.shopBar(1));
        Settings.HIDE_FEED_SHOPPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 1, ProductTags.shopBar(1));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("settings not ready", 1, ProductTags.shopBar(1)));
        assertEquals("the control: on, the bar goes", 0, ProductTags.shopBar(1));
    }

    @Test
    public void aProfileLosesItsShopButtonAndTheRestKeepTheirOrder() {
        List<Object> buttons = new ArrayList<>(Arrays.asList(Button.FOLLOW, Button.MESSAGE, Button.SHOP, Button.CHAINING_ICON));
        List<Object> before = new ArrayList<>(buttons);

        assertEquals(Arrays.asList(Button.FOLLOW, Button.MESSAGE, Button.CHAINING_ICON), ProductTags.profileButtons(buttons));
        assertEquals("Instagram's own list stays as it was", before, buttons);
        assertEquals(ProductTags.SHOP_BUTTON_ROUTE + ": 1 lists, 4 items, 1 removed. Last reason: SHOP. Removed: SHOP 1. "
                + "Kinds: SHOP 1", report());
    }

    @Test
    public void aProfileWithoutAShopKeepsItsButtons() {
        List<Object> buttons = Arrays.asList(Button.FOLLOW, Button.MESSAGE, "SHOP");
        assertSame("only an enum named SHOP is the Shop button", buttons, ProductTags.profileButtons(buttons));
        List<Object> none = Collections.emptyList();
        assertSame(none, ProductTags.profileButtons(none));
        assertNull(ProductTags.profileButtons(null));
        assertEquals(ProductTags.SHOP_BUTTON_ROUTE + ": 1 lists, 3 items, 0 removed", report());
    }

    @Test
    public void offPausedOrNotReadyTheShopButtonStays() {
        List<Object> buttons = Arrays.asList(Button.FOLLOW, Button.SHOP);
        Settings.HIDE_FEED_SHOPPING.save(false);
        assertSame("off", buttons, ProductTags.profileButtons(buttons));
        Settings.HIDE_FEED_SHOPPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", buttons, ProductTags.profileButtons(buttons));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame("settings not ready", buttons, ProductTags.profileButtons(buttons)));
        assertEquals("the control: on, the button goes", Arrays.asList(Button.FOLLOW), ProductTags.profileButtons(buttons));
    }
}
