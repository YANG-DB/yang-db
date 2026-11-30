package com.yangdb.fuse.mapping;

import com.yangdb.fuse.mapping.naming.InflectorNamer;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class InflectorNamerTest {
    private final InflectorNamer namer = new InflectorNamer();

    @Test
    public void entityOfIndex() {
        Assert.assertEquals("Span", namer.entityOfIndex("otel_spans"));
        Assert.assertEquals("Span", namer.entityOfIndex("otel-v1-apm-span-000001"));
        Assert.assertEquals("Flight", namer.entityOfIndex("opensearch_dashboards_sample_data_flights"));
        Assert.assertEquals("Company", namer.entityOfIndex("companies"));
        Assert.assertEquals("Address", namer.entityOfIndex("addresses"));
        Assert.assertEquals("Log", namer.entityOfIndex("logs-2026.11.30"));
        Assert.assertEquals("Order", namer.entityOfIndex("orders"));
        Assert.assertEquals("Status", namer.entityOfIndex("status"));
    }

    @Test
    public void entityOfFields() {
        Assert.assertEquals("Airport", namer.entityOfFields(Arrays.asList("OriginAirportID", "DestAirportID")));
        Assert.assertEquals("Service", namer.entityOfFields(Collections.singletonList("serviceName")));
        Assert.assertEquals("Trace", namer.entityOfFields(Collections.singletonList("traceId")));
        Assert.assertEquals("Customer", namer.entityOfFields(Collections.singletonList("customer_id")));
        Assert.assertEquals("Carrier", namer.entityOfFields(Collections.singletonList("Carrier")));
    }

    @Test
    public void relationOfField() {
        Assert.assertEquals("OriginAirport", namer.relationOfField("Flight", "OriginAirportID", "Airport"));
        Assert.assertEquals("ParentSpan", namer.relationOfField("Span", "parentSpanId", "Span"));
        Assert.assertEquals("Service", namer.relationOfField("Span", "serviceName", "Service"));
    }

    @Test
    public void propertyOfField() {
        Assert.assertEquals("cityName", namer.propertyOfField("OriginAirportID", "OriginCityName"));
        Assert.assertEquals("name", namer.propertyOfField("OriginAirportID", "Origin"));
        Assert.assertEquals("traceGroup", namer.propertyOfField("traceId", "traceGroup"));
    }
}
