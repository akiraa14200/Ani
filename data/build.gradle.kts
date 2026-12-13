plugins {
    kotlin("multiplatform")
    alias(androidx.plugins.android.multiplatform.library)
    alias(kotlinx.plugins.serialization)
    alias(libs.plugins.sqldelight)
}

kotlin {
    android {
        namespace = "ryko.data"
        compileSdk = AndroidConfig.COMPILE_SDK
        minSdk = AndroidConfig.MIN_SDK
    }
    sourceSets {
        val commonMain by getting {
            dependencies {
                api(projects.domain)
                api(libs.bundles.db)
            }
        }
        val androidMain by getting {
            dependencies {
                api(libs.bundles.db.android)
                implementation(projects.source.api)
            }
        }
    }
}


sqldelight {
    databases {
        create("Database") {
            packageName.set("ryko.data")
            dialect(libs.sqldelight.dialects.sql)
            schemaOutputDirectory.set(project.file("./src/commonMain/sqldelight"))
        }
    }
}
