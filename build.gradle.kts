project.setProperty("mainClassName", "org.eclipse.edc.boot.system.runtime.BaseRuntime")

plugins {
    `java-library`
    id("checkstyle")
    id("application")
    alias(libs.plugins.shadow)
}

allprojects {
    repositories {
        mavenCentral()
        maven {
            url = uri("https://oss.sonatype.org/content/repositories/snapshots/")
        }
    }
}

dependencies {

    implementation(libs.edc.runtime.core)
    implementation(libs.edc.boot)
    implementation(libs.edc.connector.core)

    implementation(project(":extensions:http-pull"))

    implementation(libs.edc.control.api.configuration)


    implementation(libs.edc.data.plane.signaling.api)
    implementation(libs.edc.control.plane.api.client)
    implementation(libs.edc.data.plane.self.registration)
    implementation(libs.edc.data.plane.spi)

    implementation(libs.edc.token.core)
    implementation(libs.edc.data.plane.core)
    implementation(libs.edc.data.plane.selector.client)
    implementation(libs.edc.api.core)
    implementation(libs.edc.data.plane.http)
    implementation(libs.edc.data.plane.iam)
    implementation(libs.edc.web.spi)
    implementation(libs.edc.http)

    implementation(libs.edc.configuration.filesystem)

}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}

sourceSets {
    main {
        java {
            // First, clear default srcDirs by removing them one by one
            setSrcDirs(emptySet<File>())

            // Find all directories named 'src' under 'extensions/**/src'
            val srcFolders = file("extensions").walkTopDown()
                .filter { it.isDirectory && it.name == "src" }
                .toSet()

            // Add those directories as source dirs
            setSrcDirs(srcFolders)
        }
    }
}

checkstyle {
    toolVersion = "12.0.0"
    configFile = file("config/checkstyle/checkstyle.xml")
    isShowViolations = true
}

tasks.withType<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar> {
    mergeServiceFiles()
    archiveFileName.set("dataplane.jar")
}

tasks.withType<Checkstyle> {
    reports {
        xml.required.set(false)
        html.required.set(true)
        html.outputLocation.set(file("$buildDir/reports/checkstyle/lint.html"))
    }
}

tasks.test {
    // Change the directory for HTML reports
    reports.html.outputLocation.set(file("$buildDir/test-results/html/test.html"))

    // Change the directory for JUnit XML test results
    reports.junitXml.outputLocation.set(file("$buildDir/test-results/xml/test.xml"))
}