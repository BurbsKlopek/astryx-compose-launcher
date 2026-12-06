package com.astryxtv.composelauncher.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.TreeMap

data class A2uiComponent(
    val id: String,
    val component: String,
    val props: Map<String, Any?>,
)

data class A2uiSurfaceState(
    val surfaceId: String,
    val catalogId: String,
    val components: LinkedHashMap<String, A2uiComponent> = LinkedHashMap(),
    val dataModel: Map<String, Any?> = emptyMap(),
)

class A2uiEngine {
    val surfaces: TreeMap<String, A2uiSurfaceState> = TreeMap()

    fun processJson(json: String): Result<Int> {
        if (json.length > MAX_A2UI_JSON_BYTES) {
            return Result.failure(IllegalArgumentException("A2UI payload too large"))
        }
        val trimmed = json.trim()
        val list: JSONArray = try {
            if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONArray().apply { put(JSONObject(trimmed)) }
        } catch (e: Throwable) {
            return Result.failure(IllegalArgumentException("Invalid JSON: ${e.message ?: "parse error"}"))
        }
        if (list.length() > MAX_A2UI_MESSAGES) {
            return Result.failure(IllegalArgumentException("Too many A2UI messages in batch"))
        }

        val staged = TreeMap<String, A2uiSurfaceState>()
        for ((k, v) in surfaces) {
            staged[k] = v.copy(
                components = LinkedHashMap(v.components),
                dataModel = HashMap(v.dataModel),
            )
        }
        val nodeBudget = intArrayOf(MAX_TOTAL_NODES)
        var count = 0
        for (i in 0 until list.length()) {
            val msg = list.optJSONObject(i)
                ?: return Result.failure(IllegalArgumentException("A2UI element $i is not a JSON object"))
            val res = try {
                processMessageInto(staged, msg, nodeBudget)
            } catch (t: Throwable) {
                Result.failure(IllegalArgumentException("Malformed A2UI message: ${t.message ?: t.javaClass.simpleName}"))
            }
            if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
            count++
        }
        surfaces.clear()
        surfaces.putAll(staged)
        return Result.success(count)
    }

    private fun cleanStr(s: String, maxLen: Int = MAX_STRING_LEN): String =
        s.filter { !it.isISOControl() }.take(maxLen).trim()

    private fun processMessageInto(
        target: TreeMap<String, A2uiSurfaceState>,
        msg: JSONObject,
        nodeBudget: IntArray,
    ): Result<Unit> {
        val verbs = listOf("createSurface", "updateComponents", "updateDataModel", "deleteSurface")
        val present = verbs.filter { msg.has(it) }
        if (present.size != 1) {
            return Result.failure(IllegalArgumentException("A2UI message must contain exactly one verb"))
        }
        val activeVerb = present[0]
        val verbObj = msg.optJSONObject(activeVerb)
            ?: return Result.failure(IllegalArgumentException("A2UI verb '$activeVerb' must be a JSON object"))

        when (activeVerb) {
            "createSurface" -> {
                val sid = cleanStr(verbObj.optString("surfaceId", ""), 64)
                if (sid.isEmpty()) return Result.failure(IllegalArgumentException("createSurface missing surfaceId"))
                if (sid == "tv_home") return Result.failure(IllegalArgumentException("Reserved surfaceId 'tv_home' cannot be modified"))
                if (!target.containsKey(sid) && target.size >= MAX_A2UI_SURFACES) {
                    return Result.failure(IllegalArgumentException("Surface limit reached"))
                }
                val cid = cleanStr(verbObj.optString("catalogId", "https://astryxtv.local/catalogs/tv-v1.json"), 180)
                target[sid] = A2uiSurfaceState(surfaceId = sid, catalogId = cid)
            }
            "updateComponents" -> {
                val sid = cleanStr(verbObj.optString("surfaceId", ""), 64)
                if (sid.isEmpty()) return Result.failure(IllegalArgumentException("updateComponents missing surfaceId"))
                if (sid == "tv_home") return Result.failure(IllegalArgumentException("Reserved surfaceId 'tv_home' cannot be modified"))
                val surface = target[sid] ?: return Result.failure(IllegalArgumentException("Surface '$sid' does not exist"))
                val comps = verbObj.optJSONArray("components")
                    ?: return Result.failure(IllegalArgumentException("updateComponents missing components array"))
                if (comps.length() > MAX_A2UI_COMPONENTS) {
                    return Result.failure(IllegalArgumentException("Component limit reached"))
                }
                for (i in 0 until comps.length()) {
                    val obj = comps.optJSONObject(i) ?: return Result.failure(IllegalArgumentException("Invalid component"))
                    val id = cleanStr(obj.optString("id", ""), 64)
                    val comp = cleanStr(obj.optString("component", ""), 64)
                    if (id.isEmpty() || comp.isEmpty()) {
                        return Result.failure(IllegalArgumentException("Invalid component: missing id or component"))
                    }
                    if (!surface.components.containsKey(id) && surface.components.size >= MAX_A2UI_COMPONENTS) {
                        return Result.failure(IllegalArgumentException("Component limit reached"))
                    }
                    val props = HashMap<String, Any?>()
                    val keys = obj.keys()
                    var propCount = 0
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k != "id" && k != "component") {
                            if (++propCount > MAX_PROPS_PER_COMPONENT) {
                                return Result.failure(IllegalArgumentException("Component property limit exceeded"))
                            }
                            val cleanK = cleanStr(k, 64)
                            if (cleanK.isNotEmpty()) {
                                props[cleanK] = jsonToNative(obj.opt(k), depth = 0, budget = nodeBudget)
                            }
                        }
                    }
                    surface.components[id] = A2uiComponent(id = id, component = comp, props = props)
                }
            }
            "updateDataModel" -> {
                val sid = cleanStr(verbObj.optString("surfaceId", ""), 64)
                if (sid.isEmpty()) return Result.failure(IllegalArgumentException("updateDataModel missing surfaceId"))
                if (sid == "tv_home") return Result.failure(IllegalArgumentException("Reserved surfaceId 'tv_home' cannot be modified"))
                val surface = target[sid] ?: return Result.failure(IllegalArgumentException("Surface '$sid' does not exist"))
                val valObj = verbObj.optJSONObject("value")
                    ?: return Result.failure(IllegalArgumentException("updateDataModel missing value object"))
                @Suppress("UNCHECKED_CAST")
                val map = jsonToNative(valObj, depth = 0, budget = nodeBudget) as? Map<String, Any?> ?: emptyMap()
                target[sid] = surface.copy(dataModel = map)
            }
            "deleteSurface" -> {
                val sid = cleanStr(verbObj.optString("surfaceId", ""), 64)
                if (sid.isEmpty()) return Result.failure(IllegalArgumentException("deleteSurface missing surfaceId"))
                if (sid == "tv_home") return Result.failure(IllegalArgumentException("Reserved surfaceId 'tv_home' cannot be modified"))
                target.remove(sid)
            }
        }
        return Result.success(Unit)
    }

    fun clearCustom() {
        surfaces.keys.retainAll { it == "tv_home" }
    }

    private fun jsonToNative(v: Any?, depth: Int, budget: IntArray): Any? {
        if (depth > MAX_JSON_DEPTH) {
            throw IllegalArgumentException("A2UI nesting depth exceeds limit ($MAX_JSON_DEPTH)")
        }
        if (budget[0] <= 0) {
            throw IllegalArgumentException("A2UI node budget exceeded")
        }
        budget[0]--
        return when (v) {
            null, JSONObject.NULL -> null
            is String -> cleanStr(v, MAX_STRING_LEN)
            is JSONObject -> {
                val map = LinkedHashMap<String, Any?>()
                val it = v.keys()
                var count = 0
                while (it.hasNext()) {
                    if (++count > MAX_CONTAINER_ITEMS) {
                        throw IllegalArgumentException("A2UI object property limit exceeded")
                    }
                    val k = cleanStr(it.next(), 64)
                    if (k.isNotEmpty()) {
                        map[k] = jsonToNative(v.opt(k), depth + 1, budget)
                    }
                }
                map
            }
            is JSONArray -> {
                val len = v.length()
                if (len > MAX_CONTAINER_ITEMS) {
                    throw IllegalArgumentException("A2UI array length limit exceeded")
                }
                val list = ArrayList<Any?>(len)
                for (i in 0 until len) {
                    list.add(jsonToNative(v.opt(i), depth + 1, budget))
                }
                list
            }
            else -> v
        }
    }

    companion object {
        private const val MAX_A2UI_JSON_BYTES = 256 * 1024
        private const val MAX_A2UI_MESSAGES = 64
        private const val MAX_A2UI_SURFACES = 16
        private const val MAX_A2UI_COMPONENTS = 64
        private const val MAX_JSON_DEPTH = 12
        private const val MAX_TOTAL_NODES = 1024
        private const val MAX_PROPS_PER_COMPONENT = 32
        private const val MAX_CONTAINER_ITEMS = 64
        private const val MAX_STRING_LEN = 256

        const val SAMPLE_A2UI_PAYLOAD = """[
  {
    "version": "1.0",
    "createSurface": {
      "surfaceId": "agent_tonight",
      "catalogId": "https://astryxtv.local/catalogs/tv-v1.json"
    }
  },
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "agent_tonight",
      "components": [
        {
          "id": "root",
          "component": "TvShelf",
          "title": "Agent Surface · Tonight on TV",
          "children": ["card_cinema", "card_network"]
        },
        {
          "id": "card_cinema",
          "component": "TvWidgetCard",
          "title": "4K Cinema Mode",
          "value": "2160p Ready",
          "subtitle": "Pure Native Kotlin + Compose"
        },
        {
          "id": "card_network",
          "component": "TvWidgetCard",
          "title": "A2UI v1.0 Native",
          "value": "Zero WebView",
          "subtitle": "Streamed directly into Compose UI"
        }
      ]
    }
  }
]"""
    }
}
