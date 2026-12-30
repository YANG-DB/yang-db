package com.yangdb.fuse.executor.ontology.schema.load;

import com.yangdb.fuse.model.GlobalConstants;
import org.junit.Assert;
import org.junit.Test;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.TimeZone;

public class DataLoaderUtilsTest {

    private static SimpleDateFormat utcFormat() {
        SimpleDateFormat sdf = new SimpleDateFormat(GlobalConstants.DEFAULT_DATE_FORMAT);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf;
    }

    @Test
    public void parsesNegativeEpochMillisAsPre1970Date() {
        Assert.assertTrue(DataLoaderUtils.validateValue("date", "-733082855765", utcFormat()));
        Assert.assertEquals("1946-10-09 05:52:24.235", DataLoaderUtils.parseValue("date", "-733082855765", utcFormat()));
    }

    @Test
    public void parsesPositiveEpochMillis() {
        Assert.assertTrue(DataLoaderUtils.validateValue("date", "792843774684", utcFormat()));
        Assert.assertEquals("1995-02-15 10:22:54.684", DataLoaderUtils.parseValue("date", "792843774684", utcFormat()));
    }

    @Test
    public void keepsParsingFormattedDates() {
        Assert.assertEquals("1909-03-28 23:04:48.177", DataLoaderUtils.parseValue("date", "1909-03-28 23:04:48.177", utcFormat()));
        Assert.assertFalse(DataLoaderUtils.validateValue("date", "not a date", utcFormat()));
    }

    /** a text without a zone, read by the fallback parsers, is a time of the server's zone; the stored one is UTC */
    static String localAsStored(LocalDateTime local) {
        return local.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern(GlobalConstants.DEFAULT_DATE_FORMAT));
    }

    private static void assertDate(String expected, String text) {
        Assert.assertTrue(text, DataLoaderUtils.validateValue("date", text, utcFormat()));
        Assert.assertEquals(text, expected, DataLoaderUtils.parseValue("date", text, utcFormat()));
    }

    @Test
    public void testDefaultFormatIsReadLeniently() {
        assertDate("2020-02-29 12:34:56.789", "2020-02-29 12:34:56.789");
        assertDate("2020-02-09 01:02:03.004", "2020-2-9 1:2:3.4");
        assertDate("2021-02-02 02:02:01.000", "2020-13-32 25:61:61.000");
        // what follows the milliseconds is ignored, an offset too
        assertDate("2020-01-01 00:00:00.000", "2020-01-01 00:00:00.000+05:00");
    }

    @Test
    public void testDatesWithAZoneAreStoredAsUtc() {
        assertDate("1995-08-12 13:30:00.000", "Sat, 12 Aug 1995 13:30:00 GMT");
        assertDate("1995-08-12 11:30:00.000", "12 Aug 1995 13:30:00 GMT+0200");
    }

    @Test
    public void testIsoDatesWithAZoneAreStoredAsUtc() {
        TimeZone before = TimeZone.getDefault();
        try {
            for (String zone : new String[]{"UTC", "Europe/Berlin", "America/New_York", "Australia/Lord_Howe"}) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                assertDate("2020-01-15 10:20:30.123", "2020-01-15T10:20:30.123Z");
                assertDate("2020-01-15 08:20:30.000", "2020-01-15T10:20:30+02:00");
                assertDate("2020-07-15 10:20:30.123", "2020-07-15T10:20:30.123Z");
                assertDate("2020-07-15 14:20:30.000", "2020-07-15T10:20:30-04:00");
            }
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @Test
    public void testOtherFormatsWithoutAZoneAreReadInTheServerZone() {
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 10, 20, 30, 123_000_000)), "2020-01-15T10:20:30.123");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 10, 20, 30)), "2020-01-15 10:20:30");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 0, 0)), "2020-01-15");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 0, 0)), "2020/01/15");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 0, 0)), "01/15/2020");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 15, 0, 0)), "Jan 15, 2020");
        assertDate(localAsStored(LocalDateTime.of(2020, 1, 1, 0, 0)), "2020");
    }
}
