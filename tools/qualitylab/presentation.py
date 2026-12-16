"""Parse Android compositor layer timing. Never substitute Window gfxinfo for SurfaceView frames."""
from __future__ import annotations
import math, re
PACKAGE='com.diegoluan.stackfactory'

def parse_layers(text):
    matches=list(re.finditer(r'^\s*layerName\s*=\s*(.+?)\s*$',text,re.M))
    layers=[]
    for i,m in enumerate(matches):
        name=m.group(1); body=text[m.end():matches[i+1].start() if i+1<len(matches) else len(text)]
        if PACKAGE not in name: continue
        total=re.search(r'^\s*totalFrames\s*=\s*(\d+)\s*$',body,re.M)
        fps=re.search(r'^\s*averageFPS\s*=\s*(\d+(?:\.\d+)?)\s*$',body,re.M)
        # Android 37 uses present2present, while older dumps may use presentToPresent.
        # Only match the exact header inside this layer, not present2presentDelta or global stats.
        headers=list(re.finditer(r'^\s*(?:presentToPresent|present2present)[ \t]+histogram[ \t]+is[ \t]+as[ \t]+below:[ \t]*\r?$',body,re.I|re.M))
        if len(headers)>1: raise ValueError('Ambiguous presentation histogram')
        hist=None
        if headers:
            rows=[]
            for line in body[headers[0].end():].splitlines():
                if not line.strip() and not rows: continue
                if not re.fullmatch(r'[ \t]*\d+ms=\d+(?:[ \t]+\d+ms=\d+)*[ \t]*',line): break
                rows.append(line)
            if rows: hist=' '.join(rows)
        if not total or not fps or not hist: continue
        bins={}
        for ms,n in re.findall(r'(\d+)ms=(\d+)',hist):
            ms,n=int(ms),int(n)
            if ms in bins: raise ValueError('Duplicate histogram bucket')
            bins[ms]=n
        n=sum(bins.values()); frames=int(total[1]); average=float(fps[1])
        if n<1 or frames<1 or not math.isfinite(average) or average<=0: continue
        def quantile(q):
            target=math.ceil(q*n); acc=0
            for ms,count in sorted(bins.items()):
                acc+=count
                if acc>=target: return ms
        timeline=re.search(r'^\s*totalTimelineFrames\s*=\s*(\d+)\s*$',body,re.M)
        jank=re.search(r'^\s*jankyFrames\s*=\s*(\d+)\s*$',body,re.M)
        tn=int(timeline[1]) if timeline else 0
        jn=int(jank[1]) if jank else None
        timeline_rate=jn/tn if tn>0 and jn is not None and 0<=jn<=tn else None
        layers.append(dict(layer=name,frames=frames,intervals=n,averageFps=average,
            timelineFrames=tn,timelineJankyFrames=jn,timelineJankFraction=timeline_rate,
            p50Ms=quantile(.50),p90Ms=quantile(.90),p95Ms=quantile(.95),p99Ms=quantile(.99),
            intervalsOver34ms=sum(n for ms,n in bins.items() if ms>34)/n,
            intervalsOver50ms=sum(n for ms,n in bins.items() if ms>50)/n,
            histogram=bins))
    return layers

def select_layer(text,mode):
    layers=parse_layers(text)
    if mode in ('dedicated','reference95'):
        candidates=[x for x in layers if 'SurfaceView[' in x['layer'] and PACKAGE in x['layer'] and 'MainActivity' in x['layer']]
    elif mode=='reference942':
        candidates=[x for x in layers if 'SurfaceView' not in x['layer'] and 'MainActivity' in x['layer']]
    else: raise ValueError('Unknown mode')
    # Never select the fastest layer or combine unrelated surfaces. Ambiguity is evidence, not success.
    if len(candidates)!=1: raise ValueError(f'Expected one game layer for {mode}; found {len(candidates)}')
    layer=candidates[0]
    if layer['frames']<300 or layer['intervals']<250 or abs(layer['frames']-layer['intervals'])>max(10,layer['frames']*.05):
        raise ValueError('Insufficient or inconsistent compositor samples')
    if layer['p95Ms']<=0: raise ValueError('Invalid interval quantile')
    return layer

def compare(a,b):
    if a.get('mode') not in ('reference942','reference95') or b.get('mode')!='dedicated': raise ValueError('Wrong comparison modes')
    if not a.get('valid') or not b.get('valid'): return {'status':'INCONCLUSIVE','reason':'At least one session invalid'}
    if a['config']!=b['config'] or a['apkSha256']!=b['apkSha256'] or abs(a['seconds']-b['seconds'])>3:
        return {'status':'INCONCLUSIVE','reason':'Configuration, APK, or duration differs'}
    x,y=a['layer'],b['layer']
    return {'status':'EXPLORATORY_MANUAL_COMPARISON',
            'fpsChangePercent':100*(y['averageFps']/x['averageFps']-1),
            'p95ReductionPercent':100*(1-y['p95Ms']/x['p95Ms']),
            'slowIntervalsOver50msReductionPoints':100*(x['intervalsOver50ms']-y['intervalsOver50ms']),
            'note':'Same APK and display; human workloads can differ. Not Android Vitals jank or production approval.'}


def stable_engine(before,after,mode):
    # No comparison of a warm-up surface with a different measured surface. The
    # parser rejects transitions during measurement, rather than selecting the fastest layer.
    pattern=r'SURFACE token=(\d+) width=(\d+) height=(\d+) pixels=(\d+) profile=(\w+)'
    a=re.findall(pattern,before); b=re.findall(pattern,after)
    if not a or not b or a!=b: raise ValueError('Surface missing or recreated during measurement')
    token,w,h,pixels,profile=b[-1]
    if int(w)*int(h)!=int(pixels): raise ValueError('Surface geometry mismatch')
    limits={'LEGACY':320000,'LEGACY_LOW':180000,'HARDWARE':240000,'SOFTWARE':240000,'ECONOMY':144000,'MINIMUM':90000}
    if profile not in limits or not 0<int(pixels)<=limits[profile]: raise ValueError('Invalid profile/pixel budget')
    if (mode=='reference95') != profile.startswith('LEGACY'): raise ValueError('Incorrect renderer profile')
    if 'FALLBACK Compose' in after: raise ValueError('Compose fallback occurred')
    if before.count('HYBRID_SWITCH')!=after.count('HYBRID_SWITCH') or before.count('FAIL token=')!=after.count('FAIL token='): raise ValueError('Backend changed or failed during measurement')
    submits=lambda s:len(re.findall(r'SUBMIT token='+re.escape(token)+r' frames=[1-9]\d* ',s))
    if submits(after)-submits(before)<2: raise ValueError('Insufficient active submission evidence')
    return {'token':int(token),'profile':profile,'width':int(w),'height':int(h),'pixels':int(pixels)}
