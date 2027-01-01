package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.portability.ParsedBackup

/** Where Memories are copied from. Copy, never move: the source is only read. */
sealed interface MemorySource {
    /** A profile on this device. */
    data class LocalProfile(val profileId: String) : MemorySource

    /** An account only in the cloud, read from this device's sync replica (no sign-in needed). */
    data class CloudAccount(val syncProfileId: String) : MemorySource

    /** One account of a backup file that was read ([com.gpo.yoin.data.sync.backup.BackupReader]). */
    data class BackupAccount(val backup: ParsedBackup, val scope: String) : MemorySource
}
