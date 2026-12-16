import json, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
import organizar as o
import validate as v
from workspace import location

class OrganizationTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.base=Path(self.temp.name);self.root=self.base/'Desktop/projetos/StackFactory';self.root.mkdir(parents=True)
        (self.root/'gradlew.bat').touch();(self.root/'app').mkdir();(self.root/'app/build.gradle.kts').write_text('build')
        self.downloads=self.base/'Downloads';self.downloads.mkdir();self.appdata=self.base/'AppData';self.appdata.mkdir()
        self.env={'USERPROFILE':str(self.base),'LOCALAPPDATA':str(self.appdata)}
        self.known={'stackfactory-final97.zip'}
    def tearDown(self): self.temp.cleanup()
    def test_manifest_matches(self):
        data=b'build';m={'expected':{'app/build.gradle.kts':[v.digest(data)]},'changes':{}}
        self.assertEqual(o.verify_source(self.root,m)['verified'],1)
    def test_manifest_mismatch_and_missing(self):
        m={'expected':{'app/build.gradle.kts':['bad'],'app/lost.kt':['bad']},'changes':{}}
        r=o.verify_source(self.root,m);self.assertEqual(r['verified'],0);self.assertEqual(len(r['missing']),1);self.assertEqual(len(r['mismatch']),1)
    def test_final_hash_only(self):
        m={'expected':{'app/build.gradle.kts':[v.digest(b'build')]},'changes':{'app/build.gradle.kts':{'after':v.digest(b'new')}}}
        self.assertEqual(o.verify_source(self.root,m)['verified'],0)
    def test_move_bytes(self):
        p=self.downloads/'StackFactory-Final97.zip';p.write_bytes(b'ZIP');r=o.archive_one(self.root,'downloads',p)
        self.assertFalse(p.exists());self.assertEqual(Path(r['to']).read_bytes(),b'ZIP')
    def test_collision_preserves_both(self):
        p=self.downloads/'StackFactory-Final97.zip';p.write_bytes(b'a');a=o.archive_one(self.root,'downloads',p);p.write_bytes(b'b');b=o.archive_one(self.root,'downloads',p)
        self.assertNotEqual(a['to'],b['to']);self.assertEqual(Path(a['to']).read_bytes(),b'a');self.assertEqual(Path(b['to']).read_bytes(),b'b')
    def test_checkout_not_moved(self):
        p=self.downloads/'StackFactory-Final97';p.mkdir();(p/'.git').mkdir()
        with self.assertRaisesRegex(RuntimeError,'checkout'):o.archive_one(self.root,'downloads',p)
        self.assertTrue(p.exists())
    def test_link_not_moved(self):
        p=self.downloads/'StackFactory-Final97'
        try: p.symlink_to(self.root,target_is_directory=True)
        except OSError as e: self.skipTest('Symlink creation not permitted: '+str(e))
        with self.assertRaises(RuntimeError):o.archive_one(self.root,'downloads',p)
        self.assertTrue(p.is_symlink())
    def test_scan_only_related(self):
        for n in ('StackFactory-Final97.zip','CozyPaws.zip','StackFactory-unknown.zip','StackFactory-Final97-20261212-190219-244ae10a.zip'):(self.downloads/n).touch()
        c,u,s=o.scan(self.root,self.env,self.known);self.assertEqual(len(c),2);self.assertEqual(len(u),1);self.assertNotIn('CozyPaws',str(c)+str(u))
    def test_move_blocked_without_manifest_match(self):
        p=self.downloads/'StackFactory-Final97.zip';p.touch()
        with patch('organizar.verify_source',return_value={'expected':364,'verified':363}):r=o.organize(self.root,True,self.env)
        self.assertEqual(r['status'],'SOURCE_REVIEW_REQUIRED');self.assertTrue(p.exists())
    def test_move_idempotent(self):
        p=self.downloads/'StackFactory-Final97.zip';p.touch()
        with patch('organizar.verify_source',return_value={'expected':364,'verified':364}):
            a=o.organize(self.root,True,self.env);b=o.organize(self.root,True,self.env)
        self.assertEqual(a['status'],'CONSOLIDATED');self.assertEqual(len(a['moved']),1);self.assertEqual(len(b['moved']),0);self.assertEqual(b['status'],'CONSOLIDATED')
    def test_gitignore_preserves(self):
        p=self.root/'.gitignore';p.write_bytes(b'build/\r\nsecret');self.assertTrue(o.ensure_ignore(self.root));self.assertFalse(o.ensure_ignore(self.root));self.assertEqual(p.read_bytes(),b'build/\r\nsecret\r\n/.qualitylab/\r\n')
    def test_output_paths(self):
        for kind in ('reports','backups','archive','tmp'):self.assertTrue(location(self.root,kind).is_relative_to(self.root))
    def test_appdata_qualitylab(self):
        p=self.appdata/'StackFactory/QualityLab';p.mkdir(parents=True);(p/'backup.txt').write_bytes(b'backup')
        c,u,_=o.scan(self.root,self.env,self.known);self.assertEqual(c,[('localappdata',p)]);self.assertFalse(u)
        r=o.archive_one(self.root,'localappdata',p);self.assertEqual((Path(r['to'])/'backup.txt').read_bytes(),b'backup');self.assertFalse(p.exists())
