package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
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

import com.opencsv.CSVWriter;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.cursor.ReturnProjection;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.ontology.BaseElement;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EConcrete;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.results.*;
import com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest;
import javaslang.collection.Stream;
import org.apache.commons.lang.ArrayUtils;

import java.io.StringWriter;
import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest.ElementType.Prop;

public class CsvTraversalCursor extends BaseCursor {

    public static final String EID_1 = "eid1";
    public static final String EID_2 = "eid2";
    public static final String R_TYPE = "rType";
    public static final String E_TYPE = "eType";
    public static final String ID = "id";

    //region CursorFactory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new CsvTraversalCursor(context.getQueryResource().getAsgQuery().getProjectedFields(),
                    new PathsTraversalCursor((TraversalCursorContext) context),
                    context.getCursorRequest() != null ? (CreateCsvCursorRequest) context.getCursorRequest() : new CreateCsvCursorRequest());
        }
        //endregion
    }
    //endregion

    //region Constructors
    public CsvTraversalCursor(Map<String, List<AsgEBase<EBase>>> projection, BaseCursor cursor, CreateCsvCursorRequest csvCursorRequest) {
        super(cursor.getContext());
        this.projection = projection;
        this.cursor = cursor;
        this.csvCursorRequest = csvCursorRequest;
    }
    //endregion

    //region Cursor Implementation
    @Override
    public CsvQueryResult getNextResults(int numResults) {

        CsvQueryResult.Builder builder = CsvQueryResult.Builder.instance();
        AssignmentsQueryResult<Entity, Relationship> newResult = (AssignmentsQueryResult<Entity, Relationship>) this.cursor.getNextResults(numResults);

        // a selective RETURN names the columns (an explicit csvElements in the request still wins)
        final boolean bySpec = ArrayUtils.isEmpty(csvCursorRequest.getCsvElements()) && returnProjection().isActive();
        if (bySpec) {
            if (specColumns == null) {
                specColumns = specColumns(newResult);
            }
            Stream.ofAll(newResult.getAssignments()).forEach(res -> builder.withLine(convertToCsvBySpec(res)));
            if (csvCursorRequest.isWithHeaders()) {
                builder.withHeader(specColumns.stream().map(c -> c.header).toArray(String[]::new));
            }
            return builder.build();
        }

        if (ArrayUtils.isEmpty(csvCursorRequest.getCsvElements())) {
            populateHeaderColumns(newResult);
        }

        Stream.ofAll(newResult.getAssignments()).forEach(res -> builder.withLine(convertToCsvProjectedSelection(res)));
        if (csvCursorRequest.isWithHeaders()) {
            addHeaders(csvCursorRequest, builder);
        }
        return builder.build();
    }

    //region Return spec columns (7.11b)
    static class SpecColumn {
        SpecColumn(String header, String tag, boolean rel, String pType) {
            this.header = header;
            this.tag = tag;
            this.rel = rel;
            this.pType = pType; // null: the element's id
        }

        final String header;
        final String tag;
        final boolean rel;
        final String pType;
    }

    private ReturnProjection returnProjection() {
        if (returnProjection == null) {
            returnProjection = ReturnProjection.of(getContext().getQueryResource().getAsgQuery(),
                    new Ontology.Accessor(getContext().getOntology()));
        }
        return returnProjection;
    }

    /**
     * The header, in RETURN order: for a whole variable its id and then each ontology property (sorted), for
     * properties the listed ones. Built once, so every row has the same width.
     */
    List<SpecColumn> specColumns(AssignmentsQueryResult<Entity, Relationship> firstPage) {
        final AsgQuery asg = getContext().getQueryResource().getAsgQuery();
        final Ontology.Accessor ont = new Ontology.Accessor(getContext().getOntology());
        final List<SpecColumn> columns = new ArrayList<>();
        for (String tag : returnProjection().tags()) {
            final Optional<AsgEBase<EBase>> element = AsgQueryUtil.getByTag(asg.getStart(), tag);
            final boolean rel = element.isPresent() && element.get().geteBase() instanceof Rel;
            if (returnProjection().wholeElement(tag)) {
                columns.add(new SpecColumn(tag + "." + ID, tag, rel, null));
                final List<String> pTypes = new ArrayList<>();
                final List<String> known = knownProperties(ont, element);
                if (known != null) {
                    pTypes.addAll(known);
                } else if (!firstPage.getAssignments().isEmpty()) { // untyped element: what the first row has
                    final Assignment<Entity, Relationship> row = firstPage.getAssignments().get(0);
                    if (rel) row.getRelationByTag(tag).ifPresent(r -> r.getProperties().forEach(p -> pTypes.add(p.getpType())));
                    else row.getEntityByTag(tag).ifPresent(e -> e.getProperties().forEach(p -> pTypes.add(p.getpType())));
                }
                Collections.sort(pTypes);
                pTypes.forEach(t -> columns.add(new SpecColumn(tag + "." + t, tag, rel, t)));
            } else {
                final Iterator<String> pTypes = returnProjection().propertyTypes(tag).iterator();
                for (String listed : asg.getReturnSpec().get(tag)) {
                    columns.add(new SpecColumn(tag + "." + listed, tag, rel, pTypes.next()));
                }
            }
        }
        return columns;
    }

    private static List<String> knownProperties(Ontology.Accessor ont, Optional<AsgEBase<EBase>> element) {
        if (!element.isPresent()) return null;
        final EBase base = element.get().geteBase();
        if (base instanceof EUntyped && !((EUntyped) base).getvTypes().isEmpty()) {
            // F47: a node of several types has a column for every property of any of them
            return ((EUntyped) base).getvTypes().stream()
                    .flatMap(eType -> ont.$entity$(eType).getProperties().stream())
                    .filter(p -> !ID.equals(p) && !"type".equals(p))
                    .distinct()
                    .collect(Collectors.toList());
        }
        Optional<? extends BaseElement> type = Optional.empty();
        if (base instanceof Rel) type = ont.$relation(((Rel) base).getrType());
        else if (base instanceof ETyped) type = ont.$entity(((ETyped) base).geteType());
        else if (base instanceof EConcrete) type = ont.$entity(((EConcrete) base).geteType());
        if (!type.isPresent() || type.get().getProperties() == null) return null;
        return type.get().getProperties().stream()
                .filter(p -> !ID.equals(p) && !"type".equals(p))
                .collect(Collectors.toList());
    }

    private String convertToCsvBySpec(Assignment<Entity, Relationship> assignment) {
        StringWriter writer = new StringWriter();
        CSVWriter csvWriter = new CSVWriter(writer, separator, quotechar, "");
        List<String> values = new ArrayList<>();
        for (SpecColumn column : specColumns) {
            Object value = value(assignment, column);
            values.add(value == null ? "" : String.valueOf(value));
        }
        csvWriter.writeNext(values.toArray(new String[0]));
        return writer.getBuffer().toString();
    }

    /** an entity bound to two variables (p1 and p2 the same person) is one entity with both tags (7.13) */
    static Optional<Entity> entity(Assignment<Entity, Relationship> assignment, String tag) {
        return assignment.getEntities().stream().filter(x -> x.geteTag() != null && x.geteTag().contains(tag)).findFirst();
    }

    /** the column's value in a row: the element's id or type, or a property as stored; null when it has none */
    static Object value(Assignment<Entity, Relationship> assignment, SpecColumn column) {
        String id;
        String type;
        Collection<Property> properties;
        if (column.rel) {
            Optional<Relationship> r = assignment.getRelationByTag(column.tag);
            if (!r.isPresent()) return null;
            id = r.get().getrID();
            type = r.get().getrType();
            properties = r.get().getProperties();
        } else {
            Optional<Entity> e = entity(assignment, column.tag);
            if (!e.isPresent()) return null;
            id = e.get().geteID();
            type = e.get().geteType();
            properties = e.get().getProperties();
        }
        if (column.pType == null || ID.equals(column.pType)) return id;
        if (GlobalConstants.TYPE.equals(column.pType)) return type;
        return properties.stream().filter(p -> p.getpType().equals(column.pType)).findFirst()
                .map(Property::getValue).orElse(null);
    }
    //endregion

    private void populateHeaderColumns(AssignmentsQueryResult<Entity, Relationship> newResult) {
        //populate csv element
        CreateCsvCursorRequest.CsvElement[] elements = projection.entrySet().stream()
                .map(e -> new CreateCsvCursorRequest.CsvElement(e.getKey(), e.getValue().get(0).geteBase()))
                .toArray(CreateCsvCursorRequest.CsvElement[]::new);
        //set columns
        csvCursorRequest.setCsvElements(elements);

        if (!newResult.getAssignments().isEmpty()) {
            Assignment<Entity, Relationship> assignment = newResult.getAssignments().get(0);
            List<CreateCsvCursorRequest.CsvElement> rows = new ArrayList<>();
            for (CreateCsvCursorRequest.CsvElement element : elements) {
                String tag = element.getTag1();
                rows.add(element);
                switch (element.getElementType()) {
                    case Entity:
                        assignment.getEntityByTag(tag).ifPresent(e -> rows.addAll(Stream.ofAll(e.getProperties()).sorted(Comparator.comparing(Property::getpType))
                                .map(p->new CreateCsvCursorRequest.CsvElement(element.getTag1(),p.getpType(), Prop)).toJavaList()));
                        break;
                    case Rel:
                        assignment.getRelationByTag(tag).ifPresent(relation -> rows.addAll(Stream.ofAll(relation.getProperties()).sorted(Comparator.comparing(Property::getpType))
                                .map(p->new CreateCsvCursorRequest.CsvElement(element.getTag1(),p.getpType(), Prop)).toJavaList()));
                        break;
                }
            }
            //set columns with updated properties
            csvCursorRequest.setCsvElements(rows.toArray(new CreateCsvCursorRequest.CsvElement[0]));
        }
    }

    //endregion

    //region Private Methods
    private void addHeaders(CreateCsvCursorRequest csvCursorRequest, CsvQueryResult.Builder builder) {
        if (!ArrayUtils.isEmpty(csvCursorRequest.getCsvElements())) {
            String[] header = new String[csvCursorRequest.getCsvElements().length];
            for (int i = 0; i < csvCursorRequest.getCsvElements().length; i++) {
                CreateCsvCursorRequest.CsvElement currentElm = csvCursorRequest.getCsvElements()[i];
                header[i] = currentElm.getTag1() + "." + currentElm.getProperty();
            }
            builder.withHeader(header);
        } else {
            List<String> headers = projection.entrySet().stream()
                    .map(e -> new CreateCsvCursorRequest.CsvElement(e.getKey(), e.getValue().get(0).geteBase()))
                    .map(e -> String.format("%s:%s", e.getTag1(), e.getProperty()))
                    .collect(Collectors.toList());

            builder.withHeader(headers.toArray(new String[0]));
        }
    }

    private String convertToCsv(Assignment<Entity, Relationship> assignment) {
        if (ArrayUtils.isEmpty(csvCursorRequest.getCsvElements())) {
            return convertToCsvNoSelection(assignment);
        }
        StringWriter writer = new StringWriter();

        CSVWriter csvWriter = new CSVWriter(writer, separator, quotechar, "");
        List<String> values = new ArrayList<>();
        for (CreateCsvCursorRequest.CsvElement csvElement : csvCursorRequest.getCsvElements()) {
            String value = convertCsvElement(csvElement, assignment);
            values.add(value);

        }
        csvWriter.writeNext(Stream.ofAll(values).toJavaArray(String.class));
        return writer.getBuffer().toString();
    }

    private String convertCsvElement(CreateCsvCursorRequest.CsvElement csvElement, Assignment<Entity, Relationship> assignment) {
        switch (csvElement.getElementType()) {
            case Entity:
                Optional<Entity> entity = Stream.ofAll(assignment.getEntities()).find(e -> e.geteTag().contains(csvElement.getTag1())).toJavaOptional();
                if (entity.isPresent()) {
                    Optional<Property> property = Stream.ofAll(entity.get().getProperties()).find(p -> p.getpType().equals(csvElement.getProperty())).toJavaOptional();
                    if (property.isPresent()) {
                        return property.get().getValue().toString();
                    } else {
                        switch (csvElement.getProperty()) {
                            case ID:
                                return entity.get().geteID();
                            case E_TYPE:
                                return entity.get().geteType();
                        }
                    }
                }
                break;
            case Rel:

                Optional<Relationship> relationship = Stream.ofAll(assignment.getRelationships())
                        .find(r -> r.geteTag1().equals(csvElement.getTag1()) && r.geteTag2().equals(csvElement.getTag2())).toJavaOptional();
                if (relationship.isPresent()) {
                    Optional<Property> property = Stream.ofAll(relationship.get().getProperties()).find(p -> p.getpType().equals(csvElement.getProperty())).toJavaOptional();
                    if (property.isPresent()) {
                        return property.get().getValue().toString();
                    } else {
                        switch (csvElement.getProperty()) {
                            case EID_1:
                                return relationship.get().geteID1();
                            case EID_2:
                                return relationship.get().geteID2();
                            case R_TYPE:
                                return relationship.get().getrType();
                        }
                    }
                }
                break;
        }

        return null;
    }

    private String convertToCsvNoSelection(Assignment<Entity, Relationship> assignment) {
        Map<String, Entity> entityMap = new HashMap<>();
        StringWriter writer = new StringWriter();

        CSVWriter csvWriter = new CSVWriter(writer, separator, quotechar, "");
        Stream.ofAll(assignment.getEntities()).forEach(e -> Stream.ofAll(e.geteTag()).forEach(t -> entityMap.put(t, e)));

        List<String> sortedTags = Stream.ofAll(entityMap.keySet()).sorted(String::compareTo).toJavaList();
        List<String> values = new ArrayList<>();
        for (String tag : sortedTags) {
            Entity entity = entityMap.get(tag);
            values.add(entity.geteID());
            values.add(entity.geteType());
            convertProperties(entity.getProperties());
        }

        Stream<Relationship> sortedRelations = Stream.ofAll(assignment.getRelationships()).sorted(Comparator.comparing(Relationship::getrID));

        for (Relationship relation : sortedRelations) {
            values.add(relation.getrID());
            values.add(relation.getrType());
            values.add(relation.geteTag1());
            values.add(relation.geteID1());
            values.add(relation.geteTag2());
            values.add(relation.geteID2());
            values.addAll(convertProperties(relation.getProperties()));
        }

        csvWriter.writeNext(Stream.ofAll(values).toJavaArray(String.class));

        return writer.getBuffer().toString();
    }

    private String convertToCsvProjectedSelection(Assignment<Entity, Relationship> assignment) {
        StringWriter writer = new StringWriter();
        CSVWriter csvWriter = new CSVWriter(writer, separator, quotechar, "");
        List<String> values = new ArrayList<>();
        for (CreateCsvCursorRequest.CsvElement element : csvCursorRequest.getCsvElements()) {
            String tag = element.getTag1();
            switch (element.getElementType()) {
                case Entity:
                    assignment.getEntityByTag(tag).ifPresent(e -> {
                        values.add(e.geteID());
                        values.addAll(convertProperties(e.getProperties()));
                    });
                    break;
                case Rel:
                    assignment.getRelationByTag(tag).ifPresent(relation -> {
                        values.add(relation.getrID());
                        values.addAll(convertProperties(relation.getProperties()));
                    });
                    break;
            }
        }

        csvWriter.writeNext(Stream.ofAll(values).toJavaArray(String.class));
        return writer.getBuffer().toString();
    }

    private List<String> convertProperties(Collection<Property> properties2) {
        List<String> values = new ArrayList<>();
        List<Property> sortedProperties = Stream.ofAll(properties2).sorted(Comparator.comparing(Property::getpType)).toJavaList();
        for (Property property : sortedProperties) {
            values.add(property.getValue().toString());
        }
        return values;
    }
    //endregion

    private Map<String, List<AsgEBase<EBase>>> projection;
    private ReturnProjection returnProjection;
    private List<SpecColumn> specColumns;
    //region Fields
    private Cursor<TraversalCursorContext> cursor;
    private CreateCsvCursorRequest csvCursorRequest;
    private char separator = ',';
    private char quotechar = '"';
    //endregion
}
