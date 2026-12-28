/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.hushgram.extension.instagram.download.SaveLog;

/** The Download log page as a test outside this package drives it (#1116). */
public final class DownloadLogPageForTests {
    private final DownloadLogPage page;

    private DownloadLogPageForTests(DownloadLogPage page) {
        this.page = page;
    }

    public static DownloadLogPageForTests open(Context context) {
        return new DownloadLogPageForTests(DownloadLogPage.open(context, null));
    }

    public int count() {
        return page.list.getAdapter().getCount();
    }

    public LinearLayout row(int at) {
        return (LinearLayout) page.list.getAdapter().getView(at, null, page.list);
    }

    /** Picks the tab showing [filter]. */
    public void pick(SaveLog.Filter filter) {
        page.pick(filter);
    }

    /** Taps the row at [at], as a finger would. */
    public void tap(int at) {
        page.tapped(page.list.getAdapter().getItem(at));
    }

    /** What the page says with nothing to list. */
    public TextView empty() {
        return page.empty;
    }

    public void clear() {
        page.clear();
    }

    public void dismiss() {
        page.dialog.dismiss();
    }
}
