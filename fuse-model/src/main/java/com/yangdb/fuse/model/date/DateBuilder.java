package com.yangdb.fuse.model.date;

/*-
 * #%L
 * fuse-model
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */


import java.time.*;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;

/**
 * This DateTime used for caching the properties of parser.
 *
 * @author sulin
 * @since 2019-09-12 14:58:15
 */
public final class DateBuilder {

    private static final ZoneId UTC_ZONE_ID = ZoneId.of("UTC");

    int week;
    int year;
    int month;
    int day;
    int hour;
    int minute;
    int second;
    int ns;
    long unixsecond;

    boolean zoneOffsetSetted;
    int zoneOffset;
    TimeZone zone;

    boolean am;
    boolean pm;

    /**
     * Reset this instance, clear all fields to be default value.
     */
    void reset() {
        this.week = 1;
        this.year = 0;
        this.month = 1;
        this.day = 1;
        this.hour = 0;
        this.minute = 0;
        this.second = 0;
        this.ns = 0;
        this.unixsecond = 0;
        this.am = false;
        this.pm = false;
        this.zoneOffsetSetted = false;
        this.zoneOffset = 0;
        this.zone = null;
    }

    /**
     * Convert this instance into Date
     */
    Date toDate() {
        if (!zoneOffsetSetted) {
            return toCalendar().getTime();
        }
        // never through the default zone: its offset depends on the date (KNOWN_ISSUES Q108)
        return Date.from(toOffsetDateTime().toInstant());
    }

    /**
     * Convert this instance into Calendar
     */
    Calendar toCalendar() {
        this.prepare();
        Calendar calendar = Calendar.getInstance();
        if (unixsecond != 0) {
            calendar.setTimeInMillis(unixsecond * 1000 + ns / 1000000);
            return calendar;
        }
        if (zone != null) {
            calendar.setTimeZone(zone);
        }
        if (zoneOffsetSetted) {
            calendar.setTimeZone(TimeZone.getTimeZone(ZoneOffset.ofTotalSeconds(zoneOffset * 60)));
        }
        calendar.set(Calendar.YEAR, year);
        calendar.set(Calendar.MONTH, month - 1);
        calendar.set(Calendar.DAY_OF_MONTH, day);
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, second);
        calendar.set(Calendar.MILLISECOND, ns / 1000000);
        return calendar;
    }

    /**
     * Convert this instance into LocalDateTime
     */
    LocalDateTime toLocalDateTime() {
        if (unixsecond > 0) {
            return LocalDateTime.ofEpochSecond(unixsecond, ns, ZoneOffset.UTC);
        }
        if (zoneOffsetSetted || zone != null) {
            return toOffsetDateTime().atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        }
        this.prepare();
        return LocalDateTime.of(year, month, day, hour, minute, second, ns);
    }

    /**
     * Convert this instance into OffsetDateTime
     */
    OffsetDateTime toOffsetDateTime() {
        this.prepare();
        if (unixsecond > 0) {
            return OffsetDateTime.ofInstant(Instant.ofEpochSecond(unixsecond, ns), UTC_ZONE_ID);
        }
        LocalDateTime dateTime = LocalDateTime.of(year, month, day, hour, minute, second, ns);
        // with ZoneOffset
        if (zoneOffsetSetted) {
            return dateTime.atOffset(ZoneOffset.ofTotalSeconds(zoneOffset * 60));
        }
        // with TimeZone
        if (zone != null) {
            return dateTime.atZone(zone.toZoneId()).toOffsetDateTime();
        }
        // with default
        return dateTime.atZone(ZoneOffset.ofHoursMinutes(0, 0)).toOffsetDateTime();
    }

    /**
     * Prepare this builder
     */
    private void prepare() {
        if (am && hour == 12) {
            this.hour = 0;
        }
        if (pm && hour != 12) {
            this.hour += 12;
        }
    }

}
