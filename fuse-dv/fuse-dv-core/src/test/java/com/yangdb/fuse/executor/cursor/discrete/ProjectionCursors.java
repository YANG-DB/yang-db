package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.schema.load.LoadSettings;
import com.yangdb.fuse.executor.ontology.schema.load.ParallelBulks;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import org.mockito.Mockito;
import org.opensearch.transport.client.Client;

import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.mockito.Mockito.when;

/** projection cursors of the query "q1" without a plan or an OpenSearch, shared by their tests */
final class ProjectionCursors {
    private ProjectionCursors() {
    }

    static IndexProjectionCursor cursor(boolean async, ProjectionProgressRegistry progress, int bulksInFlight, Client client) throws Exception {
        IndexProjectionCursor cursor = Mockito.mock(IndexProjectionCursor.class, Mockito.CALLS_REAL_METHODS);
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getQueryResource().getQueryMetadata()).thenReturn(new QueryMetadata(null, "q1", "q1", false, 0L, 300_000L));
        when(context.getCursorRequest()).thenReturn(new ProjectionCursorRequest().async(async));
        when(context.getClient()).thenReturn(client);
        set(BaseCursor.class, cursor, "context", context);
        set(IndexProjectionCursor.class, cursor, "progress", progress);
        // a mock runs no constructor and no field initializer
        set(IndexProjectionCursor.class, cursor, "started", new AtomicBoolean());
        // the page driver gives it one before each page call
        cursor.takeDrain(Mockito.mock(Drain.class));
        set(IndexProjectionCursor.class, cursor, "refusals", new LinkedHashMap<>());
        set(IndexProjectionCursor.class, cursor, "bulks",
                new ParallelBulks(bulksInFlight, new LoadSettings(1, 1, 2, 1, false, false), client, cursor::saved));
        return cursor;
    }

    static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    static ProjectionProgress awaitFinished(ProjectionProgressRegistry progress) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (progress.get("q1").get().getState() == ProjectionProgress.State.running && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
        return progress.get("q1").get();
    }
}
