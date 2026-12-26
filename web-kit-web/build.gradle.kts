plugins {
    `java-library`
}

description = "Code of web-kit that Spring MVC and WebFlux share. Applications get it with one of the starters"

val testBootVersion: String by rootProject.extra

dependencies {
    api(project(":web-kit-core"))
    api(libs.jspecify)
    api(libs.spring.boot.starter)

    compileOnly(platform(libs.spring.boot.dependencies))
    // 두 스타터가 모두 가져온다. 서블릿과 WebFlux에는 의존하지 않는다.
    compileOnly("org.springframework:spring-web")

    // 선택 의존성. 앱의 classpath에 있을 때만 활성화한다.
    compileOnly("org.springframework:spring-tx")
    compileOnly("io.micrometer:micrometer-core")
    compileOnly("jakarta.validation:jakarta.validation-api")
    compileOnly(libs.springdoc.common)
    compileOnly("org.springframework.boot:spring-boot-restclient")
    compileOnly("org.springframework.boot:spring-boot-webclient")
    compileOnly("org.springframework:spring-webflux")
    compileOnly("org.springframework:spring-jdbc")
    compileOnly("org.springframework.data:spring-data-commons")
    compileOnly("org.springframework.data:spring-data-redis")
    compileOnly("org.springframework.security:spring-security-core")

    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$testBootVersion"))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-restclient")
    testImplementation("org.springframework.boot:spring-boot-starter-webclient")
    testImplementation("org.springframework.boot:spring-boot-starter-jdbc")
    testImplementation("org.springframework.boot:spring-boot-starter-data-redis")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-mysql")
    testRuntimeOnly("org.postgresql:postgresql")
    testRuntimeOnly("com.mysql:mysql-connector-j")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

// IntelliJ는 소스로 연결한 모듈(includeBuild)에서 additional- 파일만 읽고, jar에서는 접두사 없는 파일만 읽는다.
tasks.processResources {
    rename("additional-(spring-configuration-metadata.json)", "$1")
}

// 앱이 쓰는 클래스가 아니다.
tasks.javadoc {
    exclude("**/internal/**")
}
