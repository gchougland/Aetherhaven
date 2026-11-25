package com.hexvane.aetherhaven.town;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes a town's addon data (hook H6) inside {@code towns.json}. Namespaces whose object is empty are left out, and
 * when nothing is left the whole field is written as null, which the compact writer drops: a town that no addon has
 * written to saves exactly the bytes it saved before addon data existed. Entries no installed addon reads are kept
 * as they are.
 */
final class TownAddonDataAdapter extends TypeAdapter<Map<String, JsonObject>> {
    private static final Gson ELEMENTS = new Gson();

    @Override
    public void write(JsonWriter out, Map<String, JsonObject> value) throws IOException {
        if (value == null || value.values().stream().allMatch(o -> o == null || o.isEmpty())) {
            out.nullValue();
            return;
        }
        out.beginObject();
        for (Map.Entry<String, JsonObject> entry : value.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                out.name(entry.getKey());
                ELEMENTS.toJson(entry.getValue(), out);
            }
        }
        out.endObject();
    }

    @Override
    public Map<String, JsonObject> read(JsonReader in) throws IOException {
        if (in.peek() == JsonToken.NULL) {
            in.nextNull();
            return null;
        }
        JsonElement parsed = JsonParser.parseReader(in);
        if (parsed == null || !parsed.isJsonObject()) {
            return null;
        }
        Map<String, JsonObject> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : parsed.getAsJsonObject().entrySet()) {
            if (entry.getValue() != null && entry.getValue().isJsonObject()) {
                map.put(entry.getKey(), entry.getValue().getAsJsonObject());
            }
        }
        return map.isEmpty() ? null : map;
    }
}
