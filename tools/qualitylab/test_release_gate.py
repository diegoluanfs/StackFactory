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


def menu_sequence(route='hud'):
    lines=[f'SF_AUTO EXIT_REQUEST route={route}']
    if route!='finished':
        lines.extend((f'SF_AUTO EXIT_DIALOG_VISIBLE route={route}',
                      f'SF_AUTO EXIT_CONFIRM_TAPPED route={route}'))
    lines.append(f'SF_AUTO RETURN_MENU_CONFIRMED route={route}')
    return lines


def menu_smoke_evidence():
    return '\n'.join(['SF_AUTO PAUSE_POLICY_SMOKE_OK','SF_AUTO EXIT_DEFEAT_POLICY_OK']+menu_sequence()+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=playing route=hud']
        +menu_sequence('pause')+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=paused route=pause',
        'SF_AUTO EXIT_FINISHED_PLAYING','SF_AUTO EXIT_DEFEAT_PLACEMENT origin=finished taps=8 score=5 lives=0 lifeLosses=3 shieldLosses=0','SF_AUTO EXIT_FINISHED_REACHED taps=8 lifeLosses=3 lives=0 skills=0']
        +menu_sequence('finished')+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=finished route=finished',
        'SF_AUTO EXIT_RESTART_PLAYING','SF_AUTO EXIT_DEFEAT_WAIT origin=restarted remaining=84s taps=0','SF_AUTO EXIT_DEFEAT_SKILL origin=restarted count=1','SF_AUTO EXIT_DEFEAT_PLACEMENT origin=restarted taps=9 score=6 lives=0 lifeLosses=3 shieldLosses=0','SF_AUTO EXIT_RESTART_REACHED taps=9 lifeLosses=3 lives=0 skills=1','SF_AUTO EXIT_RESTART_TAPPED']
        +menu_sequence('hud')+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=restarted route=hud'])


def timed_evidence(extra):
    return '\n'.join(['SF_AUTO PAUSE_POLICY_SMOKE_OK','SF_AUTO ANR_PROBE_READY run='+extra[extra.index('sfAnrRun')+1],
                      'SF_AUTO COUNTS elapsedMs=120000']+menu_sequence()+['SF_AUTO DONE'])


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
        self.assertEqual(len(a.RELEASE_AUTH_METHODS),6)
        self.assertIn('registeredEmailCanReloginAndGuestCannotPlay',a.RELEASE_AUTH_METHODS)
        self.assertIn('duplicateEmailDoesNotReplaceExistingAccount',a.RELEASE_AUTH_METHODS)
        self.assertIn('passwordResetChangesPasswordAndPreservesUid',a.RELEASE_AUTH_METHODS)
        with self.assertRaises(ValueError):a.run_auth_lab(None,None,None,None,None,methods=('arbitrary',))

    def test_release_auth_evidence_requires_all_email_scenarios(self):
        from test_account_lab import write_evidence
        with tempfile.TemporaryDirectory() as d:
            log=Path(d)/'auth_instrument.txt'
            for method in a.AUTH_METHODS: write_evidence(log,method)
            with self.assertRaisesRegex(RuntimeError,'Missing auth scenario'):
                a.verify_auth_runs(log,a.RELEASE_AUTH_METHODS)
            for method in a.RELEASE_AUTH_METHODS[3:]: write_evidence(log,method)
            a.verify_auth_runs(log,a.RELEASE_AUTH_METHODS)

    def mocked_gate(self):
        gate=g.Gate.__new__(g.Gate)
        gate.summary={'steps':{}};gate.root=Path('.')
        gate.check_source=Mock();gate.check_device=Mock();gate.save=Mock()
        gate.avd_name='Disposable';gate.avd_identity=Mock(return_value='Disposable')
        gate.network=Mock(return_value=('0','1'))
        gate.set_network=Mock();gate.restore_network=Mock()
        gate.online=Mock()
        return gate

    def test_restore_on_failure_and_no_live_step(self):
        gate=self.mocked_gate()
        gate.step=Mock(side_effect=[None,None,{},None,RuntimeError('device tests failed')])
        with patch.object(a,'firebase_command'), self.assertRaisesRegex(RuntimeError,'device tests failed'):
            gate.run(None,True)
        self.assertEqual(gate.set_network.call_args_list[0].args,(('1','0'),))
        gate.restore_network.assert_called_once_with(('0','1'))
        gate.online.assert_not_called()
        self.assertTrue(gate.summary['emulator_network_restored'])

    def test_cleanup_does_not_mask_original_failure(self):
        gate=self.mocked_gate()
        gate.step=Mock(side_effect=[None,None,{},None,RuntimeError('original failure')])
        gate.restore_network.side_effect=RuntimeError('ADB disappeared')
        with patch.object(a,'firebase_command'), self.assertRaisesRegex(RuntimeError,'original failure'):
            gate.run(None,True)
        self.assertFalse(gate.summary['emulator_network_restored'])
        self.assertEqual(gate.summary['network_restore_error'],'ADB disappeared')

    def test_cleanup_failure_blocks_online_phase(self):
        gate=self.mocked_gate()
        gate.step=Mock(return_value={})
        gate.restore_network.side_effect=RuntimeError('ADB disappeared')
        with patch.object(a,'firebase_command'), self.assertRaisesRegex(RuntimeError,'ADB disappeared'):
            gate.run(None,True)
        self.assertNotIn('online_demo_and_analytics',[c.args[0] for c in gate.step.call_args_list])

    def test_local_failure_does_not_access_device(self):
        gate=self.mocked_gate()
        gate.step=Mock(side_effect=[None,None,RuntimeError('local build failed')])
        with patch.object(a,'firebase_command'), self.assertRaisesRegex(RuntimeError,'local build failed'):
            gate.run(None,True)
        gate.check_device.assert_not_called()
        gate.set_network.assert_not_called()
        gate.restore_network.assert_not_called()

    def test_device_replaced_before_network_change_is_refused(self):
        gate=self.mocked_gate()
        gate.step=Mock(return_value={})
        gate.avd_identity.return_value='DifferentAVD'
        with patch.object(a,'firebase_command'), self.assertRaisesRegex(RuntimeError,'AVD mudou'):
            gate.run(None,True)
        gate.set_network.assert_not_called()

    def test_apk_smoke_runs_no_compliance_auth_ads_or_gameplay(self):
        gate=self.mocked_gate()
        gate.debug_artifacts=Mock()
        gate.step=Mock(return_value={})
        with patch.object(a,'firebase_command') as firebase:
            gate.run(None,False,apk_smoke=True)
        firebase.assert_not_called()
        self.assertEqual([call.args[0] for call in gate.step.call_args_list],
                         ['emulator_ready','installed_debug_artifact'])
        gate.restore_network.assert_called_once_with(('0','1'))
        self.assertEqual(gate.summary['automation_status'],'APK_SMOKE_ONLY_PASSED')
        self.assertEqual(gate.summary['mode'],'APK_SMOKE_EXISTING_ARTIFACTS_ONLY')

    def test_apk_smoke_refuses_live_or_extended(self):
        gate=self.mocked_gate()
        for options in (dict(live=True),dict(live=False,extended=True)):
            with self.subTest(options=options), self.assertRaisesRegex(ValueError,'checks existing artifacts only'):
                gate.run(None,apk_smoke=True,**options)
        gate.set_network.assert_not_called()

    def test_soak_only_runs_one_duration_and_no_release_services(self):
        gate=self.mocked_gate()
        gate.debug_artifacts=Mock()
        gate.install_and_verify=Mock()
        gate.regression=Mock()
        def run_step(name,action):
            if name != 'emulator_ready': action()
            return {}
        gate.step=Mock(side_effect=run_step)
        with patch.object(a,'firebase_command') as firebase:
            gate.run(None,False,soak_seconds=1800)
        firebase.assert_not_called()
        gate.regression.assert_called_once_with(False,only_seconds=1800)
        gate.restore_network.assert_called_once_with(('0','1'))
        self.assertEqual([call.args[0] for call in gate.step.call_args_list],
                         ['emulator_ready','installed_debug_artifact','gameplay_regression'])
        self.assertEqual(gate.summary['automation_status'],'SOAK_DIAGNOSTIC_ONLY_PASSED')

    def test_exit_smoke_only_runs_menu_check_and_restores_network(self):
        gate=self.mocked_gate()
        gate.debug_artifacts=Mock()
        gate.install_and_verify=Mock()
        gate.regression=Mock()
        def run_step(name,action):
            if name != 'emulator_ready': action()
            return {}
        gate.step=Mock(side_effect=run_step)
        with patch.object(a,'firebase_command') as firebase:
            gate.run(None,False,exit_smoke=True)
        firebase.assert_not_called()
        gate.regression.assert_called_once_with(False,exit_only=True)
        gate.restore_network.assert_called_once_with(('0','1'))
        self.assertEqual([call.args[0] for call in gate.step.call_args_list],
                         ['emulator_ready','installed_debug_artifact','gameplay_regression'])
        self.assertEqual(gate.summary['automation_status'],'EXIT_SMOKE_ONLY_PASSED')
        self.assertEqual(gate.summary['mode'],'EXIT_SMOKE_EXISTING_ARTIFACTS_ONLY')
        self.assertEqual(gate.progress.goals,())

    def test_exit_smoke_refuses_other_modes_before_adb(self):
        for options in (dict(live=True),dict(live=False,extended=True),
                        dict(live=False,apk_smoke=True),dict(live=False,soak_seconds=120),
                        dict(live=False,reuse_local=Path('x'))):
            gate=self.mocked_gate()
            with self.subTest(options=options), self.assertRaises(ValueError):
                gate.run(None,exit_smoke=True,**options)
            gate.set_network.assert_not_called()

    def test_soak_only_rejects_live_or_combined_modes(self):
        for kwargs in (dict(live=True,soak_seconds=1800),
                       dict(live=False,apk_smoke=True,soak_seconds=1800),
                       dict(live=False,soak_seconds=31)):
            with self.subTest(kwargs=kwargs), self.assertRaises(ValueError):
                self.mocked_gate().run(None,**kwargs)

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


class AvdIdentityTests(unittest.TestCase):
    def gate(self):
        gate = g.Gate.__new__(g.Gate)
        gate.serial = 'emulator-5554'
        gate.adb = 'adb'
        gate.root = Path('.')
        return gate

    def test_actual_windows_adb_37_response(self):
        gate = self.gate()
        # Exact stdout reported by the Windows client, through the real cmd()
        # decoding and stripping path rather than a pre-normalized fixture.
        with patch.object(g.subprocess,'check_output',side_effect=[
                b'Pixel_9\r\r\nOK\r\r\n', b'Pixel_9\r\n']) as run:
            self.assertEqual(gate.avd_identity(),'Pixel_9')
        self.assertEqual(run.call_args_list[0].args[0],
                         ('adb','-s','emulator-5554','emu','avd','name'))
        self.assertEqual(run.call_args_list[1].args[0],
                         ('adb','-s','emulator-5554','shell','getprop','ro.boot.qemu.avd_name'))

    def test_normal_line_endings_and_missing_optional_property(self):
        for raw in (b'Pixel_9\nOK\n', b'Pixel_9\r\nOK\r\n'):
            with self.subTest(raw=raw), patch.object(g.subprocess,'check_output',
                    side_effect=[raw,b'\r\n']):
                self.assertEqual(self.gate().avd_identity(),'Pixel_9')

    def test_console_errors_and_ambiguous_names_are_rejected(self):
        for raw in (b'Pixel_9\r\r\nKO: error', b'Pixel_9',
                    b'OK\nOK', b'Pixel_9\n\nOK', b'Pixel_9\nOther\nOK',
                    b'Pixel_9\nOK\nUnexpected', b'../other\nOK'):
            with self.subTest(raw=raw), patch.object(g.subprocess,'check_output',return_value=raw) as run:
                with self.assertRaisesRegex(RuntimeError,'resposta inesperada'):
                    self.gate().avd_identity()
                self.assertEqual(run.call_count,1)

    def test_mismatched_boot_property_rejected(self):
        with patch.object(g.subprocess,'check_output',side_effect=[
                b'Pixel_9\r\r\nOK\r\r\n', b'Other_AVD\r\n']):
            with self.assertRaisesRegex(RuntimeError,'Identidade do AVD diverge'):
                self.gate().avd_identity()


class InstalledArtifactTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        root = Path(self.temp.name)
        self.gate = g.Gate.__new__(g.Gate)
        self.gate.root, self.gate.folder = root, root
        self.gate.serial, self.gate.adb = 'emulator-5554', 'adb'
        self.gate.avd_name = 'Pixel_9'
        self.gate.avd_identity = Mock(return_value='Pixel_9')
        self.gate.check_device = Mock()
        self.gate.offline = Mock()
        self.gate.progress = Mock()
        self.app = root/'app/build/outputs/apk/debug/app-debug.apk'
        self.test = root/'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
        for path in (self.app,self.test):
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_bytes(path.name.encode())
        (root/'app/build.gradle.kts').write_text(
            'versionCode = 16\nversionName = "1.9.6"\n',encoding='utf-8')
        self.metadata = self.app.with_name('output-metadata.json')
        self.meta = dict(applicationId=g.PACKAGE, variantName='debug',elements=[
            dict(type='SINGLE',filters=[],versionCode=16,versionName='1.9.6',outputFile=self.app.name)])
        self.write_meta()
        self.installed = {}
        self.version_dump = 'Packages:\r\r\n  versionName=1.9.6\r\r\n  versionCode=16 minSdk=24 targetSdk=37\r\r\n  pkgFlags=[ DEBUGGABLE HAS_CODE ]'
        self.runner_registered = True
        self.gate.device = Mock(side_effect=self.device)
        self.gate.logged = Mock(side_effect=self.install)

    def write_meta(self):
        self.metadata.write_text(json.dumps(self.meta),encoding='utf-8')

    def install(self,args,*_):
        self.assertEqual(args[:7],['adb','-s','emulator-5554','install','-r','-t','-g'])
        path = Path(args[7])
        package = g.PACKAGE if path == self.app else g.PACKAGE+'.test'
        self.installed[package] = g.sha(path.read_bytes())
        return 'Performing Streamed Install\r\r\nSuccess\r\r\n'

    def device(self,*args):
        if args[:3] == ('shell','dumpsys','package'):
            return self.version_dump if g.PACKAGE in self.installed else 'Unable to find package: '+g.PACKAGE
        if args[:3] == ('shell','pm','path'):
            return 'package:/data/app/~~nonce==/'+args[3]+'-abc_123==/base.apk' if args[3] in self.installed else ''
        if args[:2] == ('shell','sha256sum'):
            package = args[2].split('/')[-2].split('-')[0]
            return self.installed[package]+'  '+args[2]
        if args == ('shell','pm','list','instrumentation'):
            return 'instrumentation:'+g.RUNNER+' (target='+g.PACKAGE+')' if self.runner_registered else ''
        raise AssertionError(args)

    def test_gradle_cleanup_then_install_and_verify_both(self):
        self.assertEqual(self.installed,{})
        report = self.gate.install_and_verify()
        self.assertEqual(report['status'],'PASSED')
        self.assertEqual(report['sha256'],g.sha(self.app.read_bytes()))
        self.assertEqual(report['test_sha256'],g.sha(self.test.read_bytes()))
        self.assertEqual(report['instrumentation'],g.RUNNER)
        self.assertEqual(self.gate.logged.call_count,2)
        self.assertEqual(self.gate.offline.call_count,4)

    def test_missing_test_apk_fails_before_any_install(self):
        self.test.unlink()
        with self.assertRaisesRegex(RuntimeError,'Missing compiled APK'):
            self.gate.install_and_verify()
        self.gate.logged.assert_not_called()

    def test_metadata_mismatch_fails_before_install(self):
        self.meta['elements'][0]['versionCode'] = 14
        self.write_meta()
        with self.assertRaisesRegex(RuntimeError,'metadata differs'):
            self.gate.install_and_verify()
        self.gate.logged.assert_not_called()

    def test_other_avd_is_refused_before_install(self):
        self.gate.avd_identity.return_value='Other_AVD'
        with self.assertRaisesRegex(RuntimeError,'AVD mudou'):
            self.gate.install_and_verify()
        self.gate.logged.assert_not_called()

    def test_online_avd_is_refused_before_install(self):
        self.gate.offline.side_effect=RuntimeError('Dedicated emulator is not offline')
        with self.assertRaisesRegex(RuntimeError,'not offline'):
            self.gate.install_and_verify()
        self.gate.logged.assert_not_called()

    def test_install_success_marker_required(self):
        self.gate.logged.side_effect=None
        self.gate.logged.return_value='Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]'
        with self.assertRaisesRegex(RuntimeError,'did not confirm APK installation'):
            self.gate.install_and_verify()
        self.assertEqual(self.gate.logged.call_count,1)
        self.gate.device.assert_not_called()

    def test_missing_app_has_specific_diagnostic(self):
        with self.assertRaisesRegex(RuntimeError,'Debug APK is not installed'):
            self.gate.verify_installed()

    def test_both_hashes_must_match(self):
        expected=self.gate.debug_artifacts()
        for package,(path,digest) in expected[2].items():
            self.installed[package]=digest
        self.installed[g.PACKAGE+'.test']='f'*64
        with self.assertRaisesRegex(RuntimeError,'bytes do not match candidate: '+g.PACKAGE+'.test'):
            self.gate.verify_installed(expected)

    def test_runner_must_target_stackfactory(self):
        self.runner_registered=False
        with self.assertRaisesRegex(RuntimeError,'AndroidJUnitRunner not registered'):
            self.gate.install_and_verify()

    def test_version_name_code_and_debug_flag_separately(self):
        dump=self.version_dump
        for changed,error in ((dump.replace('1.9.6','1.9.5'),'versionName differs'),
                (dump.replace('versionCode=16','versionCode=15'),'versionCode differs'),
                (dump.replace('DEBUGGABLE','RELEASE'),'not confirmed DEBUGGABLE')):
            with self.subTest(error=error):
                self.version_dump=changed
                with self.assertRaisesRegex(RuntimeError,error):
                    self.gate.install_and_verify()


class GameplayDiagnosticsTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.gate=g.Gate.__new__(g.Gate)
        self.gate.folder=Path(self.temp.name)
        self.gate.summary={}
        self.gate.offline=Mock()
        self.gate.save=Mock()
        self.gate.progress=Mock()
        self.gate.avd_name='Pixel_9'
        self.gate.avd_identity=Mock(return_value='Pixel_9')
        self.gate.check_device=Mock()

    def test_collect_probe_accepts_only_complete_current_run(self):
        run='a'*16
        current=f'SF_ANR_PROBE run={run} pid=1 stallMs=2020\nthread=main state=BLOCKED\nSF_ANR_PROBE_END'
        self.gate.device=Mock(side_effect=[current,current.replace(run,'b'*16)])
        result=self.gate.collect_probe('gameplay-1800s',run)
        sample=result['samples']['first']
        self.assertEqual(sample['status'],'CAPTURED')
        self.assertEqual((self.gate.folder/sample['evidence']).read_text(),current)
        self.assertEqual(result['samples']['latest']['status'],'UNAVAILABLE')
        self.assertIn(f'files/qualitylab-anr/{run}/first.txt',self.gate.device.call_args_list[0].args)

    def test_collect_probe_rejects_replaced_avd_and_invalid_run(self):
        self.gate.avd_identity.return_value='other'
        self.gate.device=Mock()
        result=self.gate.collect_probe('gameplay-1800s','a'*16)
        self.assertEqual(result['availability'],'RuntimeError')
        with self.assertRaises(ValueError):
            self.gate.collect_probe('gameplay-1800s','../other')
        self.gate.device.assert_not_called()

    def test_probe_smoke_requires_persisted_real_stack(self):
        run='a'*16
        label='responsiveness-probe-smoke'
        self.gate.instrument=Mock(return_value=f'SF_AUTO ANR_PROBE_SMOKE_OK run={run}')
        self.gate.collect_probe=Mock(return_value={'samples':{}})
        with self.assertRaisesRegex(RuntimeError,'no long test started'):
            self.gate.probe_smoke('Test',label,run)
        sample='smoke-probe-first.txt'
        (self.gate.folder/sample).write_text('thread=main state=WAITING\nCountDownLatch.await')
        self.gate.collect_probe.return_value={'samples':{'first':{'status':'CAPTURED','evidence':sample}}}
        self.gate.probe_smoke('Test',label,run)

    def test_failed_probe_smoke_does_not_begin_long_workload(self):
        self.gate.probe_smoke=Mock(side_effect=RuntimeError('smoke failed'))
        self.gate.instrument=Mock()
        self.gate.collect_probe=Mock()
        self.gate.capture_gameplay_diagnostics=Mock()
        with self.assertRaisesRegex(RuntimeError,'smoke failed'):
            self.gate.regression(False,only_seconds=1800)
        self.gate.instrument.assert_not_called()
        self.assertEqual(self.gate.summary['gameplay_failure']['check'],'responsiveness-probe-smoke')

    def test_anr_capture_filters_unrelated_dropbox_and_events(self):
        self.gate.device=Mock(side_effect=[
            'Subject: ANR in '+g.PACKAGE,
            'am_anr: '+g.PACKAGE+' event\nam_anr: unrelated.package event',
            '===========\nProcess: unrelated.package\nprivate diagnostic\n===========\nProcess: '+g.PACKAGE+'\n"main" BLOCKED'])
        self.gate.capture_gameplay_diagnostics('gameplay-1800s')
        result=self.gate.summary['gameplay_diagnostics']
        self.assertEqual(result['anr-dropbox']['status'],'CAPTURED')
        data=(self.gate.folder/result['anr-dropbox']['evidence']).read_text()
        self.assertIn('"main" BLOCKED',data)
        self.assertNotIn('unrelated.package',data)
        events=(self.gate.folder/result['anr-events']['evidence']).read_text()
        self.assertNotIn('unrelated.package',events)

    def test_diagnostic_transport_failure_is_recorded(self):
        self.gate.device=Mock(side_effect=RuntimeError('ADB unavailable'))
        self.gate.capture_gameplay_diagnostics('gameplay-1800s')
        self.assertEqual(self.gate.summary['gameplay_diagnostics']['lastanr']['status'],'UNAVAILABLE')

    def test_no_diagnostics_on_replaced_avd(self):
        self.gate.avd_identity.return_value='other'
        self.gate.device=Mock()
        self.gate.capture_gameplay_diagnostics('gameplay-1800s')
        self.gate.device.assert_not_called()

    def test_anr_is_failure_and_capture_does_not_mask_it(self):
        (self.gate.folder/'gameplay-1800s.log').write_text(
            'INSTRUMENTATION_RESULT: longMsg=Input dispatching timed out\nINSTRUMENTATION_CODE: 0')
        def instrument(cls,method,*args,**kwargs):
            if method=='automatedHumanLikePlay':
                raise RuntimeError('Instrumentation did not prove 1/1 passed')
            (self.gate.folder/(method+'.log')).write_text('verified renderer test')
            if method=='returnMenuFromAllExitScenarios':
                return menu_smoke_evidence()
        self.gate.instrument=Mock(side_effect=instrument)
        self.gate.probe_smoke=Mock()
        self.gate.collect_probe=Mock(return_value={'samples':{}})
        self.gate.capture_gameplay_diagnostics=Mock(side_effect=OSError('cannot write'))
        self.gate.device=Mock()
        with self.assertRaisesRegex(RuntimeError,'Android ANR'):
            self.gate.regression(False,only_seconds=1800)
        self.assertNotIn('gameplay-1800s',self.gate.summary.get('gameplay_checks',{}))
        self.assertEqual(set(self.gate.summary['gameplay_checks']),{method for _,method in g.RENDERER_CHECKS}|{'returnMenuFromAllExitScenarios'})
        self.gate.device.assert_called_once_with('shell','am','force-stop',g.PACKAGE,timeout=15)
        self.assertEqual(self.gate.summary['gameplay_diagnostic_error'],'OSError')

    def test_renderer_failure_blocks_isolated_soak(self):
        self.gate.probe_smoke=Mock()
        self.gate.instrument=Mock(side_effect=RuntimeError('renderer failed'))
        self.gate.capture_gameplay_diagnostics=Mock()
        with self.assertRaisesRegex(RuntimeError,'renderer failed'):
            self.gate.regression(False,only_seconds=1800)
        self.assertEqual(self.gate.summary['gameplay_failure']['check'],g.RENDERER_CHECKS[0][1])
        self.assertEqual(self.gate.instrument.call_count,1)

    def test_recovered_long_probe_stall_cannot_approve_gameplay(self):
        def instrument(cls,method,extra=(),**kwargs):
            label=kwargs.get('label',method)
            (self.gate.folder/(label+'.log')).write_text('evidence')
            if method=='returnMenuFromAllExitScenarios':
                return menu_smoke_evidence()
            if extra:
                return timed_evidence(extra)
            return 'verified'
        self.gate.instrument=Mock(side_effect=instrument)
        self.gate.probe_smoke=Mock()
        self.gate.collect_probe=Mock(return_value={'samples':{'latest':{'status':'CAPTURED','stall_ms':12000}}})
        self.gate.capture_gameplay_diagnostics=Mock()
        self.gate.device=Mock()
        with patch.object(v,'verify_regression'),self.assertRaisesRegex(g.GameplaySignalFailure,'10s'):
            self.gate.regression(False,only_seconds=120)
        self.assertNotIn('gameplay-120s',self.gate.summary['gameplay_checks'])
        self.assertEqual(self.gate.summary['gameplay_failure']['kind'],'UI_STALL_OBSERVED_DURING_RUN')

    def test_menu_evidence_requires_actual_order_and_confirmation(self):
        for route in ('hud','pause','skill','finished'):
            with self.subTest(route=route):
                valid=['SF_AUTO COUNTS elapsedMs=120000']+menu_sequence(route)+['SF_AUTO DONE']
                g.verify_menu_exit('\n'.join(valid))
                for invalid in (valid[:-2]+valid[-1:], valid[:1]+list(reversed(valid[1:-1]))+valid[-1:],
                                valid+valid[1:-1], valid[1:]):
                    with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
                        g.verify_menu_exit('\n'.join(invalid))
        with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
            g.verify_menu_exit('SF_AUTO COUNTS elapsedMs=120000\nSF_AUTO DONE')

    def test_dialog_visibility_is_required_before_confirming_exit(self):
        evidence='\n'.join(['SF_AUTO COUNTS elapsedMs=120000']+menu_sequence()+['SF_AUTO DONE'])
        self.assertIn('EXIT_DIALOG_VISIBLE',evidence)
        with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
            g.verify_menu_exit(evidence.replace('SF_AUTO EXIT_DIALOG_VISIBLE route=hud\n',''))
        with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
            g.verify_menu_exit(menu_smoke_evidence().replace('SF_AUTO EXIT_DIALOG_VISIBLE route=pause\n',''),smoke=True)

    def test_exit_only_skips_probe_renderer_and_timed_tests(self):
        def instrument(cls,method,*args,**kwargs):
            (self.gate.folder/(method+'.log')).write_text('verified exit smoke')
            return menu_smoke_evidence()
        self.gate.instrument=Mock(side_effect=instrument)
        self.gate.probe_smoke=Mock()
        report=self.gate.regression(False,exit_only=True)
        self.gate.probe_smoke.assert_not_called()
        self.gate.instrument.assert_called_once_with(g.PREFIX+'QualityGameplayTest','returnMenuFromAllExitScenarios',timeout=300)
        self.assertEqual(report['seconds'],[])
        self.assertEqual(set(self.gate.summary['gameplay_checks']),{'returnMenuFromAllExitScenarios'})

    def test_menu_smoke_requires_all_four_paths(self):
        evidence=menu_smoke_evidence()
        g.verify_menu_exit(evidence,smoke=True)
        with self.assertRaisesRegex(RuntimeError,'pause policy smoke'):
            g.verify_menu_exit(evidence.replace('SF_AUTO PAUSE_POLICY_SMOKE_OK',''),smoke=True)
        with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
            g.verify_menu_exit(evidence.split('SF_AUTO EXIT_REQUEST route=pause')[0],smoke=True)
        with self.assertRaisesRegex(RuntimeError,'natural defeat policy smoke'):
            g.verify_menu_exit(evidence.replace('SF_AUTO EXIT_DEFEAT_POLICY_OK',''),smoke=True)
        for incomplete in (evidence.replace('taps=8 lifeLosses=3','taps=8 lifeLosses=0'),
                           evidence.replace('taps=8 lifeLosses=3','taps=8 lifeLosses=9'),
                           evidence.replace('lives=0 skills=1','lives=1 skills=1'),
                           evidence.replace('taps=9 lifeLosses=3 lives=0 skills=1','taps=9'),
                           evidence.split('SF_AUTO EXIT_FINISHED_PLAYING')[0],
                           evidence.replace('EXIT_FINISHED_REACHED taps=8','EXIT_FINISHED_REACHED taps=0'),
                           evidence.replace('RETURN_MENU_CONFIRMED route=finished','RETURN_MENU_CONFIRMED route=hud'),
                           evidence.replace('EXIT_FINISHED_PLAYING\n',''),
                           evidence.split('SF_AUTO EXIT_RESTART_PLAYING')[0],
                           evidence.replace('EXIT_RESTART_TAPPED\n','')):
            with self.assertRaisesRegex(RuntimeError,'return-to-menu sequence'):
                g.verify_menu_exit(incomplete,smoke=True)

    def test_menu_smoke_failure_blocks_timed_gameplay(self):
        def instrument(cls,method,*args,**kwargs):
            (self.gate.folder/(method+'.log')).write_text('unverified smoke')
            return 'unverified smoke'
        self.gate.instrument=Mock(side_effect=instrument)
        self.gate.probe_smoke=Mock()
        self.gate.capture_gameplay_diagnostics=Mock()
        self.gate.device=Mock()
        with self.assertRaisesRegex(RuntimeError,'pause policy smoke'):
            self.gate.regression(False,only_seconds=120)
        self.assertEqual(self.gate.summary['gameplay_failure']['check'],'returnMenuFromAllExitScenarios')
        self.assertEqual(self.gate.instrument.call_count,len(g.RENDERER_CHECKS)+1)

    def test_watchdog_reacts_immediately_to_screen_failure(self):
        watchdog=g.GameplaySignalWatchdog()
        watchdog.tick(100,['SF_AUTO PROGRESS elapsed=100s'])
        with self.assertRaisesRegex(g.GameplaySignalFailure,'screen diagnostic: blocked_during_gameplay'):
            watchdog.tick(101,['SF_AUTO SCREEN_DIAGNOSTIC reason=blocked_during_gameplay'])
        watchdog.tick(102,[])  # final drain cannot mask the original exception

    def test_watchdog_reacts_to_missing_signal_but_not_healthy_workload(self):
        watchdog=g.GameplaySignalWatchdog()
        for now in range(0,1800,15):
            watchdog.tick(now,['SF_AUTO PROGRESS elapsed='+str(now)+'s'])
            watchdog.tick(now+14,[])
        watchdog.tick(1874,[])
        with self.assertRaisesRegex(g.GameplaySignalFailure,'90s'):
            watchdog.tick(1875,[])

    def test_regression_records_only_verified_checks(self):
        def instrument(cls,method,extra=(),**kwargs):
            label=kwargs.get('label',method)
            (self.gate.folder/(label+'.log')).write_text('mock verified evidence')
            if label=='gameplay-1800s':
                raise RuntimeError('unverified')
            if method=='returnMenuFromAllExitScenarios':
                return menu_smoke_evidence()
            if extra:
                return timed_evidence(extra)
            return 'mock'
        self.gate.instrument=Mock(side_effect=instrument)
        self.gate.probe_smoke=Mock()
        self.gate.collect_probe=Mock(return_value={'samples':{}})
        self.gate.capture_gameplay_diagnostics=Mock()
        with patch.object(v,'verify_round_trip'),patch.object(v,'verify_regression'),self.assertRaisesRegex(RuntimeError,'unverified'):
            self.gate.regression(True)
        checks=self.gate.summary['gameplay_checks']
        self.assertEqual(set(checks),{'returnMenuFromAllExitScenarios','pauseRoundTripTouch','pauseRoundTripSemantic','gameplay-120s','gameplay-600s'})
        self.assertTrue(all(x['status']=='PASSED' and len(x['sha256'])==64 for x in checks.values()))


class LocalEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.report=self.root/'.qualitylab/compliance-demo/summary.json'
        self.report.parent.mkdir(parents=True)
        self.commit='a'*40
        self.config=self.root/'app/google-services.json'
        self.config.parent.mkdir()
        self.config.write_bytes(b'config')
        self.files=(
            'app/build/outputs/apk/release/app-release.apk',
            'app/build/outputs/mapping/release/mapping.txt',
            'app/build/test-results/testDebugUnitTest/TEST-demo.xml',
            'app/build/test-results/testReleaseUnitTest/TEST-demo.xml',
            'app/build/reports/lint-results-release.xml',
        )
        records=[]
        for name in self.files:
            file=self.root/name
            file.parent.mkdir(parents=True,exist_ok=True)
            file.write_bytes(name.encode())
            records.append({'path':name.replace('/',chr(92)),'sha256':g.sha(file.read_bytes()).upper()})
        self.manifest=self.report.parent/'build-hashes.json'
        self.manifest.write_text(json.dumps(records),encoding='utf-8-sig')
        self.data=dict(commit=self.commit,branch='release/1.9.6-advertising-id',
                       automated_checks='LOCAL_ONLY_PASSED',
                       firebase_config_sha256=g.sha(self.config.read_bytes()),
                       build_hashes_sha256=g.sha(self.manifest.read_bytes()),
                       steps=[dict(name=step,exit_code=0) for step in qp.COMPLIANCE_STEPS[:10]])
        self.write_report()

    def write_report(self):
        self.report.write_text(json.dumps(self.data),encoding='utf-8-sig')

    def validate(self):
        return g.validate_local_evidence(self.root,self.report,self.commit)

    def test_success_with_windows_paths_and_ps_bom(self):
        self.assertEqual(self.validate(),self.report)

    def test_wrong_commit_rejected(self):
        with self.assertRaisesRegex(RuntimeError,'exact candidate'):
            g.validate_local_evidence(self.root,self.report,'b'*40)

    def test_failed_or_combined_report_rejected(self):
        for status in ('FAILED','LOCAL_AND_SELECTED_DEVICE_PASSED'):
            self.data['automated_checks']=status;self.write_report()
            with self.assertRaisesRegex(RuntimeError,'exact candidate'):
                self.validate()

    def test_changed_artifact_rejected(self):
        (self.root/self.files[0]).write_bytes(b'changed')
        with self.assertRaisesRegex(RuntimeError,'missing or changed'):
            self.validate()

    def test_changed_firebase_configuration_rejected(self):
        self.config.write_bytes(b'changed')
        with self.assertRaisesRegex(RuntimeError,'Firebase configuration differs'):
            self.validate()

    def test_failed_substep_rejected(self):
        self.data['steps'][1]['exit_code']=1;self.write_report()
        with self.assertRaisesRegex(RuntimeError,'missing successful substeps'):
            self.validate()

    def test_missing_category_rejected(self):
        records=json.loads(self.manifest.read_text(encoding='utf-8-sig'))
        self.manifest.write_text(json.dumps(records[:-1]),encoding='utf-8-sig')
        self.data['build_hashes_sha256']=g.sha(self.manifest.read_bytes());self.write_report()
        with self.assertRaisesRegex(RuntimeError,'lacks required'):
            self.validate()

    def test_modified_manifest_rejected(self):
        self.manifest.write_text('[]')
        with self.assertRaisesRegex(RuntimeError,'hash manifest differs'):
            self.validate()

    def test_external_report_rejected(self):
        with self.assertRaisesRegex(RuntimeError,'inside this project'):
            g.validate_local_evidence(self.root,self.root/'summary.json',self.commit)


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

    def test_persistent_gameplay_checkpoint_and_pause_outcomes(self):
        self.progress.job('Partida',1800)
        self.progress.tick(0,['SF_AUTO PAUSE_POLICY_SMOKE_OK','SF_AUTO TIMED_BEGIN seconds=1800'])
        self.clock.return_value = 65
        self.progress.tick(65,['SF_AUTO PROGRESS elapsed=65s taps=51 restarts=7 skills=0',
                               'SF_AUTO PAUSE_INTERRUPTED reason=FINISHED_BEFORE_ACK count=4 attempt=15',
                               'SF_AUTO RESUME_CONFIRMED count=11'])
        result=self.stream.getvalue()
        self.assertIn('Jogo 01:05/30:00 | restam ~28:55 | 51 toques | 7 reinicios',result)
        self.assertIn('Pausa #15 interrompida por fim de jogo',result)
        self.assertIn('Pausa e retomada confirmadas: 11 ciclo(s)',result)
        self.assertIn('Politica de pausas:',result)
        self.assertEqual(self.progress.finished_goals,set())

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

    def test_completed_duration_exposes_exit_confirmation_and_does_not_approve(self):
        self.progress.job('Partida',120)
        self.progress.tick(120,['SF_AUTO COUNTS elapsedMs=120001 taps=20 restarts=1 skills=1 resumes=2'])
        for line,detail in zip(menu_sequence(),('Retornando ao menu principal','Dialogo de saida localizado',
                'Saida confirmada; aguardando menu','Menu confirmado; verificando resultado')):
            self.progress.tick(121,[line])
            self.assertIn(detail,self.stream.getvalue())
        self.assertEqual(self.progress.finished_goals,set())

    def test_exit_smoke_displays_four_scenarios_without_timed_goal(self):
        self.progress.job('returnMenuFromAllExitScenarios')
        self.progress.tick(1,menu_smoke_evidence().splitlines())
        for detail in ('Dialogo de saida localizado','Saida ativa validada (1/4)','Saida pausada validada (2/4)',
                       'Jogando ate o fim de jogo','Fim de jogo observado','Saida apos fim de jogo validada (3/4)',
                       'Derrota controlada | vidas: 0 | pontos: 5 | toques: 8','Habilidade gratuita selecionada (1); retomando partida',
                       'Derrota controlada | limite restante: 01:24 | toques: 0',
                       'Reiniciando partida; validando transicao','Saida apos reinicio validada (4/4)'):
            self.assertIn(detail,self.stream.getvalue())
        self.assertEqual(self.progress.finished_goals,set())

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
