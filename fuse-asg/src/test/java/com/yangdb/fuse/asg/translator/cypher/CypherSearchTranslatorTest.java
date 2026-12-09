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

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.quant.QuantBase;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * F34.2: the full-text search predicates {@code search.match}, {@code search.match_phrase},
 * {@code search.query_string} and {@code search.fuzzy} become filters with the V1 operator of the same name, alone,
 * under {@code NOT}, combined with {@code AND} / {@code OR}, on nodes and relationships; any other shape is an error.
 */
public class CypherSearchTranslatorTest {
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

    /** the property filters of the query, as "property op value" (op as V1 writes it) */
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

    private List<String> filters(String where) {
        return filters(translate("MATCH (p:Person) WHERE " + where + " RETURN p"));
    }

    @Test
    public void eachFunctionIsItsV1Operator() {
        assertEquals(Collections.singletonList("firstName match tenetur modi"), filters("search.match(p.firstName, 'tenetur modi')"));
        assertEquals(Collections.singletonList("firstName match_phrase tenetur velit"), filters("search.match_phrase(p.firstName, 'tenetur velit')"));
        assertEquals(Collections.singletonList("firstName query_string tenetur AND NOT modi"),
                filters("search.query_string(p.firstName, 'tenetur AND NOT modi')"));
        assertEquals(Collections.singletonList("firstName fuzzyEq teneter"), filters("search.fuzzy(p.firstName, 'teneter')"));
    }

    @Test
    public void theNamespaceAndNameIgnoreCase() {
        assertEquals(Collections.singletonList("firstName match abc"), filters("SEARCH.Match(p.firstName, 'abc')"));
    }

    @Test
    public void underNotEachFunctionIsTheNegatedOperator() {
        assertEquals(Collections.singletonList("firstName notMatch abc"), filters("NOT search.match(p.firstName, 'abc')"));
        assertEquals(Collections.singletonList("firstName notMatchPhrase a b"), filters("NOT search.match_phrase(p.firstName, 'a b')"));
        assertEquals(Collections.singletonList("firstName notQueryString a*"), filters("NOT search.query_string(p.firstName, 'a*')"));
        assertEquals(Collections.singletonList("firstName fuzzyNe abc"), filters("NOT search.fuzzy(p.firstName, 'abc')"));
    }

    @Test
    public void withAndBesideAComparison() {
        List<String> filters = filters("search.match(p.firstName, 'abc') AND p.height > 3");
        assertEquals(filters.toString(), 2, filters.size());
        assertTrue(filters.toString(), filters.containsAll(Arrays.asList("firstName match abc", "height gt 3")));
    }

    @Test
    public void withOrEachBranchHasItsFilter() {
        AsgQuery query = translate("MATCH (p:Person) WHERE search.match(p.firstName, 'a') OR search.match_phrase(p.lastName, 'b c') RETURN p");
        List<String> filters = filters(query);
        assertTrue(filters.toString(), filters.containsAll(Arrays.asList("firstName match a", "lastName match_phrase b c")));
        assertTrue(AsgQueryUtil.elements(query, QuantBase.class).stream().anyMatch(q -> q.geteBase().getqType() == QuantType.some));
    }

    @Test
    public void onARelationshipProperty() {
        assertEquals(Collections.singletonList("startDate match 2020"),
                filters(translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE search.match(r.startDate, '2020') RETURN p")));
    }

    @Test
    public void onTheFarEndOfAHop() {
        assertEquals(Collections.singletonList("name match_phrase red fire"),
                filters(translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE search.match_phrase(d.name, 'red fire') RETURN p")));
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
    public void anUnknownSearchFunctionFailsAndListsTheFunctions() {
        assertUnsupported("search.matches(p.firstName, 'abc')", "search.matches",
                "search.match, search.match_phrase, search.query_string, search.fuzzy");
    }

    @Test
    public void anOptionsMapFails() {
        assertUnsupported("search.fuzzy(p.firstName, 'abc', {fuzziness: 1})", "not supported yet");
    }

    @Test
    public void aWrongNumberOfArgumentsFails() {
        assertUnsupported("search.match(p.firstName)", "takes two arguments");
    }

    @Test
    public void aWholeVariableFails() {
        assertUnsupported("search.match(p, 'abc')", "must be a property of a pattern variable");
    }

    @Test
    public void aValueThatIsNotAStringFails() {
        assertUnsupported("search.match(p.firstName, 3)", "must be a string");
        assertUnsupported("search.match(p.firstName, d.name)", "must be a string");
    }

    @Test
    public void aVariableOutsideThePatternFails() {
        // Q44: refused by the scope check, before the condition is translated
        try {
            translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE search.match(q.firstName, 'abc') RETURN p");
            fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            assertEquals("Invalid Cypher query", e.getError().getErrorCode());
            assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().startsWith("Variable `q` not defined"));
        }
    }
}
