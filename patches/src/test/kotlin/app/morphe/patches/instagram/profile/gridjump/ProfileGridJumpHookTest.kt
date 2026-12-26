/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.gridjump

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.download.profile.profileBarFills
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.profile.postslist.FRAGMENT
import app.morphe.patches.instagram.profile.postslist.GRID_CELL
import app.morphe.patches.instagram.profile.postslist.POSTS_LIST
import app.morphe.patches.instagram.profile.postslist.PROFILE_MEDIA_TAB
import app.morphe.patches.instagram.profile.postslist.PROFILE_TAB_CONTROLLER
import app.morphe.patches.instagram.profile.threads.PROFILE_ACTION_BAR
import app.morphe.patches.instagram.profile.threads.USER_DETAIL
import app.morphe.patches.instagram.reels.origin.RECYCLER_VIEW
import app.morphe.patches.instagram.reels.origin.USER_KEY
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Jump a profile's posts to a date (#498): the profile's load asks the extension first thing whether a
 * page takes the jump's route, that route's request can have its path swapped, and the stub reaches
 * the same reload Instagram's tab switch makes.
 */
class ProfileGridJumpHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(GRID_JUMP).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$GRID_JUMP->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(JUMP_RESUMED, JUMP_BOUND, JUMP_REST_MAX_ID, JUMP_REST_PATH, JUMP_REELS_RESUMED)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    /** A Reels tab without the one grid the extension drags is refused, before the posts' hooks go in either (#1007). */
    @Test
    fun aReelsTabWithoutItsGridIsRefused() {
        val bundle = declaredBundles().first()
        val classes = load(bundle) + ExtensionDex.classDef(GRID_JUMP) + ExtensionDex.classDef(POSTS_LIST)
        val tab = PatchContexts.of(classes).let { _ -> findGridJump() }.reelsResume.definingClass
        val gridless = classes.map { classDef ->
            if (classDef.type != tab) classDef else ImmutableClassDef(
                classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                classDef.annotations, classDef.fields.filter { it.type != RECYCLER_VIEW }, classDef.methods,
            )
        }
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(gridless).let { _ -> findGridJump() } }
        assertTrue(refused.message, refused.message!!.contains("0 RecyclerView fields"))
    }

    /**
     * Find the reel you came from puts its call first in the same onResume. Gone in first, it stays
     * first, and the jump's call still goes right after the super call, read again on the code as it
     * stands.
     */
    @Test
    fun findTheReelsCallStaysFirst() {
        val bundle = declaredBundles().first()
        val context = PatchContexts.of(load(bundle) + ExtensionDex.classDef(GRID_JUMP) + ExtensionDex.classDef(POSTS_LIST))
        val site = findGridJump()
        val resume = { context.mutableClassDefBy(site.reelsResume.definingClass).methods.single { it.id() == site.reelsResume.id() } }
        resume().addInstructions(0, "invoke-static/range { p0 .. p0 }, $FIND_THE_REEL")
        val superCall = resume().code().indexOfFirst { it.opcode == Opcode.INVOKE_SUPER && it.referenceText()?.endsWith(";->onResume()V") == true }

        applyGridJump(site)

        val code = resume().code()
        assertEquals("${bundle.name}: Find the reel stays first", FIND_THE_REEL, code[0].referenceText())
        assertEquals("${bundle.name}: the jump's call right after the super call", listOf(superCall + 1),
            code.indices.filter { code[it].referenceText() == JUMP_REELS_RESUMED })
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks for the Reels tab's hook is, on each declared
     * build, the onResume the patch hooks and nothing else: the one instance ()V method of the APK
     * loading ClipsProfileTabFragment.onResume, directly or from a pool, and calling an onResume.
     */
    @Test
    fun theContractRulePicksTheReelsTabsResumeAlone() {
        for (bundle in declaredBundles()) {
            val classes = load(bundle) + ExtensionDex.classDef(GRID_JUMP) + ExtensionDex.classDef(POSTS_LIST)
            val hooked = PatchContexts.of(classes).let { _ -> findGridJump() }.reelsResume.id()
            val loading = FixtureDex.classesLoading(bundle, REELS_RESUME_STRING)
            val byType = loading.associateBy { it.type }
            val picked = loading.flatMap { it.methods }.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == "V" &&
                    method.code().any { it.opcode != Opcode.INVOKE_STATIC && it.opcode != Opcode.INVOKE_STATIC_RANGE && it.callsResume() } &&
                    FixtureDex.loads(method, REELS_RESUME_STRING, byType)
            }.map { it.id() }
            assertEquals("${bundle.name}: the rule picks the hooked onResume alone", listOf(hooked), picked)
        }
    }

    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(ExtensionDex.classDef(GRID_JUMP))).let { _ -> findGridJump() } }
        assertTrue(refused.message, refused.message!!.contains(REST_SOURCE))
    }

    @Test
    fun eachDeclaredBuildHooksTheRequestTheTabsAndTheBar() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHooksThemToo() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    private fun hooks(bundle: File, label: String) {
        val context = PatchContexts.of(load(bundle) + ExtensionDex.classDef(GRID_JUMP) + ExtensionDex.classDef(POSTS_LIST))
        val site = findGridJump()
        val rest = site.rest

        // What the request takes and what the load is, as the methods declare them.
        assertEquals(
            "$label: the request takes the session, the user's id and the cursor",
            listOf("Lcom/instagram/common/session/UserSession;", "Ljava/lang/String;", "Ljava/lang/String;"),
            rest.request.parameterTypes.map { it.toString() },
        )
        // Pull and first page up to 457, and a third flag after them from 458. The screen's call passes as many.
        val flags = rest.entry.parameterTypes.drop(3).map { it.toString() }
        assertEquals("$label: the load takes a count", "I", rest.entry.parameterTypes[2].toString())
        assertTrue("$label: then two or three flags, not $flags", flags.size in 2..3 && flags.all { it == "Z" })
        assertEquals("$label: the screen's call takes the feed and as many flags", flags, site.load.parameterTypes.drop(1).map { it.toString() })
        assertEquals("$label: the fetch takes the first two", listOf("Z", "Z"), rest.fetch.parameterTypes.drop(2).map { it.toString() })
        assertEquals("$label: the fetch is the load's own", rest.entry.definingClass, rest.fetch.definingClass)

        val entry = { context.mutableClassDefBy(rest.entry.definingClass).methods.single { it.name == rest.entry.name && it.parameterTypes == rest.entry.parameterTypes } }
        val request = { context.mutableClassDefBy(rest.request.definingClass).methods.single { it.name == rest.request.name && it.parameterTypes == rest.request.parameterTypes } }
        val resume = { context.mutableClassDefBy(PROFILE_MEDIA_TAB).methods.single { it.name == "onResume" && it.parameterTypes.isEmpty() } }
        val binder = { context.mutableClassDefBy(PROFILE_ACTION_BAR).methods.single { it.name == site.bar.name && it.parameterTypes == site.bar.parameterTypes } }
        val reelsResume = { context.mutableClassDefBy(site.reelsResume.definingClass).methods.single { it.id() == site.reelsResume.id() } }
        val entryBefore = NeutralNativePath(entry())
        val requestBefore = NeutralNativePath(request())
        val resumeBefore = NeutralNativePath(resume())
        val binderBefore = NeutralNativePath(binder())
        val reelsBefore = NeutralNativePath(reelsResume())
        val superCall = resume().code().indexOfFirst { it.opcode == Opcode.INVOKE_SUPER && it.referenceText()?.endsWith(";->onResume()V") == true }
        val reelsSuperCall = reelsResume().code().indexOfFirst { it.opcode == Opcode.INVOKE_SUPER && it.referenceText()?.endsWith(";->onResume()V") == true }
        assertTrue("$label: the Reels tab isn't the posts tab", site.reelsResume.definingClass != PROFILE_MEDIA_TAB)
        assertTrue("$label: the Reels tab's onResume calls super.onResume()", reelsSuperCall >= 0)
        val fill = binder().profileBarFills().single()

        applyGridJump(site)

        val steps = entry().code()
        assertEquals(
            "$label: the load asks the extension first, and takes the route only on its answer",
            listOf(
                Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16,
                Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.CHECK_CAST, Opcode.IGET_OBJECT,
                Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.IGET_OBJECT, Opcode.IGET_OBJECT,
                Opcode.CONST_4, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.MOVE_FROM16,
                Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ,
                Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_FROM16,
                Opcode.INVOKE_DIRECT, Opcode.RETURN_VOID, Opcode.NOP,
            ),
            steps.take(ENTRY_HOOK_SIZE).map { it.opcode },
        )
        assertEquals("$label: the user's id", rest.userId.toString(), steps[6].referenceText())
        assertEquals("$label: the tab's paging state", rest.state.toString(), steps[7].referenceText())
        assertEquals("$label: its cursor", rest.cursor.toString(), steps[10].referenceText())
        assertEquals("$label: whether it's free", rest.free.toString(), steps[12].referenceText())
        val asked = steps[12] as FiveRegisterInstruction
        assertEquals(
            "$label: the free check gets the state and the false for each of its flags",
            listOf(3) + List(rest.free.parameterTypes.size) { 6 },
            listOf(asked.registerC, asked.registerD, asked.registerE).take(asked.registerCount),
        )
        assertEquals("$label: the hook", JUMP_REST_MAX_ID, steps[15].referenceText())
        assertEquals("$label: the hook once", 1, steps.count { it.referenceText() == JUMP_REST_MAX_ID })
        assertEquals("$label: the request", rest.request.toString(), steps[19].referenceText())
        assertEquals("$label: the fetch", rest.fetch.toString(), steps[22].referenceText())
        assertTrue("$label: both turn-downs land on Instagram's route", ENTRY_HOOK_SIZE - 1 in entry().jumpTargets())
        entryBefore.assertPreserved(label, entry(), (0 until ENTRY_HOOK_SIZE).toSet())

        val path = request().code()
        val pathHooks = path.indices.filter { path[it].referenceText() == JUMP_REST_PATH }
        assertEquals("$label: the path goes to the extension right where it's loaded", listOf(rest.pathAt), pathHooks)
        assertEquals("$label: the path's register", listOf(rest.pathRegister), path[rest.pathAt].arguments())
        assertEquals("$label: and comes back", Opcode.MOVE_RESULT_OBJECT, path[rest.pathAt + 1].opcode)
        requestBefore.assertPreserved(label, request(), setOf(rest.pathAt, rest.pathAt + 1))

        val tab = resume().code()
        val tabHooks = tab.indices.filter { tab[it].referenceText() == JUMP_RESUMED }
        assertEquals("$label: the tab goes to the extension right after its super call", listOf(superCall + 1), tabHooks)
        assertEquals("$label: not first, where Profile posts as a list goes", true, tabHooks.single() > 0)
        resumeBefore.assertPreserved(label, resume(), setOf(superCall + 1))

        val reels = reelsResume().code()
        val reelsHooks = reels.indices.filter { reels[it].referenceText() == JUMP_REELS_RESUMED }
        assertEquals("$label: the Reels tab goes to the extension right after its super call", listOf(reelsSuperCall + 1), reelsHooks)
        assertEquals("$label: not first, where Find the reel you came from goes", true, reelsHooks.single() > 0)
        assertEquals("$label: handing it the tab", listOf(reelsResume().implementation!!.registerCount - 1), reels[reelsHooks.single()].arguments())
        reelsBefore.assertPreserved(label, reelsResume(), setOf(reelsSuperCall + 1))

        val bar = binder().code()
        val barHooks = bar.indices.filter { bar[it].referenceText() == JUMP_BOUND }
        assertEquals("$label: the row goes to the extension right after the fill", listOf(fill.at + 1), barHooks)
        assertEquals("$label: the right row", listOf(fill.right), bar[fill.at + 1].arguments())
        binderBefore.assertPreserved(label, binder(), setOf(fill.at + 1))

        // The stub makes the call Instagram's own tab switch makes: the tab's feed, pull and first page both on.
        val stub = context.mutableClassDefBy(GRID_JUMP).methods.single { it.name == JUMP_RELOAD }
        val calls = stub.code().mapNotNull { it.referenceText() }
        assertEquals(
            "$label: the stub's steps",
            listOf(
                PROFILE_MEDIA_TAB, site.holder.toString(), site.screen.toString(), site.feed.toString(),
                "${site.load.definingClass}->${site.load.name}(${site.load.parameterTypes.joinToString("")})V",
            ),
            calls,
        )
        // Pull and first page share the register holding 1, and a third flag gets one holding 0.
        val reload = stub.code().first { it.opcode == Opcode.INVOKE_VIRTUAL } as FiveRegisterInstruction
        val handed = listOf(reload.registerC, reload.registerD, reload.registerE, reload.registerF, reload.registerG).take(reload.registerCount)
        val constants = stub.code().filter { it.opcode == Opcode.CONST_4 }
            .associate { (it as OneRegisterInstruction).registerA to (it as NarrowLiteralInstruction).narrowLiteral }
        assertEquals("$label: the reload hands the screen its feed and a value for each flag", 2 + flags.size, handed.size)
        assertEquals("$label: pull and first page on, any flag after them off", listOf(1, 1, 0).take(flags.size), handed.drop(2).map { constants[it] })
        assertEquals("$label: the reload's on the profile screen", USER_DETAIL, site.load.definingClass)
        assertEquals("$label: the stub still ends in its own return", Opcode.RETURN_VOID, stub.code().last().opcode)
        assertTrue("$label: the stub's registers fit four bits", (stub.implementation?.registerCount ?: 99) <= 16)
    }

    /**
     * The tab with its superclasses up to Fragment and what it holds, the screen, the bar, the route
     * with what it reads, the Reels tab with its superclasses (#1007), and their string pools.
     */
    private fun load(bundle: File): List<ClassDef> {
        val supers = HashMap<String, String?>()
        FixtureDex.forEach(bundle) { dex -> for (classDef in dex.classes) supers.putIfAbsent(classDef.type, classDef.superclass) }
        fun chainOf(type: String): Set<String> {
            val chain = mutableSetOf<String>()
            var next = supers[type]
            while (next != null && next in supers && chain.add(next)) next = supers[next]
            return chain
        }
        val chain = chainOf(PROFILE_MEDIA_TAB)
        assertTrue("${bundle.name}: the posts tab is a Fragment", FRAGMENT in chain)
        val named = FixtureDex.classes(bundle, setOf(PROFILE_MEDIA_TAB, PROFILE_TAB_CONTROLLER, GRID_CELL, PROFILE_ACTION_BAR, USER_DETAIL) + chain)
        val held = FixtureDex.classes(bundle, named.getValue(PROFILE_MEDIA_TAB).fields.map { it.type }.filter { it.startsWith("L") }.toSet())
        val hosts = FixtureDex.classesLoading(bundle, REST_SOURCE)
        val read = hosts.flatMap { host -> host.methods.flatMap { it.code() } }
            .mapNotNull { (it.referenceOf() as? FieldReference)?.definingClass }.toSet()
        val reelsTab = FixtureDex.classesLoading(bundle, USER_KEY)
        val reelsChains = FixtureDex.classes(bundle, reelsTab.flatMap { chainOf(it.type) }.toSet() - reelsTab.map { it.type }.toSet())
        val route = hosts + FixtureDex.classesLoading(bundle, TAGGED_POSTS_PATH) + FixtureDex.classes(bundle, read).values + reelsTab
        return (named.values + held.values + reelsChains.values + FixtureDex.withStringPools(bundle, route)).distinctBy { it.type }
    }

    private fun declaredBundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        return bundles
    }

    private fun Method.id() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.callsResume(): Boolean {
        val called = referenceOf() as? MethodReference ?: return false
        return called.name == "onResume" && called.parameterTypes.isEmpty() && called.returnType == "V" && called.definingClass.startsWith("LX/")
    }

    private fun Instruction.referenceOf() = (this as? ReferenceInstruction)?.reference

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.arguments(): List<Int> = when (this) {
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        else -> emptyList()
    }

    private companion object {
        /** What the contract rule for the Reels tab's hook holds by, the trace name the tab's onResume loads. */
        const val REELS_RESUME_STRING = "ClipsProfileTabFragment.onResume"

        /** Find the reel you came from's call, first thing in the Reels tab's onResume. */
        const val FIND_THE_REEL = "Lapp/hushgram/extension/instagram/reels/ReelOrigin;->reelsTabResumed(Ljava/lang/Object;)V"
    }
}
