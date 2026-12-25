package com.example.looma.core.vault

import com.example.looma.core.model.Vault

enum class VaultProblem { NoPermission, NotMounted, OutsidePrimaryStorage, Missing, NotReadWritable, PathTooLong }

/* 整个 app 的 vault 状态。导航、设置页和 VaultSetup 页都读它 */
sealed interface VaultStatus {
    data object Checking : VaultStatus
    data object None : VaultStatus
    data class Ready(val vault: Vault) : VaultStatus
    data class Unavailable(val vault: Vault, val problem: VaultProblem) : VaultStatus
}