package com.yangdb.fuse.asg.translator.cypher;

/*-
 * #%L
 * fuse-asg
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

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.*;
import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * Q33: Cypher dropped every {@code NOT} and every WHERE condition no strategy handled, and so returned the rows those
 * conditions should have filtered out. {@code NOT} of a single condition now becomes the operator's negation, and a
 * condition the translator can't express fails the query with a message naming it.
 */
public class CypherNotTranslatorTest {
    private CypherTranslator translator;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
    }

    private AsgQuery translate(String cypher) {
        return translator.translate(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, "Dragons"));
    }

    /** the property filters of the query, as "property op value" */
    private List<String> filters(AsgQuery query) {
        List<String> props = new ArrayList<>();
        AsgQueryUtil.elements(query, EPropGroup.class).forEach(g -> collect(g.geteBase(), props));
        AsgQueryUtil.elements(query, RelPropGroup.class).forEach(g -> g.geteBase().getProps()
                .forEach(p -> props.add(p.getpType() + " " + p.getCon().getOp() + " " + p.getCon().getExpr())));
        return props;
    }

    private void collect(EPropGroup group, List<String> props) {
        group.getProps().forEach(p -> props.add(p.getpType() + " " + p.getCon().getOp() + " " + p.getCon().getExpr()));
        group.getGroups().forEach(g -> collect(g, props));
    }

    private void assertFilter(String where, String property, ConstraintOp op, String value) {
        List<String> filters = filters(translate("MATCH (p:Person) WHERE " + where + " RETURN p"));
        assertEquals(where, Collections.singletonList(property + " " + op + " " + value), filters);
    }

    @Test
    public void notOfEachOperatorIsItsNegation() {
        assertFilter("NOT p.firstName = 'abc'", "firstName", ne, "abc");
        assertFilter("NOT p.firstName <> 'abc'", "firstName", eq, "abc");
        assertFilter("NOT p.height > 3", "height", le, "3");
        assertFilter("NOT p.height >= 3", "height", lt, "3");
        assertFilter("NOT p.height < 3", "height", ge, "3");
        assertFilter("NOT p.height <= 3", "height", gt, "3");
        assertFilter("NOT p.firstName CONTAINS 'ab'", "firstName", notContains, "ab");
        assertFilter("NOT p.firstName STARTS WITH 'ab'", "firstName", notStartsWith, "ab");
        assertFilter("NOT p.firstName ENDS WITH 'ab'", "firstName", notEndsWith, "ab");
        assertFilter("NOT p.firstName IN ['a', 'b']", "firstName", notInSet, "[a, b]");
    }

    @Test
    public void doubleNotCancels() {
        assertFilter("NOT NOT p.firstName = 'abc'", "firstName", eq, "abc");
    }

    @Test
    public void notNextToOtherConditions() {
        List<String> filters = filters(translate("MATCH (p:Person) WHERE p.height > 3 AND NOT p.firstName = 'abc' RETURN p"));
        assertTrue(filters.toString(), filters.contains("firstName ne abc"));
        assertTrue(filters.toString(), filters.contains("height gt 3"));
        assertEquals(filters.toString(), 2, filters.size());
    }

    @Test
    public void notOfAnOrIsAnAndOfNegations() {
        List<String> filters = filters(translate("MATCH (p:Person) WHERE NOT (p.firstName = 'a' OR p.lastName = 'b') RETURN p"));
        assertTrue(filters.toString(), filters.contains("firstName ne a"));
        assertTrue(filters.toString(), filters.contains("lastName ne b"));
        assertEquals(filters.toString(), 2, filters.size());
    }

    @Test
    public void notOnARelationshipProperty() {
        List<String> filters = filters(translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE NOT r.startDate > 100 RETURN p"));
        assertEquals(Collections.singletonList("startDate le 100"), filters);
    }

    @Test
    public void notOnTheFarEndOfAHop() {
        List<String> filters = filters(translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE NOT d.name STARTS WITH 'a' RETURN p"));
        assertEquals(Collections.singletonList("name notStartsWith a"), filters);
    }

    private void assertUnsupported(String where, String... mentions) {
        try {
            translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE " + where + " RETURN p");
            fail("expected an unsupported-condition error for " + where);
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            String description = e.getError().getErrorDescription();
            assertEquals("Unsupported Cypher condition", e.getError().getErrorCode());
            for (String mention : mentions) {
                assertTrue(description, description.contains(mention));
            }
        }
    }

    @Test
    public void notOfARegularExpressionFails() {
        assertUnsupported("NOT p.firstName =~ 'a.*'", "NOT p.firstName =~", "regular-expression");
    }

    @Test
    public void notOfALabelFails() {
        assertUnsupported("NOT d:Dragon", "NOT d:Dragon", "no negated form");
    }

    @Test
    public void notOfACountFails() {
        assertUnsupported("NOT count(d) > 2", "NOT count(d) > 2");
    }

    @Test
    public void aFunctionCallFails() {
        assertUnsupported("text.match(p.firstName, 'abc')", "text.match(p.firstName");
        assertUnsupported("p.height > 3 AND nosuchfunction(p.firstName)", "nosuchfunction(p.firstName)");
    }

    @Test
    public void aVariableOutsideThePatternFails() {
        // Q44: refused by the scope check, before the condition is translated
        try {
            translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE q.firstName = 'abc' RETURN p");
            fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            assertEquals("Invalid Cypher query", e.getError().getErrorCode());
            assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().startsWith("Variable `q` not defined"));
        }
    }

    @Test
    public void aLiteralOnTheLeftFails() {
        assertUnsupported("'abc' = p.firstName", "left side must be a property");
    }
}
