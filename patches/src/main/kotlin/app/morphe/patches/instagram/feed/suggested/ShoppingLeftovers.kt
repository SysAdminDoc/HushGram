/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.readOnly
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
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide suggested posts"

internal const val PRODUCT_TAG_LIST = "$PRODUCT_TAGS->tags(Ljava/util/List;)Ljava/util/List;"
internal const val SHOP_BAR = "$PRODUCT_TAGS->shopBar(I)I"
internal const val PROFILE_BUTTONS = "$PRODUCT_TAGS->profileButtons(Ljava/util/List;)Ljava/util/List;"

/** The extension's stub the patch fills with an instance check of [PRODUCT_TAG]. */
internal const val PRODUCT_TAG_STUB = "isProductTag"

/** The view laying a photo's tags out, the people and products a tap on the photo shows. */
internal const val TAGS_LAYOUT = "Lcom/instagram/tagging/widget/TagsLayout;"

/** A tagged product among those tags, the bubble a tap shows with the product's name. */
internal const val PRODUCT_TAG = "Lcom/instagram/model/shopping/ProductTag;"

/** The name Instagram gives the View shop bar under a post among the bars it can put there. */
internal const val SHOPPING = "SHOPPING"

/** The other bars' names. With [SHOPPING] they pick the bar enum out of the app. */
internal val SHOP_BAR_KINDS = listOf("UPCOMING_LIVE_EVENT", "UPCOMING_ONLINE_EVENT")

/** The name Instagram gives the Shop button among a profile's buttons. */
internal const val SHOP = "SHOP"

/** Other buttons' names. With [SHOP] they pick the button enum out of the app. */
internal val PROFILE_BUTTON_KINDS = listOf("EDIT_PROFILE", "SHARE_PROFILE", "CHAINING_ICON")

private const val LIST = "Ljava/util/List;"
private const val ENUM = "Ljava/lang/Enum;"
private const val COMPARATOR = "Ljava/util/Comparator;"

/** A method of the app, by what tells it apart in its class. */
internal class MethodName(val type: String, val name: String, val parameters: List<String>, val returnType: String) {
    fun mutable(context: BytecodePatchContext): MutableMethod = context.mutableClassDefBy(type).methods.single {
        it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == parameters
    }

    override fun toString() = "$type->$name"

    companion object {
        fun of(method: Method) = MethodName(
            method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        )
    }
}

/**
 * The tags a tap on a post's photo shows (Hide shopping), found: each method outside the tags view
 * handing a post's tags to the view's [TAGS_LAYOUT] setTags for a post, the overload taking the post's
 * state and the carousel page. [write] hands the list to ProductTags.tags right before each call and
 * fills ProductTags.isProductTag with an instance check of [PRODUCT_TAG], so the view gets the tags
 * without the products. The overload taking a list, a boolean and the session is left alone: making a
 * post, where you tag products yourself, comes through it.
 */
internal class ProductTagLists(val methods: List<MethodName>) {
    fun write(context: BytecodePatchContext) = with(context) {
        for (name in methods) {
            val method = name.mutable(this)
            // Read again off the method as it is now, the last call first, so the indexes of the ones
            // before it stay put.
            for ((at, list) in tagListCalls(method.current()).sortedByDescending { it.first }) {
                method.addInstructions(
                    at,
                    """
                        invoke-static/range { v$list .. v$list }, $PRODUCT_TAG_LIST
                        move-result-object v$list
                    """,
                )
            }
        }
        staticStub(PRODUCT_TAGS, PRODUCT_TAG_STUB, "Z").addInstructions(
            0,
            """
                instance-of p0, p0, $PRODUCT_TAG
                return p0
            """,
        )
    }
}

/**
 * Finds where a post's tags go to the view that shows them on a tap. On 460's 386614099 that's
 * LX/044c;->A04, the feed photo's binder, and LX/0Jua;->A0F, a merged lambda binding the same view.
 * The hook goes right before each call, so nothing may jump onto a call. A build without
 * [PRODUCT_TAG], or without such a call, keeps the products.
 */
internal fun BytecodePatchContext.findProductTagLists(): ProductTagLists {
    val tag = classDefByOrNull(PRODUCT_TAG) ?: refuse("the product tags", "$PRODUCT_TAG isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(tag.accessFlags)) refuse("the product tags", "$PRODUCT_TAG isn't public")
    val methods = classesCalling(TAGS_LAYOUT, "setTags")
        .filter { it.type != TAGS_LAYOUT && it.superclass != TAGS_LAYOUT }
        .flatMap { classDef -> classDef.methods.filter { tagListCalls(it.code()).isNotEmpty() } }
    if (methods.isEmpty()) refuse("the product tags", "expected a call handing a post's tags to $TAGS_LAYOUT, found none")
    for (method in methods) {
        val targets = method.jumpTargets()
        val calls = tagListCalls(method.code())
        if (calls.any { (at, _) -> at in targets }) {
            refuse("the product tags", "${method.definingClass}->${method.name} jumps onto its call handing over the tags")
        }
    }
    staticStub(PRODUCT_TAGS, PRODUCT_TAG_STUB, "Z")
    return ProductTagLists(methods.map { MethodName.of(it) })
}

/** [findProductTagLists], or null after the patch log says why, and Hide shopping leaves a post's tagged products. */
internal fun BytecodePatchContext.productTagListsOrWarn(): ProductTagLists? = try {
    findProductTagLists()
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide shopping leaves the products a tap on a post shows.")
    null
}

/**
 * Each call in [code] handing a post's tags to [TAGS_LAYOUT]'s setTags for a post (the
 * overload whose first parameter is the list and which takes the carousel page as an int), as its
 * index and the register holding the list, the first argument after the view.
 */
private fun tagListCalls(code: List<Instruction>): List<Pair<Int, Int>> = code.mapIndexedNotNull { at, instruction ->
    val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapIndexedNotNull null
    val parameters = called.parameterTypes.map(CharSequence::toString)
    if (called.definingClass != TAGS_LAYOUT || called.name != "setTags" || parameters.firstOrNull() != LIST || "I" !in parameters) {
        return@mapIndexedNotNull null
    }
    when (instruction.opcode) {
        Opcode.INVOKE_VIRTUAL_RANGE -> at to (instruction as RegisterRangeInstruction).startRegister + 1
        Opcode.INVOKE_VIRTUAL -> at to (instruction as FiveRegisterInstruction).registerD
        else -> null
    }
}

/**
 * The View shop bar under a post (Hide shopping), found: the branch on Instagram's check of whether
 * the post gets the bar, right before it reads the bar enum's [SHOPPING] constant. [write] hands the
 * check's answer to ProductTags.shopBar on its way to the branch, so a no takes Instagram's path for a
 * post with no shop and adds no bar.
 */
internal class ShopBarBranch(val method: MethodName, val constant: String) {
    fun write(context: BytecodePatchContext) {
        val mutable = method.mutable(context)
        // Read again off the method as it is now: the branch is the instruction before the read.
        val (branchAt, register) = shopBarBranch(mutable.current(), constant)
            ?: throw PatchException("$PATCH: the View shop bar: $method no longer reads $SHOPPING after its check")
        mutable.addInstructions(
            branchAt,
            """
                invoke-static { v$register }, $SHOP_BAR
                move-result v$register
            """,
        )
    }
}

/**
 * Finds the View shop bar's check. The bar enum is the one enum naming [SHOPPING] and
 * [SHOP_BAR_KINDS], its constant is the field its static initializer writes right after loading that
 * name, and one method outside the enum reads it, straight after an if-eqz on a static check's answer.
 * On 460's 386614099 that's LX/05wX;->A04 reading LX/09tu;->A02 after LX/06eQ;->A01. A no there
 * returns with no bar added. Anything else is an update this part hasn't seen.
 */
internal fun BytecodePatchContext.findShopBarBranch(): ShopBarBranch {
    val what = "the View shop bar"
    val (enum, constant) = enumConstant(SHOPPING, SHOP_BAR_KINDS, what)
    val reads = classesAccessing(enum.type, constant.name, Opcode.SGET_OBJECT).filter { it.type != enum.type }.flatMap { classDef ->
        classDef.methods.flatMap { method -> method.code().filter { it.reads(constant) }.map { method } }
    }
    val method = reads.singleOrNull() ?: refuse(what, "expected one read of ${enum.type}.${constant.name} ($SHOPPING) outside it, found ${reads.size}")
    val where = "${method.definingClass}->${method.name}"
    val (branchAt, register) = shopBarBranch(method.code(), constant.toString())
        ?: refuse(what, "$where doesn't read $SHOPPING straight after a static check's yes")
    if (register > 15) refuse(what, "$where keeps its check's answer in v$register, past v15")
    if (branchAt in method.jumpTargets()) refuse(what, "$where has another way into the branch on its check besides the check")
    return ShopBarBranch(MethodName.of(method), constant.toString())
}

/** [findShopBarBranch], or null after the patch log says why, and Hide shopping leaves the bar. */
internal fun BytecodePatchContext.shopBarBranchOrWarn(): ShopBarBranch? = try {
    findShopBarBranch()
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide shopping leaves the View shop bar under posts.")
    null
}

/**
 * The branch right before the one read of [constant] in [code], as its index and the register it
 * tests: an if-eqz on the move-result of a static boolean call, whose no jumps elsewhere. Null for
 * anything else.
 */
private fun shopBarBranch(code: List<Instruction>, constant: String): Pair<Int, Int>? {
    val readAt = code.indices.singleOrNull { code[it].reads(constant) } ?: return null
    val branch = code.getOrNull(readAt - 1) ?: return null
    if (branch.opcode != Opcode.IF_EQZ) return null
    val register = (branch as OneRegisterInstruction).registerA
    val answer = code.getOrNull(readAt - 2) ?: return null
    if (answer.opcode != Opcode.MOVE_RESULT || (answer as OneRegisterInstruction).registerA != register) return null
    val check = code.getOrNull(readAt - 3) ?: return null
    val called = (check as? ReferenceInstruction)?.reference as? MethodReference
    if (check.opcode != Opcode.INVOKE_STATIC && check.opcode != Opcode.INVOKE_STATIC_RANGE || called?.returnType != "Z") return null
    // A no that lands on the read itself would still add the bar.
    if ((branch as OffsetInstruction).codeOffset == branch.codeUnits) return null
    return readAt - 1 to register
}

/**
 * A profile's buttons (Hide shopping), found: the method splitting a profile's button kinds into the
 * row under the bio and the rest, sorting them with Instagram's own order first. [write] runs its list
 * of kinds through ProductTags.profileButtons first thing, so the Shop button never gets a place and
 * the next button takes it.
 */
internal class ProfileButtonSplit(val method: MethodName, val list: Int) {
    fun write(context: BytecodePatchContext) {
        val mutable = method.mutable(context)
        val register = mutable.parameterRegister(list)
        mutable.addInstructions(
            0,
            """
                invoke-static/range { $register .. $register }, $PROFILE_BUTTONS
                move-result-object $register
            """,
        )
    }
}

/**
 * Finds the split of a profile's buttons. The button enum is the one enum naming [SHOP] and
 * [PROFILE_BUTTON_KINDS], with one int field of its own, its place in Instagram's order. The order is
 * the one Comparator reading that field, and the split is the one method making that Comparator,
 * which takes the kinds as its only List. On 460's 386614099 that's LX/0Bff;->A00 sorting the kinds
 * of LX/0Bg3 with LX/0Bg8, whose first three make the row. Both profile headers hand their buttons to
 * it. Anything else is an update this part hasn't seen.
 */
internal fun BytecodePatchContext.findProfileButtonSplit(): ProfileButtonSplit {
    val what = "the profile's Shop button"
    val (enum, _) = enumConstant(SHOP, PROFILE_BUTTON_KINDS, what)
    val orders = enum.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == "I" }
    val order = orders.singleOrNull() ?: refuse(what, "${enum.type} has ${orders.size} int fields of its own, expected one")
    val comparators = classesAccessing(enum.type, order.name, Opcode.IGET).filter { classDef ->
        COMPARATOR in classDef.interfaces && classDef.methods.any { it.name == "compare" && it.returnType == "I" }
    }
    val comparator = comparators.singleOrNull()
        ?: refuse(what, "expected one Comparator reading ${enum.type}.${order.name}, found ${comparators.map { it.type }}")
    val makers = classesCreating(comparator.type).flatMap { classDef ->
        classDef.methods.filter { method -> method.code().any { it.creates(comparator.type) } }
    }
    val split = makers.singleOrNull() ?: refuse(what, "expected one method making ${comparator.type}, found ${makers.size}")
    val where = "${split.definingClass}->${split.name}"
    val lists = split.parameterTypes.indices.filter { split.parameterTypes[it].toString() == LIST }
    val list = lists.singleOrNull() ?: refuse(what, "$where takes ${lists.size} Lists, expected the kinds alone")
    if (0 in split.jumpTargets()) refuse(what, "$where jumps back to its first instruction")
    return ProfileButtonSplit(MethodName.of(split), list)
}

/** [findProfileButtonSplit], or null after the patch log says why, and Hide shopping leaves the button. */
internal fun BytecodePatchContext.profileButtonSplitOrWarn(): ProfileButtonSplit? = try {
    findProfileButtonSplit()
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide shopping leaves the Shop button on profiles.")
    null
}

/**
 * The one enum naming [name] and [others], and the constant its static initializer writes right after
 * loading [name], with no other name loaded between.
 */
private fun BytecodePatchContext.enumConstant(name: String, others: List<String>, what: String): Pair<ClassDef, FieldReference> {
    val enums = classesHolding(name, *others.toTypedArray()).filter { it.superclass == ENUM }
    val enum = enums.singleOrNull() ?: refuse(what, "expected one enum naming $name and ${others.joinToString()}, found ${enums.map { it.type }}")
    val clinit = enum.methods.singleOrNull { it.name == "<clinit>" } ?: refuse(what, "${enum.type} has no static initializer")
    val init = clinit.code()
    val named = init.indices.filter { stringLoadedAt(init, it) == name }
    val nameAt = named.singleOrNull() ?: refuse(what, "${enum.type} loads $name ${named.size} times, expected once")
    val writeAt = (nameAt + 1 until init.size).firstOrNull { at ->
        init[at].opcode == Opcode.SPUT_OBJECT && init[at].field()?.let { it.definingClass == enum.type && it.type == enum.type } == true
    } ?: refuse(what, "${enum.type} never keeps its $name constant")
    if ((nameAt + 1 until writeAt).any { stringLoadedAt(init, it) != null }) {
        refuse(what, "${enum.type} loads another name before it keeps its $name constant")
    }
    return enum to init[writeAt].field()!!
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/** The instructions of a method the patch is changing, as they are now. */
private fun MutableMethod.current(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.reads(constant: FieldReference) = reads(constant.toString())

private fun Instruction.reads(constant: String) = opcode == Opcode.SGET_OBJECT && field()?.toString() == constant

private fun Instruction.creates(type: String) =
    opcode == Opcode.NEW_INSTANCE && ((this as ReferenceInstruction).reference as TypeReference).type == type

private fun refuse(what: String, detail: String): Nothing = throw PatchException("$PATCH: $what: $detail")
