#!/usr/bin/env bash
# Builds one jar per Minecraft version into build/dist/.
# Each line: Minecraft version, matching Fabric API version.
set -euo pipefail
cd "$(dirname "$0")"
VERSIONS=(
	"26.1.2 0.155.5+26.1.2"
	"26.2   0.161.2+26.2"
	"26.3   0.166.2+26.3"
	"26.4   0.169.4+26.4"
)
mkdir -p build/dist
rm -f build/dist/*.jar
for line in "${VERSIONS[@]}"; do
	read -r mc api <<<"$line"
	echo "== Minecraft $mc"
	rm -f build/libs/lscontracts-*+"$mc".jar
	./gradlew build -q "-Pminecraft_version=$mc" "-Pfabric_api_version=$api" "$@"
	cp build/libs/lscontracts-*+"$mc".jar build/dist/
done
ls -1 build/dist
