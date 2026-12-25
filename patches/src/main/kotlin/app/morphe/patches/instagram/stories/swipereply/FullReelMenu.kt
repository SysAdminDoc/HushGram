/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.swipereply

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** What a skipped Watch full reel line is labelled with in the patch log. */
private const val FULL_REEL = "Watch full reel in the menu"
internal const val STORY_FULL_REEL = "$EXTENSION_PACKAGE/stories/StoryFullReel;"
internal const val STORY_FULL_REEL_READER = "$EXTENSION_PACKAGE/stories/StoryFullReelReader;"

/** Handed each new header line listener, with the story it was made for, its component and its kind. */
internal const val FULL_REEL_LINE = "$STORY_FULL_REEL->line(Landroid/view/View\$OnClickListener;Ljava/lang/Object;Ljava/lang/Object;I)V"

/** Asked first in each bind of the header's subtitle component. */
internal const val FULL_REEL_BIND = "$STORY_FULL_REEL->bind(Ljava/lang/Object;)V"

/** The extension's stub the patch fills: the line a listener of a kind goes on. */
internal const val FULL_REEL_READER_LINE = "line"
internal const val FULL_REEL_READER_LINE_SHAPE = "(Ljava/lang/Object;I)Landroid/view/View;"

/** What the header's subtitle component names itself with. */
internal const val FULL_REEL_MARK = "StoriesAdsSubtitleViewComponent"

private const val CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"
private const val FULL_REEL_ITEM = "Lcom/instagram/model/reels/ReelItem;"
private const val FULL_REEL_VIEW_STRING_SHAPE = "(Landroid/view/View;Ljava/lang/String;)V"

/*
 * Watch full reel in the menu (#1067), a switch of Stop swipe up to reply. A story that shares a reel
 * shows Watch full reel in its header, under the name, and a tap on that line opens the reel. The
 * header's subtitle component (0FnR on 386614099, the class whose constructor loads [FULL_REEL_MARK])
 * binds its two lines in one instance method (A0U) and gives a line that does something on a tap a
 * listener made with the binding, itself and a kind (0Awe(0GDP, 0FnR, int)). The listener's onClick
 * switches on that kind, and the kinds opening the full reel read one of the component's lines and
 * hand it to the binding's (View, String)V method (0GDP.A01), which hands the reel to the viewer
 * (0Qfp.FIK) with "watch_full_reel_header": kind 0x2f on the subtitle (A02), 0x2d on the second
 * line (A01).
 *
 * The patch reads those kinds and lines off onClick, fills StoryFullReelReader.line with them, puts
 * [FULL_REEL_LINE] at the end of the listener's constructor with the listener, the binding's story,
 * the component and the kind, and [FULL_REEL_BIND] first in the bind. A build where any of it can't
 * be told apart leaves only this switch out.
 */

/**
 * Where the hooks go: [component]'s bind [bind] taking [bindParameters] (its `this` in [bindThis]),
 * and the end ([constructorReturn]) of [listener]'s constructor taking [constructorParameters], whose
 * binding keeps the story in [item]. [lines] are the kinds opening the full reel and the component's
 * line each goes on.
 */
internal class FullReelSite(
    val component: String,
    val bind: String,
    val bindParameters: List<String>,
    val bindThis: Int,
    val listener: String,
    val constructorParameters: List<String>,
    val constructorReturn: Int,
    val constructorThis: Int,
    val item: String,
    val lines: List<Pair<Int, String>>,
)

/**
 * Finds the header's Watch full reel lines, or null after the patch log says why, so the rest of Stop
 * swipe up to reply still goes in. Throws when the extension lacks the hooks or the stub.
 */
internal fun BytecodePatchContext.findFullReelLines(): FullReelSite? {
    fun skip(why: String): FullReelSite? {
        patchLog.warning("$FULL_REEL: $why. Watch full reel stays on the story.")
        return null
    }
    val hook = classDefByOrNull(STORY_FULL_REEL) ?: throw PatchException("$FULL_REEL: the extension has no $STORY_FULL_REEL")
    for (wanted in listOf(FULL_REEL_LINE, FULL_REEL_BIND)) {
        if (hook.methods.none { "$STORY_FULL_REEL->${it.name}${it.fullReelShape()}" == wanted && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            throw PatchException("$FULL_REEL: the extension has no static $wanted")
        }
    }
    val reader = classDefByOrNull(STORY_FULL_REEL_READER) ?: throw PatchException("$FULL_REEL: the extension has no $STORY_FULL_REEL_READER")
    reader.methods.singleOrNull { it.name == FULL_REEL_READER_LINE && AccessFlags.STATIC.isSet(it.accessFlags) && it.fullReelShape() == FULL_REEL_READER_LINE_SHAPE }
        ?: throw PatchException("$FULL_REEL: $STORY_FULL_REEL_READER has no static $FULL_REEL_READER_LINE$FULL_REEL_READER_LINE_SHAPE")

    val components = classesLoadingString(FULL_REEL_MARK).filter { c -> c.methods.any { it.name == "<init>" && loadsString(it, FULL_REEL_MARK) } }
    val component = components.singleOrNull()
        ?: return skip("expected one class whose constructor loads \"$FULL_REEL_MARK\", found ${components.size}")

    // The component's methods making a listener of (binding, component, int).
    val made = component.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.flatMap { method ->
        method.fullReelCode().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.definingClass != component.type && it.isListenerConstructorOf(component.type) }
            .map { method to it }
    }
    val listenerTypes = made.map { it.second.definingClass }.toSet()
    val listenerType = listenerTypes.singleOrNull()
        ?: return skip("expected ${component.type} to make one kind of (binding, component, int) listener, found ${listenerTypes.size}")
    val binds = made.map { it.first }.distinct()
    val bind = binds.singleOrNull() ?: return skip("expected one bind of ${component.type} making its listeners, found ${binds.size}")
    val constructorRef = made.first().second
    val bindingType = constructorRef.parameterTypes[0].toString()

    val listener = classDefByOrNull(listenerType) ?: return skip("$listenerType isn't in the app")
    if (CLICK_LISTENER !in listener.interfaces) return skip("$listenerType isn't a click listener")
    val constructor = listener.methods.singleOrNull { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == constructorRef.parameterTypes.map(CharSequence::toString) }
        ?: return skip("$listenerType has no constructor taking ${constructorRef.parameterTypes}")
    val binding = classDefByOrNull(bindingType) ?: return skip("$bindingType isn't in the app")
    val items = binding.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FULL_REEL_ITEM }
    val item = items.singleOrNull() ?: return skip("expected $bindingType to keep one ReelItem, found ${items.size}")
    val opens = binding.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.fullReelShape() == FULL_REEL_VIEW_STRING_SHAPE && it.handsOnTheReel() }
    val open = opens.singleOrNull() ?: return skip("expected $bindingType to hand the reel on in one (View, String)V method, found ${opens.size}")

    val lines = listener.fullReelLines(component.type, bindingType, open.name)
        ?: return skip("$listenerType's onClick doesn't switch on its kind before ${bindingType}->${open.name}")
    if (lines.isEmpty()) return skip("no kind of $listenerType opens the full reel")

    // The constructor's end: one return-void nothing branches onto, every parameter as it came in.
    val code = constructor.fullReelCode()
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }
    val end = returns.singleOrNull() ?: return skip("expected $listenerType's constructor to return once, found ${returns.size}")
    if (end in constructor.jumpTargets()) return skip("a branch in $listenerType's constructor lands on its return, where the hook goes")
    val registers = constructor.implementation!!.registerCount
    val self = registers - 4
    if (self + 1 > 15) return skip("$listenerType's constructor holds its binding above v15")
    if (code.any { it.writesFullReelRegister(self, registers) }) return skip("$listenerType's constructor changes a parameter before it returns")

    if (0 in bind.jumpTargets()) return skip("a branch in ${component.type}->${bind.name} lands on its start, where the hook goes")
    val bindThis = bind.implementation!!.registerCount - bind.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } - 1

    return FullReelSite(
        component.type, bind.name, bind.parameterTypes.map(CharSequence::toString), bindThis,
        listenerType, constructor.parameterTypes.map(CharSequence::toString), end, self,
        "${item.definingClass}->${item.name}:${item.type}", lines,
    )
}

/**
 * Puts the hooks in: the listener's constructor hands itself, the binding's story, the component and
 * the kind on at its end, the bind asks first, and the stub answers each kind's line.
 */
internal fun BytecodePatchContext.moveFullReelLines(site: FullReelSite) {
    val listener = mutableClassDefBy(site.listener)
    val constructor = listener.methods.single { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == site.constructorParameters }
    val p0 = site.constructorThis
    // The binding's register holds the story from here on, so the four go on in a range.
    constructor.addInstructions(
        site.constructorReturn,
        """
            iget-object v${p0 + 1}, v${p0 + 1}, ${site.item}
            invoke-static/range { v$p0 .. v${p0 + 3} }, $FULL_REEL_LINE
        """,
    )
    val component = mutableClassDefBy(site.component)
    component.methods.single { it.name == site.bind && it.parameterTypes.map(CharSequence::toString) == site.bindParameters }.addInstructions(
        0,
        "invoke-static/range { v${site.bindThis} .. v${site.bindThis} }, $FULL_REEL_BIND",
    )
    // The stub's only registers are its two parameters: the kind counts down to each line's.
    val stub = StringBuilder()
    var at = 0
    site.lines.forEachIndexed { index, (kind, field) ->
        stub.append(
            """
                add-int/lit16 p1, p1, ${at - kind}
                if-nez p1, :other$index
                check-cast p0, ${site.component}
                iget-object p0, p0, $field
                return-object p0
                :other$index
            """,
        )
        at = kind
    }
    stub.append(
        """
            const/4 p0, 0x0
            return-object p0
        """,
    )
    mutableClassDefBy(STORY_FULL_REEL_READER).methods
        .single { it.name == FULL_REEL_READER_LINE && it.fullReelShape() == FULL_REEL_READER_LINE_SHAPE }
        .addInstructionsWithLabels(0, stub.toString())
}

/**
 * The kinds of this listener whose case in onClick hands one of [component]'s lines to [bindingType]'s
 * [open], each with that line's field, smallest first; null when onClick doesn't switch on a kind.
 */
private fun ClassDef.fullReelLines(component: String, bindingType: String, open: String): List<Pair<Int, String>>? {
    val click = methods.singleOrNull { it.name == "onClick" && it.fullReelShape() == "(Landroid/view/View;)V" } ?: return null
    val code = click.fullReelCode()
    val addresses = IntArray(code.size)
    var address = 0
    code.forEachIndexed { index, instruction ->
        addresses[index] = address
        address += instruction.codeUnits
    }
    val switches = code.indices.filter { code[it].opcode == Opcode.PACKED_SWITCH || code[it].opcode == Opcode.SPARSE_SWITCH }
    val switch = switches.singleOrNull() ?: return null
    val payloadAddress = addresses[switch] + (code[switch] as OffsetInstruction).codeOffset
    val payload = code.indices.firstOrNull { addresses[it] == payloadAddress }?.let { code[it] as? SwitchPayload } ?: return null
    val cases = payload.switchElements.mapNotNull { element ->
        val target = code.indices.firstOrNull { addresses[it] == addresses[switch] + element.offset } ?: return@mapNotNull null
        element.key to target
    }
    val starts = cases.map { it.second }.toSortedSet()
    val lines = mutableListOf<Pair<Int, String>>()
    code.indices.filter { index ->
        val called = (code[index] as? ReferenceInstruction)?.reference as? MethodReference
        code[index].opcode == Opcode.INVOKE_VIRTUAL && called != null && called.definingClass == bindingType && called.name == open &&
            called.fullReelShape() == FULL_REEL_VIEW_STRING_SHAPE
    }.forEach { call ->
        val start = starts.headSet(call + 1).lastOrNull() ?: return@forEach
        val view = (code[call] as FiveRegisterInstruction).registerD
        val read = (call - 1 downTo start).firstOrNull { code[it].writesFullReelRegister(view) } ?: return@forEach
        val field = (code[read] as? ReferenceInstruction)?.reference as? FieldReference
        if (code[read].opcode != Opcode.IGET_OBJECT || field?.definingClass != component) return@forEach
        for ((key, target) in cases) {
            if (target == start) lines += key to "${field.definingClass}->${field.name}:${field.type}"
        }
    }
    return lines.distinctBy { it.first }.sortedBy { it.first }
}

/** A constructor taking (binding, [component], int). */
private fun MethodReference.isListenerConstructorOf(component: String): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return returnType == "V" && parameters.size == 3 && parameters[0].startsWith("L") && parameters[1] == component && parameters[2] == "I"
}

/** Whether this hands a ReelItem on to an interface in a (ReelItem, x, String)V call. */
private fun Method.handsOnTheReel(): Boolean = fullReelCode().any { instruction ->
    val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
    (instruction.opcode == Opcode.INVOKE_INTERFACE || instruction.opcode == Opcode.INVOKE_INTERFACE_RANGE) && called != null &&
        called.returnType == "V" && called.parameterTypes.size == 3 && called.parameterTypes[0].toString() == FULL_REEL_ITEM &&
        called.parameterTypes[2].toString() == "Ljava/lang/String;"
}

/** Whether this writes [register] as its first register. */
private fun Instruction.writesFullReelRegister(register: Int): Boolean {
    if (!opcode.setsRegister() && !opcode.setsWideRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: (this as? TwoRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

/** Whether this writes a register from [from] up to [until], a constructor's parameters. */
private fun Instruction.writesFullReelRegister(from: Int, until: Int): Boolean = (from until until).any { writesFullReelRegister(it) }

private fun Method.fullReelShape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"

private fun MethodReference.fullReelShape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"

private fun Method.fullReelCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
