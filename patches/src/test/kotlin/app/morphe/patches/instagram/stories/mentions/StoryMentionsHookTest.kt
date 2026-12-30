/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.mentions

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.IMAGE_URL
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.download.PROFILE_PICTURE_INFO
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.misc.extension.NAMED_USER_CACHE
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
import app.morphe.patches.instagram.misc.extension.heldFieldIn
import app.morphe.patches.instagram.download.accountBridges
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.reels.profiletabbar.ACTIVITY
import app.morphe.patches.instagram.reels.profiletabbar.FRAGMENT
import app.morphe.patches.instagram.reels.profiletabbar.LAUNCH_CONFIG
import app.morphe.patches.instagram.reels.profiletabbar.SESSION
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.time.STORY_ITEM
import app.morphe.patches.instagram.stories.zoom.PAUSE_MARK
import app.morphe.patches.instagram.stories.zoom.RESUME_MARK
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
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * See who a story mentions: the story binder hands the page and its story to StoryMentions.bind
 * right after putting the story into the page, and the five stubs read the page's media view, the
 * story's Media, its mentions, each mention's account and the account's full name. A build where
 * any of it isn't there once fails the patch before anything changes.
 */
class StoryMentionsHookTest {
    private val page = "Lfixture/StoryPage;"
    private val mention = "Lfixture/MentionSticker;"
    private val shared = "Lfixture/MentionHolder;"
    private val otherShared = "Lfixture/MentionHolderToo;"
    private val reelBinder = "Lfixture/ReelBinder;"
    private val storyKind = "Lfixture/StoryKind;"
    private val mediaFields = "Lfixture/MediaFields;"
    private val userFields = "Lfixture/UserFields;"
    private val string = "Ljava/lang/String;"
    private val public = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, vararg code: Instruction) =
        ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
            ImmutableMethodImplementation(registers, code.toList(), null, null),
        )

    private fun field(owner: String, name: String, type: String, flags: Int = AccessFlags.PUBLIC.value) =
        ImmutableField(owner, name, type, flags, null, null, null)

    private fun type(
        owner: String, fields: List<ImmutableField> = emptyList(), methods: List<Method> = emptyList(),
        flags: Int = AccessFlags.PUBLIC.value, interfaces: List<String>? = null,
    ) = ImmutableClassDef(owner, flags, "Ljava/lang/Object;", interfaces, null, null, fields, methods)

    /** An interface of [name] declaring one abstract no-arg getter of the account. */
    private fun holder(name: String, getter: String, flags: Int) = type(
        name, methods = listOf(ImmutableMethod(name, getter, emptyList(), USER, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null)),
        flags = flags,
    )

    /** One case of a held model's refresh: the field's [key], the holder's field [name] for it, its [type] and the classes it names. */
    private class Held(val key: String, val name: String, val type: String, val classes: List<String> = emptyList())

    /**
     * A model as 460 keeps it, with no getter per field: its [holderField] holds the [holder] object
     * the fields sit in, and its static [refresh] copies each of [fields] out of the tree in
     * [treeField] into that object, one case each, a list's case naming the tree class it asks for
     * (LX/06xt;->A09 names LX/09p6; for reel_mentions and writes LX/09a3;->A8z on 386614099).
     */
    private fun heldModel(
        model: String, holder: String, holderField: String, treeField: String, refresh: String, fields: List<Held>, flags: Int,
    ): ClassDef {
        val cases = fields.joinToString("\n") { held ->
            val ask = if (held.type == "Ljava/util/List;") {
                "invoke-virtual { v1, v2, v3 }, $LIVE_TREE->getOptionalTreeListByHashCode(ILjava/lang/Class;)Ljava/util/List;"
            } else {
                "invoke-virtual { v1, v2 }, $LIVE_TREE->getOptionalStringValueByHashCode(I)Ljava/lang/String;"
            }
            (
                listOf("iget-object v0, p0, $model->$holderField:$holder", "iget-object v1, p0, $model->$treeField:$LIVE_TREE", "const v2, ${held.key.hashCode()}") +
                    held.classes.mapIndexed { index, named -> "const-class v${3 + index}, $named" } +
                    listOf(ask, "move-result-object v1", "iput-object v1, v0, $holder->${held.name}:${held.type}")
                ).joinToString("\n")
        }
        return type(
            model, listOf(field(model, holderField, holder), field(model, treeField, LIVE_TREE)),
            listOf(smali(model, refresh, listOf(model, "[I"), "V", public or AccessFlags.STATIC.value, 7, "$cases\nreturn-void")),
            flags = flags,
        )
    }

    /**
     * The story binder as 460 has it, one static method (LX/0Il2;->A02 on 386614099): it loads the
     * trace name, reads the story's kind but not its Media, and puts the story into the page. Its
     * locals in v0 and v1, then the page and the story.
     */
    private fun binder(puts: Int = 1): ClassDef {
        val code = listOf(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(BIND_MEDIA)),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, 3, ImmutableFieldReference(STORY_ITEM, "A1F", storyKind)),
        ) + List(puts) {
            ImmutableInstruction22c(Opcode.IPUT_OBJECT, 3, 2, ImmutableFieldReference(page, "A03", STORY_ITEM))
        } + ImmutableInstruction10x(Opcode.RETURN_VOID)
        return type(
            reelBinder,
            methods = listOf(method(reelBinder, "A02", listOf(page, STORY_ITEM), "V", public or AccessFlags.STATIC.value, 4, *code.toTypedArray())),
        )
    }

    /**
     * Stand-ins shaped like 386614099's: the one binder, the page, the story item with its two Media
     * fields and one getter per field in [itemGetters] (A0F and CXb there, both answering A1D),
     * Media and the account holding their fields, the mention's tree class and its interfaces.
     * [closed] names the parts made package-private: item, media, holder or user. [leftOut] names
     * a held field left out of its model: mentions or fullName.
     */
    private fun standIns(
        puts: Int = 1,
        mentionTypes: List<String> = listOf(mention),
        viewFlags: Int = AccessFlags.PUBLIC.value,
        binders: Boolean = true,
        closed: Set<String> = emptySet(),
        interfaces: List<String> = listOf(shared),
        itemGetters: List<String> = listOf("A1D", "A1D"),
        leftOut: String? = null,
    ): List<ClassDef> {
        fun flags(part: String, open: Int) = if (part in closed) open and AccessFlags.PUBLIC.value.inv() else open
        val getters = itemGetters.mapIndexed { index, held ->
            method(
                STORY_ITEM, "A0$index", emptyList(), MEDIA, public, 2,
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 1, ImmutableFieldReference(STORY_ITEM, held, MEDIA)),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            )
        }
        val mediaHolds = listOfNotNull(
            Held(REEL_MENTIONS, "A8z", "Ljava/util/List;", mentionTypes).takeIf { leftOut != "mentions" },
            Held("carousel_media", "A2p", "Ljava/util/List;", listOf("Lfixture/CarouselItem;")),
        )
        val userHolds = listOfNotNull(Held(FULL_NAME, "A6l", string).takeIf { leftOut != "fullName" }, Held("username", "A7R", string))
        return listOfNotNull(
            binder(puts = puts).takeIf { binders },
            type(page, listOf(field(page, "A1Y", REEL_VIEW_GROUP, viewFlags), field(page, "A03", STORY_ITEM)), flags = public),
            type(
                STORY_ITEM,
                listOf(field(STORY_ITEM, "A08", MEDIA), field(STORY_ITEM, "A1D", MEDIA, public), field(STORY_ITEM, "A1F", storyKind, public)),
                getters,
                flags = flags("item", public),
            ),
            heldModel(MEDIA, mediaFields, "A09", "A0A", "A09", mediaHolds, flags("media", public)),
            type(mention, methods = listOf(
                method(mention, "Dqh", emptyList(), USER, public, 1, ImmutableInstruction21c(Opcode.CONST_CLASS, 0, ImmutableTypeReference(USER)), ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
                method(mention, "A00", emptyList(), USER, public or AccessFlags.STATIC.value, 1, ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
            ), flags = public, interfaces = interfaces),
            holder(shared, "Dqh", flags("holder", AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value)),
            holder(otherShared, "Dqi", AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value),
            heldModel(USER, userFields, "A08", "A06", "A06", userHolds, flags("user", public)),
            ExtensionDex.classDef(STORY_MENTIONS),
        )
    }

    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_MENTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})" }
        assertTrue("bind is not in the extension: $declared", BIND.substringAfter("->").substringBefore(")") + ")" in declared)
        assertTrue("touch is not in the extension: $declared", PILL_TOUCH.substringAfter("->").substringBefore(")") + ")" in declared)
        for (stub in STUBS) assertTrue("$stub is not in the extension: $declared", "$stub(Ljava/lang/Object;)" in declared)
        for (hook in listOf(VIEWER_SHOWN, HOLDS_STORY)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->").substringBefore(")") + ")" in declared)
        }
        val stubs = ExtensionDex.classDef(STORY_MENTIONS).methods
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("openInApp is not in the extension: $stubs", OPEN_IN_APP in stubs)
        for ((stub, count) in HOLD_STUBS) {
            assertTrue("$stub is not in the extension: $declared", "$stub(${"Ljava/lang/Object;".repeat(count)})" in declared)
        }
    }

    /**
     * The story viewer: its static pause and resume loading their marks, and its own onResume. The
     * resume has [resumeLocals] locals, [jumpsBack] branches back onto its first instruction, and
     * [closed] names what's made package-private: viewer, pause or resume.
     */
    private fun viewer(resumeLocals: Int = 5, onResume: Boolean = true, jumpsBack: Boolean = false, closed: Set<String> = emptySet()): ClassDef {
        fun flags(part: String, open: Int) = if (part in closed) open and AccessFlags.PUBLIC.value.inv() else open
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        // With no local the mark goes in the reason's register.
        val mark = if (resumeLocals > 0) 0 else 1
        val resume = listOfNotNull(
            ImmutableInstruction21c(Opcode.CONST_STRING, mark, ImmutableStringReference(RESUME_MARK)),
            ImmutableInstruction21t(Opcode.IF_EQZ, resumeLocals + 2, -2).takeIf { jumpsBack },
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        return type(
            STORY_VIEWER,
            methods = listOfNotNull(
                method(
                    STORY_VIEWER, "A18", listOf(STORY_VIEWER, string), "V", flags("pause", static), 3,
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(PAUSE_MARK)),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ),
                method(STORY_VIEWER, "A19", listOf(STORY_VIEWER, string, "Z"), "V", flags("resume", static), resumeLocals + 3, *resume.toTypedArray()),
                method(STORY_VIEWER, "onResume", emptyList(), "V", AccessFlags.PUBLIC.value, 1, ImmutableInstruction10x(Opcode.RETURN_VOID))
                    .takeIf { onResume },
            ),
            flags = flags("viewer", public),
        )
    }

    /**
     * #403: the viewer's onResume says which viewer shows, its resume asks first whether a list
     * holds that viewer's story and returns when one does, and the stubs pause through the viewer's
     * pause and play through its resume the way lifting a finger does.
     */
    @Test
    fun theListHoldsTheStoryThroughTheViewersOwnPauseAndResume() {
        val context = PatchContexts.of(standIns() + viewer())
        hookStoryHold(findStoryHold(), storyHoldStubs())

        val methods = context.mutableClassDefBy(STORY_VIEWER).methods
        val shown = methods.single { it.name == "onResume" }.instructions()
        assertEquals(VIEWER_SHOWN, shown[0].referenceText())
        assertEquals("the viewer itself", listOf(0, 1), (shown[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals(Opcode.RETURN_VOID, shown[1].opcode)

        val resume = methods.single { it.name == "A19" }.instructions()
        assertEquals(HOLDS_STORY, resume[0].referenceText())
        assertEquals("the viewer", listOf(5, 1), (resume[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals(Opcode.MOVE_RESULT, resume[1].opcode)
        assertEquals("into a local", 0, (resume[1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_EQZ, resume[2].opcode)
        assertEquals("a no plays the story as Instagram asked", 4, (resume[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("a yes keeps it held", Opcode.RETURN_VOID, resume[3].opcode)
        assertEquals(Opcode.CONST_STRING, resume[4].opcode)

        val held = context.stub("holdStory")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.CONST_STRING, Opcode.INVOKE_STATIC, Opcode.RETURN_VOID), held.take(4).map { it.opcode })
        assertEquals(STORY_VIEWER, ((held[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals(HOLD_REASON, ((held[1] as ReferenceInstruction).reference as StringReference).string)
        assertEquals("$STORY_VIEWER->A18($STORY_VIEWER$string)V", held[2].referenceText())
        val played = context.stub("playStory")
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.CONST_STRING, Opcode.CONST_4, Opcode.INVOKE_STATIC, Opcode.RETURN_VOID),
            played.take(5).map { it.opcode },
        )
        assertEquals("resume", ((played[1] as ReferenceInstruction).reference as StringReference).string)
        assertEquals("with true", 1, (played[2] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$STORY_VIEWER->A19($STORY_VIEWER${string}Z)V", played[3].referenceText())
    }

    @Test
    fun noViewerFailsTheHold() = refuses("no $STORY_VIEWER loads") { PatchContexts.of(standIns()).let { _ -> findStoryHold() } }

    @Test
    fun aResumeWithNoLocalFailsTheHold() =
        refuses("no local register for the hold's answer") { PatchContexts.of(standIns() + viewer(resumeLocals = 0)).let { _ -> findStoryHold() } }

    @Test
    fun aResumeJumpingBackToItsStartFailsTheHold() =
        refuses("jumps back to its first instruction") { PatchContexts.of(standIns() + viewer(jumpsBack = true)).let { _ -> findStoryHold() } }

    @Test
    fun aViewerWithoutItsOwnOnResumeFailsTheHold() =
        refuses("has no onResume() of its own") { PatchContexts.of(standIns() + viewer(onResume = false)).let { _ -> findStoryHold() } }

    /** The stubs cast to the viewer and call its pause and resume from the extension's package. */
    @Test
    fun whatTheHoldsStubsCantReachFailsTheHold() {
        for ((part, named) in mapOf("viewer" to STORY_VIEWER, "pause" to "$STORY_VIEWER->A18", "resume" to "$STORY_VIEWER->A19")) {
            refuses("$named isn't public") { PatchContexts.of(standIns() + viewer(closed = setOf(part))).let { _ -> findStoryHold() } }
        }
    }

    @Test
    fun aHoldRefusalChangesNothing() {
        val built = standIns() + viewer(onResume = false)
        val context = PatchContexts.of(built)
        val before = built.associate { it.type to it.methods.sumOf { m -> m.instructions().size } }
        assertThrows(PatchException::class.java) { findStoryHold() }
        val after = built.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.instructions().size } }
        assertEquals(before, after)
    }

    /**
     * The binder calls bind right after the put, with the page and the story, and each stub reads its
     * part: the story's Media from the field its getters answer, and the mentions and the name
     * through the getters the patch writes, which read Media's and the account's holders.
     */
    @Test
    fun theBinderHandsThePageAndStoryOver() {
        val context = PatchContexts.of(standIns())

        val found = findStoryMentions()
        storyMentionStubs().fill(found)
        hookStoryBinds(found)

        assertEquals(1, found.binds.size)
        val code = context.mutableClassDefBy(reelBinder).methods.single().instructions()
        val put = code.indexOfFirst { it.opcode == Opcode.IPUT_OBJECT }
        val call = code[put + 1]
        assertEquals("the call after the put", BIND, ((call as ReferenceInstruction).reference as MethodReference).toString())
        val registers = code[put] as TwoRegisterInstruction
        assertEquals("the page", registers.registerB, (call as FiveRegisterInstruction).registerC)
        assertEquals("the story", registers.registerA, call.registerD)
        assertEquals("one call", 1, code.count { it.referenceText() == BIND })

        val mentions = "$HELD_GETTER_PREFIX$REEL_MENTIONS"
        val fullName = "$HELD_GETTER_PREFIX$FULL_NAME"
        assertEquals("$page->A1Y:$REEL_VIEW_GROUP", context.stub("itemView")[1].referenceText())
        assertEquals("$STORY_ITEM->A1D:$MEDIA", context.stub("media")[1].referenceText())
        assertEquals("$MEDIA->$mentions()Ljava/util/List;", context.stub("mentions")[1].referenceText())
        assertEquals("$shared->Dqh()$USER", context.stub("mentionUser")[1].referenceText())
        assertEquals(Opcode.INVOKE_INTERFACE, context.stub("mentionUser")[1].opcode)
        assertEquals(shared, ((context.stub("mentionUser")[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$USER->$fullName()Ljava/lang/String;", context.stub("fullName")[1].referenceText())
        assertEquals(
            listOf("$MEDIA->A09:$mediaFields", "$mediaFields->A8z:Ljava/util/List;"),
            context.mutableClassDefBy(MEDIA).methods.single { it.name == mentions }.instructions().mapNotNull { it.referenceText() },
        )
        assertEquals(
            listOf("$USER->A08:$userFields", "$userFields->A6l:$string"),
            context.mutableClassDefBy(USER).methods.single { it.name == fullName }.instructions().mapNotNull { it.referenceText() },
        )
        for (name in STUBS) {
            val code = context.stub(name)
            assertEquals("$name casts first", Opcode.CHECK_CAST, code[0].opcode)
            assertTrue("$name returns what it read", code.take(4).any { it.opcode == Opcode.RETURN_OBJECT })
        }
    }

    /**
     * IgFragmentActivity with its own dispatchTouchEvent: [locals] locals, then the activity and the
     * event. It loads its trace name and answers false, after Tap to play's call when [tapClock].
     */
    private fun activity(locals: Int = 7, tapClock: Boolean = false): ClassDef {
        val self = locals
        val answer = if (locals > 0) 0 else self
        val code = listOfNotNull(
            ImmutableInstruction3rc(
                Opcode.INVOKE_STATIC_RANGE, self, 2,
                ImmutableMethodReference(TAP_CLOCK.substringBefore("->"), "touch", listOf("Landroid/app/Activity;", "Landroid/view/MotionEvent;"), "V"),
            ).takeIf { tapClock },
            ImmutableInstruction21c(Opcode.CONST_STRING, answer, ImmutableStringReference("dispatchTouchEvent")),
            ImmutableInstruction11n(Opcode.CONST_4, answer, 0),
            ImmutableInstruction11x(Opcode.RETURN, answer),
        )
        return ImmutableClassDef(
            FRAGMENT_ACTIVITY, AccessFlags.PUBLIC.value, "Landroidx/appcompat/app/AppCompatActivity;", null, null, null, null,
            listOf(method(FRAGMENT_ACTIVITY, "dispatchTouchEvent", listOf("Landroid/view/MotionEvent;"), "Z", AccessFlags.PUBLIC.value, locals + 2, *code.toTypedArray())),
        )
    }

    /**
     * The activity hands each touch to the pill's hook first thing, answers true when it says so,
     * and otherwise runs on from its own first instruction, with the answer in its first local.
     */
    @Test
    fun aTapOnThePillIsCaughtFirstThingInTheActivity() {
        val context = PatchContexts.of(standIns() + activity())
        val touch = findPillTouch()
        hookPillTouch(touch)

        val code = touch.implementation!!.instructions.toList()
        assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals(PILL_TOUCH, code[0].referenceText())
        assertEquals("this and the event", listOf(7, 2), (code[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals(Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals(0, (code[1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_EQZ, code[2].opcode)
        assertEquals("the branch goes to Instagram's own first instruction", 4, (code[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals(Opcode.RETURN, code[3].opcode)
        assertEquals(0, (code[3] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.CONST_STRING, code[4].opcode)
    }

    /** Tap to play's call stays first, since its contract holds it there, and the pill's comes right after. */
    @Test
    fun withTapToPlaysHookInThePillsGoesRightAfterIt() {
        val context = PatchContexts.of(standIns() + activity(tapClock = true))
        val touch = findPillTouch()
        hookPillTouch(touch)

        val code = touch.implementation!!.instructions.toList()
        assertEquals(TAP_CLOCK, code[0].referenceText())
        assertEquals(PILL_TOUCH, code[1].referenceText())
        assertEquals("the branch goes past both hooks", 5, (code[3] as BuilderOffsetInstruction).target.location.index)
        assertEquals(Opcode.CONST_STRING, code[5].opcode)
    }

    @Test
    fun anActivityWithNoLocalFailsThePatch() = refuses("no local register") {
        PatchContexts.of(standIns() + activity(locals = 0)).let { _ -> findPillTouch() }
    }

    @Test
    fun noActivityFailsThePatch() = refuses("this build has no") {
        PatchContexts.of(standIns()).let { _ -> findPillTouch() }
    }

    @Test
    fun noBinderFailsThePatch() = refuses("no method loads") { PatchContexts.of(standIns(binders = false)).let { _ -> findStoryMentions() } }

    @Test
    fun aBinderPuttingTheStoryTwiceFailsThePatch() = refuses("found 2") { PatchContexts.of(standIns(puts = 2)).let { _ -> findStoryMentions() } }

    @Test
    fun aStoryWhoseGettersAnswerTwoMediaFailsThePatch() = refuses("to read one Media field of $STORY_ITEM, found 2") {
        PatchContexts.of(standIns(itemGetters = listOf("A1D", "A08"))).let { _ -> findStoryMentions() }
    }

    @Test
    fun aStoryWhoseMediaNothingReadsFailsThePatch() = refuses("to read one Media field of $STORY_ITEM, found 0") {
        PatchContexts.of(standIns(itemGetters = emptyList())).let { _ -> findStoryMentions() }
    }

    @Test
    fun aMediaNotHoldingTheMentionsFailsThePatch() = refuses("expected $MEDIA to hold $REEL_MENTIONS as a list") {
        PatchContexts.of(standIns(leftOut = "mentions")).let { _ -> findStoryMentions() }
    }

    @Test
    fun anAccountNotHoldingItsNameFailsThePatch() = refuses("expected $USER to hold $FULL_NAME as a String") {
        PatchContexts.of(standIns(leftOut = "fullName")).let { _ -> findStoryMentions() }
    }

    @Test
    fun mentionsOfTwoTypesFailThePatch() =
        refuses("one type of mention, found 2") { PatchContexts.of(standIns(mentionTypes = listOf(mention, USER))).let { _ -> findStoryMentions() } }

    @Test
    fun aMentionWithNoSharedInterfaceFailsThePatch() =
        refuses("found 0") { PatchContexts.of(standIns(interfaces = emptyList())).let { _ -> findStoryMentions() } }

    @Test
    fun aMentionWithTwoSharedInterfacesFailsThePatch() =
        refuses("found 2") { PatchContexts.of(standIns(interfaces = listOf(shared, otherShared))).let { _ -> findStoryMentions() } }

    @Test
    fun aPrivateMediaViewFailsThePatch() =
        refuses("isn't public") { PatchContexts.of(standIns(viewFlags = AccessFlags.PRIVATE.value)).let { _ -> findStoryMentions() } }

    /** Every type a stub casts to and every getter it calls is reached from the extension's package. */
    @Test
    fun whatTheStubsCantReachFailsThePatch() {
        for ((part, named) in mapOf("item" to STORY_ITEM, "media" to MEDIA, "holder" to shared, "user" to USER)) {
            refuses("$named isn't public") { PatchContexts.of(standIns(closed = setOf(part))).let { _ -> findStoryMentions() } }
        }
    }

    /** A refusal leaves every class as it was, since everything is found before anything changes. */
    @Test
    fun aRefusalChangesNothing() {
        val built = standIns(puts = 2)
        val context = PatchContexts.of(built)
        val before = built.associate { it.type to it.methods.sumOf { m -> m.instructions().size } }
        assertThrows(PatchException::class.java) { findStoryMentions() }
        val after = built.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.instructions().size } }
        assertEquals(before, after)
    }

    /**
     * In each declared build, the binder holding the trace name is found and hooked once, the
     * stubs are filled, the account's picture bridges are written and the activity hands each
     * touch to the pill's hook first thing.
     */
    @Test
    fun eachDeclaredBuildHooksItsBinder() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        run {
            for (bundle in bundles) {
                val MEDIA = FixtureDex.models(bundle).media
                val USER = FixtureDex.models(bundle).user
                // The binder and any string pool holding the name.
                val binders = FixtureDex.classesLoading(bundle, BIND_MEDIA)
                val pages = binders.flatMap { it.methods }.flatMap { it.instructions() }
                    .filter { it.opcode == Opcode.IPUT_OBJECT }
                    .mapNotNull { ((it as ReferenceInstruction).reference as FieldReference).takeIf { f -> f.type == STORY_ITEM }?.definingClass }
                    .toSet()
                val models = FixtureDex.classes(bundle, pages + setOf(STORY_ITEM, MEDIA, USER, PROFILE_PICTURE_INFO, IMAGE_URL, FRAGMENT_ACTIVITY))
                // Media holds the list, and names its type in the refresh's case asking the tree for it.
                val held = heldFieldIn(models.getValue(MEDIA), REEL_MENTIONS, FixtureDex.holders(bundle))
                assertTrue("${buildOf(bundle)}: Media holds $REEL_MENTIONS", held != null)
                val mentionTypes = held!!.refresh.instructions().subList(held.keyIndex, held.writeIndex)
                    .filter { it.opcode == Opcode.CONST_CLASS }
                    .map { ((it as ReferenceInstruction).reference as TypeReference).type }
                    .toSet()
                val mentionClasses = FixtureDex.classes(bundle, mentionTypes)
                val holders = FixtureDex.classes(bundle, mentionClasses.values.flatMap { it.interfaces }.toSet())
                // The story viewer, whose pause and resume hold the story under the list, and the pools they ask.
                val viewers = FixtureDex.withStringPools(
                    bundle, listOf(PAUSE_MARK, RESUME_MARK).flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type },
                )
                val classes = (binders + models.values + mentionClasses.values + holders.values + viewers +
                    ExtensionDex.classDef(STORY_MENTIONS) + ExtensionDex.classDef(INSTAGRAM_MEDIA)).distinctBy { it.type }
                val context = PatchContexts.of(classes)

                val found = findStoryMentions()
                val touch = findPillTouch()
                val stubs = storyMentionStubs()
                val hold = findStoryHold()
                val holdStubs = storyHoldStubs()
                val pictures = accountBridges(PATCH)
                val cast = { context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
                    .filter { it.instructions().firstOrNull()?.opcode == Opcode.CHECK_CAST }.map { it.name }.toSet() }
                val castBefore = cast()
                stubs.fill(found)
                pictures()
                hookStoryBinds(found)
                hookPillTouch(touch)
                hookStoryHold(hold, holdStubs)

                val viewerMethods = context.mutableClassDefBy(STORY_VIEWER).methods
                val shown = viewerMethods.single { it.name == "onResume" && it.parameterTypes.isEmpty() }.instructions()
                assertEquals("${buildOf(bundle)}: onResume says which viewer shows, first thing", VIEWER_SHOWN, shown[0].referenceText())
                val resume = viewerMethods.single {
                    it.name == hold.playback.resume.name && it.parameterTypes.map(Any::toString) == hold.playback.resume.parameterTypes.map(Any::toString)
                }.instructions()
                assertEquals("${buildOf(bundle)}: the resume asks first", HOLDS_STORY, resume[0].referenceText())
                assertEquals("${buildOf(bundle)}: Instagram's own resume after the guard", 4, (resume[2] as BuilderOffsetInstruction).target.location.index)
                assertEquals("${buildOf(bundle)}: a held story returns", Opcode.RETURN_VOID, resume[3].opcode)
                assertEquals("${buildOf(bundle)}: the hold pauses through the viewer", hold.playback.pause.name,
                    ((context.stub("holdStory")[2] as ReferenceInstruction).reference as MethodReference).name)
                assertEquals("${buildOf(bundle)}: the play resumes through it", hold.playback.resume.name,
                    ((context.stub("playStory")[3] as ReferenceInstruction).reference as MethodReference).name)

                val naming = binders.flatMap { owner -> owner.methods.map { owner.type to it } }.filter { (_, method) ->
                    method.instructions().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == BIND_MEDIA } &&
                        method.instructions().any { it.opcode == Opcode.IPUT_OBJECT && (it.referenceText() ?: "").endsWith(":$STORY_ITEM") }
                }.map { (owner, method) -> "$owner->${method.name}" }
                assertTrue("${buildOf(bundle)}: a binder", found.binds.isNotEmpty())
                assertTrue(
                    "${buildOf(bundle)}: every binder naming the trace is hooked: $naming",
                    found.binds.map { "${it.type}->${it.name}" }.containsAll(naming),
                )
                // Every 460 build has one method naming the trace, a static binder (0Il2->A02 on 386614099).
                assertEquals("${buildOf(bundle)}: one binder", 1, found.binds.size)
                val touched = touch.implementation!!.instructions.toList()
                assertEquals("${buildOf(bundle)}: the pill's hook first in dispatchTouchEvent", PILL_TOUCH, touched[0].referenceText())
                assertEquals("${buildOf(bundle)}: Instagram's own code after it", 4, (touched[2] as BuilderOffsetInstruction).target.location.index)
                for (bind in found.binds) {
                    val code = context.mutableClassDefBy(bind.type).methods.single {
                        it.name == bind.name && it.parameterTypes.map(Any::toString) == bind.parameters
                    }.instructions()
                    assertEquals("${buildOf(bundle)}: ${bind.type}->${bind.name} calls bind once", 1, code.count { it.referenceText() == BIND })
                }
                for (name in STUBS) assertEquals("${buildOf(bundle)}: $name", Opcode.CHECK_CAST, context.stub(name)[0].opcode)
                val user = context.stub("mentionUser")
                assertEquals("${buildOf(bundle)}: the account is read through an interface", Opcode.INVOKE_INTERFACE, user[1].opcode)
                assertEquals("${buildOf(bundle)}: the cast", found.mention, ((user[0] as ReferenceInstruction).reference as TypeReference).type)
                val holder = holders.getValue(found.mention)
                assertTrue("${buildOf(bundle)}: ${found.mention} is public", AccessFlags.PUBLIC.isSet(holder.accessFlags))
                assertTrue("${buildOf(bundle)}: ${found.mention} is an interface", AccessFlags.INTERFACE.isSet(holder.accessFlags))
                val getters = holder.methods.filter {
                    it.parameterTypes.isEmpty() && it.returnType == USER && AccessFlags.ABSTRACT.isSet(it.accessFlags)
                }
                assertEquals("${buildOf(bundle)}: the interface's one getter of the account", listOf(found.mentionUser), getters.map { it.name })
                assertTrue("${buildOf(bundle)}: the named mention class implements it", mentionClasses.values.any { found.mention in it.interfaces })
                // The plain model Instagram's JSON parser fills the cached list with implements it too:
                // another public class taking a User in its constructor.
                val implementers = mutableSetOf<String>()
                val jsonModels = mutableSetOf<String>()
                FixtureDex.forEach(bundle) { dex ->
                    for (classDef in dex.classes) if (found.mention in classDef.interfaces) {
                        implementers += classDef.type
                        if (AccessFlags.PUBLIC.isSet(classDef.accessFlags) && classDef.type !in mentionClasses &&
                            classDef.methods.any { it.name == "<init>" && it.parameterTypes.any { type -> type == USER } }
                        ) jsonModels += classDef.type
                    }
                }
                assertTrue("${buildOf(bundle)}: no other public class taking a User implements ${found.mention}: $implementers", jsonModels.isNotEmpty())
                assertTrue("${buildOf(bundle)}: ${found.mention} is implemented by ${implementers}", true)
                println("MENTION-INTERFACE ${bundle.name} ${found.mention}->${found.mentionUser} json=$jsonModels named=${mentionClasses.keys.filter { found.mention in mentionClasses.getValue(it).interfaces }}")
                // The account's username and picture, and nothing only a profile's own patches read.
                assertEquals("${buildOf(bundle)}: the bridges written", setOf("profilePicture", "username", "candidateUrl"), cast() - castBefore)
                checked++
            }
        }
        assertTrue("no fixture was checked", checked > 0)
    }

    private val builder = "Lfixture/ProfileBuilder;"
    private val factory = "Lfixture/ProfileFactory;"
    private val factories = "Lfixture/ProfileFactories;"
    private val profile = "Lfixture/Profile;"
    private val navigator = "Lfixture/StoryNavigator;"
    private val controller = "Lfixture/StoryController;"
    private val viewerBase = "Lfixture/ViewerBase;"
    private val bundleType = "Landroid/os/Bundle;"

    /** A method of [owner] whose code is the smali [code], with [registers] registers in all. */
    private fun smali(owner: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, code: String): Method {
        val method = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        method.addInstructions(0, code.trimIndent())
        return ImmutableMethod.of(method)
    }

    /**
     * The story viewer's own route to a mentioned account's profile, as 460 has it: a builder whose
     * start from a username asks the accounts cache about it (and one from an id that doesn't), the
     * factory and its getter, a navigator, and the story viewer's push taking only the builder. With
     * [twoStarts] the id's start asks the cache too, with [branches] the push branches, with [leaks]
     * it hands its navigator to another call, and [closed] names a part made package-private. With
     * [helper] one static call builds the profile from the session, the factory and the builder, as
     * on 386614098 and 386614100.
     */
    private fun profileRoute(
        twoStarts: Boolean = false,
        branches: Boolean = false,
        leaks: Boolean = false,
        closed: String? = null,
        helper: Boolean = false,
    ): List<ClassDef> {
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        fun flags(part: String, open: Int) = if (part == closed) open and AccessFlags.PUBLIC.value.inv() else open
        val start = listOf(SESSION, string, string, string)
        fun asks(asks: Boolean) = if (asks) "invoke-virtual { v0, p1 }, $NAMED_USER_CACHE->A08($string)$USER\n" else ""
        val push = """
            iget-object v0, p0, $controller->A05:$ACTIVITY
            iget-object v4, p0, $controller->A0C:$SESSION
            new-instance v3, $navigator
            invoke-direct { v3, v0, v4 }, $navigator-><init>($ACTIVITY$SESSION)V
            const/4 v2, 0x1
            iput-boolean v2, v3, $navigator->A02:Z
            invoke-virtual { v3 }, $navigator->A01()V
            ${if (branches) "if-eqz p1, :done" else ""}
            invoke-static { }, $factories->A0Q()$factory
            move-result-object v1
            ${if (helper) "invoke-static { v4, v1, p1 }, $builder->A05($SESSION$factory$builder)$profile" else "invoke-virtual { p1 }, $builder->A03()$LAUNCH_CONFIG"}
            ${if (helper) "" else "move-result-object v0"}
            ${if (helper) "" else "invoke-virtual { v1, v4, v0 }, $factory->A04($SESSION$LAUNCH_CONFIG)$profile"}
            move-result-object v1
            const/4 v0, 0x0
            invoke-virtual { v3, v0, v1 }, $navigator->A02($bundleType$FRAGMENT)V
            iput-boolean v2, v3, $navigator->A01:Z
            ${if (leaks) "invoke-static { v3 }, $controller->A00(Ljava/lang/Object;)V" else ""}
            invoke-virtual { v3 }, $navigator->A00()V
            :done
            return-void
        """
        return listOf(
            type(builder, methods = listOf(
                smali(builder, "A03", emptyList(), LAUNCH_CONFIG, flags("build", public), 2, "new-instance v0, $LAUNCH_CONFIG\nreturn-object v0"),
                smali(builder, "A01", start, builder, static, 6, "invoke-static { p0 }, $NAMED_USER_CACHE->A00($SESSION)$NAMED_USER_CACHE\nmove-result-object v0\n${asks(twoStarts)}new-instance v1, $builder\nreturn-object v1"),
                smali(builder, "A02", start, builder, flags("start", static), 6, "invoke-static { p0 }, $NAMED_USER_CACHE->A00($SESSION)$NAMED_USER_CACHE\nmove-result-object v0\n${asks(true)}new-instance v1, $builder\nreturn-object v1"),
                smali(builder, "A05", listOf(SESSION, factory, builder), profile, flags("helper", static), 4, "const/4 v0, 0x0\nreturn-object v0"),
            ), flags = public),
            type(NAMED_USER_CACHE, flags = public),
            type(factory, methods = listOf(smali(factory, "A04", listOf(SESSION, LAUNCH_CONFIG), profile, public, 4, "const/4 v0, 0x0\nreturn-object v0")), flags = public),
            type(factories, methods = listOf(smali(factories, "A0Q", emptyList(), factory, flags("getter", static), 1, "const/4 v0, 0x0\nreturn-object v0")), flags = public),
            ImmutableClassDef(profile, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, FRAGMENT, null, null, null, emptyList(), emptyList()),
            type(
                navigator,
                fields = listOf(field(navigator, "A01", "Z", flags("flag", AccessFlags.PUBLIC.value)), field(navigator, "A02", "Z")),
                methods = listOf(
                    smali(navigator, "<init>", listOf(ACTIVITY, SESSION), "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, 3, "return-void"),
                    smali(navigator, "A00", emptyList(), "V", public, 1, "return-void"),
                    smali(navigator, "A01", emptyList(), "V", flags("step", public), 1, "return-void"),
                    smali(navigator, "A02", listOf(bundleType, FRAGMENT), "V", public, 3, "return-void"),
                ),
                flags = flags("navigator", public),
            ),
            type(controller, methods = listOf(
                smali(controller, "GgP", listOf(string), "V", public, 3, "const-string v0, \"$STORY_ENTRY\"\nreturn-void"),
                smali(controller, "A0d", listOf(builder), "V", AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, 7, push),
                smali(controller, "A0e", listOf(builder, string), "V", public, 3, "invoke-virtual { p1 }, $builder->A03()$LAUNCH_CONFIG\nreturn-void"),
            ), flags = public),
            ImmutableClassDef(viewerBase, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, FRAGMENT, null, null, null, emptyList(), listOf(
                smali(viewerBase, "getSession", emptyList(), SESSION, public, 2, "const/4 v0, 0x0\nreturn-object v0"),
            )),
            ImmutableClassDef(STORY_VIEWER, flags("viewer", public), viewerBase, null, null, null, emptyList(), listOf(
                smali(STORY_VIEWER, "getModuleName", emptyList(), string, public, 2, "const/4 v0, 0x0\nreturn-object v0"),
            )),
            ExtensionDex.classDef(STORY_MENTIONS),
        )
    }

    /**
     * #403 follow-up: a tap on an account in the list opens the profile the way the story viewer's
     * own tap on a mention does. The stub reads the viewer's activity, session and module, starts the
     * builder from the username, builds the profile through the factory and takes the push's steps
     * on a navigator of the same kind, in the same order. A viewer with no activity answers false.
     */
    @Test
    fun aTapOnAnAccountOpensTheProfileTheWayTheStorysMentionDoes() {
        val context = PatchContexts.of(profileRoute())
        val route = findMentionProfileRoute()
        writeProfileOpen(route)
        val code = context.stub("openInApp")
        assertEquals(
            listOf(
                STORY_VIEWER, "$FRAGMENT->getActivity()$ACTIVITY", "$STORY_VIEWER->getSession()$SESSION", "$STORY_VIEWER->getModuleName()$string",
                STORY_ENTRY, "$builder->A02($SESSION$string$string$string)$builder", "$builder->A03()$LAUNCH_CONFIG",
                "$factories->A0Q()$factory", "$factory->A04($SESSION$LAUNCH_CONFIG)$profile", navigator, "$navigator-><init>($ACTIVITY$SESSION)V",
                "$navigator->A02:Z", "$navigator->A01()V", "$navigator->A02($bundleType$FRAGMENT)V", "$navigator->A01:Z", "$navigator->A00()V",
            ),
            code.mapNotNull { it.referenceText() },
        )
        val flags = code.indices.filter { code[it].opcode == Opcode.IPUT_BOOLEAN }
        assertEquals("both flags set to true, as the push sets them", listOf(1, 1), flags.map { (code[it - 1] as NarrowLiteralInstruction).narrowLiteral })
        val bundleLeftOut = code.indexOfFirst { it.referenceText() == "$navigator->A02($bundleType$FRAGMENT)V" }
        assertEquals("with no Bundle", 0, (code[bundleLeftOut - 1] as NarrowLiteralInstruction).narrowLiteral)
        val opened = code.indexOfFirst { it.referenceText() == "$navigator->A00()V" }
        assertEquals("then true", listOf(Opcode.CONST_4, Opcode.RETURN), code.subList(opened + 1, opened + 3).map { it.opcode })
        assertEquals(1, (code[opened + 1] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("a viewer with no activity answers false", 0, (code[opened + 3] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(opened + 3, (code[3] as BuilderOffsetInstruction).target.location.index)
    }

    /**
     * On 386614098 and 386614100 one static call builds the profile from the session, the factory
     * and the builder. The stub makes that call with the viewer's session, the factory it gets and
     * the builder it starts, and gives the profile to the navigator the same way.
     */
    @Test
    fun aBuildWhoseOneCallBuildsTheProfileOpensItTheSameWay() {
        val context = PatchContexts.of(profileRoute(helper = true))
        val route = findMentionProfileRoute()
        assertEquals(listOf(ProfilePart.SESSION, ProfilePart.FACTORY, ProfilePart.BUILDER), route.parts)
        writeProfileOpen(route)
        val code = context.stub("openInApp")
        val start = "$builder->A02($SESSION$string$string$string)$builder"
        val helper = "$builder->A05($SESSION$factory$builder)$profile"
        assertEquals(
            listOf(
                STORY_VIEWER, "$FRAGMENT->getActivity()$ACTIVITY", "$STORY_VIEWER->getSession()$SESSION", "$STORY_VIEWER->getModuleName()$string",
                STORY_ENTRY, start, "$factories->A0Q()$factory", helper, navigator, "$navigator-><init>($ACTIVITY$SESSION)V",
                "$navigator->A02:Z", "$navigator->A01()V", "$navigator->A02($bundleType$FRAGMENT)V", "$navigator->A01:Z", "$navigator->A00()V",
            ),
            code.mapNotNull { it.referenceText() },
        )
        fun resultOf(call: String) = (code[code.indexOfFirst { it.referenceText() == call } + 1] as OneRegisterInstruction).registerA
        val built = code.single { it.referenceText() == helper } as FiveRegisterInstruction
        assertEquals(Opcode.INVOKE_STATIC, (built as Instruction).opcode)
        assertEquals(
            "the session, the factory and the builder, in the push's order",
            listOf(resultOf("$STORY_VIEWER->getSession()$SESSION"), resultOf("$factories->A0Q()$factory"), resultOf(start)),
            listOf(built.registerC, built.registerD, built.registerE),
        )
        refuses("$helper isn't public") { PatchContexts.of(profileRoute(helper = true, closed = "helper")).let { _ -> findMentionProfileRoute() } }
    }

    @Test
    fun twoStartsFromAUsernameLeaveTheLink() =
        refuses("expected one start of $builder from a username, found 2") { PatchContexts.of(profileRoute(twoStarts = true)).let { _ -> findMentionProfileRoute() } }

    @Test
    fun aPushThatBranchesLeavesTheLink() =
        refuses("the story viewer's push of a profile branches") { PatchContexts.of(profileRoute(branches = true)).let { _ -> findMentionProfileRoute() } }

    @Test
    fun aPushHandingItsNavigatorOnLeavesTheLink() =
        refuses("hands its navigator to $controller->A00") { PatchContexts.of(profileRoute(leaks = true)).let { _ -> findMentionProfileRoute() } }

    /** The stub calls each part from the extension's package, so a part that isn't public leaves the link. */
    @Test
    fun whatTheProfileStubCantReachLeavesTheLink() {
        for ((part, named) in mapOf(
            "build" to "$builder->A03()", "start" to "$builder->A02(", "getter" to "$factories->A0Q()",
            "navigator" to "$navigator-><init>", "step" to "$navigator->A01()V", "flag" to "$navigator->A01:Z",
        )) {
            refuses(named) { PatchContexts.of(profileRoute(closed = part)).let { _ -> findMentionProfileRoute() } }
        }
    }

    /** A build whose route isn't found still gets the rest of the patch, with the list opening links. */
    @Test
    fun aRouteNotFoundLeavesTheStubAnsweringFalse() {
        val context = PatchContexts.of(profileRoute(branches = true))
        assertEquals(null, mentionProfileRouteOrLink())
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN), context.stub("openInApp").map { it.opcode })
    }

    /**
     * In each declared build the story viewer's own push of a mention's profile is read whole, every
     * part of it is public, and the stub takes its steps on a navigator of its kind.
     */
    @Test
    fun eachDeclaredBuildOpensAProfileTheWayTheStorysMentionDoes() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        var checked = 0
        for (bundle in bundles) {
            val creating = FixtureDex.classesCreating(bundle, setOf(LAUNCH_CONFIG))
            val story = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, STORY_ENTRY))
            val builders = creating.map { it.type }.toSet()
            // What the push names, and the classes each of them and the story viewer extend, for the public checks.
            val named = story.flatMap { it.methods }
                .filter { method -> method.returnType == "V" && method.parameterTypes.map(Any::toString).let { it.size == 1 && it[0] in builders } }
                .flatMap { it.instructions() }
                .flatMap { instruction ->
                    when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                        is MethodReference -> listOf(reference.definingClass, reference.returnType)
                        is FieldReference -> listOf(reference.definingClass)
                        is TypeReference -> listOf(reference.type)
                        else -> emptyList()
                    }
                }.toSet() + STORY_VIEWER + builders
            val supers = HashMap<String, String?>()
            FixtureDex.forEach(bundle) { dex -> for (classDef in dex.classes) supers[classDef.type] = classDef.superclass }
            val wanted = HashSet<String>()
            for (type in named) {
                var at: String? = type
                while (at != null && at in supers && wanted.add(at)) at = supers[at]
            }
            val have = (creating + story).map { it.type }.toSet()
            val classes = (creating + story + FixtureDex.classes(bundle, wanted - have).values + ExtensionDex.classDef(STORY_MENTIONS)).distinctBy { it.type }
            val context = PatchContexts.of(classes)
            val route = findMentionProfileRoute()
            writeProfileOpen(route)
            val code = context.stub("openInApp")
            val calls = code.mapNotNull { it.referenceText() }
            assertEquals("${buildOf(bundle)}: the stub reads the viewer first", STORY_VIEWER, calls[0])
            assertTrue("${buildOf(bundle)}: it starts from the username with the story's entry: $calls", STORY_ENTRY in calls)
            val navigatorAt = calls.indexOf(route.navigator.definingClass)
            assertTrue("${buildOf(bundle)}: the navigator is made after the profile is built: $calls", navigatorAt > calls.indexOf(callText(route.fragment)))
            assertEquals("${buildOf(bundle)}: every step, in order", route.steps.size, calls.size - navigatorAt - 2)
            assertTrue("${buildOf(bundle)}: the profile is handed over once", route.steps.count { it.call?.parameterTypes?.any { p -> p.toString() == FRAGMENT } == true } == 1)
            println("MENTION-PROFILE ${buildOf(bundle)} ${callText(route.byName)} ${callText(route.fragment)} parts=${route.parts} ${route.navigator.definingClass} steps=${route.steps.map { it.call?.name ?: "${it.flag!!.name}=${it.value}" }}")
            checked++
        }
        assertEquals("every declared build is read", Fixtures.BUILDS, checked)
    }

    private fun callText(call: MethodReference) =
        "${call.definingClass}->${call.name}(${call.parameterTypes.joinToString("")})${call.returnType}"

    private fun name(bundle: java.io.File) = bundle.parentFile?.name ?: bundle.name

    private fun buildOf(bundle: java.io.File) = bundle.parentFile?.name ?: bundle.name

    private fun refuses(detail: String, run: () -> Unit) {
        val failure = assertThrows(PatchException::class.java) { run() }
        assertTrue(failure.message, failure.message!!.contains(detail))
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(STORY_MENTIONS).methods.single { it.name == name }.instructions()

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        when (it) {
            is MethodReference -> "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
            is FieldReference -> "${it.definingClass}->${it.name}:${it.type}"
            else -> it.toString()
        }
    }
}
