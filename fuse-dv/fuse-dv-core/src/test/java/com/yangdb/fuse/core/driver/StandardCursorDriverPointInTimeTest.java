package com.yangdb.fuse.core.driver;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.TimeoutClientAdvisor;
import com.yangdb.fuse.executor.opensearch.logging.LoggingClient;
import com.yangdb.fuse.model.transport.ExecutionScope;
import org.junit.Test;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.common.unit.TimeValue;
import org.slf4j.LoggerFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** Q170: a cursor that is being read keeps its Point in Time open, also when the request that opened it is long over */
public class StandardCursorDriverPointInTimeTest {
    private final CountingClient cluster = new CountingClient();
    private final TimeoutClientAdvisor timedOut = new TimeoutClientAdvisor(
            new LoggingClient(cluster, LoggerFactory.getLogger(getClass()), new MetricRegistry()), new ExecutionScope(-1));

    @Test
    public void testPointInTimeIsExtendedByTheClientOfARequestThatTimedOut() {
        assertThrows(RuntimeException.class, timedOut::prepareSearch);
        StandardCursorDriver.extendPointInTime(timedOut, "pit-1", 45_000);
        assertEquals(1, cluster.requests.size());
        SearchRequest request = (SearchRequest) cluster.requests.get(0);
        assertEquals(0, request.source().size());
        assertEquals("pit-1", request.source().pointInTimeBuilder().getId());
        assertEquals(TimeValue.timeValueSeconds(45), request.source().pointInTimeBuilder().getKeepAlive());
    }

    @Test
    public void testPageGoesOnWhenItsPointInTimeCannotBeExtended() {
        cluster.fail = true;
        StandardCursorDriver.extendPointInTime(timedOut, "pit-1", 45_000);
        assertEquals(1, cluster.requests.size());
    }
}
