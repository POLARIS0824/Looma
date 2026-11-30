package com.example.looma.data.search

import android.os.Build
import com.example.looma.data.inference.ModelFileDownloader
import com.example.looma.data.inference.ModelFileSpec
import com.example.looma.embedding.EmbeddingBackend
import java.io.File

internal typealias EmbeddingModelSpec = ModelFileSpec

internal object EmbeddingModelCatalog {
    private const val REPO_BASE_URL =
        "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/" +
            "9be6e8b90982095dc05c2bd162e4b954ee4dbac7/"

    val CPU_MODEL = EmbeddingModelSpec(
        fileName = "embeddinggemma-2-text-270m.litertlm",
        bytes = 164_626_432L,
        sha256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
        url = "${REPO_BASE_URL}embeddinggemma-2-text-270m.litertlm",
    )

    const val VECTOR_SPACE_ID = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"

    private val NPU_MODELS_BY_SOC: Map<String, EmbeddingModelSpec> = mapOf(
        "tensor g5" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Google_Tensor_G5.litertlm",
            bytes = 166_007_264L,
            sha256 = "f066663433a31a8228b46f3271d2714a3b72a341ed4563cbc6d90f2e3dd0162d",
        ),
        "tensor g6" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Google_Tensor_G6.litertlm",
            bytes = 199_532_256L,
            sha256 = "4cd282395a7b611ec8dec95160cd31a1f471a7b1cde1fc71717aa539c2a29883",
        ),
        "mt6991" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_MediaTek_MT6991.litertlm",
            bytes = 416_350_208L,
            sha256 = "7acc8e334d882216207c23b7a477179d5af530d67fd8e2cb50ab42d3457f90c0",
        ),
        "mt6993" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_MediaTek_MT6993.litertlm",
            bytes = 385_925_120L,
            sha256 = "eff006451073498117f454c7ab27f274b5fe14a54af49be239e8f480ee49fa36",
        ),
        "qcs8275" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Qualcomm_QCS8275.litertlm",
            bytes = 208_011_264L,
            sha256 = "128c32151613a5bbf8b5695b2d9ae271057338febbf06e3aeebf29e1353cb51d",
        ),
        "sm8550" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Qualcomm_SM8550.litertlm",
            bytes = 207_896_576L,
            sha256 = "6a5043146940e738cfa9111aa445b1cdb3dc7bbef30caef367622f14ada1a895",
        ),
        "sm8650" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Qualcomm_SM8650.litertlm",
            bytes = 207_798_272L,
            sha256 = "7dabcb17eed982d6de4435aaf29cc56147a627f6ab20a1e37aadd7af5399457b",
        ),
        "sm8750" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm",
            bytes = 187_596_800L,
            sha256 = "b5615709768db4ca4fb4f04514e7e41b0680ccb12dd5f90371193f7fd12e7c99",
        ),
        "sm8850" to npuSpec(
            fileName = "embeddinggemma-2-text-270m_Qualcomm_SM8850.litertlm",
            bytes = 202_293_248L,
            sha256 = "72992b649c812ae9e30ffa9ad88fc662e649f7b643500d28051fbd457ad0d22a",
        ),
    )

    fun currentSoc(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.trim().lowercase() else ""

    fun supportsNpu(soc: String = currentSoc()): Boolean =
        soc.trim().lowercase() in NPU_MODELS_BY_SOC

    fun effectiveBackend(backend: EmbeddingBackend, soc: String = currentSoc()): EmbeddingBackend =
        if (backend == EmbeddingBackend.NPU && !supportsNpu(soc)) EmbeddingBackend.CPU else backend

    fun resolve(backend: EmbeddingBackend, soc: String = currentSoc()): EmbeddingModelSpec =
        if (backend == EmbeddingBackend.NPU) NPU_MODELS_BY_SOC[soc.trim().lowercase()] ?: CPU_MODEL
        else CPU_MODEL

    fun allSpecs(): List<EmbeddingModelSpec> = listOf(CPU_MODEL) + NPU_MODELS_BY_SOC.values

    private fun npuSpec(fileName: String, bytes: Long, sha256: String) = EmbeddingModelSpec(
        fileName = fileName,
        bytes = bytes,
        sha256 = sha256,
        url = "$REPO_BASE_URL$fileName",
    )
}

internal class EmbeddingModelFile(
    directory: File,
    private val activeSpec: () -> EmbeddingModelSpec = { EmbeddingModelCatalog.CPU_MODEL },
) {
    private val downloader = ModelFileDownloader(directory)

    fun exists(spec: EmbeddingModelSpec = activeSpec()): Boolean = downloader.exists(spec)

    fun partialProgress(spec: EmbeddingModelSpec = activeSpec()): Int = downloader.partialProgress(spec)

    suspend fun open(spec: EmbeddingModelSpec = activeSpec()): File? = downloader.open(spec)

    suspend fun delete(spec: EmbeddingModelSpec = activeSpec()) = downloader.delete(spec)

    suspend fun download(
        onProgress: suspend (Int) -> Unit,
        spec: EmbeddingModelSpec = activeSpec(),
    ) = downloader.download(spec, onProgress)
}
