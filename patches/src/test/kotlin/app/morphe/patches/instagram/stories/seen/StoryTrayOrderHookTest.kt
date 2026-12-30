/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seen

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.tray.WATCHED_TRAY_REFRESH
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The lists the reel store hands out for the tray (Home's top story row and the stories unit inside
 * the feed) go through StoryTrayOrder just before the store's methods return, after they let go of
 * the store, and nothing else of the store changes (#241).
 */
class StoryTrayOrderHookTest {
    /** The hook the patch calls and the stub it fills are in the extension the bundle ships, static. */
    @Test
    fun theHookAndTheStubAreInTheExtension() {
        val methods = ExtensionDex.classDef(STORY_TRAY_ORDER).methods
        val hook = methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == TRAY_ORDER.substringAfter("->") }
        assertTrue("the hook isn't public and static", AccessFlags.PUBLIC.isSet(hook.accessFlags) && AccessFlags.STATIC.isSet(hook.accessFlags))
        val stub = methods.single { it.name == "seen" }
        assertEquals(listOf(OBJECT, OBJECT), stub.parameterTypes.map(Any::toString))
        assertEquals("I", stub.returnType)
        assertTrue("the stub isn't static", AccessFlags.STATIC.isSet(stub.accessFlags))
    }

    /**
     * On each declared build the store's list for Home's top story row and its list for the feed's
     * stories unit are found alone, each hooked right before its one return, whose monitor-exit stays
     * ahead of the hook; the stub asks the reel's own check.
     */
    @Test
    fun eachDeclaredBuildOrdersTheTray() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        var builds = 0
        for (version in versions) {
            val fixtures = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } +
                Fixtures.otherBuilds().filter { it.parentFile.name.contains("-$version-") }
            for (bundle in fixtures) {
                val classes = trayClasses(bundle)
                val context = PatchContexts.of(classes)
                val rings = findStoryRings()
                val found = findStoryTray(rings.reelClass)
                assertEquals("${bundle.name}: the reel", rings.reelClass, found.reelClass)
                assertEquals("${bundle.name}: the top row's list, then the feed unit's", listOf(listOf("Z", "Z"), listOf(LIST)), found.sites.map { it.parameters })

                val store = classes.single { it.type == found.store }
                val befores = found.sites.map { site ->
                    store.methods.single { it.name == site.lister && it.parameterTypes.map(Any::toString) == site.parameters }
                }
                val top = befores.first()
                assertTrue("${bundle.name}: the top row's list isn't synchronized", AccessFlags.DECLARED_SYNCHRONIZED.isSet(top.accessFlags))
                assertTrue("${bundle.name}: the top row's list doesn't log an empty store", top.code().any { it.referenceText() == MAIN_TRAY_EMPTY })
                for ((site, before) in found.sites.zip(befores.map { it.code() })) {
                    assertEquals("${bundle.name} ${site.lister}: the monitor-exit", Opcode.MONITOR_EXIT, before[site.at - 1].opcode)
                    assertEquals("${bundle.name} ${site.lister}: the one return", 1, before.count { it.opcode == Opcode.RETURN_OBJECT })
                }

                orderStoryTray(found)

                fun shape(code: List<Instruction>) = code.filter { it.opcode != Opcode.NOP }.map {
                    (if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode) to it.referenceText()
                }
                for ((site, before) in found.sites.zip(befores.map { it.code() })) {
                    val at = "${bundle.name} ${site.lister}"
                    val after = context.mutableClassDefBy(found.store).methods.single {
                        it.name == site.lister && it.parameterTypes.map(Any::toString) == site.parameters
                    }.code()
                    val hooked = after.indexOfFirst { it.referenceText() == TRAY_ORDER }
                    assertTrue("$at: the hook isn't in the list's method", hooked > 0)
                    assertEquals("$at: the hook sits after the monitor-exit", Opcode.MONITOR_EXIT, after[hooked - 1].opcode)
                    assertEquals("$at: the answer is taken back", Opcode.MOVE_RESULT_OBJECT, after[hooked + 1].opcode)
                    assertEquals("$at: the answer goes to the register returned", site.result, (after[hooked + 1] as OneRegisterInstruction).registerA)
                    // 460's list for the feed's stories unit says it returns an ArrayList, so the answer is one there.
                    val cast = if (site.returns == ARRAY_LIST) 1 else 0
                    assertEquals("$at: the return type", befores[found.sites.indexOf(site)].returnType, site.returns)
                    if (cast == 1) {
                        assertEquals("$at: the answer is cast", Opcode.CHECK_CAST, after[hooked + 2].opcode)
                        assertEquals("$at: to what the method returns", ARRAY_LIST, after[hooked + 2].referenceText())
                        assertEquals("$at: in its own register", site.result, (after[hooked + 2] as OneRegisterInstruction).registerA)
                    }
                    assertEquals("$at: the answer is returned", Opcode.RETURN_OBJECT, after[hooked + 2 + cast].opcode)
                    assertEquals("$at: the hook's registers", listOf(site.result, site.self), (after[hooked] as FiveRegisterInstruction).registers())
                    assertEquals("$at: the rest of the method", shape(before), shape(after).filterIndexed { i, _ -> i !in hooked..hooked + 1 + cast })
                }
                // #1271: the row's controller draws the row from the store's own copy too, as Home's view is
                // made and behind a server flag as a tray read back from the phone comes in. Each read's
                // answer goes through the hook right after its move-result-object.
                assertEquals("${bundle.name}: the controller's reads of the store's copy", 2, found.reads.size)
                // What the DexDiff rules for these reads pick: the controller's one instance ()V method and
                // its one static (controller, boolean, boolean) method making an instance call to a
                // no-argument ArrayList method of Instagram's.
                val noArgList = Regex("""LX/[^;]+;->[^(]+\(\)Ljava/util/ArrayList;""")
                val controller = classes.single { it.type == found.reads.first().owner }
                val callers = controller.methods.filter { method ->
                    method.code().any { it.opcode != Opcode.INVOKE_STATIC && it.opcode != Opcode.INVOKE_STATIC_RANGE && noArgList.matches(it.referenceText().orEmpty()) }
                }
                assertEquals("${bundle.name}: the methods the contract rules name", found.reads.map { it.method }.sorted(), callers.map { it.name }.sorted())
                val static = callers.single { AccessFlags.STATIC.isSet(it.accessFlags) }
                assertEquals("${bundle.name}: the refresh's shape", listOf(controller.type, "Z", "Z"), static.parameterTypes.map(Any::toString))
                assertEquals("${bundle.name}: the view's draw's shape", emptyList<String>(), callers.single { it != static }.parameterTypes.map(Any::toString))
                assertEquals("${bundle.name}: both return nothing", listOf("V", "V"), callers.map { it.returnType })
                for (read in found.reads) {
                    val at = "${bundle.name} ${read.owner}->${read.method}"
                    fun ofRead(method: Method) = method.name == read.method && method.parameterTypes.map(Any::toString) == read.parameters
                    val before = classes.single { it.type == read.owner }.methods.single(::ofRead).code()
                    val copy = before[read.at].referenceText()!!
                    assertTrue("$at: reads the store's copy, not $copy", copy.startsWith("${found.store}->") && copy.endsWith("()$ARRAY_LIST"))
                    assertTrue("$at: the store's own list for the top row reads the same copy", befores.first().code().any { it.referenceText() == copy })
                    val after = context.mutableClassDefBy(read.owner).methods.single(::ofRead).code()
                    val hooked = read.at + 2
                    assertEquals("$at: the read", copy, after[read.at].referenceText())
                    assertEquals("$at: its answer taken", read.result, (after[read.at + 1] as OneRegisterInstruction).registerA)
                    assertEquals("$at: the hook right after", TRAY_ORDER, after[hooked].referenceText())
                    assertEquals("$at: with the copy and the store", listOf(read.result, read.store), (after[hooked] as FiveRegisterInstruction).registers())
                    assertEquals("$at: the answer is taken back", Opcode.MOVE_RESULT_OBJECT, after[hooked + 1].opcode)
                    assertEquals("$at: into the copy's register", read.result, (after[hooked + 1] as OneRegisterInstruction).registerA)
                    assertEquals("$at: as the ArrayList it was", ARRAY_LIST, after[hooked + 2].referenceText())
                    assertEquals("$at: the rest of the method", shape(before), shape(after.filterIndexed { i, _ -> i !in hooked..hooked + 2 }))
                }
                assertEquals("${bundle.name}: one call of the hook per list and read", 2 + found.reads.size, context.calls(TRAY_ORDER))

                // A tray response is told once, right before the store's call taking the request, with
                // the very register that call is handed the request in (#377). Before it, since the store
                // hands Home the new tray on its way through (#241).
                val response = found.response!!
                fun ofTheResponse(method: Method) = method.name == response.method && method.parameterTypes.map(Any::toString) == response.parameters
                val responseBefore = classes.single { it.type == response.manager }.methods.single(::ofTheResponse).code()
                val responseAfter = context.mutableClassDefBy(response.manager).methods.single(::ofTheResponse).code()
                val told = responseAfter.indexOfFirst { it.referenceText() == TRAY_RESPONDED }
                assertEquals("${bundle.name}: a response is told once", 1, context.calls(TRAY_RESPONDED))
                assertEquals("${bundle.name}: told where it was found", response.at, told)
                val tell = responseAfter[told] as RegisterRangeInstruction
                assertEquals("${bundle.name}: told the request alone", listOf(response.request, 1), listOf(tell.startRegister, tell.registerCount))
                val stored = responseAfter[told + 1]
                val storedCall = (stored as ReferenceInstruction).reference as MethodReference
                assertEquals("${bundle.name}: the store's call comes right after", found.store, storedCall.definingClass)
                val requestAt = storedCall.parameterTypes.map(Any::toString).indexOf(response.parameters.first())
                assertTrue("${bundle.name}: the store's call takes the request", requestAt >= 0)
                (stored as? RegisterRangeInstruction)?.let {
                    assertEquals("${bundle.name}: the request's register", it.startRegister + 1 + requestAt, response.request)
                }
                val responseShape = shape(responseAfter)
                val tellAt = responseShape.indexOfFirst { it.second == TRAY_RESPONDED }
                assertEquals("${bundle.name}: the rest of the method", shape(responseBefore), responseShape.filterIndexed { i, _ -> i != tellAt })

                val bridge = context.mutableClassDefBy(STORY_TRAY_ORDER).methods.single { it.name == "seen" }
                val stub = bridge.code()
                assertTrue("${bundle.name}: the bridge needs three locals beside its parameters", bridge.implementation!!.registerCount >= 5)
                val references = stub.mapNotNull { it.referenceText() }
                for (required in listOf("${found.store}->${found.sessionField}:$USER_SESSION", found.identity.kind.toString(),
                        found.identity.owner.toString(), found.identity.userId.toString(), found.identity.sessionId.toString(),
                        found.identity.reelId.toString(), "Ljava/lang/Enum;->name()Ljava/lang/String;", "USER_REEL", "add_to_story")) {
                    assertTrue("${bundle.name}: the identity bridge omits $required", required in references)
                }
                val nativeSeen = stub.indexOfFirst { it.referenceText() == "${found.reelClass}->${found.seenCheck}(${USER_SESSION})Z" }
                assertTrue("${bundle.name}: native seen must follow every identity read", nativeSeen > 0 &&
                    listOf(found.identity.owner, found.identity.userId, found.identity.sessionId, found.identity.reelId).all { read ->
                        stub.indexOfFirst { it.referenceText() == read.toString() } in 0 until nativeSeen
                    })
                assertEquals("${bundle.name}: native seen is read once", 1, stub.count { it.referenceText() == "${found.reelClass}->${found.seenCheck}(${USER_SESSION})Z" })

                // A highlight rewind's tile never has a seen time, and counted as new it jumps the watched stories (#241).
                val rewindPrefix = stub.indexOfFirst { it.referenceText() == "highlightRewind:" }
                assertTrue("${bundle.name}: a rewind is told apart before native seen", rewindPrefix in 0 until nativeSeen)
                assertEquals("${bundle.name}: by its id's prefix", "Ljava/lang/String;->startsWith(Ljava/lang/String;)Z", stub[rewindPrefix + 1].referenceText())
                val rewindBranch = stub[rewindPrefix + 3] as OffsetInstruction
                val specialAt = stub.indexOfFirst { it.referenceText() == "add_to_story" }
                val specialBranch = stub[specialAt + 3] as OffsetInstruction
                assertEquals("${bundle.name}: a rewind is left in its slot like the other special tiles",
                        branchTarget(stub, specialAt + 3, specialBranch), branchTarget(stub, rewindPrefix + 3, rewindBranch))

                // #1271: a story the server adds past the row's divider can come with no kind, or one
                // Instagram doesn't know. It counts as an ordinary story when its id is its account's.
                assertTrue("${bundle.name}: an unknown kind is told apart", "UNRECOGNIZED" in references)
                val kindAt = stub.indexOfFirst { it.referenceText() == found.identity.kind.toString() }
                val noKind = (kindAt + 1 until stub.size).first { stub[it].opcode == Opcode.IF_EQZ }
                val reelIdAt = stub.indexOfFirst { it.referenceText() == found.identity.reelId.toString() }
                assertEquals("${bundle.name}: a reel with no kind goes on to its id, not to its slot",
                    stub.take(reelIdAt).sumOf { it.codeUnits }, branchTarget(stub, noKind, stub[noKind] as OffsetInstruction))
                val userIdAt = stub.indexOfFirst { it.referenceText() == found.identity.userId.toString() }
                val idRegister = (stub[reelIdAt + 1] as OneRegisterInstruction).registerA
                val userIdRegister = (stub[userIdAt + 1] as OneRegisterInstruction).registerA
                assertTrue("${bundle.name}: such a reel's id is held to its account's user ID before native seen",
                    (userIdAt until nativeSeen).any { at ->
                        stub[at].referenceText() == "Ljava/lang/String;->equals(Ljava/lang/Object;)Z" &&
                            (stub[at] as FiveRegisterInstruction).registers() == listOf(userIdRegister, idRegister)
                    })

                checked += version
                builds++
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        assertEquals("a retained build has no fixture", Fixtures.BUILDS, builds)
    }

    /** A build whose reel store isn't there is refused, saying so. */
    @Test
    fun aBuildWithoutTheStoreFails() {
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val classes = trayClasses(bundle)
                val trimmed = PatchContexts.of(classes.filter { it.type != storeOf(classes) })
                val refusal = assertThrows(PatchException::class.java) { findStoryTray(findStoryRings().reelClass) }
                assertTrue(refusal.message, "found 0" in refusal.message!!)
            }
        }
    }

    /**
     * A store without the list for Home's top story row is refused rather than patched with only
     * the feed unit's list ordered, which left the top row in the server's order (#241).
     */
    @Test
    fun aStoreWithoutTheTopRowsListFails() {
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val classes = trayClasses(bundle)
                val store = storeOf(classes)
                val trimmed = PatchContexts.of(classes.map { classDef ->
                    if (classDef.type != store) return@map classDef
                    ImmutableClassDef(
                        classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                        classDef.annotations, classDef.fields,
                        classDef.methods.filterNot { method -> method.code().any { it.referenceText() == MAIN_TRAY_EMPTY } },
                    )
                })
                val refusal = assertThrows(PatchException::class.java) { findStoryTray(findStoryRings().reelClass) }
                assertTrue(refusal.message, "top story row" in refusal.message!! && "found 0" in refusal.message!!)
            }
        }
    }

    /**
     * A build whose tray response can't be found is refused for the tray's own hook: its places would
     * never be forgotten, so a pull to refresh wouldn't sort the row (#377). A request that doesn't
     * name its reason is refused too, for the same reason.
     */
    @Test
    fun aTrayResponseThatCantBeReadFailsBeforeAnyListIsHooked() {
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val classes = trayClasses(bundle)
                val original = PatchContexts.of(classes)
                val found = findStoryTray(findStoryRings().reelClass).response!!
                val cases = listOf(
                    "found 0" to classes.map { classDef ->
                        if (classDef.type != found.manager) classDef else ImmutableClassDef(
                            classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                            classDef.annotations, classDef.fields, classDef.methods.filterNot { it.name == found.method },
                        )
                    },
                    "doesn't name its reason" to classes.map { classDef ->
                        if (classDef.type != found.parameters.first()) classDef else ImmutableClassDef(
                            classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                            classDef.annotations, classDef.fields, classDef.methods.filterNot { it.name == "toString" },
                        )
                    },
                )
                for ((expected, trimmed) in cases) {
                    val context = PatchContexts.of(trimmed)
                    val reel = findStoryRings().reelClass
                    val refusal = assertThrows(PatchException::class.java) { findStoryTray(reel) }
                    assertTrue(refusal.message, expected in refusal.message!!)
                    assertEquals("a refusal must not hook a list", 0, context.calls(TRAY_ORDER))
                }
            }
        }
    }

    @Test
    fun missingIdentityReadersRefuseBeforeAnyListIsHooked() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val classes = trayClasses(bundle)
        val original = PatchContexts.of(classes)
        val found = findStoryTray(findStoryRings().reelClass)
        val missing = mutableListOf(classes.filter { it.type != found.identity.kind.type })
        for (reader in listOf(found.identity.owner, found.identity.userId, found.identity.sessionId, found.identity.reelId)) {
            missing += classes.map { classDef ->
                if (classDef.type != reader.definingClass) classDef else ImmutableClassDef(
                    classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                    classDef.annotations, classDef.fields, classDef.methods.filterNot { it.name == reader.name },
                )
            }
        }
        for (trimmed in missing) {
            val context = PatchContexts.of(trimmed)
            assertThrows(PatchException::class.java) { findStoryTray(findStoryRings().reelClass) }
            assertEquals("an identity refusal must not install a partial hook", 0, context.calls(TRAY_ORDER))
        }
    }

    private fun storeOf(classes: List<ClassDef>): String {
        val context = PatchContexts.of(classes)
        val reel = findStoryRings().reelClass
        return findStoryTray(reel).store
    }

    /**
     * The classes the finders read on [bundle]: those the ring finder reads, the reel store (the
     * class holding the list method the tray finder looks for) and the extension's classes.
     */
    internal fun trayClasses(bundle: File): List<ClassDef> {
        val stores = FixtureDex.classesHolding(bundle, LOCAL_SEEN_STORE)
        val state = stores.flatMap { it.methods }.single {
            it.name == "<init>" && it.parameterTypes.size == 2 && it.parameterTypes[0].toString() == USER_SESSION
        }.parameterTypes[1].toString()
        val stateClass = FixtureDex.classes(bundle, setOf(state)).getValue(state)
        val stateWrite = stateClass.methods.single {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(state, STRING, "J")
        }.key()
        // The reel's write calls the store's write of a reel's time, which calls the state's own
        // forward-only write, which calls the static one (A0q, the store's A05 and the state's A04 on 386614099).
        val stateWriters = callersOf(bundle, stateWrite)
        val forwards = stateWriters.filter { it.definingClass == state && it.parameterTypes.map(Any::toString) == listOf(STRING, "J") }
        val forwardWriters = forwards.flatMap { callersOf(bundle, it.key()) }
        val storeWrites = (stateWriters + forwardWriters).filter { method ->
            stores.any { it.type == method.definingClass } && method.parameterTypes.map(Any::toString) == listOf(STRING, "J")
        }
        val writers = stateWriters + forwardWriters + storeWrites.flatMap { callersOf(bundle, it.key()) }
        val reelWrite = writers.single {
            it.definingClass != state && stores.none { store -> store.type == it.definingClass } &&
                it.parameterTypes.map(Any::toString) == listOf(USER_SESSION, "J")
        }.key()
        val reelWriters = callersOf(bundle, reelWrite)
        val reel = reelWrite.substringBefore("->")
        val trayStores = FixtureDex.methodsWhere(bundle, { true }) { method -> isListMethod(method, reel) }.map { it.definingClass }.toSet()
        val identityTypes = FixtureDex.classes(bundle, setOf(reel)).getValue(reel).fields
            .map { it.type }.filter { it.startsWith("L") } + listOf(FixtureDex.models(bundle).user, USER_SESSION)
        val responses = (FixtureDex.classesLoading(bundle, TRAY_RESPONSE_LOG) + FixtureDex.classesLoading(bundle, TRAY_REQUEST_TEXT)).map { it.type }
        // The row's controller, which reads the store's own copy of the row too (#1271).
        val controllers = FixtureDex.classesLoading(bundle, WATCHED_TRAY_REFRESH).map { it.type }
        val types = (stores.map { it.type } + state + writers.map { it.definingClass } + reelWriters.map { it.definingClass } + trayStores + identityTypes + responses +
            controllers + STORY_VIEWER).toSet()
        return (
            FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, types).values) +
                ExtensionDex.classDef(STORY_SEEN_RINGS) + ExtensionDex.classDef(STORY_TRAY_ORDER)
            ).map { ImmutableClassDef.of(it) }.distinctBy { it.type }
    }

    /** A cheap look for the store's list method: public, a list in and a list or an ArrayList out, with a monitor and a call of the reel's seen check somewhere in its class. */
    private fun isListMethod(method: Method, reel: String): Boolean {
        if (AccessFlags.STATIC.isSet(method.accessFlags) || !AccessFlags.PUBLIC.isSet(method.accessFlags)) return false
        if (method.returnType !in setOf(LIST, ARRAY_LIST) || method.parameterTypes.map(Any::toString) != listOf(LIST)) return false
        val code = method.code()
        if (code.none { it.opcode == Opcode.MONITOR_ENTER }) return false
        return code.any {
            val call = (it as? ReferenceInstruction)?.reference as? MethodReference
            it.opcode == Opcode.INVOKE_DIRECT && call?.definingClass == method.definingClass && call.returnType == "Ljava/util/ArrayList;"
        } && reel.isNotEmpty()
    }

    private fun callersOf(bundle: File, key: String): List<Method> =
        FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == key } }) { method ->
            method.code().any { it.referenceText() == key }
        }


    /** Calls in Instagram's own classes (the extension's are left out). */
    internal fun app.morphe.patcher.patch.BytecodePatchContext.calls(reference: String): Int {
        var count = 0
        classDefForEach { classDef ->
            if (!classDef.type.startsWith("Lapp/hushgram/")) classDef.methods.forEach { method -> count += method.code().count { it.referenceText() == reference } }
        }
        return count
    }

    private fun FiveRegisterInstruction.registers(): List<Int> =
        listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)

    private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    /** The code address the [branch] at [index] of [code] lands on. */
    private fun branchTarget(code: List<Instruction>, index: Int, branch: OffsetInstruction): Int =
        code.take(index).sumOf { it.codeUnits } + branch.codeOffset

    internal fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    internal fun Instruction.referenceText(): String? = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is StringReference -> reference.string
        else -> reference?.toString()
    }

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
        const val STRING = "Ljava/lang/String;"
        const val LIST = "Ljava/util/List;"
        const val ARRAY_LIST = "Ljava/util/ArrayList;"
        const val MAIN_TRAY_EMPTY = "main feed tray reels is empty"
    }
}
