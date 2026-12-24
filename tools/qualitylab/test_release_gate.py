import json
import struct
import tempfile
import unittest
import zlib
from pathlib import Path
from unittest.mock import Mock, patch
import release_gate as g
import account_lab as a


def png(w=512,h=512,color=6):
    def chunk(kind, payload):
        return struct.pack('>I',len(payload))+kind+payload+struct.pack('>I',zlib.crc32(kind+payload)&0xffffffff)
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w,h,8,color,0,0,0))+chunk(b'IDAT',zlib.compress(b'\0'))+chunk(b'IEND',b'')


class ReleaseGateTests(unittest.TestCase):
    def test_png_structure(self):
        self.assertEqual(g.png_info(png())['width'],512)
        self.assertEqual(g.png_info(png(color=2))['color_type'],2)

    def test_png_truncated_or_modified_rejected(self):
        for bad in (png()[:-2], b'bad', png()+b'extra', png()[:40]+b'Z'+png()[41:]):
            with self.subTest(size=len(bad)), self.assertRaises(ValueError):
                g.png_info(bad)

    def test_listing_limits(self):
        self.assertEqual(g.listing_fields('# Nome\nStackFactory\n# Curta\nPrecisao\n# Completa\nTeste')['short_chars'],8)
        with self.assertRaises(ValueError):
            g.listing_fields('# Nome\nStackFactory\n# Curta\n'+'a'*81+'\n# Completa\nTeste')

    def test_feature_graphic_and_icon_checks(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            icon=root/'app/src/main/ic_launcher-playstore.png';icon.parent.mkdir(parents=True);icon.write_bytes(png())
            for locale in ('pt-BR','en-US'):
                p=root/'tools/qualitylab/store'/locale;p.mkdir(parents=True)
                (p/'feature-graphic.png').write_bytes(png(1024,500,2))
                (p/'listing.md').write_text('# Nome\nStackFactory\n# Curta\nPrecisao\n# Completa\nTeste')
            self.assertEqual(g.store_audit(root)['status'],'TECHNICAL_CHECKS_PASSED')
            (p/'feature-graphic.png').write_bytes(png(1024,500,6))
            with self.assertRaises(ValueError):g.store_audit(root)

    def test_live_callbacks_not_counted_without_matching_tags(self):
        log='I StackTelemetry: analytics_collection_enabled=true\nD Other: banner | loaded\nD StackFactoryAds: rewarded | loaded\nD StackTelemetry: analytics_event=sf_game_started'
        result=g.online_markers(log)
        self.assertTrue(result['analytics_enable_requested'])
        self.assertTrue(result['demo_rewarded_loaded'])
        self.assertFalse(result['demo_banner_loaded'])
        self.assertFalse(result['game_finished_logged'])

    def test_instrumentation_exact_method(self):
        cls='example.Test';method='example'
        evidence=f'INSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\nINSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\nINSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n'
        g.exact_instrument(evidence,cls,method)
        with self.assertRaises(RuntimeError):g.exact_instrument(evidence,cls,'wrong')

    def test_existing_auth_scenarios_kept_and_email_added(self):
        self.assertEqual(len(a.AUTH_METHODS),3)
        self.assertEqual(len(a.RELEASE_AUTH_METHODS),5)
        self.assertIn('registeredEmailCanReloginAndGuestCannotPlay',a.RELEASE_AUTH_METHODS)
        self.assertIn('duplicateEmailDoesNotReplaceExistingAccount',a.RELEASE_AUTH_METHODS)
        with self.assertRaises(ValueError):a.run_auth_lab(None,None,None,None,None,methods=('arbitrary',))

    def test_release_auth_evidence_requires_both_email_scenarios(self):
        from test_account_lab import write_evidence
        with tempfile.TemporaryDirectory() as d:
            log=Path(d)/'auth_instrument.txt'
            for method in a.AUTH_METHODS: write_evidence(log,method)
            with self.assertRaisesRegex(RuntimeError,'Missing auth scenario'):
                a.verify_auth_runs(log,a.RELEASE_AUTH_METHODS)
            for method in a.RELEASE_AUTH_METHODS[3:]: write_evidence(log,method)
            a.verify_auth_runs(log,a.RELEASE_AUTH_METHODS)

    def test_restore_on_failure_and_no_live_step(self):
        gate=g.Gate.__new__(g.Gate)
        gate.summary={'steps':{}};gate.root=Path('.')
        gate.check=Mock();gate.save=Mock();gate.network=Mock(return_value=('0','1'))
        gate.set_network=Mock();gate.step=Mock(side_effect=[None,None,RuntimeError('build failed')])
        gate.online=Mock()
        with patch.object(a,'firebase_command'), self.assertRaises(RuntimeError):gate.run(None,True)
        self.assertEqual(gate.set_network.call_args_list[0].args,(('1','0'),))
        self.assertEqual(gate.set_network.call_args_list[1].args,(('0','1'),))
        gate.online.assert_not_called()

    def test_physical_device_refused_before_adb(self):
        gate=g.Gate.__new__(g.Gate);gate.serial='physical';gate.cmd=Mock()
        with self.assertRaises(RuntimeError):gate.check()
        gate.cmd.assert_not_called()

if __name__=='__main__':
    unittest.main()
