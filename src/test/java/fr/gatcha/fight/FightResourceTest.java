package fr.gatcha.fight;

import fr.gatcha.common.client.AuthClient;
import fr.gatcha.fight.client.MonsterClient;
import fr.gatcha.fight.client.PlayerClient;
import fr.gatcha.fight.model.CombatHistory;
import fr.gatcha.fight.model.LeaderboardEntry;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@QuarkusTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FightResourceTest {

    @InjectMock
    @RestClient
    AuthClient authClient;

    @InjectMock
    @RestClient
    PlayerClient playerClient;

    @InjectMock
    @RestClient
    MonsterClient monsterClient;

    private static final String TOKEN = "test-token";
    private static final String PLAYER_A = "playerA";
    private static final String PLAYER_B = "playerB";

    @BeforeEach
    @Transactional
    void setup() {
        CombatHistory.deleteAll();
        LeaderboardEntry.deleteAll();

        // Mock auth: any token -> returns PLAYER_A
        when(authClient.validate(any())).thenReturn(Map.of("username", PLAYER_A));
    }

    // ========================
    // GET /fight/history Tests
    // ========================

    @Test
    @Order(1)
    void testHistory_returnsEmptyListWhenNoFights() {
        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/history")
        .then()
            .statusCode(200)
            .body("$", hasSize(0));
    }

    @Test
    @Order(2)
    void testHistory_returnsFightsForPlayer() {
        seedCombatHistory();

        // Sorted by foughtAt DESC — h2 (30min ago) comes first, h1 (1hr ago) second
        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/history?limit=10")
        .then()
            .statusCode(200)
            .body("$", hasSize(2))
            .body("[0].playerA", is(PLAYER_A))
            .body("[0].winner", notNullValue())
            .body("[0].monsterBId", is(300))
            .body("[1].playerA", is(PLAYER_A))
            .body("[1].playerAEloAfter", greaterThan(0))
            .body("[1].monsterAId", is(100))
            .body("[1].monsterBId", is(200));
    }

    @Test
    @Order(3)
    void testHistory_respectsLimitParam() {
        seedCombatHistory();

        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/history?limit=1")
        .then()
            .statusCode(200)
            .body("$", hasSize(1));
    }

    @Test
    @Order(4)
    void testHistory_requiresAuth() {
        given()
        .when()
            .get("/fight/history")
        .then()
            .statusCode(401);
    }

    @Test
    @Order(5)
    void testHistory_returns401ForInvalidToken() {
        when(authClient.validate(any())).thenThrow(new RuntimeException("Invalid token"));

        given()
            .header("Authorization", "invalid-token")
        .when()
            .get("/fight/history")
        .then()
            .statusCode(401);
    }

    @Test
    @Order(6)
    void testHistory_excludesNonCompletedFights() {
        seedCombatHistory(); // seeds 2 COMPLETED fights
        seedPendingFight();  // seeds 1 PENDING_STAMINA fight

        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/history?limit=10")
        .then()
            .statusCode(200)
            .body("$", hasSize(2)); // only COMPLETED fights returned
    }

    // ============================
    // POST /fight/replay Tests
    // ============================

    @Test
    @Order(10)
    void testReplay_returnsEventsAndMonsters() {
        Long historyId = seedSingleCombatHistory();

        // Mock player teams and monster data for replay
        when(playerClient.getTeam(PLAYER_A)).thenReturn(List.of(100L));
        when(playerClient.getTeam(PLAYER_B)).thenReturn(List.of(200L));
        when(monsterClient.getBatch(List.of(100L))).thenReturn(List.of(createTestMonster("Dragon", 500, 100, 50, 80)));
        when(monsterClient.getBatch(List.of(200L))).thenReturn(List.of(createTestMonster("Serpent", 450, 90, 60, 75)));

        given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/" + historyId)
        .then()
            .statusCode(200)
            .body("original.id", is(historyId.intValue()))
            .body("original.playerA", is(PLAYER_A))
            .body("original.playerB", is(PLAYER_B))
            .body("replay.winner", notNullValue())
            .body("replay.events", not(empty()))
            .body("monsterA", notNullValue())
            .body("monsterB", notNullValue())
            .body("monsterA.name", is("Dragon"))
            .body("monsterB.name", is("Serpent"));
    }

    @Test
    @Order(11)
    void testReplay_isDeterministic() {
        Long historyId = seedSingleCombatHistory();

        when(playerClient.getTeam(PLAYER_A)).thenReturn(List.of(100L));
        when(playerClient.getTeam(PLAYER_B)).thenReturn(List.of(200L));
        when(monsterClient.getBatch(List.of(100L))).thenReturn(List.of(createTestMonster("Dragon", 500, 100, 50, 80)));
        when(monsterClient.getBatch(List.of(200L))).thenReturn(List.of(createTestMonster("Serpent", 450, 90, 60, 75)));

        // First replay
        String winner1 = given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/" + historyId)
        .then()
            .statusCode(200)
        .extract()
            .path("replay.winner");

        // Second replay — same seed should produce same result
        String winner2 = given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/" + historyId)
        .then()
            .statusCode(200)
        .extract()
            .path("replay.winner");

        Assertions.assertEquals(winner1, winner2, "Replaying the same fight should produce the same winner");
    }

    @Test
    @Order(12)
    void testReplay_returns404ForUnknownId() {
        given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/99999")
        .then()
            .statusCode(404);
    }

    @Test
    @Order(13)
    void testReplay_returns403ForOtherPlayersHistory() {
        Long historyId = seedOtherPlayerHistory();

        given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/" + historyId)
        .then()
            .statusCode(403);
    }

    @Test
    @Order(14)
    void testReplay_requiresAuth() {
        given()
            .contentType(ContentType.JSON)
        .when()
            .post("/fight/replay/1")
        .then()
            .statusCode(401);
    }

    // ============================
    // POST /fight/start Tests (now async — returns 202)
    // ============================

    @Test
    @Order(20)
    void testStartFight_returns202WithPendingStamina() {
        given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
            .body(Map.of("opponent", PLAYER_B))
        .when()
            .post("/fight/start")
        .then()
            .statusCode(202)
            .body("fightId", notNullValue())
            .body("status", equalTo("PENDING_STAMINA"))
            .body("message", containsString("stamina"));
    }

    @Test
    @Order(21)
    void testStartFight_createsPendingCombatHistory() {
        Integer fightId = given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
            .body(Map.of("opponent", PLAYER_B))
        .when()
            .post("/fight/start")
        .then()
            .statusCode(202)
            .extract()
            .path("fightId");

        // Verify the fight was persisted in PENDING_STAMINA status
        CombatHistory fight = CombatHistory.findById(fightId.longValue());
        Assertions.assertNotNull(fight, "Combat history should be persisted");
        Assertions.assertEquals(PLAYER_A, fight.playerA);
        Assertions.assertEquals(PLAYER_B, fight.playerB);
        Assertions.assertEquals("PENDING_STAMINA", fight.status);
        Assertions.assertNotNull(fight.seed, "Seed should be set");
    }

    @Test
    @Order(22)
    void testStartFight_requiresAuth() {
        given()
            .contentType(ContentType.JSON)
            .body(Map.of("opponent", PLAYER_B))
        .when()
            .post("/fight/start")
        .then()
            .statusCode(401);
    }

    @Test
    @Order(23)
    void testStartFight_cannotFightSelf() {
        given()
            .header("Authorization", TOKEN)
            .contentType(ContentType.JSON)
            .body(Map.of("opponent", PLAYER_A))
        .when()
            .post("/fight/start")
        .then()
            .statusCode(400);
    }

    // ============================
    // GET /fight/{id} Tests (poll endpoint)
    // ============================

    @Test
    @Order(30)
    void testGetFightStatus_returnsCompletedFight() {
        Long fightId = seedSingleCombatHistory();

        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/" + fightId)
        .then()
            .statusCode(200)
            .body("id", is(fightId.intValue()))
            .body("status", equalTo("COMPLETED"))
            .body("winner", notNullValue())
            .body("playerA", is(PLAYER_A))
            .body("playerB", is(PLAYER_B));
    }

    @Test
    @Order(31)
    void testGetFightStatus_returnsPendingFight() {
        Long fightId = seedPendingFight();

        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/" + fightId)
        .then()
            .statusCode(200)
            .body("id", is(fightId.intValue()))
            .body("status", equalTo("PENDING_STAMINA"));
    }

    @Test
    @Order(32)
    void testGetFightStatus_returns404ForUnknown() {
        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/99999")
        .then()
            .statusCode(404);
    }

    @Test
    @Order(33)
    void testGetFightStatus_returns403ForOtherPlayersFight() {
        Long fightId = seedOtherPlayerHistory();

        given()
            .header("Authorization", TOKEN)
        .when()
            .get("/fight/" + fightId)
        .then()
            .statusCode(403);
    }

    @Test
    @Order(34)
    void testGetFightStatus_requiresAuth() {
        given()
        .when()
            .get("/fight/1")
        .then()
            .statusCode(401);
    }

    // ========================
    // Helpers
    // ========================

    @Transactional
    void seedCombatHistory() {
        CombatHistory h1 = new CombatHistory();
        h1.playerA = PLAYER_A;
        h1.playerB = PLAYER_B;
        h1.winner = PLAYER_A;
        h1.status = "COMPLETED";
        h1.seed = 42L;
        h1.events = "[]";
        h1.foughtAt = LocalDateTime.now().minusHours(1);
        h1.playerAEloAfter = 1215;
        h1.playerBEloAfter = 1185;
        h1.monsterAId = 100L;
        h1.monsterBId = 200L;
        h1.persist();

        CombatHistory h2 = new CombatHistory();
        h2.playerA = PLAYER_A;
        h2.playerB = "playerC";
        h2.winner = "playerC";
        h2.status = "COMPLETED";
        h2.seed = 99L;
        h2.events = "[]";
        h2.foughtAt = LocalDateTime.now().minusMinutes(30);
        h2.playerAEloAfter = 1200;
        h2.playerBEloAfter = 1210;
        h2.monsterAId = 100L;
        h2.monsterBId = 300L;
        h2.persist();
    }

    @Transactional
    Long seedSingleCombatHistory() {
        CombatHistory h = new CombatHistory();
        h.playerA = PLAYER_A;
        h.playerB = PLAYER_B;
        h.winner = PLAYER_A;
        h.status = "COMPLETED";
        h.seed = 42L;
        h.events = "[]";
        h.foughtAt = LocalDateTime.now();
        h.playerAEloAfter = 1215;
        h.playerBEloAfter = 1185;
        h.monsterAId = 100L;
        h.monsterBId = 200L;
        h.persist();
        return h.id;
    }

    /**
     * Seeds a fight in PENDING_STAMINA status (not yet processed).
     */
    @Transactional
    Long seedPendingFight() {
        CombatHistory h = new CombatHistory();
        h.playerA = PLAYER_A;
        h.playerB = PLAYER_B;
        h.status = "PENDING_STAMINA";
        h.seed = 123L;
        h.foughtAt = LocalDateTime.now();
        h.persist();
        return h.id;
    }

    /**
     * Seeds a fight between two OTHER players that PLAYER_A was not involved in.
     */
    @Transactional
    Long seedOtherPlayerHistory() {
        CombatHistory h = new CombatHistory();
        h.playerA = "stranger1";
        h.playerB = "stranger2";
        h.winner = "stranger1";
        h.status = "COMPLETED";
        h.seed = 777L;
        h.events = "[]";
        h.foughtAt = LocalDateTime.now();
        h.playerAEloAfter = 1200;
        h.playerBEloAfter = 1200;
        h.monsterAId = 500L;
        h.monsterBId = 600L;
        h.persist();
        return h.id;
    }

    /**
     * Creates test monster data matching the Map structure expected by BattleEngine.
     */
    private Map<String, Object> createTestMonster(String name, int hp, int atk, int def, int vit) {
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
                    "name", "Basic Attack",
                    "skillNumber", 1,
                    "cooldown", 0,
                    "baseDamage", 50,
                    "scalingRatio", 0.8,
                    "scalingStat", "ATK",
                    "element", "FEU"
                )
            )
        );
    }
}
