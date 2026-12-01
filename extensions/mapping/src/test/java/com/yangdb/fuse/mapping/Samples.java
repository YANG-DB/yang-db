package com.yangdb.fuse.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.mapping.evidence.InMemoryEvidenceSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** The reference datasets as in-memory indices, with the field types their real indices have. */
final class Samples {
    private Samples() {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final File TOP = new File("../..");

    static List<Map<String, Object>> ndjson(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        if (file.getName().endsWith(".gz")) in = new GZIPInputStream(in);
        List<Map<String, Object>> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (!line.trim().isEmpty()) out.add(MAPPER.readValue(line, Map.class));
            }
        }
        return out;
    }

    static List<Map<String, Object>> spans() throws IOException {
        return ndjson(new File(TOP, "examples/otel/otel-spans-sample.ndjson.gz"));
    }

    /** otel_spans, as examples/otel/load_otel.py creates it */
    static InMemoryEvidenceSource otel() throws IOException {
        return new InMemoryEvidenceSource().mapped("otel_spans", spans(), otelTypes());
    }

    static Map<String, String> otelTypes() {
        Map<String, String> t = new HashMap<>();
        for (String f : Arrays.asList("spanId", "traceId", "parentSpanId", "serviceName", "name", "kind", "traceGroup")) t.put(f, "keyword");
        t.put("durationInNanos", "long");
        t.put("startTime", "date_nanos");
        t.put("endTime", "date_nanos");
        return t;
    }

    /** otel_spans plus otel_logs: one log line per sampled span, with its trace, span and service */
    static InMemoryEvidenceSource otelWithLogs() throws IOException {
        List<Map<String, Object>> spans = spans();
        List<Map<String, Object>> logs = new ArrayList<>();
        Random random = new Random(7);
        String[] severity = {"INFO", "INFO", "WARN", "ERROR"};
        for (int i = 0; i < spans.size(); i += 3) {
            Map<String, Object> s = spans.get(i);
            Map<String, Object> log = new LinkedHashMap<>();
            log.put("logId", "log-" + i);
            log.put("traceId", s.get("traceId"));
            log.put("spanId", s.get("spanId"));
            log.put("serviceName", s.get("serviceName"));
            log.put("severityText", severity[random.nextInt(severity.length)]);
            log.put("body", s.get("name") + " handled");
            logs.add(log);
        }
        Map<String, String> lt = new HashMap<>();
        for (String f : Arrays.asList("logId", "traceId", "spanId", "serviceName", "severityText")) lt.put(f, "keyword");
        lt.put("body", "text");
        return new InMemoryEvidenceSource().mapped("otel_spans", spans, otelTypes()).mapped("otel_logs", logs, lt);
    }

    /** the 200-flight fixture under its Dashboards name and field types (examples/flights/load_flights.py) */
    static InMemoryEvidenceSource flights() throws IOException {
        Map<String, String> t = new HashMap<>();
        for (String f : Arrays.asList("Carrier", "FlightNum", "Origin", "OriginAirportID", "OriginCityName", "OriginRegion", "OriginCountry",
                "Dest", "DestAirportID", "DestCityName", "DestRegion", "DestCountry", "OriginWeather", "DestWeather", "FlightDelayType", "FlightTimeHour")) {
            t.put(f, "keyword");
        }
        t.put("timestamp", "date");
        t.put("dayOfWeek", "integer");
        t.put("OriginLocation", "geo_point");
        t.put("DestLocation", "geo_point");
        for (String f : Arrays.asList("AvgTicketPrice", "DistanceMiles", "DistanceKilometers", "FlightTimeMin")) t.put(f, "float");
        t.put("Cancelled", "boolean");
        t.put("FlightDelay", "boolean");
        t.put("FlightDelayMin", "integer");
        return new InMemoryEvidenceSource().mapped("opensearch_dashboards_sample_data_flights",
                ndjson(new File(TOP, "fuse-dv/fuse-dv-unipop/src/test/resources/flights/flights-sample-200.ndjson")), t);
    }

    /**
     * A small graph in YANG-DB's own layout, as its loaders write Dragons: entity indices, a nested Profession,
     * relationship documents stored from both ends with redundant fields, and Fire split by year into idx_fire_*.
     */
    static InMemoryEvidenceSource dragons() {
        List<Map<String, Object>> person = new ArrayList<>(), dragon = new ArrayList<>(), own = new ArrayList<>(),
                know = new ArrayList<>(), fire1000 = new ArrayList<>(), fire1500 = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Map<String, Object> p = doc("id", "p" + i, "type", "Person", "name", "person " + i, "firstName", "first " + i, "height", 150 + i);
            p.put("Profession", Collections.singletonList(doc("id", "pr" + (i % 4), "type", "Profession", "name", "job " + (i % 4))));
            person.add(p);
        }
        for (int i = 0; i < 30; i++) dragon.add(doc("id", "d" + i, "type", "Dragon", "name", "dragon " + i, "color", i % 2 == 0 ? "red" : "green"));
        for (int i = 0; i < 30; i++) {
            String p = "p" + (i % 20), d = "d" + i;
            for (String dir : Arrays.asList("out", "in")) {
                boolean out = dir.equals("out");
                own.add(doc("id", "own" + i, "type", "Own", "direction", dir, "startDate", "2000-01-01",
                        // the person's firstName is stored with the relationship too: on entityA of the out copy, and so
                        // on entityB of the in copy, where the loader swaps the sides (KNOWN_ISSUES Q32)
                        "entityA", out ? doc("id", p, "type", "Person", "name", "person", "firstName", "Ann")
                                       : doc("id", d, "type", "Dragon", "name", "dragon"),
                        "entityB", out ? doc("id", d, "type", "Dragon", "name", "dragon")
                                       : doc("id", p, "type", "Person", "name", "person", "firstName", "Ann")));
            }
        }
        for (int i = 0; i < 19; i++) {
            for (String dir : Arrays.asList("out", "in")) {
                boolean out = dir.equals("out");
                know.add(doc("id", "know" + i, "type", "Know", "direction", dir,
                        "entityA", doc("id", out ? "p" + i : "p" + (i + 1), "type", "Person"),
                        "entityB", doc("id", out ? "p" + (i + 1) : "p" + i, "type", "Person")));
            }
        }
        for (int i = 0; i < 29; i++) {
            List<Map<String, Object>> into = i % 2 == 0 ? fire1000 : fire1500;
            for (String dir : Arrays.asList("out", "in")) {
                boolean out = dir.equals("out");
                into.add(doc("id", "fire" + i, "type", "Fire", "direction", dir, "date", (i % 2 == 0 ? "0900" : "1400") + "-01-01", "temperature", 100 + i,
                        "entityA", doc("id", out ? "d" + i : "d" + (i + 1), "type", "Dragon", "color", "red"),
                        "entityB", doc("id", out ? "d" + (i + 1) : "d" + i, "type", "Dragon", "color", "green")));
            }
        }
        Map<String, String> entity = new HashMap<>();
        entity.put("name", "text");
        Map<String, String> personTypes = new HashMap<>(entity);
        personTypes.put("Profession", "nested");
        personTypes.put("Profession.name", "text");
        Map<String, String> rel = new HashMap<>();
        rel.put("entityA.name", "text");
        rel.put("entityB.name", "text");
        rel.put("startDate", "date");
        rel.put("entityA.name.keyword", "keyword");   // the multi-field a dynamic mapping adds
        rel.put("entityB.name.keyword", "keyword");
        rel.put("entityA.firstName", "text");
        rel.put("entityB.firstName", "text");          // only the in copies have it
        rel.put("entityA.firstName.keyword", "keyword");
        rel.put("entityB.firstName.keyword", "keyword");
        Map<String, String> fire = new HashMap<>();
        fire.put("date", "date");
        return new InMemoryEvidenceSource()
                .index("person", person, personTypes)
                .index("dragon", dragon, entity)
                .index("own", own, rel)
                .index("know", know, Collections.emptyMap())
                .index("idx_fire_500", Collections.emptyList(), fireFields())
                .index("idx_fire_1000", fire1000, fire)
                .index("idx_fire_1500", fire1500, fire);
    }

    /** an empty partition still has the partitioned fields in its mapping */
    private static Map<String, String> fireFields() {
        Map<String, String> t = new LinkedHashMap<>();
        for (String f : Arrays.asList("id", "type", "direction", "entityA.id", "entityA.type", "entityA.color", "entityB.id", "entityB.type", "entityB.color")) {
            t.put(f, "keyword");
        }
        t.put("entityA", "object");
        t.put("entityB", "object");
        t.put("date", "date");
        t.put("temperature", "long");
        return t;
    }

    /**
     * Normalized indices (one per kind of thing, pointing at each other by key), with an array of ids: orders hold
     * their customer's id and their products' ids (docker/e2e: the same shape, loaded into OpenSearch)
     */
    static InMemoryEvidenceSource shop() {
        Random random = new Random(7);
        String[] countries = {"IL", "US", "FR", "DE", "JP"}, categories = {"books", "toys", "food", "tools"};
        List<Map<String, Object>> customers = new ArrayList<>(), products = new ArrayList<>(), orders = new ArrayList<>();
        for (int i = 0; i < 120; i++) customers.add(doc("customerId", "c" + i, "name", "Customer " + i, "country", countries[i % 5]));
        for (int i = 0; i < 60; i++) products.add(doc("productId", "p" + i, "title", "Product " + i, "category", categories[i % 4], "price", 5 + i * 1.5));
        for (int i = 0; i < 800; i++) {
            List<String> items = new ArrayList<>();
            for (int n = 1 + random.nextInt(4); items.size() < n; ) {
                String p = "p" + random.nextInt(60);
                if (!items.contains(p)) items.add(p);
            }
            orders.add(doc("orderId", "o" + i, "customerId", "c" + random.nextInt(120), "productIds", items,
                    "total", Math.round(random.nextDouble() * 20000) / 100.0, "placed", "2026-11-" + String.format("%02d", 1 + i % 28)));
        }
        Map<String, String> ct = keywords("customerId", "name", "country"), pt = keywords("productId", "title", "category"),
                ot = keywords("orderId", "customerId", "productIds");
        pt.put("price", "double");
        ot.put("total", "double");
        ot.put("placed", "date");
        return new InMemoryEvidenceSource().mapped("shop_customers", customers, ct).mapped("shop_products", products, pt)
                .mapped("shop_orders", orders, ot);
    }

    /** indices written without a mapping: every string is text with a keyword sub-field, as dynamic mapping makes it */
    static InMemoryEvidenceSource dynamic() {
        Random random = new Random(3);
        String[] plans = {"free", "pro", "team"}, actions = {"login", "view", "buy", "logout"};
        List<Map<String, Object>> users = new ArrayList<>(), events = new ArrayList<>();
        for (int i = 0; i < 50; i++) users.add(doc("userId", "u" + i, "name", "User " + i, "plan", plans[i % 3]));
        for (int i = 0; i < 500; i++) {
            events.add(doc("eventId", "e" + i, "userId", "u" + random.nextInt(50), "action", actions[random.nextInt(4)],
                    "ts", "2026-11-" + String.format("%02d", 1 + i % 28) + "T10:00:00Z"));
        }
        Map<String, String> ut = new HashMap<>(), et = new HashMap<>();
        for (String f : Arrays.asList("userId", "name", "plan")) { ut.put(f, "text"); ut.put(f + ".keyword", "keyword"); }
        for (String f : Arrays.asList("eventId", "userId", "action")) { et.put(f, "text"); et.put(f + ".keyword", "keyword"); }
        et.put("ts", "date");
        return new InMemoryEvidenceSource().mapped("dyn_users", users, ut).mapped("dyn_events", events, et);
    }

    static Map<String, String> keywords(String... fields) {
        Map<String, String> t = new HashMap<>();
        for (String f : fields) t.put(f, "keyword");
        return t;
    }

    static Map<String, Object> doc(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
