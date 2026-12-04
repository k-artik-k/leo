package app.leo.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.leo.assistant.core.command.CommandResult
import app.leo.assistant.eastereggs.EasterEggEngine
import app.leo.assistant.eastereggs.EasterEggRegistry
import app.leo.assistant.eastereggs.SessionEggTracker
import app.leo.assistant.storage.EasterEggProgressStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EasterEggEngineTest {

    private lateinit var store: EasterEggProgressStore
    private lateinit var registry: EasterEggRegistry
    private lateinit var engine: EasterEggEngine
    private lateinit var tracker: SessionEggTracker

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        store = EasterEggProgressStore(context)
        registry = EasterEggRegistry()
        engine = EasterEggEngine(registry, store)
        tracker = SessionEggTracker()
    }

    @Test
    fun registry_hasUniqueIdsAndAvoidsClicheTriggers() {
        val ids = registry.definitions.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        val allTriggers = registry.definitions.flatMap { it.triggerPhrases }
        assertTrue("42" !in allTriggers)
        assertTrue("sudo" !in allTriggers)
        assertTrue("hello world" !in allTriggers)
        assertTrue(registry.definitions.size >= 25)
    }

    @Test
    fun spellCombos_unlockTorchMarauderAndHonoraryPrefect() = runTest {
        store.clearAll()
        repeat(3) {
            engine.recordFunctionalSpell("hp_lumos", tracker, LocalTime.of(14, 0))
            engine.recordFunctionalSpell("hp_nox", tracker, LocalTime.of(14, 1))
        }
        engine.recordFunctionalSpell("hp_tempus", tracker, LocalTime.of(14, 2))
        engine.recordFunctionalSpell("hp_revelio", tracker, LocalTime.of(14, 3))

        val unlocked = store.discoveries.first()
        assertTrue("hp_lumos" in unlocked)
        assertTrue("hp_nox" in unlocked)
        assertTrue("combo_torch_marauder" in unlocked)
        assertTrue("combo_prefect" in unlocked)
    }

    @Test
    fun timeDependentDiscoveries_unlockOnlyInsideExpectedWindow() = runTest {
        store.clearAll()
        val nightUnlocked = engine.recordFunctionalSpell("hp_nox", tracker, LocalTime.of(2, 15))
        assertTrue("time_night_owl" in nightUnlocked)

        val aligned = engine.checkTimeAlignmentUnlock(LocalTime.of(11, 11))
        assertTrue(aligned)
    }

    @Test
    fun coinFlip_rareEdgeDiscoveryTriggersDeterministicallyOnThreshold() = runTest {
        store.clearAll()
        repeat(3) {
            engine.handleCoinFlip(tracker, seed = 8L)
        }
        val fourth = engine.handleCoinFlip(tracker, seed = 8L)
        assertEquals("classic_coin_rare", fourth.eggUnlockedId)
    }

    @Test
    fun nonCommandEasterEggs_returnExpectedOriginalResponses() = runTest {
        store.clearAll()
        val sw = engine.tryHandleNonCommandEgg("hello there", tracker)
        assertNotNull(sw)
        assertTrue(sw!!.message.contains("Kenobi"))

        val rm = engine.tryHandleNonCommandEgg("rm -rf /", tracker)
        assertNotNull(rm)
        assertTrue(rm is CommandResult.Success)
    }
}
