/* The search tutorial's data: the Dragons ontology (as on the search page) and the tutorial's queries, grouped by step.
   Each query's "case" names its expected answer in docker/e2e/doc_queries.py (page_truth, search_page_check); e2e runs
   every query here and checks it against OpenSearch's own answer. Read by ../assets/example.js. */
window.EXAMPLE = {
 "ontology": "Dragons",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Person": -150,
  "Dragon": -45
 },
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
 "oneClickLoad": "/dragons/tutorial/load",
 "id": "search",
 "start": "Guild",
 "queries": [
  {
   "id": "T1",
   "case": "S1",
   "group": "Step 1 · Search for a word",
   "title": "Guilds that mention a word",
   "about": "<code>search.match</code> finds the guilds whose description has the word, however it is written (any case, plural or not, as the field's analyzer sees it). It is a plain search, with no relationship yet.",
   "cypher": "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g"
  },
  {
   "id": "T2",
   "case": "S3",
   "group": "Step 1 · Search for a word",
   "title": "An exact phrase",
   "about": "<code>search.match_phrase</code> wants the words together and in order.",
   "cypher": "MATCH (g:Guild) WHERE search.match_phrase(g.description, 'tenetur velit') RETURN g"
  },
  {
   "id": "T3",
   "case": "S11",
   "group": "Step 2 · The search starts a hop",
   "title": "Members of guilds that mention a word",
   "about": "The search narrows the guilds first. The engine then follows <code>MemberOf</code> from just those guilds to their members. Every row is a guild with one of its members.",
   "cypher": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)\nWHERE search.match(g.description, 'tenetur')\nRETURN g, p"
  },
  {
   "id": "T4",
   "case": "S12",
   "group": "Step 3 · Two hops out",
   "title": "… and the dragons those members own",
   "about": "One more hop: the members' <code>Own</code> relationships lead to dragons. Search, member, dragon, in one query.",
   "cypher": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)-[:Own]->(d:Dragon)\nWHERE search.match(g.description, 'tenetur')\nRETURN *"
  },
  {
   "id": "T5",
   "case": "S13",
   "group": "Step 3 · Two hops out",
   "title": "The search at the far end of the pattern",
   "about": "The pattern can start anywhere. Here it starts at a dragon and reaches the guild last, two hops away. The filter is still answered by OpenSearch, and the planner starts from the guilds because that is the narrow side.",
   "cypher": "MATCH (d:Dragon)<-[:Own]-(p:Person)-[:MemberOf]->(g:Guild)\nWHERE search.match_phrase(g.description, 'tenetur velit')\nRETURN *"
  },
  {
   "id": "T6",
   "case": "S6",
   "group": "Step 4 · NOT",
   "title": "Guilds that don't mention the word",
   "about": "<code>NOT</code> negates one condition. The search form is negated too.",
   "cypher": "MATCH (g:Guild) WHERE NOT search.match(g.description, 'tenetur') RETURN g"
  },
  {
   "id": "T7",
   "case": "S5",
   "group": "Step 5 · Fuzzy: a name despite a typo",
   "title": "A person despite a typo",
   "about": "<code>search.fuzzy</code> allows typos in a single word. The query says <code>showalter</code>; the people whose name has a close word are found.",
   "cypher": "MATCH (p:Person) WHERE search.fuzzy(p.name, 'showalter') RETURN p"
  },
  {
   "id": "T8",
   "case": "S14",
   "group": "Step 5 · Fuzzy: a name despite a typo",
   "title": "… and their dragons",
   "about": "Fuzzy search at the start of a hop: the matched people, then the dragons they own.",
   "cypher": "MATCH (p:Person)-[:Own]->(d:Dragon)\nWHERE search.fuzzy(p.name, 'showalter')\nRETURN *"
  },
  {
   "id": "T9",
   "case": "N1",
   "group": "Step 6 · With ordinary filters",
   "title": "A search and a string filter on the same type",
   "about": "<code>AND</code> joins a search with any other condition. Here the guilds that mention the word and whose name starts with <code>B</code>.",
   "cypher": "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') AND g.name STARTS WITH 'B' RETURN g"
  },
  {
   "id": "T10",
   "case": "N2",
   "group": "Step 6 · With ordinary filters",
   "title": "A search on one end, a filter on the other",
   "about": "The search narrows the guilds; the filter keeps only the members whose name starts with <code>N</code>. Each condition applies where its variable is.",
   "cypher": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)\nWHERE search.match(g.description, 'tenetur') AND p.name STARTS WITH 'N'\nRETURN g, p"
  },
  {
   "id": "T11",
   "case": "S16",
   "group": "Step 6 · With ordinary filters",
   "title": "String filters on both ends",
   "about": "The same shape with two string operators and no search: <code>STARTS WITH</code> on the person, <code>CONTAINS</code> on the dragon.",
   "cypher": "MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name STARTS WITH 'N' AND d.name CONTAINS 'rax' RETURN *"
  },
  {
   "id": "T12",
   "case": "R1",
   "group": "Step 7 · Top matches by relevance",
   "title": "The three best matches, best first",
   "about": "<code>ORDER BY search.score(g) DESC LIMIT 3</code> returns the guilds that match best: OpenSearch scores each match by how rare the words are and how often they appear, and the engine asks for the top three in one search. It works on a query of one node with a search predicate; other conditions on that node (<code>AND g.name STARTS WITH 'B'</code>) only filter and don't change the score.",
   "cypher": "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') RETURN g ORDER BY search.score(g) DESC LIMIT 3"
  }
 ]
};
