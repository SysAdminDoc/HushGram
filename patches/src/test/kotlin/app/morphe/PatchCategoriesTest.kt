/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every shipped patch carries one category from the compact taxonomy Morphe Manager groups by.
 *
 * <p>Manager 1.30.0 sections the patch list by category when the reader asks it to, and a patch
 * with none lands in an ungrouped remainder at the bottom. The generated catalog is what the
 * README and the site read, so it is held here as well as the bundle: a declaration without a
 * category, a misspelt one, or a catalog generated before the declarations landed all fail.
 */
class PatchCategoriesTest {
    /**
     * One name per group, mostly the HushGram settings section the patch's switch sits in, and
     * Hushfeed's names where they fit. Ghost mode is the settings card that turns those nine
     * switches on together, Don't send feed view history (#664) among them.
     */
    private val taxonomy = setOf(
        "Ads", "Ghost mode", "Privacy", "Messages", "Feed", "Stories", "Reels", "Playback", "Interaction",
        "Comments", "Profiles", "Interface", "Downloads", "Updates", "Fixes", "Settings",
    )

    /** Interface once held 43 patches. A group past this is too long to scan on a phone. Feed, Interface and Reels are at the limit. Keep Home's top bar (#408) and Keep the Reels top bar (#411) took Feed and Reels past it, so Start feed videos with sound and Keep the reel speed moved to Playback. Explore without personalization (#311) went to Privacy beside Don't save recent searches rather than take Interface past it. Ambient light (#416) and Carousel arrows (#417) took Feed to 18, so Ask before a like and Long press to zoom moved to Interaction beside Change the like animation; their switches stay on the Feed settings page. Hide reels with few views took Reels to 17 and Home header text (#454) took Interface there, so Control taps and volume on Reels moved to Playback, where its switches sit, and Hide rows in Instagram's settings moved to Settings. Stories is at the limit too, so Speed button on stories (#469) went to Playback beside Keep the reel speed; its switch stays on the Stories settings page. Hide activity bubbles (#475) would have taken Feed to 17, so it went to Interaction, since the bubbles show a friend's like, comment or reshare; its switch sits on the Feed settings page. Phone layout on big screens (#478) went to Fixes rather than take Interface past it, since it fixes the layout Instagram picks on a foldable or tablet; its switch sits on the Layout settings page. Preview chats (#477) took Messages to the limit. Hide the reply box on stories (#486) took Stories to 17, so Start stories with sound went to Playback beside Start feed videos with sound; its switch stays on the Stories settings page. Keep playing in the background (#497) took Playback to the limit. Swipe through a chat's photos and posts (#350) would have taken Messages to 17, so it went to Interaction, since it's a gesture on what you opened; its switch sits on the Messages settings page. Double tap to skip on Reels (#554) and Hold for 2x on feed videos (#552) took Reels and Playback to 17, so Swipe left to open the profile went to Profiles, where it leads, Hide suggested accounts in Reels went there beside Hide suggested people on profiles, and Turn off HDR brightness boosts went to Fixes; their switches stay where they were. That left Reels room for Hide the 2x popup on Reels (#552). Search comments (#560) took Interaction to 17, so Skip the collections tray went to Fixes, since it keeps a tray from getting in the way of a save. Split the notes row (#558) would have taken Messages to 17, so Lock your messages went to Privacy, since it covers your chats from anyone holding the phone. Their switches stay where they were. Hide lives in Reels (#566) took Hide paid partnership Reels's place, which went to Ads, since those reels are paid for. Hide Made with Edits (#570) went to Ads too, since the label sells Meta's Edits app. Save in the post menu (#569) went to Fixes beside Skip the collections tray, since it moves Save away from stray taps. Watch again in the feed (#568) went to Fixes as well, since it keeps a replay from throwing you into Reels. Their switches sit on the Feed and Reels settings pages. Keep story buttons below the story (#598) went to Fixes since Stories is at the limit, and it fixes a layout a large font breaks. Its switch sits on the Stories settings page. Hide the Community Standards reminder and Call blocker took Messages to 18, so Call blocker went to Privacy, since it decides who can ring your phone, and the reminder went to Fixes beside the other things that get in the way. Both switches stay on the Messages page. Open reel links on that reel (#606) went to Fixes, since Reels and Playback are at the limit and it fixes Instagram playing another reel ahead of the linked one. Its switch sits on the Reels settings page. Auto scroll in Home (#660) went to Fixes, since Feed, Playback and Interaction are at the limit. Its switch sits on the Feed settings page. Control the reel above comments (#665) went to Fixes too, since Reels and Playback are at the limit and it keeps a tap on the reel from closing its comments. Its switch sits on the Reels settings page. Shorter Active now (#683) went to Fixes, since Messages is at the limit and it fixes the app keeping Active now up for six and a half minutes where the website keeps it for one. Its switch sits on the Messages settings page. Three-dot menu items (#697) went to Fixes beside Save in the post menu, since Feed is at the limit and it keeps rows like Report out of the way of a stray tap, which takes Fixes to the limit. Its row sits on the Feed settings page. Keep online history (#590) went to Downloads beside Save profile picture, which keeps the profile history, since Profiles and Messages are at the limit and it's another record kept on the phone. Its switch sits on the Profiles settings page. Keep story viewers (#710) went to Downloads beside it, since Stories is at the limit and it's a record kept on the phone too. Its switch sits on the Stories settings page. Hide New message button and suggestions (#762) went to Privacy, since Messages is at the limit and the Suggested list shows who you message most to anyone holding the phone. Its switches sit on the Messages settings page. Expand captions and Hide the line under names (#771) took Interaction to 18, and Hide Followers and Following on profiles took Interface to 17, so the six comment patches (Copy comment, Hide GIFs in comments, Hide comments, Hide the comment emoji row, Open comments without the keyboard and Search comments) got a Comments group of their own, the name of the settings page most of their switches sit on, and HushGram launch screen went to Settings beside HushGram settings, since it's HushGram's own screen. Let the screen sleep when a reel stops (#777) went to Fixes, since Reels and Playback are at the limit and it fixes the Reels viewer keeping the screen on while nothing plays, so Control the reel above comments moved from Fixes to Comments, since it works on a reel with its comments open. Both switches sit on the Reels settings page. Center names in chats (#779) took Ask before a call's place in Messages beside Glass in chats, and Ask before a call went to Interaction beside Ask before a like. Its switches stay on the Messages settings page. Chat bubbles (#747) went to Interaction beside Swipe through a chat's photos and posts, since Messages is at the limit and a bubble is another way to open a chat. Its switch sits on the Notifications settings page. Run without Play services (#767) went to Updates beside Install next to Instagram, since Fixes is at the limit and, like it, it's about getting the patched app to run on your phone at all. It has no switch. Keep the tab bar on reel links (#385) went to Interaction, since Reels, Playback and Fixes are at the limit and it changes where a reel link you tap leads. Its switch sits on the Reels settings page. Story rings on saved posts (#790) took Upload stories at full quality's place in Stories, and Upload stories at full quality went to Downloads beside Ask for VP9 instead of AV1, since both decide the quality of the video Instagram handles. Its switch stays on the Stories settings page. Copy links from chat buttons (#852) went to Downloads beside Download voice messages, since Messages is at the limit and both add a row to the menu you get when you hold a chat message. Its switch sits on the Messages settings page. Hide posts when you block someone (#861) took Feed past it, so Full resolution photos went to Downloads beside Ask for VP9 instead of AV1 and Upload stories at full quality, since all three decide the quality of the media Instagram loads. Its switches stay on the Feed settings page. Select all in Your activity (#762) went to Settings beside Hide rows in Instagram's settings, since Interface is at the limit and Your activity is a page of Instagram's own Settings and activity. Its switch sits on the Profiles settings page. Primary and General tabs (#832) would have taken Messages past it, so Keep in chat went to Downloads beside Keep online history and Keep story viewers, since all three keep something Instagram would let go. Its switch stays on the Messages settings page. GmsCore support (#748) went to Updates beside Run without Play services, since Privacy is at the limit and, like it, it's about the patched app working on a phone without Google Play services. It has no switch. iOS look for shared posts (#968) would have taken Stories to 17, so Hide the reply box on stories went to Comments beside Don't reply on comment tap, since it also takes off the Comment button and the comments floating over stories. Its switches stay on the Stories settings page. Map button on Search (#953) went to Interface beside Hide the Explore grid, so Pick the app icon went to Settings beside HushGram launch screen, since both change what shows when you start Instagram. Its row stays on the Layout settings page. Swipe through saved reels (#983) went to Interaction beside Swipe through a chat's photos and posts, so Hide captions went to Comments, since the comments sheet still shows the caption and one of its switches starts a reel's comments with it; its switches stay on the Feed and Reels settings pages. Save chat photos and videos (#1040) would have taken Downloads to 17, so Save comment photo went to Comments, where its switches sit. Swipe through liked reels (#1143) went to Interaction beside Swipe through saved reels, so Expand captions went to Comments beside Hide captions, since a caption opens at the top of the comments; its switches stay on the Feed and Reels settings pages. Line breaks in comments (#1189) is its own patch so it can be picked without Open comments without the keyboard, and every group was at the limit, so it raised the limit to 17 for Comments rather than move a patch away from where its switch sits. Post priority (#1279) took Feed to 17. Use the system photo picker went to Interface, since Privacy is at the limit and it adds an entry to the album menu of the new post gallery. Its switch sits on the Ads and privacy settings page. Voice changer in calls took Messages to 18, so Swipe through a chat's reels went to Interaction beside Swipe through a chat's photos and posts, since both are a swipe through what a chat shared. Its switches stay on the Messages settings page. */
    private val largestGroup = 17

    private fun shippedPatches() = run {
        val catalog = File("../patches-list.json").takeIf { it.isFile } ?: File("patches-list.json")
        assertTrue("could not find the patch list from ${File(".").absolutePath}", catalog.isFile)
        JsonParser.parseString(catalog.readText()).asJsonObject.getAsJsonArray("patches")
            .map { it.asJsonObject }
    }

    @Test
    fun `every shipped patch has one category from the taxonomy`() {
        val patches = shippedPatches()
        assertTrue("the catalog holds no patches", patches.size >= 6)
        val missing = patches.filter { patch ->
            val category = patch.get("category")
            category == null || category.isJsonNull || category.asString.isBlank()
        }.map { it.get("name").asString }
        assertEquals("patches shipped with no category", emptyList<String>(), missing.sorted())
        val unknown = patches.filter { it.get("category").asString !in taxonomy }
            .map { "${it.get("name").asString} (${it.get("category").asString})" }
        assertEquals("patches shipped with a category outside the taxonomy",
            emptyList<String>(), unknown.sorted())
    }

    /**
     * The catalog is generated by a task nothing runs on its own, so a declaration changed
     * after the last generation would pass the check above against stale data. The count of
     * each category across the declarations has to be the count the catalog carries.
     */
    @Test
    fun `the catalog carries the categories the declarations carry`() {
        val root = File("src/main/kotlin").takeIf { it.isDirectory } ?: File("patches/src/main/kotlin")
        assertTrue("could not find the patch sources from ${File(".").absolutePath}", root.isDirectory)
        val declared = root.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> Regex("category\\(\"([^\"]*)\"\\)").findAll(file.readText()).map { it.groupValues[1] } }
            .groupingBy { it }.eachCount()
        val shipped = shippedPatches().groupingBy { it.get("category").asString }.eachCount()
        assertEquals("regenerate the catalog: :patches:generatePatchesList", declared.toSortedMap(), shipped.toSortedMap())
    }

    @Test
    fun `the catalog order is stable and every group is used`() {
        val patches = shippedPatches()
        val names = patches.map { it.get("name").asString }
        // Natural string order, capitals first: Hide ads sorts before HushGram settings.
        assertEquals("the generator sorts by name, so a diff only ever shows real changes",
            names.sorted(), names)
        val used = patches.map { it.get("category").asString }.toSet()
        assertEquals("a taxonomy name no patch uses is a heading Manager would never show",
            emptyList<String>(), (taxonomy - used).sorted())
    }

    @Test
    fun `no group runs too long to scan`() {
        val crowded = shippedPatches().groupingBy { it.get("category").asString }.eachCount()
            .filterValues { it > largestGroup }
        assertEquals("split a group past $largestGroup patches", emptyMap<String, Int>(), crowded)
    }
}
