plugins {
    `java-library`
}

description = "Framework-free error model for web-kit"

// 런타임 의존성을 추가하지 않는다. Spring, Jakarta, SLF4J도 넣지 않는다.
dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
