"""Generate the two surface-tool sprites/models and add bounded language entries."""
from pathlib import Path
import json
import sys
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
LANG = {
    'zh_cn': {
        'key.skyboxblock.surface_editor': '打开天空面编辑器',
        'item.skyboxblock.surface_editor': '天空面编辑器',
        'item.skyboxblock.surface_template': '天空面模板卡',
    },
    'en_us': {
        'key.skyboxblock.surface_editor': 'Open Sky Surface Editor',
        'item.skyboxblock.surface_editor': 'Sky Surface Editor',
        'item.skyboxblock.surface_template': 'Sky Surface Template Card',
    },
}

# The client keeps semantic fallback keys alongside the UI for reproducible localization.
_catalog_source = ROOT / 'src/main/java/dev/yg/skyboxblock/client/surface/SurfaceText.java'
_catalog = _catalog_source.read_text(encoding='utf-8').split('CATALOG="""', 1)[1].split('""";', 1)[0]
for _line in _catalog.splitlines():
    if not _line.strip():
        continue
    _suffix, _english, _chinese = _line.strip().split('|', 2)
    _key = 'gui.skyboxblock.surface.' + _suffix
    for _locale, _value in [('en_us', _english), ('zh_cn', _chinese)]:
        if _key in LANG[_locale]:
            raise ValueError('Duplicate surface catalog key: ' + _key)
        LANG[_locale][_key] = _value

def write_new_or_equal(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and path.read_bytes() != data:
        raise ValueError('Existing generated asset differs: ' + str(path))
    path.write_bytes(data)

def sprite(kind):
    im = Image.new('RGBA', (16, 16) if kind == 'surface_editor' else (32, 32))
    d = ImageDraw.Draw(im)
    if kind == 'surface_editor':
        # Native-size pixel selector: solid edges, restrained palette, no soft glow.
        d.line([(3, 13), (10, 6)], fill='#172c43', width=3)
        d.line([(3, 12), (9, 6)], fill='#b6c8db', width=1)
        d.rectangle((8, 1, 14, 7), fill='#172c43')
        d.rectangle((9, 2, 13, 6), fill='#42d4eb')
        d.rectangle((10, 3, 12, 5), fill='#163949')
    else:
        d.rounded_rectangle((4, 4, 27, 27), radius=2, fill='#29384c', outline='#c9e2ef', width=2)
        d.rectangle((8, 8, 23, 20), fill='#3db7d6')
        d.line([(9, 18), (13, 12), (17, 16), (22, 10)], fill='#e4faff', width=2)
        d.rectangle((9, 23, 16, 24), fill='#f1c76c')
        d.rectangle((20, 23, 23, 24), fill='#92a7bc')
    return im

def main():
    for version in [ROOT, ROOT / 'mc26.2']:
        assets = version / 'src/main/resources/assets/skyboxblock'
        for locale, additions in LANG.items():
            path = assets / 'lang' / (locale + '.json')
            with path.open('r', encoding='utf-8', newline='') as f:
                text = f.read()
            old = json.loads(text)
            missing = {k: v for k, v in additions.items() if k not in old}
            for key in additions.keys() & old.keys():
                if additions[key] != old[key]:
                    raise ValueError('Conflicting translation: ' + key)
            if missing:
                nl = '\r\n' if '\r\n' in text else '\n'
                insertion = ''.join('  ' + json.dumps(k) + ': ' + json.dumps(v, ensure_ascii=False) + ',' + nl for k, v in missing.items())
                pos = text.index(nl) + len(nl)
                text = text[:pos] + insertion + text[pos:]
                assert all(json.loads(text)[k] == v for k, v in additions.items())
                with path.open('w', encoding='utf-8', newline='') as f:
                    f.write(text)
        for kind in ['surface_editor', 'surface_template']:
            model = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'skyboxblock:item/' + kind}}
            path = assets / 'models/item' / (kind + '.json')
            write_new_or_equal(path, (json.dumps(model, indent=2) + '\n').encode())
            if version.name == 'mc26.2':
                definition = {'model': {'type': 'minecraft:model', 'model': 'skyboxblock:item/' + kind}}
                write_new_or_equal(assets / 'items' / (kind + '.json'), (json.dumps(definition, indent=2) + '\n').encode())
            path = assets / 'textures/item' / (kind + '.png')
            path.parent.mkdir(parents=True, exist_ok=True)
            if path.exists():
                with Image.open(path) as old:
                    if old.convert('RGBA').tobytes() != sprite(kind).tobytes():
                        if kind != 'surface_editor' or '--replace-editor' not in sys.argv:
                            raise ValueError('Conflicting sprite: ' + str(path))
            sprite(kind).save(path)
        print(str(version.relative_to(ROOT)) + ': translations, two models and sprites validated')

if __name__ == '__main__':
    main()
