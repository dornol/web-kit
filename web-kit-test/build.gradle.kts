plugins {
    `java-library`
}

description = "Assertions for tests of applications that use web-kit"

val testBootVersion: String by rootProject.extra

// 앱이 testImplementation으로만 쓴다. 그래서 스타터에 넣지 않고 모듈을 나눈다.
dependencies {
    api(project(":web-kit-web"))
    api(libs.spring.boot.starter.test)

    // 앱의 스타터가 가져온다. MVC와 WebFlux 중 하나만 있어도 된다.
    compileOnly(platform(libs.spring.boot.dependencies))
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("org.springframework:spring-webflux")

    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$testBootVersion"))
    testImplementation(project(":web-kit-mvc-spring-boot-starter"))
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
    testImplementation("org.springframework:spring-webflux")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}
