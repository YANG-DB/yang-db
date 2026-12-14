package com.yangdb.fuse.model.transport.cursor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import org.junit.Test;

import static com.yangdb.fuse.model.JsonTreeAssert.assertJsonMatches;
import static org.junit.Assert.*;

/**
 * F25: the {@code rank} field of a subgraph cursor request: its defaults, the values it refuses (naming the field),
 * and its JSON, which is left out when unset so an unranked request reads and writes as before.
 */
public class SubgraphRankTest {
    private static String refusal(SubgraphRank rank) {
        try {
            new CreateSubgraphCursorRequest().withRank(rank).validate();
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    @Test
    public void testDefaultsAreDecayHalfNoWeightNoTopK() {
        SubgraphRank rank = new SubgraphRank();
        rank.validate();
        assertEquals(0.5, rank.effectiveDecay(), 0);
        assertNull(rank.getWeightProperty());
        assertNull(rank.getTopK());
    }

    @Test
    public void testDecayMustBeAboveZeroAndAtMostOne() {
        assertTrue(refusal(new SubgraphRank(0.0, null, null)).startsWith("rank.decay"));
        assertTrue(refusal(new SubgraphRank(-0.1, null, null)).startsWith("rank.decay"));
        assertTrue(refusal(new SubgraphRank(1.01, null, null)).startsWith("rank.decay"));
        assertTrue(refusal(new SubgraphRank(Double.NaN, null, null)).startsWith("rank.decay"));
        assertNull(refusal(new SubgraphRank(1.0, null, null)));
        assertNull(refusal(new SubgraphRank(0.001, null, null)));
    }

    @Test
    public void testTopKMustBeAtLeastOneAndWeightPropertyNotEmpty() {
        assertTrue(refusal(new SubgraphRank(null, null, 0)).startsWith("rank.topK"));
        assertTrue(refusal(new SubgraphRank(null, " ", null)).startsWith("rank.weightProperty"));
        assertNull(refusal(new SubgraphRank(null, "temperature", 1)));
    }

    @Test
    public void testRequestWithoutRankHasNothingToRefuseAndWritesNoRank() throws Exception {
        CreateSubgraphCursorRequest request = new CreateSubgraphCursorRequest(new CreatePageRequest(10));
        request.validate();
        String json = new ObjectMapper().writeValueAsString(request);
        assertFalse(json, json.contains("rank"));
    }

    @Test
    public void testRankReadsAndWritesAsDocumented() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CreateSubgraphCursorRequest request = mapper.readValue("{\"cursorType\":\"subgraph\","
                + "\"rank\":{\"decay\":0.25,\"weightProperty\":\"temperature\",\"topK\":20}}", CreateSubgraphCursorRequest.class);
        assertEquals(Double.valueOf(0.25), request.getRank().getDecay());
        assertEquals("temperature", request.getRank().getWeightProperty());
        assertEquals(Integer.valueOf(20), request.getRank().getTopK());
        assertJsonMatches("{\"decay\":0.25,\"weightProperty\":\"temperature\",\"topK\":20}",
                mapper.writeValueAsString(request.getRank()));
        assertJsonMatches("{}", mapper.writeValueAsString(new SubgraphRank()));
    }
}
