import android.databinding.tool.ext.capitalizeUS
import com.github.kr328.golang.GolangBuildTask
import com.github.kr328.golang.GolangPlugin
import java.io.ByteArrayOutputStream

plugins {
    kotlin("android")
    id("com.android.library")
    id("kotlinx-serialization")
    id("golang-android")
}

val golangSource = file("src/main/golang/native")

val prepareClaudeRouteCore by tasks.registering {
    val mihomo = file("src/foss/golang/clash")
    val auditPatch = file("claude-route-mihomo.patch")
    inputs.file(auditPatch)

    doLast {
        val alreadyApplied = project.exec {
            workingDir(mihomo)
            commandLine("git", "apply", "--reverse", "--check", auditPatch.absolutePath)
            isIgnoreExitValue = true
            errorOutput = ByteArrayOutputStream()
        }.exitValue == 0
        if (!alreadyApplied) {
            project.exec {
                workingDir(mihomo)
                commandLine("git", "apply", auditPatch.absolutePath)
            }
        }
    }
}

golang {
    sourceSets {
        create("alpha") {
            tags.set(listOf("foss","with_gvisor","cmfa"))
            srcDir.set(file("src/foss/golang"))
        }
        create("meta") {
            tags.set(listOf("foss","with_gvisor","cmfa"))
            srcDir.set(file("src/foss/golang"))
        }
        all {
            fileName.set("libclash.so")
            packageName.set("cfa/native")
        }
    }
}

android {
    productFlavors {
        all {
            externalNativeBuild {
                cmake {
                    arguments("-DGO_SOURCE:STRING=${golangSource}")
                    arguments("-DGO_OUTPUT:STRING=${GolangPlugin.outputDirOf(project, null, null)}")
                    arguments("-DFLAVOR_NAME:STRING=$name")
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
}

dependencies {
    implementation(project(":common"))

    implementation(libs.androidx.core)
    implementation(libs.kotlin.coroutine)
    implementation(libs.kotlin.serialization.json)
}

afterEvaluate {
    tasks.withType(GolangBuildTask::class.java).forEach {
        it.dependsOn(prepareClaudeRouteCore)
        it.inputs.file(file("claude-route-mihomo.patch"))
        it.inputs.dir(golangSource)
        if (System.getProperty("os.name").startsWith("Windows")) {
            val compiler = file(it.environment.getValue("CC"))
            val target = compiler.name.removeSuffix("-clang")
            val clang = compiler.resolveSibling("clang.exe")
            it.environment("CC", "\"$clang\" --target=$target")
        }
    }
}

val abis = listOf("arm64-v8a" to "Arm64V8a", "armeabi-v7a" to "ArmeabiV7a", "x86" to "X86", "x86_64" to "X8664")

androidComponents.onVariants { variant ->
    val cmakeName = if (variant.buildType == "debug") "Debug" else "RelWithDebInfo"

    abis.forEach { (abi, goAbi) ->
        tasks.configureEach {
            if (name.startsWith("buildCMake$cmakeName[$abi]")) {
                dependsOn("externalGolangBuild${variant.name.capitalizeUS()}$goAbi")
                println("Set up dependency: $name -> externalGolangBuild${variant.name.capitalizeUS()}$goAbi")
            }
        }
    }
}
