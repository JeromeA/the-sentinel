#!/usr/bin/env python3
"""Boot a disposable CI simulator, launch the real Metal app and collect diagnostics."""
import json
from pathlib import Path
import plistlib
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/smoke'
BUNDLE = 'org.ax1.sentinel'
APP = ROOT / 'build/xcode/Build/Products/Debug-iphonesimulator/TheSentinel.app'


def simctl(*args, timeout=90):
    return subprocess.check_output(['xcrun', 'simctl', *args], text=True, timeout=timeout).strip()


def validate_bundle(app):
    # A top-level Resources folder makes CoreFoundation misidentify a flat iOS
    # bundle. Apple filesystems are usually case-insensitive, so also reject resources.
    if any(p.name.casefold() == 'resources' for p in app.iterdir()):
        raise ValueError('Reserved Resources directory in iOS bundle; use GameAssets instead.')
    info = plistlib.loads((app / 'Info.plist').read_bytes())
    if info.get('CFBundleIdentifier') != BUNDLE:
        raise ValueError('Built bundle identifier does not match ' + BUNDLE)
    if not info.get('CFBundleExecutable') or not (app / info['CFBundleExecutable']).is_file():
        raise ValueError('Built bundle executable is missing.')
    for name in ('meshes.json', 'mountains.json', 'world.js', 'game.js', 'Bridge.js', 'intro.wav'):
        if not (app / 'GameAssets' / name).is_file():
            raise ValueError('Missing bundled game asset: ' + name)
    return info


def collect_logs(udid, destination):
    """Diagnostics must not turn a successful launch into a failure, or mask its real error."""
    command = ['xcrun', 'simctl', 'spawn', udid, 'log', 'show', '--last', '2m',
               '--style', 'compact', '--predicate', 'process == "TheSentinel"']
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=30)
        destination.write_text(result.stdout + result.stderr)
    except (subprocess.TimeoutExpired, OSError) as error:
        partial = getattr(error, 'stdout', None) or ''
        if isinstance(partial, bytes):
            partial = partial.decode(errors='replace')
        message = 'Optional simulator log capture unavailable: ' + str(error)
        destination.write_text(partial + '\n' + message + '\n')
        print(message, flush=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    info = validate_bundle(APP)
    (OUT / 'bundle-info.json').write_text(json.dumps(info, indent=2) + '\n')
    devices = json.loads(simctl('list', 'devices', 'available', '--json'))['devices']
    phones = [d for runtime, group in devices.items() if 'iOS' in runtime
              for d in group if d.get('isAvailable') and d['name'].startswith('iPhone')]
    if not phones:
        raise SystemExit('No available iPhone simulator runtime on this build machine.')
    device = next((d for d in phones if d['state'] == 'Booted'), phones[0])
    udid = device['udid']
    try:
        if device['state'] != 'Booted':
            simctl('boot', udid)
        simctl('bootstatus', udid, '-b', timeout=180)
        simctl('install', udid, str(APP))
        print(simctl('launch', '--terminate-running-process', udid, BUNDLE))
        time.sleep(4)
        jobs = simctl('spawn', udid, 'launchctl', 'list')
        live = [line for line in jobs.splitlines() if BUNDLE in line and line.split()[0].isdigit()]
        if not live:
            raise RuntimeError('The app exited during launch; inspect simulator.log.')
        simctl('io', udid, 'screenshot', str(OUT / 'title.png'))
        (OUT / 'result.json').write_text(json.dumps({
            'result': 'launched', 'simulator': device['name'], 'bundle': BUNDLE,
            'scope': 'Native app launch only; motion aiming and gameplay still need device testing.'
        }, indent=2) + '\n')
        print('Native simulator app stayed running; title screenshot saved.')
    finally:
        collect_logs(udid, OUT / 'simulator.log')


if __name__ == '__main__':
    main()
