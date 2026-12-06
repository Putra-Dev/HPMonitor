package com.hpmonitor.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private val pages = ArrayList<View>()
    private val icons = ArrayList<NavIcon>()
    private val labels = ArrayList<TextView>()
    private var current = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.CARD

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.BG)

        // Header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.VERTICAL
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 8))
        header.addView(Ui.text(this, "HP Monitor", 22f, Ui.TEXT, true))
        header.addView(
            Ui.text(this, "${Build.MODEL}  •  Android ${Build.VERSION.RELEASE}", 12f, Ui.MUTED)
        )
        root.addView(header)

        // Konten
        content = FrameLayout(this)
        root.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        // Navigasi bawah
        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setBackgroundColor(Ui.CARD)

        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)

        val specs = listOf<Triple<String, Int, View>>(
            Triple("Pantau", 0, DashboardView(this)),
            Triple("Bersihkan", 1, CleanerView(this)),
            Triple("Latar belakang", 2, BackgroundView(this)),
            Triple("Turbo", 3, TurboView(this))
        )
        for ((idx, spec) in specs.withIndex()) {
            val (label, kind, view) = spec
            pages.add(view)

            val tab = LinearLayout(this)
            tab.orientation = LinearLayout.VERTICAL
            tab.gravity = Gravity.CENTER
            tab.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8))
            tab.setBackgroundResource(tv.resourceId)

            val ic = NavIcon(this, kind)
            tab.addView(ic, LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)))
            val lb = Ui.text(this, label, 11f, Ui.MUTED)
            lb.gravity = Gravity.CENTER
            tab.addView(lb)

            icons.add(ic)
            labels.add(lb)
            tab.setOnClickListener { select(idx) }
            nav.addView(
                tab,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        root.addView(
            nav,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(root)

        select(0)

        GuardService.sync(this)
    }

    private fun select(i: Int) {
        if (i == current) return
        current = i
        for (j in pages.indices) {
            val col = if (j == i) Ui.ACCENT else Ui.MUTED
            icons[j].tint(col)
            labels[j].setTextColor(col)
        }
        content.removeAllViews()
        content.addView(
            pages[i],
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        (pages[i] as? Page)?.onShow()
    }

    override fun onResume() {
        super.onResume()
        (pages.getOrNull(current) as? Page)?.onShow()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        (pages.getOrNull(current) as? Page)?.onShow()
    }
}
