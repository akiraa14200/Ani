import com.android.build.api.dsl.LibraryExtension
import ryko.build.configureAndroid
import ryko.build.configureTest

plugins {
    id("com.android.library")
}

extensions.configure<LibraryExtension>("android") {
    configureAndroid(this)
    configureTest()
}
