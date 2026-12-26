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
from quality_progress import Progress, duration, COMPLIANCE_STEPS

PACKAGE = 'com.diegoluan.stackfactory'
PREFIX = PACKAGE + '.'
RUNNER = PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'
CAPTURES = ('01-login', '02-menu', '03-gameplay', '04-pause')
MAX_PNG = 20 * 1024 * 1024
RENDERER_CHECKS = (
    ('DedicatedSurfaceTest','detachNeverWaitsForRasterWorker'),
    ('DedicatedSurfaceTest','repeatedDetachAndRemountRejectsRetiredFrames'),
    ('DedicatedSurfaceTest','hybridSurfaceMovesPausesAndReceivesPhysicalTap'),
    ('DedicatedRasterTest','sharedPictureSurvivesNextSceneAndWorkerCloseWithoutMutation'),
    ('DedicatedRasterTest','cachedFramePreservesGeometryAndMetalAcrossMoves'),
)


class GameplaySignalFailure(RuntimeError):
    pass


class GameplaySignalWatchdog:
    """A failed screen or 90s without any game evidence must not wait for the full soak."""
    def __init__(self):
        self.last_signal = 0.0
        self.failed = False

    def tick(self, elapsed, lines):
        # run_logged also drains the last output in finally; never mask the first failure.
        if self.failed:
            return
        for line in lines:
            if line.startswith('SF_AUTO SCREEN_DIAGNOSTIC '):
                self.failed=True
                reason=re.search(r'\breason=([a-z_]+)',line)
                detail=reason[1] if reason else 'unknown'
                raise GameplaySignalFailure(f'Gameplay screen diagnostic: {detail}; collecting evidence now')
            if line.startswith('SF_AUTO '):
                self.last_signal=elapsed
        if elapsed-self.last_signal >= 90:
            self.failed=True
            raise GameplaySignalFailure('No gameplay evidence for 90s; collecting evidence now')


def verify_menu_exit(log, smoke=False):
    """Require an actual, ordered request, optional confirmation and verified menu."""
    lines=log.splitlines()
    events=[line for line in lines if line.startswith((
        'SF_AUTO EXIT_REQUEST ', 'SF_AUTO EXIT_DIALOG_VISIBLE ', 'SF_AUTO EXIT_CONFIRM_TAPPED ',
        'SF_AUTO RETURN_MENU_CONFIRMED ', 'SF_AUTO EXIT_ROUND_TRIP_CONFIRMED ',
        'SF_AUTO EXIT_FINISHED_', 'SF_AUTO EXIT_RESTART_'))]
    def sequence(route):
        expected=[f'SF_AUTO EXIT_REQUEST route={route}']
        if route!='finished':
            expected.extend((f'SF_AUTO EXIT_DIALOG_VISIBLE route={route}',
                         f'SF_AUTO EXIT_CONFIRM_TAPPED route={route}'))
        return expected+[f'SF_AUTO RETURN_MENU_CONFIRMED route={route}']
    if smoke:
        if lines.count('SF_AUTO PAUSE_POLICY_SMOKE_OK')!=1:
            raise RuntimeError('Missing unique pause policy smoke evidence')
        if lines.count('SF_AUTO EXIT_DEFEAT_POLICY_OK')!=1:
            raise RuntimeError('Missing unique natural defeat policy smoke evidence')
        def defeat_evidence(phase):
            pattern=rf'SF_AUTO EXIT_{phase}_REACHED taps=([1-9][0-9]*) lifeLosses=([1-9][0-9]*) lives=0 skills=([0-9]+)'
            return [line for line in events if (m:=re.fullmatch(pattern,line)) and int(m[2])<=int(m[1])]
        finished=defeat_evidence('FINISHED')
        restarted=defeat_evidence('RESTART')
        valid=len(finished)==len(restarted)==1 and any(events==sequence('hud')+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=playing route=hud']
            +sequence(route)+[f'SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=paused route={route}',
            'SF_AUTO EXIT_FINISHED_PLAYING',finished[0]]+sequence('finished')
            +['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=finished route=finished',
            'SF_AUTO EXIT_RESTART_PLAYING',restarted[0],'SF_AUTO EXIT_RESTART_TAPPED']
            +sequence('hud')+['SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=restarted route=hud']
            for route in ('hud','pause'))
    else:
        valid=any(events==sequence(route) for route in ('hud','pause','skill','finished'))
        if valid:
            counters=[i for i,line in enumerate(lines) if line.startswith('SF_AUTO COUNTS ')]
            done=[i for i,line in enumerate(lines) if line=='SF_AUTO DONE']
            valid=(len(counters)==len(done)==1 and
                   counters[0]<lines.index(events[0])<lines.index(events[-1])<done[0])
    if not valid:
        raise RuntimeError('Missing or invalid verified return-to-menu sequence')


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


class DeviceNotReady(RuntimeError):
    """Temporary missing/offline/booting transport, not a failed app test."""


def report_path(root, candidate):
    report = Path(candidate).resolve()
    base = (root / '.qualitylab').resolve()
    if report.parent.parent != base or not report.parent.name.startswith('compliance-') or report.name != 'summary.json':
        raise RuntimeError('Evidence must be a compliance summary.json inside this project .qualitylab.')
    return report


def check_compliance_report(root, candidate, commit, expected, steps):
    report = report_path(root, candidate)
    data = json.loads(report.read_text(encoding='utf-8-sig'))
    if (data.get('commit') != commit or data.get('branch') != 'release/1.9.6-advertising-id'
            or data.get('automated_checks') != expected):
        raise RuntimeError('Compliance evidence not successful for this exact candidate.')
    rows = data.get('steps', [])
    if [row.get('name') for row in rows] != list(steps) or any(row.get('exit_code') != 0 for row in rows):
        raise RuntimeError('Compliance evidence is missing successful substeps.')
    config_hash = sha((root/'app/google-services.json').read_bytes())
    if str(data.get('firebase_config_sha256', '')).lower() != config_hash:
        raise RuntimeError('Firebase configuration differs from compliance evidence.')
    return report, data


def validate_local_evidence(root, candidate, commit):
    report, data = check_compliance_report(root, candidate, commit, 'LOCAL_ONLY_PASSED', COMPLIANCE_STEPS[:10])
    manifest = (report.parent/'build-hashes.json').read_bytes()
    if sha(manifest) != str(data.get('build_hashes_sha256', '')).lower():
        raise RuntimeError('Build hash manifest differs from local compliance evidence.')
    records = json.loads(manifest.decode('utf-8-sig'))
    if not isinstance(records, list):
        raise RuntimeError('Invalid build hash manifest.')
    seen = set()
    categories = set()
    for record in records:
        name = record['path'].replace('\\', '/')
        if name in seen:
            raise RuntimeError('Duplicate build evidence path.')
        seen.add(name)
        # Device tests may legitimately rebuild debug APKs. Recheck the stable
        # release APK, mapping, lint and unit-test reports; debug is independently
        # built/installed and checked byte-for-byte by the device phase.
        if name.startswith('app/build/outputs/apk/release/') and name.endswith('.apk'):
            category = 'release_apk'
        elif name == 'app/build/outputs/mapping/release/mapping.txt':
            category = 'mapping'
        elif name.startswith('app/build/test-results/testDebugUnitTest/') and name.endswith('.xml'):
            category = 'debug_unit'
        elif name.startswith('app/build/test-results/testReleaseUnitTest/') and name.endswith('.xml'):
            category = 'release_unit'
        elif name == 'app/build/reports/lint-results-release.xml':
            category = 'release_lint'
        else:
            continue
        file = legacy.safe_path(root, name)
        if not file.is_file() or sha(file.read_bytes()) != str(record['sha256']).lower():
            raise RuntimeError('Local build evidence missing or changed: ' + name)
        categories.add(category)
    if categories != {'release_apk','mapping','debug_unit','release_unit','release_lint'}:
        raise RuntimeError('Local report lacks required APK, mapping, lint or unit-test evidence.')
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
            return self.summary['steps'][name]
        except BaseException as exc:
            self.summary['steps'][name] = {'status': 'FAILED', 'error': str(exc)}
            raise
        finally:
            self.summary['steps'][name]['seconds'] = round(time.monotonic()-started, 2)
            self.progress.finish(passed)
            self.save()

    def logged(self, args, path, timeout, title, cwd=None, goal=None):
        self.progress.job(title, goal)
        watchdog=GameplaySignalWatchdog() if goal is not None else None
        def tick(elapsed, lines):
            self.progress.tick(elapsed,lines)
            if watchdog is not None:
                watchdog.tick(elapsed,lines)
        try:
            return legacy.run_logged(args, path, cwd=cwd or self.root, timeout=timeout, progress=tick)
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

    def device(self, *args, timeout=30):
        return self.cmd(self.adb, '-s', self.serial, *args, timeout=timeout)

    def check_source(self):
        if not re.fullmatch(r'emulator-\d+', self.serial):
            raise RuntimeError('Dedicated emulator required')
        if self.cmd('git','branch','--show-current') != 'release/1.9.6-advertising-id' or self.cmd('git','status','--porcelain'):
            raise RuntimeError('Switch to the clean release/1.9.6-advertising-id branch; no files will be reset')
        self.head = self.cmd('git','rev-parse','HEAD')
        self.summary.update(commit=self.head, serial=self.serial)
        self.save()

    def check_device(self, report_key='device_preflight'):
        if not re.fullmatch(r'emulator-\d+', self.serial):
            raise RuntimeError('Dedicated emulator required')
        try:
            inventory = adb_device_inventory(self.cmd(self.adb,'devices',timeout=5))
            report = require_dedicated_inventory(inventory, self.serial)
            self.summary[report_key] = report
            self.save()
            if 'error' in report:
                if not report['other_devices'] and report['target_state'] in (
                        'missing_or_ambiguous','offline','connecting','authorizing'):
                    raise DeviceNotReady(report['error'])
                raise RuntimeError(report['error'])
            if self.device('shell','getprop','ro.kernel.qemu',timeout=5) != '1':
                raise RuntimeError('O dispositivo selecionado nao foi confirmado como emulador Android.')
            if self.device('shell','getprop','sys.boot_completed',timeout=5) != '1':
                raise DeviceNotReady('Aguarde o boot do emulador e desbloqueie a tela.')
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
            raise DeviceNotReady(f'ADB perdeu contato com {self.serial}; confira adb devices -l.') from exc
        return report

    def check(self):
        # Compatibility for diagnostic callers; the gate now builds before device access.
        self.check_device()
        self.check_source()

    def avd_identity(self):
        response = self.device('emu','avd','name',timeout=5)
        # Windows ADB 37.0.1 can return CR CR LF (b'Pixel_9\r\r\nOK\r\r\n').
        # Normalize only line endings; unexpected extra content still fails closed.
        lines = re.sub(r'\r+\n', '\n', response).splitlines()
        if (len(lines) != 2 or lines[1].strip() != 'OK'
                or not re.fullmatch(r'[A-Za-z0-9_.-]+', lines[0].strip())
                or lines[0].strip() == 'OK'):
            raise RuntimeError('Nao foi possivel confirmar a identidade do AVD: resposta inesperada do console.')
        name = lines[0].strip()
        boot_name = self.device('shell','getprop','ro.boot.qemu.avd_name',timeout=5)
        # Older emulators may not expose this optional property; otherwise both
        # independent sources must agree before any network changes.
        if boot_name and boot_name != name:
            raise RuntimeError('Identidade do AVD diverge entre console e Android; nenhuma mudanca de rede sera feita.')
        return name

    def wait_for_device(self, timeout, expected_avd=None, online=False, report_key='device_preflight'):
        deadline = time.monotonic()+timeout
        last_notice = -10_000.0
        while True:
            try:
                report = self.check_device(report_key)
                identity = self.avd_identity()
                if expected_avd is not None and identity != expected_avd:
                    raise RuntimeError('O serial agora pertence a outro AVD; nenhuma mudanca de rede sera feita.')
                if online and self.network()[0] != '0':
                    raise DeviceNotReady('Desative o modo aviao e ligue a internet do AVD.')
                return report, identity
            except (DeviceNotReady, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
                remaining = max(0, deadline-time.monotonic())
                if remaining <= 0:
                    raise RuntimeError(f'AVD nao ficou pronto dentro de {timeout}s: {exc}') from exc
                now = time.monotonic()
                if now-last_notice >= 5:
                    self.progress.notice(f'  Aguardando {self.serial} | limite {duration(remaining)} | {exc}', 'attention')
                    last_notice = now
                time.sleep(min(2,remaining))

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

    def compliance_command(self, highest, device_only=False):
        args = ['powershell.exe','-NoProfile','-ExecutionPolicy','Bypass','-File',
                str(self.root/'tools/qualitylab/HOMOLOGAR-COMPLIANCE.ps1')]
        if device_only:
            args += ['-DeviceTests','-SelectedDeviceTestsOnly','-DedicatedOfflineEmulator','-Serial',self.serial]
        if highest is not None:
            args += ['-HighestUsedVersionCode',str(highest)]
        output = self.logged(args, self.folder/('homologar-device.log' if device_only else 'homologar-local.log'),
                             7200, 'Compliance Android')
        matches = re.findall(r'(?m)^Report: (.+summary\.json)\s*$', output)
        if len(matches) != 1:
            raise RuntimeError('Missing unique compliance report')
        return report_path(self.root, matches[0])

    def local_compliance(self, highest, reuse=None):
        if highest is not None and highest >= 16:
            raise RuntimeError('Play Console already used code 16 or higher. Increment versionCode first.')
        path = report_path(self.root,reuse) if reuse else self.compliance_command(highest)
        report = validate_local_evidence(self.root,path,self.head)
        self.progress.notice(f'  Evidencia local aprovada: {report}', 'ok')
        return dict(status='PASSED_REUSED_LOCAL_REPORT' if reuse else 'PASSED',
                    evidence=str(report.relative_to(self.root)), report_sha256=sha(report.read_bytes()))

    def prepare_device(self, timeout, live, apk_smoke=False):
        message = ('  Teste de instalacao com APKs existentes; abra e desbloqueie o AVD descartavel.'
                   if apk_smoke else
                   '  Build local concluido. Abra agora o AVD descartavel, desbloqueie e habilite a internet.')
        self.progress.notice(message, 'attention')
        report, identity = self.wait_for_device(timeout, online=live)
        self.avd_name = identity
        self.summary['avd_name'] = identity
        self.save()
        self.progress.notice(f'  AVD confirmado: {identity} ({self.serial})', 'ok')
        return dict(status='PASSED',serial=self.serial,target_state=report['target_state'])

    def compliance(self, highest, local):
        self.offline()
        # Recheck the same local evidence after the user may have waited to start the AVD.
        report = validate_local_evidence(self.root,self.root/local['evidence'],self.head)
        if sha(report.read_bytes()) != local['report_sha256']:
            raise RuntimeError('Local compliance report changed before device tests.')
        device = self.compliance_command(highest,device_only=True)
        check_compliance_report(self.root,device,self.head,'SELECTED_DEVICE_PASSED',COMPLIANCE_STEPS[10:])
        return dict(status='PASSED',local_evidence=local['evidence'],evidence=str(device.relative_to(self.root)))

    def restore_network(self, original):
        # Never act on a replacement AVD that happened to receive the same serial.
        self.wait_for_device(45,expected_avd=self.avd_name,report_key='device_restore_preflight')
        self.set_network(original)

    def debug_artifacts(self):
        source=(self.root/'app/build.gradle.kts').read_text(encoding='utf-8')
        name=re.search(r'(?m)^\s*versionName\s*=\s*"([^"]+)"', source)
        code=re.search(r'(?m)^\s*versionCode\s*=\s*(\d+)', source)
        if not name or not code:
            raise RuntimeError('Cannot determine candidate version from build.gradle.kts')
        expected_name, expected_code = name[1], int(code[1])
        metadata_path = legacy.safe_path(self.root,'app/build/outputs/apk/debug/output-metadata.json')
        if not metadata_path.is_file():
            raise RuntimeError('Debug APK output-metadata.json is missing; build the candidate first')
        metadata = json.loads(metadata_path.read_text(encoding='utf-8-sig'))
        elements = metadata.get('elements', [])
        if (metadata.get('applicationId') != PACKAGE or metadata.get('variantName') != 'debug'
                or len(elements) != 1 or elements[0].get('type') != 'SINGLE'
                or elements[0].get('filters') != []
                or elements[0].get('versionName') != expected_name
                or elements[0].get('versionCode') != expected_code
                or elements[0].get('outputFile') != 'app-debug.apk'):
            raise RuntimeError('Debug APK build metadata differs from the candidate')
        artifacts = {}
        for package, relative in (
                (PACKAGE,'app/build/outputs/apk/debug/app-debug.apk'),
                (PACKAGE+'.test','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')):
            path = legacy.safe_path(self.root,relative)
            if not path.is_file() or not path.stat().st_size:
                raise RuntimeError('Missing compiled APK: '+relative)
            artifacts[package] = (path, sha(path.read_bytes()))
        return expected_name, expected_code, artifacts

    def assert_artifact_target(self):
        # UTP/Gradle may uninstall both APKs after connectedDebugAndroidTest.
        # Confirm the same dedicated, offline AVD before explicit reinstall.
        self.check_device('device_install_preflight')
        if self.avd_identity() != self.avd_name:
            raise RuntimeError('O AVD mudou antes da instalacao; nenhum APK sera instalado.')
        self.offline()

    def install_and_verify(self):
        expected = self.debug_artifacts()
        artifacts = expected[2]
        self.assert_artifact_target()
        self.progress.notice('  Reinstalando APKs de debug e instrumentacao apos a limpeza do Gradle.', 'attention')
        for index, (package, (path, digest)) in enumerate(artifacts.items(),1):
            self.assert_artifact_target()
            if sha(path.read_bytes()) != digest:
                raise RuntimeError('Compiled APK changed before installation: '+package)
            # No uninstall, data clearing, or downgrade. Grant runtime permissions
            # only on the disposable offline AVD, consistent with the game lab.
            output = self.logged([self.adb,'-s',self.serial,'install','-r','-t','-g',str(path)],
                                 self.folder/f'apk-install-{index}.log',180,
                                 f'APK {index}/2: {path.name}')
            if not any(line.strip() == 'Success' for line in output.splitlines()) or 'Failure [' in output:
                raise RuntimeError('ADB did not confirm APK installation: '+package)
            self.progress.notice(f'  APK {index}/2 instalado: {path.name}', 'ok')
        self.assert_artifact_target()
        result = self.verify_installed(expected)
        self.progress.notice('  APKs e runner verificados: versao debug e SHA-256 de ambos.', 'ok')
        return result

    def verify_installed(self, expected=None):
        expected_name, expected_code, artifacts = expected if expected is not None else self.debug_artifacts()
        installed = self.device('shell','dumpsys','package',PACKAGE)
        versions = set(re.findall(r'(?m)^\s*versionName=([^\r\n]+)',installed))
        codes = set(re.findall(r'(?m)^\s*versionCode=(\d+)\b',installed))
        if 'Unable to find package' in installed or not (versions or codes):
            raise RuntimeError('Debug APK is not installed: '+PACKAGE)
        if {v.strip() for v in versions} != {expected_name}:
            raise RuntimeError(f'Installed debug versionName differs; expected {expected_name}')
        if codes != {str(expected_code)}:
            raise RuntimeError(f'Installed debug versionCode differs; expected {expected_code}')
        if not re.search(r'(?mi)^\s*(?:pkgFlags|flags)\s*=\s*\[[^\]]*\bDEBUGGABLE\b',installed):
            raise RuntimeError('Installed application is not confirmed DEBUGGABLE')
        verified = {}
        for package, (local, digest) in artifacts.items():
            lines = [line.strip() for line in self.device('shell','pm','path',package).splitlines()
                     if line.strip()]
            # Both artifacts are single APKs. Do not accept split or ambiguous installs.
            if not lines:
                raise RuntimeError('APK is not installed: '+package)
            base = re.fullmatch(r'package:(/data/app/[A-Za-z0-9_@=./+~-]+/base\.apk)', lines[0])
            if len(lines) != 1 or not base or '..' in base[1].split('/'):
                raise RuntimeError('Cannot identify exact installed base APK: '+package)
            tokens = self.device('shell','sha256sum',base[1]).split()
            if not tokens or not re.fullmatch(r'[a-fA-F0-9]{64}',tokens[0]):
                raise RuntimeError('Cannot obtain installed APK SHA-256: '+package)
            if tokens[0].lower() != digest:
                raise RuntimeError('Installed APK bytes do not match candidate: '+package)
            if sha(local.read_bytes()) != digest:
                raise RuntimeError('Compiled APK changed during verification: '+package)
            verified[package] = digest
        runner = f'instrumentation:{RUNNER} (target={PACKAGE})'
        registered = self.device('shell','pm','list','instrumentation')
        if [line.strip() for line in registered.splitlines() if line.strip() == runner] != [runner]:
            raise RuntimeError('Expected AndroidJUnitRunner not registered for StackFactory')
        return dict(status='PASSED',versionName=expected_name,versionCode=expected_code,
                    sha256=verified[PACKAGE],test_sha256=verified[PACKAGE+'.test'],
                    instrumentation=RUNNER)

    def auth(self):
        self.offline()
        # ADB setup/cleanup has its own jobs; the Firebase process reports scenario counts.
        return account_lab.run_auth_lab(self.root,self.folder,self.adb,self.serial,self.dev,
                                        methods=account_lab.RELEASE_AUTH_METHODS,
                                        progress=self.progress.auth_tick)

    def record_gameplay_check(self, label):
        path=self.folder/(label+'.log')
        self.summary.setdefault('gameplay_checks',{})[label] = dict(
            status='PASSED', evidence=path.name, sha256=sha(path.read_bytes()))
        self.save()

    def capture_gameplay_diagnostics(self, label):
        """Best-effort read-only diagnostics, never approve or replace a failing test."""
        result = {}
        self.summary['gameplay_diagnostics'] = result
        self.summary['gameplay_diagnostic_scope'] = 'RETAINED_ANDROID_RECORDS_MAY_INCLUDE_EARLIER_ANRS'
        try:
            self.check_device('diagnostic_preflight')
            if self.avd_identity() != self.avd_name:
                raise RuntimeError('AVD changed; diagnostics not collected')
        except Exception as exc:
            result['availability'] = type(exc).__name__
            self.save()
            return
        commands = (
            ('lastanr', ('shell','dumpsys','activity','lastanr')),
            ('anr-events', ('logcat','-b','events','-d','-v','threadtime','-s','am_anr')),
            ('anr-dropbox', ('shell','dumpsys','dropbox','--print','data_app_anr')),
        )
        for name,args in commands:
            try:
                raw = self.device(*args,timeout=25)
                if name == 'anr-events':
                    # Only events for the game, not other packages.
                    selected = '\n'.join(line for line in raw.splitlines()
                                         if re.search(r'(?<![\w.])'+re.escape(PACKAGE)+r'(?![\w.])',line))
                elif name == 'anr-dropbox':
                    entries = re.split(r'(?m)^={10,}\s*$',raw)
                    selected = '\n==========\n'.join(entry for entry in entries
                        if re.search(r'(?m)^(?:Process|Package):\s*'+re.escape(PACKAGE)+
                                     r'(?=[:\s]|$)',entry))
                else:
                    # The dedicated emulator's last ANR can be for another package.
                    selected = raw if re.search(r'(?<![\w.])'+re.escape(PACKAGE)+r'(?![\w.])',raw) else ''
                if not selected.strip():
                    result[name] = {'status':'NO_MATCHING_EVIDENCE'}
                    continue
                # Preserve bounded trace text without collecting a whole bugreport.
                data = selected.encode('utf-8')
                limit = 2*1024*1024
                path=self.folder/(label+'-'+name+'.txt')
                path.write_bytes(data[:limit])
                result[name] = dict(status='CAPTURED', evidence=path.name,
                                    sha256=sha(path.read_bytes()), truncated=len(data)>limit)
            except Exception as exc:
                result[name] = {'status':'UNAVAILABLE','error_type':type(exc).__name__}
        self.save()

    def collect_probe(self, label, run):
        """Read only this test's private pre-ANR samples from the verified AVD."""
        if not re.fullmatch(r'[a-f0-9]{16}',run):
            raise ValueError('Invalid ANR probe run')
        result = self.summary.setdefault('gameplay_probe',{})[label] = dict(run=run,samples={})
        try:
            self.check_device('probe_read_preflight')
            if self.avd_identity() != self.avd_name:
                raise RuntimeError('AVD changed; probe not collected')
        except Exception as exc:
            result['availability'] = type(exc).__name__
            self.save()
            return result
        for name in ('first','latest'):
            try:
                raw=self.device('shell','run-as',PACKAGE,'cat',
                                f'files/qualitylab-anr/{run}/{name}.txt',timeout=10)
                data=raw.encode('utf-8')
                if (len(data)>256*1024 or not raw.startswith(f'SF_ANR_PROBE run={run} ')
                        or 'thread=main state=' not in raw or not raw.endswith('SF_ANR_PROBE_END')):
                    raise ValueError('Invalid/incomplete pre-ANR snapshot')
                path=self.folder/(label+'-probe-'+name+'.txt')
                path.write_bytes(data)
                stall=re.search(r'\bstallMs=(\d+)',raw.splitlines()[0])
                result['samples'][name]=dict(status='CAPTURED',evidence=path.name,sha256=sha(data),
                                             stall_ms=int(stall[1]) if stall else None)
            except subprocess.CalledProcessError:
                result['samples'][name]=dict(status='NO_FILE_OR_UNAVAILABLE')
            except Exception as exc:
                result['samples'][name]=dict(status='UNAVAILABLE',error_type=type(exc).__name__)
        self.save()
        return result

    def probe_smoke(self, cls, label, run):
        log=self.instrument(cls,'responsivenessProbeSmoke',('-e','sfAnrRun',run),timeout=90,label=label)
        if f'SF_AUTO ANR_PROBE_SMOKE_OK run={run}' not in log.splitlines():
            raise RuntimeError('Pre-ANR probe smoke marker missing; rebuild the instrumentation APK')
        captured=self.collect_probe(label,run)
        sample=captured['samples'].get('first',{})
        if sample.get('status')!='CAPTURED':
            raise RuntimeError('Pre-ANR probe smoke stack not recovered; no long test started')
        if 'CountDownLatch' not in (self.folder/sample['evidence']).read_text(encoding='utf-8'):
            raise RuntimeError('Probe smoke did not recover the controlled main-thread stack')
        self.progress.notice('  Sonda ANR validada: pilha real da thread principal recuperada.', 'ok')

    def regression(self, extended, only_seconds=None, exit_only=False):
        self.offline()
        if exit_only and (extended or only_seconds is not None):
            raise ValueError('Menu smoke cannot include timed gameplay')
        cls=PREFIX+'QualityGameplayTest'
        round_trips=[] if exit_only or only_seconds is not None else [('pauseRoundTripTouch','touch'),('pauseRoundTripSemantic','semantic')]
        durations=() if exit_only else ((only_seconds,) if only_seconds is not None else ((120,600,1800) if extended else (120,)))
        label='returnMenuFromAllExitScenarios' if exit_only else 'responsiveness-probe-smoke'
        probe_run=None if exit_only else uuid.uuid4().hex[:16]
        try:
            if not exit_only:
                self.probe_smoke(cls,label,probe_run)
            # In the full gate, these are covered by the selected Android class tests.
            # An isolated soak must prove the corrected renderer before spending 30 minutes.
            if only_seconds is not None:
                probe_run=None
                for renderer_class,method in RENDERER_CHECKS:
                    label=method
                    self.instrument(PREFIX+'game.'+renderer_class,method,timeout=120)
                    self.record_gameplay_check(label)
                self.progress.notice('  Renderizador: ciclo de vida, pixels, toque e raster compartilhado validados.', 'ok')
            label='returnMenuFromAllExitScenarios'
            probe_run=None
            exit_smoke=self.instrument(cls,label,timeout=300)
            verify_menu_exit(exit_smoke,smoke=True)
            self.record_gameplay_check(label)
            self.progress.notice('  Menu: saida ativa, pausada, fim de jogo e apos reinicio confirmadas.', 'ok')
            for method,via in round_trips:
                label=method
                probe_run=None
                legacy.verify_round_trip(self.instrument(cls,method,timeout=240),via)
                self.record_gameplay_check(label)
            for seconds in durations:
                label=f'gameplay-{seconds}s'
                probe_run=uuid.uuid4().hex[:16]
                log=self.instrument(cls,'automatedHumanLikePlay',
                                    ('-e','seconds',str(seconds),'-e','seed','42','-e','sfAnrRun',probe_run),
                                    timeout=seconds+180,label=label,goal=seconds)
                if f'SF_AUTO ANR_PROBE_READY run={probe_run}' not in log.splitlines():
                    raise RuntimeError('Timed gameplay did not activate the pre-ANR probe')
                legacy.verify_regression(log,seconds)
                verify_menu_exit(log)
                captured=self.collect_probe(label,probe_run)
                if any((sample.get('stall_ms') or 0)>=10_000 for sample in captured['samples'].values()):
                    raise GameplaySignalFailure('Pre-ANR probe observed at least 10s of unresponsiveness')
                if any(sample.get('status')=='CAPTURED' for sample in captured['samples'].values()):
                    self.progress.notice('  ALERTA: sonda registrou lentidao da UI; confira o relatorio.', 'attention')
                self.record_gameplay_check(label)
                self.progress.end_job(verified_goal=seconds)
                self.progress.notice(f'  OK | partida de {duration(seconds)} validada', 'ok')
        except Exception as exc:
            path=self.folder/(label+'.log')
            raw=path.read_bytes() if path.is_file() else b''
            observed=raw.decode('utf-8',errors='replace')
            is_anr=bool(re.search(
                r'Input dispatching timed out|keyDispatchingTimedOut|ANR in '+re.escape(PACKAGE),
                observed,re.I))
            progress=re.findall(r'SF_AUTO PROGRESS elapsed=(\d+)s',observed)
            counts=re.findall(r'SF_AUTO COUNTS elapsedMs=(\d+)',observed)
            screen=re.findall(r'SF_AUTO SCREEN_DIAGNOSTIC reason=([a-z_]+)',observed)
            self.summary['gameplay_failure'] = dict(
                check=label, kind=('ANDROID_ANR' if is_anr else
                                   'GAMEPLAY_SIGNAL_FAILED' if isinstance(exc,GameplaySignalFailure) else
                                   'INSTRUMENTATION_OR_COVERAGE_FAILED'),
                evidence=path.name if path.is_file() else None,
                sha256=sha(raw) if raw else None,
                last_reported_seconds=int(progress[-1]) if progress else None,
                reported_timed_elapsed_ms=int(counts[-1]) if counts else None,
                screen_diagnostic_reason=screen[-1] if screen else None)
            self.progress.notice('  Capturando diagnosticos do Android antes de restaurar a rede.', 'attention')
            if probe_run is not None:
                try:
                    captured=self.collect_probe(label,probe_run)
                    if not is_anr and any((sample.get('stall_ms') or 0)>=10_000
                                          for sample in captured.get('samples',{}).values()):
                        self.summary['gameplay_failure']['kind']='UI_STALL_OBSERVED_DURING_RUN'
                except Exception as diagnostic_error:
                    self.summary['probe_read_error'] = type(diagnostic_error).__name__
            try:
                self.capture_gameplay_diagnostics(label)
            except Exception as diagnostic_error:
                self.summary['gameplay_diagnostic_error'] = type(diagnostic_error).__name__
            if label.startswith('gameplay-') or label=='returnMenuFromAllExitScenarios':
                # A killed host adb client need not terminate ActivityScenario on Android.
                # Stop only this verified disposable AVD's target, after diagnostics, before
                # restoring its network. Never clear app data or affect another device.
                try:
                    self.check_device('gameplay_cleanup_preflight')
                    if self.avd_identity()!=self.avd_name:
                        raise RuntimeError('AVD changed; no force-stop')
                    self.offline()
                    self.device('shell','am','force-stop',PACKAGE,timeout=15)
                    self.summary['gameplay_cleanup']='FORCE_STOPPED'
                except Exception as cleanup_error:
                    self.summary['gameplay_cleanup']='UNAVAILABLE'
                    self.summary['gameplay_cleanup_error']=type(cleanup_error).__name__
                self.save()
            if is_anr:
                raise RuntimeError(f'Android ANR: input sem resposta; confira {label}.log e diagnosticos.') from exc
            raise
        return dict(status='PASSED',seconds=list(durations),round_trips=[via for _,via in round_trips])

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
        self.logged([sys.executable,'-m','unittest','test_release_gate','test_validate','test_account_lab.AuthRunnerTests','-v'],
                    self.folder/'automation-self-tests.log',120,'Testes Python',cwd=Path(__file__).resolve().parent)
        return dict(status='PASSED')

    def run(self, highest, live, extended=False, wait_seconds=300, reuse_local=None, apk_smoke=False, soak_seconds=None, exit_smoke=False):
        modes = (apk_smoke, soak_seconds is not None, exit_smoke)
        individual = any(modes)
        if individual and (live or extended or reuse_local is not None or highest is not None):
            raise ValueError('Diagnostic mode checks existing artifacts only; no release validation options allowed')
        if sum(modes)>1 or (soak_seconds is not None and soak_seconds not in (120,600,1800)):
            raise ValueError('Invalid isolated diagnostic options')
        self.progress = Progress(live, extended)
        if individual:
            self.summary['mode'] = ('APK_SMOKE_EXISTING_ARTIFACTS_ONLY' if apk_smoke
                                    else 'EXIT_SMOKE_EXISTING_ARTIFACTS_ONLY' if exit_smoke
                                    else 'SOAK_DIAGNOSTIC_EXISTING_ARTIFACTS_ONLY')
            phases = ('preflight','emulator_ready','installed_debug_artifact')
            if soak_seconds is not None or exit_smoke:
                phases += ('gameplay_regression',)
            self.progress.phases = tuple(x for x in self.progress.phases if x[0] in phases)
            self.progress.goals = (soak_seconds,) if soak_seconds is not None else ()
            self.progress.notice('STACKFACTORY | APK SMOKE | sem build, sem jogabilidade, sem anuncios'
                                 if apk_smoke else
                                 'STACKFACTORY | MENU SMOKE | saidas ativa, pausada, fim de jogo e apos reinicio, sem anuncios'
                                 if exit_smoke else
                                 'STACKFACTORY | SOAK DIAGNOSTICO | sem build ou anuncios | '+duration(soak_seconds))
        else:
            self.progress.notice('STACKFACTORY | RELEASE GATE | modo ' + ('ESTENDIDO' if extended else 'PADRAO'))
            self.progress.notice('Jogabilidade programada: ' + duration(sum(self.progress.goals)) +
                                 ' (mais build, testes e eventuais interacoes manuais).')
        self.progress.begin('preflight')
        try:
            self.check_source()
            if individual:
                self.debug_artifacts()
            else:
                account_lab.firebase_command(self.root)
        except BaseException:
            self.progress.finish(False)
            raise
        self.progress.finish(True)
        if not individual:
            self.step('automation_self_tests',lambda: self.self_tests())
            self.step('store_material_technical',lambda: store_audit(self.root))
            local = self.step('android_local',lambda: self.local_compliance(highest,reuse_local))
        self.step('emulator_ready',lambda: self.prepare_device(wait_seconds,live,individual))
        self.check_device()
        if self.avd_identity() != self.avd_name:
            raise RuntimeError('O AVD mudou antes dos testes; nenhuma mudanca de rede sera feita.')
        original = self.network()
        if live and original[0] != '0':
            raise RuntimeError('Start with Internet enabled if requesting the online phase')
        self.summary['emulator_network_before'] = dict(airplane=original[0],wifi=original[1])
        self.save()
        primary = None
        try:
            self.set_network(('1','0'))
            if not individual:
                self.step('android_release_and_device',lambda: self.compliance(highest,local))
            self.step('installed_debug_artifact',self.install_and_verify)
            if not individual:
                self.step('firebase_auth_emulator',self.auth)
                self.step('gameplay_regression',lambda: self.regression(extended))
                self.step('store_debug_capture',self.capture)
            elif exit_smoke:
                self.step('gameplay_regression',lambda: self.regression(False,exit_only=True))
            elif soak_seconds is not None:
                self.step('gameplay_regression',lambda: self.regression(False,only_seconds=soak_seconds))
        except BaseException as exc:
            primary = exc
            raise
        finally:
            try:
                self.restore_network(original)
                self.summary['emulator_network_restored'] = True
            except BaseException as exc:
                self.summary['emulator_network_restored'] = False
                self.summary['network_restore_error'] = str(exc)
                self.progress.notice('ALERTA: rede do AVD nao restaurada; confira modo aviao e Wi-Fi manualmente.', 'attention')
                if primary is None:
                    raise
                # Python finally must not replace the actual failing step with cleanup error.
            finally:
                self.save()
        if individual:
            self.summary['automation_status'] = ('APK_SMOKE_ONLY_PASSED' if apk_smoke
                                                else 'EXIT_SMOKE_ONLY_PASSED' if exit_smoke
                                                else 'SOAK_DIAGNOSTIC_ONLY_PASSED')
            self.summary['elapsed_seconds'] = round(time.monotonic()-self.progress.start_time,2)
            self.save()
            self.progress.notice(('APK SMOKE' if apk_smoke else 'MENU SMOKE' if exit_smoke else 'SOAK DIAGNOSTICO') +
                                 ' APROVADO | artefatos existentes; nao certifica release.', 'ok')
            return
        if live:
            self.step('online_demo_and_analytics',self.online)
        else:
            self.summary['steps']['online_demo_and_analytics'] = {'status':'NOT_REQUESTED'}
        def check_final():
            if self.cmd('git','rev-parse','HEAD') != self.head or self.cmd('git','status','--porcelain'):
                raise RuntimeError('Source changed during validation')
            report = validate_local_evidence(self.root,self.root/local['evidence'],self.head)
            if sha(report.read_bytes()) != local['report_sha256']:
                raise RuntimeError('Local compliance report changed during validation')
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
    p.add_argument('--wait-for-emulator',type=int,default=300,choices=range(30,901),metavar='SECONDS',
                   help='Wait 30-900 seconds for the named disposable AVD after local build (default: 300)')
    p.add_argument('--soak-only',type=int,choices=(120,600,1800),metavar='SECONDS',
                   help='Run one isolated offline gameplay duration using existing verified APKs; no release approval')
    p.add_argument('--apk-smoke',action='store_true',
                   help='Only reinstall/verify existing debug and test APKs on an isolated AVD; no build or release approval')
    p.add_argument('--exit-smoke',action='store_true',
                   help='Verify active, paused, naturally finished and restarted exits on existing offline debug APKs; no timed gameplay or release approval')
    p.add_argument('--reuse-local-report',type=Path,
                   help='Reuse a successful same-commit LOCAL_ONLY_PASSED report with all verified build hashes')
    args=p.parse_args()
    modes=(args.apk_smoke,args.soak_only is not None,args.exit_smoke)
    if sum(modes)>1 or (any(modes) and
            (args.live or args.extended or args.reuse_local_report is not None
             or args.highest_used_version_code is not None)):
        p.error('Diagnostic modes cannot be combined with each other or release validation options')
    if os.name != 'nt':
        p.error('This device runner targets Windows PowerShell + Android SDK')
    root=Path(__file__).resolve().parents[2]
    folder=root/'.qualitylab'/(('apk-smoke-' if args.apk_smoke else 'exit-smoke-' if args.exit_smoke else 'soak-diagnostic-' if args.soak_only else 'release-gate-')+datetime.now(timezone.utc).strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8])
    folder.mkdir(parents=True)
    gate=None
    try:
        gate=Gate(root,args.serial,folder)
        gate.run(args.highest_used_version_code,args.live,args.extended,args.wait_for_emulator,args.reuse_local_report,args.apk_smoke,args.soak_only,args.exit_smoke)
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
