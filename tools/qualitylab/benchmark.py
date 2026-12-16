"""Phase 9.5. Android functional regression only; use JOGAR -Comparar for compositor metrics."""
from __future__ import annotations
import argparse, json, os, re, statistics, sys, time, uuid, zipfile
from pathlib import Path
import validate as v
from workspace import location
from install_recovery import ensure_apk, diagnostics
from account_lab import run_auth_lab

KIT=Path(__file__).resolve().parent
ORDER=('baseline','performance','performance','baseline')
PREFIX='SF_PRELOAD_AUTO '
FLAGS=('sape-mode.txt','sape-preload.txt')

def renderer_signature(text, expected=None):
    # Compare the same environment, never gate on vendor, model or software rendering.
    lines=[line.strip() for line in text.splitlines() if re.match(r'^\s*GLES:',line,re.I)]
    signature=lines[0] if len(lines)==1 else 'UNAVAILABLE_OR_AMBIGUOUS'
    if expected is not None and signature!=expected: raise RuntimeError('GLES renderer changed during benchmark')
    return signature


def require_one(pattern,text):
    m=re.findall(pattern,text,re.M)
    if len(m)!=1: raise RuntimeError('Expected exactly one: '+pattern)
    return m[0]

def summarize(text, logs, mode, seed, seconds, rid):
    v.verify_instrument(text,1)
    pid,= (require_one(r'^SF_PRELOAD_AUTO IDENTITY pid=(\d+) mode='+mode+rf' seed={seed} seconds={seconds} session={rid}\s*$',text),)
    menu=int(require_one(r'^SF_PRELOAD_AUTO MENU_READY elapsedMs=(\d+)\s*$',text))
    elapsed,taps,restarts,skills=map(int,require_one(r'^SF_PRELOAD_AUTO COUNTS elapsedMs=(\d+) taps=(\d+) restarts=(\d+) skills=(\d+)\s*$',text))
    require_one(r'^SF_PRELOAD_AUTO (DONE)\s*$',text)
    if elapsed<seconds*1000 or elapsed>seconds*1000+12000 or taps<5: raise RuntimeError('Incomplete workload')
    # Unique marker sequence, same PID logcat query. Ignore earlier/late windows.
    markers=['SAPE_'+x+'_'+rid for x in ('SESSION','MEASURE','END')]
    if any(logs.count(x)!=1 for x in markers): raise RuntimeError('Missing/duplicate session markers')
    i,j,k=[logs.index(x) for x in markers]
    if not i<j<k: raise RuntimeError('Invalid marker order')
    pre=logs[i:j]; interval=logs[j:k]
    expected_mode='BASELINE' if mode=='baseline' else 'PERFORMANCE'
    if f'START mode={expected_mode} ' not in pre or 'MONITOR_UNAVAILABLE' in logs[i:k]: raise RuntimeError('Missing expected frame monitor')
    if re.search(r'PRELOAD (?:READY|DRAW sprite=true|FALLBACK)',logs[i:k]): raise RuntimeError('Unexpected experimental preload')
    pattern=r'WINDOW mode=(\w+) count=(\d+) p50Ns=(\d+) p95Ns=(\d+) late=(\d+) deadlineNs=(\d+) actualDeadlines=(\d+) droppedCallbacks=(\d+) elapsedNs=(\d+) thermal=(-?\d+) quality=(\w+)'
    rows=re.findall(pattern,interval)
    if len(rows)!=interval.count('WINDOW mode='): raise RuntimeError('Unparsed monitor window')
    # First window can straddle MEASURE marker; exclude it conservatively.
    rows=rows[1:]; windows=[]
    for clock,n,p50,p95,late,deadline,actual,lost,span,thermal,quality in rows:
        n,p50,p95,late,deadline,actual,lost,span,thermal=map(int,(n,p50,p95,late,deadline,actual,lost,span,thermal))
        if clock!=expected_mode or quality not in ('ESSENTIAL','BALANCED','FULL') or (mode=='baseline' and quality!='FULL') or not(0<n<=512 and 0<=p50<=p95 and 0<=late<=n and 0<=actual<=n and deadline>0 and span>=0): raise RuntimeError('Invalid monitor window')
        windows.append(dict(n=n,p95=p95,late=late,deadline=deadline,actual=actual,lost=lost,span=span,thermal=thermal,quality=quality))
    frames=sum(w['n'] for w in windows); lost=sum(w['lost'] for w in windows); covered=sum(w['span'] for w in windows)/1e6/elapsed
    if not frames: raise RuntimeError('Zero monitor frames')
    metrics=dict(mode=mode,session=rid,pid=int(pid),menuReadyMs=menu,elapsedMs=elapsed,taps=taps,restarts=restarts,skills=skills,frames=frames,windows=len(windows),coverage=covered,lostFraction=lost/(frames+lost),medianWindowP95Ms=statistics.median(w['p95'] for w in windows)/1e6,lateFraction=sum(w['late'] for w in windows)/frames,actualDeadlineFraction=sum(w['actual'] for w in windows)/frames,medianDeadlineMs=statistics.median(w['deadline'] for w in windows)/1e6,thermal=sorted(set(w['thermal'] for w in windows)))
    metrics['qualityWindowCounts']={q:sum(w['quality']==q for w in windows) for q in ('ESSENTIAL','BALANCED','FULL')}
    tail=text.split('SF_PRELOAD_AUTO GAME_END',1)
    if len(tail)==2:
        body=tail[1].split('SF_PRELOAD_AUTO FRAMESTATS_BEGIN',1)[0]
        rendered=re.findall(r'(?m)^Total frames rendered: (\d+)\s*$',body)
        jank=re.findall(r'(?m)^Janky frames: (\d+) \(([\d.]+)%\)\s*$',body)
        p95=re.findall(r'(?m)^95th percentile: (\d+)ms\s*$',body)
        if len(rendered)==len(jank)==len(p95)==1:
            n=int(rendered[0]); j=int(jank[0][0])
            if n>0 and 0<=j<=n:
                metrics['gfxinfo']={'frames':n,'janky':j,'p95Ms':int(p95[0])}
    reasons=[]
    if frames<300 or len(windows)<10 or covered<.75 or covered>1.05 or metrics['lostFraction']>.05: reasons.append('Insufficient active monitor evidence')
    if any(t<0 or t>=3 for t in metrics['thermal']): reasons.append('Unknown or severe thermal status')
    metrics['reviewReasons']=reasons
    return metrics

def compare(sessions):
    if tuple(s['mode'] for s in sessions)!=ORDER: raise RuntimeError('Incomplete ABBA order')
    reasons=[f"{s['session']}: {r}" for s in sessions for r in s['reviewReasons']]
    def drift(a,b): return abs(a-b)/max(a,b,1e-9)
    for a,b in ((sessions[0],sessions[3]),(sessions[1],sessions[2])):
        if drift(a['medianWindowP95Ms'],b['medianWindowP95Ms'])>.20 or abs(a['lateFraction']-b['lateFraction'])>.10: reasons.append('Within-mode performance drift')
    taps=[s['taps'] for s in sessions]
    if (max(taps)-min(taps))/max(taps)>.35: reasons.append('Touch workload spread >35%')
    deadline=[s['medianDeadlineMs'] for s in sessions]; actual=[s['actualDeadlineFraction'] for s in sessions]
    if drift(min(deadline),max(deadline))>.05 or max(actual)-min(actual)>.05: reasons.append('Deadline basis differs')
    def avg(mode,metric): return statistics.mean(s[metric] for s in sessions if s['mode']==mode)
    bp,pp=avg('baseline','medianWindowP95Ms'),avg('performance','medianWindowP95Ms'); bl,pl=avg('baseline','lateFraction'),avg('performance','lateFraction')
    gain=(bp-pp)/bp if bp>0 else 0; late=bl-pl
    promising=(gain>=.15 and late>=-.05) or (late>=.05 and gain>=-.10)
    return dict(status='REVIEW_REQUIRED' if reasons else 'COMPARABLE_AUTOMATED_SESSIONS',reviewReasons=reasons,signal='INCONCLUSIVE' if reasons else ('PROMISING' if promising else 'NO_CLEAR_GAIN'),baselineWindowP95Ms=bp,performanceWindowP95Ms=pp,relativeP95Gain=gain,lateImprovementPercentagePoints=late*100)

def main():
    p=argparse.ArgumentParser(); p.add_argument('--project',required=True,type=Path); p.add_argument('--serial',default='emulator-5554'); p.add_argument('--seconds',type=int,default=120,choices=[120,300,600]); p.add_argument('--seed',type=int,default=42); p.add_argument('--apply',action='store_true'); p.add_argument('--preview',action='store_true'); p.add_argument('--restore',type=Path); p.add_argument('--dedicated-offline-emulator',action='store_true'); p.add_argument('--regression-only',action='store_true'); p.add_argument('--apply-only',action='store_true'); p.add_argument('--extended',action='store_true'); a=p.parse_args()
    root=a.project.resolve(); m=json.loads((KIT/'manifest.json').read_text())
    if not (root/'gradlew.bat').is_file(): raise RuntimeError('Wrong project root')
    if a.restore:
        auto=json.loads((KIT/'auto-manifest.json').read_text()); journal=json.loads((a.restore/'journal.json').read_text())
        chosen=auto if set(journal)==set(auto['changes']) else m
        if chosen is m and any(v.safe_path(root,n).exists() for n in auto['changes']): raise RuntimeError('Restore AutoLab backup before hybrid backup')
        v.restore(root,chosen,a.restore.resolve()); print('RESTORED'); return
    states=v.preflight(root,m); print(f'Integrity: {len(states)} paths (hybrid stage)',flush=True)
    auto=json.loads((KIT/'auto-manifest.json').read_text())
    if all(states[n]=='APPLIED' for n in m['changes']): v.preflight(root,auto)
    elif any(v.safe_path(root,n).exists() for n in auto['changes']): raise RuntimeError('Unexpected AutoLab file on pre-hybrid tree')
    if a.preview: print('PREVIEW OK; no writes'); return
    if a.apply_only:
        if not a.apply: raise RuntimeError('--apply-only requires --apply')
        parent=location(root,'backups')
        backup=parent/('Hybrid97-Regression-backup-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8])
        print(v.apply(root,m,backup,KIT/'payload')); print('Backup:',backup if backup.exists() else 'not needed')
        auto_backup=parent/('Hybrid97-AutoLab-backup-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8])
        print(v.apply(root,auto,auto_backup,KIT/'payload')); print('AutoLab backup:',auto_backup if auto_backup.exists() else 'not needed')
        print('Patch only; no build, install, or validation claimed.'); return
    if not a.regression_only: raise RuntimeError('SurfaceView and Window FrameMetrics are not comparable. Use -RegressionOnly or JOGAR.ps1 -Comparar.')
    if not a.dedicated_offline_emulator or not re.fullmatch(r'emulator-\d+',a.serial): raise RuntimeError('Dedicated offline emulator required')
    if not a.apply and any(states[n]!='APPLIED' for n in m['changes']): raise RuntimeError('Patch not applied')
    adb=v.find_adb(); parent=location(root,'reports'); parent.mkdir(parents=True,exist_ok=True)
    rid=time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]; folder=parent/('Hybrid97-Regression-'+rid); folder.mkdir()
    print('REPORT_DIR:',folder,flush=True)
    result=dict(status='INCOMPLETE',production='BLOCKED',seed=a.seed,seconds=a.seconds,sessions=[],backendLockReverified=False,cleanup='NOT_STARTED'); owned={}
    def log(name,cmd,timeout=60): return v.run_logged(cmd,folder/(name+'.txt'),root,timeout)
    def dev(name,*args,timeout=60): return log(name,[adb,'-s',a.serial,*args],timeout)
    def shell(name,command): return dev(name,'shell',command)
    def runas(name,command): return shell(name,f"run-as {v.PACKAGE} sh -c '{command}'")
    def flags_absent(name):
        if runas(name,'if [ -e files/sape-mode.txt ] || [ -e files/sape-preload.txt ]; then echo FLAGS_PRESENT; else echo FLAGS_ABSENT; fi').strip()!='FLAGS_ABSENT': raise RuntimeError('Flags already present or cannot verify')
    def stop(name): dev(name,'shell','am','force-stop',v.PACKAGE)
    def cleanup(label):
        stop(label+'_stop')
        for f,value in list(owned.items()):
            # Never remove a flag if changed by another process. Only known literal filenames/values.
            out=runas(label+'_'+f, f'if [ ! -e files/{f} ]; then echo ABSENT; elif [ "$(cat files/{f})" = "{value}" ]; then rm files/{f} && echo REMOVED; else echo CHANGED; fi').strip()
            if out not in ('ABSENT','REMOVED'): raise RuntimeError('Flag cleanup blocked: '+f)
            del owned[f]
        flags_absent(label+'_verify')
    def set_flag(label,f,value):
        assert f in FLAGS and value in ('baseline','performance')
        # noclobber; create only if absent. If the ADB response is ambiguous, preserve the flag for manual review.
        out=runas(label+'_'+f,f'mkdir -p files && set -C && echo {value} > files/{f} && echo CREATED').strip()
        if out!='CREATED': raise RuntimeError('Flag creation not confirmed')
        owned[f]=value
    def config(label):
        return [shell(label+'_'+key,cmd).strip() for key,cmd in [('size','wm size'),('density','wm density'),('sdk','getprop ro.build.version.sdk'),('fingerprint','getprop ro.build.fingerprint'),('refresh','settings get system peak_refresh_rate'),('min_refresh','settings get system min_refresh_rate')]]
    def graphics(label,expected=None):
        if dev(label+'_adb','get-state').strip()!='device': raise RuntimeError('ADB unavailable')
        if shell(label+'_boot','getprop sys.boot_completed').strip()!='1': raise RuntimeError('Android not fully booted')
        raw=shell(label+'_renderer','dumpsys SurfaceFlinger | grep -iE "GLES:|GL_RENDERER|GPU renderer" | head -n 15')
        return renderer_signature(raw,expected)
    def installed(label,pkg,expected):
        paths=dev(label+'_path','shell','pm','path',pkg).strip().splitlines()
        if len(paths)!=1 or not re.fullmatch(r'package:/[A-Za-z0-9_./=+~-]+\.apk',paths[0]): raise RuntimeError('Expected one installed APK: '+pkg)
        path=paths[0][8:]; output=shell(label+'_hash','sha256sum '+path).strip()
        if output.split()[0]!=expected: raise RuntimeError('Installed APK mismatch: '+pkg)
    try:
        if dev('emulator','shell','getprop','ro.kernel.qemu').strip()!='1': raise RuntimeError('Not emulator')
        renderer=graphics('preflight'); result['gpuRenderer']=renderer; result['regression']='NOT_RUN'
        # Require experimental state absent before modifying files or installing.
        flags_absent('initial_flags'); result['cleanup']='CLEAN'
        if a.apply:
            backup=location(root,'backups')/('Hybrid97-Regression-backup-'+rid); result['patch']=v.apply(root,m,backup,KIT/'payload')
            if backup.exists(): result['backup']=str(backup)
        v.preflight(root,m,True)
        if a.apply:
            auto_backup=location(root,'backups')/('Hybrid97-AutoLab-backup-'+rid); result['autoPatch']=v.apply(root,auto,auto_backup,KIT/'payload')
            if auto_backup.exists(): result['autoBackup']=str(auto_backup)
        result['verifiedPaths']=len(v.preflight(root,auto,True))
        tasks=[':app:testDebugUnitTest',':app:testReleaseUnitTest',':app:assembleDebug',':app:assembleDebugAndroidTest',':app:assembleRelease',':app:lintRelease','-x',':app:uploadCrashlyticsMappingFileRelease','--console=plain']
        # Separate stage logs make the exact failing task visible. All original tasks remain mandatory.
        for stage,stage_tasks in (
            ('gradle_debug',tasks[:1]+tasks[2:4]),
            ('gradle_release',[tasks[1],tasks[4]]),
            ('gradle_lint',[tasks[5]]),
        ):
            log(stage,['cmd.exe','/d','/c','gradlew.bat',*stage_tasks,*tasks[6:]],2400)
        result['buildStages']=['debug','release','lint']
        v.preflight(root,auto,True)
        app=root/'app/build/outputs/apk/debug/app-debug.apk'; test=root/'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
        hashes={v.PACKAGE:v.digest(app.read_bytes()),v.PACKAGE+'.test':v.digest(test.read_bytes())}; result['apkSha256']=hashes
        # Free build-daemon resources before package-manager work on the dedicated host.
        log('gradle_stop',['cmd.exe','/d','/c','gradlew.bat','--stop'],120)
        result['installation']={}
        try:
            graphics('before_install',renderer)
            for pkg,path in [(v.PACKAGE,app),(v.PACKAGE+'.test',test)]:
                result['installation'][pkg]=ensure_apk(dev,pkg,path,hashes[pkg])
        except Exception:
            diagnostics(dev)
            raise
        flags_absent('postinstall_flags')
        graphics('postinstall',renderer)
        conf=config('initial_config'); result['configuration']=conf
        for pkg,h in hashes.items(): installed('regression_'+pkg,pkg,h)
        def instrument(name,selector,count,extra=(),timeout=180):
            stop(name+'_stop')
            text=dev(name,'shell','am','instrument','-w','-r','-e','class',selector,*extra,v.RUNNER,timeout=timeout)
            try:
                v.verify_instrument(text,count)
            except RuntimeError:
                for suffix,args in (('crash',('logcat','-b','crash','-d')),
                                    ('exit_info',('shell','dumpsys','activity','exit-info',v.PACKAGE)),
                                    ('recent',('logcat','-b','main','-b','system','-d','-t','1500'))):
                    try: dev(name+'_'+suffix,*args,timeout=30)
                    except (RuntimeError,OSError,subprocess.TimeoutExpired) as exc: print('DIAGNOSTIC unavailable:',suffix,str(exc),flush=True)
                raise
            return text
        result['regression']='INCOMPLETE'
        for via,method in [('touch','pauseRoundTripTouch'),('semantic','pauseRoundTripSemantic')]:
            t=instrument('pause_'+via,v.PACKAGE+'.QualityGameplayTest#'+method,1); v.verify_round_trip(t,via)
        instrument('smoke',','.join(v.PACKAGE+'.'+name for name in ('game.SapeVisualParityTest','daily.SapeMissionPersistenceTest','game.PreloadRasterTest','game.DedicatedRasterTest','game.DedicatedSurfaceTest')),7)
        # Actual local SQLite transaction and Compose interaction regressions. No production data.
        result['accountWallet']={'local':'NOT_RUN','auth':'NOT_RUN'}
        suites=(('account_ui','auth.AccountUiTest',3),('wallet_ui','lumis.WalletUiTest',2),
                ('wallet_transactions','avatar.AvatarEconomyTest',3),('wallet_collections','avatar.AvatarCollectionsEconomyTest',5),
                ('wallet_collection_ui','avatar.AvatarCollectionsUiTest',2),('avatar_studio_ui','avatar.AvatarStudioUiTest',3),
                ('core_resilience_android','lumis.CoreResilienceAndroidTest',3))
        for label,cls,count in suites: instrument(label,v.PACKAGE+'.'+cls,count,timeout=360)
        result['accountWallet']['local']='PASSED'
        result['accountWallet']['localCount']=sum(count for _,_,count in suites)
        result['accountWallet']['auth']=run_auth_lab(root,folder,adb,a.serial,dev)
        def gameplay_with_evidence(label,duration):
            from collections import Counter
            def anrs(suffix):
                raw=dev(label+'_anr_'+suffix,'logcat','-b','events','-d','-v','threadtime','am_anr:I','*:S',timeout=45)
                return Counter(line for line in raw.splitlines() if 'am_anr' in line and re.search(r'(?<![\w.])'+re.escape(v.PACKAGE)+r'(?![\w.])',line))
            before=anrs('before')
            dev(label+'_exit_before','shell','dumpsys','activity','exit-info',v.PACKAGE,timeout=45)
            try:
                t=instrument(label,v.PACKAGE+'.QualityGameplayTest#automatedHumanLikePlay',1,('-e','seconds',str(duration),'-e','seed',str(a.seed)),timeout=duration+240)
                v.verify_regression(t,duration)
            finally:
                after=anrs('after')
                dev(label+'_exit_after','shell','dumpsys','activity','exit-info',v.PACKAGE,timeout=45)
                fresh=list((after-before).elements())
                result.setdefault('gameplayAnrEvidence',{})[label]={'newEvents':fresh,'scope':'am_anr event buffer comparison; not proof of absence'}
                if fresh: raise RuntimeError('New StackFactory ANR event during '+label)
            return t
        gameplay_with_evidence('regression',a.seconds); result['passedDurations']=[a.seconds]
        if a.extended:
            for duration in (600,1800):
                if duration in result['passedDurations']: continue
                gameplay_with_evidence('endurance_'+str(duration),duration); result['passedDurations'].append(duration)
        flags_absent('regression_flags'); result['regression']='ANDROID_REGRESSION_PASSED'
        print('ANDROID REGRESSION PASSED; production remains blocked',flush=True)
        if a.regression_only:
            v.preflight(root,auto,True); result['status']='ANDROID_REGRESSION_PASSED'; return
    except (Exception,KeyboardInterrupt) as e:
        result['error']=str(e) or type(e).__name__; print('BLOCKED:',e,file=sys.stderr,flush=True)
    finally:
        if owned:
            try: cleanup('final_cleanup'); result['cleanup']='CLEAN'
            except Exception as e: result['cleanup']='MANUAL_REQUIRED'; result['cleanupError']=str(e); result['status']='INCOMPLETE'
        (folder/'summary.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for file in sorted(folder.iterdir()):
                if file.is_file(): z.write(file,file.name)
        print('REPORT:',archive,flush=True)
    if result['status']!='ANDROID_REGRESSION_PASSED': sys.exit(1)

if __name__=='__main__':
    try: main()
    except Exception as e: print('BLOCKED:',e,file=sys.stderr); sys.exit(1)
