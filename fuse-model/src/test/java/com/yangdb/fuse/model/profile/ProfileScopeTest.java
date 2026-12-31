package com.yangdb.fuse.model.profile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.JsonTreeAssert;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.CountEstimatesCost;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.transport.Status.NOT_FOUND;
import static com.yangdb.fuse.model.transport.Status.OK;

/** F3 (docs/revival/F3_PROFILE.md): what a call's profile counts, and how it joins the plan */
public class ProfileScopeTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @After
    public void closeLeftOver() {
        ProfileScope scope = ProfileScope.current();
        if (scope != null) {
            scope.close();
        }
    }

    private final EntityOp person = new EntityOp(new AsgEBase<>(new ETyped(1, "p", "Person", 2)));
    private final RelationOp own = new RelationOp(new AsgEBase<>(new Rel(2, "Own", Rel.Direction.R, "o", 3)));
    private final EntityOp dragon = new EntityOp(new AsgEBase<>(new ETyped(3, "d", "Dragon", 0)));

    /** (p:Person)-[o:Own]->(d:Dragon), estimates 1, 12 and 0 */
    private PlanWithCost<Plan, PlanDetailedCost> plan() {
        List<PlanWithCost<Plan, CountEstimatesCost>> steps = Arrays.asList(
                new PlanWithCost<>(new Plan(person), new CountEstimatesCost(1, 1)),
                new PlanWithCost<>(new Plan(own), new CountEstimatesCost(12, 12)),
                new PlanWithCost<>(new Plan(dragon), new CountEstimatesCost(0, 0)));
        return new PlanWithCost<>(new Plan(person, own, dragon), new PlanDetailedCost(new DoubleCost(13), steps));
    }

    @Test
    public void testNoScopeUnlessOpenedAndNoneAfterClose() {
        Assert.assertNull(ProfileScope.current());
        Assert.assertNull(ProfileScope.enterPhase(ProfileScope.Phase.EXECUTE));
        ProfileScope.exitPhase(null);
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        Assert.assertSame(scope, ProfileScope.current());
        scope.close();
        Assert.assertNull(ProfileScope.current());
    }

    @Test
    public void testRequestTimesScopeSumsEveryRequestAndKeepsNoIds() {
        ProfileScope scope = ProfileScope.openRequestTimes();
        Assert.assertSame(scope, ProfileScope.current());
        Assert.assertEquals(0, scope.requestNanos());

        scope.received(scope.sent("search"), 1, 1, 1);
        long unattributed = scope.requestNanos();
        Iterator<String> hits = scope.attribute("p", Arrays.asList("p1", "p2").iterator(), id -> id);
        while (hits.hasNext()) {
            hits.next();
        }
        scope.inStep("p", () -> {
            scope.failed(scope.sent("scroll"));
            return null;
        });

        Assert.assertTrue(unattributed > 0);
        Assert.assertEquals("a step's failed request is counted too",
                unattributed + scope.getSteps().get("p").nanos, scope.requestNanos());
        Assert.assertTrue(scope.getSteps().get("p").ids.isEmpty());
    }

    @Test
    public void testRequestsGoToThePlannerWhilePlanningElseTheStepElseUnattributed() {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.PLAN);
        scope.received(scope.sent("count"), 1, 0, 7);
        ProfileScope.exitPhase(outside);

        Assert.assertEquals("o", scope.inStep("p-->d", () -> {
            scope.received(scope.sent("search"), 2, 3, 3);
            return "o";
        }));
        scope.failed(scope.sent("clearScroll"));
        scope.attach("q1", "1", "1", plan());

        QueryProfile profile = scope.toProfile();
        Assert.assertEquals(Integer.valueOf(1), profile.getPlanner().getRequests().get("count"));
        Assert.assertEquals(Integer.valueOf(1), profile.getUnattributed().getRequests().get("clearScroll"));
        QueryProfile.Step rel = profile.getSteps().get(1);
        Assert.assertEquals(Integer.valueOf(1), rel.getRequests().get("search"));
        Assert.assertEquals(3, rel.getHits());
        Assert.assertEquals(2, rel.getOpensearchMs());
        Assert.assertEquals(3, profile.getTotals().getRequests());
        Assert.assertEquals(3, profile.getTotals().getHits());
        Assert.assertEquals(3, profile.getTotals().getOpensearchMs());
    }

    @Test
    public void testResultsArePulledAsTheStepAndCountDistinctIds() {
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        Iterator<String> lazy = new Iterator<String>() {
            private int left = 3;

            @Override
            public boolean hasNext() {
                // a lazy search sends its request when it is first read
                if (left == 3) {
                    scope.received(scope.sent("search"), 1, 3, 4);
                }
                return left > 0;
            }

            @Override
            public String next() {
                return left-- == 2 ? "a" : "a" + left;
            }
        };
        Iterator<String> results = scope.attribute("p", lazy, id -> id.substring(0, 1));
        while (results.hasNext()) {
            results.next();
        }
        scope.attach("q1", "1", "2", plan());

        QueryProfile profile = scope.toProfile();
        QueryProfile.Step p = profile.getSteps().get(0);
        Assert.assertEquals(Integer.valueOf(1), p.getRequests().get("search"));
        Assert.assertEquals(4, p.getTotalHits());
        Assert.assertEquals(1, p.getActual());
        Assert.assertEquals(Double.valueOf(1.0), p.getEstimate());
        Assert.assertEquals(Double.valueOf(1.0), p.getRatio());
        Assert.assertEquals(0, profile.getUnattributed().getRequests().size());
    }

    @Test
    public void testAStepThatSearchedNothingHasNoRatio() {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        scope.attach("q1", "1", "1", plan());
        QueryProfile profile = scope.toProfile();
        Assert.assertEquals(3, profile.getSteps().size());
        Assert.assertNull(profile.getSteps().get(1).getRatio());
        Assert.assertEquals(Double.valueOf(12.0), profile.getSteps().get(1).getEstimate());
        // an estimate of 0 has no ratio either
        Assert.assertNull(profile.getSteps().get(2).getRatio());
    }

    @Test
    public void testALabelNoPlanOpHasIsUnattributed() {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        scope.inStep("x", () -> scope.sent("search"));
        scope.attach("q1", "1", "1", plan());
        QueryProfile profile = scope.toProfile();
        Assert.assertEquals(Integer.valueOf(1), profile.getUnattributed().getRequests().get("search"));
        Assert.assertEquals(1, profile.getTotals().getRequests());
    }

    @Test
    public void testWithoutAPlanEverythingIsUnattributed() {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        scope.inStep("p", () -> scope.sent("search"));
        QueryProfile profile = scope.toProfile();
        Assert.assertTrue(profile.getSteps().isEmpty());
        Assert.assertEquals("", profile.getQueryId());
        Assert.assertEquals(1, profile.getTotals().getRequests());
    }

    @Test
    public void testARelationshipLabelEndingInItsTypeIsItsStep() {
        // the translator's label for a last relationship with no entity after it: "p-->Own"
        List<com.yangdb.fuse.model.execution.plan.AsgEBasePlanOp> ops = Arrays.asList(person, own);
        Assert.assertEquals(Optional.of("p-->Own"), QueryProfile.label(ops, 1, new java.util.LinkedHashSet<>(Arrays.asList("p", "p-->Own"))));
        Assert.assertEquals(Optional.empty(), QueryProfile.label(ops, 1, new java.util.LinkedHashSet<>(Arrays.asList("p", "pX"))));
        // with the entity after it: "p-->d"; not "p" itself
        ops = Arrays.asList(person, own, dragon);
        Assert.assertEquals(Optional.of("p-->d"), QueryProfile.label(ops, 1, new java.util.LinkedHashSet<>(Arrays.asList("p", "p-->d"))));
        // a relationship first in the plan has no label
        Assert.assertEquals(Optional.empty(), QueryProfile.label(Arrays.asList(own, dragon), 0, new java.util.LinkedHashSet<>(Arrays.asList("-->d"))));
    }

    @Test
    public void testTimeIsCountedToTheInnermostPhase() throws Exception {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        ProfileScope.Phase outer = scope.enter(ProfileScope.Phase.EXECUTE);
        ProfileScope.Phase inner = scope.enter(ProfileScope.Phase.ROWS);
        Thread.sleep(5);
        scope.exit(inner);
        scope.exit(outer);
        Assert.assertTrue(scope.phaseNanos(ProfileScope.Phase.ROWS) >= 5_000_000);
        Assert.assertTrue(scope.phaseNanos(ProfileScope.Phase.EXECUTE) < scope.phaseNanos(ProfileScope.Phase.ROWS));
    }

    @Test
    public void testTheRunProfileRendersAsTheSchemaSays() throws Exception {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        scope.inStep("p", () -> {
            scope.received(scope.sent("search"), 1, 1, 1);
            return null;
        });
        scope.produced("p", "p1");
        scope.attach("q1", "1", "1", plan());
        JsonNode json = mapper.readTree(mapper.writeValueAsString(scope.toProfile()));
        Assert.assertEquals(1, json.get("version").asInt());
        Assert.assertEquals("run", json.get("call").asText());
        for (String field : Arrays.asList("translateMs", "rewriteMs", "planMs", "executeMs", "rowsMs", "planner", "unattributed", "totals")) {
            Assert.assertTrue(field, json.has(field));
        }
        JsonTreeAssert.assertJsonMatches(
                "{\"eNum\":1,\"tag\":\"p\",\"kind\":\"ETyped\",\"label\":\"Person\"}",
                json.get("steps").get(0).get("asg").toString());
        JsonNode rel = json.get("steps").get(1);
        Assert.assertEquals("RelationOp(Asg(Rel(2)))", rel.get("planOp").asText());
        // every step field is rendered, null ones too
        Assert.assertTrue(rel.has("ratio"));
        Assert.assertTrue(rel.get("ratio").isNull());
    }

    @Test
    public void testThePageProfileHasNoPlanningFields() throws Exception {
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(scope.toProfile()));
        Assert.assertEquals("page", json.get("call").asText());
        for (String field : Arrays.asList("translateMs", "rewriteMs", "planMs", "planner")) {
            Assert.assertFalse(field, json.has(field));
        }
    }

    /** characterization: a response renders as before when it has no profile, and with the profile when it has one */
    @Test
    public void testAResponseRendersItsProfileOnlyWhenItHasOne() throws Exception {
        ContentResponse<Object> response = ContentResponse.Builder.builder(OK, NOT_FOUND).data((Object) "rows").compose();
        JsonNode plain = mapper.readTree(mapper.writeValueAsString(response));
        Assert.assertFalse(plain.toString(), plain.has("profile"));
        Assert.assertEquals("rows", plain.get("data").asText());

        response.setProfile(ProfileScope.open(ProfileScope.PAGE).toProfile());
        JsonNode profiled = mapper.readTree(mapper.writeValueAsString(response));
        Assert.assertEquals("page", profiled.get("profile").get("call").asText());
        Assert.assertEquals(plain.get("data"), profiled.get("data"));
    }

    /** the run and page profiles validate against the published schema, docs/spec/profile.schema.json */
    @Test
    public void testProfilesValidateAgainstThePublishedSchema() throws Exception {
        JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(
                mapper.readTree(Paths.get("..").toAbsolutePath().normalize().resolve("docs/spec/profile.schema.json").toFile()));
        ProfileScope run = ProfileScope.open(ProfileScope.RUN);
        ProfileScope.Phase outside = run.enter(ProfileScope.Phase.PLAN);
        run.received(run.sent("count"), 1, 0, 3);
        run.exit(outside);
        run.inStep("p-->d", () -> run.sent("search"));
        run.produced("p-->d", "o1");
        run.attach("q1", "1", "1", plan());
        Assert.assertEquals(java.util.Collections.emptySet(), schema.validate(mapper.valueToTree(run.toProfile())));
        run.setMaterialized(java.util.Collections.emptyList());
        Assert.assertFalse("absent without materialized entities", mapper.valueToTree(run.toProfile()).has("materialized"));
        run.setMaterialized(java.util.Arrays.asList(new MaterializedStatus("Shift", "shifts", MaterializedStatus.FINISHED, "2025-01-01T00:00:00Z", null),
                new MaterializedStatus("Route", "routes", MaterializedStatus.UNKNOWN, null, null)));
        JsonNode materialized = mapper.valueToTree(run.toProfile());
        Assert.assertEquals(java.util.Collections.emptySet(), schema.validate(materialized));
        Assert.assertEquals("2025-01-01T00:00:00Z", materialized.at("/materialized/0/lastRun").asText());
        run.close();
        Assert.assertEquals(java.util.Collections.emptySet(),
                schema.validate(mapper.valueToTree(ProfileScope.open(ProfileScope.PAGE).toProfile())));
        // and the schema does check: an unknown request kind is refused
        com.fasterxml.jackson.databind.node.ObjectNode bad = mapper.valueToTree(run.toProfile());
        ((com.fasterxml.jackson.databind.node.ObjectNode) bad.get("unattributed").get("requests")).put("get", 1);
        Assert.assertFalse(schema.validate(bad).isEmpty());
    }
}
