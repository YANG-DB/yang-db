package com.yangdb.fuse.dispatcher.cursor;

import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateForwardOnlyPathTraversalCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * KNOWN_ISSUES Q48: {@code /run} builds its cursor request with {@link CursorFactory#request}. That scanned the
 * classpath with a new Reflections on every call, and concurrent scans of one jar closed each other's (JVM-cached)
 * {@link JarFile}: some runs failed with {@code IllegalStateException: zip file closed}. The engine reads the cursor
 * package from a jar ({@code lib/fuse-model-*.jar}); a Maven test reads it from {@code target/classes}, so these tests
 * put it in a jar too, as the engine has it.
 */
public class CursorFactoryConcurrencyTest {
    private static final int THREADS = 16;
    private static final int ROUNDS = 4;
    private static final int FILLER_ENTRIES = 20_000;

    @Test
    public void testConcurrentRequestsFromAJarAllGetTheirCursorType() throws Exception {
        File jar = cursorPackageJar();
        // the JVM's default, as the engine runs: a jar opened through a URL is cached and shared (a test runner may
        // have turned the cache off, which hides the race)
        URLConnection connection = jar.toURI().toURL().openConnection();
        boolean usedCaches = connection.getDefaultUseCaches();
        boolean usedJarCaches = URLConnection.getDefaultUseCaches("jar");
        connection.setDefaultUseCaches(true);
        URLConnection.setDefaultUseCaches("jar", true);
        try (URLClassLoader withJar = new URLClassLoader(new URL[]{jar.toURI().toURL()}, getClass().getClassLoader())) {
            Map<String, Integer> outcomes = new ConcurrentHashMap<>();
            for (int round = 0; round < ROUNDS; round++) {
                ExecutorService pool = Executors.newFixedThreadPool(THREADS);
                try {
                    CountDownLatch go = new CountDownLatch(1);
                    List<Future<?>> calls = new ArrayList<>();
                    for (int i = 0; i < THREADS; i++) {
                        calls.add(pool.submit(() -> {
                            Thread.currentThread().setContextClassLoader(withJar);
                            go.await();
                            String outcome;
                            try {
                                outcome = CursorFactory.request("Dragons", CreateForwardOnlyPathTraversalCursorRequest.CursorType,
                                        new CreatePageRequest(100)).getClass().getSimpleName();
                            } catch (Throwable e) {
                                outcome = e.toString();
                            }
                            outcomes.merge(outcome, 1, Integer::sum);
                            return null;
                        }));
                    }
                    go.countDown();
                    for (Future<?> call : calls) {
                        call.get(60, TimeUnit.SECONDS);
                    }
                } finally {
                    pool.shutdownNow();
                }
            }
            assertEquals(outcomes.toString(), 1, outcomes.size());
            assertEquals(outcomes.toString(), Integer.valueOf(THREADS * ROUNDS),
                    outcomes.get(CreateForwardOnlyPathTraversalCursorRequest.class.getSimpleName()));
        } finally {
            connection.setDefaultUseCaches(usedCaches);
            URLConnection.setDefaultUseCaches("jar", usedJarCaches);
        }
    }

    @Test
    public void testNeighbourhoodCursorTypeIsResolvedByName() throws Exception {
        //F29: the /run routes build the cursor request from its name
        assertSame(CreateNeighbourhoodCursorRequest.class, CursorFactory.resolve(CreateNeighbourhoodCursorRequest.CursorType));
        assertEquals(CreateNeighbourhoodCursorRequest.CursorType,
                CursorFactory.request("Dragons", CreateNeighbourhoodCursorRequest.CursorType, new CreatePageRequest(5)).getCursorType());
    }

    @Test
    public void testConcurrentRequestsScanTheClasspathOnce() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Class<?>>> calls = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                calls.add(pool.submit(() -> {
                    go.await();
                    return CursorFactory.resolve(CreatePathsCursorRequest.CursorType);
                }));
            }
            go.countDown();
            for (Future<Class<?>> call : calls) {
                assertSame(CreatePathsCursorRequest.class, call.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals("one scan per JVM, whatever the order of the tests", 1, CursorRequestTypes.SCANS.get());
    }

    @Test
    public void testResolveFindsEachCursorTypeByItsName() {
        assertSame(CreateForwardOnlyPathTraversalCursorRequest.class, CursorFactory.resolve(CreateForwardOnlyPathTraversalCursorRequest.CursorType));
        assertSame(CreatePathsCursorRequest.class, CursorFactory.resolve(CreatePathsCursorRequest.CursorType));
        assertSame(CreateGraphCursorRequest.class, CursorFactory.resolve(CreateGraphCursorRequest.CursorType));
        assertSame(CreateGraphHierarchyCursorRequest.class, CursorFactory.resolve(CreateGraphHierarchyCursorRequest.CursorType));
        assertSame(CreateCsvCursorRequest.class, CursorFactory.resolve(CreateCsvCursorRequest.CursorType));
        assertSame(CountCursorRequest.class, CursorFactory.resolve(CountCursorRequest.CursorType));
        assertSame(ProjectionCursorRequest.class, CursorFactory.resolve(ProjectionCursorRequest.CursorType));
        assertSame(LogicalGraphCursorRequest.class, CursorFactory.resolve(LogicalGraphCursorRequest.CursorType));
    }

    @Test
    public void testResolveFallsBackToTheLogicalGraphCursorForAnUnknownName() throws Exception {
        assertSame(LogicalGraphCursorRequest.class, CursorFactory.resolve("noSuchCursor"));
        assertSame(LogicalGraphCursorRequest.class, CursorFactory.resolve(null));
        CreateCursorRequest request = CursorFactory.request("Dragons", "noSuchCursor", new CreatePageRequest(7));
        assertTrue(request instanceof LogicalGraphCursorRequest);
        assertEquals(7, request.getCreatePageRequest().getPageSize());
    }

    /** the cursor request package, as a jar: copied from target/classes, or the jar the classes already come from */
    private static File cursorPackageJar() throws IOException {
        Path source;
        try {
            source = Paths.get(CreateCursorRequest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (java.net.URISyntaxException e) {
            throw new IOException(e);
        }
        if (Files.isRegularFile(source)) {
            return source.toFile();
        }
        String folder = CreateCursorRequest.class.getPackage().getName().replace('.', '/');
        File jar = File.createTempFile("cursor-requests", ".jar");
        jar.deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar));
             Stream<Path> files = Files.list(source.resolve(folder))) {
            // the folders too, as a built jar has them: the class loader finds the package by its folder entry
            String parent = "";
            for (String part : folder.split("/")) {
                parent += part + "/";
                out.putNextEntry(new JarEntry(parent));
                out.closeEntry();
            }
            for (Path file : (Iterable<Path>) files::iterator) {
                if (!file.toString().endsWith(".class")) {
                    continue;
                }
                out.putNextEntry(new JarEntry(folder + "/" + file.getFileName()));
                Files.copy(file, out);
                out.closeEntry();
            }
            // a scan reads every entry: as many as a real jar has, so concurrent scans overlap as they do in the engine
            for (int i = 0; i < FILLER_ENTRIES; i++) {
                out.putNextEntry(new JarEntry("filler/" + i + ".txt"));
                out.closeEntry();
            }
        }
        return jar;
    }
}
