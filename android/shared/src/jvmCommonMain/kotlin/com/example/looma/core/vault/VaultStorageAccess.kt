package com.example.looma.core.vault

import java.io.File

expect class VaultStorageAccess {
    fun hasAccess(): Boolean
    fun problemWith(directory: File): VaultProblem?
}
