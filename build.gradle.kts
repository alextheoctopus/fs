plugins {
    kotlin("jvm") version "2.1.10"
    application
    id("com.google.protobuf") version "0.9.4"
    id("me.champeau.jmh") version "0.7.2"
}

group = "com.itmo.proto"
version = "Speed-test"

repositories {
    mavenCentral()
}

val grpcVersion = "1.69.0"
val grpcKotlinVersion = "1.4.1"
val protobufVersion = "3.25.5"
val jmhVersion = "1.37"

dependencies {
    implementation(kotlin("stdlib"))

    implementation("io.grpc:grpc-netty-shaded:$grpcVersion")
    implementation("io.grpc:grpc-protobuf:$grpcVersion")
    implementation("io.grpc:grpc-stub:$grpcVersion")
    implementation("io.grpc:grpc-kotlin-stub:$grpcKotlinVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    implementation("com.google.protobuf:protobuf-kotlin:$protobufVersion")
    implementation("org.lz4:lz4-java:1.8.0") //xxHash64

    compileOnly("org.apache.tomcat:annotations-api:6.0.53")

    implementation("redis.clients:jedis:5.1.0")

    testImplementation(kotlin("test"))

    jmh("org.openjdk.jmh:jmh-core:$jmhVersion")
    jmhAnnotationProcessor("org.openjdk.jmh:jmh-generator-annprocess:$jmhVersion")
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:$protobufVersion"
    }
    plugins {
        create("grpc") {
            artifact = "io.grpc:protoc-gen-grpc-java:$grpcVersion"
        }
        create("grpckt") {
            artifact = "io.grpc:protoc-gen-grpc-kotlin:$grpcKotlinVersion:jdk8@jar"
        }
    }
    generateProtoTasks {
        all().configureEach {
            plugins {
                maybeCreate("grpc")
                maybeCreate("grpckt")
            }
        }
    }
}

application {
    mainClass = "com.itmo.MainKt"
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}

jmh {
    resultFormat.set("JSON")
}

tasks.register<JavaExec>("storageBench") {
    group = "benchmark"
    mainClass.set("com.itmo.benchmark.StorageBenchmark")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("fullGetBench") {
    group = "benchmark"
    mainClass.set("com.itmo.benchmark.FullGetBenchmark")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("featureStoreServer") {
    group = "application"
    mainClass.set("com.itmo.featurestore.FeatureStoreServerKt")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("clientService") {
    group = "application"
    mainClass.set("com.itmo.client.ClientServiceKt")
    classpath = sourceSets["main"].runtimeClasspath
}

jmh {
    resultFormat.set("JSON")
    includes.set(listOf(".*BuildGetResponseBenchmark.*"))
}