package com.fiik.EditFlows

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.io.AudioExporter
import com.fiik.EditFlows.io.ProjectAudio
import com.fiik.EditFlows.io.ProjectData
import com.fiik.EditFlows.io.ProjectMedia
import com.fiik.EditFlows.io.ProjectStore
import com.fiik.EditFlows.io.VideoExportCancelledException
import com.fiik.EditFlows.io.VideoExportOptions
import com.fiik.EditFlows.io.VideoExporter
import com.fiik.EditFlows.model.EditorDocument
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.model.UndoHistory
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.roundToInt

data class EditorUiState(
    val layers: List<TextLayer> = emptyList(),
    val selectedId: Long? = null,
    val hasImage: Boolean = false,
    val busy: Boolean = false,
    val playheadMs: Long = 0L,
    val durationMs: Long = EditorDocument.DEFAULT_DURATION_MS,
    val audio: AudioTrack? = null,
    val audioPeaks: List<Float> = emptyList(),
    val projectName: String? = null,
    val projectReady: Boolean = false,
    val maskEffectEnabled: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saveState: ProjectSaveState = ProjectSaveState.Idle
)

/** Estado do salvamento atual do projeto. */
data class ProjectSaveState(
    val status: Int = R.string.save_status_idle,
    val savedAtMs: Long? = null
) {
    companion object {
        val Idle = ProjectSaveState(R.string.save_status_idle, null)
        val Saving = ProjectSaveState(R.string.save_status_saving, null)
        val Saved = ProjectSaveState(R.string.save_status_saved, System.currentTimeMillis())
        val Error = ProjectSaveState(R.string.save_status_error, null)
    }
}

enum class VideoExportFailure { ENCODER, AUDIO, MEMORY, UNKNOWN }

sealed class VideoExportState {
    data object Idle : VideoExportState()
    data class Running(val progress: Float) : VideoExportState()
    data class Success(val uri: Uri) : VideoExportState()
    data class Failure(val reason: VideoExportFailure) : VideoExportState()
    data object Cancelled : VideoExportState()
}

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val document = EditorDocument()
    val store = ProjectStore(application)
    var projectId: String? = null
    private var dirty = false
    private var saving = false
    private val mutableState = MutableLiveData(EditorUiState())
    private val mutableVideoState = MutableLiveData<VideoExportState>(VideoExportState.Idle)
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val videoCancel = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var playheadMs = 0L

    private val history = UndoHistory<HistorySnapshot>()
    private var currentMaskSnapshot: MaskSnapshot? = null
    @Volatile
    private var currentBackgroundFile: String? = null

    @Volatile
    private var backgroundDirty = false

    @Volatile
    private var backgroundVersion = 0

    val state: LiveData<EditorUiState> = mutableState
    val videoExport: LiveData<VideoExportState> = mutableVideoState
    var background: Bitmap? = null
        private set
    var imageUri: Uri? = null
        private set

    /** Máscara de seleção (pincel), na resolução da imagem; null quando não há seleção. */
    var mask: Bitmap? = null
        private set

    /** Quando ligado, o objeto recortado pela máscara desenha por cima dos textos. */
    var maskEffectEnabled: Boolean = false
        private set

    val imageWidth: Int get() = document.imageWidth
    val imageHeight: Int get() = document.imageHeight
    val durationMs: Long get() = document.durationMs
    val currentPlayheadMs: Long get() = playheadMs

    fun setImage(uri: Uri, bitmap: Bitmap) {
        imageUri = uri
        background = bitmap
        backgroundDirty = true
        backgroundVersion++
        document.resetImage(bitmap.width, bitmap.height)
        playheadMs = 0L
        // Uma nova imagem invalida a seleção anterior (dimensões não batem).
        val oldMask = mask
        if (oldMask != null) {
            mask = null
            maskEffectEnabled = false
            oldMask.takeIf { !it.isRecycled }?.recycle()
        }
        currentMaskSnapshot = null
        history.clear()
        markDirty()
        publish()
    }

    fun addText() {
        val before = captureSnapshot()
        if (document.hasImage) {
            val app = getApplication<Application>()
            val id = document.nextIdSnapshot()
            document.addLayer(
                text = app.getString(R.string.default_layer_text),
                name = app.getString(R.string.default_layer_name, id)
            )
        }
        recordIfChanged(before)
        markDirty()
        publish()
    }

    /** --- Projetos --- */

    fun createProject(durationMs: Long = EditorDocument.DEFAULT_DURATION_MS) {
        val defaultName = getApplication<Application>().getString(R.string.default_project_name)
        executeIo {
            openProject(store.create(defaultName, durationMs).id)
        }
    }

    fun openProject(id: String) {
        executeIo {
            val data = store.load(id) ?: return@executeIo
            val decodedBitmap = store.loadBackground(data)
            val maskBitmap = store.loadMask(data)
            val maskSnapshot = maskBitmap?.let { encodeMaskSnapshot(it) }
            val audioTrack = data.audio?.let { audio ->
                AudioTrack(
                    uri = Uri.fromFile(store.audioFile(data.id, audio.file)).toString(),
                    name = audio.name,
                    startMs = audio.startMs,
                    segments = audio.segments,
                    sourceDurationMs = audio.sourceDurationMs,
                    volume = audio.volume
                )
            }
            mainHandler.post {
                projectId = data.id
                name = data.name
                // Usa a imagem decodificada do projeto (não o campo defasado `background`),
                // senão reabrir um projeto salvo com imagem deixaria hasImage=false.
                document.restore(
                    imageWidth = decodedBitmap?.width ?: 0,
                    imageHeight = decodedBitmap?.height ?: 0,
                    durationMs = data.durationMs,
                    layers = data.layers,
                    audio = audioTrack,
                    selectedId = data.selectedId
                )
                background = decodedBitmap
                currentBackgroundFile = data.image?.file
                backgroundDirty = false
                backgroundVersion++
                mask = maskBitmap
                currentMaskSnapshot = if (maskBitmap != null) maskSnapshot else null
                maskEffectEnabled = data.maskEffectEnabled
                audioPeaks = data.audio?.peaks.orEmpty()
                playheadMs = data.playheadMs.coerceIn(0L, data.durationMs)
                history.clear()
                dirty = false
                publish(projectReady = true)
            }
        }
    }

    /** Salva o projeto aberto; com `force = false` só se estiver dirty. */
    fun saveNow(force: Boolean) {
        val id = projectId ?: return
        if (saving) return
        if (!force && !dirty) return
        dirty = false
        saving = true
        publish(saveState = ProjectSaveState.Saving)
        val bgBitmap = background
        val bgFileBefore = currentBackgroundFile
        val needsBackgroundSave = backgroundDirty
        val bgVersion = backgroundVersion
        executeIo {
            try {
                var bgFile = bgFileBefore
                if (bgBitmap != null && !bgBitmap.isRecycled &&
                    (needsBackgroundSave || bgFileBefore == null)
                ) {
                    val media = store.saveBackground(id, bgBitmap)
                    if (media.file.isNotEmpty()) {
                        bgFile = media.file
                        if (bgVersion == backgroundVersion) {
                            currentBackgroundFile = media.file
                            backgroundDirty = false
                        }
                    }
                }
                val currentMask = mask
                if (currentMask != null && !currentMask.isRecycled) {
                    store.saveMask(id, currentMask)
                } else {
                    store.deleteMask(id)
                }
                store.save(buildSnapshot(bgFile ?: ProjectStore.BACKGROUND_FILE))
                mainHandler.post { saving = false; publish(saveState = ProjectSaveState.Saved) }
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao salvar", error)
                dirty = true
                backgroundDirty = true
                mainHandler.post { saving = false; publish(saveState = ProjectSaveState.Error) }
            }
        }
    }

    /** Marca que houve edição; playhead por si só não marca. */
    fun markDirty() {
        dirty = true
    }

    /** Guarda peaks do waveform para persistir com o projeto. */
    fun setAudioPeaks(peaks: List<Float>) {
        audioPeaks = peaks
    }

    /**
     * Devolve a máscara de seleção, criando uma vazia (resolução da imagem)
     * se ainda não existir. Null quando não há imagem.
     */
    fun ensureMask(): Bitmap? {
        val width = document.imageWidth
        val height = document.imageHeight
        if (width <= 0 || height <= 0) return null
        val current = mask
        if (current != null && !current.isRecycled &&
            current.width == width && current.height == height
        ) {
            if (currentMaskSnapshot == null) currentMaskSnapshot = encodeMaskSnapshot(current)
            return current
        }
        current?.takeIf { !it.isRecycled }?.recycle()
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        mask = created
        currentMaskSnapshot = encodeMaskSnapshot(created)
        markDirty()
        return created
    }

    /** Liga/desliga o efeito "texto atrás do objeto". */
    fun setMaskEffectEnabled(enabled: Boolean) {
        if (maskEffectEnabled == enabled) return
        val before = captureSnapshot()
        maskEffectEnabled = enabled
        recordIfChanged(before)
        markDirty()
        publish()
    }

    /** Apaga a seleção (a próxima gravação remove o `mask.png`). */
    fun clearMask() {
        if (mask == null && !maskEffectEnabled) return
        val before = captureSnapshot()
        val current = mask
        mask = null
        maskEffectEnabled = false
        currentMaskSnapshot = null
        recordIfChanged(before)
        markDirty()
        publish()
        current?.takeIf { !it.isRecycled }?.recycle()
    }

    /** Inverte a seleção: onde havia máscara fica livre e vice-versa. */
    fun invertMask() {
        val width = document.imageWidth
        val height = document.imageHeight
        if (width <= 0 || height <= 0) return
        val before = captureSnapshot()
        val current = mask?.takeIf {
            !it.isRecycled && it.width == width && it.height == height
        }
        val inverted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(inverted)
        canvas.drawColor(Color.WHITE)
        if (current != null) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            canvas.drawBitmap(current, 0f, 0f, paint)
        }
        mask = inverted
        currentMaskSnapshot = encodeMaskSnapshot(inverted)
        recordIfChanged(before)
        markDirty()
        publish()
        if (current != null && current !== inverted && !current.isRecycled) current.recycle()
    }

    /** Seleciona a imagem inteira para recorte. */
    fun selectAllMask() {
        val width = document.imageWidth
        val height = document.imageHeight
        if (width <= 0 || height <= 0) return
        val before = captureSnapshot()
        val current = mask?.takeIf {
            !it.isRecycled && it.width == width && it.height == height
        }
        val filled = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(filled).drawColor(Color.WHITE)
        mask = filled
        currentMaskSnapshot = encodeMaskSnapshot(filled)
        recordIfChanged(before)
        markDirty()
        publish()
        if (current != null && current !== filled && !current.isRecycled) current.recycle()
    }

    /**
     * Suaviza as bordas da seleção com um blur barato (downscale + upscale
     * com filtro), mantendo o tamanho original da máscara.
     */
    fun featherMask() {
        val width = document.imageWidth
        val height = document.imageHeight
        if (width <= 0 || height <= 0) return
        val current = mask?.takeIf {
            !it.isRecycled && it.width == width && it.height == height
        } ?: return
        val before = captureSnapshot()
        val maxSide = 256
        val scale = min(0.25f, maxSide.toFloat() / maxOf(width, height))
        val smallWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val smallHeight = (height * scale).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(current, smallWidth, smallHeight, true)
        val softened = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(softened).drawBitmap(
            small,
            null,
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            paint
        )
        if (small !== current && !small.isRecycled) small.recycle()
        mask = softened
        currentMaskSnapshot = encodeMaskSnapshot(softened)
        recordIfChanged(before)
        markDirty()
        publish()
        if (current !== softened && !current.isRecycled) current.recycle()
    }

    /** Registra o estado anterior a um traço do pincel (chamado no ACTION_DOWN). */
    fun beginMaskEdit() {
        val current = mask ?: return
        if (current.isRecycled) return
        if (currentMaskSnapshot == null) currentMaskSnapshot = encodeMaskSnapshot(current)
        history.record(captureSnapshot())
    }

    /** Atualiza o instantâneo da máscara e persiste após terminar um traço. */
    fun onMaskStrokeFinished() {
        val current = mask
        if (current != null && !current.isRecycled) {
            currentMaskSnapshot = encodeMaskSnapshot(current)
        }
        markDirty()
        publish()
        saveNow(force = false)
    }

    private var name: String? = null
    val projectName: String? get() = name
    private var audioPeaks: List<Float> = emptyList()

    private fun buildSnapshot(imageFile: String = ProjectStore.BACKGROUND_FILE): ProjectData {
        val audio = document.audio
        return ProjectData(
            id = projectId ?: "new-project",
            name = name ?: "Projeto",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            durationMs = document.durationMs,
            playheadMs = playheadMs,
            selectedId = document.selectedId,
            image = if (document.hasImage) {
                ProjectMedia(
                    file = imageFile,
                    originalName = null,
                    width = document.imageWidth,
                    height = document.imageHeight
                )
            } else null,
            audio = audio?.let { track ->
                ProjectAudio(
                    file = ProjectStore.AUDIO_FILE,
                    name = track.name,
                    startMs = track.startMs,
                    segments = track.segments,
                    sourceDurationMs = track.sourceDurationMs,
                    volume = track.volume,
                    peaks = audioPeaks
                )
            },
            layers = document.snapshot(),
            mask = mask?.takeIf { !it.isRecycled }
                ?.let { ProjectMedia(ProjectStore.MASK_FILE, null, it.width, it.height) },
            maskEffectEnabled = maskEffectEnabled
        )
    }

    fun selectLayer(id: Long) {
        document.select(id)
        publish()
    }

    fun clearSelection() {
        document.clearSelection()
        publish()
    }

    /**
     * Edita a camada. Se ela já possui keyframes e o playhead está dentro do
     * clipe, o valor também é gravado como keyframe no instante atual —
     * o mesmo comportamento de animação do CapCut.
     */
    fun updateLayer(id: Long, transform: (TextLayer) -> TextLayer) {
        val layer = document.layer(id) ?: return
        val before = captureSnapshot()
        val insideClip = playheadMs >= layer.startTimeMs && playheadMs < layer.endTimeMs
        if (layer.hasKeyframes && insideClip) {
            document.update(id) { base ->
                val editedBase = transform(base)
                val resolved = editedBase.resolveAt(playheadMs)
                val animated = transform(resolved)
                editedBase.withKeyframe(playheadMs, animated)
            }
        } else {
            document.update(id, transform)
        }
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun updateSelected(transform: (TextLayer) -> TextLayer) {
        document.selectedId?.let { updateLayer(it, transform) }
    }

    fun renameLayer(id: Long, name: String) {
        val before = captureSnapshot()
        document.rename(id, name)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun duplicateLayer(id: Long) {
        val before = captureSnapshot()
        val suffix = getApplication<Application>().getString(R.string.project_copy_suffix)
        document.duplicate(id, suffix)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun deleteLayer(id: Long) {
        val before = captureSnapshot()
        document.delete(id)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun moveLayer(id: Long, towardTop: Boolean) {
        val before = captureSnapshot()
        document.move(id, towardTop)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun setLayerVisible(id: Long, visible: Boolean) {
        val before = captureSnapshot()
        document.setVisible(id, visible)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun setPlayhead(timeMs: Long) {
        val clamped = timeMs.coerceIn(0L, document.durationMs)
        if (clamped == playheadMs) return
        playheadMs = clamped
        publish()
    }

    fun setDuration(newDurationMs: Long) {
        val before = captureSnapshot()
        if (document.setDuration(newDurationMs)) {
            playheadMs = playheadMs.coerceAtMost(document.durationMs)
            recordIfChanged(before)
            markDirty()
            publish()
        }
    }

    fun updateClip(id: Long, startMs: Long, endMs: Long) {
        val before = captureSnapshot()
        document.updateClip(id, startMs, endMs)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun addKeyframeAtPlayhead(): Boolean {
        val selected = document.selectedId ?: return false
        val layer = document.layer(selected) ?: return false
        if (playheadMs < layer.startTimeMs || playheadMs > layer.endTimeMs) return false
        val before = captureSnapshot()
        document.addKeyframe(selected, playheadMs)
        recordIfChanged(before)
        markDirty()
        publish()
        return true
    }

    fun removeKeyframe(id: Long, timeMs: Long): Boolean {
        val before = captureSnapshot()
        val removed = document.removeKeyframe(id, timeMs)
        if (removed) {
            recordIfChanged(before)
            markDirty()
            publish()
        }
        return removed
    }

    fun setAudio(track: AudioTrack, peaks: List<Float> = emptyList()) {
        val before = captureSnapshot()
        document.setAudio(track)
        audioPeaks = peaks
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun updateAudio(transform: (AudioTrack) -> AudioTrack) {
        val before = captureSnapshot()
        document.updateAudio(transform)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun rippleDelete(startMs: Long, endMs: Long): Boolean {
        val before = captureSnapshot()
        if (!document.rippleDelete(startMs, endMs)) return false
        val cutDuration = endMs - startMs
        playheadMs = when {
            playheadMs >= endMs -> playheadMs - cutDuration
            playheadMs > startMs -> startMs
            else -> playheadMs
        }.coerceIn(0L, document.durationMs)
        recordIfChanged(before)
        markDirty()
        publish()
        return true
    }

    fun clearAudio() {
        val before = captureSnapshot()
        document.clearAudio()
        audioPeaks = emptyList()
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun addEffect(type: EffectType) {
        val selected = document.selectedId ?: return
        val layer = document.layer(selected) ?: return
        val before = captureSnapshot()
        val start = playheadMs.coerceIn(layer.startTimeMs, layer.endTimeMs)
        val duration = (layer.endTimeMs - start).coerceAtLeast(TextLayer.MIN_EFFECT_MS)
        document.addEffect(selected, type, start, duration)
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun removeEffect(effectId: Long) {
        val before = captureSnapshot()
        document.selectedId?.let { document.removeEffect(it, effectId) }
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun updateEffect(effectId: Long, startMs: Long, durationMs: Long) {
        val before = captureSnapshot()
        document.selectedId?.let { selected ->
            document.updateEffect(selected, effectId) { effect ->
                effect.copy(startMs = startMs, durationMs = durationMs)
            }
        }
        recordIfChanged(before)
        markDirty()
        publish()
    }

    fun hasKeyframeAtPlayhead(): Boolean {
        val selected = document.selectedId ?: return false
        val layer = document.layer(selected) ?: return false
        return layer.keyframes.any { it.timeMs == playheadMs }
    }

    fun selectedLayerInClip(): Boolean {
        val selected = document.selectedId ?: return false
        val layer = document.layer(selected) ?: return false
        return playheadMs >= layer.startTimeMs && playheadMs <= layer.endTimeMs
    }

    fun exportSnapshot(): List<TextLayer> = document.snapshot()

    /** --- Desfazer / refazer --- */

    fun canUndo(): Boolean = history.canUndo

    fun canRedo(): Boolean = history.canRedo

    fun undo(): Boolean {
        val previous = history.undo(captureSnapshot()) ?: return false
        restoreHistorySnapshot(previous)
        return true
    }

    fun redo(): Boolean {
        val next = history.redo(captureSnapshot()) ?: return false
        restoreHistorySnapshot(next)
        return true
    }

    private fun restoreHistorySnapshot(snapshot: HistorySnapshot) {
        document.restoreHistory(
            layers = snapshot.layers,
            durationMs = snapshot.durationMs,
            audio = snapshot.audio,
            selectedId = snapshot.selectedId,
            nextId = snapshot.nextId
        )
        audioPeaks = snapshot.audioPeaks
        playheadMs = snapshot.playheadMs.coerceIn(0L, document.durationMs)
        restoreMask(snapshot.maskSnapshot, snapshot.maskEffectEnabled)
        dirty = true
        publish()
    }

    private fun restoreMask(snapshot: MaskSnapshot?, effectEnabled: Boolean) {
        val oldMask = mask
        maskEffectEnabled = effectEnabled
        if (snapshot == null) {
            mask = null
            currentMaskSnapshot = null
            oldMask?.takeIf { !it.isRecycled }?.recycle()
            return
        }
        val decoded = try {
            BitmapFactory.decodeByteArray(
                snapshot.png,
                0,
                snapshot.png.size,
                BitmapFactory.Options().apply { inScaled = false }
            )
        } catch (_: Exception) {
            null
        }
        if (decoded == null) {
            mask = null
            currentMaskSnapshot = null
            maskEffectEnabled = false
        } else {
            mask = decoded
            currentMaskSnapshot = snapshot
        }
        oldMask?.takeIf { !it.isRecycled && it !== decoded }?.recycle()
    }

    private fun captureSnapshot(): HistorySnapshot = HistorySnapshot(
        layers = document.snapshot(),
        durationMs = document.durationMs,
        audio = document.audio,
        selectedId = document.selectedId,
        nextId = document.nextIdSnapshot(),
        playheadMs = playheadMs,
        audioPeaks = audioPeaks,
        maskSnapshot = currentMaskSnapshot,
        maskEffectEnabled = maskEffectEnabled
    )

    private fun recordIfChanged(before: HistorySnapshot) {
        if (captureSnapshot() != before) history.record(before)
    }

    fun setBusy(busy: Boolean) {
        publish(busy = busy)
    }

    fun executeIo(task: () -> Unit) {
        ioExecutor.execute(task)
    }

    fun startVideoExport(options: VideoExportOptions) {
        val background = background ?: return
        if (mutableVideoState.value is VideoExportState.Running) return
        val layers = document.snapshot()
        val duration = document.durationMs
        val audio = document.audio
        videoCancel.set(false)
        mutableVideoState.value = VideoExportState.Running(0f)
        executeIo {
            try {
                val preparedAudio = if (audio == null) {
                    null
                } else {
                    try {
                        AudioExporter.prepare(getApplication(), audio, duration)
                    } catch (error: Exception) {
                        Log.e("Text3DEditor", "Falha ao preparar áudio", error)
                        mutableVideoState.postValue(
                            VideoExportState.Failure(VideoExportFailure.AUDIO)
                        )
                        return@executeIo
                    }
                }
                val uri = VideoExporter(getApplication()).export(
                    background = background,
                    layers = layers,
                    durationMs = duration,
                    options = options,
                    audio = preparedAudio,
                    onProgress = { progress ->
                        mutableVideoState.postValue(VideoExportState.Running(progress))
                    },
                    isCancelled = {
                        videoCancel.get() || Thread.currentThread().isInterrupted
                    }
                )
                mutableVideoState.postValue(VideoExportState.Success(uri))
            } catch (_: VideoExportCancelledException) {
                mutableVideoState.postValue(VideoExportState.Cancelled)
            } catch (_: OutOfMemoryError) {
                mutableVideoState.postValue(
                    VideoExportState.Failure(VideoExportFailure.MEMORY)
                )
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao exportar vídeo", error)
                mutableVideoState.postValue(
                    VideoExportState.Failure(VideoExportFailure.ENCODER)
                )
            }
        }
    }

    fun cancelVideoExport() {
        videoCancel.set(true)
    }

    fun consumeVideoExportResult() {
        if (mutableVideoState.value !is VideoExportState.Running) {
            mutableVideoState.value = VideoExportState.Idle
        }
    }

    override fun onCleared() {
        videoCancel.set(true)
        ioExecutor.shutdown()
        super.onCleared()
    }

    /** Chama `saveNow(force = true)` ao pausar: edições são gravadas ao sair. */
    fun onPause() {
        saveNow(force = true)
    }

    private fun publish(
        busy: Boolean = mutableState.value?.busy == true,
        projectReady: Boolean = projectId != null,
        saveState: ProjectSaveState = mutableState.value?.saveState ?: ProjectSaveState.Idle
    ) {
        mutableState.value = EditorUiState(
            layers = document.snapshot(),
            selectedId = document.selectedId,
            hasImage = document.hasImage,
            busy = busy,
            playheadMs = playheadMs,
            durationMs = document.durationMs,
            audio = document.audio,
            audioPeaks = audioPeaks,
            projectName = name,
            projectReady = projectReady,
            maskEffectEnabled = maskEffectEnabled,
            canUndo = history.canUndo,
            canRedo = history.canRedo,
            saveState = saveState
        )
    }

    private class MaskSnapshot(
        val png: ByteArray,
        val width: Int,
        val height: Int
    )

    private data class HistorySnapshot(
        val layers: List<TextLayer>,
        val durationMs: Long,
        val audio: AudioTrack?,
        val selectedId: Long?,
        val nextId: Long,
        val playheadMs: Long,
        val audioPeaks: List<Float>,
        val maskSnapshot: MaskSnapshot?,
        val maskEffectEnabled: Boolean
    )

    private fun encodeMaskSnapshot(bitmap: Bitmap): MaskSnapshot? {
        if (bitmap.isRecycled) return null
        return try {
            val out = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            MaskSnapshot(out.toByteArray(), bitmap.width, bitmap.height)
        } catch (_: Exception) {
            null
        }
    }
}
