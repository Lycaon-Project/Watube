// ============================================================================
// Where Watube Extrato, the extractor, comes from.
//
// 1. The commit pinned in libs.versions.toml, built by JitPack and compared with the SHA-256 kept
//    in verification-metadata.xml: the normal case.
// 2. Otherwise (JitPack could not build that commit, or serves something else than the known
//    files), the local checkout named in local.properties, which is never committed:
//        watube.extractor.dir=../../WatubeExtrato
//    Add watube.extractor.force=true to always use it, to work on both projects at once.
//
// ExtratoUbdater.bat, at the root of the project, changes the pinned commit.
// ============================================================================

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.TimeUnit

// file() would start from this script's folder
val root: File = settings.rootDir

val extractorPin = root.resolve("gradle/libs.versions.toml").readLines().withIndex().firstNotNullOf { (index, line) ->
    Regex("^newpipeextractor = \"([0-9a-f]{40})\"").find(line)?.let { index + 1 to it.groupValues[1] }
}
val (pinLine, pinnedCommit) = extractorPin

/** Prints [message] as a warning that Android Studio links to the line of the pinned commit. */
fun warnAtPin(message: String) =
    logger.warn("w: ${root.resolve("gradle/libs.versions.toml").toURI().toString().replace("file:/", "file:///")}:$pinLine:1 $message")

/** The last commit of the extractor branch on GitHub, or "" when it could not be read. */
abstract class LatestCommit : ValueSource<String, LatestCommit.Parameters> {
    interface Parameters : ValueSourceParameters {
        val pinned: Property<String>
        val cache: RegularFileProperty
    }

    override fun obtain(): String {
        // up to date: asked again at most every 10 minutes, not at every build
        val cache = parameters.cache.get().asFile
        val recent = System.currentTimeMillis() - cache.lastModified() < TimeUnit.MINUTES.toMillis(10)
        if (recent && cache.readText() == parameters.pinned.get()) return parameters.pinned.get()

        val commit = try {
            // the list of branches that `git fetch` reads: no account, no API quota
            val url = "https://github.com/Lycaon-Project/WatubeExtrato.git/info/refs?service=git-upload-pack"
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            val branches = connection.inputStream.use { it.readBytes().decodeToString() }
            Regex("([0-9a-f]{40}) refs/heads/kotlin_Extrato\n").find(branches)?.groupValues?.get(1).orEmpty()
        } catch (_: IOException) {
            ""
        }
        cache.parentFile.mkdirs()
        cache.writeText(commit)
        return commit
    }
}

/** Why the files of the pinned commit cannot be used, or "" when JitPack serves the known ones. */
abstract class JitPackProblem : ValueSource<String, JitPackProblem.Parameters> {
    interface Parameters : ValueSourceParameters {
        val commit: Property<String>
        val checksums: MapProperty<String, String>
        val gradleCache: DirectoryProperty
        val verified: RegularFileProperty
    }

    override fun obtain(): String {
        val checksums = parameters.checksums.get()
        if (checksums.isEmpty()) return "its SHA-256 is not in gradle/verification-metadata.xml"
        val commit = parameters.commit.get()
        val verified = parameters.verified.get().asFile
        if (verified.isFile && verified.readText() == checksums.toString()) return ""

        checksums.forEach { (name, expected) ->
            val bytes = try {
                cached(commit, name) ?: download(commit, name)
            } catch (e: IOException) {
                return "JitPack does not serve it (${e.javaClass.simpleName})"
            }
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
            if (actual != expected) return "JitPack serves another $name than the known one"
        }
        verified.parentFile.mkdirs()
        verified.writeText(checksums.toString())
        return ""
    }

    private fun cached(commit: String, name: String): ByteArray? =
        parameters.gradleCache.get().asFile.resolve(commit).walk().firstOrNull { it.name == name }?.readBytes()

    private fun download(commit: String, name: String): ByteArray {
        val url = "https://jitpack.io/com/github/Lycaon-Project/WatubeExtrato/$commit/$name"
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        // a commit that JitPack has not built yet answers once built: not waited for here
        connection.readTimeout = 15_000
        return connection.inputStream.use { it.readBytes() }
    }
}

val offline = gradle.startParameter.isOffline
val stateDir = root.resolve(".gradle/watube-extractor")

if (!offline && System.getenv("CI") == null) {
    val latestCommit = providers.of(LatestCommit::class) {
        parameters.pinned.set(pinnedCommit)
        parameters.cache.set(stateDir.resolve("latest-commit"))
    }.get()
    if (latestCommit.isNotEmpty() && latestCommit != pinnedCommit) {
        warnAtPin(
            "Watube Extrato: update available. Pinned commit $pinnedCommit, latest commit $latestCommit. " +
                "Run ExtratoUbdater.bat to apply it."
        )
    }
}

val localProperties = Properties().apply {
    val file = root.resolve("local.properties")
    if (file.isFile) file.reader().use { load(it) }
}

localProperties.getProperty("watube.extractor.dir")?.takeIf { it.isNotBlank() }?.let { dir ->
    val component = root.resolve("gradle/verification-metadata.xml").readText()
        .substringAfter("version=\"$pinnedCommit\"", "").substringBefore("</component>")
    val problem = if (localProperties.getProperty("watube.extractor.force").toBoolean()) {
        "watube.extractor.force is set"
    } else {
        providers.of(JitPackProblem::class) {
            parameters.commit.set(pinnedCommit)
            parameters.checksums.set(
                Regex("<artifact name=\"([^\"]+)\">\\s*<sha256 value=\"([0-9a-f]{64})\"").findAll(component)
                    .associate { it.groupValues[1] to it.groupValues[2] }
            )
            parameters.gradleCache.set(
                gradle.gradleUserHomeDir
                    .resolve("caches/modules-2/files-2.1/com.github.Lycaon-Project/WatubeExtrato")
            )
            parameters.verified.set(stateDir.resolve("verified-$pinnedCommit"))
        }.get()
    }
    if (problem.isNotEmpty()) {
        val checkout = root.resolve(dir).normalize()
        require(checkout.resolve("settings.gradle.kts").isFile) {
            "The extractor commit $pinnedCommit cannot be used ($problem), and watube.extractor.dir " +
                "does not point to a WatubeExtrato checkout: $checkout"
        }
        // what the app is then built from: the pinned commit, or something else
        fun git(vararg arguments: String) = providers.exec {
            commandLine("git", "-C", checkout.path, *arguments)
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
        val state = runCatching {
            git("rev-parse", "HEAD").ifEmpty { "an unknown commit" } +
                if (git("status", "--porcelain").isEmpty()) "" else " with uncommitted changes"
        }.getOrDefault("an unknown commit")
        warnAtPin(
            "Watube Extrato: built from the local checkout $checkout, at $state, " +
                "instead of the pinned $pinnedCommit: $problem."
        )
        includeBuild(checkout) {
            dependencySubstitution {
                substitute(module("com.github.Lycaon-Project:WatubeExtrato")).using(project(":extractor"))
            }
        }
    }
}
