#!/usr/bin/env python3
"""Owned GUI regression. Requires explicit GPU clearance before execution."""
from pathlib import Path
from types import SimpleNamespace
import argparse,contextlib,hashlib,importlib.util,io,json,os,shutil
ROOT=Path(__file__).resolve().parents[1]
SCENARIOS = (
    'open', 'newEscape', 'new', 'directionMenu', 'historyUndo', 'historyRedo',
    'shape', 'material', 'name', 'hide', 'restore', 'restoreCheck',
    'leaveNav', 'leaveCancel', 'discardDraft', 'filter', 'settings', 'settingsReturn',
    'refresh', 'aimFirst', 'aimSecond', 'editExisting', 'deleteConfirm', 'deleteCancel',
    'closeConfirm', 'close',
)
LIVE=('menuEntry','createLive','saveLive','gridAim','gridMiss','gridHold','gridOff','deleteLive','doneLive')
def install_menu(game, menu):
    if not menu:return
    shutil.copy2(menu,game/'mods'/menu.name)
    (game/'config'/'modmenu.json').write_text(json.dumps({'update_checker':False,'update_checker_enabled':False}),encoding='utf-8')

def load(name,path):
    spec=importlib.util.spec_from_file_location(name,path);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m
def stages(mode,warmup,sample,cycles,hold):
    rows=[]
    for i,scenario in enumerate(SCENARIOS):
        yaw,pitch=(-14.036243,-13.633022) if scenario=='aimSecond' else (0,0)
        rows.append(dict(name='gui-'+scenario,panelWidth=0,panelHeight=0,material='air',surfaceTest=True,guiScenario=scenario,x=.5,y=140,z=-8.5,yaw=yaw,pitch=pitch,warmupSeconds=warmup,sampleSeconds=sample,commands=['time set 6000','weather clear'] if i==0 else []))
        if scenario in ('gridMiss','gridHold','gridOff'):rows[-1]['yaw']=28
        if scenario=='gridAim':rows[-1]['commands'].append('item replace entity @p weapon.mainhand with skyboxblock:surface_editor')
    return rows
def main():
    global SCENARIOS
    p=argparse.ArgumentParser(__doc__)
    p.add_argument('--live',action='store_true',help='Also submit and delete a test surface in the fresh fixture world')
    p.add_argument('--modmenu',type=Path,help='Install an explicit optional Mod Menu JAR in the fixture only')
    p.add_argument('--line',choices=['main','26'],required=True);p.add_argument('--name',required=True);p.add_argument('--jar',type=Path,required=True);p.add_argument('--probe',type=Path,required=True);args=p.parse_args()
    if args.live: SCENARIOS+=LIVE
    menu=args.modmenu.resolve(strict=True) if args.modmenu else None
    jar=args.jar.resolve(strict=True);probe=args.probe.resolve(strict=True)
    if args.line=='main':
        m=load('surface_gui_r30',ROOT/'tools/run-r30-probe.py');m.phases=stages
        m.prepare_fixture=lambda game,config:install_menu(game,menu)
        create=m.base.make_world
        def world(path,**kwargs):
            create(path,**kwargs);options=Path(path).parents[1]/'options.txt';text=options.read_text(encoding='utf-8');options.write_text(text.replace('lang:en_us\n','lang:zh_cn\n'),encoding='utf-8')
        m.base.make_world=world
        m.main(['--profile','sodium','--mode','smoke','--label',args.name,'--jar',str(jar),'--probe',str(probe),'--terrain','flat','--warmup','1.5','--sample','1','--cycles','0','--hold-seconds','1','--render-distance','8','--max-fps','120','--heap','4G','--timeout','240'])
        summary=ROOT/'build/render-regression'/args.name/'r30-results/run-summary.json'
        if not summary.exists() or not json.loads(summary.read_text(encoding='utf-8')).get('complete'):raise SystemExit(1)
        return
    os.environ.setdefault('SKYBOX_JAVA25_EXE',r'D:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe')
    m=load('surface_gui_262',ROOT/'mc26.2/tools/runtime-regression.py');ns=SimpleNamespace(name=args.name,mod=str(jar),plain=False,dh=False,jvm=[],size=(1280,800));m.prepare(ns)
    case,game,control=m.paths(args.name);shutil.copy2(probe,game/'mods'/probe.name)
    install_menu(game,menu)
    options=game/'options.txt';lines=options.read_text(encoding='utf-8').splitlines();settings={'lang':'zh_cn','guiScale':'2','bobView':'false','maxFps':'120'}
    options.write_text('\n'.join([x for x in lines if x.partition(':')[0] not in settings]+[k+':'+v for k,v in settings.items()])+'\n',encoding='utf-8')
    inputs={str(x.name):hashlib.sha256(x.read_bytes()).hexdigest() for x in [jar,probe,menu] if x};m.write_json(case/'gui-inputs.json',inputs)
    proc=None;errors=[];results=[]
    def call(stem,**payload):
        with contextlib.redirect_stdout(io.StringIO()):result=m.call(SimpleNamespace(name=args.name,file=None,timeout=150,json=json.dumps({'id':stem,**payload})))
        results.append(result);print(stem+': OK',flush=True);return result
    try:
        proc=m.launch(ns);call('boot',surfaceTest=args.live,surfaceGrantPermission=args.live,commands=['gamemode spectator @p','tp @p .5 140 -8.5 0 0','time set 6000','weather clear'],hud=True,clouds=False,frames=240)
        for stage in stages('smoke',1.5,1,0,1):
            cmd='tp @p .5 140 -8.5 '+str(stage['yaw'])+' '+str(stage['pitch'])
            call(stage['name'],commands=[cmd]+stage['commands'],surfaceTest=True,guiScenario=stage['guiScenario'],capture=stage['name']+'.png',frames=180,hud=True,clouds=False)
    except Exception as e:errors.append(repr(e));print(repr(e),flush=True)
    finally:
        if proc is not None and proc.poll() is None:
            try:call('stop',stop=True)
            except Exception as e:errors.append(repr(e))
            try:proc.wait(timeout=45)
            except Exception:proc.terminate();proc.wait(timeout=10);errors.append('Owned fixture required forced shutdown')
        result={'executionComplete':not errors,'errors':errors,'responses':len(results),'requiresImageReview':True};m.write_json(case/'gui-summary.json',result);print(json.dumps(result,ensure_ascii=False))
    if errors:raise SystemExit(1)
if __name__=='__main__':main()
