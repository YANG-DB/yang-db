package com.yangdb.fuse.executor.ontology.schema.load;

import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.transport.client.Client;

import java.util.Arrays;

public class LoadProfileRecoveryTest {

    @Test
    public void testAnUnreachableClusterDoesNotFailTheServiceStart() {
        RawSchema schema = Mockito.mock(RawSchema.class);
        Mockito.when(schema.indices()).thenThrow(new IllegalStateException("cluster not reachable"));
        new LoadProfileRecovery(Mockito.mock(Client.class), schema);
    }

    @Test
    public void testIndicesWithoutAMarkerAreLeftAlone() {
        RawSchema schema = Mockito.mock(RawSchema.class);
        Mockito.when(schema.indices()).thenReturn(Arrays.asList("a", "b"));
        Client client = Mockito.mock(Client.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(client.admin().indices().getMappings(Mockito.any())).thenThrow(new org.opensearch.index.IndexNotFoundException("a"));
        new LoadProfileRecovery(client, schema);
        Mockito.verify(client.admin().indices(), Mockito.never()).updateSettings(Mockito.any());
    }
}
