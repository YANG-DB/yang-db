package com.yangdb.fuse.executor.ontology.schema.load;

import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import com.yangdb.fuse.model.logical.LogicalGraphModel;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.allOk;
import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.context;

/** KNOWN_ISSUES L5 through the two loaders: a file bigger than one chunk becomes several bulks and every row is reported */
public class LoadersChunkTest {
    private Client client;
    private RawSchema schema;
    private final List<Integer> bulks = new ArrayList<>();
    private final LoadSettings settings = new LoadSettings(100, Long.MAX_VALUE, 0, 1, false, false);

    @Before
    public void setUp() {
        client = Mockito.mock(Client.class);
        Mockito.when(client.bulk(Mockito.any())).thenAnswer(i -> {
            BulkRequest request = i.getArgument(0);
            bulks.add(request.requests().size());
            PlainActionFuture<BulkResponse> future = new PlainActionFuture<>();
            future.onResponse(allOk(request));
            return future;
        });
        schema = Mockito.mock(RawSchema.class);
        Mockito.when(schema.getPartition(Mockito.any())).thenReturn(new StaticIndexPartitions("idx_dragon"));
    }

    @Test
    public void testCsvLoaderSendsALargeFileInChunks() throws Exception {
        CSVTransformer transformer = Mockito.mock(CSVTransformer.class);
        Mockito.doAnswer(i -> {
            i.<Consumer<DataTransformerContext<Object>>>getArgument(2).accept(context(250, 0));
            return null;
        }).when(transformer).transform(Mockito.any(), Mockito.anyInt(), Mockito.any());
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client, transformer, schema);
        loader.setLoadSettings(settings);

        LoadResponse<String, ?> response = loader.load("Dragon", "Dragon", "id\n1\n", GraphDataLoader.Directive.INSERT);

        Assert.assertEquals(Arrays.asList(100, 100, 50), bulks);
        Assert.assertEquals(250, ((Response) response.getResponses().get(1)).getSuccesses().size());
    }

    @Test
    public void testGraphLoaderSendsALargeGraphInChunks() {
        EntityTransformer transformer = Mockito.mock(EntityTransformer.class);
        Mockito.when(transformer.transform(Mockito.any(), Mockito.any())).thenReturn((DataTransformerContext) context(150, 60));
        IndexProviderBasedGraphLoader loader = new IndexProviderBasedGraphLoader(client, transformer, schema, null);
        loader.setLoadSettings(settings);

        LoadResponse<String, ?> response = loader.load("Dragons", new LogicalGraphModel(), GraphDataLoader.Directive.UPSERT);

        Assert.assertEquals(Arrays.asList(100, 100, 10), bulks);
        Assert.assertEquals(210, ((Response) response.getResponses().get(1)).getSuccesses().size());
    }
}
