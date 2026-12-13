"""Prepare or check the offline PD2505 test build. Never installs a module."""
import argparse
import hashlib
import lzma
from pathlib import Path
import re
import shutil
from elftools.elf.elffile import ELFFile

ROOT = Path(__file__).resolve().parent
INPUTS = {
    'kheaders.ko': '27d3a2a5bdc82f144f4f622eb5fbb66fdf9ae30f80dc3ad4dce69e8d9655ed39',
    'wonder.ko': 'c75f2bf97f2f05109ecdeb70f587cd0965aec20b73f64de523a31532ae382ff5',
    'cnss2.ko': '48faa8e23dbf5f20365f52e8ce47adb5b5977c07c0b5f8d4318cb3e4a77b3292',
    'qca_cld3_peach_v2.ko': 'e89482810a1f86ba1674963f84b8b39a0b3962a85bd8d8309345849b7f0d3890',
    'gki5.stg': 'c248745832f0592eebf0d55f8c4647b27f5b27d03b90fc6b75f642704bb670c2',
    'mod.tar.gz': '0bc7f09933b90c2d5b5097b25f2fd07d397d82c4c4bed638a17cec4f704d702b',
    'include.tar.gz': '95207f1b038ae3a996afe1255a99feec03a093e6538cf1074e30fb5482beb490',
    'module-common.c': 'd4ecad66cf21c3b3bd5355203bffb212e0a5a86fb5be6d7e0f3691cbf1b600eb',
    'module.lds.S': 'ad42ab3f2cd3809cd58e5fe63b74f2ff99db15da368a5a9a8d8c3218989e5aaf',
}


def module_info(path):
    with path.open('rb') as src:
        elf = ELFFile(src)
        section = elf.get_section_by_name
        versions = section('__versions').data()
        symbols = {versions[i+8:i+64].split(b'\0')[0].decode():
                   int.from_bytes(versions[i:i+8], 'little')
                   for i in range(0, len(versions), 64)}
        meta = section('.modinfo').data().split(b'\0')
        magic = next(s for s in meta if s.startswith(b'vermagic='))
        ids = []
        for name in ('init_module', 'cleanup_module'):
            sym = section('.symtab').get_symbol_by_name(name)[0]
            data = elf.get_section(sym['st_shndx']).data()
            idx = sym['st_value']
            ids.append(data[idx-4:idx])
        relocs = [(r['r_offset'], r['r_info_type']) for r in
                  section('.rela.gnu.linkonce.this_module').iter_relocations()]
        return symbols, (magic, ids, section('.gnu.linkonce.this_module').data_size, relocs)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('work', type=Path)
    parser.add_argument('--verify', action='store_true')
    args = parser.parse_args()
    work = args.work.resolve()
    for name, digest in INPUTS.items():
        if hashlib.sha256((work / name).read_bytes()).hexdigest() != digest:
            raise ValueError(f'Unexpected input: {name}')
    text = (work / 'gki5.stg').read_text(encoding='utf-8')
    versions = {k: int(v, 16) for k, v in re.findall(
        r'elf_symbol \{[^{}]*?\n  name: "([^"]+)"[^{}]*?\n  crc: (0x\w+)', text)}
    for name in INPUTS:
        if name.endswith('.ko'):
            symbols, _ = module_info(work / name)
            shared = symbols.keys() & versions.keys()
            if not shared or any(symbols[k] != versions[k] for k in shared):
                raise ValueError(f'GKI version mismatch: {name}')
            print(name, len(shared), 'shared symbol versions checked')
    if args.verify:
        output = work / 'iqoo_wonder_link.ko'
        symbols, info = module_info(output)
        if info != module_info(work / 'kheaders.ko')[1]:
            raise ValueError('Module layout, vermagic or KCFI type differs from kheaders')
        if not symbols or any(versions.get(k) != v for k, v in symbols.items()):
            raise ValueError('Unexpected symbol version in compiled module')
        print(output, hashlib.sha256(output.read_bytes()).hexdigest())
        return
    data = (work / 'kheaders.ko').read_bytes()
    start = data.index(b'\xfd7zXZ\0')
    (work / 'kh.tar').write_bytes(lzma.LZMADecompressor().decompress(data[start:]))
    with (work / 'Module.symvers').open('w', newline='\n', encoding='ascii') as f:
        # Treat all imports as GPL-only for this GPL module.
        for name, crc in versions.items():
            f.write(f'0x{crc:08x}\t{name}\tvmlinux\tEXPORT_SYMBOL_GPL\t\n')
    shutil.copyfile(ROOT / 'iqoo_wonder_link.c', work / 'iqoo_wonder_link.c')
    (work / 'compile.sh').write_bytes((ROOT / 'compile.sh').read_bytes().replace(b'\r\n', b'\n'))


if __name__ == '__main__':
    main()
