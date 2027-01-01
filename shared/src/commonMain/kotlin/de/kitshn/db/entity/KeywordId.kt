package de.kitshn.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

// Name (lowercase) → id of every keyword on the server, for KeywordRepo. Replaced as a whole on
// each refresh; when it was last refreshed is kept in RepoMetaEntity ("keyword").
@Entity(tableName = "keyword_id")
data class KeywordIdEntity(
    @PrimaryKey val name: String,
    val remoteId: Int,
)
