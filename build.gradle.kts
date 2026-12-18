plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.sean"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-session-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    // A real PostgreSQL that runs inside the test JVM, so the tests need no Docker and no install.
    testImplementation("io.zonky.test:embedded-postgres:2.2.3")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
    }
}

tasks.test {
    useJUnitPlatform()
}

// ./gradlew devDatabase starts a local PostgreSQL for development, with no Docker and no install.
// The data is kept in .dev-db, so it survives restarts. Stop it with Ctrl+C.
tasks.register<JavaExec>("devDatabase") {
    group = "application"
    description = "Runs a local PostgreSQL for development. Port 5432, or pick one with -PdbPort=5433."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.sean.cryptoalerts.DevDatabaseKt")
    args(providers.gradleProperty("dbPort").orElse("5432").get())
}

// Build only the runnable Spring Boot jar, so the Dockerfile has exactly one jar to copy.
tasks.jar {
    enabled = false
}
