#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
mkdir -p app/build/tests/nn
javac --release 11 -d app/build/tests/nn \
    app/src/main/java/moe/frisk/myhooks/nn/IdlePausePolicy.java tests/nn/IdlePausePolicyTest.java
java -cp app/build/tests/nn moe.frisk.myhooks.nn.IdlePausePolicyTest
