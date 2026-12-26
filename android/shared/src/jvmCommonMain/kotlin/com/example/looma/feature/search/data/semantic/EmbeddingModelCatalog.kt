package com.example.looma.feature.search.data.semantic

import com.example.looma.core.localmodel.ModelFileSpec

object EmbeddingModelCatalog {
    private const val REPO_BASE_URL =
        "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/" +
            "9be6e8b90982095dc05c2bd162e4b954ee4dbac7/"

    val MODEL = ModelFileSpec(
        fileName = "embeddinggemma-2-text-270m.litertlm",
        bytes = 164_626_432L,
        sha256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
        url = "${REPO_BASE_URL}embeddinggemma-2-text-270m.litertlm",
    )

    const val VECTOR_SPACE_ID = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"
}
