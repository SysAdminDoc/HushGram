/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seen

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.MethodHandleType
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodHandleReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodHandleEncodedValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryRetryOwnershipTest {
    @Test fun aCountThatErasesPendingItemsRefusesBeforeMutation() = forInputs(::aCountThatErasesPendingItemsRefusesBeforeMutationCheck)

    @Test fun aCountThatErasesPendingItemsRefusesBeforeMutationOnEachOtherBuildToo() = forOtherInputs(::aCountThatErasesPendingItemsRefusesBeforeMutationCheck)

    @Test fun anAccountGetterThatErasesPendingItemsRefusesBeforeMutation() = forInputs(::anAccountGetterThatErasesPendingItemsRefusesBeforeMutationCheck)

    @Test fun anAccountGetterThatErasesPendingItemsRefusesBeforeMutationOnEachOtherBuildToo() = forOtherInputs(::anAccountGetterThatErasesPendingItemsRefusesBeforeMutationCheck)

    @Test fun aCountCannotHideANativeOrAbstractBody() = forInputs(::aCountCannotHideANativeOrAbstractBodyCheck)

    @Test fun aCountCannotHideANativeOrAbstractBodyOnEachOtherBuildToo() = forOtherInputs(::aCountCannotHideANativeOrAbstractBodyCheck)

    @Test fun anAccountGetterCannotHideANativeOrAbstractBody() = forInputs(::anAccountGetterCannotHideANativeOrAbstractBodyCheck)

    @Test fun anAccountGetterCannotHideANativeOrAbstractBodyOnEachOtherBuildToo() = forOtherInputs(::anAccountGetterCannotHideANativeOrAbstractBodyCheck)

    @Test fun aNativeBridgeCannotEvadeQueueDiscoveryByDroppingItsDexBody() = forInputs(::aNativeBridgeCannotEvadeQueueDiscoveryByDroppingItsDexBodyCheck)

    @Test fun aNativeBridgeCannotEvadeQueueDiscoveryByDroppingItsDexBodyOnEachOtherBuildToo() = forOtherInputs(::aNativeBridgeCannotEvadeQueueDiscoveryByDroppingItsDexBodyCheck)

    @Test fun aSubclassOwnerAliasCannotCallTheFinalStoryBuilder() = forInputs(::aSubclassOwnerAliasCannotCallTheFinalStoryBuilderCheck)

    @Test fun aSubclassOwnerAliasCannotCallTheFinalStoryBuilderOnEachOtherBuildToo() = forOtherInputs(::aSubclassOwnerAliasCannotCallTheFinalStoryBuilderCheck)

    @Test fun aSubclassOwnerAliasCannotHideAnEncodedBuilderHandle() = forInputs(::aSubclassOwnerAliasCannotHideAnEncodedBuilderHandleCheck)

    @Test fun aSubclassOwnerAliasCannotHideAnEncodedBuilderHandleOnEachOtherBuildToo() = forOtherInputs(::aSubclassOwnerAliasCannotHideAnEncodedBuilderHandleCheck)

    @Test fun theConstructorMustCaptureItsAccountArgument() = forInputs(::theConstructorMustCaptureItsAccountArgumentCheck)

    @Test fun theConstructorMustCaptureItsAccountArgumentOnEachOtherBuildToo() = forOtherInputs(::theConstructorMustCaptureItsAccountArgumentCheck)

    @Test fun aUserIdGetterMustReadTheNativeFinalField() = forInputs(::aUserIdGetterMustReadTheNativeFinalFieldCheck)

    @Test fun aUserIdGetterMustReadTheNativeFinalFieldOnEachOtherBuildToo() = forOtherInputs(::aUserIdGetterMustReadTheNativeFinalFieldCheck)

    @Test fun theFinalStoreCannotReplaceTheSharedAccountGetter() = forInputs(::theFinalStoreCannotReplaceTheSharedAccountGetterCheck)

    @Test fun theFinalStoreCannotReplaceTheSharedAccountGetterOnEachOtherBuildToo() = forOtherInputs(::theFinalStoreCannotReplaceTheSharedAccountGetterCheck)

    @Test fun aCountCannotAliasItsTwoAccumulatedSizes() = forInputs(::aCountCannotAliasItsTwoAccumulatedSizesCheck)

    @Test fun aCountCannotAliasItsTwoAccumulatedSizesOnEachOtherBuildToo() = forOtherInputs(::aCountCannotAliasItsTwoAccumulatedSizesCheck)

    @Test fun thePreselectionAssertionMustUseTheSnapshotIterator() = forInputs(::thePreselectionAssertionMustUseTheSnapshotIteratorCheck)

    @Test fun thePreselectionAssertionMustUseTheSnapshotIteratorOnEachOtherBuildToo() = forOtherInputs(::thePreselectionAssertionMustUseTheSnapshotIteratorCheck)

    @Test fun assertionInitializationCannotRunBeforeSelection() = forInputs(::assertionInitializationCannotRunBeforeSelectionCheck)

    @Test fun assertionInitializationCannotRunBeforeSelectionOnEachOtherBuildToo() = forOtherInputs(::assertionInitializationCannotRunBeforeSelectionCheck)

    private fun aCountThatErasesPendingItemsRefusesBeforeMutationCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val queue = found.queue!!
    val count = owner.sweep(queue).call(queue.sweepAt(2))
    val pending = owner.claim(queue).reference(4)
    val changed = storyQueueMethod(owner.type, count.name, emptyList(), "I", 2, """
        iget-object v0, p0, $pending
        invoke-virtual { v0 }, Ljava/util/AbstractMap;->clear()V
        const/4 v0, 0x0
        return v0
    """)
    val map = linkedMapOf("held" to "unmarked original")
    map.clear()
    assertTrue("the substituted count removes held items before the selector can run", map.isEmpty())
    refused(replace(classes, owner, owner.methods.map { if (it.toString() == count.toString()) changed else it }))
    }

    private fun anAccountGetterThatErasesPendingItemsRefusesBeforeMutationCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val pending = owner.claim(found.queue!!).reference(4)
    val getter = owner.methods.single { it.name == found.sessionGetter && it.returnType == USER_SESSION }
    val changed = storyQueueMethod(owner.type, getter.name, emptyList(), USER_SESSION, 2, """
        iget-object v0, p0, $pending
        invoke-virtual { v0 }, Ljava/util/AbstractMap;->clear()V
        iget-object v0, p0, ${getter.reference(0)}
        return-object v0
    """)
    refused(replace(classes, owner, owner.methods.map { if (it == getter) changed else it }))
    }

    private fun aCountCannotHideANativeOrAbstractBodyCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val queue = found.queue!!
    val count = owner.methods.single { it.toString() == owner.sweep(queue).call(queue.sweepAt(2)).toString() }
    for (flag in listOf(AccessFlags.NATIVE, AccessFlags.ABSTRACT)) refused(flags(classes, count, count.accessFlags or flag.value))
    }

    private fun anAccountGetterCannotHideANativeOrAbstractBodyCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val getter = owner.methods.single { it.name == found.sessionGetter && it.returnType == USER_SESSION }
    for (flag in listOf(AccessFlags.NATIVE, AccessFlags.ABSTRACT)) refused(flags(classes, getter, getter.accessFlags or flag.value))
    }

    private fun aNativeBridgeCannotEvadeQueueDiscoveryByDroppingItsDexBodyCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val store = classes.single { it.type == found.store }
    val bridge = store.methods.single { it.name == found.retry!!.name }
    val native = ImmutableMethod(bridge.definingClass, bridge.name, bridge.parameters, bridge.returnType,
        bridge.accessFlags or AccessFlags.NATIVE.value, bridge.annotations, bridge.hiddenApiRestrictions, null)
    refused(replace(classes, store, store.methods.map { if (it == bridge) native else it }))
    }

    private fun aSubclassOwnerAliasCannotCallTheFinalStoryBuilderCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val bridge = classes.single { it.type == found.store }.methods.single { it.name == found.retry!!.name }
    for (alias in listOf("Lfixture/StorySubclass;", "Lapp/hushgram/extension/instagram/stories/StorySubclass;")) {
        val caller = storyQueueMethod(alias, "outside", listOf("Ljava/lang/Object;"), bridge.returnType, 3, """
            invoke-virtual { p0, p1 }, $alias->${bridge.name}(Ljava/lang/Object;)${bridge.returnType}
            move-result-object v0
            return-object v0
        """)
        refused(classes + ImmutableClassDef(alias, AccessFlags.PUBLIC.value, found.store, null, null, null, null, listOf(caller)))
    }
    }

    private fun aSubclassOwnerAliasCannotHideAnEncodedBuilderHandleCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val bridge = classes.single { it.type == found.store }.methods.single { it.name == found.retry!!.name }
    for (alias in listOf("Lfixture/StoryHandleSubclass;", "Lapp/hushgram/extension/instagram/stories/StoryHandleSubclass;")) {
        val handle = ImmutableMethodHandleReference(MethodHandleType.INVOKE_INSTANCE,
            ImmutableMethodReference(alias, bridge.name, bridge.parameterTypes, bridge.returnType))
        val field = ImmutableField(alias, "saved", "Ljava/lang/invoke/MethodHandle;",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value,
            ImmutableMethodHandleEncodedValue(handle), null, null)
        refused(classes + ImmutableClassDef(alias, AccessFlags.PUBLIC.value, found.store, null, null, null, listOf(field), null))
    }
    }

    private fun theConstructorMustCaptureItsAccountArgumentCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val constructor = owner.methods.single { it.name == "<init>" }
    refused(changed(classes, constructor, 1, "iput-object v0, p0, ${constructor.reference(1)}"))
    }

    private fun aUserIdGetterMustReadTheNativeFinalFieldCheck(classes: List<ClassDef>) {
    val session = classes.single { it.type == USER_SESSION }
    val getter = session.methods.single { it.name == "getUserId" && it.parameterTypes.isEmpty() }
    refused(changed(classes, getter, 0, "const/4 v0, 0x0"))
    }

    private fun theFinalStoreCannotReplaceTheSharedAccountGetterCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val store = classes.single { it.type == found.store }
    val shadow = storyQueueMethod(store.type, found.sessionGetter, emptyList(), USER_SESSION, 2, """
        const/4 v0, 0x0
        return-object v0
    """)
    refused(replace(classes, store, store.methods + shadow))
    }

    private fun aCountCannotAliasItsTwoAccumulatedSizesCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val queue = found.queue!!
    val count = owner.methods.single { it.toString() == owner.sweep(queue).call(queue.sweepAt(2)).toString() }
    val accumulator = count.implementation!!.instructions.toList()[4].namedRegisters().single()
    refused(changed(classes, count, 8, "add-int/2addr v$accumulator, v$accumulator"))
    }

    private fun thePreselectionAssertionMustUseTheSnapshotIteratorCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val run = owner.sweep(found.queue!!)
    if (run.copiesItsKeys()) {
        // 458 asserts the iterator inline: the assertion's own call, handed the owner with the marker.
        val marker = run.implementation!!.instructions.toList()[13].namedRegisters().single()
        refused(changed(classes, run, 14, "invoke-static { p0, v$marker }, ${run.call(14)}"))
        return
    }
    val at = found.queue!!.sweepAt(7)
    refused(changed(classes, run, at, "invoke-static { p0 }, ${run.call(at)}"))
    }

    private fun assertionInitializationCannotRunBeforeSelectionCheck(classes: List<ClassDef>) {
    val found = PatchContexts.of(classes).let { _ -> findStorySeen() }
    val owner = classes.single { it.type == found.queue!!.owner }
    val run = owner.sweep(found.queue!!)
    // The iterator's assertion, or on 458, which inlines it, the key check whose calls it copies.
    val check = if (run.copiesItsKeys()) run.call(23) else run.call(found.queue!!.sweepAt(7))
    val assertions = classes.single { it.type == check.definingClass }
    val initialize = storyQueueMethod(assertions.type, "<clinit>", emptyList(), "V", 0, """
        invoke-static { }, Lfixture/QueueState;->clearPending()V
        return-void
    """, static = true)
    refused(replace(classes, assertions, assertions.methods + initialize))
    }

    private fun forInputs(check: (List<ClassDef>) -> Unit) {
        check(StorySeenHookTest().standIns())
        check(StorySeenHookTest().standIns(splitQueue = true))
        for (bundle in Fixtures.files { it.name == "instagram-460.0.0.45.74-386614099.apks" }) {
            check(StorySeenHookTest().keptFixtureClasses(bundle))
        }
    }

    private fun forOtherInputs(check: (List<ClassDef>) -> Unit) {
        for (base in Fixtures.otherBuilds()) {
            try {
                check(StorySeenHookTest().keptFixtureClasses(base))
            } catch (failure: Throwable) {
                throw AssertionError("${base.parentFile.name}: ${failure.message}", failure)
            }
        }
    }

    private fun refused(classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        assertThrows(PatchException::class.java) { holdBackStoryViews() }
        for (type in classes) for (method in type.methods) {
            val after = context.classDefByOrNull(type.type)!!.methods.single { it.toString() == method.toString() }
            assertEquals("${method} changed before refusal", method.proof(), after.proof())
        }
    }

    private fun replace(classes: List<ClassDef>, owner: ClassDef, methods: Iterable<Method>) = classes.map {
        if (it.type != owner.type) it else ImmutableClassDef(owner.type, owner.accessFlags, owner.superclass, owner.interfaces,
            null, null, owner.fields, methods)
    }
    private fun changed(classes: List<ClassDef>, method: Method, at: Int, body: String): List<ClassDef> {
        val mutable = MutableMethod(ImmutableMethod.of(method))
        mutable.replaceInstruction(at, body)
        val owner = classes.single { it.type == method.definingClass }
        return replace(classes, owner, owner.methods.map { if (it == method) ImmutableMethod.of(mutable) else it })
    }
    private fun flags(classes: List<ClassDef>, method: Method, access: Int): List<ClassDef> {
        val changed = ImmutableMethod(method.definingClass, method.name, method.parameters, method.returnType,
            access, method.annotations, method.hiddenApiRestrictions, method.implementation)
        val owner = classes.single { it.type == method.definingClass }
        return replace(classes, owner, owner.methods.map { if (it == method) changed else it })
    }
    private fun Method.reference(at: Int) = (implementation!!.instructions.toList()[at] as ReferenceInstruction).reference

    /** The synchronized loop the queue runs, the hooked method itself through 455. */
    private fun ClassDef.sweep(queue: StoryRetryQueue) = methods.single { it.name == queue.sweep && it.parameterTypes.isEmpty() }

    /** [index] of the whole loop through 455, one earlier in 456's loop, which locks its receiver without a copy. */
    private fun StoryRetryQueue.sweepAt(index: Int) = if (parameters.isEmpty()) index else index - 1

    /** 458's loop (018M.A0O on 386421780) copies the keys itself, the patch's own test: a field read at 2. */
    private fun Method.copiesItsKeys() = implementation!!.instructions.toList().getOrNull(2)?.opcode == Opcode.IGET_OBJECT

    /** The claim the hook goes before, in the loop or in 456's outlined step. */
    private fun ClassDef.claim(queue: StoryRetryQueue): Method {
        val hooked = methods.single { it.name == queue.run && it.parameterTypes.map(Any::toString) == queue.parameters }
        return methods.single { it.toString() == hooked.call(queue.beforeClaim).toString() }
    }
    private fun Method.call(at: Int) = reference(at) as MethodReference
    private fun Method.proof() = implementation?.instructions?.toList()?.map { listOf(it.opcode,
        (it as? ReferenceInstruction)?.reference?.toString(), it.namedRegisters(),
        (it as? NarrowLiteralInstruction)?.narrowLiteral, (it as? OffsetInstruction)?.codeOffset) }
}
