/* The IMDb example page's data: ontology, index layout, counts, sample documents and queries.
   Everything is computed from the generated stand-in data (examples/imdb/imdb_fixture.py), not from IMDb's files:
   examples/imdb/make_page_data.py writes this file, docker/e2e/doc_queries.py (imdb_check) runs every query against
   a live engine and compares the answer with the one examples/imdb/imdb_expected.py computes. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "imdb",
 "ontology": "Imdb",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Person": -90,
  "Title": 90
 },
 "start": "Person",
 "countNote": "These are the counts of the generated example data. A relationship is counted once, though it is stored twice.",
 "entities": [
  {
   "type": "Person",
   "color": "c1",
   "x": 230,
   "y": 330,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "birthYear",
     "int"
    ],
    [
     "deathYear",
     "int"
    ]
   ],
   "index": [
    "imdb_person"
   ],
   "partition": "static",
   "nested": [],
   "docs": 441,
   "sample": {
    "id": "nm0000002",
    "type": "Person",
    "name": "Luca Maddox",
    "birthYear": "1976"
   },
   "about": "Everyone credited as an actor, actress, director, writer or producer. The id is IMDb's nconst."
  },
  {
   "type": "Title",
   "color": "c2",
   "x": 610,
   "y": 330,
   "label": "title",
   "props": [
    [
     "title",
     "text"
    ],
    [
     "titleType",
     "string"
    ],
    [
     "year",
     "int"
    ],
    [
     "runtime",
     "int"
    ],
    [
     "rating",
     "float"
    ],
    [
     "votes",
     "int"
    ]
   ],
   "index": [
    "imdb_title"
   ],
   "partition": "static",
   "nested": [],
   "docs": 221,
   "sample": {
    "id": "tt0000103",
    "type": "Title",
    "title": "The Burning Horizon",
    "titleType": "movie",
    "year": "1985",
    "runtime": "83",
    "rating": "7.5",
    "votes": "269"
   },
   "about": "Movies, series and episodes, with the year, runtime, rating and votes. The id is IMDb's tconst; titleType says which kind."
  },
  {
   "type": "Genre",
   "color": "c3",
   "x": 860,
   "y": 140,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ]
   ],
   "index": [
    "imdb_genre"
   ],
   "partition": "static",
   "nested": [],
   "docs": 10,
   "sample": {
    "id": "Adventure",
    "type": "Genre",
    "name": "Adventure"
   },
   "about": "One per genre name; a title has up to three."
  }
 ],
 "relations": [
  {
   "type": "ActedIn",
   "pairs": [
    [
     "Person",
     "Title"
    ]
   ],
   "props": [
    [
     "character",
     "text"
    ],
    [
     "ordering",
     "int"
    ]
   ],
   "index": [
    "imdb_actedin"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 1626,
   "count": 813,
   "sample": {
    "id": "nm0000002_tt0000244",
    "type": "ActedIn",
    "direction": "out",
    "character": "Doctor Dalton",
    "ordering": "3",
    "entityA": {
     "id": "nm0000002",
     "type": "Person"
    },
    "entityB": {
     "id": "tt0000244",
     "type": "Title"
    }
   },
   "about": "An actor or actress in a title, with the character and the billing order from title.principals."
  },
  {
   "type": "Directed",
   "pairs": [
    [
     "Person",
     "Title"
    ]
   ],
   "props": [],
   "index": [
    "imdb_directed"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 472,
   "count": 236,
   "sample": {
    "id": "nm0000005_tt0000172",
    "type": "Directed",
    "direction": "out",
    "entityA": {
     "id": "nm0000005",
     "type": "Person"
    },
    "entityB": {
     "id": "tt0000172",
     "type": "Title"
    }
   },
   "about": "A director of a title (title.principals, category director)."
  },
  {
   "type": "Wrote",
   "pairs": [
    [
     "Person",
     "Title"
    ]
   ],
   "props": [],
   "index": [
    "imdb_wrote"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 500,
   "count": 250,
   "sample": {
    "id": "nm0000003_tt0000178",
    "type": "Wrote",
    "direction": "out",
    "entityA": {
     "id": "nm0000003",
     "type": "Person"
    },
    "entityB": {
     "id": "tt0000178",
     "type": "Title"
    }
   },
   "about": "A writer of a title (title.principals, category writer)."
  },
  {
   "type": "Produced",
   "pairs": [
    [
     "Person",
     "Title"
    ]
   ],
   "props": [],
   "index": [
    "imdb_produced"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 502,
   "count": 251,
   "sample": {
    "id": "nm0000004_tt0000214",
    "type": "Produced",
    "direction": "out",
    "entityA": {
     "id": "nm0000004",
     "type": "Person"
    },
    "entityB": {
     "id": "tt0000214",
     "type": "Title"
    }
   },
   "about": "A producer of a title (title.principals, category producer)."
  },
  {
   "type": "HasGenre",
   "pairs": [
    [
     "Title",
     "Genre"
    ]
   ],
   "props": [],
   "index": [
    "imdb_hasgenre"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 802,
   "count": 401,
   "sample": {
    "id": "tt0000103_Drama",
    "type": "HasGenre",
    "direction": "out",
    "entityA": {
     "id": "tt0000103",
     "type": "Title"
    },
    "entityB": {
     "id": "Drama",
     "type": "Genre"
    }
   },
   "about": "A title and each of its genres (the comma-separated genres column of title.basics)."
  },
  {
   "type": "EpisodeOf",
   "pairs": [
    [
     "Title",
     "Title"
    ]
   ],
   "props": [
    [
     "season",
     "int"
    ],
    [
     "number",
     "int"
    ]
   ],
   "index": [
    "imdb_episodeof"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 106,
   "count": 53,
   "sample": {
    "id": "tt0000574_tt0000571",
    "type": "EpisodeOf",
    "direction": "out",
    "season": "1",
    "number": "1",
    "entityA": {
     "id": "tt0000574",
     "type": "Title"
    },
    "entityB": {
     "id": "tt0000571",
     "type": "Title"
    }
   },
   "about": "An episode and its series, with the season and episode number (title.episode)."
  },
  {
   "type": "CoStar",
   "pairs": [
    [
     "Person",
     "Person"
    ]
   ],
   "props": [
    [
     "titles",
     "int"
    ]
   ],
   "index": [
    "imdb_costar"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 2006,
   "count": 1003,
   "sample": {
    "id": "nm0000002_nm0000014",
    "type": "CoStar",
    "direction": "out",
    "titles": 1,
    "entityA": {
     "id": "nm0000002",
     "type": "Person"
    },
    "entityB": {
     "id": "nm0000014",
     "type": "Person"
    }
   },
   "about": "Two actors who share at least one title, with how many. Not in the IMDb files: the loader computes one per pair. shortestPath() and [:CoStar*2..3] walk it, because they follow a relationship from a type back to itself."
  },
  {
   "type": "WorkedWith",
   "pairs": [
    [
     "Person",
     "Person"
    ]
   ],
   "props": [
    [
     "titles",
     "int"
    ]
   ],
   "index": [
    "imdb_workedwith"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 1376,
   "count": 688,
   "sample": {
    "id": "nm0000005_nm0000071",
    "type": "WorkedWith",
    "direction": "out",
    "titles": 1,
    "entityA": {
     "id": "nm0000005",
     "type": "Person"
    },
    "entityB": {
     "id": "nm0000071",
     "type": "Person"
    }
   },
   "about": "A director and an actor who share titles, with how many. Computed by the loader, one per pair: it answers 'who keeps working together' without an aggregate."
  }
 ],
 "queries": [
  {
   "id": "I1",
   "group": "Start here",
   "title": "A person's filmography",
   "about": "Every title Orson Hale acted in, with the character and the billing order on the relationship. The example data answers with 20 relationships.",
   "cypher": "MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = 'Orson Hale' RETURN *"
  },
  {
   "id": "I2",
   "group": "Co-stars",
   "title": "Co-stars through their titles",
   "about": "Everyone who shared a title with Orson Hale: person, title, person. Only the second person is returned. The example data answers with 48 people.",
   "cypher": "MATCH (a:Person)-[:ActedIn]->(t:Title)<-[:ActedIn]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b"
  },
  {
   "id": "I3",
   "group": "Co-stars",
   "title": "The same answer from the CoStar relationship",
   "about": "CoStar joins two actors who shared a title, so one hop answers what I2 needed two for. The loader computes it. The example data answers with 48 people.",
   "cypher": "MATCH (a:Person)-[:CoStar]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b"
  },
  {
   "id": "I4",
   "group": "Paths",
   "title": "Degrees of separation: Orson Hale to Sofia Fairchild",
   "about": "The shortest chain of co-stars between two actors, one path with 4 relationships (shortestPath() needs both ends named and a bound; the engine's default maximum is 4). The example data answers with one path of 4 relationships.",
   "cypher": "MATCH p = shortestPath((a:Person)-[:CoStar*..4]-(b:Person)) WHERE a.name = 'Orson Hale' AND b.name = 'Sofia Fairchild' RETURN p"
  },
  {
   "id": "I5",
   "group": "Paths",
   "title": "Co-stars of co-stars",
   "about": "Every walk of exactly two CoStar relationships from Mira Underhill: one row per walk, a walk never uses the same relationship twice, so the person it started from is not its own co-star's co-star. The example data answers with 106 rows.",
   "cypher": "MATCH (a:Person)-[:CoStar*2]-(b:Person) WHERE a.name = 'Mira Underhill' RETURN b"
  },
  {
   "id": "I6",
   "group": "Paths",
   "title": "Every way from Mira Underhill to Ada Marsh in two or three hops",
   "about": "Variable-length paths between two named actors: each row is one walk, not the shortest. The example data answers with 17 rows.",
   "cypher": "MATCH p = (a:Person)-[:CoStar*2..3]-(b:Person) WHERE a.name = 'Mira Underhill' AND b.name = 'Ada Marsh' RETURN p"
  },
  {
   "id": "I7",
   "group": "Pairs",
   "title": "Actors who worked with Orson Radcliffe more than once",
   "about": "WorkedWith joins a director to an actor and counts the titles they share; the loader computes it. The example data answers with 6 relationships.",
   "cypher": "MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE d.name = 'Orson Radcliffe' AND w.titles >= 2 RETURN *"
  },
  {
   "id": "I8",
   "group": "Pairs",
   "title": "Every director and actor pair that recurs",
   "about": "The same condition with no director named: all the pairs in the data. The example data answers with 62 relationships.",
   "cypher": "MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE w.titles >= 2 RETURN *"
  },
  {
   "id": "I9",
   "group": "Pairs",
   "title": "Everyone who worked with Orson Radcliffe",
   "about": "Actors of the titles Orson Radcliffe directed. Those of the 319 actors in the data who are not in this answer never worked with the director (a pattern predicate, planned as F42, will say it in one query). The example data answers with 46 people.",
   "cypher": "MATCH (d:Person)-[:Directed]->(t:Title)<-[:ActedIn]-(a:Person) WHERE d.name = 'Orson Radcliffe' RETURN a"
  },
  {
   "id": "I10",
   "group": "Not",
   "title": "Orson Hale's credits that are not films",
   "about": "NOT negates the condition on the title: series and episodes. The example data answers with 3 titles.",
   "cypher": "MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = 'Orson Hale' AND NOT t.titleType = 'movie' RETURN t"
  },
  {
   "id": "I11",
   "group": "Text",
   "title": "Who acted in a title with 'harbor' in its name",
   "about": "search.match is a full-text match on the analysed title, inside a pattern. The example data answers with 35 relationships.",
   "cypher": "MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(t.title, 'harbor') RETURN *"
  },
  {
   "id": "I12",
   "group": "Text",
   "title": "Titles named 'savage harbor'",
   "about": "search.match_phrase wants the words next to each other, in order. The example data answers with 1 titles.",
   "cypher": "MATCH (t:Title) WHERE search.match_phrase(t.title, 'savage harbor') RETURN t"
  },
  {
   "id": "I13",
   "group": "Text",
   "title": "Credits for a character called Captain",
   "about": "The character is a property of the ActedIn relationship; search.match works on it too. The example data answers with 106 relationships.",
   "cypher": "MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(a.character, 'captain') RETURN *"
  }
 ]
};
