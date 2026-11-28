package com.kimdongyun.jimigallery

import android.content.Context
import com.kimdongyun.jimigallery.core.CategoryClassifier

class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("jimi_gallery", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = sp.edit().putString(KEY_SERVER, v.trim().trimEnd('/')).apply()

    var apiToken: String
        get() = sp.getString(KEY_TOKEN, "") ?: ""
        set(v) = sp.edit().putString(KEY_TOKEN, v.trim()).apply()

    var treeUri: String?
        get() = sp.getString(KEY_TREE, null)
        set(v) = sp.edit().putString(KEY_TREE, v).apply()

    var sessionId: String?
        get() = sp.getString(KEY_SESSION, null)
        set(v) = sp.edit().putString(KEY_SESSION, v).apply()

    var lastPlanJson: String?
        get() = sp.getString(KEY_PLAN, null)
        set(v) = sp.edit().putString(KEY_PLAN, v).apply()

    var categories: List<String>
        get() {
            val raw = sp.getString(KEY_CATEGORIES, null) ?: return CategoryClassifier.DEFAULT_CATEGORIES
            val list = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            return if (list.isEmpty()) CategoryClassifier.DEFAULT_CATEGORIES else list
        }
        set(v) = sp.edit().putString(KEY_CATEGORIES, v.joinToString(",")).apply()

    fun isImportant(id: Long): Boolean = importantIds().contains(id.toString())

    fun importantIds(): Set<String> {
        val raw = sp.getString(KEY_IMPORTANT, "") ?: ""
        return raw.split(",").filter { it.isNotBlank() }.toMutableSet()
    }

    fun toggleImportant(id: Long) {
        val set = importantIds().toMutableSet()
        if (!set.add(id.toString())) set.remove(id.toString())
        sp.edit().putString(KEY_IMPORTANT, set.joinToString(",")).apply()
    }

    fun setImportant(id: Long, on: Boolean) {
        val set = importantIds().toMutableSet()
        if (on) set.add(id.toString()) else set.remove(id.toString())
        sp.edit().putString(KEY_IMPORTANT, set.joinToString(",")).apply()
    }

    companion object {
        const val DEFAULT_SERVER = "https://3-36-0-31.sslip.io/gallery"
        private const val KEY_SERVER = "server_url"
        private const val KEY_TOKEN = "api_token"
        private const val KEY_TREE = "sd_tree_uri"
        private const val KEY_SESSION = "session_id"
        private const val KEY_PLAN = "last_plan_json"
        private const val KEY_CATEGORIES = "categories"
        private const val KEY_IMPORTANT = "important_ids"
    }
}
