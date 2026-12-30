package com.yangdb.fuse.executor.ontology.schema.load;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.transport.client.Client;

import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.allOk;

/**
 * The CSV load reads, translates and sends a file a chunk at a time. {@link #testLargeCsvFileLoadsEveryRowInChunks}
 * loads a large file through the real transformer and loader against a stub bulk client: run it with a large
 * {@code -Dcsv.heap.rows} and a small {@code -Xmx} to measure the heap a load needs; the default size keeps the build fast.
 */
public class CsvLoadStreamingTest {
    private static final int ROWS = Integer.getInteger("csv.heap.rows", 20_000);

    static CSVTransformer horseTransformer(Client client) throws Exception {
        return transformer(horseSchema(), client);
    }

    static CSVTransformer transformer(RawSchema schema, Client client) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        IndexProvider provider;
        Ontology ontology;
        try (InputStream stream = CsvLoadStreamingTest.class.getClassLoader().getResourceAsStream("schema/DragonsIndexProviderNested.conf")) {
            provider = mapper.readValue(stream, IndexProvider.class);
        }
        try (InputStream stream = CsvLoadStreamingTest.class.getClassLoader().getResourceAsStream("schema/Dragons.json")) {
            ontology = mapper.readValue(stream, Ontology.class);
        }
        return new CSVTransformer(new Ontology.Accessor(ontology), provider, schema, null, client);
    }

    static RawSchema horseSchema() {
        RawSchema schema = Mockito.mock(RawSchema.class, Mockito.withSettings().stubOnly());
        Mockito.when(schema.getPartition(Mockito.any())).thenReturn(new StaticIndexPartitions("horse"));
        return schema;
    }

    /** a client whose bulks all succeed; stub-only, so it keeps no reference to the requests it gets */
    static Client okClient(List<Integer> sizes) {
        Client client = Mockito.mock(Client.class, Mockito.withSettings().stubOnly());
        Mockito.when(client.bulk(Mockito.any())).thenAnswer(i -> {
            BulkRequest request = i.getArgument(0);
            if (sizes != null)
                sizes.add(request.requests().size());
            PlainActionFuture<BulkResponse> future = new PlainActionFuture<>();
            future.onResponse(allOk(request));
            return future;
        });
        return client;
    }

    static File horses(int rows) throws Exception {
        File file = File.createTempFile("horses", ".csv");
        file.deleteOnExit();
        try (Reader in = new HorseRows(rows); BufferedWriter out = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            char[] buffer = new char[8192];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer))
                out.write(buffer, 0, n);
        }
        return file;
    }

    /** the most heap in use right after a collection, over every pool, while {@code run} runs */
    private static long peakLiveHeap(Runnable run) throws InterruptedException {
        long[] peak = {0};
        Thread sampler = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                long live = 0;
                for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans())
                    if (pool.getType() == MemoryType.HEAP && pool.getCollectionUsage() != null)
                        live += pool.getCollectionUsage().getUsed();
                peak[0] = Math.max(peak[0], live);
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        sampler.setDaemon(true);
        sampler.start();
        run.run();
        sampler.interrupt();
        sampler.join();
        return peak[0];
    }

    @Test
    public void testLargeCsvFileLoadsEveryRowInChunks() throws Exception {
        File csv = horses(ROWS);
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(okClient(null), horseTransformer(null), horseSchema());
        loader.setLoadSettings(new LoadSettings(LoadSettings.DEFAULT_MAX_ROWS, LoadSettings.DEFAULT_MAX_MB * 1024L * 1024L, 0, 1, false, false));
        LoadResponse<String, FuseError>[] response = new LoadResponse[1];
        long start = System.currentTimeMillis();
        long peak = peakLiveHeap(() -> {
            try {
                response[0] = loader.load("Entity", "Horse", csv, GraphDataLoader.Directive.INSERT);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        System.out.printf("csv heap: rows=%d file=%d MB max heap=%d MB peak live heap=%d MB in %d ms%n", ROWS,
                csv.length() >> 20, Runtime.getRuntime().maxMemory() >> 20, peak >> 20, System.currentTimeMillis() - start);
        Assert.assertEquals(ROWS, response[0].getResponses().get(1).getSuccesses().size());
        Assert.assertTrue(response[0].getResponses().get(1).getFailures().isEmpty());
    }
    static CSVTransformer.CsvElement csv(String label, Reader content) {
        return new CSVTransformer.CsvElement() {
            @Override
            public String label() {
                return label;
            }

            @Override
            public String type() {
                return label;
            }

            @Override
            public Reader content() {
                return content;
            }
        };
    }

    /** horse rows made as they are read, counting the rows handed out */
    private static class HorseRows extends Reader {
        private final int rows;
        private int made;
        private String line = "id,name,weight,maxSpeed,distance\n";
        private int at;

        HorseRows(int rows) {
            this.rows = rows;
        }

        @Override
        public int read(char[] buffer, int offset, int length) {
            if (at == line.length()) {
                if (made == rows)
                    return -1;
                line = "H" + made + ",horse " + made + ",200,50,100\n";
                made++;
                at = 0;
            }
            int n = Math.min(length, line.length() - at);
            line.getChars(at, at + n, buffer, offset);
            at += n;
            return n;
        }

        @Override
        public void close() {
        }
    }

    @Test
    public void testTransformHandsOnEachBatchBeforeReadingTheRestOfTheFile() throws Exception {
        HorseRows file = new HorseRows(20_000);
        List<Integer> sizes = new ArrayList<>();
        int[] readAhead = {0};
        int[] handedOn = {0};
        horseTransformer(null).transform(csv("Horse", file), 1_000, batch -> {
            handedOn[0] += batch.getEntities().size();
            readAhead[0] = Math.max(readAhead[0], file.made - handedOn[0]);
            sizes.add(batch.getEntities().size());
        });
        Assert.assertEquals(20, sizes.size());
        Assert.assertEquals(20_000, handedOn[0]);
        Assert.assertTrue("rows read ahead of the batch handed on: " + readAhead[0], readAhead[0] < 1_000);
    }

    @Test
    public void testTransformBatchesKeepEveryRowInOrder() throws Exception {
        List<String> ids = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        horseTransformer(null).transform(csv("Horse", new HorseRows(5)), 2, batch -> {
            sizes.add(batch.getEntities().size());
            batch.getEntities().forEach(document -> ids.add(document.getId()));
        });
        Assert.assertEquals(Arrays.asList(2, 2, 1), sizes);
        Assert.assertEquals(Arrays.asList("H0", "H1", "H2", "H3", "H4"), ids);
    }

    @Test
    public void testWholeFileTransformStillReturnsOneContext() throws Exception {
        DataTransformerContext context = horseTransformer(null).transform(csv("Horse", new HorseRows(3)), GraphDataLoader.Directive.INSERT);
        Assert.assertEquals(3, context.getEntities().size());
        Assert.assertTrue(context.getTransformationResponse().getFailures().isEmpty());
    }

    @Test
    public void testMalformedRowLoadsTheRowsBeforeItAndReportsTheError() throws Exception {
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(okClient(null), horseTransformer(null), horseSchema());
        loader.setLoadSettings(new LoadSettings(1, Long.MAX_VALUE, 0, 1, false, false));
        LoadResponse<String, FuseError> response = loader.load("Entity", "Horse",
                "id,name,weight,maxSpeed,distance\nH1,a,1,1,1\nH2,b,1,1,1\nH3,\"unclosed,1,1,1\n", GraphDataLoader.Directive.INSERT);
        Assert.assertEquals(Arrays.asList("H1", "H2"), response.getResponses().get(1).getSuccesses());
        List<FuseError> parse = response.getResponses().get(0).getFailures();
        Assert.assertEquals(1, parse.size());
        Assert.assertEquals("CSV parse error", parse.get(0).getErrorCode());
        Assert.assertTrue(parse.get(0).getErrorDescription(), parse.get(0).getErrorDescription().startsWith("the rows after row 2 were not loaded"));
    }

    @Test
    public void testStringPayloadLoadsThroughTheSameChunks() throws Exception {
        List<Integer> sizes = new ArrayList<>();
        Client client = okClient(sizes);
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client, horseTransformer(null), horseSchema());
        loader.setLoadSettings(new LoadSettings(2, Long.MAX_VALUE, 0, 1, false, false));
        StringBuilder payload = new StringBuilder();
        try (Reader rows = new HorseRows(5)) {
            for (int c = rows.read(); c >= 0; c = rows.read())
                payload.append((char) c);
        }
        LoadResponse<String, FuseError> response = loader.load("Entity", "Horse", payload.toString(), GraphDataLoader.Directive.INSERT);
        Assert.assertEquals(Arrays.asList(2, 2, 1), sizes);
        Assert.assertEquals(5, response.getResponses().get(1).getSuccesses().size());
    }

    @Test
    public void testHeaderOnlyFileSendsNothingAndReportsNothing() throws Exception {
        List<Integer> sizes = new ArrayList<>();
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(okClient(sizes), horseTransformer(null), horseSchema());
        LoadResponse<String, FuseError> response = loader.load("Entity", "Horse", "id,name,weight,maxSpeed,distance\n", GraphDataLoader.Directive.INSERT);
        Assert.assertTrue(sizes.isEmpty());
        Assert.assertTrue(response.getResponses().get(1).getSuccesses().isEmpty());
        Assert.assertTrue(response.getResponses().get(0).getFailures().isEmpty());
    }

    @Test
    public void testMalformedFirstRowLoadsNothingAndReportsTheError() throws Exception {
        List<Integer> sizes = new ArrayList<>();
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(okClient(sizes), horseTransformer(null), horseSchema());
        LoadResponse<String, FuseError> response = loader.load("Entity", "Horse",
                "id,name,weight,maxSpeed,distance\nH1,\"unclosed,1,1,1\n", GraphDataLoader.Directive.INSERT);
        Assert.assertTrue(sizes.isEmpty());
        Assert.assertEquals(1, response.getResponses().get(0).getFailures().size());
        Assert.assertTrue(response.getResponses().get(0).getFailures().get(0).getErrorDescription().startsWith("the rows after row 0 were not loaded"));
    }

    /** KNOWN_ISSUES Q62: one failure per row (a relation row makes two documents), with the row number and the reason */
    @Test
    public void testRelationRowThatFailsTranslationIsReportedOnceWithItsNumber() throws Exception {
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(okClient(null), horseTransformer(null), horseSchema());
        loader.setLoadSettings(new LoadSettings(2, Long.MAX_VALUE, 0, 1, false, false));
        LoadResponse<String, FuseError> response = loader.load("Relation", "Know", "id,entityA.id,entityA.type,entityB.id,entityB.type,startDate\n"
                + "1,10,Person,11,Person,2000-01-01\n2,10,Person,11,Person,2000-01-01\n3,12,Person,13,NoSuchType,2000-01-01\n"
                + "4,12,Person,13,Person,2000-01-01\n", GraphDataLoader.Directive.INSERT);
        Assert.assertEquals(Arrays.asList("1.in", "2.in", "1.out", "2.out", "4.in", "4.out"), response.getResponses().get(1).getSuccesses());
        List<FuseError> failures = response.getResponses().get(0).getFailures();
        Assert.assertEquals(1, failures.size());
        Assert.assertEquals("CSV Transformation Error", failures.get(0).getErrorCode());
        // the third row of the file, the first of its batch
        Assert.assertEquals("row 3 was not loaded: Relation Know has no ontology pair Person -> NoSuchType",
                failures.get(0).getErrorDescription());
    }

    @Test
    public void testEntityRowsThatFailTranslationAreReportedWithTheirNumbers() throws Exception {
        Ontology ontology;
        try (InputStream stream = CsvLoadStreamingTest.class.getClassLoader().getResourceAsStream("schema/Dragons.json")) {
            ontology = new ObjectMapper().readValue(stream, Ontology.class);
        }
        // an index provider that doesn't store the type
        CSVTransformer transformer = new CSVTransformer(new Ontology.Accessor(ontology), new IndexProvider(), horseSchema(), null, null);
        LoadResponse<String, FuseError> response = new IndexProviderBasedCSVLoader(okClient(null), transformer, horseSchema())
                .load("Entity", "Horse", "id,name\nH1,a\nH2,b\n", GraphDataLoader.Directive.INSERT);
        List<FuseError> failures = response.getResponses().get(0).getFailures();
        Assert.assertEquals(2, failures.size());
        Assert.assertTrue(failures.get(0).getErrorDescription(), failures.get(0).getErrorDescription().startsWith("row 1 was not loaded: "));
        Assert.assertTrue(failures.get(1).getErrorDescription(), failures.get(1).getErrorDescription().startsWith("row 2 was not loaded: "));
        Assert.assertTrue(response.getResponses().get(1).getSuccesses().isEmpty());
    }
}
