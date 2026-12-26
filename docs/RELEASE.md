# 배포

Maven Central에 한 번 공개한 버전은 지우거나 바꿀 수 없다. 그래서 태그를 푸시하면 올리기만 하고, 공개는 Central Portal에서 직접 한다.

## 처음 한 번

GitHub 저장소에 `dornol` 환경을 만들고 시크릿을 등록한다. excel-kit과 같은 값을 쓴다.

| 시크릿 | 값 |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` | Central Portal의 사용자 토큰 |
| `SIGNING_SECRET_KEY` | GPG 비밀 키 파일(`secring.gpg`)을 base64로 바꾼 것 |
| `SIGNING_KEYID` | 키 ID의 마지막 8자리 |
| `SIGNING_PASSWORD` | 키의 비밀번호 |

## 배포할 때

1. `build.gradle.kts`의 `version`을 정하고 커밋한다.
2. 배포 결과를 로컬에서 확인한다. `build/consumer-repository`에 배포한 뒤 `verification/consumers`가 받아 쓴다.

   ```bash
   scripts/verify-consumers.sh
   ```

3. `main`의 CI가 통과하면 버전과 같은 태그를 푸시한다. 다르면 배포를 멈춘다.

   ```bash
   git tag v0.1.0
   git push origin v0.1.0
   ```

4. [Central Portal](https://central.sonatype.com/publishing/deployments)에서 모듈 5개가 모두 있는지 보고 Publish를 누른다. 잘못됐으면 Drop을 누르고 태그를 지운 뒤 다시 한다.
5. 공개된 것을 받아 쓸 수 있는지 확인한다.

   ```bash
   scripts/verify-consumers.sh 0.1.0 https://repo1.maven.org/maven2
   ```

6. 첫 배포라면 README의 Installation을 Maven Central 기준으로 바꾼다.
