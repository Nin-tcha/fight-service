package fr.gatcha.fight.engine;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BattleEngineTest {

    @Test
    void testDeterministicBehavior_sameSeedProducesSameResult() {
        BattleEngine engine = new BattleEngine();
        
        long seed = 42L;
        
        var playerAData = createTestMonster("Fire Dragon", 1000, 150, 50, 80);
        var playerBData = createTestMonster("Water Serpent", 900, 140, 60, 85);
        
        List<Map<String, Object>> teamA = List.of(playerAData);
        List<Map<String, Object>> teamB = List.of(playerBData);
        
        BattleEngine.BattleResult firstResult = engine.simulate("PlayerA", teamA, "PlayerB", teamB, seed);
        
        for (int i = 1; i < 10; i++) {
            BattleEngine.BattleResult currentResult = engine.simulate("PlayerA", teamA, "PlayerB", teamB, seed);
            
            assertEquals(firstResult.winner(), currentResult.winner(), 
                "Run #" + (i + 1) + ": Same seed should produce the same winner");
            
            assertEquals(firstResult.events().size(), currentResult.events().size(), 
                "Run #" + (i + 1) + ": Same seed should produce identical event count");
            
            assertEquals(seed, currentResult.seed(), "Result should contain the seed");
        }
        
        assertEquals(seed, firstResult.seed(), "Result should contain the seed");
    }
    
    @Test
    void testDeterministicBehavior_differentSeedsMayProduceDifferentResults() {
        BattleEngine engine = new BattleEngine();
        
        var playerAData = createTestMonster("Fire Dragon", 1000, 150, 50, 80);
        var playerBData = createTestMonster("Water Serpent", 1000, 150, 50, 80);
        
        List<Map<String, Object>> teamA = List.of(playerAData);
        List<Map<String, Object>> teamB = List.of(playerBData);
        
        BattleEngine.BattleResult result1 = engine.simulate("PlayerA", teamA, "PlayerB", teamB, 123L);
        BattleEngine.BattleResult result2 = engine.simulate("PlayerA", teamA, "PlayerB", teamB, 456L);
        
        assertEquals(123L, result1.seed());
        assertEquals(456L, result2.seed());
        
        assertNotNull(result1.winner());
        assertNotNull(result2.winner());
    }
    
    @Test
    void testBattleCompletesWithValidWinner() {
        BattleEngine engine = new BattleEngine();
        
        var strongMonster = createTestMonster("Strong Monster", 2000, 300, 100, 90);
        var weakMonster = createTestMonster("Weak Monster", 100, 20, 10, 50);
        
        List<Map<String, Object>> teamA = List.of(strongMonster);
        List<Map<String, Object>> teamB = List.of(weakMonster);
        
        BattleEngine.BattleResult result = engine.simulate("PlayerA", teamA, "PlayerB", teamB, 1L);
        
        assertEquals("PlayerA", result.winner());
        assertFalse(result.events().isEmpty());
        assertTrue(result.events().stream().anyMatch(e -> e.type.equals("VICTORY")));
    }
    
    @Test
    void testTeamCombat_secondMonsterEntersAfterFirstIsKO() {
        BattleEngine engine = new BattleEngine();

        // PlayerA team: weak first monster, very strong second
        var weakA = createTeamMonster("Weak A", 50, 10, 0, 50);
        var strongA = createTeamMonster("Strong A", 5000, 999, 0, 50);

        // PlayerB team: one monster strong enough to KO weakA but loses to strongA
        var strongB = createTeamMonster("Strong B", 500, 200, 0, 80);

        BattleEngine.BattleResult result = engine.simulate(
                "PlayerA", List.of(weakA, strongA),
                "PlayerB", List.of(strongB),
                1L);

        assertEquals("PlayerA", result.winner());

        // Weak A should have been KO'd
        assertTrue(result.events().stream()
                .anyMatch(e -> "KO".equals(e.type) && "Weak A".equals(e.target)),
                "Weak A must be KO'd");

        // Strong A should have entered after Weak A died
        assertTrue(result.events().stream()
                .anyMatch(e -> "MONSTER_ENTERED".equals(e.type) && "Strong A".equals(e.actor)),
                "Strong A must enter after Weak A is KO'd");

        // MONSTER_ENTERED must come after the KO in the event list
        int koIndex = -1, enterIndex = -1;
        var events = result.events();
        for (int i = 0; i < events.size(); i++) {
            if ("KO".equals(events.get(i).type) && "Weak A".equals(events.get(i).target)) koIndex = i;
            if ("MONSTER_ENTERED".equals(events.get(i).type) && "Strong A".equals(events.get(i).actor)) enterIndex = i;
        }
        assertTrue(enterIndex > koIndex, "MONSTER_ENTERED must follow the KO event");
    }

    /**
     * Creates a test monster with the structure that BattleEngine actually reads:
     * top-level name, element, stats, and skills list.
     */
    private Map<String, Object> createTeamMonster(String name, int hp, int atk, int def, int vit) {
        return Map.of(
            "name", name,
            "level", 1,
            "element", "FEU",
            "hp", hp,
            "atk", atk,
            "def", def,
            "vit", vit,
            "skills", List.of(
                Map.of(
                    "name", "Basic Strike",
                    "skillNumber", 3,
                    "cooldown", 0,
                    "baseDamage", 50,
                    "scalingRatio", 0.5,
                    "scalingStat", "ATK",
                    "upgradeLevel", 0
                )
            )
        );
    }

    /**
     * Helper to create test monster data matching the structure expected by BattleEngine
     */
    private Map<String, Object> createTestMonster(String name, int hp, int atk, int def, int vit) {
        return Map.of(
            "level", 1,
            "hp", hp,
            "atk", atk,
            "def", def,
            "vit", vit,
            "definition", Map.of(
                "name", name,
                "skills", List.of(
                    Map.of(
                        "name", "Basic Attack",
                        "priority", 1,
                        "cooldown", 0,
                        "baseAmount", 50,
                        "levelRatio", 5.0,
                        "statMultiplier", 0.8,
                        "scalingStat", "ATK"
                    )
                )
            )
        );
    }
}
