import groovy.json.JsonSlurper
import java.util.jar.JarFile
import me.modmuss50.mpp.PublishModTask
import net.ltgt.gradle.errorprone.errorprone

plugins {
    id("net.fabricmc.fabric-loom") version "1.17-SNAPSHOT"
    id("me.modmuss50.mod-publish-plugin") version "2.2.0"
    id("net.ltgt.errorprone")
    java
}

fun getProp(name: String): String =
    rootProject.findProperty(name) as? String ?: findProperty(name) as? String
    ?: error("Missing Gradle property: $name")

val releaseType = getProp("release_type")
val versionSuffix = if (releaseType == "release") "" else "-$releaseType"

group = getProp("maven_group")
version = "${getProp("mod_version")}$versionSuffix+${getProp("mc_version")}"

base {
    archivesName.set(getProp("mod_id"))
}

loom {
    log4jConfigs.from(rootProject.file("config/log4j-dev.xml"))

    runConfigs.all {
        ideConfigGenerated(true)
        runDir = "../../run"
    }
}

repositories {
    mavenCentral()
    exclusiveContent {
        forRepository {
            maven("https://maven.azureaaron.net/releases")
        }
        filter {
            includeGroup("net.azureaaron")
        }
    }
    maven("https://maven.fabricmc.net/")
    maven("https://repo.hypixel.net/repository/Hypixel/")
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
    maven("https://pkgs.dev.azure.com/djtheredstoner/DevAuth/_packaging/public/maven/v1")
    maven("https://maven.isxander.dev/releases")
    maven("https://maven.terraformersmc.com/")
    maven("https://jitpack.io")
}

fabricApi {
    configureDataGeneration {
        client = true
    }
}

val uiPreviewSourceSet = sourceSets.create("uiPreview") {
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().runtimeClasspath + sourceSets.main.get().output
}

configurations.named("uiPreviewAnnotationProcessor") {
    extendsFrom(configurations.annotationProcessor.get())
}

val uiPreviewFilter = providers.gradleProperty("uiPreview.filter").orElse("")
val uiPreviewScale = providers.gradleProperty("uiPreview.scale").orElse("2")
val uiPreviewWidth = providers.gradleProperty("uiPreview.width").orElse("1920")
val uiPreviewHeight = providers.gradleProperty("uiPreview.height").orElse("1080")
val uiPreviewOutputRoot = rootProject.file(
    providers.gradleProperty("uiPreview.output").orElse("build/ui-preview").get()
)
val uiPreviewOutput = uiPreviewOutputRoot.resolve(project.name)
val uiPreviewGameDir = layout.buildDirectory.dir("ui-preview/preview").get().asFile
val uiStorybookGameDir = layout.buildDirectory.dir("ui-preview/storybook").get().asFile

loom {
    mods {
        maybeCreate("btrbz").sourceSet(sourceSets.main.get())
        create("btrbz_ui_preview") {
            sourceSet(uiPreviewSourceSet)
        }
    }

    runs {
        register("uiPreview") {
            client()
            configName = "UI Preview"
            sourceSet.set("uiPreview")
            runDirectory.set(uiPreviewGameDir)
            generateRunConfig.set(false)
            systemProperties.putAll(
                mapOf(
                    "devauth.enabled" to "false",
                    "fabric.client.gametest" to "true",
                    "fabric.client.gametest.modid" to "btrbz_ui_preview",
                    "fabric.client.gametest.testModResourcesPath" to
                        rootProject.file("src/uiPreview/resources").absolutePath,
                    "uiPreview.filter" to uiPreviewFilter.get(),
                    "uiPreview.scale" to uiPreviewScale.get(),
                    "uiPreview.width" to uiPreviewWidth.get(),
                    "uiPreview.height" to uiPreviewHeight.get(),
                    "uiPreview.output" to uiPreviewOutput.absolutePath,
                    "uiPreview.version" to project.name
                )
            )
            programArguments.addAll("--width", uiPreviewWidth.get(), "--height", uiPreviewHeight.get())
        }

        register("uiStorybook") {
            client()
            configName = "UI Storybook"
            sourceSet.set("uiPreview")
            runDirectory.set(uiStorybookGameDir)
            generateRunConfig.set(true)
            systemProperties.putAll(
                mapOf(
                    "devauth.enabled" to "false",
                    "btrbz.uiStorybook" to "true"
                )
            )
            programArguments.addAll("--width", uiPreviewWidth.get(), "--height", uiPreviewHeight.get())
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${stonecutter.current.project}")
    implementation("net.fabricmc:fabric-loader:${getProp("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${getProp("fabric_version")}")

    implementation("net.hypixel:mod-api:1.0.2")
    runtimeOnly("maven.modrinth:hypixel-mod-api:1.0.2+build.1+mc26.1")

    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.junit.jupiter:junit-jupiter-api:5.10.0")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.0")
    testImplementation("org.junit.jupiter:junit-jupiter-params:5.10.0")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")

    implementation("net.hypixel:hypixel-api-core:4.4")
    include("net.hypixel:hypixel-api-core:4.4")

    implementation("org.apache.httpcomponents:httpclient:4.5.14")
    include("org.apache.httpcomponents:httpclient:4.5.14")
    include("org.apache.httpcomponents:httpcore:4.4.16")
    include("commons-logging:commons-logging:1.2")

    implementation("net.azureaaron:legacy-item-dfu:${getProp("legacy_item_dfu_version")}")
    include("net.azureaaron:legacy-item-dfu:${getProp("legacy_item_dfu_version")}")

    implementation("com.google.code.gson:gson:2.14.0")

    compileOnly("org.projectlombok:lombok:1.18.42")
    annotationProcessor("org.projectlombok:lombok:1.18.42")

    compileOnly("org.jspecify:jspecify:1.0.0")
    testCompileOnly("org.jspecify:jspecify:1.0.0")
    errorprone("com.google.errorprone:error_prone_core:2.46.0")
    errorprone("com.uber.nullaway:nullaway:0.12.14")

    runtimeOnly("me.djtheredstoner:DevAuth-fabric:1.2.1")

    implementation("dev.isxander:yet-another-config-lib:${getProp("yacl_version")}")

    compileOnly("com.terraformersmc:modmenu:${getProp("modmenu_version")}")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.release.set(25)
        options.compilerArgs.add("-Xlint:unchecked,rawtypes,cast,fallthrough,overrides,deprecation")
        options.errorprone {
            disableWarningsInGeneratedCode.set(true)
            excludedPaths.set(".*/mixin/.*")
            // Opinionated or Minecraft-incompatible style checks.
            disable(
                "ArrayRecordComponent",
                "EnumOrdinal",
                "ImmutableEnumChecker",
                "InlineFormatString",
                "MissingSummary",
                "SameNameButDifferent",
                "StringSplitter"
            )
            if (name.contains("Test")) {
                disable("NullAway")
            } else {
                error("NullAway", "UnusedVariable", "MissingOverride", "NullableOptional", "DefaultCharset")
                option("NullAway:OnlyNullMarked", "true")
                option("NullAway:JSpecifyMode", "true")
            }
        }
    }

    processResources {
        inputs.property("version", project.version)
        inputs.property("mc_version", stonecutter.current.version)

        filesMatching("fabric.mod.json") {
            expand(getProperties())
            expand(mutableMapOf("version" to project.version))
        }
    }

    test {
        useJUnitPlatform()
        dependsOn("generateLog4jConfig")
        inputs.files(loom.log4jConfigs)
        systemProperty("log4j.configurationFile", loom.log4jConfigs.files.joinToString(",") { it.absolutePath })
        workingDir(layout.buildDirectory.dir("test-run"))
        doFirst { workingDir.mkdirs() }
        testLogging {
            events("failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showStandardStreams = false
        }
    }
    check {
        dependsOn("compileUiPreviewJava")
    }

    named("runUiPreview") {
        group = "verification"
        description = "Renders UI preview stories to PNGs and a contact sheet."
        doFirst {
            uiPreviewGameDir.mkdirs()
            val optionsFile = uiPreviewGameDir.resolve("options.txt")
            optionsFile.writeText(
                """
                soundCategory_master:0.0
                soundCategory_music:0.0
                onboardAccessibility:false
                pauseOnLostFocus:false
                maxFps:60
                enableVsync:false
                """.trimIndent() + "\n"
            )
        }
    }

    named("runUiStorybook") {
        group = "application"
        description = "Launches the interactive BtrBz UI Storybook dev client."
        doFirst {
            uiStorybookGameDir.mkdirs()
            val optionsFile = uiStorybookGameDir.resolve("options.txt")
            if (!optionsFile.exists()) {
                optionsFile.writeText(
                    """
                    soundCategory_master:0.0
                    soundCategory_music:0.0
                    onboardAccessibility:false
                    pauseOnLostFocus:false
                    guiScale:2
                    fullscreen:true
                    """.trimIndent() + "\n"
                )
            }
        }
    }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    withSourcesJar()
}

publishMods {
    file = tasks.jar.get().archiveFile
    changelog = rootProject.file("CHANGELOG_LATEST.md").takeIf { it.exists() }?.readText()
        ?: "No changelog provided"

    type = when (releaseType) {
        "alpha" -> ALPHA
        "beta" -> BETA
        else -> STABLE
    }
    modLoaders.add("fabric")

    displayName =
        "BtrBz v${getProp("mod_version")}$versionSuffix for ${getProp("mc_version")}"
    version = "${getProp("mod_version")}$versionSuffix+${stonecutter.current.version}"

    github {
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        repository = getProp("github_repo")
        commitish = providers.environmentVariable("GITHUB_SHA").getOrElse("master")
    }

    modrinth {
        accessToken = providers.environmentVariable("MODRINTH_TOKEN")
        projectId = "IzWPcaNg"
        announcementTitle = getProp("mc_version")
        minecraftVersionRange {
            start.set(stonecutter.current.version)
            end.set(getProp("modrinth_minecraft_version_end"))
        }

        projectDescription = rootProject.file("README.md").readText()

        requires("fabric-api", "yacl", "hypixel-mod-api")
        optional("modmenu")
    }
}

tasks.register("validateRelease") {
    group = "verification"
    description = "Validates this target's release tag, publication version, and packaged metadata."

    val releaseTag = providers.gradleProperty("releaseTag")
    val artifactVersion = project.version.toString()
    val publicationVersion = publishMods.version
    val artifact = publishMods.file
    val target = project.path

    dependsOn(tasks.jar)
    inputs.property("releaseTag", releaseTag.orElse(""))
    inputs.property("artifactVersion", artifactVersion)
    inputs.property("publicationVersion", publicationVersion)
    inputs.file(artifact)

    doLast {
        val tag = releaseTag.orNull
        for (version in listOf(artifactVersion, publicationVersion.get())) {
            val expectedTag = "v${version.substringBefore('+')}"
            check(tag == expectedTag) {
                "$target: release tag '${tag ?: "<missing>"}' does not match version '$version'. " +
                    "Pass -PreleaseTag=$expectedTag."
            }
        }

        JarFile(artifact.get().asFile).use { jar ->
            val entry = jar.getJarEntry("fabric.mod.json")
                ?: error("$target: published JAR has no fabric.mod.json")
            val metadata = jar.getInputStream(entry).bufferedReader().use {
                JsonSlurper().parse(it) as Map<*, *>
            }
            check(metadata["version"] == artifactVersion) {
                "$target: packaged version '${metadata["version"]}' does not match '$artifactVersion'."
            }
        }

        logger.lifecycle("$target: validated $tag, artifact $artifactVersion, publication ${publicationVersion.get()}")
    }
}

tasks.withType<PublishModTask>().configureEach {
    dependsOn(rootProject.tasks.named("validateRelease"))
}
