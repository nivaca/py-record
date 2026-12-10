#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Todas las pruebas, en paralelo: las de Kotlin en la JVM (un proceso por
# procesador, las clases repartidas entre ellos) y las de las herramientas en
# Python (tests/test_*.py), a la vez.
set -euo pipefail
cd "$(dirname "$0")/.."

jvm() {
    ./gradlew --quiet testDebugUnitTest
}

python_tools() {
    python3 -B -m unittest discover -s tests -p 'test_*.py'
}

mkdir -p build
jvm > build/jvm-tests.log 2>&1 & j=$!
python_tools > build/python-tests.log 2>&1 & p=$!
status=0
wait $j || { echo "JVM tests FAILED:"; cat build/jvm-tests.log; status=1; }
wait $p || { echo "Python tests FAILED:"; cat build/python-tests.log; status=1; }
if [ $status -eq 0 ]; then
    total=$(grep -ho 'tests="[0-9]*"' app/build/test-results/testDebugUnitTest/*.xml | grep -o '[0-9]*' | paste -sd+ | bc)
    echo "JVM: $total tests passed"
    echo "Python: $(grep -oE '^Ran [0-9]+ tests?' build/python-tests.log | grep -oE '[0-9]+') tests passed"
fi
exit $status
