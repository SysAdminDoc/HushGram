/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.confirm

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A post held up from a grid (#603): its Like asks Ask before a like first, through the stub calling
 * it again, and its menu asks for each item's icon first and drops the items left out right before
 * its popup gets the rows, on every build of the version.
 */
class GridPeekTest {
    @Test
    fun eachDeclaredBuildAsksAndLeavesItemsOut() {
        val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
        val bundles = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        for (bundle in bundles) builds(bundle, bundle.name)
    }

    @Test
    fun eachOtherBuildAsksAndLeavesItemsOut() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val controller = FixtureDex.classesLoading(bundle, PEEK_CONTROLLER).single().type
        val near = FixtureDex.classesLoadingAny(bundle, setOf(PEEK_CONTROLLER, SOURCE_OF_LIKE)) { classDef ->
            classDef.fields.any { it.type == controller } || classDef.methods.any { method ->
                method.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? FieldReference)?.definingClass == controller
                } == true
            }
        }
        val held = near.single { it.type == controller }.fields.map { it.type }.filter { it.startsWith("L") }.toSet()
        val classes = (near + FixtureDex.classes(bundle, held).values).distinctBy { it.type } +
            listOf(ExtensionDex.classDef(LIKE_CONFIRM), ExtensionDex.classDef(PEEK_ITEMS))
        val context = PatchContexts.of(classes)

        val like = context.findPeekLike()
        val likeRegisters = like.like.implementation!!.registerCount
        askBeforePeekLike(like)
        val code = like.like.code()
        assertTrue("$label: ${like.like.definingClass}->${like.like.name} asks first", code[0].calls(HOLD_PEEK_LIKE))
        assertEquals("$label: with p0", likeRegisters - 1, (code[0] as RegisterRangeInstruction).startRegister)
        assertEquals(label, listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), code.subList(1, 4).map { it.opcode })
        assertEquals(label, 1, code.count { it.calls(HOLD_PEEK_LIKE) })
        assertTrue("$label: the stub calls the Like again",
            like.likeAgain.code().any { it.calls("${like.like.definingClass}->${like.like.name}()V") })

        val items = context.findPeekItems()
        val makerRegisters = items.maker.implementation!!.registerCount
        assertTrue("$label: the menu's rows go to its popup from the controller and where it refreshes: ${items.sites}",
            items.sites.size >= 2 && items.sites.any { it.first == controller } && items.sites.any { it.first != controller })
        context.leavePeekItemsOut(items)
        val made = items.maker.code()
        assertTrue("$label: the maker asks first", made[0].calls(PEEK_LEFT_OUT))
        assertEquals("$label: with the icon, p5", makerRegisters - 7 + 5, (made[0] as RegisterRangeInstruction).startRegister)
        assertEquals(label, listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, Opcode.RETURN_OBJECT), made.subList(1, 5).map { it.opcode })
        for ((type, shape, at) in items.sites) {
            val method = context.mutableClassDefBy(type).methods.single { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType == shape }
            val site = method.code()
            assertTrue("$label: $type rows first", site[at].calls(PEEK_ROWS))
            val popup = (site[at + 1] as ReferenceInstruction).reference as MethodReference
            assertEquals("$label: then the popup", listOf("Ljava/util/List;"), popup.parameterTypes.map(Any::toString))
            assertEquals("$label: the same list", (site[at] as RegisterRangeInstruction).startRegister, site[at + 1].registers()[1])
        }
        assertTrue("$label: the popup is a PopupWindow", context.classDefByOrNull(
            ((context.mutableClassDefBy(items.sites[0].first).methods.single {
                it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType == items.sites[0].second
            }.code()[items.sites[0].third + 1] as ReferenceInstruction).reference as MethodReference).definingClass,
        )?.superclass == "Landroid/widget/PopupWindow;")
        assertTrue("$label: the Like is public", AccessFlags.PUBLIC.isSet(like.like.accessFlags))
        contractPicks(bundle, label, like.like.definingClass + "->" + like.like.name, controller, items)
    }

    /** What the #603 rules in scripts/injected-mutation-contracts.txt pick: the hooked methods alone. */
    private fun contractPicks(bundle: File, label: String, like: String, controller: String, items: PeekItemsTargets) {
        val liked = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == CURRENT_SCANS } }) { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.isEmpty() &&
                method.code().any { it.calls(CURRENT_SCANS) } && method.code().any { it.calls(GET_ACTIVITY) }
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the holdPeek rule picks the Like alone", listOf(like), liked)

        val controllerClass = FixtureDex.classes(bundle, setOf(controller)).values.single()
        assertTrue("$label: the controller holds its name itself", controllerClass.methods.any { method ->
            method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == PEEK_CONTROLLER }
        })
        val makers = controllerClass.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("LX/") &&
                method.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Integer;", "Ljava/lang/Integer;", "Lkotlin/jvm/functions/Function0;", "I", "I", "Z")
        }.map { it.name }
        assertEquals("$label: the leftOut rule picks the maker alone", listOf(items.maker.name), makers)
        val builders = controllerClass.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString).let { it.size == 1 && it[0].startsWith("LX/") } &&
                method.code().any { call ->
                    call.opcode != Opcode.INVOKE_STATIC && call.opcode != Opcode.INVOKE_STATIC_RANGE &&
                        ((call as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                            it.definingClass.startsWith("LX/") && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/util/List;")
                        } == true
                }
        }.map { "${it.definingClass}->${it.name}" }
        val sites = items.sites.map { "${it.first}->${it.second.substringBefore('(')}" }
        assertEquals("$label: the rows rule in the controller picks its site alone", sites.filter { it.startsWith(controller) }, builders)

        val refreshed = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == ITAS } }) { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" && method.parameterTypes.map(Any::toString) == listOf("Z") &&
                method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == ITAS } &&
                method.code().any { it.calls(IMAGE_URL) } && method.code().any { it.calls(MEASURE_SPEC) }
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the rows rule for the refresh picks its site alone", sites.filterNot { it.startsWith(controller) }, refreshed)
    }

    private companion object {
        const val CURRENT_SCANS = "Lcom/instagram/common/ui/widget/imageview/IgProgressImageView;->getCurrentScans()Ljava/util/concurrent/atomic/AtomicInteger;"
        const val GET_ACTIVITY = "Landroidx/fragment/app/Fragment;->getActivity()Landroidx/fragment/app/FragmentActivity;"
        const val ITAS = "itas-android"
        const val IMAGE_URL = "Lcom/instagram/common/typedurl/SimpleImageUrl;-><init>(Ljava/lang/String;)V"
        const val MEASURE_SPEC = "Landroid/view/View\$MeasureSpec;->makeMeasureSpec(II)I"
    }

    private fun Instruction.calls(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction ->
            listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun com.android.tools.smali.dexlib2.iface.Method.code(): List<Instruction> =
        implementation?.instructions?.toList().orEmpty()
}
