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
