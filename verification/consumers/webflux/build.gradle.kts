val kitVersion: String by project

// 나머지는 이 둘이 가져와야 한다.
dependencies {
    testImplementation("io.github.dornol:web-kit-webflux-spring-boot-starter:$kitVersion")
    testImplementation("io.github.dornol:web-kit-test:$kitVersion")
}

// MVC와 WebFlux는 같은 테스트를 쓴다.
sourceSets.test {
    java.srcDir("../web/src/test/java")
}
