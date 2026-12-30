/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.ContractRules
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Ray-Ban Meta glasses and Cutouts labels go with the promotion pills (#1046). These hold, on the
 * real builds, the row of attributions under a reel's caption: right after the render casts an
 * attribution, the hook reads the attribution's type off it, asks the extension, and on a yes goes back
 * to the loop's hasNext, so the attribution is never added. They hold the list of every attribution
 * type the line under a reel's author picks its label from, which the extension gets right after it's
 * filled, and the comment bar's Try it button, whose shown answer goes through the extension right
 * before Instagram compares it. Everything else stays as it was.
 */
class ReelAttributionsFixtureTest {
    @Test
    fun eachDeclaredBuildSkipsAnAttributionTheExtensionLeavesOut() = forEachBuild(::skips)

    @Test
    fun eachDeclaredBuildHandsTheExtensionEveryAttributionTypeBeforeKeepingTheReelsOwn() = forEachBuild(::linesUp)

    @Test
    fun eachDeclaredBuildAsksTheExtensionBeforeShowingTheCommentBarsTryItButton() = forEachBuild(::hidesTryIt)

    @Test
    fun eachDeclaredBuildAsksTheExtensionBeforeBuildingTheGlassesLineUnderTheAuthor() = forEachBuild(::hidesGlassesLine)

    private fun forEachBuild(check: (File, String) -> Unit) {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                check(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        val builds = Fixtures.otherBuilds()
        for (apk in builds) check(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun linesUp(bundle: File, label: String) {
        val context = PatchContexts.of(typeClasses(bundle))
        val site = findAttributionTypesWhereItFits()
        assertNotNull("$label: the list of attribution types", site)
        site!!
        val before = site.method.implementation!!.instructions.toList()
        assertEquals("$label: answers a list", "Ljava/util/List;", site.method.returnType)
        assertEquals("$label: adds every type right before", "addAll", before[site.at - 1].methodName())
        assertEquals("$label: to v${site.list}", site.list, before[site.at - 1].firstRegister())
        assertEquals("$label: as a list", "Ljava/util/Arrays;->asList([Ljava/lang/Object;)Ljava/util/List;", before[site.at - 3].method())
        val array = (before[site.at - 5] as ReferenceInstruction).reference as TypeReference
        assertTrue("$label: of an array of the types", array.type.startsWith("[L"))
        assertTrue("$label: then goes over that list", before.drop(site.at).take(4).any { it.methodName() == "iterator" && it.firstRegister() == site.list })

        leaveOutPromotedAttributions(site)
        val after = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(CharSequence::toString) == site.method.parameterTypes.map(CharSequence::toString)
        }.implementation!!.instructions.toList()
        // The method ends in a switch's payload, whose alignment nop the insert can add or take away.
        val stock = before.filter { it.opcode != Opcode.NOP }
        val patched = after.filter { it.opcode != Opcode.NOP }

        assertEquals("$label: one instruction added", stock.size + 1, patched.size)
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, after[site.at].opcode)
        assertEquals("$label: the hook", LEAVE_OUT_PROMOTED_ATTRIBUTIONS, after[site.at].method())
        assertEquals("$label: with the list alone", site.list to 1, (after[site.at] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: the rest as it was", stock.map(::kind), (patched.take(site.at) + patched.drop(site.at + 1)).map(::kind))
    }

    private fun hidesTryIt(bundle: File, label: String) {
        val classes = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, COMMENT_BAR_LAYOUT))
        val context = PatchContexts.of(classes)
        val created = classes.flatMap { it.methods }.single { it.name == "onViewCreated" && loadsString(it, COMMENT_BAR_LAYOUT) }
        val site = findCommentBarCtaWhereItFits(created)
        assertNotNull("$label: the Try it button's show", site)
        site!!
        val before = site.method.implementation!!.instructions.toList()
        assertEquals("$label: in the controller", created.definingClass, site.method.definingClass)
        assertTrue("$label: a static method", AccessFlags.STATIC.isSet(site.method.accessFlags))
        assertEquals("$label: compares", Opcode.IF_NE, before[site.at].opcode)
        assertEquals("$label: what it worked out", site.shown, (before[site.at] as TwoRegisterInstruction).registerA)
        assertEquals("$label: right after working it out", Opcode.MOVE_RESULT, before[site.at - 1].opcode)
        assertEquals("$label: then shows the button", "setVisibility", before[site.at + 1].methodName())

        hideCommentBarCta(site)
        val after = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(CharSequence::toString) == site.method.parameterTypes.map(CharSequence::toString)
        }.implementation!!.instructions.toList()

        val at = site.at
        assertEquals("$label: two instructions added", before.size + 2, after.size)
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, after[at].opcode)
        assertEquals("$label: the hook", SHOW_COMMENT_BAR_CTA, after[at].method())
        assertEquals("$label: with what it worked out", site.shown to 1, (after[at] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, after[at + 1].opcode)
        assertEquals("$label: into the same register", site.shown, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: which Instagram compares", Opcode.IF_NE, after[at + 2].opcode)
        val gone = after[(after[at + 2] as BuilderOffsetInstruction).target.location.index]
        assertEquals("$label: anything but 1 goes to Instagram's gone", Opcode.CONST_16, gone.opcode)
        assertEquals("$label: of 8", 8, (gone as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$label: the rest as it was", before.map(::kind), (after.take(at) + after.drop(at + 2)).map(::kind))
    }

    /**
     * The builder of the glasses line under a reel's author (#1046, S22 2026-12-29), found among every
     * class loading the wearables label's key as the patcher's literal index picks them, asks the
     * extension first, and a yes goes to its own load of Instagram's no line; the rest stays as it was.
     */
    private fun hidesGlassesLine(bundle: File, label: String) {
        val classes = glassesClasses(bundle)
        val context = PatchContexts.of(classes)
        val site = findGlassesSubtitleWhereItFits()
        assertNotNull("$label: the glasses line's builder", site)
        site!!
        val before = site.method.implementation!!.instructions.toList()
        assertTrue("$label: a static method", AccessFlags.STATIC.isSet(site.method.accessFlags))
        assertTrue("$label: reads the wearables attribution", before.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == WEARABLES_ATTRIBUTION })
        assertEquals("$label: Instagram's none, a singleton", Opcode.SGET_OBJECT, before[site.none].opcode)
        assertEquals("$label: answered right after", Opcode.RETURN_OBJECT, before[site.none + 1].opcode)

        // The contract rules pick it by its shape and both keys, and no other method of the app.
        val picked = classes.flatMap { it.methods }.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("LX/") &&
                method.parameterTypes.map(CharSequence::toString).let { it.size == 1 && it[0].startsWith("LX/") } &&
                method.implementation?.instructions?.toList().let { code ->
                    code != null && listOf(WEARABLES_ATTRIBUTION, WEARABLES_LABEL).all { key ->
                        code.any { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == key }
                    }
                }
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the rules pick the builder alone", listOf("${site.method.definingClass}->${site.method.name}"), picked)
        val rules = ContractRules.readLines().map { it.trim() }
        for (kind in listOf("start-call", "once-call")) {
            val rule = "$kind $HIDE_GLASSES_SUBTITLE in static (LX/*;)LX/*; holding const:0x9ca14694 const:0xd4837a98"
            assertTrue("no rule: $rule", rule in rules)
        }

        hideGlassesSubtitle(site)
        val after = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(CharSequence::toString) == site.method.parameterTypes.map(CharSequence::toString)
        }.implementation!!.instructions.toList()

        assertEquals("$label: three instructions added", before.size + 3, after.size)
        assertEquals("$label: the call first", HIDE_GLASSES_SUBTITLE, after[0].method())
        assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, after[1].opcode)
        assertEquals("$label: into v0", 0, (after[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: a yes", Opcode.IF_NEZ, after[2].opcode)
        assertEquals("$label: goes to Instagram's none", site.none + 3, (after[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: the rest as it was", before.map(::kind), after.drop(3).map(::kind))
    }

    /**
     * Every class with code loading the wearables label's key, the way the patcher's literal index
     * picks them, and the classes their static one-object methods answer, load and make, which the
     * finder reads the interfaces of.
     */
    private fun glassesClasses(bundle: File): List<ClassDef> {
        val loading = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val loads = classDef.methods.any { method ->
                    method.implementation?.instructions?.any { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == WEARABLES_LABEL } == true
                }
                if (loads) loading += ImmutableClassDef.of(classDef)
            }
        }
        val named = loading.flatMap { it.methods }.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1 }.flatMap { method ->
            val code = method.implementation?.instructions?.toList() ?: emptyList()
            listOf(method.returnType) + code.mapNotNull { instruction ->
                when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                    is TypeReference -> reference.type
                    is FieldReference -> reference.type
                    else -> null
                }
            }
        }.toSet() - loading.map { it.type }.toSet()
        return loading + FixtureDex.classes(bundle, named).values
    }

    private fun skips(bundle: File, label: String) {
        val context = PatchContexts.of(rowClasses(bundle))
        val site = findAttributionSkipWhereItFits()
        assertNotNull("$label: the row's loop", site)
        site!!
        val before = site.method.implementation!!.instructions.toList()
        assertEquals("$label: casts the attribution right before", Opcode.CHECK_CAST, before[site.at - 1].opcode)
        assertEquals("$label: v${site.entry} is the attribution", site.entry, (before[site.at - 1] as OneRegisterInstruction).registerA)
        assertTrue("$label: the type is the attribution's own field", site.type.startsWith(
            ((before[site.at - 1] as ReferenceInstruction).reference as TypeReference).type + "->",
        ))
        assertEquals("$label: the loop's hasNext", "Ljava/util/Iterator;->hasNext()Z", before[site.next].method())
        assertTrue("$label: a free local an iget can name", site.free in 0..15)

        skipPromotedAttributions(site)
        val after = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(CharSequence::toString) == site.method.parameterTypes.map(CharSequence::toString)
        }.implementation!!.instructions.toList()

        assertEquals("$label: five instructions added", before.size + 5, after.size)
        val at = site.at
        assertEquals("$label: the attribution copied", Opcode.MOVE_OBJECT_FROM16, after[at].opcode)
        assertEquals("$label: from its register", site.free to site.entry, (after[at] as TwoRegisterInstruction).let { it.registerA to it.registerB })
        assertEquals("$label: its type read", Opcode.IGET_OBJECT, after[at + 1].opcode)
        assertEquals("$label: off the type field", site.type, (after[at + 1] as ReferenceInstruction).reference.toString())
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, after[at + 2].opcode)
        assertEquals("$label: the hook", HIDE_ATTRIBUTION, after[at + 2].method())
        assertEquals("$label: with the type alone", site.free to 1, (after[at + 2] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, after[at + 3].opcode)
        assertEquals("$label: a yes skips", Opcode.IF_NEZ, after[at + 4].opcode)
        assertEquals("$label: to the loop's hasNext", site.next, (after[at + 4] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: the rest as it was", before.map(::kind), (after.take(at) + after.drop(at + 5)).map(::kind))
    }

    /** The patcher may widen a jump the insert pushes past its reach, which changes nothing. */
    private fun kind(instruction: Instruction): Opcode = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Instruction.method(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    private fun Instruction.methodName(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.name

    private fun Instruction.firstRegister(): Int = when (this) {
        is RegisterRangeInstruction -> startRegister
        is FiveRegisterInstruction -> registerC
        else -> -1
    }

    /** The classes loading the first of the attribution types with their string pools, and the classes with a method making an array of the enum. */
    private fun typeClasses(bundle: File): List<ClassDef> {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, ATTRIBUTION_TYPES.first()))
        val arrays = loading.filter { it.superclass == "Ljava/lang/Enum;" }.map { "[${it.type}" }.toSet()
        assertTrue("no enum loads \"${ATTRIBUTION_TYPES.first()}\"", arrays.isNotEmpty())
        val makers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in arrays } }) { method ->
            method.implementation?.instructions?.any {
                (it.opcode == Opcode.FILLED_NEW_ARRAY || it.opcode == Opcode.FILLED_NEW_ARRAY_RANGE) &&
                    ((it as ReferenceInstruction).reference as TypeReference).type in arrays
            } == true
        }.map { it.definingClass }.toSet()
        return (loading + FixtureDex.classes(bundle, makers).values).associateBy { it.type }.values.toList()
    }

    /** The classes loading the row's name with their string pools, the classes they test entries against, and those classes' field types. */
    private fun rowClasses(bundle: File): List<ClassDef> {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, ORGANIC_ATTRIBUTION))
        assertTrue("no class loads \"$ORGANIC_ATTRIBUTION\"", loading.isNotEmpty())
        val tested = loading.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .filter { it.opcode == Opcode.INSTANCE_OF }.map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet()
        val entries = FixtureDex.classes(bundle, tested).values
        val types = entries.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        return (loading + entries + FixtureDex.classes(bundle, types).values).associateBy { it.type }.values.toList()
    }
}
