plugins {
    `java-library`
}

description = "Spring WebFlux starter that unifies error responses as ProblemDetail"

val testBootVersion: String by rootProject.extra
val testSpringdocVersion: String by rootProject.extra
val testBootBom = "org.springframework.boot:spring-boot-dependencies:$testBootVersion"

dependencies {
    api(project(":web-kit-web"))
    // webmvc가 classpath에 있으면 Boot가 서블릿 앱으로 띄우므로, 여기에 섞이지 않게 한다.
    api(libs.spring.boot.starter.webflux)

    // 선택 의존성. 앱의 classpath에 있을 때만 활성화한다.
    compileOnly(platform(libs.spring.boot.dependencies))
    compileOnly("io.micrometer:micrometer-tracing")
    compileOnly("org.springframework.security:spring-security-web")
    compileOnly("org.springframework.security:spring-security-oauth2-resource-server")

    // 여기에는 선택 의존성을 넣지 않는다. 없는 classpath에서도 동작하는지 확인하는 테스트다.
    testImplementation(platform(testBootBom))
    testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

testing {
    suites {
        // 선택 의존성이 모두 있는 classpath에서 돌리는 테스트
        register<JvmTestSuite>("optionalTest") {
            dependencies {
                implementation(project())
                implementation(platform(testBootBom))
                implementation("org.springframework.boot:spring-boot-starter-webflux-test")
                implementation("org.springframework.boot:spring-boot-starter-validation")
                implementation("org.springframework.boot:spring-boot-starter-security")
                implementation("org.springframework.boot:spring-boot-starter-security-test")
                implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
                implementation("org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry")
                implementation("io.micrometer:micrometer-tracing-bridge-otel")
                implementation("org.springframework.boot:spring-boot-starter-data-redis")
                implementation("org.springframework.boot:spring-boot-starter-webclient")
                implementation("org.testcontainers:testcontainers-junit-jupiter")
                implementation("org.springdoc:springdoc-openapi-starter-webflux-api:$testSpringdocVersion")
                runtimeOnly("org.junit.platform:junit-platform-launcher")
            }
        }
        // 같은 컨트롤러를 두 스타터로 띄워 응답을 비교하는 테스트
        register<JvmTestSuite>("parityTest") {
            dependencies {
                implementation(project())
                implementation(project(":web-kit-mvc-spring-boot-starter"))
                implementation(platform(testBootBom))
                implementation("org.springframework.boot:spring-boot-starter-test")
                implementation("org.springframework.boot:spring-boot-starter-validation")
                implementation("org.springframework:spring-tx")
                runtimeOnly("org.junit.platform:junit-platform-launcher")
            }
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

tasks.check {
    dependsOn(testing.suites.named("optionalTest"), testing.suites.named("parityTest"))
}
