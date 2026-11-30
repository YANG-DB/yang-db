## Loading Sample Data
So we've completed installing the ontology and generating the physical OpenSearch schema (see create-ontology tutorial)
And now we would like to load some data.

Since this ontology is the base demo ontology we have prepared a data generator to create volumes of data to load and review many of the
features that are available in YangDb.

This tutorial already comes with prepared csv data files but one can use the next generation tool to create a configurable scale-free graph to verify and investigate
on his own

### Data Generator Tool
To activate the data generation tool we can call the next main class 
    
    com.yangdb.fuse.generator.DataGenerator

Using the IntelliJ IDE one can run the prepared run-configuration :
![data generator](img/data-generator-run-config.png)

This data generator uses graph scale configuration for the data creation:

    test.generator.properties
(in `examples/dragons/datagen/src/main/resources`; it is used when no configuration file is passed as an argument).
The configuration file give the user the ability to config volume and data distribution (example values):
    
    
    #Persons
    person.knowProbability=0.7
    person.numberOfNodes=100
    person.edgesPerNode=5
    person.idPrefix = p
    person.heightMean=176
    person.heightSD=7
    person.maxChildren=7
    person.maxGuildMembership=10
    person.lifeExpectancyMean=80
    person.lifeExpectancySD=15
    person.meanDragonsPerPerson=10.0
    person.sdDragonsPerPerson=2.0
    person.meanHorsesPerPerson=10.0
    person.sdHorsesPerPerson=2.0
    #01/01/1900 Epoch Time
    person.startDateOfStory=-2208988800000
    #01/01/2000 Epoch Time
    person.endDateOfStory=946684800000
    person.personsResultsCsvFileName=personsTEST.csv
    person.personsRelationsCsvFileName=personsRelationsTEST.csv
    ...    
For example the Person entity data generation will be configured using the next attributes

The outcome of the generator is a list of csv files each representing either the entity or the relation:

    personsRelationsTEST.csv
    personsRelationsTEST_KNOWS.csv
    personsRelationsTEST_OWNS_DRAGON.csv
    personsRelationsTEST_OWNS_HORSE.csv
    personsRelationsTEST_scaleFreeSummary.txt

The next files represent the person entity and its different type of relations and a summary file containing the statistics and data distribution.

Running the data generator looks as follows:
![data generator console](img/data-generator-console.png)

### Loading CSV files
> **Shortcut:** in the Dragons playground (http://localhost:8888/dragons/swagger), `POST /dragons/tutorial/load`
> runs this whole tutorial (id generator, ontology, indices and every CSV below) in one call.

We will use the swagger REST API to load the csv files http://localhost:8888/swagger#/load/post_load_ontology__id__csv_load 

![yangdb-swagger-csv](img/yangdb-swagger-csv-upload.png)

Once the file is loaded it will be added to the appropriate index/indices & the REST API will respond with the 
success status of the amount of entities uploaded to the store.

![yangdb-swagger-csv-result](img/yangdb-swagger-csv-upload-result.png)

We will repeat this process with all the relevant entities / relationships of the Dragons ontology so that the graph would be populated and
we would be able to ask interesting graph queries upon the data.

**Note**: For much larger volumes of data, `POST /fuse/load/ontology/{id}/csv/upload` takes the CSV as an uploaded file
(multipart field `file`, same `type`, `label` and `directive` parameters), which may also be zipped or gzipped (one CSV
per archive).

The same call with curl. `type` is `vertex` for entity files and `edge` for relationship files; `label` is the
ontology type:
```bash
curl -X POST -H 'Content-Type: text/csv' --data-binary @docs/tutorial/sample/dragons/csv/Fire.csv \
  'http://localhost:8888/fuse/load/ontology/Dragons/csv/load?directive=INSERT&type=edge&label=Fire'
```

- **`directive`**: `INSERT` only creates documents. A row whose id already exists is reported as a failure, never
  overwritten. `UPSERT` creates or overwrites. Reloading the same files therefore needs `UPSERT`, or dropped indices
  (`GET /fuse/load/ontology/Dragons/drop`, then `.../init` again).
- **Response**: per-row `successes` and `failures`. If the whole file is rejected (e.g. a malformed CSV), there
  are no successes and a single failure carrying the reason; the exception is also in the top-level `error`.
- **Dates**: date columns accept formatted dates or epoch milliseconds, including negative values (before 1970).
- **Time-partitioned relations** (`Fire`, `Freeze`): each row goes to the index of the bucket covering its `date`
  (see [create-ontology](create-ontology.md#physical-schema-considerations)). A row dated after the last bucket fails.

---

#### Amounts
Once all csv files in [csv/](csv) are loaded these are the expected amounts (one per CSV row). Each relationship is
stored as two documents (`<id>.out` and `<id>.in`), so its index holds twice the number shown:
 
    - Dragon:   1000   (Dragons.csv)
    - Person:    100   (Person.csv)
    - Guild:      15   (Guilds.csv)
    - Horse:     500   (horses.csv)
    - Kingdom:     8   (Kingdoms.csv)
    
    - Fire:        11,503   (Fire.csv)
    - Freeze:       4,907   (Freeze.csv)
    - Know:           475   (KnowsPerson.csv)
    - MemberOf:       551   (MembersOfGuilds.csv)
    - SubjectOf:      100   (SubjectOfPerson.csv)
    - RegisteredIn:    30   (RegisteredGuilds.csv)
    - OriginatedIn: 1,500   (OriginatedDragons.csv + OriginatedHorse.csv)
    - Own:          1,462   (OwnsDragon.csv + OwnsHorse.csv)

To run the whole sequence (id generator init, ontology, indices, every CSV) and verify these counts in one step, use
[docker/e2e/load_tutorial.py](https://github.com/YANG-DB/yang-db/blob/main/docker/e2e/load_tutorial.py).

### What's Next
For the most exciting part - in the next tutorial we will query the graph data using cypher query language


    
