dependencies {
    api(project(":libraries:kairo-api"))
    api(project(":libraries:kairo-runtime"))
    testImplementation(project(":libraries:kairo-components-basic"))
    testImplementation(project(":libraries:kairo-xml"))
    testImplementation(project(":libraries:kairo-css-parser"))
    testImplementation(project(":libraries:kairo-testkit"))
    testImplementation(project(":libraries:kairo-extensions"))
}
