package com.gpo.yoin.ui.settings.sync

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.transfer.memories.MemorySource
import com.gpo.yoin.shared.portability.ExportSummary
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.ui.settings.removeProfileCard
import java.io.InputStream
import java.io.OutputStream

/**
 * What the backup and 转移 Memories screens ask of the data layer ([com.gpo.yoin.data.sync.backup.MemoriesPortability]
 * plus the profiles' music services). An interface so the ViewModels are tested with a fake.
 */
interface MemoriesOps {
    fun backupFileName(): String

    suspend fun export(out: OutputStream): ExportSummary

    /** @throws com.gpo.yoin.shared.portability.BackupReadException */
    suspend fun readBackup(input: InputStream): ImportPlan

    suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget>): ImportResult

    suspend fun transferSources(): List<Pair<MemorySource, TransferAccount>>

    /** The account in use on this device. */
    fun activeProfileId(): String?

    /** Removes a profile's card from this device, the same way Settings › account › Remove does. */
    suspend fun removeProfile(profileId: String)
}

/** [MemoriesOps] over the app's container. */
class AppMemoriesOps(private val container: AppContainer) : MemoriesOps {
    private val portability get() = container.memoriesPortability

    override fun backupFileName(): String = portability.backupFileName()

    override suspend fun export(out: OutputStream): ExportSummary = portability.export(out)

    override suspend fun readBackup(input: InputStream): ImportPlan = portability.readBackup(input)

    override suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget>): ImportResult =
        portability.import(plan, choices)

    override suspend fun transferSources(): List<Pair<MemorySource, TransferAccount>> = portability.transferSources()

    override fun activeProfileId(): String? = container.profileManager.activeProfileId.value

    override suspend fun removeProfile(profileId: String) = removeProfileCard(container, profileId)
}
