"""Noninteractive ABBA benchmark for an already built/installed RC97 debug + test APK.
Never touches production or changes device graphics settings. No input() or coordinate guesses.
"""
from __future__ import annotations
import argparse, base64, json, math, os, re, statistics, sys, time, uuid, zipfile
from pathlib import Path
import validate as v
from workspace import location
import presentation as p

KIT=Path(__file__).resolve().parent
PKG=v.PACKAGE
ORDER=('reference95','dedicated','dedicated','reference95')
PREFIX='SF_HYBRID_AUTO '


def one(text, pattern):
    matches=re.findall(r'(?m)^'+re.escape(PREFIX)+pattern+r'[ \t]*\r?$',text)
    if len(matches)!=1: raise ValueError('Missing or duplicate benchmark marker: '+pattern)
    return matches[0]


def evidence(text):
    rows=re.findall(r'(?m)^SF_HYBRID_AUTO EVIDENCE (\w+) (\d+)/(\d+) ([A-Za-z0-9+/=]+)[ \t]*\r?$',text)
    groups={}
    if len(rows)!=len(re.findall(r'(?m)^SF_HYBRID_AUTO EVIDENCE ',text)): raise ValueError('Malformed evidence chunk')
    for name,i,n,chunk in rows:
        i,n=int(i),int(n)
        if name not in ('before','after','surface','memory') or not 1<=i<=n<=30 or len(chunk)>3000: raise ValueError('Invalid chunk metadata')
        group=groups.setdefault(name,{'count':n,'chunks':{}})
        if group['count']!=n or i in group['chunks']: raise ValueError('Duplicate or inconsistent chunk')
        group['chunks'][i]=chunk
    if set(groups)!= {'before','after','surface','memory'}: raise ValueError('Missing evidence sections')
    out={}
    for name,g in groups.items():
        if set(g['chunks'])!=set(range(1,g['count']+1)): raise ValueError('Missing chunk')
        raw=base64.b64decode(''.join(g['chunks'][i] for i in range(1,g['count']+1)),validate=True)
        if not 1<=len(raw)<=65536: raise ValueError('Invalid evidence size')
        out[name]=raw.decode('utf-8',errors='strict')
    return out


def summarize(text, mode, seed, seconds, rid):
    v.verify_instrument(text,1)
    pid=int(one(text,rf'IDENTITY pid=(\d+) mode={mode} seed={seed} seconds={seconds} session={rid}'))
    one(text,r'(WARMUP)');one(text,r'(MEASURE_START)');one(text,r'(DONE)')
    if not text.index(PREFIX+'IDENTITY')<text.index(PREFIX+'WARMUP')<text.index(PREFIX+'MEASURE_START')<text.index(PREFIX+'COUNTS')<text.index(PREFIX+'DONE'): raise ValueError('Marker order invalid')
    elapsed,taps,restarts,skills,slots,missed=map(int,one(text,r'COUNTS elapsedMs=(\d+) taps=(\d+) restarts=(\d+) skills=(\d+) slots=(\d+) missed=(\d+)'))
    if not (seconds*1000<=elapsed<=seconds*1000+5000 and taps>=5 and 0<taps<=slots and taps+restarts+skills<=slots and seconds-2<=slots+missed<=seconds+5): raise ValueError('Incomplete or inconsistent workload')
    data=evidence(text)
    engine=p.stable_engine(data['before'],data['after'],mode)
    layer=p.select_layer(data['surface'],mode)
    effective=layer['frames']/(elapsed/1000)
    # SurfaceFlinger average is scoped to the active layer; effective FPS includes
    # interruptions across the workload. Both are needed for the engineering target.
    coverage=effective/layer['averageFps']
    reasons=[]
    if slots/(slots+missed)<.90: reasons.append('Missed >10% scheduled UI actions')
    if taps/slots<.50: reasons.append('Less than 50% active board action slots')
    if not .75<=coverage<=1.15: reasons.append('Layer/session FPS coverage outside [75%,115%]')
    return dict(mode=mode,session=rid,pid=pid,seed=seed,seconds=elapsed/1000,taps=taps,restarts=restarts,skills=skills,slots=slots,missed=missed,engine=engine,layer=layer,effectiveFps=effective,coverageProxy=coverage,reviewReasons=reasons,valid=True),data


def thermal(raw):
    m=re.findall(r'(?mi)^\s*(?:Thermal Status|mStatus)\s*[:=]\s*(-?\d+)\s*$',raw)
    values=set(map(int,m)); return values.pop() if len(values)==1 else None


def compare(sessions):
    if tuple(s.get('mode') for s in sessions)!=ORDER or any(not s.get('valid') for s in sessions):
        return dict(status='INCONCLUSIVE',signal='INCONCLUSIVE',targetObserved=False,reasons=['Four valid ABBA sessions required'])
    reasons=[f"{s['session']}: {r}" for s in sessions for r in s['reviewReasons']]
    first=sessions[0]
    for s in sessions:
        if any(s.get(k)!=first.get(k) for k in ('config','apkSha256','testApkSha256','seed')): reasons.append('Configuration, APK or seed changed')
        if abs(s['seconds']-first['seconds'])>3: reasons.append('Session duration differs by >3 seconds')
        if any(t is None or not 0<=t<=2 for t in s['thermal']): reasons.append('Unknown/severe thermal state')
    if len({s['engine']['profile'] for s in sessions[1:3]})!=1: reasons.append('Different hybrid profiles across repeats')
    def spread(xs): return (max(xs)-min(xs))/max(max(xs),1e-9)
    if spread([s['taps'] for s in sessions])>.35: reasons.append('Touch workload spread >35%')
    if max(s['restarts'] for s in sessions)-min(s['restarts'] for s in sessions)>max(3,.35*max(s['restarts'] for s in sessions)): reasons.append('Restart workload spread')
    if max(s['skills'] for s in sessions)-min(s['skills'] for s in sessions)>max(2,.35*max(s['skills'] for s in sessions)): reasons.append('Skill workload spread')
    for a,b in ((sessions[0],sessions[3]),(sessions[1],sessions[2])):
        if spread([a['effectiveFps'],b['effectiveFps']])>.20 or spread([a['layer']['p95Ms'],b['layer']['p95Ms']])>.20: reasons.append('Within-mode performance drift >20%')
    def avg(group,fn): return statistics.mean(fn(s) for s in group)
    base=[sessions[0],sessions[3]];hybrid=sessions[1:3]
    bf,hf=avg(base,lambda s:s['effectiveFps']),avg(hybrid,lambda s:s['effectiveFps'])
    bp,hp=avg(base,lambda s:s['layer']['p95Ms']),avg(hybrid,lambda s:s['layer']['p95Ms'])
    gain=100*(hf/bf-1); reduction=100*(1-hp/bp)
    promising=(gain>=15 and reduction>=-5) or (reduction>=15 and gain>=-5)
    target=not reasons and all(s['effectiveFps']>=30 and s['layer']['averageFps']>=30 and s['layer']['p95Ms']<=34 for s in hybrid)
    # Jank is only reported when the real FrameTimeline denominator exists.
    jank=[s['layer'].get('timelineJankFraction') for s in hybrid]
    return dict(status='INCONCLUSIVE' if reasons else 'COMPARABLE_AUTOMATED_ABBA',reasons=sorted(set(reasons)),signal='INCONCLUSIVE' if reasons else ('PROMISING' if promising else 'NO_CLEAR_GAIN'),targetObserved=target,baselineEffectiveFps=bf,hybridEffectiveFps=hf,fpsChangePercent=gain,baselineMeanSessionP95Ms=bp,hybridMeanSessionP95Ms=hp,p95ReductionPercent=reduction,hybridTimelineJankFractions=jank,note='Debug instrumented, fixed cadence UI workload, not identical outcomes; mean session P95 is not pooled P95. Not Android Vitals or release approval.')


def main():
    ap=argparse.ArgumentParser();ap.add_argument('--project',required=True,type=Path);ap.add_argument('--serial',required=True);ap.add_argument('--seconds',type=int,choices=(60,90,120,180),default=90);ap.add_argument('--seed',type=int,default=42);ap.add_argument('--dedicated-offline-emulator',action='store_true');ap.add_argument('--expected-app-hash',required=True);ap.add_argument('--expected-test-hash',required=True);a=ap.parse_args()
    if not a.dedicated_offline_emulator or not re.fullmatch(r'emulator-\d+',a.serial): raise RuntimeError('Dedicated offline emulator required')
    root=a.project.resolve(); manifest=json.loads((KIT/'auto-manifest.json').read_text());v.preflight(root,manifest,True)
    apk=root/'app/build/outputs/apk/debug/app-debug.apk';test=root/'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
    hashes={PKG:v.digest(apk.read_bytes()),PKG+'.test':v.digest(test.read_bytes())}
    if hashes!={PKG:a.expected_app_hash,PKG+'.test':a.expected_test_hash}: raise RuntimeError('APKs differ from functional regression evidence')
    adb=v.find_adb(); parent=location(root,'reports');parent.mkdir(parents=True,exist_ok=True)
    folder=parent/('StackFactory-AutoABBA97-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]);folder.mkdir()
    print('REPORT_DIR:',folder,flush=True)
    result=dict(status='INCOMPLETE',production='BLOCKED',sessions=[],cleanup='NOT_STARTED',apkSha256=hashes); owned=None;capture=False
    def dev(label,*args,timeout=60): return v.run_logged([adb,'-s',a.serial,*args],folder/(label+'.txt'),root,timeout).strip()
    def shell(label,cmd): return dev(label,'shell',cmd)
    def runas(label,cmd): return shell(label,f"run-as {PKG} sh -c '{cmd}'")
    def absent(label):
        if runas(label,'if [ -e files/sape-mode.txt ] || [ -e files/sape-preload.txt ]; then echo FLAGS_PRESENT; else echo FLAGS_ABSENT; fi')!='FLAGS_ABSENT': raise RuntimeError('Existing experimental flags; no overwrite')
    def stop(label): dev(label,'shell','am','force-stop',PKG)
    def installed(label):
        for i,(pkg,h) in enumerate(hashes.items()):
            path=shell(f'{label}_{i}_path','pm path '+pkg)
            if not re.fullmatch(r'package:/[A-Za-z0-9_./=+~-]+\.apk',path): raise RuntimeError('Expected single installed APK')
            if shell(f'{label}_{i}_hash','sha256sum '+path[8:]).split()[0]!=h: raise RuntimeError('Installed APK mismatch')
    def config(label):
        if dev(label+'_device','get-state')!='device' or shell(label+'_boot','getprop sys.boot_completed')!='1': raise RuntimeError('Device unavailable')
        return {k:shell(label+'_'+k,cmd) for k,cmd in [('display','wm size'),('density','wm density'),('sdk','getprop ro.build.version.sdk'),('fingerprint','getprop ro.build.fingerprint'),('renderer','dumpsys SurfaceFlinger | grep -i "GLES:"'),('refresh','settings get system peak_refresh_rate'),('minRefresh','settings get system min_refresh_rate')]}
    def cleanup(label):
        nonlocal owned,capture
        if capture:
            stop(label+'_stop')
            shell(label+'_capture','dumpsys SurfaceFlinger --timestats -disable');capture=False
        if owned:
            stop(label+'_flag_stop')
            out=runas(label+'_flag',f'if [ ! -e files/sape-mode.txt ]; then echo ABSENT; elif [ "$(cat files/sape-mode.txt)" = "{owned}" ]; then rm files/sape-mode.txt && echo REMOVED; else echo CHANGED; fi')
            if out not in ('ABSENT','REMOVED'): raise RuntimeError('Owned flag changed; manual review required')
            owned=None
        absent(label+'_absent')
    try:
        if shell('qemu','getprop ro.kernel.qemu')!='1': raise RuntimeError('Not an emulator')
        initial=config('preflight');absent('initial_flags');installed('initial');result['cleanup']='CLEAN'
        for i,mode in enumerate(ORDER,1):
            label=f'{i:02}_{mode}';rid=uuid.uuid4().hex[:12]
            print(f'ABBA {i}/4: {mode}; automatic warmup and gameplay',flush=True)
            stop(label+'_stop');absent(label+'_flags');installed(label+'_before');conf=config(label+'_before')
            if conf!=initial: raise RuntimeError('Device configuration changed')
            t0=thermal(shell(label+'_thermal_before','dumpsys thermalservice'))
            if mode=='reference95':
                owned='reference95:'+rid
                if runas(label+'_create',f'mkdir -p files && set -C && echo {owned} > files/sape-mode.txt && echo CREATED')!='CREATED': raise RuntimeError('Flag creation unconfirmed')
            capture=True
            text=dev(label+'_instrument','shell','am','instrument','-w','-r','-e','class',PKG+'.HybridAutoBenchmarkTest#compareRenderers','-e','seconds',str(a.seconds),'-e','seed',str(a.seed),'-e','sessionId',rid,'-e','engineMode',mode,v.RUNNER,timeout=a.seconds+240)
            rec,data=summarize(text,mode,a.seed,a.seconds,rid)
            for name,value in data.items(): (folder/(label+'_'+name+'.txt')).write_text(value,encoding='utf-8')
            conf2=config(label+'_after');installed(label+'_after');t1=thermal(shell(label+'_thermal_after','dumpsys thermalservice'))
            if conf2!=conf: raise RuntimeError('Device configuration changed during session')
            rec.update(config=conf,apkSha256=hashes[PKG],testApkSha256=hashes[PKG+'.test'],thermal=[t0,t1]);result['sessions'].append(rec)
            cleanup(label+'_cleanup');print(json.dumps(rec,ensure_ascii=False),flush=True)
            if i<4: time.sleep(5)
        v.preflight(root,manifest,True);result['comparison']=compare(result['sessions']);result['status']=result['comparison']['status']
    except (Exception,KeyboardInterrupt) as e:
        result['error']=str(e) or type(e).__name__;print('BLOCKED:',result['error'],file=sys.stderr,flush=True)
    finally:
        if owned or capture:
            try: cleanup('final_cleanup');result['cleanup']='CLEAN'
            except Exception as e: result['cleanup']='MANUAL_REQUIRED';result['cleanupError']=str(e);result['status']='INCOMPLETE'
        (folder/'summary.json').write_text(json.dumps(result,indent=2,ensure_ascii=False),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for file in sorted(folder.iterdir()):
                if file.is_file(): z.write(file,file.name)
        print('REPORT:',archive,flush=True);print('PRODUCTION: BLOCKED',flush=True)
    return 0 if result['status']=='COMPARABLE_AUTOMATED_ABBA' and result['cleanup']=='CLEAN' else 2

if __name__=='__main__':
    try: sys.exit(main())
    except Exception as e: print('BLOCKED:',e,file=sys.stderr);sys.exit(1)
