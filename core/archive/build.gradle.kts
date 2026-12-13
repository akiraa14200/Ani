plugins {
    id("ryko.android.library.kotlin")
    alias(kotlinx.plugins.serialization)
}

android {
    namespace = "ryko.core.archive"
}

dependencies {
    implementation(libs.jsoup)
    implementation(libs.libarchive)
    implementation(libs.unifile)
}
