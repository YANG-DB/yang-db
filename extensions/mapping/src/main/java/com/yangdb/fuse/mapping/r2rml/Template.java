package com.yangdb.fuse.mapping.r2rml;

/*-
 * #%L
 * fuse-extension-mapping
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

import java.util.function.UnaryOperator;

/**
 * An {@code rr:template} with one column: the text before it, the field, the text after it. {@code \\} escapes a brace
 * or a backslash (R2RML 7.3).
 */
class Template {
    final String prefix;
    final String field;
    final String suffix;

    private Template(String prefix, String field, String suffix) {
        this.prefix = prefix;
        this.field = field;
        this.suffix = suffix;
    }

    /** @param toField the field a column name or reference means */
    static Template parse(String template, UnaryOperator<String> toField) {
        StringBuilder text = new StringBuilder();
        String prefix = null;
        String column = null;
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == '\\' && i + 1 < template.length()) {
                text.append(template.charAt(++i));
            } else if (c == '{' && prefix != null) {
                throw new IllegalArgumentException("the template \"" + template + "\" has several columns: composite keys are not supported");
            } else if (c == '{') {
                prefix = text.toString();
                text.setLength(0);
            } else if (c == '}' && prefix != null && column == null) {
                column = text.toString();
                text.setLength(0);
            } else if (c == '}') {
                throw new IllegalArgumentException("the template \"" + template + "\" has an unmatched }");
            } else {
                text.append(c);
            }
        }
        if (column == null) {
            throw new IllegalArgumentException("the template \"" + template + "\" has no column");
        }
        String field = toField.apply(column);
        if (field.isEmpty()) {
            throw new IllegalArgumentException("the template \"" + template + "\" names no column between its braces");
        }
        return new Template(prefix, field, text.toString());
    }

    /** the same IRIs, whatever the column is called */
    boolean sameIris(Template other) {
        return prefix.equals(other.prefix) && suffix.equals(other.suffix);
    }

    @Override
    public String toString() {
        return prefix + "{" + field + "}" + suffix;
    }
}
