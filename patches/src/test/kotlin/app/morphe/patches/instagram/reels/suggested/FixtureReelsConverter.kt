/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.suggested

import app.morphe.patches.instagram.FixtureDex
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File

/** A real build's Reels item converter ([method]) and the classes a slice needs to find it: the one loading [TO_CLIPS_ITEM] and the converter's own. */
internal class FixtureReelsConverter(val classes: List<ClassDef>, val method: Method)

/**
 * The Reels item converter of [bundle], read apart from the patch: the one method loading
 * [TO_CLIPS_ITEM], or, where Redex made the converter's live branch a static helper taking the
 * live's [LIVE_BROADCAST] (459, `LX/05MX;->A02` on 386513489), the one static method calling that
 * helper and answering its item, which takes no broadcast.
 */
internal fun fixtureReelsConverter(bundle: File): FixtureReelsConverter {
    val loading = FixtureDex.classesLoading(bundle, TO_CLIPS_ITEM)
    val byType = loading.associateBy { it.type }
    val loader = loading.flatMap { it.methods }.single { method ->
        !(method.parameterTypes.map(Any::toString) == listOf("I") && method.returnType == "Ljava/lang/String;") &&
            FixtureDex.loads(method, TO_CLIPS_ITEM, byType)
    }
    if (loader.parameterTypes.firstOrNull()?.toString() != LIVE_BROADCAST) return FixtureReelsConverter(loading, loader)
    val parameters = loader.parameterTypes.map(Any::toString)
    fun MethodReference.isLoader() = definingClass == loader.definingClass && name == loader.name &&
        parameterTypes.map(Any::toString) == parameters && returnType == loader.returnType
    val callerTypes = mutableSetOf<String>()
    FixtureDex.forEach(bundle) { dex ->
        if (dex.methodSection.none { it.isLoader() }) return@forEach
        for (classDef in dex.classes) {
            val calls = classDef.methods.any { method ->
                method.implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.isLoader() == true } == true
            }
            if (calls) callerTypes += classDef.type
        }
    }
    val callers = FixtureDex.classes(bundle, callerTypes).values.toList()
    val converter = callers.flatMap { it.methods }.single { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == loader.returnType &&
            method.parameterTypes.none { it.toString() == LIVE_BROADCAST } &&
            method.implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.isLoader() == true } == true
    }
    return FixtureReelsConverter((loading + callers).distinctBy { it.type }, converter)
}
