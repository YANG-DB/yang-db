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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Module;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.asg.ParallelRequests;
import com.yangdb.fuse.asg.translator.BasicJsonQueryTransformerFactory;
import com.yangdb.fuse.asg.translator.sparql.AsgSparqlModule;
import com.yangdb.fuse.dispatcher.ontology.InMemoryOntologyProvider;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.ontology.OntologyTransformerProvider;
import com.yangdb.fuse.dispatcher.query.JsonQueryTransformerFactory;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.QueryInfo;
import org.jooby.Env;
import org.jooby.Jooby;
import org.junit.Before;
import org.junit.Test;

import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;

/**
 * Cypher requests in parallel get the translation they get alone (KNOWN_ISSUES Q82). The modules are the engine's: the
 * registrars are singletons, and every request builds the translators of all languages before it translates. Each
 * translation is compared with the one made on a single thread.
 */
public class ParallelCypherTranslationTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final List<String> QUERIES = Arrays.asList(
            "MATCH (p:Person)-[o:own]->(d:Dragon) RETURN *",
            "MATCH (p:Person) RETURN p.firstName",
            "MATCH (p:Person)-[o:own]->(d:Dragon) RETURN p, d.name",
            "MATCH (p:Person) WHERE p.firstName = 'a' RETURN p",
            "MATCH (p:Person)-[o:own]->(d:Dragon) WHERE p.firstName STARTS WITH 'a' AND d.name <> 'b' RETURN p, d.name",
            "MATCH (a)-[c]-(b) WHERE (a:Dragon OR a:Person) AND c:fire RETURN a",
            "MATCH (a)-[c]-(b) WHERE (a:Dragon AND a.name = 'x') OR (b:Person AND NOT b.firstName CONTAINS 'y') RETURN a, b",
            "MATCH (p:Person) WHERE p.firstName IN ['a', 'b'] OR p.lastName ENDS WITH 'c' OR p.height > 170 RETURN p.lastName",
            "MATCH (p:Person)-[o:own]->(d:Dragon) WHERE count(o) > 2 AND d.name =~ 'x.*' RETURN p.firstName",
            "MATCH (p:Person)-[o:own]->(d:Dragon) WHERE d.name = 'x' RETURN p.firstName, count(*) AS n",
            "MATCH (p:Person) WHERE search.match(p.firstName, 'abc') RETURN p ORDER BY search.score(p) DESC LIMIT 7");

    private Ontology ontology;
    private OntologyProvider ontologies;

    @Before
    public void setUp() throws Exception {
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json")) {
            ontology = JSON.readValue(stream, Ontology.class);
        }
        ontologies = new InMemoryOntologyProvider(ontology);
    }

    @Test
    public void testParallelRequestsOfDifferentQueriesTranslateAsAlone() throws Exception {
        assertTranslatedAsAlone(QUERIES, new AsgCypherModule());
    }

    @Test
    public void testParallelRequestsOfTheSameQueryTranslateAsAlone() throws Exception {
        assertTranslatedAsAlone(Collections.singletonList(QUERIES.get(4)), new AsgCypherModule());
    }

    /** every Cypher request also builds the SPARQL translator, as the modules of a distribution are configured */
    @Test
    public void testParallelRequestsTranslateAsAloneBesideTheSparqlModule() throws Exception {
        assertTranslatedAsAlone(QUERIES, new AsgCypherModule(), new AsgSparqlModule());
    }

    private void assertTranslatedAsAlone(List<String> queries, Jooby.Module... languages) throws Exception {
        ParallelRequests.assertAnsweredAsAlone(() -> engine(languages), queries, this::translate);
    }

    /** one request: the engine makes a new factory, with a new transformer of each language, for each */
    private String translate(Injector engine, String cypher) {
        AsgQuery query = engine.getInstance(JsonQueryTransformerFactory.class).transform(TYPE_CYPHERQL)
                .transform(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, ontology.getOnt()));
        return AsgQueryDescriptor.print(query) + "\nreturn " + query.getReturnSpec() + ", fields " + new TreeMap<>(query.getProjectedFields()).keySet()
                + ", score order " + query.getScoreOrder() + ", aggregation " + JSON.valueToTree(query.getAggregation());
    }

    private Injector engine(Jooby.Module... languages) {
        Config config = ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(Arrays.stream(languages)
                        .map(language -> language.getClass().getName()).collect(Collectors.toList())));
        List<Module> modules = Arrays.stream(languages).map(language -> (Module) binder -> {
            try {
                language.configure(Env.DEFAULT.build(config), config, binder);
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
        }).collect(Collectors.toList());
        modules.add(binder -> {
            binder.bind(OntologyProvider.class).toInstance(ontologies);
            binder.bind(OntologyTransformerProvider.class).toInstance((OntologyTransformerProvider) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[]{OntologyTransformerProvider.class}, (proxy, method, args) -> null));
            binder.bind(JsonQueryTransformerFactory.class).to(BasicJsonQueryTransformerFactory.class);
        });
        return Guice.createInjector(modules);
    }
}
