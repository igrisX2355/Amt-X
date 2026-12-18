#!/usr/bin/env python3
"""Embed a Compose app image in a self-contained, no-install Windows executable.

Build-only dependencies: Python, Windows makecab, and Visual Studio C++/SDK.
Runtime dependencies: only Windows system APIs; the JVM and app are embedded.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent


def file_metrics(path):
    """Hash exactly the bytes read, with memory independent of payload size."""
    digest = hashlib.sha256()
    size = 0
    with path.open('rb') as stream:
        while chunk := stream.read(1024 * 1024):
            size += len(chunk)
            digest.update(chunk)
    return size, digest.hexdigest()


def wide(value):
    data = value.encode('utf-16-le')
    return 'L"' + ''.join('\\x%04x' % int.from_bytes(data[i:i + 2], 'little') for i in range(0, len(data), 2)) + '"'


def native_environment():
    env = os.environ.copy()
    if shutil.which('cl.exe') and shutil.which('rc.exe'):
        return env
    finder = Path(env.get('ProgramFiles(x86)', r'C:\Program Files (x86)')) / 'Microsoft Visual Studio/Installer/vswhere.exe'
    found = subprocess.run([str(finder), '-latest', '-products', '*', '-requires', 'Microsoft.VisualStudio.Component.VC.Tools.x86.x64', '-property', 'installationPath'], check=True, capture_output=True, text=True).stdout.strip()
    if not found:
        raise RuntimeError('Visual Studio C++ x64 tools are required')
    vcvars = Path(found) / 'VC/Auxiliary/Build/vcvars64.bat'
    # Capture only for process environment; never print environment or credentials.
    # cmd.exe parses its command tail itself; list2cmdline's CRT-style quote
    # escaping is incorrect for a /c tail containing a quoted batch path.
    comspec = os.environ.get('COMSPEC', r'C:\Windows\System32\cmd.exe')
    result = subprocess.run(f'"{comspec}" /d /s /c ""{vcvars}" >nul && set"', check=True, capture_output=True, text=True)
    for line in result.stdout.splitlines():
        key, sep, value = line.partition('=')
        if sep and key:
            for existing in list(env):
                if existing.casefold() == key.casefold():
                    del env[existing]
            env[key] = value
    return env


def package(app_image, output, work_dir, icon):
    if os.name != 'nt':
        raise RuntimeError('Build the portable EXE on Windows x64')
    if not (app_image / 'Amt-X.exe').is_file() or not (app_image / 'runtime').is_dir():
        raise RuntimeError('Expected complete Compose Amt-X app image with bundled runtime')
    work_dir.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix='portable-', dir=work_dir)).resolve()
    inputs = work / 'input'
    inputs.mkdir()
    entries = []
    excluded = []
    seen = set()
    for source in sorted(app_image.rglob('*')):
        if source.is_symlink():
            raise RuntimeError('App image must not contain symbolic links')
        if not source.is_file():
            continue
        rel = source.relative_to(app_image).as_posix()
        if source.suffix.lower() in {'.pdb', '.map', '.ilk', '.exp', '.lib'}:
            excluded.append(rel)
            continue
        if len(rel) > 150 or any(part in {'.', '..'} or ':' in part for part in Path(rel).parts):
            raise RuntimeError('Unsupported app image path: ' + rel)
        if rel.casefold() in seen:
            raise RuntimeError('Case-insensitive duplicate app image path: ' + rel)
        seen.add(rel.casefold())
        number = f'{len(entries):06d}'
        staged = inputs / number
        shutil.copyfile(source, staged)
        size, digest = file_metrics(staged)
        entries.append({'cab': number, 'path': rel.replace('/', '\\'), 'bytes': size,
                        'sha256': digest})
    if not entries:
        raise RuntimeError('No app image files found')
    identity = hashlib.sha256(json.dumps(entries, sort_keys=True).encode()).hexdigest()
    manifest = ['#pragma once', '#include <cstdint>', 'struct FileEntry { const wchar_t* cabName; const wchar_t* path; uint64_t bytes; const char* sha256; };',
                'constexpr wchar_t payload_id[] = ' + wide(identity) + ';', 'constexpr wchar_t cache_id[] = ' + wide(identity[:24]) + ';', 'constexpr FileEntry files[] = {']
    for item in entries:
        manifest.append('{' + wide(item['cab']) + ',' + wide(item['path']) + ',' + str(item['bytes']) + 'ULL,"' + item['sha256'] + '"},')
    manifest.append('};')
    (work / 'manifest.h').write_text('\n'.join(manifest), encoding='ascii')
    ddf = ['.OPTION EXPLICIT', '.Set Cabinet=ON', '.Set Compress=ON', '.Set CompressionType=LZX', '.Set CompressionMemory=21',
           '.Set MaxDiskSize=0', '.Set MaxCabinetSize=0', '.Set FolderSizeThreshold=0', '.Set CabinetNameTemplate=payload.cab',
           '.Set DiskDirectory1=.', '.Set InfFileName=payload.inf', '.Set RptFileName=payload.rpt']
    ddf += [f'"input\\{item["cab"]}" "{item["cab"]}"' for item in entries]
    (work / 'payload.ddf').write_text('\n'.join(ddf) + '\n', encoding='ascii')
    subprocess.run(['makecab.exe', '/v0', '/f', 'payload.ddf'], cwd=work, check=True)
    cabinet = work / 'payload.cab'
    if not cabinet.is_file() or list(work.glob('payload[0-9]*.cab')):
        raise RuntimeError('Expected exactly one complete payload cabinet')
    # Resource input names are ASCII and relative even if the build root is Unicode.
    shutil.copyfile(icon, work / 'app.ico')
    (work / 'payload.rc').write_text('101 RCDATA "payload.cab"\n1 ICON "app.ico"\n1 24 "launcher.manifest"\n', encoding='ascii')
    shutil.copyfile(HERE / 'launcher.manifest', work / 'launcher.manifest')
    shutil.copyfile(HERE / 'launcher.cpp', work / 'launcher.cpp')
    env = native_environment()
    search_path = next((v for k, v in env.items() if k.casefold() == 'path'), '')
    rc = shutil.which('rc.exe', path=search_path)
    cl = shutil.which('cl.exe', path=search_path)
    if not rc or not cl:
        raise RuntimeError('MSVC x64 compiler and Windows SDK resource compiler unavailable after vcvars64')
    subprocess.run([rc, '/nologo', '/fo', 'payload.res', 'payload.rc'], cwd=work, env=env, check=True)
    subprocess.run([cl, '/nologo', '/std:c++17', '/utf-8', '/EHsc', '/O2', '/DNDEBUG', '/DUNICODE', '/D_UNICODE',
                    '/MT', '/GL', 'launcher.cpp', 'payload.res', '/Fe:Amt-X.exe', '/link', '/SUBSYSTEM:WINDOWS',
                    '/MACHINE:X64', '/MANIFEST:NO', '/LTCG', '/OPT:REF', '/OPT:ICF', '/INCREMENTAL:NO', '/DYNAMICBASE', '/NXCOMPAT',
                    'advapi32.lib', 'setupapi.lib', 'shell32.lib', 'uuid.lib', 'ole32.lib', 'bcrypt.lib', 'user32.lib'], cwd=work, env=env, check=True)
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = output.with_suffix('.pending.exe')
    shutil.copyfile(work / 'Amt-X.exe', temp)
    os.replace(temp, output)
    exe_bytes, exe_digest = file_metrics(output)
    report = {'payload_id': identity, 'cache_relative': 'Amt-X-portable/' + identity[:24], 'files': entries,
              'excluded_debug_files': excluded, 'uncompressed_bytes': sum(e['bytes'] for e in entries),
              'cabinet_bytes': cabinet.stat().st_size, 'exe_bytes': exe_bytes,
              'sha256': exe_digest,
              'runtime': 'Windows APIs only; bundled app/JVM automatically extracted to LOCALAPPDATA cache'}
    output.with_suffix('.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(f'Portable EXE: {output} ({report["exe_bytes"]:,} bytes); cache {identity}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--app-image', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--work-dir', type=Path, required=True)
    parser.add_argument('--icon', type=Path, default=HERE.parents[1] / 'artwork/amtx-icon.ico')
    args = parser.parse_args()
    package(args.app_image.resolve(), args.output.resolve(), args.work_dir.resolve(), args.icon.resolve())


if __name__ == '__main__':
    main()
