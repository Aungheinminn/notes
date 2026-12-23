package com.aungheinmin.notes.data

import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

enum class AutoBackupInterval(val days: Int) { OFF(0), DAILY(1), EVERY_3_DAYS(3), WEEKLY(7) }

sealed interface DriveToken {
    data class Granted(val token: String) : DriveToken

    /** Google wants the person to agree again, which a background backup can't show. */
    data object NeedsPerson : DriveToken

    data object Failed : DriveToken
}

/**
 * One automatic backup, the same as Back up now. Anything that needs the person, such as the recovery key or
 * agreeing to Drive access again, pauses automatic backups until a backup from Settings goes through.
 */
class AutoBackup(
    private val sync: DriveSync,
    private val account: StateFlow<AccountState>,
    private val token: suspend (email: String) -> DriveToken,
    private val files: (String) -> DriveClient = ::HttpDriveFiles,
) {
    enum class Result { DONE, RETRY, PAUSED, SKIPPED }

    suspend fun run(): Result {
        val email = account.value.driveEmail ?: return Result.SKIPPED
        val t = when (val got = token(email)) {
            is DriveToken.Granted -> got.token
            DriveToken.NeedsPerson -> return pause(email)
            DriveToken.Failed -> return Result.RETRY
        }
        if (account.value.driveEmail != email) return Result.SKIPPED
        val drive = files(t)
        val outcome = try {
            sync.backUp(drive, drive)
        } catch (e: DriveException) {
            return if (e.status == 401 || e.status == 403) pause(email) else Result.RETRY
        } catch (e: IOException) {
            return Result.RETRY
        } catch (e: BackupFormatException) {
            return pause(email)
        } catch (e: VaultKeyFileException) {
            return pause(email)
        }
        return when (outcome) {
            is DriveOutcome.BackedUp -> Result.DONE
            DriveOutcome.NeedsRecoveryKey, is DriveOutcome.NeedsKeyFromDrive, DriveOutcome.KeyMissing -> pause(email)
            else -> Result.DONE
        }
    }

    private fun pause(email: String): Result {
        if (account.value.driveEmail != email) return Result.SKIPPED
        sync.pauseAuto()
        return Result.PAUSED
    }
}
