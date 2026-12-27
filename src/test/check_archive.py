"""Check the delivered bytes, local sources and success logs. No Ghidra or JDK required."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import re
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2]
MODULE = 'GhidraDecompilerFind'
ARTIFACT = ROOT / 'dist' / f'ghidra_12.2_PUBLIC_20261226_{MODULE}.zip'


def check(ok, reason):
    if not ok:
        raise SystemExit('FAIL ' + reason)


def members(data):
    with ZipFile(BytesIO(data)) as archive:
        check(archive.testzip() is None, 'CRC failure')
        paths = archive.namelist()
        check(len(set(paths)) == len(paths), 'duplicate archive entry')
        return {name: archive.read(name) for name in paths}


def main():
    raw = ARTIFACT.read_bytes()
    contents = members(raw)
    documents = ['extension.properties', 'Module.manifest', 'README.md', 'THIRD_PARTY.md', 'LICENSE']
    lib = f'{MODULE}/lib/{MODULE}'
    expected = {f'{MODULE}/{name}' for name in documents} | {lib + '.jar', lib + '-src.zip'}
    check(contents.keys() == expected, 'unexpected or missing extension files')
    for name in documents:
        check(contents[f'{MODULE}/{name}'] == (ROOT / name).read_bytes(), 'different ' + name)
    check(b' PENDING]' not in contents[f'{MODULE}/LICENSE'], 'unresolved copyright placeholder in LICENSE')
    print(f'PASS {len(contents)} extension entries; metadata, README.md, THIRD_PARTY.md and LICENSE match byte-for-byte')

    sources = members(contents[lib + '-src.zip'])
    local = {p.relative_to(ROOT).as_posix(): p.read_bytes()
             for p in (ROOT / 'src/main/java').rglob('*.java')}
    check(sources and sources == local, 'production source mismatch')
    print(f'PASS {len(sources)} packaged sources match src/main/java byte-for-byte')

    jar = contents[lib + '.jar']
    classes = members(jar)
    check(classes.pop('META-INF/MANIFEST.MF') == b'Manifest-Version: 1.0\r\n\r\n', 'JAR manifest')
    types = {name.removeprefix('src/main/java/').removesuffix('.java') for name in sources}
    check('decompilerfind/DecompilerFindPlugin' in types, 'entry point absent')
    check(all(t + '.class' in classes for t in types), 'missing top-level class')
    for name, bytecode in classes.items():
        owner = name.removesuffix('.class').partition('$')[0]
        check(re.fullmatch(r'decompilerfind/[\w$]+\.class', name) and owner in types, name)
        check(bytecode[:4] == b'\xca\xfe\xba\xbe' and int.from_bytes(bytecode[6:8], 'big') == 69,
              'expected Java 25 class: ' + name)
        for unwanted in (b'ghidra/app/plugin/core/', b'java/lang/reflect/', b'java/net/'):
            check(unwanted not in bytecode, 'unexpected package reference in ' + name)
    print(f'PASS {len(classes)} Java 25 classes in decompilerfind/; no bundled host or test classes')
    print('PASS no plugin.core, java.lang.reflect or java.net package references in class bytes')

    digests = {'ZIP': sha256(raw).hexdigest(), 'Plugin JAR': sha256(jar).hexdigest()}
    for key, value in digests.items():
        print(f'{key} SHA-256: {value}')
    for mode in ('build', 'test'):
        lines = (ROOT / 'evidence' / (mode + '.txt')).read_text(encoding='utf-8').splitlines()
        allowed = {'PASS build'} if mode == 'build' else {'PASS test', 'PASS test --component-keys'}
        check(lines and lines[-1] in allowed, 'incomplete ' + mode + ' log')
        for key, value in digests.items():
            check(f'{key} SHA-256: {value}' in lines, mode + ' logged a different ' + key)
        if mode == 'test':
            check('PASS fixture closed' in lines, 'missing fixture cleanup')
        print(f'PASS {mode}.txt identifies the delivered ZIP and JAR')
    print('PASS archive check')


if __name__ == '__main__':
    main()
