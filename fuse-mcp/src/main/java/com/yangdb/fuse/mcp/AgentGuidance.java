package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Guidance for an agent that writes Cypher for this service (no model is called here: it is fixed text). Two parts:
 * the supported-subset cheat sheet served as an MCP resource, and {@link #hint} that is appended to a refusal.
 * <p>
 * Every claim below is one the engine's own refusal tests show: {@code CypherReturnTranslatorTest} (RETURN items, ORDER
 * BY / SKIP / LIMIT, later clauses), {@code CypherShortestPathTranslatorTest}, {@code CypherCyclicPatternTranslatorTest},
 * {@code CypherRelationshipTypeUnionTranslatorTest} and {@code CypherScoreOrderTest}. When the engine accepts more
 * (the roadmap items F2.2, F39 to F44), update this class and {@code docs/info/mcp.md} together.
 */
public final class AgentGuidance {
    public static final String CHEAT_SHEET_URI = "yangdb://guide/cypher";

    /** Worked examples on the Dragons sample ontology; every one is read-only (a test runs them through CypherGuard). */
    static final List<String> EXAMPLES = Collections.unmodifiableList(Arrays.asList(
            "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p.name, d.name",
            "MATCH (g:Guild)<-[m:MemberOf]-(p:Person)-[o:Own]->(d:Dragon) RETURN g.name, p.name, d.name",
            "MATCH (d:Dragon) WHERE d.color = 'RED' AND NOT d.name CONTAINS 'rax' RETURN d.name",
            "MATCH (d1:Dragon)-[f:Fire]->(d2:Dragon) WHERE f.temperature > 600 RETURN d1.name, d2.name, f.temperature",
            "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g.name",
            "MATCH (d:Dragon) WHERE d.color = 'RED' RETURN d",
            "MATCH (d1:Dragon)-[f:Fire]->(d2:Dragon) WHERE d1.color = 'RED' RETURN *",
            "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p.id, count(*) AS dragons ORDER BY dragons DESC LIMIT 10"));

    public static final String CHEAT_SHEET = "# Writing Cypher for YANG-DB\n\n"
            + "You write the Cypher; the server does not translate questions. Read the ontology first (tool get_ontology, or the "
            + "resource yangdb://ontology/{name}): use only its entity types, relationship types and properties, in the "
            + "direction it lists ((A)-[:Rel]->(B)). Queries are read-only.\n\n"
            + "## Accepted\n"
            + "- One MATCH clause with one or more patterns (several patterns separated by commas, sharing variables), then RETURN.\n"
            + "- Directed, undirected and multi-hop chains; one label per node; one type per relationship; tree-shaped patterns.\n"
            + "- Property maps ({color: 'RED'}) and WHERE with AND, OR, NOT (on a single condition), = <> < <= > >=, IN, "
            + "STARTS WITH, ENDS WITH, CONTAINS.\n"
            + "- Text search in WHERE: search.match, search.match_phrase, search.query_string, search.fuzzy.\n"
            + "- RETURN *, whole variables (RETURN d) and properties of pattern variables (RETURN d.name).\n"
            + "- shortestPath((a:L)-[:T*..n]-(b:L)) with both ends filtered by a property; n is at most the server's limit (default 4).\n"
            + "- Variable-length paths (-[:T*1..3]->, all paths, one row per path, a relationship used once per path): one relationship "
            + "type, an upper bound (at most the server's limit, default 5; * and *2.. are refused), and a label and a filter on a "
            + "node of the pattern. The bound is refused above maxHops, and a deep or wide pattern can be stopped by the server's maxPaths, maxFrontier, maxNodes or timeout budget.\n"
            + "- Counting, adding up and grouping: RETURN with count(*), count(x), count(x.p), count(DISTINCT x.p), sum(x.p), avg(x.p), "
            + "min(x.p) or max(x.p); x.p is a number, or also a date in min and max. Every other item is a "
            + "property (p.id) and is a grouping key. AS, ORDER BY, SKIP and LIMIT work here, and only here. The answer is a "
            + "table: \"columns\" and \"rows\". If it has \"truncated\", its numbers are incomplete: tell the user, with "
            + "truncated.effect and truncated.alternatives.\n"
            + "- ORDER BY search.score(n) DESC [LIMIT k], only on a single node with a search predicate in WHERE.\n\n"
            + "## Refused (the engine answers with an explicit error, never a silently different result)\n"
            + "- A second MATCH, OPTIONAL MATCH, WITH, UNWIND, UNION, CALL: put every pattern in one MATCH, comma separated.\n"
            + "- RETURN DISTINCT, expressions and functions (collect, labels, arithmetic): return the "
            + "variables or properties and do the arithmetic yourself.\n"
            + "- Without an aggregate: aliases (AS), SKIP, LIMIT and ORDER BY (other than the score form): ask for a smaller pageSize and page through the result.\n"
            + "- With an aggregate: a whole node as a grouping key (use p.id), a variable-length path, shortestPath, and resultFormat 'projection'.\n"
            + "- Variable-length paths without an upper bound (-[:T*]->), without a label and a filter on a node, with a type union "
            + "or no type, and with the projection, subgraph or neighbourhood cursors: add the bound, or write the hops out, for "
            + "example (a)-[:R]->(b)-[:R]->(c).\n"
            + "- Relationship type union ([:A|B]) and node label union: one query per type.\n"
            + "- Path variables (MATCH p = ...) other than with shortestPath() or a variable-length relationship, cyclic patterns (end on a node already matched), parameters ($x) in a query "
            + "sent through run_cypher, writes (CREATE, MERGE, SET, DELETE, ...).\n\n"
            + "## Worked examples (Dragons ontology; replace the names with your ontology's)\n"
            + "One hop, who owns which dragon:\n    " + EXAMPLES.get(0) + "\n"
            + "Two hops, the dragons of a guild's members:\n    " + EXAMPLES.get(1) + "\n"
            + "Filter:\n    " + EXAMPLES.get(2) + "\n"
            + "Filter on a relationship property:\n    " + EXAMPLES.get(3) + "\n"
            + "Full text inside a pattern:\n    " + EXAMPLES.get(4) + "\n"
            + "Count per group, the ten people with the most dragons:\n    " + EXAMPLES.get(7) + "\n"
            + "Statistics of a numeric property (min, max, average) or its most frequent values, over rows saved once and read often: run\n    " + EXAMPLES.get(5) + "\n"
            + "with resultFormat 'projection', then aggregate_projection with the returned query id and 'field'.\n"
            + "Subgraph (the nodes and edges around a match): the subgraph cursor is not offered by these tools yet; use "
            + "resultFormat 'paths' on\n    " + EXAMPLES.get(6) + "\n"
            + "Nearest-neighbour (knn) queries need a vector this server cannot make; see docs/info/query-vectors.md.\n";

    private AgentGuidance() {
    }

    /**
     * What an agent can do instead of the refused form; empty when the message is not one we have advice for. The
     * message itself is never replaced: callers append this to it.
     */
    public static String hint(String message) {
        if (message == null) {
            return "";
        }
        String m = message.toLowerCase(Locale.ROOT);
        if (m.contains("read-only") && m.contains("refused")) {
            return "Only MATCH ... [WHERE ...] RETURN is accepted; there is no write form. Read the cheat sheet: " + CHEAT_SHEET_URI;
        }
        if (m.contains("only one match clause")) {
            return "Put the patterns in one MATCH, separated by commas: MATCH (a:A)-[:R]->(b:B), (b)-[:S]->(c:C) RETURN a.name, c.name";
        }
        if (m.contains("optional match") || m.contains("with clause") || m.contains("unwind clause")
                || m.contains("union clause") || m.contains("call clause")
                || m.contains("only match ... [where ...] return")) {
            return "Use one MATCH ... [WHERE ...] RETURN. For OPTIONAL MATCH or UNION run separate queries and combine the rows "
                    + "yourself; for UNWIND use WHERE x.p IN ['a','b'].";
        }
        if (m.contains("variable-length")) {
            return "Give one relationship type, an upper bound and a label with a filter on a node: MATCH (a:A)-[:R*1..3]->(b:B) "
                    + "WHERE a.name = '...'; write the hops out, MATCH (a:A)-[:R]->(b:B)-[:R]->(c:B) ...; or use "
                    + "shortestPath((a:A)-[:R*..4]-(b:A)) with a property filter on both ends.";
        }
        if (m.contains("relationship type union") || m.contains("label union")) {
            return "Run one query per relationship type (or label) and combine the results.";
        }
        if (m.contains("cyclic") || m.contains("already-matched")) {
            return "Drop one relationship of the cycle, or start the pattern from the node it closes on.";
        }
        if (m.contains("unsupported cypher return")) {
            if (m.contains("aggregate") || m.contains("grouping") || m.contains("needs a number") || m.contains("only count takes distinct")) {
                return "Return count(*), count(x), count(x.p), count(DISTINCT x.p), or sum, avg, min or max of a number property (min and "
                        + "max also of a date), with properties as grouping keys: MATCH (p:A)-[:R]->(b:B) RETURN p.id, count(*) AS n, "
                        + "avg(b.size) AS size ORDER BY n DESC LIMIT 10, with resultFormat rows. For the most frequent values of a "
                        + "property, resultFormat 'projection' then aggregate_projection works too.";
            }
            if (m.contains("order by") || m.contains("skip") || m.contains("limit")) {
                return "Drop ORDER BY, SKIP and LIMIT and use run_cypher's pageSize; the only ordering is ORDER BY search.score(n) DESC "
                        + "[LIMIT k] on a single node with a search predicate.";
            }
            return "RETURN only * , whole variables (RETURN d) or properties (RETURN d.name), without DISTINCT, AS or functions; or "
                    + "count, sum, avg, min or max, with keys and aliases: RETURN d.color, count(*) AS n. For statistics of a property use resultFormat "
                    + "'projection' then aggregate_projection.";
        }
        if (m.contains("unsupported cypher condition")) {
            return "WHERE accepts property comparisons (= <> < <= > >= IN STARTS WITH ENDS WITH CONTAINS) and search.* / knn functions "
                    + "joined by AND, OR, and NOT on one condition; the left side must be a property of a pattern variable.";
        }
        if (m.contains("unsupported cypher")) {
            return "See the supported subset and examples: " + CHEAT_SHEET_URI;
        }
        return "";
    }

    /** the original message, then the hint (if any) on its own line */
    public static String withHint(String message) {
        String hint = hint(message);
        return hint.isEmpty() ? message : message + "\nHint: " + hint;
    }
}
