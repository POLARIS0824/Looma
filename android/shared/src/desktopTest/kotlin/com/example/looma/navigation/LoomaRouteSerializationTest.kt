package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class LoomaRouteSerializationTest {
    private val json = Json

    @Test
    fun allTwelveRoutesRoundTripThroughKotlinxSerialization() {
        val routes: List<LoomaRoute> = listOf(
            LoomaRoute.VaultSetup,
            LoomaRoute.Home,
            LoomaRoute.Trash,
            LoomaRoute.Agent,
            LoomaRoute.ModelProviders,
            LoomaRoute.ModelProviderEdit(connectionId = "conn-1"),
            LoomaRoute.Settings,
            LoomaRoute.About,
            LoomaRoute.ImageBedSettings,
            LoomaRoute.SyncSettings,
            LoomaRoute.SemanticSearchSettings,
            LoomaRoute.Note(
                vaultId = "vault-1",
                relativePath = "folder/note.md",
                isNew = true,
                passage = PassageAnchor(revision = "rev-1", start = 0, end = 12),
                visitId = "visit-42",
            ),
        )

        for (route in routes) {
            val encoded = json.encodeToString<LoomaRoute>(route)
            val decoded = json.decodeFromString<LoomaRoute>(encoded)
            assertEquals(route, decoded)
        }
    }

    @Test
    fun retargetNoteVisitsUpdatesMatchingEntriesOnly() {
        val from = NoteId(VaultId("v1"), NotePath("old.md"))
        val to = NoteId(VaultId("v1"), NotePath("new.md"))
        val other = NoteId(VaultId("v1"), NotePath("other.md"))
        val stack = mutableListOf<NavKey>(
            LoomaRoute.Home,
            LoomaRoute.Note.from(from),
            LoomaRoute.Note.from(other),
        )

        stack.retargetNoteVisits(from, to)

        assertEquals(LoomaRoute.Home, stack[0])
        assertEquals(to, (stack[1] as LoomaRoute.Note).noteId())
        assertEquals(other, (stack[2] as LoomaRoute.Note).noteId())
    }
}
