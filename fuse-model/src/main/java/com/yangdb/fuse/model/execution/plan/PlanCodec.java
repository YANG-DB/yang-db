package com.yangdb.fuse.model.execution.plan;

/*-
 * #%L
 * fuse-model
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.composite.CompositePlanOp;
import com.yangdb.fuse.model.execution.plan.composite.CountOp;
import com.yangdb.fuse.model.execution.plan.composite.OptionalOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.composite.UnionOp;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityGroupByFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityGroupByOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityNoOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.entity.GoToEntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationGroupingOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * F35.3b: the chosen plan of a query in a compact form that is saved beside the query's ASG and read back after a
 * restart, or on another engine task, so a new cursor can be built on it.
 * <p>
 * Each op is written as its class and the ASG node it wraps. A node whose element is an element of the ASG is written
 * as its {@code eNum} only, and read back as <b>the node of the ASG read back</b>. That covers the nodes of the copies
 * the engine plans (Q60: {@code UnionPlanSearcher} plans a copy of the ASG per union branch; a copied node shares its
 * element). A node with an element of its own (a reversed relation, a filter with redundant properties, properties
 * grouped in a copy) is written as its element, and read back as a node of its own without children: the translators
 * read only an op's element, and the cursors walk the query's ASG. Composite ops nest their ops.
 * <p>
 * A plan with an op this codec does not know ({@link com.yangdb.fuse.model.execution.plan.entity.EntityJoinOp}, whose
 * translation needs the per-step costs, which are not saved; {@link com.yangdb.fuse.model.execution.plan.composite.CompositeFilterOp};
 * any other) is not written: the query then answers 409 for a new cursor after a restart, as before.
 * <p>
 * Format version {@link #VERSION}: {@code {"version":2,"cost":<global cost>,"ops":[...]}}. A saved plan without this
 * version (the full Jackson form F35.1 wrote) is not read.
 */
public class PlanCodec {
    public static final int VERSION = 2;
    static final String V = "version";
    static final String COST = "cost";
    static final String OPS = "ops";
    static final String OP = "op";
    static final String NODE = "node";
    static final String ENTITY = "entity";
    static final String REL = "rel";
    static final String NAME = "name";
    static final String VERTEX_TAG = "vertexTag";
    static final String PLANS = "plans";
    static final String PROP_NAME = "propName";
    static final String CONDITION = "condition";
    static final String E_NUM = "eNum";
    static final String E_BASE = "eBase";
    static final String MIN_HOPS = "minHops";
    static final String MAX_HOPS = "maxHops";

    /** a plan holds an op (or a node) the codec can't write */
    public static class UnsupportedPlanException extends RuntimeException {
        public UnsupportedPlanException(String message) {
            super(message);
        }
    }

    private final ObjectMapper mapper;

    public PlanCodec(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    //region encode

    /**
     * the plan's compact form; empty when the plan is empty or holds an op or a node the codec can't write (the reason
     * is in {@link #explain})
     */
    public Optional<String> encode(PlanWithCost<Plan, PlanDetailedCost> planWithCost, AsgQuery asg) {
        try {
            return Optional.of(encodeOrThrow(planWithCost, asg));
        } catch (UnsupportedPlanException | IOException e) {
            return Optional.empty();
        }
    }

    /** why {@link #encode} returns empty for this plan, or empty when it doesn't */
    public Optional<String> explain(PlanWithCost<Plan, PlanDetailedCost> planWithCost, AsgQuery asg) {
        try {
            encodeOrThrow(planWithCost, asg);
            return Optional.empty();
        } catch (UnsupportedPlanException | IOException e) {
            return Optional.of(e.getMessage());
        }
    }

    public String encodeOrThrow(PlanWithCost<Plan, PlanDetailedCost> planWithCost, AsgQuery asg) throws IOException {
        if (planWithCost == null || planWithCost.getPlan() == null || planWithCost.getPlan().getOps() == null
                || planWithCost.getPlan().getOps().isEmpty())
            throw new UnsupportedPlanException("no plan");
        if (asg == null || asg.getStart() == null) throw new UnsupportedPlanException("no ASG");
        final Map<Integer, AsgEBase<? extends EBase>> byENum = new HashMap<>();
        final Map<Integer, Integer> counts = new HashMap<>();
        for (AsgEBase<? extends EBase> node : nodes(asg)) {
            byENum.put(node.geteNum(), node);
            counts.merge(node.geteNum(), 1, Integer::sum);
        }
        counts.forEach((eNum, count) -> {
            if (count > 1) byENum.remove(eNum);
        });
        final ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put(V, VERSION);
        final PlanDetailedCost cost = planWithCost.getCost();
        if (cost != null && cost.getGlobalCost() != null) root.put(COST, cost.getGlobalCost().getCost());
        root.set(OPS, ops(planWithCost.getPlan().getOps(), byENum));
        return mapper.writeValueAsString(root);
    }

    private ArrayNode ops(List<PlanOp> ops, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (PlanOp op : ops) array.add(op(op, byENum));
        return array;
    }

    private ObjectNode op(PlanOp op, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        if (op == null) throw new UnsupportedPlanException("a null op");
        final Class<?> type = op.getClass();
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put(OP, type.getSimpleName());
        if (type == EntityOp.class || type == EntityNoOp.class || type == GoToEntityOp.class
                || type == RelationOp.class || type == RelationGroupingOp.class) {
            node.set(NODE, ref(((AsgEBasePlanOp<?>) op).getAsgEbase(), byENum));
        } else if (type == RelationRangeOp.class) {
            final RelationRangeOp range = (RelationRangeOp) op;
            node.set(NODE, ref(range.getAsgEbase(), byENum));
            node.put(MIN_HOPS, range.getMinHops());
            node.put(MAX_HOPS, range.getMaxHops());
        } else if (type == EntityFilterOp.class) {
            node.set(NODE, ref(((EntityFilterOp) op).getAsgEbase(), byENum));
            node.set(ENTITY, ref(((EntityFilterOp) op).getEntity(), byENum));
        } else if (type == RelationFilterOp.class) {
            node.set(NODE, ref(((RelationFilterOp) op).getAsgEbase(), byENum));
            node.set(REL, ref(((RelationFilterOp) op).getRel(), byENum));
        } else if (type == EntityGroupByOp.class) {
            final EntityGroupByOp groupBy = (EntityGroupByOp) op;
            node.set(NODE, ref(groupBy.getAsgEbase(), byENum));
            node.put(NAME, groupBy.getName());
            node.put(VERTEX_TAG, groupBy.getVertexTag());
        } else if (type == EntityGroupByFilterOp.class) {
            final EntityGroupByFilterOp groupBy = (EntityGroupByFilterOp) op;
            node.set(NODE, ref(groupBy.getAsgEbase(), byENum));
            node.put(NAME, groupBy.getName());
            node.put(VERTEX_TAG, groupBy.getVertexTag());
        } else if (type == UnionOp.class) {
            final UnionOp union = (UnionOp) op;
            node.set(NODE, ref(union.getAsgEbase(), byENum));
            final ArrayNode plans = JsonNodeFactory.instance.arrayNode();
            for (Plan plan : union.getPlans() == null ? Collections.<Plan>emptyList() : union.getPlans())
                plans.add(ops(plan.getOps(), byENum));
            node.set(PLANS, plans);
        } else if (type == CountOp.class || type == OptionalOp.class) {
            node.set(NODE, ref(((com.yangdb.fuse.model.execution.plan.composite.CompositeAsgEBasePlanOp<?>) op).getAsgEbase(), byENum));
            node.set(OPS, ops(((CompositePlanOp) op).getOps(), byENum));
        } else if (type == Plan.class) {
            node.set(OPS, ops(((Plan) op).getOps(), byENum));
        } else if (type == CompositePlanOp.Empty.class) {
            //no state
        } else if (type == AttachedPropertyFilterOp.class) {
            final AttachedPropertyFilterOp filter = (AttachedPropertyFilterOp) op;
            node.put(PROP_NAME, filter.getPropName());
            node.set(CONDITION, filter.getCondition() == null ? NullNode.getInstance()
                    : mapper.readTree(mapper.writerFor(Constraint.class).writeValueAsString(filter.getCondition())));
        } else {
            throw new UnsupportedPlanException("op " + type.getSimpleName() + " is not saved");
        }
        return node;
    }

    /** an element of the ASG as its eNum; any other element whole; null as null; a node without an element as {} */
    private JsonNode ref(AsgEBase<? extends EBase> asgEBase, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        if (asgEBase == null) return NullNode.getInstance();
        final ObjectNode ref = JsonNodeFactory.instance.objectNode();
        if (asgEBase.geteBase() == null) return ref;
        final AsgEBase<? extends EBase> inAsg = byENum.get(asgEBase.geteNum());
        if (inAsg != null && inAsg.geteBase() == asgEBase.geteBase()) {
            ref.put(E_NUM, asgEBase.geteNum());
            return ref;
        }
        ref.set(E_BASE, mapper.readTree(mapper.writerFor(EBase.class).writeValueAsString(asgEBase.geteBase())));
        return ref;
    }
    //endregion

    //region decode

    /**
     * the plan read back on {@code asg} (the ASG read back with it, see {@link #relink}); empty when the JSON is
     * absent, of another version, or names a node the ASG doesn't have
     */
    public Optional<PlanWithCost<Plan, PlanDetailedCost>> decode(String json, AsgQuery asg) {
        if (json == null || asg == null || asg.getStart() == null) return Optional.empty();
        try {
            final JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || root.path(V).asInt(-1) != VERSION || !root.path(OPS).isArray())
                return Optional.empty();
            final Map<Integer, AsgEBase<? extends EBase>> byENum = new HashMap<>();
            for (AsgEBase<? extends EBase> node : nodes(asg)) byENum.putIfAbsent(node.geteNum(), node);
            final Plan plan = new Plan(decodeOps(root.get(OPS), byENum));
            final DoubleCost global = new DoubleCost(root.path(COST).asDouble(0));
            return Optional.of(new PlanWithCost<>(plan, new PlanDetailedCost(global, Collections.emptyList())));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private List<PlanOp> decodeOps(JsonNode array, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        if (array == null || !array.isArray()) throw new UnsupportedPlanException("no ops");
        final List<PlanOp> ops = new ArrayList<>();
        for (JsonNode op : array) ops.add(decodeOp(op, byENum));
        return ops;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private PlanOp decodeOp(JsonNode op, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        final String type = op.path(OP).asText();
        final AsgEBase node = op.has(NODE) ? node(op.get(NODE), byENum) : null;
        switch (type) {
            case "EntityOp":
                return new EntityOp(node);
            case "EntityNoOp":
                return new EntityNoOp(node);
            case "GoToEntityOp":
                return new GoToEntityOp(node);
            case "RelationOp":
                return new RelationOp(node);
            case "RelationRangeOp":
                return new RelationRangeOp(node, op.get(MIN_HOPS).asInt(), op.get(MAX_HOPS).asInt());
            case "RelationGroupingOp":
                return new RelationGroupingOp(node);
            case "EntityFilterOp":
                return new EntityFilterOp(node, node(op.get(ENTITY), byENum));
            case "RelationFilterOp": {
                final RelationFilterOp filter = new RelationFilterOp(node);
                filter.setRel(node(op.get(REL), byENum));
                return filter;
            }
            case "EntityGroupByOp":
                return new EntityGroupByOp(text(op, NAME), text(op, VERTEX_TAG), node);
            case "EntityGroupByFilterOp":
                return new EntityGroupByFilterOp(text(op, NAME), text(op, VERTEX_TAG), node);
            case "UnionOp": {
                final List<List<PlanOp>> plans = new ArrayList<>();
                for (JsonNode plan : op.path(PLANS)) plans.add(decodeOps(plan, byENum));
                return new UnionOp(node == null ? new AsgEBase<>() : node, plans);
            }
            case "CountOp":
                return new CountOp(node, decodeOps(op.get(OPS), byENum));
            case "OptionalOp":
                return new OptionalOp(node, decodeOps(op.get(OPS), byENum));
            case "Plan":
                return new Plan(decodeOps(op.get(OPS), byENum));
            case "Empty":
                return CompositePlanOp.empty();
            case "AttachedPropertyFilterOp":
                return new AttachedPropertyFilterOp(text(op, PROP_NAME), op.path(CONDITION).isObject()
                        ? mapper.treeToValue(op.get(CONDITION), Constraint.class) : null);
            default:
                throw new UnsupportedPlanException("op " + type + " is not read");
        }
    }

    private static String text(JsonNode op, String field) {
        return op.hasNonNull(field) ? op.get(field).asText() : null;
    }

    @SuppressWarnings("rawtypes")
    private AsgEBase node(JsonNode ref, Map<Integer, AsgEBase<? extends EBase>> byENum) throws IOException {
        if (ref == null || ref.isNull()) return null;
        if (ref.has(E_NUM)) {
            final AsgEBase<? extends EBase> node = byENum.get(ref.get(E_NUM).asInt());
            if (node == null) throw new UnsupportedPlanException("the ASG has no node " + ref.get(E_NUM).asInt());
            return node;
        }
        if (ref.has(E_BASE)) return new AsgEBase<>(mapper.treeToValue(ref.get(E_BASE), EBase.class));
        return new AsgEBase<>();
    }
    //endregion

    //region the ASG

    /** every node of the ASG, from its start through next and below, each once */
    public static List<AsgEBase<? extends EBase>> nodes(AsgQuery asg) {
        final List<AsgEBase<? extends EBase>> nodes = new ArrayList<>();
        final Map<AsgEBase<?>, Boolean> seen = new IdentityHashMap<>();
        final List<AsgEBase<? extends EBase>> todo = new ArrayList<>();
        if (asg.getStart() != null) todo.add(asg.getStart());
        while (!todo.isEmpty()) {
            final AsgEBase<? extends EBase> node = todo.remove(todo.size() - 1);
            if (seen.put(node, Boolean.TRUE) != null) continue;
            nodes.add(node);
            final List<AsgEBase<? extends EBase>> children = new ArrayList<>();
            if (node.getNext() != null) children.addAll(node.getNext());
            if (node.getB() != null) children.addAll(node.getB());
            Collections.reverse(children);
            todo.addAll(children);
        }
        return nodes;
    }

    /**
     * an ASG read back from JSON has no parent links (they are not written) and null child lists where it had none:
     * restore both, so the ASG is walked as the one the planner saw
     */
    public static AsgQuery relink(AsgQuery asg) {
        if (asg == null || asg.getStart() == null) return asg;
        final List<AsgEBase<? extends EBase>> nodes = nodes(asg);
        for (AsgEBase<? extends EBase> node : nodes) {
            if (node.getNext() == null) node.setNext(new ArrayList<>());
            if (node.getB() == null) node.setB(new ArrayList<>());
            if (node.getParents() == null) node.setParent(new ArrayList<>());
        }
        for (AsgEBase<? extends EBase> node : nodes) {
            final List<AsgEBase<? extends EBase>> children = new ArrayList<>(node.getNext());
            children.addAll(node.getB());
            for (AsgEBase<? extends EBase> child : children) {
                if (child.getParents().stream().noneMatch(parent -> parent == node)) child.getParents().add(node);
            }
        }
        return asg;
    }
    //endregion
}
