plugins {
    `java-library`
}

dependencies {
    api(project(":libraries:kairo-core"))
    api(project(":libraries:kairo-ir"))
    api(project(":libraries:kairo-components-api"))

    testImplementation(project(":libraries:kairo-components-basic"))
    testImplementation(project(":libraries:kairo-components-input"))
    testImplementation(project(":libraries:kairo-navigation"))
    testImplementation(project(":libraries:kairo-runtime"))
    testImplementation(project(":libraries:kairo-testkit"))
    testImplementation(project(":libraries:kairo-xml"))
    testImplementation(project(":libraries:kairo-css-parser"))
}
