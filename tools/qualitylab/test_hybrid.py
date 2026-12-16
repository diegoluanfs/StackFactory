import unittest,tempfile,zipfile
from pathlib import Path
import presentation as p
from consolidar import validate_bundle
class EngineEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.start='I/SF_ENGINE: SURFACE token=1 width=300 height=300 pixels=90000 profile=MINIMUM\nI/SF_ENGINE: SUBMIT token=1 frames=20 rejected=0\n'
        self.end=self.start+'I/SF_ENGINE: SUBMIT token=1 frames=30 rejected=0\nI/SF_ENGINE: SUBMIT token=1 frames=32 rejected=0\n'
    def test_stable(self): self.assertEqual(p.stable_engine(self.start,self.end,'dedicated')['pixels'],90000)
    def test_legacy_not_hybrid(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.end,'reference95')
    def test_recreated(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.end+'SURFACE token=2 width=300 height=300 pixels=90000 profile=MINIMUM','dedicated')
    def test_switch(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.end+'HYBRID_SWITCH from=SOFTWARE to=ECONOMY','dedicated')
    def test_fallback(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.end+'FALLBACK Compose','dedicated')
    def test_no_samples(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.start,'dedicated')
    def test_failure_during_capture(self): self.assertRaises(ValueError,p.stable_engine,self.start,self.end+'FAIL token=1','dedicated')
    def test_budget(self): self.assertRaises(ValueError,p.stable_engine,self.start.replace('300 height=300 pixels=90000','400 height=300 pixels=120000'),self.end.replace('300 height=300 pixels=90000','400 height=300 pixels=120000'),'dedicated')
    def test_warmup_switch_allowed(self):
        prefix='SURFACE token=0 width=400 height=600 pixels=240000 profile=HARDWARE\nFAIL token=0\nHYBRID_SWITCH from=HARDWARE to=SOFTWARE\n'
        self.assertEqual(p.stable_engine(prefix+self.start,prefix+self.end,'dedicated')['token'],1)
    def test_bundle_structure(self):
        with tempfile.TemporaryDirectory() as t:
            f=Path(t)/'a.aab'
            with zipfile.ZipFile(f,'w') as z: z.writestr('base/manifest/AndroidManifest.xml',b'a');z.writestr('BundleConfig.pb',b'b')
            self.assertEqual(validate_bundle(f)['signingStatus'],'UNVERIFIED')
    def test_missing_manifest(self):
        with tempfile.TemporaryDirectory() as t:
            f=Path(t)/'a.aab'
            with zipfile.ZipFile(f,'w') as z: z.writestr('BundleConfig.pb',b'b')
            self.assertRaises(RuntimeError,validate_bundle,f)

class ReleaseIdentityTests(unittest.TestCase):
    def test_release_identity(self):
        from release_measure import release_identity
        self.assertFalse(release_identity('versionCode=10 minSdk=24\n versionName=1.9.0\n pkgFlags=[ HAS_CODE ]')['debuggable'])
    def test_debug_blocked(self):
        from release_measure import release_identity
        self.assertRaises(RuntimeError, release_identity,'versionCode=10\n versionName=1.9.0\n pkgFlags=[ HAS_CODE DEBUGGABLE ]')
    def test_app_layer_only(self):
        from release_measure import app_layers
        raw='layerName = secret.other\nprivate=1\nlayerName = SurfaceView[com.diegoluan.stackfactory/.MainActivity]\nframes=1\nlayerName = other.private\nsecret=1'
        filtered=app_layers(raw); self.assertIn('frames=1',filtered); self.assertNotIn('secret',filtered); self.assertNotIn('private',filtered)

if __name__=='__main__': unittest.main()
