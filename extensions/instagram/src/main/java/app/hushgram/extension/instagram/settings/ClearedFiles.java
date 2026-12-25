/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A history list as its clear found it, so Undo under the page can put the whole list back. The
 * files' bytes are held in this process only, and a folder of pictures waits beside its place.
 * Nothing goes anywhere else: once this is dropped, by leaving the page, the time running out or
 * Instagram stopping, the clear is final. Undo puts the list back as it was at the clear.
 */
public final class ClearedFiles {
    /** What a folder set aside is called, beside its place. */
    static final String ASIDE = ".cleared";

    /** The folders a clear in this process has set aside and not yet dropped or put back. */
    private static final Set<File> HELD = new HashSet<>();

    private final Map<File, byte[]> files = new LinkedHashMap<>();
    private final List<File> folders = new ArrayList<>();
    private boolean done;

    private ClearedFiles() {
    }

    /** Reads each of [kept] that's a file. Throws when one can't be read, so the clear doesn't go ahead. */
    public static ClearedFiles of(File... kept) throws IOException {
        ClearedFiles cleared = new ClearedFiles();
        for (File file : kept) cleared.read(file);
        return cleared;
    }

    /** Also reads every file in [folder]. */
    public ClearedFiles folder(File folder) throws IOException {
        File[] inside = folder.listFiles();
        if (inside != null) {
            for (File file : inside) read(file);
        }
        return this;
    }

    private void read(File file) throws IOException {
        if (file.isFile()) files.put(file, Files.readAllBytes(file.toPath()));
    }

    /**
     * Moves [folder] aside, to come back with Undo or go once this is dropped. Pictures can be many
     * and big, so they wait on disk rather than in memory. Answers whether it's aside; when it
     * couldn't be moved, the clear deletes it as it always has.
     */
    public boolean setAside(File folder) {
        if (!folder.isDirectory()) return true;
        File aside = aside(folder);
        synchronized (HELD) {
            if (aside.exists() && !HELD.contains(folder)) delete(aside);
            if (aside.exists() || !folder.renameTo(aside)) return false;
            HELD.add(folder);
        }
        synchronized (this) {
            folders.add(folder);
        }
        return true;
    }

    /**
     * Writes every file back where it was and moves what was set aside home again, keeping a newer
     * file of the same name. False when this was dropped already, or a file couldn't be written.
     */
    public synchronized boolean putBack() {
        if (done) return false;
        done = true;
        boolean whole = true;
        for (Map.Entry<File, byte[]> entry : files.entrySet()) {
            File file = entry.getKey();
            try {
                File folder = file.getParentFile();
                if (!folder.mkdirs() && !folder.isDirectory()) throw new IOException("no folder");
                File work = new File(folder, file.getName() + ".undo");
                Files.write(work.toPath(), entry.getValue());
                Files.move(work.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException failure) {
                whole = false;
            }
        }
        files.clear();
        for (File folder : folders) {
            File aside = aside(folder);
            File[] kept = aside.listFiles();
            if (kept != null && (folder.mkdirs() || folder.isDirectory())) {
                for (File file : kept) {
                    File home = new File(folder, file.getName());
                    if (!home.exists() && !file.renameTo(home)) whole = false;
                }
            }
            release(folder);
        }
        folders.clear();
        return whole;
    }

    /** Makes the clear final: forgets the bytes and deletes what was set aside. */
    public synchronized void drop() {
        if (done) return;
        done = true;
        files.clear();
        for (File folder : folders) release(folder);
        folders.clear();
    }

    /** Whether Undo can still put this back. */
    public synchronized boolean held() {
        return !done;
    }

    /**
     * Deletes what a clear set aside beside [folder] in an earlier run, which stopped before Undo
     * or a leave, so that clear is final. A folder this run still holds for Undo stays.
     */
    public static void dropLeftover(File folder) {
        File aside = aside(folder);
        synchronized (HELD) {
            if (!HELD.contains(folder) && aside.exists()) delete(aside);
        }
    }

    private static void release(File folder) {
        synchronized (HELD) {
            HELD.remove(folder);
            delete(aside(folder));
        }
    }

    static File aside(File folder) {
        return new File(folder.getParentFile(), folder.getName() + ASIDE);
    }

    /** Deletes [folder] and the files in it. A file that stays goes with the next leftover sweep. */
    private static void delete(File folder) {
        File[] inside = folder.listFiles();
        if (inside != null) {
            for (File file : inside) file.delete();
        }
        folder.delete();
    }
}
