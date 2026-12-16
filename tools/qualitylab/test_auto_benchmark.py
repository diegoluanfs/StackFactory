import base64, json, unittest, tempfile, copy, zipfile, shutil
from pathlib import Path
from unittest.mock import patch
import auto_benchmark as a
import validate as v
import presentation as p
from test_presentation import fixture

ROOT=Path(__file__).resolve().parent
RID='123456abcdef'
PKG=p.PACKAGE
LAYER=f'SurfaceView[{PKG}/{PKG}.MainActivity](BLAST)#2'

def log(profile='MINIMUM'):
    return f'I/SF_ENGINE: SURFACE token=1 width=300 height=300 pixels=90000 profile={profile}\nI/SF_ENGINE: SUBMIT token=1 frames=30 rejected=0\n'

def encoded(name,data):
    text=base64.b64encode(data.encode()).decode(); chunks=[text[i:i+3000] for i in range(0,len(text),3000)]
    return ''.join(f'SF_HYBRID_AUTO EVIDENCE {name} {i+1}/{len(chunks)} {chunk}\n' for i,chunk in enumerate(chunks))

def output(mode='dedicated',before=None,after=None,surface=None,counts='elapsedMs=90000 taps=70 restarts=10 skills=2 slots=90 missed=0'):
    before=before if before is not None else log('LEGACY' if mode=='reference95' else 'MINIMUM')
    after=after if after is not None else before+'SUBMIT token=1 frames=30 rejected=0\nSUBMIT token=1 frames=30 rejected=0\n'
    if surface is None: surface=fixture(LAYER,30,'16ms=1000 33ms=1700',2700)
    return ('INSTRUMENTATION_STATUS_CODE: 1\nSF_HYBRID_AUTO IDENTITY pid=10 mode='+mode+' seed=42 seconds=90 session='+RID+'\nSF_HYBRID_AUTO WARMUP\nSF_HYBRID_AUTO MEASURE_START\nSF_HYBRID_AUTO COUNTS '+counts+'\n'+encoded('before',before)+encoded('after',after)+encoded('surface',surface)+encoded('memory','TOTAL PSS: 140000')+'SF_HYBRID_AUTO DONE\nINSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n')

class EvidenceTests(unittest.TestCase):
    def parse(self,txt=None,mode='dedicated'):return a.summarize(txt or output(mode),mode,42,90,RID)
    def test_complete(self):
        s,d=self.parse();self.assertEqual(s['effectiveFps'],30);self.assertEqual(s['reviewReasons'],[]);self.assertEqual(s['layer']['p95Ms'],33);self.assertIsNone(s['layer']['timelineJankFraction']);self.assertIn('TOTAL PSS',d['memory'])
    def test_reference(self):self.assertEqual(self.parse(mode='reference95')[0]['engine']['profile'],'LEGACY')
    def test_wrong_mode(self):self.assertRaises(ValueError,self.parse,output('reference95'))
    def test_duplicate(self):self.assertRaises(ValueError,self.parse,output().replace('SF_HYBRID_AUTO DONE','SF_HYBRID_AUTO DONE\nSF_HYBRID_AUTO DONE'))
    def test_incomplete(self):self.assertRaises(RuntimeError,self.parse,output().replace('OK (1 test)','OK (0 tests)'))
    def test_short(self):self.assertRaises(ValueError,self.parse,output(counts='elapsedMs=80000 taps=70 restarts=10 skills=2 slots=90 missed=0'))
    def test_no_touches(self):self.assertRaises(ValueError,self.parse,output(counts='elapsedMs=90000 taps=0 restarts=10 skills=2 slots=90 missed=0'))
    def test_missed_slots(self):self.assertIn('Missed >10% scheduled UI actions',self.parse(output(counts='elapsedMs=90000 taps=60 restarts=10 skills=2 slots=75 missed=15'))[0]['reviewReasons'])
    def test_low_coverage(self):self.assertTrue(self.parse(output(surface=fixture(LAYER,40,'16ms=1000 33ms=1700',2700).replace('averageFPS = 40','averageFPS = 45')))[0]['reviewReasons'])
    def test_duplicate_chunk(self):
        txt=output();line=next(x for x in txt.splitlines() if x.startswith('SF_HYBRID_AUTO EVIDENCE before'));self.assertRaises(ValueError,self.parse,txt+'\n'+line+'\n')
    def test_missing_chunk(self):self.assertRaises(ValueError,self.parse,'\n'.join(x for x in output().splitlines() if not x.startswith('SF_HYBRID_AUTO EVIDENCE surface')))
    def test_multi_chunk(self):
        txt=output();raw='memory'*2000;txt='\n'.join(x for x in txt.splitlines() if not x.startswith('SF_HYBRID_AUTO EVIDENCE memory'))+'\n'+encoded('memory',raw);self.assertEqual(a.evidence(txt)['memory'],raw)
    def test_recreated(self):self.assertRaises(ValueError,self.parse,output(after=log()+'SURFACE token=2 width=300 height=300 pixels=90000 profile=MINIMUM\n'))
    def test_android37(self):self.assertEqual(self.parse(output(surface=fixture(LAYER,30,'16ms=1000 33ms=1700',2700).replace('presentToPresent','present2present')))[0]['layer']['p95Ms'],33)
    def test_no_surface(self):self.assertRaises(ValueError,self.parse,output(surface=fixture(PKG+'/.MainActivity',30,'16ms=1000 33ms=1700',2700)))
    def test_fallback(self):self.assertRaises(ValueError,self.parse,output(after=log()+'FALLBACK Compose renderer'))
    def test_thermal(self):self.assertEqual(a.thermal('Thermal Status: 0\n'),0);self.assertIsNone(a.thermal('unknown'));self.assertIsNone(a.thermal('Thermal Status: 0\nThermal Status: 2'))

class ComparisonTests(unittest.TestCase):
    def setUp(self):
        self.ss=[]
        for mode in a.ORDER:
            s,_=a.summarize(output(mode),mode,42,90,RID);s.update(config={'renderer':'SwiftShader'},apkSha256='a',testApkSha256='b',thermal=[0,0]);self.ss.append(s)
        for s in (self.ss[0],self.ss[3]):s['effectiveFps']=20;s['layer']['averageFps']=20;s['layer']['p95Ms']=50
    def test_success(self):
        r=a.compare(self.ss);self.assertEqual(r['status'],'COMPARABLE_AUTOMATED_ABBA');self.assertTrue(r['targetObserved']);self.assertEqual(r['fpsChangePercent'],50);self.assertEqual(r['signal'],'PROMISING')
    def test_missing(self):self.assertEqual(a.compare(self.ss[:3])['status'],'INCONCLUSIVE')
    def test_slow(self):
        for s in self.ss[1:3]:s['effectiveFps']=25;s['layer']['averageFps']=25
        self.assertFalse(a.compare(self.ss)['targetObserved'])
    def test_config(self):self.ss[2]['config']={'renderer':'other'};self.assertFalse(a.compare(self.ss)['targetObserved'])
    def test_hash(self):self.ss[1]['testApkSha256']='different';self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_thermal(self):self.ss[1]['thermal']=[None,0];self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_touch(self):self.ss[1]['taps']=20;self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_profile(self):self.ss[1]['engine']['profile']='SOFTWARE';self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_drift(self):self.ss[1]['effectiveFps']=60;self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_session_reason(self):self.ss[1]['reviewReasons']=['missing slots'];self.assertFalse(a.compare(self.ss)['targetObserved'])
    def test_wrong_order(self):self.ss.reverse();self.ss[0]['mode']='dedicated';self.assertEqual(a.compare(self.ss)['status'],'INCONCLUSIVE')
    def test_jank_not_invented(self):self.assertEqual(a.compare(self.ss)['hybridTimelineJankFractions'],[None,None])

class DeliveryTests(unittest.TestCase):
    def test_second_manifest(self):
        old=json.loads((ROOT/'manifest.json').read_text());new=json.loads((ROOT/'auto-manifest.json').read_text());self.assertEqual(len(new['expected']),363);self.assertEqual(len(new['changes']),1);self.assertEqual(len(set(new['expected'])|set(new['changes'])),364)
        for name,c in old['changes'].items():self.assertEqual(new['expected'][name],[c['after']])
        for name,c in new['changes'].items():self.assertEqual(c['after'],v.digest((ROOT/'payload'/name).read_bytes()));self.assertTrue(name.startswith('app/src/androidTest/'))
    def test_noninteractive(self):
        s=(ROOT/'consolidar.py').read_text();self.assertIn('stdin=subprocess.DEVNULL',s);self.assertIn("run_child('auto_benchmark.py'",s);self.assertNotIn("run_child('play.py'",s);self.assertIn("'production':'BLOCKED'",s);self.assertNotIn('input(', (ROOT/'auto_benchmark.py').read_text().replace('No input()',''))
    def test_workload_safety(self):
        s=next((ROOT/'payload').rglob('HybridAutoBenchmarkTest.kt')).read_text();self.assertIn('requireOffline()',s);self.assertIn('GameUiTags.BOARD',s);self.assertIn('captureCommand("dumpsys SurfaceFlinger --timestats -disable")',s);self.assertIn('automation.injectInputEvent',s);self.assertNotIn('pm clear',s)
    def test_restore_new_only(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)/'project';root.mkdir();backup=Path(d)/'backup';m=json.loads((ROOT/'auto-manifest.json').read_text());small={'expected':{},'changes':m['changes']};v.apply(root,small,backup,ROOT/'payload');v.preflight(root,small,True);v.restore(root,small,backup);self.assertFalse((root/next(iter(m['changes']))).exists())

if __name__=='__main__':unittest.main()
