/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val GIF_INSTAGRAM_NATIVE = "$EXTENSION_PACKAGE/comment/CommentGifInstagramNative;"
/** The status of Where favorite GIFs go (#1136), which a build can lack while Favorite comment GIFs goes in. */
internal const val GIF_INSTAGRAM_STATUS = "commentGifInstagram"
/** Instagram's model of a GIF's file, the one its GIF picker and chats hand around. Its name is Instagram's own. */
internal const val GIF_URL = "Lcom/instagram/model/mediasize/GifUrlImpl;"
private const val GIF_URL_JSON = "Lcom/instagram/model/mediasize/GifUrlImpl__JsonHelper;"
private const val GIF_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val FLOAT = "Ljava/lang/Float;"
private const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
private const val OBJECTS = "[Ljava/lang/Object;"
/** What Instagram's save of a chat's GIF to the favorites logs when it isn't handed a file. */
private const val SAVE_GIF_FAILURE = "saveGif - url unexpected null pointer "
private const val SAVE_STICKER_FAILURE = "saveSticker - stickerId is empty"
private const val SAVE_GIF_MUTATION = "IGSaveGifMutation"
private const val APP_SCOPE = "Lcom/instagram/common/coroutines/dispatchers/IgApplicationScope;"
private const val CONST_MODULE = "ConstAnalyticsModule"
/** The name the save's analytics module is given. The GIF save only checks it's there. */
private const val MODULE_NAME = "comments"

/**
 * The keys of the file Instagram's save takes, as its GIF model writes them, in the order the save
 * bridge's array holds them, each with the type its field keeps. A comment GIF's fixed_height
 * rendition lists the same keys.
 */
internal val GIF_FILE_KEYS = listOf("url" to STRING, "webp" to STRING, "mp4" to STRING, "width" to FLOAT,
    "height" to FLOAT, "size" to INTEGER, "webp_size" to INTEGER, "mp4_size" to INTEGER)

/** The comment GIF reads on [GIF_INSTAGRAM_NATIVE], in the order [GifInstagramPlan.reads] pairs them. */
internal val GIF_INSTAGRAM_READS = listOf("gifId", "gifUsername", "gifSize", "gifWebpSize", "gifMp4Size")
internal val GIF_INSTAGRAM_SAVE = listOf(OBJECT, OBJECT, STRING, STRING, OBJECTS)

/**
 * Where favorite GIFs go (#1136): what the save of a comment GIF to Instagram's own favorites takes.
 * [id] and [username] are the comment GIF's own, and [size], [webpSize] and [mp4Size] its
 * fixed_height rendition's, each proved the way the other GIF reads are. [file] is each of
 * [GIF_FILE_KEYS]' fields on [GIF_URL], by the key its JSON writer writes it under. [save] is
 * Instagram's own save of a GIF a chat shows to the favorites of its GIF picker, on the instance
 * [instance] keeps, which sends the GIF with [kind] as its kind. [module] is the analytics module
 * the save is handed and [scheduler] the app-wide scheduler it runs its request on.
 */
internal class GifInstagramPlan(
    val id: MethodReference, val username: MethodReference, val size: MethodReference, val webpSize: MethodReference,
    val mp4Size: MethodReference, val file: List<FieldReference>, val save: MethodReference, val instance: FieldReference,
    val kind: FieldReference, val module: String, val scheduler: MethodReference,
) {
    /** Each read bridge on [GIF_INSTAGRAM_NATIVE], by name, with the getter it calls. */
    val reads: List<Pair<String, MethodReference>> get() = GIF_INSTAGRAM_READS.zip(listOf(id, username, size, webpSize, mp4Size))
}

/**
 * Where favorite GIFs go, or null after the patch log says why. Favorite comment GIFs still goes in
 * then, keeping GIFs in HushGram's list only, and the choice isn't offered.
 */
internal fun BytecodePatchContext.gifInstagramOrNull(classes: Map<String, ClassDef>): GifInstagramPlan? = try {
    findGifInstagram(classes)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Save comment photo goes in, and favorite GIFs stay in HushGram's list only.")
    null
}

private fun BytecodePatchContext.findGifInstagram(classes: Map<String, ClassDef>): GifInstagramPlan {
    if (GIF_INSTAGRAM_NATIVE !in classes) refuse("missing extension boundary $GIF_INSTAGRAM_NATIVE")
    fun clazz(type: String) = classes[type] ?: refuse("missing native class $type")

    // The comment GIF's own id and username, and its rendition's sizes.
    val id = gifId(classes)
    val (username) = gifGetters(classes, GIPHY, "username" to STRING)
    val parsed = classes.values.filter { GIPHY in it.interfaces && !treeBacked(it, classes) }.one("parsed $GIPHY")
    if (parsedTextField(parsed.methods.filter { it.matches(username) }.one("parsed $GIPHY username getter"), parsed.type)
            .toString() == id.second.toString()) refuse("parsed $GIPHY reads its username from its id's field")
    val (size, webpSize, mp4Size) = gifGetters(classes, GIF_RENDITION, "size" to INTEGER, "webp_size" to INTEGER,
        "mp4_size" to INTEGER)

    // Instagram's GIF file model, filled field by field as its JSON writer names them.
    val gifUrl = clazz(GIF_URL)
    requireConstructor(gifUrl, emptyList())
    val file = gifFileFields(gifUrl, clazz(GIF_URL_JSON))

    // Instagram's save of a chat's GIF to its favorites, on its one instance.
    val shaped = { method: Method -> method.publicInstance() && method.returnType == "V" && method.parameters().let { types ->
        types.size == 12 && types[0] == CONTEXT_TYPE && types[2] == GIF_SESSION && types[4] == GIF_URL &&
            types.subList(5, 7).all { it == INTEGER } && types.subList(7, 10).all { it == STRING } &&
            types.subList(10, 12).all { it == FUNCTION0 }
    } }
    val save = methodsBesideString(SAVE_GIF_FAILURE, classes).filter { method -> shaped(method) &&
        method.strings().let { SAVE_GIF_FAILURE in it && SAVE_STICKER_FAILURE in it }
    }.toList().one("save of a chat's GIF to the favorites")
    val helper = clazz(save.definingClass)
    requirePublic(helper)
    val instance = helper.fields.filter { it.type == helper.type && AccessFlags.STATIC.isSet(it.accessFlags) &&
        AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.FINAL.isSet(it.accessFlags) }.one("GIF save's instance")
    val module = clazz(save.parameters()[1])
    val scheduler = clazz(save.parameters()[3])
    for (type in listOf(module, scheduler)) {
        if (!AccessFlags.INTERFACE.isSet(type.accessFlags)) refuse("${type.type} is no longer an interface")
        requirePublic(type)
    }

    // It hands the GIF to Instagram's save mutation, on the scheduler it was handed, when the kind is a GIF's.
    val code = save.code()
    val mutationAt = code.indices.filter { at -> code[at].opcode == Opcode.INVOKE_STATIC && code[at].call()?.let { call ->
        call.returnType == "V" && call.parameters().size == 4 && call.parameters()[1] == GIF_SESSION &&
            call.parameters()[2] == scheduler.type && classes[call.definingClass]?.methods?.singleOrNull {
                AccessFlags.STATIC.isSet(it.accessFlags) && it.matches(call)
            }?.strings()?.contains(SAVE_GIF_MUTATION) == true
    } == true }.one("GIF save's $SAVE_GIF_MUTATION call")
    val kinds = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field()?.type == INTEGER }
    val kind = kinds.mapNotNull { code[it].field() }.distinctBy { it.toString() }.one("GIF save's GIF kind")
    val kindAt = kinds.first()
    val kindRegister = (code[kindAt] as OneRegisterInstruction).registerA
    if (code.subList(kindAt + 1, mutationAt).none { it.opcode in setOf(Opcode.IF_NE, Opcode.IF_EQ) &&
            (it as TwoRegisterInstruction).let { test -> test.registerA == kindRegister || test.registerB == kindRegister } }) {
        refuse("GIF save no longer tells a GIF by its kind")
    }
    val kindOwner = clazz(kind.definingClass)
    requirePublic(kindOwner)
    if (kindOwner.fields.none { it.name == kind.name && it.type == INTEGER && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            AccessFlags.STATIC.isSet(it.accessFlags) }) refuse("GIF kind isn't a public constant: $kind")

    // The module the save takes, a constant one named for where it's from, and the app-wide scheduler.
    val constant = classes.values.filter { module.type in it.interfaces && it.originalName() == CONST_MODULE }
        .one("$CONST_MODULE")
    requireConstructor(constant, listOf(STRING))
    val appWide = classes.values.filter { type -> scheduler.type in type.interfaces &&
        type.methods.any { method -> method.code().any { it.call()?.definingClass == APP_SCOPE } }
    }.one("app-wide scheduler")
    requirePublic(appWide)
    val getter = appWide.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
        it.parameterTypes.isEmpty() && it.returnType == appWide.type }.one("app-wide scheduler getter")

    GIF_INSTAGRAM_READS.forEach { stub(GIF_INSTAGRAM_NATIVE, it, listOf(OBJECT), OBJECT) }
    stub(GIF_INSTAGRAM_NATIVE, "save", GIF_INSTAGRAM_SAVE, "I")
    return GifInstagramPlan(id.first, username, size, webpSize, mp4Size, file, ImmutableMethodReference.of(save),
        ImmutableFieldReference.of(instance), ImmutableFieldReference.of(kind), constant.type,
        ImmutableMethodReference.of(getter))
}

/**
 * The comment GIF's id getter on [GIPHY], with the parsed class's field it answers. The tree-backed
 * class reads it through a getter of its tree superclass holding the hash of "id"
 * (`LX/012r;->A1W` on 386614099), so that's where the hash is looked for.
 */
private fun gifId(classes: Map<String, ClassDef>): Pair<MethodReference, FieldReference> {
    val type = classes[GIPHY] ?: refuse("missing native class $GIPHY")
    val models = classes.values.filter { GIPHY in it.interfaces }
    val tree = models.filter { treeBacked(it, classes) }.one("tree-backed $GIPHY")
    val parsed = models.filter { !treeBacked(it, classes) }.one("parsed $GIPHY")
    val key = "id".hashCode()
    val read = tree.methods.filter { method -> method.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(method.accessFlags) &&
        method.returnType == STRING && (method.holds(key) || method.inheritedRead(tree, classes)?.holds(key) == true)
    }.one("$GIPHY id getter")
    val getter = type.methods.filter { it.matches(read) && AccessFlags.ABSTRACT.isSet(it.accessFlags) }.one("$GIPHY id getter")
    if (!AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("$GIPHY id getter isn't public")
    val field = parsedTextField(parsed.methods.filter { it.matches(getter) }.one("parsed $GIPHY id getter"), parsed.type)
    return ImmutableMethodReference.of(getter) to field
}

/** The no-argument getter of a superclass of [owner] this getter's whole body hands itself to and answers from. */
private fun Method.inheritedRead(owner: ClassDef, classes: Map<String, ClassDef>): Method? {
    val code = code()
    if (code.size != 3 || code[0].opcode != Opcode.INVOKE_VIRTUAL) return null
    val call = code[0].call() ?: return null
    if (code[0].arguments() != listOf(implementation!!.registerCount - 1) || call.parameterTypes.isNotEmpty() ||
        call.returnType != returnType) return null
    val answer = (code[1] as? OneRegisterInstruction)?.registerA ?: return null
    if (code[1].opcode != Opcode.MOVE_RESULT_OBJECT || code[2].opcode != Opcode.RETURN_OBJECT ||
        (code[2] as OneRegisterInstruction).registerA != answer) return null
    var parent = owner.superclass
    val seen = mutableSetOf<String>()
    while (parent != null && seen.add(parent)) {
        if (parent == call.definingClass) {
            return classes[parent]?.methods?.singleOrNull { !AccessFlags.STATIC.isSet(it.accessFlags) && it.matches(call) }
        }
        parent = classes[parent]?.superclass
    }
    return null
}

private fun Method.holds(literal: Int) = code().any {
    it.opcode in setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4) &&
        (it as NarrowLiteralInstruction).narrowLiteral == literal
}

/**
 * The field of [gifUrl] for each of [GIF_FILE_KEYS]: the one its JSON writer, a static method of
 * [json] taking the model second, reads just before it writes the key. Each is a public field it
 * can be handed, a different one for each key.
 */
private fun gifFileFields(gifUrl: ClassDef, json: ClassDef): List<FieldReference> {
    val writer = json.methods.filter { method -> AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
        method.parameters().size == 2 && method.parameters()[1] == gifUrl.type && "url" in method.strings()
    }.one("$GIF_URL JSON writer")
    val code = writer.code()
    val model = writer.implementation!!.registerCount - 1
    val fields = GIF_FILE_KEYS.map { (key, type) ->
        val at = code.indices.filter { (code[it].reference() as? StringReference)?.string == key }.one("\"$key\" in $GIF_URL JSON writer")
        val read = code.subList(0, at).lastOrNull { it.opcode == Opcode.IGET_OBJECT }
            ?: refuse("$GIF_URL JSON writer writes $key from nothing it read")
        val field = read.field()!!
        if (field.definingClass != gifUrl.type || field.type != type || (read as TwoRegisterInstruction).registerB != model) {
            refuse("$GIF_URL JSON writer writes $key from something other than its own field")
        }
        if (gifUrl.fields.none { it.name == field.name && it.type == type && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                !AccessFlags.STATIC.isSet(it.accessFlags) && !AccessFlags.FINAL.isSet(it.accessFlags) }) {
            refuse("$GIF_URL $key field can't be set: $field")
        }
        ImmutableFieldReference.of(field)
    }
    if (fields.distinctBy { it.toString() }.size != fields.size) refuse("$GIF_URL JSON writer writes two keys from one field")
    return fields
}

/** Only called after [gifInstagramOrNull] found every step and checked every bridge. */
internal fun BytecodePatchContext.applyGifInstagram(plan: GifInstagramPlan) {
    for ((name, getter) in plan.reads) replace(stub(GIF_INSTAGRAM_NATIVE, name, listOf(OBJECT), OBJECT), 1, """
        check-cast p0, ${getter.definingClass}
        invoke-interface { p0 }, $getter
        move-result-object p0
        return-object p0
    """)
    // Each of the file's values goes in the field its key names, as Instagram's parser of the model would put it.
    val fill = plan.file.mapIndexed { at, field ->
        "const/4 v0, $at\naget-object v1, p4, v0\ncheck-cast v1, ${field.type}\niput-object v1, v2, $field"
    }.joinToString("\n")
    // p0 to p4 are v16 to v20. The save takes the GIF's kind twice, as a chat's own menu hands it a
    // GIF: once to tell it's a GIF, once for the note shown when it's saved. It takes no note action,
    // and nothing a sticker needs.
    replace(stub(GIF_INSTAGRAM_NATIVE, "save", GIF_INSTAGRAM_SAVE, "I"), 21,
        "new-instance v2, $GIF_URL\ninvoke-direct { v2 }, $GIF_URL-><init>()V\n$fill\n" + """
        sget-object v3, ${plan.instance}
        move-object/from16 v4, p0
        check-cast v4, $CONTEXT_TYPE
        new-instance v5, ${plan.module}
        const-string v6, "$MODULE_NAME"
        invoke-direct { v5, v6 }, ${plan.module}-><init>($STRING)V
        move-object/from16 v6, p1
        check-cast v6, $GIF_SESSION
        invoke-static {}, ${plan.scheduler}
        move-result-object v7
        move-object v8, v2
        sget-object v9, ${plan.kind}
        move-object v10, v9
        move-object/from16 v11, p2
        move-object/from16 v12, p3
        const/4 v13, 0x0
        const/4 v14, 0x0
        const/4 v15, 0x0
        invoke-virtual/range { v3 .. v15 }, ${plan.save}
        const/4 v0, 0x1
        return v0
    """.trimIndent())
}
