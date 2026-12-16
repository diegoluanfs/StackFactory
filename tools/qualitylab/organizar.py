"""Audit exact final Android manifest and centralize known StackFactory artifacts.
No Android sources are written. Unknown files and separate checkouts are not moved.
"""
from __future__ import annotations
import argparse, hashlib, json, os, re, stat, sys, time, uuid
from pathlib import Path
import validate as v
from workspace import location
KIT=Path(__file__).resolve().parent
REPORT_RE=re.compile(r'(?i)(?:StackFactory-(?:RC97-Auto|Final97(?:-1)?|AccountWallet97|LumisResilience97|AutoABBA97|Hybrid97|Dedicated95|Manual94[12]|Physical97|1\.9\.0-candidate|Source-Review)|Hybrid97-(?:Regression|AutoLab)|LumisResilience97-backup|Preload(?:AB93[35]|Auto93)|Stability932[123]?|Environment934|Performance94|SAPE9-adaptive)-\d{8}-\d{6}(?:-[0-9a-f]{8,12})?(?:\(\d+\))?(?:\.zip)?')


def linked(p):
    s=p.lstat()
    return stat.S_ISLNK(s.st_mode) or bool(getattr(s,'st_file_attributes',0)&0x400)


def assert_plain(p):
    if linked(p): raise RuntimeError(f'Link/reparse point: {p}')
    if not (p.is_dir() or p.is_file()): raise RuntimeError(f'Special file: {p}')


def fingerprint(p):
    """Exact bytes and relative paths, including empty directories; never follow links."""
    result=[]
    def visit(q,rel):
        assert_plain(q)
        if q.is_dir():
            result.append((rel,'dir'))
            for item in sorted(q.iterdir(),key=lambda x:x.name): visit(item,rel+'/'+item.name)
        else:
            with q.open('rb') as f: result.append((rel,'file',hashlib.file_digest(f,'sha256').hexdigest()))
    visit(p,'');return result


def verify_source(root,manifest):
    expected={**manifest['expected'],**{n:[c['after']] for n,c in manifest['changes'].items()}}
    out={'expected':len(expected),'verified':0,'missing':[],'mismatch':[],'unsafe':[]}
    for n,hashes in sorted(expected.items()):
        try:
            p=v.safe_path(root,n)
            if not p.exists(): out['missing'].append(n)
            elif not p.is_file(): out['unsafe'].append(n)
            elif v.matches(p.read_bytes(),hashes,n): out['verified']+=1
            else: out['mismatch'].append({'path':n,'sha256':v.digest(p.read_bytes())})
        except (ValueError,OSError) as e: out['unsafe'].append({'path':n,'error':str(e)})
    return out


def ensure_ignore(root):
    p=v.safe_path(root,'.gitignore');data=p.read_bytes() if p.exists() else b''
    # Preserve exact existing content and newline convention. Ignore local evidence only.
    if b'/.qualitylab/' in data.splitlines(): return False
    newline=b'\r\n' if b'\r\n' in data else b'\n'
    v.atomic_write(p,data+(b'' if not data or data.endswith(b'\n') else newline)+b'/.qualitylab/'+newline)
    return True


def scopes(root,env):
    home=Path(env.get('USERPROFILE',str(Path.home())))
    raw=[('downloads',home/'Downloads'),('desktop',home/'Desktop'),('projetos',root.parent)]
    if env.get('LOCALAPPDATA'): raw.append(('localappdata',Path(env['LOCALAPPDATA'])/'StackFactory'))
    seen=set();result=[]
    for label,p in raw:
        if p.exists() and not linked(p):
            key=os.path.normcase(str(p.resolve()))
            if key not in seen: seen.add(key);result.append((label,p.resolve()))
    return result


def recognized(name,known):
    return name.casefold() in known or bool(REPORT_RE.fullmatch(name))


def scan(root,env,known):
    candidates=[];unknown=[];inspected=[]
    for label,folder in scopes(root,env):
        inspected.append(str(folder))
        for p in sorted(folder.iterdir(),key=lambda x:x.name.casefold()):
            if p==root: continue
            if label=='localappdata' and p.name.casefold()=='qualitylab': candidates.append((label,p));continue
            if recognized(p.name,known): candidates.append((label,p));continue
            if p.name.casefold().startswith(('stackfactory','stability932','preloadab93','preloadauto93','environment934','performance94','sape9-adaptive','hybrid97','lumisresilience97')):
                unknown.append(str(p))
            elif label=='localappdata': unknown.append(str(p))
    return candidates,unknown,inspected


def archive_one(root,label,source):
    assert_plain(source)
    if source.is_dir() and ((source/'.git').exists() or (source/'gradlew.bat').exists()):
        raise RuntimeError('Possible independent checkout; review manually')
    before=fingerprint(source)
    base=location(root,'archive'); dest=v.safe_path(base,label+'/'+source.name)
    dest.parent.mkdir(parents=True,exist_ok=True)
    if dest.exists():
        # Preserve both originals, even if identical; no destructive deduplication.
        dest=v.safe_path(base,label+'/'+source.name+'--'+uuid.uuid4().hex[:12])
    if dest.exists(): raise RuntimeError('Archive collision')
    # Rename only, no fallback copy/delete across volumes. Never delete the original on copy errors.
    os.rename(source,dest)
    if fingerprint(dest)!=before:
        raise RuntimeError(f'Post-move verification failed; original data retained at {dest}')
    return {'from':str(source),'to':str(dest),'verifiedEntries':len(before)}


def organize(root,move,env=None):
    root=root.resolve(); env=os.environ if env is None else env
    if root.name.casefold()!='stackfactory' or not (root/'gradlew.bat').is_file() or not (root/'app/build.gradle.kts').is_file():
        raise RuntimeError('Select the existing StackFactory project root, not a new directory')
    manifest=json.loads((KIT/'resilience-manifest.json').read_text(encoding='utf-8'))
    source=verify_source(root,manifest)
    known={n.casefold() for n in json.loads((KIT/'legacy-names.json').read_text())}
    candidates,unknown,inspected=scan(root,env,known)
    result={'source':source,'scannedRoots':inspected,'knownOutside':[str(p) for _,p in candidates], 'unknownOutside':unknown,'moved':[],'blocked':[],'gitignoreUpdated':False,'androidHomologation':'NOT_RUN'}
    good=source['verified']==source['expected']
    if move and good:
        result['gitignoreUpdated']=ensure_ignore(root)
        for label,p in candidates:
            try: result['moved'].append(archive_one(root,label,p))
            except (OSError,RuntimeError,ValueError) as e: result['blocked'].append({'path':str(p),'error':str(e)})
    candidates2,unknown2,_=scan(root,env,known)
    result['remainingKnownOutside']=[str(p) for _,p in candidates2];result['unknownOutside']=unknown2
    if move and good:
        result['sourceAfter']=verify_source(root,manifest)
        good=result['sourceAfter']['verified']==result['sourceAfter']['expected']
    result['status']='CONSOLIDATED' if good and not candidates2 and not unknown2 and not result['blocked'] else ('SOURCE_REVIEW_REQUIRED' if not good else 'REVIEW_REQUIRED')
    return result


def main():
    p=argparse.ArgumentParser();p.add_argument('--project',type=Path,required=True);p.add_argument('--move',action='store_true');a=p.parse_args()
    result=organize(a.project,a.move)
    dest=location(a.project,'reports')/('organizacao-'+time.strftime('%Y%m%d-%H%M%S')+'-'+uuid.uuid4().hex[:8]+'.json')
    dest.write_text(json.dumps(result,indent=2,ensure_ascii=False),encoding='utf-8')
    print('SOURCE:',result['source']['verified'],'/',result['source']['expected'])
    print('MOVED:',len(result['moved']),'REMAINING:',len(result['remainingKnownOutside'])+len(result['unknownOutside']))
    print('STATUS:',result['status']);print('REPORT:',dest)
    return 0 if result['status']=='CONSOLIDATED' else 2

if __name__=='__main__': sys.exit(main())
