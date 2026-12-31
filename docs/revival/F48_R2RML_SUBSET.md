# F48: the subset of R2RML and RML that YANG-DB imports

Status: first slice (for 0.23.0). An [R2RML](https://www.w3.org/TR/r2rml/) or [RML](https://rml.io/specs/rml/) mapping becomes an
ontology and an [index provider](../info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)
(the `Event`, `Derived` and `Field` kinds of F21), and a page of a graph can be read as RDF (N-Triples).

**The rule:** a construct is either mapped with the meaning the specification gives it, or the import is refused with
a message naming it. Every statement of the mapping document that the importer does not read is a refusal. The two
annotations `rdfs:label` and `rdfs:comment` on the mapping's own nodes carry no meaning for the data, so they are
listed in the answer's `notes` instead.

## Using it

`POST /fuse/mapping/r2rml` ([OpenAPI](../spec/mapping/openapi.yaml)) takes the mapping as Turtle:

```json
{"ontology": "Hr", "mapping": "@prefix rr: ...", "indices": {"EMP": "hr-emp", "DEPT": "hr-dept"}}
```

It registers nothing. The answer has the format of `POST /fuse/mapping/suggest`: `ontology`, `indexProvider` and
`notes`. Read the notes, then send the pair to `POST /fuse/mapping/validate` (are the fields there, are the ids
unique keywords) and `POST /fuse/mapping/register`. A refusal is a 400 that lists every problem found.

`indices` says which index (or pattern) holds a table's rows or a source's items. Without an entry the table's name is
used as it is written, if it can be an index name (OpenSearch index names are lower case).

## What maps today

| R2RML / RML | YANG-DB |
|---|---|
| `rr:logicalTable [ rr:tableName "EMP" ]` | the index: one document per row |
| `rml:logicalSource [ rml:source "x"; rml:referenceFormulation ql:JSONPath; rml:iterator "$" ]` | the index: one document per item. An iterator other than `$` (`$.students[*]`) says where the items are in a file. It is accepted only with an `indices` entry for the source, by which the caller says the index holds one document per item |
| `rr:subjectMap` / `rr:template "http://…/employee/{EMPNO}"`, one column | the entity's id is the column's value (`7369`), not the IRI |
| `rr:class ex:Employee`, or `rr:predicate rdf:type; rr:object ex:Employee` | the entity type `Employee`: the IRI's last segment |
| `rr:predicate` / `rr:predicateMap [ rr:constant ]` | the property's or relationship type's name: the IRI's last segment. Several predicates and object maps in one predicate-object map are combined, as in R2RML |
| `rr:objectMap [ rr:column "ENAME" ]`, `[ rml:reference "address.city" ]` | a property read from that field |
| `rr:datatype xsd:…` | the property's type (below) |
| `rr:objectMap [ rr:parentTriplesMap <P>; rr:joinCondition [ rr:child "DEPTNO"; rr:parent "DEPTNO" ] ]` | a `Field` relationship. The parent column must be the parent's subject column |
| `rr:parentTriplesMap` without a join, on the same table | a `Field` relationship to an entity stored in the same documents |
| `rr:objectMap [ rr:template "http://…/department/{DEPTNO}" ]` | a `Field` relationship, when the template is the subject template of a triples map (the column may differ) |

**Several triples maps over one table.** R2RML allows them, and OpenSearch documents often hold several entities (a
flight with its two airports). One triples map per index is the `Event` entity, one vertex per document. Another one
becomes a `Derived` entity when a relationship of the first points at its subject column in the same table and it has
no relationship of its own. A class may have several such maps (origin and destination airport) if they give the same
properties and the same subject template. Anything else is refused, also when two tables, or two iterators of one
source, are given the same index.

**Rows with the same subject** are one resource in R2RML. Here each document of an `Event` entity is a vertex, so the
subject's column must be unique. A note says so, and `validate` checks it.

**Column names.** `"\"ENAME\""` (a delimited SQL identifier) is the field `ENAME`. An undelimited name is used as it is
written: OpenSearch field names are case-sensitive and have no SQL folding. An RML reference is a plain path
(`name`, `$.address.city`).

**Datatypes.** Without `rr:datatype`, the type is the index's own field type, as R2RML takes the SQL column's type. If
the index can't be read, it is `string`, with a note.

| `rr:datatype` | Ontology type |
|---|---|
| `xsd:string`, `xsd:boolean` | `string` |
| `xsd:int`, `xsd:short`, `xsd:byte`, `xsd:unsignedShort`, `xsd:unsignedByte` | `int` |
| `xsd:long`, `xsd:unsignedInt`, `xsd:integer` and the integers derived from it, except `xsd:unsignedLong` | `long` |
| `xsd:float` | `float` |
| `xsd:double`, `xsd:decimal` | `double` |
| `xsd:date`, `xsd:dateTime` | `date` |

The importer does not convert values. A datatype of another kind than the index's field (a number on a keyword field) is
refused. Between number types the wider one is used, with a note. `xsd:string` on an
analysed (`text`) field gives the type `text`, which says how it is searched.

## What is refused

| Construct | Why |
|---|---|
| `rr:sqlQuery`, `rr:sqlVersion` | the engine does not run SQL. Index the query's result, or map the table |
| a subject or object template with several columns, `rr:joinCondition` twice | composite keys: `idTemplate` is reserved for F51.2 |
| a join on a parent column that is not the parent's subject column | a relationship is followed by the target's id |
| `rr:column`, `rml:reference` or `rr:constant` as a subject, `rr:termType rr:BlankNode` | see "Not decided" |
| an object with `rr:termType rr:IRI` on a column, or a template that is no subject template | the target would be an entity of no known type |
| `rr:constant` / `rr:object` values, `rr:termType rr:Literal` on a template | the engine reads stored values, it does not compute them |
| a predicate from a column or a template | relationship and property types are fixed in the ontology |
| `rr:graph`, `rr:graphMap` | there are no named graphs |
| `rr:language` | literals have no language tag |
| `rr:inverseExpression`, `rr:defaultGraph`, and any other term the table above does not list, FnO functions included | unread terms are never dropped |
| no class, or several classes, on a triples map | see "Not decided" |
| the same subject template with two classes, or a class with two subject templates | in R2RML one IRI is one resource; here an entity has one type, and its id leaves out the template |
| a field inside an OpenSearch `nested` object | plain searches don't see it |
| two different IRIs with the same last segment, a name used for a property and a relationship, a property that is a text in one triples map and a number or a date in another | the ontology has one namespace of short names |
| the same predicate twice: on one entity as a property, or anywhere as a relationship | a relationship type has one target field |
| a property named `type`, or `id` from another column than the subject's | the engine's own names |
| CSV, XPath and database sources of RML, the 2023 vocabulary `http://w3id.org/rml/` | not supported yet |

## RDF export

`GET /fuse/query/{id}/cursor/{cursorId}/page/{pageId}/format/NTRIPLES/data`, on a `graph` or `graphHierarchy` cursor,
writes the page as [N-Triples](https://www.w3.org/TR/n-triples/), next to the `XML` (GraphML) that was there:

- an entity is `<http://yangdb.org/{type}/{id}>` with an `rdf:type`; types, properties and relationships are
  `<http://yangdb.org/{name}>`. A name with `://` is an IRI already (an ontology imported from OWL), and is used as it is;
- values keep the type they have in the JSON page (`xsd:string`, `xsd:int`, `xsd:long`, `xsd:float`, `xsd:double`,
  `xsd:boolean`), so a date is a string. A list is one triple per value, null is no triple, an object is its JSON text;
- a relationship is one triple. Both its ends must be on the page, or the export is refused (400). If it has properties,
  an `rdf:Statement` that names the relationship carries them;
- it is one page, not a `materialize` of the whole graph. Page through a query for more.

## Not decided

For the owner, with a recommendation. Two rows say what this slice does until it is decided; the rest is not built.

| Question | Recommendation |
|---|---|
| Names: `Employee`, or the whole IRI as the OWL import does? | Built as the short name, since Cypher needs it. Revisit with F45, where SPARQL needs the IRI |
| Where the IRIs (class, predicate, subject template) are kept. Today they are in `notes` only, so an export writes `http://yangdb.org/…` and not the mapping's own IRIs | A new optional `iri` on the ontology's types and properties, and the subject template on the entity. It changes the ontology format, so it needs a decision |
| A triples map without a class (common in the W3C and RML test suites) | Keep refusing. Naming a type after the triples map would invent data the mapping does not state |
| Several classes on one triples map | `parentType` from F47 when the caller says which one is the most specific |
| A whole IRI stored in a column as subject or reference | Accept it with the IRI as the id, once an example needs it |
| Relationship properties in the export: `rdf:Statement` or RDF-star | Built as `rdf:Statement`, which every RDF 1.1 tool reads |
| Export of a whole ontology, and Turtle | A streaming export through a scrolling cursor, after F45 settles content negotiation |
| Export of a YANG-DB mapping as R2RML | After the `iri` decision |
