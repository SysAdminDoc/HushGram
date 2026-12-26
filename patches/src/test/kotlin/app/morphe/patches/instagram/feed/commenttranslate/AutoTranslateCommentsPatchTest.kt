/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttranslate

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.mediaIdGetter
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.heldFieldIn
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Translate comments automatically (#920): on every 457 build the patch finds the one comment row
 * and the two caption headers whose See translation it can ask for the way their taps do, hands each
 * to the extension first in its render, and fills the bridges that read what they show and ask for it.
 * The See translation link under a feed caption goes to the extension each time it's drawn.
 */
class AutoTranslateCommentsPatchTest {
    private val enumType = "Ljava/lang/Enum;"
    private val integerType = "Ljava/lang/Integer;"
    private val media = "Lcom/instagram/feed/media/Media;"

    /** A build without the comment rows stops the patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsThePatchWithItsStatusOff() {
        assertEquals("Translate comments automatically", autoTranslateCommentsPatch.name)
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(AUTO_TRANSLATE_NATIVE)))
        val refusal = assertThrows(PatchException::class.java) { autoTranslateCommentsPatch.execute(context) }
        assertTrue(refusal.message, refusal.message!!.startsWith("Translate comments automatically: "))
        val code = context.classDefBy(SETTINGS_STATUS).methods.first { it.name == AUTO_TRANSLATE_STATUS }.code()
        assertEquals("still off", 0, (code.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook and the bridges the patch fills are in the extension the bundle ships, public and static. */
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        fun declared(type: String) = ExtensionDex.classDef(type).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue(declared(AUTO_TRANSLATE).toString(), SHOWN.substringAfter("->") in declared(AUTO_TRANSLATE))
        val bridges = declared(AUTO_TRANSLATE_NATIVE)
        for (bridge in listOf(
            "comment(Ljava/lang/Object;)Ljava/lang/Object;", "state(Ljava/lang/Object;)Ljava/lang/Object;",
            "first(Ljava/lang/Object;)Ljava/lang/String;", "second(Ljava/lang/Object;)Ljava/lang/String;",
            "text(Ljava/lang/Object;)Ljava/lang/String;", "translate(Ljava/lang/Object;)I",
        )) {
            assertTrue("$bridge: $bridges", bridge in bridges)
        }
    }

    /**
     * Each 457 build has one such row (LX/0EC9 on 386314341, LX/0EGz on 385714286, LX/0EhK on
     * 386314340). Its render starts with the hook, handing over the row and nothing else, and goes
     * on as it was; the bridges read the fields the row's own See translation reads. The caption
     * headers above the comments go the same way (LX/0EBw and LX/0Mu2 on 386314341, LX/0EFp and
     * LX/0MwX on 385714286, LX/0Ega and LX/0MsW on 386314340). 459 keeps the state as a boxed number
     * named only by the comment's hash of it (LX/0OxD;->A00 on 386513489). 460's is an enum again, and
     * its two headers (LX/0Lx3 and LX/0DH1 on 386614099) hand their caption over whole, the second
     * asking whether to show See translation in a method of its own.
     */
    @Test
    fun eachBuildFindsTheCommentRowAndHooksItsRender() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 460 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val loading = FixtureDex.classesLoadingAny(bundle, setOf(SHOW_TRANSLATION))
            val enums = loading.filter { it.superclass == enumType }.mapTo(HashSet()) { it.type }
            // 459 numbers the states: the comment is the class hashing one, and the pool the readers' boxed numbers come from.
            val comments = hashing(bundle, loading.flatMap { it.methods }.filter { it.namesStates() }).mapTo(HashSet()) { it.type }
            val slice = loading + touching(bundle, enums + comments)
            val pools = if (comments.isEmpty()) emptySet() else slice.flatMap { it.methods }
                .flatMap { it.implementation?.instructions?.toList().orEmpty() }
                .filter { it.opcode == Opcode.SGET_OBJECT }.mapNotNull { (it as ReferenceInstruction).reference as? FieldReference }
                .filter { it.type == integerType }.mapTo(HashSet()) { it.definingClass }
            val base = (slice + FixtureDex.classes(bundle, pools - slice.map { it.type }.toSet()).values + captionTaps(bundle)).distinctBy { it.type }
            val classes = FixtureDex.withStringPools(bundle, (base + composeClasses(bundle, base)).distinctBy { it.type }) +
                ExtensionDex.classDef(AUTO_TRANSLATE_NATIVE) + ExtensionDex.classDef(SETTINGS_STATUS)
            val context = PatchContexts.of(classes)
            val rows = translateRows("test")
            assertSame("${bundle.name}: read once", rows, translateRows("again"))
            assertEquals("${bundle.name}: one comment row", 1, rows.size)
            val row = rows.single()
            val where = "${bundle.name} ${row.row}"
            val numbered = row.state.type == integerType
            assertEquals("$where: the state is numbered exactly where nothing names it as an enum", comments.isNotEmpty(), numbered)
            if (numbered) assertTrue("$where: the comment is the one hashing its state", row.comment.type in comments)

            assertEquals(where, row.row, row.comment.definingClass)
            assertEquals(where, row.comment.type, row.first.definingClass)
            assertEquals(where, row.comment.type, row.second.definingClass)
            assertEquals(where, row.comment.type, row.flag.definingClass)
            assertEquals(where, "Z", row.flag.type)
            assertEquals(where, row.original.type, row.state.type)
            assertEquals(where, row.original.type, row.translated.type)
            assertEquals(where, row.original.definingClass, row.translated.definingClass)
            assertNotEquals(where, row.original.name, row.translated.name)
            assertEquals(where, "Landroid/app/Activity;", row.activity.type)
            assertEquals(where, row.row, row.activity.definingClass)
            assertEquals(where, row.row, row.delegate.definingClass)
            assertEquals(where, row.delegate.type, row.translate.definingClass)
            assertEquals(where, listOf("Landroid/app/Activity;", row.original.type, "Ljava/lang/String;", "Ljava/lang/String;"),
                row.translate.parameterTypes.map(Any::toString))
            assertEquals(where, "Ljava/lang/String;", row.text.type)
            assertEquals(where, row.comment.type, row.text.definingClass)

            val stock = context.classDefBy(row.row).methods.single { it.sameSignature(row.render) }.code()
            assertTrue("$where: the render reads the flag, then the state", (0 until stock.size - 1).any { at ->
                stock[at].opcode == Opcode.IGET_BOOLEAN && stock[at].field() == row.flag.toString() &&
                    stock[at + 1].opcode == Opcode.IF_EQZ
            })

            val captions = captionRows("test")
            assertSame("${bundle.name}: captions read once", captions, captionRows("again"))
            assertEquals("${bundle.name}: both caption headers", 2, captions.size)
            assertEquals("${bundle.name}: one asks whether to show See translation in a method of its own", 1, captions.count { it.offers != null })
            assertTrue("${bundle.name}: each hands its caption over whole", captions.all { it.whole })
            val captionStock = captions.associate { it.row to context.classDefBy(it.row).methods.single { m -> m.sameSignature(it.render) }.code() }
            assertTrue("${bundle.name}: a header shows its first string as the caption as written", captions.any { shows(context.classDefBy(it.row), it) })

            fillTranslateBridges(rows, captions, emptyList())
            noteShownComments(rows, captions)

            val render = context.classDefBy(row.row).methods.single { it.sameSignature(row.render) }
            val code = render.code()
            assertEquals("$where: one hook", 1, code.count { it.method() == SHOWN })
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
            assertEquals(SHOWN, code[0].method())
            val handed = code[0] as RegisterRangeInstruction
            val self = render.implementation!!.registerCount - render.parameters.size - 1
            assertEquals("$where: the row alone", 1, handed.registerCount)
            assertEquals("$where: the row, p0", self, handed.startRegister)
            assertEquals("$where: the render as it was", stock.unpadded(), code.drop(1).unpadded())

            val native = context.classDefBy(AUTO_TRANSLATE_NATIVE).methods
            fun bridge(name: String): List<Instruction> = native.single { it.name == name }.code()
            assertTrue(where, bridge("comment").any { it.field() == row.comment.toString() })
            assertTrue(where, bridge("state").any { it.field() == row.state.toString() })
            assertTrue(where, bridge("state").any { it.field() == row.flag.toString() })
            assertTrue(where, bridge("first").any { it.field() == row.first.toString() })
            assertTrue(where, bridge("second").any { it.field() == row.second.toString() })
            assertTrue(where, bridge("text").any { it.field() == row.text.toString() })
            val translate = bridge("translate")
            val ask = translate.single { it.method() == row.translate.toString() }
            assertEquals(Opcode.INVOKE_INTERFACE, ask.opcode)
            assertEquals("$where: delegate, activity, state, first, second", listOf(2, 1, 0, 3, 4),
                (ask as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE, it.registerF, it.registerG) })
            val asks = translate.indexOf(ask)
            assertEquals("$where: asks for the translation", row.translated.toString(), translate[asks - 1].field())
            assertTrue("$where: only while it shows as written", translate.any { it.field() == row.original.toString() })
            assertTrue("$where: and only when offered", translate.any { it.field() == row.flag.toString() })

            for (caption in captions) {
                val at = "${bundle.name} ${caption.row}"
                checkCaption(at, caption, row)
                val header = context.classDefBy(caption.row).methods.single { it.sameSignature(caption.render) }
                val hooked = header.code()
                assertEquals("$at: one hook", 1, hooked.count { it.method() == SHOWN })
                assertEquals(Opcode.INVOKE_STATIC_RANGE, hooked[0].opcode)
                assertEquals(SHOWN, hooked[0].method())
                val handed = hooked[0] as RegisterRangeInstruction
                assertEquals("$at: the row alone", 1, handed.registerCount)
                assertEquals("$at: the row, p0", header.implementation!!.registerCount - header.parameters.size - 1, handed.startRegister)
                assertEquals("$at: the render as it was", captionStock.getValue(caption.row).unpadded(), hooked.drop(1).unpadded())

                assertTrue(at, bridge("comment").any { it.field() == caption.caption.toString() })
                assertTrue(at, bridge("state").any { it.field() == caption.state.toString() })
                assertTrue(at, bridge("state").any { it.field() == caption.offered.toString() })
                assertTrue(at, bridge("first").any { it.field() == caption.first.toString() })
                assertTrue(at, bridge("second").any { it.field() == caption.second.toString() })
                assertTrue("$at: its text is the caption as written", bridge("text").any { it.field() == caption.first.toString() })
                assertTrue("$at: its own block", translate.any { (it as? ReferenceInstruction)?.reference?.toString() == caption.row && it.opcode == Opcode.INSTANCE_OF })
                assertTrue("$at: asks its actions", translate.any { it.field() == caption.delegate.toString() })
                val asks = translate.filter { it.method() == caption.translate.toString() }
                assertEquals("$at: one ask per header with that call", captions.count { it.translate == caption.translate }, asks.size)
                for (ask in asks) {
                    assertEquals(Opcode.INVOKE_INTERFACE, ask.opcode)
                    assertEquals("$at: delegate and caption", listOf(2, 2, 0),
                        (ask as FiveRegisterInstruction).let { listOf(it.registerCount, it.registerC, it.registerD) })
                }
                assertTrue("$at: and only when offered", translate.any { it.field() == caption.offered.toString() })
                // The call shows the original again when the state is SHOW_TRANSLATION, so it's only made on SHOW_ORIGINAL.
                val block = translate.subList(translate.indexOfFirst { it.opcode == Opcode.INSTANCE_OF && (it as ReferenceInstruction).reference.toString() == caption.row }, translate.size)
                    .let { rest -> rest.subList(0, rest.indexOfFirst { it.method() == caption.translate.toString() }) }
                val original = block.indexOfFirst { it.field() == caption.original.toString() }
                assertTrue("$at: only while it shows as written", original > 0 && block[original - 1].field() == caption.state.toString() && block[original + 1].opcode == Opcode.IF_NE)

                val offers = context.classDefBy(caption.row).methods.filter { it.name == OFFERS_TRANSLATION }
                assertEquals("$at: a question of its own is asked", if (caption.offers == null) 0 else 1, block.count { it.method() == "${caption.row}->$OFFERS_TRANSLATION()Z" })
                assertEquals("$at: through a method the header is given", if (caption.offers == null) 0 else 1, offers.size)
                for (given in offers) {
                    assertEquals("$at: which asks it", caption.offers.toString(), given.code()[0].method())
                    val asked = context.classDefBy(caption.row).methods.single { it.name == caption.offers!!.name && it.parameterTypes.isEmpty() && it.returnType == "Z" }
                    assertEquals("$at: the way the dex allows", if (AccessFlags.PRIVATE.isSet(asked.accessFlags)) Opcode.INVOKE_DIRECT else Opcode.INVOKE_VIRTUAL, given.code()[0].opcode)
                }
            }

            // The Compose list, in a context of its own: the one above has its bridges filled already.
            val hooked = checkCompose(bundle.name, PatchContexts.of(classes))
            composeContractPicks(bundle, hooked)
        }
    }

    /**
     * #920: 460 can draw a comments sheet with Compose, a reel's on the phone that showed it, and there
     * the comment and caption rows are composables handed the list item's actions (LX/0CkZ, made in
     * LX/0OFk;->invoke, shown by LX/0Bk7;->A00 and LX/0NLk;->A00 on 386614099). Each composable starts
     * with the hook, handed the actions, and goes on as it was; the bridges read the comment or caption
     * off the actions and ask the way their own taps do (LX/0MG0;->A0B, and the caption's LX/1Kea;->FEP).
     * Answers each hooked composable's descriptor with its Compose group key.
     */
    private fun checkCompose(label: String, context: app.morphe.patcher.patch.BytecodePatchContext): Map<String, Long> {
        val rows = PatchContexts.on(context) { translateRows("test") }
        val captions = PatchContexts.on(context) { captionRows("test") }
        val compose = PatchContexts.on(context) { composeActions("test") }
        assertSame("$label: read once", compose, PatchContexts.on(context) { composeActions("again") })
        assertEquals("$label: one Compose list's actions", 1, compose.size)
        val actions = compose.single()
        val row = rows.single()
        val where = "$label ${actions.holder}"
        assertSame("$where: its comments are the row's", row, actions.comments)
        assertNotEquals("$where: not a row of its own", row.row, actions.holder)
        assertEquals(where, actions.holder, actions.item.definingClass)
        assertEquals("$where: the item is the comment's supertype", context.classDefBy(row.comment.type).superclass, actions.item.type)
        assertEquals(where, "Landroid/app/Activity;", actions.activity.type)
        assertEquals(where, actions.holder, actions.activity.definingClass)
        assertEquals(where, actions.holder, actions.delegate.definingClass)
        assertEquals("$where: the screen's comment actions", row.translate.definingClass, actions.delegate.type)
        val caption = actions.caption ?: throw AssertionError("$where: no caption")
        assertTrue("$where: a header's caption", captions.any { it === caption })
        assertTrue("$where: whose call takes it whole", caption.whole && caption.offers == null)
        assertEquals("$where: the item is the caption's supertype too", context.classDefBy(caption.caption.type).superclass, actions.item.type)
        assertEquals("$where: the screen's caption call", caption.translate.definingClass, actions.delegate.type)

        assertEquals("$where: a comment's composable and a caption's", 2, actions.hooks.size)
        val faces = context.classDefBy(actions.holder).interfaces.toSet()
        fun Method.isHook(hook: ComposeHook) = name == hook.method.name && returnType == "V" &&
            parameterTypes.map(Any::toString) == hook.method.parameterTypes.map(Any::toString)
        assertEquals("$where: one shows the comment, one the caption", setOf(row.comment.type, caption.caption.type),
            actions.hooks.mapTo(HashSet()) { hook -> hook.method.parameterTypes.map(Any::toString).single { it in actions.shown } })
        val stock = actions.hooks.associate { hook ->
            val types = hook.method.parameterTypes.map(Any::toString)
            assertTrue("$where ${hook.method}: handed the actions as theirs", types[hook.index] in faces)
            "${hook.method}" to context.classDefBy(hook.method.definingClass).methods.single { it.isHook(hook) }.code()
        }

        PatchContexts.on(context) { fillTranslateBridges(rows, captions, emptyList(), compose) }
        PatchContexts.on(context) { noteShownComments(rows, captions) }
        PatchContexts.on(context) { noteShownComposeRows(compose) }

        val keys = LinkedHashMap<String, Long>()
        for (hook in actions.hooks) {
            val at = "$where ${hook.method}"
            val method = context.classDefBy(hook.method.definingClass).methods.single { it.isHook(hook) }
            assertTrue(at, AccessFlags.STATIC.isSet(method.accessFlags))
            val code = method.code()
            assertEquals("$at: one hook", 1, code.count { it.method() == SHOWN })
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
            assertEquals(SHOWN, code[0].method())
            val handed = code[0] as RegisterRangeInstruction
            val types = hook.method.parameterTypes.map(Any::toString)
            fun width(list: List<String>) = list.fold(0) { sum, type -> sum + if (type == "J" || type == "D") 2 else 1 }
            val wanted = method.implementation!!.registerCount - width(types) + width(types.take(hook.index))
            assertEquals("$at: the actions alone", 1, handed.registerCount)
            assertEquals("$at: the actions' parameter", wanted, handed.startRegister)
            assertEquals("$at: as it was", stock.getValue("${hook.method}").unpadded(), code.drop(1).unpadded())
            // The group a composable opens first is its Compose key, what the contract rules hold it by.
            val opens = code.indexOfFirst { instruction ->
                val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                instruction.opcode == Opcode.INVOKE_INTERFACE && call != null && call.returnType == "V" && call.parameterTypes.map(Any::toString) == listOf("I")
            }
            assertTrue("$at: opens a group", opens > 0)
            val held = (code[opens] as FiveRegisterInstruction).registerD
            val key = (opens - 1 downTo 0).map { code[it] }.firstOrNull { (it as? OneRegisterInstruction)?.registerA == held }
                ?.let { it as? NarrowLiteralInstruction }?.narrowLiteral ?: throw AssertionError("$at: no group key")
            keys["${hook.method.definingClass}->${hook.method.name}(${types.joinToString("")})V"] = key.toLong() and 0xffffffffL
        }

        val native = context.classDefBy(AUTO_TRANSLATE_NATIVE).methods
        fun bridge(name: String): List<Instruction> = native.single { it.name == name }.code()
        fun List<Instruction>.checks(type: String) = indexOfFirst { it.opcode == Opcode.INSTANCE_OF && (it as ReferenceInstruction).reference.toString() == type }
        val comment = bridge("comment")
        val reading = comment.subList(comment.checks(actions.holder).also { assertTrue("$where: comment checks the actions", it >= 0) }, comment.size)
        assertTrue("$where: and reads the item", reading.any { it.field() == actions.item.toString() })
        assertTrue("$where: when it's a comment", reading.checks(row.comment.type) >= 0)
        assertTrue("$where: or the caption", reading.checks(caption.caption.type) >= 0)

        val translate = bridge("translate")
        val block = translate.subList(translate.checks(actions.holder).also { assertTrue("$where: translate checks the actions", it >= 0) }, translate.size)
        assertTrue("$where: reads the item", block.any { it.field() == actions.item.toString() })
        val ask = block.first { it.method() == row.translate.toString() } as FiveRegisterInstruction
        assertEquals("$where: delegate, activity, state, first, second", listOf(2, 1, 0, 3, 4), listOf(ask.registerC, ask.registerD, ask.registerE, ask.registerF, ask.registerG))
        val asked = block.subList(0, block.indexOf(ask))
        for (field in listOf(actions.activity, actions.delegate, row.flag, row.state, row.original, row.first, row.second)) {
            assertTrue("$where: the comment's ask reads $field", asked.any { it.field() == field.toString() })
        }
        assertEquals("$where: asks for the translation", row.translated.toString(), asked.last().field())
        val captionAsk = block.first { it.method() == caption.translate.toString() } as FiveRegisterInstruction
        assertEquals("$where: delegate and caption", listOf(2, 2, 0), listOf(captionAsk.registerCount, captionAsk.registerC, captionAsk.registerD))
        val captionAsked = block.subList(block.indexOf(ask), block.indexOf(captionAsk))
        for (field in listOf(caption.offered, caption.state, caption.original, actions.delegate)) {
            assertTrue("$where: the caption's ask reads $field", captionAsked.any { it.field() == field.toString() })
        }
        return keys
    }

    /** The shapes scripts/injected-mutation-contracts.txt writes for the Compose comment and caption rows. */
    private val composeShapes = listOf(
        "(LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;IIIZZZZZZ)V",
        "(LX/*;LX/*;LX/*;LX/*;LX/*;Lkotlin/jvm/functions/Function0;Lkotlin/jvm/functions/Function1;Lkotlin/jvm/functions/Function1;IIZZZ)V",
    )

    /**
     * What the contract rules pick each Compose row hook by: a static method of one of [composeShapes]
     * holding its Compose group key, alone in the whole build, and the one the patch hooked.
     */
    private fun composeContractPicks(bundle: File, hooked: Map<String, Long>) {
        val label = bundle.name
        fun regex(shape: String) = Regex(Regex.escape(shape).replace("*", "\\E[^;]*\\Q"))
        for ((method, key) in hooked) {
            val shape = composeShapes.singleOrNull { regex(it).matches(method.substringAfter("->").dropWhile { c -> c != '(' }) }
                ?: throw AssertionError("$label $method: no rule shape")
            val picked = FixtureDex.methodsWhere(bundle, { true }) { candidate ->
                AccessFlags.STATIC.isSet(candidate.accessFlags) && candidate.returnType == "V" &&
                    regex(shape).matches("(${candidate.parameterTypes.joinToString("")})V") &&
                    candidate.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral?.toLong()?.and(0xffffffffL) == key } == true
            }.map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})V" }
            assertEquals("$label: the rule for const:0x${key.toString(16)} picks the hooked method: $picked", listOf(method), picked)
        }
    }

    /**
     * What the Compose comment list adds to [slice]: the classes whose Activity a translate call's
     * screen is read from (the list item's actions among them), the classes making those, and the
     * classes of the static calls the makers hand an interface of theirs to, with the classes those
     * calls take (the caption, a class with no code, is one).
     */
    private fun composeClasses(bundle: File, slice: List<ClassDef>): List<ClassDef> {
        val have = slice.mapTo(HashSet()) { it.type }
        val screens = slice.flatMap { it.methods }.mapNotNull { it.implementation?.instructions?.toList() }.flatMap { code ->
            val asks = code.any { instruction ->
                val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                instruction.opcode == Opcode.INVOKE_INTERFACE && call != null && call.returnType == "V" &&
                    call.parameterTypes.map(Any::toString).let { it.size == 4 && it[0] == "Landroid/app/Activity;" && it[2] == "Ljava/lang/String;" && it[3] == "Ljava/lang/String;" }
            }
            if (!asks) emptyList() else code.filter { it.opcode == Opcode.IGET_OBJECT }
                .mapNotNull { (it as ReferenceInstruction).reference as? FieldReference }
                .filter { it.type == "Landroid/app/Activity;" }.map { it.definingClass }
        }.toSet()
        val holders = FixtureDex.classes(bundle, screens - have).values.toList()
        val faces = (slice.filter { it.type in screens } + holders).flatMap { it.interfaces }.toSet()
        val makers = FixtureDex.classesCreating(bundle, screens)
        val calls = makers.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
            .mapNotNull { (it as ReferenceInstruction).reference as? MethodReference }
            .filter { call -> call.parameterTypes.any { "$it" in faces } }
        val shown = calls.mapTo(HashSet()) { it.definingClass } + calls.flatMap { call -> call.parameterTypes.map(Any::toString) }.filter { it.startsWith("LX/") }
        val loaded = have + holders.map { it.type } + makers.map { it.type }
        return holders + makers + FixtureDex.classes(bundle, shown - loaded).values
    }

    /**
     * Each 459 build has one See translation link under a feed caption (LX/04QS on 386513489,
     * LX/07Mt on 386513438, LX/04VV on 386513440). It gets an updateDrawState that hands it to the
     * extension first and then draws it as its superclass does, and nothing else of it changes. The
     * bridges read its state, its post's ID through the post's id getter (459's onClick no longer
     * reads it) and the caption's text, and ask through its onClick, with no view, only while its
     * state is Original.
     */
    @Test
    fun eachBuildFindsTheFeedCaptionLinkAndHooksItsDraw() {
        val bundles = bundles()
        assertEquals("every 459 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val media = FixtureDex.models(bundle).media
            val loading = FixtureDex.classesLoadingAny(bundle, setOf("PartiallyTranslated"))
            val enums = loading.filter { it.superclass == enumType }.mapTo(HashSet()) { it.type }
            val readers = touching(bundle, enums)
            val post = FixtureDex.classes(bundle, setOf(media)).values
            // 458 has no caption getter: the refresh's case for it names the caption's interface and its tree class.
            val named = post.flatMap { it.methods }.filter { it.parameterTypes.isEmpty() }.flatMap { method ->
                val types = method.implementation?.instructions?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }.orEmpty()
                if (types.isEmpty()) emptyList() else types + method.returnType
            }.toSet() + post.mapNotNull { heldFieldIn(it, "caption", FixtureDex.holders(bundle)) }.flatMap { it.caseTypes + it.value.type }
            val holders = readers.filter { reader -> reader.fields.any { it.type in enums } && reader.fields.any { it.type == media } }
            val classes = FixtureDex.withStringPools(bundle, loading + readers + post + FixtureDex.classes(bundle, named).values +
                superclasses(bundle, holders.mapNotNull { it.superclass }.toSet())) +
                ExtensionDex.classDef(AUTO_TRANSLATE_NATIVE) + ExtensionDex.classDef(SETTINGS_STATUS)
            val context = PatchContexts.of(classes)
            val footers = captionFooters("test")
            assertSame("${bundle.name}: read once", footers, captionFooters("again"))
            val footer = footers.single()
            val where = "${bundle.name} ${footer.span}"

            val span = context.classDefBy(footer.span)
            assertEquals(where, footer.span, footer.state.definingClass)
            assertEquals(where, footer.span, footer.media.definingClass)
            assertTrue(where, footer.state.type in enums)
            assertEquals(where, footer.state.type, footer.original.definingClass)
            assertEquals(where, footer.state.type, footer.original.type)
            assertEquals(where, media, footer.media.type)
            assertEquals(where, media, footer.id.definingClass)
            assertTrue(where, footer.id.parameterTypes.isEmpty())
            assertEquals(where, "Ljava/lang/String;", footer.id.returnType)
            assertEquals("$where: the post's own id getter", mediaIdGetter()?.name, footer.id.name)
            assertEquals(where, media, footer.caption.definingClass)
            assertTrue(where, footer.caption.parameterTypes.isEmpty())
            assertEquals(where, footer.caption.returnType, footer.text.definingClass)
            assertEquals(where, "Ljava/lang/String;", footer.text.returnType)
            assertEquals(where, span.superclass, footer.draw)
            assertEquals(where, "onClick", footer.click.name)
            assertEquals(where, listOf("Landroid/view/View;"), footer.click.parameterTypes.map(Any::toString))
            assertTrue("$where: Instagram makes the link with its state", readers.any { reader ->
                reader.methods.any { method -> method.implementation?.instructions?.any { it.opcode == Opcode.NEW_INSTANCE &&
                    ((it as ReferenceInstruction).reference as TypeReference).type == footer.span } == true }
            })
            val stock = span.methods.associate { "${it.name}${it.parameterTypes.joinToString("")}" to it.code().unpadded() }
            assertTrue("$where: no draw of its own", span.methods.none { it.name == "updateDrawState" })

            fillTranslateBridges(emptyList(), emptyList(), footers)
            noteShownFooters(footers)

            val patched = context.classDefBy(footer.span).methods
            assertEquals("$where: the rest as it was", stock, patched.filter { it.name != "updateDrawState" }
                .associate { "${it.name}${it.parameterTypes.joinToString("")}" to it.code().unpadded() })
            val draw = patched.single { it.name == "updateDrawState" }
            assertEquals(where, listOf("Landroid/text/TextPaint;"), draw.parameterTypes.map(Any::toString))
            assertEquals(where, "V", draw.returnType)
            assertEquals(where, AccessFlags.PUBLIC.value, draw.accessFlags)
            assertEquals(where, 2, draw.implementation!!.registerCount)
            val drawn = draw.code()
            assertEquals(where, listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_SUPER, Opcode.RETURN_VOID), drawn.map { it.opcode })
            assertEquals(SHOWN, drawn[0].method())
            assertEquals("$where: the link alone, p0", listOf(0, 1), (drawn[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
            assertEquals(where, "${footer.draw}->updateDrawState(Landroid/text/TextPaint;)V", drawn[1].method())
            assertEquals("$where: p0 and p1", listOf(2, 0, 1), (drawn[1] as FiveRegisterInstruction).let { listOf(it.registerCount, it.registerC, it.registerD) })

            val native = context.classDefBy(AUTO_TRANSLATE_NATIVE).methods
            fun bridge(name: String): List<Instruction> = native.single { it.name == name }.code()
            fun checks(code: List<Instruction>) = code.any { it.opcode == Opcode.INSTANCE_OF && (it as ReferenceInstruction).reference.toString() == footer.span }
            assertTrue("$where: the link is its own caption", checks(bridge("comment")) && bridge("comment").any { it.opcode == Opcode.RETURN_OBJECT })
            assertTrue(where, bridge("state").any { it.field() == footer.state.toString() })
            val first = bridge("first")
            assertTrue("$where: first reads ${footer.media}", first.any { it.field() == footer.media.toString() })
            assertTrue("$where: and asks the post its id", first.any { it.method() == footer.id.toString() && it.opcode == Opcode.INVOKE_VIRTUAL })
            assertTrue("$where: no second string", !checks(bridge("second")))
            val text = bridge("text")
            assertTrue(where, text.any { it.field() == footer.media.toString() })
            assertTrue(where, text.any { it.method() == footer.caption.toString() })
            assertTrue(where, text.any { it.method() == footer.text.toString() && it.opcode == Opcode.INVOKE_INTERFACE })
            val translate = bridge("translate")
            val ask = translate.single { it.method() == footer.click.toString() }
            assertEquals(Opcode.INVOKE_VIRTUAL, ask.opcode)
            val view = (ask as FiveRegisterInstruction).registerD
            val self = native.single { it.name == "translate" }.implementation!!.registerCount - 1
            assertEquals("$where: the link, then no view", self, ask.registerC)
            val before = translate.subList(0, translate.indexOf(ask))
            assertEquals("$where: no view", 0, (before.last { (it as? OneRegisterInstruction)?.registerA == view } as NarrowLiteralInstruction).narrowLiteral)
            assertTrue("$where: only while it shows as written", before.any { it.field() == footer.original.toString() } && before.any { it.field() == footer.state.toString() })
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
    }

    /** [types] and the classes above them in the bundle. */
    private fun superclasses(bundle: File, types: Set<String>): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        var next = types
        while (next.isNotEmpty()) {
            val read = FixtureDex.classes(bundle, next - found.keys)
            found.putAll(read)
            next = read.values.mapNotNull { it.superclass }.toSet() - found.keys
        }
        return found.values.toList()
    }

    /** What a caption header reads, and where, the way its own tap hands it to its translate call. */
    private fun checkCaption(at: String, caption: CaptionRow, comments: TranslateRow) {
        assertEquals(at, caption.row, caption.caption.definingClass)
        assertEquals(at, caption.row, caption.delegate.definingClass)
        for (field in listOf(caption.first, caption.second, caption.handed, caption.offered, caption.state)) {
            assertEquals("$at $field", caption.caption.type, field.definingClass)
        }
        assertEquals(at, "Ljava/lang/String;", caption.first.type)
        assertEquals(at, "Ljava/lang/String;", caption.second.type)
        assertNotEquals(at, caption.first.name, caption.second.name)
        assertEquals(at, "Z", caption.handed.type)
        assertEquals(at, "Z", caption.offered.type)
        assertEquals(at, comments.original.type, caption.state.type)
        assertSame(at, comments.original, caption.original)
        assertEquals(at, listOf(caption.caption.type), caption.translate.parameterTypes.map(Any::toString))
        assertEquals("$at: its actions are what the call is declared on", caption.delegate.type, caption.translate.definingClass)
        assertEquals(at, "V", caption.translate.returnType)
        assertNotEquals("$at: not a comment row", comments.row, caption.row)
        assertNotEquals("$at: its caption isn't a comment", comments.comment.type, caption.caption.type)
    }

    /**
     * Whether one of [header]'s methods picks [caption]'s first string when the state isn't
     * SHOW_TRANSLATION: a read of the state, of SHOW_TRANSLATION, an if-ne, and the first string
     * read where it lands.
     */
    private fun shows(header: ClassDef, caption: CaptionRow): Boolean = header.methods.any { method ->
        val code = method.implementation?.instructions?.toList() ?: return@any false
        val offsets = code.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
        (0 until code.size - 2).any { at ->
            code[at].opcode == Opcode.IGET_OBJECT && code[at].field() == caption.state.toString() &&
                code[at + 1].opcode == Opcode.SGET_OBJECT && code[at + 1].field() == caption.translated.toString() &&
                code[at + 2].opcode == Opcode.IF_NE &&
                code.getOrNull(offsets.indexOf(offsets[at + 2] + (code[at + 2] as OffsetInstruction).codeOffset))?.let {
                    it.opcode == Opcode.IGET_OBJECT && it.field() == caption.first.toString()
                } == true
        }
    }

    /**
     * The screen logging a tap on a caption's See translation, the interfaces declaring it, and every
     * class with code asking it through one of them.
     */
    private fun captionTaps(bundle: File): List<ClassDef> {
        val screens = FixtureDex.classesLoadingAny(bundle, setOf(CAPTION_TAP))
        val faces = FixtureDex.classes(bundle, screens.flatMap { it.interfaces }.toSet())
        val taps = screens.flatMap { it.methods }.filter { method ->
            method.returnType == "V" && method.parameterTypes.size == 1 && method.implementation?.instructions?.any { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == CAPTION_TAP
            } == true
        }.mapTo(HashSet()) { "${it.name}(${it.parameterTypes.joinToString("")})V" }
        val wanted = faces.keys.flatMapTo(HashSet()) { face -> taps.map { "$face->$it" } }
        val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in faces.keys } }) { method ->
            method.implementation?.instructions?.any { it.method() in wanted } == true
        }.mapTo(HashSet()) { it.definingClass }
        return screens + faces.values + FixtureDex.classes(bundle, callers).values
    }

    /** Every class with code reading or writing a field of [types] or one they declare. */
    private fun touching(bundle: File, types: Set<String>): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.stringSection.none { it in types }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in found) continue
                val touches = classDef.methods.any { method ->
                    method.implementation?.instructions?.any { instruction ->
                        val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
                        field != null && (field.type in types || field.definingClass in types)
                    } == true
                }
                if (touches) found[classDef.type] = ImmutableClassDef.of(classDef)
            }
        }
        return found.values.toList()
    }

    /** Whether this is a static (Integer)int that loads SHOW_TRANSLATION, the way 459's hash of a numbered state does. */
    private fun Method.namesStates(): Boolean = AccessFlags.STATIC.isSet(accessFlags) && returnType == "I" &&
        parameterTypes.map(Any::toString) == listOf(integerType) && implementation?.instructions?.any { instruction ->
            (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO) &&
                ((instruction as ReferenceInstruction).reference as StringReference).string == SHOW_TRANSLATION
        } == true

    /** Every class with code calling one of [namers]. */
    private fun hashing(bundle: File, namers: List<Method>): List<ClassDef> {
        if (namers.isEmpty()) return emptyList()
        val wanted = namers.mapTo(HashSet()) { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val owners = namers.mapTo(HashSet()) { it.definingClass }
        val found = LinkedHashMap<String, ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.stringSection.none { it in owners }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in found) continue
                val calls = classDef.methods.any { method ->
                    method.implementation?.instructions?.any { it.opcode == Opcode.INVOKE_STATIC && it.method() in wanted } == true
                }
                if (calls) found[classDef.type] = ImmutableClassDef.of(classDef)
            }
        }
        return found.values.toList()
    }

    private fun Method.sameSignature(other: Method) = name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun Instruction.field(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.toString()

    private fun Instruction.method(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    /** The opcode and what it names; a goto the insert pushed out of reach widens, so every goto reads as one. */
    private fun Instruction.text(): String {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        return "$kind ${(this as? ReferenceInstruction)?.reference}"
    }

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
