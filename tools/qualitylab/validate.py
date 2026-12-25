"""Phase 9.4.2: integrity and Android regression helpers. No production deployment."""
from __future__ import annotations
import argparse, hashlib, json, os, re, shutil, subprocess, sys, tempfile, time, uuid, zipfile
from pathlib import Path, PurePosixPath

KIT = Path(__file__).resolve().parent
PACKAGE = 'com.diegoluan.stackfactory'
RUNNER = PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'
TEXT = {'.kt','.kts','.java','.xml','.md','.txt','.json','.properties','.pro','.toml','.gradle','.rules','.js','.ts','.ps1','.py','.yml','.yaml'}

def digest(data): return hashlib.sha256(data).hexdigest()
def matches(data, expected, path):
    if digest(data) in expected: return True
    # Historical gate used LF for some Windows source files. Never normalize binary files.
    return Path(path).suffix.lower() in TEXT and b'\x00' not in data and digest(data.replace(b'\r\n', b'\n')) in expected

def safe_path(root, name):
    rel=PurePosixPath(name)
    if rel.is_absolute() or not rel.parts or any(x in ('.','..') or ':' in x or '\\' in x for x in rel.parts): raise ValueError(f'Unsafe path: {name}')
    p=root.joinpath(*rel.parts)
    if not p.resolve().is_relative_to(root.resolve()): raise ValueError(f'Path escapes root: {name}')
    for q in (p,*p.parents):
        if q==root: break
        if q.is_symlink() or getattr(q,'is_junction',lambda:False)(): raise ValueError(f'Linked path: {q}')
    return p

def preflight(root, manifest, require_after=False):
    expected=manifest['expected']; changes=manifest['changes']; states={}; issues=[]
    for name in sorted(set(expected)|set(changes)):
        p=safe_path(root,name); change=changes.get(name)
        if not p.exists():
            if change and not change['before'] and not require_after: states[name]='BASELINE'; continue
            issues.append(f'MISSING {name}'); continue
        if not p.is_file(): issues.append(f'NOT FILE {name}'); continue
        data=p.read_bytes()
        if change and matches(data,[change['after']],name): states[name]='APPLIED'
        elif not require_after and change and matches(data,change['before'],name): states[name]='BASELINE'
        elif not change and matches(data,expected[name],name): states[name]='UNCHANGED'
        else: issues.append(f'HASH MISMATCH {name} ({digest(data)})')
    if issues: raise RuntimeError('Integrity gate blocked:\n'+'\n'.join(issues))
    active={states[n] for n in changes}
    if len(active)>1: raise RuntimeError('Mixed patch state; inspect backups or restore manually. No write performed.')
    return states

def atomic_write(p,data):
    p.parent.mkdir(parents=True,exist_ok=True)
    fd,tmp=tempfile.mkstemp(prefix='.sf9323-',dir=p.parent)
    try:
        with os.fdopen(fd,'wb') as f: f.write(data); f.flush(); os.fsync(f.fileno())
        os.replace(tmp,p)
    finally:
        if os.path.exists(tmp): os.unlink(tmp)

def apply(root, manifest, backup, payload):
    states=preflight(root,manifest); changes=manifest['changes']
    if all(states[n]=='APPLIED' for n in changes): return 'ALREADY_APPLIED'
    data={}
    for name,change in changes.items():
        b=safe_path(payload,name).read_bytes()
        if digest(b)!=change['after']: raise RuntimeError(f'Corrupt payload: {name}')
        data[name]=b
    # Backup exact bytes, including CRLF, before writing anything.
    backup.mkdir(parents=True,exist_ok=False); journal={}
    for name in changes:
        p=safe_path(root,name); old=p.read_bytes() if p.exists() else None
        journal[name]={'before':digest(old) if old is not None else None,'after':changes[name]['after']}
        if old is not None: atomic_write(safe_path(backup,name),old)
    (backup/'journal.json').write_text(json.dumps(journal,indent=2),encoding='utf-8')
    touched=[]
    try:
        for name,b in data.items():
            p=safe_path(root,name); old=journal[name]['before']
            if (digest(p.read_bytes()) if p.exists() else None)!=old: raise RuntimeError(f'Concurrent change: {name}')
            atomic_write(p,b); touched.append(name)
        preflight(root,manifest,True)
    except Exception:
        for name in reversed(touched):
            p=safe_path(root,name)
            if p.is_file() and digest(p.read_bytes())==changes[name]['after']:
                if journal[name]['before'] is None: p.unlink()
                else: atomic_write(p,safe_path(backup,name).read_bytes())
        raise
    return 'APPLIED'

def restore(root,manifest,backup):
    journal=json.loads((backup/'journal.json').read_text(encoding='utf-8'))
    if set(journal)!=set(manifest['changes']): raise RuntimeError('Unexpected backup journal')
    preflight(root,manifest,True)
    for name,entry in journal.items():
        if entry['after']!=manifest['changes'][name]['after']: raise RuntimeError(f'Backup target mismatch: {name}')
        if entry['before'] is not None:
            b=safe_path(backup,name).read_bytes()
            if digest(b)!=entry['before'] or not matches(b,manifest['changes'][name]['before'],name): raise RuntimeError(f'Invalid backup: {name}')
        elif manifest['changes'][name]['before']: raise RuntimeError(f'Invalid deletion: {name}')
    for name,entry in journal.items():
        p=safe_path(root,name)
        if entry['before'] is None: p.unlink()
        else: atomic_write(p,safe_path(backup,name).read_bytes())
    preflight(root,manifest)

def verify_instrument(text,count):
    ok=re.findall(r'(?m)^OK \((\d+) tests?\)\s*$',text)
    codes=re.findall(r'(?m)^INSTRUMENTATION_STATUS_CODE:\s*(-?\d+)\s*$',text)
    final=re.findall(r'(?m)^INSTRUMENTATION_CODE:\s*(-?\d+)\s*$',text)
    if ok!=[str(count)] or codes.count('0')!=count or codes.count('1')!=count or any(c not in ('0','1','2') for c in codes) or final!=['-1'] or re.search(r'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed',text,re.I):
        raise RuntimeError(f'Instrumentation did not prove {count}/{count} passed')

def verify_round_trip(text,via):
    for i in (1,2):
        if len(re.findall(rf'(?m)^SF_AUTO ROUND_TRIP_CONFIRMED via={via} cycle={i}\s*$',text))!=1: raise RuntimeError(f'Missing {via} cycle {i}')
    if f'SF_AUTO PAUSE_TEST_DONE via={via}' not in text: raise RuntimeError('Missing pause completion marker')

# Mirror QualityPausePolicy.Coverage; count only acknowledged and resumed cycles.
def minimum_completed_pauses(seconds):
    return 1 if seconds<120 else max(2,seconds//120-1)


def maximum_interrupted_pauses(completed):
    return max(3,completed//2)


def verify_regression(text,seconds):
    if text.splitlines().count('SF_AUTO PAUSE_POLICY_SMOKE_OK')!=1:
        raise RuntimeError('Missing unique pause policy smoke evidence')
    counts=re.findall(r'SF_AUTO COUNTS elapsedMs=(\d+) taps=(\d+) restarts=(\d+) skills=(\d+) resumes=(\d+)',text)
    cov=re.findall(r'SF_AUTO COVERAGE pauseRequests=(\d+) resumes=(\d+) skills=(\d+) pauseInterrupted=(\d+)',text)
    if len(counts)!=1 or len(cov)!=1: raise RuntimeError('Missing unique regression coverage')
    elapsed,taps,_,skills,resumes=map(int,counts[0]); requests,confirmed,skill_cov,interrupted=map(int,cov[0])
    phase='IDLE'; observed_requests=observed_resumes=observed_interrupted=consecutive_interrupted=0
    for line in text.splitlines():
        event=re.fullmatch(r'SF_AUTO PAUSE_REQUEST count=(\d+) via=visible_control .+',line)
        visible=re.fullmatch(r'SF_AUTO PAUSE_VISIBLE count=(\d+)',line)
        resumed=re.fullmatch(r'SF_AUTO RESUME_CONFIRMED count=(\d+)',line)
        cancelled=re.fullmatch(r'SF_AUTO PAUSE_INTERRUPTED reason=(?:FINISHED_BEFORE_ACK|SKILL_BEFORE_ACK) count=(\d+) attempt=(\d+)',line)
        if event:
            observed_requests+=1
            if phase!='IDLE' or int(event[1])!=observed_requests: raise RuntimeError('Invalid pause request order')
            phase='AWAIT_PAUSED'
        elif visible:
            if phase!='AWAIT_PAUSED' or int(visible[1])!=observed_requests: raise RuntimeError('Invalid pause acknowledgement')
            phase='AWAIT_BOARD'
        elif resumed:
            observed_resumes+=1
            if phase!='AWAIT_BOARD' or int(resumed[1])!=observed_resumes: raise RuntimeError('Invalid resume order')
            phase='IDLE'
            consecutive_interrupted=0
        elif cancelled:
            observed_interrupted+=1
            if phase!='AWAIT_PAUSED' or (int(cancelled[1]),int(cancelled[2]))!=(observed_interrupted,observed_requests): raise RuntimeError('Invalid interrupted pause order')
            phase='IDLE'
            consecutive_interrupted+=1
            if consecutive_interrupted>3: raise RuntimeError('Too many consecutive interrupted pause requests')
        elif line.startswith(('SF_AUTO PAUSE_REQUEST ','SF_AUTO PAUSE_VISIBLE ','SF_AUTO RESUME_CONFIRMED ','SF_AUTO PAUSE_INTERRUPTED ')):
            raise RuntimeError('Malformed pause event')
    if (elapsed<seconds*1000 or taps<5 or resumes<minimum_completed_pauses(seconds) or
        requests!=resumes+interrupted or resumes!=confirmed or skills!=skill_cov or interrupted>maximum_interrupted_pauses(resumes) or
        phase!='IDLE' or (observed_requests,observed_resumes,observed_interrupted)!=(requests,resumes,interrupted) or
        len(re.findall(r'(?m)^SF_AUTO DONE\s*$',text))!=1):
        raise RuntimeError('Incomplete duration or pause coverage')

def find_adb():
    hit=shutil.which('adb')
    candidates=[Path(hit)] if hit else []
    for key in ('ANDROID_HOME','ANDROID_SDK_ROOT'):
        if os.environ.get(key): candidates.append(Path(os.environ[key])/'platform-tools'/'adb.exe')
    if os.environ.get('LOCALAPPDATA'): candidates.append(Path(os.environ['LOCALAPPDATA'])/'Android'/'Sdk'/'platform-tools'/'adb.exe')
    for p in candidates:
        if p.is_file(): return str(p)
    raise RuntimeError('ADB not found. Set ANDROID_HOME or add platform-tools to PATH.')

def run_logged(cmd,path,cwd=None,timeout=900,progress=None):
    """Keep exact output on disk; stream Gradle lines, not large instrumentation evidence."""
    if progress is None: print('RUN:', ' '.join(map(str,cmd)),flush=True)
    live=any(str(x).lower()=='gradlew.bat' for x in cmd)
    with path.open('wb') as out, path.open('rb') as reader:
        with subprocess.Popen(cmd,cwd=cwd,stdout=out,stderr=subprocess.STDOUT) as process:
            start=time.monotonic(); heartbeat=start; pending=b''
            def drain(final=False):
                nonlocal pending
                if not live and progress is None: return
                pending+=reader.read()
                lines=pending.split(b'\n'); pending=lines.pop()
                if final and pending: lines.append(pending); pending=b''
                decoded=[line.decode('utf-8',errors='replace').rstrip('\r') for line in lines]
                if progress is not None: progress(time.monotonic()-start,decoded)
                elif live:
                    for line in decoded: print(line,flush=True)
            try:
                while True:
                    drain()
                    remaining=timeout-(time.monotonic()-start)
                    if remaining<=0: raise subprocess.TimeoutExpired(cmd,timeout)
                    try:
                        process.wait(timeout=min(1 if live or progress is not None else 5,remaining)); break
                    except subprocess.TimeoutExpired:
                        if progress is None and time.monotonic()-heartbeat>=15:
                            print(f'ACTIVE {path.name}: {int(time.monotonic()-start)}s elapsed, {path.stat().st_size} log bytes',flush=True)
                            heartbeat=time.monotonic()
            except BaseException:
                process.kill(); process.wait(); raise
            finally: drain(True)
            code=process.returncode
    text=path.read_text(encoding='utf-8',errors='replace')
    if code: raise RuntimeError(f'Exit {code}; see {path.name}\n'+text[-2500:])
    return text
