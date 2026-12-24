/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package androidx.compose.foundation.lazy;

/**
 * Stands in for Compose's lazy list scroll state by the name Instagram 460 keeps, with the members its
 * dex gives it: A06(II)V is requestScrollToItem, A07(IIZ)V the snap it calls, and A04 and A05 the
 * suspending scrolls, which take a continuation first. Only A06 is recorded.
 */
public final class LazyListState {
    public int requestedIndex = -1;
    public int requestedOffset;
    public int requests;

    public final void A06(int index, int offset) {
        requestedIndex = index;
        requestedOffset = offset;
        requests++;
    }

    public final void A07(int index, int offset, boolean forceRemeasure) {
        throw new AssertionError("the snap is Compose's own step");
    }

    public final Object A04(Object continuation, int index, int offset) {
        throw new AssertionError("a suspending scroll needs a coroutine");
    }

    public final Object A05(Object continuation, int index, int offset) {
        throw new AssertionError("a suspending scroll needs a coroutine");
    }
}
