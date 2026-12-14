package dev.yg.skyboxblock.surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

import static dev.yg.skyboxblock.surface.SurfaceModel.checkKeys;
import static dev.yg.skyboxblock.surface.SurfaceModel.error;

/** Publishes an immutable document only after successful atomic file replacement. */
public final class SurfaceRepository {
    static final Comparator<Spec> ORDER = Comparator.comparing(Spec::name).thenComparing(Spec::id);
    private static final int HISTORY_LIMIT = 32;
    private final Path file;
    private final Map<String, History> history = new HashMap<>();
    // Undo restores logical versions; public revisions always advance. Tombstones detect intervening deletes.
    private final Map<String, Long> surfaceVersions = new HashMap<>();
    private final Map<String, Long> templateVersions = new HashMap<>();
    private Document document;

    public SurfaceRepository(Path file) throws IOException {
        this.file = file.toAbsolutePath().normalize();
        String json;
        try (var in = Files.newInputStream(this.file)) {
            byte[] bytes = in.readNBytes(SurfaceJson.MAX_BYTES + 1);
            if (bytes.length > SurfaceJson.MAX_BYTES) throw new IOException("Surface file exceeds the wire budget: " + this.file);
            json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (NoSuchFileException e) {
            document = new Document(0, Map.of(), Map.of());
            return;
        }
        try {
            var decoded = SurfaceJson.decode(json);
            if (!decoded.snapshot()) throw error("Expected a persisted surface snapshot");
            var surfaces = new LinkedHashMap<String, Spec>();
            for (Spec spec : decoded.surfaces()) {
                surfaces.put(spec.id(), spec);
                surfaceVersions.put(spec.id(), spec.revision());
            }
            decoded.templates().keySet().forEach(name -> templateVersions.put(name, decoded.revision()));
            document = new Document(decoded.revision(), surfaces, decoded.templates());
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid surface file " + this.file + ": " + e.getMessage(), e);
        }
    }

    public synchronized List<Spec> list() { return document.list; }
    public synchronized Spec find(String idOrName) { return document.find(idOrName); }
    public synchronized long revision() { return document.revision; }
    public synchronized Map<String, List<Spec>> templates() { return document.templates; }
    public synchronized String snapshotJson() { return document.json; }

    public record Change(long revision, String message, String json, int affected) {}

    public synchronized Change apply(String actor, String action, String target, Map<String, String> values,
                                     long expectedRevision) throws IOException {
        SurfaceModel.label("actor", actor, 128, false);
        if (expectedRevision != -1 && expectedRevision != document.revision) {
            throw error("Surface revision conflict: expected " + expectedRevision + ", current " + document.revision);
        }
        if (document.revision == Long.MAX_VALUE) throw error("Surface revision exhausted");
        if (action == null || values == null) throw error("Invalid surface operation");
        String selector = target == null ? "" : target;
        long next = document.revision + 1;
        var surfaces = new LinkedHashMap<>(document.surfaces);
        var templates = new TreeMap<>(document.templates);
        History h = history.get(actor);
        boolean undo = action.equals("undo"), redo = action.equals("redo"), forward = !undo;
        Edit edit;
        if (undo || redo) {
            SurfaceOperations.requireEmpty(selector);
            checkKeys(values, Set.of());
            edit = h == null ? null : (undo ? h.undo : h.redo).peekLast();
            if (edit == null) throw error("Nothing to " + action);
            restore(edit.surfaces, surfaceVersions, surfaces, forward);
            restore(edit.templates, templateVersions, templates, forward);
        } else {
            SurfaceOperations.mutate(action, selector, values, surfaces, templates, document.list);
            edit = new Edit(diff(document.surfaces, surfaces, surfaceVersions, next),
                    diff(document.templates, templates, templateVersions, next));
            if (edit.surfaces.isEmpty() && edit.templates.isEmpty()) throw error("No surface changes");
        }

        var upserts = new ArrayList<Spec>();
        var removed = new ArrayList<String>();
        for (String id : edit.surfaces.keySet()) {
            Spec current = surfaces.get(id);
            if (current == null) removed.add(id);
            else {
                Spec stamped = current.stamped(next);
                surfaces.put(id, stamped);
                upserts.add(stamped);
            }
        }
        var templateUpdates = new TreeMap<String, List<Spec>>();
        var templateRemovals = new ArrayList<String>();
        int affected = edit.surfaces.size();
        for (var e : edit.templates.entrySet()) {
            List<Spec> updated = templates.get(e.getKey());
            if (updated == null) {
                templateRemovals.add(e.getKey());
                affected += (forward ? e.getValue().before : e.getValue().after).size();
            } else {
                templateUpdates.put(e.getKey(), updated);
                affected += updated.size();
            }
        }
        upserts.sort(ORDER);
        Document candidate = new Document(next, surfaces, templates);
        String json = SurfaceJson.delta(next, upserts, templateUpdates, removed, templateRemovals);
        persist(candidate.json);

        document = candidate;
        stamp(edit.surfaces, surfaceVersions, forward);
        stamp(edit.templates, templateVersions, forward);
        if (undo) h.redo.addLast(h.undo.removeLast());
        else if (redo) h.undo.addLast(h.redo.removeLast());
        else {
            h = history.computeIfAbsent(actor, ignored -> new History());
            h.redo.clear();
            h.undo.addLast(edit);
            if (h.undo.size() > HISTORY_LIMIT) h.undo.removeFirst();
        }
        pruneTombstones();
        return new Change(next, action + ": " + affected + " affected", json, affected);
    }

    static Spec find(String selector, Map<String, Spec> surfaces, List<Spec> list) {
        if (selector == null) return null;
        Spec byId = surfaces.get(selector);
        if (byId != null) return byId;
        for (Spec s : list) if (s.name().equals(selector)) return s;
        return null;
    }

    private static final class Document {
        final long revision;
        final Map<String, Spec> surfaces;
        final List<Spec> list;
        final Map<String, List<Spec>> templates;
        final String json;
        Document(long revision, Map<String, Spec> surfaces, Map<String, List<Spec>> templates) {
            this.revision = revision;
            this.surfaces = Map.copyOf(surfaces);
            this.list = surfaces.values().stream().sorted(ORDER).toList();
            this.templates = Collections.unmodifiableMap(new TreeMap<>(templates));
            this.json = SurfaceModel.encodeSnapshot(revision, list, this.templates);
        }
        Spec find(String selector) { return SurfaceRepository.find(selector, surfaces, list); }
    }

    private record Item<V>(V before, V after, long beforeVersion, long afterVersion) {}
    private record Edit(Map<String, Item<Spec>> surfaces, Map<String, Item<List<Spec>>> templates) {}
    private static final class History {
        final ArrayDeque<Edit> undo = new ArrayDeque<>();
        final ArrayDeque<Edit> redo = new ArrayDeque<>();
    }
    private static <V> Map<String, Item<V>> diff(Map<String, V> before, Map<String, V> after, Map<String, Long> versions, long next) {
        var keys = new HashSet<>(before.keySet());
        keys.addAll(after.keySet());
        var out = new LinkedHashMap<String, Item<V>>();
        for (String key : keys.stream().sorted().toList()) {
            V old = before.get(key), value = after.get(key);
            if (!Objects.equals(old, value)) out.put(key, new Item<>(old, value, versions.getOrDefault(key, 0L), next));
        }
        return out;
    }
    private static <V> void restore(Map<String, Item<V>> changes, Map<String, Long> versions, Map<String, V> target, boolean forward) {
        for (var e : changes.entrySet()) {
            var item = e.getValue();
            if (versions.getOrDefault(e.getKey(), 0L) != (forward ? item.beforeVersion : item.afterVersion)) {
                throw error("Surface history conflicts with a newer edit: " + e.getKey());
            }
            V value = forward ? item.after : item.before;
            if (value == null) target.remove(e.getKey());
            else target.put(e.getKey(), value);
        }
    }
    private static <V> void stamp(Map<String, Item<V>> changes, Map<String, Long> versions, boolean forward) {
        changes.forEach((key, item) -> versions.put(key, forward ? item.afterVersion : item.beforeVersion));
    }
    private void pruneTombstones() {
        if (surfaceVersions.size() == document.surfaces.size() && templateVersions.size() == document.templates.size()) return;
        var keepSurfaces = new HashSet<>(document.surfaces.keySet());
        var keepTemplates = new HashSet<>(document.templates.keySet());
        for (History h : history.values()) {
            for (var stack : List.of(h.undo, h.redo)) for (Edit e : stack) {
                keepSurfaces.addAll(e.surfaces.keySet());
                keepTemplates.addAll(e.templates.keySet());
            }
        }
        surfaceVersions.keySet().retainAll(keepSurfaces);
        templateVersions.keySet().retainAll(keepTemplates);
    }

    private void persist(String json) throws IOException {
        var parent = file.getParent();
        Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, ".skybox-surfaces-", ".tmp");
        try {
            try (var out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                var bytes = StandardCharsets.UTF_8.encode(json);
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(temp); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }
}
