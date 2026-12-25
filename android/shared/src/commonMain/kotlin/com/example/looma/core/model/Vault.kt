package com.example.looma.core.model

import kotlin.jvm.JvmInline

@JvmInline
value class VaultId(val value: String)

data class Vault(
    val id: VaultId,
    val rootPath: String,
) {
    val name: String
        get() = rootPath.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
}
