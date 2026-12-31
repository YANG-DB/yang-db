package com.yangdb.fuse.model.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** ROADMAP F51.1: what every engine refuses in an index provider, and the Filter query allow-list (R7, R10) */
public class IndexProviderRulesTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static IndexProvider provider(String entities) throws Exception {
        return MAPPER.readValue("{\"ontology\":\"Flights\",\"entities\":[" + entities + "],\"relations\":[]}", IndexProvider.class);
    }

    static final String FLIGHT = "{\"type\":\"Flight\",\"mapping\":\"Event\",\"partition\":\"static\","
            + "\"props\":{\"values\":[\"flights\"]},\"idField\":\"FlightNum\"}";

    static String filter(String query) {
        return "{\"type\":\"CancelledFlight\",\"mapping\":\"Filter\",\"of\":\"Flight\",\"query\":" + query + "}";
    }

    static String refusal(IndexProvider provider, String engine) {
        try {
            IndexProviderRules.validate(provider, engine);
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
            return e.getError().getErrorDescription();
        }
        Assert.fail("expected a refusal");
        return null;
    }

    @Test
    public void testAFilterEntityIsAcceptedAndStampedWithTheEngineVersionItNeeds() throws Exception {
        IndexProvider provider = provider(FLIGHT + "," + filter("{\"term\":{\"Cancelled\":true}}"));
        IndexProviderRules.validate(provider, "0.19.0-SNAPSHOT");
        Assert.assertEquals(IndexProviderRules.FILTER_SINCE, provider.getAdditionalProperties().get(IndexProviderRules.MIN_ENGINE_VERSION));
    }

    @Test
    public void testAProviderWithoutFilterEntitiesIsNotStamped() throws Exception {
        IndexProvider provider = provider(FLIGHT);
        IndexProviderRules.validate(provider, "0.19.0");
        Assert.assertFalse(provider.getAdditionalProperties().containsKey(IndexProviderRules.MIN_ENGINE_VERSION));
    }

    @Test
    public void testAnOlderEngineRefusesAProviderThatNeedsANewerOne() throws Exception {
        IndexProvider provider = provider(FLIGHT);
        provider.setAdditionalProperty(IndexProviderRules.MIN_ENGINE_VERSION, "0.20.0");
        Assert.assertTrue(refusal(provider, "0.19.0").contains("needs engine 0.20.0"));
        // an IDE build doesn't know its version: not checked
        IndexProviderRules.validate(provider(FLIGHT), "unknown");
    }

    @Test
    public void testADeclaredMinimumBelowWhatTheFilterNeedsIsRefused() throws Exception {
        IndexProvider provider = provider(FLIGHT + "," + filter("{\"term\":{\"Cancelled\":true}}"));
        provider.setAdditionalProperty(IndexProviderRules.MIN_ENGINE_VERSION, "0.12.0");
        Assert.assertTrue(refusal(provider, "0.19.0").contains("older than the 0.19.0"));
    }

    @Test
    public void testAnUnknownMappingKindIsRefusedNotIgnored() throws Exception {
        String message = refusal(provider("{\"type\":\"Flight\",\"mapping\":\"Fliter\",\"partition\":\"static\","
                + "\"props\":{\"values\":[\"flights\"]}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("unknown \"mapping\": \"Fliter\""));
    }

    @Test
    public void testTheKnownLoaderKindsAreAccepted() throws Exception {
        for (String kind : Arrays.asList("Index", "child", "embedded", "nested", "Event", "Derived")) {
            IndexProviderRules.validate(provider("{\"type\":\"T\",\"mapping\":\"" + kind + "\",\"partition\":\"static\","
                    + "\"props\":{\"values\":[\"t\"]},\"idField\":\"id\"}"), "0.19.0");
        }
    }

    @Test
    public void testAStrayQueryOutsideAFilterEntityIsRefused() throws Exception {
        String message = refusal(provider("{\"type\":\"Flight\",\"mapping\":\"Event\",\"partition\":\"static\","
                + "\"props\":{\"values\":[\"flights\"]},\"idField\":\"FlightNum\",\"query\":{\"term\":{\"a\":1}}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("\"query\" is only allowed on a \"mapping\": \"Filter\" entity"));
    }

    @Test
    public void testIdTemplateOutsideAMaterializedBlockIsRefused() throws Exception {
        Assert.assertTrue(refusal(provider("{\"type\":\"S\",\"mapping\":\"Event\",\"partition\":\"static\","
                + "\"props\":{\"values\":[\"s\"]},\"idField\":\"id\",\"idTemplate\":\"session:{user}\"}"), "0.19.0")
                .contains("\"idTemplate\" is only allowed inside a \"materialized\" block"));
    }

    @Test
    public void testAFilterOfADerivedEntityIsRefused() throws Exception {
        String message = refusal(provider("{\"type\":\"Airport\",\"mapping\":\"Derived\"},"
                + "{\"type\":\"Hub\",\"mapping\":\"Filter\",\"of\":\"Airport\",\"query\":{\"term\":{\"a\":1}}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("is a Derived entity"));
    }

    @Test
    public void testAFilterOfAFilterEntityIsRefused() throws Exception {
        String message = refusal(provider(FLIGHT + "," + filter("{\"term\":{\"Cancelled\":true}}")
                + ",{\"type\":\"X\",\"mapping\":\"Filter\",\"of\":\"CancelledFlight\",\"query\":{\"term\":{\"a\":1}}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("is a Filter entity"));
    }

    @Test
    public void testAFilterEntityWithItsOwnPropsIsRefused() throws Exception {
        String message = refusal(provider(FLIGHT + ",{\"type\":\"CancelledFlight\",\"mapping\":\"Filter\",\"of\":\"Flight\","
                + "\"props\":{\"values\":[\"other\"]},\"query\":{\"term\":{\"Cancelled\":true}}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("has no \"props\""));
        message = refusal(provider(FLIGHT + ",{\"type\":\"CancelledFlight\",\"mapping\":\"Filter\",\"of\":\"Flight\","
                + "\"idField\":\"x\",\"query\":{\"term\":{\"Cancelled\":true}}}"), "0.19.0");
        Assert.assertTrue(message, message.contains("has no \"idField\""));
    }

    @Test
    public void testAFilterEntityNeedsItsBaseAndItsQuery() throws Exception {
        Assert.assertTrue(refusal(provider("{\"type\":\"CancelledFlight\",\"mapping\":\"Filter\",\"query\":{\"term\":{\"a\":1}}}"), "0.19.0")
                .contains("needs \"of\""));
        Assert.assertTrue(refusal(provider(filter("{\"term\":{\"a\":1}}")), "0.19.0").contains("is not an entity of this index provider"));
        Assert.assertTrue(refusal(provider(FLIGHT + ",{\"type\":\"CancelledFlight\",\"mapping\":\"Filter\",\"of\":\"Flight\"}"), "0.19.0")
                .contains("needs \"query\""));
    }

    @Test
    public void testRelationshipsDefinedByAQueryAreRefusedForNow() throws Exception {
        IndexProvider provider = MAPPER.readValue("{\"ontology\":\"P\",\"entities\":[],\"relations\":[{\"type\":\"LargeTransfer\","
                + "\"mapping\":\"Filter\",\"partition\":\"static\",\"props\":{\"values\":[\"t\"]}}]}", IndexProvider.class);
        Assert.assertTrue(refusal(provider, "0.19.0").contains("not supported yet"));
        provider = MAPPER.readValue("{\"ontology\":\"P\",\"entities\":[],\"relations\":[{\"type\":\"Transfer\","
                + "\"partition\":\"static\",\"props\":{\"values\":[\"t\"]},\"query\":{\"term\":{\"a\":1}}}]}", IndexProvider.class);
        Assert.assertTrue(refusal(provider, "0.19.0").contains("\"query\" is not supported on a relationship"));
    }

    // ---------------------------------------------------------------- the allow-list

    static Object query(String json) throws Exception {
        return MAPPER.readValue(json, Object.class);
    }

    @Test
    public void testTheAllowedClausesAndTheFieldsTheyName() throws Exception {
        Assert.assertEquals(Arrays.asList("Cancelled", "AvgTicketPrice", "Carrier", "FlightDelayType", "DestWeather", "OriginCityName"),
                FilterQuery.fields(query("{\"bool\":{\"filter\":[{\"term\":{\"Cancelled\":true}},"
                        + "{\"range\":{\"AvgTicketPrice\":{\"gte\":500}}}],"
                        + "\"should\":[{\"terms\":{\"Carrier\":[\"A\",\"B\"]}},{\"match\":{\"FlightDelayType\":\"Weather\"}}],"
                        + "\"must_not\":{\"match_phrase\":{\"DestWeather\":\"Heavy Fog\"}},"
                        + "\"must\":{\"exists\":{\"field\":\"OriginCityName\"}},"
                        + "\"minimum_should_match\":1}}")));
        Assert.assertEquals(Collections.singletonList("Cancelled"), FilterQuery.fields(query("{\"term\":{\"Cancelled\":{\"value\":true,\"boost\":2}}}")));
        Assert.assertEquals(Arrays.asList("Cancelled", "AvgTicketPrice"),
                FilterQuery.fields(query("{\"bool\":{\"filter\":[{\"term\":{\"Cancelled\":true}},{\"range\":{\"AvgTicketPrice\":{\"gte\":500}}}]}}")));
    }

    @Test
    public void testRefusedClauses() throws Exception {
        for (String refused : Arrays.asList(
                "{\"regexp\":{\"Carrier\":\"A.*\"}}",
                "{\"wildcard\":{\"Carrier\":\"A*\"}}",
                "{\"script\":{\"script\":\"doc['a'].value > 1\"}}",
                "{\"bool\":{\"filter\":[{\"script\":{\"script\":\"true\"}}]}}",
                "{\"function_score\":{\"query\":{\"match_all\":{}}}}",
                "{\"prefix\":{\"Carrier\":\"A\"}}")) {
            try {
                FilterQuery.fields(query(refused));
                Assert.fail("expected a refusal of " + refused);
            } catch (IllegalArgumentException e) {
                Assert.assertTrue(e.getMessage(), e.getMessage().contains("is not allowed in a filter query"));
            }
        }
    }

    @Test
    public void testATermsLookupIntoAnotherIndexIsRefused() throws Exception {
        try {
            FilterQuery.fields(query("{\"terms\":{\"Carrier\":{\"index\":\"carriers\",\"id\":\"1\",\"path\":\"ids\"}}}"));
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("terms lookup"));
        }
    }

    /** a bool without clauses matches every document: the Filter entity would be its whole base */
    @Test
    public void testABoolWithoutClausesIsRefused() throws Exception {
        for (String everything : Arrays.asList("{\"bool\":{\"boost\":1}}", "{\"bool\":{\"filter\":[]}}",
                "{\"bool\":{\"must\":[{\"bool\":{\"should\":[]}}]}}")) {
            try {
                FilterQuery.fields(query(everything));
                Assert.fail("expected a refusal of " + everything);
            } catch (IllegalArgumentException expected) {
                Assert.assertTrue(expected.getMessage(), expected.getMessage().contains("has no clause"));
            }
        }
        Assert.assertEquals(Arrays.asList("a"), FilterQuery.fields(query("{\"bool\":{\"must_not\":[{\"exists\":{\"field\":\"a\"}}]}}")));
    }

    @Test
    public void testMalformedFragmentsAreRefused() throws Exception {
        for (String malformed : Arrays.asList("[]", "{}", "{\"term\":{\"a\":1},\"range\":{\"b\":{}}}",
                "{\"term\":{\"a\":1,\"b\":2}}", "{\"exists\":{}}", "{\"bool\":{\"filters\":[]}}")) {
            try {
                FilterQuery.fields(query(malformed));
                Assert.fail("expected a refusal of " + malformed);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
    }

    @Test
    public void testVersionsCompareByTheirNumbers() {
        Assert.assertEquals(0, IndexProviderRules.compare("0.19.0-SNAPSHOT", "0.19.0"));
        Assert.assertTrue(IndexProviderRules.compare("0.18.2", "0.19.0") < 0);
        Assert.assertTrue(IndexProviderRules.compare("0.20.0", "0.19.9") > 0);
        Assert.assertTrue(IndexProviderRules.compare("1.0", "0.19.0") > 0);
    }
}
