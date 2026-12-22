package com.example.looma.feature.agent.ui.providers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ModelProviderEditRaceRegressionTest {
    private lateinit var mainDispatcher: TestDispatcher
    private var client: HttpClient? = null

    @Before
    fun setUp() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        client?.close()
        if (::mainDispatcher.isInitialized) Dispatchers.resetMain()
    }

    @Test
    fun editViewModelOpensStoredConnectionWhenCreatedBeforeRepositoryLoads() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val stored = ProviderConnection(
            id = "conn-1",
            name = "Stored Provider",
            preset = ProviderPreset.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "",
            models = listOf(ProviderModel("gpt-4o", true)),
        )
        runBlocking {
            withTimeout(5_000) {
                AgentProviderStore(context).saveConnections(listOf(stored))
            }
        }

        val httpClient = HttpClient(MockEngine { respond("", HttpStatusCode.OK) })
        client = httpClient
        val repository = AgentProviderRepository(
            AgentProviderStore(context),
            ProviderCatalogClient(httpClient),
        )
        val viewModel = ModelProviderEditViewModel(repository, "conn-1")

        runBlocking {
            withTimeout(5_000) {
                while (true) {
                    mainDispatcher.scheduler.runCurrent()
                    if (repository.loaded.value) break
                    delay(10)
                }
            }
        }
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(
            "expected edit screen to bind the stored connection",
            viewModel.uiState.value.saved,
        )
        assertEquals("Stored Provider", viewModel.name.text.toString())
        assertEquals("https://api.openai.com/v1", viewModel.baseUrl.text.toString())
        assertEquals(listOf("gpt-4o"), viewModel.uiState.value.models.map { it.id })
        assertEquals(listOf(true), viewModel.uiState.value.models.map { it.enabled })
    }
}
