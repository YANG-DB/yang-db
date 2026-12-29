package com.yangdb.fuse.executor.ontology.schema.load;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.logical.LogicalGraphModel;
import com.yangdb.fuse.model.logical.LogicalNode;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Assert;
import org.junit.Test;

import java.io.InputStream;
import java.io.StringReader;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Load requests in parallel store the dates they were sent (KNOWN_ISSUES Q107). Every request has its own transformer,
 * as in the engine; what they shared was the date format. Each stored date is compared with the one its row held:
 * a shared format also gives wrong dates without an error. {@code -Ddates.race.rounds=200} repeats a test longer.
 */
public class ParallelDateLoadTest {
    private static final int ROUNDS = Integer.getInteger("dates.race.rounds", 20);
    private static final int THREADS = 8;
    private static final int REQUESTS = 25;
    private static final int ROWS = 20;

    private static final DateTimeFormatter STORED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final Function<LocalDateTime, String> EPOCH_MILLIS = date -> String.valueOf(date.toInstant(ZoneOffset.UTC).toEpochMilli());
    // read by DateParser, the fallback for what the default format refuses
    private static final Function<LocalDateTime, String> ISO = date -> date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"));

    /** translates the rows of one request, row i holding the date texts.get(i) */
    private interface Request {
        List<DocumentBuilder> translate(List<String> texts) throws Exception;
    }

    private static List<DocumentBuilder> csvRequest(List<String> texts) throws Exception {
        StringBuilder csv = new StringBuilder("id,firstName,birthDate\n");
        for (int i = 0; i < texts.size(); i++)
            csv.append(i).append(",name,").append(texts.get(i)).append('\n');
        return CsvLoadStreamingTest.horseTransformer(null)
                .transform(CsvLoadStreamingTest.csv("Person", new StringReader(csv.toString())), GraphDataLoader.Directive.INSERT)
                .getEntities();
    }

    private static List<DocumentBuilder> graphRequest(List<String> texts) throws Exception {
        LogicalGraphModel graph = new LogicalGraphModel();
        for (int i = 0; i < texts.size(); i++)
            graph.with(new LogicalNode(String.valueOf(i), "Person").withProperty("birthDate", texts.get(i)));
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream provider = ParallelDateLoadTest.class.getClassLoader().getResourceAsStream("schema/DragonsIndexProviderNested.conf");
             InputStream ontology = ParallelDateLoadTest.class.getClassLoader().getResourceAsStream("schema/Dragons.json")) {
            return new EntityTransformer(new Ontology.Accessor(mapper.readValue(ontology, Ontology.class)),
                    mapper.readValue(provider, IndexProvider.class), CsvLoadStreamingTest.horseSchema(), null, null)
                    .transform(graph, GraphDataLoader.Directive.INSERT).getEntities();
        }
    }

    /** a date of its own for every row, 1900 to 2059, with every part of it changing from row to row */
    private static LocalDateTime date(int thread, int request, int row) {
        int n = (request * ROWS + row) * THREADS + thread;
        return LocalDateTime.of(1900 + n % 160, 1 + n % 12, 1 + n % 28, n % 24, n % 60, (n * 7) % 60, (n * 37 % 1000) * 1_000_000);
    }

    private static void assertDatesKept(Function<LocalDateTime, String> format, Function<LocalDateTime, String> stored, Request loader) throws Exception {
        AtomicInteger errors = new AtomicInteger();
        AtomicInteger wrong = new AtomicInteger();
        AtomicInteger missing = new AtomicInteger();
        int failedRounds = 0;
        List<String> examples = new ArrayList<>();
        ExecutorService threads = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                int before = errors.get() + wrong.get() + missing.get();
                CyclicBarrier start = new CyclicBarrier(THREADS);
                List<Future<?>> running = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    int thread = t;
                    running.add(threads.submit(() -> {
                        start.await();
                        for (int request = 0; request < REQUESTS; request++) {
                            List<String> texts = new ArrayList<>();
                            for (int row = 0; row < ROWS; row++)
                                texts.add(format.apply(date(thread, request, row)));
                            List<DocumentBuilder> documents;
                            try {
                                documents = loader.translate(texts);
                            } catch (RuntimeException e) {
                                if (errors.getAndIncrement() == 0)
                                    note(examples, texts.get(0) + " .. -> " + e);
                                continue;
                            }
                            for (int row = 0; row < ROWS; row++) {
                                String expected = stored.apply(date(thread, request, row));
                                JsonNode date = documents.get(row).getNode().get("birthDate");
                                if (date == null)
                                    missing.incrementAndGet();
                                else if (!expected.equals(date.asText()) && wrong.getAndIncrement() < 3)
                                    note(examples, texts.get(row) + " -> " + date.asText());
                            }
                        }
                        return null;
                    }));
                }
                for (Future<?> future : running)
                    future.get();
                if (errors.get() + wrong.get() + missing.get() > before)
                    failedRounds++;
            }
        } finally {
            threads.shutdownNow();
        }
        String result = String.format("%d of %d rounds failed; of %d requests %d threw; of %d rows %d got a wrong date and %d none; %s",
                failedRounds, ROUNDS, ROUNDS * THREADS * REQUESTS, errors.get(), ROUNDS * THREADS * REQUESTS * ROWS, wrong.get(), missing.get(), examples);
        Assert.assertEquals(result, 0, failedRounds);
    }

    private static void note(List<String> examples, String example) {
        synchronized (examples) {
            examples.add(example);
        }
    }

    @Test
    public void testParallelCsvLoadsKeepDatesInTheDefaultFormat() throws Exception {
        assertDatesKept(STORED::format, STORED::format, ParallelDateLoadTest::csvRequest);
    }

    @Test
    public void testParallelCsvLoadsKeepEpochMillisDates() throws Exception {
        assertDatesKept(EPOCH_MILLIS, STORED::format, ParallelDateLoadTest::csvRequest);
    }

    @Test
    public void testParallelCsvLoadsKeepIsoDates() throws Exception {
        assertDatesKept(ISO, DataLoaderUtilsTest::localAsStored, ParallelDateLoadTest::csvRequest);
    }

    @Test
    public void testParallelGraphLoadsKeepDatesInTheDefaultFormat() throws Exception {
        assertDatesKept(STORED::format, STORED::format, ParallelDateLoadTest::graphRequest);
    }

    @Test
    public void testParallelGraphLoadsKeepIsoDates() throws Exception {
        assertDatesKept(ISO, DataLoaderUtilsTest::localAsStored, ParallelDateLoadTest::graphRequest);
    }
}
