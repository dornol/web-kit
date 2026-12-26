val kitVersion: String by project

dependencies {
    testImplementation("io.github.dornol:web-kit-core:$kitVersion")
    testImplementation("org.junit.jupiter:junit-jupiter")
}
