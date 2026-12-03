"""Layer 2 for Python: byte-compile every generated module, then import each one.

Importing also checks that the kaitaistruct runtime accepts the generated API
version. Run by `./gradlew :python:buildCheck` (from tests/python, in the venv).
"""

import compileall
import importlib
import pathlib
import sys

generated = pathlib.Path(__file__).resolve().parent / "generated"
modules = sorted(p.stem for p in generated.glob("*.py"))
if not modules:
    sys.exit("no generated Python files; run: ./gradlew :python:kscCompile")

sys.path.insert(0, str(generated))
ok = compileall.compile_dir(str(generated), quiet=1, force=True)
for m in modules:
    importlib.import_module(m)
print("imported", len(modules), "modules")
sys.exit(0 if ok else 1)
