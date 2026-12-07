#!/bin/sh
# Compile et lance le simulateur DHT.
set -e
cd "$(dirname "$0")"
mkdir -p out
javac -encoding UTF-8 -d out $(find src -name '*.java')
case "$1" in
  tests) java -cp out dht.Tests ;;
  *)     java -cp out dht.Main ;;
esac
