/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"

/** The extension's answer to the color the icons of a reply bar over media in a chat take (#187). */
internal const val REPLY_BAR_ICONS = "$ACCENT_THEME->replyBarIcons(I)I"

private const val FILTER = "Landroid/graphics/ColorFilter;"
private const val IMAGE_VIEW = "Landroid/widget/ImageView;"
private const val TEXT_VIEW = "Landroid/widget/TextView;"

/** How many of the reply bar's icons, at least, take the one filter made from the icon color. */
internal const val SHARED_FILTER_ICONS = 3

/** Where the reply bar's icon color is made into a filter: the index of that call, and the color's register. */
internal class ReplyBarIconSite(val method: Method, val factory: Int, val color: Int)

/**
 * Finds where the reply bar under a reel, photo or video you open in a chat (layout
 * direct_composer_bar_media_viewer_replies, its controller 0m1J on 386614099) colors its icons. The controller
 * applies a chat theme model: in its one instance method setting the text box's hint color, the model's icon
 * color goes through a static (int) ColorFilter maker, and that one filter goes to the voice, gallery, sticker
 * and + buttons through the class's static (ColorFilter, ImageView) helper, at least [SHARED_FILTER_ICONS] times.
 * The camera button takes a filter of its own, on its own circle. Answers null with a warning when there isn't
 * exactly one such place or something jumps onto the filter maker's call, and refuses without the extension's
 * hook.
 */
internal fun BytecodePatchContext.findReplyBarIcons(): ReplyBarIconSite? {
    fun skip(why: String): ReplyBarIconSite? {
        patchLog.warning("$PATCH: $why, so a reply bar over media in a chat keeps Instagram's white icons")
        return null
    }
    val sites = classesCalling(TEXT_VIEW, "setHintTextColor").flatMap { classDef ->
        val helpers = classDef.methods.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                it.parameterTypes.map(Any::toString) == listOf(FILTER, IMAGE_VIEW)
        }.map { it.name }.toSet()
        if (helpers.isEmpty()) emptyList() else classDef.methods.mapNotNull { replyBarSite(it, classDef.type, helpers) }
    }
    val site = sites.singleOrNull() ?: return skip("found ${sites.size} reply bars filtering their icons, not one")
    if (site.factory in site.method.jumpTargets()) {
        return skip("something in ${site.method.definingClass}->${site.method.name} jumps onto the icon color's filter")
    }
    if (classDefByOrNull(ACCENT_THEME)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == REPLY_BAR_ICONS &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        throw PatchException("$PATCH: the extension has no public static $REPLY_BAR_ICONS")
    }
    return site
}

/**
 * [method]'s icon color site when it's an instance method setting a hint color and a static (int) ColorFilter
 * maker's answer goes to one of [helpers] of [type] at least [SHARED_FILTER_ICONS] times.
 */
private fun replyBarSite(method: Method, type: String, helpers: Set<String>): ReplyBarIconSite? {
    if (AccessFlags.STATIC.isSet(method.accessFlags)) return null
    val code = method.implementation?.instructions?.toList() ?: return null
    if (code.none { it.calls(TEXT_VIEW, "setHintTextColor") }) return null
    for (at in code.indices) {
        val call = code[at]
        val made = (call as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        if (call.opcode != Opcode.INVOKE_STATIC || made.returnType != FILTER || made.parameterTypes.map(Any::toString) != listOf("I")) continue
        val moved = code.getOrNull(at + 1)
        if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val filter = (moved as OneRegisterInstruction).registerA
        val uses = code.drop(at + 2).count { use ->
            val helper = (use as? ReferenceInstruction)?.reference as? MethodReference
            use.opcode == Opcode.INVOKE_STATIC && helper != null && helper.definingClass == type && helper.name in helpers &&
                helper.parameterTypes.map(Any::toString) == listOf(FILTER, IMAGE_VIEW) && (use as FiveRegisterInstruction).registerC == filter
        }
        if (uses >= SHARED_FILTER_ICONS) return ReplyBarIconSite(method, at, (call as FiveRegisterInstruction).registerC)
    }
    return null
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.calls(type: String, name: String): Boolean {
    val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return called.definingClass == type && called.name == name
}

/**
 * Hands the reply bar's icon color to AccentTheme.replyBarIcons right before it's made into the filter its
 * buttons share, and keeps the answer, so with Icons in the accent color on the voice, gallery, sticker and +
 * buttons under a reel you open in a chat take the picked color's light shade (#187). The text and the bar keep
 * Instagram's colors, so they stay readable over the media. A range call, so the register may be any.
 */
internal fun BytecodePatchContext.tintReplyBarIcons() {
    val site = findReplyBarIcons() ?: return
    val method = mutableClassDefBy(site.method.definingClass).methods.single {
        it.name == site.method.name && it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString) &&
            it.returnType == site.method.returnType
    }
    method.addInstructions(
        site.factory,
        """
            invoke-static/range { v${site.color} .. v${site.color} }, $REPLY_BAR_ICONS
            move-result v${site.color}
        """,
    )
}
