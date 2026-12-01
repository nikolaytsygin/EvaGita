package com.eva.evagita.dto; import java.time.*; public record DailyNotesResponse(String todayNote,String tomorrowNote,LocalDate businessDate,LocalDateTime updatedAt,long version) {}
