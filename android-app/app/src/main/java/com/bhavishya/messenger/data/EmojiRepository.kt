package com.bhavishya.messenger.data

import android.content.Context
import com.bhavishya.messenger.data.model.EmojiEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader

data class EmojiCategoryMeta(
    val id: String,
    val label: String,
    val icon: String
)

object EmojiRepository {

    val CATEGORIES = listOf(
        EmojiCategoryMeta("recent", "Recent", "🕒"),
        EmojiCategoryMeta("smileys-emotion", "Smileys", "😀"),
        EmojiCategoryMeta("people-body", "People", "👋"),
        EmojiCategoryMeta("animals-nature", "Animals", "🐻"),
        EmojiCategoryMeta("food-drink", "Food", "🍔"),
        EmojiCategoryMeta("travel-places", "Travel", "✈️"),
        EmojiCategoryMeta("activities", "Activities", "⚽"),
        EmojiCategoryMeta("objects", "Objects", "💡"),
        EmojiCategoryMeta("symbols", "Symbols", "❤️"),
        EmojiCategoryMeta("flags", "Flags", "🏁")
    )

    @Volatile
    private var cachedEmojis: List<EmojiEntry>? = null

    suspend fun loadEmojis(context: Context): List<EmojiEntry> {
        cachedEmojis?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedEmojis?.let { return@withContext it }
            val result = mutableListOf<EmojiEntry>()
            runCatching {
                val raw = context.assets.open("emoji_data.json").use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
                }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val emoji = obj.optString("emoji")
                    if (emoji.isBlank()) continue
                    val group = obj.optString("group", "smileys-emotion")
                    val annotation = obj.optString("annotation", "")
                    val tagsArr = obj.optJSONArray("tags")
                    val tags = buildList {
                        if (tagsArr != null) {
                            for (j in 0 until tagsArr.length()) {
                                add(tagsArr.optString(j))
                            }
                        }
                    }
                    result.add(EmojiEntry(emoji = emoji, group = group, annotation = annotation, tags = tags))
                }
            }
            cachedEmojis = result
            result
        }
    }

    suspend fun loadBugModeLines(context: Context): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            context.assets.open("bug_mode_messages.txt").use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                    .readLines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        }.getOrDefault(listOf("somebody is still in the channel...", "the curtain is watching you..."))
    }
}
