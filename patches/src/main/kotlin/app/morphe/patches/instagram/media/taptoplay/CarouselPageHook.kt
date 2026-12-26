/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.taptoplay

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

internal const val CAROUSEL_PAGE_WAITS = "$TAP_TO_PLAY->carouselPageWaits(Ljava/lang/Object;II)V"

/** The extension class holding the carousel's stubs, apart from the start gate. */
internal const val CAROUSEL_PAGE_READER = "$EXTENSION_PACKAGE/media/CarouselPageReader;"
internal const val VIDEO_PAGE = "videoPage"
internal const val STOP_VIDEO = "stopVideo"

/**
 * What the feed carousel's page listener counts swipes under, which picks it out from the
 * listeners asking the autoplay check. Matched whole, as a string it loads itself or through
 * Redex's pool (460's armeabi-v7a build asks the pool for it).
 */
internal const val CAROUSELS_SWIPED = "number_of_carousels_swiped"

/** The reason the feed's video controller stops its video with, which tells its stop apart. */
internal const val SCROLL_STOP = "scroll"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"

/** How the listener asks its helper's field for the controller: 460 calls an interface of Instagram's. */
private val GIVE_CALLS = setOf(Opcode.INVOKE_INTERFACE, Opcode.INVOKE_VIRTUAL)

/**
 * The feed carousel's page listener and what the extension needs to stop the page before.
 *
 * @property listener the page listener's (int page, int page before, boolean) method
 * @property hookAt the index right after the result of its autoplay check
 * @property carousel the listener's carousel field
 * @property videoPage the static (carousel, int) check of whether a page is a video
 * @property helper the listener's field holding [lazy]
 * @property lazy the field holding what gives the feed's video controller
 * @property controller the call [lazy] gives the controller with, and [interfaceCall] how it's made
 * @property stop the controller's stop of the feed's video
 */
internal class CarouselPage(
    val listener: Method,
    val hookAt: Int,
    val carousel: FieldReference,
    val videoPage: MethodReference,
    val helper: FieldReference,
    val lazy: FieldReference,
    val controller: MethodReference,
    val interfaceCall: Boolean,
    val stop: MethodReference,
)

/**
 * With Tap to play on, a feed carousel swiped from a playing video page to another video page went
 * on playing the page you left, out of sight and with its sound, until the new page was tapped
 * (#229). Instagram's page listener asks the autoplay check when the page you swipe to is a video,
 * and on a yes it starts that page, whose prepare stops the page before. Tap to play answers no, so
 * the listener only drew the new page's play button. Instagram stops the page before itself only
 * when the new page is a photo: it asks the carousel whether the page before is a video and, when it
 * is, has the feed's video controller stop the feed's video.
 *
 * The listener now hands itself and both pages to the extension right after the autoplay check's
 * answer, and the extension's stubs take Instagram's own two steps, the carousel's check of the page
 * before and the controller's stop, when the switch holds the new page's start. The call goes in
 * after the answer's move-result, in front of the branch on it, and nothing jumps there. It names
 * `this` and the two pages, the method's own first registers, which nothing writes, and its method
 * returns nothing and never throws, so the listener goes on exactly as it would.
 */
internal fun hookCarouselPage(found: CarouselPage) {
    val reader = mutableClassDefBy(CAROUSEL_PAGE_READER)
    reader.methods.single { it.isStub(VIDEO_PAGE, listOf(OBJECT, "I")) }.addInstructions(
        0,
        """
            check-cast p0, ${found.listener.definingClass}
            iget-object p0, p0, ${found.carousel}
            invoke-static { p0, p1 }, ${found.videoPage}
            move-result p1
            invoke-static { p1 }, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
            move-result-object p0
            return-object p0
        """,
    )
    reader.methods.single { it.isStub(STOP_VIDEO, listOf(OBJECT)) }.addInstructions(
        0,
        """
            check-cast p0, ${found.listener.definingClass}
            iget-object p0, p0, ${found.helper}
            iget-object p0, p0, ${found.lazy}
            ${if (found.interfaceCall) "invoke-interface" else "invoke-virtual"} { p0 }, ${found.controller}
            move-result-object p0
            check-cast p0, ${found.stop.definingClass}
            invoke-virtual { p0 }, ${found.stop}
            return-object p0
        """,
    )
    mutable(found.listener).addInstructions(found.hookAt, "invoke-static/range { p0 .. p2 }, $CAROUSEL_PAGE_WAITS")
}

/**
 * The feed carousel's page listener, or null when no method in this build both loads
 * [CAROUSELS_SWIPED] and asks the autoplay check [checker], with a note in the patch log.
 *
 * The listener must be the one such method, an instance (int, int, boolean) returning nothing, with
 * one call of the check, its answer moved into a register right after and nothing jumping in after
 * that. Its stop is the one call taking nothing and returning nothing, on what a cast just made, of a
 * method loading [SCROLL_STOP], and Instagram makes it only when the page before is a video: the call
 * stands at the end of a static (carousel, int) boolean check, a branch on its answer, a read of a
 * field of the listener's helper and a call on that field taking nothing and answering an object,
 * which is the controller the cast makes. The listener must hold one field of the carousel's type and
 * one of the helper's, which the stubs read.
 *
 * A listener that's there but leads anywhere else stops the whole patch: guessing at it could stop a
 * video nobody left. One that's gone doesn't. Without the hook, Tap to play still does everything it
 * did before this one was added, and a carousel's video page plays on after the swipe until the new
 * page is tapped, as it always had. Refusing would take the patch from everyone over that.
 */
internal fun findCarouselPage(checker: Method): CarouselPage? {
    fun refuse(detail: String): Nothing = throw PatchException("$PATCH: the carousel page change: $detail")
    val check = "${checker.definingClass}->${checker.name}()Z"
    // The pools' own getters load every pooled string, so they're left out.
    val listeners = classesLoadingString(CAROUSELS_SWIPED).flatMap { it.methods }.filter { method ->
        !(method.parameterTypes.map(Any::toString) == listOf("I") && method.returnType == STRING) &&
            method.code().any { it.methodReference()?.toString() == check } && loadsString(method, CAROUSELS_SWIPED)
    }
    if (listeners.isEmpty()) {
        patchLog.info(
            "$PATCH: no method loads Instagram's $CAROUSELS_SWIPED and asks the autoplay check, so a feed carousel " +
                "swiped from a playing video page to a video page that waits plays the page before on until the new " +
                "page is tapped. The rest of the patch is in place.",
        )
        return null
    }
    val listener = listeners.singleOrNull() ?: refuse(
        "expected one method loading \"$CAROUSELS_SWIPED\" and asking the autoplay check, found ${listeners.size}: " +
            listeners.joinToString { "${it.definingClass}->${it.name}" },
    )
    val where = "${listener.definingClass}->${listener.name}"
    if (AccessFlags.STATIC.isSet(listener.accessFlags) || listener.returnType != "V" ||
        listener.parameterTypes.map(Any::toString) != listOf("I", "I", "Z")
    ) {
        refuse("$where isn't an instance void (int, int, boolean), a page listener's")
    }

    val code = listener.code()
    val asks = code.indices.filter { code[it].methodReference()?.toString() == check }
    val ask = asks.singleOrNull() ?: refuse("expected one call of the autoplay check in $where, found ${asks.size}")
    if (code.getOrNull(ask + 1)?.opcode != Opcode.MOVE_RESULT) refuse("$where doesn't keep the autoplay check's answer at instruction ${ask + 1}")
    val hookAt = ask + 2
    if (hookAt >= code.size || hookAt in listener.jumpTargets()) {
        refuse("something in $where jumps to instruction $hookAt, right after the autoplay check's answer, past where the hook would go")
    }
    listener.requireThisIntact("$PATCH: the carousel page change", listOf(hookAt))
    listener.requireParameterIntact("$PATCH: the carousel page change", 0, listOf(hookAt))
    listener.requireParameterIntact("$PATCH: the carousel page change", 1, listOf(hookAt))

    val stops = code.indices.filter { at ->
        val call = code[at].methodReference() ?: return@filter false
        val cast = code.getOrNull(at - 1)
        code[at].opcode == Opcode.INVOKE_VIRTUAL && call.parameterTypes.isEmpty() && call.returnType == "V" &&
            cast?.opcode == Opcode.CHECK_CAST && ((cast as ReferenceInstruction).reference as TypeReference).type == call.definingClass &&
            classDefByOrNull(call.definingClass)?.methods?.any {
                it.name == call.name && it.parameterTypes.isEmpty() && it.returnType == "V" && loadsString(it, SCROLL_STOP)
            } == true
    }
    val at = stops.singleOrNull() ?: refuse(
        "expected one stop of the feed's video in $where, a cast's call of a method loading \"$SCROLL_STOP\", found ${stops.size}",
    )
    val stop = code[at].methodReference()!!
    fun unlike(detail: String): Nothing = refuse("$where doesn't stop the feed's video at instruction $at only when the page before is a video: $detail")
    val controllerRegister = (code[at] as FiveRegisterInstruction).registerC
    if ((code[at - 1] as OneRegisterInstruction).registerA != controllerRegister) unlike("the cast isn't of what it stops")
    val given = code.getOrNull(at - 2)
    if (given?.opcode != Opcode.MOVE_RESULT_OBJECT || (given as OneRegisterInstruction).registerA != controllerRegister) {
        unlike("the controller isn't the answer of the call before the cast")
    }
    val give = code.getOrNull(at - 3) ?: unlike("nothing gives the controller before the cast")
    val controller = give.methodReference()
    if (controller == null || give.opcode !in GIVE_CALLS || controller.parameterTypes.isNotEmpty() || controller.returnType != OBJECT) {
        unlike("the controller doesn't come from a call taking nothing and answering an object")
    }
    val lazyRegister = (give as FiveRegisterInstruction).registerC
    val read = code.getOrNull(at - 4)
    val lazy = read?.fieldReference()
    if (read?.opcode != Opcode.IGET_OBJECT || lazy == null || (read as TwoRegisterInstruction).registerA != lazyRegister ||
        lazy.type != controller.definingClass
    ) {
        unlike("the call giving the controller isn't made on a field read right before it")
    }
    val branch = code.getOrNull(at - 5)
    val answer = code.getOrNull(at - 6)
    val asked = code.getOrNull(at - 7)
    val videoPage = asked?.methodReference()
    if (branch?.opcode != Opcode.IF_EQZ || answer?.opcode != Opcode.MOVE_RESULT ||
        (branch as OneRegisterInstruction).registerA != (answer as OneRegisterInstruction).registerA ||
        asked?.opcode != Opcode.INVOKE_STATIC || videoPage == null || videoPage.returnType != "Z" ||
        videoPage.parameterTypes.size != 2 || videoPage.parameterTypes[1].toString() != "I"
    ) {
        unlike("it isn't behind a static (carousel, int) boolean check and a branch on its answer")
    }

    val listenerClass = classDefBy(listener.definingClass)
    fun field(type: String, what: String) = listenerClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type }
        .singleOrNull() ?: refuse("expected ${listenerClass.type} to hold one $what field of $type")
    val carousel = field(videoPage.parameterTypes[0].toString(), "carousel")
    val helper = field(lazy.definingClass, "helper")

    // The stubs run in the extension, so every class they name and every member they reach must be public.
    fun publicClass(type: String) = classDefByOrNull(type)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } == true
    fun publicField(reference: FieldReference) = classDefByOrNull(reference.definingClass)?.fields
        ?.singleOrNull { it.name == reference.name && it.type == reference.type }?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } == true
    fun publicMethod(reference: MethodReference) = classDefByOrNull(reference.definingClass)?.methods?.singleOrNull {
        it.name == reference.name && it.returnType == reference.returnType &&
            it.parameterTypes.map(Any::toString) == reference.parameterTypes.map(Any::toString)
    }?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } == true
    val carouselField = ImmutableFieldReference(listenerClass.type, carousel.name, carousel.type)
    val helperField = ImmutableFieldReference(listenerClass.type, helper.name, helper.type)
    val unreachable = listOfNotNull(
        listenerClass.type.takeUnless { AccessFlags.PUBLIC.isSet(listenerClass.accessFlags) },
        carouselField.toString().takeUnless { publicField(carouselField) },
        helperField.toString().takeUnless { publicField(helperField) },
        lazy.definingClass.takeUnless { publicClass(it) },
        lazy.toString().takeUnless { publicField(lazy) },
        controller.definingClass.takeUnless { publicClass(it) },
        controller.toString().takeUnless { publicMethod(controller) },
        stop.definingClass.takeUnless { publicClass(it) },
        stop.toString().takeUnless { publicMethod(stop) },
        videoPage.definingClass.takeUnless { publicClass(it) },
        videoPage.toString().takeUnless { publicMethod(videoPage) },
    )
    if (unreachable.isNotEmpty()) refuse("the extension can't reach ${unreachable.joinToString()}")
    val extension = classDefByOrNull(CAROUSEL_PAGE_READER) ?: refuse("the extension has no $CAROUSEL_PAGE_READER")
    if (extension.methods.none { it.isStub(VIDEO_PAGE, listOf(OBJECT, "I")) } || extension.methods.none { it.isStub(STOP_VIDEO, listOf(OBJECT)) }) {
        refuse("$CAROUSEL_PAGE_READER has no static Object $VIDEO_PAGE (Object, int) and $STOP_VIDEO (Object)")
    }

    return CarouselPage(
        listener, hookAt, carouselField, videoPage, helperField, lazy, controller,
        interfaceCall = give.opcode == Opcode.INVOKE_INTERFACE, stop = stop,
    )
}

private fun Method.isStub(name: String, parameters: List<String>) =
    this.name == name && AccessFlags.STATIC.isSet(accessFlags) && returnType == OBJECT && parameterTypes.map(Any::toString) == parameters

private fun mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
