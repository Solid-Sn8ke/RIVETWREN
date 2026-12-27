#!/usr/bin/env python3
"""Offline build and synthetic UI checks. Does not run an installer or the Ghidra front end."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
from io import BytesIO
import os
from pathlib import Path
import platform
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / 'build'
EVIDENCE = ROOT / 'evidence'
NAME = 'GhidraDecompilerFind'
ARCHIVE = 'ghidra_12.2_PUBLIC_20261226_' + NAME + '.zip'
MAIN = ROOT / 'src/main/java'
TEST = ROOT / 'src/test/java'
DIST = ROOT / 'dist'
MODULES = ('Framework', 'Features', 'Processors', 'Debug')


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def local_file(path):
    require(path.is_file() and os.access(path, os.R_OK), f'Not a readable file: {path}')
    return path


def fingerprint(directory):
    """Identity check for the supplied distribution, including modes and modification times."""
    digest = hashlib.sha256()
    count = 0
    for item in [directory, *sorted(directory.rglob('*'))]:
        s = item.lstat()
        rel = item.relative_to(directory).as_posix()
        digest.update(f'{rel}\0{s.st_mode}:{s.st_size}:{s.st_mtime_ns}\0'.encode())
        if item.is_symlink():
            digest.update(os.readlink(item).encode())
        elif item.is_file():
            with item.open('rb') as stream:
                for block in iter(lambda: stream.read(1024 * 1024), b''):
                    digest.update(block)
        count += 1
    return f'{count} paths, SHA-256 {digest.hexdigest()}'


def jars(home):
    result = [j for group in MODULES for j in sorted((home / 'Ghidra' / group).glob('*/lib/*.jar'))]
    for path in result:
        require(not path.is_symlink() and path.resolve().is_relative_to(home), f'Unexpected link: {path}')
        local_file(path)
    return result


def cp(paths):
    return os.pathsep.join(map(str, paths))


def archive(entries):
    """Use fixed times and input order. Verify CRCs, names and the decompressed bytes."""
    output = BytesIO()
    with ZipFile(output, 'w') as z:
        for name, data in entries.items():
            item = ZipInfo(name, (2026, 12, 26, 0, 0, 0))
            item.external_attr = 0o100644 << 16
            z.writestr(item, data, compress_type=ZIP_DEFLATED, compresslevel=9)
    with ZipFile(output) as z:
        require(z.testzip() is None and z.namelist() == list(entries), 'Invalid ZIP')
        require(all(z.read(n) == v for n, v in entries.items()), 'ZIP content mismatch')
    return output.getvalue()


class Run:
    def __init__(self, install, work):
        self.install = install
        self.work = work
        self.output = []
        self.profile = work / 'profile'
        self.tmp = self.profile / 'tmp'
        self.tmp.mkdir(parents=True)
        self.env = {k: os.environ[k] for k in ('USER', 'LOGNAME', 'LANG', 'LC_CTYPE') if k in os.environ}
        self.env.update(PATH='/usr/bin:/bin:/usr/sbin:/sbin', HOME=str(self.profile),
                        CFFIXED_USER_HOME=str(self.profile), TMPDIR=str(self.tmp),
                        XDG_CONFIG_HOME=str(self.profile / 'config'),
                        XDG_CACHE_HOME=str(self.profile / 'cache'),
                        XDG_DATA_HOME=str(self.profile / 'data'))
        jdk = os.environ.get('JAVA_HOME')
        if not jdk:
            jdk = subprocess.check_output(['/usr/libexec/java_home', '-v', '25'], env=self.env,
                                          text=True).strip()
        self.bin = Path(jdk) / 'bin'
        self.vm = ['-XX:-UsePerfData', '-Duser.home=' + str(self.profile),
                   '-Djava.io.tmpdir=' + str(self.tmp),
                   '-Dapplication.settingsdir=' + str(self.profile / 'config'),
                   '-Dapplication.cachedir=' + str(self.profile / 'cache'),
                   '-Dapplication.tempdir=' + str(self.tmp),
                   '-Djava.util.prefs.userRoot=' + str(self.profile / 'prefs'),
                   '-Duser.language=en', '-Duser.country=US', '-Dfile.encoding=UTF-8']
        self.libs = jars(install)

    def note(self, line):
        line = str(line).replace(str(self.work), '<run>').replace(str(self.install), '<distribution>')
        line = line.replace(str(ROOT), '<project>')
        self.output.append(line)
        print(line, flush=True)

    def command(self, command, *args, report=True, timeout=120):
        binary = local_file(self.bin / command)
        vm = self.vm if command == 'java' else ['-J' + flag for flag in self.vm]
        try:
            proc = subprocess.run([binary, *vm, *args], env=self.env, cwd=self.work,
                                  stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                  stderr=subprocess.STDOUT, text=True, errors='replace', timeout=timeout)
        except subprocess.TimeoutExpired as error:
            if error.output:
                self.note(error.output.decode(errors='replace'))
            raise SystemExit(f'{command} timed out after {timeout} seconds') from error
        if (report or proc.returncode) and proc.stdout.strip():
            self.note(proc.stdout.rstrip())
        require(proc.returncode == 0, f'{command} exited with status {proc.returncode}')
        return proc.stdout

    def verify(self):
        data = local_file(self.install / 'Ghidra/application.properties').read_text()
        props = dict(re.findall(r'^([a-z.]+)=(.*)$', data, re.M))
        for key, value in [('name', 'Ghidra'), ('version', '12.2'), ('release.name', 'PUBLIC'),
                           ('java.compiler', '25')]:
            require(props.get('application.' + key) == value, 'Wrong distribution: ' + key)
        self.note(f"Ghidra 12.2 PUBLIC | {props['application.build.date']} | {props['application.revision.ghidra']}")
        self.note(f'macOS {platform.mac_ver()[0]} {platform.machine()} | {len(self.libs)} local JARs')
        self.command('java', '-version')
        require(self.command('javac', '-version').startswith('javac 25'), 'Set JAVA_HOME to a local JDK 25')
        checks = {
            'ghidra.app.decompiler.DecompilerMarginService': ['getDecompilerPanel'],
            'ghidra.app.decompiler.component.DecompilerPanel': ['getFields', 'getController', 'getFieldPanel', 'setCursorPosition'],
            'ghidra.app.decompiler.component.DecompilerController': ['getDecompileData', 'isDecompiling'],
            'ghidra.app.decompiler.component.DecompileData': ['hasDecompileResults', 'getProgram', 'getFunction'],
            'docking.widgets.fieldpanel.field.Field': ['getText', 'textOffsetToScreenLocation', 'screenLocationToTextOffset'],
            'docking.widgets.fieldpanel.LayoutModel': ['addLayoutModelListener', 'removeLayoutModelListener'],
            'docking.widgets.fieldpanel.listener.LayoutModelListener': ['modelSizeChanged', 'dataChanged'],
            'docking.widgets.fieldpanel.FieldPanel': ['getSelection', 'setSelection', 'addFieldSelectionListener',
                                                       'removeFieldSelectionListener', 'getLayoutModel'],
            'docking.widgets.fieldpanel.support.FieldSelection': ['addRange', 'isEmpty'],
            'docking.ComponentProvider': ['addToTool', 'removeFromTool', 'setDefaultFocusComponent', 'setKeyBinding', 'setDefaultWindowPosition'],
            'ghidra.framework.plugintool.ComponentProviderAdapter': [],
            'ghidra.framework.plugintool.PluginTool': ['getService'],
        }
        # Check the shipped documentation AND bytecode, not just class names or the release label.
        sigs = self.command('javap', '-protected', '-classpath', cp(self.libs), *checks, report=False)
        with ZipFile(local_file(self.install / 'docs/GhidraAPI_javadoc.zip')) as docs:
            for cls, methods in checks.items():
                page = docs.read('api/' + cls.replace('.', '/') + '.html').decode()
                block = re.search(r'(?:class|interface) ' + re.escape(cls) + r'\b.*?\n}', sigs, re.S)
                require(block, 'Missing class ' + cls)
                for name in methods:
                    require('id="' + name + '(' in page and ' ' + name + '(' in block[0],
                            'Undocumented or unavailable: ' + cls + '.' + name)
                self.note('API OK  ' + cls + ': ' + ', '.join(methods or ['class']))

    def compile(self, sources, output, deps):
        output.mkdir(parents=True, exist_ok=True)
        require(sources, 'No sources to compile')
        self.command('javac', '--release', '25', '-proc:none', '-encoding', 'UTF-8',
                     '-Xlint:all,-path,-serial,-this-escape', '-Werror', '-classpath', cp(deps),
                     '-d', output, *sources)

    def unit(self):
        target = self.work / 'unit'
        sources = sorted((TEST / 'decompilerfind').glob('*.java'))
        sources.extend((MAIN / 'decompilerfind').glob('Matches.java'))
        self.compile(sources, target, [target])
        self.command('java', '-ea', '-cp', target, 'decompilerfind.MatchesTest')

    def package(self):
        sources = sorted(MAIN.rglob('*.java'))
        with ZipFile(self.install / 'docs/GhidraAPI_javadoc.zip') as api:
            public_pages = set(api.namelist())
            imports = set()
            for src in sources:
                text = src.read_text(encoding='utf-8')
                for cls in re.findall(r'^import (.*);', text, re.M):
                    if cls.startswith(('javax.', 'java.')):
                        continue
                    require('api/' + cls.replace('.', '/') + '.html' in public_pages,
                            'Undocumented Ghidra import: ' + cls)
                    imports.add(cls)
            self.note(f'Checked {len(imports)} host imports against local public Javadoc')
        classes = self.work / 'classes'
        self.compile(sources, classes, self.libs)
        bytecode = {p.relative_to(classes).as_posix(): p.read_bytes()
                    for p in sorted(classes.rglob('*.class'))}
        require(all(n.startswith('decompilerfind/') for n in bytecode), 'Unexpected bundled classes')
        jar = archive({'META-INF/MANIFEST.MF': b'Manifest-Version: 1.0\r\n\r\n', **bytecode})
        source_zip = archive({s.relative_to(ROOT).as_posix(): s.read_bytes() for s in sources})
        payload = {f'{NAME}/{f}': local_file(ROOT / f).read_bytes()
                   for f in ['extension.properties', 'Module.manifest', 'README.md', 'THIRD_PARTY.md', 'LICENSE']}
        payload[f'{NAME}/lib/{NAME}.jar'] = jar
        payload[f'{NAME}/lib/{NAME}-src.zip'] = source_zip
        result = self.work / ARCHIVE
        result.write_bytes(archive(payload))
        self.note(f'ZIP: {result.name} ({len(bytecode)} plugin classes, {len(sources)} sources)')
        self.note('Entries: ' + ', '.join(payload))
        self.note('Plugin JAR SHA-256: ' + hashlib.sha256(jar).hexdigest())
        self.note('ZIP SHA-256: ' + hashlib.sha256(result.read_bytes()).hexdigest())
        return result

    def fixture(self, artifact=None, component_keys=False):
        # Sleigh writes .sla.lock next to its language files. Never run it against the input.
        runtime = self.work / 'runtime'
        runtime.mkdir()
        modules = self.install / 'Ghidra'
        require(not any(p.is_symlink() for p in modules.rglob('*')), 'Linked module tree not supported')
        self.note('Staging disposable copy-on-write module tree for Sleigh; separate home, settings, cache, temp and project.')
        subprocess.run(['/bin/cp', '-cR', modules, runtime / 'Ghidra'], check=True,
                       cwd=self.work, env=self.env)
        target = self.work / 'checks'
        sources = [TEST / 'fixture/StockCheck.java']
        libs = jars(runtime)
        main = 'fixture.StockCheck'
        args = [runtime, self.profile]
        if artifact:
            # Read only the JAR from the candidate, not into either Extensions directory.
            harness_jar = self.work / NAME / 'lib' / (NAME + '.jar')
            harness_jar.parent.mkdir(parents=True)
            with ZipFile(artifact) as z:
                harness_jar.write_bytes(z.read(harness_jar.relative_to(self.work).as_posix()))
            libs.append(harness_jar)
            sources.extend([TEST / 'fixture/ExtensionCheck.java', TEST / 'fixture/Render.java'])
            main = 'fixture.ExtensionCheck'
            args.append(artifact)
            if component_keys:
                args.append('--component-keys')
        self.compile(sources, target, libs)
        log = self.command('java', '-Xshare:off', '-Xmx1536m', '-ea', '-Djava.system.class.loader=ghidra.GhidraClassLoader',
                     '-Dapple.laf.useScreenMenuBar=false', '-Dsun.java2d.opengl=false',
                     '-Djavax.xml.accessExternalDTD=', '-Djavax.xml.accessExternalSchema=',
                     '-Djavax.xml.accessExternalStylesheet=', '--enable-native-access=ALL-UNNAMED',
                     '-cp', cp([target, *libs]), main, *args, timeout=100)
        require('PASS fixture closed' in log.splitlines(), 'Fixture exited before cleanup')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['verify', 'stock', 'unit', 'build', 'test'])
    parser.add_argument('--ghidra', type=Path, default=ROOT.parent / 'ghidra_12.2_PUBLIC')
    parser.add_argument('--component-keys', action='store_true',
                        help='test only: invoke Swing key maps without requiring macOS window focus')
    args = parser.parse_args()
    require(not args.component_keys or args.command == 'test', 'Only test accepts --component-keys')
    home = args.ghidra.expanduser().resolve(strict=True)
    require(sys.platform == 'darwin', 'Use macOS')
    require(not ROOT.is_relative_to(home) and not home.is_relative_to(ROOT), 'Keep build and distribution separate')
    for folder in (BUILD, EVIDENCE, DIST):
        require(not folder.is_symlink(), f'Unexpected output link: {folder}')
        folder.mkdir(exist_ok=True)
    with TemporaryDirectory(prefix='run-', dir=BUILD) as temp:
        run = Run(home, Path(temp))
        mode = args.command + (' --component-keys' if args.component_keys else '')
        run.note(f'build.py {mode} | {datetime.now(timezone.utc).isoformat(timespec="seconds")} | Python {platform.python_version()}')
        artifact = None
        if args.command == 'unit':
            run.unit()
        else:
            before = fingerprint(home)
            run.note('Input before: ' + before)
            try:
                run.verify()
                if args.command == 'stock':
                    run.fixture()
                elif args.command in ('build', 'test'):
                    run.unit()
                    artifact = run.package()
                    if args.command == 'test':
                        run.fixture(artifact, args.component_keys)
            finally:
                after = fingerprint(home)
                run.note('Input after:  ' + after)
                require(before == after, 'Distribution changed during the run')
        if artifact:
            with ZipFile(artifact) as package, ZipFile(BytesIO(package.read(f'{NAME}/lib/{NAME}.jar'))) as jar:
                require('decompilerfind/DecompilerFindPlugin.class' in jar.namelist(), 'Missing plugin class')
            if args.command == 'test':
                for image in ('tool.png', 'bar.png', 'function.png', 'compact.png', 'shallow.png'):
                    local_file(run.work / 'renders' / image).replace(EVIDENCE / image)
            artifact.replace(DIST / ARCHIVE)
        run.note('PASS ' + mode)
        report = EVIDENCE / (args.command + '.txt')
        require(not report.is_symlink(), 'Unexpected report link')
        report.write_text('\n'.join(run.output) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()