import unittest,json
from pathlib import Path
import validate as v
ROOT=Path(__file__).resolve().parent
class DeliveryTests(unittest.TestCase):
    def test_manifest(self):
        m=json.loads((ROOT/'manifest.json').read_text());self.assertEqual(len(m['expected']),361); self.assertEqual(len(m['changes']),8)
        self.assertEqual(len(set(m['expected'])|set(m['changes'])),363)
        for n,c in m['changes'].items(): self.assertEqual(c['before'],m['expected'].get(n,[])); self.assertEqual(c['after'],v.digest((ROOT/'payload'/n).read_bytes()))
    def test_dedicated_loop_bypasses_compose_motion(self):
        s=next((ROOT/'payload').rglob('GameScreen.kt')).read_text()
        self.assertIn('if (dedicated) return@LaunchedEffect',s);self.assertIn('boardExchange.consume(movementEpoch, movingBlockWidth, gameWidthPx)',s)
        self.assertIn('if (dedicated) DedicatedBoard(',s);self.assertIn('else StackBlockLayers(',s)
        self.assertIn('if (!dedicated) SapeMonitor',s)
    def test_renderer_cache_and_surface(self):
        s=next((ROOT/'payload').rglob('DedicatedBoard.kt')).read_text()
        for marker in ('holder.setFixedSize','holder.lockCanvas()','holder.lockHardwareCanvas()','holder.unlockCanvasAndPost(canvas)','exchange.next','old === scene','Snapshot.withoutReadObservation','key(selected)','profile.hardware && Build.VERSION.SDK_INT >= 26','if (!hardware)'):
            self.assertIn(marker,s)
        self.assertEqual(s.count('canvas.drawBitmap('),2)
        self.assertNotIn('setZOrderOnTop(true)',s)
    def test_release_uses_cpu_board_policy(self):
        board=next((ROOT/'payload').rglob('DedicatedBoard.kt')).read_text(encoding='utf-8')
        policy=next((ROOT/'payload').rglob('HybridPolicy.kt')).read_text(encoding='utf-8')
        self.assertIn('HybridProfile.releaseInitial(lowRam, reference95)',board)
        self.assertNotIn('HybridProfile.initial(Build.VERSION.SDK_INT',board)
        self.assertIn('else if (lowRam) MINIMUM else ECONOMY',policy)
        self.assertNotIn('pressure.observe(',board)
        self.assertNotIn('HYBRID_SWITCH',board)
        self.assertNotIn('profile = lower',board)
        self.assertIn('mainHandler.post { if(!closed && session===s) failure() }',board)
    def test_pause_requires_current_submitted_frame(self):
        core=next((ROOT/'payload').rglob('DedicatedCore.kt')).read_text(encoding='utf-8')
        test=next((ROOT/'payload').rglob('DedicatedSurfaceTest.kt')).read_text(encoding='utf-8')
        for marker in ('active != playing','p.active != playing','p.surface != surface','p.sceneVersion != sceneVersion','p.scene.epoch != epoch'):
            self.assertIn(marker,core)
        self.assertIn('ex.confirmedPosition(1, false)!=null',test)
        self.assertIn('assertEquals("Position changed after pause acknowledgement",paused,ex.confirmedPosition(1, false))',test)
        self.assertIn('ex.confirmedPosition(1, true)',test)
        self.assertNotIn('rule.waitUntil(timeoutMillis=5000) { ex.lastPosition(1)!=null }',test)
    def test_benchmark_uses_compositor(self):
        s=(ROOT/'play.py').read_text()
        for token in ('--timestats -clear -enable','--timestats -dump','--timestats -disable','p.select_layer','reference_value','sha256sum','stable_engine'):
            self.assertIn(token,s)
        self.assertIn('if not a.regression_only:',(ROOT/'benchmark.py').read_text())
    def test_debug_reference_only(self):
        s=next((ROOT/'payload').rglob('SapeRuntime.kt')).read_text()
        self.assertLess(s.index('== 0) return PRODUCTION'),s.index('reference95:'))
    def test_release_candidate_not_published(self):
        s=(ROOT/'consolidar.py').read_text();self.assertIn("'production':'BLOCKED'",s)
        self.assertLess(s.index("reg.get('cleanup')!='CLEAN'"),s.index("':app:bundleRelease'"))
        self.assertIn("'signingStatus':'UNVERIFIED'",s)
        self.assertNotIn('publishRelease',s)
if __name__=='__main__':unittest.main()
