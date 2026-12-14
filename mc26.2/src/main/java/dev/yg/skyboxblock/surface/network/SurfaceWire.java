package dev.yg.skyboxblock.surface.network;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Protocol budgets independent of Minecraft's packet framing limits. */
public final class SurfaceWire {
    public static final int MAX_CHUNK_CHARS = 16000;
    public static final int MAX_TRANSFER_BYTES = 16 * 1024 * 1024;
    public static final int MAX_CHUNKS = 4096;
    public static final int MAX_TARGET_CHARS = 20000;
    public static final int MAX_REQUEST_JSON_CHARS = 16000;
    public static final int MAX_REQUEST_BYTES = 32000;
    public static final int MAX_RESULT_CHARS = 1024;
    public static final int MAX_PROPERTIES = 32;
    private SurfaceWire() {}

    public static int utf8Length(String text) {
        int result = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x80) result++;
            else if (c < 0x800) result += 2;
            else if (Character.isHighSurrogate(c)) {
                if (++i == text.length() || !Character.isLowSurrogate(text.charAt(i)))
                    throw new IllegalArgumentException("Unpaired UTF-16 surrogate");
                result += 4;
            } else if (Character.isLowSurrogate(c)) throw new IllegalArgumentException("Unpaired UTF-16 surrogate");
            else result += 3;
        }
        return result;
    }

    public static List<String> chunks(String json) {
        if (json.isEmpty() || json.length() > MAX_TRANSFER_BYTES || utf8Length(json) > MAX_TRANSFER_BYTES)
            throw new IllegalArgumentException("Surface transfer exceeds its UTF-8 budget or is empty");
        List<String> result = new ArrayList<>();
        for (int start = 0; start < json.length();) {
            int end = Math.min(start + MAX_CHUNK_CHARS, json.length());
            if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) end--;
            result.add(json.substring(start, end));
            if (result.size() > MAX_CHUNKS) throw new IllegalArgumentException("Too many surface chunks");
            start = end;
        }
        return List.copyOf(result);
    }

    public static Map<String, String> requestValues(String action, String target, String json) {
        if (action.length() > 32 || target.length() > MAX_TARGET_CHARS || json.length() > MAX_REQUEST_JSON_CHARS
                || utf8Length(action) + utf8Length(target) + utf8Length(json) > MAX_REQUEST_BYTES)
            throw new IllegalArgumentException("Surface request exceeds its packet budget");
        Map<String, String> values = new LinkedHashMap<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (key.isEmpty() || key.length() > 32 || values.size() >= MAX_PROPERTIES
                        || reader.peek() != JsonToken.STRING)
                    throw new IllegalArgumentException("Expected a bounded object of string properties");
                String value = reader.nextString();
                if (value.length() > 1024 || values.putIfAbsent(key, value) != null)
                    throw new IllegalArgumentException("Repeated or oversized surface property: " + key);
                utf8Length(key);
                utf8Length(value);
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("Trailing request data");
            return Map.copyOf(values);
        } catch (IOException | IllegalStateException malformed) {
            throw new IllegalArgumentException("Expected a JSON object of string surface properties", malformed);
        }
    }

    public static String resultText(String message) {
        if (message.length() <= MAX_RESULT_CHARS) return message;
        int end = MAX_RESULT_CHARS - 3;
        if (Character.isHighSurrogate(message.charAt(end - 1))) end--;
        return message.substring(0, end) + "...";
    }
}
