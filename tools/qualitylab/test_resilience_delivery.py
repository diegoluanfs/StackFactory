import json, tempfile, unittest, subprocess
from pathlib import Path
from unittest.mock import patch
import finalizar as f
import validate as v
KIT=Path(__file__).resolve().parent
class ResilienceDelivery(unittest.TestCase):
    def test_manifest_chain(self):
        m=json.loads((KIT/'resilience-manifest.json').read_text())
        self.assertEqual(len(m['expected']),359);self.assertEqual(len(m['changes']),9)
        self.assertEqual(len(set(m['expected'])|set(m['changes'])),364)
        for n,c in m['changes'].items():
            self.assertEqual(c['before'],m['expected'].get(n,[]));self.assertEqual(c['after'],v.digest((KIT/'payload'/n).read_bytes()))
            for name in ('manifest.json','auto-manifest.json'):
                self.assertEqual(json.loads((KIT/name).read_text())['expected'][n],[c['after']])
    def test_jvm_pass(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'app/build/test-results/testDebugUnitTest/TEST-com.diegoluan.lumis.ProfileResilienceTest.xml';p.parent.mkdir(parents=True);p.write_text('<testsuite tests="15" failures="0" errors="0" skipped="0"/>')
            self.assertEqual(f.jvm_evidence(Path(d)),{'status':'PASSED','count':15})
    def test_jvm_reject_partial(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'app/build/test-results/testDebugUnitTest/TEST-com.diegoluan.lumis.ProfileResilienceTest.xml';p.parent.mkdir(parents=True)
            for body in ('<testsuite tests="14"/>','<testsuite tests="15" skipped="1"/>','<testsuite tests="15" failures="1"/>'):
                p.write_text(body)
                with self.assertRaises(RuntimeError):f.jvm_evidence(Path(d))
    def test_adb_healthy(self):
        with patch('finalizar.v.find_adb',return_value='adb'),patch('finalizar.v.run_logged',side_effect=['1\n','1\n','package:android\n']) as runner:
            self.assertEqual(f.check_emulator(KIT,KIT,'emulator-5554'),'HEALTHY');self.assertEqual(runner.call_count,3)
    def test_adb_retry_scoped(self):
        err=subprocess.TimeoutExpired('adb',25)
        with patch('finalizar.v.find_adb',return_value='adb'),patch('finalizar.time.sleep'),patch('finalizar.v.run_logged',side_effect=['1','1',err,'reconnecting','1','1','package:android']) as runner:
            self.assertEqual(f.check_emulator(KIT,KIT,'emulator-5554'),'RECOVERED')
            self.assertEqual(runner.call_args_list[3].args[0],['adb','-s','emulator-5554','reconnect'])
    def test_adb_not_recovered(self):
        with patch('finalizar.v.find_adb',return_value='adb'),patch('finalizar.time.sleep'),patch('finalizar.v.run_logged',side_effect=subprocess.TimeoutExpired('adb',15)):
            with self.assertRaisesRegex(RuntimeError,'Cold Boot Now'):f.check_emulator(KIT,KIT,'emulator-5554')
    def test_physical_denied(self):
        with patch('finalizar.v.find_adb') as adb:
            with self.assertRaises(RuntimeError):f.check_emulator(KIT,KIT,'phone')
            adb.assert_not_called()
    def test_no_production_calls_in_debug(self):
        p=next((KIT/'payload').rglob('ResilientProfile.kt')).read_text();self.assertLess(p.index('if (uid == null || debug)'),p.index('client.join()'))
        for name in ('client.equip(', 'client.verifyPurchase(', 'client.requestDeletion('):self.assertNotIn(name,p)
    def test_jvm_before_adb(self):
        s=(KIT/'finalizar.py').read_text();self.assertLess(s.index("result['lumisJvm']=jvm_evidence(root)"),s.index("result['adbHealth']=check_emulator"))
    def test_wallet_consistency(self):
        a=next((KIT/'payload').rglob('MainActivity.kt')).read_text();b=next((KIT/'payload').rglob('PlayerProgressCloud.kt')).read_text()
        self.assertIn('LumisIsolation.localWallet(signedUid)',a);self.assertIn('LumisIsolation.localWallet(uid)',b);self.assertIn('key(stackAuthController.user?.uid)',a)
