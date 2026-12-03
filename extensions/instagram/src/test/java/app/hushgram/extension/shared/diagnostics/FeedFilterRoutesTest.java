/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Every named diagnostic route gets its line in the export. A route past {@link FeedFilterCounters#MAX_SOURCES}
 * was dropped without a word: at 64 against 70 names, whichever routes a long run reached last never
 * showed up, and a report could read a route as never having run.
 */
public class FeedFilterRoutesTest {
    /** A call that names its route first. */
    private static final Pattern CALL = Pattern.compile(
            "FeedFilterCounters\\.(?:sawList|unreadable|emptied|suspect|sawKind|removed)\\(\\s*"
                    + "(?:\"([^\"]*)\"|(?:[A-Za-z_][A-Za-z0-9_]*\\.)*([A-Z][A-Z0-9_]*)\\b)");

    /** A route name written as a constant. */
    private static final Pattern CONSTANT = Pattern.compile(
            "static\\s+final\\s+String\\s+([A-Z][A-Z0-9_]*)\\s*=\\s*\"([^\"]*)\"\\s*;");

    @Before @After public void startClean() {
        FeedFilterCounters.clear();
    }

    @Test
    public void everyNamedRouteFitsUnderTheCap() throws IOException {
        Set<String> routes = namedRoutes();
        for (String known : new String[] {"Following pages", "Home post types", "Feed suggestions", "Feed ads",
                "Explore grid", "Reels you've seen, added later", "Notification rows", "Low view Home posts"}) {
            assertTrue("the scan missed " + known + ", so it can't vouch for the rest: " + routes, routes.contains(known));
        }
        assertTrue("found only " + routes.size() + " routes: " + routes, routes.size() >= 60);
        assertTrue(routes.size() + " named routes against a cap of " + FeedFilterCounters.MAX_SOURCES,
                routes.size() <= FeedFilterCounters.MAX_SOURCES);

        for (String route : routes) FeedFilterCounters.sawList(route, 1);
        Set<String> dropped = new TreeSet<>(routes);
        for (String line : FeedFilterCounters.report()) {
            dropped.removeIf(route -> line.startsWith(route + ": 1 lists, 1 items"));
        }
        assertEquals("routes the export drops", new TreeSet<String>(), dropped);
    }

    /**
     * The route names in the extension's sources: every literal or constant a counter call names
     * first, and every literal {@code ROUTE} constant of a class that counts, which its helpers take
     * as a {@code route} parameter.
     */
    static Set<String> namedRoutes() throws IOException {
        List<String> texts = new ArrayList<>();
        for (String tree : new String[] {"extensions/shared/library/src/main/java", "extensions/instagram/src/main/java"}) {
            File folder = new File(root(), tree);
            assertTrue("no sources at " + folder, folder.isDirectory());
            try (Stream<Path> walk = Files.walk(folder.toPath())) {
                for (Path path : (Iterable<Path>) walk.filter(p -> p.toString().endsWith(".java")).sorted()::iterator) {
                    String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                    if (text.contains("FeedFilterCounters.") && !path.endsWith("FeedFilterCounters.java")) texts.add(text);
                }
            }
        }
        Set<String> routes = new TreeSet<>();
        Set<String> named = new HashSet<>();
        for (String text : texts) {
            Matcher call = CALL.matcher(text);
            while (call.find()) {
                if (call.group(1) != null) routes.add(call.group(1));
                else named.add(call.group(2));
            }
        }
        for (String text : texts) {
            Matcher constant = CONSTANT.matcher(text);
            while (constant.find()) {
                String name = constant.group(1);
                if (name.equals("ROUTE") || name.endsWith("_ROUTE") || named.contains(name)) routes.add(constant.group(2));
            }
        }
        return routes;
    }

    /** The repository root, found from wherever Gradle runs the test. */
    private static File root() {
        for (File dir = new File("").getAbsoluteFile(); dir != null; dir = dir.getParentFile()) {
            if (new File(dir, "settings.gradle.kts").isFile() && new File(dir, "provenance.json").isFile()) return dir;
        }
        throw new AssertionError("no repository root above " + new File("").getAbsolutePath());
    }
}
