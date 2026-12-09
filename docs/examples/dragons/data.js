/* The Dragons example page's data: ontology, index layout, stored documents, queries and the projection walkthrough.
   Facts (types, properties, index names, document counts, samples) come from distribution/resources/assembly/Dragons (Dragons.json, DragonsIndexProvider.conf) and from the indices of an engine
   with the data loaded; docker/e2e/record_example_pages.py checks every query against a live engine and records its
   result into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "dragons",
 "ontology": "Dragons",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Person": -150,
  "Dragon": -45
 },
 "start": "Person",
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
   "nested": [
    "Profession"
   ],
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
   "type": "Profession",
   "color": "c6",
   "x": 95,
   "y": 480,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "experience",
     "string"
    ],
    [
     "certification",
     "string"
    ],
    [
     "salary",
     "int"
    ]
   ],
   "index": [
    "profession"
   ],
   "partition": "nested",
   "nested": [],
   "docs": null,
   "sample": null,
   "about": "A person's profession. It has no index of its own: it is stored inside the person's document. The tutorial data has no professions.",
   "nestedIn": "Person"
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
   "about": "Horses, with their weight, top speed and the distance they can cover."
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
   "about": "Dragons, each with a color, a gender and a power."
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
   "type": "Guild",
   "color": "c4",
   "x": 455,
   "y": 75,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "description",
     "text"
    ],
    [
     "iconId",
     "string"
    ],
    [
     "url",
     "string"
    ],
    [
     "establishDate",
     "date"
    ]
   ],
   "index": [
    "guild"
   ],
   "partition": "static",
   "nested": [],
   "docs": 15,
   "sample": {
    "id": "13",
    "type": "Guild",
    "description": "Ut modi eveniet ut dicta illum omnis magnam sed quae accusamus ipsa.",
    "establishDate": "1900-01-11 13:44:32.795",
    "iconId": "https://s3.amazonaws.com/uifaces/faces/twitter/smalonso/128.jpg",
    "name": "Footly of Tumbleton",
    "url": "www.reid-dibbert.io"
   },
   "about": "Guilds that people join and that are registered in kingdoms."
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
   "about": "A person owns a dragon or a horse, from a start date to an end date."
  },
  {
   "type": "Know",
   "pairs": [
    [
     "Person",
     "Person"
    ]
   ],
   "props": [
    [
     "startDate",
     "date"
    ]
   ],
   "index": [
    "know"
   ],
   "partition": "static",
   "symmetric": true,
   "redundant": [],
   "time": null,
   "docs": 950,
   "count": 475,
   "sample": {
    "id": "0_9",
    "type": "Know",
    "direction": "out",
    "startDate": "1929-02-02 20:28:00.778",
    "entityA": {
     "id": "0",
     "type": "Person"
    },
    "entityB": {
     "id": "9",
     "type": "Person"
    }
   },
   "about": "Who knows whom, since when."
  },
  {
   "type": "MemberOf",
   "pairs": [
    [
     "Person",
     "Guild"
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
    "memberof"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 1102,
   "count": 551,
   "sample": {
    "id": "0_0",
    "type": "MemberOf",
    "direction": "out",
    "endDate": "1991-12-24 17:41:13.810",
    "startDate": "1978-09-11 02:50:00.973",
    "entityA": {
     "id": "0",
     "type": "Person"
    },
    "entityB": {
     "id": "0",
     "type": "Guild"
    }
   },
   "about": "A person's membership of a guild."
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
   "type": "Freeze",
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
    "idx_freeze_500",
    "idx_freeze_1000",
    "idx_freeze_1500",
    "idx_freeze_2000"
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
    ]
   ],
   "time": {
    "partition.field": "date",
    "date.format": "yyyy"
   },
   "docs": 9814,
   "count": 4907,
   "sample": {
    "id": "0_128_1",
    "type": "Freeze",
    "direction": "out",
    "date": "1966-08-05 02:27:44.615",
    "temperature": "402",
    "entityA": {
     "id": "0",
     "type": "Dragon"
    },
    "entityB": {
     "id": "128",
     "type": "Dragon"
    }
   },
   "about": "A dragon freezes another dragon, on a date, at a temperature.",
   "physicalNote": "Partitioned like Fire: the tutorial's freezes all land in <code>idx_freeze_2000</code>."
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
    ],
    [
     "Person",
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
   "about": "The kingdom a dragon, a horse or a person comes from."
  },
  {
   "type": "SubjectOf",
   "pairs": [
    [
     "Person",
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
    "subjectof"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 200,
   "count": 100,
   "sample": {
    "id": "0_0",
    "type": "SubjectOf",
    "direction": "out",
    "startDate": "1927-03-02 03:59:40.815",
    "entityA": {
     "id": "0",
     "type": "Person"
    },
    "entityB": {
     "id": "0",
     "type": "Kingdom"
    }
   },
   "about": "A person is a subject of a kingdom."
  },
  {
   "type": "HasProfession",
   "pairs": [
    [
     "Person",
     "Profession"
    ]
   ],
   "props": [],
   "index": [
    "person"
   ],
   "partition": "nested",
   "symmetric": true,
   "redundant": [],
   "time": null,
   "docs": null,
   "count": null,
   "sample": null,
   "about": "Links a person to the profession nested in the person's document."
  },
  {
   "type": "RegisteredIn",
   "pairs": [
    [
     "Guild",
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
    "registeredin"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 60,
   "count": 30,
   "sample": {
    "id": "11_5_0",
    "type": "RegisteredIn",
    "direction": "out",
    "startDate": "1975-06-10 12:11:27.319",
    "entityA": {
     "id": "11",
     "type": "Guild"
    },
    "entityB": {
     "id": "5",
     "type": "Kingdom"
    }
   },
   "about": "The kingdom a guild or a horse is registered in."
  }
 ],
 "queries": [
  {
   "id": "Q1",
   "group": "Start here",
   "title": "All dragons",
   "cypher": "Match (d:Dragon) return *",
   "about": "Every Dragon entity, one row each. The engine pages the result: the first page holds as many rows as the page size.",
   "physical": "One search on the <code>dragon</code> index."
  },
  {
   "id": "QD",
   "group": "Start here",
   "title": "A person by name",
   "cypher": "match (p:Person {name:'Braden Heaney'}) return *",
   "about": "A property map on a node filters on its fields.",
   "physical": "One filtered search on the <code>person</code> index."
  },
  {
   "id": "QE",
   "group": "One hop",
   "title": "People who own a dragon",
   "cypher": "match (p:Person)-[own:Own]-(d:Dragon) return *",
   "about": "An undirected relationship, <code>-[]-</code>, matches either direction. Own is stored Person → Dragon.",
   "physical": "A search on <code>person</code>, then one <code>terms</code> search on <code>own</code> for the ids found, then one on <code>dragon</code> for the far ends."
  },
  {
   "id": "Q2",
   "group": "One hop",
   "title": "People who know a woman",
   "cypher": "Match (p1:Person)-[know:Know]-(p2:Person {gender: 'FEMALE'}) return *",
   "about": "A property map on the far end keeps only the Know relationships that reach a woman.",
   "physical": "The cost-based planner picks where to start: here, from the filtered end (<code>gender: 'FEMALE'</code>), which is cheaper."
  },
  {
   "id": "Q4",
   "group": "One hop",
   "title": "Guilds registered in kingdoms with funds",
   "cypher": "Match (g:Guild)-[r:RegisteredIn]->(k:Kingdom)  where k.funds > 0 return *",
   "about": "A WHERE condition on the far end, and a direction: RegisteredIn is stored Guild → Kingdom."
  },
  {
   "id": "Q5",
   "group": "One hop",
   "title": "Dragons that fought a black dragon",
   "cypher": "Match (d:Dragon)-[f:Fire]-(d1:Dragon) where d1.color = 'BLACK' return *",
   "about": "Fire in either direction, with a condition on one end.",
   "physical": "Fire lives in the time-partitioned <code>idx_fire_*</code> indices. With no condition on the date, every partition is read."
  },
  {
   "id": "QF",
   "group": "Patterns",
   "title": "Dragon owners in the Bolling guild",
   "cypher": "match (p1:Person)-[own:Own]-(d:Dragon), (p1:Person)-[member:MemberOf]-(g:Guild {name:'Bolling'}) return *",
   "about": "Two patterns joined on <code>p1</code>: people who own a dragon and are members of the Bolling guild."
  },
  {
   "id": "QG",
   "group": "Patterns",
   "title": "Owners of dragons that exchanged very hot fire",
   "cypher": "match (p1:Person)-[own1:Own]-(d1:Dragon), (d1:Dragon)-[fire:Fire]-(d2:Dragon), (d2:Dragon)<-[own2:Own]-(p2:Person) where fire.temperature > 600 return *",
   "about": "Three hops: a person, their dragon, a fire hotter than 600 degrees, the other dragon and its owner.",
   "physical": "The condition on the relationship's own field (<code>temperature</code>) is applied in the same search that follows the hop."
  },
  {
   "id": "Q6",
   "group": "Patterns",
   "title": "Women with a black dragon that fought a male dragon, and a horse from a funded kingdom",
   "cypher": "Match (p:Person {gender:'FEMALE'})-[o:Own]-(d:Dragon {color :'BLACK'}), (p:Person)-[oh:Own]-(h:Horse), (d:Dragon)-[f:Fire]-(other:Dragon { gender:'MALE'}), (h:Horse)-[org:OriginatedIn]->(k:Kingdom ) where k.funds > 0  return *",
   "about": "Four patterns around one person: the tutorial's largest query."
  },
  {
   "id": "QP",
   "group": "Aggregation",
   "title": "Who knows a woman (directed)",
   "cypher": "Match (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) return *",
   "about": "The query the projection walkthrough uses: each row is one person who knows one woman. Project it to count and group the rows."
  },
  {
   "id": "Q7",
   "group": "Aggregation",
   "title": "People who know more than 15 others",
   "cypher": "Match (p1:Person)-[k:Know]->(p2:Person) WHERE count(k) > 15 return *",
   "about": "A count filter: keeps the people with more than 15 outgoing Know relationships, and the people they know."
  },
  {
   "id": "Q9",
   "group": "Aggregation",
   "title": "Each pair of dragons that fought, once",
   "cypher": "Match (d1:Dragon)-[f:Fire]->(d2:Dragon)  return d1, distinct(f), d2",
   "about": "<code>distinct</code> returns each pair of dragons once, however many fires there were between them."
  },
  {
   "id": "QSP",
   "group": "Paths",
   "title": "The shortest path between two people",
   "cypher": "MATCH p = shortestPath((a:Person)-[:Know*..4]-(b:Person)) WHERE a.name = 'Braden Heaney' AND b.name = 'Evert Weber' RETURN p",
   "about": "One shortest <code>Know</code> path between two named people, up to 4 hops (0.15 or later): one row holding the path's people and relationships, or no row when they are not connected within 4 hops. The engine tries 1 hop, then 2, and so on, and stops at the first length with a path. Every other <code>*</code> form is refused.",
   "physical": "One fixed-length query per length, each a chain of <code>person</code> and <code>know</code> searches anchored on the filtered end; at most one probe per hop count."
  },
  {
   "id": "QPR",
   "group": "Paths",
   "title": "Where a query spends its requests: ?profile=true",
   "cypher": "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *",
   "about": "The same query as a plain run, with <code>profile=true</code> added to the call (0.15 or later): the response gets a <code>profile</code> field with, per plan step, the OpenSearch requests sent, the hits, the time, and the planner's estimate against the real count. In the CI run on this data the three steps (<code>p</code>, <code>o</code>, <code>d</code>) each sent one search and produced 100, 195 and 65 elements; 3 requests in all. This page's Run button does not add the parameter and there is no recorded profile (Docker was not available to record one), so call the engine with <code>profile=true</code> to see it; the fields are in the <a href=\"https://github.com/YANG-DB/yang-db/blob/main/docs/info/profile.md\">profiling reference</a>.",
   "physical": "One search per step: a <code>person</code> search, an <code>own</code> search and a <code>dragon</code> search."
  },
  {
   "id": "QS",
   "group": "Search",
   "case": "S12",
   "title": "Guilds that mention a word, their members, their dragons",
   "cypher": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)-[:Own]->(d:Dragon)\nWHERE search.match(g.description, 'tenetur')\nRETURN *",
   "about": "Full-text search inside a graph query (0.13 or later). <code>search.match</code> finds the guilds whose <code>description</code> contains the word, then the pattern follows <code>MemberOf</code> to their members and <code>Own</code> to the dragons they own. The <a href=\"../search-tutorial/index.html\">search tutorial</a> builds this up step by step.",
   "physical": "A <code>match</code> query on the analysed <code>description</code> of the <code>guild</code> index, then one <code>terms</code> search on <code>memberof</code> for the guilds found, then on <code>own</code> for the people, then on <code>dragon</code>."
  }
 ],
 "projection": {
  "query": "QP",
  "facets": [
   [
    "p1",
    "height",
    "Person"
   ],
   [
    "p2",
    "name",
    "Person"
   ],
   [
    "p1",
    "name",
    "Person"
   ]
  ]
 },
 "oneClickLoad": "/dragons/tutorial/load"
};
