import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import ryko.build.generatedBuildDir

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    alias(libs.plugins.moko)
}

kotlin {
    android {
        namespace = "ryko.i18n"
        compileSdk = AndroidConfig.COMPILE_SDK
        minSdk = AndroidConfig.MIN_SDK
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
        androidResources {
            enable = true
        }
    }
//    iosX64()
//    iosArm64()
//    iosSimulatorArm64()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                api(libs.moko.resources)
                api(libs.moko.resources.compose)
            }
        }
        androidMain {
        }
//        iosMain {
//        }
    }
}

val generatedAndroidResourceDir = generatedBuildDir.resolve("android/res")

// Keep Moko's shared resource inputs and generated locale resources in the
// single Android-KMP variant. AGP 9 uses the variant source API instead of
// the legacy Android sourceSets DSL.
androidComponents {
    onVariants {
        it.sources.res?.addStaticSourceDirectory("src/commonMain/resources")
        it.sources.res?.addStaticSourceDirectory(generatedAndroidResourceDir.absolutePath)
    }
}

multiplatformResources {
    resourcesPackage.set("ryko.i18n")
}

val localesConfigTask = project.registerLocalesConfigTask(generatedAndroidResourceDir)

// Android-KMP does not create the legacy Android 'preBuild' task.
// Make resource processing depend on locale-config generation instead.
tasks.configureEach {
    if (name.contains("Resources", ignoreCase = true)) {
        dependsOn(localesConfigTask)
    }
}

tasks.withType<KotlinCompile> {
    compilerOptions.freeCompilerArgs.addAll(
        "-Xexpect-actual-classes",
    )
}
