package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.opensearch.action.admin.indices.mapping.get.GetMappingsResponse;
import org.opensearch.action.admin.indices.mapping.put.PutMappingRequest;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.action.admin.indices.forcemerge.ForceMergeRequest;
import org.opensearch.action.admin.indices.settings.get.GetSettingsResponse;
import org.opensearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.cluster.metadata.MappingMetadata;
import org.opensearch.common.settings.Settings;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.transport.client.Client;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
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

    private void meta(Map<String, Object> meta) {
        Map<String, Object> source = new HashMap<>();
        Map<String, Object> mapping = new HashMap<>();
        if (meta != null)
            mapping.put("_meta", meta);
        source.put("_doc", mapping);
        Mockito.when(client.admin().indices().getMappings(Mockito.any()))
                .thenReturn(done(new GetMappingsResponse(Collections.singletonMap("idx", new MappingMetadata("_doc", source)))));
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
        meta(null);
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.admin().indices().putMapping(Mockito.any())).thenReturn(done(null));
        ops.apply("idx", new LoadProfile.Original("5s", 2));

        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertEquals("-1", settings.getValue().settings().get("index.refresh_interval"));
        Assert.assertEquals("0", settings.getValue().settings().get("index.number_of_replicas"));

        ArgumentCaptor<PutMappingRequest> mapping = ArgumentCaptor.forClass(PutMappingRequest.class);
        Mockito.verify(client.admin().indices()).putMapping(mapping.capture());
        Assert.assertTrue(mapping.getValue().source(), mapping.getValue().source().contains(ClientIndexOps.MARKER));
        Assert.assertTrue(mapping.getValue().source().contains("5s"));
    }

    @Test
    public void testApplyLeavesReplicasAloneWhenThereAreNone() {
        meta(null);
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.admin().indices().putMapping(Mockito.any())).thenReturn(done(null));
        ops.apply("idx", new LoadProfile.Original(null, 0));
        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertNull(settings.getValue().settings().get("index.number_of_replicas"));
    }

    @Test
    public void testMarkerIsReadFromTheMappingMeta() {
        Map<String, Object> marker = new HashMap<>();
        marker.put("refresh_interval", "9s");
        marker.put("replicas", 3);
        meta(Collections.singletonMap(ClientIndexOps.MARKER, marker));
        LoadProfile.Original original = ops.marker("idx").get();
        Assert.assertEquals("9s", original.refreshInterval);
        Assert.assertEquals(3, original.replicas);
    }

    @Test
    public void testASwitchedOffMarkerIsNoMarker() {
        meta(Collections.singletonMap(ClientIndexOps.MARKER, Collections.singletonMap("active", false)));
        Assert.assertEquals(Optional.empty(), ops.marker("idx"));
    }

    @Test
    public void testNoMarkerWhenTheMappingHasNone() {
        meta(null);
        Assert.assertEquals(Optional.empty(), ops.marker("idx"));
        meta(Collections.singletonMap("other", "x"));
        Assert.assertEquals(Optional.empty(), ops.marker("idx"));
    }

    @Test
    public void testRestoreWritesTheOriginalsBackAndKeepsOtherMeta() {
        Map<String, Object> meta = new HashMap<>();
        meta.put(ClientIndexOps.MARKER, Collections.singletonMap("replicas", 1));
        meta.put("owner", "someone");
        meta(meta);
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.admin().indices().putMapping(Mockito.any())).thenReturn(done(null));
        ops.restore("idx", new LoadProfile.Original(null, 1));

        ArgumentCaptor<UpdateSettingsRequest> settings = ArgumentCaptor.forClass(UpdateSettingsRequest.class);
        Mockito.verify(client.admin().indices()).updateSettings(settings.capture());
        Assert.assertNull("an unset refresh interval goes back to the default", settings.getValue().settings().get("index.refresh_interval"));
        Assert.assertTrue(settings.getValue().settings().keySet().contains("index.refresh_interval"));
        Assert.assertEquals("1", settings.getValue().settings().get("index.number_of_replicas"));

        ArgumentCaptor<PutMappingRequest> mapping = ArgumentCaptor.forClass(PutMappingRequest.class);
        Mockito.verify(client.admin().indices()).putMapping(mapping.capture());
        Assert.assertTrue("the marker is switched off, not removed", mapping.getValue().source().contains("\"active\":false"));
        Assert.assertTrue(mapping.getValue().source().contains("someone"));
    }

    @Test
    public void testRestoreWritesAnExplicitRefreshIntervalBack() {
        meta(null);
        Mockito.when(client.admin().indices().updateSettings(Mockito.any())).thenReturn(done(null));
        Mockito.when(client.admin().indices().putMapping(Mockito.any())).thenReturn(done(null));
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
