/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

plugins {
    java
}

repositories {
    mavenCentral()
}

dependencies {
    // RTX Remix runtime integration
    // Dependencies will be resolved from the project's extensions
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

// Task for building the installer JAR
tasks.named<Jar>("jar") {
    description = "Builds the installer JAR from Java source"
    group = "build"
    archiveFileName.set("rtx-remix-installer-${project.findProperty("mcVersion")?.toString() ?: "unknown"}-${project.findProperty("loader")?.toString() ?: "unknown"}.jar")
    from(sourceSets.main.get().output)
    dependsOn("compileJava")
}

// Task for generating Windows .exe using jpackage
tasks.register<Exec>("jpackageExe") {
    description = "Generates a Windows .exe installer using jpackage"
    group = "build"
    dependsOn("jar")

    val mcVersion = project.findProperty("mcVersion")?.toString() ?: "unknown"
    val loader = project.findProperty("loader")?.toString() ?: "unknown"
    val outputDir = file("build/distributions")
    outputDir.mkdirs()

    commandLine(
        "jpackage",
        "--name", "RTX Remix Installer",
        "--main-class", "com.nvidia.rtxremix.installer.Installer",
        "--app-version", mcVersion,
        "--type", "exe",
        "--input", outputDir.absolutePath,
        "--main-jar", "rtx-remix-installer-$mcVersion-$loader.jar",
        "--runtime-image", file("jdk").absolutePath,
        "--dest", outputDir.absolutePath
    )

    // Only run on Windows
    doFirst {
        if (!org.gradle.internal.os.OperatingSystem.current().isWindows) {
            throw GradleException("jpackage --type exe is only supported on Windows")
        }
    }
}

// Task for creating ZIP distribution
tasks.register<Zip>("zipDist") {
    description = "Creates a ZIP distribution of installer artifacts"
    group = "build"
    dependsOn("jar")

    val mcVersion = project.findProperty("mcVersion")?.toString() ?: "unknown"
    val loader = project.findProperty("loader")?.toString() ?: "unknown"

    archiveFileName.set("rtx-remix-installer-$mcVersion-$loader.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))

    from(file("build/libs")) {
        include("rtx-remix-installer-$mcVersion-$loader.jar")
    }

    from(file("build/distributions")) {
        include("*.exe")
    }

    from(file("build/distributions")) {
        include("*.txt")
    }
}

// Task for signing artifacts
tasks.register<Exec>("signArtifacts") {
    description = "Signs the installer JAR and .exe artifacts"
    group = "build"
    dependsOn("jar")

    val keystore = project.findProperty("signingKeystore")?.toString()
    val storePass = project.findProperty("signingStorePassword")?.toString()
    val keyAlias = project.findProperty("signingKeyAlias")?.toString()
    val keyPass = project.findProperty("signingKeyPassword")?.toString()

    doFirst {
        if (keystore == null || storePass == null || keyAlias == null || keyPass == null) {
            throw GradleException(
                "Signing requires: -PsigningKeystore, -PsigningStorePassword, -PsigningKeyAlias, -PsigningKeyPassword"
            )
        }

        val mcVersion = project.findProperty("mcVersion")?.toString() ?: "unknown"
        val loader = project.findProperty("loader")?.toString() ?: "unknown"

        val jarFile = file("build/libs/rtx-remix-installer-$mcVersion-$loader.jar")
        if (jarFile.isFile()) {
            commandLine(
                "jarsigner",
                "-sigalg", "SHA256withRSA",
                "-digestalg", "SHA256",
                "-keystore", keystore,
                "-storepass", storePass,
                "-keypass", keyPass,
                jarFile.absolutePath,
                keyAlias
            )
        } else {
            throw GradleException("JAR file not found: ${jarFile.absolutePath}")
        }

        val exeFile = file("build/distributions/rtx-remix-installer-$mcVersion-$loader.exe")
        if (exeFile.isFile()) {
            // Note: For .exe files, use signtool instead of jarsigner
            // This is a placeholder - actual implementation should use signtool
            logger.lifecycle("Exe signing would use signtool for: ${exeFile.absolutePath}")
        }
    }
}

// Task for publishing to GitHub Releases
tasks.register<Exec>("publishRelease") {
    description = "Publishes installer artifacts to GitHub Releases"
    group = "build"
    dependsOn("jar", "signArtifacts")

    val mcVersion = project.findProperty("mcVersion")?.toString() ?: "unknown"
    val loader = project.findProperty("loader")?.toString() ?: "unknown"
    val modVersion = project.findProperty("modVersion")?.toString() ?: "1.0.0"
    val githubToken = project.findProperty("githubToken")?.toString()

    doFirst {
        if (githubToken == null) {
            throw GradleException("Publish requires -PgithubToken with a GitHub personal access token")
        }

        logger.lifecycle("Would publish rtx-remix-installer-$mcVersion-$loader artifacts to GitHub Release $modVersion")
        logger.lifecycle("Artifacts: build/libs/rtx-remix-installer-$mcVersion-$loader.jar")

        val exeFile = file("build/distributions/rtx-remix-installer-$mcVersion-$loader.exe")
        if (exeFile.exists()) {
            logger.lifecycle("build/distributions/rtx-remix-installer-$mcVersion-$loader.exe")
        }
    }

    // Actual GitHub release creation would use gh CLI or API
    // This is a placeholder implementation
    doLast {
        logger.lifecycle("publishRelease: Would create GitHub release with token authentication")
    }
}

// Integration with project properties
// Properties mcVersion and loader are consumed via project.findProperty() in tasks
// Validation is handled at root level in settings.gradle