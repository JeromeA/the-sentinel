#!/usr/bin/env python3
"""Boot a disposable CI simulator, launch the real Metal app and collect diagnostics."""
import json
from pathlib import Path
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/smoke'
BUNDLE = 'org.ax1.sentinel'
APP = ROOT / 'build/xcode/Build/Products/Debug-iphonesimulator/TheSentinel.app'


def simctl(*args, timeout=90):
    return subprocess.check_output(['xcrun', 'simctl', *args], text=True, timeout=timeout).strip()


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    devices = json.loads(simctl('list', 'devices', 'available', '--json'))['devices']
    phones = [d for runtime, group in devices.items() if 'iOS' in runtime
              for d in group if d.get('isAvailable') and d['name'].startswith('iPhone')]
    if not phones:
        raise SystemExit('No available iPhone simulator runtime on this build machine.')
    device = next((d for d in phones if d['state'] == 'Booted'), phones[0])
    udid = device['udid']
    if device['state'] != 'Booted':
        simctl('boot', udid)
    simctl('bootstatus', udid, '-b', timeout=180)
    simctl('install', udid, str(APP))
    print(simctl('launch', '--terminate-running-process', udid, BUNDLE))
    time.sleep(4)
    try:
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
        result = subprocess.run(['xcrun', 'simctl', 'spawn', udid, 'log', 'show', '--last', '2m',
                                 '--style', 'compact', '--predicate', 'process == "TheSentinel"'],
                                capture_output=True, text=True, timeout=30)
        (OUT / 'simulator.log').write_text(result.stdout + result.stderr)


if __name__ == '__main__':
    main()
