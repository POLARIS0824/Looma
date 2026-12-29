package com.example.looma.feature.imagebed

import androidx.lifecycle.ViewModelProvider
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.data.ImageBedPreferences
import com.example.looma.feature.imagebed.data.S3ImageBedUploader
import com.example.looma.feature.imagebed.ui.ImageBedSettingsViewModel

class ImageBedModule(
    private val preferences: ImageBedPreferences,
    private val uploader: S3ImageBedUploader,
    val inserter: ImageInserter,
) {
    fun settingsViewModelFactory(): ViewModelProvider.Factory =
        ImageBedSettingsViewModel.factory(preferences, uploader)
}
