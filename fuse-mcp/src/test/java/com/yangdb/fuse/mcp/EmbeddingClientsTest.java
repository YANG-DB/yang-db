package com.yangdb.fuse.mcp;

import org.junit.Assert;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** Only the refusals: building a real Bedrock client would set up the AWS credentials chain, which tests never do. */
public class EmbeddingClientsTest {
    @Test
    public void testNoProviderMeansNoClient() {
        Assert.assertNull(EmbeddingClients.fromEnvironment(new HashMap<>()));
        Map<String, String> env = new HashMap<>();
        env.put(EmbeddingClients.PROVIDER, "  ");
        Assert.assertNull(EmbeddingClients.fromEnvironment(env));
    }

    @Test
    public void testUnknownProviderIsRefused() {
        assertRefused(Map.of(EmbeddingClients.PROVIDER, "openai"), "supported: bedrock");
    }

    @Test
    public void testBedrockNeedsARegion() {
        assertRefused(Map.of(EmbeddingClients.PROVIDER, "bedrock"), "AWS_REGION");
    }

    @Test
    public void testBedrockRefusesADimensionTheModelDoesNotMake() {
        assertRefused(Map.of(EmbeddingClients.PROVIDER, "bedrock", EmbeddingClients.REGION, "us-east-1",
                EmbeddingClients.DIMENSIONS, "384"), "256, 512 or 1024");
        assertRefused(Map.of(EmbeddingClients.PROVIDER, "bedrock", "AWS_REGION", "us-east-1",
                EmbeddingClients.DIMENSIONS, "many"), "not a number");
    }

    @Test
    public void testBedrockRefusesAModelOtherThanTitanTextEmbeddings() {
        assertRefused(Map.of(EmbeddingClients.PROVIDER, "bedrock", EmbeddingClients.REGION, "us-east-1",
                EmbeddingClients.MODEL, "cohere.embed-english-v3"), "needs its own EmbeddingClient");
    }

    private static void assertRefused(Map<String, String> env, String message) {
        try {
            EmbeddingClients.fromEnvironment(env);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(message));
        }
    }
}
