from pathlib import Path
import tempfile, json, os, unittest, socket
from unittest.mock import patch, Mock
import account_lab as a
import validate as v

KIT=Path(__file__).resolve().parent

def write_evidence(log, method, actual=None, suffix=''):
    identity = actual or method
    part=log.with_name('auth_instrument_'+method+'.txt')
    part.write_text(
        f'INSTRUMENTATION_STATUS: class={a.AUTH_TEST}\nINSTRUMENTATION_STATUS: test={identity}\n'
        'INSTRUMENTATION_STATUS_CODE: 1\n'
        f'INSTRUMENTATION_STATUS: class={a.AUTH_TEST}\nINSTRUMENTATION_STATUS: test={identity}\n'
        'INSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n'+suffix,
        encoding='utf-8')

class AuthRunnerTests(unittest.TestCase):
    def test_demo_only_config(self):
        self.assertEqual(a.PROJECT,'demo-stackfactory-account')
        self.assertEqual(a.config()['emulators']['auth'],{'host':'127.0.0.1','port':19099})
        self.assertEqual(set(a.config()['emulators']),{'auth','ui','singleProjectMode'})
    def test_reverse_parser(self):
        self.assertEqual(a.reverse_entries('emulator-5554 tcp:19099 tcp:19099\n'),[('tcp:19099','tcp:19099')])
        self.assertEqual(a.reverse_entries(''),[])
    def test_port_in_use(self):
        with socket.socket() as sock:
            sock.bind(('127.0.0.1',0)); sock.listen()
            with self.assertRaises(RuntimeError): a.assert_port_free(sock.getsockname()[1])
    def test_port_free(self):
        with socket.socket() as sock: sock.bind(('127.0.0.1',0)); port=sock.getsockname()[1]
        a.assert_port_free(port)
    def test_missing_cli(self):
        with tempfile.TemporaryDirectory() as d,patch('account_lab.shutil.which',side_effect=lambda n: 'node' if n=='node' else None),patch.dict(os.environ,{'APPDATA':d}):
            with self.assertRaisesRegex(RuntimeError,'Firebase CLI not found'):a.firebase_command(Path(d))
    def test_detect_local_cli(self):
        with tempfile.TemporaryDirectory() as d,patch('account_lab.shutil.which',return_value='node'):
            path=Path(d)/'node_modules/firebase-tools/lib/bin/firebase.js';path.parent.mkdir(parents=True);path.touch()
            self.assertEqual(a.firebase_command(Path(d)),['node',str(path.resolve())])
    def test_physical_rejected_before_any_command(self):
        dev=Mock()
        with self.assertRaises(RuntimeError): a.run_auth_lab(KIT,KIT,'adb','phone',dev)
        dev.assert_not_called()
    def test_existing_reverse_not_overwritten(self):
        dev=Mock(return_value='emulator-5554 tcp:19099 tcp:12345')
        with patch('account_lab.firebase_command',return_value=['node','cli.js']),patch('account_lab.assert_port_free'):
            with self.assertRaisesRegex(RuntimeError,'Existing ADB'): a.run_auth_lab(KIT,KIT,'adb','emulator-5554',dev)
        dev.assert_called_once_with('auth_reverse_before','reverse','--list')
    def test_cleanup_on_unconfirmed_create(self):
        dev=Mock(side_effect=['','','','',''])
        with patch('account_lab.firebase_command',return_value=['node','cli.js']),patch('account_lab.assert_port_free'):
            with self.assertRaises(RuntimeError): a.run_auth_lab(KIT,KIT,'adb','emulator-5554',dev)
        self.assertTrue(any(c.args[0]=='auth_reverse_cleanup_check' for c in dev.call_args_list))
    def test_success_requires_instrument_evidence_and_cleans_owned_mapping(self):
        endpoint='emulator-5554 tcp:19099 tcp:19099'
        dev=Mock(side_effect=['','',endpoint,'',endpoint,'',''])
        with tempfile.TemporaryDirectory() as d:
            root=Path(d); proc=Mock();proc.wait.return_value=0
            def start(args,**kw):
                self.assertIn('demo-stackfactory-account',args);self.assertEqual(kw['env']['SF_ACCOUNT_SERIAL'],'emulator-5554')
                log=Path(kw['env']['SF_ACCOUNT_LOG']);log.write_text('combined')
                for method in a.AUTH_METHODS: write_evidence(log, method)
                return proc
            with patch('account_lab.firebase_command',return_value=['node','cli.js']),patch('account_lab.assert_port_free'),patch('account_lab.subprocess.Popen',side_effect=start):
                result=a.run_auth_lab(root,root,'adb','emulator-5554',dev)
            self.assertEqual(result['count'],3);self.assertEqual(result['status'],'PASSED');self.assertEqual(result['realGoogleOAuth'],'NOT_RUN')
            self.assertTrue(any(c.args[0]=='auth_reverse_remove' for c in dev.call_args_list))
    def test_ambiguous_mapping_not_removed(self):
        dev=Mock(side_effect=['',RuntimeError('timeout'),'emulator-5554 tcp:19099 tcp:19099'])
        with patch('account_lab.firebase_command',return_value=['node','cli.js']),patch('account_lab.assert_port_free'):
            with self.assertRaisesRegex(RuntimeError,'ambiguous'):a.run_auth_lab(KIT,KIT,'adb','emulator-5554',dev)
        self.assertFalse(any(c.args[0]=='auth_reverse_remove' for c in dev.call_args_list))
    def test_child_uses_only_test_class(self):
        self.assertIn(a.AUTH_TEST,a.CHILD);self.assertIn('demo-only',a.CHILD);self.assertNotIn('pm clear',a.CHILD)
    def test_failed_instrument_not_passed(self):
        with self.assertRaises(RuntimeError):v.verify_instrument('OK (0 tests)\nINSTRUMENTATION_CODE: -1',3)


    def test_three_fresh_processes_and_named_evidence(self):
        import subprocess, sys
        with tempfile.TemporaryDirectory() as d:
            log=Path(d)/'auth_instrument.txt'
            commands=[]
            def fake_run(cmd, **kwargs):
                commands.append(cmd)
                if 'instrument' in cmd:
                    name=cmd[cmd.index('class')+1].split('#')[1]
                    kwargs['stdout'].write((
                        f'INSTRUMENTATION_STATUS: class={a.AUTH_TEST}\nINSTRUMENTATION_STATUS: test={name}\n'
                        'INSTRUMENTATION_STATUS_CODE: 1\n'
                        f'INSTRUMENTATION_STATUS: class={a.AUTH_TEST}\nINSTRUMENTATION_STATUS: test={name}\n'
                        'INSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n'
                    ).encode())
                return subprocess.CompletedProcess(cmd,0)
            env={'SF_ACCOUNT_ADB':'adb','SF_ACCOUNT_SERIAL':'emulator-5554','SF_ACCOUNT_LOG':str(log)}
            with patch.dict(os.environ,env),patch('subprocess.run',side_effect=fake_run):
                with self.assertRaises(SystemExit) as cm: exec(compile(a.CHILD,'auth_child.py','exec'),{})
            self.assertEqual(cm.exception.code,0)
            self.assertEqual(len(commands),6)
            for i,method in enumerate(a.AUTH_METHODS):
                self.assertEqual(commands[2*i][-4:],['shell','am','force-stop',v.PACKAGE])
                self.assertIn(a.AUTH_TEST+'#'+method,commands[2*i+1])
                self.assertIn('demo-only',commands[2*i+1])
            a.verify_auth_runs(log)
    def test_missing_or_wrong_or_failed_scenario_blocks(self):
        with tempfile.TemporaryDirectory() as d:
            log=Path(d)/'auth_instrument.txt'
            for method in a.AUTH_METHODS[:-1]: write_evidence(log,method)
            with self.assertRaisesRegex(RuntimeError,'Missing auth scenario'): a.verify_auth_runs(log)
            last=a.AUTH_METHODS[-1]
            write_evidence(log,last,actual=a.AUTH_METHODS[0])
            with self.assertRaisesRegex(RuntimeError,'Wrong auth scenario'): a.verify_auth_runs(log)
            write_evidence(log,last,suffix='AUTH_RUN_ERROR: timeout\n')
            with self.assertRaisesRegex(RuntimeError,'ADB failed'): a.verify_auth_runs(log)
            write_evidence(log,last)
            a.verify_auth_runs(log)

class AccountDeliveryTests(unittest.TestCase):
    def test_manifest_preserves_all_old_hashes(self):
        m=json.loads((KIT/'account-manifest.json').read_text());self.assertEqual(len(m['expected']),356)
        self.assertEqual(len(m['changes']),7);self.assertEqual(len(set(m['expected'])|set(m['changes'])),359)
        for n,c in m['changes'].items():
            self.assertEqual(c['before'],m['expected'].get(n,[]));self.assertEqual(c['after'],v.digest((KIT/'account-baseline'/n).read_bytes()))
        for name in ('manifest.json','auto-manifest.json'):
            child=json.loads((KIT/name).read_text());
            for n,c in m['changes'].items():
                res=json.loads((KIT/'resilience-manifest.json').read_text());self.assertEqual(child['expected'][n],[res['changes'].get(n,c)['after']])
    def test_auth_test_code_only_in_androidtest(self):
        test=(KIT/'payload/app/src/androidTest/java/com/diegoluan/stackfactory/auth/AccountFirebaseEmulatorTest.kt').read_text()
        for phrase in ['demo-stackfactory-account','useEmulator("127.0.0.1", 19099)','mockGoogle','currentUser == null','FirebaseAuth.getInstance(app)']:
            self.assertIn(phrase,test)
        for p in (KIT/'payload/app/src/main').rglob('*.kt'):
            self.assertNotIn('fake-api-key',p.read_text());self.assertNotIn('demo-stackfactory-account',p.read_text())
    def test_real_session_ops_reused(self):
        s=(KIT/'payload/app/src/main/java/com/diegoluan/stackfactory/auth/StackAuthController.kt').read_text()
        for phrase in ['StackAuthSession.guest(service)','StackAuthSession.authenticate(service, googleCredential)','StackAuthSession.enterExisting(service, credential)','auth?.let(StackAuthSession::logout)','existing.linkWithCredential(credential)']: self.assertIn(phrase,s)
    def test_gate_requires_new_suites(self):
        s=(KIT/'finalizar.py').read_text();self.assertIn("aw.get('localCount')!=21",s);self.assertIn("aw['auth'].get('count')!=3",s)
        self.assertLess(s.index("raise RuntimeError('Account/wallet gates incomplete')"),s.index("run_child('auto_benchmark.py'"))
    def test_suite_counts(self):
        s=(KIT/'benchmark.py').read_text();self.assertIn("('wallet_transactions','avatar.AvatarEconomyTest',3)",s);self.assertIn("('wallet_collections','avatar.AvatarCollectionsEconomyTest',5)",s)
        self.assertIn('run_auth_lab(root,folder,adb,a.serial,dev)',s)
if __name__=='__main__':unittest.main()
