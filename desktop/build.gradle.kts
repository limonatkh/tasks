import java.awt.BasicStroke
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.QuadCurve2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import java.awt.Color as AwtColor
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Windows app. It compiles the shared logic and the shared theme/drawings from ../shared as its own sources
// (like the phone does), and packs the phone's seed files and fonts as resources.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// firebase.properties (project id and the app's public web key) is made from android/google-services.json, which is
// not in git; CI writes it from the GOOGLE_SERVICES_JSON secret. Without it the app works but cannot sync.
val firebaseProps by tasks.registering {
    val src = rootProject.file("android/google-services.json")
    val out = layout.buildDirectory.dir("generated/firebase")
    inputs.property("config", providers.provider { if (src.exists()) src.readText() else "" })
    outputs.dir(out)
    doLast {
        val text = if (src.exists()) src.readText() else ""
        fun pick(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1) ?: ""
        val dir = out.get().asFile.apply { mkdirs() }
        File(dir, "firebase.properties").writeText("apiKey=${pick("current_key")}\nprojectId=${pick("project_id")}\n")
    }
}

sourceSets {
    main {
        resources.srcDir(files(layout.buildDirectory.dir("generated/firebase")).builtBy(firebaseProps))
        kotlin.srcDir("../shared/src/main/kotlin")
        kotlin.srcDir("../shared/src/compose/kotlin")
        resources.srcDir("../android/src/main/assets")
        resources.srcDir("../android/src/main/res/font")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("androidx.room:room-common:2.6.1")
    implementation("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
}

compose.desktop {
    application {
        mainClass = "com.imad.planner.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            // Arabic day and month names (without this module the installed app shows English dates).
            modules("jdk.localedata")
            packageName = "SmartLifePlanner"
            packageVersion = "1.3.1"
            description = "رحلة اليوم"
            vendor = "Smart Life Planner"
            windows {
                // Keeps installs of later versions as updates of this one.
                upgradeUuid = "6f1c2b7e-3d4a-4f5e-9b8c-1a2d3e4f5a6b"
                menu = true
                shortcut = true
                perUserInstall = true
                menuGroup = "رحلة اليوم"
            }
        }
    }
}

// Pictures of every screen, drawn without a window (Shots.kt), for checking in CI: desktop/build/shots/*.png
tasks.register<JavaExec>("shots") {
    group = "verification"
    mainClass.set("com.imad.planner.ShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.buildDirectory.dir("shots").get().asFile.absolutePath)
}

// The app's icon: «نور» on the sky-blue tile, drawn here with the same shapes as the phone's launcher icon
// (DESIGN.md: 200×200 box, the lantern's 160×180 body at (20, 10)). Makes icon.png (window) and app.ico (installer).
val appIcon by tasks.registering {
    val dir = layout.buildDirectory.dir("generated/icon")
    outputs.dir(dir)
    doLast {
        System.setProperty("headless", "true")
        fun draw(size: Int): BufferedImage {
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.scale(size / 200.0, size / 200.0)
            g.color = AwtColor(0x2F56D9); g.fill(RoundRectangle2D.Double(0.0, 0.0, 200.0, 200.0, 56.0, 56.0))
            g.translate(20.0, 12.0)
            val ink = AwtColor(0x1C2340)
            g.stroke = BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            fun shape(s: Shape, fill: Int) { g.color = AwtColor(fill); g.fill(s); g.color = ink; g.draw(s) }
            val cap = Path2D.Double().apply { moveTo(56.0, 40.0); lineTo(104.0, 40.0); lineTo(96.0, 24.0); lineTo(64.0, 24.0); closePath() }
            shape(cap, 0xFFB020)
            shape(RoundRectangle2D.Double(34.0, 40.0, 92.0, 114.0, 60.0, 60.0), 0xFF8A3D)
            shape(RoundRectangle2D.Double(50.0, 58.0, 60.0, 72.0, 44.0, 44.0), 0xFFE08A)
            g.color = ink
            g.fill(Ellipse2D.Double(62.0, 84.0, 12.0, 16.0)); g.fill(Ellipse2D.Double(86.0, 84.0, 12.0, 16.0))
            g.draw(QuadCurve2D.Double(70.0, 106.0, 80.0, 118.0, 90.0, 106.0))
            shape(RoundRectangle2D.Double(46.0, 152.0, 68.0, 16.0, 16.0, 16.0), 0xFFB020)
            g.dispose()
            return img
        }
        val out = dir.get().asFile.apply { mkdirs() }
        File(out, "res").mkdirs()
        ImageIO.write(draw(256), "png", File(out, "res/icon.png"))
        // A Windows .ico holding one 256×256 PNG.
        val png = ByteArrayOutputStream().also { ImageIO.write(draw(256), "png", it) }.toByteArray()
        val ico = ByteBuffer.allocate(22 + png.size).order(ByteOrder.LITTLE_ENDIAN)
        ico.putShort(0).putShort(1).putShort(1)
        ico.put(0).put(0).put(0).put(0).putShort(1).putShort(32).putInt(png.size).putInt(22)
        ico.put(png)
        File(out, "app.ico").writeBytes(ico.array())
    }
}
sourceSets.main { resources.srcDir(files(layout.buildDirectory.dir("generated/icon/res")).builtBy(appIcon)) }
compose.desktop.application.nativeDistributions.windows.iconFile.set(layout.buildDirectory.file("generated/icon/app.ico"))
tasks.matching { it.name.startsWith("package") || it.name.startsWith("createDistributable") }.configureEach { dependsOn(appIcon) }
