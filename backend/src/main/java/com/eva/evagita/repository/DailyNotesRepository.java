package com.eva.evagita.repository;

import com.eva.evagita.model.DailyNotes;
import com.eva.evagita.model.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailyNotesRepository extends JpaRepository<DailyNotes, Long> {
    Optional<DailyNotes> findByUser(User user);
}
