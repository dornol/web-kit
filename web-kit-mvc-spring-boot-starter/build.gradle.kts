plugins {
    `java-library`
}

description = "Spring MVC starter that unifies error responses as ProblemDetail"

// -PtestBootVersion=4.2.1 로 테스트에 쓰는 Boot 버전만 바꾼다. 컴파일은 항상 카탈로그 버전으로 한다.
val testBootVersion = providers.gradleProperty("testBootVersion").orElse(libs.versions.spring.boot)

dependencies {
    api(project(":web-kit-core"))
    api(libs.spring.boot.starter.webmvc)
    api(libs.jspecify)

    // 선택 의존성. 앱의 classpath에 있을 때만 활성화한다.
    compileOnly(platform(libs.spring.boot.dependencies))
    compileOnly("org.springframework:spring-tx")
    compileOnly("jakarta.validation:jakarta.validation-api")
    compileOnly("org.springframework.security:spring-security-web")
    compileOnly("org.springframework.security:spring-security-oauth2-resource-server")

    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:${testBootVersion.get()}"))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    systemProperty("webkit.test.boot-version", testBootVersion.get())
}
