#!/usr/bin/env bash
# 배포한 jar를 별도 프로젝트에서 받아 쓴다.
#   scripts/verify-consumers.sh                      로컬 저장소에 배포한 뒤 확인
#   scripts/verify-consumers.sh <버전> <저장소 URL>   이미 배포한 버전을 확인
set -euo pipefail

cd "$(dirname "$0")/.."
version="${1:-$(./gradlew -q printVersion)}"
repository="${2:-$PWD/build/consumer-repository}"

if [[ $# -lt 2 ]]; then
  rm -rf build/consumer-repository
  ./gradlew --parallel publishAllPublicationsToConsumerTestRepository
fi

# Gradle은 .module을, Maven은 .pom을 읽는다. 지원하는 Boot 버전의 양 끝과 함께 둘 다 확인한다.
verify() {
  ./gradlew -p verification/consumers check --parallel --rerun-tasks \
    "-PkitVersion=$version" "-PconsumerRepository=$repository" "-PbootVersion=$1" "-PpomOnly=$2"
}
verify 4.0.11 true
verify 4.2.1 false
