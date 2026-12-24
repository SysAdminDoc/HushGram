/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.profilesaved

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.direct.lock.requirePublic
import app.morphe.patches.instagram.direct.lock.signature
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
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
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

/** Unsave button on Saved posts (#1142): each Saved tile is handed here as it binds, with its session, screen and post. */
internal const val SAVED_UNSAVE = "$EXTENSION_PACKAGE/misc/SavedUnsave;"
internal const val TILE_BOUND_HOOK = "$SAVED_UNSAVE->tileBound(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val MODULE_NAME_STUB = "moduleName"
internal const val UNSAVE_STUB = "unsave"
internal val UNSAVE_STUB_PARAMETERS = List(5) { "Ljava/lang/Object;" } + "I"

/** The name Saved's grid screen logs under, which its getModuleName() answers for All and your collections. */
internal const val SAVED_MODULE = "feed_saved_collections"

/**
 * The view model of Instagram's Clips template browser, which saves and unsaves a template's post with
 * the call this patch writes into the extension: Instagram's save controller, handed the post in a
 * holder, no listener, and the save state.
 */
internal const val TEMPLATE_BROWSER = "ClipsTemplateBrowserViewModel"

/** The save state enum's constants, by the names valueOf takes. */
internal const val SAVED_STATE = "SAVED"
internal const val NOT_SAVED_STATE = "NOT_SAVED"

/** The picture of each grid tile, which the media grid's tile binder takes. */
internal const val IMAGE_BUTTON = "Lcom/instagram/igds/components/imagebutton/IgImageButton;"

private const val ACTIVITY = "Landroid/app/Activity;"
private const val CONTEXT = "Landroid/content/Context;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

private fun refuseUnsave(why: String): Nothing = throw PatchException("$SAVED_PATCH: $why")

/**
 * One of Saved's tile binds and what the hook reads at its start: the tile's picture from the view
 * holder parameter, the session from the media grid binder the bind holds, the screen the bind holds,
 * and the post from the item parameter.
 */
internal class SavedTileBind(
    val method: MutableMethod,
    val holder: Int,
    val image: FieldReference,
    val binder: FieldReference,
    val session: FieldReference,
    val module: FieldReference,
    val item: Int,
    val media: FieldReference,
)

/**
 * Everything the button needs, proved before anything changes: the save controller's call and the
 * field holding the controller, the holder the post goes in, the post's type, where the screen's
 * getModuleName() is declared, and each of Saved's tile binds.
 */
internal class SavedTileTargets(
    val save: MethodReference,
    val controller: FieldReference,
    val holder: String,
    val media: String,
    val moduleName: MethodReference,
    val moduleNameOnInterface: Boolean,
    val binds: List<SavedTileBind>,
)

internal fun BytecodePatchContext.findSavedTileUnsaveOrSkip(): SavedTileTargets? = try {
    findSavedTileUnsave()
} catch (e: PatchException) {
    patchLog.warning("${e.message}. The unsave button on Saved posts isn't offered, and the rest of the patch goes on.")
    null
}

/**
 * The save call is the one the Clips template browser makes: in a method loading [TEMPLATE_BROWSER],
 * an instance call answering void, taking (Activity, Context, UserSession, a screen, a holder, a
 * listener, a state), on an object read from a static field of its own class, whose holder argument
 * is made right before from a post. The state is an enum whose class loads both constants' names and
 * has valueOf.
 *
 * Saved's tile binds are found from Saved's grid screen, the class whose getModuleName() loads
 * [SAVED_MODULE]: of the classes it makes, the methods handing a tile to the media grid's tile binder
 * (an instance call answering void that takes a Context first and an [IMAGE_BUTTON]). Each is an
 * instance method answering void that casts a parameter to the view holder it reads the picture from
 * and another to the item that holds one post field, reads the binder from a field of its own class,
 * and holds the screen in a field of a type declaring getModuleName(). Nothing jumps to its first
 * instruction, and it has four locals for the hook.
 */
internal fun BytecodePatchContext.findSavedTileUnsave(): SavedTileTargets {
    val browsers = classesLoadingString(TEMPLATE_BROWSER).flatMap { it.methods }.filter { loadsString(it, TEMPLATE_BROWSER) }
    val calls = browsers.flatMap { method -> saveCalls(method.implementation?.instructions?.toList() ?: emptyList()) }
    val call = calls.distinctBy { it.save.signature() }.singleOrNull()
        ?: refuseUnsave("expected one save call in the methods loading $TEMPLATE_BROWSER, found ${calls.size}")
    val save = call.save
    val types = save.parameterTypes.map(Any::toString)
    val module = types[3]
    val state = types[6]
    val stateClass = classDefByOrNull(state) ?: refuseUnsave("$state is missing")
    if (!AccessFlags.ENUM.isSet(stateClass.accessFlags)) refuseUnsave("$state isn't an enum")
    val valueOf = stateClass.methods.singleOrNull {
        it.name == "valueOf" && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf(STRING) && it.returnType == state
    } ?: refuseUnsave("$state has no valueOf(String)")
    val init = stateClass.methods.singleOrNull { it.name == "<clinit>" } ?: refuseUnsave("$state has no <clinit>")
    if (!loadsString(init, SAVED_STATE) || !loadsString(init, NOT_SAVED_STATE)) {
        refuseUnsave("$state doesn't name $SAVED_STATE and $NOT_SAVED_STATE")
    }
    // The extension's bridges name each of these from a package of their own.
    for (type in listOf(call.holder, call.media, module)) requirePublic(type, null, SAVED_PATCH)
    requirePublic(save.definingClass, save, SAVED_PATCH)
    requirePublic(state, valueOf, SAVED_PATCH)
    requirePublic(call.holder, holderConstructor(call), SAVED_PATCH)
    requirePublic(call.controller.definingClass, call.controller, SAVED_PATCH)
    val controller = classDefByOrNull(call.controller.definingClass)?.fields?.singleOrNull {
        it.name == call.controller.name && it.type == call.controller.type
    }
    if (controller == null || !AccessFlags.STATIC.isSet(controller.accessFlags)) refuseUnsave("${call.controller.signature()} isn't a static field")

    val screens = classesLoadingString(SAVED_MODULE).filter { screen ->
        screen.methods.any { it.name == "getModuleName" && it.parameterTypes.isEmpty() && it.returnType == STRING && loadsString(it, SAVED_MODULE) }
    }
    if (screens.isEmpty()) refuseUnsave("no screen's getModuleName() loads $SAVED_MODULE")
    val made = screens.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList() ?: emptyList() }
        .filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet()
    val binds = made.mapNotNull { classDefByOrNull(it) }.flatMap { maker -> maker.methods.filter { tileBinderCall(it) != null } }
    if (binds.isEmpty()) refuseUnsave("nothing Saved's screen makes hands a tile to the media grid's tile binder")
    // A method of another shape handing a tile on is left alone, with its reason in the log.
    val found = binds.mapNotNull { bind ->
        try {
            tileBind(bind, call.media)
        } catch (e: PatchException) {
            patchLog.warning("${e.message}. That tile bind keeps Instagram's own.")
            null
        }
    }
    if (found.isEmpty()) refuseUnsave("none of the ${binds.size} tile binds Saved's screen makes could be read")
    val owner = moduleNameOwner(found.map { it.module.type }.distinct().singleOrNull()
        ?: refuseUnsave("Saved's tile binds hold screens of different types"))
    requirePublic(owner.type, owner.method, SAVED_PATCH)

    val extension = classDefByOrNull(SAVED_UNSAVE) ?: refuseUnsave("the extension has no $SAVED_UNSAVE")
    extension.methods.singleOrNull {
        it.name == "tileBound" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == List(4) { OBJECT } &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuseUnsave("the extension has no public static $TILE_BOUND_HOOK")
    stub(MODULE_NAME_STUB, listOf(OBJECT), STRING)
    stub(UNSAVE_STUB, UNSAVE_STUB_PARAMETERS, "I")
    return SavedTileTargets(save, call.controller, call.holder, call.media, owner.method, owner.isInterface, found)
}

private class SaveCall(val save: MethodReference, val controller: FieldReference, val holder: String, val media: String)

private fun holderConstructor(call: SaveCall): MethodReference = ImmutableMethodReference(call.holder, "<init>", listOf(call.media), "V")

/**
 * Each call in [code] shaped like the save controller's: an instance call answering void with seven
 * arguments, (Activity, Context, UserSession, a screen, a holder, a listener, a state), on an object
 * read from a static field of its own class, whose holder was made right before from one post.
 */
private fun BytecodePatchContext.saveCalls(code: List<Instruction>): List<SaveCall> = code.indices.mapNotNull { at ->
    val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
    if (code[at].opcode != Opcode.INVOKE_VIRTUAL && code[at].opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@mapNotNull null
    val types = call.parameterTypes.map(Any::toString)
    if (call.returnType != "V" || types.size != 7 || types.subList(0, 3) != listOf(ACTIVITY, CONTEXT, USER_SESSION)) return@mapNotNull null
    val registers = registersOf(code[at])
    val controller = code.subList(0, at).lastOrNull {
        it.opcode == Opcode.SGET_OBJECT && (it as OneRegisterInstruction).registerA == registers[0]
    }?.let { (it as ReferenceInstruction).reference as FieldReference }
        ?.takeIf { it.type == call.definingClass && it.definingClass == call.definingClass } ?: return@mapNotNull null
    val made = code.subList(0, at).lastOrNull {
        it.opcode == Opcode.INVOKE_DIRECT && registersOf(it).firstOrNull() == registers[5]
    } ?: return@mapNotNull null
    val constructor = (made as ReferenceInstruction).reference as MethodReference
    if (constructor.name != "<init>" || constructor.parameterTypes.size != 1) return@mapNotNull null
    val media = constructor.parameterTypes.single().toString()
    val holder = classDefByOrNull(constructor.definingClass) ?: return@mapNotNull null
    if (types[4] !in holder.interfaces.map(Any::toString)) return@mapNotNull null
    SaveCall(call, controller, holder.type, media)
}

/** The media grid's tile binder [method] calls: an instance call answering void that takes a Context first and an [IMAGE_BUTTON]. */
private fun tileBinderCall(method: Method): MethodReference? = method.implementation?.instructions?.firstNotNullOfOrNull { instruction ->
    if (instruction.opcode != Opcode.INVOKE_VIRTUAL && instruction.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@firstNotNullOfOrNull null
    ((instruction as ReferenceInstruction).reference as MethodReference).takeIf { call ->
        val types = call.parameterTypes.map(Any::toString)
        call.returnType == "V" && types.firstOrNull() == CONTEXT && IMAGE_BUTTON in types
    }
}

/** Reads what the hook needs from one of Saved's tile binds, refusing when any of it isn't there once. */
private fun BytecodePatchContext.tileBind(bind: Method, media: String): SavedTileBind {
    val where = "${bind.definingClass}->${bind.name}"
    val binder = tileBinderCall(bind)!!
    if (AccessFlags.STATIC.isSet(bind.accessFlags) || bind.returnType != "V") refuseUnsave("$where isn't an instance method returning void")
    val code = bind.implementation!!.instructions.toList()
    val locals = bind.localRegisterCount()
    val parameters = bind.parameterTypes.map(Any::toString)
    if (parameters.any { it == "J" || it == "D" }) refuseUnsave("$where takes a wide parameter")
    val images = code.indices.filter { code[it].opcode == Opcode.IGET_OBJECT && code[it].field().type == IMAGE_BUTTON }
    val image = images.map { code[it].field() }.distinctBy { it.signature() }.singleOrNull()
        ?: refuseUnsave("$where doesn't read one $IMAGE_BUTTON field, found ${images.size}")
    val holder = images.map { parameterOf(code, it, (code[it] as TwoRegisterInstruction).registerB, locals) }.distinct().singleOrNull()
        ?: refuseUnsave("$where doesn't read the picture from one parameter")
    val binders = code.filter { it.opcode == Opcode.IGET_OBJECT && it.field().definingClass == bind.definingClass && it.field().type == binder.definingClass }
    val binderField = binders.map { it.field() }.distinctBy { it.signature() }.singleOrNull()
        ?: refuseUnsave("$where doesn't read the tile binder from one field of its own class")
    val sessions = classDefByOrNull(binder.definingClass)?.fields?.filter { it.type == USER_SESSION && !AccessFlags.STATIC.isSet(it.accessFlags) }.orEmpty()
    val session = sessions.singleOrNull() ?: refuseUnsave("${binder.definingClass} doesn't hold one session, found ${sessions.size}")
    val own = classDefByOrNull(bind.definingClass) ?: refuseUnsave("${bind.definingClass} is missing")
    val modules = own.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && declaresModuleName(it.type) }
    val module = modules.singleOrNull() ?: refuseUnsave("$where's class doesn't hold one screen, found ${modules.size}")
    // The item: the parameter the bind casts to a class whose chain holds one post field.
    val items = code.indices.filter { code[it].opcode == Opcode.CHECK_CAST }.mapNotNull { at ->
        val type = ((code[at] as ReferenceInstruction).reference as TypeReference).type
        val field = mediaFieldIn(type, media) ?: return@mapNotNull null
        parameterOf(code, at, (code[at] as OneRegisterInstruction).registerA, locals)?.let { it to field }
    }.distinctBy { "${it.first} ${it.second.signature()}" }
    val (item, mediaField) = items.singleOrNull() ?: refuseUnsave("$where doesn't cast one parameter to an item holding a post, found ${items.size}")
    if (holder == item) refuseUnsave("$where reads the picture and the post from the same parameter")
    // Redex merges look-alike methods into one that branches on a case: a bind that casts both before
    // anything branches binds only these, so the hook's own casts can't meet another kind.
    val branches = code.indexOfFirst { it is OffsetInstruction }.let { if (it < 0) code.size else it }
    val castEarly = code.indices.filter { it < branches && code[it].opcode == Opcode.CHECK_CAST }
        .mapNotNull { parameterOf(code, it, (code[it] as OneRegisterInstruction).registerA, locals) }.toSet()
    if (holder !in castEarly || item !in castEarly) refuseUnsave("$where doesn't cast its holder and item before it branches")
    if (0 in bind.jumpTargets()) refuseUnsave("something jumps to $where's first instruction")
    if (locals < 4) refuseUnsave("$where has fewer than four locals for the hook")
    val mutable = mutableClassDefBy(bind.definingClass).methods.single {
        it.name == bind.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == bind.returnType
    }
    return SavedTileBind(mutable, holder, image, binderField, session, module, item, mediaField)
}

private fun Instruction.field(): FieldReference = (this as ReferenceInstruction).reference as FieldReference

/**
 * The parameter (1 for p1) [register] holds at [at], following check-casts and object moves back from
 * [at] to the method's start, or null when something else wrote it.
 */
private fun parameterOf(code: List<Instruction>, at: Int, register: Int, locals: Int): Int? {
    var held = register
    for (back in at - 1 downTo 0) {
        val write = code[back]
        if (!write.opcode.setsRegister() || (write as? OneRegisterInstruction)?.registerA != held) continue
        when (write.opcode) {
            Opcode.CHECK_CAST -> continue
            Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 -> held = (write as TwoRegisterInstruction).registerB
            else -> return null
        }
    }
    return (held - locals).takeIf { it >= 1 }
}

/** The one instance field of type [media] in [type] or its superclasses, or null. */
private fun BytecodePatchContext.mediaFieldIn(type: String, media: String): FieldReference? {
    val found = mutableListOf<FieldReference>()
    var at: String? = type
    var steps = 0
    while (at != null && steps++ < 8) {
        val classDef = classDefByOrNull(at) ?: break
        found += classDef.fields.filter { it.type == media && !AccessFlags.STATIC.isSet(it.accessFlags) }
        at = classDef.superclass
    }
    return found.singleOrNull()
}

private fun BytecodePatchContext.declaresModuleName(type: String): Boolean =
    classDefByOrNull(type)?.methods?.any { it.name == "getModuleName" && it.parameterTypes.isEmpty() && it.returnType == STRING } == true

private class ModuleNameOwner(val type: String, val method: MethodReference, val isInterface: Boolean)

private fun BytecodePatchContext.moduleNameOwner(type: String): ModuleNameOwner {
    val classDef = classDefByOrNull(type) ?: refuseUnsave("$type is missing")
    val method = classDef.methods.single { it.name == "getModuleName" && it.parameterTypes.isEmpty() && it.returnType == STRING }
    return ModuleNameOwner(type, method, AccessFlags.INTERFACE.isSet(classDef.accessFlags))
}

private fun registersOf(instruction: Instruction): List<Int> = when (instruction) {
    is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD, instruction.registerE,
        instruction.registerF, instruction.registerG).take(instruction.registerCount)
    is RegisterRangeInstruction -> (instruction.startRegister until instruction.startRegister + instruction.registerCount).toList()
    else -> emptyList()
}

private fun BytecodePatchContext.stub(name: String, parameters: List<String>, returns: String): Method =
    classDefByOrNull(SAVED_UNSAVE)?.methods?.singleOrNull {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returns &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuseUnsave("the extension has no public static $SAVED_UNSAVE->$name")

/**
 * Writes both bridges and has each of Saved's tile binds hand its tile here first. The module name
 * bridge asks a screen for its name. The save bridge makes the holder from the post, picks the state
 * by name, and asks the controller with no listener, the way the template browser does. Either answers
 * null or 0 for a screen of another type.
 */
internal fun BytecodePatchContext.hookSavedTileUnsave(targets: SavedTileTargets) {
    val owner = mutableClassDefBy(SAVED_UNSAVE)
    val name = targets.moduleName
    val module = targets.save.parameterTypes[3].toString()
    val state = targets.save.parameterTypes[6].toString()
    replaceStub(owner, MODULE_NAME_STUB, 2, """
        instance-of v0, p0, ${name.definingClass}
        if-eqz v0, :other
        check-cast p0, ${name.definingClass}
        ${if (targets.moduleNameOnInterface) "invoke-interface" else "invoke-virtual"} { p0 }, ${name.signature()}
        move-result-object p0
        return-object p0
        :other
        const/4 p0, 0x0
        return-object p0
    """.trimIndent())
    // Eight locals for the call's range, then the six parameters, v8 to v13.
    replaceStub(owner, UNSAVE_STUB, 14, """
        instance-of v0, p3, $module
        if-eqz v0, :other
        sget-object v0, ${targets.controller.signature()}
        check-cast p0, $ACTIVITY
        move-object v1, p0
        check-cast p1, $CONTEXT
        move-object v2, p1
        check-cast p2, $USER_SESSION
        move-object v3, p2
        check-cast p3, $module
        move-object v4, p3
        check-cast p4, ${targets.media}
        new-instance v5, ${targets.holder}
        invoke-direct { v5, p4 }, ${targets.holder}-><init>(${targets.media})V
        const/4 v6, 0x0
        const-string v7, "$NOT_SAVED_STATE"
        if-eqz p5, :ask
        const-string v7, "$SAVED_STATE"
        :ask
        invoke-static { v7 }, $state->valueOf($STRING)$state
        move-result-object v7
        invoke-virtual/range { v0 .. v7 }, ${targets.save.signature()}
        const/4 v0, 0x1
        return v0
        :other
        const/4 v0, 0x0
        return v0
    """.trimIndent())
    for (bind in targets.binds) {
        bind.method.addInstructions(0, """
            move-object/from16 v0, p${bind.holder}
            check-cast v0, ${bind.image.definingClass}
            iget-object v0, v0, ${bind.image.signature()}
            move-object/from16 v1, p0
            iget-object v1, v1, ${bind.binder.signature()}
            iget-object v1, v1, ${bind.session.signature()}
            move-object/from16 v2, p0
            iget-object v2, v2, ${bind.module.signature()}
            move-object/from16 v3, p${bind.item}
            check-cast v3, ${bind.media.definingClass}
            iget-object v3, v3, ${bind.media.signature()}
            invoke-static/range { v0 .. v3 }, $TILE_BOUND_HOOK
        """.trimIndent())
    }
}

private fun replaceStub(owner: com.android.tools.smali.dexlib2.iface.ClassDef, name: String, registers: Int, body: String) {
    val mutable = owner as app.morphe.patcher.util.proxy.mutableTypes.MutableClass
    val stub = mutable.methods.single { it.name == name }
    val replacement = ImmutableMethod(stub.definingClass, stub.name, stub.parameters, stub.returnType,
        stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(registers, emptyList(), null, null)).toMutable().apply {
        addInstructionsWithLabels(0, body)
    }
    mutable.methods.remove(stub)
    mutable.methods.add(replacement)
}
