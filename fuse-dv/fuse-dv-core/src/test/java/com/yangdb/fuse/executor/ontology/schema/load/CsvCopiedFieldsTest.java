package com.yangdb.fuse.executor.ontology.schema.load;

import com.fasterxml.jackson.databind.JsonNode;
import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.OpenSearchException;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.get.MultiGetAction;
import org.opensearch.action.get.MultiGetItemResponse;
import org.opensearch.action.get.MultiGetRequest;
import org.opensearch.action.get.MultiGetRequestBuilder;
import org.opensearch.action.get.MultiGetResponse;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.core.common.bytes.BytesArray;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.get.GetResult;
import org.opensearch.transport.client.Client;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A relation row that doesn't carry the copied (redundant) fields of its side entities gets them from the stored
 * entities (KNOWN_ISSUES Q32). When that read fails the row fails: stored without the fields, a later filter on them
 * would miss it without an error (Q112).
 */
public class CsvCopiedFieldsTest {
    private static final String HEADER = "id,entityA.id,entityA.type,entityB.id,entityB.type,date\n";
    private static final String DATE = "2020-01-15 10:20:30.123";
    private static final OpenSearchException SHARD_DOWN = new OpenSearchException("no shard available");

    private static String row(int id, String from, String to) {
        return id + "," + from + ",Dragon," + to + ",Dragon," + DATE + "\n";
    }

    /** dragons are stored in {@code indices}, relations in the index of {@link CsvLoadStreamingTest#horseSchema()} */
    private static RawSchema schema(String... indices) {
        RawSchema schema = CsvLoadStreamingTest.horseSchema();
        IndexPartitions.Partition partition = () -> Arrays.asList(indices);
        Mockito.when(schema.getPartitions(Mockito.any())).thenReturn(Collections.singletonList(partition));
        return schema;
    }

    private static MultiGetItemResponse found(MultiGetRequest.Item item) {
        BytesArray source = new BytesArray("{\"name\":\"name of " + item.id() + "\",\"color\":\"RED\"}");
        return new MultiGetItemResponse(new GetResponse(new GetResult(item.index(), item.id(), 0, 1, 1, true, source,
                Collections.emptyMap(), Collections.emptyMap())), null);
    }

    private static MultiGetItemResponse notStored(MultiGetRequest.Item item) {
        return new MultiGetItemResponse(new GetResponse(new GetResult(item.index(), item.id(), -2, 0, -1, false, null,
                Collections.emptyMap(), Collections.emptyMap())), null);
    }

    private static MultiGetItemResponse failed(MultiGetRequest.Item item, Exception why) {
        return new MultiGetItemResponse(null, new MultiGetResponse.Failure(item.index(), item.id(), why));
    }

    /** a client whose bulks succeed and whose multi-gets answer each item with {@code read} */
    private static Client client(Function<MultiGetRequest.Item, MultiGetItemResponse> read) {
        Client client = CsvLoadStreamingTest.okClient(null);
        Mockito.when(client.prepareMultiGet()).thenAnswer(i -> new MultiGetRequestBuilder(client, MultiGetAction.INSTANCE));
        Mockito.when(client.execute(Mockito.eq(MultiGetAction.INSTANCE), Mockito.any())).thenAnswer(i -> {
            MultiGetRequest request = i.getArgument(1);
            PlainActionFuture<MultiGetResponse> future = new PlainActionFuture<>();
            future.onResponse(new MultiGetResponse(request.getItems().stream().map(read).toArray(MultiGetItemResponse[]::new)));
            return future;
        });
        return client;
    }

    private static DataTransformerContext<Object> transform(RawSchema schema, Client client, String csv) throws Exception {
        return CsvLoadStreamingTest.transformer(schema, client).transform(CsvLoadStreamingTest.csv("Fire", new StringReader(csv)), GraphDataLoader.Directive.INSERT);
    }

    private static List<String> stored(DataTransformerContext<Object> context) {
        return context.getRelations().stream().filter(DocumentBuilder::isSuccess).map(DocumentBuilder::getId).collect(Collectors.toList());
    }

    @Test
    public void testCopiedFieldsComeFromTheStoredEntities() throws Exception {
        DataTransformerContext<Object> context = transform(schema("dragon"), client(CsvCopiedFieldsTest::found), HEADER + row(1, "d1", "d2"));
        Assert.assertEquals(Arrays.asList("1.in", "1.out"), stored(context));
        JsonNode out = context.getRelations().get(1).getNode();
        Assert.assertEquals("name of d1", out.get("entityA").get("name").asText());
        Assert.assertEquals("name of d2", out.get("entityB").get("name").asText());
        Assert.assertEquals("RED", out.get("entityB").get("color").asText());
    }

    @Test
    public void testRowWhoseSideEntityCouldNotBeReadFailsAndTheOthersLoad() throws Exception {
        RawSchema schema = schema("dragon");
        Client client = client(item -> item.id().equals("d3") ? failed(item, SHARD_DOWN) : found(item));
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client, CsvLoadStreamingTest.transformer(schema, client), schema);
        LoadResponse<String, FuseError> response = loader.load("Relation", "Fire",
                HEADER + row(1, "d1", "d2") + row(2, "d1", "d3") + row(3, "d3", "d2") + row(4, "d2", "d1"), GraphDataLoader.Directive.INSERT);
        // neither document of rows 2 and 3 is stored
        Assert.assertEquals(Arrays.asList("1.in", "4.in", "1.out", "4.out"), response.getResponses().get(1).getSuccesses());
        List<FuseError> failures = response.getResponses().get(0).getFailures();
        Assert.assertEquals(2, failures.size());
        Assert.assertEquals("CSV Transformation Error", failures.get(0).getErrorCode());
        Assert.assertEquals("row 2 was not loaded: the stored Dragon d3 could not be read for the fields copied from it: no shard available",
                failures.get(0).getErrorDescription());
        Assert.assertTrue(failures.get(1).getErrorDescription(), failures.get(1).getErrorDescription().startsWith("row 3 was not loaded: "));
    }

    @Test
    public void testRowWhoseSideEntityIsNotStoredYetLoadsWithoutTheFields() throws Exception {
        DataTransformerContext<Object> context = transform(schema("dragon"), client(CsvCopiedFieldsTest::notStored), HEADER + row(1, "d1", "d2"));
        assertLoadedWithoutFields(context);
    }

    @Test
    public void testRowLoadsWithoutTheFieldsWhenTheEntityIndexDoesNotExistYet() throws Exception {
        DataTransformerContext<Object> context = transform(schema("dragon"),
                client(item -> failed(item, new IndexNotFoundException(item.index()))), HEADER + row(1, "d1", "d2"));
        assertLoadedWithoutFields(context);
    }

    private static void assertLoadedWithoutFields(DataTransformerContext<Object> context) {
        Assert.assertEquals(Arrays.asList("1.in", "1.out"), stored(context));
        Assert.assertTrue(context.getTransformationResponse().getFailures().isEmpty());
        Assert.assertFalse(context.getRelations().get(0).getNode().get("entityA").has("name"));
    }

    /** the loader writes to the lower-case name, so the entities are read from it too */
    @Test
    public void testEntitiesAreReadFromTheLowerCaseIndexTheyWereWrittenTo() throws Exception {
        Client client = client(item -> item.index().equals("dragon") ? found(item) : failed(item, new IndexNotFoundException(item.index())));
        DataTransformerContext<Object> context = transform(schema("Dragon"), client, HEADER + row(1, "d1", "d2"));
        Assert.assertEquals("name of d1", context.getRelations().get(1).getNode().get("entityA").get("name").asText());
    }

    /** an entity type in several indices is read from each: one that has the entity is enough, a failed one may have had it */
    @Test
    public void testEntityTypeInTwoIndicesFailsOnlyWhenNoIndexHadTheEntity() throws Exception {
        for (String failing : new String[]{"dragon_1", "dragon_2"}) {
            Client client = client(item -> item.index().equals(failing) ? failed(item, SHARD_DOWN)
                    : item.id().equals("d3") ? notStored(item) : found(item));
            DataTransformerContext<Object> context = transform(schema("dragon_1", "dragon_2"), client, HEADER + row(1, "d1", "d2") + row(2, "d1", "d3"));
            Assert.assertEquals(Arrays.asList("1.in", "1.out"), stored(context));
            Assert.assertEquals("name of d1", context.getRelations().get(0).getNode().get("entityB").get("name").asText());
            Assert.assertEquals(1, context.getTransformationResponse().getFailures().size());
        }
    }

    @Test
    public void testRowsThatCarryTheFieldsDoNotReadTheEntities() throws Exception {
        List<String> read = new ArrayList<>();
        Client client = client(item -> {
            read.add(item.id());
            return failed(item, SHARD_DOWN);
        });
        DataTransformerContext<Object> context = transform(schema("dragon"), client,
                "id,entityA.id,entityA.type,entityB.id,entityB.type,date,entityA.name,entityA.color,entityB.name,entityB.color\n"
                        + "1,d1,Dragon,d2,Dragon," + DATE + ",a,RED,b,BLUE\n");
        Assert.assertEquals(Arrays.asList("1.in", "1.out"), stored(context));
        Assert.assertTrue(read.isEmpty());
    }

    /** the request itself fails, not an item: nothing more is loaded, and the answer says so */
    @Test
    public void testLoadStopsAndSaysSoWhenTheWholeReadFails() throws Exception {
        RawSchema schema = schema("dragon");
        Client client = client(item -> {
            if (item.id().equals("d3"))
                throw SHARD_DOWN;
            return found(item);
        });
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client, CsvLoadStreamingTest.transformer(schema, client), schema);
        loader.setLoadSettings(new LoadSettings(1, Long.MAX_VALUE, 0, 1, false, false));
        LoadResponse<String, FuseError> response = loader.load("Relation", "Fire",
                HEADER + row(1, "d1", "d2") + row(2, "d1", "d3") + row(3, "d1", "d2"), GraphDataLoader.Directive.INSERT);
        Assert.assertEquals(Arrays.asList("1.in", "1.out"), response.getResponses().get(1).getSuccesses());
        List<FuseError> failures = response.getResponses().get(1).getFailures();
        Assert.assertEquals(1, failures.size());
        Assert.assertEquals("load stopped", failures.get(0).getErrorCode());
        Assert.assertTrue(failures.get(0).getErrorDescription(), failures.get(0).getErrorDescription().contains("no shard available"));
    }
}
