package moe.meorion.filebox

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ServerProfilesInstrumentedTest {
    @Test fun migratesLegacyServerOnlyOnceAndPersistsEmptyList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("test_profiles_migration", 0)
        preferences.edit().clear().commit()
        try {
            val store = ServerProfileStore(preferences)
            val migrated = store.load("https://example.com", "existing-token")
            assertEquals(1, migrated.size)
            assertEquals("https://example.com", migrated.single().url)
            assertEquals("existing-token", migrated.single().token)
            assertEquals(migrated, store.load("https://example.com", "existing-token"))
            store.save(emptyList())
            assertTrue(store.load("https://example.com", "existing-token").isEmpty())
        } finally { preferences.edit().clear().commit() }
    }

    @Test fun serverNamesAndTokensRoundTripWithoutChangingIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("test_profiles_roundtrip", 0)
        try {
            val profiles = listOf(
                ServerProfile("a", "Cloudflare Worker", "https://a.example.com", "token-a"),
                ServerProfile("b", "VPS 中文", "https://b.example.com", "token-b"),
            )
            val store = ServerProfileStore(preferences)
            store.save(profiles)
            assertEquals(profiles, store.load("", ""))
            store.save(listOf(profiles[1].copy(name = "已编辑", token = "new-token")))
            assertEquals(listOf(profiles[1].copy(name = "已编辑", token = "new-token")), store.load("", ""))
        } finally { preferences.edit().clear().commit() }
    }
}
