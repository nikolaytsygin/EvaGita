package com.eva.evagita.service;

import com.eva.evagita.dto.DailyNotesRequest;
import com.eva.evagita.dto.DailyNotesResponse;
import com.eva.evagita.exception.UserNotFoundException;
import com.eva.evagita.model.DailyNotes;
import com.eva.evagita.repository.DailyNotesRepository;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.exception.DailyNotesVersionConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DailyNotesService {
    private final DailyNotesRepository notes;
    private final UserRepository users;
    private final BusinessClock clock;

    public DailyNotesService(DailyNotesRepository notes, UserRepository users, BusinessClock clock) {
        this.notes = notes;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public DailyNotesResponse access(String username, DailyNotesRequest request) {
        var user = users.findByUsernameForUpdate(username)
                .orElseThrow(() -> new UserNotFoundException(username));
        var date = clock.currentDate();
        var entry = notes.findByUser(user).orElseGet(() -> {
            var initial = new DailyNotes();
            initial.setUser(user);
            initial.setBusinessDate(date);
            return notes.saveAndFlush(initial);
        });
        if (entry.getBusinessDate().isBefore(date)) {
            entry.setTodayNote(entry.getTomorrowNote());
            entry.setTomorrowNote("");
            entry.setBusinessDate(date);
            notes.flush();
        }
        if (request != null) {
            if (entry.getVersion() != request.expectedVersion()) {
                throw new DailyNotesVersionConflictException();
            }
            entry.setTodayNote(request.todayNote());
            entry.setTomorrowNote(request.tomorrowNote());
            notes.flush();
        }
        return new DailyNotesResponse(entry.getTodayNote(), entry.getTomorrowNote(),
                entry.getBusinessDate(), entry.getUpdatedAt(), entry.getVersion());
    }
}
