#!/usr/bin/env python3
"""Wanban host releases. Standard library only; no network writes before publish.

Rules: E-08 in the Wanban knowledge base. See docs/releasing.md for commands.
"""
from __future__ import annotations

import argparse
import base64
import contextlib
import datetime as dt
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION_NAME = re.compile(r'^val appVersionName = "([0-9]+(?:\.[0-9]+){2,3})"[ \t]*(?=\r?$)', re.M)
VERSION_CODE = re.compile(r'^val appVersionCode = (\d+)[ \t]*(?=\r?$)', re.M)
INPUTS = ('app/src', 'app/build.gradle.kts', 'build.gradle.kts', 'settings.gradle.kts',
          'gradle.properties', 'gradle', 'gradlew', 'gradlew.bat')
TECH = Path('01-最新指导/技术方案')


class ReleaseError(Exception):
    pass


def require(condition, message):
    if not condition:
        raise ReleaseError(message)


def now():
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec='seconds')


def json_bytes(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + '\n').encode('utf-8')


def digest(data):
    return hashlib.sha256(data).hexdigest()


def validate_host_assets(names):
    """Only shared host assets belong in the APK; application artwork is distributed separately."""
    allowed = {'assets/market/sources.json', 'assets/release-notes/current-version.txt',
               'assets/www/handheld.html', 'assets/www/hub.html', 'assets/www/host-game-audio.js'}
    unexpected = sorted(name for name in names if name.startswith('assets/') and
                        not name.endswith('/') and name not in allowed)
    require(not unexpected, 'Unexpected host assets (application content must be distributed separately): '
            + ', '.join(unexpected))


def read_version(text):
    names, codes = VERSION_NAME.findall(text), VERSION_CODE.findall(text)
    require(len(names) == len(codes) == 1, 'Expected one appVersionName and appVersionCode')
    require(0 < int(codes[0]) <= 2100000000, 'Invalid Android versionCode')
    return names[0], int(codes[0])


def read_historical_version(text):
    if 'appVersionName' in text or 'appVersionCode' in text:
        return read_version(text)
    # Early published tags used literal defaultConfig fields, before the single-source variables.
    names = re.findall(r'^\s*versionName\s*=\s*"([0-9]+(?:\.[0-9]+){2,3})"[ \t]*(?=\r?$)', text, re.M)
    codes = re.findall(r'^\s*versionCode\s*=\s*(\d+)[ \t]*(?=\r?$)', text, re.M)
    require(len(names) == len(codes) == 1 and int(codes[0]) > 0, 'Cannot read historical version/code')
    return names[0], int(codes[0])


def local_versions():
    tags = [tag for tag in git('tag', '--list', 'v*').splitlines()
            if re.fullmatch(r'v\d+\.\d+\.\d+(?:\.\d+)?', tag)]
    if not tags:
        return []
    # One Git process for all tag blobs, instead of a separate git show per release.
    requests = ''.join(tag + ':app/build.gradle.kts\n' for tag in tags).encode()
    result = subprocess.run(['git', 'cat-file', '--batch'], input=requests, cwd=ROOT,
                            capture_output=True, timeout=30)
    require(result.returncode == 0, 'Could not inspect local release tags')
    stream = io.BytesIO(result.stdout)
    versions = []
    for tag in tags:
        header = stream.readline().split()
        require(len(header) == 3 and header[1] == b'blob', 'Missing tagged build file: ' + tag)
        blob = stream.read(int(header[2]))
        require(stream.read(1) == b'\n', 'Truncated tagged build file')
        version, code = read_historical_version(blob.decode('utf-8'))
        require(tag == 'v' + version, 'Local tag/build version mismatch: ' + tag)
        versions.append((version, code))
    return versions


def digits(version):
    value = version.removeprefix('v')
    require(re.fullmatch(r'\d+\.\d+\.\d+(?:\.\d+)?', value), 'Invalid version: ' + version)
    return tuple(map(int, value.split('.')))


def next_version(current, channel, explicit=None):
    parts = list(digits(current))
    if explicit:
        require(digits(explicit) > tuple(parts), 'New version must be greater than current version')
        target = explicit
    elif channel == 'beta':
        parts = parts + [1] if len(parts) == 3 else parts[:3] + [parts[3] + 1]
        target = '.'.join(map(str, parts))
    else:
        target = '.'.join(map(str, parts[:2] + [parts[2] + 1]))
    require(len(digits(target)) == (4 if channel == 'beta' else 3), 'Version/channel mismatch')
    return target


def stable_gate(channel, accepted=False, approved=False):
    require(channel != 'stable' or (accepted and approved),
            'Stable releases require --tv-accepted and --approve-stable from explicit user acceptance')


def command(args, cwd=None, env=None, log=None):
    cwd = ROOT if cwd is None else cwd
    argv = list(map(str, args))
    # Resolve batch files without building a shell command containing user-supplied text.
    if log:
        with Path(log).open('wb') as output:
            result = subprocess.run(argv, cwd=cwd, env=env, stdout=output, stderr=subprocess.STDOUT, timeout=900)
        require(result.returncode == 0, 'Command failed; see ' + str(log))
        return ''
    result = subprocess.run(argv, cwd=cwd, env=env, stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE, encoding='utf-8', errors='replace', timeout=180)
    require(result.returncode == 0, 'Command failed: ' + argv[0] + '\n' + result.stderr[-2000:])
    return result.stdout.strip()


def git(*args):
    return command(['git', *args])


def input_files(root=None):
    root = ROOT if root is None else root
    result = []
    for item in INPUTS:
        path = root / item
        if path.is_dir():
            result.extend(p for p in path.rglob('*') if p.is_file())
        elif path.is_file():
            result.append(path)
    return sorted(result, key=lambda p: p.relative_to(root).as_posix())


def fingerprint(root=None):
    root = ROOT if root is None else root
    value = hashlib.sha256()
    for path in input_files(root):
        value.update(path.relative_to(root).as_posix().encode('utf-8') + b'\0')
        value.update(hashlib.sha256(path.read_bytes()).digest())
    return value.hexdigest()


def immutable(path, data):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        require(path.read_bytes() == data, 'Existing artifact differs; use a new revision: ' + str(path))
    else:
        with path.open('xb') as output:
            output.write(data)
    return path


def revision(directory, stem, suffix, data=None):
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    for number in range(1, 100000):
        path = directory / f'{stem}-v{number}{suffix}'
        if not path.exists():
            return immutable(path, data) if data is not None else path
        if data is not None and path.read_bytes() == data:
            return path
    raise ReleaseError('Too many artifact revisions')


def atomic_json(path, value):
    temporary = path.with_suffix('.tmp')
    temporary.write_bytes(json_bytes(value))
    temporary.replace(path)


@contextlib.contextmanager
def release_lock():
    """OS lock: releases automatically on crashes; a stale file never blocks a run."""
    directory = ROOT / 'build/releases'
    directory.mkdir(parents=True, exist_ok=True)
    with (directory / '.lock').open('a+b') as handle:
        handle.seek(0, 2)
        if handle.tell() == 0:
            handle.write(b'0')
            handle.flush()
        handle.seek(0)
        try:
            if os.name == 'nt':
                import msvcrt
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            raise ReleaseError('Another release command is running in this repository') from None
        try:
            yield
        finally:
            handle.seek(0)
            if os.name == 'nt':
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(handle.fileno(), fcntl.LOCK_UN)


class Config:
    def __init__(self, path=None):
        self.values = json.loads((ROOT / 'tools/release-config.json').read_text(encoding='utf-8'))
        local = Path(path) if path else ROOT / 'tools/release.local.json'
        if path or local.exists():
            self.values.update(json.loads(local.read_text(encoding='utf-8')))

    def path(self, key):
        value = self.values.get(key)
        if not value:
            return None
        path = Path(os.path.expandvars(value)).expanduser()
        return path.resolve() if path.is_absolute() else (ROOT / path).resolve()

    def environment(self):
        java = self.path('java_home')
        if not java and os.environ.get('JAVA_HOME'):
            java = Path(os.environ['JAVA_HOME'])
        if not java and shutil.which('java'):
            java = Path(shutil.which('java')).resolve().parents[1]
        require(java and (java / 'bin/javac.exe').exists(), 'Configure a JDK 17 java_home')
        cache = self.path('gradle_user_home')
        if not cache and os.environ.get('GRADLE_USER_HOME'):
            cache = Path(os.environ['GRADLE_USER_HOME'])
        if not cache:
            candidate = java.parent / 'gradle-cache'
            cache = candidate if candidate.exists() else Path.home() / '.gradle'
        sdk = self.path('sdk_dir')
        if not sdk:
            props = ROOT / 'local.properties'
            content = props.read_text(encoding='utf-8') if props.exists() else ''
            match = re.search(r'^sdk\.dir=(.+)$', content, re.M)
            value = match[1].strip().replace(chr(92) * 2, chr(92)).replace(chr(92) + ':', ':') if match else os.environ.get('ANDROID_HOME')
            sdk = Path(value) if value else None
        require(sdk and sdk.is_dir(), 'Configure sdk_dir or local.properties sdk.dir')
        candidates = [p for p in (sdk / 'build-tools').iterdir() if (p / 'apksigner.bat').exists()]
        require(candidates, 'Android build-tools not found')
        build_tools = max(candidates, key=lambda p: tuple(int(x) for x in re.findall(r'\d+', p.name)))
        keep = {'SYSTEMROOT', 'WINDIR', 'COMSPEC', 'TEMP', 'TMP', 'USERPROFILE', 'APPDATA',
                'LOCALAPPDATA', 'HOMEDRIVE', 'HOMEPATH', 'PROGRAMDATA', 'PATHEXT', 'NUMBER_OF_PROCESSORS'}
        env = {k: v for k, v in os.environ.items() if k.upper() in keep}
        env.update(JAVA_HOME=str(java), GRADLE_USER_HOME=str(cache), ANDROID_HOME=str(sdk),
                   PATH=os.pathsep.join([str(java / 'bin'), str(Path(os.environ.get('SYSTEMROOT', 'C:/Windows')) / 'System32')]))
        executable = self.path('gradle_executable') or ROOT / 'gradlew.bat'
        require(executable.is_file(), 'Gradle executable not found')
        require((ROOT / 'keystore/wanban-release.jks').is_file(), 'Fixed release keystore is missing')
        return env, java, sdk, build_tools, executable


class Run:
    def __init__(self, path, state):
        self.path, self.state = Path(path), state

    @classmethod
    def load(cls, path=None):
        if path is None:
            pointer = ROOT / 'build/releases/latest.json'
            require(pointer.exists(), 'No prepared release; run prepare first or specify --state')
            path = json.loads(pointer.read_text(encoding='utf-8'))['state']
        path = Path(path).resolve()
        state = json.loads(path.read_text(encoding='utf-8'))
        require(state.get('schema') == 1 and state.get('root') == str(ROOT), 'Wrong release record/repository')
        require(path.is_relative_to(ROOT / 'build/releases'), 'Use the active state in build/releases (see record active_state)')
        return cls(path, state)

    def save(self):
        self.state['updated_at'] = now()
        atomic_json(self.path, self.state)

    @contextlib.contextmanager
    def phase(self, name):
        start = time.perf_counter()
        row = {'phase': name, 'started_at': now(), 'status': 'running'}
        self.state['timings'].append(row)
        self.save()
        print('Running: ' + name, flush=True)
        try:
            yield
        except Exception as error:
            row.update(status='failed', error=str(error), seconds=round(time.perf_counter() - start, 3))
            self.save()
            self.snapshot()
            raise
        else:
            row.update(status='passed', seconds=round(time.perf_counter() - start, 3))
            self.save()
            print(f'{name}: {row["seconds"]}s', flush=True)

    @property
    def archive(self):
        return Path(self.state['archive'])

    def snapshot(self):
        snapshot = dict(self.state, active_state=str(self.path))
        return revision(self.archive, 'release-record', '.json', json_bytes(snapshot))


def tool_fingerprint():
    files = [ROOT / 'tools/release.py', ROOT / 'tools/release/VerifyUpdate.java', ROOT / 'tools/release-config.json']
    return digest(b''.join(p.read_bytes() for p in files))


def report_tests(directory):
    files = sorted(Path(directory).glob('TEST-*.xml'))
    require(files, 'No unit test XML reports produced')
    result = {key: 0 for key in ('tests', 'failures', 'errors', 'skipped')}
    for path in files:
        suite = ET.parse(path).getroot()
        for key in result:
            result[key] += int(suite.get(key, '0'))
    require(result['tests'] > 0 and result['failures'] == result['errors'] == 0,
            'Unit tests did not pass: ' + json.dumps(result))
    return result


def notes_text(state):
    label = 'Beta 测试包' if state['channel'] == 'beta' else '正式版'
    lines = [f'{label} · versionName {state["version"]} / versionCode {state["version_code"]}', '',
             state['changes'].strip(), '', '### 验证',
             f'- 单元测试 {state["tests"]["tests"]} 项，失败 0、错误 0、跳过 {state["tests"]["skipped"]}。',
             f'- Release / Lint 通过；Lint {state["lint"]["warnings"]} 条警告；固定签名 v1/v2 已核验。',
             '- 待设备实测：' + '；'.join(state['pending']), '',
             f'APK：{state["apk_name"]}', f'大小：{state["bytes"]} B', f'SHA-256：{state["sha256"]}']
    return '\n'.join(lines) + '\n'


def sync_embedded_notes(version, changes, pending):
    require(not changes.startswith('version='), '--notes must contain changes only, without a version= header')
    path = ROOT / 'app/src/main/assets/release-notes/current-version.txt'
    content = (f'version={version}\n' + changes.strip() + '\n## 验证范围\n- 待设备实测：'
               + '；'.join(pending) + '。\n').encode('utf-8')
    if not path.exists() or path.read_bytes() != content:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)


def render(run):
    state = run.state
    if not state.get('prepared'):
        return run.snapshot()
    verified = state.get('verified', False)
    status = '公开发布与下载校验通过，设备验收见待测项' if verified else '本地构建已验证；线上发布尚未完成校验'
    timing_lines = ['| 阶段 | 状态 | 秒 |', '| --- | --- | --- |']
    timing_lines += [f'| {r["phase"]} | {r["status"]} | {r.get("seconds", "")} |' for r in state['timings']]
    report = (f'# 玩伴宿主 {state["version"]} · 交付记录\n\n{status}。\n\n'
              + notes_text(state) + '\n'
              + f'源码指纹：{state["source_sha256"]}\n\n提交：{state.get("commit", "待提交")}\n\n'
              + f'发布页：{state.get("release_url", "待发布")}\n\n'
              + f'APK：[{state["apk_name"]}](./{state["apk_name"]})\n\n'
              + '\n'.join(timing_lines) + '\n')
    revision(run.archive, 'delivery', '.md', report.encode('utf-8'))
    return run.snapshot()


def doctor(config):
    env, java, sdk, build_tools, executable = config.environment()
    version, code = read_version((ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8'))
    print(json.dumps(dict(version=version, versionCode=code, java_home=str(java), sdk=str(sdk),
                         build_tools=str(build_tools), gradle=str(executable),
                         gradle_user_home=env['GRADLE_USER_HOME'],
                         archive_root=str(config.path('archive_root')), wiki_root=str(config.path('wiki_root'))),
                     ensure_ascii=False, indent=2))


def bump(config, args):
    stable_gate(args.channel, args.tv_accepted, args.approve_stable)
    path = ROOT / 'app/build.gradle.kts'
    data = path.read_bytes()
    text = data.decode('utf-8')
    version, code = read_version(text)
    # Local tags are an extra floor. Publish also checks live release baselines.
    versions = local_versions()
    code = max([code] + [item[1] for item in versions])
    target = next_version(version, args.channel, args.version)
    require(all(digits(target) > digits(item[0]) for item in versions), 'Target is not newer than local tags; synchronize the source first')
    updated = VERSION_NAME.sub(lambda m: 'val appVersionName = "' + target + '"', text)
    updated = VERSION_CODE.sub(lambda m: 'val appVersionCode = ' + str(code + 1), updated)
    require(path.read_bytes() == data, 'Build file changed concurrently')
    path.write_bytes(updated.encode('utf-8'))
    print(f'{version} -> {target}; versionCode -> {code + 1}; tests need no version edit')


def prepare(config, args):
    version, code = read_version((ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8'))
    channel = 'beta' if len(digits(version)) == 4 else 'stable'
    stable_gate(channel, args.tv_accepted, args.approve_stable)
    changes = Path(args.notes).read_text(encoding='utf-8-sig').strip()
    require(changes, 'Release notes must contain actual changes')
    pending = args.pending or ['本轮改动的电视、手机实际操作仍待验证']
    if args.state or args.resume:
        run = Run.load(args.state)
        require(run.state['version'] == version and run.state['version_code'] == code, 'Version changed; create a new preparation')
        require(run.state['source_sha256'] == fingerprint(), 'Source changed; create a new preparation')
        require(run.state['tool_sha256'] == tool_fingerprint(), 'Release tool changed; create a new preparation')
        require(run.state['changes'] == changes and run.state['pending'] == pending, 'Notes changed; create a new preparation')
    else:
        archive_root = config.path('archive_root')
        require(archive_root and archive_root.is_dir(), 'Configure an existing official archive_root')
        config.environment()  # Check toolchain before synchronizing the package's offline notes.
        sync_embedded_notes(version, changes, pending)
        count = 1
        while (archive_root / f'玩伴-宿主发布-v{version}-r{count}').exists():
            count += 1
        archive = archive_root / f'玩伴-宿主发布-v{version}-r{count}'
        archive.mkdir()
        work = ROOT / 'build/releases' / ('v' + version) / uuid.uuid4().hex[:12]
        work.mkdir(parents=True)
        run = Run(work / 'state.json', dict(schema=1, root=str(ROOT), archive=str(archive),
                  created_at=now(), version=version, version_code=code, channel=channel,
                  changes=changes, pending=pending, tv_accepted=args.tv_accepted,
                  approve_stable=args.approve_stable, source_sha256=fingerprint(),
                  tool_sha256=tool_fingerprint(), timings=[], repo=config.values['repo']))
        run.save()
        atomic_json(ROOT / 'build/releases/latest.json', {'state': str(run.path)})
    print('Active state: ' + str(run.path), flush=True)
    env, java, sdk, build_tools, executable = config.environment()
    extra = [] if args.online else ['--offline']
    if not run.state.get('tests'):
        with run.phase('unit-tests'):
            log = revision(run.archive, 'unit-tests', '.log')
            command([executable, 'testDebugUnitTest', '--console=plain', *extra], env=env, log=log)
            run.state['tests'] = report_tests(ROOT / 'app/build/test-results/testDebugUnitTest')
    if not run.state.get('built'):
        with run.phase('release-and-lint'):
            log = revision(run.archive, 'release-and-lint', '.log')
            command([executable, 'assembleRelease', 'lintRelease', '--console=plain', *extra], env=env, log=log)
            issues = ET.parse(ROOT / 'app/build/reports/lint-results-release.xml').getroot()
            errors = sum(i.get('severity') in ('Error', 'Fatal') for i in issues)
            require(errors == 0, 'Lint errors prevent release')
            run.state['lint'] = {'errors': errors, 'warnings': sum(i.get('severity') == 'Warning' for i in issues)}
            run.state['built'] = True
    if not run.state.get('prepared'):
        with run.phase('validate-and-archive'):
            require(fingerprint() == run.state['source_sha256'], 'Source changed during build; create a new preparation')
            name = f'WanbanTV-arm64-v{version}-release.apk'
            apk = ROOT / 'app/build/outputs/apk/release' / name
            require(apk.is_file(), 'Expected release APK not found')
            badging = command([build_tools / 'aapt.exe', 'dump', 'badging', apk], env=env)
            require(f"versionCode='{code}' versionName='{version}'" in badging, 'APK version differs from source')
            require("package: name='tv.wanban.arcade'" in badging and "native-code: 'arm64-v8a'" in badging,
                    'Unexpected package name or ABI')
            signature = command([build_tools / 'apksigner.bat', 'verify', '--verbose', '--print-certs', apk], env=env)
            expected = config.values['certificate_sha256'].lower()
            cert = re.search(r'Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]+)', signature)
            require(cert and cert[1].lower() == expected, 'Fixed signing certificate does not match')
            require(all(f'Verified using {scheme} scheme' in signature and
                        re.search(r'Verified using ' + scheme + r' scheme[^\n]*: true', signature)
                        for scheme in ('v1', 'v2')), 'APK must verify with v1 and v2 signing')
            blob = apk.read_bytes()
            with zipfile.ZipFile(apk) as package:
                validate_host_assets(package.namelist())
                require(package.read('assets/release-notes/current-version.txt') ==
                        (ROOT / 'app/src/main/assets/release-notes/current-version.txt').read_bytes(),
                        'APK offline release notes differ from the prepared source')
            immutable(run.archive / name, blob)
            immutable(run.archive / 'apk-validation-v1.log', (badging + '\n' + signature + '\n').encode('utf-8'))
            run.state.update(apk_name=name, bytes=len(blob), sha256=digest(blob), certificate_sha256=expected)
            immutable(run.archive / 'SHA256SUMS-v1.txt', (digest(blob) + '  ' + name + '\n').encode())
            # Compile an immutable production parser snapshot, independent of future builds.
            source_root = run.path.parent / 'parser-src'
            sources = []
            for short in ('GitHubUpdater', 'ReleaseInfo', 'UpdateChannel'):
                original = ROOT / 'app/src/main/java/tv/wanban/service/update' / (short + '.java')
                sources.append(immutable(source_root / (short + '.java'), original.read_bytes()))
            sources.append(immutable(source_root / 'VerifyUpdate.java', (ROOT / 'tools/release/VerifyUpdate.java').read_bytes()))
            classes = run.path.parent / 'parser-classes'
            classes.mkdir(exist_ok=True)
            command([java / 'bin/javac.exe', '-encoding', 'UTF-8', '-d', classes, *sources], env=env)
            jar = run.path.parent / 'production-parser.jar'
            with zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED) as output:
                for file in sorted(classes.rglob('*.class')):
                    output.write(file, file.relative_to(classes).as_posix())
            immutable(run.archive / jar.name, jar.read_bytes())
            run.state['parser_sha256'] = digest(jar.read_bytes())
            run.state['prepared'] = True
            run.state['notes_file'] = str(revision(run.archive, 'release-notes', '.md', notes_text(run.state).encode('utf-8')))
    validate_local(run, config)
    record = render(run)
    print('Ready locally: ' + str(record))
    print('Resume/publish with --state ' + str(run.path))
    return run


class SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, newurl):
        require(urllib.parse.urlsplit(newurl).scheme == 'https', 'Refusing a non-HTTPS redirect')
        redirected = super().redirect_request(request, fp, code, message, headers, newurl)
        if redirected and urllib.parse.urlsplit(request.full_url).hostname != urllib.parse.urlsplit(newurl).hostname:
            redirected.remove_header('Authorization')
        return redirected


class GitHub:
    """Caches credentials and the working route for one invocation; never retries a POST."""
    def __init__(self, repo, proxy, network='auto'):
        require(re.fullmatch(r'[\w.-]+/[\w.-]+', repo), 'Invalid GitHub repository')
        self.base = 'https://api.github.com/repos/' + repo
        self.proxy, self.network = proxy, network
        self.routes, self._token, self._release_cache = {}, None, None

    def credential(self):
        if self._token is None:
            self._token = os.environ.get('GH_TOKEN') or os.environ.get('GITHUB_TOKEN') or ''
            if not self._token:
                result = subprocess.run(['git', 'credential', 'fill'], cwd=ROOT,
                                        input='protocol=https\nhost=github.com\n\n',
                                        capture_output=True, text=True, timeout=20)
                self._token = next((line[9:] for line in result.stdout.splitlines() if line.startswith('password=')), '')
            require(self._token, 'No GitHub credential available')
        return self._token

    def raw(self, url, method='GET', body=None, authenticated=False, content_type='application/json', timeout=12):
        parsed = urllib.parse.urlsplit(url)
        require(parsed.scheme == 'https', 'Only HTTPS GitHub requests are supported')
        if authenticated:
            require(parsed.hostname in ('api.github.com', 'uploads.github.com'), 'Refusing credentials to an unexpected host')
        headers = {'User-Agent': 'WanbanTV-release-tool', 'Accept': 'application/vnd.github+json', 'Cache-Control': 'no-cache'}
        if authenticated:
            headers.update(Authorization='Bearer ' + self.credential(), **{'X-GitHub-Api-Version': '2022-11-28'})
        if body is not None:
            headers['Content-Type'] = content_type
        route = self.routes.get(parsed.hostname, self.routes.get('api.github.com', 'direct'))
        choices = [self.network] if self.network != 'auto' else [route, 'proxy' if route == 'direct' else 'direct']
        if method != 'GET':
            choices = choices[:1]  # Inspect remote state on retry; never blindly repeat a mutation.
        for index, choice in enumerate(choices):
            proxies = {} if choice == 'direct' else {'http': self.proxy, 'https': self.proxy}
            opener = urllib.request.build_opener(urllib.request.ProxyHandler(proxies), SafeRedirect())
            request = urllib.request.Request(url, data=body, method=method, headers=headers)
            try:
                with opener.open(request, timeout=timeout) as response:
                    data = response.read()
                self.routes[parsed.hostname] = choice
                return data
            except urllib.error.HTTPError as error:
                self.routes[parsed.hostname] = choice
                if error.code == 404 and method == 'GET':
                    raise FileNotFoundError(url) from None
                raise ReleaseError(f'GitHub HTTP {error.code} at {parsed.hostname}; resume after checking remote state') from None
            except (OSError, TimeoutError):
                if method != 'GET' or index + 1 == len(choices):
                    raise ReleaseError(f'Network request failed at {parsed.hostname}; rerun to inspect and resume') from None
        raise ReleaseError('No network route')

    def api(self, path, method='GET', data=None, binary=False):
        if method != 'GET':
            self._release_cache = None
        url = path if path.startswith('https://') else self.base + path
        body = data if binary or data is None else json_bytes(data)
        raw = self.raw(url, method, body, True,
                       'application/vnd.android.package-archive' if binary else 'application/json',
                       60 if binary else 12)
        return json.loads(raw)

    def by_tag(self, tag):
        try:
            return self.api('/releases/tags/' + urllib.parse.quote(tag, safe=''))
        except FileNotFoundError:
            # The tag endpoint promises published releases. Authenticated listings also expose drafts.
            return next((row for row in release_list(self) if row['tag_name'] == tag), None)


def release_list(client, refresh=False):
    cached = getattr(client, '_release_cache', None)
    if cached is not None and not refresh:
        return cached
    releases, page = [], 1
    while True:
        rows = client.api('/releases?per_page=100&page=' + str(page))
        releases.extend(rows)
        if len(rows) < 100:
            break
        page += 1
    client._release_cache = releases
    return releases


def validate_local(run, config):
    state = run.state
    require(state.get('prepared'), 'Run prepare successfully first')
    stable_gate(state['channel'], state['tv_accepted'], state['approve_stable'])
    require(state['repo'] == config.values['repo'], 'Repository changed since preparation')
    require(state['certificate_sha256'] == config.values['certificate_sha256'].lower(), 'Configured signing identity changed')
    require(state['tool_sha256'] == tool_fingerprint(), 'Release tool changed; prepare again')
    require(state['source_sha256'] == fingerprint(), 'Source changed since preparation; prepare again')
    require(digest((run.archive / state['apk_name']).read_bytes()) == state['sha256'], 'Archived APK was modified')
    require(digest((run.archive / 'production-parser.jar').read_bytes()) == state['parser_sha256'], 'Parser snapshot was modified')
    require(Path(state['notes_file']).read_text(encoding='utf-8') == notes_text(state), 'Prepared release notes were modified')


def baseline(client, state):
    stable = client.api('/releases/latest')
    releases = release_list(client, refresh=True)
    others = [r for r in releases if not r['draft'] and r['tag_name'] != 'v' + state['version']]
    candidates = {stable['tag_name']: stable}
    if others:
        candidates[max(others, key=lambda r: r.get('published_at') or '')['tag_name']] = max(others, key=lambda r: r.get('published_at') or '')
        latest = max(others, key=lambda r: digits(r['tag_name']))
        candidates[latest['tag_name']] = latest
    previous_code = 0
    for tag, release in candidates.items():
        if tag == 'v' + state['version']:
            continue
        content = client.api('/contents/app/build.gradle.kts?ref=' + urllib.parse.quote(tag, safe=''))
        previous_name, code = read_historical_version(base64.b64decode(content['content']).decode('utf-8'))
        require('v' + previous_name == tag, 'Published tag/build version mismatch: ' + tag)
        previous_code = max(previous_code, code)
    require(state['version_code'] > previous_code, 'versionCode is not above the published baseline')
    previous = max((r['tag_name'].removeprefix('v') for r in others), key=digits, default='')
    require(not previous or digits(state['version']) > digits(previous), 'New version would not win the Beta channel')
    stable_tag = stable['tag_name']
    if state.get('stable_before'):
        allowed = [state['stable_before']]
        if state['channel'] == 'stable':
            allowed.append('v' + state['version'])
        require(stable_tag in allowed, 'Stable channel changed during release; inspect before continuing')
    else:
        state['stable_before'] = stable_tag
    state['previous_version'] = previous
    state['previous_version_code'] = previous_code


def commit_scope(run, paths, message):
    if not paths:
        require(not git('diff', '--cached', '--name-only'), 'Index contains staged files; finish reviewing the commit first')
        require(not git('status', '--porcelain', '--untracked-files=all', '--', *INPUTS),
                'Build inputs are uncommitted. Supply reviewed --files and --message, or commit them first')
        return
    require(message, '--files requires --message')
    require(not git('diff', '--cached', '--name-only'), 'Index already contains staged files; review it before release')
    names = []
    for item in paths:
        path = (ROOT / item).resolve()
        require(path.is_relative_to(ROOT) and path != ROOT, 'File scope must stay inside the repository')
        relative = path.relative_to(ROOT).as_posix()
        require(path.is_file() or relative in git('ls-files', '--', relative).splitlines(), '--files accepts explicit files, not directories')
        require(not relative.startswith(('keystore/', 'build/', 'app/build/')) and path.suffix not in ('.apk', '.aab', '.jks', '.keystore'),
                'Release artifacts and signing material must not enter a commit')
        names.append(':(literal)' + relative)
    git('add', '--', *names)
    # Check the scope before committing. A failure leaves the reviewed files staged.
    require(not git('diff', '--name-only', '--', *INPUTS), 'Some build inputs are outside the selected commit scope')
    unknown = git('ls-files', '--others', '--exclude-standard', '--', *INPUTS)
    require(not unknown, 'Untracked build inputs are outside the selected commit scope:\n' + unknown)
    require(run.state['source_sha256'] == fingerprint(), 'Source changed while staging')
    git('commit', '-m', message)


def check_asset(asset, state):
    require(asset.get('state', 'uploaded') == 'uploaded', 'Incomplete draft asset; inspect/remove it before retrying')
    require(asset['size'] == state['bytes'], 'Remote APK size differs; refusing overwrite')
    require(asset.get('digest') == 'sha256:' + state['sha256'], 'Remote APK digest differs or is missing; refusing overwrite')


def publish(run, config, args, client=None):
    validate_local(run, config)
    client = client or GitHub(run.state['repo'], config.values['proxy'], args.network)
    state = run.state
    tag = 'v' + state['version']
    with run.phase('remote-preflight'):
        baseline(client, state)
        require(git('branch', '--show-current') == config.values['branch'], 'Release from the configured main branch')
        existing = client.by_tag(tag)
        # A visible release is only resumable when it belongs to this exact preparation.
        if existing:
            require(existing['body'] == notes_text(state), 'Tag exists with different release notes; refusing overwrite')
            require(existing['prerelease'] == (state['channel'] == 'beta'), 'Existing release channel differs')
    with run.phase('commit-and-push'):
        if state.get('commit'):
            require(git('rev-parse', 'HEAD') == state['commit'], 'HEAD moved since publish started')
            require(not git('status', '--porcelain', '--untracked-files=all', '--', *INPUTS), 'Build inputs changed')
        else:
            commit_scope(run, args.files, args.message)
            state['commit'] = git('rev-parse', 'HEAD')
            run.save()
        validate_local(run, config)  # A commit hook or concurrent edit must not change the built inputs.
        require(not git('status', '--porcelain', '--untracked-files=all', '--', *INPUTS), 'Build inputs changed during commit')
        tags = git('tag', '--list', tag)
        if tags:
            require(git('rev-parse', tag + '^{commit}') == state['commit'], 'Local tag points to another commit')
        else:
            git('tag', '-a', tag, state['commit'], '-m', tag + (' Beta' if state['channel'] == 'beta' else ' stable'))
        # Git HTTP requests use the route already proven by the API, without global config.
        route = args.network if args.network != 'auto' else client.routes.get('api.github.com', 'direct')
        proxy = config.values['proxy'] if route == 'proxy' else ''
        git('-c', 'http.proxy=' + proxy, 'push', '--atomic', 'origin',
            state['commit'] + ':refs/heads/' + config.values['branch'], 'refs/tags/' + tag)
        remote = git('-c', 'http.proxy=' + proxy, 'ls-remote', 'origin', 'refs/tags/' + tag + '^{}')
        require(remote.split()[0] == state['commit'], 'Remote annotated tag did not resolve to the built commit')
    with run.phase('upload-and-publish'):
        release = client.by_tag(tag)
        if release is None:
            release = client.api('/releases', 'POST', dict(tag_name=tag, target_commitish=state['commit'],
                                 name=tag + (' Beta 测试包' if state['channel'] == 'beta' else ' 正式版'),
                                 body=notes_text(state), draft=True, prerelease=state['channel'] == 'beta', make_latest='false'))
        state['release_id'] = release['id']
        run.save()
        require(release['body'] == notes_text(state) and release['prerelease'] == (state['channel'] == 'beta'),
                'Existing release differs from this preparation')
        asset = next((a for a in release['assets'] if a['name'] == state['apk_name']), None)
        if asset is None:
            require(release['draft'], 'Public release is missing its APK; refusing to alter it')
            url = release['upload_url'].split('{')[0] + '?name=' + urllib.parse.quote(state['apk_name'])
            asset = client.api(url, 'POST', (run.archive / state['apk_name']).read_bytes(), binary=True)
        check_asset(asset, state)
        if release['draft']:
            client.api('/releases/' + str(release['id']), 'PATCH',
                       dict(draft=False, prerelease=state['channel'] == 'beta',
                            make_latest='false' if state['channel'] == 'beta' else 'true'))
        # Draft upload URLs can change at publication: always re-read public asset metadata.
        published = client.by_tag(tag)
        require(published and not published['draft'], 'Release did not become public')
        state.update(release_url=published['html_url'], published_at=published['published_at'])
    verify(run, config, client)
    writeback(run, config)
    render(run)


def verify(run, config, client):
    validate_local(run, config)
    state = run.state
    require(state.get('stable_before') and state.get('commit'), 'Publish preflight has not completed')
    state['verified'] = False
    with run.phase('public-download-and-parser'):
        # All verification reads are anonymous, as on the TV. Never substitute authenticated API reads.
        raw = client.raw(client.base + '/releases/tags/v' + state['version'])
        release = json.loads(raw)
        require(not release['draft'] and release['prerelease'] == (state['channel'] == 'beta'), 'Public channel mismatch')
        asset = next((a for a in release['assets'] if a['name'] == state['apk_name']), None)
        require(asset, 'Public APK is missing')
        check_asset(asset, state)
        blob = client.raw(asset['browser_download_url'], timeout=30)
        require(len(blob) == state['bytes'] and digest(blob) == state['sha256'], 'Public APK does not match local APK')
        feed = client.raw(client.base + '/releases?per_page=30')
        latest = client.raw(client.base + '/releases/latest')
        stable = state['stable_before'].removeprefix('v') if state['channel'] == 'beta' else state['version']
        env, java, *_ = config.environment()
        feed_file = revision(run.archive, 'public-feed', '.json', feed)
        latest_file = revision(run.archive, 'public-stable', '.json', latest)
        result = command([java / 'bin/java.exe', '-cp', run.archive / 'production-parser.jar', 'VerifyUpdate',
                          feed_file, latest_file, state['version'], state['previous_version'], stable,
                          state['bytes'], asset['browser_download_url'], str(state['channel'] == 'beta').lower()], env=env)
        state.update(verified=True, verified_at=now(), download_url=asset['browser_download_url'],
                     release_url=release['html_url'], published_at=release['published_at'], parser_result=result,
                     public_sha256=digest(blob))
        revision(run.archive, 'public-release', '.json', raw)
    render(run)


def managed_block(text, key, content):
    start, end = f'<!-- wanban-release:{key}:begin -->', f'<!-- wanban-release:{key}:end -->'
    block = start + '\n' + content.rstrip() + '\n' + end
    require(text.count(start) == text.count(end) <= 1, 'Malformed managed release block: ' + key)
    if start in text:
        a, b = text.index(start), text.index(end) + len(end)
        return text[:a] + block + text[b:]
    heading = re.search(r'^# .+$', text, re.M)
    require(heading, 'Knowledge-base page needs an H1 before managed block: ' + key)
    pos = heading.end()
    return text[:pos] + '\n\n' + block + text[pos:]


def wiki_updates(state, pages):
    require(state.get('verified') and state.get('public_sha256') == state['sha256'], 'Only verified public releases may update the KB')
    label = 'Beta' if state['channel'] == 'beta' else '正式版'
    stable = state['stable_before'] if state['channel'] == 'beta' else 'v' + state['version']
    summary = (f'**宿主 {state["version"]} {label} 已发布**，versionCode {state["version_code"]}；正式通道 {stable}。\n\n'
               f'[发布页]({state["release_url"]}) · 提交 {state["commit"]} · '
               f'APK {state["bytes"]:,} B · SHA-256 {state["sha256"]}。\n\n'
               f'单测 {state["tests"]["tests"]} 项，失败 0、错误 0、跳过 {state["tests"]["skipped"]}；Release/Lint、固定签名、公开下载及生产解析器已核验。\n\n'
               '待设备实测：' + '；'.join(state['pending']) + '。\n\n'
               f'交付归档：{state["archive"]}。规则见 [[E-08-更新与发布方案|E-08 §四、§五、§十]]。')
    result = {}
    current_path = Path('01-最新指导/01-当前版本.md')
    current = pages[current_path]
    if '<!-- wanban-release:current:begin -->' not in current:
        # Preserve the complete previous snapshot, clearly separated from current facts.
        heading = re.search(r'^# .+$', current, re.M)
        require(heading, 'Current-version page has no H1')
        current = current[:heading.start()] + '# 宿主 · 当前版本\n\n## 历史手工记录（原文保留）' + current[heading.end():]
        current = re.sub(r'^title: .*$', 'title: 宿主 · 当前版本', current, count=1, flags=re.M)
    result[current_path] = managed_block(current, 'current', summary)
    overview_path = Path('00-总览.md')
    overview = managed_block(pages[overview_path], 'current', summary)
    # Keep navigation, remove just the superseded version claim in the original intro.
    overview = re.sub(r'正式通道为宿主[^\n]+', '当前发布状态以上方自动快照与 [[01-当前版本]] 为准。', overview, count=1)
    overview = re.sub(r'(## 最近更新[ \t]*\r?\n)(.*?)(?=\n## |\Z)',
                      lambda m: m[1] + '\n宿主 ' + state['version'] + ' ' + label + ' 已发布并校验；待设备实测项见 [[01-当前版本]]。\n',
                      overview, count=1, flags=re.S)
    result[overview_path] = overview
    release_path = TECH / 'E-08-更新与发布方案.md'
    text = pages[release_path]
    row = (f'| {state["version"]} | {state["version_code"]} | {label} | {state["commit"]} | '
           f'{state["bytes"]:,} B / {state["sha256"]} | [发布页]({state["release_url"]})；'
           f'{state["tests"]["tests"]} 项单测；公开 APK/生产解析器通过；待设备实测 |')
    match = re.search(r'^\|\s*' + re.escape(state['version']) + r'\s*\|.*$', text, re.M)
    if match:
        require(state['sha256'] in match[0] and state['commit'] in match[0], 'E-08 already contains conflicting release facts')
    else:
        anchor = re.search(r'(^## 八、[^\n]+\n.*?^\|\s*[-: ]+\|[^\n]*\n)', text, re.M | re.S)
        require(anchor, 'Cannot locate E-08 release table')
        text = text[:anchor.end()] + row + '\n' + text[anchor.end():]
    result[release_path] = text
    journal_path = Path(state['journal'])
    journal = pages[journal_path]
    key = 'published-v' + state['version']
    start = '<!-- wanban-release:' + key + ':begin -->'
    if start not in journal:
        journal += '\n\n' + start + '\n## 宿主 ' + state['version'] + ' ' + label + ' 已发布\n\n' + state['changes'] + '\n\n' + summary + '\n<!-- wanban-release:' + key + ':end -->\n'
    result[journal_path] = journal
    return result


def writeback(run, config, preview=False):
    state = run.state
    require(state.get('verified'), 'Public verification must pass before writeback')
    wiki = config.path('wiki_root')
    require(wiki and wiki.is_dir(), 'Configure an existing wiki_root')
    date = dt.datetime.fromisoformat(state['published_at'].replace('Z', '+00:00')).astimezone().date().isoformat()
    state['journal'] = 'Journals/开发日志/' + date + '.md'
    paths = [Path('01-最新指导/01-当前版本.md'), Path('00-总览.md'), TECH / 'E-08-更新与发布方案.md', Path(state['journal'])]
    pages = {}
    for relative in paths:
        path = wiki / relative
        if path.exists():
            pages[relative] = path.read_text(encoding='utf-8')
        else:
            require(relative == Path(state['journal']), 'Missing KB page: ' + str(relative))
            pages[relative] = f'---\ntitle: 开发日志 {date}\nversion: {state["version"]}\nprogress: 待实测\ncategory: 宿主发布\noutcome: 已发布，设备验收见正文\n---\n\n# 开发日志 {date}\n'
    updated = wiki_updates(state, pages)
    with run.phase('knowledge-base-preview' if preview else 'knowledge-base-writeback'):
        for relative, text in updated.items():
            path = wiki / relative
            if text == pages[relative]:
                continue
            if preview:
                revision(run.archive, 'kb-preview-' + relative.stem, '.md', text.encode('utf-8'))
                continue
            # Original bytes are saved outside the vault. Never restore a stale backup over another edit.
            before = path.read_bytes() if path.exists() else None
            if before is not None:
                require(before.decode('utf-8').replace('\r\n', '\n') == pages[relative], 'KB page changed concurrently')
                revision(run.path.parent / 'kb-backups', relative.stem, '.md', before)
            require((path.read_bytes() if path.exists() else None) == before, 'KB page changed concurrently')
            path.parent.mkdir(parents=True, exist_ok=True)
            temporary = path.with_name(path.name + '.wanban-release-' + uuid.uuid4().hex + '.tmp')
            try:
                temporary.write_text(text, encoding='utf-8', newline='')
                require((path.read_bytes() if path.exists() else None) == before, 'KB page changed before replacement')
                temporary.replace(path)
            finally:
                if temporary.exists():
                    temporary.unlink()
        if not preview:
            state['kb_written'] = True
    render(run)


def parser():
    result = argparse.ArgumentParser(description=__doc__)
    result.add_argument('--config', help='Optional machine-local JSON configuration')
    commands = result.add_subparsers(dest='command', required=True)
    commands.add_parser('doctor', help='Check local paths; does not build or access the network')
    version = commands.add_parser('bump', help='Increment source version without editing unit tests')
    version.add_argument('--channel', choices=('beta', 'stable'), default='beta')
    version.add_argument('--version', help='Optional explicit target version')
    prep = commands.add_parser('prepare', help='Test, build, validate and archive locally')
    prep.add_argument('--notes', required=True, help='UTF-8 Markdown changes file')
    prep.add_argument('--pending', action='append', help='Device verification still pending; repeatable')
    prep.add_argument('--state', help='Resume unchanged local preparation')
    prep.add_argument('--resume', action='store_true', help='Resume the latest unchanged preparation')
    prep.add_argument('--online', action='store_true', help='Allow Gradle dependency downloads')
    for item in (version, prep):
        item.add_argument('--tv-accepted', action='store_true')
        item.add_argument('--approve-stable', action='store_true')
    for name in ('publish', 'verify', 'writeback', 'status'):
        item = commands.add_parser(name)
        item.add_argument('--state', help='Active state file; defaults to the latest preparation')
        if name in ('publish', 'verify'):
            item.add_argument('--network', choices=('auto', 'direct', 'proxy'), default='auto')
        if name == 'publish':
            item.add_argument('--files', nargs='+', help='Reviewed explicit repository-relative files to commit')
            item.add_argument('--message', help='Commit message for --files')
        if name == 'writeback':
            item.add_argument('--preview', action='store_true', help='Generate KB previews without modifying the vault')
    return result


def execute(args):
    config = Config(args.config)
    if args.command == 'doctor':
        doctor(config)
    elif args.command == 'bump':
        bump(config, args)
    elif args.command == 'prepare':
        prepare(config, args)
    else:
        run = Run.load(args.state)
        if args.command == 'publish':
            publish(run, config, args)
        elif args.command == 'verify':
            verify(run, config, GitHub(run.state['repo'], config.values['proxy'], args.network))
        elif args.command == 'writeback':
            writeback(run, config, args.preview)
        elif args.command == 'status':
            print(json.dumps(run.state, ensure_ascii=False, indent=2))


def main(argv=None):
    if hasattr(sys.stdout, 'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8')
    args = parser().parse_args(argv)
    if args.command in ('doctor', 'status'):
        execute(args)
    else:
        with release_lock():
            execute(args)


if __name__ == '__main__':
    try:
        main()
    except (ReleaseError, OSError, ValueError, ET.ParseError, subprocess.TimeoutExpired) as error:
        print('Release stopped: ' + str(error), file=sys.stderr)
        raise SystemExit(1)
