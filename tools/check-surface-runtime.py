#!/usr/bin/env python3
"""Check actual R39 Q1 state and images; never infer acceptance from process exit."""
from pathlib import Path
import argparse,json
import numpy as np
from PIL import Image

def main():
    p=argparse.ArgumentParser(__doc__);p.add_argument('case',type=Path);args=p.parse_args()
    port=(args.case/'control/q1-empty.json').is_file()
    root=args.case/('control' if port else 'r30-results')
    summary=json.loads((args.case/'surface-summary.json' if port else root/'run-summary.json').read_text(encoding='utf-8'))
    phases={} if port else {x['name']:x for x in summary['phases']}
    expected=['q1-empty','q1-plane-white','q1-front-hidden','q1-back-black','q1-cylinder','q1-panorama-plane','q1-panorama-sphere','q1-c2s-black','q1-c2s-undo','q1-ui-edit','q1-ui-list','q1-ui-templates','q1-removed']
    failures=[];checks=[];metrics={}
    def check(ok,text):
        checks.append({'check':text,'ok':bool(ok)})
        if not ok:failures.append(text)
    if port:
        phases={name:json.loads((root/(name+'.json')).read_text(encoding='utf-8')) for name in expected}
    check(summary.get('executionComplete' if port else 'complete') and len(phases)==len(expected),'all thirteen runtime scenes completed')
    for name in expected:
        x=phases[name]
        if port:
            check(x['ok'] and not x['shadersActive'],name+': native shader-off response valid')
        else:
            check(x['minimumCollectedBlocks']==0 and x['maximumCollectedBlocks']==0,name+': no legacy sky block geometry')
            check(not x.get('phaseEndGlErrors') and not x.get('diagnosticGlErrors'),name+': sampled GL error lists empty')
        doc=x['surfaceState']['document'];count=len(doc['surfaces'])
        check(count==(0 if name in ('q1-empty','q1-removed') else 1),name+': authoritative replica object count')
        if name.startswith('q1-ui-'):
            state=x['surfaceState'];check(state['screen'].endswith('SurfaceScreen') and len(state['widgets'])>=5,name+': real editor widgets present')
            width,height=Image.open(root/(name+'.png')).size if port else (x['width'],x['height'])
            check(all(w['x']>=0 and w['y']>=0 and w['x']+w['width']<=width/2 and w['y']+w['height']<=height/2 for w in state['widgets']),name+': widget bounds fit GUI scale 2')
    for name,vertices in [('q1-empty',0),('q1-plane-white',12),('q1-front-hidden',6),('q1-back-black',6),('q1-cylinder',288),('q1-panorama-plane',12),('q1-panorama-sphere',3168),('q1-removed',0)]:
        if not port:check(abs(phases[name]['meanCollectedVertices']-vertices)<.001,name+': expected submitted vertex count')
    check(phases['q1-c2s-black']['surfaceState']['document']['surfaces'][0]['frontStyle']=='skyboxblock:black_sky_block','C2S material edit reached authoritative client replica')
    check(phases['q1-c2s-undo']['surfaceState']['document']['surfaces'][0]['frontStyle']=='skyboxblock:kloppenheim_sky_block','C2S undo restored material')
    def image(name):
        i=expected.index(name)
        filename=name+'.png' if port else f'{i:02d}-'+name+'.png'
        return np.asarray(Image.open(root/filename).convert('RGB'))
    white=image('q1-plane-white');hidden=image('q1-front-hidden');black=image('q1-back-black')
    white_mask=np.all(white>=254,axis=2);black_mask=np.all(black<=1,axis=2)
    metrics['whitePixels']=int(white_mask.sum());metrics['blackPixels']=int(black_mask.sum())
    check(white_mask.mean()>.03,'white plane actually covers a finite visible window')
    check(black_mask.mean()>.03,'reverse-side black material actually visible')
    check(float(np.all(hidden[white_mask]>=254,axis=1).mean())<.01,'front-only plane disappears when viewed from its back')
    a=image('q1-panorama-plane');b=image('q1-panorama-sphere');undo=image('q1-c2s-undo')
    delta=np.abs(a.astype(np.int16)-b.astype(np.int16));metrics['planeSphereChangedPixels']=int(np.any(delta>0,axis=2).sum());metrics['planeSphereMaxChannelDelta']=int(delta.max())
    check(np.mean(np.any(delta>1,axis=2))<.001,'same panorama rays on full-screen plane and enclosing sphere')
    check(np.all(image('q1-c2s-black')<=1,axis=2).mean()>.999,'C2S black edit changed actual pixels, not just metadata')
    check(np.mean(np.any(np.abs(undo.astype(np.int16)-b.astype(np.int16))>1,axis=2))<.001,'C2S undo restored actual panorama pixels')
    if port:
        rejoin=json.loads((root/'q1-rejoin.json').read_text(encoding='utf-8'))
        check(len(rejoin['surfaceState']['document']['surfaces'])==1 and 'globe' in rejoin['surfaceState']['document']['templates'],'surface and template survive actual JVM restart')
    result={'acceptedFor':('tested 26.2 shader-off/native Q1 scenes only' if port else 'tested 1.21.1 Sodium/native Q1 scenes only'),'passed':not failures,'checks':len(checks),'failures':failures,'metrics':metrics,'details':checks}
    output=args.case/'surface-check.json';output.write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps({k:v for k,v in result.items() if k!='details'},ensure_ascii=False,indent=2))
    if failures:raise SystemExit(1)

if __name__=='__main__':main()
