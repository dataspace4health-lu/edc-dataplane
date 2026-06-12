plugins {
    `java-library`
}

dependencies {
    implementation(project(":extensions:s3"))
    
    implementation(libs.edc.aws.s3.core)
    implementation(libs.edc.data.plane.aws.s3)
    implementation(libs.edc.data.plane.spi)
    implementation(libs.edc.transfer.spi)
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
