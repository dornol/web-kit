plugins {
    `java-library`
}

description = "Framework-free error model for web-kit"

// 런타임 의존성을 추가하지 않는다. Spring, Jakarta, SLF4J도 넣지 않는다.
dependencies {
    // 컴파일 전용 애노테이션. 테스트 런타임에도 넣지 않아, 없어도 동작하는지 함께 확인한다.
    compileOnly(libs.jspecify)
    testCompileOnly(libs.jspecify)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
