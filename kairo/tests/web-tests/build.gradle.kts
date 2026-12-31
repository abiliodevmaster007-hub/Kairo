dependencies {
    implementation(project(":libraries:kairo-platform-web"))
    implementation(project(":libraries:kairo-renderer-web"))
    implementation(project(":libraries:kairo-testkit"))
    implementation(project(":examples:enterprise-dashboard"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.0")
    testImplementation("org.assertj:assertj-core:3.26.3")
}
