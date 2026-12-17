package io.github.evora.welfareveneto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Catalogo unico dei buoni: unisce "Catalogo completo Buoni Acquisto" e
 * "Catalogo completo Buoni Shopping" e segna per ogni buono le sotto-categorie.
 */
object Catalog {

    data class Category(val slug: String, val label: String, val group: String)

    data class Product(
        val url: String,
        val title: String,
        val picture: String?,
        val price: Double,
        val ranged: Boolean,
        val sticker: String?,
        val stickerColor: String?,
        val groups: Set<String>,
        val categories: Set<String>,
    )

    const val GROUP_DAILY = "Per tutti i giorni"
    const val GROUP_SHOPPING = "Shopping"

    /** I due cataloghi completi. */
    private val catalogs = listOf(
        Category("catalogo-spesa", "Catalogo completo Buoni Acquisto", GROUP_DAILY),
        Category("catalogo-shopping", "Catalogo completo Buoni Shopping", GROUP_SHOPPING),
    )

    /** Sotto-categorie usate come filtri (gli indirizzi sono quelli del sito). */
    val subcategories = listOf(
        Category("buoni-carburante", "Carburante", GROUP_DAILY),
        Category("buoni-spesa", "Spesa", GROUP_DAILY),
        Category("casa-design", "Casa e design", GROUP_SHOPPING),
        Category("tecnologia", "Elettronica", GROUP_SHOPPING),
        Category("abbigliamento", "Moda", GROUP_SHOPPING),
        Category("ristoranti-gusto", "Ristoranti e gusto", GROUP_SHOPPING),
        Category("salute-bellezza", "Salute e bellezza", GROUP_SHOPPING),
        Category("viaggi", "Viaggi", GROUP_SHOPPING),
    )

    private const val CACHE_FILE = "catalog.json"
    const val MAX_AGE_MS = 6 * 60 * 60 * 1000L

    data class Result(val products: List<Product>, val fetchedAt: Long)

    /** Scarica tutte le pagine di tutte le categorie (in parallelo) e le unisce. */
    fun fetchAll(c: Context, cookie: String?): Result {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val all = catalogs + subcategories
            val futures: List<Pair<Category, Future<List<JSONObject>>>> = all.map { cat ->
                cat to pool.submit(Callable { fetchCategory(c, cookie, cat.slug) })
            }
            val byUrl = LinkedHashMap<String, MutableProduct>()
            var anySuccess = false
            var authError: Api.AuthException? = null
            for ((cat, f) in futures) {
                val items = try {
                    f.get().also { anySuccess = true }
                } catch (e: Exception) {
                    val cause = e.cause
                    if (cause is Api.AuthException) authError = cause
                    // Una categoria rinominata o rimossa dal sito non blocca le altre.
                    continue
                }
                for (o in items) {
                    val url = o.optString("url")
                    if (url.isBlank()) continue
                    val p = byUrl.getOrPut(url) { MutableProduct.from(o) }
                    p.groups += cat.group
                    if (cat in subcategories) p.categories += cat.slug
                }
            }
            if (!anySuccess) throw authError ?: java.io.IOException("Catalogo non disponibile")
            val list = byUrl.values.map { it.toProduct() }
            val now = System.currentTimeMillis()
            save(c, list, now)
            return Result(list, now)
        } finally {
            pool.shutdownNow()
        }
    }

    private fun fetchCategory(c: Context, cookie: String?, slug: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var page = 1
        var last: Int
        do {
            val body = Api.get(c, cookie, "${Api.API}/backend/products?page=$page&categoryId=$slug")
            val root = JSONObject(body)
            val arr = root.optJSONArray("data") ?: JSONArray()
            for (i in 0 until arr.length()) out += arr.getJSONObject(i)
            last = root.optJSONObject("meta")?.optInt("last_page", 1) ?: 1
            page++
        } while (page <= last && page <= 50)
        return out
    }

    private class MutableProduct(
        val url: String, val title: String, val picture: String?, val price: Double, val ranged: Boolean,
        val sticker: String?, val stickerColor: String?,
    ) {
        val groups = LinkedHashSet<String>()
        val categories = LinkedHashSet<String>()

        fun toProduct() = Product(url, title, picture, price, ranged, sticker, stickerColor, groups, categories)

        companion object {
            fun from(o: JSONObject): MutableProduct {
                val price = o.optJSONObject("price")
                val sticker = o.optJSONArray("stickers")?.optJSONObject(0)
                return MutableProduct(
                    url = o.optString("url"),
                    title = o.optString("title").trim(),
                    picture = o.optString("picture").takeIf { it.startsWith("https://") },
                    price = price?.optDouble("value", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                    ranged = price?.optBoolean("ranged", false) ?: false,
                    sticker = sticker?.optString("text")?.takeIf { it.isNotBlank() },
                    stickerColor = sticker?.optString("color")?.takeIf { it.startsWith("#") },
                )
            }
        }
    }

    // ---- cache locale, per mostrare subito la lista all'apertura ----

    private fun save(c: Context, list: List<Product>, at: Long) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(JSONObject().apply {
                put("url", p.url); put("title", p.title); put("picture", p.picture ?: "")
                put("price", p.price); put("ranged", p.ranged)
                put("sticker", p.sticker ?: ""); put("stickerColor", p.stickerColor ?: "")
                put("groups", JSONArray(p.groups.toList())); put("categories", JSONArray(p.categories.toList()))
            })
        }
        File(c.filesDir, CACHE_FILE).writeText(JSONObject().put("at", at).put("items", arr).toString())
    }

    fun load(c: Context): Result? = try {
        val f = File(c.filesDir, CACHE_FILE)
        if (!f.exists()) null else {
            val root = JSONObject(f.readText())
            val arr = root.getJSONArray("items")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Product(
                    url = o.getString("url"),
                    title = o.getString("title"),
                    picture = o.optString("picture").ifBlank { null },
                    price = o.optDouble("price", 0.0),
                    ranged = o.optBoolean("ranged"),
                    sticker = o.optString("sticker").ifBlank { null },
                    stickerColor = o.optString("stickerColor").ifBlank { null },
                    groups = o.getJSONArray("groups").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() },
                    categories = o.getJSONArray("categories").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() },
                )
            }
            Result(list, root.getLong("at"))
        }
    } catch (e: Exception) {
        null
    }

    fun clear(c: Context) {
        File(c.filesDir, CACHE_FILE).delete()
    }
}
