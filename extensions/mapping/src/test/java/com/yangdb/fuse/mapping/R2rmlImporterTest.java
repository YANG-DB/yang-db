package com.yangdb.fuse.mapping;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.mapping.api.R2rmlRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.api.ValidationReport;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.evidence.InMemoryEvidenceSource;
import com.yangdb.fuse.mapping.r2rml.R2rmlImporter;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * F48: R2RML and RML mappings become an ontology and an index provider, or are refused with the construct's name. The
 * w3c- and rml- resources are the published test cases.
 */
public class R2rmlImporterTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FLIGHTS = "opensearch_dashboards_sample_data_flights";

    private static String resource(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/test/resources/r2rml", name).toPath()), StandardCharsets.UTF_8);
    }

    private static InMemoryEvidenceSource hr() {
        Map<String, String> emp = new HashMap<>();
        emp.put("EMPNO", "keyword");
        emp.put("ENAME", "text");
        emp.put("SAL", "double");
        emp.put("HIREDATE", "date");
        emp.put("DEPTNO", "keyword");
        emp.put("MGR", "keyword");
        Map<String, String> dept = new HashMap<>();
        dept.put("DEPTNO", "keyword");
        dept.put("DNAME", "keyword");
        dept.put("LOC", "keyword");
        return new InMemoryEvidenceSource()
                .mapped("hr-emp", Arrays.asList(
                        Samples.doc("EMPNO", "7369", "ENAME", "SMITH", "SAL", 800.0, "HIREDATE", "1980-12-17", "DEPTNO", "10", "MGR", "7902"),
                        Samples.doc("EMPNO", "7902", "ENAME", "FORD", "SAL", 3000.0, "HIREDATE", "1981-12-03", "DEPTNO", "10")), emp)
                .mapped("hr-dept", Collections.singletonList(Samples.doc("DEPTNO", "10", "DNAME", "APPSERVER", "LOC", "NEW YORK")), dept);
    }

    /** an import with table, index, table, index, ... */
    private static Suggestion read(InMemoryEvidenceSource source, String mapping, String... indices) {
        R2rmlRequest request = new R2rmlRequest();
        request.ontology = "Imported";
        request.mapping = mapping;
        for (int i = 0; i < indices.length; i += 2) request.indices.put(indices[i], indices[i + 1]);
        return new R2rmlImporter(source).read(request);
    }

    private static Suggestion readHr(String mapping) {
        return read(hr(), mapping, "EMP", "hr-emp", "DEPT", "hr-dept");
    }

    private static void refused(String mapping, String... reasons) {
        try {
            read(new InMemoryEvidenceSource(), mapping, mapping.contains("tableName \"EMP\"") ? new String[]{"EMP", "hr-emp", "DEPT", "hr-dept"} : new String[0]);
        } catch (IllegalArgumentException e) {
            for (String reason : reasons) Assert.assertTrue(e.getMessage(), e.getMessage().contains(reason));
            return;
        }
        Assert.fail("not refused; expected " + Arrays.toString(reasons));
    }

    /** the hr mapping with one piece of text replaced, which must be there */
    private static String hrWith(String text, String replacement) throws Exception {
        String mapping = resource("hr.ttl");
        Assert.assertTrue(text, mapping.contains(text));
        return mapping.replace(text, replacement);
    }

    private static JsonNode element(JsonNode list, String key, String value) {
        for (JsonNode n : list) if (n.path(key).asText().equals(value)) return n;
        throw new AssertionError("no " + value + " in " + list);
    }

    private static Set<String> texts(JsonNode list) {
        Set<String> out = new TreeSet<>();
        list.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static boolean noted(Suggestion s, String text) {
        return s.notes.stream().anyMatch(n -> n.contains(text));
    }

    // ---------------------------------------------------------------- what maps

    @Test
    public void testTablesWithAJoinBecomeEventEntitiesAndFieldRelationships() throws Exception {
        Suggestion s = readHr(resource("hr.ttl"));
        JsonNode provider = MAPPER.valueToTree(s.indexProvider);
        JsonNode employee = element(provider.get("entities"), "type", "Employee");
        Assert.assertEquals("Event", employee.get("mapping").asText());
        Assert.assertEquals("EMPNO", employee.get("idField").asText());
        Assert.assertEquals("hr-emp", employee.at("/props/values/0").asText());
        Assert.assertEquals(MAPPER.readTree("{\"name\": \"ENAME\", \"salary\": \"SAL\", \"hired\": \"HIREDATE\"}"), employee.get("fields"));
        JsonNode department = element(provider.get("relations"), "type", "department");
        Assert.assertEquals("Field", department.get("mapping").asText());
        Assert.assertEquals("DEPTNO", department.get("targetIdField").asText());
        Assert.assertEquals("hr-emp", department.at("/props/values/0").asText());

        JsonNode ontology = MAPPER.valueToTree(s.ontology);
        JsonNode pair = element(ontology.get("relationshipTypes"), "rType", "department").at("/ePairs/0");
        Assert.assertEquals("Employee", pair.get("eTypeA").asText());
        Assert.assertEquals("Department", pair.get("eTypeB").asText());
        Assert.assertEquals(new TreeSet<>(Arrays.asList("name", "salary", "hired")),
                texts(element(ontology.get("entityTypes"), "eType", "Employee").get("properties")));
    }

    @Test
    public void testATemplateObjectPointsAtTheEntityWithThatSubjectTemplate() throws Exception {
        JsonNode s = MAPPER.valueToTree(readHr(resource("hr.ttl")));
        Assert.assertEquals("MGR", element(s.at("/indexProvider/relations"), "type", "manager").get("targetIdField").asText());
        JsonNode pair = element(s.at("/ontology/relationshipTypes"), "rType", "manager").at("/ePairs/0");
        Assert.assertEquals("Employee", pair.get("eTypeA").asText());
        Assert.assertEquals("Employee", pair.get("eTypeB").asText());
    }

    @Test
    public void testThePairPassesTheChecksAndTheEnginesRules() throws Exception {
        Suggestion s = readHr(resource("hr.ttl"));
        ValidationReport r = new DefaultMappingAssistant(MappingPlugins.installed(), hr()).validate(s.ontology, s.indexProvider, null);
        Assert.assertTrue(r.findings.toString(), r.ok);
        IndexProviderRules.validate(s.indexProvider, "0.23.0");
    }

    @Test
    public void testTheFlightsMappingInRmlIsTheHandWrittenOne() throws Exception {
        Suggestion s = read(Samples.flights(), resource("flights.ttl"));
        JsonNode got = MAPPER.valueToTree(s.indexProvider);
        JsonNode want = MAPPER.readTree(new File("../../examples/flights/event/FlightEvents-indexProvider.json"));
        Assert.assertEquals(3, got.get("entities").size());
        for (JsonNode w : want.get("entities")) {
            JsonNode g = element(got.get("entities"), "type", w.get("type").asText());
            for (String key : Arrays.asList("mapping", "partition", "idField", "fields", "props")) {
                Assert.assertEquals(w.get("type") + " " + key, w.get(key), g.get(key));
            }
        }
        Assert.assertEquals(3, got.get("relations").size());
        for (JsonNode w : want.get("relations")) {
            JsonNode g = element(got.get("relations"), "type", w.get("type").asText());
            for (String key : Arrays.asList("mapping", "partition", "targetIdField", "props", "redundant")) {
                Assert.assertEquals(w.get("type") + " " + key, w.get(key), g.get(key));
            }
        }
        ValidationReport r = new DefaultMappingAssistant(MappingPlugins.installed(), Samples.flights()).validate(s.ontology, s.indexProvider, null);
        Assert.assertTrue(r.findings.toString(), r.ok);
    }

    @Test
    public void testTheW3cPatientCaseWithAConstantRdfTypeIsImported() throws Exception {
        Suggestion s = read(new InMemoryEvidenceSource(), resource("w3c-D016a.ttl"), "Patient", "patient");
        JsonNode person = element(MAPPER.valueToTree(s.indexProvider).get("entities"), "type", "Person");
        Assert.assertEquals("ID", person.get("idField").asText());
        // ex:id reads the subject's column: it is the entity's own id
        Assert.assertEquals(MAPPER.readTree("{\"firstName\": \"FirstName\", \"lastName\": \"LastName\", \"gender\": \"Sex\"}"), person.get("fields"));
    }

    @Test
    public void testTheRmlStudentCaseWithoutItsGraphsIsImported() throws Exception {
        String mapping = resource("rml-0009b.ttl").replaceAll("rr:graph <[^>]*> ;", "");
        JsonNode s = MAPPER.valueToTree(read(new InMemoryEvidenceSource(), mapping, "student.json", "student", "sport.json", "sport"));
        Assert.assertEquals("student", element(s.at("/indexProvider/entities"), "type", "Student").at("/props/values/0").asText());
        Assert.assertEquals("Sport", element(s.at("/indexProvider/relations"), "type", "practises").get("targetIdField").asText());
        Assert.assertEquals("Name", element(s.at("/indexProvider/entities"), "type", "Sport").at("/fields/label").asText());
    }

    @Test
    public void testAPredicateMapAndSeveralPredicatesAreCombined() throws Exception {
        JsonNode s = MAPPER.valueToTree(readHr(hrWith("[ rr:predicate ex:location ;", "[ rr:predicate ex:location ; rr:predicateMap [ rr:constant ex:city ] ;")));
        JsonNode fields = element(s.at("/indexProvider/entities"), "type", "Department").get("fields");
        Assert.assertEquals("LOC", fields.get("location").asText());
        Assert.assertEquals("LOC", fields.get("city").asText());
    }

    // ---------------------------------------------------------------- types and notes

    @Test
    public void testAPropertysTypeIsItsDatatypeOrTheIndexs() throws Exception {
        Suggestion s = readHr(resource("hr.ttl"));
        JsonNode properties = MAPPER.valueToTree(s.ontology).get("properties");
        Assert.assertEquals("date", element(properties, "pType", "hired").get("type").asText());
        Assert.assertEquals("double", element(properties, "pType", "salary").get("type").asText());
        // xsd:string on an analysed field: the ontology says how it is searched
        Assert.assertEquals("text", element(properties, "pType", "name").get("type").asText());
    }

    @Test
    public void testATypeThatCantBeReadOrDiffersIsNoted() throws Exception {
        Assert.assertTrue(noted(read(new InMemoryEvidenceSource(), resource("hr.ttl"), "EMP", "hr-emp", "DEPT", "hr-dept"),
                "the type of hr-emp.SAL could not be read from the index: string is used for salary"));
        Suggestion s = readHr(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; rr:datatype xsd:integer"));
        Assert.assertTrue(s.notes.toString(), noted(s, "the property salary is long in the mapping, but hr-emp.SAL is stored as double: double is used"));
        Assert.assertEquals("double", element(MAPPER.valueToTree(s.ontology).get("properties"), "pType", "salary").get("type").asText());
    }

    @Test
    public void testIrisAndUnusedAnnotationsAreNoted() throws Exception {
        Suggestion s = readHr(resource("hr.ttl"));
        Assert.assertTrue(noted(s, "Employee is <http://example.com/ns#Employee>, read from hr-emp; its id is the value of EMPNO,"
                + " not the IRI http://data.example.com/employee/{EMPNO}"));
        Assert.assertTrue(noted(s, "salary is <http://example.com/ns#salary>"));
        Assert.assertTrue(noted(s, "department is <http://example.com/ns#department>"));
        Assert.assertTrue(noted(s, "not used: rdfs:comment"));
    }

    @Test
    public void testAFieldNamedLikeAnotherFieldsPropertyIsNoted() throws Exception {
        InMemoryEvidenceSource source = new InMemoryEvidenceSource().mapped("patient", Collections.emptyList(),
                Samples.keywords("ID", "FirstName", "LastName", "Sex", "gender"));
        Suggestion s = read(source, resource("w3c-D016a.ttl"), "Patient", "patient");
        Assert.assertTrue(s.notes.toString(), noted(s, "a document of patient without Sex shows its own field gender"));
    }

    // ---------------------------------------------------------------- published cases that are refused

    @Test
    public void testPublishedCasesOutsideTheSubsetAreRefusedByName() throws Exception {
        refused(resource("w3c-D014d.ttl"), "TriplesMap4", "rr:sqlQuery is not supported");
        refused(resource("w3c-D005a.ttl"), "\"IOUs\" can't be an index name");
        refused(resource("w3c-D007c.ttl").replace("\\\"Student\\\"", "student"), "has several columns", "its class must be one IRI");
        refused(resource("w3c-D014c.ttl"), "rr:sqlQuery is not supported", "an rdf:type read from the data is not supported");
        refused(resource("rml-0002a.ttl"), "rml:iterator \"$.students[*]\"", "\"indices\"");
        refused(resource("w3c-D016e.ttl").replace("\\\"Patient\\\"", "patient"), "data:image/png;hex,{Photo}", "the subject of no triples map");
        refused(resource("w3c-D009a.ttl").replace("\\\"Student\\\"", "student").replace("rr:tableName  \"\\\"Sport\\\"\"", "rr:tableName \"sport\""),
                "TriplesMap1>: it has no rr:class", "TriplesMap2>: it has no rr:class");
        refused(resource("w3c-D009b.ttl").replace("\\\"Student\\\"", "student").replace("rr:tableName  \"\\\"Sport\\\"\"", "rr:tableName \"sport\""),
                "rr:graph <http://example.com/graph/students> is not supported here", "rr:graph <http://example.com/graph/practise>");
    }

    // ---------------------------------------------------------------- each unsupported construct

    @Test
    public void testAStatementNothingReadsIsRefused() throws Exception {
        refused(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; rr:language \"en\""), "rr:language \"en\" is not supported here");
        refused(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; <http://semweb.mmlab.be/ns/fnml#functionValue> <#F>"), "fnml#functionValue");
        refused(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; rr:template \"{X}\""), "rr:column \"SAL\" is not supported here");
        refused(hrWith("rr:class ex:Employee ]", "rr:class ex:Employee ; rr:inverseExpression \"x\" ]"), "rr:inverseExpression");
        refused(resource("hr.ttl") + "<#Spare> rr:template \"x{Y}\" .", "Spare>: rr:template \"x{Y}\" is not supported here");
        // the same document may carry an ontology: that is not a mapping
        refused(resource("hr.ttl") + "ex:Manager rdfs:subClassOf ex:Employee .", "rdfs:subClassOf");
    }

    @Test
    public void testUnsupportedSubjectsAreRefused() throws Exception {
        refused(hrWith("rr:template \"http://data.example.com/employee/{EMPNO}\"", "rr:column \"URI\""), "a subject must be an rr:template");
        refused(hrWith("rr:class ex:Employee ]", "rr:class ex:Employee ; rr:termType rr:BlankNode ]"), "rr:BlankNode");
        refused(hrWith("employee/{EMPNO}", "employee/fixed"), "has no column");
        refused(hrWith("employee/{EMPNO}", "employee/{EMPNO}-{DEPTNO}"), "composite keys are not supported");
        refused("@prefix rr: <http://www.w3.org/ns/r2rml#> . <#A> rr:logicalTable [ rr:tableName \"a\" ] ; rr:subject <#x> .", "a constant rr:subject");
    }

    @Test
    public void testUnsupportedObjectsAndPredicatesAreRefused() throws Exception {
        refused(hrWith("rr:objectMap [ rr:column \"SAL\" ]", "rr:object \"800\""), "the constant object \"800\"");
        refused(hrWith("rr:objectMap [ rr:column \"SAL\" ]", "rr:objectMap [ rr:constant ex:x ]"), "the constant object <http://example.com/ns#x>");
        refused(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; rr:termType rr:IRI"), "rr:termType rr:IRI");
        refused(hrWith("rr:column \"SAL\"", "rr:column \"SAL\" ; rr:datatype xsd:hexBinary"), "hexBinary");
        refused(hrWith("employee/{MGR}\"", "employee/{MGR}\" ; rr:termType rr:Literal"), "rr:termType rr:Literal");
        refused(hrWith("rr:predicate ex:salary", "rr:predicateMap [ rr:column \"P\" ]"), "an rr:predicateMap must be an rr:constant");
        refused(hrWith("rr:predicate ex:salary ;", ""), "needs a predicate and an object");
    }

    @Test
    public void testUnsupportedJoinsAreRefused() throws Exception {
        refused(hrWith("rr:parent \"DEPTNO\"", "rr:parent \"DNAME\""), "the join on the parent's DNAME is not supported");
        refused(hrWith("rr:joinCondition [ rr:child \"DEPTNO\" ; rr:parent \"DEPTNO\" ]", ""), "needs an rr:joinCondition");
        refused(hrWith("rr:parentTriplesMap <#Departments>", "rr:parentTriplesMap <#Nothing>"), "Nothing> is not a triples map");
        refused(hrWith("rr:joinCondition [", "rr:joinCondition [ rr:child \"A\" ; rr:parent \"B\" ], ["), "rr:joinCondition is given 2 times");
    }

    @Test
    public void testNamesThatWouldMeanTwoThingsAreRefused() throws Exception {
        refused(hrWith("[ rr:predicate ex:location ;", "[ rr:predicate <http://other.example/name> ;"), "the name name would mean");
        refused(hrWith("rr:predicate ex:salary", "rr:predicate ex:Department"), "the name Department would mean");
        refused(hrWith("rr:predicate ex:salary", "rr:predicate ex:type"), "would hide the engine's own \"type\"");
        refused(hrWith("rr:predicate ex:salary", "rr:predicate ex:id"), "would hide the engine's own \"id\"");
        refused(hrWith("rr:predicate ex:salary", "rr:predicate ex:name"), "is mapped twice");
        refused(hrWith("rr:predicate ex:manager", "rr:predicate ex:department"), "ns#department> is mapped twice");
        refused(hrWith("rr:column \"DNAME\"", "rr:column \"DNAME\" ; rr:datatype xsd:date"), "the property name is string in one triples map and date in another");
        refused(hrWith("rr:predicate ex:salary", "rr:predicate <http://example.com/ns/%20>"), "does not end in a name");
    }

    @Test
    public void testASecondEntityOfTheSameDocumentsNeedsARelationshipToIt() throws Exception {
        String flights = resource("flights.ttl");
        refused(flights.replace("rr:predicateObjectMap [ rr:predicate ex:OperatedBy ; rr:objectMap [ rr:parentTriplesMap <#Carriers> ] ] ;", ""),
                "both make one entity of each document of " + FLIGHTS);
        // the destination airports without a city: a city would depend on how the airport is reached
        refused(flights.replace("rr:predicateObjectMap [ rr:predicate ex:city ; rr:objectMap [ rml:reference \"DestCityName\" ] ] ;", ""),
                "give different properties");
        refused(flights.replace("rr:template \"http://example.com/airport/{DestAirportID}\" ] ] ;", "rr:template \"http://example.com/airport/{Other}\" ] ] ;"),
                "has 2 triples maps");
    }

    @Test
    public void testAClassOfTwoTablesIsRefused() throws Exception {
        refused(hrWith("rr:class ex:Department", "rr:class ex:Employee"), "the class <http://example.com/ns#Employee> has 2 triples maps");
    }

    @Test
    public void testAnEntityWithoutDocumentsIsNotReachedFromAnotherTable() throws Exception {
        String bags = resource("flights.ttl") + "<#Bags> rml:logicalSource [ rml:source \"bags\" ; rml:referenceFormulation ql:JSONPath ] ;"
                + " rr:subjectMap [ rr:template \"http://example.com/bag/{tag}\" ; rr:class ex:Bag ] ;"
                + " rr:predicateObjectMap [ rr:predicate ex:lostAt ; rr:objectMap [ rr:template \"http://example.com/airport/{airport}\" ] ] .";
        refused(bags, "flights#lostAt", "no triples map says what its properties are there");
    }

    /** imports against the hr indices, and expects a refusal */
    private static void refusedOnHr(String reason, String mapping, String... indices) {
        try {
            read(hr(), mapping, indices);
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(reason));
            return;
        }
        Assert.fail("not refused; expected " + reason);
    }

    @Test
    public void testTwoTablesOrItemsOfOneIndexAreNotOneRow() throws Exception {
        refusedOnHr("both make one entity of each document of hr", resource("hr.ttl"), "EMP", "hr", "DEPT", "hr");
        refusedOnHr("both make one entity of each document of hr-", resource("hr.ttl"), "EMP", "hr-*", "DEPT", "hr-dept");
        String items = resource("rml-0009b.ttl").replaceAll("rr:graph <[^>]*> ;", "").replace("sport.json", "student.json")
                .replaceAll("(?s)rr:joinCondition \\[.*?\\]", "").replace("rr:parentTriplesMap <TriplesMap2>;", "rr:parentTriplesMap <TriplesMap2>");
        refusedOnHr("needs an rr:joinCondition", items, "student.json", "student");
    }

    @Test
    public void testOneResourceWithTwoClassesAndOneClassWithTwoTemplatesAreRefused() throws Exception {
        refused(hrWith("http://data.example.com/department/{DEPTNO}", "http://data.example.com/employee/{DEPTNO}"), "have two classes");
        refused(resource("flights.ttl").replace("airport/{DestAirportID}", "destination/{DestAirportID}"), "has two subject templates");
    }

    @Test
    public void testADatatypeOfAnotherKindThanTheFieldIsRefused() throws Exception {
        refusedOnHr("the property name is long in the mapping, but hr-dept.DNAME is stored as string",
                hrWith("rr:column \"DNAME\"", "rr:column \"DNAME\" ; rr:datatype xsd:integer"), "EMP", "hr-emp", "DEPT", "hr-dept");
    }

    @Test
    public void testAPropertyWithTwoNumberTypesGetsTheWiderOne() throws Exception {
        String mapping = hrWith("[ rr:column \"SAL\" ]", "[ rr:column \"SAL\" ; rr:datatype xsd:int ]")
                .replace("[ rr:predicate ex:location ; rr:objectMap [ rr:column \"LOC\" ] ]", "[ rr:predicate ex:salary ; rr:objectMap [ rr:column \"SUM\" ; rr:datatype xsd:long ] ]");
        Suggestion s = read(new InMemoryEvidenceSource(), mapping, "EMP", "hr-emp", "DEPT", "hr-dept");
        Assert.assertEquals("long", element(MAPPER.valueToTree(s.ontology).get("properties"), "pType", "salary").get("type").asText());
    }

    @Test
    public void testAFieldInsideANestedObjectIsRefused() throws Exception {
        Map<String, String> types = new HashMap<>();
        types.put("items", "nested");
        types.put("items.sku", "keyword");
        types.put("FlightNum", "keyword");
        InMemoryEvidenceSource source = new InMemoryEvidenceSource().mapped(FLIGHTS, Collections.emptyList(), types);
        for (String field : new String[]{"\"OriginWeather\"", "{FlightNum}", "{OriginAirportID}"}) {
            String nested = field.startsWith("{") ? "{items.sku}" : "\"items.sku\"";
            try {
                read(source, resource("flights.ttl").replace(field, nested));
                Assert.fail(field);
            } catch (IllegalArgumentException e) {
                Assert.assertTrue(e.getMessage(), e.getMessage().contains("items.sku is inside the nested object items"));
            }
        }
    }

    @Test
    public void testAnIndexOrColumnWithoutANameIsRefused() throws Exception {
        for (String index : new String[]{null, "", "_all", "a,b"}) {
            refusedOnHr("can't be an index name or pattern", resource("hr.ttl"), "EMP", index, "DEPT", "hr-dept");
        }
        refused(hrWith("employee/{EMPNO}", "employee/{}"), "names no column");
        refused(hrWith("<#Employees>", "<#Employees> a rr:Nonsense ;"), "rdf:type rr:Nonsense is not supported here");
    }

    @Test
    public void testThatDocumentsWithOneSubjectAreNotMergedIsNoted() throws Exception {
        Assert.assertTrue(noted(readHr(resource("hr.ttl")), "documents with the same EMPNO are not merged"));
    }

    // ---------------------------------------------------------------- sources, names and the request

    @Test
    public void testIndicesAreNamedOrTheTablesOwnName() throws Exception {
        String lower = resource("hr.ttl").replace("rr:tableName \"EMP\"", "rr:tableName \"hr-emp\"").replace("rr:tableName \"DEPT\"", "rr:tableName \"\\\"hr-dept\\\"\"");
        Assert.assertEquals(Arrays.asList("hr-emp", "hr-dept"), read(hr(), lower).indices);
        refused(resource("hr.ttl").replace("\"DEPT\"", "\"Dept\""), "\"Dept\" can't be an index name");
        try {
            read(hr(), lower, "DEPT", "hr-dept");
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\"indices\" names DEPT, which is no table"));
        }
    }

    @Test
    public void testRmlSourcesOtherThanPlainJsonAreRefused() throws Exception {
        String flights = resource("flights.ttl");
        refused(flights.replace("ql:JSONPath", "ql:CSV"), "only ql:JSONPath");
        refused(flights.replace("\"OriginCityName\"", "\"cities[0]\""), "the reference \"cities[0]\" is not a plain path");
        refused(flights.replace("http://semweb.mmlab.be/ns/rml#", "http://w3id.org/rml/"), "the vocabulary http://w3id.org/rml/ is not supported");
        refused(flights.replace("rml:source \"" + FLIGHTS + "\"", "rml:source [ a <#Database> ]"), "rml:source must be a text");
    }

    @Test
    public void testAJsonPathReferenceReadsANestedField() throws Exception {
        JsonNode s = MAPPER.valueToTree(read(new InMemoryEvidenceSource(), resource("flights.ttl").replace("\"AvgTicketPrice\"", "\"$.ticket.price\"")));
        Assert.assertEquals("ticket.price", element(s.at("/indexProvider/entities"), "type", "Flight").at("/fields/price").asText());
    }

    @Test
    public void testAnEmptyOrBrokenDocumentIsRefused() {
        refused("", "the document has no triples map");
        refused("<#A> rr:", "not valid Turtle");
        try {
            new R2rmlImporter(new InMemoryEvidenceSource()).read(new R2rmlRequest());
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\"ontology\""));
        }
    }
}
