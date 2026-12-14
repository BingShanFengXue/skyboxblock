#!/usr/bin/env python3
"""Owned Q1 runtime scenes; execution evidence is not automatic acceptance."""
from pathlib import Path
import importlib.util
import json
import sys

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('surface_r30',ROOT/'tools/run-r30-probe.py')
runner=importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)

def phases(mode,warmup,sample,cycles,hold):
    def scene(name, *, setting=(), commands=(), **extra):
        return dict(name=name,panelWidth=0,panelHeight=0,material='air',surfaceTest=True,
                    x=.5,y=140,z=-8.5,yaw=0,pitch=0,warmupSeconds=warmup,sampleSeconds=sample,
                    settingCommands=list(setting),commands=list(commands),**extra)
    def update(**values):
        return 'skyboxsurface set q1 json '+json.dumps({k:str(v).lower() if isinstance(v,bool) else str(v) for k,v in values.items()},separators=(',',':'))
    white='skyboxblock:white_sky_block'
    pano='skyboxblock:kloppenheim_sky_block'
    common=dict(backStyle='same',sides='both',enabled=True)
    result = [
        scene('q1-empty',commands=['time set 6000','gamerule doDaylightCycle false','weather clear']),
        scene('q1-plane-white',setting=['skyboxsurface create plane q1 at 0.5 141.62 3.5 size 10 8',update(frontStyle=white,**common)]),
        scene('q1-front-hidden',setting=[update(sides='front')]),
        scene('q1-back-black',setting=[update(sides='back',backStyle='skyboxblock:black_sky_block')]),
        scene('q1-cylinder',setting=[update(shape='cylinder',radius=8,height=8,arc=120,frontStyle=white,**common)]),
        scene('q1-panorama-plane',setting=[update(shape='plane',width=80,height=80,frontStyle=pano,**common)]),
        scene('q1-panorama-sphere',setting=[update(shape='sphere',x=.5,y=141.62,z=-8.5,radius=12,arc=360,latitudeMin=-90,latitudeMax=90,segments=24,rings=12,frontStyle=pano,**common)]),
        scene('q1-c2s-black',surfaceWaitRevision=1,surfaceRequest=dict(action='update',target='q1',values={'frontStyle':'skyboxblock:black_sky_block'})),
        scene('q1-c2s-undo',surfaceWaitRevision=1,surfaceRequest=dict(action='undo',target='',values={})),
        scene('q1-ui-edit',surfaceWaitRevision=1,surfaceUi='edit'),
        scene('q1-ui-list',surfaceWaitRevision=1,surfaceUi='list'),
        scene('q1-ui-templates',setting=['skyboxsurface template save q1 globe'],surfaceWaitRevision=1,surfaceUi='templates'),
        scene('q1-removed',setting=['skyboxsurface delete q1']),
    ]
    import os
    limit=int(os.environ.get('SURFACE_TEST_PHASE_LIMIT',str(len(result))))
    if not 1<=limit<=len(result): raise ValueError('Invalid surface phase limit')
    return result[:limit]

runner.phases=phases
if __name__=='__main__':
    runner.main(sys.argv[1:])
