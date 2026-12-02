import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 서명 키는 저장소에 두지 않는다.
// 로컬 빌드: 프로젝트 루트의 keystore.properties, CI: 환경변수(JIMI_KEYSTORE_*).
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun secret(key: String, envName: String): String? =
    (ksProps.getProperty(key) ?: System.getenv(envName))?.takeIf { it.isNotBlank() }

val ksFile = secret("storeFile", "JIMI_KEYSTORE_FILE")?.let { rootProject.file(it) }
val ksPassword = secret("storePassword", "JIMI_KEYSTORE_PASSWORD")
val ksAlias = secret("keyAlias", "JIMI_KEY_ALIAS") ?: "jimigallery"
val ksKeyPassword = secret("keyPassword", "JIMI_KEY_PASSWORD") ?: ksPassword

android {
    namespace = "com.kimdongyun.jimigallery"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kimdongyun.jimigallery"
        minSdk = 26
        targetSdk = 34
        versionCode = 14
        versionName = "2.2.4"
    }

    signingConfigs {
        if (ksFile != null && ksFile.exists() && ksPassword != null) {
            create("release") {
                storeFile = ksFile
                storePassword = ksPassword
                keyAlias = ksAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric 테스트는 클래스마다 화면·스레드를 새로 만든다. 스레드/프로세스 수가
            // 제한된 환경(작업 샌드박스)에서도 안정적으로 돌도록 클래스마다 JVM 을 새로 띄운다.
            it.forkEvery = 1
            // 스레드 수가 적은 기기·샌드박스에서 "unable to create native thread" 로 깨지지 않게
            // 테스트 JVM 의 스레드 풀·스택을 줄인다(v2.2.2).
            it.maxHeapSize = "800m"
            it.jvmArgs("-Xss512k", "-XX:ActiveProcessorCount=1")
            // user.home 이 비정상인 환경에서도 Robolectric 캐시를 만들 수 있게 한다.
            it.systemProperty("user.home", it.project.layout.buildDirectory.asFile.get().absolutePath)
            val jarDir = System.getenv("ROBOLECTRIC_JAR_DIR")
            if (!jarDir.isNullOrBlank()) {
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", jarDir)
            } else {
                it.filter { excludeTestsMatching("*UiSmokeTest") }
                it.filter { excludeTestsMatching("*JimiProgressUiTest") }
            }
        }
    }
    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }
}

dependencies {
    // 표준 뒤로가기(OnBackPressedDispatcher)를 쓰기 위해 ComponentActivity 를 쓴다.
    implementation("androidx.activity:activity:1.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("androidx.test:core:1.5.0")
}
