package com.example.looma.feature.search.data.semantic

import com.example.looma.core.work.NonRetryableWorkException
import com.example.looma.core.work.VaultChangedWorkException
import java.io.IOException

class SemanticModelMissingException : IOException(), NonRetryableWorkException

class SemanticVaultChangedException : IOException(), VaultChangedWorkException
