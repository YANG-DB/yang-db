/* The fraud example page's data (showcase S5): ontology, index layout, documents, queries. Written by
   examples/fraud/page_data.py from the generator (fraud_data.py, fixed seed) and the queries' oracle
   (fraud_queries.py): every count and answer below is computed from the generated rows. The samples are generated
   rows in the loader's document layout, not read back from an engine. The Docker e2e (doc_queries.py fraud_check)
   runs every query against an engine and compares it with the same oracle; docker/e2e/record_example_pages.py records
   the results into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "fraud",
 "ontology": "Fraud",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Account": 90
 },
 "start": "Account",
 "countNote": "A relationship is counted once (it is stored as two documents, one per direction).",
 "entities": [
  {
   "type": "Customer",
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
     "birthYear",
     "int"
    ],
    [
     "country",
     "string"
    ]
   ],
   "index": [
    "customer"
   ],
   "partition": "static",
   "nested": [],
   "docs": 232,
   "sample": {
    "id": "C-R4-1",
    "type": "Customer",
    "name": "Dana Abara",
    "birthYear": "1954",
    "country": "ES"
   },
   "about": "A person who holds accounts. Names are made up from short lists."
  },
  {
   "type": "Company",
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
     "sector",
     "string"
    ],
    [
     "country",
     "string"
    ]
   ],
   "index": [
    "company"
   ],
   "partition": "static",
   "nested": [],
   "docs": 21,
   "sample": {
    "id": "CO-HUB",
    "type": "Company",
    "name": "PayFast Processing SA",
    "sector": "payments",
    "country": "PT"
   },
   "about": "A company that holds accounts; <code>CO-HUB</code> is a payment processor."
  },
  {
   "type": "Account",
   "color": "c1",
   "x": 520,
   "y": 330,
   "label": "id",
   "props": [
    [
     "accountType",
     "string"
    ],
    [
     "currency",
     "string"
    ],
    [
     "country",
     "string"
    ],
    [
     "opened",
     "date"
    ],
    [
     "status",
     "string"
    ]
   ],
   "index": [
    "account"
   ],
   "partition": "static",
   "nested": [],
   "docs": 294,
   "sample": {
    "id": "A-HUB",
    "type": "Account",
    "accountType": "merchant",
    "currency": "EUR",
    "country": "PT",
    "opened": "2023-04-11",
    "status": "active"
   },
   "about": "A bank account, keyed by its id. Ordinary accounts are <code>A0001</code>…; the planted ones say what they are: <code>A-R4-1</code> (a ring), <code>A-MULE-01</code>, <code>A-COLLECT</code>, <code>A-CASHOUT</code>, <code>A-HUB</code>."
  },
  {
   "type": "Device",
   "color": "c4",
   "x": 820,
   "y": 150,
   "label": "kind",
   "props": [
    [
     "kind",
     "string"
    ],
    [
     "os",
     "string"
    ]
   ],
   "index": [
    "device"
   ],
   "partition": "static",
   "nested": [],
   "docs": 201,
   "sample": {
    "id": "D-FARM",
    "type": "Device",
    "kind": "phone",
    "os": "android"
   },
   "about": "A phone, laptop or tablet that signs in to accounts. <code>D-FARM</code> signs in to twelve accounts held by twelve different people."
  },
  {
   "type": "Address",
   "color": "c5",
   "x": 520,
   "y": 70,
   "label": "city",
   "props": [
    [
     "street",
     "string"
    ],
    [
     "city",
     "string"
    ],
    [
     "country",
     "string"
    ]
   ],
   "index": [
    "address"
   ],
   "partition": "static",
   "nested": [],
   "docs": 189,
   "sample": {
    "id": "AD-DROP",
    "type": "Address",
    "street": "22 Evans Street",
    "city": "Porto",
    "country": "PT"
   },
   "about": "An address customers give. <code>AD-DROP</code> is given by five of them."
  },
  {
   "type": "Loan",
   "color": "c6",
   "x": 820,
   "y": 480,
   "label": "purpose",
   "props": [
    [
     "amount",
     "float"
    ],
    [
     "purpose",
     "string"
    ],
    [
     "issued",
     "date"
    ]
   ],
   "index": [
    "loan"
   ],
   "partition": "static",
   "nested": [],
   "docs": 16,
   "sample": {
    "id": "L-LAYER",
    "type": "Loan",
    "amount": "48000",
    "purpose": "business",
    "issued": "2026-03-09"
   },
   "about": "A loan, paid into one account. <code>L-LAYER</code> is moved on the same day."
  }
 ],
 "relations": [
  {
   "type": "Holds",
   "pairs": [
    [
     "Customer",
     "Account"
    ],
    [
     "Company",
     "Account"
    ]
   ],
   "props": [
    [
     "since",
     "date"
    ]
   ],
   "index": [
    "holds"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 588,
   "count": 294,
   "sample": {
    "id": "H-A-HUB",
    "type": "Holds",
    "direction": "out",
    "since": "2023-04-11",
    "entityA": {
     "id": "CO-HUB",
     "type": "Company"
    },
    "entityB": {
     "id": "A-HUB",
     "type": "Account"
    }
   },
   "about": "A customer or a company holds an account, since a date."
  },
  {
   "type": "Transfer",
   "pairs": [
    [
     "Account",
     "Account"
    ]
   ],
   "props": [
    [
     "amount",
     "float"
    ],
    [
     "ts",
     "date"
    ],
    [
     "day",
     "string"
    ],
    [
     "currency",
     "string"
    ],
    [
     "channel",
     "string"
    ]
   ],
   "index": [
    "transfer"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 2240,
   "count": 1120,
   "sample": {
    "id": "T01055",
    "type": "Transfer",
    "direction": "out",
    "amount": "9800",
    "ts": "2026-03-14T11:07:17",
    "day": "2026-03-14",
    "currency": "EUR",
    "channel": "online",
    "entityA": {
     "id": "A-R4-1",
     "type": "Account"
    },
    "entityB": {
     "id": "A-R4-2",
     "type": "Account"
    }
   },
   "about": "Money sent from one account to another: amount (EUR), time (<code>ts</code>), <code>day</code> (for a filter that holds on every hop of a path) and channel."
  },
  {
   "type": "SignIn",
   "pairs": [
    [
     "Device",
     "Account"
    ]
   ],
   "props": [
    [
     "lastSeen",
     "date"
    ],
    [
     "logins",
     "int"
    ]
   ],
   "index": [
    "signin"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 502,
   "count": 251,
   "sample": {
    "id": "S-D-FARM-A-MULE-01",
    "type": "SignIn",
    "direction": "out",
    "lastSeen": "2026-03-23T08:11:44",
    "logins": "9",
    "entityA": {
     "id": "D-FARM",
     "type": "Device"
    },
    "entityB": {
     "id": "A-MULE-01",
     "type": "Account"
    }
   },
   "about": "A device signed in to an account: when it was last seen and how many times."
  },
  {
   "type": "LivesAt",
   "pairs": [
    [
     "Customer",
     "Address"
    ]
   ],
   "props": [],
   "index": [
    "livesat"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 464,
   "count": 232,
   "sample": {
    "id": "LA-C-MULE-01",
    "type": "LivesAt",
    "direction": "out",
    "entityA": {
     "id": "C-MULE-01",
     "type": "Customer"
    },
    "entityB": {
     "id": "AD-DROP",
     "type": "Address"
    }
   },
   "about": "A customer's address."
  },
  {
   "type": "DepositTo",
   "pairs": [
    [
     "Loan",
     "Account"
    ]
   ],
   "props": [
    [
     "amount",
     "float"
    ],
    [
     "day",
     "string"
    ]
   ],
   "index": [
    "depositto"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": 32,
   "count": 16,
   "sample": {
    "id": "DT-L-LAYER",
    "type": "DepositTo",
    "direction": "out",
    "amount": "48000",
    "day": "2026-03-09",
    "entityA": {
     "id": "L-LAYER",
     "type": "Loan"
    },
    "entityB": {
     "id": "A-LAY-0",
     "type": "Account"
    }
   },
   "about": "A loan paid out into an account, with the amount and the day."
  }
 ],
 "queries": [
  {
   "id": "F1",
   "group": "Start here",
   "title": "Who holds the collector account",
   "cypher": "MATCH (c:Customer)-[h:Holds]->(a:Account {id: 'A-COLLECT'}) RETURN *",
   "about": "One hop from a fixed account: the planted collector is held by its own customer. Answer on the generated data: 1 Account, 1 Customer, 1 relationship."
  },
  {
   "id": "F2",
   "group": "Fan-in and fan-out",
   "title": "Smurfing: deposits just under 10,000 into one account",
   "cypher": "MATCH (s:Account)-[t:Transfer]->(c:Account {id: 'A-COLLECT'}) WHERE t.amount >= 9000 AND t.amount < 10000 RETURN *",
   "about": "The relationship filter runs in the <code>transfer</code> index search; the three ordinary payments to the collector (12,500, 450 and exactly 10,000) are outside the band. Answer on the generated data: 13 Account, 12 relationships."
  },
  {
   "id": "F3",
   "group": "Fan-in and fan-out",
   "title": "Fan-out: one account pays many on one day",
   "cypher": "MATCH (d:Account {id: 'A-DIST'})-[t:Transfer {day: '2026-03-11'}]->(b:Account) RETURN *",
   "about": "An inline property on a fixed hop is an equality filter on the relationship. Answer on the generated data: 16 Account, 15 relationships."
  },
  {
   "id": "F4",
   "group": "Shared identity",
   "title": "Accounts that share a device with a mule, and who holds them",
   "cypher": "MATCH (a:Account {id: 'A-MULE-01'})<-[s1:SignIn]-(d:Device)-[s2:SignIn]->(b:Account)<-[h:Holds]-(c:Customer) RETURN *",
   "about": "Two hops through a device, then the holder. A row never uses one relationship twice, so the mule's own sign-in does not come back as <code>s2</code>. Answer on the generated data: 12 Account, 11 Customer, 1 Device, 23 relationships."
  },
  {
   "id": "F5",
   "group": "Shared identity",
   "title": "Customers at the same address as a mule's owner, and their accounts",
   "cypher": "MATCH (c:Customer {id: 'C-MULE-01'})-[l1:LivesAt]->(ad:Address)<-[l2:LivesAt]-(o:Customer)-[h:Holds]->(b:Account) RETURN *",
   "about": "The drop address, the other customers who give it, and their accounts. Answer on the generated data: 4 Account, 1 Address, 5 Customer, 9 relationships."
  },
  {
   "id": "F6",
   "group": "Rings and chains",
   "title": "Money that comes back: cycles of 2 to 5 transfers",
   "cypher": "MATCH (a:Account {id: 'A-R3-1'})-[:Transfer*2..5]->(b:Account {id: 'A-R3-1'}) RETURN *",
   "about": "Both ends are the same account, so each row is a cycle. The 3-ring has a shortcut, so two cycles start here: three transfers round the ring, and two through the shortcut. Answer on the generated data: 2 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "F7",
   "group": "Rings and chains",
   "title": "A ring inside one day",
   "cypher": "MATCH (a:Account {id: 'A-R4-1'})-[:Transfer*2..5 {day: '2026-03-14'}]->(b:Account {id: 'A-R4-1'}) RETURN *",
   "about": "The inline <code>{day: …}</code> holds on every hop, so the path is a ring inside one day. Answer on the generated data: 1 path.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "F8",
   "group": "Rings and chains",
   "title": "A five-account ring, at the engine's maximum depth",
   "cypher": "MATCH (a:Account {id: 'A-R5-1'})-[:Transfer*1..5]->(b:Account {id: 'A-R5-1'}) RETURN *",
   "about": "Five transfers on five days: <code>*1..5</code> is the engine's maximum length (<code>query.variableLength.maxHops</code>, default 5). Answer on the generated data: 1 path.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "F9",
   "group": "Rings and chains",
   "title": "Layering: a loan moved through accounts on the day it was paid",
   "cypher": "MATCH (l:Loan {id: 'L-LAYER'})-[d:DepositTo]->(a:Account)-[:Transfer*1..4 {day: '2026-03-09'}]->(b:Account {id: 'A-CASHOUT'}) RETURN *",
   "about": "A fixed hop, then a variable-length one in the middle of the chain, filtered by day on every hop; the split halfway gives two paths. Answer on the generated data: 2 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "F10",
   "group": "Rings and chains",
   "title": "Money-mule chains: from a device farm's accounts to the cash-out",
   "cypher": "MATCH (d:Device {id: 'D-FARM'})-[s:SignIn]->(a:Account)-[:Transfer*1..3]->(b:Account {id: 'A-CASHOUT'}) RETURN *",
   "about": "Twelve mules, each two transfers from the cash-out (mule, collector, cash-out). Answer on the generated data: 12 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  },
  {
   "id": "F11",
   "group": "Budgets",
   "title": "Everything two transfers from the payment hub",
   "cypher": "MATCH (h:Account {id: 'A-HUB'})-[:Transfer*1..2]->(b:Account) RETURN *",
   "about": "A high-degree start: the traversal budgets are made for this. See the budget section below for the same hub with a lower <code>maxPaths</code>. Answer on the generated data: 789 paths.",
   "physical": "The variable-length step runs level by level: one search of the <code>transfer</code> index per level and bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward <code>maxPaths</code>."
  }
 ]
};
