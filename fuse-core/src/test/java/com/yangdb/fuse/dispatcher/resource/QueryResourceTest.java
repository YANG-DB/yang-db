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

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QueryResourceTest {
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
