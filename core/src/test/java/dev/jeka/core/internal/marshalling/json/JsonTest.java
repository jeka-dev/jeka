/*
 * Copyright 2014-2025  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.internal.marshalling.json;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonTest {

    @Test
    void parseObject_allKindsOfValues() {
        Map<String, Object> result = Json.parseObject("""
                { "text": "a \\"b\\" \\\\ \\/ \\n \\u00e9 é", "int": 12, "decimal": -1.5e2, "yes": true, "no": false,
                  "nothing": null, "list": [1, "two", [], {}], "object": {"key": "value"} }
                """);

        assertEquals("a \"b\" \\ / \n é é", result.get("text"));
        assertEquals(12.0, result.get("int"));
        assertEquals(-150.0, result.get("decimal"));
        assertEquals(true, result.get("yes"));
        assertEquals(false, result.get("no"));
        assertTrue(result.containsKey("nothing"));
        assertNull(result.get("nothing"));
        assertEquals(List.of(1.0, "two", List.of(), Map.of()), result.get("list"));
        assertEquals(Map.of("key", "value"), result.get("object"));
        assertEquals("[text, int, decimal, yes, no, nothing, list, object]", result.keySet().toString());
    }

    @Test
    void parse_invalid_fails() {
        for (String json : List.of("", " ", "{", "[1,]", "[1 2]", "{\"a\":}", "{\"a\" 1}", "{a: 1}", "{\"a\":1,}", "[1] 2",
                "[\"a]", "[\"\\x\"]", "[\"\\u12g4\"]", "[tru]", "[01]", "[1.]", "[+1]", "[-]", "[NaN]", "[\"a\nb\"]")) {
            assertThrows(IllegalArgumentException.class, () -> Json.parseArray(json), json);
            assertThrows(IllegalArgumentException.class, () -> Json.parseObject(json), json);
        }
        assertThrows(IllegalArgumentException.class, () -> Json.parseObject("[]"));
        assertThrows(IllegalArgumentException.class, () -> Json.parseArray("{}"));
    }

    @Test
    void toJson_allKindsOfValues() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("text", "a \"b\" \\ \n \u0001 <é> & = '");
        map.put("nothing", null);
        map.put("list", Arrays.asList(1, 2.5, true, null, List.of(), Map.of()));

        assertEquals("{\"text\":\"a \\\"b\\\" \\\\ \\n \\u0001 <é> & = '\",\"list\":[1,2.5,true,null,[],{}]}",
                Json.toJson(map));
    }

    @Test
    void toJson_canBeParsedBack() {
        StringBuilder text = new StringBuilder("😀");
        for (char c = 0; c < 300; c++) {
            text.append(c);
        }
        Map<String, Object> map = Map.of("text", text.toString(), "list", List.of(1.0, Map.of("key", "value")));

        assertEquals(map, Json.parseObject(Json.toJson(map)));
    }

    @Test
    void toJson_typeNotHandled_fails() {
        assertThrows(IllegalArgumentException.class, () -> Json.toJson(List.of(new Object())));
        assertThrows(IllegalArgumentException.class, () -> Json.toJson(Double.NaN));
    }
}
