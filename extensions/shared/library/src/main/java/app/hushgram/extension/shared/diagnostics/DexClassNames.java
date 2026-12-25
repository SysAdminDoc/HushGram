/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared.diagnostics;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The names of the classes an APK's dex files define, for {@link OtherBundles}. Only what a class's
 * name goes through is read: the header, the string, type and class tables, and the start of each
 * class's name, which is read whole only when it starts with the prefix asked for. d8 lays those
 * out in that order, so each file is read in one pass forward; anything laid out otherwise is
 * still read, by opening the file again.
 */
final class DexClassNames {
    /** The dex files Android loads from an APK: classes.dex, classes2.dex and on. */
    private static final Pattern DEX = Pattern.compile("classes\\d*\\.dex");
    private static final int HEADER = 0x70;
    /** A class name longer than this is no package a report would name. */
    private static final int LONGEST_NAME = 1024;

    private DexClassNames() {
    }

    /**
     * Hands [found] the descriptor, as "Lapp/x/Y;", of every class the dex files in [apk] define
     * whose descriptor starts with [prefix]. A file that isn't a dex, or whose tables point past
     * its end, throws.
     */
    static void read(File apk, String prefix, Consumer<String> found) throws IOException {
        byte[] want = prefix.getBytes(StandardCharsets.UTF_8);
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && DEX.matcher(entry.getName()).matches()) {
                    readDex(zip, entry, prefix, want, found);
                }
            }
        }
    }

    private static void readDex(ZipFile zip, ZipEntry entry, String prefix, byte[] want, Consumer<String> found)
            throws IOException {
        try (Cursor in = new Cursor(zip, entry)) {
            byte[] header = new byte[HEADER];
            in.seek(0);
            in.fill(header, 0, HEADER);
            if (header[0] != 'd' || header[1] != 'e' || header[2] != 'x' || header[3] != '\n') {
                throw new IOException(entry.getName() + " is not a dex file");
            }
            long size = le(header, 0x20) & 0xFFFFFFFFL;
            int[] strings = in.table(header, 0x38, 1, size);
            int[] types = in.table(header, 0x40, 1, size);
            int[] classes = in.table(header, 0x60, 8, size);

            int[] names = new int[classes.length];
            int count = 0;
            for (int type : classes) {
                if (type < 0 || type >= types.length) continue;
                int string = types[type];
                if (string < 0 || string >= strings.length) continue;
                int at = strings[string];
                if (at >= HEADER && at < size) names[count++] = at;
            }
            Arrays.sort(names, 0, count);
            int last = -1;
            ByteArrayOutputStream rest = new ByteArrayOutputStream();
            for (int i = 0; i < count; i++) {
                int at = names[i];
                if (at == last) continue;
                last = at;
                in.seek(at);
                // A string starts with its length in UTF-16 units, then its MUTF-8 bytes up to a 0.
                int lengthByte;
                do {
                    lengthByte = in.read();
                } while ((lengthByte & 0x80) != 0);
                boolean match = true;
                for (byte b : want) {
                    if (in.read() != (b & 0xFF)) {
                        match = false;
                        break;
                    }
                }
                if (!match) continue;
                rest.reset();
                int b;
                while ((b = in.read()) != 0 && rest.size() <= LONGEST_NAME) rest.write(b);
                if (b == 0) found.accept(prefix + new String(rest.toByteArray(), StandardCharsets.UTF_8));
            }
        }
    }

    private static int le(byte[] bytes, int at) {
        return (bytes[at] & 0xFF) | (bytes[at + 1] & 0xFF) << 8 | (bytes[at + 2] & 0xFF) << 16
                | (bytes[at + 3] & 0xFF) << 24;
    }

    /** A dex file inside the APK, read forward, opened again to go back. */
    private static final class Cursor implements Closeable {
        private final ZipFile zip;
        private final ZipEntry entry;
        private final byte[] chunk = new byte[1 << 16];
        private InputStream in;
        private long at;

        Cursor(ZipFile zip, ZipEntry entry) {
            this.zip = zip;
            this.entry = entry;
        }

        void seek(long to) throws IOException {
            if (in == null || to < at) {
                close();
                in = new BufferedInputStream(zip.getInputStream(entry), chunk.length);
                at = 0;
            }
            while (at < to) {
                long skipped = in.skip(to - at);
                if (skipped <= 0) {
                    if (in.read() < 0) throw new EOFException(entry.getName());
                    skipped = 1;
                }
                at += skipped;
            }
        }

        int read() throws IOException {
            int b = in.read();
            if (b < 0) throw new EOFException(entry.getName());
            at++;
            return b;
        }

        void fill(byte[] into, int from, int length) throws IOException {
            while (length > 0) {
                int got = in.read(into, from, length);
                if (got < 0) throw new EOFException(entry.getName());
                from += got;
                length -= got;
                at += got;
            }
        }

        /**
         * The first int of each item of the table whose size and offset the header keeps at
         * [field], items of [ints] ints each.
         */
        int[] table(byte[] header, int field, int ints, long size) throws IOException {
            long count = le(header, field) & 0xFFFFFFFFL;
            long offset = le(header, field + 4) & 0xFFFFFFFFL;
            int itemBytes = ints * 4;
            if (count == 0) return new int[0];
            if (offset < HEADER || offset + count * itemBytes > size) {
                throw new IOException(entry.getName() + " has a table past its end");
            }
            int[] out = new int[(int) count];
            seek(offset);
            int perChunk = chunk.length / itemBytes;
            for (int i = 0; i < out.length; ) {
                int items = Math.min(perChunk, out.length - i);
                fill(chunk, 0, items * itemBytes);
                for (int k = 0; k < items; k++) out[i + k] = le(chunk, k * itemBytes);
                i += items;
            }
            return out;
        }

        @Override
        public void close() throws IOException {
            if (in != null) {
                InputStream open = in;
                in = null;
                open.close();
            }
        }
    }
}
