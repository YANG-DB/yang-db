package com.yangdb.fuse.mcp;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A recording {@link YangDbApi}: answers from a map of path to body and remembers every call. */
class FakeApi implements YangDbApi {
    final Map<String, String> answers = new LinkedHashMap<>();
    /** a path answered with an error status: its body is the path's answer */
    final Map<String, Integer> failures = new LinkedHashMap<>();
    final List<String> calls = new ArrayList<>();
    final List<Map<String, String>> params = new ArrayList<>();
    String lastBody;

    @Override
    public String get(String path, Map<String, String> query) throws IOException {
        calls.add("GET " + path);
        params.add(query);
        return answer(path);
    }

    @Override
    public String post(String path, String jsonBody) throws IOException {
        calls.add("POST " + path);
        lastBody = jsonBody;
        return answer(path);
    }

    @Override
    public String delete(String path) throws IOException {
        calls.add("DELETE " + path);
        return answer("DELETE");
    }

    private String answer(String path) throws IOException {
        if (failures.containsKey(path)) {
            throw new YangDbApiException(failures.get(path), answers.get(path));
        }
        String body = answers.get(path);
        if (body == null) {
            for (Map.Entry<String, String> e : answers.entrySet()) {
                if (path.matches(e.getKey())) {
                    return e.getValue();
                }
            }
            throw new YangDbApiException(404, "no answer for " + path);
        }
        return body;
    }
}
