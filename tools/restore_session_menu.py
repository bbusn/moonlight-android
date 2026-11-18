from pathlib import Path
import subprocess, tempfile

root = Path(__file__).resolve().parents[1]
original = root.parents[1] / 'moonlight-android'
files = ['app/src/main/java/com/limelight/nvstream/NvConnection.java',
         'app/src/main/java/com/limelight/nvstream/http/NvHTTP.java',
         'app/src/main/java/com/limelight/utils/ServerHelper.java',
         'app/src/main/java/com/limelight/ui/FloatingMenu.java',
         'app/src/main/java/com/limelight/Game.java']
for name in files:
    current = root / name
    old = original / name
    if name.endswith('FloatingMenu.java'):
        # This untracked view has no git base; merge its pinned footer explicitly below.
        continue
    base = subprocess.check_output(['git', '-C', str(original), 'show', 'HEAD:' + name]).decode('utf-8')
    with tempfile.TemporaryDirectory(dir=root / 'build') as directory:
        paths = [Path(directory) / x for x in ('current', 'base', 'restored')]
        for path, value in zip(paths, [current.read_text('utf-8'), base, old.read_text('utf-8')]):
            path.write_text(value, encoding='utf-8')
        result = subprocess.run(['git', 'merge-file', '-p', *map(str, paths)], capture_output=True)
        merged = result.stdout.decode('utf-8')
        if result.returncode:
            (root / 'build' / (current.name + '.merge')).write_text(merged, encoding='utf-8')
            print(name, 'REVIEW CONFLICT')
        else:
            current.write_text(merged, encoding='utf-8')
            print(name, 'restored')
for name in ['app/src/main/java/com/limelight/nvstream/HostSessionLifecycle.java',
             'app/src/main/res/values/floating_menu_ids.xml']:
    (root/name).write_bytes((original/name).read_bytes())
for source in (original/'app/src/main/res').glob('values*/floating_menu_strings.xml'):
    target = root/'app/src/main/res'/source.parent.name/source.name
    target.write_bytes(source.read_bytes())

# Compare shared customizations outside session/microphone work to catch omitted visual changes.
for source in (original/'app/src/main').rglob('*'):
    if source.is_file() and source.suffix in ('.java', '.xml'):
        relative = source.relative_to(original)
        target = root/relative
        if target.exists() and source.read_bytes().replace(b'\r\n',b'\n') != target.read_bytes().replace(b'\r\n',b'\n'):
            print('different:', relative)
