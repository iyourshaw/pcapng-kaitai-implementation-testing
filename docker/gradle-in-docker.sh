#!/bin/sh
# Runs the Gradle build in the test image (see compose.yaml). Arguments go to ./gradlew.
#
# /src is the repository, mounted read-only. It's copied into /work (a volume) without
# what .gitignore lists, so the build outputs, venv, node_modules and so on in /work are
# the container's own, and they're kept between runs. Files deleted from the repository
# are deleted from /work too.
#
# The build's committed outputs, tests/expected (expectedUpdate) and tests/graphviz's
# dot/, svg/ and warnings.txt (graphvizUpdate), are copied back to the repository
# afterwards, through the writable mounts /out/expected and /out/graphviz. Unchanged
# files are skipped, so a run that doesn't update them changes nothing.
set -eu

rsync -a --delete --exclude=.git --filter=':- .gitignore' /src/ /work/

cd /work
status=0
sh ./gradlew "$@" || status=$?

# Write back as the owner of the checkout (on Linux hosts; Docker Desktop maps it anyway).
owner=$(stat -c %u:%g /out/expected)
chown=""
[ "$owner" = "0:0" ] || chown="--chown=$owner"
rsync -a $chown /work/tests/expected/ /out/expected/
rsync -a --delete $chown /work/tests/graphviz/dot/ /out/graphviz/dot/
rsync -a --delete $chown /work/tests/graphviz/svg/ /out/graphviz/svg/
rsync -a $chown /work/tests/graphviz/warnings.txt /out/graphviz/warnings.txt

exit $status
