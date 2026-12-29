package com.yangdb.fuse.asg.util;

import com.yangdb.fuse.model.ontology.Property;
import org.junit.Assert;
import org.junit.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public class OntologyPropertyTypeFactoryTest {
    private static final int ROUNDS = Integer.getInteger("dates.race.rounds", 20);
    private static final int THREADS = 8;
    private static final int DATES = 500;

    private static Object date(Object value) {
        return new OntologyPropertyTypeFactory().supply(new Property("birthDate", "birthDate", "date"), value);
    }

    @Test
    public void testDateTextOfAFilterIsReadAsUtc() {
        Assert.assertEquals(Date.from(Instant.parse("2020-02-29T12:34:56.789Z")), date("2020-02-29 12:34:56.789"));
        Assert.assertEquals(Date.from(Instant.parse("2020-02-09T01:02:03.004Z")), date("2020-2-9 1:2:3.4"));
        Assert.assertEquals(new Date(123456L), date(123456L));
        // any other text goes to OpenSearch as it is
        Assert.assertEquals("2020-02-29T12:34:56.789Z", date("2020-02-29T12:34:56.789Z"));
        Assert.assertEquals("2020-02-29", date("2020-02-29"));
    }

    /** the filters of queries in parallel keep their dates (KNOWN_ISSUES Q107); -Ddates.race.rounds=200 repeats it longer */
    @Test
    public void testDatesOfParallelQueriesAreKept() throws Exception {
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC);
        AtomicInteger wrong = new AtomicInteger();
        AtomicInteger unread = new AtomicInteger();
        int failedRounds = 0;
        ExecutorService threads = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                int before = wrong.get() + unread.get();
                CyclicBarrier start = new CyclicBarrier(THREADS);
                List<Future<?>> running = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    int thread = t;
                    running.add(threads.submit(() -> {
                        start.await();
                        for (int i = 0; i < DATES; i++) {
                            Instant instant = Instant.ofEpochMilli((i * THREADS + thread) * 987_654_321L);
                            Object read = date(format.format(instant));
                            if (!(read instanceof Date))
                                unread.incrementAndGet();
                            else if (!Date.from(instant).equals(read))
                                wrong.incrementAndGet();
                        }
                        return null;
                    }));
                }
                for (Future<?> future : running)
                    future.get();
                if (wrong.get() + unread.get() > before)
                    failedRounds++;
            }
        } finally {
            threads.shutdownNow();
        }
        Assert.assertEquals(String.format("%d of %d rounds failed; of %d dates %d were read wrong and %d not at all",
                failedRounds, ROUNDS, ROUNDS * THREADS * DATES, wrong.get(), unread.get()), 0, failedRounds);
    }
}
