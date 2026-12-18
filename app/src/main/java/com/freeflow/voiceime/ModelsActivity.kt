package com.freeflow.voiceime

import android.app.Activity
import android.graphics.Color
import android.os.StatFs
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Lists the speech models, downloads the big ones, and picks the active one. */
class ModelsActivity : Activity() {

    private lateinit var list: LinearLayout
    private val busy = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.WHITE)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(28), px(24), px(24))
        }
        scroll.addView(list)
        setContentView(scroll)
        rebuild()
    }

    private fun px(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rebuild() {
        list.removeAllViews()

        list.addView(TextView(this).apply {
            text = getString(R.string.models_title)
            textSize = 24f
            setTextColor(getColor(R.color.brand))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        list.addView(TextView(this).apply {
            text = getString(R.string.models_intro)
            textSize = 14f
            setTextColor(getColor(R.color.key_text))
            setPadding(0, px(8), 0, px(16))
        })

        ModelCatalog.all.forEach { list.addView(row(it)) }
    }

    private fun row(spec: ModelSpec): View {
        val ready = spec.bundled || ModelStore.isReady(this, spec.id)
        val active = Prefs.model(this) == spec.id

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(12), 0, px(16))
        }

        box.addView(TextView(this).apply {
            text = spec.label
            textSize = 16f
            setTextColor(getColor(R.color.key_text))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        box.addView(TextView(this).apply {
            text = spec.detail
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            setPadding(0, px(4), 0, px(4))
        })

        val status = when {
            active -> getString(R.string.models_active)
            ready -> getString(R.string.models_ready, ModelStore.sizeMb(this, spec.id))
            else -> getString(R.string.models_missing, spec.approxMb)
        }
        box.addView(TextView(this).apply {
            text = status
            textSize = 13f
            setTextColor(if (active) getColor(R.color.brand) else getColor(R.color.muted))
            setPadding(0, px(4), 0, px(8))
        })

        if (busy.contains(spec.id)) {
            box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, px(6)
                )
            })
            return box
        }

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        if (ready && !active) {
            buttons.addView(Button(this).apply {
                text = getString(R.string.models_use)
                setOnClickListener {
                    Prefs.setModel(this@ModelsActivity, spec.id)
                    OnDeviceAsr.release()
                    rebuild()
                }
            })
        }

        if (!spec.bundled && !ready) {
            buttons.addView(Button(this).apply {
                text = getString(R.string.models_download)
                setOnClickListener { startDownload(spec) }
            })
        }

        if (!spec.bundled && ready) {
            buttons.addView(Button(this).apply {
                text = getString(R.string.models_delete)
                setOnClickListener {
                    ModelStore.delete(this@ModelsActivity, spec.id)
                    if (Prefs.model(this@ModelsActivity) == spec.id) {
                        Prefs.setModel(this@ModelsActivity, ModelCatalog.MOONSHINE.id)
                    }
                    OnDeviceAsr.release()
                    rebuild()
                }
            })
        }

        box.addView(buttons)
        return box
    }

    private fun startDownload(spec: ModelSpec) {
        val freeMb = StatFs(filesDir.absolutePath).availableBytes / (1024 * 1024)
        // The archive and the unpacked model both live on disk for a while.
        if (freeMb < spec.approxMb * 2L) {
            Toast.makeText(
                this,
                getString(R.string.models_no_space, spec.approxMb * 2, freeMb),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        busy.add(spec.id)
        rebuild()
        Thread {
            ModelDownloader.download(this, spec, object : ModelDownloader.Listener {
                override fun onProgress(fraction: Float, message: String) {
                    runOnUiThread {
                        Toast.makeText(
                            this@ModelsActivity, "$message", Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                override fun onFinished(ok: Boolean, message: String) {
                    runOnUiThread {
                        busy.remove(spec.id)
                        if (ok) Prefs.setModel(this@ModelsActivity, spec.id)
                        Toast.makeText(this@ModelsActivity, message, Toast.LENGTH_LONG).show()
                        rebuild()
                    }
                }
            })
        }.start()
    }
}
