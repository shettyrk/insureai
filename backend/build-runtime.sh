#!/bin/sh
# Assemble a deployable Java classpath from the Maven runtime scope.
set -eu
cd "$(dirname "$0")"
mvn "$@" -B compile dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/runtime/lib
jar --create --file target/runtime/insureai.jar --main-class io.insureai.InsureAI -C target/classes .
