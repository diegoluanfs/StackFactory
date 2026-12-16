"""Explicit rollback of this account/wallet patch only. Strict full-manifest verification."""
from pathlib import Path
import argparse,json
import validate as v
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--project',required=True,type=Path);parser.add_argument('--backup',required=True,type=Path);args=parser.parse_args()
    m=json.loads((Path(__file__).resolve().parent/'resilience-manifest.json').read_text())
    v.restore(args.project.resolve(),m,args.backup.resolve());print('RESILIENCE PATCH RESTORED; old APK must be rebuilt before use.')
