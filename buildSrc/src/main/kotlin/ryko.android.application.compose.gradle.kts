import com.android.build.api.dsl.ApplicationExtension
import ryko.build.configureCompose

plugins {
    id("com.android.application")
}

extensions.configure<ApplicationExtension>("android") {
    configureCompose(this)
}
