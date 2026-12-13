import com.android.build.api.dsl.LibraryExtension
import ryko.build.configureCompose

plugins {
    id("com.android.library")
}

extensions.configure<LibraryExtension>("android") {
    configureCompose(this)
}
