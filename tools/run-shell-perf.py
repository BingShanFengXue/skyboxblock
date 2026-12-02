#!/usr/bin/env python3
"""A/B 1.21.1 with Sodium only: 120x68x120 Kloppenheim shell, fixed 1920x1009.

The existing owned R30/R38 probe supplies root-frame intervals and end-of-phase PNGs.
The installed game is an input (libraries, game JAR, assets and two mod JARs), never the gameDir.
"""
from __future__ import annotations

import argparse
import csv
import importlib.util
import json
import math
import shutil
import statistics
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/render-regression'
WIDTH, HEIGHT = 1920, 1009
STYLE = 'skyboxblock:kloppenheim_sky_block'
LOW, HIGH = (-60, 110, -60), (59, 177, 59)
EDIT_LOW, EDIT_HIGH = (-5, 136, 59), (5, 147, 59)


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def cuboid(lo, hi):
    return { (x,y,z) for x in range(lo[0], hi[0]+1) for y in range(lo[1], hi[1]+1)
             for z in range(lo[2], hi[2]+1) }


def fill(lo, hi, material):
    return 'fill ' + ' '.join(str(v) for v in (*lo, *hi)) + ' ' + material


def shell_boxes():
    x0, y0, z0 = LOW
    x1, y1, z1 = HIGH
    return [((x0,y0,z0),(x1,y0,z1)), ((x0,y1,z0),(x1,y1,z1)),
            ((x0,y0+1,z0),(x1,y1-1,z0)), ((x0,y0+1,z1),(x1,y1-1,z1)),
            ((x0,y0+1,z0+1),(x0,y1-1,z1-1)), ((x1,y0+1,z0+1),(x1,y1-1,z1-1))]


def phases(warmup, sample, edit_sample, build_warmup):
    checks = [list(p) for p in (LOW, HIGH, (0,110,0), (0,177,0), (0,141,-60),
                               (0,141,59), (-60,141,0), (59,141,0), (0,141,0))]

    def phase(name, enabled=True, seconds=None, **kwargs):
        return dict(name=name, preservePanel=True, warmupSeconds=warmup,
                    sampleSeconds=sample if seconds is None else seconds,
                    x=.5, y=140, z=-.5, yaw=0, pitch=0, width=WIDTH, height=HEIGHT,
                    material=STYLE, blockProbes=checks,
                    settingCommands=[f'skyboxblock env render_skybox {str(enabled).lower()}']) | kwargs

    dims = [cuboid(lo, hi) for lo, hi in shell_boxes()]
    assert sum(map(len, dims)) == len(set.union(*dims)) == 60216
    # This fresh bedrock-only fixture starts with no sky blocks. Only these six disjoint fills place them.
    build = [fill(lo, hi, STYLE) for lo, hi in shell_boxes()]
    # The server probe is already at this pose in the previous phase, ensuring all shell chunks are loaded.
    return [phase('empty', seconds=edit_sample),
            phase('on-a', commands=build, warmupSeconds=build_warmup),
            phase('off-a', False), phase('off-b', False), phase('on-b'),
            phase('moved', seconds=edit_sample, x=43.5, z=33.5, yaw=-45, pitch=-13),
            phase('cut', seconds=edit_sample, commands=[fill(EDIT_LOW, EDIT_HIGH, 'minecraft:air')]),
            phase('restored', seconds=edit_sample, commands=[fill(EDIT_LOW, EDIT_HIGH, STYLE)])]


def check_disk_world(instance):
    """Read persisted chunk block-entity lists to independently verify every restored shell position."""
    import zlib
    nbt = module('shell_nbt', ROOT/'tools/nbt-inspect.py')
    found = set()
    duplicates = 0
    def read_region(path):
        nonlocal duplicates
        with path.open('rb') as stream:
            for loc, in struct.iter_unpack('>I', stream.read(4096)):
                if not loc:
                    continue
                stream.seek((loc >> 8) * 4096)
                length, kind = struct.unpack('>IB', stream.read(5))
                if kind & 128:
                    raise ValueError('External chunk payload unexpected in simple benchmark')
                packed = stream.read(length-1)
                if kind not in (1,2,3):
                    raise ValueError(f'Unexpected Anvil compression: {kind}')
                raw = zlib.decompress(packed, 31 if kind == 1 else 15) if kind != 3 else packed
                reader = nbt.Reader(raw)
                tag = reader.u1()
                reader.string()
                chunk = nbt.read_payload(reader, tag)
                for entity in chunk.get('block_entities', ()):
                    if entity.get('id', '').startswith('skyboxblock:'):
                        pos = tuple(entity[k] for k in ('x','y','z'))
                        duplicates += int(pos in found)
                        found.add(pos)
    for rz in (-1, 0):
        for rx in (-1, 0):
            read_region(instance/f'saves/fixture/region/r.{rx}.{rz}.mca')
    expected = set.union(*(cuboid(lo, hi) for lo, hi in shell_boxes()))
    return dict(expected=len(expected), actual=len(found), missing=len(expected-found), extra=len(found-expected), duplicates=duplicates)


def distribution(frame_ns):
    values = sorted(frame_ns)
    if not values or values[0] <= 0:
        raise ValueError('Missing/nonpositive root-frame intervals')
    q = lambda p: values[math.ceil(p*len(values))-1]/1e6
    return dict(frames=len(values), meanFps=1e9/statistics.mean(values), p50Ms=q(.50), p95Ms=q(.95), p99Ms=q(.99))


def summarize(instance):
    from PIL import Image, ImageChops
    target = instance/'r30-results'
    report = json.loads((target/'run-summary.json').read_text(encoding='utf-8'))
    data = {'actualMods': report['actualMods'], 'phases': {}, 'productionJarSha256': report['plan']['productionJarSha256'],
            'inputs': report['plan']['inputs'], 'diskBlockEntities': check_disk_world(instance)}
    mods={mod['id'] for mod in data['actualMods']}
    if 'sodium' not in mods or {'iris','distanthorizons','immersive_portals'} & mods:
        raise ValueError(f'Unexpected active mod profile: {mods}')
    ns = {}
    for phase in report['phases']:
        name = phase['name']
        stem = f"{phase['index']:02d}-{name}"
        off = name.startswith('off-') or name == 'empty'
        extents = [phase['width'], phase['height'], phase['actualActiveWidth'], phase['actualActiveHeight']]
        with Image.open(target/(stem+'.png')) as image:
            private_ok = extents[2:] == [WIDTH, HEIGHT] or (off and extents[2:] == [0, 0])
            if image.size != (WIDTH, HEIGHT) or extents[:2] != [WIDTH, HEIGHT] or not private_ok:
                raise ValueError(f'{name} actual framebuffer was not {WIDTH}x{HEIGHT}: {extents}, {image.size}')
        if phase['phaseEndGlErrors'] or phase['diagnosticGlErrors']:
            raise ValueError(f'{name} observed GL error at phase end')
        intervals = [row[0] for row in struct.iter_unpack('>q', (target/phase['rawFrameTimes']).read_bytes())]
        if len(intervals) != phase['measurementFrames']:
            raise ValueError(f'{name} frame count differs from raw file')
        ns[name] = intervals
        with (target/(stem+'-frame-nanoseconds.csv')).open('x', encoding='utf-8', newline='') as stream:
            writer = csv.writer(stream)
            writer.writerow(('frame', 'root_frame_interval_ns'))
            writer.writerows(enumerate(intervals, 1))
        probes = [entry['block'] for entry in phase['serverGeometry']['blockProbes']]
        expected = ['minecraft:air']*9 if name=='empty' else [STYLE]*8+['minecraft:air']
        if name=='cut':
            expected[5] = 'minecraft:air'
        if probes != expected:
            raise ValueError(f'{name} sentinel blocks differ from expected: {probes}')
        data['phases'][name] = dict(distribution(intervals), pos=phase['actualPlayer'],
              collectedBlocks=[phase['minimumCollectedBlocks'], phase['maximumCollectedBlocks']],
              meanVertices=phase['meanCollectedVertices'], image=stem+'.png', settings=phase['serverGeometry']['settingCommandResults'])
        off = name.startswith('off-') or name == 'empty'
        if (phase['maximumCollectedBlocks'] == 0) != off:
            raise ValueError(f'{name} anticipated active/empty coverage but observed {data["phases"][name]}')

    def difference(a, b):
        with Image.open(target/data['phases'][a]['image']) as left, Image.open(target/data['phases'][b]['image']) as right:
            diff = ImageChops.difference(left.convert('RGB'), right.convert('RGB'))
            changed = sum(rgb != (0,0,0) for rgb in diff.getdata())
            return dict(pixels=changed, bbox=diff.getbbox())

    data['images'] = {a+'/'+b: difference(a,b) for a,b in [
        ('on-a','on-b'), ('on-b','cut'), ('on-b','restored'), ('off-a','off-b'), ('moved','on-b'), ('off-b','on-b')]}
    data['pooled'] = {key: distribution(ns[key+'-a']+ns[key+'-b']) for key in ('on','off')}
    data['geometryAndPictureChecks'] = data['diskBlockEntities']==dict(expected=60216,actual=60216,missing=0,extra=0,duplicates=0) \
        and all(data['images'][k]['pixels']>0 for k in ('on-b/cut','moved/on-b','off-b/on-b'))
    (instance/'shell-report.json').write_text(json.dumps(data, indent=2)+'\n', encoding='utf-8')
    print(json.dumps({'label': instance.name, 'pooled':data['pooled'], 'checks': data['geometryAndPictureChecks']}, indent=2),flush=True)
    return 0 if data['geometryAndPictureChecks'] else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--label', required=True)
    parser.add_argument('--jar', type=Path)
    parser.add_argument('--probe', type=Path, default=OUT/'r38-q2-proof/mods/skybox-validation-probe-r38.jar')
    parser.add_argument('--warmup', type=float, default=12)
    parser.add_argument('--sample', type=float, default=16)
    parser.add_argument('--build-warmup', type=float, default=25)
    parser.add_argument('--edit-sample', type=float, default=5)
    parser.add_argument('--summarize-only', action='store_true')
    args = parser.parse_args()
    import re
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]+',args.label):
        parser.error('unique lowercase label required')
    instance = OUT/args.label
    if args.summarize_only:
        return summarize(instance)
    if args.jar is None or min(args.warmup,args.sample,args.build_warmup,args.edit_sample)<=0:
        parser.error('explicit production JAR and positive durations required')
    # The probe handles exactly this owned gameDir, and captures screenshots outside each timing window.
    runner = module('shell_runner', ROOT/'tools/run-r30-probe.py')
    plan = phases(args.warmup,args.sample,args.edit_sample,args.build_warmup)
    runner.phases = lambda *ignored: plan
    result = runner.main(['--profile','sodium','--mode','performance','--terrain','flat',
                          '--render-distance','12','--max-fps','260','--heap','6G','--gc','zgc',
                          '--label',args.label,'--jar',str(args.jar.resolve()),'--probe',str(args.probe.resolve())])
    return summarize(instance) if result == 0 else result


if __name__ == '__main__':
    raise SystemExit(main())
