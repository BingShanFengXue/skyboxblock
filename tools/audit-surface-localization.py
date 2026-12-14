#!/usr/bin/env python3
"""Check English fallback coverage at GUI call sites, not just JSON key counts."""
from pathlib import Path
import argparse,json,re
ROOT=Path(__file__).resolve().parents[1]

def catalog(path):
    text=path.read_text(encoding='utf-8').split('CATALOG="""',1)[1].split('""";',1)[0]
    rows=[line.strip().split('|',2) for line in text.splitlines() if line.strip()]
    keys=[x[0] for x in rows];words=[x[1] for x in rows]
    if len(keys)!=len(set(keys)) or len(words)!=len(set(words)):raise ValueError('Duplicate catalog entry')
    return rows

def main():
    p=argparse.ArgumentParser();p.add_argument('--report',type=Path);p.add_argument('--check',action='store_true');args=p.parse_args()
    ignored={'(%.3f, %.3f, %.3f)':'numeric coordinate format, no natural-language text','Surface revision conflict:':'protocol discriminator, translated by diagnosticComponent','Positive refresh request required':'developer invariant exception, not a GUI label','One positive request at a time':'developer invariant exception, not a GUI label'}
    rows=catalog(ROOT/'src/main/java/dev/yg/skyboxblock/client/surface/SurfaceText.java');known={x[1] for x in rows};missing={}
    for name in ['SurfaceScreen','SurfaceEditorClient','SurfaceFeedback','SurfaceHud']:
        path=ROOT/'src/main/java/dev/yg/skyboxblock/client/surface'/(name+'.java');text=path.read_text(encoding='utf-8')
        for match in re.finditer(r'"(?:[^"\\]|\\.)*"',text):
            try:value=json.loads(match.group())
            except json.JSONDecodeError:continue
            if not re.search('[A-Za-z]',value) or not (' ' in value or re.fullmatch('[A-Z][a-z]+',value)):continue
            if value in known or value in ignored:continue
            missing.setdefault(value,[]).append(name+':'+str(text[:match.start()].count('\n')+1))
    errors=[]
    for version in [ROOT,ROOT/'mc26.2']:
        for locale,index in [('en_us',1),('zh_cn',2)]:
            path=version/'src/main/resources/assets/skyboxblock/lang'/(locale+'.json');lang=json.loads(path.read_text(encoding='utf-8'))
            for row in rows:
                key='gui.skyboxblock.surface.'+row[0]
                if lang.get(key)!=row[index]:errors.append(str(version.relative_to(ROOT))+'/'+locale+': '+key)
    result={'catalogEntries':len(rows),'missingFallbacks':missing,'ignoredNonUiLiterals':ignored,'resourceErrors':errors}
    if args.report:args.report.write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(result,ensure_ascii=False,indent=2))
    if args.check and (missing or errors):raise SystemExit(1)
if __name__=='__main__':main()
