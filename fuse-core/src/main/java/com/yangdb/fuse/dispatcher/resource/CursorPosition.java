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
import com.yangdb.fuse.model.logical.Vertex;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.SubgraphQueryResult;

import java.util.ArrayList;
import java.util.List;

/**
 * F35.3b: how far a cursor on a Point in Time has read, all another engine task needs to go on from there: it runs the
 * saved plan again on the same Point in Time, asks for the pages returned so far and drops them. The pages are asked
 * for one by one, at the sizes they had, so a count kept per page (a traversal budget, Q68) comes out as it did.
 * {@link #getDigest()} is over the rows of those pages: a second reading that returns other rows is noticed, not
 * continued. For a projection the pages are those its drain read, whatever pages the client asked for.
 */
public final class CursorPosition {
    private final String pointInTime;
    private final long queryCreated;
    private final String pages;
    private final long digest;
    private final Long firstRow;

    public CursorPosition(String pointInTime, long queryCreated, String pages, long digest, Long firstRow) {
        this.pointInTime = pointInTime;
        this.queryCreated = queryCreated;
        this.pages = pages;
        this.digest = digest;
        this.firstRow = firstRow;
    }

    /** a cursor that returned no page yet */
    public static CursorPosition start(String pointInTime, long queryCreated) {
        return new CursorPosition(pointInTime, queryCreated, "", 0, null);
    }

    /** the position after one more page, asked for with {@code size} */
    public CursorPosition after(int size, QueryResultBase rows) {
        final int last = pages.lastIndexOf(',') + 1;
        final String[] run = pages.substring(last).split("x");
        final String next = run[0].equals(String.valueOf(size))
                ? pages.substring(0, last) + size + "x" + (Integer.parseInt(run[1]) + 1)
                : pages + (pages.isEmpty() ? "" : ",") + size + "x1";
        return new CursorPosition(pointInTime, queryCreated, next, digest(digest, rows), firstRow);
    }

    public CursorPosition withFirstRow(long firstRow) {
        return new CursorPosition(pointInTime, queryCreated, pages, digest, firstRow);
    }

    /** the size asked for of each page returned so far, in order */
    public List<Integer> pageSizes() {
        final List<Integer> sizes = new ArrayList<>();
        if (pages.isEmpty()) return sizes;
        for (String run : pages.split(",")) {
            final String[] sizeAndCount = run.split("x");
            for (int i = 0; i < Integer.parseInt(sizeAndCount[1]); i++) sizes.add(Integer.valueOf(sizeAndCount[0]));
        }
        return sizes;
    }

    /** the Point in Time the cursor reads */
    public String getPointInTime() {
        return pointInTime;
    }

    /** when the cursor's query was posted: a query posted again under the same id is another query */
    public long getQueryCreated() {
        return queryCreated;
    }

    /** the pages returned so far, as runs of one size: {@code 1000x12,500x1} is twelve pages of 1000, then one of 500 */
    public String getPages() {
        return pages;
    }

    public long getDigest() {
        return digest;
    }

    /** the rowId of the first row a projection saves; null before its first page, and for any other cursor */
    public Long getFirstRow() {
        return firstRow;
    }

    /** {@code digest} continued with the ids of the page's rows, in the order they were returned */
    private static long digest(long digest, QueryResultBase rows) {
        long result = add(digest, String.valueOf(rows.getSize()));
        if (rows instanceof AssignmentsQueryResult) {
            for (Object row : ((AssignmentsQueryResult<?, ?>) rows).getAssignments()) {
                for (Object entity : ((Assignment<?, ?>) row).getEntities())
                    result = add(result, ((Vertex<?>) entity).id());
                for (Object relationship : ((Assignment<?, ?>) row).getRelationships())
                    result = add(result, ((Edge) relationship).id());
            }
        } else if (rows instanceof CsvQueryResult) {
            for (String line : ((CsvQueryResult) rows).getCsvLines()) result = add(result, line);
        } else if (rows instanceof SubgraphQueryResult) {
            for (SubgraphQueryResult.Node node : ((SubgraphQueryResult) rows).getNodes()) result = add(result, node.getId());
            for (SubgraphQueryResult.Edge edge : ((SubgraphQueryResult) rows).getEdges()) result = add(result, edge.getId());
        }
        return result;
    }

    /** FNV-1a, 64 bits, over the text's characters and an end mark */
    private static long add(long digest, String text) {
        long result = digest ^ 0xcbf29ce484222325L;
        for (int i = 0; i <= text.length(); i++) {
            result ^= i < text.length() ? text.charAt(i) : 0xffff;
            result *= 0x100000001b3L;
        }
        return result;
    }
}
