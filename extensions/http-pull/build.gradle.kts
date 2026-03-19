plugins {
    `java-library`
}

dependencies {
    implementation(libs.edc.data.plane.spi)
    implementation(libs.edc.vault.hashicorp)
    implementation(libs.edc.web.spi)
    implementation(libs.edc.api.observability)

    testImplementation(libs.edc.junit)
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.assertj)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.junit.jupiter)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    // JAX-RS runtime for testing Response.status() calls
    testRuntimeOnly(libs.jersey.common)
}
