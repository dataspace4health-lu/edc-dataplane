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

    // Pin jackson-core to 2.21.4 to fix:
    //   GHSA-72hv-8253-57qq: Number Length Constraint Bypass in Async Parser (2026-02-26).
    //     EDC BOM 0.15.1 resolves 2.20.1 which is in the affected range 2.19.0-2.21.0.
    //   GHSA-r7wm-3cxj-wff9: async parser / ByteArrayFeeder bug (HIGH).
    //     Affected range includes 2.21.1; fixed in 2.18.8, 2.21.4, 2.22.1.
    //
    // Pin jackson-databind to 2.21.4 to fix two HIGH CVEs:
    //   CVE-2026-54512: PolymorphicTypeValidator (PTV) allow-list bypassed via generic type
    //     parameters in the type ID (e.g. ArrayList<EvilClass> passes PTV check for ArrayList).
    //     Affects 2.10.0-2.21.3; fixed in 2.18.8, 2.21.4, 3.1.4.
    //   CVE-2026-54513: BasicPolymorphicTypeValidator.Builder.allowIfSubTypeIsArray() allowlists
    //     any array type based solely on clazz.isArray() without validating the component type,
    //     allowing EvilType[] to bypass an explicit allow-list.
    //     Affects 2.10.0-2.21.3; fixed in 2.18.8, 2.21.4, 3.1.4.
    //
    // Pin Eclipse Jetty to 12.1.10 to fix multiple Jetty CVEs:
    //   CVE-2026-1605: GzipHandler JDK Inflater resource leak.
    //   CVE-2026-2332: HTTP/1.1 request smuggling via malformed chunk extensions.
    //   CVE-2026-10050: jetty-security HIGH vulnerability; fixed in 12.1.10.
    //
    // Pin Netty to 4.1.136.Final to fix:
    //   CVE-2026-44249 (HIGH) — IPv6 subnet filter bypass; fixed in 4.1.135.Final.
    //   CVE-2026-45416 (HIGH) — SslClientHelloHandler memory exhaustion; fixed in 4.1.135.Final.
    //   CVE-2026-59901 (HIGH) — Bzip2Decoder infinite loop DoS; fixed in 4.1.136.Final.
    //   CVE-2026-55831 (HIGH) — SPDY SETTINGS frame heap amplification DoS; fixed in 4.1.136.Final.
    //   CVE-2026-55833 (HIGH) — SPDY zlib compression amplification; fixed in 4.1.136.Final.
    //   CVE-2026-56745 (HIGH) — SpdyHttpDecoder native memory leak via RST_STREAM; fixed in 4.1.136.Final.
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "com.fasterxml.jackson.core" && requested.name == "jackson-core") {
                useVersion("2.21.4")
                because("GHSA-72hv-8253-57qq and GHSA-r7wm-3cxj-wff9: pin jackson-core to 2.21.4 (patched)")
            }
            if (requested.group == "com.fasterxml.jackson.core" && requested.name == "jackson-databind") {
                useVersion("2.21.4")
                because("CVE-2026-54512 and CVE-2026-54513: pin jackson-databind to 2.21.4 (patched)")
            }
            if (requested.group.startsWith("org.eclipse.jetty")) {
                useVersion("12.1.10")
                because("CVE-2026-1605, CVE-2026-2332 and CVE-2026-10050: pin Jetty to 12.1.10 (patched)")
            }
            if (requested.group == "io.netty") {
                useVersion("4.1.136.Final")
                because("CVE-2026-44249, CVE-2026-45416, CVE-2026-59901, CVE-2026-55831, CVE-2026-55833, CVE-2026-56745: pin Netty to 4.1.136.Final")
            }
        }
    }
}

dependencies {

    implementation(libs.edc.runtime.core)
    implementation(libs.edc.boot)
    implementation(libs.edc.connector.core)

    implementation(project(":extensions:http-pull"))
    implementation(project(":extensions:s3"))

    implementation(libs.edc.control.api.configuration)


    implementation(libs.edc.data.plane.signaling.api)
    implementation(libs.edc.control.plane.api.client)
    implementation(libs.edc.data.plane.self.registration)
    implementation(libs.edc.aws.s3.core)
    implementation(libs.edc.data.plane.spi)
    implementation(libs.edc.participant.context.config.core)
    implementation(libs.edc.transfer.spi)

    implementation(libs.edc.token.core)
    implementation(libs.edc.data.plane.core)
    implementation(libs.edc.data.plane.selector.client)
    implementation(libs.edc.api.core)
    implementation(libs.edc.data.plane.http)
    implementation(libs.edc.data.plane.aws.s3)
    implementation(libs.edc.data.plane.iam)
    implementation(libs.edc.web.spi)
    implementation(libs.edc.http)

    implementation(libs.edc.vault.hashicorp)

    testReportAggregation(project(":extensions:http-pull"))
    testReportAggregation(project(":extensions:s3"))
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
