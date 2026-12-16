"""Bake the wardrobe: CI entry point (kept at this path for the build workflow).

The cosmetic pipeline lives in art/cosmetics/: see art/cosmetics/README.md.
"""
import runpy
import sys
from pathlib import Path

if __name__ == '__main__':
    here = Path(__file__).resolve().parent
    sys.argv = [str(here / 'cosmetics/bake.py')] + sys.argv[1:]
    runpy.run_path(str(here / 'cosmetics/bake.py'), run_name='__main__')
