/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.feed.HiddenAccounts;
import app.hushgram.extension.instagram.settings.ClearedFiles;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Recent unfollowers, a switch of the "Show if a profile follows you" patch (#208): who has left your
 * Followers list since you last looked at all of it.
 *
 * <p>Nothing is asked of Instagram for it. Each time Instagram builds the rows of a follow list from
 * the accounts it has loaded so far, the patch hands that list here ({@link FollowingList#ordered}).
 * It's only taken when it's your own Followers list, Instagram has no more of it to load, and it holds
 * as many distinct accounts as your profile's follower count says, give or take the few it never lists ({@link #full}). A list cut short,
 * still loading, filtered by a search or stopped by a failed page, is never taken, so it can't make
 * anyone look like they left. A list taken is compared with the last one taken for your account:
 * anyone missing from the new one is kept as a recent unfollower, with when it was first seen
 * missing, and anyone who follows you again drops off. Accounts are told apart by their ID, so a new
 * username isn't an unfollow. A list a few short of the count may have left out someone who still
 * follows you, so anyone missing from one of those waits until a later list misses them too
 * ({@link #settle}, #1240).
 *
 * <p>Each account keeps its own file in Instagram's own storage on the phone, named by a hash of its
 * ID ({@link #file}), written off the main thread. Clear unfollower list deletes them all.
 */
public final class Unfollowers {
    static final String SEEN = "unfollowers seen";
    static final String SAVE = "unfollowers save";
    static final String READ = "unfollowers read";

    /** Instagram's name for a Followers list. */
    static final String FOLLOWERS_KIND = "FOLLOWERS";

    static final String DIRECTORY = "hushgram-followers";
    /** The name of the file naming the last account whose list was taken, by its hash. */
    static final String LAST = "last";

    /** How many unfollowers are kept, newest first. */
    static final int MAX_KEPT = 200;

    private static final Object LOCK = new Object();

    /** The last list taken this run, by account, so a rebuild of the same rows isn't taken again. */
    private static final Map<String, String> taken = new HashMap<>();
    private static final Map<String, Long> generations = new HashMap<>();
    /** When the list in {@link #taken} was taken. */
    private static final Map<String, Long> takenAt = new HashMap<>();
    private static long nextGeneration;

    private Unfollowers() {
    }

    /** Someone who left your Followers list: their ID, their username then, and when it was seen. */
    public static final class Left {
        public final String id;
        public final String username;
        public final long when;

        Left(String id, String username, long when) {
            this.id = id;
            this.username = username;
            this.when = when;
        }
    }

    /** An account's last full Followers list, by ID to username, when it was taken, and who has left. */
    public static final class Record {
        public static final Record NONE = new Record(Collections.emptyMap(), 0, Collections.emptyList(), Collections.emptyMap());

        public final Map<String, String> followers;
        /** When the list was taken, or 0 when no full list has been seen yet. */
        public final long checked;
        /** Newest first. */
        public final List<Left> left;
        /** Followers a short list left out, still counted in {@link #followers}, by ID to when they were first missed. */
        final Map<String, Long> missing;

        Record(Map<String, String> followers, long checked, List<Left> left, Map<String, Long> missing) {
            this.followers = Collections.unmodifiableMap(followers);
            this.checked = checked;
            this.left = Collections.unmodifiableList(left);
            this.missing = Collections.unmodifiableMap(missing);
        }
    }

    /** Where {@link #seen} gets what it needs from Instagram's objects. Tests hand in their own. */
    interface Parts {
        /** The row binder of a follow list's state holder [list], which knows the kind of list and whose it is. */
        @Nullable
        Object binder(Object list);

        @Nullable
        Object kind(Object binder);

        @Nullable
        String owner(Object binder);

        @Nullable
        String viewer(Object binder);

        /** Whether [list] has more accounts to load, or null when it can't be told. */
        @Nullable
        Boolean hasMore(Object list);

        /** The account whose list [list] is. */
        @Nullable
        Object ownerAccount(Object list);

        @Nullable
        Integer followerCount(Object user);

        @Nullable
        String id(Object user);

        @Nullable
        String username(Object user);
    }

    static final Parts PATCHED = new Parts() {
        @Override
        public Object binder(Object list) {
            return FollowingList.orderBinder(list);
        }

        @Override
        public Object kind(Object binder) {
            return FollowingList.listKind(binder);
        }

        @Override
        public String owner(Object binder) {
            return FollowingList.listOwnerId(binder);
        }

        @Override
        public String viewer(Object binder) {
            return FollowingList.viewerId(binder);
        }

        @Override
        public Boolean hasMore(Object list) {
            return listHasMore(list);
        }

        @Override
        public Object ownerAccount(Object list) {
            return listOwner(list);
        }

        @Override
        public Integer followerCount(Object user) {
            return Unfollowers.followerCount(user);
        }

        @Override
        public String id(Object user) {
            return FriendshipStatus.userId(user);
        }

        @Override
        public String username(Object user) {
            return Unfollowers.username(user);
        }
    };

    /** What a list taken is handed to: written off the main thread on the phone, at once in tests. */
    interface Keeper {
        /** [whole] is whether the list holds as many accounts as the count, with none left out. */
        void keep(String viewer, Map<String, String> followers, boolean whole, long when, long generation);
    }

    /** How long a whole list must stand unchanged before it is kept. A list that keeps changing is still loading. */
    static final long SETTLE_MS = 2500;

    /** Runs a task on the main thread after a delay. Tests hand in their own clock. */
    interface Later {
        void after(Runnable task, long delayMillis);
    }

    static volatile Later later = Utils::runOnMainThreadDelayed;

    static final Keeper STORED = (viewer, followers, whole, when, generation) -> {
        Context context = Utils.getContext();
        if (context == null) {
            forgetTaken(viewer, generation);
            return;
        }
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        later.after(() -> {
            // A newer list for the account took over the generation while this one waited.
            if (!current(viewer, generation)) return;
            if (!Utils.runOnBackgroundThread(() -> take(application, viewer, followers, whole, when, generation))) {
                forgetTaken(viewer, generation);
            }
        }, SETTLE_MS);
    };

    /**
     * Called from {@link FollowingList#ordered} each time a follow list builds its rows, with the
     * accounts it has loaded and its state holder. Takes the list when it's your own Followers list in
     * full and the switch is on. Never throws, and never changes Instagram's list.
     */
    public static void seen(Object users, Object list) {
        seen(users, list, PATCHED, Unfollowers::switchedOn, STORED, System.currentTimeMillis());
    }

    /** Whether the list was taken. */
    static boolean seen(Object users, Object list, Parts parts, BooleanSupplier on, Keeper keeper, long now) {
        try {
            if (!(users instanceof List) || list == null || !on.getAsBoolean()) return false;
            Object binder = parts.binder(list);
            if (binder == null) return false;
            Object kind = parts.kind(binder);
            if (!(kind instanceof Enum) || !FOLLOWERS_KIND.equals(((Enum<?>) kind).name())) return false;
            String viewer = parts.viewer(binder);
            if (viewer == null || viewer.isEmpty() || !viewer.equals(parts.owner(binder))) return false;
            // Only a list with nothing more to load, and never on a guess.
            if (!Boolean.FALSE.equals(parts.hasMore(list))) return false;
            List<?> loaded = (List<?>) users;
            Object account = parts.ownerAccount(list);
            Integer count = account == null ? null : parts.followerCount(account);
            if (count == null || !full(loaded.size(), count)) {
                Logger.printDebug(() -> "Recent unfollowers: " + loaded.size() + " of " + count + " followers loaded, not taken");
                return false;
            }
            Map<String, String> followers = new LinkedHashMap<>();
            for (Object user : loaded) {
                String id = parts.id(user);
                // A row that can't be told apart makes the whole list untrustworthy.
                if (id == null || id.isEmpty()) return false;
                String name = parts.username(user);
                if (followers.put(id, name == null ? "" : name) != null) return false;
            }
            if (!viewer.equals(parts.viewer(binder)) || !viewer.equals(parts.owner(binder))
                    || !Boolean.FALSE.equals(parts.hasMore(list))
                    || !count.equals(parts.followerCount(account))) return false;
            boolean whole = followers.size() == count;
            long generation = firstTake(viewer, followers, whole, now);
            if (generation == 0) return false;
            try {
                keeper.keep(viewer, Collections.unmodifiableMap(followers), whole, now, generation);
            } catch (Throwable failure) {
                forgetTaken(viewer, generation);
                throw failure;
            }
            return current(viewer, generation);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SEEN, failure);
            return false;
        }
    }

    /**
     * Whether [loaded] accounts are your whole Followers list by your profile's [count] of them. The
     * count also counts accounts Instagram never lists, and it can stay put after someone leaves, so a
     * list may stay a few short for good, by a gap that moves (#624: 548 of 550, then 547 of 550). Up
     * to one in {@link #UNLISTED_PER} may be missing. Below that many followers the counts must agree,
     * so a search is never taken for the whole list. A list Instagram calls finished a moment before
     * its last page is in (#624: 525, then 547 3 ms later) is replaced by the whole one while it
     * settles ({@link #SETTLE_MS}). More than the count means it lags, so wait for it. No followers is
     * a whole list of none.
     */
    static boolean full(int loaded, int count) {
        return count >= 0 && loaded <= count && count - loaded <= count / UNLISTED_PER;
    }

    /** How many followers it takes for one to be missing from a whole list. */
    static final int UNLISTED_PER = 50;

    /** How long after a short list first misses someone another one has to miss them too. */
    static final long AGAIN_MS = 60 * 60 * 1000L;

    /**
     * Whether [followers] isn't the list last taken for [viewer] in this run, and marks it taken. The same list
     * counts again after {@link #AGAIN_MS}, since it can settle who it was missing, and at once when it stops or
     * starts being [whole]: Instagram can put the count right a moment after the rows, and a list queued as whole
     * would call someone gone on one look (#1240).
     */
    private static long firstTake(String viewer, Map<String, String> followers, boolean whole, long now) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String id : new TreeSet<>(followers.keySet())) {
            for (String value : new String[]{id, followers.get(id)}) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (bytes.length >>> shift));
                digest.update(bytes);
            }
        }
        StringBuilder hex = new StringBuilder(65).append(whole ? '=' : '<');
        for (byte value : digest.digest()) {
            hex.append(Character.forDigit((value >> 4) & 0xF, 16)).append(Character.forDigit(value & 0xF, 16));
        }
        String signature = hex.toString();
        synchronized (taken) {
            Long before = takenAt.get(viewer);
            if (signature.equals(taken.get(viewer)) && before != null && now - before < AGAIN_MS) return 0;
            taken.put(viewer, signature);
            takenAt.put(viewer, now);
            long generation = ++nextGeneration;
            generations.put(viewer, generation);
            return generation;
        }
    }

    private static boolean current(String viewer, long generation) {
        synchronized (taken) {
            Long active = generations.get(viewer);
            return active != null && active == generation;
        }
    }

    private static void forgetTaken(String viewer, long generation) {
        synchronized (taken) {
            if (generation == 0 || current(viewer, generation)) {
                taken.remove(viewer);
                takenAt.remove(viewer);
                generations.remove(viewer);
            }
        }
    }

    /** Forgets which lists were taken in this run, so the next full one is taken again. */
    static void forgetTaken() {
        synchronized (taken) {
            taken.clear();
            takenAt.clear();
            generations.clear();
        }
    }

    /**
     * The list [followers] taken at [when], plus everyone it may only have left out. A list that isn't [whole] can
     * skip a few people who still follow you, and not the same ones each time, so someone missing from it stays a
     * follower, noted in [missing], until a list at least {@link #AGAIN_MS} later misses them too (#1240). A whole
     * list settles everyone at once.
     */
    static Map<String, String> settle(Record before, Map<String, String> followers, boolean whole, long when, Map<String, Long> missing) {
        if (whole) return followers;
        Map<String, String> settled = new LinkedHashMap<>(followers);
        for (Map.Entry<String, String> was : before.followers.entrySet()) {
            if (followers.containsKey(was.getKey())) continue;
            Long first = before.missing.get(was.getKey());
            if (first != null && when - first >= AGAIN_MS) continue;
            settled.put(was.getKey(), was.getValue());
            missing.put(was.getKey(), first != null ? first : when);
        }
        return settled;
    }

    /**
     * What [before] becomes with the list [followers] taken at [when]: anyone in the last list who
     * isn't in this one has left, newest first ahead of those who left before, and anyone who follows
     * you again is no longer listed. The first list taken has nothing to be compared with.
     */
    static Record compare(Record before, Map<String, String> followers, long when) {
        return compare(before, followers, when, Collections.emptyMap());
    }

    private static Record compare(Record before, Map<String, String> followers, long when, Map<String, Long> missing) {
        List<Left> left = new ArrayList<>();
        if (before.checked > 0) {
            for (Map.Entry<String, String> was : before.followers.entrySet()) {
                if (!followers.containsKey(was.getKey())) left.add(new Left(was.getKey(), was.getValue(), when));
            }
        }
        for (Left earlier : before.left) {
            if (left.size() >= MAX_KEPT) break;
            if (followers.containsKey(earlier.id)) continue;
            boolean listed = false;
            for (Left each : left) listed |= each.id.equals(earlier.id);
            if (!listed) left.add(earlier);
        }
        if (left.size() > MAX_KEPT) left = new ArrayList<>(left.subList(0, MAX_KEPT));
        return new Record(new LinkedHashMap<>(followers), when, left, missing);
    }

    /** Compares the whole list taken with the one kept for [viewer], and keeps the result. Never throws. */
    public static void take(Context application, String viewer, Map<String, String> followers, long when) {
        take(application, viewer, followers, true, when, 0);
    }

    static void take(Context application, String viewer, Map<String, String> loaded, boolean whole, long when, long generation) {
        synchronized (LOCK) {
            if (generation != 0) {
                if (!current(viewer, generation)) return;
                if (!switchedOn()) {
                    forgetTaken(viewer, generation);
                    return;
                }
            }
            try {
                Record before = read(file(application, hash(viewer)));
                Map<String, Long> missing = new LinkedHashMap<>();
                Map<String, String> followers = settle(before, loaded, whole, when, missing);
                Record after = compare(before, followers, when, missing);
                write(file(application, hash(viewer)), after);
                writeLast(application, hash(viewer));
                try {
                    List<FollowerHistory.Change> changes = FollowerHistory.changes(before, followers, when);
                    FollowerHistory.add(historyFile(application, hash(viewer)), changes);
                    FollowerAlert.raise(application, changes);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SAVE, failure);
                }
                int listed = after.left.size();
                Logger.printDebug(() -> "Recent unfollowers: took " + loaded.size() + " followers, " + missing.size()
                        + " missing but not settled, " + listed + " listed as gone");
            } catch (Throwable failure) {
                forgetTaken(viewer, generation);
                HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SAVE, failure);
            }
        }
    }

    /**
     * The record of the account to show in settings: the one signed in when HushGram has seen which
     * that is, else the last account whose list was taken. {@link Record#NONE} when there's none.
     * Never throws.
     */
    public static Record shown(Context context) {
        if (context == null) return Record.NONE;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            try {
                String signedIn = HiddenAccounts.signedInAccount();
                String hash = signedIn != null && !signedIn.isEmpty() ? hash(signedIn) : readLast(application);
                if (hash == null || hash.isEmpty()) return Record.NONE;
                return read(file(application, hash));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, READ, failure);
                return Record.NONE;
            }
        }
    }

    /** The follower and unfollower changes logged for the account to show, newest first. Never throws. */
    public static List<FollowerHistory.Change> history(Context context) {
        if (context == null) return Collections.emptyList();
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            try {
                String signedIn = HiddenAccounts.signedInAccount();
                String hash = signedIn != null && !signedIn.isEmpty() ? hash(signedIn) : readLast(application);
                if (hash == null || hash.isEmpty()) return Collections.emptyList();
                return FollowerHistory.read(historyFile(application, hash));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, READ, failure);
                return Collections.emptyList();
            }
        }
    }

    /** Deletes every account's kept list and unfollowers. Answers whether they're gone. Never throws. */
    public static boolean clear(Context context) {
        if (context == null) return false;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            try {
                forgetTaken();
                // Follow dates keep their files in the same folder.
                FollowDates.forget();
                File folder = new File(application.getFilesDir(), DIRECTORY);
                File[] files = folder.listFiles();
                boolean cleared = true;
                if (files != null) {
                    for (File each : files) cleared &= each.delete() || !each.exists();
                }
                return cleared && (!folder.exists() || folder.delete() || !folder.exists());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, "unfollowers clear", failure);
                return false;
            }
        }
    }

    /**
     * {@link #clear}, keeping every account's files in memory so Undo can put them back. Null when
     * they couldn't be read or weren't cleared, and then nothing changed or the clear is final.
     */
    @Nullable
    public static ClearedFiles clearForUndo(Context context) {
        if (context == null) return null;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            ClearedFiles held;
            try {
                held = ClearedFiles.of().folder(new File(application.getFilesDir(), DIRECTORY));
            } catch (IOException | RuntimeException failure) {
                HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, "unfollowers clear", failure);
                return null;
            }
            return clear(application) ? held : null;
        }
    }

    /** Undo after {@link #clearForUndo}: the lists as they were at the clear. Answers whether they're all back. */
    public static boolean putBack(Context context, ClearedFiles held) {
        if (context == null) return false;
        synchronized (LOCK) {
            boolean back = held.putBack();
            // The next full list is compared with what's back, and follow dates read again.
            forgetTaken();
            FollowDates.forget();
            return back;
        }
    }

    /** 16 hex digits of a SHA-256 of [viewer]'s ID, which names its file, never the ID itself. */
    static String hash(String viewer) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(("hushgram followers " + viewer.trim()).getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(16);
        for (int i = 0; i < 8; i++) {
            hex.append(Character.forDigit((digest[i] >> 4) & 0xF, 16)).append(Character.forDigit(digest[i] & 0xF, 16));
        }
        return hex.toString();
    }

    static File file(Context application, String hash) {
        return new File(new File(application.getFilesDir(), DIRECTORY), hash + ".tsv");
    }

    static File historyFile(Context application, String hash) {
        return new File(new File(application.getFilesDir(), DIRECTORY), hash + ".history.tsv");
    }

    /**
     * Reads a kept record: a {@code checked} line with when the list was taken, an {@code f} line
     * per follower with its ID and username, an {@code m} line per follower a short list left out with
     * when it was first missed, and a {@code u} line per unfollower with when. A file that isn't there
     * is {@link Record#NONE}.
     */
    static Record read(File file) throws IOException {
        if (!file.isFile()) return Record.NONE;
        Map<String, String> followers = new LinkedHashMap<>();
        List<Left> left = new ArrayList<>();
        Map<String, Long> missing = new LinkedHashMap<>();
        long checked = 0;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] fields = line.split("\t", -1);
                try {
                    if (fields.length == 2 && fields[0].equals("checked")) {
                        checked = Long.parseLong(fields[1]);
                    } else if (fields.length == 3 && fields[0].equals("f") && !fields[1].isEmpty()) {
                        followers.put(fields[1], fields[2]);
                    } else if (fields.length == 3 && fields[0].equals("m") && !fields[1].isEmpty()) {
                        missing.put(fields[1], Long.parseLong(fields[2]));
                    } else if (fields.length == 4 && fields[0].equals("u") && !fields[1].isEmpty() && left.size() < MAX_KEPT) {
                        left.add(new Left(fields[1], fields[2], Long.parseLong(fields[3])));
                    }
                } catch (NumberFormatException skipped) {
                    // A line written by hand or cut short is left out; the rest still counts.
                }
            }
        }
        return new Record(followers, checked, left, missing);
    }

    /** Writes [record] beside [file], then puts it in its place, so a cut-off write leaves the old one. */
    static void write(File file, Record record) throws IOException {
        File folder = file.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
            throw new IOException("the followers folder could not be made");
        }
        File work = new File(folder, file.getName() + ".tmp");
        try (FileOutputStream stream = new FileOutputStream(work);
             Writer out = new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write("checked\t" + record.checked + "\n");
            for (Map.Entry<String, String> each : record.followers.entrySet()) {
                out.write("f\t" + clean(each.getKey()) + "\t" + clean(each.getValue()) + "\n");
            }
            for (Map.Entry<String, Long> each : record.missing.entrySet()) {
                out.write("m\t" + clean(each.getKey()) + "\t" + each.getValue() + "\n");
            }
            for (Left each : record.left) {
                out.write("u\t" + clean(each.id) + "\t" + clean(each.username) + "\t" + each.when + "\n");
            }
            out.flush();
            stream.getFD().sync();
        }
        try {
            Files.move(work.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            work.delete();
            throw failure;
        }
    }

    private static void writeLast(Context application, String hash) throws IOException {
        File last = new File(new File(application.getFilesDir(), DIRECTORY), LAST);
        try (Writer out = new OutputStreamWriter(new FileOutputStream(last), StandardCharsets.UTF_8)) {
            out.write(hash);
        }
    }

    @Nullable
    private static String readLast(Context application) throws IOException {
        File last = new File(new File(application.getFilesDir(), DIRECTORY), LAST);
        if (!last.isFile()) return null;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(last), StandardCharsets.UTF_8))) {
            String hash = in.readLine();
            return hash == null ? null : hash.trim();
        }
    }

    /** [value] with no tab or line break, which would split its line. */
    private static String clean(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    /** Whether the switch is on: off while paused and before the settings are read. */
    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.TRACK_UNFOLLOWERS.get();
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: whether a follow list's state holder [list] has more accounts to load, or null. */
    @Nullable
    public static Boolean listHasMore(Object list) {
        return null;
    }

    /** Filled in by the patch: the account whose list the state holder [list] is, or null. Answers an Object. */
    @Nullable
    public static Object listOwner(Object list) {
        return null;
    }

    /** Filled in by the patch: [user]'s follower count, or null. */
    @Nullable
    public static Integer followerCount(Object user) {
        return null;
    }

    /** Filled in by the patch: [user]'s username, or null. */
    @Nullable
    public static String username(Object user) {
        return null;
    }

    /** Filled in by the patch: how many accounts [user] follows, or null. */
    @Nullable
    public static Integer followingCount(Object user) {
        return null;
    }

    /** Filled in by the patch: whether [user]'s account is private, or null when Instagram hasn't said. */
    @Nullable
    public static Boolean isPrivate(Object user) {
        return null;
    }
}
