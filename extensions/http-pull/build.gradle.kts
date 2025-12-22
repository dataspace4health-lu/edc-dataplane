plugins {
    `java-library`
}

dependencies {
    implementation(libs.edc.data.plane.spi)
    implementation(libs.edc.web.spi)
    implementation(libs.edc.api.observability)

    // Test dependencies
    testImplementation(libs.edc.junit)
    testImplementation(libs.jakarta.rsApi)
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.jersey.common)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.junit.jupiter)
    testImplementation(libs.assertj)
    // edc-junit brings JUnit, AssertJ, and Mockito aligned to EDC's versions
}

tasks.withType<Test> {
    useJUnitPlatform()
}
