#!/usr/bin/env bash
set -e
cd "$(dirname "$(dirname "${BASH_SOURCE[0]}")")"
mvn clean package -DskipTests