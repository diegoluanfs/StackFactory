"""Isolated Firebase Auth emulator runner. No credentials, live Firebase project or billing."""
from __future__ import annotations
import json, os, re, shutil, socket, subprocess, tempfile, time
from pathlib import Path
import validate as v
from workspace import location

PORT = 19099
PROJECT = 'demo-stackfactory-account'
AUTH_TEST = v.PACKAGE + '.auth.AccountFirebaseEmulatorTest'

def firebase_command(root):
    node = shutil.which('node')
    if not node:
        raise RuntimeError('Node.js not found; required for Firebase Auth Emulator.')
    candidates = [root/'node_modules/firebase-tools/lib/bin/firebase.js',
                  root/'functions/node_modules/firebase-tools/lib/bin/firebase.js']
    if os.environ.get('APPDATA'):
        candidates.append(Path(os.environ['APPDATA'])/'npm/node_modules/firebase-tools/lib/bin/firebase.js')
    cli = shutil.which('firebase.cmd') or shutil.which('firebase')
    if cli:
        p = Path(cli)
        candidates += [p.parent/'node_modules/firebase-tools/lib/bin/firebase.js', p.resolve()]
    for p in candidates:
        if p.is_file() and p.suffix == '.js':
            return [node, str(p.resolve())]
    raise RuntimeError('Firebase CLI not found. Install firebase-tools (npm install -g firebase-tools), then rerun. No live project is needed.')

def assert_port_free(port=PORT):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        if hasattr(socket,'SO_EXCLUSIVEADDRUSE'):
            sock.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
        try: sock.bind(('127.0.0.1',port))
        except OSError as e: raise RuntimeError('Local Auth port already in use; will not reuse an unknown server.') from e

def reverse_entries(text):
    # adb reverse --list typically reports transport plus local and remote sockets.
    return [tuple(line.split()[-2:]) for line in text.splitlines() if len(line.split())>=2]

def config():
    return {'emulators':{'auth':{'host':'127.0.0.1','port':PORT},'ui':{'enabled':False},'singleProjectMode':True}}

AUTH_METHODS = ('googleRegistrationLoginLogoutAndDistinctAccount', 'collisionDoesNotReplaceGuestUntilExplicitDecision', 'visitorLinkKeepsUidAndReloginRestoresIt')

RELEASE_AUTH_METHODS = AUTH_METHODS + ('registeredEmailCanReloginAndGuestCannotPlay', 'duplicateEmailDoesNotReplaceExistingAccount', 'passwordResetChangesPasswordAndPreservesUid')

CHILD_TEMPLATE = r'''import os, subprocess, sys
from pathlib import Path
# One fresh Android process per scenario; never reuse deleted FirebaseApp SDK state.
methods = __METHODS__
base = [os.environ['SF_ACCOUNT_ADB'], '-s', os.environ['SF_ACCOUNT_SERIAL']]
package = 'com.diegoluan.stackfactory'
log = Path(os.environ['SF_ACCOUNT_LOG'])
failed = False
with log.open('wb') as combined:
    for method in methods:
        part = log.with_name('auth_instrument_' + method + '.txt')
        with part.open('wb') as out:
            try:
                subprocess.run(base + ['shell', 'am', 'force-stop', package],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               check=True, timeout=30)
                result = subprocess.run(base + ['shell', 'am', 'instrument', '-w', '-r',
                    '-e', 'class', 'com.diegoluan.stackfactory.auth.AccountFirebaseEmulatorTest#' + method,
                    '-e', 'sfLocalAuth', 'demo-only',
                    package + '.test/androidx.test.runner.AndroidJUnitRunner'],
                    stdout=out, stderr=subprocess.STDOUT, timeout=180)
                if result.returncode:
                    failed = True
                    out.write(("\nADB_EXIT: %d\n" % result.returncode).encode())
            except (subprocess.SubprocessError, OSError) as exc:
                failed = True
                out.write(("\nAUTH_RUN_ERROR: %s\n" % exc).encode('utf-8', 'replace'))
        combined.write(("\n=== %s ===\n" % method).encode())
        combined.write(part.read_bytes())
        combined.flush()
sys.exit(2 if failed else 0)
'''
CHILD = CHILD_TEMPLATE.replace('__METHODS__', repr(AUTH_METHODS))

def verify_auth_runs(log, methods=AUTH_METHODS):
    for method in methods:
        part = log.with_name('auth_instrument_' + method + '.txt')
        if not part.is_file():
            raise RuntimeError('Missing auth scenario: ' + method)
        text = part.read_text(encoding='utf-8', errors='replace')
        if 'AUTH_RUN_ERROR:' in text or 'ADB_EXIT:' in text:
            raise RuntimeError('ADB failed in auth scenario: ' + method)
        v.verify_instrument(text, 1)
        classes = re.findall(r'(?m)^INSTRUMENTATION_STATUS: class=([^\r\n]+)', text)
        methods = re.findall(r'(?m)^INSTRUMENTATION_STATUS: test=([^\r\n]+)', text)
        if classes != [AUTH_TEST, AUTH_TEST] or methods != [method, method]:
            raise RuntimeError('Wrong auth scenario evidence: ' + method)

def run_auth_lab(root,folder,adb,serial,dev,methods=AUTH_METHODS,progress=None):
    if tuple(methods) not in (AUTH_METHODS, RELEASE_AUTH_METHODS):
        raise ValueError('Unsupported Auth test scenario set')
    methods = tuple(methods)
    if not re.fullmatch(r'emulator-\d+',serial): raise RuntimeError('Dedicated emulator required')
    cli=firebase_command(root)
    assert_port_free()
    endpoint=f'tcp:{PORT}'
    if any(a==endpoint for a,b in reverse_entries(dev('auth_reverse_before','reverse','--list'))):
        raise RuntimeError('Existing ADB reverse mapping; not overwritten')
    owned=False
    try:
        try:
            dev('auth_reverse_create','reverse','--no-rebind',endpoint,endpoint)
            owned=True
        except Exception as e:
            # Creation may have succeeded despite a lost response. Do not remove an ambiguous mapping.
            try: entries=reverse_entries(dev('auth_reverse_ambiguous','reverse','--list'))
            except Exception as check_error: raise RuntimeError('ADB reverse creation ambiguous; verify mapping before retry') from check_error
            if any(a==endpoint for a,b in entries): raise RuntimeError('ADB reverse creation ambiguous; inspect port 19099 before retry') from e
            raise
        if (endpoint,endpoint) not in reverse_entries(dev('auth_reverse_verify','reverse','--list')):
            raise RuntimeError('ADB reverse not confirmed')
        dev('auth_stop','shell','am','force-stop',v.PACKAGE)
        with tempfile.TemporaryDirectory(prefix='sf-auth-demo-',dir=location(root,'tmp')) as temp:
            work=Path(temp)
            (work/'firebase.json').write_text(json.dumps(config()),encoding='utf-8')
            (work/'auth_child.py').write_text(CHILD_TEMPLATE.replace('__METHODS__', repr(methods)),encoding='utf-8')
            log=(folder/'auth_instrument.txt').resolve()
            env={**os.environ,'SF_ACCOUNT_ADB':adb,'SF_ACCOUNT_SERIAL':serial,'SF_ACCOUNT_LOG':str(log)}
            # The demo project is fixed, never inferred from the user's cloud configuration.
            for name in ('FIREBASE_TOKEN','GOOGLE_APPLICATION_CREDENTIALS','FIREBASE_AUTH_EMULATOR_HOST','GCLOUD_PROJECT','GOOGLE_CLOUD_PROJECT'):
                env.pop(name,None)
            env['CI']='true'
            args=[*cli,'emulators:exec','--only','auth','--project',PROJECT,'--config','firebase.json','py -3.12 auth_child.py']
            if progress is None: print('RUN: isolated Firebase Auth Emulator + Android SDK tests',flush=True)
            with (folder/'auth_emulator.txt').open('wb') as out:
                proc=subprocess.Popen(args,cwd=work,env=env,stdout=out,stderr=subprocess.STDOUT)
                try:
                    started=time.monotonic()
                    if progress is not None: progress(0,len(methods))
                    while True:
                        try: code=proc.wait(timeout=1 if progress is not None else 15); break
                        except subprocess.TimeoutExpired:
                            elapsed=int(time.monotonic()-started)
                            if progress is not None:
                                # Counting completed invocations is presentation only;
                                # verify_auth_runs still requires each real JUnit result.
                                combined=log.read_text(encoding='utf-8',errors='replace') if log.exists() else ''
                                executed=sum(f'=== {method} ===' in combined for method in methods)
                                progress(executed,len(methods))
                            else: print(f'ACTIVE Auth lab: {elapsed}s',flush=True)
                            if elapsed>=180 * len(methods) + 180: raise RuntimeError('Auth lab timeout')
                except BaseException:
                    # Only terminate the process tree started for this private demo run.
                    if proc.poll() is None:
                        if os.name=='nt': subprocess.run(['taskkill','/PID',str(proc.pid),'/T','/F'],capture_output=True,timeout=30)
                        else: proc.terminate()
                        proc.wait(timeout=30)
                    raise
            if code!=0: raise RuntimeError(f'Auth emulator/test exit {code}; see auth_emulator.txt and auth_instrument.txt')
            if not log.is_file(): raise RuntimeError('Auth test log missing')
            verify_auth_runs(log, methods)
            if progress is not None: progress(len(methods),len(methods))
        return {'status':'PASSED','count':len(methods),'project':PROJECT,'realGoogleOAuth':'NOT_RUN'}
    finally:
        if owned:
            entries=reverse_entries(dev('auth_reverse_cleanup_check','reverse','--list'))
            if (endpoint,endpoint) in entries:
                dev('auth_reverse_remove','reverse','--remove',endpoint)
            if any(a==endpoint for a,b in reverse_entries(dev('auth_reverse_cleanup_verify','reverse','--list'))):
                raise RuntimeError('ADB reverse cleanup unconfirmed; inspect mapping before rerun')
