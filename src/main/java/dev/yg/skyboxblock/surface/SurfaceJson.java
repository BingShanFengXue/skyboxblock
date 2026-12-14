package dev.yg.skyboxblock.surface;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

final class SurfaceJson {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int VERSION = 1;
    private static final Gson GSON = new Gson();
    private static final Set<String> SNAPSHOT_FIELDS = Set.of("kind", "version", "revision", "surfaces", "templates");
    private static final Set<String> DELTA_FIELDS = Set.of("kind", "version", "revision", "surfaces", "templates", "removed", "templatesRemoved");

    private SurfaceJson() {}

    static String snapshot(long revision, List<Spec> surfaces, Map<String, List<Spec>> templates) {
        validate(revision, surfaces, templates);
        return encode(true, revision, surfaces, templates, List.of(), List.of());
    }

    static String delta(long revision, List<Spec> surfaces, Map<String, List<Spec>> templates,
                        List<String> removed, List<String> templatesRemoved) {
        return encode(false, revision, surfaces, templates, removed, templatesRemoved);
    }

    private static String encode(boolean snapshot, long revision, List<Spec> surfaces, Map<String, List<Spec>> templates,
                                 List<String> removed, List<String> templatesRemoved) {
        var doc = new LinkedHashMap<String, Object>();
        doc.put("kind", snapshot ? "snapshot" : "delta");
        doc.put("version", VERSION);
        doc.put("revision", revision);
        doc.put("surfaces", surfaces.stream().map(Spec::properties).toList());
        var encodedTemplates = new TreeMap<String, List<Map<String, String>>>();
        templates.forEach((name, members) -> encodedTemplates.put(name, members.stream().map(Spec::properties).toList()));
        doc.put("templates", encodedTemplates);
        if (!snapshot) {
            doc.put("removed", removed);
            doc.put("templatesRemoved", templatesRemoved);
        }
        String json = GSON.toJson(doc);
        checkSize(json);
        return json;
    }

    record Payload(boolean snapshot, long revision, List<Spec> surfaces, Map<String, List<Spec>> templates,
                   List<String> removed, List<String> templatesRemoved) {}

    static Payload decode(String json) {
        checkSize(json);
        try (var reader = new JsonReader(new StringReader(json))) {
            reader.setLenient(false);
            reader.beginObject();
            var keys = new HashSet<String>();
            String kind = "";
            long version = -1, revision = -1;
            List<Spec> surfaces = List.of();
            Map<String, List<Spec>> templates = Map.of();
            List<String> removed = List.of(), templatesRemoved = List.of();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (!keys.add(field)) throw SurfaceModel.error("Duplicate document field: " + field);
                switch (field) {
                    case "kind" -> kind = text(reader, 8);
                    case "version" -> version = number(reader);
                    case "revision" -> revision = number(reader);
                    case "surfaces" -> surfaces = readSpecs(reader, SurfaceModel.MAX_SURFACES);
                    case "templates" -> templates = readTemplates(reader);
                    case "removed" -> removed = readRemovals(reader, false);
                    case "templatesRemoved" -> templatesRemoved = readRemovals(reader, true);
                    default -> throw SurfaceModel.error("Unknown document field: " + field);
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw SurfaceModel.error("Trailing surface data");
            if (version != VERSION) throw SurfaceModel.error("Unsupported surface format version: " + version);
            boolean snapshot = kind.equals("snapshot");
            if ((!snapshot && !kind.equals("delta")) || !keys.equals(snapshot ? SNAPSHOT_FIELDS : DELTA_FIELDS)) {
                throw SurfaceModel.error("Invalid surface document kind or fields");
            }
            validate(revision, surfaces, templates);
            if (!snapshot) {
                var removedIds = Set.copyOf(removed);
                var removedNames = Set.copyOf(templatesRemoved);
                long deltaRevision = revision;
                if (deltaRevision == 0 || surfaces.stream().anyMatch(s -> s.revision() != deltaRevision || removedIds.contains(s.id()))
                        || templates.keySet().stream().anyMatch(removedNames::contains)) {
                    throw SurfaceModel.error("Conflicting surface delta entries");
                }
            }
            return new Payload(snapshot, revision, surfaces, templates, removed, templatesRemoved);
        } catch (IOException | IllegalStateException e) {
            throw new IllegalArgumentException("Malformed surface JSON", e);
        }
    }

    static void validate(long revision, Iterable<Spec> surfaces, Map<String, List<Spec>> templates) {
        if (revision < 0 || templates.size() > SurfaceModel.MAX_TEMPLATES) throw SurfaceModel.error("Invalid revision or too many templates");
        var ids = new HashSet<String>();
        var names = new HashSet<String>();
        int triangles = 0;
        for (Spec s : surfaces) {
            if (!ids.add(s.id()) || !names.add(s.name()) || s.revision() > revision) {
                throw SurfaceModel.error("Duplicate surface ID/name or invalid revision: " + s.name());
            }
            triangles += SurfaceGeometry.triangles(s);
            budget(ids.size(), triangles);
        }
        int members = 0;
        for (var e : templates.entrySet()) {
            templateName(e.getKey());
            var list = e.getValue();
            if (list.isEmpty() || list.size() > SurfaceModel.MAX_SURFACES) throw SurfaceModel.error("Invalid template member count");
            members += list.size();
            if (members > SurfaceModel.MAX_TEMPLATE_SURFACES) throw SurfaceModel.error("Template member budget exceeded");
            if (list.getFirst().x() != 0 || list.getFirst().y() != 0 || list.getFirst().z() != 0) {
                throw SurfaceModel.error("Template first member must be at the relative origin");
            }
            validate(revision, list, Map.of());
        }
    }

    static void budget(long count, long triangles) {
        if (count > SurfaceModel.MAX_SURFACES) throw SurfaceModel.error("Surface count budget exceeded");
        if (triangles > SurfaceModel.MAX_TRIANGLES) throw SurfaceModel.error("Surface triangle budget exceeded");
    }

    static String templateName(String name) {
        return SurfaceModel.label("template name", name, 64, false);
    }

    private static List<Spec> readSpecs(JsonReader r, int limit) throws IOException {
        var out = new ArrayList<Spec>();
        r.beginArray();
        while (r.hasNext()) {
            if (out.size() >= limit) throw SurfaceModel.error("Surface count budget exceeded");
            var props = new LinkedHashMap<String, String>();
            r.beginObject();
            while (r.hasNext()) {
                if (props.size() >= 26) throw SurfaceModel.error("Too many surface fields");
                String name = r.nextName();
                if (name.length() > 32 || props.putIfAbsent(name, text(r, 1024)) != null) {
                    throw SurfaceModel.error("Invalid or duplicate surface field");
                }
            }
            r.endObject();
            out.add(SurfaceModel.restore(props));
        }
        r.endArray();
        return List.copyOf(out);
    }

    private static Map<String, List<Spec>> readTemplates(JsonReader r) throws IOException {
        var out = new TreeMap<String, List<Spec>>();
        int remaining = SurfaceModel.MAX_TEMPLATE_SURFACES;
        r.beginObject();
        while (r.hasNext()) {
            if (out.size() >= SurfaceModel.MAX_TEMPLATES) throw SurfaceModel.error("Template count budget exceeded");
            String name = templateName(r.nextName());
            if (out.containsKey(name)) throw SurfaceModel.error("Duplicate template: " + name);
            var specs = readSpecs(r, Math.min(remaining, SurfaceModel.MAX_SURFACES));
            remaining -= specs.size();
            out.put(name, specs);
        }
        r.endObject();
        return Collections.unmodifiableMap(out);
    }

    private static List<String> readRemovals(JsonReader r, boolean templates) throws IOException {
        var unique = new HashSet<String>();
        var out = new ArrayList<String>();
        int limit = templates ? SurfaceModel.MAX_TEMPLATES : SurfaceModel.MAX_SURFACES;
        r.beginArray();
        while (r.hasNext()) {
            if (out.size() >= limit) throw SurfaceModel.error("Removal count budget exceeded");
            String v = text(r, templates ? 64 : 36);
            String key = templates ? templateName(v) : SurfaceModel.uuid(v);
            if (!unique.add(key)) throw SurfaceModel.error("Duplicate removal: " + key);
            out.add(key);
        }
        r.endArray();
        return List.copyOf(out);
    }

    private static long number(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.NUMBER) throw SurfaceModel.error("Expected an integer");
        return SurfaceModel.nonnegativeLong("document version/revision", r.nextString());
    }

    private static String text(JsonReader r, int length) throws IOException {
        if (r.peek() != JsonToken.STRING) throw SurfaceModel.error("Expected a string");
        String value = r.nextString();
        if (value.length() > length) throw SurfaceModel.error("Surface value is too long");
        return value;
    }

    private static void checkSize(String json) {
        if (json == null || json.length() > MAX_BYTES || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw SurfaceModel.error("Surface JSON exceeds the wire budget");
        }
    }
}
