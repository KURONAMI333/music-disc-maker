plugins {
    id("java-library")
    id("net.neoforged.moddev") version "2.0.142"
}

group = "com.kuronami.musicdiscmaker"
version = "${rootProject.property("version")}+${stonecutter.current.version}"

// MC 26.1 以降は Java 25、それ未満は Java 21。
val requiredJava: JavaVersion = when {
    stonecutter.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    else -> JavaVersion.VERSION_21
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
}

neoForge {
    if (stonecutter.current.version == "26.3") {
        // 26.3 の NeoForge userdev AT は HolderSet$1.contents を public にする指定を持つが、
        // NFRT/JST 2.0.10 が再生成した匿名クラス側は protected のままになり、Minecraft 再コンパイルが失敗する。
        // ModDevGradle 2.0.124+ の公式経路で再コンパイルだけを省き、配布の patched class を使う。
        enable {
            neoFormVersion = stonecutter.properties["deps.neoform"]
            setDisableRecompilation(true)
        }
    } else {
        neoFormVersion = stonecutter.properties["deps.neoform"]
    }
    val at = file("src/main/resources/META-INF/accesstransformer.cfg")
    if (at.exists()) accessTransformers.from(at.absolutePath)
}

val jeiVersion = when (stonecutter.current.version) {
    "1.21.1" -> "19.70.0.469"
    "1.21.4" -> "20.0.0.4"
    "1.21.11" -> "27.54.0.116"
    "26.1.2" -> "29.53.0.115"
    "26.2" -> "30.48.0.244"
    "26.3" -> "31.17.0.108"
    "26.4" -> "32.5.0.16"
    else -> error("Unsupported JEI version: ${stonecutter.current.version}")
}

repositories {
    mavenCentral()
    maven("https://maven.blamejared.com") {
        content { includeGroup("mezz.jei") }
    }
    // 26.4 の minecraft-dependencies は Mojang 専用の lwjgl モジュール (spvc/vma/vulkan) を引く。
    // test runtime の configuration には MDG の Mojang repo 自動追加が効かないので、26.4 だけ明示する。
    if (stonecutter.current.version == "26.4") {
        maven("https://libraries.minecraft.net") {
            content { includeGroup("org.lwjgl") }
        }
    }
}

dependencies {
    compileOnly("org.spongepowered:mixin:0.8.5")
    compileOnly("io.github.llamalad7:mixinextras-common:0.3.5")
    annotationProcessor("io.github.llamalad7:mixinextras-common:0.3.5")
    compileOnly("mezz.jei:jei-${stonecutter.current.version}-common-api:$jeiVersion") { isTransitive = false }
}

tasks.register("printJavaVersion") {
    doLast {
        println("### node=${stonecutter.current.project} requiredJava=$requiredJava toolchain=${java.toolchain.languageVersion.get()}")
        println("### javaSrcDirs=${sourceSets.main.get().java.srcDirs}")
        println("### resSrcDirs=${sourceSets.main.get().resources.srcDirs}")
    }
}

// ─── JUnit 層 ───────────────────────────────────────────────────────────
// 依存展開の入口 (JarFolders) は loader API を触らないので headless で回る。
// 「content root が jar ファイルそのもの」という production 限定の状況を
// ここで固定する (dev は展開済みディレクトリなので実機まで踏めない)。
dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // DependencyManager は slf4j でログを出す。MC の classpath は test runtime に
    // 来ないので、headless で回すぶんだけ自前で持たせる (production jar には無影響)。
    testRuntimeOnly("org.slf4j:slf4j-simple:2.0.17")
}

tasks.named<JavaCompile>("compileTestJava") {
    classpath += sourceSets.main.get().compileClasspath
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    // 一部のテスト (FiniteStreamResumeTest 等) は MC の型をクラスとして読む。compile 時の classpath を足す。
    classpath += sourceSets.main.get().compileClasspath
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Active-node resources list the version overlay before shared resources.
// Preserve the 26.2 mixin override, as loader processResources already does.
tasks.named<ProcessResources>("processResources") {
    filesMatching("music_disc_maker.mixins.json") {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
}
