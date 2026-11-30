/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keep the reel above other sheets (#939): the Likes and plays, Share sheet and More menu hooks and the filled stubs, on each build. */
class ReelAboveSheetsHookTest {
    private val hooks = listOf(CHROME_HIDING, LIKES_OPENING, MORE_OPENING, SHARE_STARTING, SHARE_ROUTE, SHARE_OPENING)
    private val stubs = listOf(
        "viewerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "pinnerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "listenerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "tapOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "builderOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "moreChromeOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "moreBuilderOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "shareChromeOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "sheetListener(Ljava/lang/Object;)Ljava/lang/Object;",
        "pinBuilder(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;F)V",
        "addListener(Ljava/lang/Object;Ljava/lang/Object;)V",
        "isLikes(Ljava/lang/Object;)I",
    )
    private val readers = listOf("viewerOf", "pinnerOf", "listenerOf", "tapOf", "builderOf", "moreChromeOf", "moreBuilderOf", "shareChromeOf", "sheetListener")

    /** Every hook the patch writes is in the ReelAboveSheets the bundle ships, public and static, and so is every stub. */
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_ABOVE_SHEETS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (signature in hooks.map { it.substringAfter("->") } + stubs) {
            assertTrue("$signature is not in the extension: $declared", signature in declared)
        }
    }

    @Test
    fun eachDeclaredBuildGetsEverySheet() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildGetsEverySheetToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    /** A build whose More helper doesn't fit keeps Likes and plays and the Share sheet, and says which sheet stayed out. */
    @Test
    fun aMoreHelperThatDoesntFitLeavesTheOtherSheets() {
        val context = PatchContexts.of(without(bundle(), LONG_PRESS_MENU))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.more)
        assertNotNull(found.share)
        assertNotNull(found.pins)
        assertNotNull(found.likes)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for the More menu."))
        context.reelAboveSheets(found)
        for (stub in listOf("moreChromeOf", "moreBuilderOf")) {
            assertEquals("the $stub stub stays empty", listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), context.stub(stub).map { it.opcode })
        }
        assertEquals(1, context.code(found.share!!.opener).count { it.referenceText() == SHARE_OPENING })
    }

    /** Without the comments recipe no sheet goes in, and nothing throws. */
    @Test
    fun noCommentsRecipeLeavesEverySheet() {
        val context = PatchContexts.of(without(bundle(), COMMENTS_FACTORY))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.pins)
        assertNull(found.likes)
        assertNull(found.share)
        assertNull(found.more)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for any sheet."))
        context.reelAboveSheets(found)
        assertEquals("the stubs stay empty", listOf(Opcode.RETURN_VOID), context.stub("pinBuilder").map { it.opcode })
    }

    /** Without the Reels share opener nothing of the switch goes in, and nothing throws. */
    @Test
    fun noShareOpenerLeavesEverySheet() {
        val context = PatchContexts.of(without(bundle(), SHARE_ARGUMENT))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.share)
        assertNull(found.pins)
        assertNull(found.likes)
        assertNull(found.more)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for any sheet."))
        context.reelAboveSheets(found)
    }

    /** A call something moved between the find and the change gets no hook, and the other sheets' hooks still go in. */
    @Test
    fun aCallThatMovedGetsNoHook() {
        val context = PatchContexts.of(gather(bundle()))
        val found = context.findReelAboveSheets()
        val presenter = found.likes!!.show.method
        val opener = found.share!!.opener
        for (moved in listOf(presenter, opener)) {
            context.mutableClassDefBy(moved.definingClass).methods.single { it.sameAs(moved) }.addInstructions(0, "nop")
        }
        val warnings = PatchLogCapture.warnings { context.reelAboveSheets(found) }
        assertEquals(warnings.toString(), 3, warnings.size)
        assertTrue(warnings.toString(), warnings.all { it.startsWith("$SHEETS_SWITCH: ") && it.contains("moved in") })
        val movedPresenter = context.code(presenter)
        assertTrue("no hook in the presenter", movedPresenter.none { it.referenceText() in setOf(CHROME_HIDING, LIKES_OPENING) })
        val movedOpener = context.code(opener)
        assertTrue("no hook in the share opener", movedOpener.none { it.referenceText() in setOf(SHARE_STARTING, SHARE_ROUTE, SHARE_OPENING) })
        assertEquals(1, context.code(found.more!!.show.method).count { it.referenceText() == MORE_OPENING })
    }

    private fun builds(bundle: File, name: String) {
        val classes = gather(bundle)
        val context = PatchContexts.of(classes)
        val found = context.findReelAboveSheets()
        val pins = need("$name: the comments recipe and the viewer", found.pins)
        val likes = need("$name: Likes and plays", found.likes)
        val share = need("$name: the Share sheet", found.share)
        val more = need("$name: the More menu", found.more)
        val stockShare = share.opener.code()
        val stockPresenter = likes.show.method.code()
        val stockMore = more.show.method.code()

        context.reelAboveSheets(found)

        // The Share sheet: the opener handed over first, the route's answer through the extension
        // before its branch, and the built sheet and the activity right before the bottom sheet's show.
        val newShare = context.code(share.opener)
        assertEquals("$name: the share opener grew by the hooks", stockShare.counted() + 4, newShare.counted())
        assertEquals("$name: the opener first", SHARE_STARTING, newShare[0].referenceText())
        assertEquals("$name: as a range", Opcode.INVOKE_STATIC_RANGE, newShare[0].opcode)
        assertEquals("$name: of the opener's own parameter", listOf(parameterRegister(share.opener)), newShare[0].registers())
        assertEquals("$name: then the opener's first instruction", stockShare[0].opcode, newShare[1].opcode)
        val route = newShare.indices.single { newShare[it].referenceText() == SHARE_ROUTE }
        val answer = newShare[route].registers().single()
        assertEquals("$name: right after the answer", Opcode.MOVE_RESULT, newShare[route - 1].opcode)
        assertEquals("$name: of the answer's register", answer, (newShare[route - 1] as OneRegisterInstruction).registerA)
        assertTrue("$name: of a static check", newShare[route - 2].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE))
        assertEquals("$name: answering Z", "Z", newShare[route - 2].methodRef()!!.returnType)
        assertEquals("$name: the route's answer comes back", Opcode.MOVE_RESULT, newShare[route + 1].opcode)
        assertEquals("$name: into it", answer, (newShare[route + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: before the branch", Opcode.IF_EQZ, newShare[route + 2].opcode)
        assertEquals("$name: on it", answer, (newShare[route + 2] as OneRegisterInstruction).registerA)
        val shared = newShare.indices.single { newShare[it].referenceText() == SHARE_OPENING }
        assertTrue("$name: the route before the show", route < shared)
        val shareShow = newShare[shared + 1].methodRef()!!
        assertEquals("$name: the bottom sheet's show follows", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;"), shareShow.parameterTypes.map(Any::toString))
        assertEquals("$name: on the built sheet", pins.sheet, shareShow.definingClass)
        assertEquals("$name: with the sheet and the activity", newShare[shared + 1].registers().take(2), newShare[shared].registers())
        assertTrue("$name: then on past the other route", newShare[shared + 2].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
        // The opener's media-pinned block casts the listener and the tap handler and adds the listener as the stubs do.
        val casts = stockShare.filter { it.opcode == Opcode.CHECK_CAST }.map { ((it as ReferenceInstruction).reference as TypeReference).type }
        assertTrue("$name: the listener and tap types are the share opener's casts", pins.listenerField.type in casts && pins.tapField.type in casts)
        assertTrue("$name: the share opener adds the listener with the stubs' call", stockShare.any { it.methodRef()?.text() == pins.addListener.text() })

        // Likes and plays: the hide hook right before the presenter hides the viewer's buttons, the sheet hook right before it shows the sheet.
        val newPresenter = context.code(likes.show.method)
        assertEquals("$name: the presenter grew by the two hooks", stockPresenter.counted() + 2, newPresenter.counted())
        val hidden = newPresenter.indices.single { newPresenter[it].referenceText() == CHROME_HIDING }
        val opened = newPresenter.indices.single { newPresenter[it].referenceText() == LIKES_OPENING }
        assertTrue("$name: the hide first", hidden < opened)
        assertEquals("$name: the presenter's hide follows", pins.hide.text(), newPresenter[hidden + 1].methodRef()?.text())
        assertEquals("$name: with its own register", newPresenter[hidden + 1].registers(), newPresenter[hidden].registers())
        val show = newPresenter[opened + 1].methodRef()!!
        assertEquals("$name: the show follows", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;"), show.parameterTypes.map(Any::toString))
        assertEquals("$name: on the built sheet", pins.sheet, show.definingClass)
        assertEquals("$name: with its registers", newPresenter[opened + 1].registers(), newPresenter[opened].registers())

        // The More menu: the menu, the context and the helper, right before the helper shows the menu.
        val newMore = context.code(more.show.method)
        assertEquals("$name: the More helper grew by the hook", stockMore.counted() + 1, newMore.counted())
        val moreOpened = newMore.indices.single { newMore[it].referenceText() == MORE_OPENING }
        val moreShow = newMore[moreOpened + 1].methodRef()!!
        assertEquals("$name: the menu's show follows", more.menu, moreShow.definingClass)
        assertEquals("$name: in the helper's method answering the menu", more.menu, more.show.method.returnType)
        assertEquals("$name: of the helper", more.helper, more.show.method.definingClass)
        assertEquals("$name: taking the context", listOf("Landroid/content/Context;"), moreShow.parameterTypes.map(Any::toString))
        val handed = newMore[moreOpened].registers()
        assertEquals("$name: with the menu and the context", newMore[moreOpened + 1].registers(), handed.take(2))
        assertEquals("$name: and the helper", listOf(parameterRegister(more.show.method, more.helper)), handed.drop(2))
        val helperClass = classes.single { it.type == more.helper }
        assertTrue("$name: the helper loads the long press menu's tag", helperClass.methods.any { method ->
            method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == LONG_PRESS_MENU }
        })

        // The builder gets what the comments factory sets: four of its fields, each written in the factory's class.
        val factoryWrites = FixtureDex.classesLoading(bundle, COMMENTS_FACTORY).flatMap { it.methods }.flatMap { it.code() }
            .filter { it.opcode in setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN) }.mapNotNull { it.fieldRef()?.text() }.toSet()
        val pin = context.stub("pinBuilder")
        val written = pin.filter { it.opcode in setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_OBJECT) }.map { it.fieldRef()!! }
        assertEquals("$name: the tap handler, the listener, no dimming, the mode, the height, media-pinned", 6, written.size)
        assertTrue("$name: all on the builder", written.all { it.definingClass == pins.builder })
        assertEquals(listOf(pins.tapField.text(), pins.listenerField.text()), written.take(2).map { it.text() })
        assertEquals(listOf("Z", "I", "F", "Z"), written.drop(2).map { it.type })
        for (field in written.drop(2)) assertTrue("$name: the comments factory writes ${field.text()}", field.text() in factoryWrites)
        assertEquals("$name: the comments' mode", 3, pin.filter { it.opcode == Opcode.CONST_16 }.map { (it as NarrowLiteralInstruction).narrowLiteral }.single())
        val add = context.stub("addListener").mapNotNull { it.methodRef() }
        assertEquals("$name: the activity's container, then its add", listOf(pins.containerOf.text(), pins.addListener.text()), add.map { it.text() })
        for (stub in readers) {
            assertEquals("$name: $stub reads its argument", Opcode.CHECK_CAST, context.stub(stub).first().opcode)
        }
        fun read(stub: String): FieldReference = context.stub(stub).firstNotNullOf { it.fieldRef() }
        assertEquals("$name: the helper's viewer buttons", listOf(more.helper, pins.chrome), read("moreChromeOf").let { listOf(it.definingClass, it.type) })
        assertEquals("$name: the menu's builder", listOf(more.menu, pins.builder), read("moreBuilderOf").let { listOf(it.definingClass, it.type) })
        assertEquals("$name: the opener's viewer buttons", listOf(share.opener.definingClass, pins.chrome), read("shareChromeOf").let { listOf(it.definingClass, it.type) })
        val isLikes = context.stub("isLikes")
        assertEquals("$name: isLikes asks the list's type", Opcode.INSTANCE_OF, isLikes.first().opcode)
        assertEquals("$name: the likes list", likes.fragment, (isLikes.first() as ReferenceInstruction).reference.toString())
    }

    /** The register of [method]'s `this` when it's an instance method of [type], else of its one parameter of [type], as it starts. */
    private fun parameterRegister(method: Method, type: String = method.definingClass): Int {
        val static = AccessFlags.STATIC.isSet(method.accessFlags)
        val types = method.parameterTypes.map(Any::toString)
        val sizes = types.map { if (it == "J" || it == "D") 2 else 1 }
        val first = method.implementation!!.registerCount - sizes.sum() - (if (static) 0 else 1)
        if (!static && method.definingClass == type) return first
        val index = types.indices.single { types[it] == type }
        return first + (if (static) 0 else 1) + sizes.take(index).sum()
    }

    private fun bundle(): File =
        Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()

    /** [gather] without the classes loading [string], but the string pools, which hold the other strings too. */
    private fun without(bundle: File, string: String): List<ClassDef> {
        val pool = { method: Method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Ljava/lang/String;" && method.parameterTypes.map(Any::toString) == listOf("I")
        }
        val gone = FixtureDex.classesLoading(bundle, string).filter { classDef -> classDef.methods.none(pool) }.map { it.type }.toSet()
        assertTrue("nothing loads $string", gone.isNotEmpty())
        return gather(bundle).filter { it.type !in gone }
    }

    /**
     * The classes the patch reads: those loading its four strings, with their pools, the types their
     * code reaches, the types the sheet presenter's code reaches (the built sheet and the viewer's
     * buttons), those classes' fields' types (the viewer the buttons keep), the answers of those
     * classes' static getters taking themselves (the viewer's media-pinned helper), and the extension.
     * Only the default build's are kept between tests, so one build's classes are in the heap at a time
     * with the build under test.
     */
    private fun gather(bundle: File): List<ClassDef> =
        if (bundle == bundle()) gathered.getOrPut(bundle.path) { collect(bundle) } else collect(bundle)

    private fun collect(bundle: File): List<ClassDef> {
        val have = LinkedHashMap<String, ClassDef>()
        FixtureDex.classesLoadingAny(bundle, setOf(SHARE_ARGUMENT, COMMENTS_FACTORY, LIKES_ARGUMENT, LONG_PRESS_MENU)).forEach { have[it.type] = it }
        fun add(types: Set<String>): List<ClassDef> {
            have.putAll(FixtureDex.classes(bundle, types.filter { it.startsWith("L") }.toSet() - have.keys))
            return types.mapNotNull { have[it] }
        }
        val reached = add(have.values.flatMap { it.reached() }.toSet())
        val presenters = reached.filter { classDef ->
            classDef.methods.any { it.returnType == "V" && it.parameterTypes.map(Any::toString) == PRESENTER_SHAPE }
        }
        val behind = add(presenters.flatMap { it.reached() }.toSet())
        val held = add(behind.flatMap { classDef -> classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type } }.toSet())
        add(held.flatMap { classDef ->
            classDef.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(classDef.type) }
                .map { it.returnType }
        }.toSet())
        have.remove(REEL_ABOVE_SHEETS)
        return have.values.toList() + ExtensionDex.classDef(REEL_ABOVE_SHEETS)
    }

    private fun ClassDef.reached(): Set<String> = methods.flatMap { it.code() }.flatMap { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is MethodReference -> listOf(reference.definingClass, reference.returnType) + reference.parameterTypes.map(Any::toString)
            is FieldReference -> listOf(reference.definingClass, reference.type)
            is TypeReference -> listOf(reference.type)
            else -> emptyList()
        }
    }.filter { it.startsWith("L") }.toSet()

    private fun BytecodePatchContext.code(method: Method): List<Instruction> =
        mutableClassDefBy(method.definingClass).methods.single { it.sameAs(method) }.code()

    private fun BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(REEL_ABOVE_SHEETS).methods.single { it.name == name }.code()

    private fun Method.sameAs(other: Method): Boolean =
        name == other.name && returnType == other.returnType && parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    /** The instructions but the payload alignment nops, which shift when code goes in. */
    private fun List<Instruction>.counted(): Int = count { it.opcode != Opcode.NOP }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        if (it is FieldReference) it.text() else it.toString()
    }

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun FieldReference.text(): String = "$definingClass->$name:$type"

    private fun <T : Any> need(what: String, value: T?): T {
        org.junit.Assert.assertNotNull(what, value)
        return value!!
    }

    private companion object {
        val PRESENTER_SHAPE = listOf(
            "Landroid/view/View;", "Landroidx/fragment/app/Fragment;", "Ljava/lang/CharSequence;", "Ljava/lang/String;",
            "Ljava/util/List;", "Lkotlin/jvm/functions/Function0;", "Z",
        )
        val gathered = HashMap<String, List<ClassDef>>()
    }
}
