package com.yangdb.fuse.core.driver;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.TimeoutClientAdvisor;
import com.yangdb.fuse.executor.opensearch.logging.LoggingClient;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.ExecutionScope;
import com.yangdb.fuse.model.query.QueryMetadata;
import org.junit.After;
import org.junit.Test;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.common.unit.TimeValue;
import org.slf4j.LoggerFactory;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** Q170: a cursor that is being read keeps its Point in Time open, also when the request that opened it is long over */
public class StandardCursorDriverPointInTimeTest {
    private static final String CONTEXT = PointInTimes.cursorContext("q", "1");
    private final CountingClient cluster = new CountingClient();
    private final TimeoutClientAdvisor timedOut = new TimeoutClientAdvisor(
            new LoggingClient(cluster, LoggerFactory.getLogger(getClass()), new MetricRegistry()), new ExecutionScope(-1));

    /** a cursor of a query whose ttl is so short that every page extends its Point in Time */
    private void openCursor() {
        QueryMetadata metadata = new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile, "q", "q", false,
                System.currentTimeMillis(), 2);
        new StandardCursorDriver(timedOut, null, null, null, null, null, null, null, null, new MetricRegistry())
                .registerPointInTime(new QueryResource(null, null, null, metadata, null), "1", "pit-1", Collections.emptyMap());
    }

    @After
    public void tearDown() {
        PointInTimes.forget(CONTEXT);
    }

    @Test
    public void testPointInTimeIsExtendedByTheClientOfARequestThatTimedOut() {
        assertThrows(RuntimeException.class, timedOut::prepareSearch);
        openCursor();
        PointInTimes.extend(CONTEXT);
        assertEquals(1, cluster.requests.size());
        SearchRequest request = (SearchRequest) cluster.requests.get(0);
        assertEquals(0, request.source().size());
        assertEquals("pit-1", request.source().pointInTimeBuilder().getId());
        assertEquals(TimeValue.timeValueMillis(2), request.source().pointInTimeBuilder().getKeepAlive());
    }

    @Test
    public void testFailedExtensionIsTriedAgainAndFailsNothing() {
        cluster.fail = true;
        openCursor();
        PointInTimes.extend(CONTEXT);
        PointInTimes.extend(CONTEXT);
        assertEquals(2, cluster.requests.size());
    }
}
