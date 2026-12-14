#!/usr/bin/env python3
"""Serial 26.2 render-work A/B on fresh isolated worlds; does not start or modify the user's instance."""
from __future__ import annotations

import argparse
import contextlib
import csv
import hashlib
import importlib.util
import io
import json
import math
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('skybox_runtime', HERE / 'runtime-regression.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)

BACKDROP = [
    'gamemode spectator @a', 'tp @a 0.500 -60.000 -8.000 0 0',
    'weather clear', 'time set 6000',
    'fill -24 -60 7 24 -38 7 minecraft:sandstone',
    'fill -3 -60 6 3 -52 6 minecraft:blue_concrete',
]
SCENES = [
    ('empty', [], True),
    ('small', ['fill -1 -59 4 1 -58 4 skyboxblock:sky_block'], True),
    ('large', ['fill -1 -59 4 1 -58 4 minecraft:air', 'fill -24 -60 5 24 -38 5 skyboxblock:sky_block',
               'fill 3 -60 3 4 -52 3 minecraft:glass'], True),
    ('panorama', ['fill -24 -60 5 24 -38 5 skyboxblock:kloppenheim_sky_block',
                  'fill 3 -60 3 4 -52 3 minecraft:air'], True),
    ('global-off', ['skyboxblock env render_skybox false',
                    'execute if block 0 -59 5 skyboxblock:kloppenheim_sky_block'], False),
    ('player-on', ['skyboxblock player @a render_skybox true'], True),
    ('player-reset', ['skyboxblock player @a reset render_skybox'], False),
    ('restore', ['skyboxblock env reset render_skybox'], True),
    ('large-shell', [
        'tp @a 0.500 -60.000 -8.000 97 -36.5',
        'fill -24 -60 3 24 -38 7 minecraft:air',
        'fill -60 -63 -60 -60 4 59 skyboxblock:sky_block',
        'fill 59 -63 -60 59 4 59 skyboxblock:sky_block',
        'fill -59 -63 -60 58 4 -60 skyboxblock:sky_block',
        'fill -59 -63 59 58 4 59 skyboxblock:sky_block',
        'fill -59 -63 -59 58 -63 58 skyboxblock:sky_block',
        'fill -59 4 -59 58 4 58 skyboxblock:sky_block',
    ], True),
    ('large-shell-panorama', [
        'fill -60 -63 -60 -60 4 59 skyboxblock:kloppenheim_sky_block',
        'fill 59 -63 -60 59 4 59 skyboxblock:kloppenheim_sky_block',
        'fill -59 -63 -60 58 4 -60 skyboxblock:kloppenheim_sky_block',
        'fill -59 -63 59 58 4 59 skyboxblock:kloppenheim_sky_block',
        'fill -59 -63 -59 58 -63 58 skyboxblock:kloppenheim_sky_block',
        'fill -59 4 -59 58 4 58 skyboxblock:kloppenheim_sky_block',
    ], True),
    ('large-shell-cut', ['fill -60 -50 -5 -60 -39 5 minecraft:air'], True),
    ('large-shell-restore', ['fill -60 -50 -5 -60 -39 5 skyboxblock:kloppenheim_sky_block'], True),
    ('large-shell-occluder', ['fill -59 -50 -5 -59 -39 5 minecraft:stone'], True),
    ('large-shell-occluder-remove', ['fill -59 -50 -5 -59 -39 5 minecraft:air'], True),
    ('large-shell-off', ['skyboxblock env render_skybox false'], False),
]


# All Q3 cases start inside one already-loaded chunk, looking down the same runway.
Q3_POSE = (0.5, -31.0, -14.5, 0, 0)
Q3_TURN_STEP = 1.0
Q3_WALK_SPEED = 0.018
Q3_PHASES = ('fixed', 'turn', 'translate', 'off')


def q3_response(result, enabled, label):
    if result.get('shadersActive') is not False or result.get('renderSkybox') is not enabled or not result.get('serverEnforced'):
        raise RuntimeError(f'{label}: incorrect shader or authoritative render state')
    for operation in result.get('commands', []):
        if operation.get('success') is not True:
            raise RuntimeError(f'{label}: command failed: {operation}')
    return {key: result[key] for key in ('frame', 'cameraX', 'cameraY', 'cameraZ', 'cameraVP', 'yaw', 'pitch')}


def q3_evidence(control, stem, phase, frames, size, before, end):
    with (control / f'{stem}.csv').open(encoding='utf-8', newline='') as stream:
        rows = list(csv.DictReader(stream))
    if len(rows) != frames or [int(row['frame']) for row in rows] != list(range(frames)):
        raise RuntimeError(f'{stem}: incomplete or out-of-order capture')
    with (control / f'{stem}.png').open('rb') as stream:
        header = stream.read(24)
    if len(header) != 24 or header[:8] != b'\x89PNG\r\n\x1a\n' or header[12:16] != b'IHDR':
        raise RuntimeError(f'{stem}: missing PNG dimensions')
    actual_size = struct.unpack('>II', header[16:24])
    if actual_size != tuple(size):
        raise RuntimeError(f'{stem}: actual size {actual_size} != requested {tuple(size)}')

    # The first CSV row has no previous frame interval. All following rows are in-window.
    rows = rows[1:]
    active = phase != 'off'
    if any(int(row['frame_interval_ns']) <= 0 or int(row['render_enabled']) != int(active)
           or ((int(row['faces']) > 0) != active) or int(row['faces']) < 0 for row in rows):
        raise RuntimeError(f'{stem}: invalid timing or shell render state in CSV')
    branch_rows = [row for row in rows if int(row['index_entries']) > 0]
    thirds = [sum(int(row['index_entries']) > 0 for row in rows[len(rows)*i//3:len(rows)*(i+1)//3])
              for i in range(3)]
    shapes = {tuple(int(row[key]) for key in ('faces', 'distance_candidates', 'frustum_rejected', 'frustum_accepted'))
              for row in branch_rows}
    delta = [end[key] - before[key] for key in ('cameraX', 'cameraY', 'cameraZ')]
    yaw = (end['yaw'] - before['yaw'] + 180) % 360 - 180
    view_delta = max(abs(a - b) for a, b in zip(before['cameraVP'], end['cameraVP'], strict=True))
    if end['frame'] - before['frame'] < frames or abs(end['pitch'] - before['pitch']) > .05:
        raise RuntimeError(f'{stem}: wrong capture span or unexpected pitch change')
    if phase == 'turn':
        if math.hypot(*delta) > .05 or abs(yaw) < 2 or view_delta < 1e-3:
            raise RuntimeError(f'{stem}: expected rotation in place; delta={delta}, yaw={yaw}, VP={view_delta}')
    elif phase == 'translate':
        if (math.hypot(*delta[:2]) > .05 or delta[2] < .25 or end['cameraZ'] >= -2
                or abs(yaw) > .05 or view_delta > 1e-3):
            raise RuntimeError(f'{stem}: expected forward translation short of runway stop; delta={delta}, yaw={yaw}, VP={view_delta}')
    elif math.hypot(*delta) > .05 or abs(yaw) > .05 or view_delta > 1e-3:
        raise RuntimeError(f'{stem}: fixed pose drifted; delta={delta}, yaw={yaw}, VP={view_delta}')
    if phase in ('turn', 'translate') and (not all(thirds) or len(shapes) < 2):
        raise RuntimeError(f'{stem}: no sustained in-window geometry change; section-path thirds={thirds}, shapes={len(shapes)}')
    if (phase == 'fixed' and len(branch_rows) * 20 > len(rows)) or (phase == 'off' and branch_rows):
        raise RuntimeError(f'{stem}: expected stationary root reuse or render-off; section-path rows={len(branch_rows)}')

    # Old CSVs can establish root reuse vs section-path work, but not mesh-level hits or uploads.
    optional = {key: sum(int(row[key]) for row in rows) for key in
                ('section_mesh_hits', 'section_mesh_rebuilds', 'geometry_append_floats', 'geometry_upload_bytes')
                if key in rows[0] and all(row[key] not in (None, '') for row in rows)}
    return dict(before=before, endAfterPerfTail=end, positionDelta=delta, yawDelta=yaw, cameraVPMaxDelta=view_delta,
                actualSize=actual_size, sampledIntervals=len(rows), positiveIndexRows=len(branch_rows),
                rootReuseProxyRows=len(rows)-len(branch_rows) if active else None,
                positiveIndexRowsByThird=thirds, distinctVisibleGeometryCounters=len(shapes),
                sampledFacesMin=min(int(row['faces']) for row in rows), sampledFacesMax=max(int(row['faces']) for row in rows),
                emittedFloatEquivalentOnSectionRows=sum(18*int(row['faces']) for row in branch_rows),
                directCounters=optional)


def run_q3(opts, call, control):
    panorama = next(commands for scene, commands, _ in SCENES if scene == 'large-shell-panorama')
    tp = 'tp @a ' + ' '.join(map(str, Q3_POSE))
    # Invisible floor plus a stop past the accepted travel envelope. Never approach the actual shell
    # or shift the camera's chunk; turning uses a stationary grounded player, not forward flight.
    setup = ['fill -24 -60 3 24 -38 7 minecraft:air', *panorama,
             'fill -1 -32 -16 1 -32 -1 minecraft:barrier',
             'fill -1 -31 -1 1 -29 -1 minecraft:barrier', 'gamemode adventure @a',
             'attribute @p minecraft:movement_speed base set 0', tp,
             'execute if block 0 -63 0 skyboxblock:kloppenheim_sky_block',
             'execute if block 0 4 0 skyboxblock:kloppenheim_sky_block',
             'execute if block -60 -31 0 skyboxblock:kloppenheim_sky_block',
             'execute if block 0 -31 59 skyboxblock:kloppenheim_sky_block']
    warm_start = q3_response(call('q3-shell-ready', commands=setup, moving=False, hud=False, frames=900), True, 'q3-shell-ready')
    # Build section meshes across a complete turn before collecting steady-state timings.
    warm_end = q3_response(call('q3-prewarm-turn', moving=True, yawStep=30, frames=360), True, 'q3-prewarm-turn')
    call('q3-prewarm-stop', moving=False, frames=2)
    warm_degrees = abs(warm_end['yaw'] - warm_start['yaw'])
    if warm_degrees < 360 or math.hypot(*(warm_end[k]-warm_start[k] for k in ('cameraX', 'cameraY', 'cameraZ'))) > .05:
        raise RuntimeError(f'Q3 rotation warmup incomplete or position drifted: degrees={warm_degrees}')
    results, evidence = {}, {}
    for phase in Q3_PHASES:
        enabled = phase != 'off'
        speed = Q3_WALK_SPEED if phase == 'translate' else 0
        settings = [f'attribute @p minecraft:movement_speed base set {speed}', tp]
        if not enabled:
            settings.append('skyboxblock env render_skybox false')
        ready = call('q3-ready-' + phase, commands=settings, moving=False, frames=180)
        stem = 'perf-q3-' + phase
        before = q3_response(ready, enabled, stem)
        if (abs(before['cameraX'] - Q3_POSE[0]) > .05 or abs(before['cameraZ'] - Q3_POSE[2]) > .05
                or not Q3_POSE[1] < before['cameraY'] < Q3_POSE[1] + 2
                or abs((before['yaw'] + 180) % 360 - 180) > .05 or abs(before['pitch']) > .05):
            raise RuntimeError(f'{stem}: fixture did not reach the common starting pose: {before}')
        # Arm after only two frames; leave motion running until the CSV and endpoint snapshot exist.
        result = call(stem, moving=phase in ('turn', 'translate'), yawStep=Q3_TURN_STEP if phase == 'turn' else 0,
                      frames=2, perf=opts.frames, capture=stem+'.png')
        call('q3-stop-motion-' + phase, moving=False, frames=2)
        end = q3_response(result, enabled, stem)
        results[phase] = result
        evidence[phase] = q3_evidence(control, stem, phase, opts.frames, opts.size, before, end)
        print(stem, 'section-path rows by third:', evidence[phase]['positiveIndexRowsByThird'],
              'camera delta:', evidence[phase]['positionDelta'], 'yaw delta:', evidence[phase]['yawDelta'], flush=True)
    return results, {'pose': Q3_POSE, 'yawStepPerClientTick': Q3_TURN_STEP, 'walkSpeedAttribute': Q3_WALK_SPEED,
                     'shellWarmupFrames': 900, 'rotationWarmupFrames': 360, 'rotationWarmupDegrees': warm_degrees, 'phaseWarmupFrames': 180,
                     'samplePoseNote': 'Endpoint includes the 12-frame perf tail; index and geometry counters are sampled inside the window. Motion is tick driven, so endpoint varies by client throughput.',
                     'sectionCounterNote': 'Positive index rows mean the section path ran; they do not distinguish clean mesh hits from rebuilds. Float equivalent is faces * 18, not a measured copy/upload.',
                     'phases': evidence}


FRAME_LOCKED_FRAMES = 720
FRAME_TRACK_COLUMNS = ('camera_x', 'camera_y', 'camera_z', 'camera_yaw', 'camera_pitch', 'view_signature')
FRAME_GEOMETRY_COLUMNS = ('faces', 'render_enabled', 'geometry_reused', 'section_blocks', 'fallback_entities',
                          'culled_faces', 'section_mesh_rebuilds', 'geometry_append_floats', 'index_entries',
                          'distance_candidates', 'frustum_rejected', 'frustum_accepted')


def frame_locked_evidence(control, stem, phase, size, end):
    with (control / f'{stem}.csv').open(encoding='utf-8', newline='') as stream:
        rows = list(csv.DictReader(stream))
    required = set(FRAME_TRACK_COLUMNS + FRAME_GEOMETRY_COLUMNS + ('frame', 'frame_faces', 'frame_interval_ns'))
    if len(rows) != FRAME_LOCKED_FRAMES or not required <= rows[0].keys():
        raise RuntimeError(f'{stem}: expected 720 instrumented root rows; use the instrumented test.18 baseline and candidate')
    with (control / f'{stem}.png').open('rb') as stream:
        header = stream.read(24)
    if len(header) != 24 or header[:8] != b'\x89PNG\r\n\x1a\n' or header[12:16] != b'IHDR' or struct.unpack('>II', header[16:24]) != tuple(size):
        raise RuntimeError(f'{stem}: wrong PNG dimensions, expected {tuple(size)}')
    anchor = tuple(float(rows[0][key]) for key in FRAME_TRACK_COLUMNS[:3])
    if (abs(anchor[0] - Q3_POSE[0]) > .05 or abs(anchor[2] - Q3_POSE[2]) > .05
            or not Q3_POSE[1] < anchor[1] < Q3_POSE[1] + 2):
        raise RuntimeError(f'{stem}: camera did not reach the common anchor: {anchor}')
    active = phase != 'off'
    timeline, geometry = [], []
    for index, row in enumerate(rows):
        yaw = float(row['camera_yaw'])
        expected_yaw = index / 2 if phase != 'fixed' else 0
        point = tuple(float(row[key]) for key in FRAME_TRACK_COLUMNS[:3])
        interval = int(row['frame_interval_ns'])
        if (int(row['frame']) != index or point != anchor or float(row['camera_pitch']) != 0
                or abs((yaw - expected_yaw + 180) % 360 - 180) > 1e-4 or not row['view_signature']
                or (interval != -1 if index == 0 else interval <= 0)):
            raise RuntimeError(f'{stem}: invalid root trajectory/timing at row {index}: {row}')
        faces, reused, appended = (int(row[key]) for key in ('faces', 'geometry_reused', 'geometry_append_floats'))
        if (int(row['render_enabled']) != int(active) or int(row['frame_faces']) != faces
                or reused != int(phase == 'fixed') or faces < 0 or ((faces > 0) != active)
                or appended != (faces * 18 if phase == 'turn' else 0)
                or (int(row['index_entries']) > 0) != (phase == 'turn')
                or int(row['section_mesh_rebuilds']) != 0):
            raise RuntimeError(f'{stem}: cold mesh, unexpected branch or misaligned geometry at row {index}: {row}')
        timeline.append(tuple(row[key] for key in FRAME_TRACK_COLUMNS))
        geometry.append(tuple(int(row[key]) for key in FRAME_GEOMETRY_COLUMNS))
    headings = len({row[-1] for row in timeline})
    endpoint = tuple(end[key] for key in ('cameraX', 'cameraY', 'cameraZ'))
    if (headings != (1 if phase == 'fixed' else FRAME_LOCKED_FRAMES) or endpoint != anchor
            or abs((end['yaw'] - float(timeline[-1][3]) + 180) % 360 - 180) > 1e-4 or end['pitch'] != 0):
        raise RuntimeError(f'{stem}: inconsistent view signatures or PNG/response endpoint')

    def digest(values):
        return hashlib.sha256(json.dumps(values, separators=(',', ':')).encode()).hexdigest()

    return timeline, dict(cameraAnchor=anchor, endpointYaw=end['yaw'], distinctViews=headings,
                          trajectorySha256=digest(timeline), geometrySha256=digest(geometry),
                          rootReuseRows=sum(int(row['geometry_reused']) for row in rows),
                          measuredAppendFloats=sum(int(row['geometry_append_floats']) for row in rows))


def run_q3_frame_locked(opts, call, control):
    panorama = next(commands for scene, commands, _ in SCENES if scene == 'large-shell-panorama')
    tp = 'tp @a ' + ' '.join(map(str, Q3_POSE))
    setup = ['fill -24 -60 3 24 -38 7 minecraft:air', *panorama,
             'fill -1 -32 -16 1 -32 -1 minecraft:barrier', 'gamemode adventure @a',
             'attribute @p minecraft:movement_speed base set 0', tp,
             'execute if block 0 -63 0 skyboxblock:kloppenheim_sky_block',
             'execute if block 0 4 0 skyboxblock:kloppenheim_sky_block',
             'execute if block -60 -31 0 skyboxblock:kloppenheim_sky_block',
             'execute if block 0 -31 59 skyboxblock:kloppenheim_sky_block']
    q3_response(call('q3-fl-shell-ready', commands=setup, moving=False, hud=False, frames=900), True, 'q3-fl-shell-ready')
    results, evidence, tracks = {}, {}, {}
    for phase in ('fixed', 'turn', 'off'):
        enabled = phase != 'off'
        settings = [tp] + ([] if enabled else ['skyboxblock env render_skybox false'])
        q3_response(call('q3-fl-ready-' + phase, commands=settings, moving=False, frames=180), enabled, phase)
        stem = 'perf-q3-fl-' + phase
        result = call(stem, frames=2, perf=opts.frames, frameLocked='fixed' if phase == 'fixed' else 'turn',
                      capture=stem+'.png')
        end = q3_response(result, enabled, stem)
        results[phase] = result
        tracks[phase], evidence[phase] = frame_locked_evidence(control, stem, phase, opts.size, end)
        print(stem, 'trajectory', evidence[phase]['trajectorySha256'],
              'geometry', evidence[phase]['geometrySha256'], flush=True)
    if tracks['turn'] != tracks['off'] or tracks['fixed'][0] != tracks['turn'][0]:
        raise RuntimeError('Q3 frame-locked controls did not render the same camera and view sequence')
    return results, {'pose': Q3_POSE, 'yawStepPerRootFrame': .5, 'rotationWarmupRootFrames': FRAME_LOCKED_FRAMES,
                     'fixedAdditionalSettleRootFrames': 2, 'shellWarmupFrames': 900, 'phaseSettleFrames': 180,
                     'timingTailRootFrames': 12, 'phases': evidence}


def run(opts, variant):
    name = f'{opts.label}-{variant}'
    case, game, control = runtime.paths(name)
    if opts.q3 or opts.q3_frame_locked:
        # Reserve the whole case, not just gameDir: partial prior runs are evidence, too.
        case.mkdir(parents=True, exist_ok=False)
    runtime.prepare(argparse.Namespace(name=name, mod=str(opts.jar), plain=not (opts.shader or opts.sodium), dh=False))
    option_file = game / 'options.txt'
    lines = option_file.read_text(encoding='utf-8').splitlines()
    values = {'maxFps': '260', 'enableVsync': 'false', 'bobView': 'false', 'fov': '0.0', 'renderDistance': '8'}
    lines = [line for line in lines if line.partition(':')[0] not in values]
    option_file.write_text('\n'.join(lines + [f'{k}:{v}' for k, v in values.items()]) + '\n', encoding='utf-8')
    proc = runtime.launch(argparse.Namespace(name=name, size=opts.size, jvm=['-Dskyboxblock.perf.capture=true',
                        f'-Dskyboxblock.perf.baseline={str(variant.startswith("base")).lower()}']))

    def call(scene, **params):
        with contextlib.redirect_stdout(io.StringIO()):
            return runtime.call(argparse.Namespace(name=name, file=None, timeout=180,
                                json=json.dumps({'id': scene, **params})))

    results = {}
    try:
        setup = call('setup', commands=BACKDROP, frames=300, clouds=False, **({'shader': opts.shader} if opts.shader else {}))
        if setup.get('shadersActive') != bool(opts.shader):
            raise RuntimeError(f'Wrong shader state: {name}: {setup.get("shader")}')
        call('freeze', commands=['time set 6000', 'tick freeze'], frames=120)
        q3 = {}
        if opts.q3_frame_locked:
            results, q3_data = run_q3_frame_locked(opts, call, control)
            q3 = {'q3FrameLocked': q3_data | {'profile': 'iris-sodium-shaders-off' if opts.sodium else 'plain-fabric'}}
        elif opts.q3:
            results, q3_data = run_q3(opts, call, control)
            q3 = {'q3': q3_data | {'profile': 'iris-sodium-shaders-off' if opts.sodium else 'plain-fabric'}}
        else:
            selected_scenes = [item for item in SCENES if not opts.scenes or item[0] in opts.scenes]
            for scene, commands, expected in selected_scenes:
                r = call('perf-' + scene, commands=commands, frames=180, perf=opts.frames, capture='perf-' + scene + '.png')
                if r.get('renderSkybox') != expected or not r.get('serverEnforced'):
                    raise RuntimeError(f'{name}/{scene}: client did not receive expected render state: {r}')
                for operation in r.get('commands', []):
                    if operation.get('success') is not True:
                        raise RuntimeError(f'{name}/{scene}: command failed: {operation}')
                if not (control / ('perf-' + scene + '.csv')).is_file():
                    raise RuntimeError(f'{name}/{scene}: timing CSV absent')
                results[scene] = r
                print(name, scene, 'enabled=' + str(expected), 'revision=' + str(r['serverRevision']), flush=True)
        runtime.write_json(case / 'perf-suite.json', {
            'variant': variant, 'shader': opts.shader, 'resolution': opts.size, 'frames': opts.frames,
            'jarSha256': hashlib.sha256(opts.jar.read_bytes()).hexdigest(), 'results': results, **q3,
        })
    finally:
        if proc.poll() is None:
            try:
                call('stop', stop=True)
                proc.wait(30)
            except Exception:
                proc.terminate()
                proc.wait(20)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--jar', type=Path, required=True)
    p.add_argument('--label', required=True)
    p.add_argument('--variants', nargs='+', default=['base', 'opt'])
    p.add_argument('--shader', choices=runtime.PACKS)
    p.add_argument('--sodium', action='store_true', help='include Iris/Sodium with shaders disabled')
    mode = p.add_mutually_exclusive_group()
    mode.add_argument('--q3', action='store_true', help='run the fixed/turn/translate/off shell suite (explicit --variants opt)')
    mode.add_argument('--q3-frame-locked', action='store_true', help='run instrumented fixed/turn/off with 720 root frames')
    p.add_argument('--scenes', nargs='+', choices=[scene[0] for scene in SCENES],
                   help='limit the run to selected scenes, e.g. large-shell')
    p.add_argument('--frames', type=int, default=None)
    p.add_argument('--size', type=int, nargs=2, metavar=('W', 'H'), default=(1280, 800))
    opts = p.parse_args()
    if opts.frames is None:
        opts.frames = FRAME_LOCKED_FRAMES if opts.q3_frame_locked else (300 if opts.q3 else 600)
    if not 60 <= opts.frames <= 3000 or not all(320 <= n <= 4096 for n in opts.size):
        p.error('invalid sample count or window dimensions')
    if opts.q3 and (opts.variants != ['opt'] or opts.scenes or opts.shader or not 180 <= opts.frames <= 600):
        p.error('--q3 requires explicit --variants opt and 180–600 frames, without --scenes or --shader')
    if opts.q3_frame_locked and (opts.variants != ['opt'] or opts.scenes or opts.shader or opts.frames != FRAME_LOCKED_FRAMES):
        p.error('--q3-frame-locked requires explicit --variants opt and exactly 720 frames, without --scenes or --shader')
    opts.jar = opts.jar.resolve(strict=True)
    for variant in opts.variants:
        if not variant.startswith(('base', 'opt')):
            p.error('variant names must begin with base or opt')
        run(opts, variant)


if __name__ == '__main__':
    main()
