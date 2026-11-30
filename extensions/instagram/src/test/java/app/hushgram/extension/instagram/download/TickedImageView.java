/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.widget.ImageView;

/** An icon that counts the haptic feedback it was asked to play and keeps the last kind (#792). */
public class TickedImageView extends ImageView {
    public int ticks;
    public int last = -1;

    public TickedImageView(Context context) {
        super(context);
    }

    @Override public boolean performHapticFeedback(int feedbackConstant) {
        ticks++;
        last = feedbackConstant;
        return true;
    }
}
