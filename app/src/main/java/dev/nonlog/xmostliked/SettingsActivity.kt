package dev.nonlog.xmostliked

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {

    private var prefs: SharedPreferences? = null

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val worldReadableOk = try {
            prefs = getSharedPreferences("prefs", MODE_WORLD_READABLE)
            true
        } catch (_: SecurityException) {
            prefs = getSharedPreferences("prefs", MODE_PRIVATE)
            false
        }

        val current = prefs?.getString(MainHook.KEY_DEFAULT_MODE, MainHook.MODE_LIKES)
            ?: MainHook.MODE_LIKES

        val pad = (24 * resources.displayMetrics.density).toInt()
        val gap = (12 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = "X Most Liked"
            textSize = 22f
        }
        root.addView(title)

        val status = TextView(this).apply {
            text = if (worldReadableOk) {
                "LSPosed 配置同步：已就绪（修改即时生效，打开新帖子即可验证）"
            } else {
                "LSPosed 尚未激活本模块（请在 LSPosed 中启用并勾选 X，然后重启 X）"
            }
            textSize = 13f
            setPadding(0, gap, 0, gap * 2)
        }
        root.addView(status)

        val sectionLabel = TextView(this).apply {
            text = "帖子详情页默认回复排序"
            textSize = 15f
            setPadding(0, 0, 0, gap)
        }
        root.addView(sectionLabel)

        val options = listOf(
            MainHook.MODE_LIKES to "Most Liked（点赞最多）",
            MainHook.MODE_RECENCY to "Most Recent（最新回复）",
            MainHook.MODE_RELEVANCE to "关闭（使用 X 默认 Most Relevant）"
        )

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }

        options.forEachIndexed { index, (value, label) ->
            val rb = RadioButton(this).apply {
                id = 1000 + index
                text = label
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(gap / 2, gap, 0, gap)
                tag = value
            }
            radioGroup.addView(rb)
            if (value == current) {
                radioGroup.check(rb.id)
            }
        }

        radioGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val mode = rb.tag as? String ?: return@setOnCheckedChangeListener
            prefs?.edit()?.putString(MainHook.KEY_DEFAULT_MODE, mode)?.apply()
            Toast.makeText(this, "已设为：$mode", Toast.LENGTH_SHORT).show()
        }

        root.addView(radioGroup)

        val note = TextView(this).apply {
            text = "说明：仅修改帖子打开时的初始回复排序；在帖子内仍可手动切换为 Most relevant / Most recent。"
            textSize = 12f
            setPadding(0, gap * 2, 0, 0)
        }
        root.addView(note)

        setContentView(root)
    }
}
