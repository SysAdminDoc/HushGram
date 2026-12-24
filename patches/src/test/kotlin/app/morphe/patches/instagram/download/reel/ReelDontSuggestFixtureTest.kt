/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.reel

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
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
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Don't suggest in the reel menu (#1077) on every build of the declared version: the reel menu's
 * adder hands Not interested to the row hook first, the handler turns a tap on our row into Not
 * interested, the builder of the sheet after Not interested asks the pick hook right after the sheet
 * gets its pick handler and skips the call that shows the sheet when it answers, and the stubs call
 * the dict's getter of its answers, an answer's id and the pick handler.
 */
class ReelDontSuggestFixtureTest {
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_DONT_SUGGEST).methods
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
        val needed = listOf(DONT_SUGGEST_ROW, DONT_SUGGEST_ASKED, DONT_SUGGEST_PICK).map { it.substringAfter("->") } +
            DONT_SUGGEST_STUBS.map { (name, shape) -> "$name$shape" }
        for (shape in needed) assertTrue("$REEL_DONT_SUGGEST has no public static $shape: $declared", shape in declared)
    }

    @Test
    fun eachDeclaredBuildAnswersTheSheetAfterNotInterested() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                answers(slice(bundle), bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The same in the other builds of each declared version, which Redex compiled on their own. */
    @Test
    fun eachOtherBuildAnswersTheSheetToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) answers(slice(apk), apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    @Test
    fun noExtensionFailsTheFind() {
        // Read outside assertThrows, so a run without the fixtures skips here instead of failing.
        val declared = DECLARED
        val failure = assertThrows(PatchException::class.java) {
            PatchContexts.of(declared.filter { it.type != REEL_DONT_SUGGEST }).findDontSuggestSites()
        }
        assertTrue(failure.message!!, failure.message!!.contains("the extension has no $REEL_DONT_SUGGEST"))
    }

    /**
     * A build whose sheet after Not interested moved goes in without the row: nothing is written in
     * the menu, the stubs stay empty, and the switch isn't offered.
     */
    @Test
    fun aBuildWithoutTheSheetGoesInWithoutTheRow() {
        val sheets = DECLARED.filter { holder -> holder.methods.any { it.code().any { i -> i.referenceText() == FOLLOW_UP_ID } } }
            .map { it.type }.toSet()
        assertTrue("the slice holds the sheet", sheets.isNotEmpty())
        val classes = DECLARED.filter { it.type !in sheets }
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).findFollowUpSheet() }
        assertTrue(failure.message!!, failure.message!!.contains("found 0"))

        val context = PatchContexts.of(classes)
        context.addDontSuggestWhereItFits()
        for (holder in classes.filter { it.type != REEL_DONT_SUGGEST }) {
            val written = context.mutableClassDefBy(holder.type).methods
                .filter { m -> m.code().any { it.referenceText()?.startsWith(REEL_DONT_SUGGEST) == true } }
            assertTrue("${holder.type}: nothing is written", written.isEmpty())
        }
        for (name in DONT_SUGGEST_STUBS.keys) {
            val stub = context.mutableClassDefBy(REEL_DONT_SUGGEST).methods.single { it.name == name }
            assertTrue("$name stays as built", stub.code().none { it.opcode == Opcode.INVOKE_INTERFACE })
        }
        assertEquals("the switch isn't offered", 0, statusAnswer(context))
    }

    /** Finds and writes one build, then reads back the three hooks, their jumps and the stubs. */
    private fun answers(classes: List<ClassDef>, label: String) {
        val context = PatchContexts.of(classes)
        val sites = context.findDontSuggestSites()
        val found = sites.sheet
        val what = "$label ${found.method.definingClass}->${found.method.name}"
        val stock = found.method.code()
        val put = stock[found.put]
        val listenerType = ((put as ReferenceInstruction).reference as FieldReference).type
        assertEquals("$what: the pick handler is the put one's", listenerType, found.handler.substringBefore("->"))
        assertTrue("$what: taking the dict and an answer", found.handler.endsWith("($DEMOTION_DICT$FOLLOW_UP_OPTION)V"))
        assertEquals("$what: the listener is the one put", (put as TwoRegisterInstruction).registerA, found.listener)
        assertTrue("$what: the dict's getter of its answers", found.options.startsWith("$DEMOTION_DICT->") && found.options.endsWith("()Ljava/util/List;"))
        val show = stock[found.show] as FiveRegisterInstruction
        // A static show takes the Activity first; x86's (LX/0XNM;->A01 on 386513440) is the sheet
        // builder's own, called on the builder with the Activity and then the sheet.
        val shown = if (stock[found.show].opcode == Opcode.INVOKE_STATIC) show.registerD else show.registerE
        assertEquals("$what: the show takes the sheet", put.registerB, shown)
        if (stock[found.show].opcode == Opcode.INVOKE_VIRTUAL) {
            assertEquals("$what: the builder's show takes the Activity and the sheet", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;"),
                ((stock[found.show] as ReferenceInstruction).reference as MethodReference).parameterTypes.map(Any::toString))
            assertTrue("$what: and its answer is dropped", stock[found.show + 1].opcode !in setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT))
        }
        // The sheet is built by the method listing its answers, or by the one that method has open it.
        val builders = classes.flatMap { it.methods }.filter { m ->
            m.code().any { (it as? ReferenceInstruction)?.reference.let { r -> r is StringReference && r.string == FOLLOW_UP_MARKER } }
        }
        val built = "${found.method.definingClass}->${found.method.name}("
        assertTrue("$what: built where the answers are listed, or where that method has the sheet opened", builders.any { m ->
            "${m.definingClass}->${m.name}(" == built || m.code().any { it.opensASheet() && it.referenceText()!!.startsWith(built) }
        })
        val handlerStock = sites.handler.code()
        val adderStock = sites.adder.code()

        context.addDontSuggestWhereItFits()
        assertEquals("$what: the switch is offered", 1, statusAnswer(context))

        // The sheet: right after the put, the pick hook with the handler and the dict, and a skip past the show.
        val sheet = context.mutable(found.method)
        val all = sheet.implementation!!.instructions.toList()
        val asks = all.indices.filter { all[it].referenceText() == DONT_SUGGEST_PICK }
        assertEquals("$what: one pick", 1, asks.size)
        val at = asks.single()
        assertEquals("$what: right after the put", put.referenceText(), all[at - 1].referenceText())
        val call = all[at] as FiveRegisterInstruction
        assertEquals("$what: a plain call", Opcode.INVOKE_STATIC, all[at].opcode)
        assertEquals("$what: with the handler and the dict", listOf(found.listener, found.dict), listOf(call.registerC, call.registerD))
        assertEquals("$what: two registers", 2, call.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, all[at + 1].opcode)
        assertEquals("$what: into the scratch", found.scratch, (all[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: a skip when it answered", Opcode.IF_NEZ, all[at + 2].opcode)
        assertEquals("$what: on the scratch", found.scratch, (all[at + 2] as OneRegisterInstruction).registerA)
        val landing = (all[at + 2] as BuilderOffsetInstruction).target.location.index
        assertEquals("$what: the skip lands right after the show", stock[found.show].referenceText(), all[landing - 1].referenceText())
        assertEquals("$what: on what followed the show", stock[found.show + 1].opcode, all[landing].opcode)
        assertEquals("$what: Instagram's own code is kept",
            stock.filter { it.opcode != Opcode.NOP }.map { it.opcode.kind() },
            all.filterIndexed { i, _ -> i !in at..at + 2 }.filter { it.opcode != Opcode.NOP }.map { it.opcode.kind() })

        // The handler: our row runs on as Not interested.
        val menu = context.mutable(sites.handler)
        val handler = menu.implementation!!.instructions.toList()
        // The option is the handler's first parameter: its only one up to 457, ahead of another on 458.
        val option = menu.parameterRegisterNumber(0)
        assertEquals("$what: the option first", listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ,
            Opcode.SGET_OBJECT, Opcode.MOVE_OBJECT_FROM16), handler.take(6).map { it.opcode })
        assertEquals("$what: from the option's register", option, (handler[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: asked", DONT_SUGGEST_ASKED, handler[1].referenceText())
        assertEquals("$what: Not interested", "$OPTION->$SEE_FEWER:$OPTION", handler[4].referenceText())
        assertEquals("$what: into the option's register", option, (handler[5] as OneRegisterInstruction).registerA)
        assertEquals("$what: any other option goes on as it came", 6, (handler[3] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: to the handler's own code", handlerStock.first().opcode, handler[6].opcode)
        assertEquals("$what: kept", handlerStock.size + 6, handler.size)

        // The adder: Not interested, as SEE_FEWER or as NOT_INTERESTED, gets our row first.
        val rows = context.mutable(sites.adder)
        val adder = rows.implementation!!.instructions.toList()
        val registers = rows.implementation!!.registerCount
        val self = registers - 7
        assertEquals("$what: the row first", listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.SGET_OBJECT, Opcode.IF_EQ,
            Opcode.SGET_OBJECT, Opcode.IF_NE, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16,
            Opcode.MOVE_OBJECT_FROM16, Opcode.INVOKE_STATIC_RANGE), adder.take(10).map { it.opcode })
        assertEquals("$what: the option", self + 2, (adder[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: against Not interested", "$OPTION->$SEE_FEWER:$OPTION", adder[1].referenceText())
        assertEquals("$what: which goes to the row", 5, (adder[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: and against Not interested as the redesigned menu names it", NOT_INTERESTED_FIELD, adder[3].referenceText())
        assertEquals("$what: the menu, the context, the sheet and the row's state",
            listOf(self, self + 1, self + 3, self + 4), (5..8).map { (adder[it] as TwoRegisterInstruction).registerB })
        assertEquals("$what: in order", listOf(0, 1, 2, 3), (5..8).map { (adder[it] as OneRegisterInstruction).registerA })
        assertEquals("$what: to row()", DONT_SUGGEST_ROW, adder[9].referenceText())
        assertEquals("$what: as a range", listOf(0, 4), (adder[9] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals("$what: then the adder's own code", 10, (adder[4] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: kept", adderStock.size + 10, adder.size)
        assertEquals("$what: kept from there", adderStock.first().opcode, adder[10].opcode)
        for (option in listOf("$OPTION->$SEE_FEWER:$OPTION", NOT_INTERESTED_FIELD)) {
            assertTrue("$what: $option gets the row", reachesRow(adder, self + 2, option))
        }
        assertTrue("$what: Download doesn't", !reachesRow(adder, self + 2, DOWNLOAD))

        // The stubs.
        val stubs = context.mutableClassDefBy(REEL_DONT_SUGGEST).methods
        fun body(name: String) = stubs.single { it.name == name }.code()
        val options = body("followUpOptions")
        assertEquals("$label followUpOptions", listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), options.map { it.opcode })
        assertEquals("$label followUpOptions casts to the dict", DEMOTION_DICT, options[0].referenceText())
        assertEquals("$label followUpOptions asks the getter", found.options, options[1].referenceText())
        val id = body("followUpId")
        assertEquals("$label followUpId", listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), id.map { it.opcode })
        assertEquals("$label followUpId casts to an answer", FOLLOW_UP_OPTION, id[0].referenceText())
        assertEquals("$label followUpId asks its id", FOLLOW_UP_ID, id[1].referenceText())
        val choose = body("followUpChoose")
        assertEquals("$label followUpChoose", listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.RETURN_VOID), choose.map { it.opcode })
        assertEquals("$label followUpChoose casts", listOf(listenerType, DEMOTION_DICT, FOLLOW_UP_OPTION), choose.take(3).map { it.referenceText() })
        assertEquals("$label followUpChoose calls the pick handler", found.handler, choose[3].referenceText())
    }

    /**
     * 458's redesigned reel menu (#1077), the one with About this reel on top, lists its rows from the
     * reduced list, which names Not interested NOT_INTERESTED and never SEE_FEWER. Its Not interested
     * gets our row all the same.
     */
    @Test
    fun theRedesignedMenusNotInterestedGetsTheRow() {
        val context = PatchContexts.of(DECLARED)
        val listed = context.reducedMenuList("Don't suggest in the reel menu").code().mapNotNull { it.referenceText() }
        assertTrue("the redesigned menu lists NOT_INTERESTED: $listed", NOT_INTERESTED_FIELD in listed)
        assertTrue("and no SEE_FEWER", "$OPTION->$SEE_FEWER:$OPTION" !in listed)

        val sites = context.findDontSuggestSites()
        context.addDontSuggestWhereItFits()
        val rows = context.mutable(sites.adder)
        val option = rows.implementation!!.registerCount - 5
        assertTrue("NOT_INTERESTED gets the row", reachesRow(rows.implementation!!.instructions.toList(), option, NOT_INTERESTED_FIELD))
    }

    /**
     * Whether the adder's [code], run from its start with the option [field] in its option's
     * register [option], calls row() before anything other than moves, loads of an option and
     * comparisons, where Instagram's own code starts.
     */
    private fun reachesRow(code: List<Instruction>, option: Int, field: String): Boolean {
        val held = mutableMapOf(option to field)
        var at = 0
        while (at < code.size) {
            val instruction = code[at]
            when (instruction.opcode) {
                Opcode.MOVE_OBJECT_FROM16 -> {
                    val move = instruction as TwoRegisterInstruction
                    val value = held[move.registerB]
                    if (value == null) {
                        held.remove(move.registerA)
                    } else {
                        held[move.registerA] = value
                    }
                }
                Opcode.SGET_OBJECT -> {
                    held[(instruction as OneRegisterInstruction).registerA] = instruction.referenceText()!!
                }
                Opcode.IF_EQ, Opcode.IF_NE -> {
                    val compared = instruction as TwoRegisterInstruction
                    val same = held[compared.registerA] != null && held[compared.registerA] == held[compared.registerB]
                    if (same == (instruction.opcode == Opcode.IF_EQ)) {
                        at = (instruction as BuilderOffsetInstruction).target.location.index
                        continue
                    }
                }
                Opcode.INVOKE_STATIC_RANGE -> return instruction.referenceText() == DONT_SUGGEST_ROW
                else -> return false
            }
            at++
        }
        return false
    }

    /** What SettingsStatus.reelDontSuggest() answers: 1 once the patch turned it on, else 0. */
    private fun statusAnswer(context: BytecodePatchContext): Int {
        val code = context.mutableClassDefBy(SETTINGS_STATUS).methods.single { it.name == REEL_DONT_SUGGEST_STATUS }.code()
        return (code.first { it is NarrowLiteralInstruction } as NarrowLiteralInstruction).narrowLiteral
    }

    /**
     * The classes loading the sheet's marker, the types its fields put take, the reel menu's helper,
     * the class listing the reduced menu, the menu's options, their string pools, and the extension's ReelDontSuggest and SettingsStatus.
     */
    private fun slice(bundle: File): List<ClassDef> {
        val listing = FixtureDex.classesLoading(bundle, FOLLOW_UP_MARKER)
        assertTrue("${bundle.name}: a class loading $FOLLOW_UP_MARKER", listing.isNotEmpty())
        val openers = listing.flatMap { it.methods }.flatMap { it.code() }.filter { it.opensASheet() }
            .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }.toSet()
        val sheets = listing + FixtureDex.classes(bundle, openers - listing.map { it.type }.toSet()).values
        val menu = anchoredClasses(bundle, EDITING_TOOLS_QUERY, REDUCED_SHEET)
        val have = (sheets + menu).map { it.type }.toSet()
        val listeners = sheets.flatMap { it.methods }.flatMap { it.code() }.filter { it.opcode == Opcode.IPUT_OBJECT }
            .map { ((it as ReferenceInstruction).reference as FieldReference).type }.filter { it.startsWith("L") }.toSet()
        val more = FixtureDex.classes(bundle, listeners + OPTION - have).values
        return FixtureDex.withStringPools(bundle, (sheets + menu + more).distinctBy { it.type }).distinctBy { it.type } +
            ExtensionDex.classDef(REEL_DONT_SUGGEST) + ExtensionDex.classDef(SETTINGS_STATUS)
    }

    private fun BytecodePatchContext.mutable(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /** A call on an object that takes an Activity and the sheet's dict and answers nothing: how 458's builder has its sheet opened. */
    private fun Instruction.opensASheet(): Boolean {
        if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
        val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
        val taken = called.parameterTypes.map(Any::toString)
        return called.returnType == "V" && "Landroid/app/Activity;" in taken && DEMOTION_DICT in taken
    }
    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    private companion object {
        /** Not interested as 458's redesigned reel menu names it. */
        const val NOT_INTERESTED_FIELD = "$OPTION->NOT_INTERESTED:$OPTION"

        /** The declared bundle's slice, read once for the tests that only need one build. */
        val DECLARED: List<ClassDef> by lazy {
            val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
            ReelDontSuggestFixtureTest().slice(bundle)
        }
    }
}
