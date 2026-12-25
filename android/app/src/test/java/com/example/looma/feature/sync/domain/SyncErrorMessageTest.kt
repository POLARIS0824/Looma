package com.example.looma.feature.sync.domain

import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.feature.sync.data.SyncNotConfiguredException
import com.example.looma.feature.sync.data.SyncStalledRelocationException
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncErrorMessageTest {

    @Test
    fun mapsExceptionsToTypedMessagesWithoutContext() {
        val stalled = StalledRelocation(journalId = "j1", sourcePath = "/a", destinationPath = "/b")
        assertEquals(SyncErrorMessage.StalledRelocation, SyncErrorMessage.fromThrowable(SyncStalledRelocationException(stalled)))
        assertEquals(SyncErrorMessage.InvalidConfig, SyncErrorMessage.fromThrowable(SyncNotConfiguredException()))
        assertEquals(SyncErrorMessage.InvalidConfig, SyncErrorMessage.fromThrowable(S3Exception(kind = S3ErrorKind.InvalidConfig, message = "bad")))
        assertEquals(SyncErrorMessage.AuthFailed, SyncErrorMessage.fromThrowable(S3Exception(kind = S3ErrorKind.AuthFailed, message = "403")))
        assertEquals(SyncErrorMessage.BucketNotFound, SyncErrorMessage.fromThrowable(S3Exception(kind = S3ErrorKind.BucketNotFound, message = "404")))
        assertEquals(SyncErrorMessage.ClockSkew, SyncErrorMessage.fromThrowable(S3Exception(kind = S3ErrorKind.ClockSkew, message = "skew")))
        assertEquals(SyncErrorMessage.Network, SyncErrorMessage.fromThrowable(S3Exception(kind = S3ErrorKind.Network, message = "io")))
        assertEquals(SyncErrorMessage.VaultUnavailable, SyncErrorMessage.fromThrowable(IllegalStateException("missing")))
        assertEquals(SyncErrorMessage.Custom("disk full"), SyncErrorMessage.fromThrowable(RuntimeException("disk full")))
        assertEquals(SyncErrorMessage.Generic, SyncErrorMessage.fromThrowable(RuntimeException("   ")))
    }

    @Test
    fun encodeAndDecodeRoundTripAllVariants() {
        val variants = listOf(
            SyncErrorMessage.StalledRelocation,
            SyncErrorMessage.InvalidConfig,
            SyncErrorMessage.AuthFailed,
            SyncErrorMessage.BucketNotFound,
            SyncErrorMessage.ClockSkew,
            SyncErrorMessage.Network,
            SyncErrorMessage.VaultUnavailable,
            SyncErrorMessage.Generic,
            SyncErrorMessage.Custom("Unexpected server response"),
        )
        for (variant in variants) {
            assertEquals(variant, SyncErrorMessage.decode(variant.encode()))
        }
    }
}
