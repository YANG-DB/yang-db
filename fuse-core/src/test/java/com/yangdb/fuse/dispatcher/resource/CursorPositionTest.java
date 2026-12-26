package com.yangdb.fuse.dispatcher.resource;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */
import com.yangdb.fuse.model.logical.Edge;

import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.results.SubgraphQueryResult;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class CursorPositionTest {
    private final CursorPosition start = CursorPosition.start("pit", 7L);

    private static CsvQueryResult lines(String... lines) {
        return new CsvQueryResult(lines);
    }

    @Test
    public void testPagesAreKeptAsRunsOfOneSize() {
        CursorPosition position = start.after(100, lines("a")).after(100, lines("b")).after(5, lines()).after(100, lines("c"));
        assertEquals("100x2,5x1,100x1", position.getPages());
        assertEquals(Arrays.asList(100, 100, 5, 100), position.pageSizes());
        assertEquals("pit", position.getPointInTime());
        assertEquals(7L, position.getQueryCreated());
    }

    @Test
    public void testStartHasNoPages() {
        assertEquals("", start.getPages());
        assertEquals(Collections.emptyList(), start.pageSizes());
    }

    @Test
    public void testAnotherSizeWithTheSameFirstDigitsIsAnotherRun() {
        assertEquals("10x1,100x1,10x1", start.after(10, lines()).after(100, lines()).after(10, lines()).getPages());
    }

    @Test
    public void testDigestTellsRowsTheirOrderAndTheirPagesApart() {
        long digest = start.after(2, lines("a", "b")).getDigest();
        assertEquals(digest, start.after(2, lines("a", "b")).getDigest());
        assertNotEquals(digest, start.after(2, lines("b", "a")).getDigest());
        assertNotEquals(digest, start.after(2, lines("ab", "")).getDigest());
        assertNotEquals(digest, start.after(1, lines("a")).after(1, lines("b")).getDigest());
    }

    @Test
    public void testDigestIsOverTheNodesAndEdgesOfASubgraph() {
        long none = start.after(5, new SubgraphQueryResult()).getDigest();
        SubgraphQueryResult onePerson = new SubgraphQueryResult();
        onePerson.setNodes(Collections.singletonList(new SubgraphQueryResult.Node("p1", "Person", 0)));
        long one = start.after(5, onePerson).getDigest();
        assertNotEquals(one, none);
    }

    @Test
    public void testNumbersGoOnAfterASavedCursorWhateverItsIdLooksLike() {
        QueryResource query = new QueryResource(null, null, null, null, null);
        query.continueCursorIdsAfter("3-0a1b2c3d");
        query.continueCursorIdsAfter("2");
        assertEquals("3-0a1b2c3d", query.getCurrentCursorId());
        assertEquals("4", query.getNextCursorId());
        String shared = query.getNextSharedCursorId();
        assertTrue(shared, shared.matches("5-[0-9a-f]{8}"));
        assertEquals(shared, query.getCurrentCursorId());
    }
}
