plugins {
    java
    alias(libs.plugins.spring.boot)
}

description = "Sample application that uses every feature of web-kit"

val testBootVersion: String by rootProject.extra
val testSpringdocVersion: String by rootProject.extra

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:$testBootVersion"))
    implementation(project(":web-kit-mvc-spring-boot-starter"))
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$testSpringdocVersion")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.bootRun {
    // SPRING_PROFILES_ACTIVE를 정하면 그 값이 우선한다.
    systemProperty("spring.profiles.default", "local")
}
