package net.primal.data.repository.db

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.primal.data.local.dao.notes.PostData
import net.primal.data.local.db.CachingDatabase
import net.primal.shared.data.local.db.LocalDatabaseFactory

/** What the spam filter judges an author by, and the migration that made it quick to look up. */
class RecentRepliesTest {

    @Test
    fun `only the newest replies of that author are found`() =
        withDatabase("primal_recent_replies.db") { database ->
            database.posts().upsertAll(
                listOf(
                    post("old", createdAt = 1),
                    post("newest", createdAt = 4),
                    post("newer", createdAt = 3),
                    post("not-a-reply", createdAt = 5, replyTo = null),
                    post("a-comment", createdAt = 6, kind = 1111),
                    post("someone-else", createdAt = 7, authorId = "other"),
                ),
            )

            val found = database.posts().findRecentReplies(authorId = AUTHOR, limit = 2)

            assertEquals(listOf("newest", "newer"), found.map { it.postId })
        }

    @Test
    fun `a database from before the index keeps its notes`() {
        val name = "primal_recent_replies_migration.db"
        LocalDatabaseFactory.deleteDatabases(names = listOf(name))
        // Where the factory looks for it.
        createVersion10(File(System.getProperty("java.io.tmpdir"), name))

        withDatabase(name, fresh = false) { database ->
            assertEquals(
                listOf("kept"),
                database.posts().findRecentReplies(authorId = AUTHOR, limit = 10).map { it.postId },
            )
        }
    }

    private fun createVersion10(file: File) {
        val schema = Json.parseToJsonElement(File(SCHEMA_10).readText()).jsonObject.getValue("database").jsonObject
        val connection = BundledSQLiteDriver().open(file.absolutePath)
        schema.getValue("entities").jsonArray.map { it.jsonObject }.forEach { entity ->
            val table = entity.getValue("tableName").jsonPrimitive.content
            val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
            (listOf(entity) + indices).forEach {
                connection.execSQL(it.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        schema.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
        connection.execSQL(
            "INSERT INTO PostData (postId, authorId, createdAt, kind, tags, content, uris, hashtags, sig, raw, " +
                "replyToPostId) VALUES ('kept', '$AUTHOR', 1, 1, '[]', 'hello', '[]', '[]', 'sig', '{}', 'root')",
        )
        connection.execSQL("PRAGMA user_version = 10")
        connection.close()
    }

    private fun withDatabase(
        name: String,
        fresh: Boolean = true,
        block: suspend (CachingDatabase) -> Unit,
    ) = runBlocking {
        if (fresh) LocalDatabaseFactory.deleteDatabases(names = listOf(name))
        val database = LocalDatabaseFactory.createDatabase<CachingDatabase>(databaseName = name)
        try {
            block(database)
        } finally {
            database.close()
            LocalDatabaseFactory.deleteDatabases(names = listOf(name))
        }
    }

    private fun post(
        id: String,
        createdAt: Long,
        authorId: String = AUTHOR,
        kind: Int = 1,
        replyTo: String? = "root",
    ) = PostData(
        postId = id,
        authorId = authorId,
        createdAt = createdAt,
        kind = kind,
        tags = emptyList(),
        content = "hello nostr",
        uris = emptyList(),
        hashtags = emptyList(),
        sig = "sig",
        raw = "{}",
        replyToPostId = replyTo,
    )

    private companion object {
        const val AUTHOR = "author"
        const val SCHEMA_10 = "../local/schemas/net.primal.data.local.db.CachingDatabase/10.json"
    }
}
