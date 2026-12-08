package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.action.admin.indices.forcemerge.ForceMergeRequest;
import org.opensearch.action.admin.indices.settings.get.GetSettingsResponse;
import org.opensearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.opensearch.action.delete.DeleteRequest;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.core.common.bytes.BytesArray;
import org.opensearch.index.get.GetResult;
import org.opensearch.common.settings.Settings;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.transport.client.Client;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

/** the requests {@link ClientIndexOps} makes, checked against a mocked client */
public class ClientIndexOpsTest {
    private Client client;
    private ClientIndexOps ops;

    @Before
    public void setUp() {
        client = Mockito.mock(Client.class, Mockito.RETURNS_DEEP_STUBS);
        ops = new ClientIndexOps(client);
    }

    private static <T> PlainActionFuture<T> done(T value) {
        PlainActionFuture<T> future = new PlainActionFuture<>();
        future.onResponse(value);
        return future;
    }

    private void settings(String refresh, String replicas) {
        Settings.Builder builder = Settings.builder();
        if (refresh != null)
            builder.put("index.refresh_interval", refresh);
        builder.put("index.number_of_replicas", replicas);
        Mockito.when(client.admin().indices().getSettings(Mockito.any()))
                .thenReturn(done(new GetSettingsResponse(Collections.singletonMap("idx", builder.build()), Collections.emptyMap())));
    }

    /** the marker document of "idx", or none */
    private void markerDoc(String json) {
        GetResult result = new GetResult(ClientIndexOps.MARKER_INDEX, "idx", json == null ? -2 : 0, json == null ? 0 : 1, json == null ? -1 : 1, json != null,
                json == null ? null : new BytesArray(json), null, null);
        Mockito.when(client.get(Mockito.any())).thenReturn(done(new GetResponse(result)));
    }

    @Test
    public void testReadsRefreshIntervalAndReplicas() {
        settings("5s", "2");
        LoadProfile.Original original = ops.read("idx").get();
        Assert.assertEquals("5s", original.refreshInterval);
        Assert.assertEquals(2, original.replicas);
    }

    @Test
    public void testUnsetRefreshIntervalReadsAsNull() {
        settings(null, "1");
        Assert.assertNull(ops.read("idx").get().refreshInterval);
    }

    @Test
    public void testMissingIndexReadsAsEmpty() {
        Mockito.when(client.admin().indices().getSettings(Mockito.any())).thenThrow(new IndexNotFoundException("idx"));
        Assert.assertEquals(Optional.empty(), ops.read("idx"));
    }

    @Test
    public void testApplyTurnsRefreshOffReplicasToZeroAndLeavesAMarker() {
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.index(Mockito.any())).thenReturn(done(null));
        ops.apply("idx", new LoadProfile.Original("5s", 2));

        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertEquals("-1", settings.getValue().settings().get("index.refresh_interval"));
        Assert.assertEquals("0", settings.getValue().settings().get("index.number_of_replicas"));

        ArgumentCaptor<IndexRequest> marker = ArgumentCaptor.forClass(IndexRequest.class);
        Mockito.verify(client).index(marker.capture());
        Assert.assertEquals(ClientIndexOps.MARKER_INDEX, marker.getValue().index());
        Assert.assertEquals("idx", marker.getValue().id());
        Assert.assertTrue(marker.getValue().source().utf8ToString().contains("5s"));
    }

    @Test
    public void testApplyLeavesReplicasAloneWhenThereAreNone() {
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.index(Mockito.any())).thenReturn(done(null));
        ops.apply("idx", new LoadProfile.Original(null, 0));
        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertNull(settings.getValue().settings().get("index.number_of_replicas"));
    }

    @Test
    public void testMarkerIsReadFromItsDocument() {
        markerDoc("{\"refresh_interval\":\"9s\",\"replicas\":3}");
        LoadProfile.Original original = ops.marker("idx").get();
        Assert.assertEquals("9s", original.refreshInterval);
        Assert.assertEquals(3, original.replicas);
    }

    @Test
    public void testNoMarkerWhenThereIsNoDocumentOrNoMarkerIndex() {
        markerDoc(null);
        Assert.assertEquals(Optional.empty(), ops.marker("idx"));
        Mockito.when(client.get(Mockito.any())).thenThrow(new IndexNotFoundException(ClientIndexOps.MARKER_INDEX));
        Assert.assertEquals(Optional.empty(), ops.marker("idx"));
    }

    @Test
    public void testRestoreWritesTheOriginalsBackAndDeletesTheMarker() {
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.delete(Mockito.any())).thenReturn(done(null));
        ops.restore("idx", new LoadProfile.Original(null, 1));

        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertNull(settings.getValue().settings().get("index.refresh_interval"));
        Assert.assertTrue("an unset interval is sent as null, which resets it", settings.getValue().settings().keySet().contains("index.refresh_interval"));
        Assert.assertEquals("1", settings.getValue().settings().get("index.number_of_replicas"));

        ArgumentCaptor<DeleteRequest> delete = ArgumentCaptor.forClass(DeleteRequest.class);
        Mockito.verify(client).delete(delete.capture());
        Assert.assertEquals(ClientIndexOps.MARKER_INDEX, delete.getValue().index());
        Assert.assertEquals("idx", delete.getValue().id());
    }

    @Test
    public void testRestoreWritesAnExplicitRefreshIntervalBack() {
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.delete(Mockito.any())).thenThrow(new IndexNotFoundException(ClientIndexOps.MARKER_INDEX));
        ops.restore("idx", new LoadProfile.Original("30s", 2));
        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertEquals("30s", settings.getValue().settings().get("index.refresh_interval"));
    }

    @Test
    public void testRefreshAndForceMergeAreScopedToTheGivenIndices() {
        Mockito.when(client.admin().indices().refresh(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.admin().indices().forceMerge(Mockito.any())).thenReturn(done(null));
        ops.refresh(Arrays.asList("a", "b"));
        ops.forceMerge(Arrays.asList("a", "b"));
        ArgumentCaptor<RefreshRequest> refresh = ArgumentCaptor.forClass(RefreshRequest.class);
        Mockito.verify(client.admin().indices()).refresh(refresh.capture());
        Assert.assertArrayEquals(new String[]{"a", "b"}, refresh.getValue().indices());
        ArgumentCaptor<ForceMergeRequest> merge = ArgumentCaptor.forClass(ForceMergeRequest.class);
        Mockito.verify(client.admin().indices()).forceMerge(merge.capture());
        Assert.assertArrayEquals(new String[]{"a", "b"}, merge.getValue().indices());
        Assert.assertEquals(1, merge.getValue().maxNumSegments());
    }
}
