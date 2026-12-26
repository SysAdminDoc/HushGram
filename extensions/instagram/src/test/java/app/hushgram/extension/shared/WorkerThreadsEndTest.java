/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Every thread pool in the payload lets its idle threads end. A thread that never ends sits idle in
 * the app and holds its class loader for good; each Robolectric sandbox loads the payload again, so
 * in the unit tests such a thread also keeps a whole sandbox from ever being freed.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public final class WorkerThreadsEndTest {
    @Test
    public void aSingleThreadPoolRunsTasksInOrderOnOneNamedDaemonThreadThatEndsWhenIdle() throws Exception {
        ThreadPoolExecutor pool = Utils.singleThreadPool("hushgram-test-worker");
        try {
            assertTrue(pool.allowsCoreThreadTimeOut());
            assertEquals(1, pool.getMaximumPoolSize());
            List<String> ran = Collections.synchronizedList(new ArrayList<>());
            Future<Thread> first = pool.submit(() -> {
                ran.add("first");
                return Thread.currentThread();
            });
            Future<Thread> second = pool.submit(() -> {
                ran.add("second");
                return Thread.currentThread();
            });
            Thread worker = first.get(10, TimeUnit.SECONDS);
            assertSame(worker, second.get(10, TimeUnit.SECONDS));
            assertEquals(List.of("first", "second"), ran);
            assertEquals("hushgram-test-worker", worker.getName());
            assertTrue(worker.isDaemon());

            // Ten seconds idle in the app; a millisecond here, to see it end.
            pool.setKeepAliveTime(1, TimeUnit.MILLISECONDS);
            worker.join(10_000);
            assertFalse("the idle worker never ended", worker.isAlive());
            assertEquals("again", pool.submit(() -> "again").get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void theSharedWorkerPoolLetsIdleWorkersEnd() throws Exception {
        Field field = Utils.class.getDeclaredField("backgroundThreadPool");
        field.setAccessible(true);
        assertTrue(((ThreadPoolExecutor) field.get(null)).allowsCoreThreadTimeOut());
    }

    @Test
    public void noPoolInThePayloadKeepsAThreadForGood() throws IOException {
        File root = L10nCatalogTest.root();
        List<File> sources = new ArrayList<>();
        collect(new File(root, "extensions/instagram/src/main/java"), sources);
        collect(new File(root, "extensions/shared/library/src/main/java"), sources);
        assertTrue("found only " + sources.size() + " sources", sources.size() > 100);
        List<String> problems = new ArrayList<>();
        for (File file : sources) {
            String code = codeOf(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            String name = root.toPath().relativize(file.toPath()).toString().replace('\\', '/');
            if (code.contains("Executors.new")) {
                problems.add(name + " makes a pool with Executors, whose threads never end. Use Utils.singleThreadPool.");
            }
            int pools = count(code, "new ThreadPoolExecutor(") + count(code, "new ScheduledThreadPoolExecutor(");
            int ending = count(code, "allowCoreThreadTimeOut(true)");
            if (pools > ending) {
                problems.add(name + " makes " + pools + " thread pools but lets only " + ending
                        + " end their idle threads (allowCoreThreadTimeOut(true)).");
            }
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    private static void collect(File dir, List<File> into) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) collect(file, into);
            else if (file.getName().endsWith(".java")) into.add(file);
        }
    }

    /** The text with comments and literals blanked out. */
    private static String codeOf(String text) {
        byte[] kind = L10nCatalogTest.classify(text);
        StringBuilder code = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) code.append(kind[i] == L10nCatalogTest.CODE ? text.charAt(i) : ' ');
        return code.toString();
    }
}
