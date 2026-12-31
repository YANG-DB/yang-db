package com.yangdb.fuse.model.profile;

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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.yangdb.fuse.model.Tagged;
import com.yangdb.fuse.model.execution.plan.AsgEBasePlanOp;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.CompositePlanOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.CountEstimatesCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.schema.MaterializedStatus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * F3: the {@code profile} field of a response, shaped as docs/spec/profile.schema.json (docs/revival/F3_PROFILE.md
 * section 4). Built from a {@link ProfileScope} when its call ends.
 * <p>
 * A step is an {@link EntityOp} or {@link RelationOp} of the chosen plan. The engine knows a step by the label of its
 * traversal step: an entity's tag ({@code p}), a relationship's two ends with the direction between them
 * ({@code p-->d}). What was counted under a label no plan op has goes to {@code unattributed}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"version", "call", "queryId", "cursorId", "pageId", "translateMs", "rewriteMs", "planMs",
        "executeMs", "rowsMs", "planner", "steps", "unattributed", "totals", "materialized"})
public class QueryProfile {
    public static final int VERSION = 1;

    static QueryProfile of(ProfileScope scope) {
        QueryProfile profile = new QueryProfile();
        profile.call = scope.getCall();
        profile.queryId = scope.getQueryId() == null ? "" : scope.getQueryId();
        profile.cursorId = scope.getCursorId();
        profile.pageId = scope.getPageId();
        boolean run = ProfileScope.RUN.equals(scope.getCall());
        if (run) {
            profile.translateMs = ms(scope.phaseNanos(ProfileScope.Phase.TRANSLATE));
            profile.rewriteMs = ms(scope.phaseNanos(ProfileScope.Phase.REWRITE));
            profile.planMs = ms(scope.phaseNanos(ProfileScope.Phase.PLAN));
            profile.planner = new Part(scope.getPlanner());
        }
        profile.executeMs = ms(scope.phaseNanos(ProfileScope.Phase.EXECUTE));
        profile.rowsMs = ms(scope.phaseNanos(ProfileScope.Phase.ROWS));

        ProfileScope.Bucket unattributed = new ProfileScope.Bucket();
        unattributed.addAll(scope.getUnattributed());
        Map<String, ProfileScope.Bucket> unmatched = new LinkedHashMap<>(scope.getSteps());
        profile.steps = new ArrayList<>();
        List<AsgEBasePlanOp> ops = ops(scope.getPlan());
        for (int i = 0; i < ops.size(); i++) {
            AsgEBasePlanOp op = ops.get(i);
            Optional<String> label = label(ops, i, unmatched.keySet());
            ProfileScope.Bucket bucket = label.isPresent() ? unmatched.remove(label.get()) : new ProfileScope.Bucket();
            profile.steps.add(new Step(i + 1, op, bucket, estimate(scope.getPlan(), op)));
        }
        unmatched.values().forEach(unattributed::addAll);
        profile.unattributed = new Part(unattributed);

        Totals totals = new Totals();
        profile.steps.forEach(step -> totals.add(step.requestCount(), step.hits, step.nanos, step.opensearchMs));
        if (run) {
            totals.add(scope.getPlanner());
        }
        totals.add(unattributed);
        totals.ms = round(totals.nanos / 1e6);
        profile.totals = totals;
        profile.materialized = scope.getMaterialized() == null || scope.getMaterialized().isEmpty() ? null : scope.getMaterialized();
        return profile;
    }

    /** the entity and relationship ops of the plan, in order, nested ops included */
    static List<AsgEBasePlanOp> ops(PlanWithCost<Plan, PlanDetailedCost> plan) {
        List<AsgEBasePlanOp> ops = new ArrayList<>();
        if (plan != null && plan.getPlan() != null) {
            collect(plan.getPlan(), ops);
        }
        return ops;
    }

    private static void collect(CompositePlanOp composite, List<AsgEBasePlanOp> ops) {
        for (PlanOp op : composite.getOps()) {
            if (op instanceof EntityOp || op instanceof RelationOp) {
                ops.add((AsgEBasePlanOp) op);
            } else if (op instanceof CompositePlanOp) {
                collect((CompositePlanOp) op, ops);
            }
        }
    }

    /**
     * the label the engine counted an op under, among those counted: an entity's tag; for a relationship, a label that
     * starts with the tag of the entity before it and ends with the tag of the entity after it (when there is one),
     * with only the direction ({@code -}, {@code <}, {@code >}) between them, or the relationship type after it
     */
    static Optional<String> label(List<AsgEBasePlanOp> ops, int index, Set<String> counted) {
        AsgEBasePlanOp op = ops.get(index);
        if (op instanceof EntityOp) {
            String tag = tag(op);
            return tag != null && counted.contains(tag) ? Optional.of(tag) : Optional.empty();
        }
        String prev = index > 0 && ops.get(index - 1) instanceof EntityOp ? tag(ops.get(index - 1)) : null;
        String next = index + 1 < ops.size() && ops.get(index + 1) instanceof EntityOp ? tag(ops.get(index + 1)) : null;
        if (prev == null) {
            return Optional.empty();
        }
        Set<String> entityTags = new LinkedHashSet<>();
        ops.stream().filter(o -> o instanceof EntityOp).map(QueryProfile::tag).forEach(entityTags::add);
        for (String candidate : counted) {
            if (entityTags.contains(candidate) || !candidate.startsWith(prev)) {
                continue;
            }
            String rest = candidate.substring(prev.length());
            if (next != null && rest.endsWith(next) && rest.length() > next.length()
                    && rest.substring(0, rest.length() - next.length()).matches("[-<>]+")) {
                return Optional.of(candidate);
            }
            String type = ((Rel) op.getAsgEbase().geteBase()).getrType();
            if (type != null && rest.endsWith(type) && rest.length() > type.length()
                    && rest.substring(0, rest.length() - type.length()).matches("[-<>]+")) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    private static String tag(AsgEBasePlanOp op) {
        EBase base = op.getAsgEbase().geteBase();
        return base instanceof Tagged ? ((Tagged) base).geteTag() : null;
    }

    /** the planner's count estimate of the op: the top of its {@code countEstimates}, or null without one */
    static Double estimate(PlanWithCost<Plan, PlanDetailedCost> plan, PlanOp op) {
        if (plan == null || plan.getCost() == null || plan.getCost().getPlanStepCosts() == null) {
            return null;
        }
        Optional<PlanWithCost<Plan, CountEstimatesCost>> cost = plan.getCost().getPlanStepCost(op);
        if (!cost.isPresent() || cost.get().getCost() == null || cost.get().getCost().getCountEstimates() == null
                || cost.get().getCost().getCountEstimates().isEmpty()) {
            return null;
        }
        return cost.get().getCost().peek();
    }

    static double ms(long nanos) {
        return round(nanos / 1e6);
    }

    static double round(double ms) {
        return Math.round(ms * 100) / 100.0;
    }

    //region Properties
    public int getVersion() {
        return VERSION;
    }

    public String getCall() {
        return call;
    }

    public String getQueryId() {
        return queryId;
    }

    public String getCursorId() {
        return cursorId;
    }

    public String getPageId() {
        return pageId;
    }

    public Double getTranslateMs() {
        return translateMs;
    }

    public Double getRewriteMs() {
        return rewriteMs;
    }

    public Double getPlanMs() {
        return planMs;
    }

    public Double getExecuteMs() {
        return executeMs;
    }

    public Double getRowsMs() {
        return rowsMs;
    }

    public Part getPlanner() {
        return planner;
    }

    public List<Step> getSteps() {
        return steps;
    }

    public Part getUnattributed() {
        return unattributed;
    }

    public Totals getTotals() {
        return totals;
    }

    /** F51.3: the last run of each materialized entity of the ontology; absent when there is none, or the feature is off */
    public List<MaterializedStatus> getMaterialized() {
        return materialized;
    }
    //endregion

    /** the requests of the planner, or of nothing in particular, and their time */
    @JsonPropertyOrder({"requests", "ms"})
    public static class Part {
        Part(ProfileScope.Bucket bucket) {
            this.requests = new TreeMap<>(bucket.requests);
            this.ms = ms(bucket.nanos);
        }

        public Map<String, Integer> getRequests() {
            return requests;
        }

        public double getMs() {
            return ms;
        }

        private final Map<String, Integer> requests;
        private final double ms;
    }

    /** one plan op: what it sent, what came back, and the planner's estimate against what it produced */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"step", "asg", "planOp", "requests", "hits", "totalHits", "ms", "opensearchMs", "estimate",
            "actual", "ratio"})
    public static class Step {
        Step(int step, AsgEBasePlanOp op, ProfileScope.Bucket bucket, Double estimate) {
            this.step = step;
            this.asg = new Asg(op.getAsgEbase().geteBase());
            this.planOp = op.toString();
            this.requests = new TreeMap<>(bucket.requests);
            this.hits = bucket.hits;
            this.totalHits = bucket.totalHits;
            this.nanos = bucket.nanos;
            this.ms = ms(bucket.nanos);
            this.opensearchMs = bucket.tookMs;
            this.estimate = estimate;
            this.actual = bucket.ids.size();
            // a step that searched nothing itself (an entity read off its relationship's documents) has no actual
            this.ratio = estimate == null || estimate == 0 || requests.isEmpty() ? null : round(actual / estimate);
        }

        int requestCount() {
            return requests.values().stream().mapToInt(Integer::intValue).sum();
        }

        public int getStep() {
            return step;
        }

        public Asg getAsg() {
            return asg;
        }

        public String getPlanOp() {
            return planOp;
        }

        public Map<String, Integer> getRequests() {
            return requests;
        }

        public long getHits() {
            return hits;
        }

        public long getTotalHits() {
            return totalHits;
        }

        public double getMs() {
            return ms;
        }

        public long getOpensearchMs() {
            return opensearchMs;
        }

        public Double getEstimate() {
            return estimate;
        }

        public int getActual() {
            return actual;
        }

        public Double getRatio() {
            return ratio;
        }

        private final int step;
        private final Asg asg;
        private final String planOp;
        private final Map<String, Integer> requests;
        private final long hits;
        private final long totalHits;
        private final long nanos;
        private final double ms;
        private final long opensearchMs;
        private final Double estimate;
        private final int actual;
        private final Double ratio;
    }

    /** the ASG element of a step */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"eNum", "tag", "kind", "label"})
    public static class Asg {
        Asg(EBase base) {
            this.eNum = base.geteNum();
            this.tag = base instanceof Tagged ? ((Tagged) base).geteTag() : null;
            this.kind = base.getClass().getSimpleName();
            this.label = base instanceof ETyped ? ((ETyped) base).geteType()
                    : base instanceof Rel ? ((Rel) base).getrType() : null;
        }

        public int geteNum() {
            return eNum;
        }

        public String getTag() {
            return tag;
        }

        public String getKind() {
            return kind;
        }

        public String getLabel() {
            return label;
        }

        private final int eNum;
        private final String tag;
        private final String kind;
        private final String label;
    }

    /** the sums over the steps, the planner and unattributed */
    @JsonPropertyOrder({"requests", "hits", "ms", "opensearchMs"})
    public static class Totals {
        void add(ProfileScope.Bucket bucket) {
            add(bucket.requestCount(), bucket.hits, bucket.nanos, bucket.tookMs);
        }

        void add(int requests, long hits, long nanos, long opensearchMs) {
            this.requests += requests;
            this.hits += hits;
            this.nanos += nanos;
            this.opensearchMs += opensearchMs;
        }

        public int getRequests() {
            return requests;
        }

        public long getHits() {
            return hits;
        }

        public double getMs() {
            return ms;
        }

        public long getOpensearchMs() {
            return opensearchMs;
        }

        private int requests;
        private long hits;
        private long nanos;
        private double ms;
        private long opensearchMs;
    }

    //region Fields
    private String call;
    private String queryId;
    private String cursorId;
    private String pageId;
    private Double translateMs;
    private Double rewriteMs;
    private Double planMs;
    private Double executeMs;
    private Double rowsMs;
    private Part planner;
    private List<Step> steps;
    private Part unattributed;
    private Totals totals;
    private List<MaterializedStatus> materialized;
    //endregion
}
