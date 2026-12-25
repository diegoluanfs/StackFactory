import json, tempfile, unittest, zipfile
from pathlib import Path
import validate as v

class IntegrityTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); self.base=Path(self.tmp.name); self.root=self.base/'root'; self.payload=self.base/'payload'; self.root.mkdir(); self.payload.mkdir(); self.backup=self.base/'backup'
        (self.root/'a.kt').write_bytes(b'old\r\n'); (self.root/'asset.bin').write_bytes(b'\x00\r\n')
        (self.payload/'a.kt').write_bytes(b'new\n'); (self.payload/'b.kt').write_bytes(b'added\n')
        self.manifest={'expected':{'a.kt':[v.digest(b'old\n')],'asset.bin':[v.digest(b'\x00\r\n')]},'changes':{'a.kt':{'before':[v.digest(b'old\n')],'after':v.digest(b'new\n')},'b.kt':{'before':[],'after':v.digest(b'added\n')}}}
    def tearDown(self): self.tmp.cleanup()
    def test_preview(self): self.assertEqual(v.preflight(self.root,self.manifest),{'a.kt':'BASELINE','asset.bin':'UNCHANGED','b.kt':'BASELINE'}); self.assertFalse(self.backup.exists())
    def test_apply_reapply_restore(self):
        self.assertEqual(v.apply(self.root,self.manifest,self.backup,self.payload),'APPLIED'); self.assertEqual((self.root/'a.kt').read_bytes(),b'new\n'); self.assertEqual(v.apply(self.root,self.manifest,self.base/'backup2',self.payload),'ALREADY_APPLIED'); self.assertFalse((self.base/'backup2').exists()); v.restore(self.root,self.manifest,self.backup); self.assertEqual((self.root/'a.kt').read_bytes(),b'old\r\n'); self.assertFalse((self.root/'b.kt').exists())
    def test_changed_unrelated_blocks(self):
        (self.root/'asset.bin').write_bytes(b'changed'); self.assertRaises(RuntimeError,v.apply,self.root,self.manifest,self.backup,self.payload); self.assertEqual((self.root/'a.kt').read_bytes(),b'old\r\n'); self.assertFalse(self.backup.exists())
    def test_mixed_state_blocks(self):
        (self.root/'b.kt').write_bytes(b'added\n'); self.assertRaises(RuntimeError,v.preflight,self.root,self.manifest)
    def test_corrupt_payload_blocks(self):
        (self.payload/'b.kt').write_bytes(b'wrong'); self.assertRaises(RuntimeError,v.apply,self.root,self.manifest,self.backup,self.payload); self.assertFalse(self.backup.exists())
    def test_binary_not_normalized(self): self.assertFalse(v.matches(b'\x00\r\n',[v.digest(b'\x00\n')],'asset.bin'))
    def test_restore_refuses_new_edits(self):
        v.apply(self.root,self.manifest,self.backup,self.payload); (self.root/'a.kt').write_bytes(b'user edit'); self.assertRaises(RuntimeError,v.restore,self.root,self.manifest,self.backup); self.assertEqual((self.root/'a.kt').read_bytes(),b'user edit')
    def test_traversal(self): self.assertRaises(ValueError,v.safe_path,self.root,'../outside')
    def test_missing_unchanged_blocks(self): (self.root/'asset.bin').unlink(); self.assertRaises(RuntimeError,v.preflight,self.root,self.manifest)

class ParserTests(unittest.TestCase):
    good='INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS_CODE: 2\nINSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n'
    def test_pass(self): v.verify_instrument(self.good,1)
    def test_zero_tests(self): self.assertRaises(RuntimeError,v.verify_instrument,'OK (0 tests)\nINSTRUMENTATION_CODE: -1',1)
    def test_failure_code(self): self.assertRaises(RuntimeError,v.verify_instrument,self.good.replace('CODE: 0','CODE: -2'),1)
    def test_failure_summary(self): self.assertRaises(RuntimeError,v.verify_instrument,self.good+'FAILURES!!!',1)
    def test_wrong_count(self): self.assertRaises(RuntimeError,v.verify_instrument,self.good,3)
    def test_pause_markers(self):
        good='SF_AUTO ROUND_TRIP_CONFIRMED via=touch cycle=1\nSF_AUTO ROUND_TRIP_CONFIRMED via=touch cycle=2\nSF_AUTO PAUSE_TEST_DONE via=touch\n'; v.verify_round_trip(good,'touch'); self.assertRaises(RuntimeError,v.verify_round_trip,good,'semantic'); self.assertRaises(RuntimeError,v.verify_round_trip,good.replace('cycle=2','cycle=1'),'touch')
    def regression(self, interrupted=0, *, sequence=None, seconds=120):
        outcomes=([False]*interrupted+[True]*2) if sequence is None else sequence
        events='SF_AUTO PAUSE_POLICY_SMOKE_OK\n'
        resumes=cancelled=0
        for i,completed in enumerate(outcomes,1):
            events+=f'SF_AUTO PAUSE_REQUEST count={i} via=visible_control tag=sf_game_pause\n'
            if completed:
                resumes+=1
                events+=f'SF_AUTO PAUSE_VISIBLE count={i}\nSF_AUTO RESUME_CONFIRMED count={resumes}\n'
            else:
                cancelled+=1
                events+=f'SF_AUTO PAUSE_INTERRUPTED reason=FINISHED_BEFORE_ACK count={cancelled} attempt={i}\n'
        return events+f'SF_AUTO COUNTS elapsedMs={seconds*1000+101} taps=80 restarts=3 skills=0 resumes={resumes}\nSF_AUTO COVERAGE pauseRequests={len(outcomes)} resumes={resumes} skills=0 pauseInterrupted={cancelled}\nSF_AUTO DONE\n'

    def test_regression_coverage(self):
        good=self.regression(); v.verify_regression(good,120)
        for bad in (good.replace('pauseRequests=2','pauseRequests=3'),good.replace('SF_AUTO DONE',''),good.replace('RESUME_CONFIRMED count=2','RESUME_CONFIRMED count=1'),good.replace('resumes=2','resumes=1')):
            self.assertRaises(RuntimeError,v.verify_regression,bad,120)
        self.assertRaises(RuntimeError,v.verify_regression,good,300)
    def test_finished_before_ack_requires_retry_and_two_completed(self):
        good=self.regression(1); v.verify_regression(good,120)
        for bad in (good.replace('FINISHED_BEFORE_ACK','SKILL'),good.replace('attempt=1','attempt=9'),good.replace('pauseInterrupted=1','pauseInterrupted=0'),good.replace('resumes=2','resumes=1'),good.replace('SF_AUTO PAUSE_INTERRUPTED reason=FINISHED_BEFORE_ACK count=1 attempt=1','SF_AUTO PAUSE_VISIBLE count=1\nSF_AUTO PAUSE_INTERRUPTED reason=FINISHED_BEFORE_ACK count=1 attempt=1')):
            self.assertRaises(RuntimeError,v.verify_regression,bad,120)
        v.verify_regression(self.regression(3),120)
        self.assertRaises(RuntimeError,v.verify_regression,self.regression(4),120)

    def test_long_regression_accepts_verified_separated_interruptions(self):
        outcomes=[True]*14
        for i in (12,8,4,1): outcomes.insert(i,False)
        good=self.regression(sequence=outcomes,seconds=1800)
        v.verify_regression(good,1800)
        self.assertRaisesRegex(RuntimeError,'Incomplete duration or pause coverage',
                               v.verify_regression,self.regression(sequence=[True]*13,seconds=1800),1800)

    def test_long_regression_rejects_consecutive_interruptions_even_after_recovery(self):
        bad=self.regression(sequence=[True]*4+[False]*4+[True]*10,seconds=1800)
        self.assertRaisesRegex(RuntimeError,'consecutive interrupted',v.verify_regression,bad,1800)

    def test_long_regression_rejects_excess_total_interruption_even_when_separated(self):
        bad=self.regression(sequence=[False,True]*8+[True]*6,seconds=1800)
        self.assertRaisesRegex(RuntimeError,'Incomplete duration or pause coverage',v.verify_regression,bad,1800)

    def test_policy_smoke_evidence_and_duration_scaled_minimum(self):
        for seconds,minimum in ((120,2),(600,4),(1800,14)):
            with self.subTest(seconds=seconds):
                valid=self.regression(sequence=[True]*minimum,seconds=seconds)
                v.verify_regression(valid,seconds)
                self.assertRaises(RuntimeError,v.verify_regression,valid.replace('SF_AUTO PAUSE_POLICY_SMOKE_OK',''),seconds)
                self.assertRaises(RuntimeError,v.verify_regression,self.regression(sequence=[True]*(minimum-1),seconds=seconds),seconds)

    def test_skill_before_ack_requires_real_round_trips(self):
        good=self.regression(1).replace('FINISHED_BEFORE_ACK','SKILL_BEFORE_ACK')
        v.verify_regression(good,120)
        for bad in (good.replace('SKILL_BEFORE_ACK','UNKNOWN_BEFORE_ACK'),
                    good.replace('attempt=1','attempt=2'),
                    good.replace('SF_AUTO PAUSE_INTERRUPTED reason=SKILL_BEFORE_ACK count=1 attempt=1','SF_AUTO PAUSE_VISIBLE count=1\nSF_AUTO PAUSE_INTERRUPTED reason=SKILL_BEFORE_ACK count=1 attempt=1'),
                    good.replace('resumes=2','resumes=1')):
            self.assertRaises(RuntimeError,v.verify_regression,bad,120)
        v.verify_regression(self.regression(3).replace('FINISHED_BEFORE_ACK','SKILL_BEFORE_ACK',1),120)
        self.assertRaises(RuntimeError,v.verify_regression,self.regression(4).replace('FINISHED_BEFORE_ACK','SKILL_BEFORE_ACK'),120)

if __name__=='__main__': unittest.main()
