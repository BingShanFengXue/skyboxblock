#!/usr/bin/env python3
"""Offline A/B analysis for the owned skybox contact-edge jitter fixture."""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_RUNS = {
    "4x-default": "contact-jitter-20261205-coplanar-fsr2-r2",
    "4x-no-history": "contact-jitter-20261205-coplanar-fsr2-no-history-r1",
    "single-sample": "contact-jitter-20261205-coplanar-fsr2-negative-r1",
}
BANDS = ((-3, -1), (-1, 1), (1, 3), (3, 6))


def read_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def read_rgb(path: Path) -> np.ndarray:
    with Image.open(path) as image:
        return np.asarray(image.convert("RGB"), dtype=np.float32)


def phase_means(results: Path, metadata: list[dict], suffix: str) -> np.ndarray:
    groups: dict[tuple[float, float], list[int]] = {}
    for index, row in enumerate(metadata):
        groups.setdefault(tuple(row["rasterJitter"]), []).append(index)
    averaged = []
    for indices in groups.values():
        captures = [read_rgb(results / f"joint-coplanar-static-{i:02d}{suffix}.png") for i in indices]
        averaged.append(np.mean(captures, axis=0))
    return np.stack(averaged)


def summarize_phases(phases: np.ndarray, mask: np.ndarray) -> dict:
    pixels = phases[:, mask, :]
    temporal_sd = pixels.std(axis=0).mean(axis=-1)
    channel_range = np.ptp(pixels, axis=0).max(axis=-1)
    return {
        "meanRgbTemporalSd": round(float(temporal_sd.mean()), 4),
        "p95RgbTemporalSd": round(float(np.percentile(temporal_sd, 95)), 3),
        "pixelsRangeGt5": int(np.count_nonzero(channel_range > 5)),
        "pixelsRangeGt15": int(np.count_nonzero(channel_range > 15)),
        "pixels": int(mask.sum()),
    }


def analyze_case(label: str, run_name: str, masks: dict[str, np.ndarray]) -> tuple[dict, set]:
    directory = ROOT / "build" / "render-regression" / run_name
    results = directory / "results"
    metadata = [read_json(results / f"joint-coplanar-static-{i:02d}.json") for i in range(32)]
    if len({tuple(row["camera"]) + tuple(row["worldView"]) + tuple(row["inverseDisplayViewProjection"])
            for row in metadata}) != 1:
        raise ValueError(f"{label}: static camera/matrices changed across samples")
    jitter_set = {tuple(row["rasterJitter"]) for row in metadata}
    if len(jitter_set) != 23:
        raise ValueError(f"{label}: expected 23 actual jitter values, got {len(jitter_set)}")
    layers = {(bool(row["surfaceLayerUsed"]), int(row["surfaceLayerSamples"])) for row in metadata}
    fixture = read_json(directory / "fixture.json")
    run = read_json(directory / "run-result.json")
    frame_errors = [row["scene"] for row in metadata
                    if row["initialGlError"] != 0 or row["finalGlError"] != 0]
    if frame_errors or run["exitCode"] != 0 or not run["finished"]:
        raise ValueError(f"{label}: invalid run or GL errors: {frame_errors}, {run}")

    metrics = {}
    for name, suffix in (("final", ""), ("preResolve", "-pre-resolve")):
        phases = phase_means(results, metadata, suffix)
        metrics[name] = {band: summarize_phases(phases, mask)
                         for band, mask in masks.items()}
        del phases
    return ({
        "run": run_name,
        "jarSha256": fixture["jarSha256"],
        "shader": fixture["shader"],
        "shaderOptions": fixture["shaderOptions"],
        "edgeHistoryEnabled": fixture.get("edgeHistoryEnabled", True),
        "negativeSurfaceLayer": fixture["negativeSurfaceLayer"],
        "surfaceLayerStates": [list(state) for state in sorted(layers)],
        "rasterScale": [metadata[0]["rasterScale"][0], metadata[0]["rasterScale"][1]],
        "distinctJitters": len(jitter_set),
        "fixtureScenes": run["scenes"],
        "metrics": metrics,
    }, jitter_set)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for key, default in DEFAULT_RUNS.items():
        parser.add_argument("--" + key, dest=key.replace("-", "_"), default=default, help=f"fixture label for {key}")
    parser.add_argument("--output", type=Path,
                        default=ROOT / "build" / "reports" / "contact-edge-jitter-analysis-r1.json")
    args = parser.parse_args()

    first = ROOT / "build" / "render-regression" / args.__dict__["4x_default"] / "results"
    frame = read_json(first / "joint-coplanar-static-00.json")
    inverse = np.linalg.inv(np.asarray(frame["inverseDisplayViewProjection"], dtype=np.float64).reshape((4, 4), order="F"))
    camera = np.asarray(frame["camera"], dtype=np.float64)

    def project(point: tuple[float, float, float]) -> tuple[float, float]:
        relative = np.asarray(point, dtype=np.float64) - camera
        clip = inverse @ np.append(relative, 1.0)
        ndc = clip[:3] / clip[3]
        return (float((ndc[0] + 1.0) * 640.0), float((1.0 - ndc[1]) * 400.0))

    start = project((-13, 140, 16))
    end = project((13, 140, 16))
    x0, x1 = sorted((start[0], end[0]))
    xs = np.arange(1280, dtype=np.float64)[None, :]
    ys = np.arange(800, dtype=np.float64)[:, None]
    slope = (end[1] - start[1]) / (end[0] - start[0])
    line_y = start[1] + (xs - start[0]) * slope
    distance = ys - line_y
    base = (xs >= int(x0)) & (xs <= int(x1)) & (ys >= 620) & (ys <= 655)
    masks = {f"{lo}:{hi}": base & (distance >= lo) & (distance < hi) for lo, hi in BANDS}

    cases = {}
    jitter_sets = []
    for key in DEFAULT_RUNS:
        row, jitters = analyze_case(key, args.__dict__[key.replace("-", "_")], masks)
        cases[key] = row
        jitter_sets.append(jitters)
    if not all(values == jitter_sets[0] for values in jitter_sets[1:]):
        raise ValueError("A/B cases do not share the same actual jitter vector set")
    jar_hashes = {row["jarSha256"] for row in cases.values()}
    if len(jar_hashes) != 1:
        raise ValueError(f"A/B cases use different jars: {jar_hashes}")

    output = {
        "contactWorldLine": [[-13, 140, 16], [13, 140, 16]],
        "projectedContactLine": {"start": start, "end": end, "screenYPerX": slope},
        "captureWidthHeight": [1280, 800],
        "jitterVectors": len(jitter_sets[0]),
        "jitterSetsIdentical": True,
        "jarSha256": next(iter(jar_hashes)),
        "phaseMethod": "average duplicate captures by exact jitter vector, then compute per-pixel RGB temporal standard deviation across 23 phases",
        "rangeMethod": "count pixels whose maximum per-channel range over 23 phase means exceeds the threshold",
        "cases": cases,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"output": str(args.output), "projectedContactLine": output["projectedContactLine"],
                      "jitterVectors": output["jitterVectors"],
                      "cases": {name: value["metrics"]["final"] for name, value in cases.items()}}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
