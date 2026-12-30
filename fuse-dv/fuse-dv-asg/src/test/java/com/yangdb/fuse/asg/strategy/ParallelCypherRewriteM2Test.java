package com.yangdb.fuse.asg.strategy;

/*-
 * #%L
 * fuse-dv-asg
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

import com.yangdb.fuse.asg.ParallelRequests;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import org.junit.Test;

import java.util.Arrays;

/** The rewrite strategies are one instance each for all requests: queries in parallel are rewritten as alone (KNOWN_ISSUES Q82). */
public class ParallelCypherRewriteM2Test {

    @Test
    public void testParallelQueriesAreRewrittenAsAlone() throws Exception {
        M2CypherPipelineTestSupport pipeline = new M2CypherPipelineTestSupport();
        ParallelRequests.assertAnsweredAsAlone(() -> pipeline, Arrays.asList(
                "MATCH (p:Person)-[o:own]->(d:Dragon) RETURN *",
                "MATCH (p:Person) WHERE p.name = 'a' RETURN p",
                "MATCH (p:Person)-[o:own]->(d:Dragon) WHERE p.name STARTS WITH 'a' AND d.name <> 'b' RETURN p, d.name",
                "MATCH (p:Person) WHERE p.name IN ['a', 'b'] OR p.name ENDS WITH 'c' OR p.height > 170 RETURN p",
                "MATCH (a)-[c]-(b) WHERE (a:Dragon AND a.name CONTAINS 'x') OR b:Person RETURN a, b"),
                (shared, cypher) -> AsgQueryDescriptor.print(shared.rewrite(cypher)));
    }
}
