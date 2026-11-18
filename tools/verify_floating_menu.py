"""Run the real Android menu harness; restore the emulator display and immersive hint afterward."""
from pathlib import Path
import argparse
import json
import os
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'com.limelight.microphone.debug'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', default='emulator-5554')
    parser.add_argument('--locales', nargs='+', default=['fr', 'de', 'he', 'ta'])
    parser.add_argument('--adb', default=str(Path(os.environ.get('LOCALAPPDATA', '')) /
                                           'Android/Sdk/platform-tools/adb.exe'))
    args = parser.parse_args()
    command = [args.adb, '-s', args.serial]

    def adb(*parts):
        return subprocess.check_output([*command, *parts], timeout=45).decode('utf-8', errors='replace')

    def previous(kind):
        match = re.search(r'Override (?:size|density): ([\dx]+)', adb('shell', 'wm', kind))
        return match.group(1) if match else 'reset'

    def state():
        return adb('shell', 'run-as', PACKAGE, 'sh', '-c',
                   "'cat shared_prefs/FloatingMenu.xml 2>/dev/null || true'")

    output = ROOT / 'build/verification'
    output.mkdir(parents=True, exist_ok=True)
    size, density = previous('size'), previous('density')
    hint = adb('shell', 'settings', 'get', 'secure', 'immersive_mode_confirmations').strip()
    before = state()
    results = []
    try:
        adb('shell', 'settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed')
        for profile, dimensions, dpi in [('phone', '720x1280', '320'), ('tablet', '1600x1000', '200')]:
            adb('shell', 'wm', 'size', dimensions)
            adb('shell', 'wm', 'density', dpi)
            for locale in args.locales:
                name = profile + '-' + locale
                text = adb('shell', 'am', 'instrument', '-w', '-e', 'suite', 'floating',
                           '-e', 'size', name, '-e', 'locale', locale,
                           PACKAGE + '.test/com.limelight.binding.video.DecoderInstrumentation')
                (output / ('floating-' + name + '.txt')).write_text(text, encoding='utf-8')
                assert 'PASS:' in text and 'crashed' not in text and 'AssertionError' not in text, text
                for screenshot in ['floating-menu-', 'floating-touch-modes-']:
                    filename = screenshot + name + '.png'
                    adb('pull', '/sdcard/Android/data/' + PACKAGE + '/files/verification/' + filename,
                        str(output / filename))
                results.append({'profile': profile, 'locale': locale, 'passed': True})
                print('PASS ' + name, flush=True)
        assert state() == before, 'Menu preferences were not restored after instrumentation'
    finally:
        adb('shell', 'wm', 'size', size)
        adb('shell', 'wm', 'density', density)
        if hint == 'null':
            adb('shell', 'settings', 'delete', 'secure', 'immersive_mode_confirmations')
        else:
            adb('shell', 'settings', 'put', 'secure', 'immersive_mode_confirmations', hint or "''")
        (output / 'floating-menu-results.json').write_text(json.dumps(results, indent=2), encoding='utf-8')


if __name__ == '__main__':
    main()
