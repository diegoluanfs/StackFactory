"""Final offline emulator validation. No bundle generation, signing, deployment or manual gameplay."""
from __future__ import annotations
import argparse, json, os, re, shutil, subprocess, sys, time, uuid, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET
import validate as v
from workspace import location
KIT=Path(__file__).resolve().parent


def jdk_version(path):
    try:
        if not all((path/'bin'/n).is_file() for n in ('java.exe','javac.exe')): return None
        m=re.search(r'^JAVA_VERSION="(\d+)',(path/'release').read_text(encoding='utf-8'),re.M)
        if m and 17<=int(m[1])<=25: return int(m[1])
    except (OSError,UnicodeError): pass
    return None


def discover_jdk(env):
    candidates=[]; roots=[]
    if env.get('JAVA_HOME'): candidates.append(Path(env['JAVA_HOME'].strip('" ')))
    java=shutil.which('javac',path=env.get('PATH',''))
    if java: candidates.append(Path(java).resolve().parent.parent)
    for key in ('ProgramFiles','ProgramW6432','LOCALAPPDATA'):
        if env.get(key):
            base=Path(env[key]); roots += [base/x for x in ('Android/Android Studio/jbr','Eclipse Adoptium','Java','Microsoft','Programs/Eclipse Adoptium')]
    if env.get('USERPROFILE'):
        base=Path(env['USERPROFILE']);roots += [base/'.gradle/jdks',base/'.jdks']
    if env.get('GRADLE_USER_HOME'): roots.append(Path(env['GRADLE_USER_HOME'])/'jdks')
    for root in roots:
        if not root.is_dir(): continue
        candidates.append(root)
        # Bounded traversal; common vendor and Gradle toolchain layouts.
        try:
            for child in root.iterdir():
                if child.is_dir():
                    candidates.append(child)
                    if not (child/'bin/javac.exe').is_file():
                        candidates.extend(x for x in child.iterdir() if x.is_dir())
        except OSError: continue
    valid={p.resolve():jdk_version(p) for p in candidates}
    valid={p:n for p,n in valid.items() if n is not None}
    if not valid: raise RuntimeError('No compatible installed JDK (17–25) found; check Android Studio JDK installation.')
    return max(valid,key=lambda p:valid[p])


def configure_java(env,jdk):
    if jdk_version(jdk) is None: raise RuntimeError('Invalid JDK')
    env['JAVA_HOME']=str(jdk)
    env['PATH']=str(jdk/'bin')+os.pathsep+os.pathsep.join(x for x in env.get('PATH','').split(os.pathsep) if x and x!='\\bin')
    # Keep unrelated options; remove previous explicit override in standard quoted/unquoted forms.
    old=env.get('GRADLE_OPTS','')
    old=re.sub(r'(?<!\S)"-Dorg\.gradle\.java\.home=[^"]*"|(?<!\S)-Dorg\.gradle\.java\.home="[^"]*"|(?<!\S)-Dorg\.gradle\.java\.home=[^\s"]+', '',old)
    env['GRADLE_OPTS']=(old+' "-Dorg.gradle.java.home='+jdk.as_posix()+'"').strip()


def report_parent(stem):
    return location(KIT.parents[1],'reports')


def checked_report(raw,stem,archive=False):
    p=Path(raw).resolve(); prefix='Hybrid97-Regression-' if stem=='regression' else 'StackFactory-AutoABBA97-'
    if p.parent!=report_parent(stem) or not re.fullmatch(re.escape(prefix)+r'\d{8}-\d{6}-[0-9a-f]{8}'+(r'\.zip' if archive else ''),p.name):
        raise RuntimeError('Unexpected child report path')
    return p


def run_child(script,args,folder,stem):
    command=[sys.executable,str(KIT/script),*args]; reports=[]; partial=None
    print('RUN:', ' '.join(command),flush=True)
    with (folder/(stem+'.txt')).open('w',encoding='utf-8') as log:
        proc=subprocess.Popen(command,stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace',env={**os.environ,'PYTHONIOENCODING':'utf-8','PYTHONUNBUFFERED':'1'})
        try:
            for line in proc.stdout:
                log.write(line);log.flush();print(line,end='',flush=True)
                if line.startswith('REPORT_DIR: '): partial=checked_report(line[12:].strip(),stem)
                if line.startswith('REPORT: '): reports.append(checked_report(line[8:].strip(),stem,True))
            code=proc.wait()
        except BaseException:
            # On Ctrl+C the console normally interrupts both parent and child. Give child time to archive.
            try: proc.wait(timeout=15)
            except subprocess.TimeoutExpired: proc.terminate();proc.wait(timeout=15)
            raise
        finally:
            if proc.stdout: proc.stdout.close()
            if partial and partial.is_dir():
                dest=folder/(stem+'-partial');dest.mkdir(exist_ok=True)
                for item in partial.iterdir():
                    if item.is_file() and not item.is_symlink() and item.suffix in ('.txt','.json'):
                        shutil.copyfile(item,dest/item.name)
    if len(reports)!=1 or not reports[0].is_file(): raise RuntimeError(f'{stem}: expected one complete report, exit={code}. Partial logs preserved when available.')
    target=folder/(stem+'.zip');shutil.copyfile(reports[0],target)
    with zipfile.ZipFile(target) as z:
        if z.testzip() is not None: raise RuntimeError('Corrupt child report')
        summary=json.loads(z.read('summary.json'))
    return code,summary


def build_evidence(root):
    result={}
    for variant in ('Debug','Release'):
        paths=sorted((root/f'app/build/test-results/test{variant}UnitTest').glob('TEST-*.xml'))
        counts={k:0 for k in ('tests','failures','errors','skipped')}
        for path in paths:
            suite=ET.parse(path).getroot()
            if suite.tag!='testsuite': raise RuntimeError('Unexpected test result XML')
            for k in counts: counts[k]+=int(suite.attrib.get(k,'0'))
        result[variant]={'reports':len(paths),**counts}
        if counts['tests']<=counts['skipped'] or counts['failures'] or counts['errors']: raise RuntimeError(f'{variant}: missing or failing unit-test evidence')
    lint=root/'app/build/reports/lint-results-release.xml';issues={}; severe=0
    if lint.is_file():
        for issue in ET.parse(lint).getroot().iter('issue'):
            severity=issue.attrib.get('severity','Unknown'); key=issue.attrib.get('id','Unknown')+' / '+severity
            issues[key]=issues.get(key,0)+1
            severe+=severity.lower() in ('error','fatal')
    result['lint']={'xmlAvailable':lint.is_file(),'issuesByRule':issues,'errors':severe if lint.is_file() else None}
    if severe: raise RuntimeError('Lint XML contains errors')
    mapping=root/'app/build/outputs/mapping/release/mapping.txt'
    result['r8MappingPresent']=mapping.is_file() and mapping.stat().st_size>0
    if not result['r8MappingPresent']: raise RuntimeError('Release R8 mapping missing')
    return result


def gate(reg,measurement,extended):
    if reg.get('status')!='ANDROID_REGRESSION_PASSED' or reg.get('cleanup')!='CLEAN': return 'REGRESSION_BLOCKED'
    required={120,600,1800} if extended else {120}
    if not required.issubset(reg.get('passedDurations',[])): return 'ENDURANCE_INCOMPLETE'
    perf=measurement.get('comparison') or {}
    if measurement.get('status')!='COMPARABLE_AUTOMATED_ABBA' or measurement.get('cleanup')!='CLEAN' or len(measurement.get('sessions',[]))!=4: return 'PERFORMANCE_INCONCLUSIVE'
    if not perf.get('targetObserved'): return 'PERFORMANCE_TARGET_NOT_MET'
    jank=perf.get('hybridTimelineJankFractions',[])
    if len(jank)!=2 or any(x is None for x in jank): return 'FPS_TARGET_OBSERVED_JANK_UNKNOWN'
    if any(not 0<=x<=.10 for x in jank): return 'JANK_TARGET_NOT_MET'
    return 'EMULATOR_GATES_PASSED' if extended else 'EMULATOR_SHORT_GATES_PASSED'


def apply_resilience(root, parent):
    manifest=json.loads((KIT/'resilience-manifest.json').read_text())
    # An exact AccountWallet97 tree is required, including the 359 historic paths.
    # A mixed/new unknown tree is never overwritten. Backup includes only this increment.
    backup=parent/('LumisResilience97-backup-'+uuid.uuid4().hex[:12])
    status=v.apply(root,manifest,backup,KIT/'payload')
    return status, str(backup) if backup.exists() else None, len(v.preflight(root,manifest,True))


def jvm_evidence(root):
    path=root/'app/build/test-results/testDebugUnitTest/TEST-com.diegoluan.lumis.ProfileResilienceTest.xml'
    if not path.is_file(): raise RuntimeError('Missing Lumis JVM test evidence')
    suite=ET.parse(path).getroot()
    if suite.tag!='testsuite' or int(suite.attrib.get('tests','0'))!=15 or any(int(suite.attrib.get(k,'0')) for k in ('failures','errors','skipped')):
        raise RuntimeError('Lumis JVM suite not fully passed')
    return {'status':'PASSED','count':15}


def check_emulator(root, folder, serial):
    if not re.fullmatch(r'emulator-\d+',serial or ''): raise RuntimeError('Dedicated offline emulator required')
    adb=v.find_adb(); prefix=[adb,'-s',serial]
    def probe(label):
        qemu=v.run_logged(prefix+['shell','getprop','ro.kernel.qemu'],folder/(label+'_qemu.txt'),root,15)
        if qemu.strip()!='1': raise RuntimeError('Not an Android emulator')
        boot=v.run_logged(prefix+['shell','getprop','sys.boot_completed'],folder/(label+'_boot.txt'),root,20)
        if boot.strip()!='1': raise RuntimeError('Emulator boot not complete')
        packages=v.run_logged(prefix+['shell','pm','list','packages','android'],folder/(label+'_pm.txt'),root,25)
        if not any(line.startswith('package:') for line in packages.splitlines()): raise RuntimeError('Package Manager did not respond')
    try:
        probe('adb_health');return 'HEALTHY'
    except (RuntimeError,subprocess.TimeoutExpired):
        # Reconnect only the selected emulator. No kill-server, wipe, uninstall or reboot.
        try:
            v.run_logged(prefix+['reconnect'],folder/'adb_reconnect.txt',root,15)
            time.sleep(5)
            probe('adb_health_retry');return 'RECOVERED'
        except (RuntimeError,subprocess.TimeoutExpired) as exc:
            raise RuntimeError('ADB/Package Manager unresponsive. Cold Boot Now in Android Studio Device Manager; do not Wipe Data. JVM results are retained.') from exc


def main():
    ap=argparse.ArgumentParser();ap.add_argument('--project',type=Path,required=True);ap.add_argument('--serial',default='emulator-5554');ap.add_argument('--jvm-only',action='store_true');ap.add_argument('--extended',action='store_true');ap.add_argument('--compare-seconds',type=int,choices=(60,90,120,180),default=90);a=ap.parse_args()
    root=a.project.resolve()
    if root!=KIT.parents[1]: raise RuntimeError('Run the QA tools from StackFactory/tools/qualitylab')
    downloads=report_parent('comparison');downloads.mkdir(parents=True,exist_ok=True)
    folder=downloads/('StackFactory-LumisResilience97-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]);folder.mkdir()
    result={'status':'INCOMPLETE','production':'BLOCKED','candidateBundle':'ANDROID_STUDIO_ONLY','regression':'NOT_RUN','comparison':'NOT_RUN','extended':a.extended,'externalChecks':['Physical signed release (performance and lifecycle)','Lumis Core backend contract, idempotent mutation endpoints, rules/App Check, account migration and real Google OAuth','Play Billing and restore / ads and consent','Play Console versionCode, signing, privacy and pre-launch evidence']}
    try:
        if (not a.jvm_only and not re.fullmatch(r'emulator-\d+',a.serial)) or not (root/'gradlew.bat').is_file(): raise RuntimeError('Valid StackFactory project and dedicated emulator required')
        jdk=discover_jdk(os.environ);configure_java(os.environ,jdk);result['javaMajor']=jdk_version(jdk)
        print('JDK:',jdk,flush=True)
        v.run_logged([str(jdk/'bin/java.exe'),'-version'],folder/'java.txt',root,60)
        v.run_logged(['cmd.exe','/d','/c','gradlew.bat','--version'],folder/'gradle-version.txt',root,300)
        v.run_logged(['cmd.exe','/d','/c','gradlew.bat','help','--console=plain'],folder/'gradle-help.txt',root,900)
        result['javaGradle']='PASSED'
        parent=location(root,'backups')
        status,backup,count=apply_resilience(root,parent)
        result['resiliencePatch']=status;result['resilienceVerifiedPaths']=count
        if backup: result['resilienceBackup']=backup
        # Run these tests even if the Android emulator is unavailable. No network calls.
        v.run_logged(['cmd.exe','/d','/c','gradlew.bat',':app:testDebugUnitTest','--tests','com.diegoluan.lumis.ProfileResilienceTest','--console=plain'],folder/'lumis-jvm.txt',root,900)
        result['lumisJvm']=jvm_evidence(root)
        evidence=root/'app/build/test-results/testDebugUnitTest/TEST-com.diegoluan.lumis.ProfileResilienceTest.xml'
        shutil.copyfile(evidence,folder/'lumis-jvm.xml')
        if a.jvm_only:
            result['status']='JVM_RESILIENCE_PASSED'
            return 0
        result['adbHealth']=check_emulator(root,folder,a.serial)
        common=['--project',str(root),'--serial',a.serial,'--dedicated-offline-emulator','--seed','42']
        code,reg=run_child('benchmark.py',[*common,'--apply','--regression-only','--seconds','120',*(['--extended'] if a.extended else [])],folder,'regression')
        result['regression']=reg.get('status');result['passedDurations']=reg.get('passedDurations',[]);result['accountWallet']=reg.get('accountWallet',{})
        if code!=0 or result['regression']!='ANDROID_REGRESSION_PASSED' or reg.get('cleanup')!='CLEAN': raise RuntimeError('Regression not approved')
        aw=result['accountWallet']
        if aw.get('local')!='PASSED' or aw.get('localCount')!=21 or not isinstance(aw.get('auth'),dict) or aw['auth'].get('status')!='PASSED' or aw['auth'].get('count')!=3: raise RuntimeError('Account/wallet gates incomplete')
        result['buildEvidence']=build_evidence(root)
        manifest=json.loads((KIT/'auto-manifest.json').read_text());result['verifiedPaths']=len(v.preflight(root,manifest,True))
        h=reg['apkSha256'];result['apkSha256']=h
        code,measurement=run_child('auto_benchmark.py',[*common,'--seconds',str(a.compare_seconds),'--expected-app-hash',h[v.PACKAGE],'--expected-test-hash',h[v.PACKAGE+'.test']],folder,'comparison')
        result['comparison']=measurement.get('status');result['performance']=measurement.get('comparison');result['sessions']=measurement.get('sessions',[])
        result['status']=gate(reg,measurement,a.extended)
        if code!=0: result['status']='PERFORMANCE_INCONCLUSIVE'
        v.preflight(root,manifest,True)
    except (Exception,KeyboardInterrupt) as e:
        result['status']='INCOMPLETE';result['error']=str(e) or type(e).__name__;print('BLOCKED:',result['error'],flush=True)
    finally:
        (folder/'summary.json').write_text(json.dumps(result,indent=2,ensure_ascii=False),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for file in sorted(folder.rglob('*')):
                if file.is_file(): z.write(file,file.relative_to(folder))
        print('REPORT:',archive,flush=True);print('PRODUCTION: BLOCKED',flush=True)
    return 0 if result['status'] in ('EMULATOR_GATES_PASSED','EMULATOR_SHORT_GATES_PASSED') else 2

if __name__=='__main__': sys.exit(main())
