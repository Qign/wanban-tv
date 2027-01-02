"""Release safety/recovery tests. All GitHub writes and Git pushes use a fake service."""
import argparse
import base64
import contextlib
import copy
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import urllib.request
import zipfile

SPEC = importlib.util.spec_from_file_location('wanban_release', Path(__file__).parents[1] / 'release.py')
r = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(r)


def state_fixture(directory):
    apk = b'fake signed APK'
    archive = Path(directory) / 'archive'
    archive.mkdir()
    name = 'WanbanTV-arm64-v1.2.3.2-release.apk'
    (archive / name).write_bytes(apk)
    return dict(schema=1, root=str(r.ROOT), archive=str(archive), version='1.2.3.2',
                version_code=102, channel='beta', repo='test/host', source_sha256='inputs',
                changes='### 修复\n- 修复导航和重连', pending=['电视与手机操作'],
                tv_accepted=False, approve_stable=False, prepared=True,
                tests=dict(tests=724, failures=0, errors=0, skipped=0),
                lint=dict(errors=0, warnings=48), timings=[], apk_name=name,
                bytes=len(apk), sha256=r.digest(apk), certificate_sha256='cert',
                commit='a' * 40, stable_before='v1.2.3', previous_version='1.2.3.1',
                verified=False)


class FakeGitHub:
    """Can lose a response after a successful mutation, just like a network timeout."""
    def __init__(self, state, lose=None):
        self.state = state
        self.routes = {'api.github.com': 'direct'}
        self.base = 'https://api.github.com/repos/test/host'
        self.release = None
        self.lose = lose
        self.counts = dict(create=0, upload=0, publish=0)

    def by_tag(self, tag):
        return copy.deepcopy(self.release)

    def api(self, path, method='GET', data=None, binary=False):
        if path == '/releases/latest':
            return dict(tag_name='v1.2.3')
        if path == '/releases?per_page=100&page=1':
            return [dict(tag_name='v1.2.3.1', draft=False, published_at='2027-01-01T01:00:00Z')]
        if path.startswith('/contents/app/build.gradle.kts?ref='):
            version = path.split('ref=v')[1]
            text = f'val appVersionName = "{version}"\nval appVersionCode = 100\n'
            return dict(content=base64.b64encode(text.encode()).decode())
        if path == '/releases' and method == 'POST':
            self.counts['create'] += 1
            self.release = dict(data, id=8, assets=[], upload_url='https://uploads.github.com/test{?name}',
                                html_url='https://github.com/test/host/releases/tag/v1.2.3.2', published_at=None)
            self.fail_after('create')
            return copy.deepcopy(self.release)
        if path.startswith('https://uploads.github.com/') and method == 'POST':
            self.counts['upload'] += 1
            asset = dict(id=9, name=self.state['apk_name'], size=len(data), digest='sha256:' + r.digest(data),
                         state='uploaded', browser_download_url='https://github.com/test/host/draft.apk')
            self.release['assets'].append(asset)
            self.fail_after('upload')
            return copy.deepcopy(asset)
        if path == '/releases/8' and method == 'PATCH':
            self.counts['publish'] += 1
            self.release.update(data, published_at='2027-01-02T01:00:00Z')
            self.release['assets'][0]['browser_download_url'] = 'https://github.com/test/host/public.apk'
            self.fail_after('publish')
            return copy.deepcopy(self.release)
        raise AssertionError((path, method))

    def raw(self, url, **kwargs):
        if url == 'https://github.com/test/host/public.apk':
            return (Path(self.state['archive']) / self.state['apk_name']).read_bytes()
        if url == self.base + '/releases/tags/v1.2.3.2':
            return r.json_bytes(self.release)
        stable = dict(tag_name='v1.2.3', prerelease=False, draft=False,
                      assets=[dict(name='old.apk', size=1, browser_download_url='https://github.com/test/host/old.apk')])
        if url == self.base + '/releases?per_page=30':
            return r.json_bytes([stable, self.release])  # Deliberately not in version order.
        if url == self.base + '/releases/latest':
            return r.json_bytes(stable)
        raise AssertionError(url)

    def fail_after(self, operation):
        if self.lose == operation:
            self.lose = None
            raise r.ReleaseError('simulated lost ' + operation + ' response')


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.state = state_fixture(self.directory)
        self.run = r.Run(self.directory / 'state.json', self.state)

    def test_version_bump_uses_numeric_segments_and_channel(self):
        self.assertEqual(r.next_version('1.2.3.9', 'beta'), '1.2.3.10')
        self.assertEqual(r.next_version('1.2.3', 'beta'), '1.2.3.1')
        self.assertEqual(r.next_version('1.2.3.9', 'stable'), '1.2.4')
        for value in ('1.2.3.1', '1.2.3-beta.9', '1.2.3.09.1'):
            with self.subTest(value=value), self.assertRaises(r.ReleaseError):
                r.next_version('1.2.3.9', 'beta', value)

    def test_version_parser_rejects_ambiguous_or_invalid_source(self):
        good = 'val appVersionName = "1.2.3.10"\nval appVersionCode = 100\n'
        self.assertEqual(r.read_version(good), ('1.2.3.10', 100))
        for value in (good + good, good.replace('100', '0'), good.replace('100', '2100000001')):
            with self.assertRaises(r.ReleaseError):
                r.read_version(value)
        updated = r.VERSION_NAME.sub('val appVersionName = "1.2.3.11"', good + '\n// keep blank line\n')
        self.assertIn('\n\n// keep', updated)

    def test_old_tag_format_keeps_the_version_code_floor(self):
        self.assertEqual(r.read_historical_version('android {\n defaultConfig {\n  versionName = "0.1.3"\n  versionCode = 6\n }\n}'), ('0.1.3', 6))
        with self.assertRaises(r.ReleaseError):
            r.read_historical_version('val appVersionName = "0.1.3"\n versionCode = 6\n')

    def test_version_bump_preserves_windows_line_endings(self):
        root = self.directory / 'host'
        build = root / 'app/build.gradle.kts'
        build.parent.mkdir(parents=True)
        before = b'val appVersionName = "0.5.6.10"\r\nval appVersionCode = 105\r\n\r\n// unchanged\r\n'
        build.write_bytes(before)
        self.assertEqual(r.read_version(before.decode()), ('0.5.6.10', 105))
        self.assertEqual(r.read_historical_version(' defaultConfig {\r\n versionName = "0.1.3"\r\n versionCode = 6\r\n }'), ('0.1.3', 6))
        args = argparse.Namespace(channel='stable', version='0.6.0', tv_accepted=True, approve_stable=True)
        with patch.object(r, 'ROOT', root), patch.object(r, 'local_versions', return_value=[('0.5.6.10', 105)]), contextlib.redirect_stdout(io.StringIO()):
            r.bump(None, args)
        self.assertEqual(build.read_bytes(), before.replace(b'0.5.6.10', b'0.6.0').replace(b'105', b'106'))

    def test_stable_requires_both_explicit_acceptance_and_release_instruction(self):
        for accepted, approved in ((False, False), (True, False), (False, True)):
            with self.assertRaises(r.ReleaseError):
                r.stable_gate('stable', accepted, approved)
        r.stable_gate('stable', True, True)
        r.stable_gate('beta')

    def test_artifact_versions_preserve_different_content(self):
        a = r.revision(self.directory, 'result', '.json', b'first')
        self.assertEqual(a, r.revision(self.directory, 'result', '.json', b'first'))
        b = r.revision(self.directory, 'result', '.json', b'second')
        self.assertNotEqual(a, b)
        self.assertEqual(a.read_bytes(), b'first')
        with self.assertRaises(r.ReleaseError):
            r.immutable(a, b'overwrite')

    def test_fingerprint_detects_untracked_inputs_and_deletions(self):
        (self.directory / 'app/src/main').mkdir(parents=True)
        source = self.directory / 'app/src/main/New.java'
        before = r.fingerprint(self.directory)
        source.write_text('class New {}')
        after = r.fingerprint(self.directory)
        self.assertNotEqual(before, after)
        source.unlink()
        self.assertEqual(before, r.fingerprint(self.directory))

    def test_failed_phase_is_recorded_for_resume(self):
        with self.assertRaisesRegex(r.ReleaseError, 'expected'):
            with self.run.phase('upload'):
                raise r.ReleaseError('expected')
        saved = json.loads(self.run.path.read_text(encoding='utf-8'))
        self.assertEqual(saved['timings'][0]['status'], 'failed')
        self.assertGreaterEqual(saved['timings'][0]['seconds'], 0)
        self.assertTrue(list(self.run.archive.glob('release-record-v*.json')))

    def test_zero_tests_and_failed_tests_cannot_pass(self):
        xml = self.directory / 'TEST-fixture.xml'
        for tests, failures, errors in ((0, 0, 0), (20, 1, 0), (20, 0, 1)):
            xml.write_text(f'<testsuite tests="{tests}" failures="{failures}" errors="{errors}"/>')
            with self.assertRaises(r.ReleaseError):
                r.report_tests(self.directory)
        xml.write_text('<testsuite tests="20" failures="0" errors="0" skipped="1"/>')
        self.assertEqual(r.report_tests(self.directory)['tests'], 20)

    def test_remote_asset_must_match_size_digest_and_upload_state(self):
        asset = dict(size=self.state['bytes'], digest='sha256:' + self.state['sha256'], state='uploaded')
        r.check_asset(asset, self.state)
        for bad in (dict(asset, size=0), dict(asset, digest=None), dict(asset, state='starter')):
            with self.assertRaises(r.ReleaseError):
                r.check_asset(bad, self.state)

    def test_pre_staged_files_prevent_automatic_commit(self):
        with patch.object(r, 'git', return_value='other-file.java') as call:
            with self.assertRaises(r.ReleaseError):
                r.commit_scope(self.run, ['app/build.gradle.kts'], 'Release')
            self.assertEqual(call.call_count, 1)

    def test_publish_resumes_after_each_lost_mutation_response(self):
        for operation in ('create', 'upload', 'publish'):
            with self.subTest(operation=operation):
                client = FakeGitHub(self.state, lose=operation)
                args = argparse.Namespace(files=None, message=None, network='auto')
                config = argparse.Namespace(values=dict(branch='main', proxy='http://proxy'))
                def fake_git(*args):
                    if args == ('branch', '--show-current'):
                        return 'main'
                    if args == ('rev-parse', 'HEAD') or args[0] == 'rev-parse':
                        return 'a' * 40
                    if args[:2] == ('tag', '--list'):
                        return 'v1.2.3.2'
                    if 'ls-remote' in args:
                        return 'a' * 40 + '\trefs/tags/v1.2.3.2^{}'
                    return ''
                with patch.object(r, 'validate_local'), patch.object(r, 'baseline'), \
                        patch.object(r, 'git', side_effect=fake_git), patch.object(r, 'verify') as verify, \
                        patch.object(r, 'writeback'), patch.object(r, 'render'):
                    with self.assertRaises(r.ReleaseError):
                        r.publish(self.run, config, args, client)
                    verify.assert_not_called()
                    r.publish(self.run, config, args, client)
                    verify.assert_called_once()
                self.assertEqual(client.counts, dict(create=1, upload=1, publish=1))
                self.assertFalse(client.release['draft'])

    def test_public_release_with_conflicting_notes_is_never_modified(self):
        client = FakeGitHub(self.state)
        client.release = dict(body='someone else', draft=False, prerelease=True)
        args = argparse.Namespace(files=None, message=None, network='auto')
        config = argparse.Namespace(values=dict(branch='main', proxy='http://proxy'))
        with patch.object(r, 'validate_local'), patch.object(r, 'baseline'), patch.object(r, 'git', return_value='main'):
            with self.assertRaisesRegex(r.ReleaseError, 'different release notes'):
                r.publish(self.run, config, args, client)
        self.assertEqual(sum(client.counts.values()), 0)

    def test_baseline_uses_numeric_version_and_live_version_code(self):
        rows = [dict(tag_name='v1.2.3.9', draft=False, published_at='2027-01-01T01:00:00Z'),
                dict(tag_name='v1.2.3.10', draft=False, published_at='2027-01-01T00:00:00Z')]
        class BaselineClient:
            def api(self, path):
                if path == '/releases/latest':
                    return dict(tag_name='v1.2.3')
                if path == '/releases?per_page=100&page=1':
                    return rows
                version = path.split('ref=v')[1]
                text = f'val appVersionName = "{version}"\nval appVersionCode = 110\n'
                return dict(content=base64.b64encode(text.encode()).decode())
        with self.assertRaisesRegex(r.ReleaseError, 'versionCode'):
            r.baseline(BaselineClient(), self.state)
        self.state.update(version='1.2.3.11', version_code=111)
        r.baseline(BaselineClient(), self.state)
        self.assertEqual(self.state['previous_version'], '1.2.3.10')

    def test_credentials_are_loaded_once_without_printing_them(self):
        completed = subprocess.CompletedProcess([], 0, stdout='username=test\npassword=fixture-token\n')
        with patch.dict('os.environ', {}, clear=True), patch.object(r.subprocess, 'run', return_value=completed) as lookup:
            client = r.GitHub('test/host', 'http://proxy')
            self.assertEqual(client.credential(), 'fixture-token')
            self.assertEqual(client.credential(), 'fixture-token')
            self.assertEqual(lookup.call_count, 1)

    def test_mutation_is_never_repeated_after_network_error(self):
        opener = unittest.mock.Mock()
        opener.open.side_effect = OSError('network lost')
        with patch.object(r.urllib.request, 'build_opener', return_value=opener):
            client = r.GitHub('test/host', 'http://proxy')
            client._token = 'fixture-token'
            with self.assertRaises(r.ReleaseError):
                client.api('/releases', 'POST', {})
        self.assertEqual(opener.open.call_count, 1)

    def test_missing_published_tag_still_recovers_an_existing_draft(self):
        draft = dict(tag_name='v1.2.3.2', draft=True, id=8)
        client = r.GitHub('test/host', 'http://proxy')
        def api(path, *args, **kwargs):
            if '/releases/tags/' in path:
                raise FileNotFoundError(path)
            return [draft]
        with patch.object(client, 'api', side_effect=api) as calls:
            self.assertEqual(client.by_tag('v1.2.3.2'), draft)
            self.assertEqual(client.by_tag('v1.2.3.2'), draft)
        self.assertEqual(calls.call_count, 3)  # Two tag reads, one shared authenticated listing.

    def test_redirect_drops_credentials_on_another_host(self):
        request = urllib.request.Request('https://api.github.com/a', headers={'Authorization': 'Bearer test'})
        redirected = r.SafeRedirect().redirect_request(request, None, 302, 'Found', {}, 'https://example.test/a')
        self.assertIsNone(redirected.get_header('Authorization'))
        with self.assertRaises(r.ReleaseError):
            r.SafeRedirect().redirect_request(request, None, 302, 'Found', {}, 'http://api.github.com/a')

    def test_managed_writeback_is_idempotent_and_preserves_manual_history(self):
        self.state.update(verified=True, public_sha256=self.state['sha256'],
                          journal='Journals/开发日志/2027-01-02.md', release_url='https://github.com/test/host/releases/tag/v1.2.3.2')
        pages = {
            Path('01-最新指导/01-当前版本.md'): '---\ntitle: 旧标题\n---\n\n# 原版本\n\n人工历史内容\n',
            Path('00-总览.md'): '# 总览\n\n保留导航\n\n## 最近更新\n\n旧更新\n',
            r.TECH / 'E-08-更新与发布方案.md': '# E-08\n\n## 八、已发布记录\n\n| 版本 | code |\n| --- | --- |\n\n## 九、待办\n保留待办\n',
            Path(self.state['journal']): '# 日志\n\n人工日志\n',
        }
        updated = r.wiki_updates(self.state, pages)
        self.assertEqual(updated, r.wiki_updates(self.state, updated))
        self.assertIn('人工历史内容', updated[Path('01-最新指导/01-当前版本.md')])
        self.assertIn('保留待办', updated[r.TECH / 'E-08-更新与发布方案.md'])
        self.assertIn('人工日志', updated[Path(self.state['journal'])])
        self.assertEqual(updated[r.TECH / 'E-08-更新与发布方案.md'].count('| 1.2.3.2 |'), 1)
        self.state['sha256'] = 'conflicting'
        self.state['public_sha256'] = 'conflicting'
        with self.assertRaises(r.ReleaseError):
            r.wiki_updates(self.state, updated)

    def test_unverified_release_cannot_rewrite_knowledge_base(self):
        with self.assertRaises(r.ReleaseError):
            r.wiki_updates(self.state, {})


class ProductionParserTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.temp.cleanup)
        cls.directory = Path(cls.temp.name)
        config = r.Config()
        cls.env, cls.java, *_ = config.environment()
        source = r.ROOT / 'app/src/main/java/tv/wanban/service/update'
        files = [source / (name + '.java') for name in ('GitHubUpdater', 'ReleaseInfo', 'UpdateChannel')]
        r.command([cls.java / 'bin/javac.exe', '-encoding', 'UTF-8', '-d', cls.directory,
                   *files, r.ROOT / 'tools/release/VerifyUpdate.java'], env=cls.env)

    def run_parser(self, beta_version='1.2.3.10', stable_version='1.2.3', size=42, previous='1.2.3.9', order=True):
        def release(version, pre):
            return dict(tag_name='v' + version, draft=False, prerelease=pre, published_at='2027-01-02T00:00:00Z',
                        assets=[dict(name='host.apk', browser_download_url='https://example.test/host.apk', size=size)])
        stable = release(stable_version, False)
        beta = release(beta_version, True)
        rows = [stable, beta] if order else [beta, stable]
        feed = self.directory / 'feed.json'
        latest = self.directory / 'latest.json'
        feed.write_text(json.dumps(rows), encoding='utf-8')
        latest.write_text(json.dumps(stable), encoding='utf-8')
        return r.command([self.java / 'bin/java.exe', '-cp', self.directory, 'VerifyUpdate', feed, latest,
                          '1.2.3.10', previous, '1.2.3', '42', 'https://example.test/host.apk', 'true'], env=self.env)

    def test_production_parser_selects_numeric_maximum_regardless_of_list_order(self):
        for order in (True, False):
            self.assertIn('PASS:', self.run_parser(order=order))

    def test_production_parser_rejects_wrong_channel_size_and_non_upgrade(self):
        for params in (dict(stable_version='1.2.4'), dict(size=41), dict(previous='1.2.3.10'), dict(beta_version='1.2.3.9')):
            with self.subTest(params=params), self.assertRaises(r.ReleaseError):
                self.run_parser(**params)


class PreparationIntegrationTest(unittest.TestCase):
    def test_local_prepare_resume_publish_verify_and_writeback_with_fake_transport(self):
        """Real parser/JAR/archive/KB handling, fake Gradle/APK/Git/HTTP only."""
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            real_root = r.ROOT
            env, java, sdk, build_tools, _ = r.Config().environment()
            config = unittest.mock.Mock()
            config.values = dict(repo='test/host', branch='main', proxy='http://proxy', certificate_sha256='cert')
            archive_root = root / 'official'
            archive_root.mkdir()
            wiki = root / 'wiki'
            def config_path(key):
                return archive_root if key == 'archive_root' else wiki
            config.path.side_effect = config_path
            executable = root / 'fake-gradle.bat'
            config.environment.return_value = (env, java, sdk, build_tools, executable)
            build = root / 'app/build.gradle.kts'
            build.parent.mkdir(parents=True)
            build.write_text('val appVersionName = "1.2.3.2"\nval appVersionCode = 102\n', encoding='utf-8')
            for name in ('GitHubUpdater', 'ReleaseInfo', 'UpdateChannel'):
                relative = Path('app/src/main/java/tv/wanban/service/update') / (name + '.java')
                (root / relative).parent.mkdir(parents=True, exist_ok=True)
                (root / relative).write_bytes((real_root / relative).read_bytes())
            (root / 'tools/release').mkdir(parents=True)
            (root / 'tools/release/VerifyUpdate.java').write_bytes((real_root / 'tools/release/VerifyUpdate.java').read_bytes())
            notes = root / 'changes.md'
            notes.write_text('### 修复\n- 修复导航', encoding='utf-8')
            args = argparse.Namespace(notes=str(notes), pending=['真实设备待验'], state=None, resume=False,
                                      online=False, tv_accepted=False, approve_stable=False)
            counts = dict(tests=0, build=0)
            real_command = r.command
            def fake_command(argv, **kwargs):
                if argv[0] == executable:
                    Path(kwargs['log']).write_text('BUILD SUCCESSFUL\n')
                    if 'testDebugUnitTest' in argv:
                        counts['tests'] += 1
                        directory = root / 'app/build/test-results/testDebugUnitTest'
                        directory.mkdir(parents=True, exist_ok=True)
                        (directory / 'TEST-all.xml').write_text('<testsuite tests="20" failures="0" errors="0" skipped="0"/>')
                    else:
                        counts['build'] += 1
                        apk = root / 'app/build/outputs/apk/release/WanbanTV-arm64-v1.2.3.2-release.apk'
                        apk.parent.mkdir(parents=True, exist_ok=True)
                        with zipfile.ZipFile(apk, 'w') as output:
                            output.write(root / 'app/src/main/assets/release-notes/current-version.txt',
                                         'assets/release-notes/current-version.txt')
                        lint = root / 'app/build/reports/lint-results-release.xml'
                        lint.parent.mkdir(parents=True, exist_ok=True)
                        lint.write_text('<issues><issue severity="Warning"/></issues>')
                    return ''
                if Path(argv[0]).name == 'aapt.exe':
                    return "package: name='tv.wanban.arcade' versionCode='102' versionName='1.2.3.2'\nnative-code: 'arm64-v8a'"
                if Path(argv[0]).name == 'apksigner.bat':
                    return ('Signer #1 certificate SHA-256 digest: cert\n'
                            'Verified using v1 scheme (JAR signing): true\n'
                            'Verified using v2 scheme (APK Signature Scheme v2): true\n')
                return real_command(argv, **kwargs)
            # The real APK certificate parser accepts hexadecimal digests.
            config.values['certificate_sha256'] = 'ce'
            original_fake = fake_command
            def commands(argv, **kwargs):
                return original_fake(argv, **kwargs).replace('digest: cert', 'digest: ce')
            def fake_git(*argv):
                if argv == ('branch', '--show-current'):
                    return 'main'
                if argv[0] == 'rev-parse':
                    return 'a' * 40
                if 'ls-remote' in argv:
                    return 'a' * 40 + '\trefs/tags/v1.2.3.2^{}'
                return ''
            with patch.object(r, 'ROOT', root), patch.object(r, 'tool_fingerprint', return_value='tool'), \
                    patch.object(r, 'command', side_effect=commands), patch.object(r, 'git', side_effect=fake_git), \
                    contextlib.redirect_stdout(io.StringIO()):
                run = r.prepare(config, args)
                self.assertTrue(run.state['prepared'])
                self.assertFalse(run.state.get('verified', False))
                self.assertEqual(r.Run.load().path, run.path)
                args.resume = True
                resumed = r.prepare(config, args)
                self.assertEqual(counts, dict(tests=1, build=1))
                self.assertEqual(run.path, resumed.path)
                for relative, text in {
                    Path('01-最新指导/01-当前版本.md'): '# 当前版本\n\n保留人工记录\n',
                    Path('00-总览.md'): '# 总览\n\n## 最近更新\n\n旧更新\n',
                    r.TECH / 'E-08-更新与发布方案.md': '# E-08\n\n## 八、已发布记录\n\n| 版本 | code |\n| --- | --- |\n\n## 九、待办\n',
                }.items():
                    (wiki / relative).parent.mkdir(parents=True, exist_ok=True)
                    (wiki / relative).write_text(text, encoding='utf-8')
                client = FakeGitHub(run.state)
                publish_args = argparse.Namespace(files=None, message=None, network='auto')
                r.publish(run, config, publish_args, client)
                self.assertTrue(run.state['verified'])
                self.assertTrue(run.state['kb_written'])
                before = {p: p.read_bytes() for p in wiki.rglob('*.md')}
                r.publish(run, config, publish_args, client)
                self.assertEqual(before, {p: p.read_bytes() for p in wiki.rglob('*.md')})
                self.assertEqual(client.counts, dict(create=1, upload=1, publish=1))
                # A source edit invalidates a resumed build rather than reusing old green results.
                build.write_text(build.read_text() + '// changed\n')
                with self.assertRaisesRegex(r.ReleaseError, 'Source changed'):
                    r.prepare(config, args)


if __name__ == '__main__':
    unittest.main()
