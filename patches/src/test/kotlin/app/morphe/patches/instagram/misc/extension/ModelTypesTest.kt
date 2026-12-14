/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference

class ModelTypesTest {
    /**
     * The models found in a context are kept per context, and that has to let the context go once
     * its run is over: a test JVM making a context per test otherwise kept every one, with each
     * fixture build's classes, until it ran out of heap.
     */
    @Test
    fun aPatchContextGoesOnceItsModelsAreFound() {
        val found = resolved()
        // The patcher's current run holds the newest context, so this one takes its place.
        PatchContexts.of(emptyList())
        assertTrue("the models found in a patch context kept it", gone(found))
    }

    private fun resolved(): WeakReference<BytecodePatchContext> {
        val context = PatchContexts.of(emptyList())
        assertEquals(NAMED_MEDIA, context.modelMedia)
        assertEquals(NAMED_USER, context.modelUser)
        return WeakReference(context)
    }

    private fun gone(context: WeakReference<*>): Boolean {
        repeat(20) {
            if (context.get() == null) return true
            System.gc()
            Thread.sleep(25)
        }
        return context.get() == null
    }
}
