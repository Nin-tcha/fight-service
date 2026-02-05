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
