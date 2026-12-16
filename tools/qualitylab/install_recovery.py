"""Bounded, hash-verified ADB installation on the dedicated emulator only."""
import re
import subprocess


def installed_hash(dev, label, pkg):
    listing = dev(label+'_packages', 'shell', 'pm', 'list', 'packages', pkg, timeout=45)
    lines = [s.strip() for s in listing.splitlines() if s.strip()]
    if any(not re.fullmatch(r'package:[A-Za-z0-9_.]+', s) for s in lines):
        raise RuntimeError('Unexpected package-manager output: '+pkg)
    if 'package:'+pkg not in lines:
        return None
    paths = dev(label+'_path', 'shell', 'pm', 'path', pkg, timeout=45).strip().splitlines()
    if len(paths)!=1 or not re.fullmatch(r'package:/[A-Za-z0-9_./=+~-]+\.apk', paths[0]):
        raise RuntimeError('Expected one installed APK: '+pkg)
    path = paths[0][8:]
    value = dev(label+'_hash', 'shell', 'sha256sum '+path, timeout=90).strip().split()
    if len(value)!=2 or not re.fullmatch(r'[0-9a-f]{64}',value[0]) or value[1]!=path:
        raise RuntimeError('Invalid installed APK hash: '+pkg)
    return value[0]


def ensure_apk(dev, pkg, path, expected):
    if not re.fullmatch(r'[0-9a-f]{64}',expected):
        raise ValueError('Expected SHA-256 required')
    label = 'install_'+pkg
    if dev(label+'_state','get-state',timeout=30).strip()!='device':
        raise RuntimeError('ADB unavailable before install')
    if dev(label+'_boot','shell','getprop sys.boot_completed',timeout=30).strip()!='1':
        raise RuntimeError('Android not fully booted')
    if installed_hash(dev,label+'_before',pkg)==expected:
        print('REUSE: exact installed APK '+pkg,flush=True)
        return 'REUSED_HASH_VERIFIED'
    dev(label+'_stop','shell','am','force-stop',pkg,timeout=30)
    try:
        output = dev(label,'install','--no-streaming','-r',str(path),timeout=300)
    except subprocess.TimeoutExpired:
        # An ADB client timeout does not establish whether Android committed installation.
        # Never launch a second installer on top of a possibly active package-manager session.
        if installed_hash(dev,label+'_after_timeout',pkg)==expected:
            print('RECOVERED: exact installed APK after timeout '+pkg,flush=True)
            return 'TIMEOUT_BUT_HASH_VERIFIED'
        raise RuntimeError('Install timed out; expected APK not verified: '+pkg)
    if not re.search(r'(?m)^Success\s*$',output):
        raise RuntimeError('Installation success not reported: '+pkg)
    if installed_hash(dev,label+'_after',pkg)!=expected:
        raise RuntimeError('Installed APK mismatch: '+pkg)
    return 'INSTALLED_HASH_VERIFIED'


def diagnostics(dev):
    # Read-only and bounded; no reset, uninstall, data wipe, server restart or permission changes.
    for label,args in [('adb_state',('get-state',)),('boot',('shell','getprop sys.boot_completed')),('storage',('shell','df -k /data /data/local/tmp')),('pm',('shell','pm list packages com.diegoluan.stackfactory')),('install_log',('shell','logcat -d -t 200 -s PackageManager PackageInstaller installd adbd'))]:
        try:
            dev('install_diagnostic_'+label,*args,timeout=20)
        except (RuntimeError, OSError, subprocess.TimeoutExpired) as exc:
            print('DIAGNOSTIC unavailable:',label,str(exc),flush=True)
