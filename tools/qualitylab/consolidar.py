"""One entry point: functional regression, candidate bundle, then automatic ABBA comparison.
No Play API credentials, signing keys, uploads, or approval claims.
"""
from __future__ import annotations
import argparse, json, os, re, shutil, subprocess, sys, time, uuid, zipfile
from pathlib import Path
import validate as v
from workspace import location

KIT=Path(__file__).resolve().parent

def validate_bundle(path):
    if not path.is_file(): raise RuntimeError('Bundle not generated')
    with zipfile.ZipFile(path) as z:
        if z.testzip() is not None or 'base/manifest/AndroidManifest.xml' not in z.namelist() or 'BundleConfig.pb' not in z.namelist():
            raise RuntimeError('Invalid bundle structure')
        # Presence of signature files is not proof of a valid signature or upload-key identity.
        signature_entries=[n for n in z.namelist() if re.fullmatch(r'META-INF/[^/]+\.(RSA|DSA|EC)',n,re.I)]
    return {'sha256':v.digest(path.read_bytes()),'sizeBytes':path.stat().st_size,'signatureEntriesPresent':bool(signature_entries),'signingStatus':'UNVERIFIED'}

def run_child(script,args,report_dir,stem):
    """Capture only the newly generated ZIP path from the child's stdout. Stdin disabled; no interactive prompts allowed."""
    command=[sys.executable,str(KIT/script),*args]
    print('RUN:', ' '.join(command),flush=True)
    reports=[]
    with (report_dir/(stem+'.txt')).open('w',encoding='utf-8') as log:
        # Noninteractive children; any accidental input() fails rather than waiting.
        with subprocess.Popen(command,stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace',env={**os.environ,'PYTHONIOENCODING':'utf-8','PYTHONUNBUFFERED':'1'}) as proc:
            try:
                for line in proc.stdout:
                    print(line,end='',flush=True); log.write(line); log.flush()
                    if line.startswith('REPORT: '): reports.append(Path(line[8:].strip()))
                code=proc.wait()
            except BaseException:
                proc.terminate(); proc.wait(); raise
    if len(reports)!=1: raise RuntimeError(f'{stem}: expected one child report; exit={code}')
    source=reports[0].resolve()
    if not source.is_file() or source.suffix!='.zip': raise RuntimeError(f'{stem}: report unavailable')
    target=report_dir/(stem+'.zip'); shutil.copyfile(source,target)
    with zipfile.ZipFile(target) as z:
        summary=json.loads(z.read('summary.json'))
    return code,summary

def main():
    ap=argparse.ArgumentParser(); ap.add_argument('--project',required=True,type=Path); ap.add_argument('--serial',default='emulator-5554'); ap.add_argument('--seconds',type=int,choices=(120,300,600),default=120); ap.add_argument('--compare-seconds',type=int,choices=(60,90,120,180),default=90); ap.add_argument('--preview',action='store_true'); ap.add_argument('--restore',type=Path); ap.add_argument('--skip-compare',action='store_true'); ap.add_argument('--extended',action='store_true'); a=ap.parse_args()
    root=a.project.resolve(); m=json.loads((KIT/'manifest.json').read_text())
    if not (root/'gradlew.bat').is_file(): raise RuntimeError('Invalid project root')
    auto=json.loads((KIT/'auto-manifest.json').read_text())
    if a.restore:
        journal=json.loads((a.restore/'journal.json').read_text());chosen=auto if set(journal)==set(auto['changes']) else m
        if chosen is m and any(v.safe_path(root,n).exists() for n in auto['changes']): raise RuntimeError('Restore AutoLab backup before hybrid backup')
        v.restore(root,chosen,a.restore.resolve()); print('RESTORED'); return 0
    states=v.preflight(root,m); print('Integrity:',len(states),'paths',flush=True)
    if all(states[n]=='APPLIED' for n in m['changes']): v.preflight(root,auto)
    elif any(v.safe_path(root,n).exists() for n in auto['changes']): raise RuntimeError('Unexpected AutoLab file on pre-hybrid tree')
    if a.preview: print('PREVIEW OK; no changes; two stage manifest, 356 final paths'); return 0
    if not re.fullmatch(r'emulator-\d+',a.serial): raise RuntimeError('Only dedicated offline emulator for Debug installation')
    downloads=location(root,'reports'); downloads.mkdir(parents=True,exist_ok=True)
    rid=time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]; folder=downloads/('StackFactory-RC97-Auto-'+rid); folder.mkdir()
    result={'status':'INCOMPLETE','production':'BLOCKED','releaseName':'1.9.0','versionCode':10,'regression':'NOT_RUN','candidateBundle':'NOT_BUILT','comparison':'NOT_RUN','requiredExternalChecks':['Confirm versionCode exceeds highest ever used in Play Console','Sign with existing upload key; verify certificate and bundletool','Install exact signed candidate via Play internal track; measure physical devices','10 and 30 minute sessions, lifecycle and ANR/crash checks','Security/backend, accounts, avatar, billing/restore, ads/consent and privacy/data safety review','Resolve relevant lint warnings and pre-launch report; approve staged rollout']}
    try:
        common=['--project',str(root),'--serial',a.serial]
        code,reg=run_child('benchmark.py',[*common,'--apply','--regression-only','--dedicated-offline-emulator','--seconds',str(a.seconds),'--seed','42',*(['--extended'] if a.extended else [])],folder,'regression')
        result['regression']=reg.get('status','INCOMPLETE'); result['passedDurations']=reg.get('passedDurations',[]); result['regressionEvidenceSha256']=v.digest((folder/'regression.zip').read_bytes()); result['backup']=reg.get('backup');result['autoBackup']=reg.get('autoBackup')
        if code!=0 or result['regression']!='ANDROID_REGRESSION_PASSED' or reg.get('cleanup')!='CLEAN': raise RuntimeError('Android regression not approved; no candidate bundle built')
        v.preflight(root,auto,True)
        # No upload/signing side effects. The existing R8/resource shrink configuration is preserved.
        v.run_logged(['cmd.exe','/d','/c','gradlew.bat',':app:bundleRelease','-x',':app:uploadCrashlyticsMappingFileRelease','--console=plain'],folder/'bundle-gradle.txt',root,2400)
        v.preflight(root,auto,True)
        bundle=root/'app/build/outputs/bundle/release/app-release.aab'; result['bundle']=validate_bundle(bundle)
        # Keep candidate and mapping locally, do not include AAB or mapping in shared report ZIP.
        candidate=downloads/('StackFactory-1.9.0-candidate-'+rid); candidate.mkdir()
        shutil.copyfile(bundle,candidate/'app-release.aab')
        if v.digest((candidate/'app-release.aab').read_bytes())!=result['bundle']['sha256']: raise RuntimeError('Candidate copy hash mismatch')
        mapping=root/'app/build/outputs/mapping/release/mapping.txt'
        if not mapping.is_file() or mapping.stat().st_size==0: raise RuntimeError('Expected R8 mapping missing')
        shutil.copyfile(mapping,candidate/'mapping.txt'); result['mappingSha256']=v.digest(mapping.read_bytes()); result['candidateBundle']='LOCAL_CANDIDATE_BUILT'; result['candidateDirectory']=str(candidate)
        if not a.skip_compare:
            v.run_logged(['cmd.exe','/d','/c','gradlew.bat','--stop'],folder/'gradle-stop-before-comparison.txt',root,120)
            hashes=reg['apkSha256']
            code,measurement=run_child('auto_benchmark.py',[*common,'--dedicated-offline-emulator','--seconds',str(a.compare_seconds),'--seed','42','--expected-app-hash',hashes[v.PACKAGE],'--expected-test-hash',hashes[v.PACKAGE+'.test']],folder,'comparison')
            result['comparison']=measurement.get('status','INCOMPLETE'); result['comparisonEvidenceSha256']=v.digest((folder/'comparison.zip').read_bytes())
            result['performance']=measurement.get('comparison'); result['sessions']=measurement.get('sessions',[])
            if code!=0 or result['comparison']!='COMPARABLE_AUTOMATED_ABBA' or measurement.get('cleanup')!='CLEAN': result['status']='CANDIDATE_BUILT_MEASUREMENT_INCONCLUSIVE'
            else:
                result['emulatorTargetObserved']=result['performance']['targetObserved']
                result['status']='CANDIDATE_BUILT_REVIEW_REQUIRED' if result['emulatorTargetObserved'] else 'CANDIDATE_BUILT_PERFORMANCE_NOT_MET' 
        else: result['status']='CANDIDATE_BUILT_COMPARISON_PENDING'
        (candidate/'candidate.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
    except (Exception,KeyboardInterrupt) as e:
        result['error']=str(e) or type(e).__name__; print('BLOCKED:',result['error'],file=sys.stderr)
    finally:
        (folder/'summary.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for p in sorted(folder.iterdir()):
                if p.is_file(): z.write(p,p.name)
        print('REPORT:',archive,flush=True); print('PRODUCTION: BLOCKED',flush=True)
    return 0 if result['status']=='CANDIDATE_BUILT_REVIEW_REQUIRED' else 2
if __name__=='__main__':
    try: sys.exit("Legacy AAB generator disabled. Use FINALIZAR.ps1; sign AAB in Android Studio.")
    except Exception as e: print('BLOCKED:',e,file=sys.stderr); sys.exit(1)
