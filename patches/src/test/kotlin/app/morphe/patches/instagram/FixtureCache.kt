/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram

import java.io.File
import java.lang.ref.SoftReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * What a test class reads out of each fixture build, kept for its other tests. An area's tests share
 * one JVM, and with every 450 build checked a class's reads of seven builds outlive it in a companion
 * map, so the area ran out of heap once enough classes had run. The values are held softly: the JVM
 * drops them before it would run out, and the next test that asks reads the build again. Every cache
 * is emptied when the next test class starts ([dropAll]), since only its own class asks it.
 */
internal class FixtureCache<T : Any> {
    private val read = HashMap<String, SoftReference<T>>()

    init {
        synchronized(caches) { caches += this }
    }

    /** The value kept for [bundle], or what [compute] reads now when there is none or it was dropped. */
    @Synchronized
    fun get(bundle: File, compute: () -> T): T {
        read[bundle.absolutePath]?.get()?.let { return it }
        return compute().also { read[bundle.absolutePath] = SoftReference(it) }
    }

    @Synchronized
    private fun drop() = read.clear()

    companion object {
        private val caches: MutableSet<FixtureCache<*>> = Collections.newSetFromMap(WeakHashMap())

        /**
         * Empties every cache, which [app.morphe.PatchContexts.enterTestClass] does when a new test
         * class starts, before that class reads a build: what the classes before read is theirs alone.
         */
        fun dropAll() {
            val all = synchronized(caches) { caches.toList() }
            all.forEach { it.drop() }
        }
    }
}
