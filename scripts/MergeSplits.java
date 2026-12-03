/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Taken from Hushfacebook's scripts/MergeSplits.java
 * (https://github.com/SysAdminDoc/Hushfacebook, commit c15d4f7930505824789684d35039d3c78c8b0903).
 * GPL-3.0-only. Modified for HushGram, 2026: the merge call follows patcher 2.8.1's ApkMerger
 * and the arguments morphe-desktop 2.6.1 merges with.
 */

import app.morphe.patcher.apk.ApkMerger;

import kotlin.Unit;

import java.io.File;

/**
 * Merges a split bundle (.apkm, .apks or .xapk) into one APK with the desktop CLI's own merger,
 * called the way the CLI's patch command calls it before it patches.
 *
 * <p>morphe-desktop 1.17.0 merges a bundle into {@code <name>-merged.apk} beside its output,
 * patches that and deletes it on the way out, so nothing the scripts could compare a patched APK
 * with was left behind: the resource check fell back to base.apk, which lacks every resource the
 * splits carry, and the receipt read its manifest baseline off base.apk too. The scripts merge
 * first now and hand the CLI the merged APK, which it patches as it is, so the table and manifest
 * the patched APK was rebuilt from are a file they hold.
 *
 * <p>The arguments are the CLI's own. Desktop 2.6.1 (PatchEngine) merges through
 * {@code mergeBundle}, which calls {@code merge} with every default but {@code validateResDir},
 * passed as false, and with no target device unless the run keeps one architecture, which these
 * scripts never ask for. Patcher 2.7.0 replaced merge's last flag with that device and a step
 * callback, so the older seven-argument call no longer compiles against a 2.5.0 or newer JAR.
 * Patcher 2.8.1's merger and desktop 2.6.1's call to it are the same as 2.7.0's and 2.5.0's.
 *
 *   java -cp &lt;cli jar&gt; MergeSplits.java &lt;bundle&gt; &lt;merged.apk&gt;
 */
public final class MergeSplits {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: MergeSplits <bundle> <merged.apk>");
            System.exit(2);
        }
        File bundle = new File(args[0]);
        File merged = new File(args[1]);
        if (!bundle.isFile()) {
            System.err.println("[merge] no bundle at " + bundle.getPath());
            System.exit(2);
        }
        new ApkMerger().merge(bundle, merged, true, null, false, null, null, step -> Unit.INSTANCE);
        // The merger answers nothing, so the file is the only evidence it worked.
        if (!merged.isFile() || merged.length() == 0) {
            System.err.println("[merge] the merge of " + bundle.getName() + " wrote no APK at " + merged.getPath());
            System.exit(1);
        }
        System.out.println("[merge] " + bundle.getName() + " -> " + merged.getName() + ", " + merged.length() + " bytes");
    }
}
