plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.sponsorcheck"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // Web API and health endpoint
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // Database: plain SQL via JdbcClient (D18), schema via Flyway (D16)
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // Downloading the registers (RestClient)
    implementation("org.springframework.boot:spring-boot-starter-restclient")

    // Parsing the UK register CSV
    implementation("org.apache.commons:commons-csv:1.14.1")

    // Parsing the Dutch IND register, which is an HTML table (D35)
    implementation("org.jsoup:jsoup:1.24.1")

    // Reading the Irish permit statistics, which are Excel files (D37)
    implementation("org.apache.poi:poi-ooxml:6.0.0")
    // Streaming reader for the US files, which are too big to load into memory at once (D39)
    implementation("com.github.pjfanning:excel-streaming-reader:6.0.0")
    // Optional in that library, needed for its temp-file-backed shared strings
    implementation("com.github.pjfanning:poi-shared-strings:3.0.0")

    // Tests against a real Postgres in Docker (D17)
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-restclient-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // Pin the test JVM time zone. Some Windows setups report the legacy
    // "Asia/Calcutta" name, which the Postgres 17 image rejects on connect.
    systemProperty("user.timezone", "UTC")
}

// Only the runnable jar. Without this, Gradle also writes "-plain.jar" next to it,
// and the Dockerfile would have to pick the right one.
tasks.named<Jar>("jar") {
    enabled = false
}
