"""Measure an already installed non-debuggable 1.9.0 on a dedicated physical device.
No install, uninstall, account changes, flags, or app instrumentation. Global compositor
counters are reset only with explicit dedicated-device consent. Export only app layers.
"""
from __future__ import annotations
import argparse,json,os,re,subprocess,sys,time,uuid,zipfile
from pathlib import Path
import presentation as p
import validate as v
from workspace import location

PKG=v.PACKAGE

def release_identity(raw):
    versions=set(re.findall(r'\bversionCode=(\d+)\b',raw)); names=set(re.findall(r'(?m)^\s*versionName=([^\r\n]+)',raw)); flags=re.findall(r'(?m)^\s*(?:pkgFlags|flags)=\[([^\]]*)\]',raw)
    if versions!={'10'} or names!={'1.9.0'} or not flags or any(re.search(r'\bDEBUGGABLE\b',f) for f in flags):
        raise RuntimeError('Expected non-debuggable StackFactory 1.9.0 versionCode 10; check installed test track')
    return {'versionCode':10,'versionName':'1.9.0','debuggable':False}

def app_layers(raw):
    matches=list(re.finditer(r'(?m)^\s*layerName\s*=\s*(.+?)\s*$',raw)); out=[]
    for i,m in enumerate(matches):
        if PKG in m[1]: out.append(raw[m.start():matches[i+1].start() if i+1<len(matches) else len(raw)])
    return '\n'.join(out)

def main():
    ap=argparse.ArgumentParser(); ap.add_argument('--serial',required=True); ap.add_argument('--dedicated-test-device',action='store_true'); ap.add_argument('--seconds',type=int,choices=(120,600,1800),default=120); a=ap.parse_args()
    if not a.dedicated_test_device or a.serial.startswith('emulator-'): raise RuntimeError('Dedicated physical test device required; no real player data')
    adb=v.find_adb(); parent=location(Path(__file__).resolve().parents[2],'reports'); parent.mkdir(exist_ok=True)
    folder=parent/('StackFactory-Physical97-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]);folder.mkdir()
    result={'status':'INCOMPLETE','production':'BLOCKED','captureCleanup':'NOT_STARTED'}; capture=False
    def dev(*args):
        proc=subprocess.run([adb,'-s',a.serial,*args],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=60,check=True)
        return proc.stdout.decode('utf-8','replace').strip()
    def shell(*args): return dev('shell',*args)
    def identity():
        ident=release_identity(shell('dumpsys','package',PKG)); paths=shell('pm','path',PKG).splitlines(); hashes=[]
        for path in paths:
            if not re.fullmatch(r'package:/[A-Za-z0-9_./=+~-]+\.apk',path): raise RuntimeError('Unrecognized installed APK path')
            h=shell('sha256sum',path[8:]).split()[0]
            if not re.fullmatch(r'[0-9a-f]{64}',h): raise RuntimeError('APK hash unavailable')
            hashes.append(h)
        if not hashes: raise RuntimeError('No installed APKs')
        ident['installedApkHashes']=sorted(hashes);return ident
    def config(): return {k:shell(*args) for k,args in [('size',('wm','size')),('density',('wm','density')),('sdk',('getprop','ro.build.version.sdk')),('model',('getprop','ro.product.model'))]}
    try:
        if dev('get-state')!='device' or shell('getprop','ro.kernel.qemu')=='1': raise RuntimeError('Physical device unavailable')
        if shell('getprop','sys.boot_completed')!='1': raise RuntimeError('Android not booted')
        result['identity']=identity(); result['configuration']=config()
        print('Abra o StackFactory instalado pelo teste interno da Play Store; jogue 20s e pressione ENTER.',flush=True);input()
        pid=shell('pidof',PKG); result['pidStart']=pid
        if not re.fullmatch(r'\d+',pid): raise RuntimeError('App not running')
        capture=True; shell('dumpsys','SurfaceFlinger','--timestats','-clear','-enable'); start=time.monotonic()
        while time.monotonic()-start<a.seconds:
            time.sleep(min(10,max(0,a.seconds-(time.monotonic()-start))))
            print(f'Medindo {min(a.seconds,int(time.monotonic()-start))}/{a.seconds}s',flush=True)
        result['elapsedSeconds']=time.monotonic()-start
        raw=shell('dumpsys','SurfaceFlinger','--timestats','-dump'); shell('dumpsys','SurfaceFlinger','--timestats','-disable');capture=False;result['captureCleanup']='CLEAN'
        filtered=app_layers(raw); (folder/'app-surface.txt').write_text(filtered,encoding='utf-8'); del raw
        result['pidEnd']=shell('pidof',PKG)
        if result['pidEnd']!=pid or identity()!=result['identity'] or config()!=result['configuration']: raise RuntimeError('PID, APK identity or configuration changed')
        result['layer']=p.select_layer(filtered,'dedicated'); y=result['layer']
        result['performanceTargetObserved']=y['averageFps']>=30 and y['p95Ms']<=34
        (folder/'memory.txt').write_text(shell('dumpsys','meminfo',PKG),encoding='utf-8')
        result['status']='PHYSICAL_MEASUREMENT_REVIEW_REQUIRED'
    except (Exception,KeyboardInterrupt) as e: result['error']=str(e) or type(e).__name__;print('BLOCKED:',result['error'],file=sys.stderr)
    finally:
        if capture:
            try: shell('dumpsys','SurfaceFlinger','--timestats','-disable'); result['captureCleanup']='CLEAN'
            except Exception as e: result['captureCleanup']='MANUAL_REQUIRED';result['cleanupError']=str(e)
        (folder/'summary.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for path in sorted(folder.iterdir()): z.write(path,path.name)
        print('REPORT:',archive,flush=True)
    return 0 if result['status']=='PHYSICAL_MEASUREMENT_REVIEW_REQUIRED' else 1
if __name__=='__main__':
    try: sys.exit(main())
    except Exception as e: print('BLOCKED:',e,file=sys.stderr);sys.exit(1)
