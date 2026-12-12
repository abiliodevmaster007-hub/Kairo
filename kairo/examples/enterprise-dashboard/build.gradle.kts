plugins {
    id("java-library")
}

dependencies {
    api(project(":libraries:kairo-core"))
    api(project(":libraries:kairo-ir"))
    api(project(":libraries:kairo-xml"))
    api(project(":libraries:kairo-css-parser"))
    api(project(":libraries:kairo-style"))
    api(project(":libraries:kairo-state"))
    api(project(":libraries:kairo-events"))
    api(project(":libraries:kairo-lifecycle"))
    api(project(":libraries:kairo-layout"))
    api(project(":libraries:kairo-components-api"))
    api(project(":libraries:kairo-components-basic"))
    api(project(":libraries:kairo-components-input"))
    api(project(":libraries:kairo-components-form"))
    api(project(":libraries:kairo-components-list"))
    api(project(":libraries:kairo-components-navigation"))
    api(project(":libraries:kairo-navigation"))
    api(project(":libraries:kairo-async"))
    api(project(":libraries:kairo-resources"))
    api(project(":libraries:kairo-api"))
    api(project(":libraries:kairo-extension-runtime"))
    api(project(":libraries:kairo-extensions"))
    api(project(":libraries:kairo-platform-windows"))
    api(project(":libraries:kairo-platform-web"))
}
