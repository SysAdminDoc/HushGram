/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.headerline

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide the line under names (#771): the hook is in the extension, and on every build of 456 the feed
 * header builder hands its label kinds to the extension right before it compares their count with 2,
 * then counts the answer, so the sliding line, the line that stays and the name-only header all follow
 * the filtered list.
 */
class HideHeaderLinePatchTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(HEADER_LINE_KINDS.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$HEADER_LINE_KINDS is not in the extension: $declared", HEADER_LINE_KINDS.substringAfter("->") in declared)
        assertTrue("$REEL_LINE is not in the extension: $declared", REEL_LINE.substringAfter("->") in declared)
        assertTrue("$TRANSLATE_PILL is not in the extension: $declared", TRANSLATE_PILL.substringAfter("->") in declared)
        assertTrue("$REEL_KINDS is not in the extension: $declared", REEL_KINDS.substringAfter("->") in declared)
    }

    /**
     * #787: 460 drops the reel line classes' toString, so the patch reads which class the line factory makes for each
     * kind and writes that into the extension's stub. On every build Translated with AI and Music each get their own
     * line class, and the stub answers the table, class names as Class.getName gives them.
     */
    @Test
    fun eachBuildTellsTheExtensionWhichKindEachReelLineClassIs() {
        var checked = 0
        val extension = ExtensionDex.classDef(REEL_KINDS.substringBefore("->"))
        for (bundle in bundles()) {
            val context = PatchContexts.of(reelClasses(bundle) + extension)
            val site = context.findReelLine()
            val byKind = site.kinds.associate { (type, kind) -> kind to type }
            for (kind in listOf("TRANSLATED_WITH_AI", "MUSIC", SPONSORED_KIND)) {
                val type = byKind[kind] ?: error("${bundle.name}: no line class read for $kind in ${site.kinds}")
                assertTrue("${bundle.name}: $type is a ${site.lineType}", site.lineType in context.classDefBy(type).interfaces)
            }
            assertEquals("${bundle.name}: Sponsored's class is the kept one", site.kept[0], byKind[SPONSORED_KIND])
            assertTrue("${bundle.name}: Translated with AI has a class of its own",
                site.kinds.none { (type, kind) -> type == byKind["TRANSLATED_WITH_AI"] && kind != "TRANSLATED_WITH_AI" })

            context.fillReelKinds(site)
            val stub = context.mutableClassDefBy(extension.type).methods.single {
                "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == REEL_KINDS.substringAfter("->")
            }.code()
            assertEquals("${bundle.name}: the stub loads the table", Opcode.CONST_STRING, stub[0].opcode)
            val table = ((stub[0] as ReferenceInstruction).reference as StringReference).string
            val translated = byKind.getValue("TRANSLATED_WITH_AI").removePrefix("L").removeSuffix(";").replace('/', '.')
            assertTrue("${bundle.name}: $table names $translated", "$translated=TRANSLATED_WITH_AI" in table.split(";"))
            assertEquals("${bundle.name}: and answers it", Opcode.RETURN_OBJECT, stub[1].opcode)
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION} is read", Fixtures.BUILDS, checked)
    }

    /**
     * #787: on every build the caption's translation pill builder asks the extension about the pill's kind right
     * before it switches on its ordinal, and a yes goes to the switch's default, Instagram's own empty pill.
     */
    @Test
    fun eachBuildAsksAboutTheTranslatePillBeforeItsSwitch() {
        var checked = 0
        for (bundle in bundles()) {
            val context = PatchContexts.of(FixtureDex.classesLoading(bundle, TRANSLATE_PILL_NAME))
            val site = context.findTranslatePill()
            val stock = context.pillMethod(site).code()

            // Read from the stock code: the ordinal of the kind, kept and switched on, the default a field read and returned.
            assertEquals("${bundle.name}: the kind's ordinal", "ordinal", (stock[site.ordinal].reference() as MethodReference).name)
            assertEquals("${bundle.name}: of the kind", site.kind, (stock[site.ordinal] as Instruction35c).registerC)
            assertEquals("${bundle.name}: kept", site.scratch, (stock[site.ordinal + 1] as OneRegisterInstruction).registerA)
            val switch = stock[site.none - 1]
            assertTrue("${bundle.name}: switched on", switch.opcode == Opcode.PACKED_SWITCH || switch.opcode == Opcode.SPARSE_SWITCH)
            assertEquals("${bundle.name}: the ordinal is what's switched on", site.scratch, (switch as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: the default reads the empty pill", Opcode.SGET_OBJECT, stock[site.none].opcode)
            assertEquals("${bundle.name}: and returns it", Opcode.RETURN_OBJECT, stock[site.none + 1].opcode)
            assertTrue("${bundle.name}: nothing branches onto the ordinal", branchesOnto(stock, site.ordinal).isEmpty())

            context.hideTranslatePill(site)
            val code = context.pillMethod(site).code()
            val hook = code[site.ordinal]
            assertEquals("${bundle.name}: the kind reaches the extension", TRANSLATE_PILL, hook.reference().toString())
            assertEquals("${bundle.name}: the kind is what's handed over", site.kind, (hook as Instruction35c).registerC)
            assertEquals("${bundle.name}: one value", 1, hook.registerCount)
            assertEquals("${bundle.name}: the answer", Opcode.MOVE_RESULT, code[site.ordinal + 1].opcode)
            assertEquals("${bundle.name}: in the scratch register", site.scratch, (code[site.ordinal + 1] as OneRegisterInstruction).registerA)
            val skip = code[site.ordinal + 2]
            assertEquals("${bundle.name}: a yes", Opcode.IF_NEZ, skip.opcode)
            assertEquals("${bundle.name}: on the answer", site.scratch, (skip as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: goes to the empty pill", unit(code, site.none + 3), unit(code, site.ordinal + 2) + (skip as OffsetInstruction).codeOffset)
            assertEquals("${bundle.name}: the empty pill is read there", Opcode.SGET_OBJECT, code[site.none + 3].opcode)
            assertEquals("${bundle.name}: then Instagram's ordinal", "ordinal", (code[site.ordinal + 3].reference() as MethodReference).name)
            assertEquals("${bundle.name}: the hook is there once", 1, code.count { it.reference()?.toString() == TRANSLATE_PILL })
            assertStockKept(bundle.name, stock, code.subList(0, site.ordinal) + code.subList(site.ordinal + 3, code.size))
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION} is read", Fixtures.BUILDS, checked)
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.pillMethod(site: TranslatePillSite): Method =
        mutableClassDefBy(site.owner).methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == site.method }

    /**
     * On every build the reel author row's props constructor first lets Sponsored and Paid partnership
     * lines through, then hands any other line to the extension with Instagram's empty line, and takes
     * the answer, cast back to a line, in the line's own register before Instagram's code runs.
     */
    @Test
    fun eachBuildHandsTheReelLineOverFirstThingInTheRowsProps() {
        var checked = 0
        for (bundle in bundles()) {
            val context = PatchContexts.of(reelClasses(bundle))
            val site = context.findReelLine()
            val stock = context.constructor(site).code()

            // The register is the line's own: Instagram stores it in a field of the line's type.
            val stored = stock.filter { it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerA == site.line }
                .map { (it.reference() as FieldReference).type }
            assertEquals("${bundle.name}: v${site.line} is the line", listOf(site.lineType), stored)
            assertEquals("${bundle.name}: Sponsored and Paid partnership", 2, site.kept.toSet().size)
            for (kept in site.kept) {
                val shape = context.classDefBy(kept)
                assertTrue("${bundle.name}: $kept is a ${site.lineType}", site.lineType in shape.interfaces)
                // Each kept shape holds its own label's state and nothing else.
                assertEquals("${bundle.name}: $kept's fields", 1, shape.fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) })
            }
            assertTrue("${bundle.name}: nothing branches onto the first instruction", branchesOnto(stock, 0).isEmpty())

            context.hideReelLine(site)
            val code = context.constructor(site).code()
            val first = 2 * site.kept.size + 4
            site.kept.forEachIndexed { index, kept ->
                val check = code[2 * index]
                assertEquals("${bundle.name}: asks whether it's a $kept", Opcode.INSTANCE_OF, check.opcode)
                assertEquals("${bundle.name}: of the line", site.line, (check as TwoRegisterInstruction).registerB)
                assertEquals("${bundle.name}: the kind", kept, (check.reference() as TypeReference).type)
                val pass = code[2 * index + 1]
                assertEquals("${bundle.name}: and lets it through", Opcode.IF_NEZ, pass.opcode)
                assertEquals("${bundle.name}: on the answer", check.registerA, (pass as OneRegisterInstruction).registerA)
                assertEquals("${bundle.name}: to Instagram's first instruction", unit(code, first) - unit(code, 2 * index + 1), (pass as OffsetInstruction).codeOffset)
            }
            val none = code[first - 4]
            assertEquals("${bundle.name}: the empty line", site.none, (none.reference() as FieldReference).let { "${it.definingClass}->${it.name}:${it.type}" })
            val hook = code[first - 3]
            assertEquals("${bundle.name}: reaches the extension", REEL_LINE, hook.reference().toString())
            val passed = (hook as Instruction35c).let { listOf(it.registerC, it.registerD).take(it.registerCount) }
            assertEquals("${bundle.name}: with the line and the empty line", listOf(site.line, (none as OneRegisterInstruction).registerA), passed)
            assertEquals("${bundle.name}: the answer", site.line, (code[first - 2] as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: takes the line's place", Opcode.MOVE_RESULT_OBJECT, code[first - 2].opcode)
            assertEquals("${bundle.name}: as a line", site.lineType, (code[first - 1].reference() as TypeReference).type)
            assertEquals("${bundle.name}: the hook is there once", 1, code.count { it.reference()?.toString() == REEL_LINE })
            assertStockKept(bundle.name, stock, code.subList(first, code.size))
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION} is read", Fixtures.BUILDS, checked)
    }

    /**
     * The row builder's classes and the line kinds' enum, every class the builder reads, makes or is
     * answered with, and every class the line factory (a static method of those taking a kind) makes.
     */
    private fun reelClasses(bundle: File): Collection<ClassDef> {
        val found = FixtureDex.classesLoadingAny(bundle, setOf(REEL_LINE_BUILDER, SPONSORED_KIND, PAID_KIND))
            .associateByTo(LinkedHashMap()) { it.type }
        val first = PatchContexts.of(found.values)
        fun named(methods: List<Method>): Set<String> = methods.flatMap { method ->
            method.code().flatMap { instruction ->
                when (val reference = instruction.reference()) {
                    is FieldReference -> listOf(reference.definingClass)
                    is MethodReference -> listOf(reference.definingClass, reference.returnType)
                    is TypeReference -> listOf(reference.type)
                    else -> emptyList()
                }
            }
        }.filter { it.startsWith("L") }.toSet()
        val touched = named(first.classesLoadingString(REEL_LINE_BUILDER).flatMap { it.methods }.filter { method ->
            first.loadsString(method, REEL_LINE_BUILDER)
        })
        for ((type, classDef) in FixtureDex.classes(bundle, touched - found.keys)) found[type] = classDef
        val factories = found.values.filter { it.type in touched }.flatMap { it.methods }.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.parameterTypes.any { found[it.toString()]?.superclass == "Ljava/lang/Enum;" }
        }
        for ((type, classDef) in FixtureDex.classes(bundle, named(factories) - found.keys)) found[type] = classDef
        return found.values
    }

    private fun unit(code: List<Instruction>, at: Int) = code.take(at).sumOf { it.codeUnits }

    private fun app.morphe.patcher.patch.BytecodePatchContext.constructor(site: ReelLineSite): Method =
        mutableClassDefBy(site.owner).methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == site.constructor }

    @Test
    fun eachBuildHandsTheKindsOverBeforeTheyAreCounted() {
        var checked = 0
        for (bundle in bundles()) {
            val context = PatchContexts.of(FixtureDex.classesLoading(bundle, FEED_HEADER_BUILDER))
            val site = context.findHeaderLine()
            val stock = context.method(site).code()

            // The site is Instagram's own count against 2, read from the stock code. 456.1's armeabi-v7a
            // build moves the 2 in from a high register between the count and the compare, and 458
            // sets up the state's arguments there (LX/02Sy;->A01 on 386421780), so moves are stepped over.
            val compared = (stock[site.at] as TwoRegisterInstruction).registerB
            val moves = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)
            var counted = site.at - 1
            var limit = compared
            while (stock[counted].opcode in moves) {
                val move = stock[counted] as TwoRegisterInstruction
                if (move.registerA == limit) limit = move.registerB
                assertTrue("${bundle.name}: a move keeps the count and the list", move.registerA != site.count && move.registerA != site.list)
                counted--
            }
            assertEquals("${bundle.name}: the count's result", Opcode.MOVE_RESULT, stock[counted].opcode)
            val size = stock[counted - 1]
            assertEquals("${bundle.name}: the count", "Ljava/util/List;->size()I", (size.reference() as MethodReference).let { "${it.definingClass}->${it.name}()${it.returnType}" })
            assertEquals("${bundle.name}: of the kinds list", site.list, (size as Instruction35c).registerC)
            assertEquals("${bundle.name}: compared", Opcode.IF_LT, stock[site.at].opcode)
            assertEquals("${bundle.name}: the count is what's compared", site.count, (stock[site.at] as TwoRegisterInstruction).registerA)
            val set = (counted - 2 downTo 0).first { stock[it].opcode.setsRegister() && (stock[it] as? OneRegisterInstruction)?.registerA == limit }
            assertEquals("${bundle.name}: against 2", 2, (stock[set] as NarrowLiteralInstruction).narrowLiteral)
            assertTrue("${bundle.name}: nothing branches onto the count's compare", branchesOnto(stock, site.at).isEmpty())

            context.hideHeaderLine(site)
            val code = context.method(site).code()
            val hook = code[site.at]
            assertEquals("${bundle.name}: the kinds reach the extension", HEADER_LINE_KINDS, hook.reference().toString())
            assertEquals("${bundle.name}: the kinds list is what's handed over", site.list, (hook as RegisterRangeInstruction).startRegister)
            assertEquals("${bundle.name}: the answer replaces the list", Opcode.MOVE_RESULT_OBJECT, code[site.at + 1].opcode)
            assertEquals("${bundle.name}: in its register", site.list, (code[site.at + 1] as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: and is counted again", "Ljava/util/List;->size()I", (code[site.at + 2].reference() as MethodReference).let { "${it.definingClass}->${it.name}()${it.returnType}" })
            assertEquals("${bundle.name}: the new list's count", site.list, (code[site.at + 2] as RegisterRangeInstruction).startRegister)
            assertEquals("${bundle.name}: into the compared register", site.count, (code[site.at + 3] as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: then Instagram's compare", Opcode.IF_LT, code[site.at + 4].opcode)
            assertEquals("${bundle.name}: the hook is there once", 1, code.count { it.reference()?.toString() == HEADER_LINE_KINDS })
            assertStockKept(bundle.name, stock, code.subList(0, site.at) + code.subList(site.at + 4, code.size))
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION} is read", Fixtures.BUILDS, checked)
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.method(site: HeaderLineSite): Method =
        mutableClassDefBy(site.owner).methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == site.method }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() }.filter { it != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this
    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
}
