import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

abstract class WriteRobolectricDepsTask : DefaultTask() {
    @get:InputFiles
    @get:Classpath
    abstract val sdkJars: ConfigurableFileCollection

    @get:Input
    abstract val artifactPaths: MapProperty<String, String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun write() {
        val out = outputFile.get().asFile
        out.parentFile.mkdirs()
        // Escape ':' in Maven coordinates for java.util.Properties keys; '/' works on both Windows and Linux.
        val body = artifactPaths.get().toSortedMap().entries.joinToString("\n", postfix = "\n") { (coord, path) ->
            "${coord.replace(":", "\\:")}=$path"
        }
        out.writeText(body, Charsets.UTF_8)
    }
}

abstract class RobolectricDepsArgProvider : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val depsFile: RegularFileProperty

    override fun asArguments(): List<String> =
        listOf("-Drobolectric-deps.properties=${depsFile.get().asFile.absolutePath}")
}

val robolectricSdkArtifacts = listOf(
    "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7",
    "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7",
)

// One non-transitive configuration per version so Gradle resolves both SDK 34 and SDK 35 instead
// of collapsing same-coordinate dependencies to the highest version.
val robolectricSdkConfigs = robolectricSdkArtifacts.mapIndexed { index, coord ->
    configurations.create("robolectricSdk$index") {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
    }.also { dependencies.add(it.name, coord) }
}

val prepareRobolectricDeps = tasks.register<WriteRobolectricDepsTask>("prepareRobolectricDeps") {
    robolectricSdkConfigs.forEach { cfg ->
        sdkJars.from(cfg)
        artifactPaths.putAll(
            cfg.incoming.artifacts.resolvedArtifacts.map { artifacts ->
                artifacts.associate { artifact ->
                    val id = artifact.id.componentIdentifier as ModuleComponentIdentifier
                    "${id.group}:${id.module}:${id.version}" to artifact.file.invariantSeparatorsPath
                }
            }
        )
    }
    outputFile.set(layout.buildDirectory.file("robolectric/robolectric-deps.properties"))
}

val robolectricDepsFile = prepareRobolectricDeps.flatMap { it.outputFile }

subprojects {
    pluginManager.withPlugin("com.android.base") {
        tasks.withType<Test>().configureEach {
            dependsOn(prepareRobolectricDeps)
            jvmArgumentProviders.add(
                objects.newInstance(RobolectricDepsArgProvider::class.java).apply {
                    depsFile.set(robolectricDepsFile)
                }
            )
        }
    }
}