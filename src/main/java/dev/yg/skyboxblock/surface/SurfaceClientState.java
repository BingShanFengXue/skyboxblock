package dev.yg.skyboxblock.surface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

/** Local replica of the server document plus unsynchronized editor state. */
public final class SurfaceClientState {
    public static final SurfaceClientState INSTANCE = new SurfaceClientState();
    private boolean synced;
    private long revision;
    private Map<String, Spec> surfaces = Map.of();
    private List<Spec> ordered = List.of();
    private Map<String, List<Spec>> templates = Map.of();
    private Spec preview;
    private String selectedId;

    public synchronized boolean applyJson(String json) {
        var payload = SurfaceJson.decode(json);
        if (synced && payload.revision() <= revision) return false;
        boolean snapshot = payload.snapshot();
        if (!snapshot && (!synced || payload.revision() - 1 != revision)) {
            throw SurfaceModel.error("Surface delta gap: local " + revision + ", received " + payload.revision());
        }
        var next = snapshot ? new LinkedHashMap<String, Spec>() : new LinkedHashMap<>(surfaces);
        var nextTemplates = snapshot ? new TreeMap<String, List<Spec>>() : new TreeMap<>(templates);
        for (String id : payload.removed()) {
            if (next.remove(id) == null) throw SurfaceModel.error("Missing surface in delta: " + id);
        }
        for (String name : payload.templatesRemoved()) {
            if (nextTemplates.remove(name) == null) throw SurfaceModel.error("Missing template in delta: " + name);
        }
        for (Spec s : payload.surfaces()) next.put(s.id(), s);
        nextTemplates.putAll(payload.templates());
        SurfaceJson.validate(payload.revision(), next.values(), nextTemplates);
        List<Spec> nextOrdered = next.values().stream().sorted(SurfaceRepository.ORDER).toList();
        Map<String, Spec> nextSurfaces = Map.copyOf(next);
        if (selectedId != null && surfaces.containsKey(selectedId) && !nextSurfaces.containsKey(selectedId)
                && (preview == null || !preview.id().equals(selectedId))) selectedId = null;
        surfaces = nextSurfaces;
        ordered = nextOrdered;
        templates = Collections.unmodifiableMap(nextTemplates);
        revision = payload.revision();
        synced = true;
        return true;
    }

    public synchronized void clear() {
        synced = false;
        revision = 0;
        surfaces = Map.of();
        ordered = List.of();
        templates = Map.of();
        preview = null;
        selectedId = null;
    }
    public synchronized long revision() { return revision; }
    public synchronized List<Spec> list() { return ordered; }
    public synchronized Map<String, List<Spec>> templates() { return templates; }
    public synchronized void setPreview(Spec spec) { preview = spec; }
    public synchronized Spec preview() { return preview; }
    public synchronized void select(String id) { selectedId = id; }
    public synchronized String selectedId() { return selectedId; }

    public synchronized List<Spec> effective(String dimension) {
        var result = new ArrayList<Spec>();
        boolean addPreview = preview != null && preview.dimension().equals(dimension);
        for (Spec s : ordered) {
            if (s.enabled() && s.dimension().equals(dimension) && (preview == null || !preview.id().equals(s.id()))) {
                if (addPreview && SurfaceRepository.ORDER.compare(preview, s) < 0) {
                    result.add(preview);
                    addPreview = false;
                }
                result.add(s);
            }
        }
        if (addPreview) result.add(preview);
        return List.copyOf(result);
    }
}
