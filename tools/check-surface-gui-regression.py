#!/usr/bin/env python3
"""Verify native GUI state and explicit no-FPS functional-test artifacts."""
from pathlib import Path
import argparse,json
from PIL import Image

SCENARIOS = (
    'open', 'newEscape', 'new', 'directionMenu', 'historyUndo', 'historyRedo',
    'shape', 'material', 'name', 'hide', 'restore', 'restoreCheck',
    'leaveNav', 'leaveCancel', 'discardDraft', 'filter', 'settings', 'settingsReturn',
    'refresh', 'aimFirst', 'aimSecond', 'editExisting', 'deleteConfirm', 'deleteCancel',
    'closeConfirm', 'close',
)
EDITOR = 'dev.yg.skyboxblock.client.surface.SurfaceScreen'
GRID_SETTINGS = 'dev.yg.skyboxblock.client.surface.SurfaceGridScreen'
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('case',type=Path)
    p.add_argument('--live',action='store_true')
    p.add_argument('--modmenu',action='store_true')
    args=p.parse_args()
    port=(args.case/'control').is_dir();root=args.case/('control' if port else 'r30-results')
    summary=json.loads((args.case/'gui-summary.json' if port else root/'run-summary.json').read_text(encoding='utf-8'))
    phases={x['name']:x for x in summary['phases']} if not port else {('gui-'+s):json.loads((root/('gui-'+s+'.json')).read_text(encoding='utf-8')) for s in SCENARIOS}
    checks=[]
    def check(ok,label):checks.append({'check':label,'ok':bool(ok)})
    check(summary.get('executionComplete' if port else 'complete'),'all GUI scenarios completed')
    state={s:phases['gui-'+s]['surfaceState'] for s in SCENARIOS}
    data={s:state[s]['guiDetails'] for s in SCENARIOS}
    for i,s in enumerate(SCENARIOS):
        phase=phases['gui-'+s];detail=data[s]
        check('metadataError' not in detail,s+': metadata valid')
        check(detail['savedSurfaces']==0,s+': draft was never persisted')
        check(detail.get('documentRevision') == data['open'].get('documentRevision')
              and detail.get('documentRevision') == state[s]['revision'],s+': synchronized document revision unchanged')
        check(all(x['ok'] for x in detail['checks']),s+': native assertions passed')
        file=root/(('gui-'+s+'.png') if port else (f'{i:02d}-gui-'+s+'.png'))
        check(file.exists() and file.stat().st_size>1000,s+': screenshot present')
        check(not any(key in phase for key in ['frameTimeMilliseconds','effectiveFps','rawFrameTimes','measurementFrames']),s+': no FPS/interval data')
        if not port:check(phase.get('performanceMeasured') is False,s+': functional-only capture')
    check(data['new']['draft']['x']=='1.250','position input preserved verbatim')
    check(data['shape']['draft']['radius']=='3.75' and data['shape']['draft']['x']=='1.250','section changes preserve other dimensions')
    check(data['name']['draft']['name']=='界面测试 100%' and data['name']['draft']['group']=='Group 100%','user strings remain untranslated')
    check(data['hide']['hidden'] and phases['gui-hide']['surfaceState']['preview'],'hidden GUI preserves preview')
    check(any('界面已暂隐' in line for line in data['hide']['hud']),'hidden-session return instructions localized')
    check(not data['restoreCheck']['hidden'] and data['restoreCheck']['draft']==data['name']['draft'],'Escape restore preserves original draft')
    check(data['refresh']['feedback'].startswith('已同步') and '正在刷新' not in data['refresh']['feedback'],'same-version refresh visibly completes')
    check(data['aimFirst']['markerLines']>=15 and any('P1' in line for line in data['aimFirst']['hud']),'first corner marker and coordinates exist')
    check(data['aimSecond']['markerLines']>=30 and any('P2' in line for line in data['aimSecond']['hud']) and any('中心' in line for line in data['aimSecond']['hud']),'candidate corner and fitted center coordinates exist')
    check(state['newEscape']['screen']==EDITOR and data['newEscape']['dialog']=='LEAVE',
          'untouched new draft shows Escape confirmation')
    check(data['new']['dialog']=='NONE' and not data['new']['editingExisting'],'new capture restored to unblocked new editor')
    check(data['directionMenu']['directionOpen'] and data['directionMenu']['section']=='POSITION',
          'direction menu capture shows the expanded dropdown')
    for scenario,yaw in [('historyUndo',180),('historyRedo',0)]:
        detail=data[scenario]
        check(not detail['directionOpen'] and float(detail['draft']['yaw'])==yaw
              and float(detail['draft']['pitch'])==0 and detail['draft']['x']=='1.250' and state[scenario]['preview'],
              scenario+': facing and live preview restored without changing position')
    check(state['leaveNav']['screen']==EDITOR and data['leaveNav']['dialog']=='LEAVE',
          'navigation confirmation captured over the editor')
    check(data['leaveCancel']['page']=='EDIT' and data['leaveCancel']['dialog']=='NONE'
          and data['leaveCancel']['section']=='NAME' and data['leaveCancel']['draft']==data['name']['draft'],
          'cancelled navigation keeps the named draft and its section')
    check(data['discardDraft']['dialog']=='LEAVE' and data['filter']['page']=='LIST',
          'discard confirmation leads to the original list target')
    check(state['settings']['screen']==GRID_SETTINGS and state['settingsReturn']['screen']==EDITOR
          and data['settingsReturn']['page']=='HOME','grid settings opens and returns to the overview')
    check(data['settings']['pendingGridMode']!=data['settings']['gridMode']
          and data['settingsReturn']['gridMode']==data['settings']['gridMode']==data['open']['gridMode'],
          'settings screenshot shows a pending mode and Escape leaves the configured mode unchanged')
    existing=data['editExisting']['draft']
    check(data['editExisting']['editingExisting'] and data['editExisting']['page']=='EDIT'
          and data['editExisting']['dialog']=='NONE' and existing['name']=='已有面 100%'
          and existing['x']=='1.875' and existing['group']=='回归分组 100%',
          'existing-surface footer captured with the edited local Spec')
    check(data['deleteConfirm']['dialog']=='DELETE' and data['deleteConfirm']['draft']==existing,
          'deletion confirmation captured with the existing draft intact')
    check(data['deleteCancel']['dialog']=='NONE' and data['deleteCancel']['editingExisting']
          and data['deleteCancel']['draft']==existing and state['deleteCancel']['preview'],
          'cancelled deletion leaves the existing draft and preview intact')
    check(data['closeConfirm']['dialog']=='LEAVE' and data['closeConfirm']['draft']==existing,
          'final Close confirmation captured over the changed draft')
    check(state['close']['screen']=='' and not state['close']['preview'] and data['close']['markerLines']==0,
          'true close clears the screen, preview and point markers')
    for scenario in ['hide','aimFirst','aimSecond']:
        index=SCENARIOS.index(scenario)
        filename=('gui-'+scenario+'.png') if port else (f'{index:02d}-gui-'+scenario+'.png')
        with Image.open(root/filename) as source:
            patch=source.convert('RGB').crop((8,8,min(450,source.width),min(130,source.height)))
            dark=sum(1 for pixel in patch.getdata() if sum(pixel)<400)
        check(dark>1000,scenario+': HUD panel visible in actual pixels')
    # Fixed 1280x800, GUI scale 2, vanilla zh_cn font. These patches were covered by
    # coordinate digits and the group name when the popup was drawn at EditBox depth.
    for sc in ('directionMenu','leaveNav','deleteConfirm'):
        index=SCENARIOS.index(sc)
        file=root/(('gui-'+sc+'.png') if port else (f'{index:02d}-gui-'+sc+'.png'))
        with Image.open(file) as source:
            image=source.convert('RGB')
            check(image.size==(1280,800),sc+': reference screenshot dimensions')
            if sc=='directionMenu':
                boxes=[(430,y+5,513,y+35) for y in (374,418,462)]
                check(len(state[sc]['widgets'])==6,sc+': only six direction choices receive input')
            else:
                boxes=[(326,295,920,311)]
                check(len(state[sc]['widgets'])==2,sc+': only two dialog buttons receive input')
            for rect in boxes:
                colors=image.crop(rect).getcolors(maxcolors=image.width*image.height)
                bleed=sum(count for count,color in colors if min(color)>=200)
                check(bleed==0,sc+': field text above popup '+str(rect)+' = '+str(bleed)+' pixels')
    if args.live:
        from importlib.util import spec_from_file_location,module_from_spec
        spec=spec_from_file_location('skybox_gui_live',Path(__file__).with_name('run-surface-gui-regression.py'))
        runner=module_from_spec(spec);spec.loader.exec_module(runner)
        for i,sc in enumerate(runner.LIVE,len(SCENARIOS)):
            tag='gui-'+sc
            phase=json.loads((root/(tag+'.json')).read_text(encoding='utf-8')) if port else phases[tag]
            live=phase['surfaceState'];detail=live['guiDetails'];data[sc]=detail
            check(all(x['ok'] for x in detail['checks']) and 'metadataError' not in detail,sc+': live assertions passed')
            check(detail['modmenuLoaded']==args.modmenu,sc+': correct optional Mod Menu state')
            path=root/((tag if port else f'{i:02d}-'+tag)+'.png')
            check(path.is_file() and path.stat().st_size>1000,sc+': live screenshot')
            if sc.startswith('grid'):
                check(detail['holdingEditor'],sc+': holding the editor')
                expected=sc in ('gridAim','gridHold')
                check(detail['guideCount']==int(expected),sc+': correct guide count')
                with Image.open(path) as img:
                    pixels=sum(abs(r-51)<=4 and abs(g-227)<=4 and abs(b-255)<=4 for r,g,b in img.convert('RGB').getdata())
                check(pixels>250 if expected else pixels<40,sc+': measured guide pixels = '+str(pixels))
        check(data['menuEntry']['pendingGridMode']=='AIMING','settings page reached from actual registered factory or fallback')
        check([data[sc]['documentRevision'] for sc in runner.LIVE]==[0,1,2,2,2,2,2,3,3],'exact create, update and delete revision sequence')
        check([data[sc]['savedSurfaces'] for sc in runner.LIVE]==[0,1,1,1,1,1,1,0,0],'test scene created then removed')
        check(data['doneLive']['gridMode']=='EDITING','default preference restored in fixture')
    failures=[x['check'] for x in checks if not x['ok']]
    result={'passed':not failures,'checks':len(checks),'failures':failures,'fpsMeasured':False,'scenarios':len(data),'live':args.live,'modmenu':args.modmenu,'requiresVisualInspection':True,'details':checks}
    (args.case/'gui-check.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps({k:v for k,v in result.items() if k!='details'},ensure_ascii=False,indent=2))
    if failures:raise SystemExit(1)
if __name__=='__main__':main()
