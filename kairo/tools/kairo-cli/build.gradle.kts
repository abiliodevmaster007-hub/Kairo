plugins {
    id("application")
}

application {
    mainClass.set("dev.kairo.cli.KairoCli")
    applicationName = "kairo"
}

dependencies {
    implementation(project(":libraries:kairo-core"))
    implementation(project(":libraries:kairo-ir"))
    implementation(project(":libraries:kairo-xml"))
    implementation(project(":libraries:kairo-css-parser"))
    implementation(project(":libraries:kairo-components-api"))
    implementation(project(":libraries:kairo-components-basic"))
    implementation(project(":libraries:kairo-components-input"))
    implementation(project(":libraries:kairo-components-form"))
    implementation(project(":libraries:kairo-components-list"))
    implementation(project(":libraries:kairo-navigation"))
    implementation(project(":libraries:kairo-components-navigation"))
    implementation(project(":libraries:kairo-inspector"))
    implementation(project(":libraries:kairo-platform-web"))
    implementation(project(":libraries:kairo-platform-windows"))
    implementation(project(":libraries:kairo-runtime"))
    implementation(project(":libraries:kairo-api"))
    implementation(project(":libraries:kairo-extension-runtime"))
    implementation(project(":libraries:kairo-extensions"))
    implementation(project(":libraries:kairo-resources"))
    runtimeOnly(project(":examples:enterprise-dashboard"))
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}
