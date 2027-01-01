package com.frmatta.library

import android.graphics.Typeface
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import java.util.concurrent.Executors

class Row(
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val lazySubtitle: (() -> CharSequence)? = null,
    val onClick: (() -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
    val header: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private lateinit var tabs: TabLayout
    private lateinit var input: EditText
    private lateinit var searchBtn: TextView
    private lateinit var options: LinearLayout
    private lateinit var phrase: CheckBox
    private lateinit var scope: Spinner
    private lateinit var status: TextView
    private lateinit var list: RecyclerView
    private val rowAdapter = RowAdapter()
    private var db: LibraryDb? = null
    private val bg = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var tab = 0
    private var markosYear = 0
    private var searchQuery = ""
    private var searchRows: List<Row> = emptyList()
    private var searchStatus = ""
    private var articlesCache: List<Article>? = null
    private var ignoreText = false

    private val scopes = arrayOf("" to "كل المكتبة", "books" to "الكتب فقط", "markos" to "مجلة مرقس فقط", "about" to "عن الأب متى فقط")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        buildUi()
        if (savedInstanceState != null) {   // after rotation or a change of theme
            searchQuery = savedInstanceState.getString("q") ?: ""
            markosYear = savedInstanceState.getInt("year")
            phrase.isChecked = savedInstanceState.getBoolean("phrase")
            scope.setSelection(savedInstanceState.getInt("scope"))
            val t = savedInstanceState.getInt("tab")
            if (t == 0) switchTab(0) else tabs.getTabAt(t)?.select()
        }
        prepareDb()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("q", searchQuery)
        outState.putInt("year", markosYear)
        outState.putBoolean("phrase", phrase.isChecked)
        outState.putInt("scope", scope.selectedItemPosition.coerceAtLeast(0))
        outState.putInt("tab", tab)
    }

    private fun dbReady() {
        db = LibraryDb.get(this)
        refresh()
        if (searchQuery.isNotEmpty() && searchRows.isEmpty()) searchFor(searchQuery)
    }

    // ------------------------------------------------------------------ UI
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val head = Ui.header(this, getString(R.string.app_name), null, null)
        head.view.addView(Ui.iconButton(this, R.drawable.ic_tune, "الإعدادات") {
            startActivity(Intent(this, ScreenActivity::class.java))
        })
        root.addView(head.view)
        tabs = TabLayout(this).apply {
            tabMode = TabLayout.MODE_FIXED
            tabGravity = TabLayout.GRAVITY_FILL
            for (t in arrayOf("بحث", "الكتب", "مجلة مرقس", "عن أبونا")) addTab(newTab().setText(t))
        }
        root.addView(tabs)

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(10), dp(12), 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textDirection = View.TEXT_DIRECTION_RTL
            typeface = Ui.font(context)
            setTextColor(Ui.color(context, R.color.ink))
            setHintTextColor(Ui.color(context, R.color.muted))
            background = Ui.cardBg(context)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            minHeight = dp(48)
        }
        searchBtn = Ui.button(this, "بحث", true) { runSearch() }
        searchRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(searchBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(8) })
        root.addView(searchRow)

        options = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        phrase = CheckBox(this).apply {
            text = "عبارة مطابقة"
            typeface = Ui.font(context)
            setTextColor(Ui.color(context, R.color.ink))
        }
        scope = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, scopes.map { it.second })
        }
        options.addView(phrase)
        options.addView(scope, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(options)

        status = TextView(this).apply {
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Ui.color(context, R.color.muted))
            typeface = Ui.font(context)
        }
        root.addView(status)

        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = rowAdapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = switchTab(t.position)
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {
                if (t.position == 2 && markosYear != 0) { markosYear = 0; refresh() }
            }
        })
        input.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) { if (tab == 0) runSearch() else hideKeyboard(); true } else false
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (!ignoreText && tab != 0) refresh() }
        })
        scope.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (searchQuery.isNotEmpty() && db != null) searchFor(searchQuery)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        phrase.setOnCheckedChangeListener { _, _ -> if (searchQuery.isNotEmpty() && db != null) searchFor(searchQuery) }
        switchTab(0)
    }

    private fun switchTab(t: Int) {
        tab = t
        ignoreText = true
        input.setText(if (t == 0) searchQuery else "")
        ignoreText = false
        input.hint = when (t) {
            0 -> "كلمة أو عبارة للبحث داخل الكتب"
            1 -> "تصفية الكتب بالعنوان"
            2 -> "بحث في عناوين مقالات الأب متى"
            else -> "تصفية بالعنوان"
        }
        searchBtn.visibility = if (t == 0) View.VISIBLE else View.GONE
        options.visibility = if (t == 0) View.VISIBLE else View.GONE
        refresh()
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
    }

    // ------------------------------------------------------------------ data
    private fun prepareDb() {
        if (!LibraryDb.needsPrepare(this)) { dbReady(); return }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val box = LinearLayout(this).apply {
            setPadding(dp(20), dp(20), dp(20), dp(8))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dlg = AlertDialog.Builder(this).setTitle("جارٍ تجهيز فهرس البحث…").setView(box).setCancelable(false).show()
        bg.execute {
            var err: String? = null
            try {
                LibraryDb.prepare(this) { p -> main.post { bar.progress = p } }
            } catch (e: Exception) { err = e.message ?: e.toString() }
            main.post {
                try { dlg.dismiss() } catch (_: Exception) {}
                if (err != null) {
                    AlertDialog.Builder(this).setTitle("خطأ").setMessage("تعذّر تجهيز الفهرس: $err")
                        .setPositiveButton("حسنًا", null).show()
                } else {
                    dbReady()
                }
            }
        }
    }

    private fun refresh() {
        val d = db
        if (d == null) { rowAdapter.set(emptyList()); status.text = ""; return }
        val filter = ArabicNorm.mapChars(input.text.toString()).trim().replace(Regex(" +"), " ")
        when (tab) {
            0 -> {
                rowAdapter.set(searchRows)
                status.text = if (searchQuery.isEmpty()) searchHelp(d) else searchStatus
            }
            1, 3 -> {
                val cat = if (tab == 1) "books" else "about"
                val docs = (d.docs(cat) + DriveSource.extras(this, d, cat))
                    .filter { filter.isEmpty() || ArabicNorm.mapChars(it.title).contains(filter) }
                rowAdapter.set(docs.map { docRow(it) })
                status.text = "${docs.size} ملف — اضغط للفتح، واضغط مطولًا لحذف النسخة المحفوظة"
            }
            2 -> showMarkos(d, filter)
        }
    }

    private fun searchHelp(d: LibraryDb): String {
        val pages = d.meta("pages") ?: "?"
        val built = d.meta("built") ?: ""
        return "ابحث في نص $pages صفحة بدون إنترنت. أضف * في آخر الكلمة للبحث ببدايتها. (فهرس $built)"
    }

    private fun savedMark(doc: Doc): String = if (PdfOpener.isSaved(this, doc)) "✓ محفوظ على الجهاز" else
        (if (doc.size > 0) "يُنزَّل عند الفتح — " + PdfOpener.mb(doc.size) else "يُنزَّل عند الفتح")

    private fun docRow(doc: Doc) = Row(
        title = doc.title,
        subtitle = (if (doc.pages > 0) "${doc.pages} صفحة  •  " else "") + savedMark(doc),
        onClick = { PdfOpener.open(this, doc, 1, null) },
        onLongClick = { askDelete(doc) }
    )

    private fun showMarkos(d: LibraryDb, filter: String) {
        val arts = articlesCache ?: d.articles().also { articlesCache = it }
        val vols = (d.docs("markos") + DriveSource.extras(this, d, "markos")).sortedBy { it.year }
        val byId = vols.associateBy { it.id }
        fun artRow(a: Article): Row {
            val vol = byId[a.docId]
            return Row(
                title = a.title,
                subtitle = "${a.month} ${a.year}" + (if (a.mpage.isNotEmpty()) " — ص ${a.mpage}" else "") +
                    (if (vol == null) "  (المجلد غير متاح)" else ""),
                onClick = vol?.let { v -> { PdfOpener.open(this, v, a.page.coerceAtLeast(1), null) } }
            )
        }
        when {
            filter.isNotEmpty() -> {
                val rows = arts.filter { ArabicNorm.mapChars(it.title).contains(filter) }.map { artRow(it) }
                rowAdapter.set(rows)
                status.text = "${rows.size} مقال للأب متى"
            }
            markosYear != 0 -> {
                val vol = vols.firstOrNull { it.year == markosYear }
                val rows = ArrayList<Row>()
                if (vol != null) rows.add(Row(
                    title = "📖 فتح مجلد سنة $markosYear كاملًا",
                    subtitle = (if (vol.pages > 0) "${vol.pages} صفحة  •  " else "") + savedMark(vol),
                    onClick = { PdfOpener.open(this, vol, 1, null) },
                    onLongClick = { askDelete(vol) }, header = true))
                arts.filter { it.year == markosYear }.forEach { rows.add(artRow(it)) }
                rowAdapter.set(rows)
                status.text = "مجلة مرقس $markosYear — مقالات الأب متى (رجوع لقائمة السنوات)"
            }
            else -> {
                val counts = arts.groupingBy { it.year }.eachCount()
                rowAdapter.set(vols.map { v ->
                    Row(title = v.title,
                        subtitle = "${counts[v.year] ?: 0} مقال للأب متى  •  " + savedMark(v),
                        onClick = { markosYear = v.year; refresh(); list.scrollToPosition(0) },
                        onLongClick = { askDelete(v) })
                })
                status.text = "${vols.size} مجلد — اختر سنة لعرض مقالات الأب متى"
            }
        }
    }

    private fun askDelete(doc: Doc) {
        if (!PdfOpener.isSaved(this, doc)) return
        AlertDialog.Builder(this).setTitle(doc.title).setMessage("حذف النسخة المحفوظة على الجهاز؟")
            .setPositiveButton("حذف") { _, _ -> PdfOpener.file(this, doc).delete(); refresh() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun runSearch() {
        hideKeyboard()
        searchFor(input.text.toString().trim())
    }

    private fun searchFor(q: String) {
        val d = db ?: return
        searchQuery = q
        if (q.isEmpty()) { searchRows = emptyList(); refresh(); return }
        val match = ArabicNorm.buildMatch(q, phrase.isChecked)
        if (match == null) { searchRows = emptyList(); searchStatus = "اكتب كلمة صحيحة للبحث"; refresh(); return }
        val sc = scopes[scope.selectedItemPosition.coerceAtLeast(0)].first
        status.text = "جارٍ البحث…"
        bg.execute {
            val hits = try { d.search(match, sc) } catch (e: Exception) { emptyList() }
            val rows = ArrayList<Row>()
            var lastDoc = -1
            val perDoc = hits.groupingBy { it.doc.id }.eachCount()
            for (h in hits) {
                if (h.doc.id != lastDoc) {
                    lastDoc = h.doc.id
                    rows.add(Row(title = h.doc.title, subtitle = "${perDoc[h.doc.id]} صفحة", header = true,
                        onClick = { PdfOpener.open(this, h.doc, h.page, q) }))
                }
                rows.add(Row(
                    title = "صفحة ${h.page}",
                    lazySubtitle = { snippet(d.pageText(h.pageId), q) },
                    onClick = { PdfOpener.open(this, h.doc, h.page, q) }
                ))
            }
            val docsCount = perDoc.size
            val msg = when {
                hits.isEmpty() -> "لا توجد نتائج لـ «$q»"
                hits.size >= 2000 -> "أكثر من 2000 صفحة في $docsCount ملف — حدد البحث أكثر"
                else -> "${hits.size} صفحة في $docsCount ملف"
            }
            main.post {
                if (searchQuery != q) return@post
                searchRows = rows
                searchStatus = msg
                if (tab == 0) { refresh(); list.scrollToPosition(0) }
            }
        }
    }

    private fun snippet(text: String, q: String): CharSequence {
        val clean = q.replace("*", " ")
        val targets = ArabicNorm.words(clean)
        if (targets.isEmpty() || text.isEmpty()) return text.take(160)
        val prefix = q.contains("*")
        val first = targets[0]
        for (m in Regex("\\S+").findAll(text)) {
            val ws = ArabicNorm.words(m.value)
            if (ws.any { it == first || (prefix && it.startsWith(first)) }) {
                val s = maxOf(0, m.range.first - 80)
                val e = minOf(text.length, m.range.last + 81)
                val pre = if (s > 0) "…" else ""
                val body = text.substring(s, e).replace('\n', ' ')
                val sp = SpannableString(pre + body + (if (e < text.length) "…" else ""))
                val hs = pre.length + (m.range.first - s)
                val he = hs + m.value.length
                if (he <= sp.length) {
                    sp.setSpan(StyleSpan(Typeface.BOLD), hs, he, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(BackgroundColorSpan(Ui.color(this, R.color.hl)), hs, he, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                return sp
            }
        }
        return text.take(160).replace('\n', ' ')
    }

    // ------------------------------------------------------------------ back
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab == 2 && markosYear != 0 && input.text.isEmpty()) { markosYear = 0; refresh(); return }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        if (db != null && tab != 0) refresh() // update "saved" marks after downloads
    }

    // ------------------------------------------------------------------ adapter
    inner class RowAdapter : RecyclerView.Adapter<RowAdapter.VH>() {
        private var rows: List<Row> = emptyList()
        private val sub = HashMap<Int, CharSequence>()

        fun set(r: List<Row>) { rows = r; sub.clear(); notifyDataSetChanged() }

        inner class VH(val box: LinearLayout, val t1: TextView, val t2: TextView) : RecyclerView.ViewHolder(box)

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val c = parent.context
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val t1 = Ui.text(c, "", 16f)
            val t2 = Ui.text(c, "", 15f, false, R.color.muted)
            box.addView(t1)
            box.addView(t2)
            return VH(box, t1, t2)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val r = rows[position]
            h.t1.text = r.title
            val page = r.lazySubtitle != null   // one page of a book in the search results
            h.t1.typeface = Ui.font(this@MainActivity, r.header || page)
            h.t1.textSize = if (r.header) 18f else 16f
            h.t1.setTextColor(Ui.color(this@MainActivity, if (page) R.color.accent else R.color.ink))
            h.t2.setTextColor(Ui.color(this@MainActivity, if (page) R.color.ink else R.color.muted))
            val s = r.subtitle ?: r.lazySubtitle?.let { f -> sub.getOrPut(position) { try { f() } catch (e: Exception) { "" } } }
            h.t2.text = s ?: ""
            h.t2.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            h.box.setOnClickListener(r.onClick?.let { f -> View.OnClickListener { f() } })
            h.box.setOnLongClickListener(r.onLongClick?.let { f -> View.OnLongClickListener { f(); true } })
            h.box.background = Ui.cardBg(this@MainActivity, R.color.card, if (r.header) 12 else 8)
            (h.box.layoutParams as RecyclerView.LayoutParams).setMargins(dp(12), if (r.header) dp(12) else dp(3), dp(12), 0)
        }
    }
}
