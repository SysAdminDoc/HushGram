/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package org.example.pinch;

import android.view.MotionEvent;
import android.view.View;

import app.hushgram.extension.instagram.reels.ReelPinchClearMode;

/**
 * Stands in for Instagram's Reels pinch listener in tests: a class outside HushGram's packages that
 * hands its reel's touches and its scale end to the hooks first thing, the way the patched one does.
 */
public final class PinchListenerStandIn {
    private final Object item = new Object();

    public boolean touch(View view, MotionEvent event) {
        ReelPinchClearMode.touch(view, event);
        return false;
    }

    public void onScaleEnd() {
        ReelPinchClearMode.scaled(item);
    }
}
