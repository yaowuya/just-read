package app.justread.domain

import kotlinx.serialization.Serializable

@Serializable
data class ChangeSourceSettings(
    val checkAuthor: Boolean = false,
    val sortByWordCount: Boolean = true,
    val migrateReadingProgress: Boolean = true,
    val migrateCover: Boolean = true,
    val migrateCategory: Boolean = true,
    val migrateRemark: Boolean = true,
    val migrateAuthor: Boolean = true,
    val deleteCachedChapters: Boolean = false,
)
