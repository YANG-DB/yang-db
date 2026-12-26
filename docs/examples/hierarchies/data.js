/* The class hierarchies (F47) example page's data: the Dragons ontology plus an Animal class above Dragon and Horse, registered as
   its own ontology DragonsAnimals over the same indices (docker/e2e/register_animals.py). docker/e2e/record_example_pages.py checks
   every query against a live engine, compares each class query with the same query for each subtype, and records the
   results into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "hierarchies",
 "ontology": "DragonsAnimals",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Person": -150,
  "Dragon": -45
 },
 "start": "Animal",
 "setup": "python3 docker/e2e/register_animals.py",
 "entities": [
  {
   "type": "Person",
   "color": "c1",
   "x": 300,
   "y": 300,
   "label": "name",
   "props": [
    [
     "firstName",
     "text"
    ],
    [
     "lastName",
     "text"
    ],
    [
     "gender",
     "string"
    ],
    [
     "birthDate",
     "date"
    ],
    [
     "deathDate",
     "string"
    ],
    [
     "height",
     "int"
    ],
    [
     "name",
     "text"
    ],
    [
     "profession",
     "Profession"
    ]
   ],
   "index": [
    "person"
   ],
   "partition": "static",
   "nested": [],
   "docs": 100,
   "sample": {
    "id": "5",
    "type": "Person",
    "birthDate": "1911-05-25 19:21:27.849",
    "deathDate": "485894527849",
    "firstName": "Nikita",
    "gender": "FEMALE",
    "height": "172",
    "lastName": "VonRueden",
    "name": "Nikita VonRueden"
   },
   "about": "The people of the world, with a name, gender, height, and birth and death dates."
  },
  {
   "type": "Horse",
   "color": "c5",
   "x": 540,
   "y": 505,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "weight",
     "int"
    ],
    [
     "maxSpeed",
     "int"
    ],
    [
     "distance",
     "int"
    ]
   ],
   "index": [
    "horse"
   ],
   "partition": "static",
   "nested": [],
   "docs": 500,
   "sample": {
    "id": "100",
    "type": "Horse",
    "distance": "46",
    "maxSpeed": "22",
    "name": "Sam Black Bernarr",
    "weight": "171"
   },
   "about": "Horses, with their weight, top speed and the distance they can cover. A kind of <code>Animal</code> (<code>parentType: [\"Animal\"]</code>)."
  },
  {
   "type": "Dragon",
   "color": "c2",
   "x": 720,
   "y": 175,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "birthDate",
     "date"
    ],
    [
     "power",
     "int"
    ],
    [
     "gender",
     "string"
    ],
    [
     "color",
     "string"
    ]
   ],
   "index": [
    "dragon"
   ],
   "partition": "static",
   "nested": [],
   "docs": 1000,
   "sample": {
    "id": "100",
    "type": "Dragon",
    "birthDate": "1968-10-03 08:52:15.000",
    "color": "WHITE",
    "gender": "MALE",
    "name": "Bernard Essovius",
    "power": "29"
   },
   "about": "Dragons, each with a color, a gender and a power. A kind of <code>Animal</code> (<code>parentType: [\"Animal\"]</code>)."
  },
  {
   "type": "Kingdom",
   "color": "c3",
   "x": 880,
   "y": 440,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "king",
     "text"
    ],
    [
     "queen",
     "text"
    ],
    [
     "independenceDay",
     "string"
    ],
    [
     "funds",
     "float"
    ]
   ],
   "index": [
    "kingdom"
   ],
   "partition": "static",
   "nested": [],
   "docs": 8,
   "sample": {
    "id": "5",
    "type": "Kingdom",
    "funds": "2696502.0",
    "independenceDay": "-1950740059682",
    "king": "King Clay Beier",
    "name": "Old Valyria",
    "queen": "Queen Katlyn Hessel"
   },
   "about": "The kingdoms, with their king, queen, independence day and funds."
  },
  {
   "type": "Animal",
   "color": "c5",
   "x": 560,
   "y": 330,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ]
   ],
   "index": [],
   "partition": "static",
   "nested": [],
   "docs": null,
   "sample": null,
   "subtypes": [
    "Dragon",
    "Horse"
   ],
   "about": "A class: the Dragons ontology plus <code>Animal</code>, which has no index and no documents of its own. <code>Dragon</code> and <code>Horse</code> list it as their <code>parentType</code>, so a query for an <code>Animal</code> finds both."
  }
 ],
 "relations": [
  {
   "type": "Own",
   "pairs": [
    [
     "Person",
     "Dragon"
    ],
    [
     "Person",
     "Horse"
    ]
   ],
   "props": [
    [
     "startDate",
     "date"
    ],
    [
     "endDate",
     "date"
    ]
   ],
   "index": [
    "own"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [
    [
     "firstName",
     [
      "entityA"
     ]
    ],
    [
     "name",
     [
      "entityA",
      "entityB"
     ]
    ]
   ],
   "time": null,
   "docs": 2924,
   "count": 1462,
   "sample": {
    "id": "dragon_0_180",
    "type": "Own",
    "direction": "out",
    "endDate": "1956-04-01 03:03:19.496",
    "startDate": "1923-12-03 05:03:04.817",
    "entityA": {
     "id": "180",
     "type": "Person"
    },
    "entityB": {
     "id": "0",
     "type": "Dragon"
    }
   },
   "about": "A person owns a dragon or a horse. The ontology lists both pairs, <code>Person → Dragon</code> and <code>Person → Horse</code>: relationships are not inherited, so there is no <code>Person → Animal</code> pair."
  },
  {
   "type": "Fire",
   "pairs": [
    [
     "Dragon",
     "Dragon"
    ]
   ],
   "props": [
    [
     "date",
     "date"
    ],
    [
     "temperature",
     "int"
    ]
   ],
   "index": [
    "idx_fire_500",
    "idx_fire_1000",
    "idx_fire_1500",
    "idx_fire_2000"
   ],
   "partition": "time",
   "symmetric": true,
   "redundant": [
    [
     "name",
     [
      "entityA",
      "entityB"
     ]
    ],
    [
     "color",
     [
      "entityA",
      "entityB"
     ]
    ]
   ],
   "time": {
    "partition.field": "date",
    "date.format": "yyyy"
   },
   "docs": 23006,
   "count": 11503,
   "sample": {
    "id": "0_128_2",
    "type": "Fire",
    "direction": "out",
    "date": "1922-07-15 08:41:42.731",
    "temperature": "687",
    "entityA": {
     "id": "0",
     "type": "Dragon"
    },
    "entityB": {
     "id": "128",
     "type": "Dragon"
    }
   },
   "about": "A dragon breathes fire on another dragon, on a date, at a temperature.",
   "physicalNote": "Every fire in the tutorial dates from the 20th century, so all of them land in <code>idx_fire_2000</code> and the other partitions stay empty. The tutorial's CSV files don't fill in the redundant fields.",
   "partitions": [
    [
     "idx_fire_500",
     0,
     "up to year 500"
    ],
    [
     "idx_fire_1000",
     0,
     "501–1000"
    ],
    [
     "idx_fire_1500",
     0,
     "1001–1500"
    ],
    [
     "idx_fire_2000",
     23006,
     "1501–2000"
    ]
   ]
  },
  {
   "type": "OriginatedIn",
   "pairs": [
    [
     "Dragon",
     "Kingdom"
    ],
    [
     "Horse",
     "Kingdom"
    ]
   ],
   "props": [
    [
     "startDate",
     "date"
    ]
   ],
   "index": [
    "originatedin"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 3000,
   "count": 1500,
   "sample": {
    "id": "dragon_0_0",
    "type": "OriginatedIn",
    "direction": "out",
    "startDate": "1958-02-25 08:51:48.432",
    "entityA": {
     "id": "0",
     "type": "Dragon"
    },
    "entityB": {
     "id": "0",
     "type": "Kingdom"
    }
   },
   "about": "The kingdom a dragon or a horse comes from (people also have one, left out here)."
  }
 ],
 "queries": [
  {
   "id": "H1",
   "group": "One class",
   "title": "All animals",
   "cypher": "MATCH (a:Animal) RETURN *",
   "about": "Every <code>Animal</code>. The ontology has no <code>Animal</code> documents: the query reads the <code>Dragon</code> and <code>Horse</code> ones, and each row keeps its stored type.",
   "physical": "One search over the <code>dragon</code> and <code>horse</code> indices.",
   "twins": [
    "Dragon",
    "Horse"
   ]
  },
  {
   "id": "H2",
   "group": "One class",
   "title": "Animals whose name starts with A",
   "cypher": "MATCH (a:Animal) WHERE a.name STARTS WITH 'A' RETURN *",
   "about": "A condition on a property of the class applies to every subtype. <code>name</code> is a property of <code>Animal</code>, <code>Dragon</code> and <code>Horse</code>.",
   "physical": "A prefix search on the exact <code>name.keyword</code> field of both indices.",
   "twins": [
    "Dragon",
    "Horse"
   ]
  },
  {
   "id": "H3",
   "group": "Along a relationship",
   "title": "Who owns an animal",
   "cypher": "MATCH (p:Person)-[o:Own]->(a:Animal) RETURN *",
   "about": "A hop that ends at a class. <code>Own</code> connects a person to a dragon and to a horse, so owners of both kinds come back, and the animals stay <code>Dragon</code> or <code>Horse</code> rows.",
   "physical": "The planner starts at the owned side or the person side, as for one type; the animal vertices are read from both indices.",
   "twins": [
    "Dragon",
    "Horse"
   ]
  },
  {
   "id": "H4",
   "group": "Along a relationship",
   "title": "Where animals come from",
   "cypher": "MATCH (a:Animal)-[o:OriginatedIn]->(k:Kingdom) RETURN *",
   "about": "The class at the start of a hop. <code>OriginatedIn</code> has a pair for <code>Dragon → Kingdom</code> and one for <code>Horse → Kingdom</code>.",
   "physical": "The start of the pattern reads the animal indices; each hop then reads the kingdoms.",
   "twins": [
    "Dragon",
    "Horse"
   ]
  },
  {
   "id": "H5",
   "group": "Along a relationship",
   "title": "Owner, dragon, victim, kingdom",
   "cypher": "MATCH (p:Person)-[o:Own]->(a:Animal)-[f:Fire]->(b:Animal)-[i:OriginatedIn]->(k:Kingdom) RETURN *",
   "about": "A chain of three hops through two classes. Only dragons can breathe fire, so the engine leaves <code>Horse</code> out of both animal nodes: they are <code>Dragon</code> rows.",
   "physical": "Relationships narrow a class to the subtypes they can connect (by the ontology's pairs): the start search does not read the <code>horse</code> index.",
   "twins": [
    "Dragon"
   ]
  },
  {
   "id": "H6",
   "group": "Along a relationship",
   "title": "Fire up to two hops from one dragon",
   "cypher": "MATCH (a:Animal)-[:Fire*1..2]->(b:Animal) WHERE a.name = 'Delfina Balerion' RETURN *",
   "about": "A variable-length path whose two ends are classes. Both ends expand to their subtypes (here only <code>Dragon</code>, for the same reason as above), and the nodes in between are not typed by the query.",
   "physical": "The start is the one dragon with that name; the engine follows <code>Fire</code> one and two hops.",
   "twins": [
    "Dragon"
   ]
  }
 ],
 "refusals": [
  {
   "id": "X1",
   "title": "A cycle in the hierarchy",
   "cycle": true,
   "cypher": "MATCH (d:Dragon) RETURN *",
   "about": "The same ontology with <code>Animal</code> declared a kind of <code>Dragon</code>, which is a kind of <code>Animal</code>. A query for a type in the cycle is refused with HTTP 400, and the message names the cycle. Queries for types outside it still run, and an ontology that already holds a cycle still loads: the check is at query time.",
   "expect": "cycle"
  },
  {
   "id": "X2",
   "title": "An undirected hop from a class",
   "cypher": "MATCH (k:Kingdom)-[o:OriginatedIn]-(a:Animal) RETURN *",
   "about": "The same pattern as H4, written undirected. The engine's validator refuses it, with the message below. The answer is HTTP 400 (before the fix of Q80 it was 500), and the message names the relationship, the types that don&#39;t fit and the node. The directed form (H4) works. This case is not in the design note&#39;s list of refused queries, which names an undirected relationship between two different subtypes; it was found while recording this page.",
   "expect": "Ontology doesn't Allow"
  }
 ]
};
