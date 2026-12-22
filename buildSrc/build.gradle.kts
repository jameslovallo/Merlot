plugins {
  `java-library`
}

repositories {
  mavenCentral()
}

dependencies {
  implementation(gradleApi())
  implementation(localGroovy())
  implementation("org.apache.commons:commons-compress:1.27.1")
  implementation("org.tukaani:xz:1.10")
  implementation("com.github.luben:zstd-jni:1.5.7-4")
}

java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}
