"""Build a debug-key-signed APK using the installed Android SDK and JDK."""
from pathlib import Path
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
SDK = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'AppData/Local/Android/Sdk'))))
WIN = os.name == 'nt'
ANDROID = SDK / 'platforms/android-37.0/android.jar'
TOOLS = SDK / 'build-tools/37.0.0'
API = ROOT / 'app/libs/xposed-api-82.jar'
TMP = Path(tempfile.gettempdir()) / 'vivo-quick-share'

def ensure_api():
    spec = API.with_name('xposed-api-82.origin.json')
    source = json.loads(spec.read_text(encoding='utf-8'))
    if API.is_file():
        data = API.read_bytes()
    else:
        with urllib.request.urlopen(source['url'], timeout=60) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != source['sha256']:
        raise RuntimeError('Xposed API hash mismatch')
    if not API.exists():
        API.write_bytes(data)

def java(name):
    exe = name + ('.exe' if WIN else '')
    home = os.environ.get('JAVA_HOME')
    value = str(Path(home) / 'bin' / exe) if home else shutil.which(exe)
    if not value:
        raise RuntimeError('Set JAVA_HOME to an installed JDK 17 or newer')
    return value

def tool(name):
    suffix = '.bat' if WIN and name in ('d8', 'apksigner') else '.exe' if WIN else ''
    return TOOLS / (name + suffix)

def run(*args):
    subprocess.run([str(x) for x in args], check=True, cwd=ROOT)

def main():
    ensure_api()
    keystore = Path.home() / '.android/debug.keystore'
    if not keystore.is_file():
        raise RuntimeError('Local Android debug keystore is missing; no independent key will be generated')
    TMP.mkdir(parents=True, exist_ok=True)
    dist = ROOT / 'dist'; dist.mkdir(exist_ok=True)
    manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
    version = manifest.get('{http://schemas.android.com/apk/res/android}versionName')
    output = dist / ('vivo-quick-share-' + version + '.apk')
    with tempfile.TemporaryDirectory(prefix='build-', dir=TMP) as directory:
        build = Path(directory); generated = build / 'generated'; classes = build / 'classes'; dex = build / 'dex'
        for path in (generated, classes, dex): path.mkdir()
        resources = build / 'resources.zip'; unsigned = build / 'unsigned.apk'
        source = ROOT / 'app/src/main'
        run(tool('aapt2'), 'compile', '--dir', source / 'res', '-o', resources)
        run(tool('aapt2'), 'link', '-I', ANDROID, '--manifest', source / 'AndroidManifest.xml',
            '-A', source / 'assets', '--java', generated, '-o', unsigned, resources)
        sources = sorted((source / 'java').rglob('*.java')) + list(generated.rglob('*.java'))
        run(java('javac'), '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-cp', str(ANDROID) + os.pathsep + str(API),
            '-d', classes, *sources)
        jar = build / 'classes.jar'
        with zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED) as z:
            for path in sorted(classes.rglob('*.class')): z.write(path, path.relative_to(classes).as_posix())
        run(tool('d8'), '--lib', ANDROID, '--lib', API, '--min-api', '31', '--output', dex, jar)
        with zipfile.ZipFile(unsigned, 'a') as z:
            z.write(dex / 'classes.dex', 'classes.dex')

        aligned = build / 'aligned.apk'
        run(tool('zipalign'), '-f', '4', unsigned, aligned)
        run(tool('apksigner'), 'sign', '--ks', keystore, '--ks-key-alias', 'androiddebugkey',
            '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--v4-signing-enabled', 'false', '--out', output, aligned)
        run(tool('apksigner'), 'verify', '--verbose', output)
    with zipfile.ZipFile(output) as z:
        assert z.testzip() is None
        assert not any(n.startswith('de/robv/android/xposed/') for n in z.namelist())
    summary = {'package': 'com.axuan.vivoquickshare', 'version': version, 'file': output.name,
               'bytes': output.stat().st_size, 'sha256': hashlib.sha256(output.read_bytes()).hexdigest(),
               'signing': 'local Android debug keystore', 'xposedApiBundled': False}
    (dist / 'build-info.json').write_text(json.dumps(summary, indent=2) + '\n', encoding='utf-8')
    print(output)

if __name__ == '__main__': main()
