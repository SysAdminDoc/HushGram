/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.confirm

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.DetachedCopy
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.FeedItemStandIns.instructions
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Ask before answering a sticker, a switch of Ask before a like: on each of the declared version's
 * builds the patch finds the quiz's, the slider's and the poll's handlers, asks first thing in each
 * with what it was handed, leaves the handler's own code after the question as it was, and the
 * second-run stub calls each handler by its number.
 */
class AskBeforeStickerHookTest {
    @Test
    fun theHooksAndStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(STICKER_CONFIRM).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in StickerKind.entries.map { it.hook }) assertTrue("$hook is not in the extension: $declared", hook in declared)
        val stub = ExtensionDex.classDef(STICKER_CONFIRM).methods.single { it.name == STICKER_AGAIN_STUB }
        assertTrue("the stub is static", AccessFlags.STATIC.isSet(stub.accessFlags))
        assertEquals(listOf("I", "[Ljava/lang/Object;"), stub.parameterTypes.map(CharSequence::toString))
    }

    /** The quiz's one handler, the sticker delegate's (0CYn, 061v, 0ewz, String, String, int, boolean) one. */
    @Test
    fun eachBuildAsksBeforeAQuizAnswer() = forEachBuild { patched ->
        patched.kind(StickerKind.QUIZ, listOf("instance (L*;L*;L*;Ljava/lang/String;Ljava/lang/String;IZ)V"))
    }

    /** The slider's two: the sticker delegate's (0Ip2, vote) one and the story viewer's (0Qir, double) one. */
    @Test
    fun eachBuildAsksBeforeASliderVote() = forEachBuild { patched ->
        patched.kind(StickerKind.SLIDER, listOf("instance (L*;D)V", "instance (L*;L*;)V"))
    }

    /** The poll's three: the sticker delegate's, the story viewer's, and the story viewer's vote event. */
    @Test
    fun eachBuildAsksBeforeAPollVote() = forEachBuild { patched ->
        patched.kind(
            StickerKind.POLL,
            listOf(
                "instance (L*;L*;L*;Ljava/lang/String;Ljava/lang/String;FI)V",
                "instance (L*;L*;Ljava/lang/String;Ljava/lang/String;I)V",
                "static (L*;Ljava/lang/Object;)Ljava/lang/Object;",
            ),
        )
    }

    private fun forEachBuild(check: (Patched) -> Unit) {
        val builds = patchedBuilds
        assertTrue("no fixture of a declared build", builds.isNotEmpty())
        assertEquals("the declared version's builds", Fixtures.BUILDS, builds.size)
        builds.forEach(check)
    }

    /** One build's handlers, as the patch found them and as it left them. */
    private class Patched(val label: String, val found: List<StickerHandler>, val before: Map<Int, List<Opcode>>, val again: List<MethodReference>) {
        fun kind(kind: StickerKind, shapes: List<String>) {
            val handlers = found.filter { it.kind == kind }
            assertEquals("$label: the ${kind.what} handlers", shapes.sorted(), handlers.map { shapeOf(it) }.sorted())
            for (handler in handlers) {
                val method = handler.method
                val what = "$label ${method.definingClass}->${method.name}"
                val code = method.instructions()
                val original = before.getValue(handler.site)
                val asked = code.size - original.size
                assertTrue("$what: the question comes first", asked > 0)
                assertEquals("$what: the handler's own code follows as it was", original, code.drop(asked).map { it.opcode })
                val head = code.take(asked)
                val hooks = head.indices.filter { (head[it] as? ReferenceInstruction)?.reference?.toString() == kind.hook }
                assertEquals("$what: one question", 1, hooks.size)
                assertEquals("$what: no other sticker's question", 1, code.count { instruction ->
                    StickerKind.entries.any { (instruction as? ReferenceInstruction)?.reference?.toString() == it.hook }
                })
                val at = hooks.single()
                assertEquals("$what: its number", handler.site, (head[at - 1] as NarrowLiteralInstruction).narrowLiteral)
                val arguments = (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1) + method.parameterTypes.size
                assertEquals("$what: an array of what it was handed", arguments, (head[0] as NarrowLiteralInstruction).narrowLiteral)
                assertEquals("$what: the array", Opcode.NEW_ARRAY, head[1].opcode)
                assertEquals("$what: each argument in it", arguments, head.count { it.opcode == Opcode.APUT_OBJECT })
                assertEquals("$what: nothing else is called", method.parameterTypes.count { it.length == 1 } + 1,
                    head.count { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE })
                val held = if (method.returnType == "V") listOf(Opcode.RETURN_VOID) else listOf(Opcode.SGET_OBJECT, Opcode.RETURN_OBJECT)
                assertEquals("$what: a yes returns", listOf(Opcode.IF_EQZ) + held, head.drop(at + 2).map { it.opcode })
                assertEquals("$what: the stub calls it once", 1, again.count {
                    it.definingClass == method.definingClass && it.name == method.name &&
                        it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
                })
            }
        }
    }

    private companion object {
        val patchedBuilds: List<Patched> by lazy {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            bundles.map { patch(it, it.name) } + Fixtures.otherBuilds().map { patch(it, it.parentFile.name) }
        }

        fun shapeOf(handler: StickerHandler): String {
            val method = handler.method
            val kept = listOf("Ljava/", "Landroid/", "Lkotlin/")
            val types = method.parameterTypes.joinToString("") { type ->
                val name = type.toString()
                if (name.length == 1 || kept.any(name::startsWith)) name else "L*;"
            }
            return "${if (AccessFlags.STATIC.isSet(method.accessFlags)) "static" else "instance"} ($types)${method.returnType}"
        }

        /**
         * A slice of [bundle] that holds what the patch reads, in the order it reads it: the request
         * builders loading the three paths, what calls them or makes the poll's vote, what calls the
         * sends, and the classes the handlers take. The patch's own finders pick each next step.
         */
        fun patch(bundle: File, label: String): Patched {
            val builders = FixtureDex.classesLoadingAny(bundle, setOf(QUIZ_ANSWER_PATH, SLIDER_VOTE_PATH, POLL_VOTE_PATH))
            val first = PatchContexts.of(builders)
            val quiz = first.requestBuilder(QUIZ_ANSWER_PATH, StickerKind.QUIZ)
            val slider = first.requestBuilder(SLIDER_VOTE_PATH, StickerKind.SLIDER)
            val vote = first.pollVote()

            val senders = using(bundle, listOf(quiz, slider), vote).filter { sender -> builders.none { it.type == sender.type } }
            val second = PatchContexts.of(builders + senders)
            val sends = second.stickerSends()

            // The quiz's handler calls its builder too, so its class is in the slice already.
            val sliced = (builders + senders).map { it.type }.toSet()
            val callers = using(bundle, sends.map { it.send }, null).filter { it.type !in sliced }
            val slice = builders + senders + callers
            val taken = (senders + callers).flatMap { it.methods }.flatMap { it.parameterTypes.map(CharSequence::toString) }
                .filter { it.startsWith("L") }.toSet() - slice.map { it.type }.toSet()
            val context = PatchContexts.of(slice + FixtureDex.classes(bundle, taken).values + ExtensionDex.classDef(STICKER_CONFIRM))
            val found = context.findStickerHandlers(sends)
            val before = found.handlers.associate { handler -> handler.site to handler.method.instructions().map { it.opcode } }
            context.askBeforeStickers(found)
            val again = context.mutableClassDefBy(STICKER_CONFIRM).methods.single { it.name == STICKER_AGAIN_STUB }.instructions()
                .filter { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE || it.opcode == Opcode.INVOKE_STATIC_RANGE }
                .map { (it as ReferenceInstruction).reference as MethodReference }
                .filter { !it.definingClass.startsWith("Ljava/") }
            return Patched(label, found.handlers, before, again)
        }

        /** The classes of [bundle] calling one of [calls] (by class and name), or making a new [creates], copied out. */
        fun using(bundle: File, calls: List<MethodReference>, creates: String?): List<ClassDef> {
            val owners = calls.map { it.definingClass }.toSet() + listOfNotNull(creates)
            val found = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                if (dex.typeSection.none { it in owners }) return@forEach
                for (classDef in dex.classes) {
                    val uses = classDef.methods.any { method ->
                        method.implementation?.instructions?.any { instruction ->
                            val reference = (instruction as? ReferenceInstruction)?.reference
                            reference is MethodReference && calls.any { it.definingClass == reference.definingClass && it.name == reference.name } ||
                                creates != null && instruction.opcode == Opcode.NEW_INSTANCE && (reference as TypeReference).type == creates
                        } == true
                    }
                    if (uses) found += DetachedCopy.of(classDef)
                }
            }
            return found
        }
    }
}
