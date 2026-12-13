import com.android.build.api.dsl.ApplicationExtension
import ryko.build.configureAndroid
import ryko.build.configureTest

plugins {
    id("com.android.application")
}

extensions.configure<ApplicationExtension>("android") {
    configureAndroid(this)
    configureTest()
}
