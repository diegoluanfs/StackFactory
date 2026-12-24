import json
import io
import sys
import struct
import tempfile
import unittest
import zlib
from pathlib import Path
from unittest.mock import Mock, patch
import release_gate as g
import account_lab as a
import quality_progress as qp
import validate as v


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

class DeviceInventoryTests(unittest.TestCase):
    def test_device_table_crlf(self):
        actual = g.adb_device_inventory('List of devices attached\r\nemulator-5554\tdevice\r\n')
        self.assertEqual(actual, [('emulator-5554','device')])
        self.assertNotIn('error', g.require_dedicated_inventory(actual,'emulator-5554'))

    def test_missing_offline_unauthorized_and_wrong_serial(self):
        for entries, expected in (
            ([], 'nao encontrado'),
            ([('emulator-5554','offline')], 'offline'),
            ([('emulator-5554','unauthorized')], 'unauthorized'),
            ([('emulator-5556','device')], 'emulator-5556'),
        ):
            with self.subTest(entries=entries):
                self.assertIn(expected, g.require_dedicated_inventory(entries,'emulator-5554')['error'])

    def test_no_unexpected_physical_identifiers_in_report(self):
        entries = [('emulator-5554','device'),('private-phone-id','device')]
        report = g.require_dedicated_inventory(entries,'emulator-5554')
        self.assertEqual(report['other_devices'],1)
        self.assertIn('Desconecte',report['error'])
        self.assertNotIn('private-phone-id',json.dumps(report))

    def test_other_offline_device_and_duplicate_target_blocked(self):
        for entries in (
            [('emulator-5554','device'),('emulator-5556','offline')],
            [('emulator-5554','device'),('emulator-5554','device')],
        ):
            self.assertIn('error', g.require_dedicated_inventory(entries,'emulator-5554'))

    def test_missing_table_fails_closed(self):
        with self.assertRaisesRegex(RuntimeError,'table not found'):
            g.adb_device_inventory('ADB error')

    def test_gate_reports_inventory_before_any_device_or_network_change(self):
        gate = g.Gate.__new__(g.Gate)
        gate.serial='emulator-5554'; gate.adb='adb'; gate.summary={}
        gate.cmd=Mock(return_value='List of devices attached\nemulator-5554\toffline')
        gate.device=Mock(); gate.save=Mock()
        with self.assertRaisesRegex(RuntimeError,'offline'):
            gate.check()
        self.assertEqual(gate.summary['device_preflight']['target_state'],'offline')
        gate.save.assert_called_once()
        gate.device.assert_not_called()


class VisualProgressTests(unittest.TestCase):
    def setUp(self):
        self.stream = io.StringIO()
        self.clock = Mock(return_value=0.0)
        self.progress = qp.Progress(live=True,extended=True,stream=self.stream,clock=self.clock)
        self.progress.begin('gameplay_regression')

    def test_extended_plan_and_no_fake_percent_during_setup(self):
        self.assertEqual(sum(self.progress.goals), 2520)
        self.progress.job('Partida',120)
        self.assertIn('Preparando jogo 02:00', self.stream.getvalue())
        self.assertIsNone(self.progress.observed)
        self.assertIn('42:00',self.stream.getvalue())

    def test_countdown_anchors_to_device_and_stops_on_stale_signal(self):
        self.progress.job('Partida',120)
        self.clock.return_value = 35
        self.progress.tick(35,['SF_AUTO TIMED_BEGIN seconds=120'])
        self.assertEqual(self.progress.observed,0)
        self.clock.return_value = 80
        self.progress.tick(80,['SF_AUTO PROGRESS elapsed=45s taps=5 restarts=0 skills=1'])
        self.assertIn('37% | falta ~01:15',self.stream.getvalue())
        self.clock.return_value = 105
        self.progress.tick(105,[])
        self.assertIn('aguardando sinal do jogo',self.stream.getvalue())
        self.assertEqual(self.progress.observed,45)

    def test_completed_duration_does_not_approve_job_or_phase(self):
        self.progress.job('Partida',120)
        self.progress.tick(120,['SF_AUTO COUNTS elapsedMs=120001 taps=20 restarts=1 skills=1 resumes=2'])
        self.assertIn('validando resultado',self.stream.getvalue())
        self.assertEqual(self.progress.completed,set())
        self.assertEqual(self.progress.finished_goals,set())
        self.progress.end_job(verified_goal=120)
        self.assertEqual(self.progress.finished_goals,{120})
        self.progress.finish(False)
        self.assertIn('FALHOU',self.stream.getvalue())
        self.assertEqual(self.progress.completed,set())

    def test_compliance_only_displays_allowlisted_substeps(self):
        self.progress.job('Compliance Android')
        self.progress.tick(0,['raw sensitive text','=== 04-debug-unit ===','=== arbitrary ==='])
        self.assertIn('5/12 04-debug-unit',self.stream.getvalue())
        self.assertNotIn('raw sensitive text',self.stream.getvalue())
        self.assertNotIn('arbitrary',self.stream.getvalue())

    def test_logged_lines_are_streamed_and_kept_exactly(self):
        with tempfile.TemporaryDirectory() as d:
            target=Path(d)/'runner.log'
            observed=[]
            result=v.run_logged([sys.executable,'-c',"print('line1'); print('line2')"],
                                target,timeout=10,progress=lambda elapsed,lines: observed.extend(lines))
            self.assertEqual(result,'line1\nline2\n')
            self.assertEqual(observed,['line1','line2'])


if __name__=='__main__':
    unittest.main()
