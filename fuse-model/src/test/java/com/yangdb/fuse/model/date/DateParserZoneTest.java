package com.yangdb.fuse.model.date;

import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * A date that carries a zone is one instant, whatever the engine's own zone is and whenever the engine started
 * (KNOWN_ISSUES Q108).
 */
public class DateParserZoneTest {
    // at any time of the year one of Berlin and Lord Howe is in daylight saving time (Lord Howe's is half an hour)
    private static final List<String> ZONES = Arrays.asList("UTC", "Europe/Berlin", "America/New_York", "Australia/Lord_Howe",
            "Australia/Sydney", "Asia/Kolkata");
    /** winter and summer, and the hours around Berlin's and New York's changes of 2020 */
    private static final List<String> DATES = Arrays.asList("2020-01-15T10:20:30.123", "2020-07-15T10:20:30.123",
            "2020-03-29T01:30:00.000", "2020-03-29T02:30:00.000", "2020-10-25T00:30:00.000", "2020-10-25T01:30:00.000",
            "2020-03-08T07:30:00.000", "2020-11-01T06:30:00.000", "1969-12-31T23:59:59.999");
    private static final List<String> OFFSETS = Arrays.asList("Z", "+00:00", "+02:00", "-05:00", "-08:00", "+05:30", "-03:30", "+18:00");

    private final TimeZone before = TimeZone.getDefault();

    @After
    public void restoreZone() {
        TimeZone.setDefault(before);
    }

    private interface Check {
        void check(String text, OffsetDateTime expected) throws Exception;
    }

    private static void forEveryZoneAndDate(Check check) throws Exception {
        for (String zone : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            for (String date : DATES)
                for (String offset : OFFSETS)
                    check.check(date + offset, OffsetDateTime.parse(date + offset));
        }
    }

    /** the parser's classes loaded anew, as in an engine that starts in the zone that is the default now */
    @Test
    public void testDateWithAZoneIsTheSameInstantInAnEngineStartedInAnyZone() throws Exception {
        List<URL> classPath = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator))
            classPath.add(new File(entry).toURI().toURL());
        List<String> wrong = new ArrayList<>();
        for (String zone : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            try (URLClassLoader engine = new URLClassLoader(classPath.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
                Class<?> parser = engine.loadClass(DateParserUtils.class.getName());
                Assert.assertNotSame(DateParserUtils.class, parser);
                for (String date : DATES) {
                    for (String offset : OFFSETS) {
                        Instant expected = OffsetDateTime.parse(date + offset).toInstant();
                        Instant parsed = ((Date) parser.getMethod("parseDate", String.class).invoke(null, date + offset)).toInstant();
                        if (!expected.equals(parsed))
                            wrong.add(zone + ": " + date + offset + " -> " + parsed);
                    }
                }
            }
        }
        Assert.assertTrue(wrong.size() + " wrong, such as " + wrong.stream().findFirst().orElse(""), wrong.isEmpty());
    }

    @Test
    public void testDateWithAZoneIsTheSameInstantWhenTheDefaultZoneChanges() throws Exception {
        forEveryZoneAndDate((text, expected) -> Assert.assertEquals(TimeZone.getDefault().getID() + " " + text,
                expected.toInstant(), DateParserUtils.parseDate(text).toInstant()));
    }

    @Test
    public void testCalendarWithAZoneIsTheSameInstant() throws Exception {
        forEveryZoneAndDate((text, expected) -> Assert.assertEquals(TimeZone.getDefault().getID() + " " + text,
                expected.toInstant(), DateParserUtils.parseCalendar(text).toInstant()));
    }

    @Test
    public void testLocalDateTimeWithAZoneIsTheDefaultZonesTimeOfThatInstant() throws Exception {
        forEveryZoneAndDate((text, expected) -> Assert.assertEquals(TimeZone.getDefault().getID() + " " + text,
                expected.atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime(), DateParserUtils.parseDateTime(text)));
    }

    @Test
    public void testOffsetDateTimeKeepsTheOffsetOfTheText() throws Exception {
        forEveryZoneAndDate((text, expected) -> Assert.assertEquals(text, expected, DateParserUtils.parseOffsetDateTime(text)));
    }

    @Test
    public void testAfternoonHourWithAZoneIsReadOnce() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"));
        String text = "2020-07-15 1:20:30+00:00 pm";
        Assert.assertEquals(Instant.parse("2020-07-15T13:20:30Z"), DateParserUtils.parseDate(text).toInstant());
        Assert.assertEquals(Instant.parse("2020-07-15T13:20:30Z"), DateParserUtils.parseCalendar(text).toInstant());
        Assert.assertEquals(LocalDateTime.parse("2020-07-15T15:20:30"), DateParserUtils.parseDateTime(text));
    }

    @Test
    public void testDateWithoutAZoneIsATimeOfTheDefaultZone() {
        for (String zone : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            for (String date : Arrays.asList("2020-01-15T10:20:30.123", "2020-07-15T10:20:30.123")) {
                LocalDateTime local = LocalDateTime.parse(date);
                Assert.assertEquals(zone, local.atZone(ZoneId.of(zone)).toInstant(), DateParserUtils.parseDate(date).toInstant());
                Assert.assertEquals(zone, local, DateParserUtils.parseDateTime(date));
            }
        }
    }

    @Test
    public void testUnixSecondsAreTheSameInstantInEveryZone() {
        for (String zone : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            Assert.assertEquals(zone, Instant.ofEpochSecond(1594808430L), DateParserUtils.parseDate("1594808430").toInstant());
        }
    }
}
