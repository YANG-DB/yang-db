package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The read-only guard: a Cypher text containing a write clause is refused before anything is sent. String literals,
 * quoted names and comments are blanked first, so {@code WHERE n.name = 'create'} is fine.
 */
public final class CypherGuard {
    static final Set<String> WRITE_KEYWORDS = new HashSet<>(Arrays.asList(
            "CREATE", "MERGE", "DELETE", "DETACH", "SET", "REMOVE", "DROP", "FOREACH", "LOAD"));
    private static final Pattern WORD = Pattern.compile("(?<![\\w.$])([A-Za-z_]+)(?![\\w])");
    private static final Pattern LITERALS_AND_COMMENTS = Pattern.compile(
            "'(?:[^'\\\\]|\\\\.)*'|\"(?:[^\"\\\\]|\\\\.)*\"|`[^`]*`|//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);

    private CypherGuard() {
    }

    /** @throws IllegalArgumentException when the text is empty or holds a write clause */
    public static void requireReadOnly(String cypher) {
        if (cypher == null || cypher.trim().isEmpty()) {
            throw new IllegalArgumentException("The Cypher query is empty");
        }
        String code = LITERALS_AND_COMMENTS.matcher(cypher).replaceAll(" ");
        Matcher words = WORD.matcher(code);
        while (words.find()) {
            String word = words.group(1).toUpperCase(Locale.ROOT);
            if (WRITE_KEYWORDS.contains(word)) {
                throw new IllegalArgumentException(AgentGuidance.withHint("Refused: this server is read-only and the query contains " + word
                        + ". Only MATCH ... RETURN queries are allowed."));
            }
        }
    }
}
