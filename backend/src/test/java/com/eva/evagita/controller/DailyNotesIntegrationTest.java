package com.eva.evagita.controller;

import com.eva.evagita.PostgresIntegrationTest;
import com.eva.evagita.dto.DailyNotesRequest;
import com.eva.evagita.dto.DailyNotesResponse;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.DailyNotesRepository;
import com.eva.evagita.repository.NotificationRepository;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.eva.evagita.service.BusinessClock;
import com.eva.evagita.exception.DailyNotesVersionConflictException;
import java.time.LocalDate;
import java.util.concurrent.*;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DailyNotesIntegrationTest extends PostgresIntegrationTest {
    @Autowired DailyNotesController controller;
    @Autowired DailyNotesRepository notes;
    @Autowired UserRepository users;
    @Autowired NotificationRepository notifications;
    @Autowired TaskRepository tasks;
    @Autowired ProjectRepository projects;
    @Autowired TagRepository tags;
    @MockitoBean BusinessClock clock;
    private static final LocalDate DAY = LocalDate.of(2026, 11, 14);
    private User user;

    @BeforeEach void setUp() {
        when(clock.currentDate()).thenReturn(DAY);
        notes.deleteAll(); notifications.deleteAll(); tasks.deleteAll(); projects.deleteAll(); tags.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(new User("notes-user", "notes@example.com", "password"));

    }

    @AfterEach
    void cleanupDailyNotes() {
        notes.deleteAll();
        notes.flush();
    }

    @Test void firstGetCreatesOneEmptyRecordAndPutRoundTrips() {
        DailyNotesResponse first = controller.get(user::getUsername);
        assertThat(first.todayNote()).isEmpty();
        assertThat(notes.count()).isOne();
        controller.put(user::getUsername, new DailyNotesRequest("today", "tomorrow", first.version()));
        assertThat(controller.get(user::getUsername).tomorrowNote()).isEqualTo("tomorrow");
        assertThat(notes.count()).isOne();
    }

    @Test void recordsAreOwnedByAuthenticatedUser() {
        controller.put(user::getUsername, new DailyNotesRequest("private", "plan", controller.get(user::getUsername).version()));
        User other = users.saveAndFlush(new User("other-notes-user", "other-notes@example.com", "password"));
        assertThat(controller.get(other::getUsername).todayNote()).isEmpty();
        assertThat(notes.count()).isEqualTo(2);
    }

    @Test void stalePutRollsBackPendingRolloverAndNextGetRetriesIt() {
        var first = controller.get(user::getUsername);
        var saved = controller.put(user::getUsername, new DailyNotesRequest("old", "plan", first.version()));
        when(clock.currentDate()).thenReturn(DAY.plusDays(1));

        assertThatThrownBy(() -> controller.put(user::getUsername,
                new DailyNotesRequest("stale", "draft", saved.version())))
                .isInstanceOf(DailyNotesVersionConflictException.class);
        assertThat(notes.findByUser(user).orElseThrow().getBusinessDate()).isEqualTo(DAY);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            Callable<DailyNotesResponse> read = () -> {
                start.await();
                return controller.get(user::getUsername);
            };
            var left = executor.submit(read);
            var right = executor.submit(read);
            start.countDown();
            var rolled = left.get(10, TimeUnit.SECONDS);
            var repeated = right.get(10, TimeUnit.SECONDS);
            assertThat(repeated).usingRecursiveComparison().ignoringFields("updatedAt").isEqualTo(rolled);
            assertThat(java.time.Duration.between(repeated.updatedAt(), rolled.updatedAt()).abs())
                    .isLessThan(java.time.Duration.ofNanos(1000));
            assertThat(rolled.todayNote()).isEqualTo("plan");
            assertThat(rolled.tomorrowNote()).isEmpty();
            assertThat(rolled.version()).isEqualTo(saved.version() + 1);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test void concurrentSavesAcceptOnlyOneVersion() throws Exception {
        var initial = controller.get(user::getUsername);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Boolean> save = () -> {
                start.await();
                try {
                    controller.put(user::getUsername, new DailyNotesRequest(
                            Thread.currentThread().threadId() + " draft", "", initial.version()));
                    return true;
                } catch (DailyNotesVersionConflictException expected) {
                    return false;
                }
            };
            var left = executor.submit(save);
            var right = executor.submit(save);
            start.countDown();
            assertThat(left.get(10, TimeUnit.SECONDS)).isNotEqualTo(right.get(10, TimeUnit.SECONDS));
            assertThat(controller.get(user::getUsername).version()).isEqualTo(initial.version() + 1);
        }
    }
}
