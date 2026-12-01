/* The Flights example page's data: ontology, index layout, stored documents, queries and the projection walkthrough.
   Facts (types, properties, index names, document counts, samples) come from examples/flights (ontology/Flights.json, load_flights.py) and from the indices of an engine
   with the data loaded; docker/e2e/record_example_pages.py checks every query against a live engine and records its
   result into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "flights",
 "ontology": "Flights",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Airport": 0
 },
 "start": "Flight",
 "entities": [
  {
   "type": "Airport",
   "color": "c3",
   "x": 760,
   "y": 300,
   "label": "id",
   "props": [
    [
     "name",
     "text"
    ],
    [
     "city",
     "string"
    ],
    [
     "country",
     "string"
    ],
    [
     "region",
     "string"
    ],
    [
     "location",
     "geo"
    ]
   ],
   "index": [
    "airport"
   ],
   "partition": "static",
   "nested": [],
   "docs": 156,
   "sample": {
    "id": "ADL",
    "type": "Airport",
    "city": "Adelaide",
    "country": "AU",
    "location": "-34.945,138.531006",
    "name": "Adelaide International Airport",
    "region": "SE-BD"
   },
   "about": "The 156 airports of the sample, keyed by their code (SYD, FRA, …), with city, country, region and location."
  },
  {
   "type": "Carrier",
   "color": "c4",
   "x": 170,
   "y": 300,
   "label": "name",
   "props": [
    [
     "name",
     "text"
    ]
   ],
   "index": [
    "carrier"
   ],
   "partition": "static",
   "nested": [],
   "docs": 4,
   "sample": {
    "id": "OpenSearch-Air",
    "type": "Carrier",
    "name": "OpenSearch-Air"
   },
   "about": "The sample's four carriers."
  },
  {
   "type": "Flight",
   "color": "c1",
   "x": 470,
   "y": 300,
   "label": "flightNum",
   "props": [
    [
     "flightNum",
     "string"
    ],
    [
     "timestamp",
     "date"
    ],
    [
     "dayOfWeek",
     "int"
    ],
    [
     "price",
     "float"
    ],
    [
     "distanceKm",
     "float"
    ],
    [
     "durationMin",
     "float"
    ],
    [
     "delayMin",
     "int"
    ],
    [
     "delayed",
     "string"
    ],
    [
     "delayType",
     "string"
    ],
    [
     "cancelled",
     "string"
    ],
    [
     "originWeather",
     "string"
    ],
    [
     "destWeather",
     "string"
    ]
   ],
   "index": [
    "flight"
   ],
   "partition": "static",
   "nested": [],
   "docs": 13059,
   "sample": {
    "id": "00DRRXR",
    "type": "Flight",
    "cancelled": "false",
    "dayOfWeek": "3",
    "delayed": "true",
    "delayMin": "255",
    "delayType": "NAS Delay",
    "destWeather": "Rain",
    "distanceKm": "11260.6",
    "durationMin": "958.8",
    "flightNum": "00DRRXR",
    "originWeather": "Heavy Fog",
    "price": "651.14",
    "timestamp": "2018-01-11 13:05:15.000"
   },
   "about": "13,059 flights, with the ticket price, distance, duration, delay and the weather at both ends."
  }
 ],
 "relations": [
  {
   "type": "DepartsFrom",
   "pairs": [
    [
     "Flight",
     "Airport"
    ]
   ],
   "props": [],
   "index": [
    "departsfrom"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 26118,
   "count": 13059,
   "sample": {
    "id": "00882F6_dep",
    "type": "DepartsFrom",
    "direction": "out",
    "entityA": {
     "id": "00882F6",
     "type": "Flight"
    },
    "entityB": {
     "id": "MI11",
     "type": "Airport"
    }
   },
   "about": "The airport a flight leaves from."
  },
  {
   "type": "ArrivesAt",
   "pairs": [
    [
     "Flight",
     "Airport"
    ]
   ],
   "props": [],
   "index": [
    "arrivesat"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 26118,
   "count": 13059,
   "sample": {
    "id": "00CGX81_arr",
    "type": "ArrivesAt",
    "direction": "out",
    "entityA": {
     "id": "00CGX81",
     "type": "Flight"
    },
    "entityB": {
     "id": "MI11",
     "type": "Airport"
    }
   },
   "about": "The airport a flight lands at."
  },
  {
   "type": "OperatedBy",
   "pairs": [
    [
     "Flight",
     "Carrier"
    ]
   ],
   "props": [],
   "index": [
    "operatedby"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 26118,
   "count": 13059,
   "sample": {
    "id": "00882F6_op",
    "type": "OperatedBy",
    "direction": "out",
    "entityA": {
     "id": "00882F6",
     "type": "Flight"
    },
    "entityB": {
     "id": "Logstash Airways",
     "type": "Carrier"
    }
   },
   "about": "The carrier that flies it."
  },
  {
   "type": "Route",
   "pairs": [
    [
     "Airport",
     "Airport"
    ]
   ],
   "props": [
    [
     "flights",
     "int"
    ],
    [
     "minPrice",
     "float"
    ],
    [
     "avgPrice",
     "float"
    ],
    [
     "distanceKm",
     "float"
    ]
   ],
   "index": [
    "route"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 10914,
   "count": 5457,
   "sample": {
    "id": "ABQ_EZE",
    "type": "Route",
    "direction": "out",
    "avgPrice": "424.91",
    "distanceKm": "9208.2",
    "flights": "1",
    "minPrice": "424.91",
    "entityA": {
     "id": "ABQ",
     "type": "Airport"
    },
    "entityB": {
     "id": "EZE",
     "type": "Airport"
    }
   },
   "about": "One per origin and destination pair that has flights, with the number of flights and the lowest and average ticket price. The loader derives it; it isn't in the sample.",
   "physicalNote": "The sample also has 602 flights from an airport to itself; they get no route."
  }
 ],
 "queries": [
  {
   "id": "F1",
   "group": "Start here",
   "title": "The carriers",
   "cypher": "Match (c:Carrier) return *",
   "about": "The four carriers of the sample.",
   "physical": "One search on the <code>carrier</code> index."
  },
  {
   "id": "F2",
   "group": "Start here",
   "title": "Australia's airports",
   "cypher": "Match (a:Airport {country: 'AU'}) return *",
   "about": "A property map filters on the node's fields."
  },
  {
   "id": "F3",
   "group": "One hop",
   "title": "Departures from Sydney",
   "cypher": "Match (f:Flight)-[d:DepartsFrom]->(a:Airport {id: 'SYD'}) return *",
   "about": "Every flight that leaves SYD.",
   "physical": "The planner starts at the one airport and follows DepartsFrom backwards, through the <code>.in</code> copies of the relationship."
  },
  {
   "id": "F4",
   "group": "One hop",
   "title": "Cancelled flights, with their carrier",
   "cypher": "Match (f:Flight {cancelled: 'true'})-[o:OperatedBy]->(c:Carrier) return *",
   "about": "The sample's cancelled flights and who flies them."
  },
  {
   "id": "F5",
   "group": "One hop",
   "title": "Weather delays, and where they left from",
   "cypher": "Match (f:Flight {delayType: 'Weather Delay'})-[d:DepartsFrom]->(a:Airport) return *",
   "about": "Flights held up by the weather, and their origin airport."
  },
  {
   "id": "F6",
   "group": "Patterns",
   "title": "Where Sydney flies",
   "cypher": "Match (o:Airport {id: 'SYD'})<-[d:DepartsFrom]-(f:Flight)-[x:ArrivesAt]->(t:Airport) return *",
   "about": "From SYD through each flight to its destination. The sample's 14 flights from SYD back to SYD aren't in the result: the engine doesn't bind two nodes of a pattern (<code>o</code> and <code>t</code>) to the same airport."
  },
  {
   "id": "F7",
   "group": "Patterns",
   "title": "Routes out of Sydney under 650 on average",
   "cypher": "Match (a:Airport {id: 'SYD'})-[r:Route]->(b:Airport) where r.avgPrice < 650 return *",
   "about": "A condition on a relationship's field: Route carries the average ticket price.",
   "physical": "The condition is applied in the same search on <code>route</code> that follows the hop."
  },
  {
   "id": "F8",
   "group": "Patterns",
   "title": "Long delays out of Australia, with the carrier",
   "cypher": "Match (f:Flight)-[o:OperatedBy]->(c:Carrier), (f:Flight)-[d:DepartsFrom]->(a:Airport {country: 'AU'}) where f.delayMin > 60 return *",
   "about": "Two patterns joined on the flight: delayed more than an hour, leaving from an Australian airport."
  },
  {
   "id": "FP",
   "group": "Aggregation",
   "title": "Delays over two hours, by carrier",
   "cypher": "Match (f:Flight)-[o:OperatedBy]->(c:Carrier) where f.delayMin > 120 return *",
   "about": "The query the projection walkthrough uses: 2,220 rows, one per delayed flight. Project it to see which carriers and which kinds of delay dominate."
  }
 ],
 "projection": {
  "query": "FP",
  "facets": [
   [
    "c",
    "name",
    "Carrier"
   ],
   [
    "f",
    "delayType",
    "Flight"
   ],
   [
    "f",
    "price",
    "Flight"
   ],
   [
    "f",
    "originWeather",
    "Flight"
   ]
  ],
  "issue": "Fixed in 0.13: each ontology saves to its own <code>projection_&lt;ontology&gt;</code> index (<a href=\"https://github.com/YANG-DB/yang-db/blob/main/docs/revival/ROADMAP.md\">ROADMAP F22.3</a>)."
 },
 "reshape": {
  "source": {
   "FlightNum": "9HY9SWR",
   "DestCountry": "AU",
   "OriginWeather": "Sunny",
   "OriginCityName": "Frankfurt am Main",
   "AvgTicketPrice": 841.2656419677076,
   "DistanceMiles": 10247.856675613455,
   "FlightDelay": false,
   "DestWeather": "Rain",
   "Dest": "Sydney Kingsford Smith International Airport",
   "FlightDelayType": "No Delay",
   "OriginCountry": "DE",
   "dayOfWeek": 0,
   "DistanceKilometers": 16492.32665375846,
   "timestamp": "2018-01-01T00:00:00",
   "DestLocation": {
    "lat": "-33.94609833",
    "lon": "151.177002"
   },
   "DestAirportID": "SYD",
   "Carrier": "OpenSearch Dashboards Airlines",
   "Cancelled": false,
   "FlightTimeMin": 1030.7704158599038,
   "Origin": "Frankfurt am Main Airport",
   "OriginLocation": {
    "lat": "50.033333",
    "lon": "8.570556"
   },
   "DestRegion": "SE-BD",
   "OriginAirportID": "FRA",
   "OriginRegion": "DE-HE",
   "DestCityName": "Sydney",
   "FlightTimeHour": 17.179506930998397,
   "FlightDelayMin": 0
  },
  "index": "opensearch_dashboards_sample_data_flights",
  "dropped": [
   "DistanceMiles",
   "FlightTimeHour"
  ],
  "targets": [
   {
    "type": "Flight",
    "index": "flight",
    "doc": {
     "id": "9HY9SWR",
     "type": "Flight",
     "flightNum": "9HY9SWR",
     "timestamp": "2018-01-01 00:00:00.000",
     "dayOfWeek": "0",
     "price": "841.27",
     "distanceKm": "16492.3",
     "durationMin": "1030.8",
     "delayMin": "0",
     "delayed": "false",
     "delayType": "No Delay",
     "cancelled": "false",
     "originWeather": "Sunny",
     "destWeather": "Rain"
    },
    "from": {
     "id": "FlightNum",
     "flightNum": "FlightNum",
     "timestamp": "timestamp",
     "dayOfWeek": "dayOfWeek",
     "price": "AvgTicketPrice",
     "distanceKm": "DistanceKilometers",
     "durationMin": "FlightTimeMin",
     "delayMin": "FlightDelayMin",
     "delayed": "FlightDelay",
     "delayType": "FlightDelayType",
     "cancelled": "Cancelled",
     "originWeather": "OriginWeather",
     "destWeather": "DestWeather"
    }
   },
   {
    "type": "Airport",
    "index": "airport",
    "doc": {
     "id": "FRA",
     "type": "Airport",
     "name": "Frankfurt am Main Airport",
     "city": "Frankfurt am Main",
     "country": "DE",
     "region": "DE-HE",
     "location": "50.033333,8.570556"
    },
    "from": {
     "id": "OriginAirportID",
     "name": "Origin",
     "city": "OriginCityName",
     "country": "OriginCountry",
     "region": "OriginRegion",
     "location": "OriginLocation"
    }
   },
   {
    "type": "Airport",
    "index": "airport",
    "doc": {
     "id": "SYD",
     "type": "Airport",
     "name": "Sydney Kingsford Smith International Airport",
     "city": "Sydney",
     "country": "AU",
     "region": "SE-BD",
     "location": "-33.94609833,151.177002"
    },
    "from": {
     "id": "DestAirportID",
     "name": "Dest",
     "city": "DestCityName",
     "country": "DestCountry",
     "region": "DestRegion",
     "location": "DestLocation"
    }
   },
   {
    "type": "Carrier",
    "index": "carrier",
    "doc": {
     "id": "OpenSearch Dashboards Airlines",
     "type": "Carrier",
     "name": "OpenSearch Dashboards Airlines"
    },
    "from": {
     "id": "Carrier",
     "name": "Carrier"
    }
   },
   {
    "type": "DepartsFrom",
    "index": "departsfrom",
    "doc": {
     "id": "9HY9SWR_dep",
     "type": "DepartsFrom",
     "direction": "out",
     "entityA": {
      "id": "9HY9SWR",
      "type": "Flight"
     },
     "entityB": {
      "id": "FRA",
      "type": "Airport"
     }
    },
    "from": {
     "entityA": "FlightNum",
     "entityB": "OriginAirportID"
    }
   },
   {
    "type": "ArrivesAt",
    "index": "arrivesat",
    "doc": {
     "id": "9HY9SWR_arr",
     "type": "ArrivesAt",
     "direction": "out",
     "entityA": {
      "id": "9HY9SWR",
      "type": "Flight"
     },
     "entityB": {
      "id": "SYD",
      "type": "Airport"
     }
    },
    "from": {
     "entityA": "FlightNum",
     "entityB": "DestAirportID"
    }
   },
   {
    "type": "OperatedBy",
    "index": "operatedby",
    "doc": {
     "id": "9HY9SWR_op",
     "type": "OperatedBy",
     "direction": "out",
     "entityA": {
      "id": "9HY9SWR",
      "type": "Flight"
     },
     "entityB": {
      "id": "OpenSearch Dashboards Airlines",
      "type": "Carrier"
     }
    },
    "from": {
     "entityA": "FlightNum",
     "entityB": "Carrier"
    }
   },
   {
    "type": "Route",
    "index": "route",
    "doc": {
     "id": "FRA_SYD",
     "type": "Route",
     "direction": "out",
     "entityA": {
      "id": "FRA",
      "type": "Airport"
     },
     "entityB": {
      "id": "SYD",
      "type": "Airport"
     },
     "flights": "5",
     "minPrice": "560.37",
     "avgPrice": "785.83",
     "distanceKm": "16492.3"
    },
    "from": {
     "entityA": "OriginAirportID",
     "entityB": "DestAirportID",
     "flights": "FlightNum",
     "minPrice": "AvgTicketPrice",
     "avgPrice": "AvgTicketPrice",
     "distanceKm": "DistanceKilometers"
    },
    "note": "Over all 5 flights from FRA to SYD in the sample."
   }
  ]
 },
 "layouts": [
  {
   "id": "reshaped",
   "label": "Reshaped copy",
   "title": "The sample split into entity and relationship indices by examples/flights/load_flights.py",
   "ontology": "Flights",
   "recorded": "recorded.js"
  },
  {
   "id": "inplace",
   "label": "The index as it is",
   "title": "The sample index Dashboards creates, queried as it is (FlightEvents, ROADMAP F21)",
   "ontology": "FlightEvents",
   "recorded": "recorded-inplace.js",
   "drop": [
    "Route",
    "F7"
   ],
   "countNote": "Airports and carriers are counted as the distinct values of their fields. Each relationship is a field of a flight document, so each type counts once per flight.",
   "types": {
    "Flight": {
     "index": [
      "opensearch_dashboards_sample_data_flights"
     ],
     "layout": "event",
     "idField": "FlightNum",
     "docs": 13059,
     "sample": {
      "FlightNum": "9HY9SWR",
      "DestCountry": "AU",
      "OriginWeather": "Sunny",
      "OriginCityName": "Frankfurt am Main",
      "AvgTicketPrice": 841.2656419677076,
      "DistanceMiles": 10247.856675613455,
      "FlightDelay": false,
      "DestWeather": "Rain",
      "Dest": "Sydney Kingsford Smith International Airport",
      "FlightDelayType": "No Delay",
      "OriginCountry": "DE",
      "dayOfWeek": 0,
      "DistanceKilometers": 16492.32665375846,
      "timestamp": "2018-01-01T00:00:00",
      "DestLocation": {
       "lat": "-33.94609833",
       "lon": "151.177002"
      },
      "DestAirportID": "SYD",
      "Carrier": "OpenSearch Dashboards Airlines",
      "Cancelled": false,
      "FlightTimeMin": 1030.7704158599038,
      "Origin": "Frankfurt am Main Airport",
      "OriginLocation": {
       "lat": "50.033333",
       "lon": "8.570556"
      },
      "DestRegion": "SE-BD",
      "OriginAirportID": "FRA",
      "OriginRegion": "DE-HE",
      "DestCityName": "Sydney",
      "FlightTimeHour": 17.179506930998397,
      "FlightDelayMin": 0
     },
     "lookup": "curl 'localhost:9200/opensearch_dashboards_sample_data_flights/_search?q=FlightNum:9HY9SWR'",
     "about": "13,059 flights, one per document of the sample index, as Dashboards writes it. A flight's id is its <code>FlightNum</code>; <code>price</code> is <code>AvgTicketPrice</code>, <code>delayType</code> is <code>FlightDelayType</code>, and so on."
    },
    "Airport": {
     "index": [],
     "docs": null,
     "count": 156,
     "derivedFrom": "OriginAirportID, DestAirportID",
     "sample": null,
     "about": "The 156 airports, each a value of <code>OriginAirportID</code> or <code>DestAirportID</code>. Name, city, country, region and location come from the flight's matching side fields."
    },
    "Carrier": {
     "index": [],
     "docs": null,
     "count": 4,
     "derivedFrom": "Carrier",
     "sample": null,
     "about": "The four carriers, each a value of <code>Carrier</code>: the id is the name."
    },
    "DepartsFrom": {
     "index": [
      "opensearch_dashboards_sample_data_flights"
     ],
     "layout": "field",
     "field": "OriginAirportID",
     "docs": null,
     "count": 13059,
     "sample": {
      "FlightNum": "9HY9SWR",
      "DestCountry": "AU",
      "OriginWeather": "Sunny",
      "OriginCityName": "Frankfurt am Main",
      "AvgTicketPrice": 841.2656419677076,
      "DistanceMiles": 10247.856675613455,
      "FlightDelay": false,
      "DestWeather": "Rain",
      "Dest": "Sydney Kingsford Smith International Airport",
      "FlightDelayType": "No Delay",
      "OriginCountry": "DE",
      "dayOfWeek": 0,
      "DistanceKilometers": 16492.32665375846,
      "timestamp": "2018-01-01T00:00:00",
      "DestLocation": {
       "lat": "-33.94609833",
       "lon": "151.177002"
      },
      "DestAirportID": "SYD",
      "Carrier": "OpenSearch Dashboards Airlines",
      "Cancelled": false,
      "FlightTimeMin": 1030.7704158599038,
      "Origin": "Frankfurt am Main Airport",
      "OriginLocation": {
       "lat": "50.033333",
       "lon": "8.570556"
      },
      "DestRegion": "SE-BD",
      "OriginAirportID": "FRA",
      "OriginRegion": "DE-HE",
      "DestCityName": "Sydney",
      "FlightTimeHour": 17.179506930998397,
      "FlightDelayMin": 0
     },
     "lookup": "curl 'localhost:9200/opensearch_dashboards_sample_data_flights/_search?q=FlightNum:9HY9SWR'",
     "partitions": null,
     "about": "The airport a flight leaves from: its <code>OriginAirportID</code>."
    },
    "ArrivesAt": {
     "index": [
      "opensearch_dashboards_sample_data_flights"
     ],
     "layout": "field",
     "field": "DestAirportID",
     "docs": null,
     "count": 13059,
     "sample": {
      "FlightNum": "9HY9SWR",
      "DestCountry": "AU",
      "OriginWeather": "Sunny",
      "OriginCityName": "Frankfurt am Main",
      "AvgTicketPrice": 841.2656419677076,
      "DistanceMiles": 10247.856675613455,
      "FlightDelay": false,
      "DestWeather": "Rain",
      "Dest": "Sydney Kingsford Smith International Airport",
      "FlightDelayType": "No Delay",
      "OriginCountry": "DE",
      "dayOfWeek": 0,
      "DistanceKilometers": 16492.32665375846,
      "timestamp": "2018-01-01T00:00:00",
      "DestLocation": {
       "lat": "-33.94609833",
       "lon": "151.177002"
      },
      "DestAirportID": "SYD",
      "Carrier": "OpenSearch Dashboards Airlines",
      "Cancelled": false,
      "FlightTimeMin": 1030.7704158599038,
      "Origin": "Frankfurt am Main Airport",
      "OriginLocation": {
       "lat": "50.033333",
       "lon": "8.570556"
      },
      "DestRegion": "SE-BD",
      "OriginAirportID": "FRA",
      "OriginRegion": "DE-HE",
      "DestCityName": "Sydney",
      "FlightTimeHour": 17.179506930998397,
      "FlightDelayMin": 0
     },
     "lookup": "curl 'localhost:9200/opensearch_dashboards_sample_data_flights/_search?q=FlightNum:9HY9SWR'",
     "partitions": null,
     "about": "The airport a flight lands at: its <code>DestAirportID</code>."
    },
    "OperatedBy": {
     "index": [
      "opensearch_dashboards_sample_data_flights"
     ],
     "layout": "field",
     "field": "Carrier",
     "docs": null,
     "count": 13059,
     "sample": {
      "FlightNum": "9HY9SWR",
      "DestCountry": "AU",
      "OriginWeather": "Sunny",
      "OriginCityName": "Frankfurt am Main",
      "AvgTicketPrice": 841.2656419677076,
      "DistanceMiles": 10247.856675613455,
      "FlightDelay": false,
      "DestWeather": "Rain",
      "Dest": "Sydney Kingsford Smith International Airport",
      "FlightDelayType": "No Delay",
      "OriginCountry": "DE",
      "dayOfWeek": 0,
      "DistanceKilometers": 16492.32665375846,
      "timestamp": "2018-01-01T00:00:00",
      "DestLocation": {
       "lat": "-33.94609833",
       "lon": "151.177002"
      },
      "DestAirportID": "SYD",
      "Carrier": "OpenSearch Dashboards Airlines",
      "Cancelled": false,
      "FlightTimeMin": 1030.7704158599038,
      "Origin": "Frankfurt am Main Airport",
      "OriginLocation": {
       "lat": "50.033333",
       "lon": "8.570556"
      },
      "DestRegion": "SE-BD",
      "OriginAirportID": "FRA",
      "OriginRegion": "DE-HE",
      "DestCityName": "Sydney",
      "FlightTimeHour": 17.179506930998397,
      "FlightDelayMin": 0
     },
     "lookup": "curl 'localhost:9200/opensearch_dashboards_sample_data_flights/_search?q=FlightNum:9HY9SWR'",
     "partitions": null,
     "about": "The carrier that flies it: its <code>Carrier</code>."
    }
   },
   "reading": {
    "index": "opensearch_dashboards_sample_data_flights",
    "source": {
     "FlightNum": "9HY9SWR",
     "DestCountry": "AU",
     "OriginWeather": "Sunny",
     "OriginCityName": "Frankfurt am Main",
     "AvgTicketPrice": 841.2656419677076,
     "DistanceMiles": 10247.856675613455,
     "FlightDelay": false,
     "DestWeather": "Rain",
     "Dest": "Sydney Kingsford Smith International Airport",
     "FlightDelayType": "No Delay",
     "OriginCountry": "DE",
     "dayOfWeek": 0,
     "DistanceKilometers": 16492.32665375846,
     "timestamp": "2018-01-01T00:00:00",
     "DestLocation": {
      "lat": "-33.94609833",
      "lon": "151.177002"
     },
     "DestAirportID": "SYD",
     "Carrier": "OpenSearch Dashboards Airlines",
     "Cancelled": false,
     "FlightTimeMin": 1030.7704158599038,
     "Origin": "Frankfurt am Main Airport",
     "OriginLocation": {
      "lat": "50.033333",
      "lon": "8.570556"
     },
     "DestRegion": "SE-BD",
     "OriginAirportID": "FRA",
     "OriginRegion": "DE-HE",
     "DestCityName": "Sydney",
     "FlightTimeHour": 17.179506930998397,
     "FlightDelayMin": 0
    },
    "reads": [
     {
      "type": "Flight",
      "title": "Flight",
      "fields": [
       "FlightNum",
       "AvgTicketPrice",
       "FlightDelayMin",
       "FlightDelayType",
       "FlightDelay",
       "Cancelled",
       "OriginWeather",
       "DestWeather",
       "DistanceKilometers",
       "FlightTimeMin",
       "timestamp",
       "dayOfWeek"
      ],
      "rows": [
       "id: FlightNum",
       "price: AvgTicketPrice",
       "delayMin: FlightDelayMin",
       "delayType, cancelled, weather, …"
      ],
      "note": "One vertex per document, keyed by <code>FlightNum</code>; the <code>_id</code> OpenSearch generated is not used."
     },
     {
      "type": "Airport",
      "title": "DepartsFrom → Airport",
      "fields": [
       "OriginAirportID",
       "Origin",
       "OriginCityName",
       "OriginCountry",
       "OriginRegion",
       "OriginLocation"
      ],
      "rows": [
       "Flight → Airport",
       "id: OriginAirportID",
       "name, city, country, region, location"
      ],
      "note": "Airport is derived: each distinct airport id is a vertex. There is no airport document."
     },
     {
      "type": "Airport",
      "title": "ArrivesAt → Airport",
      "fields": [
       "DestAirportID",
       "DestCityName",
       "DestCountry",
       "DestRegion",
       "DestLocation"
      ],
      "rows": [
       "Flight → Airport",
       "id: DestAirportID",
       "city, country, region, location"
      ],
      "note": "The same airports, from the other side of the flight."
     },
     {
      "type": "Carrier",
      "title": "OperatedBy → Carrier",
      "fields": [
       "Carrier"
      ],
      "rows": [
       "Flight → Carrier",
       "id and name: Carrier"
      ],
      "note": "Carrier is derived from the carrier's name."
     }
    ]
   }
  }
 ]
};
