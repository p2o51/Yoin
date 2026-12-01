package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.ProfileDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class InMemoryProfileDao : ProfileDao {
    val rows = linkedMapOf<String, Profile>()
    private val flow = MutableStateFlow<List<Profile>>(emptyList())

    /** While set and not complete, one-shot reads wait on it. */
    var holdReads: CompletableDeferred<Unit>? = null

    /** While set and not complete, upserts wait on it. */
    var holdUpserts: CompletableDeferred<Unit>? = null

    /** When true, one-shot reads throw to simulate an unavailable database. */
    var failReads: Boolean = false

    override fun observeAll(): Flow<List<Profile>> = flow.asStateFlow()

    override suspend fun getAll(): List<Profile> {
        holdReads?.await()
        check(!failReads) { "database unavailable" }
        return rows.values.toList()
    }

    override suspend fun getById(id: String): Profile? {
        holdReads?.await()
        check(!failReads) { "database unavailable" }
        return rows[id]
    }

    override suspend fun count(): Int = rows.size

    override suspend fun upsert(profile: Profile) {
        holdUpserts?.await()
        rows[profile.id] = profile
        flow.value = rows.values.toList()
    }

    override suspend fun delete(profile: Profile) {
        rows.remove(profile.id)
        flow.value = rows.values.toList()
    }

    override suspend fun deleteById(id: String) {
        rows.remove(id)
        flow.value = rows.values.toList()
    }
}

internal class InMemoryActiveIdStore(private var value: String? = null) : ProfileActiveIdStore {
    override fun read(): String? = value

    override fun write(id: String?) {
        value = id
    }
}
