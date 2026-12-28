/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.sound

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.instagram.media.taptoplay.VIDEO_PLAYER_FIELD
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.seen.StoryHeaderBinderFingerprint
import app.morphe.patches.instagram.stories.seen.ViewHolderFingerprint
import app.morphe.patches.instagram.stories.seen.itemViewField
import app.morphe.util.extendsClass
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val PART = "Start stories with sound: Sound button on stories"
internal const val STORY_SOUND_BUTTON = "$EXTENSION_PACKAGE/stories/StorySoundButton;"
internal const val BIND_SOUND_BUTTON = "$STORY_SOUND_BUTTON->bind(Ljava/lang/Object;)V"

private const val VIEW = "Landroid/view/View;"
private const val KEY_EVENT = "Landroid/view/KeyEvent;"

private fun refuseButton(detail: String): Nothing = throw PatchException("$PART: $detail")

/**
 * Where Sound button on stories (discussion #1278) goes: the story item binder's toolbar bind and
 * its view holder parameter, the view holder base's item view field, and on the story viewer's
 * player, the [VIDEO_PLAYER_FIELD] field and the names of its unmute, mute and sound on methods.
 */
internal class StorySoundButtonSite(
    val binder: String,
    val binderName: String,
    val binderParameters: List<String>,
    val holder: Int,
    val itemView: FieldReference,
    val playerField: FieldReference,
    val unmute: String,
    val mute: String,
    val soundOn: String,
)

/** [findStorySoundButton], or none with a note in the patch log: the button stays off and the rest of the patch goes on. */
internal fun findStorySoundButtonOrSkip(factory: MethodReference): StorySoundButtonSite? = try {
    findStorySoundButton(factory)
} catch (e: PatchException) {
    patchLog.info("${e.message}. Stories get no Sound button, and the rest of Start stories with sound goes on.")
    null
}

/**
 * Finds, before anything changes:
 *
 * - the toolbar bind Mark as seen, Hide Follow on stories and Download any story hook, static, with
 *   one view holder parameter and a local to borrow, and the item view its view holder base keeps;
 * - the story viewer's public [VIDEO_PLAYER_FIELD] field, of a public interface type, and every class
 *   implementing it;
 * - on that interface, the unmute: the one no-argument void method whose every implementation
 *   creates the same object its own `onKey` creates, the posted work a volume key hands on to set
 *   the sound from the media volume (Ao5 on 460);
 * - the mute: the one no-argument void method whose every implementation takes the account's audio
 *   state through [factory] and sets it (AkF on 460);
 * - the sound on: the one no-argument boolean method whose every implementation asks the story
 *   sound check, the viewer's own `(Integer, boolean, boolean)` question (Ecv on 460);
 * - the extension's hook and its four stubs.
 */
internal fun findStorySoundButton(factory: MethodReference): StorySoundButtonSite {
    val binder = uniqueMethod(PART, "story item binder's toolbar bind", StoryHeaderBinderFingerprint)
    val where = "${binder.definingClass}->${binder.name}"
    if (!AccessFlags.STATIC.isSet(binder.accessFlags)) refuseButton("$where isn't static, as the story item binder's toolbar bind is")
    val parameters = binder.parameterTypes.map(Any::toString)
    val holderInit = uniqueMethod(PART, "view holder constructor", ViewHolderFingerprint)
    val base = holderInit.definingClass
    val holders = parameters.indices.filter { parameters[it].startsWith("L") && extendsClass(parameters[it], base) }
    val holder = holders.singleOrNull() ?: refuseButton("expected $where to take one view holder, found ${holders.size}")
    binder.requireLocals(PART, 1)
    if (0 in binder.jumpTargets()) refuseButton("a branch in $where lands on its first instruction, where the hook goes")
    val itemView = itemViewField(holderInit, PART)
    val baseClass = classDefByOrNull(base) ?: refuseButton("$base isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(baseClass.accessFlags)) refuseButton("$base isn't public, so the extension can't reach it")

    val viewer = classDefByOrNull(STORY_VIEWER) ?: refuseButton("this build has no $STORY_VIEWER")
    if (!AccessFlags.PUBLIC.isSet(viewer.accessFlags)) refuseButton("$STORY_VIEWER isn't public")
    val field = viewer.fields.singleOrNull { it.name == VIDEO_PLAYER_FIELD && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuseButton("$STORY_VIEWER has no $VIDEO_PLAYER_FIELD field")
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags)) refuseButton("$STORY_VIEWER->$VIDEO_PLAYER_FIELD isn't public")
    val player = classDefByOrNull(field.type)
        ?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
        ?: refuseButton("$STORY_VIEWER->$VIDEO_PLAYER_FIELD isn't a public interface")
    val players = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        if (player.type in classDef.interfaces && !AccessFlags.ABSTRACT.isSet(classDef.accessFlags)) players += classDef
    }
    if (players.isEmpty()) refuseButton("nothing implements ${player.type}")

    fun shaped(returns: String) = player.methods
        .filter { it.parameterTypes.isEmpty() && it.returnType == returns && !AccessFlags.STATIC.isSet(it.accessFlags) }
        .map { it.name }
    fun ClassDef.implementation(name: String, returns: String): Method? = methods.singleOrNull {
        it.name == name && it.returnType == returns && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.implementation != null
    }
    fun everyPlayer(name: String, returns: String, test: (ClassDef, List<Instruction>) -> Boolean) = players.all { classDef ->
        val method = classDef.implementation(name, returns) ?: return@all false
        test(classDef, method.body())
    }
    fun one(what: String, names: List<String>): String =
        names.singleOrNull() ?: refuseButton("expected one $what on ${player.type} in every player, found ${names.size}")

    val unmute = one("no-argument unmute making what the volume key's onKey makes", shaped("V").filter { name ->
        everyPlayer(name, "V") { classDef, code ->
            val onKey = classDef.methods.singleOrNull {
                it.name == "onKey" && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(VIEW, "I", KEY_EVENT)
            } ?: return@everyPlayer false
            val keyMakes = onKey.body().created()
            code.created().any { it in keyMakes }
        }
    })
    val state = factory.returnType
    val mute = one("no-argument mute setting the audio state", shaped("V").filter { name ->
        name != unmute && everyPlayer(name, "V") { _, code ->
            val calls = code.mapNotNull { it.called() }
            calls.any { it.toString() == factory.toString() } && calls.any {
                it.definingClass == state && it.returnType == "V" &&
                    it.parameterTypes.map(Any::toString).let { types -> types == listOf("Z") || types == listOf("Z", "Z") }
            }
        }
    })
    val check = requireViewerReadsIt(factory)
    val soundOn = one("no-argument sound on asking the story sound check", shaped("Z").filter { name ->
        everyPlayer(name, "Z") { _, code -> code.any { it.called()?.toString() == check.toString() } }
    })

    val button = classDefByOrNull(STORY_SOUND_BUTTON) ?: refuseButton("$STORY_SOUND_BUTTON isn't in the extension")
    for (shape in listOf(BIND_SOUND_BUTTON.substringAfter("->")) + STUBS.values) {
        button.methods.singleOrNull {
            "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == shape &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } ?: refuseButton("$STORY_SOUND_BUTTON has no public static $shape")
    }
    return StorySoundButtonSite(
        binder.definingClass, binder.name, parameters, holder, itemView,
        ImmutableFieldReference(STORY_VIEWER, field.name, field.type), unmute, mute, soundOn,
    )
}

/** The stubs the patch fills, by what they do, as name and shape. */
private val STUBS = mapOf(
    "soundOn" to "soundOn(Ljava/lang/Object;)I",
    "unmute" to "unmute(Ljava/lang/Object;)V",
    "mute" to "mute(Ljava/lang/Object;)V",
    "itemView" to "itemView(Ljava/lang/Object;)Landroid/view/View;",
)

/**
 * Hands the view holder to [BIND_SOUND_BUTTON] at the start of the toolbar bind, right after the
 * hooks other patches put there (each a few moves and a call into the extension), through one
 * borrowed local. Applied before them, it's pushed back by theirs, so the method starts with
 * theirs, then this one, then Instagram's code. Then fills the stubs: the item view, and the
 * player's unmute, mute and sound on, each on the viewer's player when it has one.
 */
internal fun applyStorySoundButton(site: StorySoundButtonSite) {
    val binder = mutableClassDefBy(site.binder).methods.single {
        it.name == site.binderName && it.parameterTypes.map(Any::toString) == site.binderParameters
    }
    val where = "${binder.definingClass}->${binder.name}"
    val code = binder.implementation?.instructions?.toList().orEmpty()
    if (code.any { it.called()?.toString() == BIND_SOUND_BUTTON }) refuseButton("$where already calls $BIND_SOUND_BUTTON")
    val at = code.afterExtensionHooks()
    if (at in binder.jumpTargets()) refuseButton("a branch in $where lands where the hook goes")
    binder.addInstructions(
        at,
        """
            move-object/from16 v0, ${binder.parameterRegister(site.holder)}
            invoke-static { v0 }, $BIND_SOUND_BUTTON
        """,
    )

    val button = mutableClassDefBy(STORY_SOUND_BUTTON)
    fun stub(name: String) = button.methods.single {
        "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == STUBS.getValue(name)
    }
    val player = site.playerField.type
    stub("itemView").addInstructions(
        0,
        """
            check-cast p0, ${site.itemView.definingClass}
            iget-object p0, p0, ${site.itemView}
            return-object p0
        """,
    )
    stub("soundOn").addInstructions(
        0,
        """
            check-cast p0, $STORY_VIEWER
            iget-object p0, p0, ${site.playerField}
            if-eqz p0, :none
            invoke-interface { p0 }, $player->${site.soundOn}()Z
            move-result p0
            return p0
            :none
            const/4 p0, -0x1
            return p0
        """,
    )
    for ((name, target) in listOf("unmute" to site.unmute, "mute" to site.mute)) {
        stub(name).addInstructions(
            0,
            """
                check-cast p0, $STORY_VIEWER
                iget-object p0, p0, ${site.playerField}
                if-eqz p0, :none
                invoke-interface { p0 }, $player->$target()V
                :none
                return-void
            """,
        )
    }
}

/**
 * Where the toolbar bind's own code starts: past every hook at its start, each a run of
 * `move-object/from16` into borrowed locals and one static call into the extension.
 */
private fun List<Instruction>.afterExtensionHooks(): Int {
    var at = 0
    var index = 0
    while (index < size) {
        val instruction = this[index]
        when {
            instruction.opcode == Opcode.MOVE_OBJECT_FROM16 -> index++
            instruction.opcode == Opcode.INVOKE_STATIC &&
                instruction.called()?.definingClass?.startsWith("$EXTENSION_PACKAGE/") == true -> {
                index++
                at = index
            }
            else -> break
        }
    }
    return at
}

/** The types a body creates with new-instance. */
private fun List<Instruction>.created(): Set<String> =
    filter { it.opcode == Opcode.NEW_INSTANCE }.mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }.toSet()

private fun Method.body(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.called(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
