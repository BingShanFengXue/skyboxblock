#!/usr/bin/env python3
"""Compare completed Q3 fixture cases; never start a game or turn findings into process errors."""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import math
import re
import statistics
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image

MAIN_PHASES = ('empty', 'on-a', 'off-a', 'off-b', 'on-b', 'moved', 'cut', 'restored',
               'q3-static-on', 'q3-motion-on', 'q3-motion-off')
PORT_PHASES = ('fixed', 'turn', 'translate', 'off')
PORT_LOCKED_PHASES = ('fixed', 'turn', 'off')
PORT_LOCKED_FRAMES = 720
PORT_TRACK = ('camera_x', 'camera_y', 'camera_z', 'camera_yaw', 'camera_pitch', 'view_signature')
PORT_GEOMETRY = ('faces', 'render_enabled', 'geometry_reused', 'section_blocks', 'fallback_entities',
                 'culled_faces', 'section_mesh_rebuilds', 'geometry_append_floats', 'index_entries',
                 'distance_candidates', 'frustum_rejected', 'frustum_accepted')
PORT_LOCKED_CONFIG = ('pose', 'yawStepPerRootFrame', 'rotationWarmupRootFrames', 'fixedAdditionalSettleRootFrames',
                      'shellWarmupFrames', 'phaseSettleFrames', 'timingTailRootFrames')
PORT_TICK_CONFIG = ('pose', 'yawStepPerClientTick', 'walkSpeedAttribute', 'shellWarmupFrames',
                    'rotationWarmupFrames', 'phaseWarmupFrames')
POSE = ('camera_x', 'camera_y', 'camera_z', 'requested_yaw', 'view_m00', 'view_m02')
GEOMETRY = ('root_reused', 'section_mode', 'render_enabled', 'section_hits', 'section_rebuilds',
            'float_count', 'appended_floats')
DIST = ('p50', 'p95', 'p99')
DISK_EXPECTED = dict(expected=60216, actual=60216, missing=0, extra=0, duplicates=0)


def load(path):
    with path.open(encoding='utf-8') as f:
        return json.load(f)


def child(directory, name):
    path = (directory / name).resolve(strict=True)
    if not path.is_relative_to(directory.resolve()):
        raise ValueError(f'Case reference escapes {directory}: {name}')
    return path


def finite(raw):
    n = float(raw)
    if not math.isfinite(n):
        raise ValueError(f'Nonfinite CSV value: {raw!r}')
    return n


def rows(path, int_fields, real_fields=(), text_fields=()):
    with path.open(encoding='utf-8', newline='') as f:
        reader = csv.DictReader(f)
        required = {'frame', *int_fields, *real_fields, *text_fields}
        if not required.issubset(reader.fieldnames or ()):
            raise ValueError(f'{path}: missing fields {required - set(reader.fieldnames or ())}')
        result = []
        for i, row in enumerate(reader):
            if None in row or int(row['frame']) != i:
                raise ValueError(f'{path}: malformed or nonconsecutive frame {i}')
            result.append(dict(frame=i, **{k: int(row[k]) for k in int_fields},
                               **{k: finite(row[k]) for k in real_fields}, **{k: row[k] for k in text_fields}))
    if not result:
        raise ValueError(f'{path}: no rows')
    return result


def dist_ns(values):
    vals = sorted(values)
    if vals and vals[0] < 0:
        raise ValueError('Negative time in a measured interval')
    return dict(n=len(vals), **{k: vals[math.ceil(q * len(vals)) - 1] / 1e6 if vals else None
                              for k, q in zip(DIST, (.5, .95, .99))})


def interval_ns(data, key):
    if data[0][key] != -1 or any(row[key] <= 0 for row in data[1:]):
        raise ValueError(f'{key}: expected -1 at row 0 followed by positive intervals')
    return [row[key] for row in data[1:]]


def ab(base, opt):
    return dict(baseMs=base, optMs=opt, improvementPct={
        k: 100 * (base[k] - opt[k]) / base[k] if base[k] and opt[k] is not None else None for k in DIST})


def image_diff(left, right):
    with Image.open(left) as a, Image.open(right) as b:
        out = dict(basePath=str(left), optPath=str(right), baseSize=a.size, optSize=b.size)
        if a.size != b.size:
            return out | dict(equal=False, changedPixels=None, maxAbsChannelDelta=None, meanAbsChannelDelta=None)
        delta = np.abs(np.asarray(a.convert('RGB'), dtype=np.int16) - np.asarray(b.convert('RGB'), dtype=np.int16))
    count = int(np.count_nonzero(np.any(delta, axis=2)))
    return out | dict(equal=count == 0, changedPixels=count, maxAbsChannelDelta=int(delta.max()),
                      meanAbsChannelDelta=float(delta.mean()))


def sha(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def jar_identity(path, production, probe=None):
    jars = {p.name: sha(p) for p in sorted(path.glob('*.jar'))}
    for value in (production,) if probe is None else (production, probe):
        if not re.fullmatch('[0-9a-f]{64}', value) or value not in jars.values():
            raise ValueError(f'{path}: declared SHA-256 does not identify an installed JAR: {value}')
    return jars


def main_case(case):
    report = load(case / 'shell-report.json')
    plan = load(case / 'r30-owned.json')
    if set(report['phases']) != set(MAIN_PHASES) or not plan['q3ProductionTiming']:
        raise ValueError(f'{case}: expected eleven R30 phases with Q3 production timings')
    prod, probe = plan['productionJarSha256'], plan['probeJarSha256']
    if prod != report['productionJarSha256']:
        raise ValueError(f'{case}: shell and plan production JAR SHA-256 disagree')
    actual = jar_identity(case / 'mods', prod, probe)
    for path, expected in report['inputs'].items():
        if Path(path).name.endswith('.jar') and actual.get(Path(path).name) != expected:
            raise ValueError(f'{case}: installed input JAR hash mismatch: {path}')
    jvm = load(case / 'r30-command.json')
    for flag in ('-Dskyboxblock.regression=false', '-Dskyboxblock.perf.baseline=false', '-Dskyboxblock.perf.capture=true'):
        if flag not in jvm:
            raise ValueError(f'{case}: required JVM flag absent: {flag}')
    meta = dict(case=str(case), jarSha256=prod, probeJarSha256=probe, installedJarSha256=actual,
                diskBlockEntities=report['diskBlockEntities'], profile=plan['profile'])
    return report, meta


def main_phase(case, report, name):
    data = report['phases'][name]
    q3 = data['q3']
    folder = case / 'r30-results'
    p, t = (child(folder, q3[key]) for key in ('frameRows', 'renderPerfRows'))
    frames = rows(p, ('root_transaction', 'tail_interval_ns', 'view_changed', *GEOMETRY), POSE)
    timing = rows(t, ('frame_interval_ns', 'faces', 'render_enabled', 'index_entries', 'SUPPLEMENT_CPU_ns'))
    if not len(frames) == len(timing) == q3['sampleFrames']:
        raise ValueError(f'{case}/{name}: probe, timing and plan row counts disagree')
    for i, (f, trow) in enumerate(zip(frames, timing)):
        if (f['root_transaction'] != frames[0]['root_transaction'] + i or f['float_count'] != trow['faces'] * 18
                or f['render_enabled'] != trow['render_enabled']):
            raise ValueError(f'{case}/{name}: phase evidence not aligned at frame {i}')
    interval_ns(frames, 'tail_interval_ns')
    interval_ns(timing, 'frame_interval_ns')
    eligible = [i for i, f in enumerate(frames) if f['view_changed'] and not f['root_reused']
                and f['section_mode'] and f['section_hits'] > 0 and f['appended_floats'] > 0]
    scope = lambda ii: dict(supplementCpu=dist_ns(timing[i]['SUPPLEMENT_CPU_ns'] for i in ii),
                            rootTail=dist_ns(frames[i]['tail_interval_ns'] for i in ii if i != 0))
    summary = dict(frameCsv=str(p), renderCsv=str(t), rawRows=len(frames), targetRows=len(eligible),
                   rootReusedRows=sum(r['root_reused'] for r in frames),
                   sectionHits=sum(r['section_hits'] for r in frames), sectionRebuilds=sum(r['section_rebuilds'] for r in frames),
                   appendedFloats=sum(r['appended_floats'] for r in frames),
                   allRows=scope(range(len(frames))), targetRowsOnly=scope(eligible),
                   shellReport={k: data[k] for k in ('p50Ms', 'p95Ms', 'p99Ms')} | {
                       k: q3[k] for k in ('targetRootTailIntervals', 'targetSupplementCpuMs') if k in q3})
    return frames, summary


def frame_diffs(base, opt, keys=(*POSE, 'view_changed', *GEOMETRY)):
    n = min(len(base), len(opt))
    fields = {k: [i for i in range(n) if base[i][k] != opt[i][k]] for k in keys}
    missing_base = list(range(n, len(opt)))
    missing_opt = list(range(n, len(base)))
    diff = sorted(set().union(*fields.values(), missing_base, missing_opt))
    return dict(count=len(diff), indices=diff, missingBaseIndices=missing_base, missingOptIndices=missing_opt,
                fields={k: dict(count=len(v), indices=v) for k, v in fields.items()})


def main_compare(base, opt):
    a, meta_a = main_case(base)
    b, meta_b = main_case(opt)
    images = {name: image_diff(child(base / 'r30-results', a['phases'][name]['image']),
                               child(opt / 'r30-results', b['phases'][name]['image'])) for name in MAIN_PHASES}
    phases = {}
    for name in MAIN_PHASES[-3:]:
        ar, left = main_phase(base, a, name)
        br, right = main_phase(opt, b, name)
        phases[name] = dict(base=left, opt=right, frameDifferences=frame_diffs(ar, br),
                            timings={scope: {metric: ab(left[scope][metric], right[scope][metric])
                                             for metric in ('supplementCpu', 'rootTail')}
                                     for scope in ('allRows', 'targetRowsOnly')})
    motion = phases['q3-motion-on']
    gates = dict(sameIndependentProbe=meta_a['probeJarSha256'] == meta_b['probeJarSha256'],
                 exactDiskBlockEntities=all(m['diskBlockEntities'] == DISK_EXPECTED for m in (meta_a, meta_b)),
                 exactPerFramePoseAndGeometry=all(p['frameDifferences']['count'] == 0 for p in phases.values()),
                 elevenRgbImagesEqual=all(im['equal'] for im in images.values()),
                 motionTargetCoverage=all(motion[k]['targetRows'] >= math.ceil(.9 * motion[k]['rawRows']) for k in ('base', 'opt')),
                 staticRootReuseSeen=all(phases['q3-static-on'][k]['rootReusedRows'] > 0 for k in ('base', 'opt')),
                 motionOffHasNoAppend=all(phases['q3-motion-off'][k]['appendedFloats'] == 0 for k in ('base', 'opt')))
    return dict(base=meta_a, opt=meta_b, phases=phases, rgb=images, evidenceChecks=gates)


def port_case(case):
    suite = load(case / 'perf-suite.json')
    prepared = load(case / 'preparation.json')
    prod = suite['jarSha256']
    if not suite['variant'].startswith('opt') or prod != prepared['modSha256']:
        raise ValueError(f'{case}: expected modern path and consistent production JAR hash')
    mods = case / 'game' / 'mods'
    actual = jar_identity(mods, prod)
    probes = {}
    for name, digest in actual.items():
        with zipfile.ZipFile(mods / name) as jar:
            if any(p.endswith('/Fixture262Client.class') for p in jar.namelist()):
                probes[name] = dict(sha256=digest, embeddedInProduction=digest == prod)
    if not probes:
        raise ValueError(f'{case}: no installed fixture carrier found')
    modes = [key for key in ('q3', 'q3FrameLocked') if key in suite]
    if len(modes) != 1:
        raise ValueError(f'{case}: expected exactly one Q3 protocol')
    mode = modes[0]
    q3 = suite[mode]
    locked = mode == 'q3FrameLocked'
    expected_phases = set(PORT_LOCKED_PHASES if locked else PORT_PHASES)
    if set(q3['phases']) != expected_phases or set(suite['results']) != expected_phases:
        raise ValueError(f'{case}: wrong phase set for {mode}')
    observed = {} if locked else dict(rotationWarmupDegrees=q3['rotationWarmupDegrees'])
    return suite, dict(case=str(case), jarSha256=prod, probeCarriers=probes, installedJarSha256=actual,
                       protocol=mode, profile=q3['profile'], fixtureConfig={
                           k: q3[k] for k in (PORT_LOCKED_CONFIG if locked else PORT_TICK_CONFIG)},
                       observed=observed, resolution=suite['resolution'])


def port_stats(data):
    faces = [r['faces'] for r in data]
    ratios = [r['SUPPLEMENT_CPU_ns'] / r['faces'] for r in data if r['faces'] > 0]
    return dict(supplementCpu=dist_ns(r['SUPPLEMENT_CPU_ns'] for r in data),
                rootBeginInterval=dist_ns(r['frame_interval_ns'] for r in data if r['frame'] != 0),
                facesMin=min(faces) if faces else None, facesMax=max(faces) if faces else None,
                medianSupplementNsPerFace=statistics.median(ratios) if ratios else None)


def port_phase(case, suite, phase):
    result = suite['results'][phase]
    pose = suite['q3']['phases'][phase]
    if result['id'] != 'perf-q3-' + phase or not result['ok']:
        raise ValueError(f'{case}/{phase}: source fixture did not complete phase')
    control = case / 'control'
    path = child(control, result['id'] + '.csv')
    data = rows(path, ('frame_interval_ns', 'faces', 'render_enabled', 'index_entries', 'SUPPLEMENT_CPU_ns'))
    if len(data) != suite['frames']:
        raise ValueError(f'{path}: row count differs from suite frame count')
    interval_ns(data, 'frame_interval_ns')
    if any(r['index_entries'] < 0 or r['faces'] < 0 for r in data):
        raise ValueError(f'{path}: incomplete geometry counters')
    positive = [r for r in data if r['index_entries'] > 0]
    return dict(csv=str(path), capture=str(child(control, result['capture'])), allRows=port_stats(data),
                positiveIndexRowsOnly=port_stats(positive), rendersAsExpected=all(r['render_enabled'] == (phase != 'off') for r in data),
                before=pose['before'], endAfterPerfTail=pose['endAfterPerfTail'],
                withinRunPoseDelta={k: pose[k] for k in ('positionDelta', 'yawDelta', 'cameraVPMaxDelta')})


def pose_diff(a, b):
    keys = ('cameraX', 'cameraY', 'cameraZ', 'yaw', 'pitch')
    deltas = {k: b[k] - a[k] for k in keys}
    matrix = max(abs(u - v) for u, v in zip(a['cameraVP'], b['cameraVP'], strict=True))
    return dict(optMinusBase=deltas, cameraVPMaxAbsDelta=matrix, equal=matrix == 0 and not any(deltas.values()))


def port_locked_evidence(data, phase, q3, endpoint):
    if len(data) != PORT_LOCKED_FRAMES or q3['yawStepPerRootFrame'] != .5:
        raise ValueError('Expected 720 root rows and .5 degree frame-locked yaw step')
    interval_ns(data, 'frame_interval_ns')
    anchor = tuple(finite(data[0][k]) for k in PORT_TRACK[:3])
    x, y, z = q3['pose'][:3]
    if not (abs(anchor[0] - x) <= .05 and y < anchor[1] < y + 2 and abs(anchor[2] - z) <= .05):
        raise ValueError(f'{phase}: unexpected camera anchor {anchor}')
    turn, fixed = phase == 'turn', phase == 'fixed'
    active = phase != 'off'
    timeline, geometry, target = [], [], []
    for i, row in enumerate(data):
        point = tuple(finite(row[k]) for k in PORT_TRACK[:3])
        yaw = finite(row['camera_yaw'])
        expected = 0 if fixed else i * q3['yawStepPerRootFrame']
        if (row['frame'] != i or point != anchor or finite(row['camera_pitch']) != 0
                or abs((yaw - expected + 180) % 360 - 180) > 1e-4 or not row['view_signature']):
            raise ValueError(f'{phase}: bad frame-locked camera/view at row {i}')
        faces = row['faces']
        if (any(row[k] < 0 for k in PORT_GEOMETRY) or row['frame_faces'] != faces
                or row['render_enabled'] != int(active) or (faces > 0) != active
                or row['geometry_reused'] != int(fixed) or (row['index_entries'] > 0) != turn
                or row['section_mesh_rebuilds'] != 0
                or row['geometry_append_floats'] != (faces * 18 if turn else 0)):
            raise ValueError(f'{phase}: bad frame-locked branch/geometry at row {i}')
        timeline.append(tuple(row[k] for k in PORT_TRACK))
        geometry.append(tuple(row[k] for k in PORT_GEOMETRY))
        if active and not row['geometry_reused'] and row['geometry_append_floats'] > 0 and row['index_entries'] > 0:
            target.append(row)
    headings = len({r[-1] for r in timeline})
    endpoint_yaw = finite(endpoint['yaw'])
    if (headings != (1 if fixed else PORT_LOCKED_FRAMES) or tuple(endpoint[k] for k in ('cameraX', 'cameraY', 'cameraZ')) != anchor
            or finite(endpoint['pitch']) != 0 or abs((endpoint_yaw - float(timeline[-1][3]) + 180) % 360 - 180) > 1e-4):
        raise ValueError(f'{phase}: view count or capture endpoint inconsistent with CSV')
    def digest(values):
        return hashlib.sha256(json.dumps(values, separators=(',', ':')).encode('utf-8')).hexdigest()
    evidence = dict(cameraAnchor=list(anchor), endpointYaw=endpoint_yaw, distinctViews=headings,
                    trajectorySha256=digest(timeline), geometrySha256=digest(geometry),
                    rootReuseRows=sum(r['geometry_reused'] for r in data),
                    measuredAppendFloats=sum(r['geometry_append_floats'] for r in data))
    return timeline, target, evidence


def port_locked_phase(case, suite, phase):
    result = suite['results'][phase]
    q3 = suite['q3FrameLocked']
    if result['id'] != 'perf-q3-fl-' + phase or not result['ok'] or suite['frames'] != PORT_LOCKED_FRAMES:
        raise ValueError(f'{case}/{phase}: incomplete frame-locked phase')
    control = case / 'control'
    path = child(control, result['id'] + '.csv')
    data = rows(path, ('frame_interval_ns', 'frame_faces', 'SUPPLEMENT_CPU_ns', *PORT_GEOMETRY), text_fields=PORT_TRACK)
    timeline, target, evidence = port_locked_evidence(data, phase, q3, result)
    if any(q3['phases'][phase][k] != v for k, v in evidence.items()):
        raise ValueError(f'{case}/{phase}: CSV evidence differs from the published phase summary')
    summary = dict(csv=str(path), capture=str(child(control, result['capture'])),
                   allRows=port_stats(data), targetRowsOnly=port_stats(target),
                   endpoint={k: result[k] for k in ('cameraX', 'cameraY', 'cameraZ', 'yaw', 'pitch', 'cameraVP')},
                   observed=evidence | dict(sectionMeshRebuilds=sum(r['section_mesh_rebuilds'] for r in data),
                                            positiveIndexRows=sum(r['index_entries'] > 0 for r in data)))
    return data, timeline, summary


def port_locked_compare(base, opt, a, b, meta_a, meta_b, audit):
    phases, tracks = {}, {'base': {}, 'opt': {}}
    for name in PORT_LOCKED_PHASES:
        ar, tracks['base'][name], left = port_locked_phase(base, a, name)
        br, tracks['opt'][name], right = port_locked_phase(opt, b, name)
        phases[name] = dict(base=left, opt=right,
                            trajectoryDifferences=frame_diffs(ar, br, PORT_TRACK),
                            geometryDifferences=frame_diffs(ar, br, PORT_GEOMETRY),
                            endpointDifference=pose_diff(left['endpoint'], right['endpoint']),
                            timings={scope: {metric: ab(left[scope][metric], right[scope][metric])
                                              for metric in ('supplementCpu', 'rootBeginInterval')}
                                     for scope in ('allRows', 'targetRowsOnly')},
                            rgb=image_diff(Path(left['capture']), Path(right['capture'])))
    gates = dict(sameFixtureConfig=meta_a['fixtureConfig'] == meta_b['fixtureConfig'],
                 sameProfileAndResolution=(meta_a['profile'], meta_a['resolution']) == (meta_b['profile'], meta_b['resolution']),
                 exactPerFrameTrajectory=all(p['trajectoryDifferences']['count'] == 0 for p in phases.values()),
                 exactPerFrameGeometry=all(p['geometryDifferences']['count'] == 0 for p in phases.values()),
                 withinRunControlsSameTrack=all(t['turn'] == t['off'] and t['fixed'][0] == t['turn'][0] for t in tracks.values()),
                 allEndpointPosesEqual=all(p['endpointDifference']['equal'] for p in phases.values()),
                 threeRgbImagesEqual=all(p['rgb']['equal'] for p in phases.values()),
                 turnAllTargetRows=all(phases['turn'][k]['targetRowsOnly']['supplementCpu']['n'] == PORT_LOCKED_FRAMES for k in tracks),
                 fixedAllRootReuse=all(phases['fixed'][k]['observed']['rootReuseRows'] == PORT_LOCKED_FRAMES for k in tracks),
                 offNoGeometryAppend=all(phases['off'][k]['observed']['measuredAppendFloats'] == 0 for k in tracks),
                 noSectionRebuilds=all(p[k]['observed']['sectionMeshRebuilds'] == 0 for p in phases.values() for k in tracks))
    adapter = None
    if audit is not None:
        audit = audit.resolve(strict=True)
        adapter = dict(path=str(audit), sha256=sha(audit), report=load(audit))
    meta_a = meta_a | dict(artifactRole='instrumented test.18 baseline (original renderer with measurement adapter)',
                           originalFrozenJar=False)
    return dict(protocol='q3FrameLocked', base=meta_a, opt=meta_b | dict(artifactRole='instrumented candidate'),
                adapterAudit=adapter, phases=phases, evidenceChecks=gates,
                baselineNote='Baseline JAR SHA identifies the instrumented adapter artifact, not the frozen original test.18 JAR.',
                timingNote='SUPPLEMENT CPU includes section-path CPU work, not only the append loop or GPU time.')


def port_compare(base, opt, adapter_audit=None):
    a, meta_a = port_case(base)
    b, meta_b = port_case(opt)
    if meta_a['protocol'] != meta_b['protocol']:
        raise ValueError('Cannot compare tick-driven and frame-locked 26.2 cases')
    if meta_a['protocol'] == 'q3FrameLocked':
        return port_locked_compare(base, opt, a, b, meta_a, meta_b, adapter_audit)
    if adapter_audit is not None:
        raise ValueError('--port-adapter-audit applies only to frame-locked 26.2 cases')
    phases = {}
    for name in PORT_PHASES:
        left, right = port_phase(base, a, name), port_phase(opt, b, name)
        phases[name] = dict(base=left, opt=right, poseDeltas={k: pose_diff(left[k], right[k])
                            for k in ('before', 'endAfterPerfTail')}, timings={scope: {
                                metric: ab(left[scope][metric], right[scope][metric])
                                for metric in ('supplementCpu', 'rootBeginInterval')}
                            for scope in ('allRows', 'positiveIndexRowsOnly')})
        if name in ('fixed', 'off'):
            phases[name]['rgb'] = image_diff(Path(left['capture']), Path(right['capture']))
    gates = dict(sameFixtureConfig=meta_a['fixtureConfig'] == meta_b['fixtureConfig'],
                 sameProfileAndResolution=(meta_a['profile'], meta_a['resolution']) == (meta_b['profile'], meta_b['resolution']),
                 fixedOffEndPosesEqual=all(phases[k]['poseDeltas']['endAfterPerfTail']['equal'] for k in ('fixed', 'off')),
                 fixedOffRgbEqual=all(phases[k]['rgb']['equal'] for k in ('fixed', 'off')),
                 fixedOffFaceRangesEqual=all(phases[k]['base']['allRows'][f] == phases[k]['opt']['allRows'][f]
                                            for k in ('fixed', 'off') for f in ('facesMin', 'facesMax')),
                 expectedRenderFlags=all(p[k]['rendersAsExpected'] for p in phases.values() for k in ('base', 'opt')),
                 movementSectionRowsPresent=all(phases[p][k]['positiveIndexRowsOnly']['supplementCpu']['n'] > 0
                                                for p in ('turn', 'translate') for k in ('base', 'opt')))
    return dict(base=meta_a, opt=meta_b, phases=phases, evidenceChecks=gates,
                motionLimitation='Tick-driven, not frame matched; endpoint includes the perf tail. Motion PNGs are not equality oracles.',
                indexLimitation='index_entries > 0 is a section-path proxy, not a clean mesh-hit or copy/upload measurement.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ('main-base', 'main-opt', 'port-base', 'port-opt', 'output'):
        parser.add_argument('--' + flag, required=True, type=Path)
    parser.add_argument('--port-adapter-audit', type=Path,
                        help='Optional external JSON provenance audit for the instrumented 26.2 baseline')
    args = parser.parse_args()
    if args.output.exists():
        parser.error(f'Output already exists: {args.output}')
    cases = [p.resolve(strict=True) for p in (args.main_base, args.main_opt, args.port_base, args.port_opt)]
    if len(set(cases)) != 4 or not all(p.is_dir() for p in cases):
        parser.error('Provide four distinct completed case directories')
    result = dict(schemaVersion=1, analysisComplete=True, releaseAccepted=False,
                  method=dict(percentiles='nearest rank', improvementPct='100 * (base - opt) / base; null if base is zero or subset is empty',
                              timing='CPU wall intervals and CPU SUPPLEMENT duration; no GPU or FPS inference; no cross-version pooling',
                              quality='Evidence-check mismatches are reported findings, not a source/analysis error or release decision.'),
                  main1211=main_compare(*cases[:2]), port262=port_compare(*cases[2:], adapter_audit=args.port_adapter_audit))
    with args.output.open('x', encoding='utf-8') as f:
        json.dump(result, f, ensure_ascii=False, indent=2, allow_nan=False)
        f.write('\n')
    print(json.dumps({k: result[k]['evidenceChecks'] for k in ('main1211', 'port262')}, ensure_ascii=False))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
