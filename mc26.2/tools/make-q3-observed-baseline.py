#!/usr/bin/env python3
"""Build an audited, test-only Q3 observed baseline for Minecraft 26.2."""

import argparse
import copy
import hashlib
import json
import os
import re
import shutil
import stat
import zipfile
from pathlib import Path


FABRIC = 'fabric.mod.json'
MANIFEST = 'META-INF/MANIFEST.MF'
RENDERER = 'dev/yg/skyboxblock/client/SkyWindowRenderer'
WRITER = 'dev/yg/skyboxblock/client/SkySectionVertexWriter'
FROZEN_VERSION = '1.0.8-test.18-credits'
OUTPUT_VERSION = '1.0.8-test.18-q3-observe'
CUSTOM_KEY = 'skyboxblock:q3-observed-baseline'
CLASS_PREFIX = re.compile(r'(?:[A-Za-z_][A-Za-z0-9_]*/)+[A-Za-z_][A-Za-z0-9_]*')
VERSION_HEADERS = {'implementation-version', 'specification-version', 'bundle-version', 'mod-version'}
CHUNK = 1024 * 1024


def fail(message):
    raise ValueError(message)


def in_family(name, prefix):
    return name == prefix + '.class' or (
        name.startswith(prefix + '$') and name.endswith('.class')
        and '/' not in name[len(prefix):] and len(name) > len(prefix) + len('$.class')
    )


def observer_set(entries, prefixes):
    return {name for name in entries if any(in_family(name, prefix) for prefix in prefixes)}


def validate_prefixes(prefixes, opt):
    if not prefixes or len(prefixes) != len(set(prefixes)):
        fail('supply one or more distinct --observer-prefix values')
    for prefix in prefixes:
        if not CLASS_PREFIX.fullmatch(prefix) or prefix in (RENDERER, WRITER):
            fail(f'invalid observer prefix {prefix!r}: use an exact slash-separated top-level class name')
        if prefix + '.class' not in opt:
            fail(f'observer top-level class missing from --observed-opt: {prefix}.class')


def index_entries(jar, label):
    entries = {}
    spellings = {}
    for info in jar.infolist():
        name = info.filename
        node = name[:-1] if name.endswith('/') else name
        parts = node.split('/')
        if (name != info.orig_filename or not name or '\\' in name or ':' in name
                or any(ord(ch) < 32 or ord(ch) == 127 for ch in name)
                or any(not part or part.endswith(('.', ' ')) for part in parts)):
            fail(f'{label}: invalid ZIP path {info.orig_filename!r}')
        if name in entries:
            fail(f'{label}: duplicate ZIP entry {name!r}')
        if info.flag_bits & 1 or (info.create_system == 3 and
                stat.S_IFMT(info.external_attr >> 16) not in (0, stat.S_IFREG, stat.S_IFDIR)):
            fail(f'{label}: encrypted or special ZIP entry {name!r}')
        if info.is_dir() and info.file_size:
            fail(f'{label}: nonempty directory entry {name!r}')
        if re.fullmatch(r'META-INF/(?:SIG-[^/]+|[^/]+\.(?:SF|RSA|DSA|EC))', name, re.IGNORECASE):
            fail(f'{label}: signed JAR not supported ({name})')
        for i in range(1, len(parts) + 1):
            partial = '/'.join(parts[:i])
            prior = spellings.setdefault(partial.casefold(), partial)
            if prior != partial:
                fail(f'{label}: case-colliding ZIP paths {prior!r}, {partial!r}')
        entries[name] = info
    for name in entries:
        parts = name.rstrip('/').split('/')
        if (name.endswith('/') and name[:-1] in entries) or any(
                '/'.join(parts[:i]) in entries for i in range(1, len(parts))):
            fail(f'{label}: ZIP file/directory collision at {name!r}')
    return entries


def no_duplicates(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            fail(f'duplicate JSON key: {key!r}')
        result[key] = value
    return result


def read_fabric(jar, entries, label):
    if FABRIC not in entries or entries[FABRIC].file_size > 1024 * 1024:
        fail(f'{label}: missing or oversized {FABRIC}')
    value = json.loads(jar.read(entries[FABRIC]).decode('utf-8'), object_pairs_hook=no_duplicates,
                       parse_constant=lambda token: fail(f'{label}: invalid JSON constant {token}'))
    if (not isinstance(value, dict) or value.get('id') != 'skyboxblock'
            or not isinstance(value.get('depends'), dict) or value['depends'].get('minecraft') != '26.2'
            or not isinstance(value.get('version'), str) or not value['version'].strip()):
        fail(f'{label}: expected skyboxblock Fabric metadata targeting exactly Minecraft 26.2')
    return value


def read_manifest(jar, entries):
    if MANIFEST not in entries or entries[MANIFEST].file_size > 1024 * 1024:
        fail(f'missing or oversized {MANIFEST}')
    raw = jar.read(entries[MANIFEST]).replace(b'\r\n', b'\n').replace(b'\r', b'\n')
    sections = []
    lines = []
    for line in raw.split(b'\n') + [b'']:
        if not line:
            if lines:
                headers = {}
                for header in lines:
                    key, sep, val = header.partition(b': ')
                    if not sep or not re.fullmatch(rb'[A-Za-z0-9_-]+', key):
                        fail(f'malformed manifest header: {header!r}')
                    name = key.decode('ascii').lower()
                    if name in headers:
                        fail(f'duplicate manifest header: {name}')
                    headers[name] = val.decode('utf-8')
                sections.append(headers)
                lines = []
        elif line.startswith(b' '):
            if not lines:
                fail('manifest continuation without a header')
            lines[-1] += line[1:]
        else:
            lines.append(line)
    if not sections or not sections[0].get('manifest-version') or 'name' in sections[0]:
        fail('missing or malformed manifest main section')
    named = {}
    for section in sections[1:]:
        name = section.get('name')
        if not name or name in named:
            fail(f'missing or duplicate manifest section name: {name!r}')
        named[name] = section
    return sections[0], named


def audit_metadata(frozen, opt, old_entries, opt_entries, old_fabric, opt_fabric):
    if old_fabric['version'] != FROZEN_VERSION:
        fail(f'--frozen must be {FROZEN_VERSION}, got {old_fabric["version"]!r}')
    old_body = {k: v for k, v in old_fabric.items() if k != 'version'}
    opt_body = {k: v for k, v in opt_fabric.items() if k != 'version'}
    if json.dumps(old_body, sort_keys=True) != json.dumps(opt_body, sort_keys=True):
        fail('observed candidate changed fabric.mod.json outside its version field')
    old_header, old_sections = read_manifest(frozen, old_entries)
    opt_header, opt_sections = read_manifest(opt, opt_entries)
    if old_sections != opt_sections:
        fail('observed candidate changed named manifest sections')
    for key in old_header.keys() | opt_header.keys():
        old_value, opt_value = old_header.get(key), opt_header.get(key)
        if old_value != opt_value and (key not in VERSION_HEADERS
                or old_value not in (None, old_fabric['version'])
                or opt_value not in (None, opt_fabric['version'])):
            fail(f'observed candidate changed non-mod-version manifest header: {key}')


def digest(stream):
    h = hashlib.sha256()
    for block in iter(lambda: stream.read(CHUNK), b''):
        h.update(block)
    return h.hexdigest()


def jar_digest(stream):
    stream.seek(0)
    return digest(stream)


def entry_digests(jar, entries):
    result = {}
    for name, info in entries.items():
        with jar.open(info) as stream:
            result[name] = digest(stream)
    return result


def changes(before, after):
    result = []
    for name in sorted(before.keys() | after.keys()):
        old, new = before.get(name), after.get(name)
        if old != new:
            action = 'added' if old is None else 'removed' if new is None else 'changed'
            result.append({'entry': name, 'action': action, 'before_sha256': old, 'after_sha256': new})
    return result


def audit_candidate(old_hashes, opt_hashes, observers):
    delta = changes(old_hashes, opt_hashes)
    violations = []
    allowed = {RENDERER + '.class': 'changed', WRITER + '.class': 'added',
               FABRIC: 'changed', MANIFEST: 'changed'}
    for change in delta:
        name, action = change['entry'], change['action']
        if name not in observers and allowed.get(name) != action:
            violations.append(f'{action}: {name}')
    if violations:
        fail('unexpected observed-candidate entries:\n  ' + '\n  '.join(violations))
    return delta


def copy_entry(source, info, output):
    with source.open(info) as incoming, output.open(copy.copy(info), 'w') as outgoing:
        shutil.copyfileobj(incoming, outgoing, CHUNK)


def verify_payloads(output, frozen, opt, old_entries, opt_entries, old_observers, opt_observers, metadata):
    out_entries = index_entries(output, 'output')
    expected = (old_entries.keys() - old_observers) | opt_observers
    if out_entries.keys() != expected or output.comment != frozen.comment:
        fail('output entry set or archive comment differs from the expected baseline')
    if any(in_family(name, WRITER) for name in out_entries):
        fail('output contains the optimized vertex writer family')
    if RENDERER + '.class' not in out_entries:
        fail('output is missing the frozen renderer')
    if output.read(out_entries[FABRIC]) != metadata:
        fail('output Fabric metadata differs from the planned metadata')
    for name in sorted(expected - {FABRIC}):
        source, entries = (opt, opt_entries) if name in opt_observers else (frozen, old_entries)
        with output.open(out_entries[name]) as actual, source.open(entries[name]) as original:
            while True:
                block = actual.read(CHUNK)
                if block != original.read(CHUNK):
                    fail(f'output payload differs from its required source: {name}')
                if not block:
                    break
    return len(out_entries)


def run(args):
    frozen_path, opt_path, output_path = args.frozen, args.observed_opt, args.output
    if any(path.suffix.lower() != '.jar' for path in (frozen_path, opt_path, output_path)):
        fail('all three JAR paths must end in .jar')
    audit_path = output_path.with_suffix('.audit.json')
    if frozen_path.samefile(opt_path) or len({p.resolve() for p in (frozen_path, opt_path, output_path, audit_path)}) != 4:
        fail('frozen, observed candidate, output and audit must be separate files')
    if os.path.lexists(output_path) or os.path.lexists(audit_path):
        fail('output JAR and its adjacent audit must both be new files')

    created = []
    success = False
    try:
        with (frozen_path.open('rb') as frozen_file, opt_path.open('rb') as opt_file,
              zipfile.ZipFile(frozen_file) as frozen, zipfile.ZipFile(opt_file) as opt):
            old_entries, opt_entries = index_entries(frozen, 'frozen'), index_entries(opt, 'observed-opt')
            old_fabric = read_fabric(frozen, old_entries, 'frozen')
            opt_fabric = read_fabric(opt, opt_entries, 'observed-opt')
            audit_metadata(frozen, opt, old_entries, opt_entries, old_fabric, opt_fabric)
            validate_prefixes(args.observer_prefix, opt_entries)
            if (RENDERER + '.class' not in old_entries or RENDERER + '.class' not in opt_entries
                    or any(in_family(name, WRITER) for name in old_entries)):
                fail('expected a renderer in both inputs and no optimized vertex writer in frozen')
            frozen_sha, opt_sha = jar_digest(frozen_file), jar_digest(opt_file)
            old_hashes, opt_hashes = entry_digests(frozen, old_entries), entry_digests(opt, opt_entries)
            old_observers = observer_set(old_entries, args.observer_prefix)
            opt_observers = observer_set(opt_entries, args.observer_prefix)
            delta = audit_candidate(old_hashes, opt_hashes, old_observers | opt_observers)

            purpose = {'test_only': True, 'purpose': 'Q3 measurement baseline; not for publication',
                       'frozen_sha256': frozen_sha, 'observed_opt_sha256': opt_sha}
            fabric = copy.deepcopy(old_fabric)
            fabric['version'] = OUTPUT_VERSION
            custom = fabric.setdefault('custom', {})
            if not isinstance(custom, dict) or CUSTOM_KEY in custom:
                fail('frozen Fabric custom metadata is not an object or already contains the Q3 key')
            custom[CUSTOM_KEY] = purpose
            metadata = (json.dumps(fabric, ensure_ascii=False, indent=2) + '\n').encode('utf-8')

            with output_path.open('xb') as out_file:
                created.append(output_path)
                with zipfile.ZipFile(out_file, 'w') as out:
                    out.comment = frozen.comment
                    for name, info in old_entries.items():
                        if name == FABRIC:
                            out.writestr(copy.copy(info), metadata)
                        elif name not in old_observers:
                            copy_entry(frozen, info, out)
                    for name, info in opt_entries.items():
                        if name in opt_observers:
                            copy_entry(opt, info, out)
            with output_path.open('rb') as out_file, zipfile.ZipFile(out_file) as out:
                verified = verify_payloads(out, frozen, opt, old_entries, opt_entries, old_observers, opt_observers, metadata)
                out_sha = jar_digest(out_file)
            if jar_digest(frozen_file) != frozen_sha or jar_digest(opt_file) != opt_sha:
                fail('an input JAR changed during processing')

        expected_hashes = {name: value for name, value in old_hashes.items() if name not in old_observers}
        expected_hashes.update({name: opt_hashes[name] for name in opt_observers})
        expected_hashes[FABRIC] = hashlib.sha256(metadata).hexdigest()
        audit = {**purpose, 'minecraft': '26.2', 'version': OUTPUT_VERSION,
                 'frozen': str(frozen_path.resolve()), 'observed_opt': str(opt_path.resolve()),
                 'output': str(output_path.resolve()), 'output_sha256': out_sha,
                 'observer_prefixes': sorted(args.observer_prefix), 'observer_entries_from_opt': sorted(opt_observers),
                 'observed_opt_vs_frozen': delta, 'output_vs_frozen': changes(old_hashes, expected_hashes),
                 'verified_entry_count': verified, 'renderer_frozen_sha256': old_hashes[RENDERER + '.class'],
                 'renderer_byte_equal_to_frozen': True, 'optimized_vertex_writer_absent': True}
        with audit_path.open('x', encoding='utf-8', newline='\n') as audit_file:
            created.append(audit_path)
            json.dump(audit, audit_file, ensure_ascii=False, indent=2)
            audit_file.write('\n')
        success = True
    finally:
        if not success:
            for path in reversed(created):
                path.unlink(missing_ok=True)
    print(f'TEST ONLY: {output_path}  SHA-256 {out_sha}\nAudit: {audit_path}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--frozen', type=Path, required=True, help='original Minecraft 26.2 test18 JAR')
    parser.add_argument('--observed-opt', type=Path, required=True, help='normal Gradle-built 26.2 observed candidate JAR')
    parser.add_argument('--output', type=Path, required=True, help='unique new test-only JAR path')
    parser.add_argument('--observer-prefix', action='append', required=True, help='exact internal class name; repeat per observer family')
    args = parser.parse_args()
    try:
        run(args)
    except (ValueError, OSError, zipfile.BadZipFile, RuntimeError, NotImplementedError) as error:
        parser.exit(1, f'{parser.prog}: {error}\n')


if __name__ == '__main__':
    main()
