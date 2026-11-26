package dev.squignative.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest

data class LocalRepositoryStats(
    val measurementCount: Int,
    val targetCount: Int,
    val totalBytes: Long
)

object SquigLocalRepository {
    private const val DATABASE_NAME = "squig_repository.db"
    private const val DATABASE_VERSION = 1
    private const val TYPE_MEASUREMENT = "measurement"
    private const val TYPE_TARGET = "target"

    @Volatile
    private var database: RepositoryDatabase? = null

    private fun database(context: Context): RepositoryDatabase =
        database ?: synchronized(this) {
            database ?: RepositoryDatabase(context.applicationContext).also { database = it }
        }

    fun cachedCatalogue(context: Context, sourceId: String): String? {
        val file = catalogueFile(context, sourceId)
        return runCatching { if (file.isFile) file.readText(Charsets.UTF_8) else null }.getOrNull()
    }

    fun saveCatalogue(context: Context, sourceId: String, rawJson: String) {
        val file = catalogueFile(context, sourceId)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(rawJson, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(rawJson, Charsets.UTF_8)
            temp.delete()
        }
    }

    fun readAsset(
        context: Context,
        sourceId: String,
        type: String,
        remoteFile: String,
        channel: String
    ): String? {
        val key = assetKey(sourceId, type, remoteFile, channel)
        val cursor = database(context).readableDatabase.query(
            "assets",
            arrayOf("relative_path"),
            "asset_key = ?",
            arrayOf(key),
            null,
            null,
            null
        )
        val relativePath = cursor.use { if (it.moveToFirst()) it.getString(0) else null } ?: return null
        val file = File(context.filesDir, relativePath)
        return runCatching { if (file.isFile) file.readText(Charsets.UTF_8) else null }.getOrNull()
    }

    fun hasAsset(
        context: Context,
        sourceId: String,
        type: String,
        remoteFile: String,
        channel: String
    ): Boolean {
        val key = assetKey(sourceId, type, remoteFile, channel)
        val cursor = database(context).readableDatabase.query(
            "assets",
            arrayOf("relative_path"),
            "asset_key = ?",
            arrayOf(key),
            null,
            null,
            null
        )
        val relativePath = cursor.use { if (it.moveToFirst()) it.getString(0) else null } ?: return false
        return File(context.filesDir, relativePath).isFile
    }

    fun saveAsset(
        context: Context,
        sourceId: String,
        type: String,
        brand: String,
        model: String,
        remoteFile: String,
        channel: String,
        rawText: String
    ) {
        require(type == TYPE_MEASUREMENT || type == TYPE_TARGET)
        val key = assetKey(sourceId, type, remoteFile, channel)
        val digest = sha256(key)
        val directoryName = sourceId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val directory = File(context.filesDir, "squig-repository/$type/$directoryName")
        check(directory.mkdirs() || directory.isDirectory) { "Could not create local repository folder." }
        val file = File(directory, "$digest.txt")
        val temp = File(directory, "$digest.txt.tmp")
        temp.writeText(rawText, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(rawText, Charsets.UTF_8)
            temp.delete()
        }
        val relativePath = context.filesDir.toPath().relativize(file.toPath()).toString()
        val values = ContentValues().apply {
            put("asset_key", key)
            put("source_id", sourceId)
            put("asset_type", type)
            put("brand", brand)
            put("model", model)
            put("remote_file", remoteFile)
            put("channel", channel)
            put("relative_path", relativePath)
            put("sha256", sha256(rawText))
            put("byte_count", file.length())
            put("downloaded_at", System.currentTimeMillis())
        }
        database(context).writableDatabase.insertWithOnConflict(
            "assets",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun stats(context: Context): LocalRepositoryStats {
        val db = database(context).readableDatabase
        fun count(type: String): Int {
            val cursor = db.rawQuery("SELECT COUNT(*) FROM assets WHERE asset_type = ?", arrayOf(type))
            return cursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
        }
        val root = File(context.filesDir, "squig-repository")
        return LocalRepositoryStats(
            measurementCount = count(TYPE_MEASUREMENT),
            targetCount = count(TYPE_TARGET),
            totalBytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        )
    }

    fun clearDownloadedAssets(context: Context) {
        database(context).writableDatabase.delete("assets", null, null)
        File(context.filesDir, "squig-repository/measurement").deleteRecursively()
        File(context.filesDir, "squig-repository/target").deleteRecursively()
    }

    private fun catalogueFile(context: Context, sourceId: String): File {
        val safe = sourceId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(context.filesDir, "squig-repository/catalogues/$safe.json")
    }

    private fun assetKey(sourceId: String, type: String, remoteFile: String, channel: String) =
        listOf(sourceId, type, remoteFile, channel).joinToString("|")

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private class RepositoryDatabase(context: Context) :
        SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE assets (
                    asset_key TEXT PRIMARY KEY NOT NULL,
                    source_id TEXT NOT NULL,
                    asset_type TEXT NOT NULL,
                    brand TEXT NOT NULL,
                    model TEXT NOT NULL,
                    remote_file TEXT NOT NULL,
                    channel TEXT NOT NULL,
                    relative_path TEXT NOT NULL,
                    sha256 TEXT NOT NULL,
                    byte_count INTEGER NOT NULL,
                    downloaded_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX assets_source_type ON assets(source_id, asset_type)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Versioned migrations are added here before changing the schema.
        }
    }
}
