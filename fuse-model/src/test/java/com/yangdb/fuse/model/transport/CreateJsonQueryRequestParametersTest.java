package com.yangdb.fuse.model.transport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.query.QueryInfo;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** ROADMAP F16: a Cypher request carries named parameters ($v) to the translator. */
public class CreateJsonQueryRequestParametersTest {
    @Test
    public void testParametersAreReadFromTheRequestBody() throws Exception {
        CreateJsonQueryRequest r = new ObjectMapper().readValue("{\"id\":\"q\",\"query\":\"MATCH (d:Doc) WHERE knn(d.e, $v, 2) RETURN d\","
                + "\"ontology\":\"Docs\",\"parameters\":{\"v\":[0.5,-1,2]}}", CreateJsonQueryRequest.class);
        Assert.assertEquals(Arrays.asList(0.5, -1, 2), r.getParameters().get("v"));
        Assert.assertTrue(new ObjectMapper().writeValueAsString(r).contains("\"parameters\":{\"v\":[0.5,-1,2]}"));
    }

    @Test
    public void testWithoutParametersTheQueryInfoHasNone() throws Exception {
        CreateJsonQueryRequest r = new ObjectMapper().readValue("{\"id\":\"q\",\"query\":\"x\"}", CreateJsonQueryRequest.class);
        QueryInfo<String> info = new QueryInfo<>(r.getQuery(), "q", "cypher", "o").parameters(r.getParameters());
        Assert.assertEquals(Collections.emptyMap(), info.getParameters());
        Assert.assertEquals(Collections.singletonMap("v", 1), new QueryInfo<>("x", "q", "cypher", "o")
                .parameters(Collections.singletonMap("v", 1)).getParameters());
    }
}
