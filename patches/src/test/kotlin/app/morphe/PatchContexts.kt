/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.morphe

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.PatcherContext
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.ClassDef
import java.io.File

/**
 * A patcher context over a handful of classes and no APK, so a test can run a patch's execute block
 * as the patcher does and read what it left in each class.
 *
 * The patcher fills its class pool from an APK's dex files, and what takes a pool directly is
 * internal to it: the context's constructor, the pool's class and its setter. They are reached by
 * their JVM names, pinned to morphe-patcher 2.9.1. A bump that renames one fails here, naming it,
 * rather than leaving a test that never ran the patch. Nothing is written to disk: the context only
 * names its work folders until something compiles the dex, which no test here asks for.
 *
 * A fingerprint, and every global function a patch calls, finds its classes through the patcher's
 * one current run, not through a context it's handed, so the newest context from [of] is what they
 * all search. A test holding two contexts asks the older one through [on], or calls [use] before
 * going back to it.
 *
 * Each new context also ends the last one's run the way the patcher does once it compiles a run's
 * dex: every fingerprint lets go of the method it last matched. Without that a fingerprint, a static
 * object, keeps that method and the classes behind it for as long as the test JVM runs. Classes
 * from a fixture build come through [app.morphe.patches.instagram.DetachedCopy], so what a test
 * keeps never holds the build's whole dex.
 */
internal object PatchContexts {
    fun of(classes: Collection<ClassDef>): BytecodePatchContext {
        clearFingerprints()
        val work = File(System.getProperty("java.io.tmpdir"), "hushgram-patch-context")
        val config = PatcherConfig(apkFile = File(work, "none.apk"), temporaryFilesPath = work)
        val metadataType = Class.forName("app.morphe.patcher.PackageMetadata")
        // Patcher 2.4.0 hands PackageMetadata the bundle's OBB files after the signature block; a
        // context with no APK has none. 2.7.0 adds whether the manifest asks for embedded dex and
        // its minSdk, read off the APK: no APK here, so neither, and null skips the minSdk check.
        // 2.8.1 through 2.9.1 keep all seven, and the context's constructor and the pool's members as 2.7.0 had them.
        val metadata = metadataType.getConstructor(
            String::class.java, String::class.java, String::class.java,
            Class.forName("com.reandroid.archive.block.ApkSignatureBlock"), Map::class.java,
            Boolean::class.javaPrimitiveType, Int::class.javaObjectType,
        ).newInstance("com.instagram.android", "0", "0", null, emptyMap<String, File>(), false, null)
        val context = BytecodePatchContext::class.java.getConstructor(PatcherConfig::class.java, metadataType)
            .newInstance(config, metadata)
        val poolType = Class.forName("app.morphe.patcher.util.PatchClasses")
        val progressType = Class.forName("app.morphe.patcher.PatcherProgress")
        // A slice of a fixture carries that build's model classes, as its APK does ([FixtureDex.completeSlice]).
        val pool = poolType.getConstructor(Set::class.java, progressType).newInstance(FixtureDex.completeSlice(classes).toSet(), null)
        BytecodePatchContext::class.java.getMethod("setPatchClasses\$morphe_patcher", poolType).invoke(context, pool)
        BytecodePatchContext::class.java.getMethod("setOpcodes\$morphe_patcher", Opcodes::class.java)
            .invoke(context, Opcodes.getDefault())
        use(context)
        return context
    }

    /**
     * Lets go of the last run, a real [app.morphe.patcher.Patcher]'s included: every fingerprint's
     * match, and the patcher's current run with the class pool it holds. A test that patches a whole
     * build and compiles nothing calls it after, as the patcher would have once it compiled the dex.
     */
    fun release() {
        clearFingerprints()
        PatcherContext::class.java.getDeclaredField("current").apply { isAccessible = true }.set(null, null)
    }

    /**
     * Patcher 2.9.1's `Fingerprint.clearFingerprints()`, which its Patcher calls once a run's dex is
     * compiled. The companion holding it is internal to the patcher, so it's reached by its JVM name.
     */
    private fun clearFingerprints() {
        val companion = Fingerprint::class.java.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
        companion.javaClass.getDeclaredMethod("clearFingerprints").apply { isAccessible = true }.invoke(companion)
    }

    /**
     * Makes [context] the patcher's current run. A real run builds its own from an APK, which these
     * contexts don't have, so this one is allocated with only the fields the patches read: the
     * context, whose classes the fingerprints and the global functions search, and its package
     * metadata, the run's own object, which the patches key what they found in a run on.
     */
    fun use(context: BytecodePatchContext) {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val run = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, PatcherContext::class.java)
        PatcherContext::class.java.getDeclaredField("bytecodeContext").apply { isAccessible = true }.set(run, context)
        PatcherContext::class.java.getDeclaredField("packageMetadata").apply { isAccessible = true }
            .set(run, BytecodePatchContext::class.java.getMethod("getPackageMetadata").invoke(context))
        PatcherContext::class.java.getDeclaredField("current").apply { isAccessible = true }.set(null, run)
    }

    /**
     * Runs [block] with [context] as the patcher's current run, then puts back the run that was current
     * before. A test holding several contexts asks each of them this way, as it once called their members.
     */
    inline fun <T> on(context: BytecodePatchContext, block: () -> T): T {
        val current = PatcherContext::class.java.getDeclaredField("current").apply { isAccessible = true }
        val before = current.get(null)
        use(context)
        try {
            return block()
        } finally {
            current.set(null, before)
        }
    }

    /** Adds [classDef] to the context's pool as the patcher merges an extension's class, replacing one of its type. */
    fun add(context: BytecodePatchContext, classDef: ClassDef) {
        val pool = BytecodePatchContext::class.java.getMethod("getPatchClasses\$morphe_patcher").invoke(context)
        pool.javaClass.getMethod("addClass\$morphe_patcher", ClassDef::class.java).invoke(pool, classDef)
    }
}
