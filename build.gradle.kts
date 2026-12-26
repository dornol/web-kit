import com.vanniktech.maven.publish.MavenPublishBaseExtension

plugins {
    alias(libs.plugins.vanniktech.publish) apply false
}

// -PtestBootVersion=4.2.1 로 테스트와 샘플에 쓰는 Boot 버전만 바꾼다. 컴파일은 항상 카탈로그 버전으로 한다.
val testBootVersion by extra(providers.gradleProperty("testBootVersion").getOrElse(libs.versions.spring.boot.get()))

// springdoc은 Boot 버전마다 맞는 버전이 다르다.
val testSpringdocVersion by extra(
    when {
        testBootVersion.startsWith("4.1.") -> "3.2.0" // 3.2.1은 Boot 4.2 기준이다
        testBootVersion.startsWith("4.2.") -> "3.3.1"
        else -> libs.versions.springdoc.get()
    }
)

allprojects {
    group = "io.github.dornol"
    version = "0.1.0"

    repositories {
        mavenCentral()
    }

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(21)
            }
        }
        tasks.withType<JavaCompile>().configureEach {
            options.release = 17
            options.encoding = "UTF-8"
        }
        // 본 코드는 경고 없이 컴파일한다.
        tasks.named<JavaCompile>("compileJava") {
            options.compilerArgs.addAll(listOf("-Xlint:all,-processing", "-Werror"))
        }

        // -PtestJavaVersion=21 로 테스트 JVM을 바꾼다. 기본값은 Gradle을 실행한 JVM이다.
        val testJavaVersion = providers.gradleProperty("testJavaVersion")
            .map(String::toInt).orElse(JavaVersion.current().majorVersion.toInt())
        val toolchains = extensions.getByType<JavaToolchainService>()
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            javaLauncher = toolchains.launcherFor {
                languageVersion = testJavaVersion.map(JavaLanguageVersion::of)
            }
        }
    }

    // 샘플은 java 플러그인만 쓰므로 배포하지 않는다.
    plugins.withId("java-library") {
        apply(plugin = "com.vanniktech.maven.publish")

        extensions.configure<MavenPublishBaseExtension> {
            // 한 번 공개한 버전은 지울 수 없다. 올리기만 하고, 공개는 Central Portal에서 직접 한다.
            publishToMavenCentral(automaticRelease = false)
            // 키가 없는 곳에서도 로컬 저장소로는 배포할 수 있게 한다. Central은 서명이 없으면 거절한다.
            if (providers.gradleProperty("signing.keyId").isPresent) {
                signAllPublications()
            }

            pom {
                name = project.name
                // 모듈의 빌드 스크립트가 이 블록보다 나중에 정한다.
                description = provider { project.description }
                url = "https://github.com/dornol/web-kit"

                licenses {
                    license {
                        name = "MIT"
                        url = "https://github.com/dornol/web-kit/blob/main/LICENSE"
                    }
                }
                developers {
                    developer {
                        id = "dornol"
                        name = "dhkim"
                        email = "dhkim@dornol.dev"
                        url = "https://github.com/dornol"
                    }
                }
                scm {
                    url = "https://github.com/dornol/web-kit"
                    connection = "scm:git:https://github.com/dornol/web-kit.git"
                    developerConnection = "scm:git:ssh://git@github.com/dornol/web-kit.git"
                }
            }
        }

        // scripts/verify-consumers.sh 가 배포 결과를 확인할 때 쓴다.
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "consumerTest"
                url = uri(rootProject.layout.buildDirectory.dir("consumer-repository"))
            }
        }
    }
}

tasks.register("printVersion") {
    val releaseVersion = version.toString()
    doLast { println(releaseVersion) }
}

tasks.register("verifyReleaseVersion") {
    group = "verification"
    description = "Checks that the release tag matches the version"
    val tag = providers.gradleProperty("releaseTag").orElse(providers.environmentVariable("GITHUB_REF_NAME"))
    val expected = "v$version"
    doLast {
        check(tag.orNull == expected && expected.matches(Regex("""v\d+\.\d+\.\d+"""))) {
            "Release tag ${tag.orNull} must match the version $expected"
        }
    }
}
