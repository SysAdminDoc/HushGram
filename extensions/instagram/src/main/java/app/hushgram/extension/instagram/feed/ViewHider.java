/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keeps a few of Instagram's views gone while a screen shows them, for the patches that change no
 * Instagram code (the comment emoji row, the Follow button beside a feed post's author).
 *
 * <p>It watches the activities once the application is up. While the switch is on, an activity that
 * is resumed gets one global-layout listener, which only notes that the screen was laid out again,
 * and one pre-draw listener. Before a frame the pre-draw listener puts back to GONE anything it hid
 * that Instagram showed again, and after a layout or a scroll it looks through the window once for
 * the views named, since a list lays out the rows it scrolls in with no layout of the window. A hit is set GONE and the frame is drawn again, so it never shows and the row closes up
 * around it. A view stub is never touched: only the view it inflated, which has its own id.
 *
 * <p>With a [scope] the views count only inside a view of that id, so an id Instagram reuses
 * elsewhere (a Follow button in a story or a reel) stays. With the switch off, HushGram paused or
 * the settings not read, an activity gets no listener, and one already listening drops both at its
 * next frame. A resumed activity decides again, and so does the one under HushGram settings when the
 * switch is flipped, so the switch needs no restart. Views hidden stay
 * gone until Instagram binds them again, which it does itself when a row comes back on screen.
 * Anything thrown leaves the screen as Instagram drew it.
 */
final class ViewHider {
    /** The most views looked at in one search, so a strange tree can't make a long one. */
    static final int MAX_VIEWS = 6000;

    private final String family;
    private final String hook;
    private final String counted;
    private final BooleanSupplier on;
    @Nullable
    private final String scope;
    private final String[] names;
    /** Names counted wherever they are, scope or not. See {@link #anywhere}. */
    private String[] anywhere = new String[0];
    /** Whether a hit inside the scope hides the scope's child holding it. See {@link #holders}. */
    private boolean holders;
    /** Names hidden only while their own condition says so too. See {@link #only}. */
    private final Map<String, BooleanSupplier> conditions = new HashMap<>();
    private final ResourceIdCache ids = new ResourceIdCache();
    private final WeakHashMap<Activity, Session> sessions = new WeakHashMap<>();
    private volatile boolean registered;
    /** How many views the last search looked at, for the tests. */
    private int lookedAt;

    ViewHider(String family, String hook, String counted, BooleanSupplier on, @Nullable String scope, String... names) {
        this.family = family;
        this.hook = hook;
        this.counted = counted;
        this.on = on;
        this.scope = scope;
        this.names = names;
    }

    /**
     * Also hides views of these ids wherever they are, outside the scope too. For a button that sits
     * in the post's own row rather than in its header, and has an id no other screen reuses.
     */
    ViewHider anywhere(String... more) {
        this.anywhere = more;
        return this;
    }

    /**
     * A hit inside the scope hides the scope's direct child holding it instead, for a row Litho
     * draws: the id sits on a view inside the tappable one, which would stay behind as an invisible
     * button. A child hidden this way is let go, and shown as it was, once the view of that id is no
     * longer in it, since Litho hands its views on to other parts of a row.
     */
    ViewHider holders() {
        this.holders = true;
        return this;
    }

    /**
     * Hides views of [name] only while [when] says so as well as the hider's own switch, for a hider
     * whose switch covers more than one name and a second switch that covers this one alone. A view
     * hidden this way is let go, and stays as Instagram left it, once [when] says no.
     */
    ViewHider only(String name, BooleanSupplier when) {
        conditions.put(name, when);
        return this;
    }

    /** Whether views of [name] are hidden now, as far as its own condition goes. */
    private boolean allowed(String name) {
        BooleanSupplier when = conditions.get(name);
        return when == null || when.getAsBoolean();
    }

    /** Called as the application starts. Does nothing in a build without the patch. */
    void install(Context context, boolean built) {
        try {
            if (registered || !built || !(context instanceof Application)) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, this::watch, this::unwatch);
        } catch (Throwable failure) {
            HookStatus.threw(family, hook + " start", failure);
        }
    }

    /** Whether anything is hidden now: the switch on, HushGram not paused, the settings read. */
    boolean wanted() {
        return Utils.settingsReady() && on.getAsBoolean();
    }

    /** Starts watching [activity] if the switch is on. Called as an activity resumes. */
    void watch(Activity activity) {
        try {
            if (!wanted()) return;
            Session session;
            synchronized (sessions) {
                session = sessions.get(activity);
                if (session == null) {
                    session = new Session(activity);
                    sessions.put(activity, session);
                }
            }
            session.attach();
        } catch (Throwable failure) {
            HookStatus.threw(family, hook, failure);
        }
    }

    /**
     * The switch was flipped in HushGram settings. They open as a dialog over [activity], which stays
     * resumed, so it decides again now rather than at its next resume. Posted, so it reads the value
     * this change saves.
     */
    void switchChanged(@Nullable Activity activity) {
        if (activity != null) Utils.runOnMainThread(() -> watch(activity));
    }

    void unwatch(Activity activity) {
        try {
            Session session;
            synchronized (sessions) {
                session = sessions.remove(activity);
            }
            if (session != null) session.detach();
        } catch (Throwable failure) {
            HookStatus.threw(family, hook, failure);
        }
    }

    /** Tests give a view an id of their own, since a test app has none of Instagram's. */
    void idForTests(Context context, String name, int id) {
        ids.putForTests(Utils.resourcePackage(context), name, id);
    }

    void resetForTests() {
        ids.clear();
        synchronized (sessions) {
            for (Session session : new ArrayList<>(sessions.values())) session.detach();
            sessions.clear();
        }
    }

    int lookedAtForTests() {
        return lookedAt;
    }

    int sessionsForTests() {
        synchronized (sessions) {
            return sessions.size();
        }
    }

    boolean listeningForTests(Activity activity) {
        synchronized (sessions) {
            Session session = sessions.get(activity);
            return session != null && session.listening();
        }
    }

    private int id(Activity activity, String name) {
        return ids.resolve(activity.getResources(), Utils.resourcePackage(activity), name, false);
    }

    /**
     * A view hidden, and for a holder the id of the view in it that was hit, with the visibility it
     * had. [inner] is {@link View#NO_ID} for a view hidden itself.
     */
    private static final class Held {
        final WeakReference<View> view;
        final int inner;
        final int before;
        /** The condition of the name that was hit, or null when it has none. */
        @Nullable
        final BooleanSupplier when;

        Held(View view, int inner, @Nullable BooleanSupplier when) {
            this.view = new WeakReference<>(view);
            this.inner = inner;
            this.before = view.getVisibility();
            this.when = when;
        }

        boolean stillWanted() {
            return when == null || when.getAsBoolean();
        }

        boolean holds(View at) {
            return inner == View.NO_ID || at.findViewById(inner) != null;
        }
    }

    /** One activity's place in the shared frame watcher, and the views hidden in its window. */
    private final class Session implements ViewWatcher.Member {
        private final WeakReference<Activity> activity;
        private final List<Held> hidden = new ArrayList<>();

        Session(Activity activity) {
            this.activity = new WeakReference<>(activity);
        }

        boolean listening() {
            Activity owner = activity.get();
            return owner != null && ViewWatcher.listening(owner, this);
        }

        void attach() {
            Activity owner = activity.get();
            if (owner == null || ViewWatcher.joined(owner, this)) return;
            HookStatus.invoked(family);
            ViewWatcher.join(owner, this);
        }

        void detach() {
            Activity owner = activity.get();
            if (owner != null) ViewWatcher.leave(owner, this);
            hidden.clear();
        }

        @Override
        public boolean wanted() {
            return ViewHider.this.wanted();
        }

        /** A feed or comment list lays out the rows it scrolls in by itself, so a scroll is a search too. */
        @Override
        public boolean followsScrolls() {
            return true;
        }

        @Override
        public boolean preDraw(Activity owner, boolean laidOut) {
            try {
                if (!wanted()) {
                    detach();
                    return false;
                }
                boolean changed = false;
                for (Iterator<Held> each = hidden.iterator(); each.hasNext(); ) {
                    Held held = each.next();
                    View view = held.view.get();
                    if (view == null || !held.stillWanted()) {
                        each.remove();
                    } else if (!held.holds(view)) {
                        each.remove();
                        view.setVisibility(held.before);
                        changed = true;
                    } else if (view.getVisibility() != View.GONE) {
                        view.setVisibility(View.GONE);
                        changed = true;
                    }
                }
                if (laidOut) changed |= search(owner);
                // The frame is drawn again once the row has closed up, so the view never shows.
                return changed;
            } catch (Throwable failure) {
                HookStatus.threw(family, hook, failure);
                return false;
            }
        }

        private boolean search(Activity owner) {
            Search search = new Search(names.length, anywhere.length);
            for (String name : names) {
                if (!allowed(name)) continue;
                int id = id(owner, name);
                if (id == 0) {
                    HookStatus.missingViewId(family, name);
                } else {
                    HookStatus.recoveredViewId(family, name);
                    search.want(id, conditions.get(name));
                }
            }
            for (String name : anywhere) {
                int id = id(owner, name);
                if (id == 0) {
                    HookStatus.missingViewId(family, name);
                } else {
                    HookStatus.recoveredViewId(family, name);
                    search.everywhere[search.everywhereCount++] = id;
                }
            }
            if (scope != null) {
                search.within = id(owner, scope);
                if (search.within == 0) {
                    HookStatus.missingViewId(family, scope);
                    return false;
                }
                HookStatus.recoveredViewId(family, scope);
            }
            if (search.wantedCount == 0 && search.everywhereCount == 0) return false;
            boolean found = walk(owner.getWindow().getDecorView(), scope == null, null, search);
            lookedAt = MAX_VIEWS - Math.max(search.budget, 0);
            return found;
        }

        /** [top] is the scope's child [view] sits in, kept only with {@link #holders} on. */
        private boolean walk(View view, boolean inside, @Nullable View top, Search search) {
            if (search.budget-- <= 0) return false;
            boolean found = false;
            int id = view.getId();
            boolean scopeView = false;
            if (id != View.NO_ID) {
                if (id == search.within) {
                    inside = true;
                    scopeView = true;
                }
                if (((inside && search.wants(id)) || search.anywhere(id)) && !(view instanceof ViewStub)) {
                    View target = top != null ? top : view;
                    if (target.getVisibility() != View.GONE) {
                        hidden.add(new Held(target, target == view ? View.NO_ID : id, search.condition(id)));
                        target.setVisibility(View.GONE);
                        HookStatus.counted(family, counted);
                        found = true;
                    }
                }
            }
            // Nothing under a view that's gone can show, and showing it again lays the window out,
            // which is a search of its own before that frame. So the tabs and pages Instagram keeps
            // gone behind the one on screen aren't looked through on every scroll frame (#341, #911).
            if (view instanceof ViewGroup && view.getVisibility() != View.GONE) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    found |= walk(child, inside, holders && scopeView ? child : top, search);
                }
            }
            return found;
        }
    }

    /**
     * The ids one search looks for, in plain arrays. A search looks at every view in the window on
     * each frame a list scrolls, and a set of boxed ids made an object for every view with one of
     * Instagram's ids it was asked about (#911, #972). A hider names a handful, so a look down the
     * array is as quick as a hash.
     */
    private static final class Search {
        final int[] wanted;
        final BooleanSupplier[] when;
        int wantedCount;
        final int[] everywhere;
        int everywhereCount;
        int within;
        int budget = MAX_VIEWS;

        Search(int names, int anywhere) {
            wanted = new int[names];
            when = new BooleanSupplier[names];
            everywhere = new int[anywhere];
        }

        void want(int id, @Nullable BooleanSupplier condition) {
            wanted[wantedCount] = id;
            when[wantedCount] = condition;
            wantedCount++;
        }

        boolean wants(int id) {
            for (int i = 0; i < wantedCount; i++) if (wanted[i] == id) return true;
            return false;
        }

        boolean anywhere(int id) {
            for (int i = 0; i < everywhereCount; i++) if (everywhere[i] == id) return true;
            return false;
        }

        /** The condition of the last name with [id] that has one, as the map this replaced kept it. */
        @Nullable
        BooleanSupplier condition(int id) {
            BooleanSupplier found = null;
            for (int i = 0; i < wantedCount; i++) if (wanted[i] == id && when[i] != null) found = when[i];
            return found;
        }
    }

}
