/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.friendship

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER

class FriendshipStatusHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(FRIENDSHIP_STATUS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(BESIDE_PRONOUNS, IN_PLACE_OF_PRONOUNS)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * 460 reads the slot and then checks for pronouns, so a profile with a name and no pronouns hides
     * the slot where that check lands, away from the read the nameless path hides it after. Only the
     * nameless place had the label, which took it off every named profile without pronouns (#727).
     */
    @Test
    fun eachPlaceTheSlotSettlesGetsTheLabel() {
        val context = PatchContexts.of(standIns())

        val found = findProfileName()
        assertEquals(SLOT, found.slot)
        assertEquals(0, found.header)
        assertEquals(HEADER, found.headerType)
        labelProfileName(found)

        assertLabelled("stand-in", context.mutableClassDefBy(BINDER).methods.single { it.name == "bind" }, found.header, hides = 2)
    }

    /** A check for pronouns landing anywhere but on the hide leaves those profiles unlabelled, so it's refused. */
    @Test
    fun aPronounsCheckThatDoesNotHideTheSlotFailsThePatch() {
        val context = PatchContexts.of(standIns(checkHides = false))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /**
     * Every 460 build lands the pronouns check on a move of the visibility into a
     * register, right before the hide, so the label goes after that hide. A move onto the slot's own
     * register leaves no slot to hide, so that's refused.
     */
    @Test
    fun aPronounsCheckLandingOnAMoveBeforeTheHideGetsTheLabelToo() {
        val context = PatchContexts.of(standIns(landingMove = 3))

        val found = findProfileName()
        labelProfileName(found)

        assertLabelled("stand-in moving first", context.mutableClassDefBy(BINDER).methods.single { it.name == "bind" }, found.header, hides = 2)
        assertThrows(PatchException::class.java) { PatchContexts.of(standIns(landingMove = 1)).let { _ -> findProfileName() } }
    }

    /**
     * The stubs reach the user through the view model's live data and the holder its value is, as on
     * every 460 build, and read the friendship status and followed_by the user holds through the
     * getters the patch writes for them.
     */
    @Test
    fun theStubsReachTheUserAndTheSlot() {
        val context = PatchContexts.of(standIns())
        val found = findProfileName()
        friendshipStubs().fill(found)

        val extension = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods
        fun calls(stub: String) = extension.single { it.name == stub }.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertTrue(calls("profileUser").containsAll(listOf(
            "$HEADER->model:$VIEW_MODEL", "$VIEW_MODEL->live:$LIVE", "$LIVE->getValue()Ljava/lang/Object;", "$USER_HOLDER->user:$USER",
        )))
        assertTrue(calls("friendshipFollowedBy").containsAll(listOf(HELD_FRIENDSHIP, "$RELATIONSHIP->followedBy()Ljava/lang/Boolean;")))
        assertTrue(calls("friendshipFollowing").containsAll(listOf(HELD_FRIENDSHIP, "$RELATIONSHIP->following()Ljava/lang/Boolean;")))
        assertTrue("$USER->$HELD_GETTER_PREFIX$FOLLOWED_BY()Ljava/lang/Boolean;" in calls("followedBy"))
        assertTrue("$USER->id()Ljava/lang/String;" in calls("userId"))
        assertTrue(calls("viewerId").containsAll(
            listOf("$HEADER->session:$USER_SESSION", "$USER_SESSION->getUserId()Ljava/lang/String;"),
        ))
        assertTrue("$SLOT->getView()Landroid/view/View;" in calls("slotView"))
        assertTrue("$SLOT->setVisibility(I)V" in calls("setSlotVisibility"))
    }

    /**
     * The flag list reads every flag the status kept on the user has (#698) through one stub that
     * asks the getter the status's dump asks right after each key, told apart by the key's hash. A
     * key the dump asks two getters after is left out, since which one it means can't be told.
     */
    @Test
    fun theUserFlagStubAsksEachKeysGetterByItsHash() {
        val context = PatchContexts.of(standIns())
        val found = findProfileName()
        assertEquals(mapOf(FOLLOWED_BY to "followedBy", FOLLOWING to "following", "muting" to "muting"), found.relationshipFlags)

        friendshipStubs().fill(found)

        val stub = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods.single { it.name == "userFlag" }
        assertEquals("a register of its own and the two parameters", 3, stub.implementation!!.registerCount)
        val code = stub.implementation!!.instructions.toList()
        assertEquals(
            listOf(
                USER, HELD_FRIENDSHIP, "$RELATIONSHIP->followedBy()Ljava/lang/Boolean;",
                "$RELATIONSHIP->following()Ljava/lang/Boolean;", "$RELATIONSHIP->muting()Ljava/lang/Boolean;",
            ),
            code.mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() },
        )
        val hashes = code.filter { it.opcode == Opcode.CONST }.map { (it as NarrowLiteralInstruction).narrowLiteral }
        assertEquals(listOf(FOLLOWED_BY.hashCode(), FOLLOWING.hashCode(), "muting".hashCode()), hashes)
        // Each compare is against the key's own hash in p1, the stub's second parameter.
        val compares = code.filter { it.opcode == Opcode.IF_NE }.map { it as TwoRegisterInstruction }
        assertEquals(3, compares.size)
        compares.forEach { assertEquals(2, it.registerA) }
    }

    /**
     * The label reads the profile screen's own answer the way Instagram's options sheet does to offer
     * Remove follower (#40): from the header's view model to the answer's tree, made the sheet's
     * fragment and typed for its client, then the friendship status in it, and followed_by in that.
     */
    @Test
    fun theScreenStubReadsTheAnswerAsTheOptionsSheetDoes() {
        val context = PatchContexts.of(standIns())
        val found = findProfileName()
        val screen = findScreenAnswer()
        assertEquals("$VIEW_MODEL->screen:$FLOW", screen.answer.toString())
        assertEquals("$FLOW->getValue()Ljava/lang/Object;", screen.value)
        assertEquals(TREE_HOLDER, screen.holder)
        assertEquals("$TREE_HOLDER->tree:$TREE", screen.tree.toString())
        assertEquals("$TREE->fragment(I)$TREE", screen.reinterpret)
        assertEquals("$TREE->typed(Ljava/lang/String;I)$TREE", screen.retype)
        assertEquals("$TREE->tree(I)$TREE", screen.subtree)
        assertEquals("$TREE->flag(I)Ljava/lang/Boolean;", screen.flag)
        assertEquals(SHEET_TYPE, screen.type)
        assertEquals(CLIENT, screen.client)

        friendshipStubs().apply {
            fill(found)
            fillScreen(found, screen)
        }

        val extension = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods
        val stub = extension.single { it.name == "screenFriendship" }
        assertEquals("two registers of its own and the header", 3, stub.implementation!!.registerCount)
        val code = stub.implementation!!.instructions.toList()
        val references = code.mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertEquals(
            listOf(
                HEADER, "$HEADER->model:$VIEW_MODEL", "$VIEW_MODEL->screen:$FLOW", "$FLOW->getValue()Ljava/lang/Object;",
                TREE_HOLDER, TREE_HOLDER, "$TREE_HOLDER->tree:$TREE", "$TREE->fragment(I)$TREE", CLIENT,
                "$TREE->typed(Ljava/lang/String;I)$TREE", "$TREE->tree(I)$TREE",
            ),
            references,
        )
        val literals = code.filter { it.opcode == Opcode.CONST }.map { (it as NarrowLiteralInstruction).narrowLiteral }
        assertEquals(listOf(SHEET_TYPE, FRIENDSHIP_STATUS_KEY.hashCode()), literals)
        val flag = extension.single { it.name == "statusFlag" }.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertEquals(listOf(TREE, "$TREE->flag(I)Ljava/lang/Boolean;"), flag)
    }

    /** Without the options sheet's read the label keeps the status kept on the account, with a note. */
    @Test
    fun withoutTheOptionsSheetTheScreenIsLeftOut() {
        val context = PatchContexts.of(standIns(sheets = 0))
        assertThrows(PatchException::class.java) { findScreenAnswer() }
        var answer: ScreenAnswer? = null
        val warnings = PatchLogCapture.notes { answer = screenAnswerOrWarn() }
        assertEquals(null, answer)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings.single(), warnings.single().endsWith("The label goes by the follow status Instagram keeps on the account."))
    }

    /** Two places reading it alike can't be told apart, so neither is taken. */
    @Test
    fun twoSheetsReadingTheAnswerAreRefused() {
        val context = PatchContexts.of(standIns(sheets = 2))
        assertThrows(PatchException::class.java) { findScreenAnswer() }
    }

    /** A sheet whose client isn't a string the patch can tell is left out. */
    @Test
    fun aClientThatCantBeToldIsRefused() {
        val context = PatchContexts.of(standIns(clientKnown = false))
        assertThrows(PatchException::class.java) { findScreenAnswer() }
    }

    /**
     * A filled stub answering something narrower than Object returns on each way out by itself. Two
     * ways joined at one return-object hand it whatever they held merged, an Object, and ART turns
     * the whole extension class down for that (a status and a Boolean met that way on the S22).
     */
    @Test
    fun noNarrowStubJoinsTwoWaysAtOneReturn() {
        val context = PatchContexts.of(standIns())
        val found = findProfileName()
        friendshipStubs().apply {
            fill(found)
            fillScreen(found, findScreenAnswer())
        }

        val narrow = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods.filter {
            it.name in setOf(
                "friendshipFollowedBy", "friendshipFollowing", "followedBy", "userId", "viewerId", "slotView", "statusFlag",
                "screenFriendship", "userFlag",
            )
        }
        assertEquals(9, narrow.size)
        for (stub in narrow) {
            val code = stub.implementation!!.instructions.toList()
            val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
            val targets = code.withIndex().filter { it.value is OffsetInstruction }
                .map { addresses[it.index] + (it.value as OffsetInstruction).codeOffset }.toSet()
            code.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.forEach { (at, _) ->
                assertTrue("${stub.name}: a branch lands on the return at $at", addresses[at] !in targets)
            }
        }
    }

    @Test
    fun noBinderFailsThePatch() {
        val context = PatchContexts.of(standIns(traceName = "bindBio"))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /** A binder that never hides the slot is laid out some other way. */
    @Test
    fun aSlotThatIsNeverHiddenFailsThePatch() {
        val context = PatchContexts.of(standIns(hides = false))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /** A user model whose refresh fills no followed_by leaves nothing to fall back on. */
    @Test
    fun aUserHoldingNoFollowedByFailsThePatch() {
        val context = PatchContexts.of(standIns(key = "following"))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /** Without the friendship status's dump there's no telling which of its getters is followed_by. */
    @Test
    fun aFriendshipStatusWithoutItsDumpFailsThePatch() {
        val context = PatchContexts.of(standIns(dumped = false))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /**
     * A friendship status whose dump doesn't ask whether you follow the account still gets the label,
     * with a stub that never says so, so the chip can't claim you follow each other.
     */
    @Test
    fun aFriendshipStatusWithoutItsFollowingGetterLeavesThatStubUnknown() {
        val context = PatchContexts.of(standIns(dumpsFollowing = false))
        val found = findProfileName()
        assertEquals(null, found.relationshipFollowing)
        assertEquals("followedBy", found.relationshipFollowedBy)

        friendshipStubs().fill(found)

        val stub = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods.single { it.name == "friendshipFollowing" }
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), stub.implementation!!.instructions.map { it.opcode })
    }

    @Test
    fun aViewModelWithoutTheUserFailsThePatch() {
        val context = PatchContexts.of(standIns(keepsUser = false))
        assertThrows(PatchException::class.java) { findProfileName() }
    }

    /** In each declared build both places the pronouns slot settles in the name's binder get the label. */
    @Test
    fun eachDeclaredBuildLabelsTheName() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                // 460 keeps the user in a holder behind a live data interface, which the screen slice loads.
                val context = PatchContexts.of((profileClasses(bundle) + screenClasses(bundle)).distinctBy { it.type })

                val found = findProfileName()
                labelProfileName(found)
                friendshipStubs().fill(found)
                // Show it as a chip's Following each other reads the status's own getter of "following".
                val following = found.relationshipFollowing
                assertTrue("${bundle.name}: no following getter", following != null && following != found.relationshipFollowedBy)
                val asked = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods.single { it.name == "friendshipFollowing" }
                    .implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
                assertTrue("${bundle.name}: $asked", "$RELATIONSHIP->$following()Ljava/lang/Boolean;" in asked)
                // The flag list's keys (#698), each told by the status's dump on every declared build,
                // save the supervision pair, which the user's status doesn't carry on 454.
                val unknown = LISTED_FLAGS.filter { it !in SCREEN_ONLY_FLAGS && it !in found.relationshipFlags }
                assertTrue("${bundle.name}: no getter for $unknown in ${found.relationshipFlags}", unknown.isEmpty())
                val method = context.mutableClassDefBy(found.type).methods.single {
                    it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
                }
                assertLabelled("${bundle.name} ${found.type}->${found.name}", method, found.header, hides = 2)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** Each other build of the declared version labels the name in both places too, the 32-bit ones included. */
    @Test
    fun eachOtherBuildLabelsTheName() {
        for (apk in Fixtures.otherBuilds()) {
            val context = PatchContexts.of((profileClasses(apk) + screenClasses(apk)).distinctBy { it.type })

            val found = findProfileName()
            labelProfileName(found)

            val method = context.mutableClassDefBy(found.type).methods.single {
                it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
            }
            assertLabelled("${apk.parentFile.name} ${found.type}->${found.name}", method, found.header, hides = 2)
        }
    }

    /**
     * In each declared build the label reads the profile screen's answer as the options sheet does
     * (#40): one place reads it, its client and fragment type are Instagram's, and the filled stub
     * walks from the header's view model through the answer to the friendship status.
     */
    @Test
    fun eachDeclaredBuildReadsTheScreensAnswer() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val classes = (profileClasses(bundle) + screenClasses(bundle)).distinctBy { it.type }
                val context = PatchContexts.of(classes)

                val found = findProfileName()
                val screen = findScreenAnswer()
                assertScreenAnswer(bundle.name, screen)
                friendshipStubs().apply {
                    fill(found)
                    fillScreen(found, screen)
                }
                val references = context.mutableClassDefBy(FRIENDSHIP_STATUS).methods.single { it.name == "screenFriendship" }
                    .implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
                val walk = listOf(
                    found.viewModel.toString(), screen.answer.toString(), screen.value, screen.tree.toString(), screen.reinterpret,
                    CLIENT, screen.retype, screen.subtree,
                )
                assertEquals("${bundle.name}: $references", walk, references.filter { it in walk })
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** Instagram ships 460 as several builds compiled on their own; each one's sheet reads the answer alike (#77). */
    @Test
    fun everyOtherBuildReadsTheScreensAnswer() {
        for (apk in Fixtures.otherBuilds()) {
            val context = PatchContexts.of(screenClasses(apk))
            assertScreenAnswer(apk.parentFile.name, findScreenAnswer())
        }
    }

    private fun assertScreenAnswer(what: String, screen: ScreenAnswer) {
        assertEquals("$what: the screen's answer is the view model's", VIEW_MODEL, screen.answer.definingClass)
        assertTrue("$what: ${screen.value}", screen.value.startsWith("${screen.answer.type}->getValue()"))
        assertEquals("$what: the sheet's client", CLIENT, screen.client)
        assertEquals("$what: the sheet's fragment type", SHEET_TYPE, screen.type)
        assertEquals("$what: the answer keeps its tree", screen.holder, screen.tree.definingClass)
        for (call in listOf(screen.reinterpret, screen.retype, screen.subtree, screen.flag)) {
            assertTrue("$what: $call is the tree's", call.startsWith("${screen.tree.type}->"))
        }
        assertTrue("$what: ${screen.flag}", screen.flag.endsWith("(I)Ljava/lang/Boolean;"))
    }

    /** The binder of a bundle's profile name and the classes the label's finder reads from it. */
    private fun profileClasses(bundle: File): List<ClassDef> {
        val USER = FixtureDex.models(bundle).user
        val binders = FixtureDex.classesHolding(bundle, BIND_FULL_NAME) + FixtureDex.classesHolding(bundle, FOLLOWED_BY)
        val wanted = mutableSetOf(VIEW_MODEL, USER, RELATIONSHIP, USER_SESSION)
        for (method in binders.flatMap { it.methods }.filter { it.loads(BIND_FULL_NAME) }) {
            wanted += method.parameterTypes.map(CharSequence::toString)
            method.implementation?.instructions?.forEach { instruction ->
                val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                if (called?.name == "getView") wanted += called.definingClass
            }
        }
        return (binders + FixtureDex.classes(bundle, wanted).values + ExtensionDex.classDef(FRIENDSHIP_STATUS))
            .map { ImmutableClassDef.of(it) }.distinctBy { it.type }
    }

    /**
     * The classes the screen answer's finder reads in [bundle]: the profile fragment and its view
     * model, every class with a method asking the fragment for something and loading the friendship
     * status's or followed_by's key (the options sheet among them), then in rounds what those name:
     * the classes those methods make (458's sheet wraps the fragment in a model), the answers the
     * fragment's getters cast to and the classes they extend, the view model's fields and the trees
     * the answers keep, with the string pools they ask.
     */
    private fun screenClasses(bundle: File): List<ClassDef> {
        val found = mutableMapOf<String, ClassDef>()
        val callers = mutableSetOf<String>()
        val keys = setOf(FRIENDSHIP_STATUS_KEY.hashCode(), FOLLOWED_BY.hashCode())
        // 458's sheet asks a model it wraps the fragment in for the status, so only followed_by's key is in it.
        val made = mutableSetOf<String>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val asks = classDef.methods.filter { method ->
                    val code = method.implementation?.instructions ?: return@filter false
                    code.any { instruction ->
                        instruction.opcode == Opcode.CONST && (instruction as NarrowLiteralInstruction).narrowLiteral in keys
                    } &&
                        code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == PROFILE_FRAGMENT }
                }.onEach { method ->
                    method.implementation!!.instructions.filter { it.opcode == Opcode.NEW_INSTANCE }
                        .mapTo(made) { (it as ReferenceInstruction).reference.toString() }
                }.isNotEmpty()
                if (asks) callers += classDef.type
                if (asks || classDef.type == PROFILE_FRAGMENT || classDef.type == VIEW_MODEL) {
                    found.putIfAbsent(classDef.type, ImmutableClassDef.of(classDef))
                }
            }
        }
        repeat(3) {
            val wanted = found.values.flatMap { classDef ->
                when {
                    classDef.type == PROFILE_FRAGMENT -> classDef.methods.filter { method ->
                        method.parameterTypes.isEmpty() && method.implementation?.instructions?.firstOrNull()
                            ?.let { ((it as? ReferenceInstruction)?.reference as? FieldReference)?.type == VIEW_MODEL } == true
                    }.map { it.returnType }
                    classDef.type in callers -> made.toList()
                    else -> listOfNotNull(classDef.superclass) + classDef.fields.map { it.type }
                }
            }.filter { it.startsWith("L") && it !in found }.toSet()
            if (wanted.isNotEmpty()) found += FixtureDex.classes(bundle, wanted)
        }
        return FixtureDex.withStringPools(bundle, found.values)
    }

    /**
     * The beside hook once and the other at each of the [hides] places the slot is hidden: a range
     * call on two registers side by side, the first moved from the slot the call three before shows
     * or hides, the second from the header parameter. The beside hook follows the slot being given
     * its text. A hide follows the slot's field being read, or is where the check for pronouns lands
     * with the slot already read. No branch lands on a hook's code, so only the binder's own way
     * through runs it.
     */
    private fun assertLabelled(what: String, method: Method, header: Int, hides: Int = 1) {
        val code = method.implementation!!.instructions.toList()
        val locals = method.implementation!!.registerCount - method.parameterTypes.size -
            (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1)
        val headerRegister = locals + header
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val targets = code.indices.mapNotNull { index ->
            (code[index] as? OffsetInstruction)?.let { addresses[index] + it.codeOffset }
        }.toSet()
        for (hook in listOf(BESIDE_PRONOUNS, IN_PLACE_OF_PRONOUNS)) {
            val calls = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == hook }
            assertEquals("$what: calls of $hook", if (hook == BESIDE_PRONOUNS) 1 else hides, calls.size)
            for ((at, call) in calls) {
                val range = call as RegisterRangeInstruction
                assertEquals("$what: $hook takes two registers", 2, range.registerCount)

                val shows = code[at - 3]
                val shown = (shows as ReferenceInstruction).reference as MethodReference
                assertEquals("$what: the slot settled three before $hook", "setVisibility", shown.name)
                val slot = (shows as FiveRegisterInstruction).registerC
                val slotMove = code[at - 2] as TwoRegisterInstruction
                val headerMove = code[at - 1] as TwoRegisterInstruction
                assertEquals("$what: slot moved", Opcode.MOVE_OBJECT_FROM16, code[at - 2].opcode)
                assertEquals("$what: slot into the first", range.startRegister, slotMove.registerA)
                assertEquals("$what: from the slot", slot, slotMove.registerB)
                assertEquals("$what: header into the second", range.startRegister + 1, headerMove.registerA)
                assertEquals("$what: from the header", headerRegister, headerMove.registerB)

                val before = code[at - 4]
                if (hook == BESIDE_PRONOUNS) {
                    assertEquals("$what: the pronouns set before it's shown", "setText",
                        ((before as ReferenceInstruction).reference as MethodReference).name)
                } else {
                    // 460 copies the visibility through a plain move between its read and the hide, and
                    // every 460 build lands the pronouns check on a move of the visibility right before it.
                    val read = (at - 4 downTo maxOf(0, at - 6)).first { code[it].opcode !in PLAIN_MOVES }
                    assertTrue(
                        "$what: the hide at ${at - 3} neither follows a read of the slot nor is where a branch lands",
                        code[read].opcode == Opcode.IGET_OBJECT || (read + 1..at - 3).any { addresses[it] in targets },
                    )
                }
                for ((index, instruction) in code.withIndex()) {
                    if (instruction !is OffsetInstruction) continue
                    val target = addresses[index] + instruction.codeOffset
                    assertTrue("$what: the branch at $index lands in $hook's code", target !in (addresses[at - 2]..addresses[at]))
                }
            }
        }
    }

    private fun Method.loads(value: String) = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == value
    } == true

    internal companion object {
        val PLAIN_MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

        /** The keys the extension's flag list names (FriendshipFlags.KNOWN and OTHER). */
        val LISTED_FLAGS = listOf(
            "followed_by", "following", "incoming_request", "outgoing_request", "is_bestie", "is_feed_favorite",
            "is_restricted", "blocking", "is_blocking_reel", "muting", "is_muting_reel", "is_muting_notes",
            "is_muting_media_notes", "is_muting_media_reposts", "is_muting_quick_snap", "is_private", "subscribed",
            "is_viewer_unconnected", "is_eligible_to_subscribe", "is_supervised_by_viewer", "is_guardian_of_viewer",
        )

        /**
         * Listed keys the user's status has no getter for on 454's builds, so the list takes them from the
         * profile screen's answer alone and names them as not sent when it lacks them.
         */
        val SCREEN_ONLY_FLAGS = setOf("is_supervised_by_viewer", "is_guardian_of_viewer")

        const val BINDER = "Lfixture/ProfileBinder;"
        const val HOLDER = "Lfixture/ProfileHolder;"
        const val HEADER = "Lfixture/ProfileHeader;"
        const val SLOT = "Lfixture/Slot;"
        const val TRACE = "Lfixture/Trace;"
        const val DUMP = "Lfixture/RelationshipDump;"
        const val FLOW = "Lfixture/AnswerFlow;"
        const val ANSWER = "Lfixture/ScreenAnswer;"
        const val TREE_HOLDER = "Lfixture/TreeHolder;"
        const val TREE = "Lfixture/Tree;"

        /** The live data the view model keeps the profile's user in (UserDetailViewModel's A0P on every 460 build). */
        const val LIVE = "Lfixture/UserLive;"

        /** The live data's value, the holder the profile's user sits in. */
        const val USER_HOLDER = "Lfixture/UserHolder;"

        /** The object the user model keeps the values its refresh copies out of its tree in. */
        const val USER_VALUES = "Lfixture/UserValues;"

        /** The getter the patch writes for the friendship status the user holds. */
        val HELD_FRIENDSHIP = "$USER->$HELD_GETTER_PREFIX$FRIENDSHIP_STATUS_KEY()$RELATIONSHIP"

        /** The client string every 460 build's options sheet hands the sheet. The patch copies whichever it reads. */
        const val CLIENT = "ig4a-instagram-schema"

        /** The options sheet's fragment type on every 460 build, 0xcd0b11e1. */
        const val SHEET_TYPE = -854912543

        /**
         * The classes the patch reads, shaped as on 460: a static binder that begins a trace section
         * named [traceName] and takes the header. A profile with a name reads the pronouns slot before
         * checking for pronouns, shows it when there are some, and otherwise lands on the slot being
         * hidden (or, without [checkHides], on nothing of the kind), while a profile with no name reads
         * the slot again and hides it (unless not [hides]). The header's view model keeps the user in
         * its live data ([viewModelClasses]), and the user holds followed_by (or [key] in its place)
         * and its friendship status ([heldUserRefresh]) and hashes its ID inline. The view model also
         * keeps the screen's answer, which the profile fragment's getter answers and [sheets] options
         * sheets read as Instagram's does, with a client it loads as a string or, without
         * [clientKnown], gets from a call the patch can't read.
         */
        fun standIns(
            traceName: String = BIND_FULL_NAME,
            hides: Boolean = true,
            key: String = FOLLOWED_BY,
            keepsUser: Boolean = true,
            dumped: Boolean = true,
            dumpsFollowing: Boolean = true,
            sheets: Int = 1,
            clientKnown: Boolean = true,
            checkHides: Boolean = true,
            landingMove: Int? = null,
        ): List<ClassDef> {
            val hide = if (hides) {
                """
                    iget-object v1, p1, $HOLDER->pronouns:$SLOT
                    invoke-interface { v1, v4 }, $SLOT->setVisibility(I)V
                """
            } else {
                ""
            }
            // Where the pronouns check lands: the hide, or a move of the visibility into a register first (every 460 build).
            val namedHide = when {
                !checkHides -> "nop"
                landingMove != null -> """
                    move v$landingMove, v4
                    invoke-interface { v1, v$landingMove }, $SLOT->setVisibility(I)V
                """
                else -> "invoke-interface { v1, v4 }, $SLOT->setVisibility(I)V"
            }
            val bindBody = """
                const-string v0, "$traceName"
                invoke-static { v0 }, $TRACE->begin(Ljava/lang/String;)V
                const/16 v4, 0x8
                if-eqz p0, :nameless
                const/4 v3, 0x0
                iget-object v1, p1, $HOLDER->pronouns:$SLOT
                if-eqz p2, :no_pronouns
                invoke-interface { v1 }, $SLOT->getView()Landroid/view/View;
                move-result-object v2
                check-cast v2, Landroid/widget/TextView;
                invoke-virtual { v2, p2 }, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V
                invoke-interface { v1, v3 }, $SLOT->setVisibility(I)V
                goto :done
                :no_pronouns
                $namedHide
                goto :done
                :nameless
                $hide
                :done
                invoke-static { v0 }, $TRACE->begin(Ljava/lang/String;)V
                return-void
            """
            val bind = method(BINDER, "bind", listOf(HEADER, HOLDER, "Ljava/lang/String;"), "V", 8, bindBody)
            val id = method(
                USER, "id", emptyList(), "Ljava/lang/String;", 2,
                """
                    iget-object v0, p0, $USER->id:Ljava/lang/String;
                    return-object v0
                """,
                static = false,
            )
            // Every 460 build's hashCode() runs the ID getter's code itself (A0D's on all four).
            val hash = method(
                USER, "hashCode", emptyList(), "I", 2,
                """
                    iget-object v0, p0, $USER->id:Ljava/lang/String;
                    invoke-virtual { v0 }, Ljava/lang/String;->hashCode()I
                    move-result v0
                    return v0
                """,
                static = false,
            )
            val viewer = method(
                USER_SESSION, "getUserId", emptyList(), "Ljava/lang/String;", 2,
                """
                    const/4 v0, 0x0
                    return-object v0
                """,
                static = false,
            )
            // The status's dump: each key, then the status asked for it.
            val dump = method(
                DUMP, "dump", listOf(RELATIONSHIP), "V", 2,
                """
                    const-string v0, "${if (dumpsFollowing) FOLLOWING else "is_bestie"}"
                    invoke-interface { p0 }, $RELATIONSHIP->following()Ljava/lang/Boolean;
                    move-result-object v0
                    const-string v0, "$FOLLOWED_BY"
                    invoke-interface { p0 }, $RELATIONSHIP->followedBy()Ljava/lang/Boolean;
                    move-result-object v0
                    const-string v0, "muting"
                    invoke-interface { p0 }, $RELATIONSHIP->muting()Ljava/lang/Boolean;
                    move-result-object v0
                    const-string v0, "is_private"
                    invoke-interface { p0 }, $RELATIONSHIP->muting()Ljava/lang/Boolean;
                    move-result-object v0
                    const-string v0, "is_private"
                    invoke-interface { p0 }, $RELATIONSHIP->followedBy()Ljava/lang/Boolean;
                    move-result-object v0
                    return-void
                """,
            )
            // The profile fragment's getter of the screen's answer, as UserDetailFragment.A11() on every 460 build.
            val answer = method(
                PROFILE_FRAGMENT, "answer", emptyList(), ANSWER, 2,
                """
                    iget-object v0, p0, $PROFILE_FRAGMENT->model:$VIEW_MODEL
                    if-eqz v0, :none
                    iget-object v0, v0, $VIEW_MODEL->screen:$FLOW
                    invoke-interface { v0 }, $FLOW->getValue()Ljava/lang/Object;
                    move-result-object v0
                    check-cast v0, $ANSWER
                    return-object v0
                    :none
                    const/4 v0, 0x0
                    return-object v0
                """,
                static = false,
            )
            // The options sheet's builder, as 0Anj.A01 on 386614099: Remove follower goes by what this reads.
            val client = if (clientKnown) {
                "const-string v3, \"$CLIENT\""
            } else {
                "invoke-static { }, Lfixture/Clients;->pick()Ljava/lang/String;\nmove-result-object v3"
            }
            val sheet = { type: String ->
                method(
                    type, "build", listOf(PROFILE_FRAGMENT), "V", 5,
                    """
                        $client
                        invoke-virtual { p0 }, $PROFILE_FRAGMENT->answer()$ANSWER
                        move-result-object v0
                        if-eqz v0, :done
                        iget-object v1, v0, $TREE_HOLDER->tree:$TREE
                        const v2, $SHEET_TYPE
                        invoke-interface { v1, v2 }, $TREE->fragment(I)$TREE
                        move-result-object v1
                        invoke-interface { v1, v3, v2 }, $TREE->typed(Ljava/lang/String;I)$TREE
                        move-result-object v1
                        const v2, ${FRIENDSHIP_STATUS_KEY.hashCode()}
                        invoke-interface { v1, v2 }, $TREE->tree(I)$TREE
                        move-result-object v1
                        if-eqz v1, :done
                        const v2, ${FOLLOWED_BY.hashCode()}
                        invoke-interface { v1, v2 }, $TREE->flag(I)Ljava/lang/Boolean;
                        move-result-object v1
                        :done
                        return-void
                    """,
                )
            }
            val sheetClasses = (1..sheets).map { index ->
                val type = "Lfixture/OptionsSheet$index;"
                classOf(type, emptyList(), listOf(sheet(type)))
            }
            return listOf(
                classOf(BINDER, emptyList(), listOf(bind)),
                classOf(HOLDER, listOf(field(HOLDER, "pronouns", SLOT)), emptyList()),
                classOf(HEADER, listOf(field(HEADER, "model", VIEW_MODEL), field(HEADER, "session", USER_SESSION)), emptyList()),
                classOf(USER, heldUserFields() + field(USER, "id", "Ljava/lang/String;"), listOf(heldUserRefresh(key), id, hash)),
                userValuesClass(),
                classOf(USER_SESSION, emptyList(), listOf(viewer)),
                classOf(DUMP, emptyList(), if (dumped) listOf(dump) else emptyList()),
                interfaceOf(SLOT, abstract(SLOT, "getView", emptyList(), "Landroid/view/View;"), abstract(SLOT, "setVisibility", listOf("I"), "V")),
                interfaceOf(
                    RELATIONSHIP,
                    abstract(RELATIONSHIP, "following", emptyList(), "Ljava/lang/Boolean;"),
                    abstract(RELATIONSHIP, "followedBy", emptyList(), "Ljava/lang/Boolean;"),
                    abstract(RELATIONSHIP, "muting", emptyList(), "Ljava/lang/Boolean;"),
                ),
                classOf(PROFILE_FRAGMENT, listOf(field(PROFILE_FRAGMENT, "model", VIEW_MODEL)), listOf(answer)),
                interfaceOf(FLOW, abstract(FLOW, "getValue", emptyList(), "Ljava/lang/Object;")),
                classOf(TREE_HOLDER, listOf(field(TREE_HOLDER, "tree", TREE)), emptyList()),
                classOf(ANSWER, emptyList(), emptyList(), superclass = TREE_HOLDER),
                interfaceOf(
                    TREE,
                    abstract(TREE, "fragment", listOf("I"), TREE),
                    abstract(TREE, "typed", listOf("Ljava/lang/String;", "I"), TREE),
                    abstract(TREE, "tree", listOf("I"), TREE),
                    abstract(TREE, "other", listOf("I"), TREE),
                    abstract(TREE, "flag", listOf("I"), "Ljava/lang/Boolean;"),
                ),
                ExtensionDex.classDef(FRIENDSHIP_STATUS),
            ) + viewModelClasses(listOf(field(VIEW_MODEL, "screen", FLOW)), keepsUser) + sheetClasses
        }

        /**
         * The view model keeping [fields] and, with [keepsUser], the profile's user as every 460 build
         * does: its static setter takes the user's holder and the view model, reads the user off the
         * holder and hands the holder to the live data the view model keeps (UserDetailViewModel.A02
         * reading 07h8.A01 on 386614099). Without [keepsUser] it has neither the setter nor the live data.
         */
        fun viewModelClasses(fields: List<ImmutableField>, keepsUser: Boolean = true): List<ClassDef> {
            if (!keepsUser) return listOf(classOf(VIEW_MODEL, fields, emptyList()))
            val setter = method(
                VIEW_MODEL, "setUser", listOf(USER_HOLDER, VIEW_MODEL), "V", 4,
                """
                    iget-object v0, p0, $USER_HOLDER->user:$USER
                    iget-object v1, p1, $VIEW_MODEL->live:$LIVE
                    invoke-interface { v1, p0 }, $LIVE->setValue(Ljava/lang/Object;)Z
                    return-void
                """,
            )
            return listOf(
                classOf(VIEW_MODEL, listOf(field(VIEW_MODEL, "live", LIVE)) + fields, listOf(setter)),
                interfaceOf(
                    LIVE,
                    abstract(LIVE, "getValue", emptyList(), "Ljava/lang/Object;"),
                    abstract(LIVE, "setValue", listOf("Ljava/lang/Object;"), "Z"),
                ),
                classOf(USER_HOLDER, listOf(field(USER_HOLDER, "user", USER)), emptyList()),
            )
        }

        /** The user model's holder of its values and its tree, as on every 460 build. */
        fun heldUserFields(): List<ImmutableField> = listOf(field(USER, "values", USER_VALUES), field(USER, "tree", LIVE_TREE))

        /** The holder of the user model's values: followed_by and the friendship status. */
        fun userValuesClass(): ClassDef = classOf(
            USER_VALUES,
            listOf(field(USER_VALUES, "followedBy", "Ljava/lang/Boolean;"), field(USER_VALUES, "friendship", RELATIONSHIP)),
            emptyList(),
        )

        /**
         * The user model's static refresh as on every 460 build: one case per field, each reading the
         * holder and the tree, asking the tree for the field's hash and writing the answer into the
         * holder. Here followed_by (or [key] in its place) and the friendship status.
         */
        fun heldUserRefresh(key: String = FOLLOWED_BY): Method = method(
            USER, "refresh", listOf(USER, "[I"), "V", 6,
            """
                iget-object v2, p0, $USER->values:$USER_VALUES
                iget-object v1, p0, $USER->tree:$LIVE_TREE
                const v0, ${key.hashCode()}
                invoke-virtual { v1, v0 }, $LIVE_TREE->getOptionalBooleanValueByHashCode(I)Ljava/lang/Boolean;
                move-result-object v0
                iput-object v0, v2, $USER_VALUES->followedBy:Ljava/lang/Boolean;
                iget-object v2, p0, $USER->values:$USER_VALUES
                iget-object v1, p0, $USER->tree:$LIVE_TREE
                const-class v3, $RELATIONSHIP
                const v0, ${FRIENDSHIP_STATUS_KEY.hashCode()}
                invoke-virtual { v1, v0, v3 }, $LIVE_TREE->getOptionalTreeValueByHashCode(ILjava/lang/Class;)Ljava/lang/Object;
                move-result-object v0
                check-cast v0, $RELATIONSHIP
                iput-object v0, v2, $USER_VALUES->friendship:$RELATIONSHIP
                return-void
            """,
        )

        private fun interfaceOf(type: String, vararg methods: Method): ClassDef = ImmutableClassDef(
            type, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value,
            "Ljava/lang/Object;", null, null, null, null, methods.toList(),
        )

        private fun method(
            type: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String,
            static: Boolean = true,
        ): Method {
            val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else AccessFlags.FINAL.value)
            return ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, body.trimIndent()) },
            )
        }

        private fun abstract(type: String, name: String, parameters: List<String>, returns: String) = ImmutableMethod(
            type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
            AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null,
        )

        private fun field(type: String, name: String, of: String) =
            ImmutableField(type, name, of, AccessFlags.PUBLIC.value, null, null, null)

        private fun classOf(
            type: String, fields: List<ImmutableField>, methods: List<Method>, superclass: String = "Ljava/lang/Object;",
        ): ClassDef = ImmutableClassDef(
            type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, superclass,
            null, null, null, fields, methods,
        )
    }
}
