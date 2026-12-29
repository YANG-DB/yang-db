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
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.unTyped;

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

    /** the value of a column: the id, the type (it was empty before F18), a property, and nothing for a missing one */
    @Test
    public void testTheValueOfAColumnIsTheIdTheTypeOrAProperty() {
        Map<String, Property> props = new HashMap<>();
        props.put("name", new Property("name", "Ann"));
        Relationship own = new Relationship();
        own.setrID("o1");
        own.setrType("Own");
        own.setrTag("o");
        Assignment<Entity, Relationship> row = Assignment.Builder.instance()
                .withEntity(new Entity(Collections.singleton("p"), "7", "Person", props)).withRelationship(own).build();
        Object[][] expected = {{"p", false, null, "7"}, {"p", false, "id", "7"}, {"p", false, "type", "Person"}, {"p", false, "name", "Ann"},
                {"p", false, "age", null}, {"x", false, "name", null}, {"o", true, "id", "o1"}, {"o", true, "type", "Own"}, {"x", true, "id", null}};
        for (Object[] column : expected) {
            Assert.assertEquals(Arrays.toString(column), column[3], CsvTraversalCursor.value(row,
                    new CsvTraversalCursor.SpecColumn("h", (String) column[0], (Boolean) column[1], (String) column[2])));
        }
    }

    /** F47: the header of a whole node of several types doesn't depend on the type of the first row */
    @Test
    public void testANodeOfSeveralTypesHasAColumnForEveryPropertyOfThem() {
        Ontology ontology = Ontology.OntologyBuilder.anOntology().withOnt("o").withEntityTypes(Arrays.asList(
                new EntityType("Dragon", "Dragon", Arrays.asList("id", "type", "name", "color")),
                new EntityType("Horse", "Horse", Arrays.asList("id", "type", "name", "maxSpeed")))).build();
        AsgQuery query = AsgQuery.Builder.start("q", "o").next(unTyped(1, "a", Arrays.asList("Dragon", "Horse"))).build();
        query.setReturnSpec(Collections.singletonMap("a", Collections.emptyList()));
        QueryResource resource = Mockito.mock(QueryResource.class);
        Mockito.when(resource.getAsgQuery()).thenReturn(query);
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        Mockito.when(context.getQueryResource()).thenReturn(resource);
        Mockito.when(context.getOntology()).thenReturn(ontology);
        CsvTraversalCursor cursor = Mockito.mock(CsvTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(context).when(cursor).getContext();

        List<String> headers = new ArrayList<>();
        cursor.specColumns(new AssignmentsQueryResult<>()).forEach(column -> headers.add(column.header));
        Assert.assertEquals(Arrays.asList("a.id", "a.color", "a.maxSpeed", "a.name"), headers);
    }
}
