// jpa/build.gradle.kts
plugins {
    java
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "lab"
version = "0.0.1"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // JDBC 실행(배치 포함)을 세는 프록시. 시간이 아니라 "몇 번 보냈나"를 결정적으로 센다
    implementation("net.ttddyy:datasource-proxy:1.10.1")
    // DTO 프로젝션 실측(S6). jakarta 분류자가 Hibernate 6(jakarta.persistence)용이다
    implementation("com.querydsl:querydsl-jpa:5.1.0:jakarta")
    // Q클래스(QOrder 등)를 컴파일 때 만든다. 생성 위치: build/generated/sources/annotationProcessor
    annotationProcessor("com.querydsl:querydsl-apt:5.1.0:jakarta")
    annotationProcessor("jakarta.persistence:jakarta.persistence-api")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // 시나리오별 [04] 요약 줄을 콘솔에서 보이게 한다
    testLogging { events("passed", "failed"); showStandardStreams = true }
}
