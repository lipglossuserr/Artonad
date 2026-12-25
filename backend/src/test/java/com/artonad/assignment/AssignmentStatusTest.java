package com.artonad.assignment;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test, no Spring and no database: the assignment state machine of contract v2.2-S2,
 * checked for every one of the 7 x 7 = 49 (from, to) pairs, plus a guard that keeps the Java enum,
 * AssignmentSql.ACTIVE and the V6 migration saying the same thing about "active".
 */
class AssignmentStatusTest {

    /** The contract, written out by hand. Anything not in this list must be refused. */
    private static final Set<String> LEGAL = Set.of(
            "PENDING->ACCEPTED", "PENDING->DECLINED", "PENDING->CANCELLED",
            "ACCEPTED->EN_ROUTE", "ACCEPTED->CANCELLED",
            "EN_ROUTE->ON_SCENE", "EN_ROUTE->CANCELLED",
            "ON_SCENE->COMPLETED", "ON_SCENE->CANCELLED");

    @Test
    void everyOneOfTheFortyNinePairsFollowsTheContract() {
        List<String> wrong = new ArrayList<>();
        for (AssignmentStatus from : AssignmentStatus.values()) {
            for (AssignmentStatus to : AssignmentStatus.values()) {
                boolean expected = LEGAL.contains(from + "->" + to);
                if (from.canMoveTo(to) != expected) {
                    wrong.add(from + "->" + to + " should be " + (expected ? "allowed" : "refused"));
                }
            }
        }
        assertThat(wrong).isEmpty();
        assertThat(AssignmentStatus.values()).hasSize(7);
    }

    @Test
    void theHappyPathIsAStraightLine() {
        assertThat(AssignmentStatus.PENDING.canMoveTo(AssignmentStatus.ACCEPTED)).isTrue();
        assertThat(AssignmentStatus.ACCEPTED.canMoveTo(AssignmentStatus.EN_ROUTE)).isTrue();
        assertThat(AssignmentStatus.EN_ROUTE.canMoveTo(AssignmentStatus.ON_SCENE)).isTrue();
        assertThat(AssignmentStatus.ON_SCENE.canMoveTo(AssignmentStatus.COMPLETED)).isTrue();
    }

    @Test
    void nothingSkipsAStepAndNothingGoesBackwards() {
        assertThat(AssignmentStatus.PENDING.canMoveTo(AssignmentStatus.EN_ROUTE)).isFalse();
        assertThat(AssignmentStatus.ACCEPTED.canMoveTo(AssignmentStatus.ON_SCENE)).isFalse();
        assertThat(AssignmentStatus.ACCEPTED.canMoveTo(AssignmentStatus.COMPLETED)).isFalse();
        assertThat(AssignmentStatus.EN_ROUTE.canMoveTo(AssignmentStatus.COMPLETED)).isFalse();
        assertThat(AssignmentStatus.ON_SCENE.canMoveTo(AssignmentStatus.EN_ROUTE)).isFalse();
        assertThat(AssignmentStatus.EN_ROUTE.canMoveTo(AssignmentStatus.ACCEPTED)).isFalse();
        assertThat(AssignmentStatus.ACCEPTED.canMoveTo(AssignmentStatus.PENDING)).isFalse();
    }

    @Test
    void terminalStatusesNeverMove() {
        for (AssignmentStatus terminal : EnumSet.of(
                AssignmentStatus.DECLINED, AssignmentStatus.CANCELLED, AssignmentStatus.COMPLETED)) {
            assertThat(terminal.isTerminal()).as(terminal.name()).isTrue();
            assertThat(terminal.isActive()).as(terminal.name()).isFalse();
            for (AssignmentStatus to : AssignmentStatus.values()) {
                assertThat(terminal.canMoveTo(to)).as(terminal + "->" + to).isFalse();
            }
        }
    }

    @Test
    void staffCanCancelAnythingThatIsStillActive() {
        for (AssignmentStatus active : EnumSet.of(AssignmentStatus.PENDING, AssignmentStatus.ACCEPTED,
                AssignmentStatus.EN_ROUTE, AssignmentStatus.ON_SCENE)) {
            assertThat(active.canMoveTo(AssignmentStatus.CANCELLED)).as(active.name()).isTrue();
        }
    }

    @Test
    void onlyAPendingAssignmentCanBeDeclined() {
        for (AssignmentStatus from : AssignmentStatus.values()) {
            assertThat(from.canMoveTo(AssignmentStatus.DECLINED))
                    .as(from + "->DECLINED").isEqualTo(from == AssignmentStatus.PENDING);
        }
    }

    // ---------- drift guards ----------

    @Test
    void theJavaEnumAndAssignmentSqlActiveListTheSameStatuses() {
        Set<String> inSql = quotedNames(AssignmentSql.ACTIVE);
        Set<String> inEnum = new java.util.HashSet<>();
        for (AssignmentStatus status : AssignmentStatus.values()) {
            if (status.isActive()) inEnum.add(status.name());
        }
        assertThat(inSql).isEqualTo(inEnum);
    }

    @Test
    void theMigrationsPartialUniqueIndexesUseTheSameActiveList() throws IOException {
        String migration = readMigrationV6();
        // Both uq_assignment_active_* indexes end in "WHERE status IN (<active list>)".
        assertThat(migration).contains("WHERE status IN " + AssignmentSql.ACTIVE);
    }

    @Test
    void theMigrationsStatusCheckKnowsEveryEnumValue() throws IOException {
        String migration = readMigrationV6();
        for (AssignmentStatus status : AssignmentStatus.values()) {
            assertThat(migration).as(status.name()).contains("'" + status.name() + "'");
        }
    }

    private static Set<String> quotedNames(String list) {
        Set<String> names = new java.util.HashSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("'([A-Z_]+)'").matcher(list);
        while (m.find()) names.add(m.group(1));
        return names;
    }

    private static String readMigrationV6() throws IOException {
        try (InputStream in = AssignmentStatusTest.class.getResourceAsStream(
                "/db/migration/V6__responders_capabilities_assignments.sql")) {
            assertThat(in).as("V6 migration on the classpath").isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}