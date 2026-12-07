package com.example.looma.feature.imagebed

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.data.AndroidImageCompressor
import com.example.looma.feature.imagebed.data.DefaultImageInserter
import com.example.looma.feature.imagebed.data.ImageBedPreferences
import com.example.looma.feature.imagebed.data.S3ImageBedUploader
import com.example.looma.feature.imagebed.ui.ImageBedSettingsViewModel

class ImageBedModule(
    context: Context,
    notes: NoteStore,
    s3Client: S3Client,
) {
    private val appContext = context.applicationContext

    private val preferences: ImageBedPreferences = ImageBedPreferences(appContext)

    private val uploader: S3ImageBedUploader = S3ImageBedUploader(
        s3Client = s3Client,
        compressor = AndroidImageCompressor(),
    )

    val inserter: ImageInserter = DefaultImageInserter(
        context = appContext,
        notes = notes,
        preferences = preferences,
        s3Uploader = uploader,
    )

    fun settingsViewModelFactory(): ViewModelProvider.Factory =
        ImageBedSettingsViewModel.factory(preferences, uploader)
}
