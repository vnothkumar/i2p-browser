plugins {
    kotlin("jvm") version "2.0.21"
}

repositories {
    mavenCentral()
}

sourceSets {
    main {
        kotlin {
            srcDir("../patches")
            include("I2pPolicy.kt", "LocalHtmlPages.kt")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(17)
}
