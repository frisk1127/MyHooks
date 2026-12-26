#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
mkdir -p app/build/tests/fileexplorer
javac --release 11 -d app/build/tests/fileexplorer \
    app/src/main/java/moe/frisk/myhooks/fileexplorer/NasPathSupport.java tests/fileexplorer/NasPathSupportTest.java
java -cp app/build/tests/fileexplorer moe.frisk.myhooks.fileexplorer.NasPathSupportTest
