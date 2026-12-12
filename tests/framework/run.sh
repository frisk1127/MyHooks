#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
mkdir -p app/build/tests/framework
javac --release 11 -d app/build/tests/framework \
    app/src/main/java/moe/frisk/myhooks/framework/AdbSpoofPolicy.java tests/framework/AdbSpoofPolicyTest.java
java -cp app/build/tests/framework moe.frisk.myhooks.framework.AdbSpoofPolicyTest
