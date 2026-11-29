// PC에서 펫 엔진을 돌려 모션 미리보기(PNG 프레임)를 만들고, Claude 요청 모양을 점검하는 작은 도구예요.
//   미리보기:  ./gradlew :tools:preview:run --args="출력폴더"
//   요청 점검: ./gradlew :tools:preview:apiCheck
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    jvmToolchain(21)
    sourceSets["main"].kotlin.srcDir("../../app/src/main/java/com/loosehands/pet/engine")
    sourceSets["main"].kotlin.srcDir("../../app/src/main/java/com/loosehands/pet/brain")
}

dependencies {
    implementation("com.anthropic:anthropic-java:3.14.0")
}

application {
    mainClass.set("PreviewKt")
}

tasks.register<JavaExec>("apiCheck") {
    group = "verification"
    mainClass.set("ApiCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("resizeCheck") {
    group = "verification"
    mainClass.set("ResizeCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("sizeStats") {
    group = "verification"
    mainClass.set("SizeStatsKt")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("jumpCheck") {
    group = "verification"
    mainClass.set("JumpCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}
