"""pytest setup: put the generated decoders on sys.path and find the samples.

Run ./gradlew :python:kscCompile (or :python:test) first to create generated/.
"""

import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
GENERATED = HERE / "generated"
SAMPLES = REPO / "samples"
EXPECTED = REPO / "tests" / "expected"

if not (GENERATED / "pcapng.py").is_file():
    raise RuntimeError(f"{GENERATED} has no generated code; run: ./gradlew :python:kscCompile")
sys.path.insert(0, str(GENERATED))
sys.path.insert(0, str(HERE))
