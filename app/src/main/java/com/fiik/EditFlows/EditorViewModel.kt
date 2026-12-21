package com.fiik.EditFlows

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.audio.AudioTrack
import android.os.Handler
import android.os.Looper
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class EditorUiState(
    val layers: List<TextLayer> = emptyList(),
    val selectedId: Long? = null,
    val hasImage: Boolean = false,
    val busy: Boolean = false,
    val playheadMs: Long = 0L,
    val durationMs: Long = EditorDocument.DEFAULT_DURATION_MS,
    val audio: AudioTrack? = null,
    val projectName: String? = null,
    val projectReady: Boolean = false,
    val maskEffectEnabled: Boolean = false,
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
        document.resetImage(bitmap.width, bitmap.height)
        playheadMs = 0L
        // Uma nova imagem invalida a seleção anterior (dimensões não batem).
        val oldMask = mask
        if (oldMask != null) {
            mask = null
            maskEffectEnabled = false
            oldMask.takeIf { !it.isRecycled }?.recycle()
        }
        markDirty()
        publish()
    }

    fun addText() {
        if (document.hasImage) document.addLayer()
        markDirty()
        publish()
    }

    /** --- Projetos --- */

    fun createProject(durationMs: Long = EditorDocument.DEFAULT_DURATION_MS) {
        executeIo {
            openProject(store.create("Projeto", durationMs).id)
        }
    }

    fun openProject(id: String) {
        executeIo {
            val data = store.load(id) ?: return@executeIo
            val decodedBitmap = store.loadBackground(data)
            val maskBitmap = store.loadMask(data)
            val audioTrack = data.audio?.let { audio ->
                AudioTrack(
                    uri = "file://${audio.file}",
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
                mask = maskBitmap
                maskEffectEnabled = data.maskEffectEnabled
                playheadMs = data.playheadMs.coerceIn(0L, data.durationMs)
                dirty = false
                publish(projectReady = true)
            }
        }
    }

    /** Salva o projeto aberto; com `force = false` só se estiver dirty. */
    fun saveNow(force: Boolean) {
        projectId ?: return
        if (saving) return
        if (!force && !dirty) return
        dirty = false
        saving = true
        publish(saveState = ProjectSaveState.Saving)
        executeIo {
            try {
                val currentId = projectId
                if (currentId != null) {
                    val currentMask = mask
                    if (currentMask != null && !currentMask.isRecycled) {
                        store.saveMask(currentId, currentMask)
                    } else {
                        store.deleteMask(currentId)
                    }
                }
                store.save(buildSnapshot())
                mainHandler.post { saving = false; publish(saveState = ProjectSaveState.Saved) }
            } catch (error: Exception) {
                Log.e("Text3DEditor", "Falha ao salvar", error)
                dirty = true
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
            return current
        }
        current?.takeIf { !it.isRecycled }?.recycle()
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        mask = created
        markDirty()
        return created
    }

    /** Liga/desliga o efeito "texto atrás do objeto". */
    fun setMaskEffectEnabled(enabled: Boolean) {
        if (maskEffectEnabled == enabled) return
        maskEffectEnabled = enabled
        markDirty()
        publish()
    }

    /** Apaga a seleção (a próxima gravação remove o `mask.png`). */
    fun clearMask() {
        val current = mask
        mask = null
        maskEffectEnabled = false
        current?.takeIf { !it.isRecycled }?.recycle()
        markDirty()
        publish()
    }

    private var name: String? = null
    val projectName: String? get() = name
    private var audioPeaks: List<Float> = emptyList()

    private fun buildSnapshot(): ProjectData {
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
                    file = ProjectStore.BACKGROUND_FILE,
                    originalName = null,
                    width = document.imageWidth,
                    height = document.imageHeight
                )
            } else null,
            audio = audio?.let { track ->
                ProjectAudio(
                    file = track.uri.removePrefix("file://").ifBlank { ProjectStore.AUDIO_FILE },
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
        markDirty()
        publish()
    }

    fun updateSelected(transform: (TextLayer) -> TextLayer) {
        document.selectedId?.let { updateLayer(it, transform) }
    }

    fun renameLayer(id: Long, name: String) {
        document.rename(id, name)
        markDirty()
        publish()
    }

    fun duplicateLayer(id: Long) {
        document.duplicate(id)
        markDirty()
        publish()
    }

    fun deleteLayer(id: Long) {
        document.delete(id)
        markDirty()
        publish()
    }

    fun moveLayer(id: Long, towardTop: Boolean) {
        document.move(id, towardTop)
        markDirty()
        publish()
    }

    fun setLayerVisible(id: Long, visible: Boolean) {
        document.setVisible(id, visible)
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
        if (document.setDuration(newDurationMs)) {
            playheadMs = playheadMs.coerceAtMost(document.durationMs)
            markDirty()
            publish()
        }
    }

    fun updateClip(id: Long, startMs: Long, endMs: Long) {
        document.updateClip(id, startMs, endMs)
        markDirty()
        publish()
    }

    fun addKeyframeAtPlayhead(): Boolean {
        val selected = document.selectedId ?: return false
        val layer = document.layer(selected) ?: return false
        if (playheadMs < layer.startTimeMs || playheadMs > layer.endTimeMs) return false
        document.addKeyframe(selected, playheadMs)
        markDirty()
        publish()
        return true
    }

    fun removeKeyframe(id: Long, timeMs: Long): Boolean {
        val removed = document.removeKeyframe(id, timeMs)
        if (removed) {
            markDirty()
            publish()
        }
        return removed
    }

    fun setAudio(track: AudioTrack) {
        document.setAudio(track)
        markDirty()
        publish()
    }

    fun updateAudio(transform: (AudioTrack) -> AudioTrack) {
        document.updateAudio(transform)
        markDirty()
        publish()
    }

    fun rippleDelete(startMs: Long, endMs: Long): Boolean {
        if (!document.rippleDelete(startMs, endMs)) return false
        val cutDuration = endMs - startMs
        playheadMs = when {
            playheadMs >= endMs -> playheadMs - cutDuration
            playheadMs > startMs -> startMs
            else -> playheadMs
        }.coerceIn(0L, document.durationMs)
        markDirty()
        publish()
        return true
    }

    fun clearAudio() {
        document.clearAudio()
        markDirty()
        publish()
    }

    fun addEffect(type: EffectType) {
        val selected = document.selectedId ?: return
        val layer = document.layer(selected) ?: return
        val start = playheadMs.coerceIn(layer.startTimeMs, layer.endTimeMs)
        val duration = (layer.endTimeMs - start).coerceAtLeast(TextLayer.MIN_EFFECT_MS)
        document.addEffect(selected, type, start, duration)
        markDirty()
        publish()
    }

    fun removeEffect(effectId: Long) {
        document.selectedId?.let { document.removeEffect(it, effectId) }
        markDirty()
        publish()
    }

    fun updateEffect(effectId: Long, startMs: Long, durationMs: Long) {
        document.selectedId?.let { selected ->
            document.updateEffect(selected, effectId) { effect ->
                effect.copy(startMs = startMs, durationMs = durationMs)
            }
        }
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
            projectName = name,
            projectReady = projectReady,
            maskEffectEnabled = maskEffectEnabled,
            saveState = saveState
        )
    }
}
