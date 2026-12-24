/* The LDBC SNB example page's data: the LdbcSnb ontology (examples/ldbc/LdbcSnb.json), counts of LDBC's SF0.1 data
   set, sample documents from the generated fixture, and the queries of examples/ldbc/ldbc_queries.py with the
   parameters it picks from SF0.1. Written by examples/ldbc/gen_page_data.py. The expected answers in the texts are
   counted from the data files; the answers recorded from an engine are in recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "ldbc",
 "ontology": "LdbcSnb",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Person": -90,
  "Comment": 0,
  "TagClass": 0
 },
 "start": "Person",
 "entities": [
  {
   "type": "Person",
   "color": "c1",
   "x": 320,
   "y": 300,
   "label": "firstName",
   "props": [
    [
     "firstName",
     "string"
    ],
    [
     "lastName",
     "string"
    ],
    [
     "gender",
     "string"
    ],
    [
     "birthday",
     "long"
    ],
    [
     "creationDate",
     "long"
    ],
    [
     "locationIP",
     "string"
    ],
    [
     "browserUsed",
     "string"
    ],
    [
     "speaks",
     "string"
    ],
    [
     "emails",
     "string"
    ]
   ],
   "index": [
    "person"
   ],
   "partition": "static",
   "nested": [],
   "docs": 1528,
   "sample": {
    "id": "1000",
    "type": "Person",
    "firstName": "Ada",
    "lastName": "Quinn",
    "gender": "female",
    "birthday": "442281600000",
    "creationDate": "1273708800000",
    "locationIP": "10.0.0.56",
    "browserUsed": "Chrome",
    "speaks": "uz",
    "emails": "Ada1000@c.invalid"
   },
   "about": "A member of the network, with the city they live in, the languages they speak and their friends. 1,528 in SF0.1."
  },
  {
   "type": "Forum",
   "color": "c2",
   "x": 150,
   "y": 150,
   "label": "title",
   "props": [
    [
     "title",
     "text"
    ],
    [
     "creationDate",
     "long"
    ]
   ],
   "index": [
    "forum"
   ],
   "partition": "static",
   "nested": [],
   "docs": 13750,
   "sample": {
    "id": "0",
    "type": "Forum",
    "title": "Wall of forum 0",
    "creationDate": "1271894400000"
   },
   "about": "A wall or a group: a moderator, members and the posts it contains. 13,750 in SF0.1."
  },
  {
   "type": "Post",
   "color": "c3",
   "x": 440,
   "y": 120,
   "label": "id",
   "props": [
    [
     "imageFile",
     "string"
    ],
    [
     "creationDate",
     "long"
    ],
    [
     "locationIP",
     "string"
    ],
    [
     "browserUsed",
     "string"
    ],
    [
     "language",
     "string"
    ],
    [
     "content",
     "text"
    ],
    [
     "length",
     "int"
    ]
   ],
   "index": [
    "post"
   ],
   "partition": "static",
   "nested": [],
   "docs": 135701,
   "sample": {
    "id": "618475290624",
    "type": "Post",
    "imageFile": "photo0.jpg",
    "creationDate": "1298073600000",
    "locationIP": "10.1.0.0",
    "browserUsed": "Chrome",
    "language": "",
    "content": "",
    "length": "0"
   },
   "about": "A message that starts a thread: a text or an image, in one forum, by one person. 135,701 in SF0.1."
  },
  {
   "type": "Comment",
   "color": "c4",
   "x": 700,
   "y": 190,
   "label": "id",
   "props": [
    [
     "creationDate",
     "long"
    ],
    [
     "locationIP",
     "string"
    ],
    [
     "browserUsed",
     "string"
    ],
    [
     "content",
     "text"
    ],
    [
     "length",
     "int"
    ]
   ],
   "index": [
    "comment"
   ],
   "partition": "static",
   "nested": [],
   "docs": 151043,
   "sample": {
    "id": "618476290625",
    "type": "Comment",
    "creationDate": "1285718400000",
    "locationIP": "10.2.0.0",
    "browserUsed": "Chrome",
    "content": "yes",
    "length": "3"
   },
   "about": "A reply to a post or to another comment. 151,043 in SF0.1."
  },
  {
   "type": "Tag",
   "color": "c5",
   "x": 580,
   "y": 340,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "tag"
   ],
   "partition": "static",
   "nested": [],
   "docs": 16080,
   "sample": {
    "id": "0",
    "type": "Tag",
    "name": "Aria_Moon"
   },
   "about": "A topic, an entity of DBpedia, that posts, comments, forums and people's interests point to. 16,080 in SF0.1."
  },
  {
   "type": "TagClass",
   "color": "c6",
   "x": 860,
   "y": 340,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "tagclass"
   ],
   "partition": "static",
   "nested": [],
   "docs": 71,
   "sample": {
    "id": "200",
    "type": "TagClass",
    "name": "Thing"
   },
   "about": "A class of topics. Classes form a tree through IS_SUBCLASS_OF. 71 in SF0.1."
  },
  {
   "type": "City",
   "color": "c7",
   "x": 150,
   "y": 440,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "city"
   ],
   "partition": "static",
   "nested": [],
   "docs": 1343,
   "sample": {
    "id": "100",
    "type": "City",
    "name": "Avalon City"
   },
   "about": "A place a person or a university is in. LDBC keeps cities, countries and continents in one place file; the loader splits it by type. 1,343 in SF0.1."
  },
  {
   "type": "Country",
   "color": "c7",
   "x": 340,
   "y": 530,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "country"
   ],
   "partition": "static",
   "nested": [],
   "docs": 111,
   "sample": {
    "id": "10",
    "type": "Country",
    "name": "Avalon"
   },
   "about": "A country: its cities, and where posts, comments and companies are located. 111 in SF0.1."
  },
  {
   "type": "Continent",
   "color": "c7",
   "x": 540,
   "y": 570,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "continent"
   ],
   "partition": "static",
   "nested": [],
   "docs": 6,
   "sample": {
    "id": "0",
    "type": "Continent",
    "name": "Atlantis"
   },
   "about": "A continent, the top of the place tree. 6 in SF0.1."
  },
  {
   "type": "Company",
   "color": "c2",
   "x": 720,
   "y": 500,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "company"
   ],
   "partition": "static",
   "nested": [],
   "docs": 1575,
   "sample": {
    "id": "300",
    "type": "Company",
    "name": "Aero_Lines"
   },
   "about": "An organisation people work at. LDBC keeps companies and universities in one file; the loader splits it. 1,575 in SF0.1."
  },
  {
   "type": "University",
   "color": "c2",
   "x": 90,
   "y": 300,
   "label": "name",
   "props": [
    [
     "name",
     "string"
    ]
   ],
   "index": [
    "university"
   ],
   "partition": "static",
   "nested": [],
   "docs": 6380,
   "sample": {
    "id": "400",
    "type": "University",
    "name": "Avalon_University"
   },
   "about": "An organisation people study at. 6,380 in SF0.1."
  }
 ],
 "relations": [
  {
   "type": "KNOWS",
   "pairs": [
    [
     "Person",
     "Person"
    ]
   ],
   "props": [
    [
     "creationDate",
     "long"
    ]
   ],
   "index": [
    "knows"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 28146,
   "count": 14073,
   "sample": {
    "id": "Person1000_Person1035",
    "type": "KNOWS",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "1035",
     "type": "Person"
    },
    "creationDate": "1278201600000"
   },
   "about": "Friendship, stored once per pair; query it undirected. 14,073 in SF0.1."
  },
  {
   "type": "HAS_CREATOR",
   "pairs": [
    [
     "Post",
     "Person"
    ],
    [
     "Comment",
     "Person"
    ]
   ],
   "props": [],
   "index": [
    "has_creator"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 573488,
   "count": 286744,
   "sample": {
    "id": "Post618475290624_Person1266",
    "type": "HAS_CREATOR",
    "direction": "out",
    "entityA": {
     "id": "618475290624",
     "type": "Post"
    },
    "entityB": {
     "id": "1266",
     "type": "Person"
    }
   },
   "about": "Who wrote a post or a comment. 286,744 in SF0.1."
  },
  {
   "type": "REPLY_OF",
   "pairs": [
    [
     "Comment",
     "Post"
    ],
    [
     "Comment",
     "Comment"
    ]
   ],
   "props": [],
   "index": [
    "reply_of"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 302086,
   "count": 151043,
   "sample": {
    "id": "Comment618476290625_Post618475290687",
    "type": "REPLY_OF",
    "direction": "out",
    "entityA": {
     "id": "618476290625",
     "type": "Comment"
    },
    "entityB": {
     "id": "618475290687",
     "type": "Post"
    }
   },
   "about": "A comment answers a post or another comment. 151,043 in SF0.1."
  },
  {
   "type": "CONTAINER_OF",
   "pairs": [
    [
     "Forum",
     "Post"
    ]
   ],
   "props": [],
   "index": [
    "container_of"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 271402,
   "count": 135701,
   "sample": {
    "id": "Forum6_Post618475290624",
    "type": "CONTAINER_OF",
    "direction": "out",
    "entityA": {
     "id": "6",
     "type": "Forum"
    },
    "entityB": {
     "id": "618475290624",
     "type": "Post"
    }
   },
   "about": "A forum holds a post. 135,701 in SF0.1."
  },
  {
   "type": "HAS_MODERATOR",
   "pairs": [
    [
     "Forum",
     "Person"
    ]
   ],
   "props": [],
   "index": [
    "has_moderator"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 27500,
   "count": 13750,
   "sample": {
    "id": "Forum0_Person1196",
    "type": "HAS_MODERATOR",
    "direction": "out",
    "entityA": {
     "id": "0",
     "type": "Forum"
    },
    "entityB": {
     "id": "1196",
     "type": "Person"
    }
   },
   "about": "Who runs a forum. 13,750 in SF0.1."
  },
  {
   "type": "HAS_MEMBER",
   "pairs": [
    [
     "Forum",
     "Person"
    ]
   ],
   "props": [
    [
     "joinDate",
     "long"
    ]
   ],
   "index": [
    "has_member"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 246536,
   "count": 123268,
   "sample": {
    "id": "Forum0_Person1000",
    "type": "HAS_MEMBER",
    "direction": "out",
    "entityA": {
     "id": "0",
     "type": "Forum"
    },
    "entityB": {
     "id": "1000",
     "type": "Person"
    },
    "joinDate": "1273881600000"
   },
   "about": "A person belongs to a forum, since joinDate. 123,268 in SF0.1."
  },
  {
   "type": "LIKES",
   "pairs": [
    [
     "Person",
     "Post"
    ],
    [
     "Person",
     "Comment"
    ]
   ],
   "props": [
    [
     "creationDate",
     "long"
    ]
   ],
   "index": [
    "likes"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 218880,
   "count": 109440,
   "sample": {
    "id": "Person1000_Post618475290678",
    "type": "LIKES",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "618475290678",
     "type": "Post"
    },
    "creationDate": "1305504000000"
   },
   "about": "A person likes a post or a comment. 109,440 in SF0.1."
  },
  {
   "type": "HAS_TAG",
   "pairs": [
    [
     "Post",
     "Tag"
    ],
    [
     "Comment",
     "Tag"
    ],
    [
     "Forum",
     "Tag"
    ]
   ],
   "props": [],
   "index": [
    "has_tag"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 580236,
   "count": 290118,
   "sample": {
    "id": "Post618475290627_Tag10",
    "type": "HAS_TAG",
    "direction": "out",
    "entityA": {
     "id": "618475290627",
     "type": "Post"
    },
    "entityB": {
     "id": "10",
     "type": "Tag"
    }
   },
   "about": "A post, comment or forum is about a tag. 290,118 in SF0.1."
  },
  {
   "type": "HAS_INTEREST",
   "pairs": [
    [
     "Person",
     "Tag"
    ]
   ],
   "props": [],
   "index": [
    "has_interest"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 70950,
   "count": 35475,
   "sample": {
    "id": "Person1000_Tag1",
    "type": "HAS_INTEREST",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "1",
     "type": "Tag"
    }
   },
   "about": "A person is interested in a tag. 35,475 in SF0.1."
  },
  {
   "type": "IS_LOCATED_IN",
   "pairs": [
    [
     "Person",
     "City"
    ],
    [
     "Post",
     "Country"
    ],
    [
     "Comment",
     "Country"
    ],
    [
     "Company",
     "Country"
    ],
    [
     "University",
     "City"
    ]
   ],
   "props": [],
   "index": [
    "is_located_in"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 592454,
   "count": 296227,
   "sample": {
    "id": "Person1000_City104",
    "type": "IS_LOCATED_IN",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "104",
     "type": "City"
    }
   },
   "about": "Where a person, post, comment, company or university is. 296,227 in SF0.1."
  },
  {
   "type": "STUDY_AT",
   "pairs": [
    [
     "Person",
     "University"
    ]
   ],
   "props": [
    [
     "classYear",
     "int"
    ]
   ],
   "index": [
    "study_at"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 2418,
   "count": 1209,
   "sample": {
    "id": "Person1000_University400",
    "type": "STUDY_AT",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "400",
     "type": "University"
    },
    "classYear": "2004"
   },
   "about": "A person studied at a university, in classYear. 1,209 in SF0.1."
  },
  {
   "type": "WORK_AT",
   "pairs": [
    [
     "Person",
     "Company"
    ]
   ],
   "props": [
    [
     "workFrom",
     "int"
    ]
   ],
   "index": [
    "work_at"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 6626,
   "count": 3313,
   "sample": {
    "id": "Person1000_Company300",
    "type": "WORK_AT",
    "direction": "out",
    "entityA": {
     "id": "1000",
     "type": "Person"
    },
    "entityB": {
     "id": "300",
     "type": "Company"
    },
    "workFrom": "2002"
   },
   "about": "A person works at a company, from workFrom. 3,313 in SF0.1."
  },
  {
   "type": "IS_PART_OF",
   "pairs": [
    [
     "City",
     "Country"
    ],
    [
     "Country",
     "Continent"
    ]
   ],
   "props": [],
   "index": [
    "is_part_of"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 2908,
   "count": 1454,
   "sample": {
    "id": "City100_Country10",
    "type": "IS_PART_OF",
    "direction": "out",
    "entityA": {
     "id": "100",
     "type": "City"
    },
    "entityB": {
     "id": "10",
     "type": "Country"
    }
   },
   "about": "A city is in a country, a country in a continent. 1,454 in SF0.1."
  },
  {
   "type": "HAS_TYPE",
   "pairs": [
    [
     "Tag",
     "TagClass"
    ]
   ],
   "props": [],
   "index": [
    "has_type"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 32160,
   "count": 16080,
   "sample": {
    "id": "Tag0_TagClass203",
    "type": "HAS_TYPE",
    "direction": "out",
    "entityA": {
     "id": "0",
     "type": "Tag"
    },
    "entityB": {
     "id": "203",
     "type": "TagClass"
    }
   },
   "about": "The class of a tag. 16,080 in SF0.1."
  },
  {
   "type": "IS_SUBCLASS_OF",
   "pairs": [
    [
     "TagClass",
     "TagClass"
    ]
   ],
   "props": [],
   "index": [
    "is_subclass_of"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 140,
   "count": 70,
   "sample": {
    "id": "TagClass201_TagClass200",
    "type": "IS_SUBCLASS_OF",
    "direction": "out",
    "entityA": {
     "id": "201",
     "type": "TagClass"
    },
    "entityB": {
     "id": "200",
     "type": "TagClass"
    }
   },
   "about": "A tag class and its parent class. 70 in SF0.1."
  }
 ],
 "queries": [
  {
   "id": "L1",
   "group": "Short reads",
   "title": "Profile of a person: where do they live (modelled on LDBC IS 1)",
   "cypher": "MATCH (n:Person {id: '19791209300463'})-[:IS_LOCATED_IN]->(c:City) RETURN *",
   "about": "One start person and the city they live in. Modelled on LDBC IS 1, not the published query. Counted from the SF0.1 files: 1 n, 1 c distinct."
  },
  {
   "id": "L2",
   "group": "Short reads",
   "title": "The posts a person wrote (modelled on LDBC IS 2)",
   "cypher": "MATCH (n:Person {id: '2199023256816'})<-[:HAS_CREATOR]-(m:Post) RETURN *",
   "about": "Every post of the person with the most posts. LDBC's read orders them by date and keeps ten. Modelled on LDBC IS 2, not the published query. Counted from the SF0.1 files: 1 n, 473 m distinct."
  },
  {
   "id": "L3",
   "group": "Short reads",
   "title": "Friends of a person (modelled on LDBC IS 3)",
   "cypher": "MATCH (n:Person {id: '19791209300463'})-[:KNOWS]-(f:Person) RETURN *",
   "about": "KNOWS is stored once per friendship; the undirected pattern finds each friend whichever way it was written. Modelled on LDBC IS 3, not the published query. Counted from the SF0.1 files: 1 n, 1 f distinct."
  },
  {
   "id": "L4",
   "group": "Short reads",
   "title": "Who wrote a comment (modelled on LDBC IS 5)",
   "cypher": "MATCH (m:Comment {id: '32485'})-[:HAS_CREATOR]->(p:Person) RETURN *",
   "about": "A comment and its creator. Modelled on LDBC IS 5, not the published query. Counted from the SF0.1 files: 1 m, 1 p distinct."
  },
  {
   "id": "L5",
   "group": "Short reads",
   "title": "Forum of a post and its moderator (modelled on LDBC IS 6)",
   "cypher": "MATCH (m:Post {id: '3'})<-[:CONTAINER_OF]-(f:Forum)-[:HAS_MODERATOR]->(mod:Person) RETURN *",
   "about": "Two hops from a post: its forum, then the forum's moderator. Modelled on LDBC IS 6, not the published query. Counted from the SF0.1 files: 1 m, 1 f, 1 mod distinct."
  },
  {
   "id": "L6",
   "group": "Short reads",
   "title": "Replies to a post and who wrote them (modelled on LDBC IS 7)",
   "cypher": "MATCH (m:Post {id: '893353237791'})<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) RETURN *",
   "about": "The post with the most direct replies, the replying comments and their authors. Modelled on LDBC IS 7, not the published query. Counted from the SF0.1 files: 1 m, 19 c, 11 a distinct."
  },
  {
   "id": "L7",
   "group": "Complex reads",
   "title": "Posts of friends up to a date (modelled on LDBC IC 2)",
   "cypher": "MATCH (p:Person {id: '19791209300463'})-[:KNOWS]-(f:Person)<-[:HAS_CREATOR]-(m:Post) WHERE m.creationDate <= 1309194325234 RETURN *",
   "about": "A filter on a property of the last node (epoch milliseconds, as LDBC stores dates). The cutoff is the median post date. LDBC's read orders by date and keeps twenty. Modelled on LDBC IC 2, not the published query. Counted from the SF0.1 files: 1 p, 1 f, 24 m distinct."
  },
  {
   "id": "L8",
   "group": "Complex reads",
   "title": "Friends within three hops named Jie (modelled on LDBC IC 1)",
   "cypher": "MATCH (p:Person {id: '19791209300463'})-[:KNOWS*1..3]-(f:Person {firstName: 'Jie'}) RETURN *",
   "about": "A variable-length path, one row per walk (F2.2). LDBC's read keeps each friend once at the shortest distance (shortestPath); this one lists every walk. Modelled on LDBC IC 1, not the published query. Counted from the SF0.1 files: 1 p, 10 f distinct and 56 rows (one per walk)."
  },
  {
   "id": "L9",
   "group": "Complex reads",
   "title": "Comments that replied to a person's posts (modelled on LDBC IC 8)",
   "cypher": "MATCH (p:Person {id: '2199023256816'})<-[:HAS_CREATOR]-(m:Post)<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) RETURN *",
   "about": "Four hops, going against and then with the arrows: the person's posts, their replies, the repliers. Modelled on LDBC IC 8, not the published query. Counted from the SF0.1 files: 1 p, 210 m, 1070 c, 241 a distinct."
  },
  {
   "id": "L10",
   "group": "Complex reads",
   "title": "Friends within two hops who work in China since before 2006 (modelled on LDBC IC 11)",
   "cypher": "MATCH (p:Person {id: '19791209300463'})-[:KNOWS*1..2]-(f:Person)-[w:WORK_AT]->(c:Company)-[:IS_LOCATED_IN]->(k:Country {name: 'China'}) WHERE w.workFrom < 2006 RETURN *",
   "about": "A variable-length hop followed by fixed hops, a filter on the relationship's own property (workFrom) and a filter on the end node. Modelled on LDBC IC 11, not the published query. Counted from the SF0.1 files: 1 p, 8 f, 16 c, 1 k distinct and 21 rows (one per walk). Not recorded: on SF0.1 the engine stops this query on its default traversal budget (maxPaths 100000 at the hop from f back to p), so there is no answer to show; the same pattern stopped at the Company hop does answer.",
   "unrecorded": "on SF0.1 the engine stops this query on its default traversal budget (maxPaths 100000 at the hop from f back to p), so there is no answer to show; the same pattern stopped at the Company hop does answer"
  },
  {
   "id": "L11",
   "group": "Complex reads",
   "title": "Tag classes up to three levels below Thing (modelled on LDBC IC 12)",
   "cypher": "MATCH (tc:TagClass {name: 'Thing'})<-[:IS_SUBCLASS_OF*1..3]-(sub:TagClass) RETURN *",
   "about": "A variable-length walk up a class hierarchy, the shape of IC12's tag-class chain. Modelled on LDBC IC 12, not the published query. Counted from the SF0.1 files: 1 tc, 34 sub distinct and 34 rows (one per walk)."
  }
 ]
};
