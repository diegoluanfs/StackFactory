"""All project-owned QA output remains beneath StackFactory."""
from pathlib import Path
import validate as v

def location(root, kind):
    if kind not in ("reports", "backups", "tmp", "archive"):
        raise ValueError("Unknown workspace location")
    root=Path(root).resolve()
    p=v.safe_path(root, ".qualitylab/"+kind)
    p.mkdir(parents=True,exist_ok=True)
    return p
