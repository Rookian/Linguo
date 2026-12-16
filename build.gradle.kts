buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.2.0")
        if (System.getenv("CORE_ONLY") == null) {
            classpath("com.android.tools.build:gradle:8.11.1")
            classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.2.0")
            classpath("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.2.0-2.0.2")
        }
    }
}
