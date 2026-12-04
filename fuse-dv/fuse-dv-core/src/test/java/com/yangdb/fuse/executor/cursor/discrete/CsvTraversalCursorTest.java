package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public class CsvTraversalCursorTest {

    private static void set(Object target, String name, Object value) throws ReflectiveOperationException {
        Field field = CsvTraversalCursor.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** RETURN p1.name, p2.name where p1 and p2 are the same person: the row has one entity with both tags (7.13) */
    @Test
    public void testAnEntityBoundToTwoVariablesFillsBothColumns() throws ReflectiveOperationException {
        CsvTraversalCursor cursor = Mockito.mock(CsvTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        set(cursor, "separator", ',');
        set(cursor, "quotechar", '"');
        set(cursor, "specColumns", Arrays.asList(
                new CsvTraversalCursor.SpecColumn("p1.name", "p1", false, "name"),
                new CsvTraversalCursor.SpecColumn("p2.name", "p2", false, "name")));
        Map<String, Property> props = new HashMap<>();
        props.put("name", new Property("name", "Ann"));
        Entity person = new Entity(new LinkedHashSet<>(Arrays.asList("p1", "p2")), "7", "Person", props);
        Assignment<Entity, Relationship> row = Assignment.Builder.instance().withEntity(person).build();

        Method convert = CsvTraversalCursor.class.getDeclaredMethod("convertToCsvBySpec", Assignment.class);
        convert.setAccessible(true);
        Assert.assertEquals("\"Ann\",\"Ann\"", convert.invoke(cursor, row));
    }
}
