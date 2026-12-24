/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.profile

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction51l
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A story ring opens the story (#823): the profile picture tap's one read of the flag that lets it
 * look up the account's story before falling back to the picture goes through
 * ProfileRingTap.storyFirst on the same register, right after the read, and nothing else in the tap
 * moves. Instagram's own checks on that answer (the ring, a story in its store) stay where they are.
 */
class ProfileRingTapHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(RING_TAP).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$RING_TAP->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$RING_TAP_HOOK is not in the extension: $declared", RING_TAP_HOOK in declared)
        assertTrue("$RING_TAP_LOADED_HOOK is not in the extension: $declared", RING_TAP_LOADED_HOOK in declared)
        assertTrue("$RING_TAP_LIVE_HOOK is not in the extension: $declared", RING_TAP_LIVE_HOOK in declared)
        assertTrue("$RING_TAP_LOOK_FOR_LIVE_HOOK is not in the extension: $declared", RING_TAP_LOOK_FOR_LIVE_HOOK in declared)
        assertTrue("$RING_TAP_COIN_SIDE_HOOK is not in the extension: $declared", RING_TAP_COIN_SIDE_HOOK in declared)
        assertTrue("$RING_TAP_COIN_BOUND_HOOK is not in the extension: $declared", RING_TAP_COIN_BOUND_HOOK in declared)
        assertTrue("$RING_TAP_COIN_HEADER_HOOK is not in the extension: $declared", RING_TAP_COIN_HEADER_HOOK in declared)
    }

    @Test
    fun aBuildWithoutTheTurningPictureLeavesTheRestOfThePatchIn() {
        assertNull(PatchContexts.of(listOf(ExtensionDex.classDef(RING_TAP))).findCoinSide())
        val missing = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(tap())).findCoinSide() }
        assertTrue(missing.message, missing.message!!.contains("the extension has no $RING_TAP"))
    }

    /** #823, a fourth time: a tap on the avatar side of a turning picture goes to the ring's tap through the hook. */
    @Test
    fun eachDeclaredBuildSendsTheAvatarSideThroughTheHook() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                turns(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildSendsTheAvatarSideThroughTheHookToo() {
        for (base in Fixtures.otherBuilds()) turns(base, base.parentFile.name)
    }

    private fun turns(bundle: File, label: String) {
        // Every class reading a field off the turning picture: its tap and the tap's neighbors.
        val readers = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == COIN_FLIP_VIEW } }) { method ->
            method.code().any { it.opcode == Opcode.IGET_OBJECT && it.fieldReference()?.definingClass == COIN_FLIP_VIEW }
        }
        val readerClasses = FixtureDex.classes(bundle, readers.mapTo(HashSet()) { it.definingClass } + COIN_FLIP_VIEW).values
        // Found here on its own: the static tap calling the ring's tap, with a context and six of Instagram's
        // own, or the click it was written into (460's 386614099), which reads the side showing itself.
        fun List<Instruction>.sideRead() = indices.singleOrNull { at ->
            this[at].opcode == Opcode.IGET_OBJECT && this[at].fieldReference()?.definingClass == COIN_FLIP_VIEW &&
                getOrNull(at + 1)?.opcode == Opcode.SGET_OBJECT && this[at + 1].fieldReference()?.type == this[at].fieldReference()?.type
        }
        val taps = readerClasses.flatMap { it.methods }.filter { method ->
            val static = AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.firstOrNull()?.toString() == "Landroid/content/Context;" && method.parameterTypes.size == 7
            val click = method.name == "invoke" && method.parameterTypes.isEmpty()
            (static || click) && method.code().sideRead() != null &&
                method.code().any { instruction -> instruction.shape()?.let { Regex(TAP_SHAPE).matches(it) } == true }
        }
        val stock = taps.singleOrNull() ?: throw AssertionError("$label: expected one tap on the turning picture, found ${taps.map { "${it.definingClass}->${it.name}" }}")
        val code = stock.code()
        val read = code.sideRead()!!
        val sideType = code[read].fieldReference()!!.type
        val side = registerOf(code[read])
        assertEquals("$label: the photo's side loads next", Opcode.SGET_OBJECT, code[read + 1].opcode)
        assertEquals("$label: of the same enum", sideType, code[read + 1].fieldReference()!!.type)
        val photo = registerOf(code[read + 1])
        val test = (read + 2..read + 4).first { code[it].opcode == Opcode.IF_NE }
        val compared = code[test] as TwoRegisterInstruction
        assertEquals("$label: the test compares the two", setOf(side, photo), setOf(compared.registerA, compared.registerB))
        // The photo's side goes on to the ring's tap; the avatar's to a tap taking the picture and the header's ring.
        val avatarSide = targetOf(code, test)
        val ringTap = (test + 1 until code.size).first { code[it].shape()?.let { shape -> Regex(TAP_SHAPE).matches(shape) } == true }
        assertTrue("$label: the ring's tap is on the photo's side", ringTap < avatarSide)
        val avatarTap = (avatarSide until code.size).first { at ->
            code[at].methodReference()?.parameterTypes?.map(CharSequence::toString)?.contains(COIN_FLIP_VIEW) == true
        }
        val ringType = code[avatarTap].methodReference()!!.parameterTypes.last().toString()
        val ringRead = (test + 1 until code.size).first { code[it].opcode == Opcode.IGET_OBJECT && code[it].fieldReference()?.type == ringType }
        val holder = (code[ringRead] as TwoRegisterInstruction).registerB
        val ringClass = FixtureDex.classes(bundle, setOf(ringType))[ringType] ?: throw AssertionError("$label: no $ringType")
        val fieldTypes = ringClass.fields.map { it.type }.filter { it.startsWith("LX/") }.toSet()
        val enums = FixtureDex.classes(bundle, fieldTypes + sideType).values
        // The ring's state: the enum naming NO_REELS beside the states with a story.
        val states = ringClass.fields.filter { field ->
            enums.firstOrNull { it.type == field.type }?.let { kinds ->
                val names = kinds.methods.filter { it.name == "<clinit>" }.flatMap { it.code() }.mapNotNull { it.stringLoaded() }
                kinds.superclass == "Ljava/lang/Enum;" && NO_STORY_STATE in names && "UNSEEN_STORY" in names && "LIVE" in names
            } == true
        }
        val state = states.singleOrNull() ?: throw AssertionError("$label: expected one ring state on $ringType, found ${states.map { it.name }}")

        val headerType = code[ringRead].fieldReference()!!.definingClass
        val headerClass = FixtureDex.classes(bundle, setOf(headerType))[headerType] ?: throw AssertionError("$label: no $headerType")
        val context = PatchContexts.of((readerClasses + ringClass + headerClass + enums + ExtensionDex.classDef(RING_TAP)).distinctBy { it.type })
        val check = context.findCoinSide() ?: throw AssertionError("$label: the patch found no tap on the turning picture")
        val where = "$label: ${check.type}->${check.name}"
        assertEquals("$where: the tap", "${stock.definingClass}->${stock.name}", "${check.type}->${check.name}")
        assertEquals("$where: right after the photo's side loads", read + 2, check.at)
        assertEquals("$where: the test", test, check.test)
        assertEquals("$where: the side's register", side, check.side)
        assertEquals("$where: the photo's side's register", photo, check.photo)
        assertEquals("$where: the side's enum", sideType, check.sideType)
        assertEquals("$where: the ring's holder", holder, check.holder)
        assertEquals("$where: the ring", code[ringRead].fieldReference()!!.text(), check.ring)
        assertEquals("$where: its state", "${state.definingClass}->${state.name}:${state.type}", check.state)
        // The borrowed local is written before anything reads it, from the hook's place on.
        val firstUse = (check.at until code.size).first { at -> code[at].registerList().contains(check.free) }
        assertTrue("$where: v${check.free} is written first, at $firstUse", code[firstUse].opcode.setsRegister() && registerOf(code[firstUse]) == check.free)
        assertTrue("$where: and isn't read there", code[firstUse].registerList().drop(1).none { it == check.free })

        val method = context.mutableClassDefBy(check.type).methods.single {
            it.name == check.name && it.returnType == check.returnType && it.parameterTypes.map(CharSequence::toString) == check.parameters
        }
        // #823, a fifth time: the header the tap holds is the one from the profile's first draw, so it
        // goes with its account's id to coinHeader first, and the tap reads the ring off the answer.
        val build = context.findCoinHeaderBuild(check) ?: throw AssertionError("$where: no constructor of $headerType found")
        val userId = "${ringClass.type}->$RING_USER_ID()Ljava/lang/String;"
        assertEquals("$where: the header built", headerType, build.type)
        assertEquals("$where: the ring's getter of the account's id", userId, build.userId)
        assertEquals(
            "$where: the constructor the contract names, the coin's config first and two booleans last",
            listOf("Lcom/instagram/avatars/coinflip/AvatarCoinFlipConfig;", "Z", "Z"),
            listOf(build.parameters.first()) + build.parameters.takeLast(2),
        )
        val path = NeutralNativePath(method)
        context.applyCoinSide(check, build)
        val patched = method.code()
        assertEquals(
            "$where: the newer header's opcodes",
            listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST),
            (check.at..check.at + 5).map { patched[it].opcode },
        )
        assertEquals("$where: the ring off the header held", listOf(check.free, holder), (patched[check.at] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$where: its account's id", userId, patched[check.at + 1].referenceText())
        val newer = patched[check.at + 3] as FiveRegisterInstruction
        assertEquals("$where: to the hook", RING_TAP_COIN_HEADER_HOOK, patched[check.at + 3].referenceText())
        assertEquals("$where: handed the id and the header held", listOf(check.free, holder), listOf(newer.registerC, newer.registerD).take(newer.registerCount))
        assertEquals("$where: the answer on the holder's register", holder, registerOf(patched[check.at + 4]))
        assertEquals("$where: cast back to the header", listOf(holder.toString(), headerType), listOf(registerOf(patched[check.at + 5]).toString(), patched[check.at + 5].referenceText()))
        val at = check.at + 6
        assertEquals(
            "$where: the hook's opcodes",
            listOf(Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST),
            (at..at + 4).map { patched[it].opcode },
        )
        assertEquals("$where: the ring off its holder", listOf(check.free, holder), (patched[at] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$where: the ring", check.ring, patched[at].fieldReference()!!.text())
        assertEquals("$where: then its state", listOf(check.free, check.free), (patched[at + 1] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$where: the state", check.state, patched[at + 1].fieldReference()!!.text())
        assertEquals("$where: the hook", RING_TAP_COIN_SIDE_HOOK, patched[at + 2].referenceText())
        val hook = patched[at + 2] as FiveRegisterInstruction
        assertEquals("$where: handed the side, the photo's side and the state", listOf(side, photo, check.free), listOf(hook.registerC, hook.registerD, hook.registerE))
        assertEquals("$where: and only those", 3, hook.registerCount)
        assertEquals("$where: the answer on the side's register", side, registerOf(patched[at + 3]))
        assertEquals("$where: cast back to the side's enum", side, registerOf(patched[at + 4]))
        assertEquals("$where: to that enum", sideType, patched[at + 4].referenceText())
        assertEquals("$where: Instagram's test after it", Opcode.IF_NE, patched[test + 11].opcode)
        assertEquals("$where: one hook", 1, patched.count { it.referenceText() == RING_TAP_COIN_SIDE_HOOK })
        path.assertPreserved(where, method, (check.at..at + 4).toSet())

        // Every header Instagram builds goes to coinBound with its account's id right before the
        // constructor returns, past the call when the ring is null.
        val constructor = context.mutableClassDefBy(headerType).methods.single {
            it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == build.parameters
        }
        val built = constructor.code()
        val ringStore = built.indexOfFirst { it.opcode == Opcode.IPUT_OBJECT && it.fieldReference()?.text() == check.ring }
        assertEquals("$where: the ring stored from v${build.ring}", build.ring, (built[ringStore] as TwoRegisterInstruction).registerA)
        assertEquals("$where: the constructor's one return, last", listOf(Opcode.RETURN_VOID), built.filter { it.opcode == Opcode.RETURN_VOID }.map { it.opcode })
        assertEquals("$where: at its end", built.lastIndex, build.at)
        context.applyCoinHeaderBuild(build)
        val bound = constructor.code()
        assertEquals(
            "$where: the build's hook",
            listOf(Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_STATIC, Opcode.RETURN_VOID),
            (build.at..build.at + 4).map { bound[it].opcode },
        )
        assertEquals("$where: a null ring goes past", build.at + 4, (bound[build.at] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$where: the id off the ring", listOf(build.ring), (bound[build.at + 1] as FiveRegisterInstruction).let { listOf(it.registerC).take(it.registerCount) })
        assertEquals("$where: its getter", userId, bound[build.at + 1].referenceText())
        val kept = bound[build.at + 3] as FiveRegisterInstruction
        assertEquals("$where: coinBound", RING_TAP_COIN_BOUND_HOOK, bound[build.at + 3].referenceText())
        assertEquals("$where: handed the id and the header", listOf(build.ring, build.self), listOf(kept.registerC, kept.registerD).take(kept.registerCount))
        assertEquals("$where: the rest of the constructor stands", built.dropLast(1).map { it.opcode }, bound.take(build.at).map { it.opcode })
    }

    private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.shape(): String? = methodReference()?.let { "(${it.parameterTypes.joinToString("")})${it.returnType}" }

    private fun Instruction.stringLoaded(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    private fun FieldReference.text(): String = "$definingClass->$name:$type"

    /** The registers this instruction names, its first (the one it writes, if it writes one) first. */
    private fun Instruction.registerList(): List<Int> = when (this) {
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is ThreeRegisterInstruction -> listOf(registerA, registerB, registerC)
        is TwoRegisterInstruction -> listOf(registerA, registerB)
        is OneRegisterInstruction -> listOf(registerA)
        else -> emptyList()
    }

    @Test
    fun anExtensionWithoutTheHookFailsThePatch() {
        val missing = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(tap())).findRingTap() }
        assertTrue(missing.message, missing.message!!.contains("the extension has no $RING_TAP"))
    }

    @Test
    fun aBuildWithoutTheFlagLeavesTheRestOfThePatchIn() {
        assertNull(PatchContexts.of(listOf(ExtensionDex.classDef(RING_TAP))).findRingTap())
    }

    /** A read of the flag anywhere but the profile picture's tap is never answered. */
    @Test
    fun aReadOutsideTheTapIsLeftAlone() {
        assertNull(PatchContexts.of(listOf(tap(strings = emptyList()), ExtensionDex.classDef(RING_TAP))).findRingTap())
    }

    @Test
    fun theTapsReadIsAnsweredOnItsOwnRegister() {
        val context = PatchContexts.of(listOf(tap(), tap(type = OTHER, strings = emptyList()), ExtensionDex.classDef(RING_TAP)))
        val read = context.findRingTap() ?: throw AssertionError("the stand-in tap wasn't found")
        assertEquals(TAP, read.type)
        assertEquals(3, read.moveResult)
        assertEquals(1, read.register)
        assertNull("a tap that never looks in the store gets only the flag's answer", context.findStoredStoryCheck(read))
        assertNull("a tap with no test for LIVE lets nothing through", context.findLiveRingCheck(read))

        context.applyRingTap(read)

        assertAnswered("stand-in", context.mutableClassDefBy(TAP).methods.single(), 3, 1)
        val other = context.mutableClassDefBy(OTHER).methods.single().code()
        assertTrue("the other read is left alone", other.none { it.referenceText() == RING_TAP_HOOK })
    }

    @Test
    fun eachDeclaredBuildAnswersTheTapsRead() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                answers(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildAnswersTheTapsReadToo() {
        for (base in Fixtures.otherBuilds()) answers(base, base.parentFile.name)
    }

    private fun answers(bundle: File, label: String) {
        val classes = FixtureDex.classesLoadingAny(bundle, setOf(TAP_PICTURE, PROFILE_HEADER)) { classDef ->
            classDef.methods.any { method -> method.code().any { it.loadsFlag() } }
        }
        val byType = classes.associateBy { it.type }
        val taps = classes.flatMap { it.methods }.filter { method ->
            method.code().any { it.loadsFlag() } &&
                FixtureDex.loads(method, TAP_PICTURE, byType) && FixtureDex.loads(method, PROFILE_HEADER, byType)
        }
        val stock = taps.singleOrNull() ?: throw AssertionError("$label: expected one tap reading the flag, found ${taps.map { "${it.definingClass}->${it.name}" }}")
        val stockCode = stock.code()
        val load = stockCode.indices.single { stockCode[it].loadsFlag() }
        val call = (load + 1..load + 4).first { (stockCode[it] as? ReferenceInstruction)?.reference is MethodReference }
        val result = call + 1
        assertEquals("$label: the read's move-result", Opcode.MOVE_RESULT, stockCode[result].opcode)
        val register = (stockCode[result] as OneRegisterInstruction).registerA
        val test = stockCode[result + 1]
        assertTrue("$label: Instagram tests the answer right away", test.opcode == Opcode.IF_EQZ || test.opcode == Opcode.IF_NEZ)
        assertEquals("$label: on the read's register", register, (test as OneRegisterInstruction).registerA)

        // The rule in scripts/injected-mutation-contracts.txt picks this method alone.
        assertTrue("$label: the tap is an instance method", !AccessFlags.STATIC.isSet(stock.accessFlags))
        val shape = "(${stock.parameterTypes.joinToString("")})${stock.returnType}"
        assertTrue("$label: the tap's shape $shape", Regex(TAP_SHAPE).matches(shape))

        // The store and the class holding Instagram's Integer constants, which the tap only names.
        val have = classes.mapTo(HashSet()) { it.type }
        val named = stockCode.mapNotNull { instruction ->
            when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                is FieldReference -> reference.definingClass
                is MethodReference -> reference.definingClass
                else -> null
            }
        }.filter { it.startsWith("LX/") && it !in have }.toSet()
        val extra = FixtureDex.classes(bundle, named).values
        val context = PatchContexts.of(classes + extra + ExtensionDex.classDef(RING_TAP))
        val read = context.findRingTap() ?: throw AssertionError("$label: the patch found no tap")
        val where = "$label: ${read.type}->${read.name}"
        assertEquals("$where: the tap", "${stock.definingClass}->${stock.name}", "${read.type}->${read.name}")
        assertEquals("$where: the read", result, read.moveResult)
        assertEquals("$where: its register", register, read.register)

        // #823 again: the store's story for an account you don't follow has nothing loaded, and that ask shows the picture.
        val stored = context.findStoredStoryCheck(read) ?: throw AssertionError("$where: no look for a stored story after the flag")
        assertTrue("$where: the look comes after the flag", stored.moveResult > result)
        val asked = (stockCode[stored.moveResult - 1] as ReferenceInstruction).reference as MethodReference
        assertEquals("$where: the ask takes the session alone", listOf(SESSION), asked.parameterTypes.map(CharSequence::toString))
        assertEquals("$where: and answers a boolean", "Z", asked.returnType)
        assertEquals("$where: its answer", registerOf(stockCode[stored.moveResult]), stored.register)

        // #823, a live ring: the tap's one test of the ring's state against LIVE, the Integer 0, lands where the flag's no does.
        val extras = extra.associateBy { it.type }
        val picture = targetOf(stockCode, result + 1)
        val liveTests = (0 until load).filter { at ->
            val field = (stockCode.getOrNull(at - 1) as? ReferenceInstruction)?.reference as? FieldReference
            stockCode[at].opcode == Opcode.IF_EQ && stockCode[at - 1].opcode == Opcode.SGET_OBJECT && field != null &&
                extras[field.definingClass]?.let { boxedValues(it)[field.name] } == 0
        }
        val liveTest = liveTests.singleOrNull() ?: throw AssertionError("$where: expected one test for LIVE before the flag, found $liveTests")
        assertEquals("$where: LIVE goes to the picture, as the flag's no does", picture, targetOf(stockCode, liveTest))
        val live = context.findLiveRingCheck(read) ?: throw AssertionError("$where: the patch found no test for LIVE")
        assertEquals("$where: the test for LIVE", liveTest, live.test)
        assertEquals("$where: LIVE's register", registerOf(stockCode[liveTest - 1]), live.live)
        val compared = stockCode[liveTest] as TwoRegisterInstruction
        assertEquals("$where: the state's register", setOf(compared.registerA, compared.registerB), setOf(live.state, live.live))

        // #823, a live the store holds under its broadcast: the look by account comes back null, and the store's finder of a live takes its turn.
        val lookup = stored.lookup
        val looked = (stockCode[lookup] as ReferenceInstruction).reference as MethodReference
        val fetched = (stockCode[lookup - 2] as ReferenceInstruction).reference as MethodReference
        val fallback = context.findLiveFallback(read, stored) ?: throw AssertionError("$where: no second look for a live")
        assertEquals("$where: before the look's null test", Opcode.IF_EQZ, stockCode[fallback.test].opcode)
        assertEquals("$where: on the look's answer", registerOf(stockCode[lookup + 1]), fallback.reel)
        assertEquals("$where: the null test shows the picture", picture, targetOf(stockCode, fallback.test))
        assertEquals("$where: the store comes from the same call", fetched.toString(), fallback.getter.toString())
        assertEquals("$where: the account's id", (stockCode[lookup] as FiveRegisterInstruction).registerD, fallback.id)
        // 458 writes the look's answer over the id, so the second look needs a copy made before the look.
        assertEquals("$where: the look", lookup, fallback.lookup)
        assertEquals("$where: the store's register", (stockCode[lookup] as FiveRegisterInstruction).registerC, fallback.store)
        val kept = fallback.kept
        assertEquals("$where: a copy of the id exactly when the answer replaces it", fallback.id == fallback.reel, kept != null)
        if (kept != null) {
            val locals = stock.implementation!!.registerCount - stock.parameterTypes.sumOf { if (it.toString() in setOf("J", "D")) 2 as Int else 1 } - 1
            assertTrue("$where: the copy's register v$kept is a local", kept in 0 until locals)
            assertTrue("$where: and none the second look reads", kept !in setOf(fallback.store, fallback.reel, fallback.session))
            assertTrue("$where: the look and its null test leave v$kept alone", (lookup..lookup + 2).none { kept in stockCode[it].registerList() })
        }
        val copy = if (kept != null) 1 else 0
        val store = extras[looked.definingClass] ?: throw AssertionError("$where: no ${looked.definingClass}")
        val finders = store.methods.filter { method ->
            method.name != looked.name && method.returnType == looked.returnType &&
                method.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;") &&
                method.code().any { (it as? ReferenceInstruction)?.reference?.toString() == "Ljava/util/Map;->values()Ljava/util/Collection;" }
        }
        assertEquals("$where: the store's one look through its stories by account", finders.map { it.name }, listOf(fallback.finder.name))

        val method = context.mutableClassDefBy(read.type).methods.single {
            it.name == read.name && it.parameterTypes.map(CharSequence::toString) == read.parameters
        }
        val path = NeutralNativePath(method)
        context.applyStoredStoryCheck(read, stored)
        context.applyLiveFallback(read, fallback)
        context.applyRingTap(read)
        context.applyLiveRingCheck(read, live)
        // Two before the test for LIVE, two after the flag's read, ten before the null test (one of them
        // in front of the look when the id needs a copy), two after the ask.
        assertLiveLetThrough(where, method, liveTest, live)
        assertAnswered(where, method, result + 2, register)
        assertLooksForLive(where, method, fallback.test + 4 + copy, fallback)
        assertLoaded(where, method, stored.moveResult + 14, stored.register)
        path.assertPreserved(
            where, method,
            setOf(liveTest, liveTest + 1, result + 3, result + 4, stored.moveResult + 15, stored.moveResult + 16) +
                (fallback.test + 4 + copy..fallback.test + 13) + (if (kept != null) setOf(lookup + 4) else emptySet()),
        )
    }

    /** The test for LIVE at [at] now gets LIVE through the hook, handed the state and LIVE, back on LIVE's register. */
    private fun assertLiveLetThrough(what: String, method: Method, at: Int, check: LiveRingCheck) {
        val code = method.code()
        assertEquals("$what: one LIVE hook", listOf(at), code.indices.filter { code[it].referenceText() == RING_TAP_LIVE_HOOK })
        val hook = code[at] as FiveRegisterInstruction
        assertEquals("$what: handed the state, then LIVE", listOf(check.state, check.live), listOf(hook.registerC, hook.registerD))
        assertEquals("$what: and only those", 2, hook.registerCount)
        assertEquals("$what: LIVE comes back", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
        assertEquals("$what: on its register", check.live, registerOf(code[at + 1]))
        assertEquals("$what: right before Instagram's test", Opcode.IF_EQ, code[at + 2].opcode)
        val branches = (method.implementation!!.instructions.toList()).mapIndexedNotNull { index, instruction ->
            (instruction as? BuilderOffsetInstruction)?.target?.location?.index?.takeIf { it == at + 2 }?.let { index }
        }
        assertEquals("$what: nothing jumps past the hook onto the test", emptyList<Int>(), branches)
    }

    /** A goto of any width as GOTO: the patcher writes the look's jump to Instagram's own null test as goto/16. */
    private fun kind(opcode: Opcode) = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    /**
     * The second look, [at] the null test's old place: ten instructions, then the null test itself.
     * With a kept copy of the id it's nine, on the store the look used, and the copy is made right
     * in front of the look.
     */
    private fun assertLooksForLive(what: String, method: Method, at: Int, fallback: LiveFallback) {
        val code = method.implementation!!.instructions.toList()
        val reel = fallback.reel
        val kept = fallback.kept
        if (kept != null) {
            assertEquals(
                "$what: the second look's opcodes",
                listOf(
                    Opcode.IF_NEZ, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.MOVE_OBJECT_FROM16,
                    Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.GOTO, Opcode.CONST_4, Opcode.IF_EQZ,
                ),
                (at..at + 9).map { kind(code[it].opcode) },
            )
            fun target(index: Int) = (code[index] as BuilderOffsetInstruction).target.location.index
            assertEquals("$what: a story from the store goes straight to Instagram's null test", at + 9, target(at))
            assertEquals("$what: the switch off skips to the null register", at + 8, target(at + 3))
            assertEquals("$what: a live found goes to Instagram's null test", at + 9, target(at + 7))
            assertEquals("$what: the switch is asked", RING_TAP_LOOK_FOR_LIVE_HOOK, code[at + 1].referenceText())
            val back = code[at + 4] as TwoRegisterInstruction
            assertEquals("$what: the kept id comes back on the look's register", listOf(reel, kept), listOf(back.registerA, back.registerB))
            assertEquals("$what: the store's finder of a live", fallback.finder.toString(), code[at + 5].referenceText())
            val find = code[at + 5] as FiveRegisterInstruction
            assertEquals("$what: on the look's store, for the account", listOf(fallback.store, reel), listOf(find.registerC, find.registerD))
            assertEquals("$what: and only those", 2, find.registerCount)
            assertEquals("$what: every write is the look's register", listOf(reel, reel, reel, reel),
                listOf(at + 2, at + 4, at + 6, at + 8).map { registerOf(code[it]) })
            assertEquals("$what: Instagram's null test on that register", reel, registerOf(code[at + 9]))
            assertEquals("$what: one look for a live", 1, code.count { it.referenceText() == RING_TAP_LOOK_FOR_LIVE_HOOK })
            // The look sits three before the second look: the copy, the look, its answer.
            val copy = code[at - 3]
            assertEquals("$what: the id is copied right before the look", Opcode.MOVE_OBJECT_FROM16, copy.opcode)
            assertEquals("$what: from the id's register to the kept one", listOf(kept, fallback.id),
                listOf((copy as TwoRegisterInstruction).registerA, copy.registerB))
            val look = code[at - 2] as FiveRegisterInstruction
            assertEquals("$what: then the look, on the store and the id", listOf(fallback.store, fallback.id), listOf(look.registerC, look.registerD))
            assertEquals("$what: whose answer replaces the id", fallback.id, registerOf(code[at - 1]))
            val jumps = code.mapIndexedNotNull { index, instruction ->
                (instruction as? BuilderOffsetInstruction)?.target?.location?.index?.takeIf { it == at - 2 }?.let { index }
            }
            assertEquals("$what: nothing jumps past the copy onto the look", emptyList<Int>(), jumps)
            return
        }
        assertEquals(
            "$what: the second look's opcodes",
            listOf(
                Opcode.IF_NEZ, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT_OBJECT,
                Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.GOTO, Opcode.CONST_4, Opcode.IF_EQZ,
            ),
            (at..at + 10).map { kind(code[it].opcode) },
        )
        fun target(index: Int) = (code[index] as BuilderOffsetInstruction).target.location.index
        assertEquals("$what: a story from the store goes straight to Instagram's null test", at + 10, target(at))
        assertEquals("$what: the switch off skips to the null register", at + 9, target(at + 3))
        assertEquals("$what: a live found goes to Instagram's null test", at + 10, target(at + 8))
        assertEquals("$what: the switch is asked", RING_TAP_LOOK_FOR_LIVE_HOOK, code[at + 1].referenceText())
        assertEquals("$what: the store from the session", fallback.getter.toString(), code[at + 4].referenceText())
        assertEquals("$what: on the session's register", fallback.session, (code[at + 4] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the store's finder of a live", fallback.finder.toString(), code[at + 6].referenceText())
        val find = code[at + 6] as FiveRegisterInstruction
        assertEquals("$what: on the store, for the account", listOf(reel, fallback.id), listOf(find.registerC, find.registerD))
        assertEquals("$what: every write is the look's register", listOf(reel, reel, reel, reel),
            listOf(at + 2, at + 5, at + 7, at + 9).map { registerOf(code[it]) })
        assertEquals("$what: Instagram's null test on that register", reel, registerOf(code[at + 10]))
        assertEquals("$what: one look for a live", 1, code.count { it.referenceText() == RING_TAP_LOOK_FOR_LIVE_HOOK })
    }

    /** What each static Integer field of [holder] is set to in its static initializer, by name. */
    private fun boxedValues(holder: ClassDef): Map<String, Int> {
        val code = holder.methods.firstOrNull { it.name == "<clinit>" }?.code().orEmpty()
        val values = mutableMapOf<String, Int>()
        for (at in 3 until code.size) {
            val put = code[at].takeIf { it.opcode == Opcode.SPUT_OBJECT } ?: continue
            val box = code[at - 2].referenceText() ?: continue
            if (box != "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;") continue
            val literal = code[at - 3] as? NarrowLiteralInstruction ?: continue
            values[((put as ReferenceInstruction).reference as FieldReference).name] = literal.narrowLiteral
        }
        return values
    }

    private fun targetOf(code: List<Instruction>, at: Int): Int {
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        return addresses.indexOf(addresses[at] + (code[at] as OffsetInstruction).codeOffset)
    }

    private fun registerOf(instruction: Instruction): Int = (instruction as OneRegisterInstruction).registerA

    /** The stored story's ask, its answer at [result] on [register], goes through the hook on that register and comes back there. */
    private fun assertLoaded(what: String, method: Method, result: Int, register: Int) {
        val code = method.code()
        assertEquals("$what: one stored story hook", listOf(result + 1), code.indices.filter { code[it].referenceText() == RING_TAP_LOADED_HOOK })
        assertEquals("$what: right after the ask's answer", Opcode.MOVE_RESULT, code[result].opcode)
        val hook = code[result + 1]
        assertEquals("$what: a static range call", Opcode.INVOKE_STATIC_RANGE, hook.opcode)
        assertEquals("$what: handed the ask's answer", register, (hook as RegisterRangeInstruction).startRegister)
        assertEquals("$what: and only that", 1, hook.registerCount)
        assertEquals("$what: the answer comes back", Opcode.MOVE_RESULT, code[result + 2].opcode)
        assertEquals("$what: on the same register", register, registerOf(code[result + 2]))
    }

    private fun assertAnswered(what: String, method: Method, result: Int, register: Int) {
        val code = method.code()
        assertEquals("$what: one hook", listOf(result + 1), code.indices.filter { code[it].referenceText() == RING_TAP_HOOK })
        val hook = code[result + 1]
        assertEquals("$what: a static range call", Opcode.INVOKE_STATIC_RANGE, hook.opcode)
        assertEquals("$what: handed the read's answer", register, (hook as RegisterRangeInstruction).startRegister)
        assertEquals("$what: and only that", 1, hook.registerCount)
        assertEquals("$what: the answer comes back", Opcode.MOVE_RESULT, code[result + 2].opcode)
        assertEquals("$what: on the same register", register, (code[result + 2] as OneRegisterInstruction).registerA)
    }

    private fun Instruction.loadsFlag(): Boolean =
        opcode == Opcode.CONST_WIDE && (this as WideLiteralInstruction).wideLiteral == STORY_FIRST_FLAG

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private companion object {
        const val TAP = "LX/0Inj;"
        const val OTHER = "LX/0Zzz;"
        const val CONFIG = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;"
        const val LOGGER = "LX/0Log;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"

        /** The tap's shape on every 456 and 457 build: a context, the picture's bounds, the view, three of Instagram's own and a callback. */
        const val TAP_SHAPE = "\\(Landroid/content/Context;Landroid/graphics/RectF;Landroid/view/View;LX/[^;]+;LX/[^;]+;LX/[^;]+;Lkotlin/jvm/functions/Function0;\\)V"

        /** A stand-in tap: it reads the flag into v1, skips past logging [strings] when it's off, as the real one tests it. */
        fun tap(type: String = TAP, strings: List<String> = listOf(TAP_PICTURE, PROFILE_HEADER)): ClassDef {
            val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
            val logs = strings.flatMap { string ->
                listOf<Instruction>(
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(string)),
                    ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(LOGGER, "log", listOf("Ljava/lang/String;"), "V")),
                )
            }
            // A const-string is two code units and a call three, so the branch lands on the return.
            val code = listOf<Instruction>(
                ImmutableInstruction51l(Opcode.CONST_WIDE, 2, STORY_FIRST_FLAG),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference(CONFIG)),
                ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 3, 0, 2, 3, 0, 0, ImmutableMethodReference(CONFIG, "Be3", listOf("J"), "Z")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
                ImmutableInstruction21t(Opcode.IF_EQZ, 1, 2 + 5 * strings.size),
            ) + logs + ImmutableInstruction10x(Opcode.RETURN_VOID)
            return ImmutableClassDef(
                type, instance, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod(type, "EMg", null, "V", instance, null, null, ImmutableMethodImplementation(5, code, null, null))),
            )
        }
    }
}
