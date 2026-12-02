package com.yangdb.fuse.unipop.controller.search.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.unipop.controller.search.AggregationBuilder;
import com.yangdb.fuse.unipop.controller.search.QueryBuilder;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.junit.Assert;
import org.junit.Test;
import org.unipop.process.predicate.Text;

/**
 * KNOWN_ISSUES Q27 and Q30: every text predicate becomes its OpenSearch query; the negated ones (not contains, not
 * starts with, not match, fuzzy ne ...) wrap the positive query in a must_not.
 */
public class TextQueryTranslatorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** the query the translator builds inside a filter, as JSON */
    private static JsonNode translate(P<?> predicate) throws Exception {
        QueryBuilder q = new QueryBuilder().query().bool().filter();
        TextQueryTranslator translator = new TextQueryTranslator();
        Assert.assertTrue(translator.test("name", predicate));
        translator.translate(q, new AggregationBuilder(), "name", predicate);
        return MAPPER.readTree(q.getQuery().toString());
    }

    /** the first query of the given kind anywhere in the tree */
    private static JsonNode find(JsonNode node, String kind) {
        if (node.has(kind)) {
            return node.get(kind);
        }
        for (JsonNode child : node) {
            JsonNode found = find(child, kind);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Test
    public void matchPhraseIsAPhraseQuery() throws Exception {
        JsonNode json = translate(Text.matchPhrase("tenetur velit"));
        Assert.assertNotNull(json.toString(), find(json, "match_phrase"));
        Assert.assertNull(json.toString(), find(json, "match"));
    }

    @Test
    public void fuzzyIsAFuzzyQuery() throws Exception {
        JsonNode json = translate(Text.fuzzy("teneter"));
        JsonNode fuzzy = find(json, "fuzzy");
        Assert.assertNotNull(json.toString(), fuzzy);
        Assert.assertEquals("teneter", fuzzy.get("name").get("value").asText());
    }

    @Test
    public void negationsWrapThePositiveQueryInMustNot() throws Exception {
        Object[][] cases = {
                {Text.unlike("*rax*"), "wildcard"},
                {Text.unprefix("Ted"), "prefix"},
                {Text.unmatch("tenetur"), "match"},
                {Text.unmatchPhrase("tenetur velit"), "match_phrase"},
                {Text.unfuzzy("teneter"), "fuzzy"},
                {Text.unregexp("Ted.*"), "regexp"},
        };
        for (Object[] c : cases) {
            JsonNode json = translate((P<?>) c[0]);
            JsonNode mustNot = find(json, "must_not");
            Assert.assertNotNull(json.toString(), mustNot);
            Assert.assertNotNull(c[1] + " inside must_not: " + json, find(mustNot, (String) c[1]));
        }
    }

    @Test
    public void positiveQueriesHaveNoMustNot() throws Exception {
        JsonNode json = translate(Text.like("*rax*"));
        Assert.assertNull(json.toString(), find(json, "must_not"));
        Assert.assertNotNull(json.toString(), find(json, "wildcard"));
    }
}
