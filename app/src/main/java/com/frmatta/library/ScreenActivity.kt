package com.frmatta.library

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial

/** Settings, help and about screens. */
class ScreenActivity : AppCompatActivity() {

    private lateinit var body: LinearLayout

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val which = intent.getStringExtra("screen") ?: "settings"
        val title = when (which) { "help" -> "المساعدة"; "about" -> "عن التطبيق"; else -> "الإعدادات" }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(2), dp(12), dp(24))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(Ui.header(this@ScreenActivity, title, null) { finish() }.view)
            addView(ScrollView(this@ScreenActivity).apply { addView(body) }, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        })
        when (which) { "help" -> help(); "about" -> about(); else -> settings() }
    }

    private fun open(screen: String) =
        startActivity(Intent(this, ScreenActivity::class.java).putExtra("screen", screen))

    private fun card(vararg views: View, onClick: (() -> Unit)? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.cardBg(context)
            setPadding(dp(14), dp(10), dp(14), dp(12))
            for (v in views) addView(v)
            if (onClick != null) setOnClickListener { onClick() }
        }
        body.addView(c, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(12) })
        return c
    }

    private fun spaced(v: View): View {
        v.layoutParams = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(8) }
        return v
    }

    // ------------------------------------------------------------------ settings
    private fun settings() {
        body.removeAllViews()
        val link = Ui.text(this, DriveSource.masked(this), 15f).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            background = Ui.cardBg(context, R.color.bg, 8)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextIsSelectable(false)
        }
        val box = card(
            Ui.text(this, "رابط جوجل درايف", 18f, true),
            spaced(link),
            spaced(Ui.button(this, "تغيير الرابط", true) { askLink() })
        )
        if (!DriveSource.isDefault(this)) box.addView(spaced(Ui.button(this, "الرجوع للرابط الأصلي") {
            DriveSource.reset(this)
            Toast.makeText(this, "تم الرجوع للرابط الأصلي", Toast.LENGTH_SHORT).show()
            settings()
        }))

        card(SwitchMaterial(this).apply {
            text = "الوضع الليلي"
            textSize = 18f
            typeface = Ui.font(context, true)
            setTextColor(Ui.color(context, R.color.ink))
            isChecked = App.isNight(context)
            setOnCheckedChangeListener { _, on -> App.setNight(this@ScreenActivity, on) }
        })

        val files = PdfOpener.dir(this).listFiles() ?: emptyArray()
        card(
            Ui.text(this, "الكتب المحفوظة على الجهاز", 18f, true),
            Ui.text(this, "${files.size} ملف (${PdfOpener.mb(files.sumOf { it.length() })})", 15f, false, R.color.muted),
            spaced(Ui.button(this, "حذف الكتب المحفوظة") {
                AlertDialog.Builder(this).setTitle("حذف الكتب المحفوظة")
                    .setMessage("سيُنزَّل كل كتاب مرة أخرى عند فتحه. حذفها كلها؟")
                    .setPositiveButton("حذف") { _, _ -> files.forEach { it.delete() }; settings() }
                    .setNegativeButton("إلغاء", null).show()
            })
        )
        card(Ui.text(this, "المساعدة", 18f, true), onClick = { open("help") })
        card(Ui.text(this, "عن التطبيق", 18f, true), onClick = { open("about") })
        body.addView(spaced(Ui.text(this, "الإصدار ${BuildConfig.VERSION_NAME}\n$RIGHTS — $MONASTERY", 14f, false, R.color.muted)
            .apply { gravity = Gravity.CENTER }))
    }

    private fun askLink() {
        val input = EditText(this).apply {
            hint = "الصق رابط الفولدر الجديد هنا"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            addView(Ui.text(context, "يجب أن يكون الفولدر مشاركًا «لأي شخص لديه الرابط»، وأسماء الملفات كما هي.",
                14f, false, R.color.muted))
        }
        AlertDialog.Builder(this).setTitle("تغيير رابط جوجل درايف").setView(box)
            .setPositiveButton("فحص وحفظ") { _, _ -> checkLink(input.text.toString()) }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun checkLink(link: String) {
        val id = DriveSource.parse(link)
        if (id == null) { message("الرابط غير صحيح", "انسخ رابط الفولدر من جوجل درايف كاملًا ثم حاول مرة أخرى."); return }
        val wait = AlertDialog.Builder(this).setMessage("جارٍ فحص الفولدر…").setCancelable(false).show()
        val app = applicationContext
        Thread {
            val n = try { DriveSource.change(app, id) } catch (e: Exception) { -1 }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                wait.dismiss()
                when {
                    n > 0 -> { settings(); message("تم حفظ الرابط الجديد", "عدد الكتب والمجلدات في الفولدر: $n") }
                    n == 0 -> message("لم يتغير الرابط", "لا توجد كتب PDF في هذا الفولدر، أو أنه غير مشارك «لأي شخص لديه الرابط».")
                    else -> message("لم يتغير الرابط", "تعذّر فتح الفولدر. تأكد من الاتصال بالإنترنت.")
                }
            }
        }.start()
    }

    private fun message(title: String, text: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("حسنًا", null).show()
    }

    // ------------------------------------------------------------------ help / about
    private fun help() {
        for ((t, x) in HELP) card(Ui.text(this, t, 17f, true, R.color.accent), Ui.text(this, x, 16f))
    }

    private fun about() {
        fun center(v: TextView) = v.apply { gravity = Gravity.CENTER }
        val db = try { if (LibraryDb.needsPrepare(this)) null else LibraryDb.get(this) } catch (e: Exception) { null }
        body.addView(ImageView(this).apply { setImageResource(R.drawable.logo) },
            LinearLayout.LayoutParams(dp(130), dp(130)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(40) })
        body.addView(spaced(center(Ui.text(this, getString(R.string.app_name), 24f, true))))
        body.addView(center(Ui.text(this, "كتابات الأب متى المسكين ومجلة مرقس", 17f)))
        body.addView(center(Ui.text(this, "الإصدار ${BuildConfig.VERSION_NAME}", 16f, false, R.color.muted)))
        if (db != null) body.addView(spaced(center(Ui.text(this,
            "${db.meta("docs") ?: "?"} ملف — ${db.meta("pages") ?: "?"} صفحة\nتاريخ الفهرس: ${db.meta("built") ?: "?"}",
            15f, false, R.color.muted))))
        val c = card(center(Ui.text(this, RIGHTS, 17f)), center(Ui.text(this, MONASTERY, 19f, true)))
        (c.layoutParams as LinearLayout.LayoutParams).topMargin = dp(32)
    }

    companion object {
        const val RIGHTS = "حقوق الطبع والإصدار محفوظة"
        const val MONASTERY = "دير القديس أنبا مقار"
        private val HELP = listOf(
            "البحث في النص" to "اكتب كلمة أو أكثر ثم اضغط «بحث». اضغط على النتيجة لفتح الكتاب عند الصفحة مباشرة. يبقى رقم الصفحة ظاهرًا أعلى الكتاب، واضغط عليه للرجوع إليها.",
            "علامة * في آخر الكلمة" to "تبحث عن كل الكلمات التي تبدأ بها، مثل: صلي*",
            "عبارة مطابقة" to "تبحث عن الكلمات متتالية بنفس الترتيب.",
            "الكتب ومجلة مرقس" to "اكتب جزءًا من العنوان للتصفية، أو اختر سنة من المجلة.",
            "القراءة بدون إنترنت" to "يُنزَّل الكتاب أول مرة فقط، ثم يفتح بدون إنترنت. اضغط مطولًا على الكتاب لحذف نسخته من الجهاز.",
            "فتح الكتاب في تطبيق آخر" to "اضغط ↗ أعلى الكتاب. يظهر رقم الصفحة أولًا، لأن التطبيق الآخر قد يفتح الكتاب من أوله.",
            "تغيير رابط الكتب" to "من الإعدادات اضغط «تغيير الرابط»، والصق رابط فولدر جوجل درايف الجديد ثم اضغط «فحص وحفظ». الكتب الجديدة تفتح من القائمة، ويشملها البحث في الإصدار التالي.",
            "الوضع الليلي" to "من الإعدادات، لراحة العين عند القراءة في الظلام."
        )
    }
}
