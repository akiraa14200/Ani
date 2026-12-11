import ryko.build.configureAndroid
import ryko.build.configureTest

plugins {
    id("com.android.library")
}

android {
    configureAndroid(this)
    configureTest()
}
