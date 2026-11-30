package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Test;

import java.text.SimpleDateFormat;

/** A geo value loaded from CSV ("lat,lon") is written back as "lat,lon", which OpenSearch's geo_point accepts. */
public class DocumentValueTest {
    @Test
    public void geoPointRoundTrip() {
        Object parsed = DataLoaderUtils.parseValue("geo", "50.033333,8.570556", new SimpleDateFormat("yyyy-MM-dd"));
        Assert.assertEquals("50.033333,8.570556", DataLoaderUtils.documentValue(parsed));
    }

    @Test
    public void otherValuesAreTheirText() {
        Assert.assertEquals("42", DataLoaderUtils.documentValue(DataLoaderUtils.parseValue("int", "42", new SimpleDateFormat("yyyy-MM-dd"))));
        Assert.assertEquals("SYD", DataLoaderUtils.documentValue("SYD"));
    }
}
