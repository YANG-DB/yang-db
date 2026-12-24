/* The Offshore Leaks example page's data (showcase S6): ontology, index layout, documents, queries. Written by
   examples/icij/page_data.py from the generator (icij_data.py, fixed seed) and the queries' oracle
   (icij_queries.py): every count and answer below is computed from the generated rows. The samples are generated
   rows in the loader's document layout, not read back from an engine. The Docker e2e (doc_queries.py icij_check)
   runs every query against an engine and compares it with the same oracle; docker/e2e/record_example_pages.py records
   the results into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "icij",
 "ontology": "Offshore",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Entity": 90,
  "Officer": 90
 },
 "start": "Entity",
 "countNote": "A relationship is counted once (it is stored as two documents, one per direction).",
 "entities": [
  {
   "type": "Officer",
   "color": "c2",
   "x": 230,
   "y": 150,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "countries",
     "string"
    ],
    [
     "countryCodes",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "officer"
   ],
   "partition": "static",
   "nested": [],
   "docs": 348,
   "sample": {
    "id": "O-ALDER",
    "type": "Officer",
    "name": "Alder Voss",
    "countries": "British Virgin Islands",
    "countryCodes": "VGB",
    "sourceId": "Generated B"
   },
   "about": "A person or company that appears as a director, shareholder or the like. <code>O-ALDER</code> (Alder Voss) is the planted person; all names are made up from short lists."
  },
  {
   "type": "Entity",
   "color": "c1",
   "x": 520,
   "y": 330,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "jurisdiction",
     "string"
    ],
    [
     "jurisdictionDescription",
     "string"
    ],
    [
     "companyType",
     "string"
    ],
    [
     "status",
     "string"
    ],
    [
     "incorporationDate",
     "date"
    ],
    [
     "countryCodes",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "entity"
   ],
   "partition": "static",
   "nested": [],
   "docs": 539,
   "sample": {
    "id": "E-ORION",
    "type": "Entity",
    "name": "Orion Maritime Holdings Ltd.",
    "jurisdiction": "BVI",
    "jurisdictionDescription": "British Virgin Islands",
    "companyType": "Business Company",
    "status": "Active",
    "incorporationDate": "2009-01-11",
    "countryCodes": "VGB",
    "sourceId": "Generated B"
   },
   "about": "An offshore company or similar record, with its jurisdiction, status and incorporation date (blank when unknown, as in the real files). Planted ones have readable ids: <code>E-ORION</code> and its copies <code>E-ORION-2</code>…, the nominee company <code>E-HUB</code>."
  },
  {
   "type": "Intermediary",
   "color": "c3",
   "x": 230,
   "y": 480,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "status",
     "string"
    ],
    [
     "countryCodes",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "intermediary"
   ],
   "partition": "static",
   "nested": [],
   "docs": 25,
   "sample": {
    "id": "I-HARBOUR",
    "type": "Intermediary",
    "name": "Harbour Lane Trustees",
    "status": "Active",
    "countryCodes": "BHS",
    "sourceId": "Generated A"
   },
   "about": "A firm that set companies up: <code>I-HARBOUR</code> serves several of the planted person's companies."
  },
  {
   "type": "Address",
   "color": "c4",
   "x": 820,
   "y": 150,
   "label": "address",
   "props": [
    [
     "address",
     "text"
    ],
    [
     "countryCodes",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "address"
   ],
   "partition": "static",
   "nested": [],
   "docs": 111,
   "sample": {
    "id": "AD-MASS",
    "type": "Address",
    "address": "1 Registry Square, British Virgin Islands",
    "countryCodes": "VGB",
    "sourceId": "Generated B"
   },
   "about": "A registered address. <code>AD-MASS</code> is shared by thirty companies."
  },
  {
   "type": "Other",
   "color": "c5",
   "x": 820,
   "y": 480,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "otherType",
     "string"
    ],
    [
     "jurisdiction",
     "string"
    ],
    [
     "countryCodes",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "other"
   ],
   "partition": "static",
   "nested": [],
   "docs": 12,
   "sample": {
    "id": "OT001",
    "type": "Other",
    "name": "River Family Trust",
    "otherType": "Trust",
    "jurisdiction": "PAN",
    "countryCodes": "PAN",
    "sourceId": "Generated A"
   },
   "about": "A record of some other kind (here a family trust)."
  }
 ],
 "relations": [
  {
   "type": "OfficerOf",
   "pairs": [
    [
     "Officer",
     "Entity"
    ],
    [
     "Officer",
     "Other"
    ],
    [
     "Intermediary",
     "Entity"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "status",
     "string"
    ],
    [
     "startDate",
     "date"
    ],
    [
     "endDate",
     "date"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "officerof"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 1102,
   "count": 551,
   "sample": {
    "id": "OO00524",
    "type": "OfficerOf",
    "direction": "out",
    "link": "director of",
    "status": "Active",
    "startDate": "2010-08-10",
    "endDate": "",
    "sourceId": "Generated A",
    "entityA": {
     "id": "O-ALDER",
     "type": "Officer"
    },
    "entityB": {
     "id": "E-ORION",
     "type": "Entity"
    }
   },
   "about": "An officer (or intermediary) of a company: the kind of role in <code>link</code>, status, start and end date, and the record's source."
  },
  {
   "type": "IntermediaryOf",
   "pairs": [
    [
     "Intermediary",
     "Entity"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "status",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "intermediaryof"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 574,
   "count": 287,
   "sample": {
    "id": "IO00264",
    "type": "IntermediaryOf",
    "direction": "out",
    "link": "intermediary of",
    "status": "Active",
    "sourceId": "Generated A",
    "entityA": {
     "id": "I-HARBOUR",
     "type": "Intermediary"
    },
    "entityB": {
     "id": "E-ORION",
     "type": "Entity"
    }
   },
   "about": "An intermediary that set up a company."
  },
  {
   "type": "RegisteredAddress",
   "pairs": [
    [
     "Entity",
     "Address"
    ],
    [
     "Officer",
     "Address"
    ],
    [
     "Intermediary",
     "Address"
    ],
    [
     "Other",
     "Address"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "registeredaddress"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 956,
   "count": 478,
   "sample": {
    "id": "RA00449",
    "type": "RegisteredAddress",
    "direction": "out",
    "link": "registered address",
    "sourceId": "Generated A",
    "entityA": {
     "id": "E-ORION",
     "type": "Entity"
    },
    "entityB": {
     "id": "AD-MASS",
     "type": "Address"
    }
   },
   "about": "The address a company, officer, intermediary or other record is registered at."
  },
  {
   "type": "ConnectedTo",
   "pairs": [
    [
     "Other",
     "Entity"
    ],
    [
     "Officer",
     "Entity"
    ],
    [
     "Intermediary",
     "Entity"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "connectedto"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 24,
   "count": 12,
   "sample": {
    "id": "CT00001",
    "type": "ConnectedTo",
    "direction": "out",
    "link": "connected to",
    "sourceId": "Generated A",
    "entityA": {
     "id": "OT001",
     "type": "Other"
    },
    "entityB": {
     "id": "E0052",
     "type": "Entity"
    }
   },
   "about": "A record connected to a company in some other way."
  },
  {
   "type": "SameNameAs",
   "pairs": [
    [
     "Officer",
     "Officer"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "samenameas"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 36,
   "count": 18,
   "sample": {
    "id": "SN00001",
    "type": "SameNameAs",
    "direction": "out",
    "link": "same name as",
    "sourceId": "Generated A",
    "entityA": {
     "id": "O0303",
     "type": "Officer"
    },
    "entityB": {
     "id": "O0278",
     "type": "Officer"
    }
   },
   "about": "Two officer records ICIJ's matching judged to have the same name."
  },
  {
   "type": "SameCompanyAs",
   "pairs": [
    [
     "Entity",
     "Entity"
    ]
   ],
   "props": [
    [
     "link",
     "string"
    ],
    [
     "sourceId",
     "string"
    ]
   ],
   "index": [
    "samecompanyas"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 1240,
   "count": 620,
   "sample": {
    "id": "SC00001",
    "type": "SameCompanyAs",
    "direction": "out",
    "link": "same company as",
    "sourceId": "Generated A",
    "entityA": {
     "id": "E0011",
     "type": "Entity"
    },
    "entityB": {
     "id": "E0378",
     "type": "Entity"
    }
   },
   "about": "Two company records judged to be the same company. Chains of these links are the paths of S8 to S12."
  }
 ],
 "queries": [
  {
   "id": "S1",
   "group": "Start here",
   "title": "The companies one person stands behind",
   "cypher": "MATCH (o:Officer {id: 'O-ALDER'})-[r:OfficerOf]->(e:Entity) RETURN *",
   "about": "One hop from a fixed officer, the planted person with companies in three jurisdictions. Answer on the generated data: 3 Entity, 1 Officer, 3 relationships."
  },
  {
   "id": "S2",
   "group": "Start here",
   "title": "An agent's clients in one jurisdiction",
   "cypher": "MATCH (i:Intermediary {id: 'I-HARBOUR'})-[r:IntermediaryOf]->(e:Entity {jurisdiction: 'PAN'}) RETURN *",
   "about": "A filter on the company's own property after the hop: the agent serves companies in every jurisdiction, eight of them in Panama. Answer on the generated data: 8 Entity, 1 Intermediary, 8 relationships."
  },
  {
   "id": "S3",
   "group": "Shared records",
   "title": "Companies registered at the same address",
   "cypher": "MATCH (e:Entity {id: 'E-ORION'})-[a:RegisteredAddress]->(ad:Address)<-[b:RegisteredAddress]-(o:Entity) RETURN *",
   "about": "Two hops through an address: <code>E-ORION</code> is one of thirty companies at the registered-agent address; a row never uses one relationship twice, so the company is not its own neighbour. Answer on the generated data: 1 Address, 30 Entity, 30 relationships."
  },
  {
   "id": "S4",
   "group": "Shared records",
   "title": "Who else is an officer of her companies",
   "cypher": "MATCH (o:Officer {id: 'O-ALDER'})-[a:OfficerOf]->(e:Entity)<-[b:OfficerOf]-(p:Officer) RETURN *",
   "about": "Two hops through a company to its other officers: the two planted co-officers, and the person herself as the start. Answer on the generated data: 3 Entity, 3 Officer, 6 relationships."
  },
  {
   "id": "S5",
   "group": "Shared records",
   "title": "The agent behind a person's companies",
   "cypher": "MATCH (o:Officer {id: 'O-ALDER'})-[a:OfficerOf]->(e:Entity)<-[b:IntermediaryOf]-(i:Intermediary) RETURN *",
   "about": "Two hops through a company to the intermediary behind it: two of her companies have the same agent. Answer on the generated data: 2 Entity, 1 Intermediary, 1 Officer, 4 relationships."
  },
  {
   "id": "S6",
   "group": "Across jurisdictions",
   "title": "Officers behind a company in the BVI and one in Panama",
   "cypher": "MATCH (e1:Entity {jurisdiction: 'BVI'})<-[a:OfficerOf]-(o:Officer)-[b:OfficerOf]->(e2:Entity {jurisdiction: 'PAN'}) RETURN *",
   "about": "Two hops through an officer: companies filtered by jurisdiction at both ends. The background data has some officers like this too, so the answer is larger than the six planted ones. Answer on the generated data: 76 Entity, 42 Officer, 91 relationships."
  },
  {
   "id": "S7",
   "group": "Fuzzy names",
   "title": "Start from a misspelled name, then follow the officer to the companies",
   "cypher": "MATCH (o:Officer)-[r:OfficerOf]->(e:Entity) WHERE search.fuzzy(o.name, 'voss') RETURN *",
   "about": "<code>search.fuzzy</code> picks the officers whose name has a word within one edit of <em>voss</em> (<em>vos</em>, <em>vosse</em>, <em>boss</em>); <em>fosse</em> and <em>vossen</em> are two edits away and stay out. The matched officers are the start of the hop. Answer on the generated data: 9 Entity, 4 Officer, 9 relationships."
  },
  {
   "id": "S8",
   "group": "Paths",
   "title": "Companies related to Orion within three links",
   "cypher": "MATCH (e:Entity {id: 'E-ORION'})-[:SameCompanyAs*1..3]-(f:Entity) RETURN *",
   "about": "Undirected: each link is followed from either end, to a depth of three. Orion's copies form a chain, a branch and a triangle, so some companies are reached by more than one path. Answer on the generated data: 10 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or <code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "S9",
   "group": "Paths",
   "title": "A chain of same-company links from one leak only, in one direction",
   "cypher": "MATCH (e:Entity {id: 'E-ORION'})-[:SameCompanyAs*1..4 {sourceId: 'Generated A'}]->(f:Entity) RETURN *",
   "about": "Directed, with an inline filter that holds on every link of the path: the one link from the other source cuts the chain. Answer on the generated data: 7 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or <code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "S10",
   "group": "Paths",
   "title": "Officer records that may be one person, up to three links away",
   "cypher": "MATCH (o:Officer {id: 'O-ALDER'})-[:SameNameAs*1..3]-(p:Officer) RETURN *",
   "about": "The same variable-length step on officers: the chain of three same-name links and a branch. Answer on the generated data: 4 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or <code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "S11",
   "group": "Paths",
   "title": "From a person's companies to the copies of those companies",
   "cypher": "MATCH (o:Officer {id: 'O-ALDER'})-[r:OfficerOf]->(e:Entity)-[:SameCompanyAs*1..2]-(f:Entity) RETURN *",
   "about": "A fixed hop to the person's companies, then a variable-length one from each: only Orion has copies. Answer on the generated data: 5 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or <code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "S12",
   "group": "Budgets",
   "title": "Everything two links from the nominee company",
   "cypher": "MATCH (h:Entity {id: 'E-HUB'})-[:SameCompanyAs*1..2]-(x:Entity) RETURN *",
   "about": "A high-degree start: the traversal budgets are made for this. See the budget section below for the same company with a lower <code>maxPaths</code>. Answer on the generated data: 1050 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or <code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. The paths a level holds count toward <code>maxPaths</code>."
  }
 ]
};
