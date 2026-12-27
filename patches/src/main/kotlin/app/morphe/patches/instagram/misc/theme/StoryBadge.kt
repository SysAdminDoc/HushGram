/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"
private const val CONTEXT = "Landroid/content/Context;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"

/** Hands the extension the + badge on Your story as Instagram loads it from its theme (#1238). */
internal const val STORY_BADGE = "$ACCENT_COLOR->storyBadge($DRAWABLE)V"

/**
 * Instagram 460's attr/emptyStoryBadge, the + badge on Your story that its themes name: Theme.Instagram
 * names drawable/empty_story_badge (0x7f08082b, a picture with blue_5 drawn in) and BaseNightTheme
 * empty_story_badge_dark (0x7f08082c, a picture Instagram downloads). The same in all three of its builds
 * (aapt2 on each base.apk; the drawables are only in split_config.xxhdpi.apk's table).
 */
internal const val EMPTY_STORY_BADGE = 0x7f0403ec

/**
 * Where Instagram loads the + badge on Your story: [index] is the instruction after the theme read's
 * move-result in [method], where [resolved] holds the drawable id the theme names and [context] the
 * context it was read from. [loader] is the static (Context, int)Drawable the method loads every
 * badge with.
 */
internal class StoryBadgeSite(
    val method: Method,
    val index: Int,
    val context: Int,
    val resolved: Int,
    val loader: MethodReference,
)

/**
 * The badge builder (03yk.A0J on 460's 386614099) answers the + badge on Your story for the stories
 * tray, the Compose tray and the avatars that show it. On Instagram's own look it reads the drawable
 * id emptyStoryBadge names through a static (Context, int)int and goes on to load that id with the
 * static (Context, int)Drawable it loads its other badges with. Its server test's indigo look builds
 * a black or white badge on other paths and never reads the attribute. It's the one method answering
 * a Drawable for a Context that loads the attribute. Null, with a note, when none or more than one
 * has that shape.
 */
internal fun findStoryBadge(): StoryBadgeSite? {
    val sites = classesLoading(EMPTY_STORY_BADGE.toLong())
        .flatMap { classDef -> classDef.methods.mapNotNull { storyBadgeSite(it.readOnly()) } }
    if (sites.size != 1) {
        patchLog.info("$PATCH: ${sites.size} methods load Your story's badge from the theme, not one, so its + keeps Instagram's blue")
        return null
    }
    return sites.single()
}

private fun storyBadgeSite(method: Method): StoryBadgeSite? {
    if (method.returnType != DRAWABLE || method.parameterTypes.firstOrNull()?.toString() != CONTEXT) return null
    val code = method.implementation?.instructions?.toList() ?: return null
    val at = code.indices.singleOrNull { code[it].loads(EMPTY_STORY_BADGE) } ?: return null
    if (at + 3 >= code.size) return null
    val load = code[at] as? OneRegisterInstruction ?: return null
    val resolve = code[at + 1]
    val result = code[at + 2]
    val read = resolve.called() ?: return null
    if (resolve.opcode != Opcode.INVOKE_STATIC || result.opcode != Opcode.MOVE_RESULT) return null
    if (read.returnType != "I" || read.parameterTypes.map(Any::toString) != listOf(CONTEXT, "I")) return null
    val call = resolve as FiveRegisterInstruction
    if (call.registerCount != 2 || call.registerD != load.registerA) return null
    val loader = code.filter { it.opcode == Opcode.INVOKE_STATIC }.mapNotNull { it.called() }
        .filter { it.returnType == DRAWABLE && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") }
        .distinctBy { it.toString() }.singleOrNull() ?: return null
    return StoryBadgeSite(method, at + 3, call.registerC, (result as OneRegisterInstruction).registerA, loader)
}

/**
 * Loads the + badge on Your story right after its theme read, with Instagram's own loader, hands it to
 * the extension and answers it, so Instagram's look gets the badge in the picked color with Accent color
 * on (#1238). The indigo look's paths are left as they are. Leaves the badge as it is, with a note, when
 * [findStoryBadge] finds none or the site can't take the call.
 */
internal fun tintStoryBadge() {
    val hook = classDefByOrNull(ACCENT_COLOR)?.methods?.any {
        it.name == "storyBadge" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(DRAWABLE) &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } == true
    if (!hook) throw PatchException("$PATCH: the extension has no public static $STORY_BADGE")
    val site = findStoryBadge() ?: return
    val where = "${site.method.definingClass}->${site.method.name}"
    if (site.context > 15 || site.resolved > 15 || site.resolved == site.context || site.index in site.method.jumpTargets()) {
        patchLog.info("$PATCH: $where can't take Your story's badge call, so its + keeps Instagram's blue")
        return
    }
    val method = mutableClassDefBy(site.method.definingClass).methods.single {
        it.name == site.method.name && it.returnType == site.method.returnType &&
            it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString)
    }
    method.addInstructions(
        site.index,
        """
            invoke-static { v${site.context}, v${site.resolved} }, ${site.loader}
            move-result-object v${site.resolved}
            invoke-static { v${site.resolved} }, $STORY_BADGE
            return-object v${site.resolved}
        """,
    )
}

private fun Instruction.loads(literal: Int) = (this as? NarrowLiteralInstruction)?.narrowLiteral == literal

private fun Instruction.called(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
