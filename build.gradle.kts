plugins {
    `java-library`
    id("checkstyle")
    id("application")
    id("test-report-aggregation")
    id("jacoco")
    alias(libs.plugins.shadow)
}

version = ""

allprojects {
    repositories {
        mavenCentral()
        maven {
            url = uri("https://oss.sonatype.org/content/repositories/snapshots/")
        }
    }

    // Pin jackson-core (only) to 2.21.1 to fix GHSA-72hv-8253-57qq (Number Length Constraint
    // Bypass in Async Parser, published 2026-02-26). EDC BOM 0.15.1 resolves 2.20.1 which is
    // in the affected range 2.19.0-2.21.0; patched version is 2.21.1.
    // NOTE: only jackson-core received the 2.21.1 security patch — jackson-annotations and
    // jackson-databind have no 2.21.1 release and must remain at their BOM-resolved versions.
    //
    // Pin Eclipse Jetty to 12.1.6 to fix CVE-2026-1605 (HIGH) — GzipHandler JDK Inflater
    // resource leak when request is compressed but response is not. Affects 12.0.0-12.0.31
    // and 12.1.0-12.1.5; fixed in 12.0.32 and 12.1.6.
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "com.fasterxml.jackson.core" && requested.name == "jackson-core") {
                useVersion("2.21.1")
                because("GHSA-72hv-8253-57qq: pin jackson-core to 2.21.1 (patched)")
            }
            if (requested.group.startsWith("org.eclipse.jetty")) {
                useVersion("12.1.6")
                because("CVE-2026-1605: pin Jetty to 12.1.6 to fix GzipHandler Inflater resource leak (HIGH)")
            }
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
    implementation(libs.edc.participant.context.config.core)

    implementation(libs.edc.token.core)
    implementation(libs.edc.data.plane.core)
    implementation(libs.edc.data.plane.selector.client)
    implementation(libs.edc.api.core)
    implementation(libs.edc.data.plane.http)
    implementation(libs.edc.data.plane.iam)
    implementation(libs.edc.web.spi)
    implementation(libs.edc.http)

    implementation(libs.edc.vault.hashicorp)

    testReportAggregation(project(":extensions:http-pull"))
}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}

sourceSets {
    main {
        java {
            // First, clear default srcDirs by removing them one by one
            setSrcDirs(emptySet<File>())

            // Find all 'src/main/java' directories under 'extensions' (exclude test directories)
            val srcFolders = file("extensions").walkTopDown()
                .filter { it.isDirectory && it.path.contains("src/main/java") && it.name == "java" }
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
    archiveClassifier.set("")
}

tasks.withType<Checkstyle> {
    reports {
        xml.required.set(false)
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.file("reports/checkstyle/lint.html"))
    }
}

subprojects {
    plugins.apply("java")
    plugins.apply("jacoco")
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()

        testLogging {
            events("FAILED", "PASSED", "SKIPPED")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showExceptions = true
            showCauses = true
            showStackTraces = true
            showStandardStreams = true
        }

        reports {
            junitXml.required.set(true)
            junitXml.outputLocation.set(layout.buildDirectory.dir("reports/junit/xml"))
            html.required.set(true)
            html.outputLocation.set(layout.buildDirectory.dir("reports/junit/html"))
        }
        finalizedBy(tasks.jacocoTestReport)
    }
    jacoco {
        toolVersion = "0.8.10"
    }
    tasks.jacocoTestReport {
        dependsOn(tasks.test)
        reports {
            xml.required.set(true)
            xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/xml/jacoco.xml"))
            html.required.set(true)
            html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/html"))
            csv.required.set(false)
        }
    }
}

// 1) Register a single aggregation task
val allTests by tasks.register<TestReport>("allTests") {
    destinationDirectory.set(layout.buildDirectory.dir("reports/junit/html"))
    // Collect results from all subprojects' "test" tasks
    testResults.from(subprojects.map { it.tasks.named("test") })
}

// 2) Ensure aggregation runs even if tests fail
tasks.named("test") {
    finalizedBy(allTests)
}