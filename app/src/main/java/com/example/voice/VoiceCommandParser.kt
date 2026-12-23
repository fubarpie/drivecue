package com.example.voice

import com.example.data.local.MediaHistoryEntity
import com.example.data.model.BrowseMediaItem
import com.example.data.model.MediaCategory
import com.example.media.PodcastBrowseMode
import kotlin.math.min

sealed class ParsedCommand {
    data class PickCategory(
        val category: MediaCategory,
        val directResume: Boolean = false,
        val podcastModeHint: PodcastBrowseMode? = null
    ) : ParsedCommand()
    data class PickPodcastMode(val mode: PodcastBrowseMode) : ParsedCommand()
    data class PickOption(val index: Int) : ParsedCommand()
    data class PlayRemembered(val entry: MediaHistoryEntity) : ParsedCommand()
    data object Repeat : ParsedCommand()
    data object MoreOptions : ParsedCommand()
    data object GoBack : ParsedCommand()
    data object Cancel : ParsedCommand()
    data object ResumeCurrent : ParsedCommand()
    data object Unknown : ParsedCommand()
}

/**
 * Offline conversational natural-language parser built for in-car speech:
 * - Strips conversational filler ("i want to listen to", "play me some", "put on", etc.)
 * - Uses weighted multi-signal intent scoring across music/podcast/audiobook synonyms
 * - Supports direct shortcuts ("resume my book", "recent podcasts", "play Drive Mix")
 * - Uses token overlap + edit distance to tolerate road-noise speech transcription quirks
 */
object VoiceCommandParser {

    private val fillerPhrases = listOf(
        "i would like to listen to", "i d like to listen to", "i want to listen to",
        "can you please play", "could you please play", "can you play me", "can you play",
        "could you play", "would you play", "i want to hear", "i want to play",
        "i feel like listening to", "i feel like", "let s listen to", "lets listen to",
        "let s do", "lets do", "play me some", "play me a", "play me the", "play me",
        "put on some", "put on a", "put on the", "put on", "give me some", "give me a",
        "give me", "how about some", "how about a", "how about", "turn on some", "turn on",
        "start playing", "throw on", "listen to", "switch to", "go to", "open",
        "maybe some", "maybe a", "maybe", "please", "actually", "just"
    )

    private val musicTerms = mapOf(
        "music" to 5, "tunes" to 5, "tune" to 4, "song" to 4, "songs" to 4,
        "track" to 3, "tracks" to 3, "jams" to 5, "beats" to 4, "vibes" to 4,
        "playlist" to 5, "playlists" to 5, "radio" to 5, "radios" to 5,
        "station" to 5, "stations" to 5, "mix" to 4, "mixes" to 4,
        "album" to 4, "albums" to 4, "artist" to 3, "band" to 3,
        "plex" to 5, "plexamp" to 6, "shuffle" to 4, "bangers" to 5,
        "rock" to 3, "jazz" to 3, "pop" to 3, "country" to 3, "indie" to 3,
        "hip hop" to 4, "rap" to 3, "metal" to 3, "classical" to 3, "electronic" to 3,
        "synthwave" to 4, "lofi" to 4, "lo fi" to 4, "acoustic" to 3, "favorites" to 3
    )

    private val podcastTerms = mapOf(
        "podcast" to 6, "podcasts" to 6, "pod" to 4, "pods" to 4,
        "episode" to 5, "episodes" to 5, "antennapod" to 6, "antenna pod" to 6,
        "queue" to 4, "talk" to 3, "talk show" to 5, "interview" to 4,
        "news" to 3, "show" to 3, "shows" to 4, "subscriptions" to 5,
        "subscription" to 4, "catch up" to 4, "current events" to 4, "discussion" to 3
    )

    private val audiobookTerms = mapOf(
        "audiobook" to 6, "audiobooks" to 6, "audio book" to 6, "audio books" to 6,
        "book" to 5, "books" to 5, "novel" to 5, "story" to 4, "stories" to 4,
        "chapter" to 5, "chapters" to 5, "reading" to 4, "read" to 3,
        "absorb" to 6, "audiobookshelf" to 6, "narrative" to 4, "fiction" to 4,
        "nonfiction" to 4, "memoir" to 4, "biography" to 4, "literature" to 4
    )

    private val resumeIndicators = listOf(
        "resume", "continue", "keep playing", "keep listening", "pick up where",
        "where i left off", "left off", "carry on", "current", "finish", "back to"
    )

    private val recentIndicators = listOf(
        "recent", "latest", "newest", "new", "fresh", "today", "this week", "just out"
    )

    private val showIndicators = listOf(
        "show", "shows", "subscription", "subscriptions", "feed", "specific podcast",
        "list of podcasts", "my podcasts", "browse"
    )

    private val cancelPhrases = listOf(
        "cancel", "stop", "exit", "quit", "nevermind", "never mind",
        "nothing", "dismiss", "quiet", "silence", "forget it", "no thanks", "not right now"
    )

    private val repeatPhrases = listOf(
        "repeat", "say again", "say that again", "what were they", "read again",
        "what did you say", "didn t hear", "didnt hear", "come again", "once more", "pardon"
    )

    private val morePhrases = listOf(
        "more", "next page", "other options", "something else", "different",
        "other ones", "what else", "skip these", "none of those", "neither", "show more", "read more"
    )

    private val backPhrases = listOf(
        "go back", "previous", "switch app", "change category", "start over",
        "different category", "main menu", "back"
    )

    private val ordinals = mapOf(
        0 to listOf("1", "one", "first", "1st", "number one", "option one", "won", "top one"),
        1 to listOf("2", "two", "second", "2nd", "number two", "option two", "too"),
        2 to listOf("3", "three", "third", "3rd", "number three", "option three"),
        3 to listOf("4", "four", "fourth", "4th", "number four", "option four"),
        4 to listOf("5", "five", "fifth", "5th", "number five", "option five"),
        5 to listOf("6", "six", "sixth", "6th", "number six", "option six")
    )

    fun parseControl(candidates: List<String>): ParsedCommand? {
        for (raw in candidates) {
            val text = normalize(raw)
            if (text.isBlank()) continue
            if (matchesAnyPhrase(text, cancelPhrases)) return ParsedCommand.Cancel
            if (matchesAnyPhrase(text, repeatPhrases)) return ParsedCommand.Repeat
            if (matchesAnyPhrase(text, morePhrases)) return ParsedCommand.MoreOptions
            if (matchesAnyPhrase(text, backPhrases)) return ParsedCommand.GoBack
        }
        return null
    }

    /**
     * Parses a first-turn natural utterance like:
     * - "I want to listen to a book" -> PickCategory(AUDIOBOOKS)
     * - "Play me some tunes" -> PickCategory(MUSIC)
     * - "Resume my podcast" -> PickCategory(PODCASTS, directResume = true, RESUME_QUEUE)
     * - "Put on recent episodes" -> PickCategory(PODCASTS, RECENT_EPISODES)
     * - "Play Drive Mix" (when remembered in history) -> PlayRemembered(entry)
     */
    fun parseCategory(
        candidates: List<String>,
        remembered: List<MediaHistoryEntity> = emptyList()
    ): ParsedCommand {
        parseControl(candidates)?.let { return it }

        // Check if user directly named a remembered favorite/recent item first
        if (remembered.isNotEmpty()) {
            for (raw in candidates) {
                val cleaned = stripFillers(normalize(raw))
                if (cleaned.length < 3) continue
                // Skip generic category words so "book" doesn't accidentally match a book title containing "book"
                val genericWords = setOf(
                    "music", "tunes", "songs", "podcast", "podcasts", "book", "books",
                    "audiobook", "audiobooks", "radio", "playlist", "resume", "continue"
                )
                if (cleaned in genericWords) continue

                val bestRemembered = remembered
                    .map { entry -> entry to similarityScore(cleaned, normalize(entry.title)) }
                    .filter { it.second >= 0.72 }
                    .maxByOrNull { it.second }
                if (bestRemembered != null) {
                    return ParsedCommand.PlayRemembered(bestRemembered.first)
                }
            }
        }

        for (raw in candidates) {
            val fullText = normalize(raw)
            val cleaned = stripFillers(fullText)
            if (cleaned.isBlank()) continue

            val musicScore = scoreIntent(cleaned, musicTerms)
            val podcastScore = scoreIntent(cleaned, podcastTerms)
            val bookScore = scoreIntent(cleaned, audiobookTerms)

            val wantsResume = matchesAnyPhrase(fullText, resumeIndicators)
            val wantsRecent = matchesAnyPhrase(fullText, recentIndicators)
            val wantsShows = matchesAnyPhrase(fullText, showIndicators)

            val best = listOf(
                MediaCategory.MUSIC to musicScore,
                MediaCategory.PODCASTS to podcastScore,
                MediaCategory.AUDIOBOOKS to bookScore
            ).maxByOrNull { it.second }

            if (best != null && best.second >= 3) {
                val podcastHint = if (best.first == MediaCategory.PODCASTS) {
                    when {
                        wantsResume -> PodcastBrowseMode.RESUME_QUEUE
                        wantsRecent -> PodcastBrowseMode.RECENT_EPISODES
                        wantsShows -> PodcastBrowseMode.SHOWS
                        else -> null
                    }
                } else null

                return ParsedCommand.PickCategory(
                    category = best.first,
                    directResume = wantsResume,
                    podcastModeHint = podcastHint
                )
            }

            if (wantsResume) {
                return ParsedCommand.ResumeCurrent
            }
            if (wantsRecent) {
                return ParsedCommand.PickCategory(
                    category = MediaCategory.PODCASTS,
                    podcastModeHint = PodcastBrowseMode.RECENT_EPISODES
                )
            }
        }

        return ParsedCommand.Unknown
    }

    fun parsePodcastMode(candidates: List<String>): ParsedCommand {
        parseControl(candidates)?.let { return it }

        for (raw in candidates) {
            val full = normalize(raw)
            val cleaned = stripFillers(full)
            val tokens = cleaned.split(" ").toSet()

            // Allow switching categories naturally mid-flow
            if (scoreIntent(cleaned, musicTerms) >= 4 && scoreIntent(cleaned, podcastTerms) == 0) {
                return ParsedCommand.PickCategory(MediaCategory.MUSIC)
            }
            if (scoreIntent(cleaned, audiobookTerms) >= 4 && scoreIntent(cleaned, podcastTerms) == 0) {
                return ParsedCommand.PickCategory(MediaCategory.AUDIOBOOKS)
            }

            if (tokens.contains("1") || tokens.contains("one") || tokens.contains("first") ||
                matchesAnyPhrase(full, resumeIndicators) || tokens.contains("queue")
            ) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.RESUME_QUEUE)
            }
            if (tokens.contains("2") || tokens.contains("two") || tokens.contains("second") ||
                matchesAnyPhrase(full, recentIndicators) || tokens.contains("episode") || tokens.contains("episodes")
            ) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.RECENT_EPISODES)
            }
            if (tokens.contains("3") || tokens.contains("three") || tokens.contains("third") ||
                matchesAnyPhrase(full, showIndicators)
            ) {
                return ParsedCommand.PickPodcastMode(PodcastBrowseMode.SHOWS)
            }
        }
        return ParsedCommand.Unknown
    }

    fun parseOption(candidates: List<String>, pageOptions: List<BrowseMediaItem>): ParsedCommand {
        parseControl(candidates)?.let { return it }

        for (raw in candidates) {
            val full = normalize(raw)
            val cleaned = stripFillers(full)
            val tokens = full.split(" ").toSet()

            // Handle "yes" / "sure" / "play it" when there is only 1 option on screen!
            if (pageOptions.size == 1 &&
                matchesAnyPhrase(full, listOf("yes", "yeah", "yep", "sure", "okay", "ok", "play it", "sounds good", "go ahead", "do it"))
            ) {
                return ParsedCommand.PickOption(0)
            }

            // Handle "the last one"
            if (pageOptions.isNotEmpty() && matchesAnyPhrase(full, listOf("last one", "the last", "bottom one"))) {
                return ParsedCommand.PickOption(pageOptions.lastIndex)
            }

            // Handle "that one" / "first one" / ordinals
            for ((index, words) in ordinals) {
                if (index >= pageOptions.size) continue
                if (words.any { phrase ->
                        if (phrase.contains(" ")) full.contains(phrase) else tokens.contains(phrase)
                    }
                ) {
                    return ParsedCommand.PickOption(index)
                }
            }

            // Handle natural mid-flow category switch (e.g. "actually play a book")
            if (matchesAnyPhrase(full, listOf("switch to", "instead", "actually"))) {
                val catCmd = parseCategory(listOf(raw))
                if (catCmd is ParsedCommand.PickCategory) return catCmd
            }

            // Handle fuzzy title matching (token overlap + Levenshtein typo tolerance)
            var bestIdx = -1
            var bestScore = 0.0
            pageOptions.forEachIndexed { idx, item ->
                val target = normalize(cleanTitleForSpeech(item.title))
                val score = similarityScore(cleaned.ifBlank { full }, target)
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = idx
                }
            }
            if (bestIdx >= 0 && bestScore >= 0.42) {
                return ParsedCommand.PickOption(bestIdx)
            }

            if (matchesAnyPhrase(full, resumeIndicators)) {
                return ParsedCommand.ResumeCurrent
            }
        }

        return ParsedCommand.Unknown
    }

    /**
     * Strips verbose metadata decorations (track counts, parenthetical tags, separators)
     * so titles sound clean and natural when spoken aloud while driving.
     */
    fun cleanTitleForSpeech(rawTitle: String): String {
        return rawTitle
            .replace(Regex("\\s*\\([^)]*\\)"), "")
            .replace(Regex("\\s*\\[[^]]*]"), "")
            .replace(Regex("\\s*[|•·]\\s*\\d+.*$"), "")
            .replace(Regex("^Ep\\.?\\s*\\d+[:\\-\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^Episode\\s*\\d+[:\\-\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { rawTitle }
    }

    private fun scoreIntent(text: String, lexicon: Map<String, Int>): Int {
        val tokens = text.split(" ").toSet()
        var score = 0
        for ((term, weight) in lexicon) {
            if (term.contains(" ")) {
                if (text.contains(term)) score += weight
            } else {
                if (tokens.contains(term)) {
                    score += weight
                } else if (term.length >= 4 && tokens.any { tok -> tok.length >= 4 && levenshtein(tok, term) == 1 }) {
                    // Single-letter transcription tolerance (e.g. "plexam" -> "plexamp")
                    score += (weight - 1).coerceAtLeast(2)
                }
            }
        }
        return score
    }

    private fun similarityScore(query: String, target: String): Double {
        if (query.isBlank() || target.isBlank()) return 0.0
        if (query == target) return 1.0
        if (target.contains(query) && query.length >= 3) return 0.92
        if (query.contains(target) && target.length >= 3) return 0.88

        val qTokens = query.split(" ").filter { it.length >= 2 }
        val tTokens = target.split(" ").filter { it.length >= 2 }
        if (qTokens.isEmpty() || tTokens.isEmpty()) return 0.0

        var matched = 0.0
        for (tt in tTokens) {
            val exact = qTokens.any { it == tt }
            val fuzzy = !exact && tt.length >= 4 && qTokens.any { qt ->
                qt.length >= 4 && (levenshtein(qt, tt) <= 1 || qt.startsWith(tt) || tt.startsWith(qt))
            }
            if (exact) matched += 1.0 else if (fuzzy) matched += 0.8
        }

        val coverage = matched / tTokens.size.toDouble()
        val precision = matched / qTokens.size.toDouble()
        return (coverage * 0.72) + (precision * 0.28)
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            curr.copyInto(prev)
        }
        return prev[b.length]
    }

    private fun stripFillers(normalized: String): String {
        var result = normalized
        for (phrase in fillerPhrases) {
            if (result.startsWith("$phrase ")) {
                result = result.removePrefix("$phrase ").trim()
            } else if (result == phrase) {
                return ""
            }
        }
        return result
    }

    private fun normalize(input: String): String =
        input.lowercase()
            .replace(Regex("['’]"), " ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun matchesAnyPhrase(text: String, phrases: List<String>): Boolean {
        val padded = " $text "
        return phrases.any { phrase -> padded.contains(" $phrase ") || text == phrase }
    }
}
