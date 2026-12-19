package com.cspmonitor.app

import android.content.ContentValues
import android.database.CharArrayBuffer
import android.database.ContentObserver
import android.database.Cursor
import android.database.DataSetObserver
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock

internal fun newJvmSqliteDatabase(): JvmSqliteDatabase {
    val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
    conn.createStatement().use { it.execute("PRAGMA foreign_keys=ON;") }
    return JvmSqliteDatabase(conn)
}

class JvmSqliteSupportFactory : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        return JvmSqliteOpenHelper(configuration)
    }
}

private class JvmSqliteOpenHelper(
    private val config: SupportSQLiteOpenHelper.Configuration
) : SupportSQLiteOpenHelper {

    private var db: JvmSqliteDatabase? = null

    override val databaseName: String? get() = config.name

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {}

    override val writableDatabase: SupportSQLiteDatabase
        get() {
            val existing = db
            if (existing != null && existing.isOpen) return existing
            val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
            conn.createStatement().use { it.execute("PRAGMA foreign_keys=ON;") }
            val instance = JvmSqliteDatabase(conn)
            config.callback.onConfigure(instance)
            val version = instance.version
            if (version == 0) {
                config.callback.onCreate(instance)
                instance.version = config.callback.version
            }
            config.callback.onOpen(instance)
            db = instance
            return instance
        }

    override val readableDatabase: SupportSQLiteDatabase get() = writableDatabase

    override fun close() {
        db?.close()
        db = null
    }
}

internal class JvmSqliteDatabase(private val conn: Connection) : SupportSQLiteDatabase {
    private val dbLock = ReentrantLock(true)
    private var open = true
    private var txDepth = 0
    private var txSuccessful = true

    private inline fun <T> withDbLock(block: () -> T): T {
        dbLock.lock()
        return try {
            block()
        } finally {
            dbLock.unlock()
        }
    }

    override fun compileStatement(sql: String): SupportSQLiteStatement = JvmSqliteStatement(conn, dbLock, sql)

    override fun beginTransaction() {
        dbLock.lock()
        if (txDepth == 0) {
            conn.autoCommit = false
            txSuccessful = true
        }
        txDepth++
    }

    override fun beginTransactionNonExclusive() = beginTransaction()

    override fun beginTransactionWithListener(transactionListener: android.database.sqlite.SQLiteTransactionListener) =
        beginTransaction()

    override fun beginTransactionWithListenerNonExclusive(transactionListener: android.database.sqlite.SQLiteTransactionListener) =
        beginTransaction()

    override fun endTransaction() {
        try {
            if (txDepth > 0) {
                txDepth--
                if (txDepth == 0) {
                    try {
                        if (txSuccessful) conn.commit() else conn.rollback()
                    } finally {
                        conn.autoCommit = true
                    }
                }
            }
        } finally {
            if (dbLock.isHeldByCurrentThread) {
                dbLock.unlock()
            }
        }
    }

    override fun setTransactionSuccessful() {
        if (txDepth <= 0) throw IllegalStateException("No active transaction")
        // Only succeeds if inner frames don't fail
    }

    override fun inTransaction(): Boolean = txDepth > 0

    override val isDbLockedByCurrentThread: Boolean get() = dbLock.isHeldByCurrentThread

    override fun yieldIfContendedSafely(): Boolean = false

    override fun yieldIfContendedSafely(sleepAfterYieldDelayMillis: Long): Boolean = false

    override var version: Int
        get() = withDbLock {
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA user_version").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
        set(value) {
            withDbLock {
                conn.createStatement().use { it.execute("PRAGMA user_version = $value") }
            }
        }

    override var maximumSize: Long
        get() = Long.MAX_VALUE
        set(_) {}

    override var pageSize: Long
        get() = 4096L
        set(_) {}

    override fun setMaximumSize(numBytes: Long): Long = Long.MAX_VALUE

    override fun query(query: String): Cursor = query(SimpleSQLiteQuery(query))

    override fun query(query: String, bindArgs: Array<out Any?>): Cursor =
        query(SimpleSQLiteQuery(query, bindArgs))

    override fun query(query: SupportSQLiteQuery): Cursor = withDbLock {
        val ps = conn.prepareStatement(query.sql)
        val collector = JvmBindCollector(ps)
        query.bindTo(collector)
        val rs = ps.executeQuery()
        JvmCursor.fromResultSet(rs, ps)
    }

    override fun query(query: SupportSQLiteQuery, cancellationSignal: CancellationSignal?): Cursor =
        query(query)

    override fun insert(table: String, conflictAlgorithm: Int, values: ContentValues): Long = withDbLock {
        val cols = values.keySet().toList()
        val placeholders = cols.joinToString(",") { "?" }
        val sql = "INSERT INTO $table (${cols.joinToString(",")}) VALUES ($placeholders)"
        conn.prepareStatement(sql).use { st ->
            cols.forEachIndexed { idx, col -> bindAny(st, idx + 1, values.get(col)) }
            st.executeUpdate()
        }
        conn.createStatement().use { s ->
            s.executeQuery("SELECT last_insert_rowid()").use { rs -> if (rs.next()) rs.getLong(1) else -1L }
        }
    }

    override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?): Int = withDbLock {
        val sql = buildString {
            append("DELETE FROM ").append(table)
            if (!whereClause.isNullOrBlank()) append(" WHERE ").append(whereClause)
        }
        conn.prepareStatement(sql).use { ps ->
            whereArgs?.forEachIndexed { i, arg -> bindAny(ps, i + 1, arg) }
            ps.executeUpdate()
        }
    }

    override fun update(table: String, conflictAlgorithm: Int, values: ContentValues, whereClause: String?, whereArgs: Array<out Any?>?): Int = withDbLock {
        val cols = values.keySet().toList()
        val sets = cols.joinToString(",") { "$it = ?" }
        val sql = buildString {
            append("UPDATE ").append(table).append(" SET ").append(sets)
            if (!whereClause.isNullOrBlank()) append(" WHERE ").append(whereClause)
        }
        conn.prepareStatement(sql).use { ps ->
            var idx = 1
            cols.forEach { bindAny(ps, idx++, values.get(it)) }
            whereArgs?.forEach { bindAny(ps, idx++, it) }
            ps.executeUpdate()
        }
    }

    override fun execSQL(sql: String) = withDbLock {
        conn.createStatement().use { it.execute(sql) }
        Unit
    }

    override fun execSQL(sql: String, bindArgs: Array<out Any?>) = withDbLock {
        conn.prepareStatement(sql).use { ps ->
            bindArgs.forEachIndexed { i, arg -> bindAny(ps, i + 1, arg) }
            ps.execute()
        }
        Unit
    }

    override val isReadOnly: Boolean get() = false
    override val isOpen: Boolean get() = open && !conn.isClosed
    override fun needUpgrade(newVersion: Int): Boolean = newVersion > version
    override val path: String get() = ":memory:"
    override fun setLocale(locale: Locale) {}
    override fun setMaxSqlCacheSize(cacheSize: Int) {}
    override fun setForeignKeyConstraintsEnabled(enabled: Boolean) {
        execSQL("PRAGMA foreign_keys = ${if (enabled) "ON" else "OFF"}")
    }
    override fun enableWriteAheadLogging(): Boolean = false
    override fun disableWriteAheadLogging() {}
    override val isWriteAheadLoggingEnabled: Boolean get() = false
    override val attachedDbs: List<android.util.Pair<String, String>>? get() = null
    override val isDatabaseIntegrityOk: Boolean get() = true

    override fun close() = withDbLock {
        open = false
        conn.close()
    }
}

private class JvmBindCollector(private val ps: PreparedStatement) : androidx.sqlite.db.SupportSQLiteProgram {
    override fun bindNull(index: Int) = ps.setNull(index, Types.NULL)
    override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
    override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
    override fun bindString(index: Int, value: String) = ps.setString(index, value)
    override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
    override fun clearBindings() = ps.clearParameters()
    override fun close() {}
}

private class JvmSqliteStatement(
    private val conn: Connection,
    private val dbLock: ReentrantLock,
    private val sql: String
) : SupportSQLiteStatement {
    private val ps: PreparedStatement = conn.prepareStatement(sql)

    override fun bindNull(index: Int) = ps.setNull(index, Types.NULL)
    override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
    override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
    override fun bindString(index: Int, value: String) = ps.setString(index, value)
    override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
    override fun clearBindings() = ps.clearParameters()
    override fun close() = ps.close()

    private inline fun <T> withLock(block: () -> T): T {
        dbLock.lock()
        return try { block() } finally { dbLock.unlock() }
    }

    override fun execute() = withLock { ps.execute(); Unit }
    override fun executeUpdateDelete(): Int = withLock { ps.executeUpdate() }
    override fun executeInsert(): Long = withLock {
        ps.executeUpdate()
        conn.createStatement().use { st ->
            st.executeQuery("SELECT last_insert_rowid()").use { rs -> if (rs.next()) rs.getLong(1) else -1L }
        }
    }
    override fun simpleQueryForLong(): Long = withLock {
        ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
    }
    override fun simpleQueryForString(): String? = withLock {
        ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
    }
}

private fun bindAny(ps: PreparedStatement, index: Int, value: Any?) {
    when (value) {
        null -> ps.setNull(index, Types.NULL)
        is Boolean -> ps.setInt(index, if (value) 1 else 0)
        is Byte -> ps.setInt(index, value.toInt())
        is Short -> ps.setInt(index, value.toInt())
        is Int -> ps.setInt(index, value)
        is Long -> ps.setLong(index, value)
        is Float -> ps.setFloat(index, value)
        is Double -> ps.setDouble(index, value)
        is ByteArray -> ps.setBytes(index, value)
        else -> ps.setString(index, value.toString())
    }
}

private class JvmCursor(
    private val cols: Array<String>,
    private val rows: List<Array<Any?>>
) : Cursor {
    private var pos = -1
    private var closed = false
    private var extras: Bundle = Bundle()

    override fun getCount(): Int = rows.size
    override fun getPosition(): Int = pos
    override fun move(offset: Int): Boolean = moveToPosition(pos + offset)
    override fun moveToPosition(position: Int): Boolean {
        if (position < -1 || position > rows.size) return false
        pos = position
        return pos in rows.indices
    }
    override fun moveToFirst(): Boolean = moveToPosition(0)
    override fun moveToLast(): Boolean = moveToPosition(rows.size - 1)
    override fun moveToNext(): Boolean = moveToPosition(pos + 1)
    override fun moveToPrevious(): Boolean = moveToPosition(pos - 1)
    override fun isFirst(): Boolean = pos == 0 && rows.isNotEmpty()
    override fun isLast(): Boolean = pos == rows.size - 1 && rows.isNotEmpty()
    override fun isBeforeFirst(): Boolean = pos < 0 || rows.isEmpty()
    override fun isAfterLast(): Boolean = pos >= rows.size || rows.isEmpty()
    override fun getColumnIndex(columnName: String): Int =
        cols.indexOfFirst { it.equals(columnName, ignoreCase = true) }
    override fun getColumnIndexOrThrow(columnName: String): Int {
        val idx = getColumnIndex(columnName)
        if (idx < 0) throw IllegalArgumentException("Column $columnName not found")
        return idx
    }
    override fun getColumnName(columnIndex: Int): String = cols[columnIndex]
    override fun getColumnNames(): Array<String> = cols
    override fun getColumnCount(): Int = cols.size
    private fun raw(col: Int): Any? = rows[pos][col]
    override fun getBlob(columnIndex: Int): ByteArray = (raw(columnIndex) as? ByteArray) ?: ByteArray(0)
    override fun getString(columnIndex: Int): String? = raw(columnIndex)?.toString()
    override fun copyStringToBuffer(columnIndex: Int, buffer: CharArrayBuffer) {}
    override fun getShort(columnIndex: Int): Short = (raw(columnIndex) as? Number)?.toShort() ?: 0
    override fun getInt(columnIndex: Int): Int = (raw(columnIndex) as? Number)?.toInt() ?: 0
    override fun getLong(columnIndex: Int): Long = (raw(columnIndex) as? Number)?.toLong() ?: 0L
    override fun getFloat(columnIndex: Int): Float = (raw(columnIndex) as? Number)?.toFloat() ?: 0f
    override fun getDouble(columnIndex: Int): Double = (raw(columnIndex) as? Number)?.toDouble() ?: 0.0
    override fun getType(columnIndex: Int): Int = when (raw(columnIndex)) {
        null -> Cursor.FIELD_TYPE_NULL
        is Int, is Long -> Cursor.FIELD_TYPE_INTEGER
        is Float, is Double -> Cursor.FIELD_TYPE_FLOAT
        is ByteArray -> Cursor.FIELD_TYPE_BLOB
        else -> Cursor.FIELD_TYPE_STRING
    }
    override fun isNull(columnIndex: Int): Boolean = raw(columnIndex) == null
    @Deprecated("Deprecated in Android Cursor")
    override fun deactivate() {}
    @Deprecated("Deprecated in Android Cursor")
    override fun requery(): Boolean = true
    override fun close() { closed = true }
    override fun isClosed(): Boolean = closed
    override fun registerContentObserver(observer: ContentObserver) {}
    override fun unregisterContentObserver(observer: ContentObserver) {}
    override fun registerDataSetObserver(observer: DataSetObserver) {}
    override fun unregisterDataSetObserver(observer: DataSetObserver) {}
    override fun setNotificationUri(cr: android.content.ContentResolver, uri: Uri) {}
    override fun getNotificationUri(): Uri? = null
    override fun getWantsAllOnMoveCalls(): Boolean = false
    override fun setExtras(extras: Bundle) { this.extras = extras }
    override fun getExtras(): Bundle = extras
    override fun respond(extras: Bundle): Bundle = Bundle()

    companion object {
        fun fromResultSet(rs: ResultSet, ps: PreparedStatement): JvmCursor {
            val md = rs.metaData
            val count = md.columnCount
            val colNames = Array(count) { i -> md.getColumnLabel(i + 1) }
            val list = mutableListOf<Array<Any?>>()
            while (rs.next()) {
                val row = Array<Any?>(count) { i -> rs.getObject(i + 1) }
                list.add(row)
            }
            rs.close()
            ps.close()
            return JvmCursor(colNames, list)
        }
    }
}
