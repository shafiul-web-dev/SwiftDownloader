package com.swiftdl.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.swiftdl.app.model.DownloadSegment
import com.swiftdl.app.model.DownloadStatus
import com.swiftdl.app.model.DownloadTask

class DownloadDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                url TEXT NOT NULL,
                final_url TEXT NOT NULL,
                file_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                temp_file_path TEXT NOT NULL,
                output_uri TEXT,
                total_bytes INTEGER NOT NULL,
                downloaded_bytes INTEGER NOT NULL,
                status TEXT NOT NULL,
                threads INTEGER NOT NULL,
                supports_range INTEGER NOT NULL,
                referer TEXT,
                user_agent TEXT,
                cookie TEXT,
                error_message TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE segments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_id INTEGER NOT NULL,
                segment_index INTEGER NOT NULL,
                start_byte INTEGER NOT NULL,
                end_byte INTEGER NOT NULL,
                downloaded_bytes INTEGER NOT NULL,
                completed INTEGER NOT NULL,
                FOREIGN KEY(task_id) REFERENCES tasks(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS segments")
        db.execSQL("DROP TABLE IF EXISTS tasks")
        onCreate(db)
    }

    @Synchronized
    fun insertTask(task: DownloadTask): Long {
        val values = taskToValues(task)
        return writableDatabase.insert("tasks", null, values)
    }

    @Synchronized
    fun updateTask(task: DownloadTask) {
        writableDatabase.update(
            "tasks",
            taskToValues(task),
            "id = ?",
            arrayOf(task.id.toString())
        )
    }

    @Synchronized
    fun deleteTask(taskId: Long) {
        writableDatabase.delete("segments", "task_id = ?", arrayOf(taskId.toString()))
        writableDatabase.delete("tasks", "id = ?", arrayOf(taskId.toString()))
    }

    @Synchronized
    fun getTask(taskId: Long): DownloadTask? {
        readableDatabase.rawQuery(
            "SELECT * FROM tasks WHERE id = ?",
            arrayOf(taskId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursorToTask(cursor) else null
        }
    }

    @Synchronized
    fun getAllTasks(): List<DownloadTask> {
        val list = mutableListOf<DownloadTask>()
        readableDatabase.rawQuery(
            "SELECT * FROM tasks ORDER BY created_at DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursorToTask(cursor))
            }
        }
        return list
    }

    @Synchronized
    fun resetInterruptedTasks() {
        val values = ContentValues().apply {
            put("status", DownloadStatus.PAUSED.name)
        }
        writableDatabase.update(
            "tasks",
            values,
            "status IN (?, ?, ?)",
            arrayOf(
                DownloadStatus.DOWNLOADING.name,
                DownloadStatus.CONNECTING.name,
                DownloadStatus.QUEUED.name
            )
        )
    }

    @Synchronized
    fun replaceSegments(taskId: Long, segments: List<DownloadSegment>): List<DownloadSegment> {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("segments", "task_id = ?", arrayOf(taskId.toString()))
            val inserted = segments.map { seg ->
                val cv = ContentValues().apply {
                    put("task_id", taskId)
                    put("segment_index", seg.segmentIndex)
                    put("start_byte", seg.startByte)
                    put("end_byte", seg.endByte)
                    put("downloaded_bytes", seg.downloadedBytes)
                    put("completed", if (seg.completed) 1 else 0)
                }
                val rowId = db.insert("segments", null, cv)
                seg.copy(id = rowId, taskId = taskId)
            }
            db.setTransactionSuccessful()
            return inserted
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getSegments(taskId: Long): List<DownloadSegment> {
        val list = mutableListOf<DownloadSegment>()
        readableDatabase.rawQuery(
            "SELECT * FROM segments WHERE task_id = ? ORDER BY segment_index ASC",
            arrayOf(taskId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    DownloadSegment(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        taskId = cursor.getLong(cursor.getColumnIndexOrThrow("task_id")),
                        segmentIndex = cursor.getInt(cursor.getColumnIndexOrThrow("segment_index")),
                        startByte = cursor.getLong(cursor.getColumnIndexOrThrow("start_byte")),
                        endByte = cursor.getLong(cursor.getColumnIndexOrThrow("end_byte")),
                        downloadedBytes = cursor.getLong(cursor.getColumnIndexOrThrow("downloaded_bytes")),
                        completed = cursor.getInt(cursor.getColumnIndexOrThrow("completed")) == 1
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun updateSegmentProgress(segmentId: Long, downloadedBytes: Long, completed: Boolean) {
        val cv = ContentValues().apply {
            put("downloaded_bytes", downloadedBytes)
            put("completed", if (completed) 1 else 0)
        }
        writableDatabase.update("segments", cv, "id = ?", arrayOf(segmentId.toString()))
    }

    private fun taskToValues(task: DownloadTask): ContentValues = ContentValues().apply {
        put("url", task.url)
        put("final_url", task.finalUrl)
        put("file_name", task.fileName)
        put("mime_type", task.mimeType)
        put("temp_file_path", task.tempFilePath)
        put("output_uri", task.outputUri)
        put("total_bytes", task.totalBytes)
        put("downloaded_bytes", task.downloadedBytes)
        put("status", task.status.name)
        put("threads", task.threads)
        put("supports_range", if (task.supportsRange) 1 else 0)
        put("referer", task.referer)
        put("user_agent", task.userAgent)
        put("cookie", task.cookie)
        put("error_message", task.errorMessage)
        put("created_at", task.createdAt)
    }

    private fun cursorToTask(c: Cursor): DownloadTask = DownloadTask(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        url = c.getString(c.getColumnIndexOrThrow("url")),
        finalUrl = c.getString(c.getColumnIndexOrThrow("final_url")),
        fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
        mimeType = c.getString(c.getColumnIndexOrThrow("mime_type")),
        tempFilePath = c.getString(c.getColumnIndexOrThrow("temp_file_path")),
        outputUri = c.getString(c.getColumnIndexOrThrow("output_uri")),
        totalBytes = c.getLong(c.getColumnIndexOrThrow("total_bytes")),
        downloadedBytes = c.getLong(c.getColumnIndexOrThrow("downloaded_bytes")),
        status = runCatching {
            DownloadStatus.valueOf(c.getString(c.getColumnIndexOrThrow("status")))
        }.getOrDefault(DownloadStatus.PAUSED),
        threads = c.getInt(c.getColumnIndexOrThrow("threads")),
        supportsRange = c.getInt(c.getColumnIndexOrThrow("supports_range")) == 1,
        referer = c.getString(c.getColumnIndexOrThrow("referer")),
        userAgent = c.getString(c.getColumnIndexOrThrow("user_agent")),
        cookie = c.getString(c.getColumnIndexOrThrow("cookie")),
        errorMessage = c.getString(c.getColumnIndexOrThrow("error_message")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    companion object {
        private const val DB_NAME = "swiftdl.db"
        private const val DB_VERSION = 1
    }
}
