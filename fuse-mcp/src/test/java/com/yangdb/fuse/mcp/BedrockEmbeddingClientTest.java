package com.yangdb.fuse.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.time.Duration;

/**
 * The Bedrock client's request body, answer parsing and refusals, without a network or credentials: the HTTP client is
 * null and the credentials supplier fails, so nothing here can reach AWS.
 */
public class BedrockEmbeddingClientTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void testTitanV2BodyAsksForTheDimensionsNormalised() throws Exception {
        JsonNode body = mapper.readTree(BedrockEmbeddingClient.requestBody("amazon.titan-embed-text-v2:0", 512, "graph \"databases\""));
        Assert.assertEquals("graph \"databases\"", body.path("inputText").asText());
        Assert.assertEquals(512, body.path("dimensions").asInt());
        Assert.assertTrue(body.path("normalize").asBoolean());
    }

    @Test
    public void testTitanV1BodyHasOnlyTheText() throws Exception {
        JsonNode body = mapper.readTree(BedrockEmbeddingClient.requestBody("amazon.titan-embed-text-v1", 1536, "graph"));
        Assert.assertEquals(1, body.size());
        Assert.assertEquals("graph", body.path("inputText").asText());
    }

    @Test
    public void testParseEmbeddingReadsTheVector() throws Exception {
        float[] v = BedrockEmbeddingClient.parseEmbedding("{\"embedding\":[0.5,-0.25,1],\"inputTextTokenCount\":3}");
        Assert.assertArrayEquals(new float[]{0.5f, -0.25f, 1f}, v, 0f);
    }

    @Test
    public void testParseEmbeddingRefusesAnAnswerWithoutAVector() {
        for (String body : new String[]{"{}", "{\"embedding\":[]}", "{\"embedding\":[\"a\"]}", "not json"}) {
            try {
                BedrockEmbeddingClient.parseEmbedding(body);
                Assert.fail(body);
            } catch (IOException e) {
                Assert.assertTrue(e.getMessage(), e.getMessage().startsWith("Bedrock: "));
            }
        }
    }

    @Test
    public void testErrorMessageTakesBedrocksMessageOrTheCutBody() {
        Assert.assertEquals("Too many requests", BedrockEmbeddingClient.errorMessage("{\"message\":\"Too many requests\"}"));
        Assert.assertEquals(300, BedrockEmbeddingClient.errorMessage("z".repeat(400)).length());
        Assert.assertEquals("", BedrockEmbeddingClient.errorMessage(null));
    }

    @Test
    public void testValidateRefusesBadRegionModelAndDimension() {
        assertRefused(() -> BedrockEmbeddingClient.validate("us-east-1/evil", "amazon.titan-embed-text-v2:0", 1024), "Not an AWS region");
        assertRefused(() -> BedrockEmbeddingClient.validate("us-east-1", "amazon.titan-embed-text-v2:0", 384), "256, 512 or 1024");
        assertRefused(() -> BedrockEmbeddingClient.validate("us-east-1", "amazon.titan-embed-text-v1", 1024), "1536");
        assertRefused(() -> BedrockEmbeddingClient.validate("us-east-1", "cohere.embed-english-v3", 1024), "Unsupported Bedrock model");
        BedrockEmbeddingClient.validate("us-east-1", "amazon.titan-embed-text-v2:0", 1024);
    }

    @Test
    public void testModelNamesProviderModelAndDimensions() {
        Assert.assertEquals("bedrock:amazon.titan-embed-text-v2:0 (1024 dimensions)", client().model());
    }

    @Test
    public void testMissingCredentialsIsAnErrorThatDoesNotRepeatTheChainsMessage() {
        try {
            client().embed("graph");
            Assert.fail();
        } catch (IOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("no AWS credentials"));
            Assert.assertFalse(e.getMessage(), e.getMessage().contains("secret-detail"));
        }
    }

    private static BedrockEmbeddingClient client() {
        return new BedrockEmbeddingClient("us-east-1", BedrockEmbeddingClient.DEFAULT_MODEL, 1024,
                () -> {
                    throw new IllegalStateException("secret-detail");
                }, null, Duration.ofSeconds(1));
    }

    private static void assertRefused(Runnable call, String message) {
        try {
            call.run();
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(message));
        }
    }
}
