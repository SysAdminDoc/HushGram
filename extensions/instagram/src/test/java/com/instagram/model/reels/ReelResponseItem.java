/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package com.instagram.model.reels;

/** Stands in for Instagram's stories tray item, by its name: it keeps its reel type in an enum field. */
public final class ReelResponseItem implements ReelResponseItemIntf {
    public final Enum<?> reelType;

    public ReelResponseItem(Enum<?> reelType) {
        this.reelType = reelType;
    }
}
