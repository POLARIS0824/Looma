package com.example.looma.feature.sync.domain

import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.feature.sync.data.SyncNotConfiguredException
import com.example.looma.feature.sync.data.SyncStalledRelocationException

sealed interface SyncErrorMessage {
    data object StalledRelocation : SyncErrorMessage
    data object InvalidConfig : SyncErrorMessage
    data object AuthFailed : SyncErrorMessage
    data object BucketNotFound : SyncErrorMessage
    data object ClockSkew : SyncErrorMessage
    data object Network : SyncErrorMessage
    data object VaultUnavailable : SyncErrorMessage
    data object Generic : SyncErrorMessage
    data class Custom(val text: String) : SyncErrorMessage

    fun encode(): String = when (this) {
        StalledRelocation -> KEY_STALLED_RELOCATION
        InvalidConfig -> KEY_INVALID_CONFIG
        AuthFailed -> KEY_AUTH_FAILED
        BucketNotFound -> KEY_BUCKET_NOT_FOUND
        ClockSkew -> KEY_CLOCK_SKEW
        Network -> KEY_NETWORK
        VaultUnavailable -> KEY_VAULT_UNAVAILABLE
        Generic -> KEY_GENERIC
        is Custom -> text
    }

    companion object {
        private const val KEY_STALLED_RELOCATION = "looma:sync_err:stalled_relocation"
        private const val KEY_INVALID_CONFIG = "looma:sync_err:invalid_config"
        private const val KEY_AUTH_FAILED = "looma:sync_err:auth"
        private const val KEY_BUCKET_NOT_FOUND = "looma:sync_err:bucket_not_found"
        private const val KEY_CLOCK_SKEW = "looma:sync_err:clock_skew"
        private const val KEY_NETWORK = "looma:sync_err:network"
        private const val KEY_VAULT_UNAVAILABLE = "looma:sync_err:vault_unavailable"
        private const val KEY_GENERIC = "looma:sync_err:generic"

        fun fromThrowable(error: Throwable): SyncErrorMessage = when (error) {
            is SyncStalledRelocationException -> StalledRelocation
            is SyncNotConfiguredException -> InvalidConfig
            is S3Exception -> when (error.kind) {
                S3ErrorKind.InvalidConfig -> InvalidConfig
                S3ErrorKind.AuthFailed -> AuthFailed
                S3ErrorKind.BucketNotFound -> BucketNotFound
                S3ErrorKind.ClockSkew -> ClockSkew
                S3ErrorKind.Network -> Network
                else -> error.message.takeIf { it.isNotBlank() }?.let(::Custom) ?: Generic
            }
            is IllegalStateException, is IllegalArgumentException -> VaultUnavailable
            else -> error.message?.takeIf { it.isNotBlank() }?.let(::Custom) ?: Generic
        }

        fun decode(raw: String): SyncErrorMessage = when (raw) {
            KEY_STALLED_RELOCATION -> StalledRelocation
            KEY_INVALID_CONFIG -> InvalidConfig
            KEY_AUTH_FAILED -> AuthFailed
            KEY_BUCKET_NOT_FOUND -> BucketNotFound
            KEY_CLOCK_SKEW -> ClockSkew
            KEY_NETWORK -> Network
            KEY_VAULT_UNAVAILABLE -> VaultUnavailable
            KEY_GENERIC -> Generic
            else -> Custom(raw)
        }
    }
}
