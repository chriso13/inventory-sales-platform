#!/usr/bin/env bash
# Builds every service (Maven inside a container, so no Java needed on the server) and the Docker images.
# First run takes about 8-15 minutes; later runs are faster (Maven cache in ~/.m2).
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p "$HOME/.m2"
docker run --rm -v "$PWD":/workspace -v "$HOME/.m2":/root/.m2 -w /workspace \
  maven:3.9-eclipse-temurin-21 mvn -B -q -Dmaven.test.skip=true package
docker compose -f docker-compose.prod.yml build
echo "Build finished."
