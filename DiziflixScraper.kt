// ═══════════════════════════════════════════════════════
// Diziflix — Kotlin Scraper + Firebase Firestore
// ═══════════════════════════════════════════════════════
// Gradle dependencies (build.gradle.kts):
//   implementation("com.squareup.okhttp3:okhttp:4.12.0")
//   implementation("org.jsoup:jsoup:1.17.2")
//   implementation("com.google.firebase:firebase-admin:9.2.0")
//   implementation("com.google.code.gson:gson:2.10.1")
// ═══════════════════════════════════════════════════════

package com.diziflix.scraper

import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.firestore.Firestore
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.cloud.FirestoreClient
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Headers
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

// ── DATA SINIFLAR (Firestore Schema) ──

data class CastMember(
    val name: String  = "",
    val role: String  = "",
    val image: String = ""
)

data class Film(
    val id:          String          = "",
    val title:       String          = "",
    val originalTitle: String        = "",
    val posterUrl:   String          = "",
    val categories:  List<String>    = emptyList(),
    val imdbRating:  String          = "",
    val videoUrl:    String          = "",   // iframe embed linki
    val trailerUrl:  String          = "",   // YouTube embed linki
    val cast:        List<Map<String,String>> = emptyList(),
    val year:        String          = "",
    val duration:    String          = "",
    val description: String          = "",
    val director:    String          = "",
    val country:     String          = "",
    val language:    String          = "",
    val sourceUrl:   String          = "",
    val quality:     String          = "",   // "4K", "1080p", "HD"
    val createdAt:   Long            = System.currentTimeMillis(),
    val updatedAt:   Long            = System.currentTimeMillis()
)

// ── HTTP CLIENT ──

val client = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .build()

val HEADERS = Headers.Builder()
    .add("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124 Safari/537.36")
    .add("Accept", "text/html,application/xhtml+xml")
    .add("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
    .add("Referer", "https://www.4kfilmizlesene.us/")
    .build()

fun fetchHtml(url: String): Document? {
    return try {
        val req = Request.Builder().url(url).headers(HEADERS).get().build()
        val resp = client.newCall(req).execute()
        if (!resp.isSuccessful) { println("⚠ HTTP ${resp.code} — $url"); return null }
        val body = resp.body?.string() ?: return null
        Jsoup.parse(body, url)
    } catch (e: Exception) {
        println("❌ Fetch xətası: ${e.message} — $url")
        null
    }
}

// ── VIDEO URL ÇƏKMƏ ──

fun extractVideoUrl(doc: Document): String {
    // 1. video-content iframe
    val iframe1 = doc.selectFirst("div.video-content iframe, div.player iframe, #player iframe")
    if (iframe1 != null) {
        val src = iframe1.attr("src").ifEmpty { iframe1.attr("data-src") }
        if (src.isNotEmpty()) return fixUrl(src)
    }

    // 2. Bütün iframe-lərdən player domeninə uyğunu tap
    val playerDomains = listOf(
        "rapidvideo", "dood", "streamtape", "vidmoly", "filemoon",
        "fembed", "mixdrop", "upstream", "streamsb", "vidsrc",
        "embed", "player", "stream", "watch", "video"
    )
    doc.select("iframe[src]").forEach { iframe ->
        val src = iframe.attr("src")
        if (playerDomains.any { src.contains(it, ignoreCase = true) }) {
            return fixUrl(src)
        }
    }

    // 3. JavaScript içindən MP4 linki tap
    val scripts = doc.select("script").joinToString("\n") { it.html() }
    val mp4Regex = Regex("""["'](https?://[^"']+\.mp4[^"']*)["']""")
    val mp4Match = mp4Regex.find(scripts)
    if (mp4Match != null) return mp4Match.groupValues[1]

    // 4. jwplayer/videojs setup
    val fileRegex = Regex("""file\s*:\s*["']([^"']+)["']""")
    val fileMatch = fileRegex.find(scripts)
    if (fileMatch != null) return fileMatch.groupValues[1]

    return ""
}

// ── TRAILER URL ──

fun extractTrailerUrl(doc: Document): String {
    // YouTube embed
    val ytRegex = Regex("""youtube\.com/embed/([A-Za-z0-9_-]{11})""")
    val html = doc.html()
    val match = ytRegex.find(html)
    if (match != null) return "https://www.youtube.com/embed/${match.groupValues[1]}"

    // YouTube watch linki → embed-ə çevir
    val watchRegex = Regex("""youtube\.com/watch\?v=([A-Za-z0-9_-]{11})""")
    val watchMatch = watchRegex.find(html)
    if (watchMatch != null) return "https://www.youtube.com/embed/${watchMatch.groupValues[1]}"

    return ""
}

// ── CAST ÇƏKMƏ ──

fun extractCast(doc: Document): List<Map<String, String>> {
    val cast = mutableListOf<Map<String, String>>()

    // Metod 1: oyuncu/cast div-ları
    val actorDivs = doc.select(".actors a, .cast a, .oyuncular a, [class*='actor'] a, [class*='cast'] a")
    actorDivs.forEach { el ->
        val name = el.text().trim()
        val img  = el.selectFirst("img")?.let {
            it.attr("data-lazy-src").ifEmpty { it.attr("src") }
        } ?: ""
        if (name.isNotEmpty()) {
            cast.add(mapOf("name" to name, "role" to "Oyuncu", "image" to img))
        }
    }

    // Metod 2: meta-tag cast
    if (cast.isEmpty()) {
        val castMeta = doc.selectFirst("meta[name='cast'], meta[property='cast']")
        castMeta?.attr("content")?.split(",")?.forEach { name ->
            val n = name.trim()
            if (n.isNotEmpty()) cast.add(mapOf("name" to n, "role" to "Oyuncu", "image" to ""))
        }
    }

    return cast.take(15)
}

// ── FİLM SƏHIFƏSINI PARSE ET ──

fun parseFilmPage(url: String): Film? {
    val doc = fetchHtml(url) ?: return null

    val title = doc.selectFirst("h1, .film-title, .movie-title, h1.title")
        ?.text()?.trim() ?: return null

    val originalTitle = doc.selectFirst(".original-name, .orig-title, [class*='original']")
        ?.text()?.trim() ?: ""

    val poster = doc.selectFirst(".film-poster img, .movie-poster img, article img, .poster img")
        ?.let { it.attr("data-lazy-src").ifEmpty { it.attr("src") } } ?: ""

    val description = doc.selectFirst(".description, .synopsis, .film-desc, [class*='desc']")
        ?.text()?.trim() ?: ""

    val year = doc.selectFirst("span[itemprop='dateCreated'], .year, [class*='year']")
        ?.text()?.trim() ?: ""

    val duration = doc.selectFirst(".duration, .sure, [class*='durat']")
        ?.text()?.trim() ?: ""

    val imdb = doc.selectFirst(".imdb, .imdb-count, [class*='imdb'], [class*='rating']")
        ?.text()?.trim()?.replace(Regex("[^0-9.]"), "")?.take(4) ?: ""

    val director = doc.selectFirst(".director, .yonetmen, [class*='direct']")
        ?.text()?.trim() ?: ""

    val categories = doc.select("div.category a, .genres a, .tur a, [class*='genre'] a, [class*='cat'] a")
        .map { it.text().trim() }.filter { it.isNotEmpty() }.distinct().take(5)

    val quality = when {
        url.contains("4k", ignoreCase = true) || doc.html().contains("4K") -> "4K"
        doc.html().contains("1080", ignoreCase = true) -> "1080p"
        else -> "HD"
    }

    val videoUrl  = extractVideoUrl(doc)
    val trailerUrl = extractTrailerUrl(doc)
    val cast      = extractCast(doc)

    // ID — URL-dən yarat
    val id = url.substringAfterLast("/").substringBefore("?")
        .ifEmpty { title.lowercase().replace(Regex("[^a-z0-9]"), "-") }

    return Film(
        id           = id,
        title        = title,
        originalTitle = originalTitle,
        posterUrl    = poster,
        categories   = categories,
        imdbRating   = imdb,
        videoUrl     = videoUrl,
        trailerUrl   = trailerUrl,
        cast         = cast,
        year         = year,
        duration     = duration,
        description  = description,
        director     = director,
        quality      = quality,
        sourceUrl    = url
    )
}

// ── FİLM LİNKLƏRİNİ TOPLAMA ──

fun scrapeFilmList(categoryUrl: String, maxPages: Int = 5): List<String> {
    val links = mutableListOf<String>()

    for (page in 1..maxPages) {
        val url = if (page == 1) categoryUrl else "${categoryUrl}page/$page/"
        println("📄 Səhifə $page: $url")

        val doc = fetchHtml(url) ?: break
        val pageLinks = doc.select("div.film-box a[href]")
            .map { it.absUrl("href") }
            .filter { it.contains("izle") || it.contains("film") }
            .distinct()

        if (pageLinks.isEmpty()) { println("  → Daha fazla film yok."); break }

        links.addAll(pageLinks)
        println("  → ${pageLinks.size} film linki tapıldı (toplam: ${links.size})")

        Thread.sleep(1500) // Rate limit üçün gözlə
    }

    return links.distinct()
}

// ── FİREBASE BAŞLATMA ──

fun initFirebase(): Firestore {
    // 🔴 firebase.google.com → Proje → Service accounts → Generate new private key
    // Yüklədiyın JSON faylının yolunu yaz:
    val serviceAccount = FileInputStream("serviceAccountKey.json")

    val options = FirebaseOptions.builder()
        .setCredentials(GoogleCredentials.fromStream(serviceAccount))
        .setProjectId("SENIN_PROJECT_ID")  // 🔴 Öz project ID-ni yaz
        .build()

    if (FirebaseApp.getApps().isEmpty()) {
        FirebaseApp.initializeApp(options)
    }

    return FirestoreClient.getFirestore()
}

// ── FİRESTORE-A YAZMA ──

fun saveFilmToFirestore(db: Firestore, film: Film) {
    val data = hashMapOf(
        "id"           to film.id,
        "title"        to film.title,
        "originalTitle" to film.originalTitle,
        "posterUrl"    to film.posterUrl,
        "categories"   to film.categories,
        "imdbRating"   to film.imdbRating,
        "videoUrl"     to film.videoUrl,
        "trailerUrl"   to film.trailerUrl,
        "cast"         to film.cast,
        "year"         to film.year,
        "duration"     to film.duration,
        "description"  to film.description,
        "director"     to film.director,
        "quality"      to film.quality,
        "sourceUrl"    to film.sourceUrl,
        "country"      to film.country,
        "language"     to film.language,
        "createdAt"    to film.createdAt,
        "updatedAt"    to System.currentTimeMillis()
    )

    db.collection("films")
        .document(film.id)
        .set(data)
        .get() // Bloklu yazma — bitməsini gözlə

    println("  ✅ Firestore: ${film.title} saxlanıldı (id: ${film.id})")
}

// ── UTILSLƏR ──

fun fixUrl(src: String): String {
    return when {
        src.startsWith("//") -> "https:$src"
        src.startsWith("/")  -> "https://www.4kfilmizlesene.us$src"
        else -> src
    }
}

// ── ANA FUNKSIYA ──

fun main() {
    println("🎬 Diziflix Scraper başladı...")

    // Firebase-i başlat
    val db = initFirebase()
    println("🔥 Firebase bağlantısı quruldu")

    // Scrape ediləcək kateqoriyalar
    val categories = listOf(
        "https://www.4kfilmizlesene.us/turkce-dublaj-hd-filmler/",
        "https://www.4kfilmizlesene.us/tur/aksiyon-filmleri/",
        "https://www.4kfilmizlesene.us/tur/komedi-filmleri/",
        "https://www.4kfilmizlesene.us/tur/korku/",
        "https://www.4kfilmizlesene.us/tur/bilim-kurgu-filmleri/",
        "https://www.4kfilmizlesene.us/tur/dram/",
        "https://www.4kfilmizlesene.us/tur/animasyon-filmleri/",
        "https://www.4kfilmizlesene.us/tur/romantik/",
        "https://www.4kfilmizlesene.us/tur/yerli-film-izle/",
    )

    var total = 0
    var success = 0
    var errors = 0

    categories.forEach { catUrl ->
        println("\n📂 Kateqoriya: $catUrl")

        val filmLinks = scrapeFilmList(catUrl, maxPages = 3)
        println("📋 ${filmLinks.size} film tapıldı")

        filmLinks.forEach { filmUrl ->
            try {
                print("  → $filmUrl ... ")
                val film = parseFilmPage(filmUrl)

                if (film != null && film.title.isNotEmpty()) {
                    saveFilmToFirestore(db, film)
                    success++
                } else {
                    println("  ⚠ Parse edilmədi: $filmUrl")
                    errors++
                }

                total++
                Thread.sleep(1000) // Hər filmdən sonra 1 saniyə gözlə

            } catch (e: Exception) {
                println("  ❌ Xəta: ${e.message}")
                errors++
                total++
            }
        }

        println("  📊 Bu kateqoriya: $success✅ $errors❌")
        Thread.sleep(3000) // Kateqoriyalar arası 3 saniyə gözlə
    }

    println("""
    ═══════════════════════════════
    ✅ Scraping tamamlandı!
    📊 Cəmi: $total film
    ✅ Uğurlu: $success
    ❌ Xətalı: $errors
    ═══════════════════════════════
    """.trimIndent())
}
