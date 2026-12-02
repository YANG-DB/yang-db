/* The search page's data: the Dragons ontology (as on the Dragons page) and the search + graph use cases.
   A case is Cypher ("cypher") or V1 JSON ("v1"); "later" is the Cypher it becomes with F34.2 (docs/revival/F34_SEARCH_IN_CYPHER.md).
   docker/e2e/doc_queries.py (search_page_check) checks every case against answers computed by OpenSearch, and
   docker/e2e/record_example_pages.py records their results into recorded.js. Read by ../assets/example.js. */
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
   "id": "S1",
   "group": "Search one type",
   "title": "Guilds that mention a word",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match",
       "expr": "tenetur"
      }
     }
    ]
   },
   "later": "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "The V1 <code>match</code> filter finds guilds whose description contains the word <i>tenetur</i>. It is a word search on the analysed field, so <i>Tenetur</i> matches too. Cypher's <code>CONTAINS</code> compares the whole value exactly instead.",
   "physical": "One <code>match</code> query on the <code>guild</code> index's <code>description</code> field."
  },
  {
   "id": "S2",
   "group": "Search one type",
   "title": "Any of several words",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match",
       "expr": "tenetur modi"
      }
     }
    ]
   },
   "later": "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') RETURN g",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "A <code>match</code> with several words finds documents that have <b>any</b> of them, as in OpenSearch."
  },
  {
   "id": "S3",
   "group": "Search one type",
   "title": "An exact phrase",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match_phrase",
       "expr": "tenetur velit"
      }
     }
    ]
   },
   "later": "MATCH (g:Guild) WHERE search.match_phrase(g.description, 'tenetur velit') RETURN g",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "<code>match_phrase</code> needs the words next to each other and in order. Only one guild says <i>tenetur velit</i>, while three mention <i>tenetur</i>."
  },
  {
   "id": "S4",
   "group": "Search one type",
   "title": "Search syntax: AND, OR, NOT",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "query_string",
       "expr": "tenetur AND NOT modi"
      }
     }
    ]
   },
   "later": "MATCH (g:Guild) WHERE search.query_string(g.description, 'tenetur AND NOT modi') RETURN g",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "<code>query_string</code> takes the Lucene query syntax people type into a search box: <code>AND</code>, <code>OR</code>, <code>NOT</code>, quoted phrases and wildcards.",
   "physical": "One <code>query_string</code> query, with the property as its <code>default_field</code>."
  },
  {
   "id": "S5",
   "group": "Search one type",
   "title": "A name despite a typo",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "p",
      "eType": "Person",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "name",
      "con": {
       "type": "Constraint",
       "op": "fuzzy eq",
       "expr": "showalter"
      }
     }
    ]
   },
   "later": "MATCH (p:Person) WHERE search.fuzzy(p.name, 'showalter') RETURN p",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "<code>fuzzy eq</code> finds <i>Leonora Schowalter</i> from <i>showalter</i>, a letter short. It matches words within a small edit distance, which OpenSearch sets from the word's length."
  },
  {
   "id": "S6",
   "group": "Search one type",
   "title": "Guilds that don't mention a word",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "not match",
       "expr": "tenetur"
      }
     }
    ]
   },
   "later": "MATCH (g:Guild) WHERE NOT search.match(g.description, 'tenetur') RETURN g",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "laterNote": "the same query in Cypher. Until Q33 is fixed, Cypher ignores NOT, so don't use NOT in Cypher yet",
   "about": "<code>not match</code> keeps the documents that the <code>match</code> query doesn't find. It runs as a <code>must_not</code> clause."
  },
  {
   "id": "S7",
   "group": "Part of a name (Cypher today)",
   "title": "Names that contain …",
   "cypher": "MATCH (d:Dragon) WHERE d.name CONTAINS 'rax' RETURN d",
   "about": "Cypher's string operators compare the <b>whole value</b>, case-sensitive, as openCypher defines them. <code>CONTAINS 'rax'</code> finds <i>Ted Vermithrax</i> and <i>Alvis Tyraxes</i>. A capital <i>R</i> would find other names.",
   "physical": "A <code>wildcard</code> query, <code>*rax*</code>, on the <code>name.keyword</code> sub-field."
  },
  {
   "id": "S8",
   "group": "Part of a name (Cypher today)",
   "title": "Names that start with …",
   "cypher": "MATCH (d:Dragon) WHERE d.name STARTS WITH 'Ted' RETURN d",
   "about": "<code>STARTS WITH</code> runs a <code>prefix</code> query on the keyword sub-field."
  },
  {
   "id": "S9",
   "group": "Part of a name (Cypher today)",
   "title": "Names that end with …",
   "cypher": "MATCH (d:Dragon) WHERE d.name ENDS WITH 'thrax' RETURN d",
   "about": "<code>ENDS WITH</code> runs a <code>wildcard</code> query, <code>*thrax</code>, on the keyword sub-field."
  },
  {
   "id": "S10",
   "group": "Part of a name (Cypher today)",
   "title": "A pattern across words",
   "cypher": "MATCH (d:Dragon) WHERE d.name =~ '.*d Ve.*' RETURN d",
   "about": "<code>=~</code> matches a pattern against the whole value: <code>.*</code> is any text. <code>.*d Ve.*</code> spans the space between the first and last name."
  },
  {
   "id": "S11",
   "group": "Search, then follow relationships",
   "title": "Members of guilds that mention a word",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "Quant1",
      "qType": "all",
      "next": [
       3,
       4
      ]
     },
     {
      "eNum": 3,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match",
       "expr": "tenetur"
      }
     },
     {
      "eNum": 4,
      "type": "Rel",
      "rType": "MemberOf",
      "dir": "L",
      "next": 5
     },
     {
      "eNum": 5,
      "type": "ETyped",
      "eTag": "p",
      "eType": "Person"
     }
    ]
   },
   "later": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)\nWHERE search.match(g.description, 'tenetur')\nRETURN g, p",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "The search picks the starting guilds, and the pattern goes on from them. A full-text filter works like any other filter in a pattern.",
   "physical": "A <code>match</code> query on <code>guild</code>, then one <code>terms</code> search on <code>memberof</code> for the guild ids it found, then the people at the other end."
  },
  {
   "id": "S12",
   "group": "Search, then follow relationships",
   "title": "… and the dragons those members own",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "Quant1",
      "qType": "all",
      "next": [
       3,
       4
      ]
     },
     {
      "eNum": 3,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match",
       "expr": "tenetur"
      }
     },
     {
      "eNum": 4,
      "type": "Rel",
      "rType": "MemberOf",
      "dir": "L",
      "next": 5
     },
     {
      "eNum": 5,
      "type": "ETyped",
      "eTag": "p",
      "eType": "Person",
      "next": 6
     },
     {
      "eNum": 6,
      "type": "Rel",
      "rType": "Own",
      "dir": "R",
      "next": 7
     },
     {
      "eNum": 7,
      "type": "ETyped",
      "eTag": "d",
      "eType": "Dragon"
     }
    ]
   },
   "later": "MATCH (g:Guild)<-[:MemberOf]-(p:Person)-[:Own]->(d:Dragon)\nWHERE search.match(g.description, 'tenetur')\nRETURN *",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "Two hops from a text search: guilds that mention <i>tenetur</i>, their members, and the dragons those members own."
  },
  {
   "id": "S13",
   "group": "Search, then follow relationships",
   "title": "Search at the far end of a pattern",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "d",
      "eType": "Dragon",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "Rel",
      "rType": "Own",
      "dir": "L",
      "next": 3
     },
     {
      "eNum": 3,
      "type": "ETyped",
      "eTag": "p",
      "eType": "Person",
      "next": 4
     },
     {
      "eNum": 4,
      "type": "Rel",
      "rType": "MemberOf",
      "dir": "R",
      "next": 5
     },
     {
      "eNum": 5,
      "type": "ETyped",
      "eTag": "g",
      "eType": "Guild",
      "next": 6
     },
     {
      "eNum": 6,
      "type": "EProp",
      "pType": "description",
      "con": {
       "type": "Constraint",
       "op": "match_phrase",
       "expr": "tenetur velit"
      }
     }
    ]
   },
   "later": "MATCH (d:Dragon)<-[:Own]-(p:Person)-[:MemberOf]->(g:Guild)\nWHERE search.match_phrase(g.description, 'tenetur velit')\nRETURN *",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "The query is written from dragons, and the phrase filter is on the guild at the other end. The planner decides where to start, and it can start from the search.",
   "physical": "The cost-based planner can begin with the selective <code>match_phrase</code> on <code>guild</code> and walk back to the dragons."
  },
  {
   "id": "S14",
   "group": "Search, then follow relationships",
   "title": "A person despite a typo, and their dragons",
   "v1": {
    "ont": "Dragons",
    "elements": [
     {
      "eNum": 0,
      "type": "Start",
      "next": 1
     },
     {
      "eNum": 1,
      "type": "ETyped",
      "eTag": "p",
      "eType": "Person",
      "next": 2
     },
     {
      "eNum": 2,
      "type": "Quant1",
      "qType": "all",
      "next": [
       3,
       4
      ]
     },
     {
      "eNum": 3,
      "type": "EProp",
      "pType": "name",
      "con": {
       "type": "Constraint",
       "op": "fuzzy eq",
       "expr": "showalter"
      }
     },
     {
      "eNum": 4,
      "type": "Rel",
      "rType": "Own",
      "dir": "R",
      "next": 5
     },
     {
      "eNum": 5,
      "type": "ETyped",
      "eTag": "d",
      "eType": "Dragon"
     }
    ]
   },
   "later": "MATCH (p:Person)-[:Own]->(d:Dragon)\nWHERE search.fuzzy(p.name, 'showalter')\nRETURN *",
   "laterLabel": "In Cypher from F34.2 (planned)",
   "about": "A fuzzy search finds the owner, and the pattern returns the dragons they own."
  },
  {
   "id": "S15",
   "group": "Search, then follow relationships",
   "title": "Owners of dragons whose name contains …",
   "cypher": "MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE d.name CONTAINS 'rax' RETURN *",
   "about": "A filter on the target of a hop. Starting from people, the planner can answer it from the copy of the dragon's name stored on each <code>own</code> relationship (a redundant field), without reading the dragon index first.",
   "physical": "The filter runs on <code>entityB.name.keyword</code> in the <code>own</code> index. The copy must be mapped like the original: see <a href=\"https://github.com/YANG-DB/yang-db/blob/main/docs/info/components/IndexProvider.md\">IndexProvider.md, Redundancy</a>."
  },
  {
   "id": "S16",
   "group": "Search, then follow relationships",
   "title": "Text filters on both ends",
   "cypher": "MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name STARTS WITH 'N' AND d.name CONTAINS 'rax' RETURN *",
   "about": "People whose name starts with N, who own a dragon whose name contains <i>rax</i>. Each end has its own filter, combined with <code>AND</code>."
  },
  {
   "id": "S17",
   "group": "Search, then follow relationships",
   "title": "Text in a sentence, two hops away",
   "cypher": "MATCH (d:Dragon)<-[o:Own]-(p:Person)-[m:MemberOf]->(g:Guild) WHERE g.description CONTAINS 'tenetur' RETURN *",
   "about": "The Cypher form available today: <code>CONTAINS</code> on a sentence field matches the text exactly, including case. Compare it with S12, the word search, which F34.2 brings to Cypher."
  }
 ]
};
