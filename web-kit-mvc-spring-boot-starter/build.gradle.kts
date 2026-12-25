plugins {
    `java-library`
}

description = "Spring MVC starter that unifies error responses as ProblemDetail"

val testBootVersion: String by rootProject.extra
val testSpringdocVersion: String by rootProject.extra
val testBootBom = "org.springframework.boot:spring-boot-dependencies:$testBootVersion"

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
    compileOnly("org.springframework.boot:spring-boot-restclient")
    compileOnly("org.springframework:spring-jdbc")
    compileOnly("org.springframework.data:spring-data-commons")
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
                implementation("org.springframework.boot:spring-boot-starter-restclient")
                implementation("org.springframework.boot:spring-boot-starter-jdbc")
                implementation("org.springframework.data:spring-data-commons")
                implementation("org.testcontainers:testcontainers-junit-jupiter")
                implementation("org.testcontainers:testcontainers-postgresql")
                implementation("org.testcontainers:testcontainers-mysql")
                runtimeOnly("com.h2database:h2")
                runtimeOnly("org.postgresql:postgresql")
                runtimeOnly("com.mysql:mysql-connector-j")
                implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$testSpringdocVersion")
                runtimeOnly("org.junit.platform:junit-platform-launcher")
            }
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    systemProperty("webkit.test.boot-version", testBootVersion)
}

tasks.check {
    dependsOn(testing.suites.named("optionalTest"))
}
