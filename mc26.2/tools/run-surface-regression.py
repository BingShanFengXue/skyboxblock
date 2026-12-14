#!/usr/bin/env python3
"""Serial, owned Q1 runtime checks. No installed game files are modified."""
from pathlib import Path
import argparse, contextlib, importlib.util, io, json, os, time
from types import SimpleNamespace

HERE=Path(__file__).resolve().parents[1]
def load(name,path):
    spec=importlib.util.spec_from_file_location(name,path)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module

def main():
    parser=argparse.ArgumentParser(__doc__);parser.add_argument('--name',required=True);parser.add_argument('--jar',type=Path,required=True)
    parser.add_argument('--plain',action='store_true');opts=parser.parse_args()
    os.environ.setdefault('SKYBOX_JAVA25_EXE',r'D:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe')
    runtime=load('surface262_runtime',HERE/'tools/runtime-regression.py')
    scenes=load('surface_shared_scenes',HERE.parent/'tools/run-surface-regression.py').phases('smoke',2,2,0,1)
    args=SimpleNamespace(name=opts.name,mod=str(opts.jar.resolve(strict=True)),dh=False,plain=opts.plain,jvm=[],size=(1280,800))
    runtime.prepare(args);case,game,control=runtime.paths(opts.name)
    option_file=game/'options.txt';lines=option_file.read_text(encoding='utf-8').splitlines()
    settings={'lang':'en_us','guiScale':'2','bobView':'false','maxFps':'120','renderClouds':'"false"'}
    lines=[line for line in lines if line.split(':',1)[0] not in settings]
    option_file.write_text('\n'.join(lines+[key+':'+value for key,value in settings.items()])+'\n',encoding='utf-8')
    proc=None;results=[];errors=[]
    def call(stem,**payload):
        payload={'id':stem,**payload}
        with contextlib.redirect_stdout(io.StringIO()):
            result=runtime.call(SimpleNamespace(name=opts.name,file=None,timeout=150,json=json.dumps(payload)))
        results.append(result)
        for command in result.get('commands',[]):
            if command['command'].startswith('skyboxsurface ') and not command.get('success',False):
                raise AssertionError('Surface command failed: '+json.dumps(command,ensure_ascii=False))
        print(stem+': response OK',flush=True);return result
    def stop():
        nonlocal proc
        if proc is None:return
        if proc.poll() is None:
            try:call('stop-'+str(len(results)),stop=True)
            except (RuntimeError,TimeoutError):pass
            try:proc.wait(timeout=45)
            except Exception:
                proc.terminate();proc.wait(timeout=10);raise RuntimeError('Owned fixture required forced shutdown')
        proc=None
    try:
        proc=runtime.launch(args)
        call('boot-ready',commands=['gamemode spectator @p','tp @p 0.5 140 -8.5 0 0','time set 6000','weather clear'],frames=360,hud=False,clouds=False,surfaceTest=True,surfaceGrantPermission=True)
        for i,scene in enumerate(scenes):
            if i==len(scenes)-1:
                stop();proc=runtime.launch(args)
                rejoin=call('q1-rejoin',surfaceTest=True,frames=240,hud=False,clouds=False,capture='q1-rejoin.png')
                document=rejoin['surfaceState']['document']
                if len(document.get('surfaces',[]))!=1:raise AssertionError('Rejoin lost persisted surface')
            commands=[c for c in scene.get('commands',[]) if not c.startswith('gamerule ')]
            commands+=scene.get('settingCommands',[])
            payload=dict(commands=commands,frames=180,hud=False,clouds=False,surfaceTest=True,capture=scene['name']+'.png')
            for key in ['surfaceUi','surfaceRequest']:
                if key in scene:payload[key]=scene[key]
            call(scene['name'],**payload)
    except Exception as failure:
        errors.append(repr(failure));print(repr(failure),flush=True)
    finally:
        try:stop()
        except Exception as failure:errors.append(repr(failure))
        summary={'executionComplete':not errors,'errors':errors,'responses':len(results),'case':str(case),'acceptanceRequiresImageReview':True}
        runtime.write_json(case/'surface-summary.json',summary);print(json.dumps(summary,ensure_ascii=False,indent=2))
    if errors:raise SystemExit(1)

if __name__=='__main__':main()
