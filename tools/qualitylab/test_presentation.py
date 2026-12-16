import unittest
import presentation as p

PKG=p.PACKAGE

def fixture(name, fps=30.0, hist='0ms=0 16ms=600 33ms=300\n 50ms=90 100ms=10',frames=1000):
    return f'layerName = {name}\npackageName = {PKG}\ntotalFrames = {frames}\naverageFPS = {fps}\npresentToPresent histogram is as below:\n{hist}\nframeDuration histogram is as below:\n16ms=999999\n'

class PresentationTests(unittest.TestCase):
    def setUp(self):
        self.ref=PKG+'/.MainActivity#1'; self.ded=f'SurfaceView[{PKG}/{PKG}.MainActivity](BLAST)#2'
    def test_select_surface_not_window(self):
        raw=fixture(self.ref,1)+fixture(self.ded,30)
        self.assertEqual(p.select_layer(raw,'dedicated')['averageFps'],30)
        self.assertEqual(p.select_layer(raw,'reference942')['averageFps'],1)
    def test_quantile(self):
        a=p.select_layer(fixture(self.ded),'dedicated'); self.assertEqual(a['p50Ms'],16);self.assertEqual(a['p95Ms'],50);self.assertEqual(a['p99Ms'],50);self.assertAlmostEqual(a['intervalsOver50ms'],.01)
    def test_wrong_layer(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ref),'dedicated')
    def test_ambiguous(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded)+fixture(self.ded+'B'),'dedicated')
    def test_insufficient(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded,hist='16ms=15',frames=15),'dedicated')
    def test_missing_hist(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded).replace('presentToPresent','frameDuration'),'dedicated')
    def test_duplicate_bucket(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded,hist='16ms=500 16ms=500'),'dedicated')
    def test_mismatch(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded,frames=2000),'dedicated')
    def test_compare(self):
        a={'mode':'reference942','valid':True,'config':{'renderer':'software'},'apkSha256':'x','seconds':90,'layer':p.select_layer(fixture(self.ref,15),'reference942')}
        b={**a,'mode':'dedicated','layer':p.select_layer(fixture(self.ded,30),'dedicated')}
        self.assertEqual(p.compare(a,b)['fpsChangePercent'],100)
        self.assertEqual(p.compare(a,{**b,'valid':False})['status'],'INCONCLUSIVE')
        self.assertEqual(p.compare(a,{**b,'config':{'renderer':'other'}})['status'],'INCONCLUSIVE')
        self.assertEqual(p.compare(a,{**b,'seconds':99})['status'],'INCONCLUSIVE')
    def test_other_app(self):
        self.assertRaises(ValueError,p.select_layer,fixture('SurfaceView[com.other/.MainActivity]'),'dedicated')

    def test_android37_alias(self):
        raw=fixture(self.ded).replace('presentToPresent','present2present').replace('frameDuration','present2presentDelta')
        self.assertEqual(p.select_layer(raw,'dedicated')['p95Ms'],50)
    def test_delta_is_not_presentation(self):
        self.assertRaises(ValueError,p.select_layer,fixture(self.ded).replace('presentToPresent','present2presentDelta'),'dedicated')
    def test_ambiguous_aliases(self):
        raw=fixture(self.ded).replace('frameDuration','present2present')
        self.assertRaises(ValueError,p.select_layer,raw,'dedicated')
    def test_global_is_not_layer(self):
        raw='presentToPresent histogram is as below:\n16ms=1000\n'+fixture(self.ded).replace('presentToPresent','frameDuration')
        self.assertRaises(ValueError,p.select_layer,raw,'dedicated')
    def test_zero_timeline_is_unavailable(self):
        raw=fixture(self.ded).replace('averageFPS','totalTimelineFrames = 0\njankyFrames = 0\naverageFPS')
        self.assertIsNone(p.select_layer(raw,'dedicated')['timelineJankFraction'])
    def test_valid_timeline(self):
        raw=fixture(self.ded).replace('averageFPS','totalTimelineFrames = 100\njankyFrames = 20\naverageFPS')
        self.assertAlmostEqual(p.select_layer(raw,'dedicated')['timelineJankFraction'],.2)

if __name__=='__main__': unittest.main()
