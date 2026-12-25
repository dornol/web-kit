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
}
