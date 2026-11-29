package com.yangdb.fuse.executor.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Finding where a query's tags live in a saved row, and the mapped type of a tagged element's field. */
public class ProjectionAggregatorTest {
    private static final ObjectMapper mapper = new ObjectMapper();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(String s) throws Exception {
        return mapper.readValue(s.replace('\'', '"'), Map.class);
    }

    @Test
    public void locatesEntityAndRelationshipTags() throws Exception {
        Map<String, Object> row = json("{'type':'projection','queryId':'q','cursorId':'1','timestamp':1,'rowId':0,"
                + "'Person':[{'id':'35','type':'Person','tag':'p2','gender':'FEMALE'},"
                + "          {'id':'5','type':'Person','tag':'p1','Know':[{'id':'Know:5_35','type':'Know','tag':'k',"
                + "                                                       'entityB.type':'Person','entityB.id':'35'}]}],"
                + "'Dragon':[{'id':'7','type':'Dragon','tag':'d'}]}");
        Map<ProjectionAggregator.Location, ProjectionAggregator.Location> found = new LinkedHashMap<>();
        ProjectionAggregator.locate(row, found);
        ProjectionAggregator.locate(row, found); // a second row with the same tags adds nothing
        List<String> got = new ArrayList<>(found.keySet()).stream()
                .map(l -> l.tag + "@" + l.path + ":" + l.type + (l.relationship ? ":rel" : ""))
                .collect(Collectors.toList());
        Assert.assertEquals(List.of("p2@Person:Person", "p1@Person:Person", "k@Person.Know:Know:rel", "d@Dragon:Dragon"), got);
    }

    @Test
    public void readsFieldTypesThroughNestedPaths() throws Exception {
        Map<String, Object> mapping = json("{'properties':{'queryId':{'type':'keyword'},"
                + "'Person':{'type':'nested','properties':{'name':{'type':'text','fields':{'keyword':{'type':'keyword'}}},"
                + "  'height':{'type':'integer'},"
                + "  'Know':{'type':'nested','properties':{'since':{'type':'date'}}}}}}}");
        Assert.assertEquals("text", ProjectionAggregator.fieldType(mapping, "Person", "name"));
        Assert.assertEquals("integer", ProjectionAggregator.fieldType(mapping, "Person", "height"));
        Assert.assertEquals("date", ProjectionAggregator.fieldType(mapping, "Person.Know", "since"));
        Assert.assertNull(ProjectionAggregator.fieldType(mapping, "Person", "color"));
        Assert.assertNull(ProjectionAggregator.fieldType(mapping, "Horse", "name"));
    }
}
