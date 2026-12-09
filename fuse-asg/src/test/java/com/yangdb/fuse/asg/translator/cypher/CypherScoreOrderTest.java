package com.yangdb.fuse.asg.translator.cypher;

/*-
 * #%L
 * fuse-asg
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

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Collections;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/** F34.4: {@code ORDER BY search.score(n) DESC [LIMIT k]} is accepted in its one form, every neighbour is refused. */
public class CypherScoreOrderTest {
    private static final String MATCH = "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') ";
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

    private void refused(String cypher, String... mentions) {
        try {
            translate(cypher);
            fail("expected a refusal for " + cypher);
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            String description = e.getError().getErrorDescription();
            for (String m : mentions) {
                assertTrue(description, description.contains(m));
            }
        }
    }

    @Test
    public void acceptedFormWithAndWithoutLimit() {
        assertEquals(Long.valueOf(5), translate(MATCH + "RETURN g ORDER BY search.score(g) DESC LIMIT 5").getScoreOrder());
        assertEquals(Long.valueOf(AsgQuery.SCORE_ORDER_NO_LIMIT), translate(MATCH + "RETURN g ORDER BY search.score(g) DESC").getScoreOrder());
        assertNull(translate(MATCH + "RETURN g").getScoreOrder());
    }

    @Test
    public void scoreOrderWithWholeVariableKeepsTheSpecAndTheOrder() {
        AsgQuery q = translate(MATCH + "RETURN g ORDER BY search.score(g) DESC LIMIT 2");
        assertEquals(Long.valueOf(2), q.getScoreOrder());
        assertEquals(Collections.emptyList(), q.getReturnSpec().get("g")); // 7.11b: g returned whole
    }

    @Test
    public void acceptedWithOtherFiltersAndProperties() {
        AsgQuery q = translate("MATCH (g:Guild) WHERE search.match_phrase(g.description, 'tenetur velit') AND g.name STARTS WITH 'B' "
                + "RETURN g.name ORDER BY search.score(g) DESC LIMIT 3");
        assertEquals(Long.valueOf(3), q.getScoreOrder());
        assertEquals(Collections.singletonList("name"), q.getReturnSpec().get("g"));
    }

    @Test
    public void ascIsRefused() {
        refused(MATCH + "RETURN g ORDER BY search.score(g) ASC", "ASC", "DESC");
    }

    @Test
    public void noSearchPredicateIsRefused() {
        refused("MATCH (g:Guild) WHERE g.name STARTS WITH 'B' RETURN g ORDER BY search.score(g) DESC", "search predicate");
        refused("MATCH (g:Guild) WHERE NOT search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC", "search predicate");
        refused("MATCH (g:Guild) RETURN g ORDER BY search.score(g) DESC", "search predicate");
    }

    @Test
    public void moreThanOneNodeIsRefused() {
        refused("MATCH (g:Guild)<-[:MemberOf]-(p:Person) WHERE search.match(g.description, 'tenetur') "
                + "RETURN g ORDER BY search.score(g) DESC LIMIT 3", "single node");
    }

    @Test
    public void otherOrderingsAreRefused() {
        refused(MATCH + "RETURN g ORDER BY g.name", "ORDER BY");
        refused(MATCH + "RETURN g ORDER BY g.name DESC", "ORDER BY");
        refused(MATCH + "RETURN g ORDER BY search.score(g) DESC, g.name", "ORDER BY");
        refused(MATCH + "RETURN g ORDER BY search.score(p) DESC", "Variable `p` not defined"); // Q44 scope check
    }

    @Test
    public void skipAndPlainLimitAreRefused() {
        refused(MATCH + "RETURN g ORDER BY search.score(g) DESC SKIP 2 LIMIT 3", "SKIP");
        refused(MATCH + "RETURN g SKIP 2", "SKIP");
        refused(MATCH + "RETURN g LIMIT 3", "LIMIT");
    }

    @Test
    public void badLimitsAreRefused() {
        refused(MATCH + "RETURN g ORDER BY search.score(g) DESC LIMIT 0", "between 1 and");
        refused(MATCH + "RETURN g ORDER BY search.score(g) DESC LIMIT 100000", "between 1 and");
        refused(MATCH + "RETURN g ORDER BY search.score(g) DESC LIMIT $k", "integer");
    }

    @Test
    public void returningTheScoreIsRefused() {
        refused(MATCH + "RETURN search.score(g) ORDER BY search.score(g) DESC", "RETURN search.score", "not supported");
    }
}
