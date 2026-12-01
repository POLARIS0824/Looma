package com.example.looma.core.model

import java.io.File

@JvmInline
value class VaultId(val value: String)

data class Vault(
    val id: VaultId,
    val rootPath: String,
) {
    val name: String get() = File(rootPath).name
}
