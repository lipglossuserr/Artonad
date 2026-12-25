package com.artonad.assignment;

import com.artonad.assignment.dto.AssignmentView;
import com.artonad.common.CurrentUser;
import com.artonad.common.DomainException;
import com.artonad.incident.IncidentService;
import com.artonad.incident.IncidentType;
import com.artonad.incident.dto.CreateIncidentRequest;
import com.artonad.incident.dto.LocationDto;
import com.artonad.support.AbstractApiTest;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Two real transactions racing each other on a real PostgreSQL. Repeated, because races are timing-dependent. */
class AssignmentConcurrencyTest extends AbstractApiTest {

    @Autowired AssignmentService assignmentService;
    @Autowired IncidentService incidentService;

    @RepeatedTest(3)
    void twoSimultaneousDispatchesOfOneResponderLeaveExactlyOneActiveAssignment() throws Exception {
        long responder = responderWithAccount("race-lg", "water_rescue", 21.4261);
        long firstIncident = newIncident();
        long secondIncident = newIncident();

        List<Object> outcomes = runTogether(
                () -> assignmentService.dispatch(firstIncident, responder, staff()),
                () -> assignmentService.dispatch(secondIncident, responder, staff()));

        assertExactlyOneWinnerAndOneConflict(outcomes);
        Long active = jdbc.sql("""
                        SELECT count(*) FROM assignment
                        WHERE responder_id = :r AND status IN ('PENDING','ACCEPTED','EN_ROUTE','ON_SCENE')
                        """).param("r", responder).query(Long.class).single();
        assertThat(active).isEqualTo(1);
    }

    @RepeatedTest(3)
    void twoSimultaneousDispatchesToOneIncidentLeaveExactlyOneActiveAssignment() throws Exception {
        long responderA = responderWithAccount("race-a", "water_rescue", 21.4261);
        long responderB = responderWithAccount("race-b", "water_rescue", 21.4262);
        long incident = newIncident();

        List<Object> outcomes = runTogether(
                () -> assignmentService.dispatch(incident, responderA, staff()),
                () -> assignmentService.dispatch(incident, responderB, staff()));

        assertExactlyOneWinnerAndOneConflict(outcomes);
        Long active = jdbc.sql("""
                        SELECT count(*) FROM assignment
                        WHERE incident_id = :i AND status IN ('PENDING','ACCEPTED','EN_ROUTE','ON_SCENE')
                        """).param("i", incident).query(Long.class).single();
        assertThat(active).isEqualTo(1);
        Long logged = jdbc.sql("SELECT count(*) FROM incident_log WHERE incident_id = :i")
                .param("i", incident).query(Long.class).single();
        assertThat(logged).isEqualTo(1);                          // the loser wrote nothing
    }

    // ---------- helpers ----------

    private CurrentUser staff() {
        return new CurrentUser(userId("admin1"), "ADMIN");
    }

    private long newIncident() {
        return incidentService.create(
                new CreateIncidentRequest(IncidentType.DROWNING, 1, null, new LocationDto(21.4260, 91.9710)),
                userId("tourist1")).id();
    }

    /** Releases both calls at the same instant and returns each outcome: a result, or the exception thrown. */
    private List<Object> runTogether(Callable<?> first, Callable<?> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Object>> futures = List.of(
                    pool.submit((Callable<Object>) () -> { start.await(); return first.call(); }),
                    pool.submit((Callable<Object>) () -> { start.await(); return second.call(); }));
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                try {
                    outcomes.add(future.get(30, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertExactlyOneWinnerAndOneConflict(List<Object> outcomes) {
        long winners = outcomes.stream().filter(o -> o instanceof AssignmentView).count();
        long conflicts = outcomes.stream()
                .filter(o -> o instanceof DomainException e && e.status() == HttpStatus.CONFLICT).count();
        assertThat(winners).as("outcomes: %s", outcomes).isEqualTo(1);
        assertThat(conflicts).as("outcomes: %s", outcomes).isEqualTo(1);
    }
}