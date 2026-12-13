import com.android.build.api.dsl.ApplicationExtension
import ryko.build.configureAndroid
import ryko.build.configureTest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

extensions.configure<ApplicationExtension>("android") {
    defaultConfig {
        targetSdk = AndroidConfig.TARGET_SDK
    }
    configureAndroid(this)
    configureTest()
}
