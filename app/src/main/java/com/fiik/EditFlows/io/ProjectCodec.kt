package com.fiik.EditFlows.io

import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect
import com.fiik.EditFlows.model.LayerTextAlign
import com.fiik.EditFlows.model.TextLayer
import org.json.JSONArray
import org.json.JSONObject

/** Dados persistidos de um projeto. */
data class ProjectData(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val durationMs: Long,
    val playheadMs: Long,
    val selectedId: Long?,
    val image: ProjectMedia?,
    val audio: ProjectAudio?,
    val layers: List<TextLayer>,
    val mask: ProjectMedia? = null,
    val maskEffectEnabled: Boolean = false
)

data class ProjectMedia(
    val file: String,
    val originalName: String?,
    val width: Int,
    val height: Int
)

data class ProjectAudio(
    val file: String,
    val name: String,
    val startMs: Long,
    val segments: List<AudioSegment>,
    val sourceDurationMs: Long,
    val volume: Float,
    val peaks: List<Float>
)

/** Resumo leve lido para a lista de projetos. */
data class ProjectSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val durationMs: Long,
    val hasImage: Boolean,
    val thumbnailFile: String?
)

/** Serializa/deserializa `project.json` com org.json; puro, sem Android. */
object ProjectCodec {
    const val VERSION = 1

    fun toJson(data: ProjectData): String = JSONObject().apply {
        put("version", VERSION)
        put("id", data.id)
        put("name", data.name)
        put("createdAt", data.createdAt)
        put("updatedAt", data.updatedAt)
        put("durationMs", data.durationMs)
        put("playheadMs", data.playheadMs)
        put("selectedId", if (data.selectedId == null) JSONObject.NULL else data.selectedId.toLong())
        put("image", data.image?.let(::mediaToJson) ?: JSONObject.NULL)
        put("audio", data.audio?.let(::audioToJson) ?: JSONObject.NULL)
        put("mask", data.mask?.let(::mediaToJson) ?: JSONObject.NULL)
        put("maskEffectEnabled", data.maskEffectEnabled)
        put("layers", array(data.layers.map(::layerToJson)))
    }.toString()

    fun fromJson(id: String, json: String): ProjectData? {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val name = obj.optString("name", "Projeto").ifBlank { "Projeto" }
        return ProjectData(
            id = id,
            name = name,
            createdAt = obj.optLong("createdAt", 0L),
            updatedAt = obj.optLong("updatedAt", 0L),
            durationMs = obj.optLong("durationMs", AudioTrack.MIN_CLIP_MS).coerceAtLeast(1_000L),
            playheadMs = obj.optLong("playheadMs", 0L),
            selectedId = obj.optLongNullable("selectedId"),
            image = if (obj.isNull("image")) null else mediaFromJson(obj.get("image")),
            audio = if (obj.isNull("audio")) null else audioFromJson(obj.get("audio")),
            mask = if (obj.isNull("mask")) null else mediaFromJson(obj.get("mask")),
            maskEffectEnabled = obj.optBoolean("maskEffectEnabled", false),
            layers = obj.optArray("layers").mapNotNull(::layerFromJson)
        )
    }

    private fun JSONObject.optArray(name: String): List<JSONObject> {
        val jsonArray = optJSONArray(name) ?: return emptyList()
        return (0 until jsonArray.length()).map { jsonArray.getJSONObject(it) }
    }

    fun summaryFromJson(id: String, json: String): ProjectSummary? {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        return ProjectSummary(
            id = id,
            name = obj.optString("name", "Projeto"),
            updatedAt = obj.optLong("updatedAt", 0L),
            durationMs = obj.optLong("durationMs", 0L),
            hasImage = obj.has("image") && !obj.isNull("image"),
            thumbnailFile = if (obj.isNull("thumbFile")) null else obj.getString("thumbFile")
        )
    }

    private fun layerToJson(layer: TextLayer): JSONObject = JSONObject().apply {
        put("id", layer.id)
        put("name", layer.name)
        put("text", layer.text)
        put("fontFamily", layer.fontFamily)
        put("textSizePx", layer.textSizePx)
        put("color", layer.color)
        put("alignment", layer.alignment.name)
        put("bold", layer.bold)
        put("italic", layer.italic)
        put("outlineWidthPx", layer.outlineWidthPx)
        put("outlineColor", layer.outlineColor)
        put("shadow", layer.shadow)
        put("opacity", layer.opacity)
        put("letterSpacingEm", layer.letterSpacingEm)
        put("xPx", layer.xPx)
        put("yPx", layer.yPx)
        put("scale", layer.scale)
        put("rotationX", layer.rotationX)
        put("rotationY", layer.rotationY)
        put("rotationZ", layer.rotationZ)
        put("depthPx", layer.depthPx)
        put("perspectivePx", layer.perspectivePx)
        put("startTimeMs", layer.startTimeMs)
        put("endTimeMs", layer.endTimeMs)
        put("visible", layer.visible)
        put("keyframes", array(layer.keyframes.map { kf ->
            JSONObject().apply {
                put("timeMs", kf.timeMs)
                put("xPx", kf.xPx)
                put("yPx", kf.yPx)
                put("scale", kf.scale)
                put("rotationX", kf.rotationX)
                put("rotationY", kf.rotationY)
                put("rotationZ", kf.rotationZ)
                put("depthPx", kf.depthPx)
                put("opacity", kf.opacity)
            }
        }))
        put("effects", array(layer.effects.map { e ->
            JSONObject().apply {
                put("id", e.id)
                put("type", e.type.name)
                put("startMs", e.startMs)
                put("durationMs", e.durationMs)
                put("enabled", e.enabled)
            }
        }))
    }

    private fun layerFromJson(obj: JSONObject): TextLayer? {
        val id = obj.optLong("id", 0L)
        if (id <= 0L) return null
        return TextLayer(
            id = id,
            name = obj.optString("name", "Texto"),
            text = obj.optString("text", "Texto"),
            fontFamily = obj.optString("fontFamily", "sans-serif"),
            textSizePx = obj.optF("textSizePx", 12f),
            color = obj.optInt("color", 0xFFFFFFFF.toInt()),
            alignment = LayerTextAlign.entries.firstOrNull { it.name == obj.optString("alignment", "") }
                ?: LayerTextAlign.CENTER,
            bold = obj.optBoolean("bold"),
            italic = obj.optBoolean("italic"),
            outlineWidthPx = obj.optF("outlineWidthPx", 0f),
            outlineColor = obj.optInt("outlineColor", 0xFF000000.toInt()),
            shadow = obj.optBoolean("shadow"),
            opacity = obj.optF("opacity", 1f),
            letterSpacingEm = obj.optF("letterSpacingEm", 0f),
            xPx = obj.optF("xPx", 960f),
            yPx = obj.optF("yPx", 540f),
            scale = obj.optF("scale", 1f),
            rotationX = obj.optF("rotationX", 0f),
            rotationY = obj.optF("rotationY", 0f),
            rotationZ = obj.optF("rotationZ", 0f),
            depthPx = obj.optF("depthPx", 0f),
            perspectivePx = obj.optF("perspectivePx", 1080f),
            startTimeMs = obj.optLong("startTimeMs", 0L),
            endTimeMs = obj.optLong("endTimeMs", 5_000L),
            keyframes = obj.optArray("keyframes").mapNotNull(::keyframeFromJson),
            effects = obj.optArray("effects").mapNotNull(::effectFromJson),
            visible = obj.optBoolean("visible", true)
        )
    }

    private fun keyframeFromJson(obj: JSONObject): com.fiik.EditFlows.model.LayerKeyframe {
        return com.fiik.EditFlows.model.LayerKeyframe(
            timeMs = obj.optLong("timeMs", 0L),
            xPx = obj.optF("xPx", 0f),
            yPx = obj.optF("yPx", 0f),
            scale = obj.optF("scale", 1f),
            rotationX = obj.optF("rotationX", 0f),
            rotationY = obj.optF("rotationY", 0f),
            rotationZ = obj.optF("rotationZ", 0f),
            depthPx = obj.optF("depthPx", 0f),
            opacity = obj.optF("opacity", 1f)
        )
    }

    private fun effectFromJson(obj: JSONObject): TextEffect? {
        val type = EffectType.entries.firstOrNull { it.name == obj.optString("type", "") } ?: return null
        return TextEffect(
            id = obj.optLong("id", 0L),
            type = type,
            startMs = obj.optLong("startMs", 0L),
            durationMs = obj.optLong("durationMs", 0L),
            enabled = obj.optBoolean("enabled", true)
        )
    }

    private fun mediaToJson(media: ProjectMedia): JSONObject = JSONObject().apply {
        put("file", media.file)
        put("originalName", if (media.originalName == null) JSONObject.NULL else media.originalName)
        put("width", media.width)
        put("height", media.height)
    }

    private fun mediaFromJson(obj: Any): ProjectMedia {
        val map = obj as? JSONObject ?: return ProjectMedia("", null, 0, 0)
        return ProjectMedia(
            file = map.optString("file", ""),
            originalName = map.opt("originalName")?.takeIf { !map.isNull("originalName") }?.toString(),
            width = map.optInt("width", 0),
            height = map.optInt("height", 0)
        )
    }

    private fun audioToJson(audio: ProjectAudio): JSONObject = JSONObject().apply {
        put("file", audio.file)
        put("name", audio.name)
        put("startMs", audio.startMs)
        put("segments", array(audio.segments.map { JSONObject().apply {
            put("sourceStartMs", it.sourceStartMs)
            put("durationMs", it.durationMs)
        } }))
        put("sourceDurationMs", audio.sourceDurationMs)
        put("volume", audio.volume)
        put("peaks", JSONArray(audio.peaks.map { it.toDouble() }))
    }

    private fun audioFromJson(obj: Any?): ProjectAudio? {
        val map = obj as? JSONObject ?: return null
        val segments = map.optArray("segments").map {
            AudioSegment(
                sourceStartMs = it.optLong("sourceStartMs", 0L),
                durationMs = it.optLong("durationMs", 0L)
            )
        }
        val peaks = map.optDoubles("peaks").map { it.toFloat() }
        return ProjectAudio(
            file = map.optString("file", ""),
            name = map.optString("name", "Música"),
            startMs = map.optLong("startMs", 0L),
            segments = segments,
            sourceDurationMs = map.optLong("sourceDurationMs", 0L),
            volume = map.optF("volume", 1f),
            peaks = peaks
        )
    }

    private fun array(items: List<JSONObject>): JSONArray = JSONArray().apply {
        items.forEach(::put)
    }

    private fun JSONObject.optDoubles(name: String): List<Double> {
        val jsonArray = optJSONArray(name) ?: return emptyList()
        return (0 until jsonArray.length()).map { jsonArray.getDouble(it) }
    }

    private fun JSONObject.optF(name: String, fallback: Float): Float {
        return optDouble(name, fallback.toDouble()).toFloat()
    }

    private fun JSONObject.optLongNullable(name: String): Long? {
        return if (has(name) && !isNull(name)) optLong(name, 0L) else null
    }
}
