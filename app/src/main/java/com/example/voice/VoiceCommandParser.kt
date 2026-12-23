package com.example.voice

import com.example.data.model.BrowseMediaItem
import com.example.data.model.MediaCategory
import com.example.media.PodcastBrowseMode

sealed class ParsedCommand {
    data class PickCategory(val category: MediaCategory) : ParsedCommand()
    data class PickPodcastMode(val mode: PodcastBrowseMode) : ParsedCommand()
    data class PickOption(val index: Int) : ParsedCommand()
    data object Repeat : ParsedCommand()
    data object MoreOptions : ParsedCommand()
    data object GoBack : ParsedCommand()
    data object Cancel : ParsedCommand()
    data object ResumeCurrent : ParsedCommand()
    data object Unknown : ParsedCommand()
}

/**
 * Lightweight, 100% local deterministic command parser for zero-latency car voice dialogue.
 */
object VoiceCommandParser {

    private val ordinals = mapOf(
        0 to listOf("1", "one", "first", "number one", "option one", "won"),
        1 to listOf("2", "two", "second", "number two", "option two", "too", "to"),
        2 to listOf("3", "three", "third", "number three", "option three"),
        3 to listOf("4", "four", "fourth", "number four", "option four", "for"),
        4 to listOf("5", "five", "fifth", "number five", "option five"),
        5 to listOf("6", "six", "sixth", "number six", "option six"),
        6 to listOf("7", "seven", "seventh", "number seven", "option seven"),
        7 to listOf("8", "eight", "eighth", "number eight", "option eight")
    )

    fun parseControl(candidates: List<String>): ParsedCommand? {
        for (raw in candidates) {
            val text = normalize(raw)
            if (text.containsAny("cancel", "stop", "exit", "quit", "nevermind", "never mind", "nothing", "dismiss")) {
                return ParsedCommand.Cancel
            }
            if (text.containsAny("repeat", "say again", "what were they", "read again")) {
                return ParsedCommand.Repeat
            }
            if (text.containsAny("more", "next page", "other options", "something else")) {
                return ParsedCommand.MoreOptions
            }
            if (text.containsAny("go back", "previous", "switch app", "change category", "back")) {
                return ParsedCommand.GoBack
            }
        }
        return null
    }

    fun parseCategory(candidates: List<String>): ParsedCommand {
        parseControl(candidates)?.let { return it }

        for (raw in candidates) {
            val text = normalize(raw)
            if (text.containsAny("music", "song", "songs", "plex", "plexamp", "playlist", "radio", "station", "mix")) {
                return ParsedCommand.PickCategory(MediaCategory.MUSIC)
            }
            if (text.containsAny("podcast", "podcasts", "antenna", "antennapod", "episode", "episodes", "show", "news")) {
                return ParsedCommand.PickCategory(MediaCategory.PODCASTS)
            }
            if (text.containsAny("audiobook", "audiobooks", "audio book", "book", "books", "absorb", "novel", "chapter", "reading")) {
                return ParsedCommand.PickCategory(MediaCategory.AUDIOBOOKS)
            }
            if (text.containsAny("resume", "continue", "keep playing")) {
                return ParsedCommand.ResumeCurrent
            }
        }
        return ParsedCommand.Unknown
    }

    fun parsePodcastMode(candidates: List<String>): ParsedCommand {
        parseControl(candidates)?.let { return it }

        for (raw in candidates) {
            val text = normalize(raw)
            if (text.containsAny("resume", "continue", "queue", "current", "keep listening")) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.RESUME_QUEUE)
            }
            if (text.containsAny("recent", "latest", "new", "episode", "episodes", "fresh")) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.RECENT_EPISODES)
            }
            if (text.containsAny("show", "shows", "podcast", "subscription", "subscriptions", "list")) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.SHOWS)
            }
        }
        return ParsedCommand.Unknown
    }

    fun parseOption(candidates: List<String>, pageOptions: List<BrowseMediaItem>): ParsedCommand {
        parseControl(candidates)?.let { return it }

        for (raw in candidates) {
            val text = normalize(raw)
            if (text.containsAny("resume", "last", "keep playing")) {
                return ParsedCommand.ResumeCurrent
            }

            // Ordinal / numeric matching
            val tokens = text.split(" ").toSet()
            for ((index, words) in ordinals) {
                if (index >= pageOptions.size) continue
                if (words.any { phrase ->
                        if (phrase.contains(" ")) text.contains(phrase) else tokens.contains(phrase)
                    }
                ) {
                    return ParsedCommand.PickOption(index)
                }
            }

            // Fuzzy token-overlap match against item titles
            var bestIdx = -1
            var bestScore = 0.0
            pageOptions.forEachIndexed { idx, item ->
                val titleTokens = normalize(item.title)
                    .split(" ")
                    .filter { it.length >= 2 }
                    .toSet()
                if (titleTokens.isEmpty()) return@forEachIndexed
                val hits = titleTokens.count { text.contains(it) }
                val score = hits.toDouble() / titleTokens.size.toDouble()
                if (score > bestScore && hits >= 1) {
                    bestScore = score
                    bestIdx = idx
                }
            }
            if (bestIdx >= 0 && bestScore >= 0.34) {
                return ParsedCommand.PickOption(bestIdx)
            }
        }

        return ParsedCommand.Unknown
    }

    private fun normalize(input: String): String =
        input.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun String.containsAny(vararg keywords: String): Boolean =
        keywords.any { kw -> this.contains(kw) }
}
