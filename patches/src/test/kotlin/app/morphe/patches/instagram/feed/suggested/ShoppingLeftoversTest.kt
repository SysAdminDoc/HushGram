/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.DetachedCopy
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Hide shopping takes away besides the shopping bag: in every build a post's tags go through
 * ProductTags.tags on their way to the view a tap shows, the View shop bar's check through
 * ProductTags.shopBar on its way to its branch, and a profile's buttons through
 * ProductTags.profileButtons first thing in the split that lays them out.
 */
class ShoppingLeftoversTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(PRODUCT_TAGS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$PRODUCT_TAGS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(PRODUCT_TAG_LIST, SHOP_BAR, PROFILE_BUTTONS, "$PRODUCT_TAGS->$PRODUCT_TAG_STUB(Ljava/lang/Object;)Z")) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
        assertEquals(SHOPPING, ExtensionDex.stringConstant(PRODUCT_TAGS, "SHOPPING"))
        assertEquals(SHOP, ExtensionDex.stringConstant(PRODUCT_TAGS, "SHOP"))
    }

    @Test
    fun eachDeclaredBuildHidesTheShopping() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hidesTheShopping(slice(bundle), bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHidesTheShopping() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            hidesTheShopping(slice(apk), apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
    }

    /** A build without Instagram's product tag keeps a post's tags whole, and the rest still goes in. */
    @Test
    fun withoutTheProductTagTheTagsStay() {
        val context = PatchContexts.of(firstSlice.filter { it.type != PRODUCT_TAG })
        val failure = assertThrows(PatchException::class.java) { context.findProductTagLists() }
        assertTrue(failure.message!!, failure.message!!.contains("$PRODUCT_TAG isn't in this build"))
        assertNull(context.productTagListsOrWarn())
        context.findShopBarBranch()
        context.findProfileButtonSplit()
    }

    /** Without the method reading the bar's constant, the bar stays. */
    @Test
    fun withoutTheBarsCheckTheBarStays() {
        val owner = PatchContexts.of(firstSlice).findShopBarBranch().method.type
        val context = PatchContexts.of(firstSlice.filter { it.type != owner })
        val failure = assertThrows(PatchException::class.java) { context.findShopBarBranch() }
        assertTrue(failure.message!!, failure.message!!.contains("found 0"))
        assertNull(context.shopBarBranchOrWarn())
    }

    /** Without Instagram's order of the buttons, the split can't be told apart, and the Shop button stays. */
    @Test
    fun withoutTheButtonsOrderTheShopButtonStays() {
        val comparators = firstSlice.filter { "Ljava/util/Comparator;" in it.interfaces }.map { it.type }.toSet()
        val context = PatchContexts.of(firstSlice.filter { it.type !in comparators })
        val failure = assertThrows(PatchException::class.java) { context.findProfileButtonSplit() }
        assertTrue(failure.message!!, failure.message!!.contains("expected one Comparator"))
        assertNull(context.profileButtonSplitOrWarn())
    }

    /**
     * Finds all three parts on [classes], writes them and checks each method around its hook: the
     * hook takes the value Instagram was about to use and its answer goes back into the same register,
     * and Instagram's own code is kept.
     */
    private fun hidesTheShopping(classes: List<ClassDef>, label: String) {
        val context = PatchContexts.of(classes)
        val tags = context.findProductTagLists()
        val bar = context.findShopBarBranch()
        val split = context.findProfileButtonSplit()
        if (label == "instagram-460.0.0.45.74-386614099.apks") {
            // Read off the dex by hand: the feed photo's binder and a merged lambda binding the same view.
            assertEquals(label, setOf("LX/044c;->A04", "LX/0Jua;->A0F"), tags.methods.map(MethodName::toString).toSet())
            assertEquals(label, "LX/05wX;->A04", bar.method.toString())
            assertEquals(label, "LX/0Bff;->A00" to 3, split.method.toString() to split.list)
        }
        assertEquals("$label: both callers of the tags view", 2, tags.methods.size)
        val tagStock = tags.methods.associate { it.toString() to it.mutable(context).code() }
        val barStock = bar.method.mutable(context).code()
        val splitStock = split.method.mutable(context).code()

        tags.write(context)
        bar.write(context)
        split.write(context)

        for (name in tags.methods) {
            val code = name.mutable(context).code()
            val calls = code.indices.filter { code[it].isTagsCall() }
            assertEquals("$label $name: one hook per call", calls.size, code.count { it.calls(PRODUCT_TAG_LIST) })
            for (at in calls) {
                val list = code[at].listRegister()
                val hook = code[at - 2] as RegisterRangeInstruction
                assertEquals("$label $name: the list goes to the extension right before the call",
                    Opcode.INVOKE_STATIC_RANGE to PRODUCT_TAG_LIST, code[at - 2].opcode to code[at - 2].referenceText())
                assertEquals("$label $name: the list alone", list to 1, hook.startRegister to hook.registerCount)
                assertEquals("$label $name: and comes back into its register", Opcode.MOVE_RESULT_OBJECT to list,
                    code[at - 1].opcode to (code[at - 1] as OneRegisterInstruction).registerA)
            }
            assertEquals("$label $name: Instagram's code is kept", tagStock.getValue(name.toString()).shape(),
                code.filterIndexed { at, _ -> (at + 2) !in calls && (at + 1) !in calls }.shape())
        }
        val stub = context.mutableClassDefBy(PRODUCT_TAGS).methods.single { it.name == PRODUCT_TAG_STUB }.code()
        assertEquals("$label: the stub is an instance check of the product tag",
            listOf(Opcode.INSTANCE_OF to PRODUCT_TAG, Opcode.RETURN to null), stub.take(2).map { it.opcode to it.referenceText() })

        val barCode = bar.method.mutable(context).code()
        val readAt = barCode.indexOfFirst { it.referenceText() == bar.constant }
        val register = (barCode[readAt - 1] as OneRegisterInstruction).registerA
        assertEquals("$label: the branch on the check reads the extension's answer",
            listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ),
            barCode.subList(readAt - 5, readAt).map { it.opcode })
        assertEquals("$label: the check's answer goes to the extension", SHOP_BAR, barCode[readAt - 3].referenceText())
        assertEquals("$label: in the branch's register", listOf(register),
            (barCode[readAt - 3] as FiveRegisterInstruction).let { listOf(it.registerC) })
        assertEquals("$label: and comes back into it", register, (barCode[readAt - 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: the check is a static boolean call", "Z",
            ((barCode[readAt - 5] as ReferenceInstruction).reference as MethodReference).returnType)
        assertEquals("$label: one hook", 1, barCode.count { it.calls(SHOP_BAR) })
        assertEquals("$label: Instagram's code is kept", barStock.shape(), barCode.filterIndexed { at, _ -> at != readAt - 3 && at != readAt - 2 }.shape())

        val mutableSplit = split.method.mutable(context)
        val splitCode = mutableSplit.code()
        val kinds = mutableSplit.parameterRegisterNumber(split.list)
        val first = splitCode[0] as RegisterRangeInstruction
        assertEquals("$label: the kinds go to the extension first", Opcode.INVOKE_STATIC_RANGE to PROFILE_BUTTONS,
            splitCode[0].opcode to splitCode[0].referenceText())
        assertEquals("$label: the kinds alone", kinds to 1, first.startRegister to first.registerCount)
        assertEquals("$label: and come back into their register", Opcode.MOVE_RESULT_OBJECT to kinds,
            splitCode[1].opcode to (splitCode[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the kinds are a List", "Ljava/util/List;", mutableSplit.parameterTypes[split.list].toString())
        assertEquals("$label: Instagram's code is kept", splitStock.shape(), splitCode.drop(2).shape())
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.calls(hook: String) = referenceText() == hook

    private fun Instruction.isTagsCall(): Boolean {
        val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        return called.definingClass == TAGS_LAYOUT && called.name == "setTags" && "I" in called.parameterTypes.map(CharSequence::toString)
    }

    private fun Instruction.listRegister(): Int = when (this) {
        is RegisterRangeInstruction -> startRegister + 1
        is FiveRegisterInstruction -> registerD
        else -> error("not a call: $opcode")
    }

    private fun List<Instruction>.shape() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }
        .map { it.opcode.name + " " + (it.referenceText() ?: "") }

    private companion object {
        private val ENUM_NAMES = listOf(listOf(SHOPPING) + SHOP_BAR_KINDS, listOf(SHOP) + PROFILE_BUTTON_KINDS)

        /** The slice of the first declared build's bundle, for the tests that take something out of it. */
        val firstSlice: List<ClassDef> by lazy {
            val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
            slice(Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.first())
        }

        /**
         * The classes the three finders read: the product tag, every class calling the tags view's
         * setTags, the two enums, every class reading one of their fields (the bar's check, the
         * profile's header and the Comparator ordering the buttons), every class making that
         * Comparator, and the extension's ProductTags.
         */
        fun slice(bundle: File): List<ClassDef> {
            val found = mutableMapOf<String, ClassDef>()
            val enums = mutableSetOf<String>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val keep = classDef.type == PRODUCT_TAG || classDef.methods.any { method ->
                        method.implementation?.instructions?.any { instruction ->
                            val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                            called?.definingClass == TAGS_LAYOUT && called.name == "setTags"
                        } == true
                    }
                    val named = classDef.superclass == "Ljava/lang/Enum;" && classDef.strings().let { held -> ENUM_NAMES.any { held.containsAll(it) } }
                    if (named) enums += classDef.type
                    if ((keep || named) && classDef.type !in found) found[classDef.type] = DetachedCopy.of(classDef)
                }
            }
            FixtureDex.forEach(bundle) { dex ->
                if (dex.typeSection.none { it in enums }) return@forEach
                for (classDef in dex.classes) {
                    if (classDef.type in found) continue
                    val reads = classDef.methods.any { method ->
                        method.implementation?.instructions?.any { instruction ->
                            ((instruction as? ReferenceInstruction)?.reference as? FieldReference)?.definingClass in enums
                        } == true
                    }
                    if (reads) found[classDef.type] = DetachedCopy.of(classDef)
                }
            }
            val comparators = found.values.filter { "Ljava/util/Comparator;" in it.interfaces }.map { it.type }.toSet()
            for (maker in FixtureDex.classesCreating(bundle, comparators)) found.putIfAbsent(maker.type, maker)
            return found.values.toList() + ExtensionDex.classDef(PRODUCT_TAGS)
        }

        private fun ClassDef.strings(): Set<String> = methods.flatMapTo(HashSet()) { method ->
            method.implementation?.instructions?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }.orEmpty()
        }
    }
}
