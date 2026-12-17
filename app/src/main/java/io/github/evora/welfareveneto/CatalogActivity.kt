package io.github.evora.welfareveneto

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.Collator
import java.util.Locale
import java.util.concurrent.Executors

/** Scheda "Tutti i buoni": un'unica lista con ricerca, filtri e ordinamento. */
class CatalogActivity : Activity() {

    private enum class Sort(val label: String) { NAME("A–Z"), PRICE_UP("Prezzo ↑"), PRICE_DOWN("Prezzo ↓") }

    private val exec = Executors.newSingleThreadExecutor()
    private var all: List<Catalog.Product> = emptyList()
    private var shown: List<Catalog.Product> = emptyList()
    private var query = ""
    private var filter: String? = null // null = tutti; un gruppo; oppure lo slug di una sotto-categoria
    private var sort = Sort.NAME

    private lateinit var list: ListView
    private lateinit var status: TextView
    private lateinit var sortBtn: TextView
    private lateinit var chipsRow: LinearLayout
    private val adapter = Adapter()
    private val collator: Collator = Collator.getInstance(Locale.ITALIAN).apply { strength = Collator.PRIMARY }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_catalog)
        Ui.edgeToEdge(this, findViewById(R.id.root))

        list = findViewById(R.id.list)
        status = findViewById(R.id.status)
        sortBtn = findViewById(R.id.btn_sort)
        chipsRow = findViewById(R.id.chips)
        list.adapter = adapter
        list.emptyView = findViewById(R.id.empty)

        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        sortBtn.text = sort.label
        sortBtn.setOnClickListener {
            sort = Sort.entries[(sort.ordinal + 1) % Sort.entries.size]
            sortBtn.text = sort.label
            apply()
        }
        findViewById<EditText>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                apply()
            }
        })
        list.setOnItemClickListener { _, _, position, _ -> open(shown[position]) }

        buildChips()

        val cached = Catalog.load(this)
        if (cached != null) {
            all = cached.products
            apply()
        }
        if (cached == null || System.currentTimeMillis() - cached.fetchedAt > Catalog.MAX_AGE_MS) refresh()
        else status.text = "Aggiornato ${Format.time(cached.fetchedAt)} · tocca per aggiornare"
        status.setOnClickListener { refresh() }
    }

    override fun onDestroy() {
        super.onDestroy()
        exec.shutdownNow()
    }

    private fun refresh() {
        status.text = "Caricamento del catalogo…"
        val cookie = Api.cookies()
        exec.execute {
            val r = runCatching { Catalog.fetchAll(applicationContext, cookie) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                r.onSuccess {
                    all = it.products
                    apply()
                    status.text = "Aggiornato ${Format.time(it.fetchedAt)} · tocca per aggiornare"
                }.onFailure { e ->
                    status.text = if (e is Api.AuthException)
                        "Accedi dal Portale per vedere il catalogo"
                    else "Impossibile aggiornare il catalogo · tocca per riprovare"
                }
            }
        }
    }

    private fun apply() {
        val q = query.lowercase(Locale.ITALIAN)
        val f = filter
        var l = all.filter { p ->
            (q.isEmpty() || p.title.lowercase(Locale.ITALIAN).contains(q)) &&
                (f == null || (if (f == Catalog.GROUP_DAILY || f == Catalog.GROUP_SHOPPING) p.groups.contains(f) else p.categories.contains(f)))
        }
        l = when (sort) {
            Sort.NAME -> l.sortedWith { a, b -> collator.compare(a.title, b.title) }
            Sort.PRICE_UP -> l.sortedWith(compareBy<Catalog.Product> { it.price }.thenBy { it.title.lowercase() })
            Sort.PRICE_DOWN -> l.sortedWith(compareByDescending<Catalog.Product> { it.price }.thenBy { it.title.lowercase() })
        }
        shown = l
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.count).text = "${l.size} buoni"
        refreshChips()
    }

    private fun open(p: Catalog.Product) {
        val url = Uri.parse(Api.SITE).buildUpon().encodedPath(p.url.substringBefore('?')).build()
        startActivity(
            Intent(this, MainActivity::class.java)
                .setData(url)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    // ---- filtri ----

    private val chipViews = ArrayList<Pair<String?, TextView>>()

    private fun buildChips() {
        val entries = listOf<Pair<String?, String>>(
            null to "Tutti",
            Catalog.GROUP_DAILY to Catalog.GROUP_DAILY,
            Catalog.GROUP_SHOPPING to Catalog.GROUP_SHOPPING,
        ) + Catalog.subcategories.map { it.slug to it.label }
        for ((key, label) in entries) {
            val chip = TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener {
                    filter = key
                    apply()
                }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
            chipViews += key to chip
        }
        refreshChips()
    }

    private fun refreshChips() {
        for ((key, v) in chipViews) {
            val selected = key == filter
            v.background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (selected) getColor(R.color.primary) else Color.WHITE)
                setStroke(dp(1), getColor(R.color.primary))
            }
            v.setTextColor(if (selected) Color.WHITE else getColor(R.color.primary))
            v.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    // ---- lista ----

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? LinearLayout) ?: makeRow()
            val h = row.tag as Holder
            val p = shown[position]
            h.title.text = p.title
            h.price.text = (if (p.ranged) "da " else "") + Format.money(p.price)
            if (p.sticker != null) {
                h.sticker.visibility = View.VISIBLE
                h.sticker.text = p.sticker
                h.sticker.setTextColor(
                    try { Color.parseColor(p.stickerColor ?: "#64748B") } catch (e: Exception) { getColor(R.color.muted) }
                )
            } else h.sticker.visibility = View.GONE
            ImageLoader.load(this@CatalogActivity, p.picture, h.image, dp(72))
            return row
        }
    }

    private class Holder(val image: ImageView, val title: TextView, val price: TextView, val sticker: TextView)

    private fun makeRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(Color.WHITE)
        }
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(getColor(R.color.bg)) }
            clipToOutline = true
        }
        row.addView(img, LinearLayout.LayoutParams(dp(72), dp(72)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        val title = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(getColor(R.color.text))
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
        }
        val price = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(getColor(R.color.primary))
            setPadding(0, dp(2), 0, 0)
        }
        val sticker = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
        }
        texts.addView(title); texts.addView(price); texts.addView(sticker)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.tag = Holder(img, title, price, sticker)
        return row
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
