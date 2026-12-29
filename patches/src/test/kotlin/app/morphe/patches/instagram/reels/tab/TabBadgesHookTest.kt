/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.shared.compat.AppCompatibilities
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide badges on tabs: the tab button's count update asks at its start and returns for a picked tab,
 * and the toasting badge (Home, Profile and Activity's buttons) asks as it's told whether its badge
 * shows, both with the tab button's own tab.
 */
class TabBadgesHookTest {
    private val extensionType = TAB_BADGE_HIDDEN.substringBefore("->")

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(extensionType).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$TAB_BADGE_HIDDEN is not in the extension: $declared", TAB_BADGE_HIDDEN.substringAfter("->") in declared)
    }

    /** On a button and badge shaped like 460's, both asks go first and land on the method's own code. */
    @Test
    fun bothAsksGoFirstAndFallThroughToInstagramsCode() {
        val context = PatchContexts.of(listOf(button(), base(), toasting(), ExtensionDex.classDef(extensionType)))
        val hooks = findTabBadges(TAB)
        assertEquals(BUTTON, hooks.update.definingClass)
        assertEquals("A03", hooks.tab.name)
        assertEquals("A0H", hooks.show.name)

        hideTabBadges(hooks)

        val update = context.mutableClassDefBy(BUTTON).methods.single { it.name == "A0D" }
        val code = update.code()
        assertEquals(Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
        assertEquals(listOf(0, 1), (code[0] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$BUTTON->A03:$TAB", code[1].referenceText())
        assertEquals(TAB_BADGE_HIDDEN, code[2].referenceText())
        assertEquals(Opcode.RETURN_VOID, code[5].opcode)
        assertEquals("a shown tab goes on to Instagram's own update", 6, branch(update, 4))
        assertEquals(Opcode.NEW_INSTANCE, code[6].opcode)

        val show = context.mutableClassDefBy(BASE).methods.single { it.name == "A0H" }
        val asked = show.code()
        assertEquals("the badge's tag", "Landroid/view/View;->getTag()Ljava/lang/Object;", asked[0].referenceText())
        assertEquals(listOf(2, 1), (asked[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals(BUTTON, asked[2].referenceText())
        assertEquals("another view's badge goes on as before", 10, branch(show, 3))
        assertEquals(TAB_BADGE_HIDDEN, asked[6].referenceText())
        assertEquals("a shown tab goes on as told", 10, branch(show, 8))
        assertEquals(Opcode.CONST_16, asked[9].opcode)
        assertEquals("a picked tab is told to hide its badge", 3, (asked[9] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IGET_OBJECT, asked[10].opcode)
    }

    /** Anything off the shape fails before anything is written, saying what it found. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        PatchContexts.of(listOf(button(withTab = false), base(), toasting(), ExtensionDex.classDef(extensionType)))
        val untabbed = assertThrows(PatchException::class.java) { findTabBadges(TAB) }
        assertTrue(untabbed.message, untabbed.message!!.contains("expected one field of the tab enum $TAB in the tab button $BUTTON, found 0"))

        PatchContexts.of(listOf(button(), base(), ExtensionDex.classDef(extensionType)))
        val noBadge = assertThrows(PatchException::class.java) { findTabBadges(TAB) }
        assertTrue(noBadge.message, noBadge.message!!.contains("$TOASTING_BADGE isn't in the app"))

        PatchContexts.of(listOf(button(), base(SHOW.replace("setVisibility", "setAlpha")), toasting(), ExtensionDex.classDef(extensionType)))
        val noShow = assertThrows(PatchException::class.java) { findTabBadges(TAB) }
        assertTrue(noShow.message, noShow.message!!.contains("expected one method of $BASE taking whether its badge shows, found 0"))
    }

    /**
     * In the declared build and the other ABIs: every tab the list offers is a tab of Instagram's tab
     * enum, so each pick reaches its tab, and both asks go in first with the method's own code and
     * jumps all still there after them.
     */
    @Test
    fun everyBuildAsksForEachTabsBadge() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val name = bundle.parentFile?.name ?: bundle.name
            val enums = FixtureDex.classesHolding(bundle, REELS_MODULE).filter { it.superclass == "Ljava/lang/Enum;" }
            val tabEnum = enums.single { enum -> enum.methods.any { m -> m.name == "<clinit>" && m.code().any { it.string() == REELS } } }
            val named = tabEnum.methods.single { it.name == "<clinit>" }.code().mapNotNull { it.string() }.toSet()
            for (tab in PICKED_TABS) assertTrue("$name: the tab enum has no $tab tab for its pick", tab in named)

            val buttons = FixtureDex.classesCreating(bundle, setOf(BADGE_UPDATE))
            val toasting = FixtureDex.classes(bundle, setOf(TOASTING_BADGE)).values.single()
            val base = FixtureDex.classes(bundle, setOf(toasting.superclass!!)).values.single()
            val context = PatchContexts.of(
                (buttons + tabEnum + toasting + base + ExtensionDex.classDef(extensionType)).distinctBy { it.type },
            )

            val hooks = findTabBadges(tabEnum.type)
            val tab = "${hooks.tab.definingClass}->${hooks.tab.name}:${hooks.tab.type}"
            assertEquals("$name: the tab button keeps its tab", tabEnum.type, hooks.tab.type)
            val updateStock = hooks.update.code()
            val updateTargets = hooks.update.jumpTargets()
            val showStock = hooks.show.code()
            val showTargets = hooks.show.jumpTargets()
            val view = hooks.show.localRegisterCount()
            // The toasting badge's own method on every build: it reads its badge through getBadge, then
            // that holder's visibility (getVisibility, renamed on armeabi-v7a and x86) and sets it.
            val calls = showStock.mapNotNull { it.reference() as? MethodReference }
            val holder = calls.firstOrNull { it.definingClass == base.type && it.name == "getBadge" && it.parameterTypes.isEmpty() }?.returnType
            assertTrue("$name: ${hooks.show.definingClass}->${hooks.show.name} reads no badge through getBadge", holder != null)
            assertTrue("$name: the badge's visibility is read", calls.any { it.definingClass == holder && it.parameterTypes.isEmpty() && it.returnType == "I" })
            assertTrue("$name: the badge's visibility is set", calls.any { it.definingClass == holder && it.name == "setVisibility" })

            hideTabBadges(hooks)

            val update = context.mutableClassDefBy(hooks.update.definingClass).methods.single { it.sameAs(hooks.update) }
            val code = update.code()
            assertEquals("$name: the update reads its tab", tab, code[1].referenceText())
            assertEquals("$name: the update asks", TAB_BADGE_HIDDEN, code[2].referenceText())
            assertEquals("$name: a picked tab returns", Opcode.RETURN_VOID, code[5].opcode)
            assertEquals("$name: a shown tab goes on to the update", 6, branch(update, 4))
            assertEquals("$name: the update's own code", updateStock.map { it.describe() }, code.drop(6).map { it.describe() })
            assertEquals(
                "$name: the update's jumps keep their places",
                updateTargets.map { it + 6 }.toSet() + 6,
                ImmutableMethod.of(update).jumpTargets(),
            )

            val show = context.mutableClassDefBy(hooks.show.definingClass).methods.single { it.sameAs(hooks.show) }
            val asked = show.code()
            assertEquals("$name: the badge's tag", "Landroid/view/View;->getTag()Ljava/lang/Object;", asked[0].referenceText())
            assertEquals("$name: the tag is a tab button", hooks.tab.definingClass, asked[2].referenceText())
            assertEquals("$name: the badge reads its tab", tab, asked[5].referenceText())
            assertEquals("$name: the badge asks", TAB_BADGE_HIDDEN, asked[6].referenceText())
            assertEquals("$name: a picked tab hides its badge", view + 1, (asked[9] as OneRegisterInstruction).registerA)
            assertEquals("$name: another view's badge goes on", 10, branch(show, 3))
            assertEquals("$name: a shown tab goes on", 10, branch(show, 8))
            assertEquals("$name: the badge's own code", showStock.map { it.describe() }, asked.drop(10).map { it.describe() })
            assertEquals(
                "$name: the badge's jumps keep their places",
                showTargets.map { it + 10 }.toSet() + 10,
                ImmutableMethod.of(show).jumpTargets(),
            )
        }
    }

    private fun button(withTab: Boolean = true): ClassDef = ImmutableClassDef(
        BUTTON, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, "Ljava/lang/Object;", null, null, null,
        if (withTab) listOf(ImmutableField(BUTTON, "A03", TAB, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)) else emptyList(),
        listOf(method(BUTTON, "A0D", listOf("I", "Ljava/lang/Long;"), 4, "new-instance v0, $BADGE_UPDATE\nreturn-void")),
    )

    private fun base(show: String = SHOW): ClassDef = ImmutableClassDef(
        BASE, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, "Landroid/widget/FrameLayout;", null, null, null, emptyList(),
        listOf(
            method(BASE, "A0H", listOf("Z"), 4, show),
            // A setter of the same shape that leaves the badge's visibility alone.
            method(BASE, "setShouldToast", listOf("Z"), 2, "iput-boolean p1, p0, $BASE->A0Y:Z\nreturn-void"),
        ),
    )

    private fun toasting(): ClassDef = ImmutableClassDef(
        TOASTING_BADGE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, BASE, null, null, null, emptyList(), emptyList(),
    )

    private fun method(type: String, name: String, parameters: List<String>, registers: Int, smali: String): Method {
        val mutable = MutableMethod(
            ImmutableMethod(
                type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V", AccessFlags.PUBLIC.value, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, smali)
        return ImmutableMethod.of(mutable)
    }

    /** Where the branch at [at] in [method] lands. */
    private fun branch(method: MutableMethod, at: Int): Int =
        (method.implementation!!.instructions[at] as BuilderOffsetInstruction).target.location.index

    private fun Method.sameAs(other: Method): Boolean = name == other.name && returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = when (val reference = reference()) {
        is TypeReference -> reference.type
        null -> null
        else -> reference.toString()
    }

    private fun Instruction.string(): String? =
        if (opcode != Opcode.CONST_STRING && opcode != Opcode.CONST_STRING_JUMBO) null else (reference() as StringReference).string

    /** The instruction without its branch offset, a widened goto reading as a goto. */
    private fun Instruction.describe(): String = buildString {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        append("$kind")
        if (this@describe is OneRegisterInstruction) append(" v$registerA")
        if (this@describe is TwoRegisterInstruction) append(" v$registerB")
        if (this@describe is FiveRegisterInstruction) append(" {$registerCount: v$registerC v$registerD v$registerE v$registerF v$registerG}")
        if (this@describe is RegisterRangeInstruction) append(" {v$startRegister..${startRegister + registerCount}}")
        referenceText()?.let { append(" $it") }
    }

    private companion object {
        const val BUTTON = "LX/0btn;"
        const val BASE = "LX/0bdg;"
        const val TAB = "LX/0tab;"
        const val HOLDER = "LX/0hld;"

        /** The tabs the list offers, as TabBadges.CHOICES names them. */
        val PICKED_TABS = listOf("FEED", "SEARCH", "CLIPS", "DIRECT", "NEWS", "PROFILE")

        /** 460's `01Ak.A0H` in small: it keeps whether the badge shows, then sets the badge's visibility. */
        val SHOW = """
            iget-object v0, p0, $BASE->A0h:$HOLDER
            iput-boolean p1, p0, $BASE->A0V:Z
            const/16 v1, 0x8
            if-eqz p1, :set
            const/4 v1, 0x0
            :set
            invoke-interface { v0, v1 }, $HOLDER->setVisibility(I)V
            return-void
        """.trimIndent()
    }
}
