/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.reels

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.direct.history.MessageFields
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.media.resume.PRODUCT_TYPE
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA

/**
 * Don't open reels from chats (#810): the chat's opener asks the extension right after it looks the
 * tapped message up, and the bridges read what Instagram's own reel test there reads.
 */
class ChatReelsShutTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val configs = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;"
    private val gates = "Lfixture/Gates;"
    private val opener = "Lfixture/Opener;"
    private val store = "Lfixture/Store;"
    private val wrapper = "Lfixture/Wrapper;"
    private val message = "Lfixture/Message;"
    private val cards = "Lfixture/Cards;"
    private val card = "Lfixture/Card;"
    private val links = "Lfixture/Links;"
    private val chains = "Lfixture/Chains;"
    private val chain = "Lfixture/Chain;"
    private val values = "Lfixture/Values;"
    /** The server's name for a post's product type, which 458's media keeps a field by. */
    private val productField = "product_type"
    private val string = "Ljava/lang/String;"
    private val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
    private val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value

    @Test
    fun theHookAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(CHAT_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(MAY_OPEN.substringAfter("->"), REBUILT.substringAfter("->"), "sharedProduct(Ljava/lang/Object;)$string", "shareLink(Ljava/lang/Object;)$string",
            "openedMessage(Ljava/lang/Object;)Ljava/lang/Object;")) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    /**
     * Past an earlier product type and link parse that aren't the reel test's, the opener asks with the
     * looked-up wrapper, a no returns before anything opens and a yes lands on Instagram's own next step.
     */
    @Test
    fun theOpenerAsksRightAfterItsLookupAndTheBridgesReadItsTest() {
        val context = context()
        val found = context.findChatReelOpener(context.findChatReels(), collector())
        assertEquals("$wrapper->message:$message", "${found.message}")
        assertEquals("$message->media:$MEDIA", "${found.media}")
        assertEquals("$MEDIA->productName()$string", "${found.product}")
        assertEquals("$message->cards()Lcom/google/common/collect/ImmutableList;", "${found.cards}")
        assertEquals("$cards->first(Ljava/util/List;)$card", "${found.firstCard}")
        assertEquals("$card->link:$string", "${found.link}")

        val stock = found.opener.implementation!!.instructions.toList()
        assertEquals("the lookup's answer comes just before", Opcode.MOVE_RESULT_OBJECT, stock[found.index - 1].opcode)
        assertEquals("Instagram's next step tests the wrapper", Opcode.IF_EQZ, stock[found.index].opcode)
        assertEquals("the wrapper is what the lookup answered", (stock[found.index - 1] as OneRegisterInstruction).registerA, found.wrapper)
        context.keepChatReelsShut(found)

        val code = found.opener.implementation!!.instructions.toList()
        assertEquals("added", stock.size + 4, code.size)
        assertEquals("asked once", 1, code.count { it.text() == MAY_OPEN })
        val asks = code[found.index] as RegisterRangeInstruction
        assertEquals("the hook", MAY_OPEN, code[found.index].text())
        assertEquals("handed the wrapper", listOf(found.wrapper), listOf(asks.startRegister))
        assertEquals("one register", 1, asks.registerCount)
        assertEquals("its answer", Opcode.MOVE_RESULT, code[found.index + 1].opcode)
        assertEquals("into the scratch", found.scratch, (code[found.index + 1] as OneRegisterInstruction).registerA)
        assertTrue("the scratch isn't the wrapper", found.scratch != found.wrapper)
        assertEquals("a yes goes on", Opcode.IF_NEZ, code[found.index + 2].opcode)
        assertEquals("a no stops", Opcode.RETURN_VOID, code[found.index + 3].opcode)
        assertEquals("Instagram's next step is kept", Opcode.IF_EQZ, code[found.index + 4].opcode)
        assertEquals("on the wrapper", found.wrapper, (code[found.index + 4] as OneRegisterInstruction).registerA)
        val yes = code[found.index + 2] as BuilderOffsetInstruction
        assertEquals("a yes lands on Instagram's next step", found.index + 4, yes.target.location.index)

        val bridges = context.mutableClassDefBy(CHAT_REELS).methods.associateBy { it.name }
        val product = bridges.getValue("sharedProduct").visualCode()
        assertEquals("the product bridge's cast", wrapper, product[0].text())
        assertEquals(listOf("${found.message}", "${found.media}", "${found.product}"),
            product.mapNotNull { it.text() }.drop(1))
        assertEquals("no message, no media", 2, product.count { it.opcode == Opcode.IF_EQZ })
        val link = bridges.getValue("shareLink").visualCode()
        assertEquals("the link bridge's cast", wrapper, link[0].text())
        assertEquals(listOf("${found.message}", "${found.cards}", "${found.firstCard}", "${found.link}"),
            link.mapNotNull { it.text() }.drop(1))
        assertEquals("no message, no cards, no first card", 3, link.count { it.opcode == Opcode.IF_EQZ })
        for (bridge in listOf(product, link)) {
            val none = bridge.indexOfFirst { it.opcode == Opcode.CONST_4 }
            assertEquals("a miss answers a fresh null", Opcode.RETURN_OBJECT, bridge[none + 1].opcode)
            assertEquals("and a hit answers what it read", Opcode.RETURN_OBJECT, bridge[none - 1].opcode)
        }
        // The opener's message, noted as the one tapped, is the wrapper's message the reel test reads (#979).
        val opened = bridges.getValue("openedMessage").visualCode()
        assertEquals("the message bridge's cast", wrapper, opened[0].text())
        assertEquals("then the message", "${found.message}", opened[1].text())
        assertEquals("answered as read", Opcode.RETURN_OBJECT, opened[2].opcode)
    }

    /**
     * A first card picked through a helper answering Object and cast to the card before its link is
     * read, as on 456.1's 64-bit builds, is still the reel test, and the link bridge casts it the same way.
     */
    @Test
    fun aFirstCardPickedAsObjectIsCastInTheLinkBridge() {
        val context = context(objectFirst = true)
        val found = context.findChatReelOpener(context.findChatReels(), collector())
        assertEquals("$cards->first(Ljava/util/List;)Ljava/lang/Object;", "${found.firstCard}")
        assertEquals("$card->link:$string", "${found.link}")
        context.keepChatReelsShut(found)

        val link = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "shareLink" }.visualCode()
        assertEquals(listOf("${found.message}", "${found.cards}", "${found.firstCard}", card, "${found.link}"),
            link.mapNotNull { it.text() }.drop(1))
        val cast = link.indexOfFirst { it.opcode == Opcode.CHECK_CAST && it.text() == card }
        assertEquals("the cast follows the null check", Opcode.IF_EQZ, link[cast - 1].opcode)
        assertEquals("and comes before the link's read", Opcode.IGET_OBJECT, link[cast + 1].opcode)
    }

    /**
     * 458's media has no getters: its opener reads the product type name off the object the media
     * holds its values in, so the bridge reads it through a getter written onto the media for the field
     * the media's refresh fills from the server's "product_type".
     */
    @Test
    fun aProductTypeHeldBesideTheMediaIsReadThroughAWrittenGetter() {
        val context = context(heldProduct = true)
        val found = context.findChatReelOpener(context.findChatReels(), collector())
        val written = "$HELD_GETTER_PREFIX$productField"
        assertEquals("$message->media:$MEDIA", "${found.media}")
        assertEquals("$MEDIA->$written()$string", "${found.product}")
        context.keepChatReelsShut(found)

        val getter = context.mutableClassDefBy(MEDIA).methods.single { it.name == written }
        assertTrue("the extension can call it", AccessFlags.PUBLIC.isSet(getter.accessFlags) && !AccessFlags.STATIC.isSet(getter.accessFlags))
        assertEquals("it reads what the opener reads", listOf("$MEDIA->values:$values", "$values->product:$string"),
            getter.visualCode().mapNotNull { it.text() })
        val product = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "sharedProduct" }.visualCode()
        assertEquals(listOf("${found.message}", "${found.media}", "${found.product}"), product.mapNotNull { it.text() }.drop(1))
        assertEquals("asked of the media", Opcode.INVOKE_VIRTUAL, product.single { it.text() == "${found.product}" }.opcode)
    }

    /**
     * The opener hands its read of whether the chat's chain was rebuilt for a tap to the extension
     * before its own test, so a tap on a reel you sent that's out of the chain rebuilds it (#979).
     */
    @Test
    fun theOpenersRebuildReadAsksTheExtension() {
        val context = context()
        val found = context.findChatReelOpener(context.findChatReels(), collector())
        val flag = findChainRebuild(found)
        assertEquals("$chain->rebuilt:Z", "$flag")
        val stock = found.opener.implementation!!.instructions.toList()
        context.keepChatReelsShut(found)
        rebuildChainForSentTaps(found, flag)

        val code = found.opener.implementation!!.instructions.toList()
        assertEquals("added", stock.size + 4 + 2, code.size)
        assertEquals("asked once", 1, code.count { it.text() == REBUILT })
        val read = code.indexOfFirst { it.opcode == Opcode.IGET_BOOLEAN }
        val answer = (code[read] as TwoRegisterInstruction).registerA
        val asks = code[read + 1] as RegisterRangeInstruction
        assertEquals("right after the read", REBUILT, code[read + 1].text())
        assertEquals("handed the read", listOf(answer, 1), listOf(asks.startRegister, asks.registerCount))
        assertEquals("its answer", Opcode.MOVE_RESULT, code[read + 2].opcode)
        assertEquals("replaces the read", answer, (code[read + 2] as OneRegisterInstruction).registerA)
        assertEquals("Instagram's test follows", Opcode.IF_NEZ, code[read + 3].opcode)
        assertEquals("on the answer", answer, (code[read + 3] as OneRegisterInstruction).registerA)
        val skip = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        // Past the read, the two hook instructions, the test, the reset and the flag set.
        assertEquals("a missing chain still skips the read", read + 6, (code[skip] as BuilderOffsetInstruction).target.location.index)
    }

    /**
     * 459 reads the flag above its test of whether the chain is this screen's and tests the read on
     * both branches (LX/0IBl;->A01 on 386513489): the hook goes right before the flag's own test, and
     * the other branch, which rebuilds the chat's collector when the flag is set, keeps Instagram's read.
     */
    @Test
    fun aReadAboveTheScreensTestIsAskedAtTheFlagsTest() {
        val context = context(chainHoisted = true)
        val found = context.findChatReelOpener(context.findChatReels(), collector())
        val flag = findChainRebuild(found)
        assertEquals("$chain->rebuilt:Z", "$flag")
        val stock = found.opener.implementation!!.instructions.toList()
        context.keepChatReelsShut(found)
        rebuildChainForSentTaps(found, flag)

        val code = found.opener.implementation!!.instructions.toList()
        assertEquals("added", stock.size + 4 + 2, code.size)
        assertEquals("asked once", 1, code.count { it.text() == REBUILT })
        val read = code.indexOfFirst { it.opcode == Opcode.IGET_BOOLEAN }
        val answer = (code[read] as TwoRegisterInstruction).registerA
        assertEquals("the screen's test stays right after the read", Opcode.IF_EQZ, code[read + 1].opcode)
        assertEquals("asked after the screen's test", REBUILT, code[read + 2].text())
        assertEquals("handed the read", answer, (code[read + 2] as RegisterRangeInstruction).startRegister)
        assertEquals("its answer replaces the read", answer, (code[read + 3] as OneRegisterInstruction).registerA)
        assertEquals("Instagram's test follows", Opcode.IF_NEZ, code[read + 4].opcode)
        assertEquals("on the answer", answer, (code[read + 4] as OneRegisterInstruction).registerA)
        val other = (code[read + 1] as BuilderOffsetInstruction).target.location.index
        assertEquals("the other branch tests the read", Opcode.IF_EQZ, code[other].opcode)
        assertEquals("Instagram's own read", answer, (code[other] as OneRegisterInstruction).registerA)
        assertEquals("then rebuilds", "$chains->rebuild($chain)V", code[other + 1].text())
    }

    @Test
    fun anOpenerWithoutOneRebuildReadFails() {
        val none = "expected one read in $opener->open of whether the chat's chain was rebuilt for a tap, found"
        val cases = listOf(
            context(chainReads = 0) to "$none 0",
            context(chainReads = 2) to "$none 2",
            context(chainSetsOther = true) to "$none 0",
            context(chainJumped = true) to "something in $opener->open jumps to the test of whether the chat's chain was rebuilt",
            context(chainHoisted = true, chainJumped = true) to "something in $opener->open jumps to the test of whether the chat's chain was rebuilt",
            context(chainHoisted = true, chainBetweenReadsFlag = true) to "$none 0",
        )
        for ((context, expected) in cases) {
            PatchContexts.use(context)
            val found = context.findChatReelOpener(context.findChatReels(), collector())
            val failure = assertThrows(expected, PatchException::class.java) { findChainRebuild(found) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    @Test
    fun aBuildItCantReadFailsBeforeAnythingChanges() {
        val none = "expected one chat opener that looks a message up and tests it for a reel, found 0"
        val cases = listOf(
            context(lookup = false) to none,
            context(product = false) to none,
            context(link = false) to none,
            context(reels = false) to none,
            context(openers = 2) to "expected one chat opener that looks a message up and tests it for a reel, found 2",
            context(entered = true) to "something in $opener->open jumps to just past its message lookup",
            context(publicLink = false) to "$card->link can't be read from the extension",
            context(publicFirst = false) to "$cards->first can't be read from the extension",
            context(objectFirst = true, castFirst = false) to none,
            context(heldProduct = true, heldElsewhere = true) to
                "$opener->open reads a reel's product type from values.product, not where $MEDIA keeps its $productField",
        )
        for ((context, expected) in cases) {
            PatchContexts.use(context)
            val failure = assertThrows(expected, PatchException::class.java) { context.findChatReelOpener(context.findChatReels(), collector()) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /** Only the collector's message field is read here: the wrapper's message, like 456's 05NJ.A10. */
    private fun collector(): ReelCollector {
        val base = "Lfixture/BaseMessage;"
        val field = { name: String, type: String -> ImmutableFieldReference(base, name, type) }
        return ReelCollector(
            MutableMethod(method("Lfixture/Collector;", "collect", listOf(wrapper), "V", 1, final, "return-void")),
            ImmutableFieldReference(wrapper, "message", message),
            MessageFields(base, field("id", string), field("time", string), field("sender", string), field("sent", "Z"), field("text", string), null),
            ImmutableMethodReference(wrapper, "reel", emptyList(), "Lfixture/Reel;"),
            ImmutableFieldReference("Lfixture/Reel;", "media", MEDIA),
            ImmutableFieldReference(wrapper, "session", session),
        )
    }

    /**
     * Shaped like 456's 0aoY.A01: a static opener handed the chat and the message asks the chat reels
     * test, looks the message's wrapper up by the message's id and later tests the wrapper's message for
     * a reel, by its media's product type, or with no media by its first share card's link next to
     * "reel" and "reels". Before that test it parses a type name and a link that aren't the message's.
     */
    private fun context(
        lookup: Boolean = true,
        product: Boolean = true,
        link: Boolean = true,
        reels: Boolean = true,
        openers: Int = 1,
        entered: Boolean = false,
        publicLink: Boolean = true,
        publicFirst: Boolean = true,
        objectFirst: Boolean = false,
        castFirst: Boolean = true,
        chainReads: Int = 1,
        chainJumped: Boolean = false,
        chainSetsOther: Boolean = false,
        chainHoisted: Boolean = false,
        chainBetweenReadsFlag: Boolean = false,
        heldProduct: Boolean = false,
        heldElsewhere: Boolean = false,
    ) = PatchContexts.of(classes(lookup, product, link, reels, openers, entered, publicLink, publicFirst, objectFirst, castFirst,
        chainReads, ChainShape(chainJumped, chainSetsOther, chainHoisted, chainBetweenReadsFlag), heldProduct, heldElsewhere) +
        ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS)))

    /**
     * How the opener reads its chain's rebuilt flag ([chainRead]). [hoisted] is 459's shape, and
     * [betweenReadsFlag] has the test between the read and the flag's own test read the flag too.
     */
    private class ChainShape(val jumped: Boolean, val setsOther: Boolean, val hoisted: Boolean, val betweenReadsFlag: Boolean)

    /**
     * Shaped like 457's opener reading its chain's rebuilt flag (07Go.A0F): a static call answers the
     * chat's chain, the flag is read and tested, and a reset handed only the chain comes before the flag
     * is set on it. A jumped shape has a jump land on the flag's test, setsOther sets another flag. A
     * hoisted one is 459's (LX/0IBl;->A01 on 386513489): the read comes before a test of whether the
     * chain is this screen's, whose other branch tests the read too and rebuilds the collector.
     */
    private fun chainRead(at: Int, shape: ChainShape): String {
        val read = listOf(
            "invoke-static {p2}, $chains->of(Ljava/lang/Object;)$chain",
            "move-result-object v1",
            "const/4 v2, 0x0",
            "const/4 v3, 0x1",
        ) + (if (shape.hoisted) listOf("const/4 v0, 0x1") else emptyList()) + listOf(
            "if-eqz v1, ${if (shape.jumped) ":test$at" else ":later$at"}",
            "iget-boolean v2, v1, $chain->rebuilt:Z",
        )
        val screen = if (shape.hoisted) listOf("if-eqz ${if (shape.betweenReadsFlag) "v2" else "v0"}, :other$at") else emptyList()
        val test = listOf(
            ":test$at",
            "if-nez v2, :later$at",
            "invoke-static {v1}, $chain->reset($chain)V",
            "iput-boolean v3, v1, $chain->${if (shape.setsOther) "shown" else "rebuilt"}:Z",
        )
        val other = if (shape.hoisted) {
            listOf("goto :later$at", ":other$at", "if-eqz v2, :later$at", "invoke-static {v1}, $chains->rebuild($chain)V")
        } else {
            emptyList()
        }
        return (read + screen + test + other + ":later$at").joinToString("\n")
    }

    /**
     * [objectFirst] makes the first card's pick answer Object, as 456.1's arm64-v8a and x86_64 builds'
     * shared helper does, and [castFirst] casts its answer to the card before the link is read.
     * [chainReads] is how many times the opener reads its chain's rebuilt flag ([chainRead]).
     * [heldProduct] is 458's media, which has no getters: the opener reads the product type name off
     * the object the media holds its values in (0Jmg.A01 reads 05uN.A09's A7e on 386421780), and the
     * media's refresh copies it there from the server's tree. [heldElsewhere] has that refresh keep
     * the name in another field than the one the opener reads.
     */
    private fun classes(
        lookup: Boolean,
        product: Boolean,
        link: Boolean,
        reels: Boolean,
        openers: Int,
        entered: Boolean,
        publicLink: Boolean,
        publicFirst: Boolean,
        objectFirst: Boolean,
        castFirst: Boolean,
        chainReads: Int,
        chainShape: ChainShape,
        heldProduct: Boolean,
        heldElsewhere: Boolean,
    ): List<ClassDef> {
        val picked = if (objectFirst) "Ljava/lang/Object;" else card
        val named = if (heldProduct) {
            "iget-object v2, v2, $MEDIA->values:$values\niget-object v2, v2, $values->product:$string"
        } else {
            "invoke-virtual {v2}, $MEDIA->productName()$string\nmove-result-object v2"
        }
        val test = method(
            gates, "chain", listOf(session), "Z", 3, final,
            """
                invoke-static {v4}, Lfixture/Configs;->of(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v2
                const-wide v0, 0x${CHAT_REELS_FLAG.toString(16)}L
                check-cast v2, $configs
                invoke-interface {v2, v0, v1}, $configs->Bae(J)Z
                move-result v0
                return v0
            """.trimIndent(),
        )
        val finds = if (lookup) "invoke-virtual {p2, v1}, $store->find($string)$wrapper" else "invoke-virtual {p2, v1}, $store->find($string)$message"
        val chained = List(chainReads) { chainRead(it, chainShape) }.joinToString("\n")
        val body = """
            $chained
            const/4 v0, 0x0
            invoke-virtual {p3, v0}, $gates->chain($session)Z
            ${if (entered) "if-nez v0, :after" else "const/4 v3, 0x0"}
            iget-object v1, p1, $MESSAGE_ID->id:$string
            $finds
            move-result-object v0
            :after
            if-eqz v0, :out
            const-string v2, "clips"
            invoke-static {v2}, $PRODUCT_TYPE->A00($string)$PRODUCT_TYPE
            move-result-object v2
            const-string v2, "https://example.com"
            invoke-static {v2}, $links->parse($string)Landroid/net/Uri;
            move-result-object v2
            const-string v3, "reel"
            const-string v3, "reels"
            iget-object v1, v0, $wrapper->message:$message
            if-eqz v1, :out
            iget-object v2, v1, $message->media:$MEDIA
            if-eqz v2, :cards
            $named
            if-eqz v2, :cards
            invoke-static {v2}, $links->productType($string)${if (product) PRODUCT_TYPE else "Ljava/lang/Object;"}
            move-result-object v2
            goto :out
            :cards
            invoke-virtual {v1}, $message->cards()Lcom/google/common/collect/ImmutableList;
            move-result-object v2
            if-eqz v2, :out
            invoke-static {v2}, $cards->first(Ljava/util/List;)$picked
            move-result-object v2
            ${if (objectFirst && castFirst) "check-cast v2, $card" else ""}
            if-eqz v2, :out
            iget-object v2, v2, $card->link:$string
            if-eqz v2, :out
            invoke-static {v2}, $links->parse($string)${if (link) "Landroid/net/Uri;" else "Ljava/lang/Object;"}
            move-result-object v2
            const-string v3, "reel"
            const-string v3, "${if (reels) "reels" else "shorts"}"
            :out
            return-void
        """.trimIndent()
        val opening = List(openers) { index ->
            method(opener, if (index == 0) "open" else "open$index", listOf(THREAD_KEY, MESSAGE_ID, store, gates), "V", 4, static, body)
        }
        val messageClass = ImmutableClassDef(
            message, final, "Ljava/lang/Object;", emptyList(), null, null,
            listOf(ImmutableField(message, "media", MEDIA, final, null, null, null)),
            listOf(method(message, "cards", emptyList(), "Lcom/google/common/collect/ImmutableList;", 1, final, "const/4 v0, 0x0\nreturn-object v0")),
        )
        val linkFlags = if (publicLink) final else AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
        val firstFlags = if (publicFirst) static else AccessFlags.PRIVATE.value or AccessFlags.STATIC.value
        val refresh = method(
            MEDIA, "refresh", listOf(MEDIA, "[I"), "V", 3, static,
            """
                iget-object v2, p0, $MEDIA->values:$values
                iget-object v1, p0, $MEDIA->tree:$LIVE_TREE
                const v0, ${productField.hashCode()}
                invoke-virtual {v1, v0}, $LIVE_TREE->getOptionalStringValueByHashCode(I)$string
                move-result-object v0
                iput-object v0, v2, $values->${if (heldElsewhere) "other" else "product"}:$string
                return-void
            """.trimIndent(),
        )
        val mediaClass = if (heldProduct) {
            classDef(MEDIA, listOf(refresh), listOf(ImmutableField(MEDIA, "values", values, final, null, null, null),
                ImmutableField(MEDIA, "tree", LIVE_TREE, final, null, null, null)))
        } else {
            classDef(MEDIA, listOf(method(MEDIA, "productName", emptyList(), string, 1, final, "const/4 v0, 0x0\nreturn-object v0")))
        }
        val valuesClass = classDef(values, emptyList(), listOf(ImmutableField(values, "product", string, AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(values, "other", string, AccessFlags.PUBLIC.value, null, null, null)))
        return listOf(
            classDef(gates, listOf(test)),
            classDef(opener, opening),
            classDef(wrapper, emptyList(), listOf(ImmutableField(wrapper, "message", message, final, null, null, null))),
            messageClass,
            mediaClass,
            valuesClass,
            classDef(cards, listOf(method(cards, "first", listOf("Ljava/util/List;"), picked, 1, firstFlags, "const/4 v0, 0x0\nreturn-object v0"))),
            classDef(card, emptyList(), listOf(ImmutableField(card, "link", string, linkFlags, null, null, null))),
        )
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val words = parameters.size + parameters.count { it == "J" || it == "D" }
        val total = registers + (if (AccessFlags.STATIC.isSet(flags)) 0 else 1) + words
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, final, "Ljava/lang/Object;", emptyList(), null, null, fields, methods)
}
