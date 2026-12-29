#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
jar=target/waterfront-inventory-1.0-SNAPSHOT.jar
mkdir -p target/demo
javac -proc:none -cp "$jar" -d target/demo demo/Demo.java
exec java -Dorg.slf4j.simpleLogger.defaultLogLevel=warn -cp "target/demo:$jar" Demo "${1:-8099}" ${2:+"$2"}
