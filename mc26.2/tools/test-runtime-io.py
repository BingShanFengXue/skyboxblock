#!/usr/bin/env python3
"""CPU-only regression for the isolated fixture's result.json handoff."""
import argparse
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import queue
import tempfile
import threading
import time
from unittest.mock import patch


spec = importlib.util.spec_from_file_location('skybox_runtime_io', Path(__file__).with_name('runtime-regression.py'))
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
TEXT = '\u4e2d\u6587\u2728' * 2048


def publish(path, payload):
    temp = path.with_suffix('.tmp')
    temp.write_text(json.dumps(payload, ensure_ascii=False), encoding='utf-8')
    os.replace(temp, path)  # No retry: a reader blocking rename must fail the test.


def handle_count():
    from ctypes import byref
    from ctypes.wintypes import BOOL, DWORD, HANDLE
    kernel = runtime._kernel32
    kernel.GetCurrentProcess.argtypes = []
    kernel.GetCurrentProcess.restype = HANDLE
    kernel.GetProcessHandleCount.argtypes = [HANDLE, runtime.ctypes.POINTER(DWORD)]
    kernel.GetProcessHandleCount.restype = BOOL
    count = DWORD()
    if not kernel.GetProcessHandleCount(kernel.GetCurrentProcess(), byref(count)):
        raise runtime.ctypes.WinError()
    return count.value


def verify_reader(path):
    try:
        runtime.read_result_text(path)
    except FileNotFoundError:
        pass
    else:
        raise AssertionError('missing file did not raise FileNotFoundError')
    payload = {'id': 'unicode', 'text': TEXT, 'ok': True}
    publish(path, payload)
    assert json.loads(runtime.read_result_text(path)) == payload
    if os.name == 'nt':
        before = handle_count()
        for owner, method in ((runtime.msvcrt, 'open_osfhandle'), (os, 'fdopen')):
            with patch.object(owner, method, side_effect=OSError('injected stream setup failure')):
                try:
                    runtime.read_result_text(path)
                except OSError as error:
                    assert str(error) == 'injected stream setup failure'
                else:
                    raise AssertionError('injected stream setup error was lost')
            assert handle_count() == before, f'leaked handle when {method} failed'
        for _ in range(100):
            assert json.loads(runtime.read_result_text(path)) == payload
        assert handle_count() == before, 'leaked handle after successful reads'
    publish(path, {'id': 'replaced'})
    assert json.loads(runtime.read_result_text(path)) == {'id': 'replaced'}


def verify_call(root, rounds):
    runtime.ROOT = root
    name = 'test-io'
    _, _, control = runtime.paths(name)
    control.mkdir(parents=True)
    result_path = control / 'result.json'
    jobs = queue.Queue()
    errors = queue.Queue()
    wrong_id_seen = threading.Event()
    out = io.StringIO()
    write_json = runtime.write_json
    read_text = runtime.read_result_text
    reads = 0

    def notify(path, payload):
        write_json(path, payload)
        if path.name == 'request.json':
            jobs.put(payload['id'])

    def track_read(path):
        nonlocal reads
        text = read_text(path)
        reads += 1
        if json.loads(text)['id'] == 'stale-boot':
            wrong_id_seen.set()
        return text

    def writer():
        try:
            for index in range(rounds):
                request = jobs.get(timeout=5)
                if request is None:
                    return
                if index == 0:
                    publish(result_path, {'id': 'stale-boot', 'ok': True, 'text': TEXT})
                    if not wrong_id_seen.wait(3):
                        raise AssertionError('reader never observed mismatched boot reply')
                time.sleep(.001)
                publish(result_path, {'id': request, 'ok': True, 'text': TEXT})
        except BaseException as error:
            errors.put(error)

    thread = threading.Thread(target=writer)
    thread.start()
    try:
        with patch.object(runtime, 'write_json', notify), patch.object(runtime, 'read_result_text', track_read), \
             patch.object(runtime, 'RESULT_POLL_SECONDS', .001), contextlib.redirect_stdout(out):
            for index in range(rounds):
                request = f'request-{index}'
                try:
                    result = runtime.call(argparse.Namespace(name=name, file=None, json=json.dumps({'id': request}), timeout=3))
                except TimeoutError:
                    if not errors.empty():
                        raise errors.get_nowait()
                    raise
                assert result == {'id': request, 'ok': True, 'text': TEXT}
                out.seek(0)
                out.truncate()
    finally:
        jobs.put(None)
        thread.join()
    if not errors.empty():
        raise errors.get_nowait()
    if os.name == 'nt':
        assert reads == rounds + 1, f'polled stale result contents: {reads} reads for {rounds} requests plus boot reply'
    return reads


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--rounds', type=int, default=1000)
    parser.add_argument('--temp-root', type=Path, help='existing directory on the volume under test')
    args = parser.parse_args()
    if args.rounds < 1:
        parser.error('--rounds must be positive')
    with tempfile.TemporaryDirectory(prefix='skybox-io-', dir=args.temp_root) as temp:
        path = Path(temp)
        verify_reader(path / 'result.json')
        reads = verify_call(path, args.rounds)
    print(f'PASS {args.rounds} request/reply rounds, {reads} result opens: '
          'UTF-8, missing file, stale ID, atomic replace, reader cleanup')


if __name__ == '__main__':
    main()
