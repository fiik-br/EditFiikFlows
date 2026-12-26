package com.fiik.EditFlows

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fiik.EditFlows.audio.AudioPlayerController
import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.databinding.ActivityMainBinding
import com.fiik.EditFlows.io.AudioImporter
import com.fiik.EditFlows.io.ExportFormat
import com.fiik.EditFlows.io.ImageExporter
import com.fiik.EditFlows.io.ImageImporter
import com.fiik.EditFlows.io.VideoExportOptions
import com.fiik.EditFlows.io.VideoPresets
import com.fiik.EditFlows.io.VideoQuality
import com.fiik.EditFlows.io.VideoResolution
import com.fiik.EditFlows.render.RasterLimitException
import com.fiik.EditFlows.share.MediaShare
import com.fiik.EditFlows.timeline.TimeFormat
import com.fiik.EditFlows.ui.EditorToolsController
import com.fiik.EditFlows.ui.EffectsToolsController
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.google.android.material.snackbar.Snackbar
import com.fiik.EditFlows.model.DurationInput
import com.fiik.EditFlows.model.EditorDocument
import java.util.Timer
import java.util.TimerTask
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var toolsController: EditorToolsController
    private lateinit var effectsController: EffectsToolsController
    private lateinit var audioPlayer: AudioPlayerController
    private var displayedAudioUri: String? = null
    private var displayedAudioStart: Long? = null
    private var displayedAudioSegments: List<AudioSegment>? = null
    private var audioPeaks: List<Float> = emptyList()
    private val viewModel: EditorViewModel by viewModels()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var autosaveTimer: Timer? = null

    private var pendingExportFormat: ExportFormat? = null
    private var pendingVideoOptions: VideoExportOptions? = null

    private var playing = false
    private var playbackStartUptime = 0L
    private var playbackStartHead = 0L
    private var lastPlaybackUiTick = 0L

    private var videoRunning = false
    private var videoDialog: AlertDialog? = null
    private var videoProgressBar: ProgressBar? = null
    private var videoProgressLabel: TextView? = null

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importImage(uri)
    }

    private val pickAudio = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importAudio(uri)
    }

    private val storagePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val format = pendingExportFormat
        val videoOptions = pendingVideoOptions
        pendingExportFormat = null
        pendingVideoOptions = null
        when {
            !granted -> Snackbar.make(
                binding.root,
                R.string.storage_permission_error,
                Snackbar.LENGTH_LONG
            ).show()
            format != null -> exportImage(format)
            videoOptions != null -> viewModel.startVideoExport(videoOptions)
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!playing) return
            val state = viewModel.state.value
            if (state == null) {
                pausePlayback()
                return
            }
            val elapsed = SystemClock.uptimeMillis() - playbackStartUptime
            val target = playbackStartHead + elapsed
            if (target >= state.durationMs) {
                viewModel.setPlayhead(state.durationMs)
                pausePlayback()
                return
            }
            if (target - lastPlaybackUiTick >= PLAYBACK_UI_INTERVAL_MS) {
                lastPlaybackUiTick = target
                viewModel.setPlayhead(target)
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExportFormat = savedInstanceState
            ?.getString(EXPORT_FORMAT_KEY)
            ?.let(ExportFormat::valueOf)
        @Suppress("DEPRECATION")
        pendingVideoOptions = savedInstanceState
            ?.getSerializable(VIDEO_OPTIONS_KEY) as? VideoExportOptions

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val projectId = intent.getStringExtra(EXTRA_PROJECT_ID)
        if (projectId != null) {
            viewModel.openProject(projectId)
        } else {
            viewModel.createProject(EditorDocument.DEFAULT_DURATION_MS)
        }
        viewModel.state.observe(this, ::renderState)

        binding.importButton.setOnClickListener { confirmImageReplacement() }
        binding.exportButton.setOnClickListener { showExportDialog() }
        binding.undoButton.setOnClickListener {
            pausePlayback()
            viewModel.undo()
        }
        binding.redoButton.setOnClickListener {
            pausePlayback()
            viewModel.redo()
        }
        binding.timelinePanel.addTextButton.setOnClickListener { viewModel.addText() }
        binding.editorView.onLayerSelected = viewModel::selectLayer
        binding.editorView.onPixelSampled = { color -> viewModel.updateSelected { it.copy(color = color) } }
        binding.editorView.onMaskEditStarted = { viewModel.beginMaskEdit() }
        binding.editorView.onMaskEdited = { viewModel.onMaskStrokeFinished() }
        binding.editorView.onBlankTouched = viewModel::clearSelection
        binding.editorView.onLayerEdited = viewModel::updateLayer
        binding.editorView.onRenderError = {
            Snackbar.make(binding.root, R.string.text_memory_error, Snackbar.LENGTH_LONG).show()
        }
        setupTimelineControls()
        toolsController = EditorToolsController(binding, viewModel)
        effectsController = EffectsToolsController(binding, viewModel)
        audioPlayer = AudioPlayerController(this)
        audioPlayer.onError = {
            if (!isDestroyed) {
                Snackbar.make(binding.root, R.string.audio_playback_error, Snackbar.LENGTH_SHORT)
                    .show()
            }
        }

        viewModel.videoExport.observe(this, ::renderVideoState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXPORT_FORMAT_KEY, pendingExportFormat?.name)
        outState.putSerializable(VIDEO_OPTIONS_KEY, pendingVideoOptions)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        startAutosaveTimer()
    }

    override fun onPause() {
        pausePlayback()
        cancelAutosaveTimer()
        viewModel.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        pausePlayback()
        audioPlayer.release()
        videoDialog?.dismiss()
        videoDialog = null
        super.onDestroy()
    }

    private fun startAutosaveTimer() {
        cancelAutosaveTimer()
        autosaveTimer = Timer().apply {
            scheduleAtFixedRate(
                object : TimerTask() {
                    override fun run() {
                        mainHandler.post {
                            if (viewModel.state.value?.projectReady == true) {
                                viewModel.saveNow(force = false)
                            }
                        }
                    }
                },
                AUTOSAVE_INTERVAL_MS,
                AUTOSAVE_INTERVAL_MS
            )
        }
    }

    private fun cancelAutosaveTimer() {
        autosaveTimer?.cancel()
        autosaveTimer = null
    }

    private fun setupTimelineControls() {
        binding.timelinePanel.timelineView.onSeek = { time ->
            viewModel.setPlayhead(time)
            if (playing) audioPlayer.startAt(time)
        }
        binding.timelinePanel.timelineView.onLayerSelected = viewModel::selectLayer
        binding.timelinePanel.timelineView.onClipChanged = { id, start, end ->
            viewModel.updateClip(id, start, end)
        }
        binding.timelinePanel.timelineView.onLayerActions = { id ->
            showLayerActions(id, binding.timelinePanel.timelineView)
        }
        binding.timelinePanel.timelineView.onKeyframeRemove = { id, time ->
            if (viewModel.removeKeyframe(id, time)) {
                Snackbar.make(binding.root, R.string.keyframe_removed, Snackbar.LENGTH_SHORT).show()
            }
        }
        binding.timelinePanel.timelineView.onAudioChanged = { track ->
            viewModel.updateAudio { track }
        }
        binding.timelinePanel.timelineView.onAudioRangeSelected = ::confirmAudioCut
        binding.timelinePanel.playButton.setOnClickListener {
            if (playing) pausePlayback() else startPlayback()
        }
        binding.timelinePanel.keyframeButton.setOnClickListener(::showKeyframeMenu)
        binding.timelinePanel.durationButton.setOnClickListener { showDurationDialog() }
        binding.timelinePanel.musicButton.setOnClickListener { showMusicMenu(it) }
        binding.timelinePanel.zoomInButton.setOnClickListener {
            binding.timelinePanel.timelineView.zoomIn()
        }
        binding.timelinePanel.zoomOutButton.setOnClickListener {
            binding.timelinePanel.timelineView.zoomOut()
        }
        binding.timelinePanel.timelineScroll.setOnScrollChangeListener { v, _, _, _, _ ->
            val scroll = v as android.widget.HorizontalScrollView
            binding.timelinePanel.timelineView.setVisibleWindow(
                scroll.scrollX.toFloat(),
                (scroll.scrollX + scroll.width).toFloat()
            )
        }
    }

    private fun startPlayback() {
        val state = viewModel.state.value ?: return
        if (!state.hasImage) return
        playing = true
        playbackStartHead = if (state.playheadMs >= state.durationMs) 0L else state.playheadMs
        if (state.playheadMs >= state.durationMs) viewModel.setPlayhead(0L)
        playbackStartUptime = SystemClock.uptimeMillis()
        lastPlaybackUiTick = 0L
        binding.timelinePanel.playButton.text = getString(R.string.pause_symbol)
        binding.timelinePanel.playButton.contentDescription = getString(R.string.pause)
        audioPlayer.startAt(viewModel.currentPlayheadMs)
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun pausePlayback() {
        if (!playing) return
        playing = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        audioPlayer.pause()
        binding.timelinePanel.playButton.text = getString(R.string.play_symbol)
        binding.timelinePanel.playButton.contentDescription = getString(R.string.play)
    }

    private fun followPlayhead(state: EditorUiState) {
        val x = binding.timelinePanel.timelineView.timeToPixel(state.playheadMs)
        val scroll = binding.timelinePanel.timelineScroll
        val margin = (32f * resources.displayMetrics.density)
        val visibleStart = scroll.scrollX
        val visibleEnd = visibleStart + scroll.width
        if (x < visibleStart + margin || x > visibleEnd - margin) {
            val target = (x - scroll.width * 0.35f).toInt().coerceAtLeast(0)
            scroll.scrollTo(target, 0)
        }
    }

    private fun confirmImageReplacement() {
        if (viewModel.state.value?.layers?.isNotEmpty() == true) {
            AlertDialog.Builder(this)
                .setTitle(R.string.replace_title)
                .setMessage(R.string.replace_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.replace) { _, _ -> openImagePicker() }
                .show()
        } else {
            openImagePicker()
        }
    }

    private fun openImagePicker() {
        pickImage.launch(arrayOf("image/*"))
    }

    internal fun importImage(uri: Uri) {
        pausePlayback()
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: SecurityException) {
            Log.w("Text3DEditor", "Permissão persistente não oferecida", error)
        }
        viewModel.setBusy(true)
        viewModel.executeIo {
            try {
                val bitmap = ImageImporter(contentResolver).import(uri)
                mainHandler.post {
                    val hadMask = viewModel.mask != null
                    viewModel.setImage(uri, bitmap)
                    if (hadMask && !isDestroyed) {
                        Snackbar.make(
                            binding.root,
                            R.string.mask_cleared_on_image,
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                    viewModel.saveNow(force = true)
                    viewModel.setBusy(false)
                }
            } catch (_: OutOfMemoryError) {
                showImportError(R.string.image_memory_error)
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao importar", error)
                showImportError(R.string.image_open_error)
            }
        }
    }

    private fun importAudio(uri: Uri) {
        viewModel.setBusy(true)
        viewModel.executeIo {
            try {
                val imported = AudioImporter(this).import(uri)
                mainHandler.post {
                    audioPeaks = imported.peaks
                    viewModel.setAudioPeaks(audioPeaks)
                    val id = viewModel.projectId ?: return@post
                    val savedFile = viewModel.store.copyAudio(id, uri)
                    val track = if (savedFile != null) {
                        imported.track.copy(uri = savedFile.toURI().toString())
                    } else {
                        imported.track
                    }
                    viewModel.setAudio(track)
                    viewModel.saveNow(force = true)
                    viewModel.setBusy(false)
                }
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao importar áudio", error)
                showImportError(R.string.audio_import_error)
            }
        }
    }

    private fun showMusicMenu(anchor: View) {
        val audio = viewModel.state.value?.audio
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.music_actions, menu)
            menu.findItem(R.id.actionMusicVolume).isEnabled = audio != null
            menu.findItem(R.id.actionCutAudio).isEnabled = audio != null
            menu.findItem(R.id.actionRemoveMusic).isEnabled = audio != null
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.actionAddMusic -> pickAudio.launch(arrayOf("audio/*"))
                    R.id.actionMusicVolume -> showVolumeDialog()
                    R.id.actionCutAudio -> {
                        binding.timelinePanel.timelineView.beginAudioSelection()
                        Snackbar.make(
                            binding.root,
                            R.string.cut_audio_hint,
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                    R.id.actionRemoveMusic -> {
                        audioPeaks = emptyList()
                        binding.timelinePanel.timelineView.clearAudioSelection()
                        viewModel.clearAudio()
                    }
                }
                true
            }
            show()
        }
    }

    private fun confirmAudioCut(startMs: Long, endMs: Long) {
        if (endMs - startMs < AudioTrack.MIN_CLIP_MS) {
            Snackbar.make(binding.root, R.string.cut_audio_invalid, Snackbar.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.cut_audio_title)
            .setMessage(
                getString(
                    R.string.cut_audio_summary,
                    TimeFormat.clock(startMs),
                    TimeFormat.clock(endMs),
                    TimeFormat.clock(endMs - startMs)
                )
            )
            .setNegativeButton(R.string.cancel) { _, _ ->
                binding.timelinePanel.timelineView.clearAudioSelection()
            }
            .setPositiveButton(R.string.cut_audio_confirm) { _, _ ->
                pausePlayback()
                binding.timelinePanel.timelineView.clearAudioSelection()
                if (!viewModel.rippleDelete(startMs, endMs)) {
                    Snackbar.make(binding.root, R.string.cut_audio_invalid, Snackbar.LENGTH_SHORT)
                        .show()
                }
            }
            .show()
    }

    private fun showVolumeDialog() {
        val audio = viewModel.state.value?.audio ?: return
        val density = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (24f * density).roundToInt(),
                (8f * density).roundToInt(),
                (24f * density).roundToInt(),
                0
            )
        }
        val label = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            textSize = 14f
        }
        val slider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 100f
            stepSize = 1f
            value = (audio.volume * 100f).roundToInt().toFloat().coerceIn(0f, 100f)
        }
        label.text = getString(R.string.music_volume)
        slider.addOnChangeListener { _, value, _ ->
            label.text = getString(R.string.music_volume) + " ${value.roundToInt()}%"
        }
        container.addView(label)
        container.addView(slider)
        AlertDialog.Builder(this)
            .setTitle(R.string.music_volume)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.apply) { _, _ ->
                val volume = slider.value / 100f
                viewModel.updateAudio { it.copy(volume = volume) }
                audioPlayer.setVolume(volume)
            }
            .show()
    }

    private fun showImportError(message: Int) {
        mainHandler.post {
            viewModel.setBusy(false)
            if (!isDestroyed) {
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showExportDialog() {
        if (viewModel.background == null) {
            Snackbar.make(binding.root, R.string.no_image_error, Snackbar.LENGTH_SHORT).show()
            return
        }
        val options = arrayOf(
            getString(R.string.export_png),
            getString(R.string.export_jpg),
            getString(R.string.export_video)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.export_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> requestExportImage(ExportFormat.PNG)
                    1 -> requestExportImage(ExportFormat.JPEG)
                    2 -> showVideoOptionsDialog()
                }
            }
            .show()
    }

    private fun requestExportImage(format: ExportFormat) {
        if (needsStoragePermission()) {
            pendingVideoOptions = null
            pendingExportFormat = format
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            exportImage(format)
        }
    }

    private fun exportImage(format: ExportFormat) {
        val background = viewModel.background ?: return
        val layers = viewModel.exportSnapshot()
        val timeMs = viewModel.currentPlayheadMs
        viewModel.setBusy(true)
        viewModel.executeIo {
            try {
                val uri = ImageExporter(this).export(background, layers, format, timeMs)
                showExportResult(R.string.export_success, uri, format.mimeType)
            } catch (_: OutOfMemoryError) {
                showExportResult(R.string.export_memory_error)
            } catch (_: RasterLimitException) {
                showExportResult(R.string.text_memory_error)
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao exportar imagem", error)
                showExportResult(R.string.export_error)
            }
        }
    }

    private fun showExportResult(message: Int, shareUri: Uri? = null, mimeType: String? = null) {
        mainHandler.post {
            viewModel.setBusy(false)
            if (!isDestroyed) {
                val snackbar = Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
                if (shareUri != null && mimeType != null) {
                    snackbar.setAction(R.string.share) { shareMedia(shareUri, mimeType) }
                }
                snackbar.show()
            }
        }
    }

    private fun shareMedia(uri: Uri, mimeType: String) {
        try {
            startActivity(MediaShare.chooser(this, uri, mimeType))
        } catch (error: Exception) {
            Log.e("Text3DEditor", "Nenhum app para compartilhar", error)
            if (!isDestroyed) {
                Snackbar.make(binding.root, R.string.share_unavailable, Snackbar.LENGTH_LONG)
                    .show()
            }
        }
    }

    private fun showVideoOptionsDialog() {
        val background = viewModel.background ?: return
        pausePlayback()
        val panel = buildVideoOptionsPanel(background.width, background.height)
        AlertDialog.Builder(this)
            .setTitle(R.string.export_video_title)
            .setView(panel.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.export_image) { _, _ ->
                requestVideoExport(panel.buildOptions())
            }
            .show()
    }

    private fun requestVideoExport(options: VideoExportOptions) {
        if (needsStoragePermission()) {
            pendingExportFormat = null
            pendingVideoOptions = options
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.startVideoExport(options)
        }
    }

    private fun needsStoragePermission(): Boolean {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
    }

    private fun showKeyframeMenu(anchor: View) {
        pausePlayback()
        val state = viewModel.state.value ?: return
        val layer = state.layers.firstOrNull { it.id == state.selectedId } ?: return
        if (!viewModel.selectedLayerInClip()) {
            Snackbar.make(
                binding.root,
                R.string.keyframe_outside_clip,
                Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val hasKeyframe = viewModel.hasKeyframeAtPlayhead()
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.keyframe_actions, menu)
            menu.findItem(R.id.actionAddKeyframe).title = getString(
                if (hasKeyframe) R.string.update_keyframe else R.string.add_keyframe
            )
            menu.findItem(R.id.actionRemoveKeyframe).isEnabled = hasKeyframe
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.actionAddKeyframe -> {
                        if (viewModel.addKeyframeAtPlayhead()) {
                            Snackbar.make(
                                binding.root,
                                R.string.keyframe_added,
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                    }
                    R.id.actionRemoveKeyframe -> {
                        if (viewModel.removeKeyframe(layer.id, viewModel.currentPlayheadMs)) {
                            Snackbar.make(
                                binding.root,
                                R.string.keyframe_removed,
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                true
            }
            show()
        }
    }

    private fun showDurationDialog() {
        pausePlayback()
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        fun addField(labelText: String): EditText {
            val label = TextView(this).apply {
                setText(labelText)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 14f
            }
            container.addView(label)
            val input = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                    android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            container.addView(input)
            return input
        }
        val minutesInput = addField(getString(R.string.duration_minutes))
        val secondsInput = addField(getString(R.string.duration_seconds))

        val status = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 13f
        }
        container.addView(status)
        fun syncStatus() {
            val parsed = DurationInput.parse(
                minutesInput.text.toString(),
                secondsInput.text.toString()
            )
            status.text = getString(R.string.duration_value_long, TimeFormat.clock(parsed ?: 0))
        }
        fun setFromMs(durationMs: Long) {
            val (minutes, seconds) = DurationInput.format(durationMs)
            minutesInput.setText(minutes)
            secondsInput.setText(seconds)
            syncStatus()
        }
        setFromMs(viewModel.durationMs)

        val audio = viewModel.state.value?.audio
        val shortcuts = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun shortcut(durationMs: Long, textRes: Int) {
            shortcuts.addView(MaterialButton(this).apply {
                setText(textRes)
                setOnClickListener { setFromMs(durationMs) }
            })
        }
        shortcut(10_000L, R.string.duration_10_seconds_action)
        shortcut(30_000L, R.string.duration_30_seconds_action)
        shortcut(60_000L, R.string.duration_1_minute_action)
        shortcut(180_000L, R.string.duration_3_minutes_action)
        audio?.durationMs?.takeIf { it > 1_000L }?.let { durationMs ->
            shortcuts.addView(MaterialButton(this).apply {
                setText(R.string.duration_use_music)
                setOnClickListener { setFromMs(durationMs) }
            })
        }
        container.addView(shortcuts)

        AlertDialog.Builder(this)
            .setTitle(R.string.duration_title)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.apply) { _, _ ->
                val parsed = DurationInput.parse(
                    minutesInput.text.toString(),
                    secondsInput.text.toString()
                )
                if (parsed != null) {
                    viewModel.setDuration(parsed)
                } else {
                    Snackbar.make(
                        binding.root,
                        R.string.duration_range_error,
                        Snackbar.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun buildVideoOptionsPanel(sourceWidth: Int, sourceHeight: Int): VideoOptionsPanel {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), 0)
        }
        fun addLabel(text: String) {
            root.addView(TextView(this).apply {
                this.text = text
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 12f
                setPadding(0, dp(10), 0, dp(2))
            })
        }

        val resolutionSpinner = Spinner(this)
        val resolutionLabels = VideoResolution.values().map { preset ->
            val (width, height) = VideoPresets.dimensions(preset, sourceWidth, sourceHeight)
            getString(
                R.string.video_resolution_option,
                resolutionLabel(preset),
                width,
                height
            )
        }
        resolutionSpinner.adapter = spinnerAdapter(resolutionLabels)
        addLabel(getString(R.string.video_resolution))
        root.addView(resolutionSpinner)

        val fpsSpinner = Spinner(this)
        fpsSpinner.adapter = spinnerAdapter(FPS_OPTIONS.map { getString(R.string.video_fps, it) })
        fpsSpinner.setSelection(1)
        addLabel(getString(R.string.video_fps_label))
        root.addView(fpsSpinner)

        val qualitySpinner = Spinner(this)
        qualitySpinner.adapter = spinnerAdapter(
            listOf(
                getString(R.string.quality_high),
                getString(R.string.quality_medium),
                getString(R.string.quality_low)
            )
        )
        addLabel(getString(R.string.video_quality))
        root.addView(qualitySpinner)

        root.addView(TextView(this).apply {
            text = getString(
                R.string.video_duration_summary,
                TimeFormat.clock(viewModel.durationMs)
            )
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 12f
            setPadding(0, dp(12), 0, 0)
        })

        return VideoOptionsPanel(
            root,
            resolutionSpinner,
            fpsSpinner,
            qualitySpinner,
            sourceWidth,
            sourceHeight
        )
    }

    private fun spinnerAdapter(items: List<String>): ArrayAdapter<String> {
        return ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun resolutionLabel(preset: VideoResolution): String = when (preset) {
        VideoResolution.ORIGINAL -> getString(R.string.resolution_original)
        VideoResolution.P1080 -> "1080p"
        VideoResolution.P720 -> "720p"
        VideoResolution.P480 -> "480p"
    }

    private fun renderState(state: EditorUiState) {
        binding.headerTitle.text = state.projectName ?: getString(R.string.app_name)
        val saveStatus = state.saveState.status
        binding.headerSaveStatus.text =
            if (saveStatus == R.string.save_status_saved && state.saveState.savedAtMs != null) {
                getString(saveStatus) + " " + TimeFormat.clock(state.saveState.savedAtMs)
            } else {
                getString(saveStatus)
            }
        binding.goBackButton.setOnClickListener { finish() }
        binding.editorView.setContent(viewModel.background, state.layers, state.selectedId)
        binding.editorView.setMask(viewModel.mask, state.maskEffectEnabled)
        binding.editorView.setPlayhead(state.playheadMs)
        binding.timelinePanel.timelineView.setContent(
            state.layers,
            state.selectedId,
            state.playheadMs,
            state.durationMs
        )
        if (state.audio == null && audioPeaks.isNotEmpty()) audioPeaks = emptyList()
        binding.timelinePanel.timelineView.setAudio(state.audio, audioPeaks)
        val audio = state.audio
        val playbackChanged = if (audio == null) {
            displayedAudioUri != null
        } else {
            displayedAudioUri != audio.uri ||
                displayedAudioStart != audio.startMs ||
                displayedAudioSegments != audio.segments
        }
        if (playbackChanged) {
            displayedAudioUri = audio?.uri
            displayedAudioStart = audio?.startMs
            displayedAudioSegments = audio?.segments
            if (audio != null) {
                audioPlayer.prepare(audio)
                if (playing) audioPlayer.startAt(state.playheadMs)
            } else {
                audioPlayer.release()
            }
        }
        binding.timelinePanel.timeLabel.text = getString(
            R.string.timeline_time_format,
            TimeFormat.clock(state.playheadMs),
            TimeFormat.clock(state.durationMs)
        )
        binding.timelinePanel.playButton.isEnabled = state.hasImage && !state.busy && !videoRunning
        binding.timelinePanel.playButton.text = getString(
            if (playing) R.string.pause_symbol else R.string.play_symbol
        )

        val selected = state.layers.firstOrNull { it.id == state.selectedId }
        val resolved = selected?.resolveAt(state.playheadMs)
        binding.toolPanel.visibility = if (selected == null) View.GONE else View.VISIBLE
        if (!binding.editorView.eyedropperActive) {
            binding.toolsStyle.eyedropperButton.isChecked = false
        }
        toolsController.render(
            resolved,
            min(viewModel.imageWidth, viewModel.imageHeight).toFloat()
        )
        effectsController.render(resolved, state.durationMs)
        updateEnabledControls(state)
        if (playing) followPlayhead(state)
    }

    private fun updateEnabledControls(state: EditorUiState) {
        val locked = state.busy || videoRunning
        binding.importButton.isEnabled = !locked
        binding.exportButton.isEnabled = state.hasImage && !locked
        binding.undoButton.isEnabled = state.canUndo && !locked
        binding.redoButton.isEnabled = state.canRedo && !locked
        binding.timelinePanel.addTextButton.isEnabled = state.hasImage && !locked
        binding.timelinePanel.playButton.isEnabled = state.hasImage && !locked
        binding.timelinePanel.durationButton.isEnabled = state.hasImage && !locked
        binding.timelinePanel.musicButton.isEnabled = !locked
        binding.timelinePanel.keyframeButton.isEnabled = state.selectedId != null && !locked
        binding.timelinePanel.timelineView.alpha = if (locked) 0.6f else 1f
    }

    private fun renderVideoState(state: VideoExportState) {
        when (state) {
            is VideoExportState.Running -> {
                videoRunning = true
                showOrUpdateVideoDialog(state.progress)
            }
            is VideoExportState.Success -> {
                videoRunning = false
                dismissVideoDialog()
                viewModel.consumeVideoExportResult()
                Snackbar.make(binding.root, R.string.video_export_success, Snackbar.LENGTH_LONG)
                    .setAction(R.string.share) { shareMedia(state.uri, "video/mp4") }
                    .show()
            }
            is VideoExportState.Failure -> {
                videoRunning = false
                dismissVideoDialog()
                viewModel.consumeVideoExportResult()
                val message = when (state.reason) {
                    VideoExportFailure.MEMORY -> R.string.export_memory_error
                    VideoExportFailure.ENCODER -> R.string.video_export_error
                    VideoExportFailure.AUDIO -> R.string.audio_export_error
                    VideoExportFailure.UNKNOWN -> R.string.video_export_error
                }
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
            VideoExportState.Cancelled -> {
                videoRunning = false
                dismissVideoDialog()
                viewModel.consumeVideoExportResult()
                Snackbar.make(binding.root, R.string.export_cancelled, Snackbar.LENGTH_SHORT).show()
            }
            VideoExportState.Idle -> {
                videoRunning = false
                dismissVideoDialog()
            }
        }
        viewModel.state.value?.let(::updateEnabledControls)
    }

    private fun showOrUpdateVideoDialog(progress: Float) {
        val bar = videoProgressBar
        val label = videoProgressLabel
        if (videoDialog == null || bar == null || label == null) {
            val density = resources.displayMetrics.density
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(
                    (24f * density).roundToInt(),
                    (16f * density).roundToInt(),
                    (24f * density).roundToInt(),
                    0
                )
            }
            val progressText = TextView(this).apply {
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 13f
            }
            val progressBar = ProgressBar(
                this,
                null,
                android.R.attr.progressBarStyleHorizontal
            ).apply {
                max = 1000
                isIndeterminate = false
            }
            container.addView(progressText)
            container.addView(progressBar)
            val dialog = AlertDialog.Builder(this)
                .setTitle(R.string.exporting_video)
                .setView(container)
                .setNegativeButton(R.string.cancel_export, null)
                .create()
            dialog.setCancelable(false)
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                    it.isEnabled = false
                    videoProgressLabel?.text = getString(R.string.cancelling_export)
                    viewModel.cancelVideoExport()
                }
            }
            dialog.show()
            videoDialog = dialog
            videoProgressBar = progressBar
            videoProgressLabel = progressText
        }
        val percent = (progress * 100f).roundToInt().coerceIn(0, 100)
        videoProgressBar?.progress = (progress * 1000f).roundToInt().coerceIn(0, 1000)
        videoProgressLabel?.text = getString(R.string.video_progress, percent)
    }

    private fun dismissVideoDialog() {
        videoDialog?.dismiss()
        videoDialog = null
        videoProgressBar = null
        videoProgressLabel = null
    }

    private fun showLayerActions(id: Long, anchor: View) {
        val layer = viewModel.state.value?.layers?.firstOrNull { it.id == id } ?: return
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.layer_actions, menu)
            menu.findItem(R.id.actionToggleVisibility).title = getString(
                if (layer.visible) R.string.hide_layer else R.string.show_layer
            )
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.actionRename -> showRenameDialog(id)
                    R.id.actionDuplicate -> viewModel.duplicateLayer(id)
                    R.id.actionMoveForward -> viewModel.moveLayer(id, true)
                    R.id.actionMoveBackward -> viewModel.moveLayer(id, false)
                    R.id.actionToggleVisibility -> viewModel.setLayerVisible(id, !layer.visible)
                    R.id.actionDelete -> confirmDeleteLayer(id)
                }
                true
            }
            show()
        }
    }

    private fun showRenameDialog(id: Long) {
        val layer = viewModel.state.value?.layers?.firstOrNull { it.id == id } ?: return
        val input = EditText(this).apply {
            setText(layer.name)
            setSelection(text.length)
            hint = getString(R.string.layer_name)
            setSingleLine()
            setPadding(48, 32, 48, 16)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.rename_layer)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString()
                if (name.isBlank()) {
                    Snackbar.make(binding.root, R.string.empty_layer_name, Snackbar.LENGTH_SHORT).show()
                } else {
                    viewModel.renameLayer(id, name)
                }
            }
            .show()
    }

    private fun confirmDeleteLayer(id: Long) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_layer_title)
            .setMessage(R.string.delete_layer_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> viewModel.deleteLayer(id) }
            .show()
    }

    private class VideoOptionsPanel(
        val root: LinearLayout,
        private val resolutionSpinner: Spinner,
        private val fpsSpinner: Spinner,
        private val qualitySpinner: Spinner,
        private val sourceWidth: Int,
        private val sourceHeight: Int
    ) {
        fun buildOptions(): VideoExportOptions {
            val resolution = VideoResolution.values()
                .getOrElse(resolutionSpinner.selectedItemPosition) { VideoResolution.ORIGINAL }
            val fps = FPS_OPTIONS.getOrElse(fpsSpinner.selectedItemPosition) { 30 }
            val quality = VideoQuality.values()
                .getOrElse(qualitySpinner.selectedItemPosition) { VideoQuality.HIGH }
            return VideoPresets.options(resolution, fps, quality, sourceWidth, sourceHeight)
        }
    }

    companion object {
        const val EXPORT_FORMAT_KEY = "pending_export_format"
        const val VIDEO_OPTIONS_KEY = "pending_video_options"
        const val PLAYBACK_UI_INTERVAL_MS = 30L
        const val AUTOSAVE_INTERVAL_MS = 5_000L
        val FPS_OPTIONS = intArrayOf(24, 30, 60)
        const val EXTRA_PROJECT_ID = "extra_project_id"
    }
}
