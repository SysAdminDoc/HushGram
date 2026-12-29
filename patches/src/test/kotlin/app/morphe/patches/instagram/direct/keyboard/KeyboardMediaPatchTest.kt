/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keyboard

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.commentlinebreaks.COMMENT_FIELD
import app.morphe.patches.instagram.feed.commentlinebreaks.EDITOR_INFO_HOOK
import app.morphe.patches.instagram.feed.commentlinebreaks.handEditorInfoToLineBreaks
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keyboard GIFs and stickers in chats (#643): the message box's keyboard hook and the send screen it opens. */
class KeyboardMediaPatchTest {
    /**
     * On each build the message box field's onCreateInputConnection hands `this`, its EditorInfo and
     * its InputConnection to the hook right before its return, returns what the hook answers, and
     * nothing jumps past the hook onto the return. The patch's status goes on with it. Instagram's
     * send screen for shared media is there to open, and the extra naming a chat is in the app. The
     * extension's share pass stub calls Instagram's issuer of the pass that screen asks of a file of
     * Instagram's own (#643). Line breaks in comments still finds its own hook site in the same method
     * afterwards.
     */
    @Test
    fun eachBuildHandsTheMessageBoxConnectionOnAndHasTheSendScreen() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val classes = FixtureDex.classes(bundle, setOf(COMMENT_FIELD, SEND_SCREEN))
            assertTrue("$name: Instagram's send screen for shared media", SEND_SCREEN in classes)
            assertTrue("$name: the extra naming a chat", FixtureDex.classesHolding(bundle, CHAT_EXTRA).isNotEmpty())
            val pass = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, SHARE_PASS_EXTRA))
            val context = PatchContexts.of((classes.values + pass + ExtensionDex.classDef(SETTINGS_STATUS) +
                ExtensionDex.classDef(KEYBOARD_MEDIA)).distinctBy { it.type })
            val stock = context.method(COMMENT_FIELD, "onCreateInputConnection").code()
            keyboardMediaPatch.execute(context)
            assertEquals("$name: the status is on", 1, (context.method(SETTINGS_STATUS, KEYBOARD_MEDIA_STATUS).code().first() as NarrowLiteralInstruction).narrowLiteral)

            // The share pass: the stub hands the intent and the copy's address to Instagram's issuer,
            // the method that puts the pass extra on the intent, whose class also checks it.
            val stub = context.mutableClassDefBy(KEYBOARD_MEDIA).methods.first { it.name == SHARE_PASS_STUB }
            val body = stub.code()
            assertEquals("$name: the pass stub's body", listOf(Opcode.INVOKE_STATIC, Opcode.CONST_4, Opcode.RETURN), body.map { it.opcode })
            val issue = (body[0] as ReferenceInstruction).reference as MethodReference
            val handed = body[0] as FiveRegisterInstruction
            val stubRegisters = stub.implementation!!.registerCount
            assertEquals("$name: the intent and the address", listOf(2, stubRegisters - 2, stubRegisters - 1),
                listOf(handed.registerCount, handed.registerC, handed.registerD))
            assertEquals("$name: true once issued", 1, (body[1] as NarrowLiteralInstruction).narrowLiteral)
            val issuerClass = context.classDefBy(issue.definingClass)
            val issuer = issuerClass.methods.single { it.name == issue.name && it.returnType == "V" }
            assertTrue("$name: the issuer puts the pass on the intent", issuer.code().any {
                (it as? ReferenceInstruction)?.reference?.toString() == "Landroid/content/Intent;->putExtra(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;"
            })
            assertTrue("$name: its class checks the pass too", issuerClass.methods.any {
                it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf("Landroid/content/Intent;", "Landroid/net/Uri;")
            })

            val method = context.mutableClassDefBy(COMMENT_FIELD).methods.first { it.name == "onCreateInputConnection" }
            val code = method.code()
            val hook = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == CONNECTION_HOOK }
            val call = code[hook] as FiveRegisterInstruction
            val registers = method.implementation!!.registerCount
            assertEquals("$name: three registers", 3, call.registerCount)
            assertEquals("$name: this", registers - 2, call.registerC)
            assertEquals("$name: the EditorInfo", registers - 1, call.registerD)
            assertEquals("$name: the answer comes back", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
            assertEquals("$name: into the connection", call.registerE, (code[hook + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: right before the return", Opcode.RETURN_OBJECT, code[hook + 2].opcode)
            assertEquals("$name: of the connection", call.registerE, (code[hook + 2] as OneRegisterInstruction).registerA)
            val landings = code.mapNotNull { (it as? BuilderOffsetInstruction)?.target?.location?.index }
            assertTrue("$name: nothing jumps past the hook onto the return: $landings", hook + 2 !in landings && hook + 1 !in landings)
            assertEquals("$name: the rest is Instagram's", stock.map { it.opcode },
                code.filterIndexed { at, _ -> at != hook && at != hook + 1 }.map { it.opcode })

            assertEquals("$name: Line breaks in comments still goes in", 1, handEditorInfoToLineBreaks())
            val both = method.code()
            val lineBreaks = both.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == EDITOR_INFO_HOOK }
            assertEquals("$name: each hook once, then the return",
                listOf(CONNECTION_HOOK, "move-result", EDITOR_INFO_HOOK, "return"),
                both.subList(lineBreaks - 2, lineBreaks + 2).map { describe(it) })
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /**
     * A build with no share pass issuer keeps the switch hidden and the message box as Instagram
     * made it, since its send screen would refuse every copy: the status stays off, the stub keeps
     * its false, and onCreateInputConnection has no hook.
     */
    @Test
    fun noSharePassLeavesTheBoxAloneAndTheStatusOff() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val classes = FixtureDex.classes(bundle, setOf(COMMENT_FIELD)).values
        val context = PatchContexts.of(classes + ExtensionDex.classDef(SETTINGS_STATUS) + ExtensionDex.classDef(KEYBOARD_MEDIA))
        keyboardMediaPatch.execute(context)
        assertEquals("the status is off", 0, (context.method(SETTINGS_STATUS, KEYBOARD_MEDIA_STATUS).code().first() as NarrowLiteralInstruction).narrowLiteral)
        assertTrue("the stub keeps its false", context.method(KEYBOARD_MEDIA, SHARE_PASS_STUB).code().none { it.opcode == Opcode.INVOKE_STATIC })
        assertTrue("no hook in the box", context.method(COMMENT_FIELD, "onCreateInputConnection").code().none {
            (it as? ReferenceInstruction)?.reference?.toString() == CONNECTION_HOOK
        })
    }

    /** A build with no field to hook keeps the switch hidden: the status stays off. */
    @Test
    fun noHookSiteLeavesTheStatusOff() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        keyboardMediaPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, KEYBOARD_MEDIA_STATUS).code()
        assertEquals(0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /**
     * On each build a chat screen's setup hands the GIF sender it makes to the extension right after
     * its constructor, before anything else touches it, and the extension's stubs are written: one
     * reads the sender's screen, a Fragment, and answers its view only while it's resumed; the other
     * builds the pick with Instagram's own builder from a GifUrlImpl and the provider id and hands it
     * to the sender's GIF send with the composer GIF picker's source names (#643).
     */
    @Test
    fun eachBuildHandsTheChatsGifSenderOnAndWritesItsSend() {
        val bundles = bundles()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val slice = gifSlice(bundle)
            val context = PatchContexts.of((slice + ExtensionDex.classDef(KEYBOARD_GIF_MESSAGE)).distinctBy { it.type })
            assertTrue("$name: the GIF send goes in", PatchContexts.on(context) { handGifSenderToKeyboardMedia() })

            val setup = slice.map { context.classDefBy(it.type) }.flatMap { it.methods }.single { method -> method.code().any { it.isSenderHook() } }
            val code = setup.code()
            val hook = code.indexOfFirst { it.isSenderHook() }
            val made = code[hook - 2]
            assertEquals("$name: made right before", Opcode.NEW_INSTANCE, made.opcode)
            val sender = ((made as ReferenceInstruction).reference as TypeReference).type
            val register = (made as OneRegisterInstruction).registerA
            assertEquals("$name: then constructed", "Ljava/lang/Object;-><init>()V", (code[hook - 1] as ReferenceInstruction).reference.toString())
            assertEquals("$name: the hook takes the new sender", listOf(1, register),
                (code[hook] as RegisterRangeInstruction).let { listOf(it.registerCount, it.startRegister) })
            assertEquals("$name: then Instagram fills it in", Opcode.IPUT_OBJECT, code[hook + 1].opcode)
            val senderClass = context.classDefBy(sender)

            val view = context.method(KEYBOARD_GIF_MESSAGE, CHAT_VIEW_STUB).code().mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
            val screen = view.single { it.startsWith("$sender->") }
            assertTrue("$name: the screen is a Fragment of the sender's: $screen", senderClass.fields.any { "$sender->${it.name}:${it.type}" == screen })
            assertTrue("$name: read only while resumed: $view",
                "$FRAGMENT->isResumed()Z" in view && "$FRAGMENT->mView:Landroid/view/View;" in view)

            val send = context.method(KEYBOARD_GIF_MESSAGE, SEND_ANIMATED_STUB).code()
            val call = send.single { it.opcode == Opcode.INVOKE_INTERFACE_RANGE }
            val sent = (call as ReferenceInstruction).reference as MethodReference
            assertTrue("$name: through an interface the sender implements", sent.definingClass in senderClass.interfaces)
            val picker = senderClass.methods.single { it.name == sent.name && it.parameterTypes.size == 8 }
            assertTrue("$name: the send loading the picker's name", PatchContexts.on(context) { loadsString(picker, GIF_SEND_STRING) })
            assertEquals("$name: nine registers, the sender first", 9, (call as RegisterRangeInstruction).registerCount)
            val built = send.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }.single { it.returnType == sent.parameterTypes[2].toString() }
            assertEquals("$name: the pick from Instagram's builder", listOf(GIF_URL, "Ljava/lang/String;", "Ljava/lang/String;"), built.parameterTypes.map(Any::toString))
            assertEquals("$name: the picker's names", listOf(PICKER_SOURCE, PICKER_ENTRY),
                send.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string })

            // A GIF with no GIF id or a sticker: Instagram's own ClipInfo of the file, read with the
            // sender's account, handed to the sender's video send the way its gallery does.
            val clipOf = context.method(KEYBOARD_GIF_MESSAGE, CLIP_OF_STUB).code().mapNotNull { (it as? ReferenceInstruction)?.reference }
            val account = clipOf.filterIsInstance<FieldReference>().single()
            assertEquals("$name: the sender's account", "$sender $USER_SESSION", "${account.definingClass} ${account.type}")
            assertTrue("$name: a field of the sender's", senderClass.fields.any { it.name == account.name && it.type == USER_SESSION })
            val builder = clipOf.filterIsInstance<MethodReference>().single { it.returnType == CLIP_INFO }
            assertEquals("$name: Instagram's builder of a clip from a file", listOf(USER_SESSION, "Ljava/io/File;", "J"),
                builder.parameterTypes.map(Any::toString))
            assertTrue("$name: in the class logging $CLIP_UTIL_STRING", PatchContexts.on(context) {
                context.classDefBy(builder.definingClass).methods.any { loadsString(it, CLIP_UTIL_STRING) }
            })
            val video = context.method(KEYBOARD_GIF_MESSAGE, SEND_VIDEO_STUB).code()
            val videoCall = video.single { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
            val videoSent = (videoCall as ReferenceInstruction).reference as MethodReference
            assertEquals("$name: the sender's own send, the clip third", "$sender $CLIP_INFO",
                "${videoSent.definingClass} ${videoSent.parameterTypes[2]}")
            val gallery = senderClass.methods.single { it.name == videoSent.name && it.parameterTypes.size == 11 }
            assertTrue("$name: the send loading the gallery's name", PatchContexts.on(context) { loadsString(gallery, VIDEO_SEND_STRING) })
            assertEquals("$name: twelve registers from v0", listOf(12, 0), (videoCall as RegisterRangeInstruction).let { listOf(it.registerCount, it.startRegister) })
            assertEquals("$name: the sender, the clip, the path as the source and the client context, the rest null or off",
                listOf(0 to 12, 3 to 13, 5 to 14, 7 to 15),
                video.filter { it.opcode == Opcode.MOVE_OBJECT }.map { (it as TwoRegisterInstruction).let { move -> move.registerA to move.registerB } })
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** The hooks the patch writes are in the extension the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        for (hook in listOf(CONNECTION_HOOK, SENDER_HOOK)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
    }

    /**
     * The classes the GIF and video sends are found in: those loading their strings and the clip
     * builder's, then the sender's interfaces, its pick, GifUrlImpl, ClipInfo, Fragment and its
     * fields' classes with their superclasses.
     */
    private fun gifSlice(bundle: File): List<ClassDef> {
        val loaded = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, GIF_SEND_STRING) +
            FixtureDex.classesLoading(bundle, CHAT_SETUP_STRING) + FixtureDex.classesLoading(bundle, CLIP_UTIL_STRING))
            .associateByTo(LinkedHashMap()) { it.type }
        val sender = loaded.values.single { classDef ->
            classDef.methods.any { it.parameterTypes.size == 8 && FixtureDex.loads(it, GIF_SEND_STRING, loaded) }
        }
        val send = sender.methods.single { it.parameterTypes.size == 8 && FixtureDex.loads(it, GIF_SEND_STRING, loaded) }
        var wanted = sender.interfaces.toSet() + send.parameterTypes[2].toString() + GIF_URL + CLIP_INFO + FRAGMENT +
            sender.fields.map { it.type }.filter { it.startsWith("LX/") }
        while (wanted.isNotEmpty()) {
            val more = FixtureDex.classes(bundle, wanted - loaded.keys)
            loaded += more
            wanted = more.values.mapNotNull { it.superclass }.filter { it !in loaded && (it.startsWith("LX/") || it == FRAGMENT) }.toSet()
        }
        return loaded.values.toList()
    }

    private fun Instruction.isSenderHook() = (this as? ReferenceInstruction)?.reference?.toString() == SENDER_HOOK

    private fun describe(instruction: Instruction): String = when (instruction.opcode) {
        Opcode.MOVE_RESULT_OBJECT -> "move-result"
        Opcode.RETURN_OBJECT -> "return"
        else -> (instruction as? ReferenceInstruction)?.reference?.toString() ?: instruction.opcode.toString()
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
}
