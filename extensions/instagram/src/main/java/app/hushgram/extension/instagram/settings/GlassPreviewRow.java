/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.preference.Preference;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.misc.GlassPreview;

/**
 * The glass tab bar's sample on the settings page (#391). It sits above Tint intensity, which feeds it its
 * value while dragged ({@link #follow}), so a change shows as the thumb moves. The rows that change how the
 * pill looks redraw it as they change ({@link #redrawOn}).
 */
final class GlassPreviewRow extends Preference {
    @Nullable private GlassPreview preview;

    GlassPreviewRow(Context context) {
        super(context);
        setKey("hushgram_glass_preview");
        setSelectable(false);
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        GlassPreview made = new GlassPreview(getContext());
        preview = made;
        return made;
    }

    /**
     * Painted like the rows around it, so it sits in their card: the card's surface and edges under it, the
     * hairline above it, and the rows' side padding, inside which the sample draws.
     */
    @Override
    protected void onBindView(View view) {
        if (!(view instanceof GlassPreview)) return;
        ((GlassPreview) view).setBase(barBase(view.getContext()));
        ScreenColors.row(view, this);
    }

    /**
     * What the bar itself sits on: black in Instagram's dark theme and white in its light one, which is
     * what the bar falls back to when Instagram gives it no plain colour. The settings page is black in
     * either theme, so its own colour showed dark glass to someone whose bar is light.
     */
    static int barBase(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? Color.BLACK : Color.WHITE;
    }

    /** The sample, once the list has made it. */
    @Nullable
    GlassPreview view() {
        return preview;
    }

    /**
     * Redraws the sample each time [row] takes a new value (#875), after whatever its own listener does, so a
     * pick under Tint color shows on it at once. The value is saved by the time the sample next draws.
     */
    void redrawOn(Preference row) {
        Preference.OnPreferenceChangeListener before = row.getOnPreferenceChangeListener();
        row.setOnPreferenceChangeListener((changed, value) -> {
            boolean taken = before == null || before.onPreferenceChange(changed, value);
            GlassPreview shown = preview;
            if (taken && shown != null) shown.invalidate();
            return taken;
        });
    }

    /** Makes [slider]'s row feed this sample the value it holds while it's dragged, and -1 once let go. [which] is {@link GlassPreview#TINT}. */
    void follow(HushgramPreferenceFragment.SliderRow slider, int which) {
        slider.live = value -> {
            GlassPreview shown = preview;
            if (shown != null) shown.live(which, value);
        };
    }
}
