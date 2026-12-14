plugins {
    kotlin("jvm")
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("ar.instinct.preview.PreviewMainKt")
}

dependencies {
    implementation(project(":core"))
}
