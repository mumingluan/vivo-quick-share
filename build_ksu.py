"""Build a local, pinned copy of the iQOO 15 systemless extension."""
from pathlib import Path
import argparse
import hashlib
import os
import subprocess
import tempfile
import urllib.request
import zipfile

from build_apk import ROOT, SDK, TMP, WIN, tool

REVISION = 'd38d17f8956844a07bc74c4642c6f7b2db620eca'
SOURCE = f'https://raw.githubusercontent.com/34306/AirDropVivoCN/{REVISION}/on-device/payload'
SIGNER = '82f90326951d14e08010b2a26cce329be2b09e74752158b7640e04a544676878'
PAYLOAD = {
    'priv-app/MoseyApp/base.apk': 'ac3b59b776570aa673aed462bd7dbb08cc1486adea5f5f884f848230ddf6a4be',
    'priv-app/MoseyApp/split_config.arm64_v8a.apk': 'cd2213488b5fa107966755c3dfcb435c85a06d94549c7965a83d5bca5932b49c',
    'priv-app/MoseyApp/split_config.en.apk': '1170711ad580850869de8e52934b2331abb3ab6fd08dceb84ac986c0daf93b5f',
    'priv-app/MoseyApp/split_config.xxhdpi.apk': 'a1a1f058353547ec199888124e58bbc1821a0634076effe82937a6c06a59babd',
    'permissions/mosey-hiddenapi-vivo.xml': 'a3c57ba0961239004cc4e6dd12a478e0ddad492722971178514c477133f3875e',
    'permissions/privapp-permissions-mosey-vivo.xml': '5318fdf2c226575adb30b2c94b80cc350fe93aef15740ff94c3661c2101362fb',
    'system_ext/manifest_mosey.xml': '0d0a28d2f7cf396ad7c700113853a78fd083b500e778fe3d016a61a9a10f577b',
    'system_ext/libmosey_daemon_ffi.so': '7de30b96a0a413eb6348860e76fb2032edf7f350658857bea3c2862b666dd9e7',
    'system_ext/mosey_server': '68f798d3384800fabf81197b670de4defb61e222a458e7d579c1b418758105e5',
}


def destination(name):
    if name.startswith('priv-app/'):
        return 'system/product/' + name
    if name.startswith('permissions/'):
        return 'system/product/etc/' + name
    folder = {'mosey_server': 'bin', 'libmosey_daemon_ffi.so': 'lib64',
              'manifest_mosey.xml': 'etc/vintf/manifest'}[Path(name).name]
    return f'system/system_ext/{folder}/{Path(name).name}'


def load_payload(cache):
    result = {}
    cache.mkdir(exist_ok=True, parents=True)
    for name, digest in PAYLOAD.items():
        path = cache / Path(name).name
        if path.is_file():
            data = path.read_bytes()
        else:
            with urllib.request.urlopen(f'{SOURCE}/{name}', timeout=90) as response:
                data = response.read()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f'Unexpected SHA-256: {name}')
        if not path.exists():
            path.write_bytes(data)
        if path.suffix == '.apk':
            certs = subprocess.check_output([tool('apksigner'), 'verify', '--print-certs', path], text=True)
            if not any('Signer' in line and 'Source Stamp' not in line and line.endswith(SIGNER)
                       for line in certs.splitlines()):
                raise ValueError(f'Unexpected APK signer: {name}')
        result[destination(name)] = data
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--cache', type=Path, default=TMP / 'payload')
    args = parser.parse_args()
    files = load_payload(args.cache)
    link = ROOT / 'dist/iqoo_wonder_link-261111045327.ko'
    files['link.ko'] = link.read_bytes()
    if hashlib.sha256(files['link.ko']).hexdigest() != 'f1a66ad115446c80b8f31615bd632c9322f87e3719a8e7608c09ca27cfc73ff1':
        raise ValueError('Unexpected PD2505 kernel module')
    module = ROOT / 'module'
    for path in module.rglob('*'):
        if path.is_file():
            files[path.relative_to(module).as_posix()] = path.read_bytes().replace(b'\r\n', b'\n')
    ndk = Path(os.environ.get('ANDROID_NDK_HOME', SDK / 'ndk/29.0.14206865'))
    host = 'windows-x86_64' if WIN else 'linux-x86_64'
    compiler = ndk / 'toolchains/llvm/prebuilt' / host / 'bin' / ('clang.exe' if WIN else 'clang')
    TMP.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=TMP) as work:
        for name in ('launch', 'observe'):
            binary = Path(work) / name
            subprocess.run([compiler, '--target=aarch64-linux-android35', '-Wall', '-Werror', '-Oz',
                            '-Wl,-z,relro,-z,now', '-s', ROOT / (name + '.c'), '-o', binary], check=True)
            files[name] = binary.read_bytes()
    sums = ''.join(f'{hashlib.sha256(files[k]).hexdigest()}  {k}\n' for k in sorted(files)
                   if k.startswith('system/') or k in ('launch', 'observe', 'link.ko'))
    files['SHA256SUMS'] = sums.encode()
    dist = ROOT / 'dist'
    dist.mkdir(exist_ok=True)
    version = dict(line.split('=', 1) for line in files['module.prop'].decode().splitlines())['version']
    output = dist / f'vivo-quick-share-ksu-{version}.zip'
    with zipfile.ZipFile(output, 'w') as archive:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name)
            info.create_system = 3
            mode = 0o755 if name.endswith(('.sh', '/mosey_server')) or name in ('launch', 'observe') else 0o644
            info.external_attr = (0o100000 | mode) << 16
            archive.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(output) as archive:
        if archive.testzip() is not None:
            raise RuntimeError('ZIP validation failed')
    print(output, hashlib.sha256(output.read_bytes()).hexdigest())


if __name__ == '__main__':
    main()
