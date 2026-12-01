package com.yangdb.fuse.executor.ontology.schema;

import org.geojson.Point;
import org.junit.Assert;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/** A saved row's location is stored as a geo_point accepts it, "lat,lon", whatever form the index holds it in. */
public class ProjectionGeoPointTest {
    @Test
    public void anObjectWithLatAndLon() {
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("lat", 50.033333);
        location.put("lon", 8.570556);
        Assert.assertEquals("50.033333,8.570556", ProjectionTransformer.geoPoint(location));
    }

    @Test
    public void aLatLonString() {
        Assert.assertEquals("50.03,8.57", ProjectionTransformer.geoPoint("50.03, 8.57"));
    }

    @Test
    public void aGeoJsonPoint() {
        Assert.assertEquals("50.03,8.57", ProjectionTransformer.geoPoint(new Point(8.57, 50.03)));
    }
}
