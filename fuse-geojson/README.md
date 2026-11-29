# fuse-geojson

`fuse-geojson` is a vendored copy of the GeoJSON object model (`org.geojson`: `Point`, `Polygon`, `Feature`, …), with
its Jackson serializers. YANG-DB uses it for `geo_point` properties and geo predicates.

Maven artifact: `com.yangdb:fuse-geojson`.
Architecture layer: L0, the bottom layer; it depends on no other module in this repository.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- Representing geometries in queries, constraints and results.
- Reading and writing them as GeoJSON through Jackson.

## How it fits the architecture

```
fuse-geojson <-- fuse-core           (geo values in the dispatcher and in results)
             <-- fuse-dv-unipop      (geo constraints become OpenSearch geo queries)
             <-- examples/dragons/ext, distribution
```

## Inside

| Package | Contents |
|---|---|
| `org.geojson` | `GeoJsonObject`, `Point`, `LineString`, `Polygon`, `Multi*`, `Feature`, `FeatureCollection`, `LngLatAlt`, `Crs` |
| `org.geojson.jackson` | the serializers and deserializers for coordinates and CRS |

## Working on it

```bash
mvn -pl fuse-geojson test
```

This is third-party code kept in the repository. Change it only to fix a bug, and keep the `org.geojson` package
names so that the serialized form stays standard GeoJSON.
