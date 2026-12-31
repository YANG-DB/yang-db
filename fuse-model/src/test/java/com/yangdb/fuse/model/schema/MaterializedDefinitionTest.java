package com.yangdb.fuse.model.schema;

/*-
 * #%L
 * fuse-model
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
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

/** the {@code materialized} block of an Event entity (F51.3): what an index provider may say, and what is refused */
public class MaterializedDefinitionTest {
    private static final String KEYS = "[{\"field\":\"Carrier\",\"name\":\"carrier\"},{\"field\":\"timestamp\",\"name\":\"start\",\"interval\":\"6h\"}]";
    private static final String SHIFT = "\"source\":\"flights\",\"key\":" + KEYS + ",\"idTemplate\":\"shift:{carrier}:{start}\"";

    private static Entity entity(String more, String block) throws Exception {
        return new ObjectMapper().readValue("{\"type\":\"Shift\",\"partition\":\"static\",\"mapping\":\"Event\",\"idField\":\"shiftId\","
                + "\"props\":{\"values\":[\"flight_shifts\"]}" + more + ",\"materialized\":{" + block + "}}", Entity.class);
    }

    private static MaterializedDefinition read(String block) throws Exception {
        return MaterializedDefinition.of(entity("", block)).get();
    }

    private static void assertRefused(String reason, Entity entity) {
        IndexProvider provider = new IndexProvider();
        provider.setOntology("Shifts");
        provider.setEntities(Collections.singletonList(entity));
        try {
            IndexProviderRules.validate(provider, "0.24.0");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
            String message = e.getError().getErrorDescription();
            Assert.assertTrue(message, message.contains("entity Shift: ") && message.contains(reason));
            return;
        }
        Assert.fail("expected a refusal: " + reason);
    }

    private static void assertRefused(String reason, String block) throws Exception {
        assertRefused(reason, entity("", block));
    }

    private static String id(MaterializedDefinition definition) {
        return definition.getIdParts().stream().map(part -> part[0] != null ? part[0] : "<" + part[1] + ">").collect(Collectors.joining("|"));
    }

    @Test
    public void testAnEntityWithoutTheBlockHasNoDefinition() {
        Assert.assertFalse(MaterializedDefinition.of(new Entity()).isPresent());
    }

    @Test
    public void testADefinitionIsRead() throws Exception {
        MaterializedDefinition shift = read(SHIFT + ",\"query\":{\"term\":{\"Cancelled\":false}},\"values\":[{\"name\":\"flights\",\"function\":\"count\"},"
                + "{\"name\":\"delay\",\"function\":\"sum\",\"field\":\"FlightDelayMin\"}]");
        Assert.assertEquals("the index queries read, unless the block names another", "flight_shifts", shift.getIndex());
        Assert.assertEquals("shift:|<carrier>|:|<start>", id(shift));
        Assert.assertEquals(":", shift.getSeparator());
        Assert.assertEquals("6h", shift.getKeys().get(1).interval);
        Assert.assertNull(shift.getKeys().get(0).interval);
        Assert.assertNull(shift.getValues().get(0).field);
        Assert.assertEquals(MaterializedDefinition.Function.sum, shift.getValues().get(1).function);
    }

    @Test
    public void testARegisteredProviderKeepsTheBlockAndNeedsNoNewerEngine() throws Exception {
        IndexProvider provider = new IndexProvider();
        provider.setEntities(Collections.singletonList(entity("", SHIFT)));
        IndexProviderRules.validate(provider, "0.19.0");
        Assert.assertFalse(provider.getAdditionalProperties().containsKey(IndexProviderRules.MIN_ENGINE_VERSION));
        Assert.assertTrue(MaterializedDefinition.of(provider.getEntity("Shift").get()).isPresent());
    }

    @Test
    public void testAnotherIndexThanTheOneReadCanBeBuilt() throws Exception {
        MaterializedDefinition shift = read("\"index\":\"flight_shifts_2\"," + SHIFT);
        Assert.assertEquals("flight_shifts_2", shift.getIndex());
        Assert.assertEquals("flight_shifts", shift.getReadAs());
    }

    @Test
    public void testOneKeyCanBeTheIdItself() throws Exception {
        MaterializedDefinition carrier = read("\"source\":\"flights\",\"key\":[{\"field\":\"Carrier\",\"name\":\"shiftId\"}]");
        Assert.assertTrue(carrier.getIdParts().isEmpty());
        Assert.assertNull(carrier.getSeparator());
        assertRefused("without an \"idTemplate\"", "\"source\":\"flights\",\"key\":" + KEYS);
        assertRefused("without an \"idTemplate\"", "\"source\":\"flights\",\"key\":[{\"field\":\"Carrier\",\"name\":\"carrier\"}]");
    }

    @Test
    public void testAnIdTemplateNamesEveryKeyOnceWithOneSeparator() throws Exception {
        String[][] bad = {
                {"shift:{carrier}", "must name every key once"},
                {"{carrier}:{start}:{carrier}", "must name every key once"},
                {"{carrier}:{other}", "must name every key once"},
                {"{carrier}{start}", "same single character"},
                {"{carrier}::{start}", "same single character"},
                {"{carrier}-{start}", "same single character"},
                {"{carrier}a{start}", "same single character"},
                {"{carrier}.{start}", "same single character"},
                {"{carrier} {start}", "same single character"},
                {"{carrier}:{start}}", "brace"},
                {"", "needs \"idTemplate\""}};
        for (String[] template : bad) {
            assertRefused(template[1], "\"source\":\"flights\",\"key\":" + KEYS + ",\"idTemplate\":\"" + template[0] + "\"");
        }
        String three = "[{\"field\":\"a\",\"name\":\"a\"},{\"field\":\"b\",\"name\":\"b\"},{\"field\":\"c\",\"name\":\"c\"}]";
        assertRefused("same single character", "\"source\":\"flights\",\"key\":" + three + ",\"idTemplate\":\"{a}:{b}|{c}\"");
        Assert.assertEquals("<c>|/|<a>|/|<b>| end", id(read("\"source\":\"flights\",\"key\":" + three + ",\"idTemplate\":\"{c}/{a}/{b} end\"")));
    }

    @Test
    public void testTheIdFieldIsNotAlsoAKeyOrAValueOfATemplate() throws Exception {
        assertRefused("a field of its own", "\"source\":\"flights\",\"key\":[{\"field\":\"Carrier\",\"name\":\"shiftId\"}],\"idTemplate\":\"s:{shiftId}\"");
    }

    @Test
    public void testOnlyAStaticEventEntityOverOneIndexHasADefinition() throws Exception {
        assertRefused("\"mapping\": \"Event\"", entity("", SHIFT).withMapping("Index"));
        assertRefused("\"mapping\": \"Event\"", entity("", SHIFT).withPartition("time"));
        assertRefused("takes no \"fields\"", entity(",\"fields\":{\"carrier\":\"c\"}", SHIFT));
        Entity two = entity("", SHIFT);
        two.getProps().setValues(Arrays.asList("a", "b"));
        assertRefused("exactly one index", two);
        Entity pattern = entity("", SHIFT);
        pattern.getProps().setValues(Collections.singletonList("shifts-*"));
        assertRefused("exactly one index", pattern);
    }

    @Test
    public void testTheSourceIsOneOtherIndex() throws Exception {
        String key = ",\"key\":" + KEYS + ",\"idTemplate\":\"{carrier}:{start}\"";
        assertRefused("needs \"source\"", key.substring(1));
        assertRefused("without wildcards", "\"source\":\"flights-*\"" + key);
        assertRefused("without wildcards", "\"source\":\"flights,more\"" + key);
        assertRefused("without wildcards", "\"source\":\"flights/_doc\"" + key);
        assertRefused("can't be the entity's own index", "\"source\":\"flight_shifts\"" + key);
        assertRefused("can't be the entity's own index", "\"index\":\"flights\",\"source\":\"flights\"" + key);
    }

    @Test
    public void testKeysAndValuesAreChecked() throws Exception {
        assertRefused("at least one \"key\"", "\"source\":\"flights\"");
        assertRefused("fixed length", "\"source\":\"flights\",\"key\":[{\"field\":\"t\",\"name\":\"t\",\"interval\":\"1M\"}],\"idTemplate\":\"{t}\"");
        assertRefused("made of letters", "\"source\":\"flights\",\"key\":[{\"field\":\"t\",\"name\":\"t'); x\"}],\"idTemplate\":\"{t}\"");
        assertRefused("made of letters", "\"source\":\"flights\",\"key\":[{\"field\":\"t\",\"name\":\"_id\"}],\"idTemplate\":\"{_id}\"");
        assertRefused("two keys or values are named \"start\"", SHIFT + ",\"values\":[{\"name\":\"start\",\"function\":\"count\"}]");
        assertRefused("unknown function \"median\"", SHIFT + ",\"values\":[{\"name\":\"m\",\"function\":\"median\",\"field\":\"x\"}]");
        assertRefused("takes no \"field\"", SHIFT + ",\"values\":[{\"name\":\"m\",\"function\":\"count\",\"field\":\"x\"}]");
        assertRefused("needs \"field\"", SHIFT + ",\"values\":[{\"name\":\"m\",\"function\":\"sum\"}]");
        assertRefused("unknown \"schedule\"", SHIFT + ",\"schedule\":\"1h\"");
    }

    @Test
    public void testTheQueryFollowsTheRulesOfAFilterEntity() throws Exception {
        assertRefused("clause \"script\"", SHIFT + ",\"query\":{\"script\":{\"source\":\"true\"}}");
    }
}
