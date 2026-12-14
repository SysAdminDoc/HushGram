/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram

import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.AnnotationElement
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.reference.CallSiteReference
import com.android.tools.smali.dexlib2.iface.reference.MethodHandleReference
import com.android.tools.smali.dexlib2.iface.reference.MethodProtoReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.Reference
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotationElement
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction45cc
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction4rcc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableCallSiteReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodHandleReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodProtoReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableAnnotationEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableArrayEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEncodedValueFactory
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodHandleEncodedValue
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodTypeEncodedValue

/**
 * An immutable copy of a class that keeps nothing of the dex it was read from.
 *
 * `ImmutableClassDef.of` copies everything except lists of strings: smali 3 keeps a list whose
 * items are all strings as it was handed in. A dex hands out lists that read from the dex, so
 * that copy keeps its class's interfaces and the parameters of every method it calls, and through
 * them the whole dex, 11 to 17 MB for each of Instagram's. A slice of a thousand classes kept
 * thirty of them, and a test fork that kept a few slices ran out of heap. This copy rebuilds those
 * lists, wherever they sit: in instructions, annotations, method handles and call sites.
 */
internal object DetachedCopy {
    fun of(classDef: ClassDef): ClassDef = classOf(ImmutableClassDef.of(classDef))

    private fun classOf(classDef: ImmutableClassDef) = ImmutableClassDef(
        classDef.type,
        classDef.accessFlags,
        classDef.superclass,
        classDef.interfaces.toList(),
        classDef.sourceFile,
        annotationsOf(classDef.annotations),
        classDef.staticFields.map { fieldOf(it) },
        classDef.instanceFields.map { fieldOf(it) },
        classDef.directMethods.map { methodOf(it) },
        classDef.virtualMethods.map { methodOf(it) },
    )

    private fun fieldOf(field: ImmutableField) = ImmutableField(
        field.definingClass,
        field.name,
        field.type,
        field.accessFlags,
        field.initialValue?.let { valueOf(it) },
        annotationsOf(field.annotations),
        field.hiddenApiRestrictions.toSet(),
    )

    private fun methodOf(method: ImmutableMethod) = ImmutableMethod(
        method.definingClass,
        method.name,
        method.parameters.map { ImmutableMethodParameter(it.type, annotationsOf(it.annotations), it.name) },
        method.returnType,
        method.accessFlags,
        annotationsOf(method.annotations),
        method.hiddenApiRestrictions.toSet(),
        method.implementation?.let { codeOf(it) },
    )

    private fun codeOf(code: ImmutableMethodImplementation) =
        ImmutableMethodImplementation(code.registerCount, code.instructions.map { instructionOf(it) }, code.tryBlocks, code.debugItems)

    private fun instructionOf(instruction: ImmutableInstruction): ImmutableInstruction = when (instruction) {
        is ImmutableInstruction35c -> ImmutableInstruction35c(
            instruction.opcode, instruction.registerCount, instruction.registerC, instruction.registerD,
            instruction.registerE, instruction.registerF, instruction.registerG, referenceOf(instruction.reference),
        )
        is ImmutableInstruction3rc -> ImmutableInstruction3rc(
            instruction.opcode, instruction.startRegister, instruction.registerCount, referenceOf(instruction.reference),
        )
        is ImmutableInstruction45cc -> ImmutableInstruction45cc(
            instruction.opcode, instruction.registerCount, instruction.registerC, instruction.registerD,
            instruction.registerE, instruction.registerF, instruction.registerG,
            referenceOf(instruction.reference), referenceOf(instruction.reference2),
        )
        is ImmutableInstruction4rcc -> ImmutableInstruction4rcc(
            instruction.opcode, instruction.startRegister, instruction.registerCount,
            referenceOf(instruction.reference), referenceOf(instruction.reference2),
        )
        is ImmutableInstruction21c -> ImmutableInstruction21c(instruction.opcode, instruction.registerA, referenceOf(instruction.reference))
        else -> instruction
    }

    private fun referenceOf(reference: Reference): Reference = when (reference) {
        is MethodReference -> methodReferenceOf(reference)
        is MethodProtoReference -> protoOf(reference)
        is MethodHandleReference -> handleOf(reference)
        is CallSiteReference -> {
            // Typed as the interfaces so the one constructor taking them is the one that applies.
            val handle: MethodHandleReference = handleOf(reference.methodHandle)
            val proto: MethodProtoReference = protoOf(reference.methodProto)
            val arguments: List<EncodedValue> = reference.extraArguments.map { valueOf(it) }
            ImmutableCallSiteReference(reference.name, handle, reference.methodName, proto, arguments)
        }
        else -> reference
    }

    private fun methodReferenceOf(reference: MethodReference) = ImmutableMethodReference(
        reference.definingClass, reference.name, reference.parameterTypes.map { it.toString() }, reference.returnType,
    )

    private fun protoOf(reference: MethodProtoReference) =
        ImmutableMethodProtoReference(reference.parameterTypes.map { it.toString() }, reference.returnType)

    private fun handleOf(reference: MethodHandleReference) =
        ImmutableMethodHandleReference(reference.methodHandleType, referenceOf(reference.memberReference))

    private fun valueOf(encoded: EncodedValue): ImmutableEncodedValue = when (val value = ImmutableEncodedValueFactory.of(encoded)) {
        is ImmutableArrayEncodedValue -> ImmutableArrayEncodedValue(value.value.map { valueOf(it) })
        is ImmutableAnnotationEncodedValue -> ImmutableAnnotationEncodedValue(value.type, value.elements.mapTo(LinkedHashSet()) { elementOf(it) })
        is ImmutableMethodEncodedValue -> ImmutableMethodEncodedValue(methodReferenceOf(value.value))
        is ImmutableMethodTypeEncodedValue -> ImmutableMethodTypeEncodedValue(protoOf(value.value))
        is ImmutableMethodHandleEncodedValue -> ImmutableMethodHandleEncodedValue(handleOf(value.value))
        else -> value
    }

    private fun elementOf(element: AnnotationElement) = ImmutableAnnotationElement(element.name, valueOf(element.value))

    private fun annotationsOf(annotations: Collection<Annotation>): Set<ImmutableAnnotation> =
        annotations.mapTo(LinkedHashSet()) { annotation ->
            ImmutableAnnotation(annotation.visibility, annotation.type, annotation.elements.mapTo(LinkedHashSet()) { elementOf(it) })
        }
}
