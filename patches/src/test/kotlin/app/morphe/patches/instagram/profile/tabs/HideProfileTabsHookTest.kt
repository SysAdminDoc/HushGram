/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.tabs

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HideProfileTabsHookTest {
    private val owner = "Lfixture/TabList;"
    private val user = "Lcom/instagram/user/model/User;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val string = "Ljava/lang/String;"
    private val readers = listOf("profileId", "viewerId")
    private val profile = "Lfixture/Profile;"
    private val makerType = "Lfixture/Maker;"

    /** The hook and the two readers the patch writes are in the ProfileTabs the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(PROFILE_TABS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$TABS_HOOK is not in the extension: $declared", TABS_HOOK.substringAfter("->") in declared)
        for (reader in readers) {
            assertTrue("$reader is not in the extension: $declared", "$reader(Ljava/lang/Object;)$string" in declared)
        }
        assertTrue("$PROFILE_MADE is not in the extension: $declared", PROFILE_MADE.substringAfter("->") in declared)
    }

    /**
     * From 459 the builder takes a profile model the code asking it makes from the user with one
     * static method. That maker hands the user and the model it made to the extension right before
     * it returns, so the extension can tell whose profile the builder's model is.
     */
    @Test
    fun aProfileModelsMakerTellsTheExtensionWhichUserItCameFrom() {
        val context = PatchContexts.of(models() + builder(takes = profile) + caller() + maker() + ExtensionDex.classDef(PROFILE_TABS))
        val site = context.findTabList()
        val found = site.maker!!
        assertEquals(makerType, found.type)
        assertEquals("the user's register", 1, found.user)
        assertEquals("the return and the model's register", listOf(2 to 0), found.returns)

        context.hideProfileTabs(site)

        val made = context.mutableClassDefBy(makerType).methods.single { it.name == "make" }.code()
        assertEquals(listOf(Opcode.NEW_INSTANCE, Opcode.INVOKE_DIRECT, Opcode.INVOKE_STATIC, Opcode.RETURN_OBJECT), made.map { it.opcode })
        assertEquals(PROFILE_MADE, made[2].reference())
        val call = made[2] as FiveRegisterInstruction
        assertEquals("the user, the model", listOf(2, 1, 0), listOf(call.registerCount, call.registerC, call.registerD))
        val build = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code()
        assertEquals(1, build.count { it.reference() == TABS_HOOK })
    }

    /** A profile model the patch can't trace to one maker fails at patch time, with nothing changed. */
    @Test
    fun aProfileModelWithoutOneMakerFailsBeforeAnythingChanges() {
        val other = "Lfixture/OtherMaker;"
        val cases = listOf(
            listOf(caller(emptyList())) to "makes one from a $user with 0 static methods, not one",
            listOf(caller(listOf(makerType, other)), maker(), maker(other)) to "makes one from a $user with 2 static methods, not one",
            listOf(caller(), maker(static = false)) to "isn't static",
            listOf(caller(), maker(overwrite = true)) to "writes over parameter 0",
            listOf(caller()) to "the maker of $profile, isn't in this build",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(models() + builder(takes = profile) + classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.findTabList() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }

        // An extension without made() fails before the builder or the maker is touched.
        val shipped = ExtensionDex.classDef(PROFILE_TABS)
        val withoutMade = ImmutableClassDef(
            PROFILE_TABS, shipped.accessFlags, shipped.superclass, null, null, null, null, shipped.methods.filter { it.name != "made" },
        )
        val context = PatchContexts.of(models() + builder(takes = profile) + caller() + maker() + withoutMade)
        val site = context.findTabList()
        val buildBefore = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() }
        val makeBefore = context.mutableClassDefBy(makerType).methods.single { it.name == "make" }.code().map { it.shape() }
        val failure = assertThrows(PatchException::class.java) { context.hideProfileTabs(site) }
        assertTrue(failure.message, failure.message!!.contains("has no static made("))
        assertEquals(buildBefore, context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() })
        assertEquals(makeBefore, context.mutableClassDefBy(makerType).methods.single { it.name == "make" }.code().map { it.shape() })
    }

    /**
     * The builder, the user and the list go through the hook right before the one return, the rest
     * of the method stays put, and the readers learn where the two IDs are.
     */
    @Test
    fun theListIsHandedToTheHookJustBeforeItReturns() {
        val context = PatchContexts.of(models() + builder() + ExtensionDex.classDef(PROFILE_TABS))
        val before = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() }

        context.hideProfileTabs(context.findTabList())

        val after = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code()
        assertEquals(before.size + 2, after.size)
        val at = after.indexOfFirst { it.reference() == TABS_HOOK }
        val call = after[at] as FiveRegisterInstruction
        assertEquals(Opcode.INVOKE_STATIC, after[at].opcode)
        // Two locals, so this is v2 and the user v3, and the list is in v0.
        assertEquals("builder, user, list", listOf(2, 3, 0), listOf(call.registerC, call.registerD, call.registerE))
        assertEquals(3, call.registerCount)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, after[at + 1].opcode)
        assertEquals(0, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.RETURN_OBJECT, after[at + 2].opcode)
        assertEquals(1, after.count { it.reference() == TABS_HOOK })
        assertEquals("everything else stays as it was", before, after.filterIndexed { i, _ -> i != at && i != at + 1 }.map { it.shape() })

        assertReadersWritten(context, "$user->getId()$string", "$owner->session:$session")
    }

    /**
     * 458's builder keeps nineteen registers, so this and the user are past v15, where a call can't
     * name them. Each is copied to a local nothing reads at the return, and the call names the copies.
     */
    @Test
    fun aBuilderAndUserPastV15AreCopiedDownForTheCall() {
        val context = PatchContexts.of(models() + builder(registers = 20) + ExtensionDex.classDef(PROFILE_TABS))
        val before = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() }
        val site = context.findTabList()
        // Eighteen locals, so this is v18 and the user v19. The list is in v0, which is all the return reads.
        assertEquals("this, the user, the list", listOf(18, 19, 0), listOf(site.self, site.user, site.register))
        assertEquals("the free locals", listOf(1, 2), site.scratch)

        context.hideProfileTabs(site)

        val after = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code()
        val at = after.indexOfFirst { it.reference() == TABS_HOOK }
        assertEquals(before.size + 4, after.size)
        assertEquals(
            listOf(Opcode.MOVE_OBJECT_FROM16 to (1 to 18), Opcode.MOVE_OBJECT_FROM16 to (2 to 19)),
            after.subList(at - 2, at).map { it.opcode to ((it as TwoRegisterInstruction).registerA to it.registerB) },
        )
        val call = after[at] as FiveRegisterInstruction
        assertEquals(Opcode.INVOKE_STATIC, after[at].opcode)
        assertEquals("builder, user, list", listOf(1, 2, 0), listOf(call.registerC, call.registerD, call.registerE))
        assertEquals(Opcode.MOVE_RESULT_OBJECT, after[at + 1].opcode)
        assertEquals(0, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.RETURN_OBJECT, after[at + 2].opcode)
        assertEquals("everything else stays as it was", before, after.filterIndexed { i, _ -> i !in at - 2..at + 1 }.map { it.shape() })
    }

    /** 454 inlines the ID getter into hashCode(), so the getter is the one whose code hashCode runs before hashing. */
    @Test
    fun anInlinedIdGetterIsFoundByItsCode() {
        val context = PatchContexts.of(models(inlinesId = true) + builder())

        assertEquals("$user->getId()$string", context.findTabList().userId)
    }

    /** A build the patch can't read fails at patch time, saying what it found, with nothing changed. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            listOf(builder(keys = PROFILE_TAB_KEYS.dropLast(1))) to "expected one builder of a profile's tab keys, found 0",
            listOf(builder(), builder("Lfixture/Other;")) to "expected one builder of a profile's tab keys, found 2",
            listOf(builder(returns = "Ljava/lang/Object;")) to "expected one builder of a profile's tab keys, found 0",
            listOf(builder(secondReturn = true)) to "returns in 2 places",
            listOf(builder(jumpOntoReturn = true)) to "has a jump onto its return",
            listOf(builder(static = true)) to "is static, so it keeps no signed-in session",
            listOf(builder(overwrite = "p0")) to "writes over this",
            listOf(builder(overwrite = "p1")) to "writes over parameter 0",
            listOf(builder(sessions = 0)) to "to keep one $session, found 0",
            listOf(builder(sessions = 2)) to "to keep one $session, found 2",
            listOf(builder(publicSession = false)) to "isn't public, so the extension can't read the session",
        ).map { (classes, expected) -> (models() + classes) to expected } + listOf(
            (models(sessionId = false) + builder()) to "$session has no public getUserId()",
            (models(hashesId = false) + builder()) to "hashCode() to ask one getter of its ID, found []",
            listOf(builder()) to "isn't in this build",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.findTabList() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    /** The extension offers Subscriptions (#721) with the other three, and never the grid. */
    @Test
    fun theExtensionOffersSubscriptions() {
        assertEquals(
            setOf("profile_fan_club_grid", "profile_clips", "profile_reposts", "profile_tagged_media_photos_of_you"),
            offeredKeys(),
        )
    }

    /** An extension without the readers fails before the builder is touched. */
    @Test
    fun anExtensionWithoutTheReadersFailsBeforeAnythingChanges() {
        val bare = ImmutableClassDef(PROFILE_TABS, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, null)
        val context = PatchContexts.of(models() + builder() + bare)
        val site = context.findTabList()
        val before = context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() }
        val failure = assertThrows(PatchException::class.java) { context.hideProfileTabs(site) }
        assertTrue(failure.message, failure.message!!.contains("has no static $string profileId"))
        assertEquals(before, context.mutableClassDefBy(owner).methods.single { it.name == "build" }.code().map { it.shape() })
    }

    /** On the declared build of the app, the builder is found once and the hook lands before its one return. */
    @Test
    fun everyDeclaredBuildTakesTheHookBeforeTheTabListReturns() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                takesTheHook(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** Each other build of the declared version (#77, #95) takes the hook the same way. */
    @Test
    fun eachOtherBuildTakesTheHookToo() {
        val builds = Fixtures.otherBuilds()
        assertEquals("the other builds", Fixtures.OTHER_BUILDS, builds.size)
        for (base in builds) takesTheHook(base, base.parentFile.name)
    }

    private fun takesTheHook(bundle: File, label: String) {
        val user = FixtureDex.models(bundle).user
        val holders = FixtureDex.classesLoading(bundle, PROFILE_TAB_KEYS.last())
        val models = FixtureDex.classes(bundle, setOf(user, session)).values
        assertEquals("$label: the user and the session", 2, models.size)
        val pooled = FixtureDex.withStringPools(bundle, holders)
        // From 459 the builder takes a profile model made from the user, so the code asking it and
        // the maker it calls come along.
        val byType = pooled.associateBy { it.type }
        val built = holders.flatMap { it.methods }.filter { method ->
            method.returnType == "Ljava/util/List;" && method.parameterTypes.size == 1 &&
                PROFILE_TAB_KEYS.all { FixtureDex.loads(method, it, byType) }
        }
        assertEquals("$label: the builders", 1, built.size)
        val takes = built.single().parameterTypes.single().toString()
        val makers = if (takes == user) emptyList() else {
            val builder = built.single()
            val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == builder.definingClass } }) { method ->
                method.implementation?.instructions?.any { instruction ->
                    ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                        it.definingClass == builder.definingClass && it.name == builder.name
                    } == true
                } == true
            }
            val made = callers.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                .filter { it.returnType == takes && it.parameterTypes.map(CharSequence::toString) == listOf(user) }
                .map { it.definingClass }
            FixtureDex.classes(bundle, callers.map { it.definingClass }.toSet() + made).values.toList()
        }
        val classes = (pooled + models + makers).distinctBy { it.type }
        val context = PatchContexts.of(classes + ExtensionDex.classDef(PROFILE_TABS))
        val site = context.findTabList()
        assertEquals("$label: a maker exactly when the builder takes a profile model", takes != user, site.maker != null)
        val makerBefore = site.maker?.let { maker ->
            context.mutableClassDefBy(maker.type).methods.single { it.name == maker.name && it.parameterTypes.map(Any::toString) == maker.parameters }
                .code().map { it.shape() }
        }
        fun MutableMethod.isSite() = name == site.name && parameterTypes.map(Any::toString) == site.parameters
        val method = context.mutableClassDefBy(site.type).methods.single { it.isSite() }
        val locals = method.implementation!!.registerCount - 1 - method.parameterTypes.size
        assertEquals("$label: this", locals, site.self)
        assertEquals("$label: the user", locals + 1, site.user)
        val loaded = method.code().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }.toSet()
        assertEquals("$label: every tab the settings offer is one this builder adds", emptySet<String>(), offeredKeys() - loaded)
        val before = method.code().map { it.shape() }

        context.hideProfileTabs(site)

        val after = context.mutableClassDefBy(site.type).methods.single { it.isSite() }.code()
        val at = after.indexOfFirst { it.reference() == TABS_HOOK }
        val call = after[at] as FiveRegisterInstruction
        assertEquals("$label: a call naming each register", Opcode.INVOKE_STATIC, after[at].opcode)
        // A register past v15 reaches the call through a local copied from it right before.
        val read = listOf(site.self, site.user, site.register)
        val wide = read.filter { it > 15 }
        assertEquals("$label: one free local per register past v15", wide.size, site.scratch.size)
        val copies = after.subList(at - wide.size, at)
        assertEquals("$label: the copies", wide.map { Opcode.MOVE_OBJECT_FROM16 to it }, copies.map { it.opcode to (it as TwoRegisterInstruction).registerB })
        val passed = copies.associate { (it as TwoRegisterInstruction).registerB to it.registerA }
        assertTrue("$label: each copy has its own local a call can name: $passed", passed.values.all { it <= 15 && it !in read } && passed.values.distinct().size == passed.size)
        assertEquals("$label: builder, user, list", read.map { passed[it] ?: it }, listOf(call.registerC, call.registerD, call.registerE))
        assertEquals("$label: the list comes back where it was", site.register, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the hook is in front of the return", Opcode.RETURN_OBJECT, after[at + 2].opcode)
        assertEquals("$label: one return", 1, after.count { it.opcode == Opcode.RETURN_OBJECT })
        assertEquals("$label: the rest is untouched", before, after.filterIndexed { i, _ -> i !in at - wide.size..at + 1 }.map { it.shape() })
        assertTrue("$label: the session is the builder's own", site.session.startsWith("${site.type}->"))
        assertReadersWritten(context, site.userId, site.session, user)

        // The maker hands the user and the model to the extension right before each return, and
        // keeps the rest of its code.
        site.maker?.let { maker ->
            val made = context.mutableClassDefBy(maker.type).methods.single { it.name == maker.name && it.parameterTypes.map(Any::toString) == maker.parameters }.code()
            val calls = made.indices.filter { made[it].reference() == PROFILE_MADE }
            assertEquals("$label: one call per return", maker.returns.size, calls.size)
            for (at in calls) {
                val call = made[at] as FiveRegisterInstruction
                assertEquals("$label: the maker's return follows", Opcode.RETURN_OBJECT, made[at + 1].opcode)
                assertEquals(
                    "$label: the user and the model", listOf(2, maker.user, (made[at + 1] as OneRegisterInstruction).registerA),
                    listOf(call.registerCount, call.registerC, call.registerD),
                )
            }
            assertEquals("$label: the maker's own code", makerBefore, made.filterIndexed { i, _ -> i !in calls }.map { it.shape() })
        }
    }

    /** The readers cast to the user [model], ask it for [userId] and read the session through [sessionField]. */
    private fun assertReadersWritten(context: BytecodePatchContext, userId: String, sessionField: String, model: String = user) {
        val extension = context.mutableClassDefBy(PROFILE_TABS)
        fun reader(name: String) = extension.methods.single { it.name == name && it.parameterTypes.size == 1 }.code()
        val profile = reader("profileId")
        assertEquals(Opcode.CHECK_CAST, profile.first().opcode)
        assertEquals(model, profile.first().reference())
        assertTrue("profileId asks $userId: ${profile.map { it.shape() }}", profile.any { it.opcode == Opcode.INVOKE_VIRTUAL && it.reference() == userId })
        val viewer = reader("viewerId")
        assertTrue("viewerId reads $sessionField: ${viewer.map { it.shape() }}", viewer.any { it.opcode == Opcode.IGET_OBJECT && it.reference() == sessionField })
        assertTrue("viewerId asks the session's ID", viewer.any { it.reference() == "$session->getUserId()$string" })
        // Each way out answers a String or null, never the session itself. The stub's own return
        // stays after them, out of reach.
        val returns = viewer.indices.filter { viewer[it].opcode == Opcode.RETURN_OBJECT }
        assertTrue("viewerId's ways out: ${viewer.map { it.shape() }}", returns.size >= 2)
        assertEquals(Opcode.CONST_4, viewer[returns[0] - 1].opcode)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, viewer[returns[1] - 1].opcode)
    }

    /** The user model, hashing its ID, and the session, which names its ID getter. */
    private fun models(sessionId: Boolean = true, hashesId: Boolean = true, inlinesId: Boolean = false): List<ClassDef> {
        val hashCode = if (inlinesId) {
            """
                iget-object v1, p0, $user->info:Lfixture/Info;
                iget-object v0, v1, Lfixture/Info;->id:$string
                if-nez v0, :hash
                iget-object v0, v1, Lfixture/Info;->pk:$string
                :hash
                invoke-virtual { v0 }, $string->hashCode()I
                move-result v0
                return v0
            """
        } else if (hashesId) {
            """
                invoke-virtual { p0 }, $user->getId()$string
                move-result-object v0
                invoke-virtual { v0 }, $string->hashCode()I
                move-result v0
                return v0
            """
        } else {
            """
                const/4 v0, 0x0
                return v0
            """
        }
        val getId = if (inlinesId) {
            """
                iget-object v1, p0, $user->info:Lfixture/Info;
                iget-object v0, v1, Lfixture/Info;->id:$string
                if-nez v0, :done
                iget-object v0, v1, Lfixture/Info;->pk:$string
                :done
                return-object v0
            """
        } else {
            "const/4 v0, 0x0\nreturn-object v0"
        }
        // Another String getter of the same holder, which hashCode doesn't run.
        val getName = """
            iget-object v1, p0, $user->info:Lfixture/Info;
            iget-object v0, v1, Lfixture/Info;->name:$string
            if-nez v0, :done
            iget-object v0, v1, Lfixture/Info;->pk:$string
            :done
            return-object v0
        """
        val userClass = classOf(
            user, emptyList(),
            listOf(
                method(user, "hashCode", emptyList(), "I", 3, hashCode),
                method(user, "getId", emptyList(), string, 3, getId),
                method(user, "getName", emptyList(), string, 3, getName),
            ),
        )
        val sessionClass = classOf(
            session, emptyList(),
            if (sessionId) listOf(method(session, "getUserId", emptyList(), string, 2, "const/4 v0, 0x0\nreturn-object v0")) else emptyList(),
        )
        return listOf(userClass, sessionClass)
    }

    private fun builder(
        type: String = owner,
        keys: List<String> = PROFILE_TAB_KEYS,
        returns: String = "Ljava/util/List;",
        secondReturn: Boolean = false,
        jumpOntoReturn: Boolean = false,
        static: Boolean = false,
        overwrite: String? = null,
        registers: Int = 4,
        sessions: Int = 1,
        publicSession: Boolean = true,
        takes: String = user,
    ): ClassDef {
        val loads = keys.joinToString("\n") { "const-string v1, \"$it\"" }
        val listParameter = if (static) "p0" else "p1"
        val body = buildString {
            appendLine("new-instance v0, Ljava/util/ArrayList;")
            appendLine("invoke-direct { v0 }, Ljava/util/ArrayList;-><init>()V")
            appendLine(loads)
            if (secondReturn) {
                appendLine("if-eqz $listParameter, :early")
                appendLine("goto :done")
                appendLine(":early")
                appendLine("return-object v0")
                appendLine(":done")
            }
            if (jumpOntoReturn) {
                appendLine("if-eqz $listParameter, :done")
                appendLine("invoke-virtual { v0, v1 }, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z")
                appendLine(":done")
            }
            if (overwrite != null) appendLine("move-object $overwrite, v0")
            appendLine("return-object v0")
        }
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val build = ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, "build", listOf(ImmutableMethodParameter(takes, null, null)), returns, flags, null, null,
                    ImmutableMethodImplementation(if (static) registers - 1 else registers, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body) },
        )
        val fieldFlags = if (publicSession) AccessFlags.PUBLIC.value or AccessFlags.FINAL.value else AccessFlags.PRIVATE.value
        val fields = (0 until sessions).map { ImmutableField(type, "session" + (if (it == 0) "" else "$it"), session, fieldFlags, null, null, null) }
        return classOf(type, fields, listOf(build))
    }

    /** The maker of a profile model from a user, as 459's: static, with the user in p0 (v1). */
    private fun maker(type: String = makerType, static: Boolean = true, overwrite: Boolean = false): ClassDef {
        val body = buildString {
            appendLine("new-instance v0, $profile")
            appendLine("invoke-direct { v0 }, $profile-><init>()V")
            if (overwrite) appendLine("move-object ${if (static) "p0" else "p1"}, v0")
            appendLine("return-object v0")
        }
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val make = ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, "make", listOf(ImmutableMethodParameter(user, null, null)), profile, flags, null, null,
                    ImmutableMethodImplementation(if (static) 2 else 3, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body) },
        )
        return classOf(type, emptyList(), listOf(make))
    }

    /** The code asking the builder for a profile's tabs, making the model it hands over with each of [makers] first. */
    private fun caller(makers: List<String> = listOf(makerType)): ClassDef {
        val body = buildString {
            appendLine("const/4 v0, 0x0")
            for (maker in makers) {
                appendLine("invoke-static { p1 }, $maker->make($user)$profile")
                appendLine("move-result-object v0")
            }
            appendLine("const/4 v1, 0x0")
            appendLine("invoke-virtual { v1, v0 }, $owner->build($profile)Ljava/util/List;")
            appendLine("return-void")
        }
        val open = ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    "Lfixture/Caller;", "open", listOf(ImmutableMethodParameter(user, null, null)), "V", AccessFlags.PUBLIC.value, null, null,
                    ImmutableMethodImplementation(4, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body) },
        )
        return classOf("Lfixture/Caller;", emptyList(), listOf(open))
    }

    private fun method(type: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String): Method =
        ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
                    AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body.trimIndent()) },
        )

    private fun classOf(type: String, fields: List<ImmutableField>, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, fields, methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty().filter { it.opcode != Opcode.NOP }

    /** The tab keys the extension's ProfileTabs offers, read from its code: every `profile_` string but the grid. */
    private fun offeredKeys(): Set<String> = ExtensionDex.classDef(PROFILE_TABS).methods
        .flatMap { it.code() }
        .mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
        .filter { it.startsWith("profile_") && it != "profile_media_grid" }
        .toSet()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.shape() = opcode to reference()
}
