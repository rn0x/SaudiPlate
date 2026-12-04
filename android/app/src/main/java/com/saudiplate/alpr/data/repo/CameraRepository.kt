package com.saudiplate.alpr.data.repo

import com.saudiplate.alpr.data.local.AlprDatabase
import com.saudiplate.alpr.data.local.CameraSourceEntity
import com.saudiplate.alpr.data.local.SourceKind
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CameraRepository @Inject constructor(
    private val db: AlprDatabase,
    private val credentials: CredentialStore,
) {
    fun observeAll(): Flow<List<CameraSourceEntity>> = db.cameraDao().observeAll()

    suspend fun get(id: Long): CameraSourceEntity? = db.cameraDao().getById(id)

    /** Adds a discovered camera only once. Returns true when a row was added. */
    suspend fun addDiscovered(
        name: String,
        kind: SourceKind,
        url: String,
    ): Boolean {
        if (db.cameraDao().findByUrl(url) != null) return false
        add(name = name, kind = kind, url = url, username = null, password = null)
        return true
    }

    suspend fun add(
        name: String,
        kind: SourceKind,
        url: String?,
        username: String?,
        password: String?,
    ): Long {
        val id = db.cameraDao().insert(
            CameraSourceEntity(
                name = name.trim(),
                kind = kind.name,
                url = url?.trim()?.takeIf { it.isNotBlank() },
                username = username?.trim()?.takeIf { it.isNotBlank() },
            ),
        )
        if (!password.isNullOrEmpty()) credentials.savePassword(id, password)
        return id
    }

    suspend fun update(source: CameraSourceEntity, password: String? = null) {
        db.cameraDao().update(source)
        if (password != null) credentials.savePassword(source.id, password)
    }

    suspend fun delete(source: CameraSourceEntity) {
        credentials.deletePassword(source.id)
        db.cameraDao().delete(source)
    }

    suspend fun markConnection(id: Long, error: String?) {
        db.cameraDao().updateConnection(id, System.currentTimeMillis(), error)
    }

    suspend fun passwordFor(source: CameraSourceEntity): String? = credentials.password(source.id)

    fun kindOf(source: CameraSourceEntity): SourceKind =
        runCatching { SourceKind.valueOf(source.kind) }.getOrDefault(SourceKind.AUTO)
}
