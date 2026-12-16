import subprocess, unittest
from unittest.mock import Mock
from pathlib import Path
from install_recovery import ensure_apk, installed_hash, diagnostics

PKG='com.diegoluan.stackfactory'
GOOD='a'*64; OLD='b'*64; APK='/data/app/base.apk'
class RecoveryTests(unittest.TestCase):
    def device(self, before=OLD, after=GOOD, response='Success\n', error=None):
        def run(label,*args,timeout):
            if args==('get-state',): return 'device\n'
            if 'getprop sys.boot_completed' in args: return '1\n'
            value=before if '_before_' in label else after
            if args[:3]==('shell','pm','list'): return 'package:'+PKG+'\n' if value else ''
            if args[:3]==('shell','pm','path'): return 'package:'+APK+'\n'
            if args[:1]==('shell',) and args[1].startswith('sha256sum '): return value+'  '+APK+'\n'
            if args[:3]==('shell','am','force-stop'): return ''
            if args[:1]==('install',):
                if error: raise error
                return response
            raise AssertionError(args)
        return Mock(side_effect=run)
    def run_install(self,dev): return ensure_apk(dev,PKG,Path('a.apk'),GOOD)
    def installs(self,dev): return [c for c in dev.call_args_list if c.args[1]=='install']
    def test_reuse(self):
        d=self.device(before=GOOD);self.assertEqual(self.run_install(d),'REUSED_HASH_VERIFIED');self.assertEqual(self.installs(d),[])
    def test_install(self):
        d=self.device();self.assertEqual(self.run_install(d),'INSTALLED_HASH_VERIFIED');self.assertEqual(self.installs(d)[0].args[2:4],('--no-streaming','-r'))
    def test_missing(self): self.assertEqual(self.run_install(self.device(before=None)),'INSTALLED_HASH_VERIFIED')
    def test_timeout_committed(self):
        d=self.device(error=subprocess.TimeoutExpired('adb',300));self.assertEqual(self.run_install(d),'TIMEOUT_BUT_HASH_VERIFIED');self.assertEqual(len(self.installs(d)),1)
    def test_timeout_not_committed(self):
        d=self.device(after=OLD,error=subprocess.TimeoutExpired('adb',300));self.assertRaises(RuntimeError,self.run_install,d);self.assertEqual(len(self.installs(d)),1)
    def test_failed(self): self.assertRaises(RuntimeError,self.run_install,self.device(response='Failure\n'))
    def test_hash_mismatch(self): self.assertRaises(RuntimeError,self.run_install,self.device(after=OLD))
    def test_bad_hash(self):
        d=self.device();self.assertRaises(ValueError,ensure_apk,d,PKG,Path('a.apk'),'bad');d.assert_not_called()
    def test_offline(self):
        d=Mock(return_value='offline');self.assertRaises(RuntimeError,self.run_install,d);self.assertEqual(self.installs(d),[])
    def test_split_rejected(self):
        d=Mock(side_effect=['package:'+PKG,'package:/base.apk\npackage:/split.apk']);self.assertRaises(RuntimeError,installed_hash,d,'label',PKG)
    def test_pm_output_rejected(self): self.assertRaises(RuntimeError,installed_hash,Mock(return_value='Error: busy'),'label',PKG)
    def test_diagnostics_read_only(self):
        d=Mock(side_effect=RuntimeError('unavailable'));diagnostics(d);self.assertEqual(d.call_count,5);self.assertTrue(all(c.kwargs['timeout']==20 for c in d.call_args_list))
