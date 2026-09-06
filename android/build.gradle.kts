// AGP 9 has built-in Kotlin support, so the Kotlin Android plugin is not
// applied here — doing so clashes over the `kotlin` extension.
plugins {
    id("com.android.application") version "9.3.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
