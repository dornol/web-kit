plugins {
    `java-library`
}

description = "Spring MVC starter that unifies error responses as ProblemDetail"

// -PtestBootVersion=4.2.1 로 테스트에 쓰는 Boot 버전만 바꾼다. 컴파일은 항상 카탈로그 버전으로 한다.
val testBootVersion = providers.gradleProperty("testBootVersion").orElse(libs.versions.spring.boot)
val testBootBom = "org.springframework.boot:spring-boot-dependencies:${testBootVersion.get()}"

// springdoc은 Boot 버전마다 맞는 버전이 다르다.
val testSpringdocVersion = testBootVersion.zip(libs.versions.springdoc) { boot, default ->
    when {
        boot.startsWith("4.1.") -> "3.2.0" // 3.2.1은 Boot 4.2 기준이다
        boot.startsWith("4.2.") -> "3.3.1"
        else -> default
    }
}

dependencies {
    api(project(":web-kit-core"))
    api(libs.spring.boot.starter.webmvc)
    api(libs.jspecify)

    // 선택 의존성. 앱의 classpath에 있을 때만 활성화한다.
    compileOnly(platform(libs.spring.boot.dependencies))
    compileOnly("org.springframework:spring-tx")
    compileOnly("io.micrometer:micrometer-core")
    compileOnly("jakarta.validation:jakarta.validation-api")
    compileOnly(libs.springdoc.webmvc.api)
    compileOnly("org.springframework.data:spring-data-redis")
    compileOnly("org.springframework.security:spring-security-web")
    compileOnly("org.springframework.security:spring-security-oauth2-resource-server")

    // 여기에는 선택 의존성을 넣지 않는다. 없는 classpath에서도 동작하는지 확인하는 테스트다.
    testImplementation(platform(testBootBom))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

testing {
    suites {
        // 선택 의존성이 모두 있는 classpath에서 돌리는 테스트
        register<JvmTestSuite>("optionalTest") {
            dependencies {
                implementation(project())
                implementation(platform(testBootBom))
                implementation("org.springframework.boot:spring-boot-starter-webmvc-test")
                implementation("org.springframework.boot:spring-boot-starter-validation")
                implementation("org.springframework.boot:spring-boot-starter-security")
                implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
                implementation("org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry")
                implementation("io.micrometer:micrometer-tracing-bridge-otel")
                implementation("io.micrometer:micrometer-core")
                implementation("org.springframework.security:spring-security-test")
                implementation("org.springframework:spring-tx")
                implementation("org.springframework.boot:spring-boot-starter-data-redis")
                implementation("org.testcontainers:testcontainers-junit-jupiter")
                implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:${testSpringdocVersion.get()}")
                runtimeOnly("org.junit.platform:junit-platform-launcher")
            }
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    systemProperty("webkit.test.boot-version", testBootVersion.get())
}

tasks.check {
    dependsOn(testing.suites.named("optionalTest"))
}
