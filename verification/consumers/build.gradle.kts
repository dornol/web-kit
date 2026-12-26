// 배포한 web-kit만 받아 쓰는 프로젝트. scripts/verify-consumers.sh 로 실행한다.
val bootVersion = providers.gradleProperty("bootVersion").get()
val consumerRepository = providers.gradleProperty("consumerRepository").get()
val pomOnly = providers.gradleProperty("pomOnly").get().toBoolean()

subprojects {
    apply(plugin = "java")

    repositories {
        maven {
            url = uri(consumerRepository)
            content { includeGroup("io.github.dornol") }
            if (pomOnly) {
                metadataSources {
                    mavenPom()
                    ignoreGradleMetadataRedirection()
                }
            }
        }
        mavenCentral { content { excludeGroup("io.github.dornol") } }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion = JavaLanguageVersion.of(21)
    }
    tasks.withType<JavaCompile>().configureEach { options.release = 17 }
    tasks.withType<Test>().configureEach { useJUnitPlatform() }

    dependencies {
        add("testImplementation", platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    }
}
