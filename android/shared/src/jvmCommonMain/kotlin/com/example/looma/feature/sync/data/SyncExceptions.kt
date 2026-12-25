package com.example.looma.feature.sync.data

import com.example.looma.core.work.VaultChangedWorkException
import java.io.IOException

class SyncVaultChangedException :
    IOException("Active vault changed during sync"),
    VaultChangedWorkException
