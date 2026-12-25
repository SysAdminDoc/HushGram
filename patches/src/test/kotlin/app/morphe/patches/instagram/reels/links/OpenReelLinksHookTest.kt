/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.links

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.reels.sound.VIEWER_CONFIG
import app.morphe.patches.instagram.reels.sound.VIEWER_SOURCE
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private const val EQUALS = "Ljava/lang/String;->equals(Ljava/lang/Object;)Z"

class OpenReelLinksHookTest {
    /** The hook: read the source, ask with it, take the answer, OR it into the config's flag. */
    private val hookLength = 4

    /** The hooks the patch writes are in the ReelLinks the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_LINKS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(REEL_LINKS_SKIP, REEL_LINKS_HOLD, REEL_LINKS_IN, REEL_LINKS_COMMENT, REEL_LINKS_PLACE, REEL_LINKS_SHARER)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every build of the version", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    /**
     * In each build of the version the method building the viewer's kept-reels controller is found by
     * its flag name, and the hook goes in once, right in front of the config's check: it reads the
     * viewer's source from the config the check read, asks with it and the config, and ORs the
     * answer into the flag the check branches on. Every other instruction keeps its place, and the
     * check still goes where it went. Read as the patcher reads an APK, and copied.
     */
    @Test
    fun eachDeclaredBuildHoldsTheConfigCheck() {
        for (apk in bundles()) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val loading = mutableListOf<String>()
            FixtureDex.forEach(apk) { dex ->
                for (classDef in dex.classes) if (classDef.methods.any { m ->
                        m.implementation?.instructions?.any {
                            it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == FLASH_SYNC_FLAG
                        } == true
                    }) loading += classDef.type
            }
            assertTrue("$name: classes loading flag ${FLASH_SYNC_FLAG.toString(16)}", loading.isNotEmpty())
            val wanted = loading.toSet() + VIEWER_CONFIG
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = classesOf(apk, wanted).values
                val context = PatchContexts.of(classes)
                val site = context.findReelLinksSite()
                val stockCode = site.method.code()
                val check = stockCode[site.index]
                assertEquals("$what: the config's check", Opcode.IF_NEZ, check.opcode)
                assertEquals("$what: the check reads the flag", site.flag, (check as OneRegisterInstruction).registerA)
                val flagRead = stockCode[site.index - 1]
                assertEquals("$what: the flag is the config's", VIEWER_CONFIG, (flagRead.reference() as FieldReference).definingClass)
                assertEquals("$what: read from the config register", site.config, (flagRead as TwoRegisterInstruction).registerB)
                assertEquals("$what: the source field", VIEWER_SOURCE, site.source.type)
                assertTrue("$what: the registers fit four-bit forms", listOf(site.flag, site.config, site.scratch).all { it in 0..15 })
                assertTrue("$what: the borrowed local is neither the flag nor the config", site.scratch != site.flag && site.scratch != site.config)
                val original = context.mutableClassDefBy(site.method.definingClass).methods.single {
                    it.name == site.method.name && it.returnType == site.method.returnType &&
                        it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString)
                }
                val stock = NeutralNativePath(original)
                context.apply { applyReelLinks(site) }

                val asking = classes.flatMap { c ->
                    context.mutableClassDefBy(c.type).methods.filter { m -> m.code().any { it.referenceText() == REEL_LINKS_SKIP } }
                }
                assertEquals("$what: methods asking", listOf(site.method.definingClass to site.method.name),
                    asking.map { it.definingClass to it.name })
                val method = asking.single()
                val code = method.code()
                val at = site.index
                assertEquals(
                    "$what: the hook",
                    listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.OR_INT_2ADDR, Opcode.IF_NEZ),
                    code.subList(at, at + hookLength + 1).map { it.opcode },
                )
                assertEquals("$what: right after the flag is read", Opcode.IGET_BOOLEAN, code[at - 1].opcode)
                assertEquals("$what: its source", site.source.toString(), code[at].referenceText())
                assertEquals("$what: the source is read from the config", site.config, (code[at] as TwoRegisterInstruction).registerB)
                assertEquals("$what: asked with the source and the config", listOf(site.scratch, site.config),
                    (code[at + 1] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD).take(it.registerCount) })
                val or = code[at + 3] as TwoRegisterInstruction
                assertEquals("$what: the answer goes into the flag", listOf(site.flag, site.scratch), listOf(or.registerA, or.registerB))
                assertEquals("$what: the check still reads the flag", site.flag, (code[at + hookLength] as OneRegisterInstruction).registerA)
                assertTrue("$what: a jump lands inside the hook", (at..at + hookLength).none { it in method.jumpTargets() })
                val written = code.subList(at, at + hookLength).mapNotNull { (it as? OneRegisterInstruction)?.registerA }
                    .filter { it != site.scratch && it != site.flag }
                assertTrue("$what: the hook wrote a register it didn't borrow: $written", written.isEmpty())
                stock.assertPreserved(what, method, (at until at + hookLength).toSet())
            }
        }
    }

    /**
     * In each build the call handing a chunk of reels to the viewer is found by the method's log line,
     * and the hold goes in once right in front of it: ask with the call's own eight registers, and
     * return on a yes, while a no goes on to the call. The adapter's insert, found by its flag name,
     * tells the extension first thing, with `this`. Every other instruction of both keeps its place.
     */
    @Test
    fun eachDeclaredBuildHoldsTheChunkForTheLinkedReel() {
        for (apk in bundles()) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val chunks = FixtureDex.classesLoading(apk, CHUNK_ADDED).map { it.type }
            val inserts = FixtureDex.classesLoading(apk, ITEMS_INSERTED).map { it.type }
            assertTrue("$name: classes loading \"$CHUNK_ADDED\"", chunks.isNotEmpty())
            assertTrue("$name: classes loading \"$ITEMS_INSERTED\"", inserts.isNotEmpty())
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = classesOf(apk, (chunks + inserts).toSet()).values
                val context = PatchContexts.of(classes)
                val site = context.findReelChunkSite()
                val insert = context.findLinkInsertSite(site.adapter)
                val stockCall = site.method.code()[site.index] as RegisterRangeInstruction
                assertEquals("$what: the call's adapter, head, reels and five flags", 8, stockCall.registerCount)
                assertEquals("$what: the call's first register", site.first, stockCall.startRegister)
                assertTrue("$what: the borrowed local isn't an argument", site.scratch !in site.first until site.first + 8)
                val self = insert.selfRegister()
                assertTrue("$what: the insert reads the adapter's fields from v$self", insert.code().any {
                    it.opcode == Opcode.IGET_OBJECT && (it as TwoRegisterInstruction).registerB == self &&
                        (it.reference() as FieldReference).definingClass == site.adapter
                })
                val chunkStock = NeutralNativePath(context.mutableOf(site.method))
                val insertStock = NeutralNativePath(context.mutableOf(insert))
                context.apply {
                    applyReelChunk(site)
                    applyLinkInsert(insert)
                }

                val holding = context.methodsCalling(classes, REEL_LINKS_HOLD)
                assertEquals("$what: methods asking to hold", listOf(site.method.definingClass to site.method.name),
                    holding.map { it.definingClass to it.name })
                val method = holding.single()
                val code = method.code()
                val at = site.index
                assertEquals(
                    "$what: the hold",
                    listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID, Opcode.INVOKE_VIRTUAL_RANGE),
                    code.subList(at, at + 5).map { it.opcode },
                )
                val ask = code[at] as RegisterRangeInstruction
                val call = code[at + 4] as RegisterRangeInstruction
                assertEquals("$what: asked with the call's registers", listOf(call.startRegister, call.registerCount),
                    listOf(ask.startRegister, ask.registerCount))
                assertEquals("$what: Instagram's call", stockCall.reference().toString(), call.referenceText())
                assertEquals("$what: the answer", site.scratch, (code[at + 1] as OneRegisterInstruction).registerA)
                assertEquals("$what: the answer is checked", site.scratch, (code[at + 2] as OneRegisterInstruction).registerA)
                val branch = method.implementation!!.instructions[at + 2] as BuilderOffsetInstruction
                assertEquals("$what: a no goes on to Instagram's call", at + 4, branch.target.location.index)
                assertTrue("$what: a jump lands inside the hold", (at..at + 3).none { it in method.jumpTargets() })
                chunkStock.assertPreserved(what, method, (at until at + 4).toSet())

                val telling = context.methodsCalling(classes, REEL_LINKS_IN)
                assertEquals("$what: methods telling the linked reel is in", listOf(site.adapter to insert.name),
                    telling.map { it.definingClass to it.name })
                val told = telling.single().code()
                assertEquals("$what: told first thing", Opcode.INVOKE_STATIC_RANGE, told[0].opcode)
                val tell = told[0] as RegisterRangeInstruction
                assertEquals("$what: told with this", listOf(self, 1), listOf(tell.startRegister, tell.registerCount))
                insertStock.assertPreserved(what, telling.single(), setOf(0))
            }
        }
    }

    /**
     * In each build the tap on a comment shared in a chat is found by the comment's query parameters,
     * and the hook goes in once, right after it reads what the comment was on: it hands the extension
     * the register the read put it in, and the comparison with a reel's type comes next, as before
     * (#662). Every other instruction keeps its place.
     */
    @Test
    fun eachDeclaredBuildTellsOfSharedComments() {
        for (apk in bundles()) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val loading = FixtureDex.classesLoading(apk, COMMENT_ID).map { it.type }
            assertTrue("$name: classes loading \"$COMMENT_ID\"", loading.isNotEmpty())
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = classesOf(apk, loading.toSet()).values
                val context = PatchContexts.of(classes)
                val site = context.findSharedCommentSite()
                val stockCode = site.method.code()
                val typeRead = stockCode[site.index - 2]
                assertEquals("$what: the read", "Landroid/net/Uri;->getQueryParameter(Ljava/lang/String;)Ljava/lang/String;",
                    typeRead.referenceText())
                assertEquals("$what: its result", Opcode.MOVE_RESULT_OBJECT, stockCode[site.index - 1].opcode)
                assertEquals("$what: the result's register", site.type, (stockCode[site.index - 1] as OneRegisterInstruction).registerA)
                val stock = NeutralNativePath(context.mutableOf(site.method))
                context.apply { applySharedComment(site) }

                val telling = context.methodsCalling(classes, REEL_LINKS_COMMENT)
                assertEquals("$what: methods telling", listOf(site.method.definingClass to site.method.name),
                    telling.map { it.definingClass to it.name })
                val method = telling.single()
                val code = method.code()
                val at = site.index
                assertEquals("$what: the hook right after the read's result",
                    listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_STATIC_RANGE),
                    code.subList(at - 1, at + 1).map { it.opcode })
                val tell = code[at] as RegisterRangeInstruction
                assertEquals("$what: told with what the comment was on", listOf(site.type, 1), listOf(tell.startRegister, tell.registerCount))
                // 459 compares it with "glimmer" first, keeping the answer in another register.
                val reel = (at + 1 until code.size).first {
                    code[it].opcode in setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO) && code[it].referenceText() == COMMENT_ON_REEL
                }
                assertTrue("$what: compared with a reel's type within two other comparisons", reel - (at + 1) in setOf(0, 3, 6))
                val compare = code[reel + 1] as FiveRegisterInstruction
                assertEquals("$what: the comparison", "Ljava/lang/String;->equals(Ljava/lang/Object;)Z", code[reel + 1].referenceText())
                assertEquals("$what: of what the comment was on", site.type, compare.registerD)
                assertTrue("$what: nothing writes it before", code.subList(at + 1, reel).none { (it as? OneRegisterInstruction)?.registerA == site.type })
                assertTrue("$what: a jump lands on the hook", at !in method.jumpTargets())
                stock.assertPreserved(what, method, setOf(at))
            }
        }
    }

    /**
     * A shared comment's viewer opens the comment only when it places the reel it loaded by scrolling
     * to it (#1147). In each build of the version the handler logging [LOADED_REELS] asks one static
     * check of the viewer's controller whether loaded reels go after the ones shown, and the hook goes
     * in once there, right after the check casts the config it read: it asks with the config, and a
     * yes returns false, while a no goes on to the check's own next instruction. Every other
     * instruction keeps its place. The contract's rule picks that method alone. Read as the patcher
     * reads an APK, and copied.
     */
    @Test
    fun eachDeclaredBuildPlacesASharedCommentsReel() {
        for (apk in bundles()) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val handlers = FixtureDex.classesLoading(apk, LOADED_REELS)
            assertTrue("$name: classes loading \"$LOADED_REELS\"", handlers.isNotEmpty())
            val controllers = handlers.flatMap { it.methods }.flatMap { it.code() }
                .filter { it.opcode == Opcode.INVOKE_STATIC }
                .mapNotNull { it.reference() as? com.android.tools.smali.dexlib2.iface.reference.MethodReference }
                .filter { it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(it.definingClass) }
                .map { it.definingClass }
            val types = handlers.map { it.type }.toSet() + controllers
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = classesOf(apk, types).values
                val context = PatchContexts.of(classes)
                val site = context.findLoadedReelsPlaceSite()
                val stockCode = site.method.code()
                val cast = stockCode[site.index - 1]
                assertEquals("$what: the config's cast", Opcode.CHECK_CAST to VIEWER_CONFIG, cast.opcode to cast.referenceText())
                assertEquals("$what: into the config's register", site.config, (cast as OneRegisterInstruction).registerA)
                val next = stockCode[site.index]
                val stock = NeutralNativePath(context.mutableOf(site.method))
                context.apply { applyLoadedReelsPlace(site) }

                val asking = context.methodsCalling(classes, REEL_LINKS_PLACE)
                assertEquals("$what: methods asking", listOf(site.method.definingClass to site.method.name),
                    asking.map { it.definingClass to it.name })
                val method = asking.single()
                val code = method.code()
                val at = site.index
                assertEquals("$what: the hook",
                    listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, Opcode.RETURN),
                    code.subList(at, at + 5).map { it.opcode })
                val ask = code[at] as FiveRegisterInstruction
                assertEquals("$what: asked with the config", listOf(1, site.config), listOf(ask.registerCount, ask.registerC))
                val registers = code.subList(at + 1, at + 5).map { (it as OneRegisterInstruction).registerA }
                assertEquals("$what: one borrowed local", listOf(site.scratch), registers.distinct())
                assertTrue("$what: the borrowed local isn't the config", site.scratch != site.config)
                assertEquals("$what: a yes answers false", 0L, (code[at + 3] as com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction).narrowLiteral.toLong())
                assertEquals("$what: a no goes on to the check", at + 5, (code[at + 2] as BuilderOffsetInstruction).target.location.index)
                assertEquals("$what: the check's next instruction", next.opcode, code[at + 5].opcode)
                assertTrue("$what: a jump lands on the hook", at !in method.jumpTargets())
                stock.assertPreserved(what, method, (at until at + 5).toSet())
            }
            contractPicks(apk, name, controllers.toSet())
        }
    }

    /**
     * What the opensSharedComment rule in scripts/injected-mutation-contracts.txt picks on [bundle]:
     * static methods taking one Redex class and answering a boolean, calling a static check of the
     * config and an instance gate on the session. Only the controller's check.
     */
    private fun contractPicks(bundle: File, label: String, controllers: Set<String>) {
        val picked = FixtureDex.methodsWhere(bundle, { true }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
                method.parameterTypes.map(Any::toString).let { it.size == 1 && it[0].startsWith("LX/") } &&
                method.code().any { calls(it, "(Lcom/instagram/clips/intf/ClipsViewerConfig;)Z", static = true) } &&
                method.code().any { calls(it, "(Lcom/instagram/common/session/UserSession;)Z", static = false) }
        }
        assertEquals("$label: the rule picks the controller's check alone", 1, picked.size)
        assertTrue("$label: the rule's method is the controller's", picked.single().definingClass in controllers)
    }

    private fun calls(instruction: Instruction, shape: String, static: Boolean): Boolean {
        val call = instruction.reference() as? com.android.tools.smali.dexlib2.iface.reference.MethodReference ?: return false
        val isStatic = instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE
        return call.definingClass.startsWith("LX/") && isStatic == static &&
            "(${call.parameterTypes.joinToString("")})${call.returnType}" == shape
    }

    /**
     * A reel opened from someone's link asks who shared it (#935). In each build of the version the
     * request to [SHARER_LOOKUP] is found by its path, sent by a static call taking it and the marker
     * loaded right before, and the hook goes in once, in front of that marker: it asks, and a yes
     * jumps past the send to what followed it, which ends the method or loads something new into the
     * marker's register. On 386314340 the lookup is one case of a merged lambda, and the other cases
     * keep their code. Every other instruction keeps its place.
     */
    @Test
    fun eachDeclaredBuildSkipsTheSharerLookup() {
        for (apk in bundles()) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val loading = FixtureDex.classesLoading(apk, SHARER_LOOKUP).map { it.type }
            assertTrue("$name: classes loading \"$SHARER_LOOKUP\"", loading.isNotEmpty())
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = classesOf(apk, loading.toSet()).values
                val context = PatchContexts.of(classes)
                val site = context.findSharerLookupSite()
                val stockCode = site.method.code()
                val path = stockCode.indices.single { context.stringLoadedAt(stockCode, it) == SHARER_LOOKUP }
                assertTrue("$what: sent after the path is set", path < site.marker)
                assertEquals("$what: the marker right before the send", site.send - 1, site.marker)
                assertEquals("$what: a static send", Opcode.INVOKE_STATIC, stockCode[site.send].opcode)
                val send = stockCode[site.send] as FiveRegisterInstruction
                assertEquals("$what: with the request and the marker", listOf(2, site.register), listOf(send.registerCount, send.registerD))
                assertEquals("$what: the marker's register", site.register, (stockCode[site.marker] as OneRegisterInstruction).registerA)
                val stock = NeutralNativePath(context.mutableOf(site.method))
                context.apply { applySharerLookup(site) }

                val asking = context.methodsCalling(classes, REEL_LINKS_SHARER)
                assertEquals("$what: methods asking", listOf(site.method.definingClass to site.method.name),
                    asking.map { it.definingClass to it.name })
                val method = asking.single()
                val code = method.code()
                val at = site.marker
                assertEquals("$what: ask, take the answer, skip on a yes, then the marker and the send",
                    listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_NEZ, stockCode[site.marker].opcode, Opcode.INVOKE_STATIC),
                    code.subList(at, at + 5).map { it.opcode })
                assertEquals("$what: the hook", REEL_LINKS_SHARER, code[at].referenceText())
                assertEquals("$what: with nothing", 0, (code[at] as FiveRegisterInstruction).registerCount)
                assertEquals("$what: the answer in the marker's register", site.register, (code[at + 1] as OneRegisterInstruction).registerA)
                assertEquals("$what: checked there", site.register, (code[at + 2] as OneRegisterInstruction).registerA)
                val skip = (code[at + 2] as BuilderOffsetInstruction).target.location.index
                assertEquals("$what: a yes lands right after the send", at + 5, skip)
                assertEquals("$what: on what followed it", stockCode[site.send + 1].opcode, code[skip].opcode)
                assertTrue("$what: a jump lands on the hook", at !in method.jumpTargets())
                assertEquals("$what: one ask", 1, code.count { it.referenceText() == REEL_LINKS_SHARER })
                stock.assertPreserved(what, method, setOf(at, at + 1, at + 2))
            }
        }
    }

    /**
     * 460 sends it from a case of a merged lambda that goes on to the lambda's end with a goto. That's as
     * good as the end itself when what the goto leads to writes over the hook's answer, and no good otherwise.
     */
    @Test
    fun aSendFollowedByAGotoIsReadThroughIt() {
        val site = PatchContexts.of(listOf(sharerLookup("sget-object v0, Lkotlin/Unit;->INSTANCE:Lkotlin/Unit;"))).findSharerLookupSite()
        assertEquals("the marker's register", 0, site.register)
        val failure = assertThrows(PatchException::class.java) {
            PatchContexts.of(listOf(sharerLookup("invoke-static { v0 }, Lfixture/Other;->call(I)V"))).findSharerLookupSite()
        }
        assertTrue(failure.message, failure.message!!.contains("goes on past the send of \"$SHARER_LOOKUP\""))
    }

    /** A lambda sending the lookup in one case, then jumping back to its shared end, which starts with [end]. */
    private fun sharerLookup(end: String): ClassDef {
        val type = "Lfixture/SharerLookup;"
        val method = MutableMethod(
            ImmutableMethod(
                type, "invoke", emptyList(), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
                ImmutableMethodImplementation(3, emptyList(), null, null),
            ),
        )
        method.addInstructionsWithLabels(
            0,
            """
                const/4 v0, 0x0
                if-eqz v0, :send
                :end
                $end
                const/4 v0, 0x0
                return-object v0
                :send
                const-string v1, "$SHARER_LOOKUP"
                const v0, 0x55121c74
                invoke-static { v1, v0 }, Lfixture/Requests;->send(Ljava/lang/Object;I)V
                goto :end
            """,
        )
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), listOf(ImmutableMethod.of(method)))
    }

    /** Without the lookup there's nothing to skip, and the patch fails naming it. */
    @Test
    fun aBuildWithoutTheSharerLookupFailsThePatch() {
        val apk = bundles().first()
        val classes = FixtureDex.classes(apk, FixtureDex.classesLoading(apk, COMMENT_ID).map { it.type }.toSet()).values
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).findSharerLookupSite() }
        assertTrue(failure.message, failure.message!!.contains("\"$SHARER_LOOKUP\"") && failure.message!!.contains("found 0"))
    }

    /**
     * The shared comment's tap on a fixture: 458 compared what the comment was on with "clips" right
     * after reading it, 459 with "glimmer" first, keeping that answer in another register. Both are
     * found right after the read. A tap writing over the type, or calling anything else, before its
     * comparison with "clips" isn't, and the patch fails naming what it looked for.
     */
    @Test
    fun theSharedCommentTapIsFoundWithOrWithoutAnotherComparisonFirst() {
        val glimmerFirst = listOf("const-string v0, \"glimmer\"", "invoke-virtual {v0, v2}, $EQUALS", "move-result v3")
        for ((what, before) in listOf("458" to emptyList(), "459" to glimmerFirst)) {
            val site = PatchContexts.of(listOf(commentTap(before))).findSharedCommentSite()
            assertEquals("$what: the tap", "onTap", site.method.name)
            assertEquals("$what: right after the read", 6, site.index)
            assertEquals("$what: the type's register", 2, site.type)
        }
        for ((what, before) in listOf(
            "the type written over" to listOf("const-string v2, \"other\""),
            "an answer in the type's register" to listOf("const-string v0, \"glimmer\"", "invoke-virtual {v0, v2}, $EQUALS", "move-result v2"),
            "a call in between" to listOf("invoke-static {}, Lfixture/Other;->call()V"),
        )) {
            val failure = assertThrows(what, PatchException::class.java) {
                PatchContexts.of(listOf(commentTap(before))).findSharedCommentSite()
            }
            assertTrue("$what: ${failure.message}", failure.message!!.contains("\"$COMMENT_ON_REEL\"") && failure.message!!.contains("found 0"))
        }
    }

    /** A tap reading the comment's id and type from its link, then [before], then comparing the type with "clips". */
    private fun commentTap(before: List<String>): ClassDef {
        val type = "Lfixture/CommentTap;"
        val query = "Landroid/net/Uri;->getQueryParameter(Ljava/lang/String;)Ljava/lang/String;"
        val lines = listOf(
            "const-string v0, \"$COMMENT_ID\"",
            "invoke-virtual {p1, v0}, $query",
            "move-result-object v1",
            "const-string v0, \"$COMMENT_MEDIA_TYPE\"",
            "invoke-virtual {p1, v0}, $query",
            "move-result-object v2",
        ) + before + listOf(
            "const-string v0, \"$COMMENT_ON_REEL\"",
            "invoke-virtual {v0, v2}, $EQUALS",
            "move-result v3",
            "return-void",
        )
        val method = MutableMethod(
            ImmutableMethod(
                type, "onTap", listOf(ImmutableMethodParameter("Landroid/net/Uri;", null, null)), "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
                ImmutableMethodImplementation(6, emptyList(), null, null),
            ),
        )
        method.addInstructionsWithLabels(0, lines.joinToString("\n"))
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), listOf(ImmutableMethod.of(method)))
    }

    private fun BytecodePatchContext.mutableOf(method: Method): MutableMethod =
        mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        }

    private fun BytecodePatchContext.methodsCalling(classes: Collection<ClassDef>, hook: String): List<MutableMethod> =
        classes.flatMap { c -> mutableClassDefBy(c.type).methods.filter { m -> m.code().any { it.referenceText() == hook } } }

    private fun MutableMethod.jumpTargets(): Set<Int> =
        implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = reference()?.toString()
}
