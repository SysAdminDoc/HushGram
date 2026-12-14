/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.AnnotationVisibility
import com.android.tools.smali.dexlib2.MethodHandleType
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.DualReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotationElement
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction45cc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableCallSiteReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodHandleReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodProtoReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableArrayEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodTypeEncodedValue
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference
import java.nio.ByteBuffer

class DetachedCopyTest {
    @Test
    fun aCopyKeepsNoneOfItsDex() {
        val copied = copied { DetachedCopy.of(it) }
        assertTrue("the copy kept the dex it came from", gone(copied.dex))
        assertEquals(CALLER, copied.copy.type)
    }

    /** Why [DetachedCopy] exists, and that [gone] can tell: smali's own copy keeps the dex. */
    @Test
    fun smalisOwnCopyKeepsItsDex() {
        val copied = copied { ImmutableClassDef.of(it) }
        assertFalse("smali's copy let its dex go, so DetachedCopy may no longer be needed", gone(copied.dex))
        assertEquals(CALLER, copied.copy.type)
    }

    private class Copied(val copy: ClassDef, val dex: WeakReference<DexBackedDexFile>)

    /** Reads the class back from a dex and copies it, checking the copy says what the dex does. */
    private fun copied(copy: (ClassDef) -> ClassDef): Copied {
        val dex = DexBackedDexFile(OPCODES, ByteBuffer.wrap(written()))
        val original = dex.classes.single()
        val copied = copy(original)
        assertEquals(original.interfaces.toList(), copied.interfaces.toList())
        assertEquals(original.annotations.toSet(), copied.annotations.toSet())
        val before = original.methods.single().implementation!!.instructions.toList()
        val after = copied.methods.single().implementation!!.instructions.toList()
        assertEquals(before.map { it.opcode }, after.map { it.opcode })
        assertEquals(before.map { (it as? ReferenceInstruction)?.reference }, after.map { (it as? ReferenceInstruction)?.reference })
        assertEquals(
            before.map { (it as? DualReferenceInstruction)?.reference2 },
            after.map { (it as? DualReferenceInstruction)?.reference2 },
        )
        return Copied(copied, WeakReference(dex))
    }

    private fun gone(dex: WeakReference<*>): Boolean {
        repeat(20) {
            if (dex.get() == null) return true
            System.gc()
            Thread.sleep(25)
        }
        return dex.get() == null
    }

    /**
     * A class with every place a dex hands out a list of strings: its interfaces, and a method's
     * parameters in a call, a range call, a method handle, a call site, a method type and an
     * annotation's method.
     */
    private fun written(): ByteArray {
        val call = ImmutableMethodReference(CALLEE, "call", listOf("I", "Ljava/lang/String;"), "V")
        val shape = ImmutableMethodProtoReference(listOf("J", "Z"), "V")
        val boot = ImmutableMethodHandleReference(
            MethodHandleType.INVOKE_STATIC,
            ImmutableMethodReference(
                CALLEE, "boot",
                listOf("Ljava/lang/invoke/MethodHandles\$Lookup;", "Ljava/lang/String;", "Ljava/lang/invoke/MethodType;"),
                "Ljava/lang/invoke/CallSite;",
            ),
        )
        val code = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, call),
            ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 0, 2, ImmutableMethodReference(CALLEE, "range", listOf("I", "Ljava/lang/String;"), "V")),
            ImmutableInstruction21c(Opcode.CONST_METHOD_TYPE, 0, shape),
            ImmutableInstruction21c(Opcode.CONST_METHOD_HANDLE, 0, ImmutableMethodHandleReference(MethodHandleType.INVOKE_STATIC, call)),
            ImmutableInstruction45cc(
                Opcode.INVOKE_POLYMORPHIC, 2, 1, 2, 0, 0, 0,
                ImmutableMethodReference("Ljava/lang/invoke/MethodHandle;", "invoke", listOf("[Ljava/lang/Object;"), "Ljava/lang/Object;"),
                ImmutableMethodProtoReference(listOf("Ljava/lang/String;"), "V"),
            ),
            ImmutableInstruction35c(Opcode.INVOKE_CUSTOM, 1, 0, 0, 0, 0, 0, ImmutableCallSiteReference("site", boot, "go", ImmutableMethodProtoReference(listOf("I"), "V"), emptyList<EncodedValue>())),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val run = ImmutableMethod(CALLER, "run", null, "V", AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(4, code, null, null))
        val annotations = setOf(
            ImmutableAnnotation(
                AnnotationVisibility.SYSTEM, "Ldalvik/annotation/EnclosingMethod;",
                setOf(ImmutableAnnotationElement("value", ImmutableMethodEncodedValue(ImmutableMethodReference(CALLEE, "make", listOf("I", "J"), "V")))),
            ),
            ImmutableAnnotation(
                AnnotationVisibility.RUNTIME, "Lfixture/Shapes;",
                setOf(ImmutableAnnotationElement("value", ImmutableArrayEncodedValue(listOf(ImmutableMethodTypeEncodedValue(shape))))),
            ),
        )
        val caller = ImmutableClassDef(
            CALLER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", listOf("Ljava/lang/Runnable;", "Lfixture/Marked;"), null,
            annotations, null, listOf(run),
        )
        val pool = DexPool(OPCODES)
        pool.internClass(caller)
        val store = MemoryDataStore()
        pool.writeTo(store)
        return store.data
    }

    private companion object {
        const val CALLER = "Lfixture/Caller;"
        const val CALLEE = "Lfixture/Callee;"
        val OPCODES: Opcodes get() = Opcodes.forApi(28)
    }
}
