package com.eva.evagita.exception;

public class DailyNotesVersionConflictException extends RuntimeException {
    public DailyNotesVersionConflictException() {
        super("Daily notes have changed");
    }
}
