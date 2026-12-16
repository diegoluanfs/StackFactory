"""Single-window build/install and actual compositor measurements on a dedicated emulator."""
from __future__ import annotations
import argparse, json, os, re, subprocess, sys, time, uuid, zipfile
from pathlib import Path
import validate as v
from workspace import location
import presentation as p

KIT=Path(__file__).resolve().parent
PKG=v.PACKAGE
FLAG='sape-mode.txt'

def main():
    ap=argparse.ArgumentParser(); ap.add_argument('--project',type=Path,required=True); ap.add_argument('--serial',default='emulator-5554')
    g=ap.add_mutually_exclusive_group(); g.add_argument('--measure',action='store_true'); g.add_argument('--compare',action='store_true')
    ap.add_argument('--seconds',type=int,choices=(60,90,120,180),default=90); args=ap.parse_args()
    if args.compare or args.measure: raise RuntimeError('Manual measurement retired; use CONSOLIDAR.ps1 or JOGAR.ps1 -Comparar')
    root=args.project.resolve(); manifest=json.loads((KIT/'manifest.json').read_text())
    if not (root/'gradlew.bat').is_file(): raise RuntimeError('Wrong project directory')
    v.preflight(root,manifest)
    adb=v.find_adb(); serial=args.serial
    if not re.fullmatch(r'emulator-\d+',serial): raise RuntimeError('Use a dedicated test emulator; no real user data')
    rid=time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]
    parent=location(root,'reports'); parent.mkdir(parents=True,exist_ok=True)
    folder=parent/('StackFactory-Hybrid97-'+rid); folder.mkdir()
    summary={'status':'INCOMPLETE','production':'BLOCKED','sessions':[],'cleanup':'NOT_STARTED'}
    owned=False; capture=False; reference_value='reference95:'+uuid.uuid4().hex[:12]
    def run(name,cmd,timeout=60): return v.run_logged(cmd,folder/(name+'.txt'),root,timeout)
    def dev(name,*args,timeout=60): return run(name,[adb,'-s',serial,*args],timeout)
    def shell(name,command): return dev(name,'shell',command)
    def runas(name,cmd): return shell(name,f"run-as {PKG} sh -c '{cmd}'")
    def flags_absent(label):
        # A fresh emulator may not yet have the APK. Existing APKs must prove flags absent.
        result=runas(label,'if [ -e files/sape-mode.txt ] || [ -e files/sape-preload.txt ]; then echo FLAGS_PRESENT; else echo FLAGS_ABSENT; fi').strip()
        if result!='FLAGS_ABSENT': raise RuntimeError('Existing experimental flags; do not overwrite or remove them')
    def stop(label): return shell(label,'am force-stop '+PKG)
    def start(label):
        out=shell(label,'am start -W -n '+PKG+'/.MainActivity')
        if 'Error:' in out or 'Exception' in out or 'Status: ok' not in out: raise RuntimeError('Activity did not launch')
    def cleanup(label):
        nonlocal owned
        if not owned: return
        stop(label+'_stop')
        out=runas(label+'_flag',f'if [ ! -e files/{FLAG} ]; then echo ABSENT; elif [ "$(cat files/{FLAG})" = "{reference_value}" ]; then rm files/{FLAG} && echo REMOVED; else echo CHANGED; fi').strip()
        if out not in ('ABSENT','REMOVED'): raise RuntimeError('Owned flag changed; manual review required')
        owned=False; flags_absent(label+'_flags')
    def config(label):
        return {k:shell(label+'_'+k,cmd).strip() for k,cmd in [('display','wm size'),('density','wm density'),('sdk','getprop ro.build.version.sdk'),('renderer','dumpsys SurfaceFlinger | grep -i "GLES:"'),('refresh','settings get system peak_refresh_rate')]}
    def installed(label):
        path=shell(label+'_path','pm path '+PKG).strip()
        if not re.fullmatch(r'package:/[A-Za-z0-9_./=+~-]+\.apk',path): raise RuntimeError('Expected one APK')
        raw=shell(label+'_hash','sha256sum '+path[8:]).strip()
        if raw.split()[0]!=apkhash: raise RuntimeError('APK identity mismatch')
    def measure(mode, label):
        nonlocal capture, owned
        if mode=='reference95':
            stop(label+'_before'); flags_absent(label+'_initial')
            # Set ownership before attempting creation, so ambiguous ADB replies still trigger review/cleanup.
            owned=True
            out=runas(label+'_create',f'mkdir -p files && set -C && echo {reference_value} > files/sape-mode.txt && echo CREATED').strip()
            if out!='CREATED': raise RuntimeError('Reference flag creation unconfirmed')
        else:
            flags_absent(label+'_initial'); stop(label+'_before')
        installed(label+'_before'); start(label+'_launch')
        print(f'\n{label}: {mode}. Entre no jogo, jogue por pelo menos 20 segundos para estabilizar a superficie, e pressione ENTER para medir por {args.seconds}s.',flush=True)
        input(); pid=shell(label+'_pid','pidof '+PKG).strip()
        if not re.fullmatch(r'\d+',pid): raise RuntimeError('Invalid app PID')
        before_logs=dev(label+'_engine_start','logcat','-d','-v','brief','--pid='+pid,'-s','SF_ENGINE:I','*:S')
        conf=config(label+'_start'); shell(label+'_gfx_reset','dumpsys gfxinfo '+PKG+' reset')
        # Global counters are intentionally used only on the dedicated emulator. Disable in finally.
        capture=True; shell(label+'_capture_start','dumpsys SurfaceFlinger --timestats -clear -enable')
        began=time.monotonic(); print('Jogue normalmente. A coleta termina automaticamente.',flush=True)
        while time.monotonic()-began<args.seconds:
            remain=args.seconds-(time.monotonic()-began); time.sleep(min(10,max(0,remain)))
            print(f'Medindo: {min(args.seconds,int(time.monotonic()-began))}/{args.seconds}s',flush=True)
        elapsed=time.monotonic()-began
        raw=shell(label+'_surface','dumpsys SurfaceFlinger --timestats -dump')
        shell(label+'_capture_stop','dumpsys SurfaceFlinger --timestats -disable'); capture=False
        pid2=shell(label+'_pid_end','pidof '+PKG).strip(); conf2=config(label+'_end')
        shell(label+'_gfx','dumpsys gfxinfo '+PKG); shell(label+'_frames','dumpsys gfxinfo '+PKG+' framestats'); shell(label+'_memory','dumpsys meminfo '+PKG)
        logs=dev(label+'_engine','logcat','-d','-v','brief','--pid='+pid,'-s','SF_ENGINE:I','*:S')
        installed(label+'_end')
        record={'mode':mode,'seconds':elapsed,'config':conf,'apkSha256':apkhash,'pid':pid,'pidEnd':pid2,'valid':False}
        try:
            if pid!=pid2 or conf!=conf2: raise ValueError('App PID or display/renderer changed')
            record['engine']=p.stable_engine(before_logs,logs,mode)
            record['layer']=p.select_layer(raw,mode); record['valid']=True
        except ValueError as e: record['reason']=str(e)
        summary['sessions'].append(record)
        print(json.dumps(record,indent=2,ensure_ascii=False),flush=True)
        cleanup(label+'_cleanup')
    try:
        if dev('device','get-state').strip()!='device' or shell('qemu','getprop ro.kernel.qemu').strip()!='1' or shell('boot','getprop sys.boot_completed').strip()!='1': raise RuntimeError('Emulator not ready')
        existing=shell('existing','pm path '+PKG).strip()
        if existing.startswith('package:'): flags_absent('initial_flags')
        elif existing: raise RuntimeError('Unexpected package state')
        summary['cleanup']='CLEAN'
        backup=location(root,'backups')/('Dedicated95-backup-'+rid)
        summary['patch']=v.apply(root,manifest,backup,KIT/'payload'); print(summary['patch'],flush=True)
        if backup.exists(): summary['backup']=str(backup); print('Backup:',backup,flush=True)
        v.preflight(root,manifest,True)
        run('gradle',['cmd.exe','/d','/c','gradlew.bat',':app:assembleDebug','--console=plain'],2400)
        apk=root/'app/build/outputs/apk/debug/app-debug.apk'; apkhash=v.digest(apk.read_bytes()); summary['apkSha256']=apkhash
        if not re.search(r'(?m)^Success\s*$',dev('install','install','-r',str(apk),timeout=180)): raise RuntimeError('APK install failed')
        installed('installed'); flags_absent('postinstall_flags')
        if args.compare:
            measure('reference95','01_reference'); measure('dedicated','02_dedicated')
            summary['comparison']=p.compare(*summary['sessions']); summary['status']=summary['comparison']['status']
        elif args.measure:
            measure('dedicated','01_dedicated'); summary['status']='MEASURED' if summary['sessions'][0]['valid'] else 'INCONCLUSIVE'
        else:
            stop('before_play'); start('launch'); summary['status']='INSTALLED_NOT_BENCHMARKED'
    except (Exception,KeyboardInterrupt) as e:
        summary['error']=str(e) or type(e).__name__; print('BLOCKED:',summary['error'],file=sys.stderr)
    finally:
        if capture:
            try: shell('finally_capture_stop','dumpsys SurfaceFlinger --timestats -disable'); capture=False
            except Exception as e: summary['captureCleanupError']=str(e)
        if owned:
            try: cleanup('finally_reference')
            except Exception as e: summary['cleanupError']=str(e)
        if capture or owned: summary['cleanup']='MANUAL_REQUIRED'; summary['status']='INCOMPLETE'
        (folder/'summary.json').write_text(json.dumps(summary,indent=2,ensure_ascii=False),encoding='utf-8')
        archive=folder.with_suffix('.zip')
        with zipfile.ZipFile(archive,'x',zipfile.ZIP_DEFLATED) as z:
            for path in sorted(folder.iterdir()):
                if path.is_file(): z.write(path,path.name)
        print('REPORT:',archive,flush=True)
    return 0 if summary['status'] in ('MEASURED','EXPLORATORY_MANUAL_COMPARISON','INSTALLED_NOT_BENCHMARKED') else 1

if __name__=='__main__':
    try: sys.exit(main())
    except Exception as e: print('BLOCKED:',e,file=sys.stderr); sys.exit(1)
