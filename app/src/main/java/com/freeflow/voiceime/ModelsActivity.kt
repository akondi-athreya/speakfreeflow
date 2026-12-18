package com.freeflow.voiceime

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Lists the speech models, downloads the big ones, and picks the active one. */
class ModelsActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private val handler = Handler(Looper.getMainLooper())

    private val poller = object : Runnable {
        override fun run() {
            render()
            if (ModelDownloadService.isRunning) handler.postDelayed(this, 1200L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_models)
        container = findViewById(R.id.models_container)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
        if (ModelDownloadService.isRunning) handler.postDelayed(poller, 1200L)
    }

    override fun onPause() {
        handler.removeCallbacks(poller)
        super.onPause()
    }

    private fun render() {
        container.removeAllViews()

        container.addView(TextView(this).apply {
            text = getString(R.string.models_title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
            setTextColor(getColor(R.color.on_surface))
        })

        container.addView(TextView(this).apply {
            text = getString(R.string.models_intro)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            setTextColor(getColor(R.color.on_surface_variant))
            setPadding(0, resources.getDimensionPixelSize(R.dimen.gap), 0,
                resources.getDimensionPixelSize(R.dimen.gap_large))
        })

        ModelCatalog.all.forEach { container.addView(row(it)) }
    }

    private fun row(spec: ModelSpec): View {
        val ready = spec.bundled || ModelStore.isReady(this, spec.id)
        val active = Prefs.model(this) == spec.id
        val downloading = ModelDownloadService.isRunning && Prefs.pendingModel(this) == spec.id

        val view = layoutInflater.inflate(R.layout.item_model, container, false)
        view.findViewById<TextView>(R.id.model_label).text = spec.label
        view.findViewById<TextView>(R.id.model_detail).text = spec.detail

        val statusView = view.findViewById<TextView>(R.id.model_status)
        val status = when {
            downloading -> getString(R.string.models_downloading)
            active -> getString(R.string.models_active)
            ready -> getString(R.string.models_ready, ModelStore.sizeMb(this, spec.id))
            else -> ModelDownloadService.lastResult
                ?.takeIf { Prefs.pendingModel(this) == spec.id }
                ?: getString(R.string.models_missing, spec.approxMb)
        }
        statusView.text = status
        statusView.setTextColor(
            getColor(if (active) R.color.brand else R.color.muted)
        )

        view.findViewById<View>(R.id.model_progress).visibility =
            if (downloading) View.VISIBLE else View.GONE

        val use = view.findViewById<Button>(R.id.btn_use)
        val download = view.findViewById<Button>(R.id.btn_download)
        val delete = view.findViewById<Button>(R.id.btn_delete)

        if (downloading) {
            use.visibility = View.GONE
            download.visibility = View.GONE
            delete.visibility = View.GONE
            return view
        }

        if (ready && !active) {
            use.visibility = View.VISIBLE
            use.setOnClickListener {
                Prefs.setModel(this, spec.id)
                OnDeviceAsr.release()
                render()
            }
        }

        if (!spec.bundled && !ready) {
            download.visibility = View.VISIBLE
            download.setOnClickListener { startDownload(spec) }
        }

        if (!spec.bundled && ready) {
            delete.visibility = View.VISIBLE
            delete.setOnClickListener {
                ModelStore.delete(this, spec.id)
                if (Prefs.model(this) == spec.id) {
                    Prefs.setModel(this, ModelCatalog.MOONSHINE.id)
                }
                OnDeviceAsr.release()
                render()
            }
        }

        return view
    }

    private fun startDownload(spec: ModelSpec) {
        val freeMb = StatFs(filesDir.absolutePath).availableBytes / (1024 * 1024)
        val needed = (spec.approxMb * 1.9).toInt() + 50
        if (freeMb < needed) {
            Toast.makeText(
                this, getString(R.string.models_no_space, needed, freeMb), Toast.LENGTH_LONG
            ).show()
            return
        }
        Prefs.setPendingModel(this, spec.id)
        ModelDownloadService.start(this, spec.id)
        handler.postDelayed(poller, 800L)
    }
}
