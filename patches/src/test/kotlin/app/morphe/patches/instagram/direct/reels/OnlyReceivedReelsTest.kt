/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.reels

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.history.MessageFields
import app.morphe.patches.instagram.direct.history.findMessageFields
import app.morphe.patches.instagram.direct.keep.findMessageParser
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.fixtures
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.otherBuilds
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.download.mediaIdGetter
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableExceptionHandler
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA

/** The conditional branches an opener may put between its read of the chain's flag and the flag's test. */
private val CONDITIONAL_BRANCHES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

/** Only received reels (#460): the method that registers a chat's messages for the chain asks the extension first. */
class OnlyReceivedReelsTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val configs = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;"
    private val gates = "Lfixture/Gates;"
    private val opener = "Lfixture/Opener;"
    private val collector = "Lfixture/Collector;"
    private val wrapper = "Lfixture/Wrapper;"
    private val base = "Lfixture/BaseMessage;"
    private val message = "Lfixture/Message;"
    private val reel = "Lfixture/Reel;"
    private val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
    private val statics = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
    private val chain = "Lfixture/Chain;"
    private val entry = "Lfixture/Entry;"
    private val reelsList = "Lcom/google/common/collect/ImmutableList;"
    private val filterTakes = listOf(message, chain, "Ljava/lang/Integer;", "Ljava/lang/String;", "Z")
    private val filterCall = "$chain->filter(${filterTakes.joinToString("")})Z"

    /** 460's enum of whose reels to show, and its filter's order with it first (LX/03OZ;->A09 on 386614099). */
    private val whose = "Lfixture/Whose;"
    private val whoseFirst = listOf(whose, message, chain, "Ljava/lang/String;", "Z")

    /** Shaped like 457's 07Go.A07: it reads the account the chain was made for off the chain it's handed. */
    private val filterReads = """
        iget-object v0, p1, $chain->session:$session
        iget-object v0, v0, $USER_ID
        const/4 v1, 0x1
        return v1
    """.trimIndent()

    /**
     * Shaped like 457's 07Go.A0E: it reads the chain's list of entries first, an entry's message cast to
     * the collector's message class, asks the filter and hands out the reel item, and a no branches onto
     * the return of the whole list.
     */
    private val lookupCode = """
        iget-object v0, p0, $chain->entries:Ljava/util/List;
        invoke-static {v0}, $reelsList->copyOf(Ljava/util/Collection;)$reelsList
        move-result-object v1
        const/4 v2, 0x0
        invoke-interface {v0, v2}, Ljava/util/List;->get(I)Ljava/lang/Object;
        move-result-object v2
        check-cast v2, $entry
        iget-object v3, v2, $entry->message:Ljava/lang/Object;
        check-cast v3, $message
        const/4 v4, 0x0
        invoke-static {v3, p0, p1, v4, p2}, $filterCall
        move-result v4
        if-eqz v4, :all
        iget-object v2, v2, $entry->item:Ljava/lang/Object;
        check-cast v2, $reel
        invoke-static {v2}, $reelsList->of(Ljava/lang/Object;)$reelsList
        move-result-object v2
        return-object v2
        :all
        return-object v1
    """.trimIndent()

    private val fields = MessageFields(
        base,
        ImmutableFieldReference(base, "id", "Ljava/lang/String;"),
        ImmutableFieldReference(base, "time", "Ljava/lang/String;"),
        ImmutableFieldReference(base, "sender", "Ljava/lang/String;"),
        ImmutableFieldReference(base, "sent", "Z"),
        ImmutableFieldReference(base, "text", "Ljava/lang/String;"),
        null,
        ImmutableFieldReference(base, "shared", "Ljava/lang/String;"),
    )

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CHAT_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(RECEIVED, LEAVE_OUT_SENT, IN_CHAIN, CHAIN_LOOKED, VIEWER_ASKED)) assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        for (bridge in listOf(
            "chainViewerId(Ljava/lang/Object;)Ljava/lang/String;", "chainMessage(Ljava/lang/Object;)Ljava/lang/Object;", "disappearingChat(Ljava/lang/Object;)Z",
        )) {
            assertTrue("$bridge is not in the extension: $declared", bridge in declared)
        }
    }

    /** The chain's filter asks first with the message and the chain; a 0 answers no and anything else runs Instagram's filter (#979). */
    @Test
    fun theChainsFilterAsksFirstAndItsBridgeReadsTheChainsAccount() {
        val context = chainContext()
        val collector = context.findReelCollector(context.findChatReels(), fields)
        val found = context.findChainFilter(chain, collector)
        assertEquals("$chain->session:$session", "${found.session}")
        val stock = found.filter.implementation!!.instructions.toList()
        context.keepSentReelsOutOfTheChain(found)
        val code = found.filter.implementation!!.instructions.toList()
        assertEquals("added", stock.size + 5, code.size)
        assertEquals("the hook goes first", IN_CHAIN, code[0].text())
        val registers = found.filter.implementation!!.registerCount
        val asks = code[0] as FiveRegisterInstruction
        assertEquals("handed the message and the chain", listOf(2, registers - 5, registers - 4), listOf(asks.registerCount, asks.registerC, asks.registerD))
        assertEquals("its answer", listOf(Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN), code.subList(1, 5).map { it.opcode })
        assertEquals("into the local", listOf(0, 0, 0, 0), code.subList(1, 5).map { (it as OneRegisterInstruction).registerA })
        assertEquals("a yes goes on to Instagram's filter", 5, (code[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("a no answers false", 0, (code[3] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("Instagram's filter is kept", stock.map { it.opcode to it.text() }, code.drop(5).map { it.opcode to it.text() })

        val viewer = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "chainViewerId" }.visualCode()
        assertEquals("the chain's cast", chain, viewer[0].text())
        assertEquals("the account read", "${found.session}", viewer[1].text())
        assertEquals("no account", listOf(Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN_OBJECT), viewer.subList(2, 5).map { it.opcode })
        assertEquals("the account's id", USER_ID, viewer[5].text())
        assertEquals("the id's answer", Opcode.RETURN_OBJECT, viewer[6].opcode)
    }

    /** 460 hands the filter whose reels to show first, as an enum of its own, and the hook still gets the message and the chain. */
    @Test
    fun aFilterHandedWhoseReelsFirstHandsOnTheMessageAndTheChain() {
        val reads = filterReads.swap("iget-object v0, p1,", "iget-object v0, p2,")
        val asks = lookupCode.swap("invoke-static {v3, p0, p1, v4, p2}, $filterCall", "invoke-static {p1, v3, p0, v4, p2}, $chain->filter(${whoseFirst.joinToString("")})Z")
        fun chained(superclass: String) =
            chainContext(filterBody = reads, takes = whoseFirst, lookupBody = asks, extra = listOf(classDef(whose, emptyList(), superclass)))
        val context = chained("Ljava/lang/Enum;")
        val collector = context.findReelCollector(context.findChatReels(), fields)
        val found = context.findChainFilter(chain, collector)
        assertEquals("the message's place and whose reels", 1 to whose, found.message to found.whose)
        assertEquals("$chain->session:$session", "${found.session}")
        val lookup = context.findChainLookup(found, collector)
        assertEquals("$chain->entries:Ljava/util/List;", "${lookup.entries}")
        context.keepSentReelsOutOfTheChain(found)
        val code = found.filter.implementation!!.instructions.toList()
        val registers = found.filter.implementation!!.registerCount
        val hook = code[0] as FiveRegisterInstruction
        assertEquals("the hook goes first", IN_CHAIN, code[0].text())
        assertEquals("handed the message and the chain", listOf(2, registers - 4, registers - 3), listOf(hook.registerCount, hook.registerC, hook.registerD))

        // Any other class in that place isn't whose reels to show.
        val other = chained("Ljava/lang/Object;")
        val theirs = other.findReelCollector(other.findChatReels(), fields)
        val failure = assertThrows(PatchException::class.java) { other.findChainFilter(chain, theirs) }
        assertTrue("${failure.message}", failure.message!!.contains("expected one filter of $chain's messages reading the account's id, found 0"))
    }

    /** The chain's lookup hands each answer and its list of the chat's messages to the extension right before it returns (#979). */
    @Test
    fun theChainsLookupIsReadBeforeEachReturnAndItsBridgeReadsAnEntrysMessage() {
        val context = chainContext()
        val collector = context.findReelCollector(context.findChatReels(), fields)
        val found = context.findChainLookup(context.findChainFilter(chain, collector), collector)
        assertEquals("$chain->entries:Ljava/util/List;", "${found.entries}")
        assertEquals("$entry->message:Ljava/lang/Object;", "${found.message}")
        assertEquals("the list's register", 0, found.list)
        val stock = found.lookup.implementation!!.instructions.toList()
        assertEquals("the no's branch", 18, (stock[12] as BuilderOffsetInstruction).target.location.index)
        context.readChainLookups(found)
        val code = found.lookup.implementation!!.instructions.toList()
        assertEquals("added", stock.size + 2, code.size)
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("the returns", listOf(18, 20), returns)
        for (at in returns) {
            assertEquals("$at: read right before", CHAIN_LOOKED, code[at - 1].text())
            val hands = code[at - 1] as FiveRegisterInstruction
            assertEquals("$at: the answer and the list", listOf(2, (code[at] as OneRegisterInstruction).registerA, found.list),
                listOf(hands.registerCount, hands.registerC, hands.registerD))
        }
        assertEquals("a no lands on the read before its return", 19, (code[12] as BuilderOffsetInstruction).target.location.index)
        assertEquals("Instagram's lookup is kept", stock.map { it.opcode to it.text() }, code.filter { it.text() != CHAIN_LOOKED }.map { it.opcode to it.text() })

        val bridge = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "chainMessage" }.visualCode()
        assertEquals("the entry's cast and its message", listOf(entry, "${found.message}"), bridge.take(2).map { it.text() })
        assertEquals("the message's answer", Opcode.RETURN_OBJECT, bridge[2].opcode)
    }

    /** 458's lookup loads a constant ahead of its read of the chain's list (05WN.A0J on 386421780), and is read the same. */
    @Test
    fun aLookupLoadingAConstantAheadOfItsListIsReadToo() {
        val context = chainContext(lookupBody = "const/4 v4, 0x1\n$lookupCode")
        val collector = context.findReelCollector(context.findChatReels(), fields)
        val found = context.findChainLookup(context.findChainFilter(chain, collector), collector)
        assertEquals("$chain->entries:Ljava/util/List;", "${found.entries}")
        assertEquals("the list's register", 0, found.list)
        context.readChainLookups(found)
        val code = found.lookup.implementation!!.instructions.toList()
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("the returns", listOf(19, 21), returns)
        for (at in returns) {
            assertEquals("$at: read right before", CHAIN_LOOKED, code[at - 1].text())
            val hands = code[at - 1] as FiveRegisterInstruction
            assertEquals("$at: the answer and the list", listOf((code[at] as OneRegisterInstruction).registerA, found.list), listOf(hands.registerC, hands.registerD))
        }
    }

    @Test
    fun aChainItCantReadFailsBeforeAnythingChanges() {
        val filterWhere = "$chain->filter"
        val onParameters = "iget-object p2, p1, $chain->session:$session\niget-object p2, p2, $USER_ID\nconst/4 p4, 0x1\nreturn p4"
        val sessionRead = "iget-object v0, p1, $chain->session:$session"
        val filterCases = listOf(
            chainContext(filterBody = filterReads.swap("iget-object v0, v0, $USER_ID", "nop")) to
                "expected one filter of $chain's messages reading the account's id, found 0",
            chainContext(filters = 2) to "expected one filter of $chain's messages reading the account's id, found 2",
            chainContext(filterLocals = 0, filterBody = onParameters) to "$filterWhere has no local for the hook",
            chainContext(filterBody = ":top\n" + filterReads.swap("iget-object v0, v0, $USER_ID", "if-eqz v0, :top\niget-object v0, v0, $USER_ID")) to
                "a jump or exception handler enters $filterWhere at its first instruction",
            chainContext(filterLocals = 15, filterBody = filterReads.swap(sessionRead, "move-object/from16 v0, p1\niget-object v0, v0, $chain->session:$session")) to
                "$filterWhere's message and chain sit past v15",
            chainContext(filterBody = filterReads.swap(sessionRead, "sget-object v0, Lfixture/Accounts;->session:$session")) to
                "$filterWhere reads 0 accounts of the chain it's handed, not one",
            chainContext(filterBody = filterReads.swap(sessionRead, "iget-object v1, p1, $chain->session1:$session\n$sessionRead")) to
                "$filterWhere reads 2 accounts of the chain it's handed, not one",
        )
        for ((context, expected) in filterCases) {
            PatchContexts.use(context)
            val collector = context.findReelCollector(context.findChatReels(), fields)
            val failure = assertThrows(expected, PatchException::class.java) { context.findChainFilter(chain, collector) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }

        val lookupWhere = "$chain->reels"
        val pastV15 = """
            iget-object v0, p0, $chain->entries:Ljava/util/List;
            const/4 v2, 0x0
            invoke-interface {v0, v2}, Ljava/util/List;->get(I)Ljava/lang/Object;
            move-result-object v2
            check-cast v2, $entry
            iget-object v3, v2, $entry->message:Ljava/lang/Object;
            check-cast v3, $message
            const/4 v4, 0x0
            move-object/from16 v5, p1
            move/from16 v6, p2
            invoke-static {v3, p0, v5, v4, v6}, $filterCall
            iget-object v2, v2, $entry->item:Ljava/lang/Object;
            check-cast v2, $reel
            invoke-static {v2}, $reelsList->of(Ljava/lang/Object;)$reelsList
            move-result-object p1
            return-object p1
        """.trimIndent()
        val lookupCases = listOf(
            chainContext(lookups = 0) to "expected one lookup of $chain's reels asking its filter, found 0",
            chainContext(lookups = 2) to "expected one lookup of $chain's reels asking its filter, found 2",
            chainContext(lookupBody = "invoke-static {}, Lfixture/Other;->touch()V\n$lookupCode") to "$lookupWhere doesn't read the chain's list of messages first",
            chainContext(lookupBody = "const/4 v0, 0x0\n$lookupCode") to "$lookupWhere writes over its read of the chain's list",
            chainContext(lookupBody = lookupCode.swap("iget-object v0, p0,", "iget-object v0, v1,")) to
                "$lookupWhere doesn't read the chain's list of messages first",
            chainContext(lookupBody = lookupCode.swap("move-result-object v2\nreturn-object v2", "move-result-object v2\nconst/4 v0, 0x0\nreturn-object v2")) to
                "$lookupWhere writes over its read of the chain's list",
            chainContext(lookupBody = lookupCode.swap("check-cast v3, $message", "check-cast v3, Lfixture/Other;")) to
                "$lookupWhere reads no entry's message as a $message",
            chainContext(lookupBody = lookupCode.swap("check-cast v2, $reel", "check-cast v2, Lfixture/Other;")) to
                "$lookupWhere doesn't hand out $reel, the reel items a chat's messages hold",
            chainContext(lookupBody = lookupCode.swap("return-object v2", "throw v2").swap("return-object v1", "throw v1")) to
                "$lookupWhere never returns its reels",
            chainContext(lookupLocals = 15, lookupBody = pastV15) to "$lookupWhere returns its reels from past v15",
            chainContext(tried = 17 to 18) to "a try block covers a return of $lookupWhere",
        )
        for ((context, expected) in lookupCases) {
            PatchContexts.use(context)
            val collector = context.findReelCollector(context.findChatReels(), fields)
            val filter = context.findChainFilter(chain, collector)
            val failure = assertThrows(expected, PatchException::class.java) { context.findChainLookup(filter, collector) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    /**
     * The Reels viewer's asks for the chat's chain each tell the extension what they were handed right
     * before they return, by the thread's id through the chain's own ask and by the chat's place, and
     * the sync's other list, which asks no chain, is left alone (#979).
     */
    @Test
    fun theViewersAsksForTheChainTellTheExtensionBeforeEachReturn() {
        val context = chainContext(chainMethods = listOf(reelsFor()), extra = askClasses())
        val collector = context.findReelCollector(context.findChatReels(), fields)
        val lookup = context.findChainLookup(context.findChainFilter(chain, collector), collector)
        val asks = context.findViewerChainAsks(lookup)
        assertEquals("by the thread's id, then by the chat's place", listOf("byThread", "byPlace"), asks.map { it.name })
        val stock = asks.map { it.implementation!!.instructions.toList() }
        assertEquals("a yes lands on the last return", 7, (stock[1][3] as BuilderOffsetInstruction).target.location.index)
        tellViewerChainAsks(asks)
        for ((ask, before) in asks.zip(stock)) {
            val code = ask.implementation!!.instructions.toList()
            val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
            assertEquals("${ask.name}: added", before.size + returns.size, code.size)
            for (at in returns) {
                assertEquals("${ask.name} $at: told right before", VIEWER_ASKED, code[at - 1].text())
                val tells = code[at - 1] as FiveRegisterInstruction
                assertEquals("${ask.name} $at: the answer", listOf(1, (code[at] as OneRegisterInstruction).registerA), listOf(tells.registerCount, tells.registerC))
            }
            assertEquals("${ask.name}: Instagram's ask is kept", before.map { it.opcode to it.text() },
                code.filter { it.text() != VIEWER_ASKED }.map { it.opcode to it.text() })
        }
        val place = asks[1].implementation!!.instructions.toList()
        assertEquals("the returns", listOf(7, 9), place.indices.filter { place[it].opcode == Opcode.RETURN_OBJECT })
        assertEquals("a yes lands on the tell before its return", 8, (place[3] as BuilderOffsetInstruction).target.location.index)
        val told = listOf(asker, syncer, chain).flatMap { context.mutableClassDefBy(it).methods }.filter { m -> m.visualCode().any { it.text() == VIEWER_ASKED } }
        assertEquals("only the asks tell", listOf("byPlace", "byThread"), told.map { it.name }.sorted())
    }

    @Test
    fun viewerAsksItCantReadFailBeforeAnythingChanges() {
        val where = "$asker->byPlace"
        val pastV15 = """
            sget-object v0, $chain->shared:$chain
            const/4 v1, 0x0
            const/4 v2, 0x0
            invoke-virtual {v0, v1, v2}, $chain->reels(Ljava/lang/Integer;Z)$reelsList
            move-result-object v0
            move-object/from16 v16, v0
            return-object v16
        """.trimIndent()
        val noAsks = syncCode.swap("invoke-virtual {v1, v2, v2, v3}, $byThread", "nop").swap("invoke-virtual {v1, v2, v2, v3}, $byPlace", "nop")
        val cases = listOf(
            askClasses(syncs = 0, traced = false) to "found no Reels viewer sync loading \"$VIEWER_SYNC\"",
            askClasses(syncs = 0) to "no method loading \"$VIEWER_SYNC\" calls a method asking $chain->reels for the chat's chain",
            askClasses(syncs = 2) to "expected one Reels viewer sync loading \"$VIEWER_SYNC\" that asks for the chat's chain, found 2",
            askClasses(syncBody = noAsks) to "no method loading \"$VIEWER_SYNC\" calls a method asking $chain->reels for the chat's chain",
            askClasses(placeBody = placeAsk.swap("return-object v1", "throw v1").swap("return-object v0", "throw v0")) to
                "$where never returns the chain's reels",
            askClasses(placeLocals = 17, placeBody = pastV15) to "$where returns the chain's reels from past v15",
            askClasses(tried = 7 to 6) to "a try block covers a return of $where",
        )
        for ((extra, expected) in cases) {
            val context = chainContext(chainMethods = listOf(reelsFor()), extra = extra)
            val collector = context.findReelCollector(context.findChatReels(), fields)
            val lookup = context.findChainLookup(context.findChainFilter(chain, collector), collector)
            val failure = assertThrows(expected, PatchException::class.java) { context.findViewerChainAsks(lookup) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertTrue("$expected: ${failure.message}", failure.message!!.startsWith("Swipe through a chat's reels: "))
        }
    }

    private val asker = "Lfixture/Asker;"
    private val syncer = "Lfixture/Sync;"
    private val byPlace = "$asker->byPlace(${session}Ljava/lang/Integer;Z)$reelsList"
    private val byThread = "$asker->byThread(${session}Ljava/lang/String;Z)$reelsList"

    /** Shaped like 457's 0BhP.A00: it asks the chain's lookup for the chat's reels, and a yes branches onto its last return. */
    private val placeAsk = """
        sget-object v0, $chain->shared:$chain
        invoke-virtual {v0, p2, p3}, $chain->reels(Ljava/lang/Integer;Z)$reelsList
        move-result-object v0
        if-nez v0, :done
        invoke-static {}, $reelsList->of()$reelsList
        move-result-object v1
        return-object v1
        :done
        return-object v0
    """.trimIndent()

    /** Shaped like 457's 0BhP.A01: it asks by the chat's thread id, through the chain's own method asking the lookup (07Go.A0F). */
    private val threadAsk = """
        sget-object v0, $chain->shared:$chain
        invoke-virtual {v0, p2, p3}, $chain->reelsFor(Ljava/lang/String;Z)Ljava/lang/Object;
        move-result-object v0
        check-cast v0, $reelsList
        return-object v0
    """.trimIndent()

    /** Shaped like 457's 0AY1.A1O: it names itself, asks by the thread's id and by the chat's place, and takes the tapped reel's own list. */
    private val syncCode = """
        const-string v0, "$VIEWER_SYNC"
        sget-object v1, $asker->shared:$asker
        const/4 v2, 0x0
        const/4 v3, 0x0
        invoke-virtual {v1, v2, v2, v3}, $byThread
        invoke-virtual {v1, v2, v2, v3}, $byPlace
        invoke-direct {p0}, $syncer->head()$reelsList
        return-void
    """.trimIndent()

    /** The chain's ask by a thread id (457's 07Go.A0F), which asks its lookup. */
    private fun reelsFor(): Method = method(
        chain, "reelsFor", listOf("Ljava/lang/String;", "Z"), "Ljava/lang/Object;", 1, final,
        "const/4 v0, 0x0\ninvoke-virtual {p0, v0, p2}, $chain->reels(Ljava/lang/Integer;Z)$reelsList\nmove-result-object v0\nreturn-object v0",
    )

    /**
     * The viewer's asks ([placeAsk] with [placeLocals] locals, its instruction [tried] covered by a try
     * block whose handler is [tried]'s second, and [threadAsk]) and [syncs] syncs running [syncBody].
     * [traced] adds a method shaped like 457's 0AY1.A1e, which loads the sync's name around its call of
     * the sync and asks nothing itself.
     */
    private fun askClasses(
        syncs: Int = 1,
        syncBody: String = syncCode,
        placeLocals: Int = 2,
        placeBody: String = placeAsk,
        tried: Pair<Int, Int>? = null,
        traced: Boolean = true,
    ): List<ClassDef> {
        val place = method(asker, "byPlace", listOf(session, "Ljava/lang/Integer;", "Z"), reelsList, placeLocals, final, placeBody)
        val thread = method(asker, "byThread", listOf(session, "Ljava/lang/String;", "Z"), reelsList, 1, final, threadAsk)
        val syncing = List(syncs) { method(syncer, if (it == 0) "sync" else "sync$it", emptyList(), "V", 4, final, syncBody) }
        val tracing = if (traced) {
            listOf(method(syncer, "traced", emptyList(), "V", 1, final, "const-string v0, \"$VIEWER_SYNC\"\ninvoke-virtual {p0}, $syncer->sync()V\nreturn-void"))
        } else {
            emptyList()
        }
        val head = method(syncer, "head", emptyList(), reelsList, 1, AccessFlags.PRIVATE.value, "const/4 v0, 0x0\nreturn-object v0")
        return listOf(classDef(asker, listOf(if (tried == null) place else withTry(place, tried), thread)), classDef(syncer, syncing + tracing + head))
    }

    /** This text with [find], which it holds exactly once, replaced by [put]. */
    private fun String.swap(find: String, put: String): String {
        assertEquals("\"$find\" in the fixture", 1, split(find).size - 1)
        return replace(find, put)
    }

    /**
     * The collector's classes and a chain shaped like 457's 07Go: its static filter of a chat's messages
     * ([filterReads], handed [takes]) and its lookup of its reels ([lookupCode]), the lookup's instruction [tried] covered
     * by a try block whose handler is its instruction [tried]'s second. The chain also holds
     * [chainMethods], and the [extra] classes come along.
     */
    private fun chainContext(
        filters: Int = 1,
        filterLocals: Int = 2,
        filterBody: String = filterReads,
        takes: List<String> = filterTakes,
        lookups: Int = 1,
        lookupLocals: Int = 5,
        lookupBody: String = lookupCode,
        tried: Pair<Int, Int>? = null,
        chainMethods: List<Method> = emptyList(),
        extra: List<ClassDef> = emptyList(),
    ): BytecodePatchContext {
        val filtering = List(filters) { method(chain, if (it == 0) "filter" else "filter$it", takes, "Z", filterLocals, statics, filterBody) }
        val place = takes.single { it == whose || it == "Ljava/lang/Integer;" }
        val looking = List(lookups) { lookupMethod(if (it == 0) "reels" else "reels$it", lookupLocals, lookupBody, tried, place) }
        return PatchContexts.of(
            classes(1, 3, false, 1, 1, 1, true, 1, true, true) + classDef(chain, filtering + looking + chainMethods) + extra +
                ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS)),
        )
    }

    private fun lookupMethod(name: String, locals: Int, body: String, tried: Pair<Int, Int>?, place: String): Method {
        val takes = listOf(place, "Z")
        val built = method(chain, name, takes, reelsList, locals, final, body)
        return if (tried == null) built else withTry(built, tried)
    }

    /** [built] with its instruction [tried] covered by a try block whose handler is its instruction [tried]'s second. */
    private fun withTry(built: Method, tried: Pair<Int, Int>): Method {
        val code = built.implementation!!.instructions.toList()
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val (covered, handler) = tried
        val block = ImmutableTryBlock(addresses[covered], code[covered].codeUnits, listOf(ImmutableExceptionHandler(null, addresses[handler])))
        return ImmutableMethod(
            built.definingClass, built.name, built.parameters, built.returnType, built.accessFlags, null, null,
            ImmutableMethodImplementation(built.implementation!!.registerCount, code, listOf(block), null),
        )
    }

    /** The collector asks first with the wrapper's message and returns on a no; a yes lands on Instagram's first instruction. */
    @Test
    fun theCollectorAsksFirstAndTheBridgesAreWritten() {
        val context = context()
        val found = context.findReelCollector(context.findChatReels(), fields)
        assertEquals("$wrapper->reel()$reel", "${found.reel}")
        assertEquals("$reel->media:$MEDIA", "${found.media}")
        assertEquals("$wrapper->session:$session", "${found.session}")
        val before = found.collect.implementation!!.instructions.count()
        context.skipSentReels(found)
        assertHooked("stand-in", found.collect, before)

        val bridges = context.mutableClassDefBy(CHAT_REELS).methods.associateBy { it.name }
        assertTrue(bridges.getValue("sentByViewer").visualCode().any { it.opcode == Opcode.IGET_BOOLEAN })
        assertTrue(bridges.getValue("itemId").visualCode().any { it.opcode == Opcode.IGET_OBJECT })
        assertEquals(1, bridges.getValue("itemId").visualCode().count { it.opcode == Opcode.CHECK_CAST })
        assertEquals("$base->sender:Ljava/lang/String;", bridges.getValue("senderId").visualCode()[1].text())
        assertBridges("stand-in", context.mutableClassDefBy(CHAT_REELS).methods, found, "${context.mediaIdGetter()}")
    }

    @Test
    fun aBuildItCantReadFailsBeforeAnythingChanges() {
        val where = "$collector->collect"
        val cases = listOf(
            context(collectors = 0) to "expected one method registering a chat's messages for the chain, found 0",
            context(collectors = 2) to "expected one method registering a chat's messages for the chain, found 2",
            context(locals = 2) to "$where has fewer than three locals for the hook",
            context(entered = true) to "a jump or exception handler enters $where at its first instruction",
            context(held = 0) to "$wrapper holds 0 $base messages, not one",
            context(held = 2) to "$wrapper holds 2 $base messages, not one",
            context(reels = 0) to "$where asks $wrapper for 0 reel items holding a $MEDIA, not one",
            context(reels = 2) to "$where asks $wrapper for 2 reel items holding a $MEDIA, not one",
            context(media = 0) to "$where asks $wrapper for 0 reel items holding a $MEDIA, not one",
            context(media = 2) to "$where asks $wrapper for 0 reel items holding a $MEDIA, not one",
            context(mediaId = false) to "$MEDIA has no id getter for the extension to key a sent reel by",
            context(sessions = 0) to "$wrapper holds 0 accounts, not one",
            context(sessions = 2) to "$wrapper holds 2 accounts, not one",
            context(publicSession = false) to "$wrapper's account session isn't public",
            context(userId = false) to "$session has no userId",
        )
        for ((context, expected) in cases) {
            PatchContexts.use(context)
            val failure = assertThrows(expected, PatchException::class.java) { context.findReelCollector(context.findChatReels(), fields) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    /** A build whose messages keep no shared media id leaves that bridge the extension's stub, answering null (#738). */
    @Test
    fun noSharedMediaLeavesItsBridgeAStub() {
        val context = context()
        val bare = MessageFields(fields.owner, fields.id, fields.time, fields.sender, fields.sent, fields.text, null)
        val found = context.findReelCollector(context.findChatReels(), bare)
        context.skipSentReels(found)
        val code = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "sharedMediaId" }.visualCode()
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), code.map { it.opcode })
    }

    /** The adapter's add has to take the reel items the wrappers answer, or nothing changes. */
    @Test
    fun theAddHasToTakeTheReelItems() {
        val context = context()
        val found = context.findReelCollector(context.findChatReels(), fields)
        fun add(casts: String) = Placeholders(
            MutableMethod(method("Lfixture/Adapter;", "add", listOf("Ljava/util/List;", "Z"), "V", 1, final, "const/4 v0, 0x0\ncheck-cast v0, $casts\nreturn-void")),
            MutableMethod(method("Lfixture/Adapter;", "shimmer", listOf("Ljava/lang/Integer;"), "V", 1, final, "return-void")),
            "Lfixture/Adapter;->config:Lfixture/Config;",
            MutableMethod(method("Lfixture/Adapter;", "update", listOf("Ljava/util/List;", "Z"), "V", 2, final, "return-void")),
            MutableMethod(method("Lfixture/Adapter;", "insert", listOf("Ljava/util/List;", "I"), "V", 2, final, "return-void")),
        )
        checkAddTakesReels(add(reel), found)
        val expected = "Lfixture/Adapter;->add doesn't take $reel, the reel items a chat's messages hold"
        val failure = assertThrows(PatchException::class.java) { checkAddTakesReels(add("Lfixture/Other;"), found) }
        assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
    }

    private fun assertHooked(what: String, method: Method, before: Int) {
        val code = method.implementation!!.instructions.toList()
        assertEquals("$what: added", before + 7, code.size)
        assertEquals("$what: hooks", 1, code.count { it.text() == RECEIVED })
        assertEquals("$what: the wrapper copied", Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
        assertEquals("$what: the message read", Opcode.IGET_OBJECT, code[1].opcode)
        assertEquals("$what: the collector copied", Opcode.MOVE_OBJECT_FROM16, code[2].opcode)
        assertEquals("$what: the hook", RECEIVED, code[3].text())
        val wrapperCopy = (code[0] as TwoRegisterInstruction).registerA
        val messageRead = (code[1] as TwoRegisterInstruction)
        val thisCopy = code[2] as TwoRegisterInstruction
        assertEquals("$what: the message read from the wrapper", wrapperCopy, messageRead.registerB)
        val registers = method.implementation!!.registerCount
        assertEquals("$what: the wrapper is p1", registers - 1, (code[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: the collector is p0, this", registers - 2, thisCopy.registerB)
        val asks = code[3] as FiveRegisterInstruction
        assertEquals("$what: handed the message, the wrapper and the collector", listOf(messageRead.registerA, wrapperCopy, thisCopy.registerA),
            listOf(asks.registerC, asks.registerD, asks.registerE))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[4].opcode)
        assertEquals("$what: the test", Opcode.IF_NEZ, code[5].opcode)
        assertEquals("$what: the drop", Opcode.RETURN_VOID, code[6].opcode)
    }

    /** The reel bridge asks the wrapper for its reel item; the media id bridge reads the item's Media and a null one answers null. */
    private fun assertBridges(what: String, methods: Iterable<Method>, found: ReelCollector, idGetter: String) {
        val bridges = methods.associateBy { it.name }
        val reelCode = bridges.getValue("reel").visualCode()
        assertEquals("$what: the reel bridge's cast", found.reel.definingClass, reelCode[0].text())
        assertEquals("$what: the reel bridge's ask", "${found.reel}", reelCode[1].text())
        assertEquals("$what: the reel bridge's answer", Opcode.RETURN_OBJECT, reelCode[3].opcode)
        val idCode = bridges.getValue("mediaId").visualCode()
        assertEquals("$what: the media id bridge's cast", found.media.definingClass, idCode[0].text())
        assertEquals("$what: the media read", "${found.media}", idCode[1].text())
        assertEquals("$what: no media", listOf(Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN_OBJECT), idCode.subList(2, 5).map { it.opcode })
        assertEquals("$what: the id", idGetter, idCode[5].text())
        assertEquals("$what: the id's answer", Opcode.RETURN_OBJECT, idCode[7].opcode)

        // A message you sent names the account the wrapper was made for as its sender (#738).
        val senderCode = bridges.getValue("senderId").visualCode()
        assertEquals("$what: the sender bridge's cast", found.fields.owner, senderCode[0].text())
        assertEquals("$what: the sender read", "${found.fields.sender}", senderCode[1].text())
        assertEquals("$what: the sender's answer", Opcode.RETURN_OBJECT, senderCode[2].opcode)
        val viewerCode = bridges.getValue("viewerId").visualCode()
        assertEquals("$what: the viewer bridge's cast", found.session.definingClass, viewerCode[0].text())
        assertEquals("$what: the account read", "${found.session}", viewerCode[1].text())
        assertEquals("$what: no account", listOf(Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN_OBJECT), viewerCode.subList(2, 5).map { it.opcode })
        assertEquals("$what: the account's id", USER_ID, viewerCode[5].text())
        assertEquals("$what: the id's answer", Opcode.RETURN_OBJECT, viewerCode[6].opcode)

        // The id of the media a message shares is what a reel you sent is remembered by on 457 (#738).
        val shared = found.fields.shared ?: throw AssertionError("$what: the message keeps no shared media id")
        val sharedCode = bridges.getValue("sharedMediaId").visualCode()
        assertEquals("$what: the shared media bridge's cast", found.fields.owner, sharedCode[0].text())
        assertEquals("$what: the shared media read", "$shared", sharedCode[1].text())
        assertEquals("$what: the shared media's answer", Opcode.RETURN_OBJECT, sharedCode[2].opcode)
    }

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /**
     * Shaped like 453's 02YM: its constructor, handed the session, asks the chat reels test and keeps the
     * answer in a flag, and its one method handed the message wrapper reads that flag, then asks the
     * wrapper for its reel item, which holds a Media. The wrapper holds the message, a subclass of the
     * message class the parser fills, and the account it was made for, like 456's 05NJ.
     */
    private fun context(
        collectors: Int = 1,
        locals: Int = 3,
        entered: Boolean = false,
        held: Int = 1,
        reels: Int = 1,
        media: Int = 1,
        mediaId: Boolean = true,
        sessions: Int = 1,
        publicSession: Boolean = true,
        userId: Boolean = true,
    ) = PatchContexts.of(
        classes(collectors, locals, entered, held, reels, media, mediaId, sessions, publicSession, userId) +
            ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS)),
    )

    private fun classes(
        collectors: Int,
        locals: Int,
        entered: Boolean,
        held: Int,
        reels: Int,
        media: Int,
        mediaId: Boolean,
        sessions: Int,
        publicSession: Boolean,
        userId: Boolean,
    ): List<ClassDef> {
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
        val open = method(
            opener, "open", listOf(THREAD_KEY, MESSAGE_ID, gates), "V", 1, final,
            "const/4 v0, 0x0\ninvoke-virtual {p3, v0}, $gates->chain($session)Z\nreturn-void",
        )
        val owners = List(collectors) { if (it == 0) collector else "Lfixture/Collector$it;" }
        val collecting = owners.map { owner ->
            val ctor = method(
                owner, "<init>", listOf(session, gates), "V", 1, AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                "invoke-virtual {p2, p1}, $gates->chain($session)Z\nmove-result v0\niput-boolean v0, p0, $owner->on:Z\nreturn-void",
            )
            val asks = List(reels) { "invoke-virtual {p1}, $wrapper->${if (it == 0) "reel" else "reel$it"}()$reel\nmove-result-object v0" }
            val body = if (entered) ":top\niget-boolean v0, p0, $owner->on:Z\nif-eqz v0, :top\nreturn-void"
            else "iget-boolean v0, p0, $owner->on:Z\nif-eqz v0, :out\n${asks.joinToString("\n")}\n:out\nreturn-void"
            val collect = method(owner, "collect", listOf(wrapper), "V", locals, final, body)
            classDef(owner, listOf(ctor, collect), fields = listOf(ImmutableField(owner, "on", "Z", AccessFlags.PRIVATE.value, null, null, null)))
        }
        val sessionFlags = if (publicSession) final else AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
        val wrapperFields = List(held) { ImmutableField(wrapper, "m$it", message, AccessFlags.PUBLIC.value, null, null, null) } +
            List(sessions) { ImmutableField(wrapper, if (it == 0) "session" else "session$it", session, sessionFlags, null, null, null) }
        val accountFields = if (userId) listOf(ImmutableField(session, "userId", "Ljava/lang/String;", final, null, null, null)) else emptyList()
        val getters = List(maxOf(reels, 1)) {
            method(wrapper, if (it == 0) "reel" else "reel$it", emptyList(), reel, 1, final, "const/4 v0, 0x0\nreturn-object v0")
        }
        // A string beside the Media, which the finder passes over.
        val reelFields = List(media) { ImmutableField(reel, "media$it".replace("media0", "media"), MEDIA, final, null, null, null) } +
            ImmutableField(reel, "id", "Ljava/lang/String;", final, null, null, null)
        val ids = if (mediaId) listOf(method(MEDIA, "getId", emptyList(), "Ljava/lang/String;", 1, final, "const/4 v0, 0x0\nreturn-object v0")) else emptyList()
        return listOf(classDef(gates, listOf(test)), classDef(opener, listOf(open))) + collecting +
            classDef(wrapper, getters, fields = wrapperFields) +
            classDef(reel, emptyList(), fields = reelFields) +
            classDef(MEDIA, ids) +
            classDef(session, emptyList(), fields = accountFields) +
            ImmutableClassDef(message, final, base, emptyList(), null, null, emptyList(), emptyList()) +
            classDef(base, emptyList())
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

    private fun classDef(type: String, methods: List<Method>, superclass: String = "Ljava/lang/Object;", fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, final, superclass, emptyList(), null, null, fields, methods)

    @Test fun declaredBuildsFindTheCollector() = fixtures { check(it) }

    @Test fun eachOtherBuildFindsTheCollector() = otherBuilds { check(it) }

    /** The real APK's chat reels test, the method registering a chat's messages for its chain, and the message fields. */
    private fun check(bundle: File) {
        val MEDIA = FixtureDex.models(bundle).media
        val name = bundle.parentFile.name
        val flag = CHAT_REELS_FLAG
        val classes = mutableMapOf<String, ClassDef>()
        val callers = mutableListOf<ClassDef>()
        var gateType: String? = null
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val loads = classDef.methods.any { m -> m.visualCode().any { it.opcode == Opcode.CONST_WIDE && (it as com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction).wideLiteral == flag } }
                val opens = classDef.methods.any { m ->
                    val takes = m.parameterTypes.map(CharSequence::toString)
                    THREAD_KEY in takes && MESSAGE_ID in takes
                }
                if (loads) gateType = classDef.type
                if (loads || opens) classes[classDef.type] = ImmutableClassDef.of(classDef)
            }
        }
        val gate = gateType ?: throw AssertionError("$name: no class loads the chat reels flag")
        val read = PatchContexts.of(classes.values).findChatReels()
        // Up to 458 the collector's constructor asked the test; 459 asks it in a static of the class.
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val asks = classDef.methods.any { m ->
                    m.visualCode().any {
                        val ref = it.visualReference() as? MethodReference
                        ref != null && ref.definingClass == read.type && ref.name == read.name
                    }
                }
                if (asks) callers += ImmutableClassDef.of(classDef)
            }
        }
        assertTrue("$name: no class asks $gate", callers.isNotEmpty())
        for (classDef in callers) classes[classDef.type] = classDef

        // The wrappers the collectors take, their message fields' types and their ancestors.
        val wrappers = callers.flatMap { c -> c.methods.flatMap { m -> m.parameterTypes.map(CharSequence::toString) } }.toSet()
        var more = FixtureDex.classes(bundle, wrappers - classes.keys)
        classes += more
        more = FixtureDex.classes(bundle, more.values.flatMap { c -> c.fields.map { it.type } }.toSet() - classes.keys)
        classes += more
        more = FixtureDex.classes(bundle, more.values.mapNotNull { it.superclass }.toSet() - classes.keys)
        classes += more
        // The reel items the wrappers answer, and the Media they hold.
        val answers = classes.filterKeys { it in wrappers }.values.flatMap { c -> c.methods.map { it.returnType } }
        classes += FixtureDex.classes(bundle, answers.filter { it.startsWith("L") }.toSet() + MEDIA - classes.keys)

        // The message class, as the chat history test reads it.
        val parserBase = (FixtureDex.classesLoading(bundle, "message_item_dict") + FixtureDex.classesLoading(bundle, "is_sent_by_viewer")).distinctBy { it.type }
        val parserClasses = FixtureDex.withStringPools(bundle, parserBase).associateBy { it.type }.toMutableMap()
        for ((type, classDef) in parserClasses) classes.putIfAbsent(type, classDef)
        val withParser = PatchContexts.of(parserClasses.values)
        val named = mutableSetOf<String>()
        for (instruction in withParser.findMessageParser().visualCode()) {
            val field = instruction.visualReference() as? FieldReference ?: continue
            if (instruction.opcode == Opcode.IPUT_OBJECT || instruction.opcode == Opcode.IPUT_BOOLEAN) {
                named += field.definingClass
                named += field.type
            }
        }
        more = FixtureDex.classes(bundle, named - classes.keys)
        classes += more
        more = FixtureDex.classes(bundle, more.values.mapNotNull { it.superclass }.toSet() - classes.keys)
        classes += more
        classes[CHAT_REELS] = ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS))

        // The reply bar under a reel opened from a chat, and the reply info class it answers (#488), with
        // its page select (#489) and the classes they extend, where Redex hoists the select on some builds.
        // The controller is the class whose reply info reports a missing one; the adapter is read through
        // its fields' types, so those come along too.
        val replyClasses = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, REPLY_INFO_MISSING))
        for (classDef in replyClasses) classes[classDef.type] = classDef
        var supers = replyClasses.mapNotNull { it.superclass }.toSet() - classes.keys
        while (supers.isNotEmpty()) {
            val got = FixtureDex.classes(bundle, supers)
            classes += got
            supers = got.values.mapNotNull { it.superclass }.toSet() - classes.keys
        }
        val infos = replyClasses.flatMap { c ->
            c.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(CharSequence::toString) == listOf(c.type) }
                .map { it.returnType }
        }
        classes += FixtureDex.classes(bundle, infos.filter { it.startsWith("L") }.toSet() - classes.keys)
        val held = replyClasses.flatMap { c -> c.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type } }
        classes += FixtureDex.classes(bundle, held.filter { it.startsWith("L") }.toSet() - classes.keys)
        classes[CHAT_REELS_NOTICE] = ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS_NOTICE))

        // What the chat's static openers read and call, the share card and its first pick included (#810).
        val openers = classes.values.flatMap { c -> c.methods }.filter { m ->
            val takes = m.parameterTypes.map(CharSequence::toString)
            AccessFlags.STATIC.isSet(m.accessFlags) && THREAD_KEY in takes && MESSAGE_ID in takes
        }
        val touched = openers.flatMap { m ->
            m.visualCode().mapNotNull { instruction ->
                when (val reference = instruction.visualReference()) {
                    is MethodReference -> reference.definingClass
                    is FieldReference -> reference.definingClass
                    else -> null
                }
            }
        }
        val touching = FixtureDex.classes(bundle, touched.filter { it.startsWith("L") }.toSet() - classes.keys)
        classes += touching
        // Whose reels to show, which 460's chain filter takes as an enum of its own.
        val filtersTake = touching.values.flatMap { c -> c.methods }.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" && it.parameterTypes.size == 5 }
            .flatMap { it.parameterTypes.map(CharSequence::toString) }
        classes += FixtureDex.classes(bundle, filtersTake.filter { it.startsWith("L") }.toSet() - classes.keys)

        val context = PatchContexts.of(classes.values)
        val (found, replies, page) = try {
            val found = context.findReelCollector(context.findChatReels(), context.findMessageFields())
            val replies = context.findReplyBar(found)
            Triple(found, replies, context.findReplyPage(found, replies))
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        val shut = try {
            context.findChatReelOpener(context.findChatReels(), found)
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the collector takes the wrapper", 1, found.collect.parameterTypes.size)
        assertEquals("$name: the message is a ${found.fields.owner}", "Z", found.fields.sent.type)

        val before = found.collect.implementation!!.instructions.count { it.opcode != Opcode.NOP }
        context.skipSentReels(found)
        val code = found.collect.implementation!!.instructions.toList()
        assertEquals("$name: added", before + 7, code.count { it.opcode != Opcode.NOP })
        assertEquals("$name: hooks", 1, code.count { it.text() == RECEIVED })
        assertEquals("$name: the hook goes first", RECEIVED, code[3].text())
        val hooked = classes.keys.flatMap { type -> context.mutableClassDefBy(type).methods }
            .count { m -> m.visualCode().any { it.text() == RECEIVED } }
        assertEquals("$name: methods hooked", 1, hooked)
        assertBridges(name, context.mutableClassDefBy(CHAT_REELS).methods, found, "${context.mediaIdGetter()}")

        // Each info the collector builds goes to the extension, and the bar asks it twice (#488).
        context.giveSwipedReelsTheirReplies(found, replies)
        val replied = found.collect.implementation!!.instructions.toList()
        assertEquals("$name: added for the reply bar", before + 10, replied.count { it.opcode != Opcode.NOP })
        assertEquals("$name: infos handed over", 1, replied.count { it.text() == COLLECTED })
        val all = classes.keys.flatMap { type -> context.mutableClassDefBy(type).methods }
        for (hook in listOf(REPLY_TO, REPLY_INFO)) {
            assertEquals("$name: methods asking $hook", 1, all.count { m -> m.visualCode().any { it.text() == hook } })
        }
        assertEquals("$name: the hint update asks", replies.hintAsks.name, all.single { m -> m.visualCode().any { it.text() == REPLY_TO } }.name)
        val hintCalls = replies.hint.visualCode().map { it.text() }
        val asks = "${replies.hintAsks.definingClass}->${replies.hintAsks.name}(I)${replies.hintAsks.returnType}"
        assertTrue("$name: the hint update is what asks, or hands its page to what does", replies.hintAsks.name == replies.hint.name || asks in hintCalls)

        // The page select tells the extension which reel came on screen, right after its hint update (#489).
        context.pointOutMessagesAfterReels(found, replies, page)
        val told = classes.keys.flatMap { type -> context.mutableClassDefBy(type).methods }
            .filter { m -> m.visualCode().any { it.text() == NOTICE_PAGE } }
        assertEquals("$name: methods telling the notice", listOf(page.select.name), told.map { it.name })
        val select = page.select.visualCode()
        val hook = select.indexOfFirst { it.text() == NOTICE_PAGE }
        assertEquals("$name: hooked once", 1, select.count { it.text() == NOTICE_PAGE })
        assertEquals("$name: right after the hint update", "${replies.hint.definingClass}->${replies.hint.name}(I)V", select[hook - 1].text())

        // A tap on media shared in the chat asks the extension right after the opener looks the message
        // up, and the bridges read the product type and share link Instagram's own reel test reads (#810).
        assertEquals("$name: the reel's product type name", MEDIA, shut.product.definingClass)
        assertEquals("$name: the message's media", found.message.type, shut.media.definingClass)
        assertEquals("$name: the share card's link", "Ljava/lang/String;", shut.link.type)
        val stock = shut.opener.implementation!!.instructions.toList()
        val rebuild = try {
            findChainRebuild(shut)
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        val split = try {
            findChainSplit(shut)
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        context.keepChatReelsShut(shut)
        val opened = shut.opener.implementation!!.instructions.toList()
        assertEquals("$name: added to the opener", stock.count { it.opcode != Opcode.NOP } + 4, opened.count { it.opcode != Opcode.NOP })

        // A tap on a reel you sent, out of the chain, has the opener rebuild the chain (#979).
        rebuildChainForSentTaps(shut, rebuild)
        val rebuilt = shut.opener.implementation!!.instructions.toList()
        assertEquals("$name: the rebuild read is asked once", 1, rebuilt.count { it.text() == REBUILT })
        val asked = rebuilt.indexOfFirst { it.text() == REBUILT }
        // Up to 458 the flag's read comes right before; 459 tests whether the chain is this screen's
        // between the read and its test (LX/0IBl;->A01 on 386513489), and the ask goes before the test.
        val readAt = (asked - 3 until asked).lastOrNull { at ->
            rebuilt.getOrNull(at)?.let { it.opcode == Opcode.IGET_BOOLEAN && "${(it as ReferenceInstruction).reference}" == "$rebuild" } == true
        } ?: throw AssertionError("$name: the chain's flag isn't read within three instructions before the ask")
        val flagRead = rebuilt[readAt]
        val answer = (flagRead as TwoRegisterInstruction).registerA
        assertTrue("$name: only tests of other registers between the read and the ask", rebuilt.subList(readAt + 1, asked).all { between ->
            between.opcode in CONDITIONAL_BRANCHES &&
                ((between as? OneRegisterInstruction)?.registerA ?: -1) != answer &&
                ((between as? TwoRegisterInstruction)?.let { it.registerA == answer || it.registerB == answer } != true)
        })
        assertEquals("$name: its answer replaces the read", answer, (rebuilt[asked + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: and Instagram tests it", Opcode.IF_NEZ, rebuilt[asked + 2].opcode)
        assertTrue("$name: the reset follows", rebuilt.subList(asked + 3, minOf(rebuilt.size, asked + 16)).any { it.opcode == Opcode.IPUT_BOOLEAN && "${(it as ReferenceInstruction).reference}" == "$rebuild" })
        assertTrue("$name: next to the trace", rebuilt.subList(asked, minOf(rebuilt.size, asked + 24)).any {
            (it as? ReferenceInstruction)?.reference?.toString() == "DirectInitialReshareChain.notificationControl"
        })

        // Instagram's split of the chain by who sent the tapped reel goes to the extension right after
        // the opener reads it, so the chain holds the whole chat and Only received does the leaving out (D#1253).
        assertEquals("$name: the split's read is the opener's", Opcode.MOVE_RESULT_WIDE, stock[split.moveResult].opcode)
        keepChainWhole(shut)
        val whole = shut.opener.implementation!!.instructions.toList()
        assertEquals("$name: added for the split", rebuilt.count { it.opcode != Opcode.NOP } + 2, whole.count { it.opcode != Opcode.NOP })
        assertEquals("$name: the split is asked once", 1, whole.count { it.text() == CHAIN_DIRECTION })
        val splitAsk = whole.indexOfFirst { it.text() == CHAIN_DIRECTION }
        val splitRead = whole[splitAsk - 1]
        assertEquals("$name: right after the read's answer", Opcode.MOVE_RESULT_WIDE, splitRead.opcode)
        val pair = (splitRead as OneRegisterInstruction).registerA
        val handed = whole[splitAsk] as com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
        assertEquals("$name: the answer is handed over", listOf(pair, 2), listOf(handed.startRegister, handed.registerCount))
        assertEquals("$name: and replaced", Opcode.MOVE_RESULT_WIDE, whole[splitAsk + 1].opcode)
        assertEquals("$name: in its own pair", pair, (whole[splitAsk + 1] as OneRegisterInstruction).registerA)
        assertTrue("$name: the flag's id comes just before its read", whole.subList(maxOf(0, splitAsk - 5), splitAsk).any {
            it.opcode == Opcode.CONST_WIDE && (it as com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction).wideLiteral == CHAIN_SPLIT_FLAG
        })
        val splitting = classes.keys.flatMap { type -> context.mutableClassDefBy(type).methods }
            .count { m -> m.visualCode().any { it.text() == CHAIN_DIRECTION } }
        assertEquals("$name: methods asking about the split", 1, splitting)
        assertEquals("$name: asked once", 1, opened.count { it.text() == MAY_OPEN })
        assertEquals("$name: right after the lookup", MAY_OPEN, opened[shut.index].text())
        assertEquals("$name: the lookup's answer", Opcode.MOVE_RESULT_OBJECT, opened[shut.index - 1].opcode)
        assertEquals("$name: then a no returns", Opcode.RETURN_VOID, opened[shut.index + 3].opcode)
        assertEquals("$name: Instagram's next step is kept", stock[shut.index].opcode, opened[shut.index + 4].opcode)
        val shutBridges = context.mutableClassDefBy(CHAT_REELS).methods.associateBy { it.name }
        assertTrue("$name: the product bridge", shutBridges.getValue("sharedProduct").visualCode().any { it.text() == "${shut.product}" })
        assertTrue("$name: the link bridge", shutBridges.getValue("shareLink").visualCode().any { it.text() == "${shut.link}" })
        val openedCode = shutBridges.getValue("openedMessage").visualCode()
        assertEquals("$name: the opened message bridge reads the message the chain's collector reads",
            listOf(found.message.definingClass, "${found.message}"), openedCode.take(2).map { it.text() })

        // The chain's own filter asks the extension first, so a reel you sent is out of the chain but the
        // one just tapped, and its lookup hands the extension each answer with the chat's list (#979).
        val (chainFilter, lookup) = try {
            val filter = context.findChainFilter(rebuild.definingClass, found)
            filter to context.findChainLookup(filter, found)
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the filter reads the chain's account", rebuild.definingClass, chainFilter.session.definingClass)
        val filterStock = chainFilter.filter.implementation!!.instructions.toList()
        context.keepSentReelsOutOfTheChain(chainFilter)
        val filtered = chainFilter.filter.implementation!!.instructions.toList()
        assertEquals("$name: added to the filter", filterStock.count { it.opcode != Opcode.NOP } + 5, filtered.count { it.opcode != Opcode.NOP })
        assertEquals("$name: the filter asks first", IN_CHAIN, filtered[0].text())
        val inChain = filtered[0] as FiveRegisterInstruction
        val filterRegisters = chainFilter.filter.implementation!!.registerCount
        val filterWords = chainFilter.filter.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        // 460 hands the filter whose reels to show ahead of the message (LX/03OZ;->A09 on 386614099).
        val messageAt = filterRegisters - filterWords + chainFilter.filter.parameterTypes.indexOfFirst { "$it" == found.message.type }
        assertEquals("$name: handed the message and the chain", listOf(2, messageAt, messageAt + 1),
            listOf(inChain.registerCount, inChain.registerC, inChain.registerD))
        assertEquals("$name: the filter's answer", listOf(Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN), filtered.subList(1, 5).map { it.opcode })
        assertEquals("$name: a yes goes on to Instagram's filter", 5, (filtered[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$name: Instagram's first instruction follows", filterStock[0].opcode, filtered[5].opcode)
        val askedChain = classes.keys.flatMap { type -> context.mutableClassDefBy(type).methods }.count { m -> m.visualCode().any { it.text() == IN_CHAIN } }
        assertEquals("$name: methods asking the chain's hook", 1, askedChain)

        assertEquals("$name: the lookup reads the chain's list", rebuild.definingClass, lookup.entries.definingClass)
        assertEquals("$name: an entry's message", "Ljava/lang/Object;", lookup.message.type)
        val lookupStock = lookup.lookup.implementation!!.instructions.toList()
        // 458's lookup loads a constant ahead of the read (05WN.A0J on 386421780).
        val firstRead = lookupStock.first { it.opcode !in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST) }
        assertEquals("$name: the list is the lookup's first read", lookup.list, (firstRead as TwoRegisterInstruction).registerA)
        context.readChainLookups(lookup)
        val looked = lookup.lookup.implementation!!.instructions.toList()
        val lookReturns = looked.indices.filter { looked[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("$name: added to the lookup", lookupStock.count { it.opcode != Opcode.NOP } + lookReturns.size, looked.count { it.opcode != Opcode.NOP })
        assertEquals("$name: reads before each return", lookReturns.size, looked.count { it.text() == CHAIN_LOOKED })
        for (at in lookReturns) {
            assertEquals("$name: read before the return at $at", CHAIN_LOOKED, looked[at - 1].text())
            val hands = looked[at - 1] as FiveRegisterInstruction
            assertEquals("$name: the answer and the chain's list at $at", listOf((looked[at] as OneRegisterInstruction).registerA, lookup.list),
                listOf(hands.registerC, hands.registerD))
        }
        val chainBridges = context.mutableClassDefBy(CHAT_REELS).methods.associateBy { it.name }
        assertEquals("$name: the chain's account bridge", listOf(rebuild.definingClass, "${chainFilter.session}"),
            chainBridges.getValue("chainViewerId").visualCode().take(2).map { it.text() })
        assertEquals("$name: the entry's message bridge", listOf(lookup.message.definingClass, "${lookup.message}"),
            chainBridges.getValue("chainMessage").visualCode().take(2).map { it.text() })

        // The Reels viewer's sync asks the chain by the chat's thread id and by its place, each ask telling
        // the extension what it was handed, and its config's chat data says whether the chat has
        // disappearing messages on, when the sync asks nothing (#979).
        val syncClasses = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, VIEWER_SYNC)).associateBy { it.type }
        val askOwners = syncClasses.values.flatMap { c -> c.methods }.flatMap { m ->
            m.visualCode().mapNotNull { (it.visualReference() as? MethodReference)?.takeIf { call -> call.returnType == reelsList }?.definingClass }
        }.toSet()
        val chatData = FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, setOf(VIEWER_CONFIG, DIRECT_DATA)).values).associateBy { it.type }
        val viewerClasses = classes + syncClasses + FixtureDex.classes(bundle, askOwners - classes.keys - syncClasses.keys) + chatData
        val viewer = PatchContexts.of(viewerClasses.values)
        val (viewerAsks, disappearing) = try {
            viewer.findViewerChainAsks(lookup) to viewer.findDisappearingChat()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        // 458 (386421780) gives each ask a String more before its flag: (UserSession, String|Integer, String, Z).
        // 460 hands the place as an enum of its own, ahead of the account (LX/0CgQ;->A00 on 386614099).
        fun accountFirst(ask: Method) = ask.parameterTypes.map(CharSequence::toString).let { if (it[0] == chainFilter.whose) listOf(it[1], it[0]) + it.drop(2) else it }
        assertEquals("$name: the viewer's asks", setOf("${session}Ljava/lang/String;Z", "${session}${chainFilter.whose}Z"),
            viewerAsks.map { ask -> accountFirst(ask).let { it.take(2) + it.last() }.joinToString("") }.toSet())
        assertTrue("$name: an ask takes more than one String past its key", viewerAsks.all { ask ->
            accountFirst(ask).let { it.drop(2).dropLast(1) in listOf(emptyList(), listOf("Ljava/lang/String;")) }
        })
        val askStock = viewerAsks.map { ask -> ask.implementation!!.instructions.count { it.opcode != Opcode.NOP } }
        tellViewerChainAsks(viewerAsks)
        for ((ask, before) in viewerAsks.zip(askStock)) {
            val code = ask.implementation!!.instructions.toList()
            val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
            assertEquals("$name: added to ${ask.name}", before + returns.size, code.count { it.opcode != Opcode.NOP })
            for (at in returns) {
                assertEquals("$name: ${ask.name} tells before its return at $at", VIEWER_ASKED, code[at - 1].text())
                assertEquals("$name: ${ask.name} hands its answer at $at", (code[at] as OneRegisterInstruction).registerA,
                    (code[at - 1] as FiveRegisterInstruction).registerC)
            }
        }
        val askTellers = viewerClasses.keys.flatMap { type -> viewer.mutableClassDefBy(type).methods }
            .filter { m -> m.visualCode().any { it.text() == VIEWER_ASKED } }
        assertEquals("$name: only the asks tell", viewerAsks.map { "${it.definingClass}->${it.name}" }.sorted(),
            askTellers.map { "${it.definingClass}->${it.name}" }.sorted())
        assertTrue("$name: the config's chat data, ${disappearing.direct}", disappearing.direct.startsWith("$VIEWER_CONFIG->") && disappearing.direct.endsWith(":$DIRECT_DATA"))
        assertTrue("$name: the chat data's own flag, ${disappearing.flag}", disappearing.flag.startsWith("$DIRECT_DATA->") && disappearing.flag.endsWith(":Z"))
        viewer.readDisappearingChats(disappearing)
        assertEquals("$name: the disappearing messages bridge", listOf(VIEWER_CONFIG, disappearing.direct, null, null, null, disappearing.flag),
            viewer.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "disappearingChat" }.visualCode().take(6).map { it.text() })

        // The adapter's add takes the reel items the wrappers answer.
        val adds = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, ADD_REELS)))
        try {
            checkAddTakesReels(adds.findPlaceholders(), found)
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
    }
}
