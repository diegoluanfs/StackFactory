"""One-command release evidence (Windows + a disposable Android emulator).

No AAB/signing/upload, no production ad units, no accounts/consent selected by code.
The online phase needs a human to log in to a dedicated test account and consent.
"""
from __future__ import annotations
import argparse
import hashlib
import json
import os
import re
import struct
import sys
import subprocess
import time
import uuid
import zlib
from datetime import datetime, timezone
from pathlib import Path

import account_lab
import validate as legacy
from quality_progress import Progress, duration

PACKAGE = 'com.diegoluan.stackfactory'
PREFIX = PACKAGE + '.'
RUNNER = PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'
CAPTURES = ('01-login', '02-menu', '03-gameplay', '04-pause')
MAX_PNG = 20 * 1024 * 1024


def sha(data):
    return hashlib.sha256(data).hexdigest()


def png_info(data):
    """Check bounded, structurally intact PNG bytes (not image semantics)."""
    if len(data) > MAX_PNG or data[:8] != b'\x89PNG\r\n\x1a\n':
        raise ValueError('Missing PNG signature or excessive image size')
    offset, header, image_data, ended = 8, None, False, False
    while offset + 12 <= len(data):
        size = struct.unpack_from('>I', data, offset)[0]
        end = offset + 12 + size
        if end > len(data):
            raise ValueError('Truncated PNG chunk')
        kind = data[offset+4:offset+8]
        payload = data[offset+8:end-4]
        crc = struct.unpack_from('>I', data, end-4)[0]
        if zlib.crc32(kind + payload) & 0xffffffff != crc:
            raise ValueError('Bad PNG CRC')
        if header is None:
            if kind != b'IHDR' or size != 13:
                raise ValueError('Missing PNG IHDR')
            header = struct.unpack('>IIBBBBB', payload)
        elif kind == b'IHDR':
            raise ValueError('Duplicate PNG IHDR')
        if kind == b'IDAT':
            image_data = True
        offset = end
        if kind == b'IEND':
            ended = size == 0
            break
    if not header or not image_data or not ended or offset != len(data):
        raise ValueError('Incomplete PNG')
    w, h, depth, color, _, _, _ = header
    if not w or not h or w > 4096 or h > 4096:
        raise ValueError('Invalid PNG dimensions')
    return dict(width=w, height=h, depth=depth, color_type=color, sha256=sha(data), bytes=len(data))


def listing_fields(text):
    sections = re.split(r'(?m)^#\s+[^\n]+\s*$', text)
    values = [x.strip() for x in sections if x.strip()]
    if len(values) != 3:
        raise ValueError('Expected name, short description and full description')
    for value, limit in zip(values, (30, 80, 4000)):
        if len(value) > limit:
            raise ValueError(f'Listing text exceeds {limit} characters')
    return dict(title_chars=len(values[0]), short_chars=len(values[1]), full_chars=len(values[2]))


def store_audit(root):
    base = root / 'tools/qualitylab/store'
    result = {}
    for locale in ('pt-BR', 'en-US'):
        path = base / locale / 'feature-graphic.png'
        info = png_info(path.read_bytes())
        if (info['width'], info['height'], info['depth'], info['color_type']) != (1024, 500, 8, 2):
            raise ValueError(f'{locale}: feature graphic must be 1024x500 RGB PNG, 8-bit/channel')
        listing = (base / locale / 'listing.md').read_bytes()
        result[locale] = dict(graphic=info, listing_sha256=sha(listing), **listing_fields(listing.decode('utf-8')))
    icon = png_info((root / 'app/src/main/ic_launcher-playstore.png').read_bytes())
    if (icon['width'], icon['height'], icon['depth'], icon['color_type']) != (512, 512, 8, 6) or icon['bytes'] > 1024*1024:
        raise ValueError('Play icon must be 512x512 RGBA PNG and no larger than 1024 KiB')
    return dict(status='TECHNICAL_CHECKS_PASSED', icon=icon, locales=result,
                visual_audience_and_live_standard_bronze='PENDING_HUMAN_REVIEW')


def online_markers(log):
    # Only export boolean evidence, not raw logs, identifiers or error body.
    return {
        **{f'demo_{fmt}_loaded': bool(re.search(rf'StackFactoryAds\s*:.*?\b{fmt} \| loaded\b', log))
           for fmt in ('banner', 'interstitial', 'rewarded')},
        'analytics_enable_requested': bool(re.search(r'StackTelemetry\s*:.*analytics_collection_enabled=true\b', log)),
        'game_started_logged': bool(re.search(r'StackTelemetry\s*:.*analytics_event=sf_game_started\b', log)),
        'game_finished_logged': bool(re.search(r'StackTelemetry\s*:.*analytics_event=sf_game_finished\b', log)),
    }


def exact_instrument(text, cls, method):
    legacy.verify_instrument(text, 1)
    if re.findall(r'(?m)^INSTRUMENTATION_STATUS: class=([^\r\n]+)', text) != [cls, cls]:
        raise RuntimeError('Unexpected instrumentation class')
    if re.findall(r'(?m)^INSTRUMENTATION_STATUS: test=([^\r\n]+)', text) != [method, method]:
        raise RuntimeError('Unexpected instrumentation method')


def adb_device_inventory(text):
    """Parse the actual table; accept CRLF and never infer a ready device."""
    header = False
    entries = []
    for raw in text.splitlines():
        line = raw.strip()
        if line == 'List of devices attached':
            if header:
                raise RuntimeError('ADB returned duplicate device tables')
            header = True
            continue
        if not header or not line:
            continue
        fields = line.split(None, 1)
        if len(fields) != 2:
            raise RuntimeError('ADB device table malformed; run adb devices -l')
        serial, state = fields
        # "no permissions ..." may contain additional text; do not store it.
        if state.startswith('no permissions'):
            state = 'no permissions'
        elif state not in ('device', 'offline', 'unauthorized', 'bootloader', 'recovery',
                           'sideload', 'rescue', 'connecting', 'authorizing', 'unknown'):
            state = 'unknown'
        entries.append((serial, state))
    if not header:
        raise RuntimeError('ADB device table not found; run adb devices -l')
    return entries


def require_dedicated_inventory(entries, serial):
    target = [state for identifier, state in entries if identifier == serial]
    # Store safe diagnostics, never the serials of unexpected physical devices.
    emulators = [identifier for identifier, _ in entries
                 if identifier != serial and re.fullmatch(r'emulator-\d+', identifier)]
    others = len(entries) - len(target)
    report = dict(requested_serial=serial, listed_devices=len(entries),
                  target_state=target[0] if len(target) == 1 else 'missing_or_ambiguous',
                  other_devices=others, other_emulators=emulators)
    if not target:
        report['error'] = f'{serial} nao encontrado. Abra o AVD e confira adb devices -l.'
        if emulators:
            report['error'] += ' Emuladores detectados: ' + ', '.join(emulators)
    elif len(target) != 1:
        report['error'] = f'Serial {serial} ambiguo; confira adb devices -l.'
    elif target[0] != 'device':
        report['error'] = f'{serial} esta {target[0]}; aguarde ficar device.'
    elif others:
        report['error'] = f'{others} outro(s) dispositivo(s) listado(s). Desconecte-os; mantenha somente {serial}.'
    return report


class Gate:
    def __init__(self, root, serial, folder):
        self.root, self.serial, self.folder = root, serial, folder
        self.adb = legacy.find_adb()
        os.environ['PATH'] = str(Path(self.adb).parent) + os.pathsep + os.environ.get('PATH', '')
        self.summary = {'schema': 1, 'steps': {}, 'production_status': 'NOT_APPROVED',
                        'cloud_debugview_delivery': 'PENDING_CONSOLE',
                        'live_google_oauth_and_recovery': 'PENDING_REAL_PROVIDER',
                        'commercial_ad_fill': 'PENDING_AUTHORIZED_TEST_TRACK',
                        'actual_release_and_play_listings': 'PENDING_REVIEW',
                        'aab_generated': False, 'uploaded': False}

    def save(self):
        (self.folder/'summary.json').write_text(json.dumps(self.summary, indent=2, ensure_ascii=False), encoding='utf-8')

    def step(self, name, action):
        self.progress.begin(name)
        started = time.monotonic()
        passed = False
        try:
            result = action()
            self.summary['steps'][name] = result or {'status': 'PASSED'}
            passed = True
        except BaseException as exc:
            self.summary['steps'][name] = {'status': 'FAILED', 'error': str(exc)}
            raise
        finally:
            self.summary['steps'][name]['seconds'] = round(time.monotonic()-started, 2)
            self.progress.finish(passed)
            self.save()

    def logged(self, args, path, timeout, title, cwd=None, goal=None):
        self.progress.job(title, goal)
        try:
            return legacy.run_logged(args, path, cwd=cwd or self.root, timeout=timeout,
                                     progress=self.progress.tick)
        finally:
            if goal is None:
                self.progress.end_job()
            else:
                # The timed workload is not credited until its JUnit and
                # regression evidence is subsequently verified.
                self.progress.clear()

    def cmd(self, *args, timeout=30):
        return subprocess.check_output(args, cwd=self.root, stderr=subprocess.DEVNULL, timeout=timeout).decode('utf-8', 'replace').strip()

    def dev(self, label, *args):
        return self.logged([self.adb, '-s', self.serial, *args], self.folder/(label+'.log'), 60, label)

    def device(self, *args):
        return self.cmd(self.adb, '-s', self.serial, *args)

    def check(self):
        if not re.fullmatch(r'emulator-\d+', self.serial):
            raise RuntimeError('Dedicated emulator required')
        inventory = adb_device_inventory(self.cmd(self.adb,'devices'))
        report = require_dedicated_inventory(inventory, self.serial)
        self.summary['device_preflight'] = report
        self.save()
        if 'error' in report:
            raise RuntimeError(report['error'])
        if self.device('shell','getprop','ro.kernel.qemu') != '1':
            raise RuntimeError('O dispositivo selecionado nao foi confirmado como emulador Android.')
        if self.device('shell','getprop','sys.boot_completed') != '1':
            raise RuntimeError('Aguarde o boot do emulador e desbloqueie a tela.')
        if self.cmd('git','branch','--show-current') != 'fix/compliance-v1.9.1' or self.cmd('git','status','--porcelain'):
            raise RuntimeError('Switch to the clean compliance branch; no files will be reset')
        self.head = self.cmd('git','rev-parse','HEAD')
        self.summary.update(commit=self.head, serial=self.serial)
        self.save()

    def network(self):
        return (self.device('shell','settings','get','global','airplane_mode_on'),
                self.device('shell','settings','get','global','wifi_on'))

    def set_network(self, state):
        # Only change the dedicated emulator; never change host networking or another device.
        a, w = state
        if a not in ('0','1') or w not in ('0','1','2'):
            raise RuntimeError(f'Unsupported network state: {state}')
        if self.network()[0] != a:
            self.device('shell','cmd','connectivity','airplane-mode','enable' if a == '1' else 'disable')
        if self.network()[1] != w:
            self.device('shell','svc','wifi','disable' if w == '0' else 'enable')
        for _ in range(15):
            if self.network() == state:
                return
            time.sleep(1)
        raise RuntimeError(f'Emulator network state not confirmed: expected {state}; check manually')

    def offline(self):
        if self.network() != ('1','0'):
            raise RuntimeError('Dedicated emulator is not offline')

    def instrument(self, cls, method, extra=(), timeout=400, label=None, goal=None):
        log = self.folder/((label or method)+'.log')
        text = self.logged([self.adb,'-s',self.serial,'shell','am','instrument','-w','-r',
                            '-e','class',cls+'#'+method,*extra,RUNNER], log, timeout,
                           f'Partida de {duration(goal)}' if goal else method, goal=goal)
        exact_instrument(text, cls, method)
        return text

    def compliance(self, highest):
        self.offline()
        args = ['powershell.exe','-NoProfile','-ExecutionPolicy','Bypass','-File',
                str(self.root/'tools/qualitylab/HOMOLOGAR-COMPLIANCE.ps1'),
                '-DeviceTests','-DedicatedOfflineEmulator','-Serial',self.serial]
        if highest is not None:
            args += ['-HighestUsedVersionCode',str(highest)]
        output = self.logged(args, self.folder/'homologar.log', 7200, 'Compliance Android')
        matches = re.findall(r'(?m)^Report: (.+summary\.json)\s*$', output)
        if len(matches) != 1:
            raise RuntimeError('Missing unique compliance report')
        report = Path(matches[0]).resolve()
        report.relative_to(self.root/'.qualitylab')
        data = json.loads(report.read_text(encoding='utf-8-sig'))
        if data.get('commit') != self.head or data.get('automated_checks') != 'LOCAL_AND_SELECTED_DEVICE_PASSED':
            raise RuntimeError('Compliance report did not prove selected Android and Release checks')
        return dict(status='PASSED', evidence=str(report.relative_to(self.root)))

    def verify_installed(self):
        source=(self.root/'app/build.gradle.kts').read_text(encoding='utf-8')
        name=re.search(r'(?m)^\s*versionName\s*=\s*"([^"]+)"', source)
        code=re.search(r'(?m)^\s*versionCode\s*=\s*(\d+)', source)
        installed=self.device('shell','dumpsys','package',PACKAGE)
        if (not name or not code or
                not re.search(r'(?m)^\s*versionName='+re.escape(name[1])+r'\s*$',installed) or
                not re.search(r'(?m)^\s*versionCode='+re.escape(code[1])+r'\b',installed) or
                not re.search(r'(?mi)(?:pkgFlags|flags)=\[[^\]]*\bDEBUGGABLE\b',installed)):
            raise RuntimeError('Installed debug package version differs from the candidate')
        paths=self.device('shell','pm','path',PACKAGE).splitlines()
        bases=[x.removeprefix('package:') for x in paths if x.startswith('package:') and x.endswith('/base.apk')]
        local=self.root/'app/build/outputs/apk/debug/app-debug.apk'
        if len(bases)!=1 or not local.is_file():
            raise RuntimeError('Cannot identify exact debug APK')
        observed=self.device('shell','sha256sum',bases[0]).split()[0].lower()
        expected=sha(local.read_bytes())
        if observed!=expected:
            raise RuntimeError('Installed APK bytes do not match candidate')
        return dict(status='PASSED',versionName=name[1],versionCode=int(code[1]),sha256=expected)

    def auth(self):
        self.offline()
        # ADB setup/cleanup has its own jobs; the Firebase process reports scenario counts.
        return account_lab.run_auth_lab(self.root,self.folder,self.adb,self.serial,self.dev,
                                        methods=account_lab.RELEASE_AUTH_METHODS,
                                        progress=self.progress.auth_tick)

    def regression(self, extended):
        self.offline()
        cls=PREFIX+'QualityGameplayTest'
        for method,via in (('pauseRoundTripTouch','touch'),('pauseRoundTripSemantic','semantic')):
            legacy.verify_round_trip(self.instrument(cls,method,timeout=240),via)
        durations=(120,600,1800) if extended else (120,)
        for seconds in durations:
            log=self.instrument(cls,'automatedHumanLikePlay',('-e','seconds',str(seconds),'-e','seed','42'),
                                timeout=seconds+180,label=f'gameplay-{seconds}s',goal=seconds)
            legacy.verify_regression(log,seconds)
            self.progress.end_job(verified_goal=seconds)
            self.progress.notice(f'  OK | partida de {duration(seconds)} validada', 'ok')
        return dict(status='PASSED',seconds=list(durations),round_trips=['touch','semantic'])

    def capture(self):
        self.offline()
        run = uuid.uuid4().hex[:16]
        base = 'files/qualitylab-store/'+run
        log = self.instrument(PREFIX+'QualityGameplayTest','captureStoreReview',('-e','sfCaptureRun',run),timeout=240)
        folder = self.folder/'store-review'
        folder.mkdir()
        records = []
        for name in CAPTURES:
            if f'SF_AUTO STORE_CAPTURED {name}' not in log:
                raise RuntimeError('Missing capture marker: '+name)
            data = subprocess.check_output([self.adb,'-s',self.serial,'exec-out','run-as',PACKAGE,'cat',base+'/'+name+'.png'], timeout=30)
            info = png_info(data)
            (folder/(name+'.png')).write_bytes(data)
            records.append(dict(file=name+'.png',review_only=True,**info))
        # Delete only this run's on-device files after every copy was verified.
        for name in CAPTURES:
            self.device('shell','run-as',PACKAGE,'rm',base+'/'+name+'.png')
        self.device('shell','run-as',PACKAGE,'rmdir',base)
        return dict(status='CAPTURED_DEBUG_REVIEW_ONLY', screenshots=records,
                    missing_release_screens=['skills','results','technique','avatar','rewards'],
                    review='Visual inspection and actual release captures still required.')

    def online(self):
        if self.network()[0] != '0':
            raise RuntimeError('Restore Internet on the dedicated emulator first')
        self.progress.notice('ACAO MANUAL: no emulador, informe idade adulta sintetica, entre com conta Firebase de teste autorizada e habilite estatisticas explicitamente. Nao use credenciais pessoais nem clique em anuncios.', 'attention')
        old = self.device('shell','getprop','debug.firebase.analytics.app')
        stamp = self.device('shell','date','+%m-%d_%H:%M:%S').replace('_',' ')+'.000'
        if not re.fullmatch(r'\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.000',stamp):
            raise RuntimeError('Could not establish device log time')
        changed = False
        try:
            self.device('shell','am','force-stop',PACKAGE)
            changed = True
            self.device('shell','setprop','debug.firebase.analytics.app',PACKAGE)
            self.instrument(PREFIX+'LiveIntegrationUiTest','authenticatedDemoGame',('-e','sfLiveIntegration','demo-only'),timeout=420)
            log = self.device('logcat','-d','-v','threadtime','-T',stamp,'-s','StackFactoryAds:V','StackTelemetry:V')
            evidence = online_markers(log)
            result = dict(status='LOCAL_SDK_CALLBACKS_PASSED' if all(evidence.values()) else 'INCOMPLETE',
                          **evidence, authenticated_test_session=True,
                          cloud_debugview_delivery='PENDING_CONSOLE', commercial_ad_fill='NOT_TESTED')
            if not all(evidence.values()):
                self.summary['online_partial_evidence'] = result
                raise RuntimeError('Not all demo ad/Analytics callbacks observed; inspect network and SDK. No live delivery certified.')
            return result
        finally:
            if changed:
                try:
                    self.device('shell','am','force-stop',PACKAGE)
                finally:
                    self.device('shell','setprop','debug.firebase.analytics.app',old or '.none.')

    def self_tests(self):
        self.logged([sys.executable,'-m','unittest','test_release_gate','test_account_lab.AuthRunnerTests','-v'],
                    self.folder/'automation-self-tests.log',120,'Testes Python',cwd=Path(__file__).resolve().parent)
        return dict(status='PASSED')

    def run(self, highest, live, extended=False):
        self.progress = Progress(live, extended)
        self.progress.notice('STACKFACTORY | RELEASE GATE | modo ' + ('ESTENDIDO' if extended else 'PADRAO'))
        self.progress.notice('Jogabilidade programada: ' + duration(sum(self.progress.goals)) +
                             ' (mais build, testes e eventuais interacoes manuais).')
        self.progress.begin('preflight')
        try:
            self.check()
        except BaseException:
            self.progress.finish(False)
            raise
        self.progress.finish(True)
        self.step('automation_self_tests',lambda: self.self_tests())
        self.step('store_material_technical',lambda: store_audit(self.root))
        account_lab.firebase_command(self.root)  # fail early rather than after a long build
        original = self.network()
        if live and original[0] != '0':
            raise RuntimeError('Start with Internet enabled if requesting the online phase')
        try:
            self.set_network(('1','0'))
            self.step('android_release_and_device',lambda: self.compliance(highest))
            self.step('installed_debug_artifact',self.verify_installed)
            self.step('firebase_auth_emulator',self.auth)
            self.step('gameplay_regression',lambda: self.regression(extended))
            self.step('store_debug_capture',self.capture)
        finally:
            try:
                self.set_network(original)
                self.summary['emulator_network_restored'] = True
            except Exception as exc:
                self.summary['emulator_network_restored'] = False
                self.summary['network_restore_error'] = str(exc)
                self.save()
                raise
            self.save()
        if live:
            self.step('online_demo_and_analytics',self.online)
        else:
            self.summary['steps']['online_demo_and_analytics'] = {'status':'NOT_REQUESTED'}
        def check_final():
            if self.cmd('git','rev-parse','HEAD') != self.head or self.cmd('git','status','--porcelain'):
                raise RuntimeError('Source changed during validation')
            return {'status':'PASSED'}
        self.step('final_integrity', check_final)
        self.summary['automation_status'] = 'REQUESTED_STEPS_PASSED'
        self.summary['elapsed_seconds'] = round(time.monotonic()-self.progress.start_time,2)
        self.save()
        self.progress.notice('AUTOMACAO CONCLUIDA | ' + duration(self.summary['elapsed_seconds']) +
                             ' | Publicacao ainda nao aprovada; confira o relatorio.')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--serial',default='emulator-5554')
    p.add_argument('--dedicated-emulator',action='store_true',required=True,help='Explicitly confirm no personal account or valuable data in the emulator')
    p.add_argument('--live',action='store_true',help='Also test demo ad callbacks and Analytics after manual test-account login and consent')
    p.add_argument('--highest-used-version-code',type=int)
    p.add_argument('--extended',action='store_true',help='Also run 600s and 1800s gameplay regression (about 40 extra minutes)')
    args=p.parse_args()
    if os.name != 'nt':
        p.error('This device runner targets Windows PowerShell + Android SDK')
    root=Path(__file__).resolve().parents[2]
    folder=root/'.qualitylab'/('release-gate-'+datetime.now(timezone.utc).strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8])
    folder.mkdir(parents=True)
    gate=None
    try:
        gate=Gate(root,args.serial,folder)
        gate.run(args.highest_used_version_code,args.live,args.extended)
        return 0
    except (Exception, KeyboardInterrupt) as exc:
        if gate:
            gate.summary['automation_status']='FAILED'
            gate.summary['failure']=str(exc)
            if hasattr(gate, 'progress'):
                gate.progress.clear()
                gate.summary['elapsed_seconds']=round(time.monotonic()-gate.progress.start_time,2)
            gate.save()
        print(f'FAILED: {exc}',flush=True)
        return 1
    finally:
        print(f'Report: {folder/"summary.json"}',flush=True)


if __name__=='__main__':
    raise SystemExit(main())
