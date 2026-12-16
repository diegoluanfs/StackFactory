import contextlib, io, json, os, sys, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
import finalizar as f
import validate as v

class FinalTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.root=Path(self.temp.name)
    def tearDown(self): self.temp.cleanup()
    def jdk(self,name,major):
        p=self.root/name;(p/'bin').mkdir(parents=True)
        for n in ('java.exe','javac.exe'): (p/'bin'/n).touch()
        (p/'release').write_text(f'JAVA_VERSION="{major}.0.1"\n');return p
    def test_jdk_invalid(self): self.assertIsNone(f.jdk_version(self.root/'missing'))
    def test_jdk_version_range(self): self.assertIsNone(f.jdk_version(self.jdk('new',26)))
    def test_discover(self):
        a=self.jdk('Eclipse Adoptium/jdk-21',21);b=self.jdk('Eclipse Adoptium/jdk-25',25)
        self.assertEqual(f.discover_jdk({'JAVA_HOME':str(a),'ProgramFiles':str(self.root),'PATH':''}),b.resolve())
    def test_no_jdk(self):
        with self.assertRaises(RuntimeError):f.discover_jdk({'PATH':''})
    def test_override(self):
        p=self.jdk('JDK with space',25);env={'PATH':'','GRADLE_OPTS':'-Xmx512m "-Dorg.gradle.java.home=C:/bad path"'}
        f.configure_java(env,p);self.assertEqual(env['JAVA_HOME'],str(p));self.assertEqual(env['GRADLE_OPTS'].count('org.gradle.java.home'),1);self.assertIn('-Xmx512m',env['GRADLE_OPTS']);self.assertNotIn('bad path',env['GRADLE_OPTS'])
    def test_log_exact(self):
        path=self.root/'log.txt';stdout=io.StringIO()
        with contextlib.redirect_stdout(stdout): out=v.run_logged([sys.executable,'-c','print("first");print("second")','gradlew.bat'],path,timeout=5)
        self.assertEqual(out,'first\nsecond\n');self.assertIn('second',stdout.getvalue());self.assertEqual(path.read_bytes(),('first'+os.linesep+'second'+os.linesep).encode())
    def test_log_failure(self):
        path=self.root/'log.txt'
        with contextlib.redirect_stdout(io.StringIO()),self.assertRaises(RuntimeError):v.run_logged([sys.executable,'-c','print("error details");raise SystemExit(9)'],path,timeout=5)
        self.assertIn('error details',path.read_text())
    def test_log_timeout(self):
        path=self.root/'log.txt'
        with contextlib.redirect_stdout(io.StringIO()),self.assertRaises(__import__('subprocess').TimeoutExpired):v.run_logged([sys.executable,'-u','-c','import time;print("before");time.sleep(10)'],path,timeout=2)
        self.assertIn('before',path.read_text())
    def fixture_reports(self):
        for variant in ('Debug','Release'):
            p=self.root/f'app/build/test-results/test{variant}UnitTest';p.mkdir(parents=True);(p/'TEST-one.xml').write_text('<testsuite tests="4" errors="0" failures="0" skipped="1"/>')
        p=self.root/'app/build/outputs/mapping/release';p.mkdir(parents=True);(p/'mapping.txt').write_text('mapping')
        p=self.root/'app/build/reports';p.mkdir(parents=True);(p/'lint-results-release.xml').write_text('<issues><issue id="Unused" severity="Warning"/></issues>')
    def test_build_evidence(self):
        self.fixture_reports();r=f.build_evidence(self.root);self.assertEqual(r['Debug']['tests'],4);self.assertEqual(r['lint']['issuesByRule'],{'Unused / Warning':1})
    def test_missing_tests(self):
        with self.assertRaises(RuntimeError):f.build_evidence(self.root)
    def test_lint_error(self):
        self.fixture_reports();(self.root/'app/build/reports/lint-results-release.xml').write_text('<issues><issue severity="Error"/></issues>')
        with self.assertRaises(RuntimeError):f.build_evidence(self.root)
    def test_child_partial(self):
        with patch('finalizar.report_parent',return_value=self.root/'reports'):
            child=self.root/'child.py';folder=self.root/'outer';folder.mkdir();d=f.report_parent('regression')/'Hybrid97-Regression-20261212-123456-aabbccdd'
            child.write_text(f'from pathlib import Path\np=Path({str(d)!r});p.mkdir(parents=True);(p/"gradle.txt").write_text("partial")\nprint("REPORT_DIR:",p,flush=True)\nraise SystemExit(1)')
            with contextlib.redirect_stdout(io.StringIO()),self.assertRaises(RuntimeError):f.run_child(str(child),[],folder,'regression')
            self.assertEqual((folder/'regression-partial/gradle.txt').read_text(),'partial')
    def test_wrong_report(self):
        with self.assertRaises(RuntimeError):f.checked_report(str(self.root/'wrong.zip'),'regression',True)
    def test_no_bundle_task(self):
        self.assertNotIn(':app:bundleRelease',Path(f.__file__).read_text())

class GateTests(unittest.TestCase):
    def setUp(self):
        self.reg={'status':'ANDROID_REGRESSION_PASSED','cleanup':'CLEAN','passedDurations':[120,600,1800]};self.measure={'status':'COMPARABLE_AUTOMATED_ABBA','cleanup':'CLEAN','sessions':[1,2,3,4],'comparison':{'targetObserved':True,'hybridTimelineJankFractions':[.02,.10]}}
    def test_pass(self): self.assertEqual(f.gate(self.reg,self.measure,True),'EMULATOR_GATES_PASSED')
    def test_short(self): self.assertEqual(f.gate(self.reg,self.measure,False),'EMULATOR_SHORT_GATES_PASSED')
    def test_unknown(self):self.measure['comparison']['hybridTimelineJankFractions']=[None,.01];self.assertEqual(f.gate(self.reg,self.measure,True),'FPS_TARGET_OBSERVED_JANK_UNKNOWN')
    def test_jank(self):self.measure['comparison']['hybridTimelineJankFractions']=[.11,.01];self.assertEqual(f.gate(self.reg,self.measure,True),'JANK_TARGET_NOT_MET')
    def test_slow(self):self.measure['comparison']['targetObserved']=False;self.assertEqual(f.gate(self.reg,self.measure,True),'PERFORMANCE_TARGET_NOT_MET')
    def test_incomplete(self):self.measure['sessions'].pop();self.assertEqual(f.gate(self.reg,self.measure,True),'PERFORMANCE_INCONCLUSIVE')
    def test_endurance(self):self.reg['passedDurations']=[120];self.assertEqual(f.gate(self.reg,self.measure,True),'ENDURANCE_INCOMPLETE')
    def test_dirty(self):self.reg['cleanup']='MANUAL_REQUIRED';self.assertEqual(f.gate(self.reg,self.measure,True),'REGRESSION_BLOCKED')
if __name__=='__main__':unittest.main()
